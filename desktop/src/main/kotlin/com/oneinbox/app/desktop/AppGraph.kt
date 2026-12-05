package com.oneinbox.app.desktop

import android.content.Context
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.cloud.CloudSync
import com.oneinbox.app.cloud.DriveClient
import com.oneinbox.app.data.Connector
import com.oneinbox.app.data.DbFile
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SendResult
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Source
import com.oneinbox.app.notify.Notifier
import com.oneinbox.app.sync.AtlassianConnector
import com.oneinbox.app.sync.GmailConnector
import com.oneinbox.app.sync.Http
import com.oneinbox.app.sync.ImapConnector
import com.oneinbox.app.sync.OutlookConnector
import com.oneinbox.app.sync.SlackConnector
import com.oneinbox.app.sync.SyncEngine
import com.oneinbox.app.sync.TeamsConnector
import com.oneinbox.app.sync.ZohoConnector
import com.oneinbox.app.winnotify.WindowsNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Messages read from Windows notifications are answered in the app itself (Windows has no reply button to use). */
private object NotificationReplies : Connector {
    override suspend fun reply(m: Message, r: ReplyRequest): SendResult =
        SendResult.Failed("Answer this one in ${Apps.get(m.appId).name}", false)
}

/** Creates and wires everything once (same parts as the Android app's Container). */
class AppGraph {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val dir: File = AppDirs.data
    val file = DbFile(File(dir, "data.json"), scope)
    val secrets = SecretStore(File(dir, "secrets.bin"))
    val repo = Repository(file, scope)
    val http = Http()
    val auth = AuthManager(repo, http, secrets)
    val notifier = Notifier(repo)
    private val ctx = Context()
    val gmail = GmailConnector(ctx, http, auth, repo)
    val outlook = OutlookConnector(ctx, http, auth, repo)
    val teams = TeamsConnector(http, auth, repo)
    val imap = ImapConnector(ctx, auth, repo)
    val atlassian = AtlassianConnector(http, auth, repo)
    val slack = SlackConnector(http, auth, repo)
    val zoho = ZohoConnector(http, auth, repo)
    val sync = SyncEngine(repo, gmail, outlook, teams, imap, atlassian, slack, zoho, notifier)
    val windowsNotifications = WindowsNotifications(repo, scope) { fresh -> notifier.newMessages(fresh); cloudSoon() }

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    /** Google Drive sync status shown in Settings. */
    data class CloudStatus(val on: Boolean, val lastRun: Long = 0, val devices: List<String> = emptyList(), val error: String? = null, val running: Boolean = false)
    private val _cloud = MutableStateFlow(CloudStatus(false))
    val cloud: StateFlow<CloudStatus> = _cloud
    private val cloudMutex = Mutex()
    private val cloudKick = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @OptIn(FlowPreview::class)
    fun start() {
        repo.connectors = mapOf(
            Source.NOTIFICATION to NotificationReplies,
            Source.GMAIL to gmail, Source.OUTLOOK to outlook, Source.TEAMS to teams, Source.IMAP to imap,
            Source.JIRA to atlassian, Source.CONFLUENCE to atlassian, Source.SLACK to slack, Source.ZOHO to zoho,
        )
        repo.onChanged = { cloudSoon() }
        _cloud.value = CloudStatus(cloudOn(), repo.kv("sync.lastRun")?.toLongOrNull() ?: 0)
        windowsNotifications.start()
        scope.launch { runCatching { com.oneinbox.app.cloud.ListRecovery.dailyBackup(repo) } }
        // Full sync every 3 minutes; snoozes, reminders and the outbox every 30 seconds.
        scope.launch { while (isActive) { syncNow(); delay(3 * 60_000L) } }
        scope.launch { while (isActive) { delay(30_000L); runCatching { sync.housekeeping() } } }
        // Google Drive: 3 seconds after a change, and every 30 seconds for the other devices' changes.
        scope.launch { cloudKick.debounce(3_000).collect { cloudNow() } }
        scope.launch { while (isActive) { delay(30_000L); cloudNow() } }
    }

    suspend fun syncNow(): SyncEngine.Report? {
        if (_syncing.value) return null
        _syncing.value = true
        return try { runCatching { sync.syncAll() }.getOrNull() } finally { _syncing.value = false; cloudSoon() }
    }

    // ---------------- Google Drive sync ----------------

    fun cloudOn() = repo.kv("sync.on") == "1" && auth.hasSyncSignIn() && passphrase().isNotBlank()
    fun passphrase() = secrets.get("sync:passphrase").orEmpty()
    fun syncAccount() = repo.kv("sync.account").orEmpty()

    suspend fun turnOnCloud(passphrase: String): Result<String> {
        val email = auth.signInForSync().getOrElse { return Result.failure(it) }
        secrets.put("sync:passphrase", passphrase)
        repo.putKv("sync.on", "1"); repo.putKv("sync.account", email)
        _cloud.value = CloudStatus(true)
        val r = cloudNow()
        return if (r?.error != null) Result.failure(IllegalStateException(r.error)) else Result.success(email)
    }

    fun changePassphrase(p: String) { secrets.put("sync:passphrase", p); repo.putKv("sync.lastHash", ""); repo.putKv("sync.seen", "{}"); cloudSoon() }

    suspend fun turnOffCloud(removeData: Boolean) {
        if (removeData) runCatching { DriveClient(http) { auth.syncToken() }.deleteAll() }
        repo.putKv("sync.on", "0")
        auth.forgetSyncSignIn()
        secrets.remove("sync:passphrase")
        _cloud.value = CloudStatus(false)
    }

    fun cloudSoon() { if (cloudOn()) cloudKick.tryEmit(Unit) }

    suspend fun cloudNow(): CloudSync.Result? {
        if (!cloudOn()) return null
        return cloudMutex.withLock {
            _cloud.value = _cloud.value.copy(on = true, running = true)
            val name = "PC " + (System.getenv("COMPUTERNAME") ?: "Windows")
            val r = runCatching { CloudSync(repo, DriveClient(http) { auth.syncToken() }, passphrase(), name).run() }
                .getOrElse { CloudSync.Result(false, emptyList(), friendly(it)) }
            _cloud.value = CloudStatus(true, if (r.ok) System.currentTimeMillis() else _cloud.value.lastRun, r.devices, r.error, false)
            r
        }
    }

    private fun friendly(e: Throwable): String = when {
        e is com.oneinbox.app.auth.AuthExpiredException -> "Google sign-in expired: turn sync off and on again"
        e is com.oneinbox.app.sync.HttpException && e.code == 403 && e.body.contains("accessNotConfigured") ->
            "Turn on the Google Drive API in your Google Cloud project"
        e is java.io.IOException -> "No connection to Google Drive right now"
        else -> e.message ?: "Sync failed"
    }

    fun stop() { windowsNotifications.stop(); file.flush() }
}
