package com.oneinbox.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.oneinbox.app.MainActivity
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.R
import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * One Inbox's own notifications. Messages read from other apps' notifications are NOT re-notified
 * (the original app already did); these are for Gmail/Outlook/Teams sync, snoozes, follow-ups and the digest.
 */
class Notifier(private val context: Context, private val repo: Repository) {

    private val nm get() = NotificationManagerCompat.from(context)
    private val seenFollowUps = context.getSharedPreferences("followup_notified", Context.MODE_PRIVATE)

    fun ensureChannels() {
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannels(listOf(
            NotificationChannel(CH_IMPORTANT, "Important and VIP messages", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_MESSAGES, "Other new messages", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_REMINDERS, "Snooze and follow-up reminders", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_DIGEST, "Daily digest", NotificationManager.IMPORTANCE_LOW),
        ))
    }

    private fun allowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    suspend fun newMessages(fresh: List<Message>) {
        if (fresh.isEmpty() || !allowed()) return
        val s = repo.store.current()
        val brain = repo.loaded().brain
        val hour = LocalTime.now().hour
        val quiet = s.quietHours && (if (s.quietStart > s.quietEnd) hour >= s.quietStart || hour < s.quietEnd else hour in s.quietStart until s.quietEnd)
        for (m in fresh) {
            if (m.source == Source.NOTIFICATION || m.status.key != "waiting") continue
            val rating = brain.rating(m)
            val important = rating == Rating.IMPORTANT || brain.isVip(m)
            if (rating == Rating.SPAM) continue
            when (s.notify) {
                NotifyLevel.NONE -> continue
                NotifyLevel.IMPORTANT -> if (!important) continue
                NotifyLevel.ALL -> if (!important && s.digestOn && (rating == null || rating == Rating.NOT)) continue
            }
            if (quiet && !important) continue
            post(m, important, s.hidePreviews)
        }
    }

    private fun post(m: Message, important: Boolean, hide: Boolean) {
        val app = Apps.get(m.appId)
        val nid = m.id.hashCode()
        val reply = NotificationCompat.Action.Builder(0, "Reply", action(ActionReceiver.REPLY, m.id, nid, mutable = true))
            .addRemoteInput(RemoteInput.Builder(KEY_TEXT).setLabel("Reply to ${m.from}").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true)
            .build()
        val b = NotificationCompat.Builder(context, if (important) CH_IMPORTANT else CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_inbox)
            .setColor(app.color.toInt())
            .setContentTitle(if (hide) "New ${app.name} message" else "${m.from} · ${app.name}")
            .setContentText(if (hide) "Unlock to read" else m.subject)
            .setStyle(if (hide) null else NotificationCompat.BigTextStyle().bigText("${m.subject}\n${m.body.take(400)}"))
            .setContentIntent(open(m.id))
            .setAutoCancel(true)
            .setVisibility(if (hide) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(reply)
            .addAction(0, "Done", action(ActionReceiver.DONE, m.id, nid))
            .addAction(0, "Snooze 1 h", action(ActionReceiver.SNOOZE, m.id, nid))
            .setGroup("messages")
        notify(nid, b)
    }

    fun snoozeBack(count: Int) {
        if (!allowed()) return
        notify(9001, NotificationCompat.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_inbox)
            .setContentTitle(if (count == 1) "A snoozed message is back" else "$count snoozed messages are back")
            .setContentText("They're at the top of Unread")
            .setContentIntent(open(null)).setAutoCancel(true))
    }

    fun followUpsDue(items: List<SentItem>) {
        if (!allowed()) return
        val fresh = items.filter { seenFollowUps.getLong(it.id, 0) != it.due }
        if (fresh.isEmpty()) return
        fresh.forEach { seenFollowUps.edit().putLong(it.id, it.due).apply() }
        val text = fresh.joinToString(", ") { it.to }
        notify(9002, NotificationCompat.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_inbox)
            .setContentTitle(if (fresh.size == 1) "No answer yet from ${fresh[0].to}" else "${fresh.size} people haven't answered")
            .setContentText(if (fresh.size == 1) "“${fresh[0].subject}” — time to follow up?" else text)
            .setContentIntent(open(null)).setAutoCancel(true))
    }

    fun digest(list: List<Message>) {
        if (!allowed() || list.isEmpty()) return
        val style = NotificationCompat.InboxStyle().setSummaryText("${list.size} low-importance messages")
        list.take(6).forEach { style.addLine("${it.from} · ${it.subject}") }
        notify(9003, NotificationCompat.Builder(context, CH_DIGEST)
            .setSmallIcon(R.drawable.ic_stat_inbox)
            .setContentTitle("Your digest: ${list.size} messages")
            .setContentText(list.take(3).joinToString(", ") { it.from })
            .setStyle(style)
            .setContentIntent(open(null)).setAutoCancel(true))
    }

    fun cancel(nid: Int) = nm.cancel(nid)

    private fun notify(id: Int, b: NotificationCompat.Builder) {
        try { nm.notify(id, b.build()) } catch (_: SecurityException) { }
    }

    private fun open(messageId: String?): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            messageId?.let { putExtra(MainActivity.EXTRA_MESSAGE, it) }
        }
        return PendingIntent.getActivity(context, messageId.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(what: String, id: String, nid: Int, mutable: Boolean = false): PendingIntent {
        val i = Intent(context, ActionReceiver::class.java).setAction(what)
            .putExtra(ActionReceiver.EXTRA_ID, id).putExtra(ActionReceiver.EXTRA_NID, nid)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)
        return PendingIntent.getBroadcast(context, (what + id).hashCode(), i, flags)
    }

    companion object {
        const val CH_IMPORTANT = "important"
        const val CH_MESSAGES = "messages"
        const val CH_REMINDERS = "reminders"
        const val CH_DIGEST = "digest"
        const val KEY_TEXT = "reply_text"
    }
}

/** Handles Reply / Done / Snooze buttons on One Inbox's own notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = (context.applicationContext as OneInboxApp).container
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val nid = intent.getIntExtra(EXTRA_NID, 0)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    REPLY -> {
                        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_TEXT)?.toString().orEmpty()
                        if (text.isNotBlank()) {
                            // Quick replies from a notification don't start follow-up tracking.
                            val res = c.repo.reply(id, ReplyRequest(text = text))
                            if (res is SendResult.Failed) return@launch
                        }
                    }
                    DONE -> c.repo.markDone(listOf(id))
                    SNOOZE -> c.repo.snooze(listOf(id), System.currentTimeMillis() + 3_600_000L).also { c.jobs.scheduleTick() }
                }
                c.notifier.cancel(nid)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val REPLY = "com.oneinbox.app.REPLY"
        const val DONE = "com.oneinbox.app.DONE"
        const val SNOOZE = "com.oneinbox.app.SNOOZE"
        const val EXTRA_ID = "id"
        const val EXTRA_NID = "nid"
    }
}
