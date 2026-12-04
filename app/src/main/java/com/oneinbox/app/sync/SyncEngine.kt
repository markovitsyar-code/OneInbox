package com.oneinbox.app.sync

import com.oneinbox.app.auth.AuthExpiredException
import com.oneinbox.app.data.Repository
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import com.oneinbox.app.notify.Notifier
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Pulls new mail and chats from signed-in accounts and runs time-based housekeeping. */
class SyncEngine(
    private val repo: Repository,
    private val gmail: GmailConnector,
    private val outlook: OutlookConnector,
    private val teams: TeamsConnector,
    private val notifier: Notifier,
) {
    private val mutex = Mutex()

    data class Report(val newMessages: Int, val failedAccounts: List<String>)

    suspend fun syncAll(): Report = mutex.withLock {
        var fresh = 0
        val failed = mutableListOf<String>()
        for (acc in repo.accounts()) {
            try {
                val msgs = when (Source.valueOf(acc.source)) {
                    Source.GMAIL -> gmail.fetch(acc)
                    Source.OUTLOOK -> outlook.fetch(acc)
                    Source.TEAMS -> teams.fetch(acc)
                    Source.NOTIFICATION -> emptyList()
                }
                val added = repo.ingest(msgs)
                fresh += added.size
                repo.accountSynced(acc.id)
                notifier.newMessages(added)
            } catch (e: AuthExpiredException) {
                repo.setAccountHealth(acc.id, "expired")
                failed += acc.id
            } catch (e: HttpException) {
                if (e.code == 401 || e.code == 403) repo.setAccountHealth(acc.id, "expired")
                failed += acc.id
            } catch (e: Exception) {
                failed += acc.id // offline or temporary error: try again next time
            }
        }
        housekeeping()
        Report(fresh, failed)
    }

    /** Snoozes that are due, follow-up reminders, outbox, cleanup. Cheap; safe to call often. */
    suspend fun housekeeping() {
        val now = System.currentTimeMillis()
        val woke = repo.wakeSnoozed(now)
        if (woke > 0) notifier.snoozeBack(woke)
        notifier.followUpsDue(repo.dueFollowUps(now))
        repo.flushOutbox(now)
        repo.prune()
    }

    /**
     * True when a notification duplicates a message that already came in through an API
     * (e.g. the Outlook app's notification for an email that Outlook sync already has).
     */
    suspend fun duplicatesApiMessage(n: Message): Boolean {
        val app = Apps.get(n.appId)
        if (app.api == null || repo.accounts().none { it.source == app.api.name }) return false
        val window = repo.inWindow(n.appId, n.ts - 45 * 60_000L, n.ts + 45 * 60_000L).filter { it.source != Source.NOTIFICATION }
        return window.any { api ->
            val sameSender = api.from.equals(n.from, true) || api.from.contains(n.from, true) || n.from.contains(api.from, true)
            sameSender && (api.subject.equals(n.subject, true) || api.body.startsWith(n.body.take(40), true) || n.body.startsWith(api.subject, true))
        }
    }
}
