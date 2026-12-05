package com.oneinbox.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.appId
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.domain.Source
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.SectionTitle
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.SwitchRow
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.palette

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = st.settings
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Provider?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf<String?>(null) }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        pending?.let { vm.completeSignIn(it, res.data) }; pending = null
    }
    val listenerOn = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    @Composable fun choice(title: String, sub: String = "", content: @Composable () -> Unit) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub.isNotBlank()) Text(sub, color = p.muted, fontSize = 12.sp)
            Box(Modifier.padding(top = 6.dp)) { content() }
        }
    }

    Page("Settings", "One Inbox version ${com.oneinbox.app.BuildConfig.VERSION_NAME}", onBack = { vm.back() }) {
        // ---------- appearance ----------
        SectionTitle("Appearance")
        Label("View · tap one to switch", top = 4.dp)
        ThemeId.entries.chunked(2).forEach { row ->
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { t ->
                    val tp = palette(t, t.nativeDark)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).border(2.dp, if (s.theme == t) p.accent else p.line, RoundedCornerShape(16.dp))
                            .clickable { vm.pickTheme(t) }.padding(8.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(10.dp)).background(tp.bg).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.width(60.dp).height(9.dp).clip(RoundedCornerShape(3.dp)).background(tp.accent))
                            listOf(1f, 0.8f, 0.62f).forEach { w -> Box(Modifier.fillMaxWidth(w).height(9.dp).clip(RoundedCornerShape(3.dp)).background(if (t == ThemeId.MONO) tp.text else tp.surface2)) }
                        }
                        Text(t.label + if (t == ThemeId.MIDNIGHT) " (default)" else "", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Text(t.description, color = p.muted, fontSize = 11.sp)
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
        Label("Mode")
        Segmented(listOf(Mode.LIGHT to "Light", Mode.DARK to "Dark", Mode.SYSTEM to "System"), s.mode) { m -> vm.settings { it.copy(mode = m) } }
        Label("Text size")
        Segmented(listOf(0.9f to "Small", 1f to "Medium", 1.15f to "Large"), s.textScale) { v -> vm.settings { it.copy(textScale = v) } }
        SwitchRow("Compact rows", s.compact, "Fit more messages on screen") { v -> vm.settings { it.copy(compact = v) } }
        SwitchRow("Right-to-left layout", s.rtl, "For Hebrew and Arabic") { v -> vm.settings { it.copy(rtl = v) } }
        SwitchRow("Full screen", s.fullScreen, "Hides Android's Back, Home and Recents buttons; swipe up from the bottom edge to show them") { v -> vm.settings { it.copy(fullScreen = v) } }

        // ---------- home screen ----------
        SectionTitle("Home screen sections")
        Text("Rename, reorder or remove. On the home screen, drag the bar between sections to resize, tap a title to collapse, or maximize one.", color = p.muted, fontSize = 12.sp)
        st.user.sections.forEachIndexed { i, sec ->
            val fallback = defaultTitle(sec.type, s.recentDays)
            var name by remember(sec.id) { mutableStateOf(sec.title.ifBlank { fallback }) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it; vm.renameSection(sec.id, if (it.trim() == fallback) "" else it) }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(fallback) }, label = { Text(kindLabel(sec.type)) })
                IconButton(onClick = { vm.moveSection(i, -1) }, enabled = i > 0) { Icon(Icons.Outlined.KeyboardArrowUp, "Move up") }
                IconButton(onClick = { vm.moveSection(i, 1) }, enabled = i < st.user.sections.size - 1) { Icon(Icons.Outlined.KeyboardArrowDown, "Move down") }
                IconButton(onClick = { vm.removeSection(sec.id) }) { Icon(Icons.Outlined.Delete, "Remove section") }
            }
        }
        OutlinedButton(onClick = { vm.sheet = Sheet.AddSection }, Modifier.fillMaxWidth().padding(top = 10.dp)) { Icon(Icons.Outlined.Add, null); Text("  Add section") }
        SwitchRow("App shortcut bar", s.appBar, "Unread count per app; tap to filter") { v -> vm.settings { it.copy(appBar = v) } }
        SwitchRow("Group conversations", s.groupConversations, "One row per chat, channel or email thread") { v -> vm.settings { it.copy(groupConversations = v) } }
        SwitchRow("Group by rating", s.groupByRating, "Always on in Priority Lanes") { v -> vm.settings { it.copy(groupByRating = v) } }
        SwitchRow("Hide spam", s.hideSpam) { v -> vm.settings { it.copy(hideSpam = v) } }
        choice("Recent window", "Length of the “Last ${s.recentDays} days” section") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.settings { it.copy(recentDays = (it.recentDays - 1).coerceAtLeast(1)) } }) { Text("−") }
                Text("  ${s.recentDays} days  ", color = p.text, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { vm.settings { it.copy(recentDays = (it.recentDays + 1).coerceAtMost(30)) } }) { Text("+") }
            }
        }

        // ---------- swipe & tap ----------
        SectionTitle("Swipe & tap")
        choice("Swipe right") { ChipFlow { SwipeAction.entries.forEach { a -> Pill(a.label, s.swipeRight == a, { vm.settings { it.copy(swipeRight = a) } }) } } }
        choice("Swipe left") { ChipFlow { SwipeAction.entries.forEach { a -> Pill(a.label, s.swipeLeft == a, { vm.settings { it.copy(swipeLeft = a) } }) } } }
        SwitchRow("Tap previews in the Message section", s.tapPreviews, "Otherwise a tap opens the reply screen") { v -> vm.settings { it.copy(tapPreviews = v) } }
        SwitchRow("Keep unread until I reply", s.keepUnreadUntilReply, "Otherwise opening a message marks it read") { v -> vm.settings { it.copy(keepUnreadUntilReply = v) } }
        SwitchRow("Also mark read in the original app", s.markReadInSourceApp, "Uses the app's own “Mark as read” button when it has one") { v -> vm.settings { it.copy(markReadInSourceApp = v) } }

        SectionTitle("Follow-ups")
        choice("Remind me when nobody answers within", "Default for replies you send; tracked in “Waiting on others”") {
            ChipFlow { listOf(0 to "Off", 1 to "1 day", 2 to "2 days", 3 to "3 days", 7 to "1 week").forEach { (d, l) -> Pill(l, s.followUpDays == d, { vm.settings { it.copy(followUpDays = d) } }) } }
        }
        choice("Work week starts on", "Used for “Start of next week” when snoozing") {
            ChipFlow { listOf(7 to "Sunday", 1 to "Monday").forEach { (d, l) -> Pill(l, s.weekStart == d, { vm.settings { it.copy(weekStart = d) } }) } }
        }

        // ---------- people & rules ----------
        SectionTitle("People & rules")
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("VIPs", color = p.text); Text(st.user.vips.joinToString().ifBlank { "None yet" }, color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = { vm.sheet = Sheet.Vips }) { Text("Manage") }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Rules", color = p.text); Text("${st.rules.count { it.enabled }} active · they override learning", color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = { vm.go(Screen.Rules) }) { Text("Open") }
        }
        var names by remember { mutableStateOf(s.myNames) }
        OutlinedTextField(names, { names = it; vm.settings { st2 -> st2.copy(myNames = it) } }, Modifier.fillMaxWidth().padding(top = 6.dp),
            singleLine = true, label = { Text("Your names, for spotting @mentions") }, placeholder = { Text("e.g. Avi, Avraham") })

        // ---------- smart rating ----------
        SectionTitle("Smart rating")
        SwitchRow("Auto-rate new messages", s.autoRate, "On by default · shown with a dashed tag until you confirm") { v -> vm.settings { it.copy(autoRate = v) } }
        choice("Auto-rate only when the app is", "Very sure = fewer, safer guesses") {
            ChipFlow { Learner.Confidence.entries.forEach { c -> Pill(c.label, s.confidence == c.key, { vm.settings { it.copy(confidence = c.key) } }) } }
        }
        SwitchRow("Suggest ratings, categories and labels", s.suggest, "Shown in the long-press window") { v -> vm.settings { it.copy(suggest = v) } }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("What the app has learned", color = p.text); Text("${vm.learned().size} senders, groups, apps and words", color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = { vm.go(Screen.Learned) }) { Text("View") }
            TextButton(onClick = { if (confirmReset) { vm.resetLearning(); confirmReset = false } else confirmReset = true }) { Text(if (confirmReset) "Tap again" else "Reset", color = p.important) }
        }
        var how by remember { mutableStateOf(false) }
        TextButton(onClick = { how = !how }) { Text(if (how) "Hide how learning works" else "How learning works") }
        if (how) Text(
            "Each time you rate, categorize or label a message — including swiping it to Important or Spam — the app notes four signals: " +
                "the sender (strongest), the group or channel, the app, and words in the subject.\n\n" +
                "When a new message arrives it adds up how you treated earlier messages that share those signals. If one rating clearly leads, " +
                "the message is auto-rated and gets a dashed tag; the long-press window shows the suggestion and the reason.\n\n" +
                "Priority: your own rating, then your rules, then learning. Everything stays on this phone.",
            color = p.text, fontSize = 13.sp, lineHeight = 19.sp,
        )

        // ---------- connections ----------
        SectionTitle("Connections")
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Notification access", color = p.text)
                Text(if (listenerOn) "On — reading WhatsApp, Viber, Slack, Jira and more" else "Off — needed to read apps without a full connection", color = if (listenerOn) p.muted else p.important, fontSize = 12.sp)
            }
            TextButton(onClick = { ctx.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text(if (listenerOn) "Manage" else "Turn on") }
        }
        Button(onClick = { vm.go(Screen.AddApp) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Icon(Icons.Outlined.Add, null); Text("  Add an app or account") }
        Text("Type an app's name — your phone's apps, email providers and known apps are suggested.", color = p.muted, fontSize = 12.sp)

        Label("Connected accounts · full connection")
        st.accounts.sortedBy { it.source }.forEach { a ->
            val appId = a.appId
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTile(appId, 28.dp, warn = a.health == "expired")
                Column(Modifier.weight(1f)) {
                    Text(Apps.get(appId).name, color = p.text)
                    Text("${a.address} · ${if (a.health == "expired") "sign-in expired" else "syncing"}", color = if (a.health == "expired") p.important else p.muted, fontSize = 12.sp)
                }
                if (a.health == "expired") TextButton(onClick = {
                    when (a.source) {
                        "IMAP" -> vm.go(Screen.EmailAccount(fixAccount = a.id))
                        "JIRA", "CONFLUENCE" -> vm.go(Screen.ConnectService("atlassian", a.id))
                        "SLACK" -> vm.go(Screen.ConnectService("slack", a.id))
                        "ZOHO" -> vm.go(Screen.ConnectService("zoho", a.id))
                        else -> {
                            val prov = if (a.source == "GMAIL") Provider.GOOGLE else Provider.MICROSOFT
                            vm.signInIntent(prov)?.let { pending = prov; signIn.launch(it) }
                        }
                    }
                }) { Text("Fix") }
                TextButton(onClick = { vm.signOut(a) }) { Text("Remove") }
            }
        }
        if (st.accounts.isEmpty()) Text("None yet. Email accounts, Microsoft (Outlook + Teams), Jira, Confluence, Slack and Zoho CRM can be connected fully from Add an app or account.", color = p.muted, fontSize = 13.sp)

        Label("Apps read from notifications · tap to manage")
        val notifApps = (st.settings.connectedApps.map { Apps.get(it) } + st.user.customApps.map { it.toApp() }).distinctBy { it.id }.sortedBy { it.name.lowercase() }
        notifApps.forEach { a ->
            val paused = a.id in s.mutedApps
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { manage = a.id }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTile(a.id, 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(a.name, color = p.text)
                    Text(if (paused) "Paused" else if (st.accounts.any { it.appId == a.id }) "Notifications trigger an instant check" else "New messages as they arrive", color = if (paused) p.important else p.muted, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Manage ${a.name}", tint = p.muted)
            }
        }
        if (notifApps.isEmpty()) Text("None yet.", color = p.muted, fontSize = 13.sp)
        Text("Apps read from notifications show only messages that arrive while One Inbox is connected — older history comes only through a full connection.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        TextButton(onClick = { vm.refresh() }) { Text(if (vm.syncing) "Checking…" else "Check for new messages now") }

        // ---------- sync with the Windows app ----------
        SectionTitle("Sync with your PC")
        PhoneSyncSettings(vm)

        // ---------- categories & labels ----------
        SectionTitle("Categories")
        ListEditor(st.user.categories, "New category", vm::addCategory, vm::removeCategory)
        SectionTitle("Labels")
        ListEditor(st.user.labels, "New label", vm::addLabel, vm::removeLabel)

        // ---------- notifications ----------
        SectionTitle("Notifications")
        Text("Apps read from notifications already alert you themselves. These settings are for Gmail, Outlook and Teams, snoozes, follow-ups and the digest.", color = p.muted, fontSize = 12.sp)
        choice("Notify me about") { ChipFlow { NotifyLevel.entries.forEach { n -> Pill(n.label, s.notify == n, { vm.settings { it.copy(notify = n) } }) } } }
        SwitchRow("Quiet hours", s.quietHours, "%02d:00–%02d:00; important and VIP still come through".format(s.quietStart, s.quietEnd)) { v -> vm.settings { it.copy(quietHours = v) } }
        SwitchRow("Daily digest of low-importance messages", s.digestOn, "Instead of one notification each") { v -> vm.settings { it.copy(digestOn = v) } }
        if (s.digestOn) choice("Digest time") { ChipFlow { listOf(8, 13, 18).forEach { h -> Pill("%02d:00".format(h), s.digestHour == h, { vm.settings { it.copy(digestHour = h) } }) } } }
        TextButton(onClick = { vm.sheet = Sheet.Digest }) { Text("Preview today's digest") }
        SwitchRow("Hide message text in notifications and the widget", s.hidePreviews) { v -> vm.settings { it.copy(hidePreviews = v) } }

        SectionTitle("Home-screen widget")
        SwitchRow("Show important messages only", s.widgetImportantOnly, "Otherwise: unread count and the top three") { v -> vm.settings { it.copy(widgetImportantOnly = v) } }
        Text("Add it from your home screen: long-press an empty spot › Widgets › One Inbox.", color = p.muted, fontSize = 12.sp)

        SectionTitle("Security")
        SwitchRow("App lock", s.appLock, "Fingerprint, face or screen lock to open") { v -> vm.settings { it.copy(appLock = v) } }
        if (s.appLock) {
            choice("Lock after leaving One Inbox for") {
                ChipFlow { listOf(0 to "Immediately", 30 to "30 seconds", 60 to "1 minute", 300 to "5 minutes").forEach { (v, l) -> Pill(l, s.lockAfterSeconds == v, { vm.settings { it.copy(lockAfterSeconds = v) } }) } }
            }
            TextButton(onClick = { vm.locked = true }) { Text("Lock now") }
        }

        SectionTitle("Email signature")
        var sig by remember { mutableStateOf(s.signature) }
        OutlinedTextField(sig, { sig = it; vm.settings { st2 -> st2.copy(signature = it) } }, Modifier.fillMaxWidth(), minLines = 2)

        SectionTitle("Data")
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Copy settings", color = p.text); Text("Layout, labels and preferences as JSON", color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = {
                vm.exportSettings { json ->
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("One Inbox settings", json))
                    vm.say("Copied")
                }
            }) { Text("Copy") }
        }
        Text("Messages, passwords, sign-ins and what the app learns stay on this phone. Nothing is sent anywhere except to the services you connect, when you reply or sync.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 24.dp))
    }
    manage?.let { id -> com.oneinbox.app.ui.connect.ManageAppSheet(vm, id) { manage = null } }
}

/** What kind of section it is, shown above its name. */
private fun kindLabel(type: String) = when (type) {
    "unread" -> "Unread messages"; "all" -> "Recent messages"; "body" -> "Message preview"
    "others" -> "Waiting on others"; "snoozed" -> "Snoozed"; else -> "Your filter"
}

private fun defaultTitle(type: String, days: Int) = when (type) {
    "unread" -> "Unread · waiting for reply"; "all" -> "Last $days days"; "body" -> "Message"
    "others" -> "Waiting on others"; "snoozed" -> "Snoozed"; else -> "Custom"
}

@Composable
private fun ListEditor(items: List<String>, hint: String, add: (String) -> Unit, remove: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    ChipFlow { items.forEach { i -> Pill("$i  ✕", false, { remove(i) }) } }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(v, { v = it }, Modifier.weight(1f), singleLine = true, label = { Text(hint) })
        Button(onClick = { add(v); v = "" }) { Text("Add") }
    }
}
