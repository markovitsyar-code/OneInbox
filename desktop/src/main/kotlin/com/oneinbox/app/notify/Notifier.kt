package com.oneinbox.app.notify

import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.Repository
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.Source
import java.time.LocalTime

/** Windows notifications (through the One Inbox icon in the taskbar's notification area). */
class Notifier(private val repo: Repository) {
    /** Set by the window: shows one notification. */
    var show: (title: String, text: String) -> Unit = { _, _ -> }
    private val seenFollowUps = HashMap<String, Long>()

    private fun quiet(): Boolean {
        val s = repo.store.current()
        val hour = LocalTime.now().hour
        return s.quietHours && (if (s.quietStart > s.quietEnd) hour >= s.quietStart || hour < s.quietEnd else hour in s.quietStart until s.quietEnd)
    }

    fun newMessages(fresh: List<Message>) {
        if (fresh.isEmpty()) return
        val s = repo.store.current()
        val brain = repo.loaded().brain
        val quiet = quiet()
        val pick = fresh.filter { m ->
            if (m.source == Source.NOTIFICATION || m.status.key != "waiting") return@filter false
            val rating = brain.rating(m)
            val important = rating == Rating.IMPORTANT || brain.isVip(m)
            when {
                rating == Rating.SPAM -> false
                s.notify == NotifyLevel.NONE -> false
                s.notify == NotifyLevel.IMPORTANT && !important -> false
                quiet && !brain.isVip(m) -> false
                else -> true
            }
        }
        if (pick.isEmpty()) return
        if (pick.size == 1) {
            val m = pick[0]
            show("${m.from} · ${Apps.get(m.appId).name}", m.subject.ifBlank { m.body }.take(160))
        } else {
            show("${pick.size} new messages", pick.take(4).joinToString(", ") { it.from })
        }
    }

    fun snoozeBack(count: Int) {
        if (quiet()) return
        show(if (count == 1) "A snoozed message is back" else "$count snoozed messages are back", "They're at the top of Unread")
    }

    fun followUpsDue(items: List<SentItem>) {
        val fresh = items.filter { seenFollowUps[it.id] != it.due }
        if (fresh.isEmpty()) return
        fresh.forEach { seenFollowUps[it.id] = it.due }
        show(if (fresh.size == 1) "No answer yet from ${fresh[0].to}" else "${fresh.size} people haven't answered",
            if (fresh.size == 1) "“${fresh[0].subject}” — time to follow up?" else fresh.joinToString(", ") { it.to })
    }
}
