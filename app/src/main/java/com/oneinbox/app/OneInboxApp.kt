package com.oneinbox.app

import android.app.Application
import android.content.Context
import com.oneinbox.app.auth.AuthManager
import com.oneinbox.app.data.Repository
import com.oneinbox.app.data.SettingsStore
import com.oneinbox.app.data.db.AppDatabase
import com.oneinbox.app.domain.Source
import com.oneinbox.app.ingest.NotificationConnector
import com.oneinbox.app.notify.Notifier
import com.oneinbox.app.sync.AtlassianConnector
import com.oneinbox.app.sync.GmailConnector
import com.oneinbox.app.sync.SlackConnector
import com.oneinbox.app.sync.ZohoConnector
import com.oneinbox.app.sync.Http
import com.oneinbox.app.sync.ImapConnector
import com.oneinbox.app.sync.Jobs
import com.oneinbox.app.sync.OutlookConnector
import com.oneinbox.app.sync.SyncEngine
import com.oneinbox.app.sync.TeamsConnector
import com.oneinbox.app.widget.InboxWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

class OneInboxApp : Application() {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        container = Container(this)
        container.start()
    }
}

/** Creates and wires everything once per process (simple manual dependency injection). */
class Container(context: Context) {
    val app: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val db = AppDatabase.create(app)
    val store = SettingsStore(app)
    val repo = Repository(db, store, scope)
    val http = Http()
    val auth = AuthManager(app, repo, http)
    val notifier = Notifier(app, repo)
    val notifications = NotificationConnector(app)
    val gmail = GmailConnector(app, http, auth, repo)
    val outlook = OutlookConnector(app, http, auth, repo)
    val teams = TeamsConnector(http, auth, repo)
    val imap = ImapConnector(app, auth, repo)
    val atlassian = AtlassianConnector(http, auth, repo)
    val slack = SlackConnector(http, auth, repo)
    val zoho = ZohoConnector(http, auth, repo)
    val sync = SyncEngine(repo, gmail, outlook, teams, imap, atlassian, slack, zoho, notifier)
    /** Sync with the Windows app through Google Drive. */
    val cloud = com.oneinbox.app.data.PhoneCloud(app, repo, auth, http)
    fun cloudNow() { scope.launch { runCatching { cloud.run() } } }
    val jobs = Jobs(app)

    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @OptIn(FlowPreview::class)
    fun start() {
        repo.connectors = mapOf(
            Source.NOTIFICATION to notifications,
            Source.GMAIL to gmail,
            Source.OUTLOOK to outlook,
            Source.TEAMS to teams,
            Source.IMAP to imap,
            Source.JIRA to atlassian,
            Source.CONFLUENCE to atlassian,
            Source.SLACK to slack,
            Source.ZOHO to zoho,
        )
        repo.onChanged = { changes.tryEmit(Unit) }
        notifier.ensureChannels()
        jobs.schedulePeriodicSync()
        scope.launch {
            val s = store.current()
            jobs.scheduleDigest(s.digestHour, s.digestOn)
            sync.housekeeping()
            jobs.scheduleTick()
        }
        // Keep the widget current without redrawing on every single change.
        scope.launch { changes.debounce(1500).collect { InboxWidgetProvider.refresh(app) } }
        // Google Drive sync: a few seconds after a change, and every 2 minutes while One Inbox runs.
        scope.launch {
            // Once: bring back category and label names still used by messages, rules or learning.
            if (repo.syncKv("recover.v1") == null) { runCatching { com.oneinbox.app.cloud.ListRecovery.recover(repo) }; repo.putSyncKv("recover.v1", "1") }
            runCatching { com.oneinbox.app.cloud.ListRecovery.dailyBackup(repo) }
            cloud.refreshStatus()
        }
        // Google Drive sync: 3 seconds after a change; every 30 seconds while One Inbox is open, every 5 minutes otherwise.
        scope.launch { changes.debounce(3000).collect { runCatching { cloud.run() } } }
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(if (com.oneinbox.app.data.PhoneCloud.foreground) 30_000 else 300_000)
                runCatching { cloud.run() }
            }
        }
    }
}
