package com.oneinbox.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.widget.InboxWidgetProvider
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Background work: periodic sync, exact-ish ticks for snoozes/scheduled sends, and the daily digest. */
class Jobs(private val context: Context) {
    private val wm get() = WorkManager.getInstance(context)

    fun schedulePeriodicSync() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun syncNow() = wm.enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<SyncWorker>().build())

    /** A sync a few seconds from now; repeated calls while one is waiting are merged. */
    fun syncSoon() = wm.enqueueUniqueWork("sync-soon", ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(5, TimeUnit.SECONDS).build())

    /** Runs housekeeping at the next snooze end / scheduled send (whichever is first). */
    suspend fun scheduleTick() {
        val c = (context.applicationContext as OneInboxApp).container
        val next = listOfNotNull(c.repo.nextSnooze(), c.repo.flushOutbox()).minOrNull() ?: return
        val delay = (next - System.currentTimeMillis()).coerceAtLeast(0)
        wm.enqueueUniqueWork("tick", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TickWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
    }

    fun scheduleDigest(hour: Int, enabled: Boolean) {
        if (!enabled) { wm.cancelUniqueWork("digest"); return }
        val now = LocalDateTime.now()
        var at = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        wm.enqueueUniqueWork("digest", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DigestWorker>().setInitialDelay(Duration.between(now, at).toMillis(), TimeUnit.MILLISECONDS).build())
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as OneInboxApp).container
        c.sync.syncAll()
        runCatching { c.cloud.run() }
        c.jobs.scheduleTick()
        InboxWidgetProvider.refresh(applicationContext)
        return Result.success()
    }
}

class TickWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as OneInboxApp).container
        c.sync.housekeeping()
        c.jobs.scheduleTick()
        InboxWidgetProvider.refresh(applicationContext)
        return Result.success()
    }
}

class DigestWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as OneInboxApp).container
        val s = c.store.current()
        val st = c.repo.loaded()
        c.notifier.digest(st.brain.digest(st.messages, System.currentTimeMillis()))
        c.jobs.scheduleDigest(s.digestHour, s.digestOn)
        return Result.success()
    }
}
