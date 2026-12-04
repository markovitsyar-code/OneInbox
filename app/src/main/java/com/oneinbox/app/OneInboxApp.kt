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
import com.oneinbox.app.sync.GmailConnector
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
    val sync = SyncEngine(repo, gmail, outlook, teams, imap, notifier)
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
    }
}
