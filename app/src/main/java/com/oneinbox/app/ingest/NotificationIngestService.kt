package com.oneinbox.app.ingest

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.AppInfo
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Kind
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.security.MessageDigest

/**
 * Reads incoming notifications from messaging apps (WhatsApp, Viber, Slack, Teams, Jira…) and turns them into messages.
 * Android only allows this after the user turns on "Notification access" for One Inbox.
 *
 * Limits that come from Android, not from this app:
 *  - only messages that arrive while access is on are seen (no older history);
 *  - replying works only while the original notification is still showing.
 */
class NotificationIngestService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        instance = WeakReference(this)
        // Pick up anything already on screen.
        runCatching { activeNotifications }.getOrNull()?.forEach { handle(it) }
    }

    override fun onListenerDisconnected() { instance = null }

    override fun onDestroy() { scope.cancel(); instance = null; super.onDestroy() }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val app = Apps.forPackage(sbn.packageName) ?: return
        val container = (application as OneInboxApp).container
        scope.launch {
            val settings = container.store.current()
            // Before the connected list exists (right after updating), keep reading every app as before.
            val connected = !settings.appsChosen || app.id.startsWith("c_") || app.id in settings.connectedApps
            if (!connected || app.id in settings.mutedApps) return@launch
            // An app that also has a full connection: fetch the real message now, so it can be answered from One Inbox.
            val hasAccount = container.repo.accounts().any { it.appId == app.id }
            if (hasAccount) container.jobs.syncSoon()
            // Email comes in complete through its connection; notifications would only duplicate it.
            if (hasAccount && app.kind == Kind.EMAIL) return@launch
            val parsed = NotificationParser.parse(sbn, app, settings.myNames) ?: return@launch
            val deduped = parsed.filterNot { container.sync.duplicatesApiMessage(it) }
            container.repo.ingest(deduped)
        }
    }

    companion object {
        @Volatile var instance: WeakReference<NotificationIngestService>? = null
        fun current(): NotificationIngestService? = instance?.get()
    }
}

/** Turns one Android notification into zero or more messages. Pure apart from reading the Notification. */
object NotificationParser {
    private val COUNT_SUFFIX = Regex("""\s*\(\d+\s+\w+\)$""")

    fun parse(sbn: StatusBarNotification, app: AppInfo, myNames: String): List<Message>? {
        val n = sbn.notification ?: return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        val category: String? = n.category
        if (category != null && category in setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_TRANSPORT)) return null
        val extras = n.extras ?: return null
        val names = myNames.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        fun mentions(text: String) = text.contains("mentioned you", true) || names.any { text.lowercase().contains("@$it") }

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        if (style != null && style.messages.isNotEmpty()) {
            val conversation = style.conversationTitle?.toString()?.replace(COUNT_SUFFIX, "").orEmpty()
            val isGroup = style.isGroupConversation || conversation.isNotBlank()
            return style.messages.mapNotNull { msg ->
                val sender = msg.person?.name?.toString() ?: return@mapNotNull null // null person = the user themself
                val text = msg.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) return@mapNotNull null
                val ts = if (msg.timestamp > 0) msg.timestamp else sbn.postTime
                build(app, sbn, sender, if (isGroup) conversation else "", text.lineSequence().first().take(160), text, ts, mentions(text))
            }
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty()) return null

        // Inbox-style summaries (several emails in one notification): one message per line "Sender  Subject".
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (app.kind == Kind.EMAIL && lines != null && lines.size > 1) {
            return lines.mapNotNull { line ->
                val l = line.toString().trim()
                val sender = l.substringBefore("  ").trim().ifEmpty { return@mapNotNull null }
                val subject = l.substringAfter("  ", "").trim().ifEmpty { l }
                build(app, sbn, sender, "", subject, subject, sbn.postTime, false)
            }
        }

        // "Sender @ Group" or "Group: Sender" titles used by some chat apps.
        var sender = title; var group = ""
        when {
            " @ " in title -> { sender = title.substringBefore(" @ "); group = title.substringAfter(" @ ") }
            app.kind != Kind.EMAIL && ": " in title -> { group = title.substringBefore(": "); sender = title.substringAfter(": ") }
            app.kind == Kind.TEAM && sub.startsWith("#") -> group = sub
        }
        group = group.replace(COUNT_SUFFIX, "")
        val (subject, body) = if (app.kind == Kind.EMAIL) {
            val first = text.lineSequence().first().trim()
            first to text.substringAfter('\n', "").trim().ifEmpty { first }
        } else text.lineSequence().first().take(160) to text
        return listOf(build(app, sbn, sender, group, subject, body, sbn.postTime, mentions(text)))
    }

    private fun build(app: AppInfo, sbn: StatusBarNotification, from: String, group: String, subject: String, body: String, ts: Long, mention: Boolean): Message {
        val id = "n_" + sha1("${sbn.packageName}|$group|$from|$body|${ts / 60_000}")
        return Message(
            id = id, appId = app.id, account = sbn.packageName, source = Source.NOTIFICATION,
            from = from, subject = subject, body = body, ts = ts, group = group,
            mention = mention, notificationKey = sbn.key,
        )
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
}
