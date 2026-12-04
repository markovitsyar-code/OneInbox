package com.oneinbox.app.ingest

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.oneinbox.app.data.Connector
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message

/**
 * Replies and marks messages read through the original app's notification buttons,
 * the same way Android Auto and smartwatches do. Works only while that notification is still showing.
 */
class NotificationConnector(private val context: Context) : Connector {

    /** True if a reply can be sent right now for this message. */
    fun canReply(m: Message): Boolean = findNotification(m)?.let { replyAction(it.notification) } != null

    override suspend fun reply(m: Message, r: ReplyRequest): SendResult {
        val sbn = findNotification(m)
            ?: return SendResult.Failed("The ${Apps.get(m.appId).name} notification is gone, so this reply can't be sent from here. Open ${Apps.get(m.appId).name} to reply.", false)
        val action = replyAction(sbn.notification)
            ?: return SendResult.Failed("${Apps.get(m.appId).name} doesn't offer a reply button on this notification.", false)
        val inputs = action.remoteInputs ?: return SendResult.Failed("No reply field on this notification.", false)
        val intent = Intent()
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, r.text) } }
        RemoteInput.addResultsToIntent(inputs, intent, results)
        return runCatching { action.actionIntent.send(context, 0, intent); SendResult.Sent }
            .getOrElse { SendResult.Failed("Couldn't send: ${it.message}", false) }
    }

    override suspend fun setRead(m: Message, read: Boolean) {
        if (!read) return
        val sbn = findNotification(m) ?: return
        val markRead = sbn.notification.actions?.firstOrNull {
            it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
        } ?: return
        runCatching { markRead.actionIntent.send() }
    }

    /** Opens the original app (used when a reply can't go through the notification). */
    fun openApp(m: Message) {
        val pkg = Apps.get(m.appId).packages.firstOrNull { p ->
            context.packageManager.getLaunchIntentForPackage(p) != null
        } ?: return
        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it)
        }
    }

    private fun replyAction(n: Notification): Notification.Action? =
        n.actions?.firstOrNull { a ->
            a.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY ||
                a.remoteInputs?.any { it.allowFreeFormInput } == true
        }

    private fun findNotification(m: Message): StatusBarNotification? {
        val active = NotificationIngestService.current()?.let { runCatching { it.activeNotifications }.getOrNull() } ?: return null
        active.firstOrNull { it.key == m.notificationKey }?.let { return it }
        // The app may have re-posted the conversation under a new key: match by conversation title or sender.
        val pkgs = Apps.get(m.appId).packages.toSet()
        return active.filter { it.packageName in pkgs }.firstOrNull { sbn ->
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.notification)
            val title = style?.conversationTitle?.toString() ?: sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            title != null && (title.startsWith(m.group.ifBlank { m.from }) || title.contains(m.from))
        }
    }
}
