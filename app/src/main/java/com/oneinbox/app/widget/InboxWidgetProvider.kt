package com.oneinbox.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.R
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SentItem
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ---------------- what each widget shows (its own settings, separate from the app's) ----------------

enum class WidgetSection(val key: String) { UNREAD("unread"), RECENT("recent"), OTHERS("others"), SNOOZED("snoozed") }
enum class WidgetSize(val key: String, val label: String, val count: Float, val caption: Float, val from: Float, val subject: Float, val small: Float) {
    NORMAL("normal", "Normal", 28f, 13f, 14f, 13f, 11f),
    LARGE("large", "Large", 32f, 15f, 17f, 15f, 13f),
    XL("xl", "Extra large", 38f, 17f, 20f, 18f, 15f),
}

data class WidgetPrefs(val sections: Set<WidgetSection>, val dark: Boolean, val size: WidgetSize) {
    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("oneinbox_widget", Context.MODE_PRIVATE)
        fun load(c: Context, id: Int): WidgetPrefs {
            val p = prefs(c)
            val keys = p.getStringSet("s_$id", null) ?: setOf(WidgetSection.UNREAD.key)
            return WidgetPrefs(
                WidgetSection.entries.filter { it.key in keys }.toSet().ifEmpty { setOf(WidgetSection.UNREAD) },
                p.getBoolean("dark_$id", true),
                WidgetSize.entries.firstOrNull { it.key == p.getString("size_$id", null) } ?: WidgetSize.LARGE,
            )
        }
        fun save(c: Context, id: Int, w: WidgetPrefs) = prefs(c).edit()
            .putStringSet("s_$id", w.sections.map { it.key }.toSet()).putBoolean("dark_$id", w.dark).putString("size_$id", w.size.key).apply()
        fun delete(c: Context, id: Int) = prefs(c).edit().remove("s_$id").remove("dark_$id").remove("size_$id").apply()
    }
}

/** Colours and icons for the widget's light and dark looks. */
data class WidgetLook(
    val bg: Int, val btnBg: Int, val text: Int, val muted: Int, val accent: Int,
    val refresh: Int, val open: Int, val menu: Int, val done: Int, val snooze: Int,
) {
    companion object {
        fun of(dark: Boolean) = if (dark) WidgetLook(
            R.drawable.widget_bg, R.drawable.widget_btn_bg, 0xFFE6EAF0.toInt(), 0xFFA9B3C1.toInt(), 0xFF2DD4BF.toInt(),
            R.drawable.ic_w_refresh_dark, R.drawable.ic_w_open_dark, R.drawable.ic_w_menu_dark, R.drawable.ic_w_done_dark, R.drawable.ic_w_snooze_dark,
        ) else WidgetLook(
            R.drawable.widget_bg_light, R.drawable.widget_btn_bg_light, 0xFF0F172A.toInt(), 0xFF475569.toInt(), 0xFF0F766E.toInt(),
            R.drawable.ic_w_refresh_light, R.drawable.ic_w_open_light, R.drawable.ic_w_menu_light, R.drawable.ic_w_done_light, R.drawable.ic_w_snooze_light,
        )
    }
}

/** One line in the widget's list. */
sealed interface WidgetRow {
    data class Header(val title: String, val count: Int) : WidgetRow
    data class Msg(val m: Message, val rating: Rating?) : WidgetRow
    data class Sent(val s: SentItem) : WidgetRow
}

/**
 * Home-screen widget: the sections you choose (unread, last N days, waiting on others, snoozed), each message with
 * Done and Snooze buttons, tap to open; buttons to check for new messages, open the app and change the widget's settings.
 */
class InboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) { ids.forEach { WidgetPrefs.delete(context, it) } }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, InboxWidgetProvider::class.java)).forEach { id ->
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
        private const val PER_SECTION = 30

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, InboxWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch { render(context, manager, ids) }
        }

        suspend fun state(context: Context): InboxState? =
            withTimeoutOrNull(8_000) { (context.applicationContext as OneInboxApp).container.repo.loaded() }

        fun sectionTitle(s: WidgetSection, st: InboxState?) = when (s) {
            WidgetSection.UNREAD -> "Unread"
            WidgetSection.RECENT -> "Last ${st?.settings?.recentDays ?: 7} days"
            WidgetSection.OTHERS -> "Waiting on others"
            WidgetSection.SNOOZED -> "Snoozed"
        }

        /** The chosen sections, in a fixed order, each with its items. */
        fun rows(st: InboxState, prefs: WidgetPrefs): List<WidgetRow> {
            val now = System.currentTimeMillis()
            val b = st.brain
            val out = mutableListOf<WidgetRow>()
            for (s in WidgetSection.entries.filter { it in prefs.sections }) {
                val items: List<WidgetRow> = when (s) {
                    WidgetSection.UNREAD -> b.sort(b.waiting(st.messages, now), SortBy.IMPORTANCE).map { WidgetRow.Msg(it, b.rating(it)) }
                    WidgetSection.RECENT -> b.visible(st.messages, now).filter { it.ts >= now - st.settings.recentDays * 86_400_000L && b.rating(it) != Rating.SPAM }
                        .sortedByDescending { it.ts }.map { WidgetRow.Msg(it, b.rating(it)) }
                    WidgetSection.OTHERS -> st.sent.filter { it.state == SentState.OPEN }.sortedBy { it.due }.map { WidgetRow.Sent(it) }
                    WidgetSection.SNOOZED -> st.messages.filter { it.isSnoozed(now) }.sortedBy { it.snoozeUntil }.map { WidgetRow.Msg(it, b.rating(it)) }
                }
                // With one section the title is in the header already.
                if (prefs.sections.size > 1) out += WidgetRow.Header(sectionTitle(s, st), items.size)
                out += items.take(PER_SECTION)
            }
            return out
        }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = runCatching { state(context) }.getOrNull()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val open = PendingIntent.getActivity(context, 0,
                Intent(context, com.oneinbox.app.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
            val refresh = PendingIntent.getBroadcast(context, 1, Intent(context, InboxWidgetProvider::class.java).setAction(ACTION_REFRESH), flags)
            // Rows fill in what to do and to which message, so this one must stay mutable.
            val template = PendingIntent.getActivity(context, 2,
                Intent(context, WidgetActionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            for (id in ids) {
                val prefs = WidgetPrefs.load(context, id)
                val look = WidgetLook.of(prefs.dark)
                val sz = prefs.size
                val v = RemoteViews(context.packageName, R.layout.widget_inbox)
                v.setInt(R.id.widget_root, "setBackgroundResource", look.bg)
                listOf(R.id.widget_refresh to look.refresh, R.id.widget_open to look.open, R.id.widget_settings to look.menu).forEach { (b, icon) ->
                    v.setInt(b, "setBackgroundResource", look.btnBg); v.setImageViewResource(b, icon)
                }
                val unread = st?.let { it.brain.waiting(it.messages, System.currentTimeMillis()).size }
                val single = prefs.sections.singleOrNull()
                val count = when {
                    st == null -> null
                    WidgetSection.UNREAD in prefs.sections -> unread
                    else -> rows(st, prefs).count { it !is WidgetRow.Header }
                }
                v.setTextViewText(R.id.widget_count, count?.toString() ?: "–")
                v.setTextViewText(R.id.widget_caption, when {
                    st == null -> "Tap to open One Inbox"
                    single == WidgetSection.UNREAD -> "waiting for your reply"
                    single != null -> sectionTitle(single, st).lowercase()
                    WidgetSection.UNREAD in prefs.sections -> "unread · " + prefs.sections.filter { it != WidgetSection.UNREAD }.joinToString(" · ") { sectionTitle(it, st).lowercase() }
                    else -> prefs.sections.joinToString(" · ") { sectionTitle(it, st).lowercase() }
                })
                v.setTextColor(R.id.widget_count, look.text)
                v.setTextColor(R.id.widget_caption, look.muted)
                v.setTextColor(R.id.widget_empty, look.muted)
                v.setTextViewTextSize(R.id.widget_count, TypedValue.COMPLEX_UNIT_SP, sz.count)
                v.setTextViewTextSize(R.id.widget_caption, TypedValue.COMPLEX_UNIT_SP, sz.caption)
                v.setTextViewTextSize(R.id.widget_empty, TypedValue.COMPLEX_UNIT_SP, sz.subject)

                val svc = Intent(context, InboxWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                v.setRemoteAdapter(R.id.widget_list, svc)
                v.setEmptyView(R.id.widget_list, R.id.widget_empty)
                v.setPendingIntentTemplate(R.id.widget_list, template)
                v.setOnClickPendingIntent(R.id.widget_open, open)
                v.setOnClickPendingIntent(R.id.widget_empty, open)
                v.setOnClickPendingIntent(R.id.widget_refresh, refresh)
                val settings = PendingIntent.getActivity(context, 1000 + id,
                    Intent(context, WidgetConfigActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .setData(Uri.parse("oneinbox-widget://settings/$id"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
                v.setOnClickPendingIntent(R.id.widget_settings, settings)
                manager.updateAppWidget(id, v)
            }
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }
}

/** Supplies each widget's list. */
class InboxWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))

    private class Factory(private val context: Context, private val widgetId: Int) : RemoteViewsFactory {
        private var rows: List<WidgetRow> = emptyList()
        private var hide = false
        private var prefs = WidgetPrefs(setOf(WidgetSection.UNREAD), true, WidgetSize.LARGE)

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun getCount() = rows.size
        override fun getViewTypeCount() = 2
        override fun getItemId(position: Int): Long = when (val r = rows.getOrNull(position)) {
            is WidgetRow.Header -> ("h" + r.title).hashCode().toLong()
            is WidgetRow.Msg -> r.m.id.hashCode().toLong()
            is WidgetRow.Sent -> ("s" + r.s.id).hashCode().toLong()
            null -> position.toLong()
        }
        override fun hasStableIds() = true
        override fun getLoadingView(): RemoteViews? = null

        override fun onDataSetChanged() {
            prefs = WidgetPrefs.load(context, widgetId)
            val st = runBlocking { runCatching { InboxWidgetProvider.state(context) }.getOrNull() } ?: return
            rows = InboxWidgetProvider.rows(st, prefs)
            hide = st.settings.hidePreviews
        }

        override fun getViewAt(position: Int): RemoteViews {
            val look = WidgetLook.of(prefs.dark)
            val sz = prefs.size
            return when (val r = rows.getOrNull(position)) {
                is WidgetRow.Header -> RemoteViews(context.packageName, R.layout.widget_section).apply {
                    setTextViewText(R.id.section_title, "${r.title} · ${r.count}")
                    setTextColor(R.id.section_title, look.accent)
                    setTextViewTextSize(R.id.section_title, TypedValue.COMPLEX_UNIT_SP, sz.small)
                }
                is WidgetRow.Msg -> row(look, sz).apply {
                    val m = r.m
                    val app = Apps.get(m.appId)
                    setTextViewText(R.id.row_app, app.letter)
                    setTextColor(R.id.row_app, appColor(app.color, prefs.dark))
                    setTextColor(R.id.row_dot, when (r.rating) {
                        Rating.IMPORTANT -> 0xFFEF4444.toInt(); Rating.REGULAR -> 0xFF3B82F6.toInt()
                        Rating.NOT -> 0xFF94A3B8.toInt(); Rating.SPAM -> 0xFFF59E0B.toInt(); null -> 0x00000000
                    })
                    // Unread: sender and subject in bold, subject in the main text colour. Read: regular.
                    val unread = m.status == Status.WAITING
                    setTextViewText(R.id.row_from, styled(m.from + if (m.group.isNotBlank()) " · ${m.group}" else "", unread))
                    setTextViewText(R.id.row_subject, styled(if (hide) "New message" else m.subject, unread))
                    setTextColor(R.id.row_subject, if (unread) look.text else look.muted)
                    setTextViewText(R.id.row_time, m.snoozeUntil?.takeIf { it > System.currentTimeMillis() }?.let { "until " + time(it) } ?: time(m.ts))
                    // Done only where there's something to finish; snooze always.
                    setViewVisibility(R.id.row_done, if (m.status == Status.WAITING) View.VISIBLE else View.GONE)
                    setOnClickFillInIntent(R.id.row_text, act("open", "msg", m.id))
                    setOnClickFillInIntent(R.id.row_app, act("open", "msg", m.id))
                    setOnClickFillInIntent(R.id.row_done, act("done", "msg", m.id))
                    setOnClickFillInIntent(R.id.row_snooze, act("snooze", "msg", m.id))
                }
                is WidgetRow.Sent -> row(look, sz).apply {
                    val s = r.s
                    val app = Apps.get(s.appId)
                    val now = System.currentTimeMillis()
                    setTextViewText(R.id.row_app, app.letter)
                    setTextColor(R.id.row_app, appColor(app.color, prefs.dark))
                    setTextColor(R.id.row_dot, if (s.due < now) 0xFFEF4444.toInt() else 0x00000000)
                    setTextViewText(R.id.row_from, "To ${s.to}")
                    setTextViewText(R.id.row_subject, s.subject)
                    setTextViewText(R.id.row_time, if (s.due < now) "overdue" else "due " + time(s.due))
                    setContentDescription(R.id.row_done, "They answered")
                    setContentDescription(R.id.row_snooze, "Remind me later")
                    setOnClickFillInIntent(R.id.row_text, act("open", "sent", s.id))
                    setOnClickFillInIntent(R.id.row_app, act("open", "sent", s.id))
                    setOnClickFillInIntent(R.id.row_done, act("done", "sent", s.id))
                    setOnClickFillInIntent(R.id.row_snooze, act("snooze", "sent", s.id))
                }
                null -> RemoteViews(context.packageName, R.layout.widget_row)
            }
        }

        private fun row(look: WidgetLook, sz: WidgetSize) = RemoteViews(context.packageName, R.layout.widget_row).apply {
            setTextColor(R.id.row_from, look.text)
            setTextColor(R.id.row_subject, look.muted)
            setTextColor(R.id.row_time, look.muted)
            setTextViewTextSize(R.id.row_from, TypedValue.COMPLEX_UNIT_SP, sz.from)
            setTextViewTextSize(R.id.row_subject, TypedValue.COMPLEX_UNIT_SP, sz.subject)
            setTextViewTextSize(R.id.row_time, TypedValue.COMPLEX_UNIT_SP, sz.small)
            setTextViewTextSize(R.id.row_app, TypedValue.COMPLEX_UNIT_SP, sz.subject)
            setViewVisibility(R.id.row_done, View.VISIBLE)
            listOf(R.id.row_done to look.done, R.id.row_snooze to look.snooze).forEach { (b, icon) ->
                setInt(b, "setBackgroundResource", look.btnBg); setImageViewResource(b, icon)
            }
        }

        private fun styled(text: String, bold: Boolean): CharSequence =
            if (!bold) text else android.text.SpannableString(text).apply {
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

        /** App letters keep the app's colour, lightened on dark backgrounds so they stay readable. */
        private fun appColor(c: Long, dark: Boolean): Int {
            val argb = (c and 0xFFFFFFFF).toInt() or 0xFF000000.toInt()
            if (!dark) return argb
            fun mix(ch: Int) = ch + ((255 - ch) * 0.45f).toInt()
            return 0xFF000000.toInt() or (mix(argb shr 16 and 0xFF) shl 16) or (mix(argb shr 8 and 0xFF) shl 8) or mix(argb and 0xFF)
        }

        private fun act(action: String, kind: String, id: String) =
            Intent().putExtra(WidgetActionActivity.EXTRA_ACTION, action).putExtra(WidgetActionActivity.EXTRA_KIND, kind).putExtra(WidgetActionActivity.EXTRA_ID, id)

        private fun time(ts: Long): String {
            val z = ZoneId.systemDefault()
            val t = Instant.ofEpochMilli(ts).atZone(z)
            return if (t.toLocalDate() == LocalDate.now(z)) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("d MMM"))
        }
    }
}
