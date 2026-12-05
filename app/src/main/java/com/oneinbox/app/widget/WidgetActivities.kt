package com.oneinbox.app.widget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.oneinbox.app.MainActivity
import com.oneinbox.app.OneInboxApp
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Snooze
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Runs a widget row's button without opening the app: Done marks the message done (or a "Waiting on others"
 * item answered); Snooze shows a short list of times; tapping the message opens it in One Inbox.
 */
class WidgetActionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = intent.getStringExtra(EXTRA_ACTION)
        val kind = intent.getStringExtra(EXTRA_KIND)
        val id = intent.getStringExtra(EXTRA_ID)
        if (action == null || id == null) { finish(); return }
        val c = (application as OneInboxApp).container
        when (action) {
            "open" -> {
                val open = Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (kind == "msg") open.putExtra(MainActivity.EXTRA_MESSAGE, id)
                startActivity(open)
                finish()
            }
            "done" -> lifecycleScope.launch {
                runCatching {
                    if (kind == "sent") c.repo.setSentStates(listOf(id), SentState.ANSWERED)
                    else {
                        val st = c.repo.loaded()
                        c.repo.markDone(st.brain.actionIds(id, st.messages, System.currentTimeMillis()).ifEmpty { listOf(id) })
                    }
                }
                Toast.makeText(this@WidgetActionActivity, if (kind == "sent") "Marked answered" else "Marked done", Toast.LENGTH_SHORT).show()
                InboxWidgetProvider.refresh(applicationContext)
                finish()
            }
            "snooze" -> lifecycleScope.launch {
                val st = c.repo.loaded()
                val now = System.currentTimeMillis()
                val options = Snooze.options(now, weekStart = DayOfWeek.of(st.settings.weekStart))
                val fmt = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")
                val labels = options.map { "${it.label}  ·  ${Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).format(fmt)}" }.toTypedArray()
                AlertDialog.Builder(this@WidgetActionActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(if (kind == "sent") "Remind me again" else "Snooze until")
                    .setItems(labels) { _, which ->
                        val at = options[which].at
                        lifecycleScope.launch {
                            runCatching {
                                if (kind == "sent") c.repo.snoozeSent(listOf(id), at)
                                else c.repo.snooze(st.brain.actionIds(id, st.messages, now).ifEmpty { listOf(id) }, at)
                                c.jobs.scheduleTick()
                            }
                            Toast.makeText(this@WidgetActionActivity, "Until ${Snooze.describe(at, System.currentTimeMillis())}", Toast.LENGTH_SHORT).show()
                            InboxWidgetProvider.refresh(applicationContext)
                            finish()
                        }
                    }
                    .setOnCancelListener { finish() }
                    .show()
            }
            else -> finish()
        }
    }

    companion object {
        const val EXTRA_ACTION = "widget_action"
        const val EXTRA_KIND = "widget_kind"
        const val EXTRA_ID = "widget_id"
    }
}

/** The widget's own settings: which sections it shows, light or dark, and text size. Opened by its ≡ button. */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        // Leaving without saving still adds the widget, with its current (or default) settings.
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val start = WidgetPrefs.load(this, id)
        val days = (application as OneInboxApp).container.repo.state.value.settings.recentDays
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF04201C), background = Color(0xFF0B0E13), surface = Color(0xFF141922))) {
                Settings(start, days, onSave = { p ->
                    WidgetPrefs.save(this, id, p)
                    InboxWidgetProvider.refresh(applicationContext)
                    finish()
                }, onCancel = { finish() })
            }
        }
    }

    @Composable
    private fun Settings(start: WidgetPrefs, days: Int, onSave: (WidgetPrefs) -> Unit, onCancel: () -> Unit) {
        var sections by remember { mutableStateOf(start.sections) }
        var dark by remember { mutableStateOf(start.dark) }
        var size by remember { mutableStateOf(start.size) }
        val text = Color(0xFFE6EAF0); val muted = Color(0xFFA9B3C1)
        Column(Modifier.fillMaxSize().background(Color(0xFF0B0E13)).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Widget settings", color = text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Changes only this widget. The app stays as it is.", color = muted, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))

            Heading("Sections to show")
            val names = mapOf(
                WidgetSection.UNREAD to "Unread — waiting for your reply",
                WidgetSection.RECENT to "Last $days days",
                WidgetSection.OTHERS to "Waiting on others",
                WidgetSection.SNOOZED to "Snoozed",
            )
            WidgetSection.entries.forEach { s ->
                val on = s in sections
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Checkbox) {
                    sections = if (on) (sections - s) else (sections + s)
                }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null)
                    Text(names.getValue(s), color = text, fontSize = 18.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
            if (sections.isEmpty()) Text("Choose at least one section", color = Color(0xFFF87171), fontSize = 15.sp)

            Heading("Look")
            listOf(true to "Dark", false to "Light").forEach { (v, l) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(dark == v, role = Role.RadioButton) { dark = v }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(dark == v, null)
                    Text(l, color = text, fontSize = 18.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }

            Heading("Text size")
            WidgetSize.entries.forEach { s ->
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(size == s, role = Role.RadioButton) { size = s }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(size == s, null)
                    Text(s.label, color = text, fontSize = s.from.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Cancel", fontSize = 17.sp) }
                Button(onClick = { onSave(WidgetPrefs(sections, dark, size)) }, enabled = sections.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Save", fontSize = 17.sp) }
            }
        }
    }

    @Composable
    private fun Heading(t: String) =
        Text(t.uppercase(), color = Color(0xFF2DD4BF), fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 26.dp, bottom = 6.dp))
}
