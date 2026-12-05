package com.oneinbox.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.oneinbox.app.MainActivity
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.R
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SortBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Home-screen widget: how many messages wait for you, a scrolling list of them (tap one to open it),
 * and buttons to check for new messages and to open the app.
 */
class InboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, InboxWidgetProvider::class.java))
            ids.forEach { id ->
                manager.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_inbox).apply {
                    setTextViewText(R.id.widget_caption, "Checking for new messages…")
                })
            }
            // The sync runs in the background and redraws the widget when it's done.
            (context.applicationContext as OneInboxApp).container.jobs.syncNow()
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.oneinbox.app.widget.REFRESH"

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, InboxWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch { render(context, manager, ids) }
        }

        /** What the widget shows: unread (or important only) messages, most important first. */
        fun items(st: InboxState): List<Message> {
            val now = System.currentTimeMillis()
            val importantOnly = st.settings.widgetImportantOnly
            val list = st.brain.waiting(st.messages, now)
                .filter { !importantOnly || st.brain.rating(it) == Rating.IMPORTANT || st.brain.isVip(it) }
            return st.brain.sort(list, SortBy.IMPORTANCE)
        }

        suspend fun state(context: Context): InboxState? =
            withTimeoutOrNull(8_000) { (context.applicationContext as OneInboxApp).container.repo.loaded() }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = runCatching { state(context) }.getOrNull()
            val list = st?.let { items(it) }.orEmpty()
            val importantOnly = st?.settings?.widgetImportantOnly == true
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
            val refresh = PendingIntent.getBroadcast(context, 1, Intent(context, InboxWidgetProvider::class.java).setAction(ACTION_REFRESH), flags)
            // Rows fill in the message ID, so this one must stay mutable.
            val template = PendingIntent.getActivity(context, 2,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            for (id in ids) {
                val v = RemoteViews(context.packageName, R.layout.widget_inbox)
                v.setTextViewText(R.id.widget_count, if (st == null) "–" else list.size.toString())
                v.setTextViewText(R.id.widget_caption, when {
                    st == null -> "Tap to open One Inbox"
                    importantOnly -> "important · waiting for you"
                    else -> "waiting for your reply"
                })
                val svc = Intent(context, InboxWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                v.setRemoteAdapter(R.id.widget_list, svc)
                v.setEmptyView(R.id.widget_list, R.id.widget_empty)
                v.setPendingIntentTemplate(R.id.widget_list, template)
                v.setOnClickPendingIntent(R.id.widget_open, open)
                v.setOnClickPendingIntent(R.id.widget_header, open)
                v.setOnClickPendingIntent(R.id.widget_empty, open)
                v.setOnClickPendingIntent(R.id.widget_refresh, refresh)
                manager.updateAppWidget(id, v)
            }
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }
}

/** Supplies the widget's message list. */
class InboxWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val context: Context) : RemoteViewsFactory {
        private var rows: List<Message> = emptyList()
        private var hide = false

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun getCount() = rows.size
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = rows.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
        override fun hasStableIds() = true
        override fun getLoadingView(): RemoteViews? = null

        override fun onDataSetChanged() {
            val st = runBlocking { runCatching { InboxWidgetProvider.state(context) }.getOrNull() } ?: return
            rows = InboxWidgetProvider.items(st).take(50)
            hide = st.settings.hidePreviews
            brain = st.brain
        }

        private var brain: com.oneinbox.app.domain.Brain? = null

        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_row)
            val m = rows.getOrNull(position) ?: return v
            val app = Apps.get(m.appId)
            v.setTextViewText(R.id.row_app, app.letter)
            v.setTextColor(R.id.row_app, (app.color and 0xFFFFFFFF).toInt() or 0xFF000000.toInt())
            val rating = brain?.rating(m)
            v.setTextColor(R.id.row_dot, when (rating) {
                Rating.IMPORTANT -> 0xFFF87171.toInt(); Rating.REGULAR -> 0xFF60A5FA.toInt()
                Rating.NOT -> 0xFF94A3B8.toInt(); Rating.SPAM -> 0xFFFBBF24.toInt(); null -> 0x00000000
            })
            v.setTextViewText(R.id.row_from, m.from + if (m.group.isNotBlank()) " · ${m.group}" else "")
            v.setTextViewText(R.id.row_subject, if (hide) "New message" else m.subject)
            v.setTextViewText(R.id.row_time, time(m.ts))
            v.setOnClickFillInIntent(R.id.row_root, Intent().putExtra(MainActivity.EXTRA_MESSAGE, m.id))
            v.setViewVisibility(R.id.row_dot, View.VISIBLE)
            return v
        }

        private fun time(ts: Long): String {
            val z = ZoneId.systemDefault()
            val t = Instant.ofEpochMilli(ts).atZone(z)
            return if (t.toLocalDate() == LocalDate.now(z)) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("d MMM"))
        }
    }
}
