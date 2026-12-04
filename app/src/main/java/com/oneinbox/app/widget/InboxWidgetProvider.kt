package com.oneinbox.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.oneinbox.app.MainActivity
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.R
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SortBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Home-screen widget: unread count (or important only) and the top three messages. */
class InboxWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, InboxWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch { render(context, manager, ids) }
        }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = (context.applicationContext as OneInboxApp).container
            val st = c.repo.loaded()
            val now = System.currentTimeMillis()
            val importantOnly = st.settings.widgetImportantOnly
            val list = st.brain.waiting(st.messages, now)
                .filter { !importantOnly || st.brain.rating(it) == Rating.IMPORTANT || st.brain.isVip(it) }
            val top = st.brain.sort(list, SortBy.IMPORTANCE).take(3)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            for (id in ids) {
                val v = RemoteViews(context.packageName, R.layout.widget_inbox)
                v.setTextViewText(R.id.widget_count, list.size.toString())
                v.setTextViewText(R.id.widget_caption, (if (importantOnly) "important" else "unread") + " · One Inbox")
                listOf(R.id.widget_line1, R.id.widget_line2, R.id.widget_line3).forEachIndexed { i, tv ->
                    val m = top.getOrNull(i)
                    v.setTextViewText(tv, if (m == null) "" else "${Apps.get(m.appId).letter}  ${m.from} · ${if (st.settings.hidePreviews) "New message" else m.subject}")
                }
                v.setOnClickPendingIntent(R.id.widget_root, open)
                manager.updateAppWidget(id, v)
            }
        }
    }
}
