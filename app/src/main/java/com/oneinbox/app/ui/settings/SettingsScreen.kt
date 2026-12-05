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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.Settings
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.SwitchRow
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.palette
import kotlinx.coroutines.launch

/*
 * Settings: a short menu of topics (each with its current state), one page per topic, and a search over every
 * setting. The same topics, in the same order and words, are used by One Inbox for Windows.
 */

/** The topics, in menu order. */
private data class Topic(val id: String, val title: String, val icon: ImageVector, val tint: Color, val group: String)

private val topics = listOf(
    Topic("accounts", "Accounts & apps", Icons.Outlined.People, Color(0xFF2DD4BF), "Connections"),
    Topic("sync", "Sync with your PC", Icons.Outlined.Sync, Color(0xFF60A5FA), "Connections"),
    Topic("inbox", "Inbox & sections", Icons.Outlined.Inbox, Color(0xFFA78BFA), "Inbox"),
    Topic("look", "Look", Icons.Outlined.Palette, Color(0xFFF472B6), "Inbox"),
    Topic("rating", "Rating & learning", Icons.Outlined.StarOutline, Color(0xFFFBBF24), "Inbox"),
    Topic("labels", "Categories & labels", Icons.Outlined.Sell, Color(0xFFFB923C), "Inbox"),
    Topic("notifications", "Notifications", Icons.Outlined.NotificationsNone, Color(0xFFF87171), "Phone"),
    Topic("widget", "Home-screen widget", Icons.Outlined.Widgets, Color(0xFF34D399), "Phone"),
    Topic("security", "Security & privacy", Icons.Outlined.Lock, Color(0xFF94A3B8), "Phone"),
    Topic("advanced", "Advanced", Icons.Outlined.Settings, Color(0xFF94A3B8), "More"),
    Topic("about", "About", Icons.Outlined.Info, Color(0xFF94A3B8), "More"),
)

/** One searchable setting: where it lives, what it's called, and (for on/off settings) its switch. */
private class Entry(val key: String, val page: String, val title: String, val sub: String = "", val words: String = "",
                    val on: Boolean? = null, val set: ((Boolean) -> Unit)? = null)

private fun entries(vm: MainViewModel, st: InboxState): List<Entry> {
    val s = st.settings
    fun t(key: String, page: String, title: String, sub: String, on: Boolean, words: String = "", f: (Settings, Boolean) -> Settings) =
        Entry(key, page, title, sub, words, on) { v -> vm.settings { f(it, v) } }
    return listOf(
        Entry("acc.add", "accounts", "Add an app or account", "Outlook, Teams, Gmail, email, Slack, Jira, Confluence, Zoho, WhatsApp…", "connect sign in"),
        Entry("acc.list", "accounts", "Connected accounts", "Signed-in accounts, sign-in problems, remove an account", "outlook gmail teams slack jira zoho email"),
        Entry("acc.notif", "accounts", "Apps read from notifications", "WhatsApp, Viber, Telegram… and notification access", "whatsapp viber telegram signal"),
        Entry("sync.on", "sync", "Sync with your PC", "Google Drive sync with One Inbox for Windows", "drive passphrase windows desktop computer"),
        Entry("inbox.sections", "inbox", "Home screen sections", "Add, rename, reorder or remove sections: Unread, Last days, Snoozed, Waiting on others…", "snoozed snooze waiting custom section"),
        Entry("inbox.days", "inbox", "Recent window", "Length of the “Last ${s.recentDays} days” section", "days last recent"),
        t("inbox.appBar", "inbox", "App shortcut bar", "Unread count per app; tap to filter", s.appBar) { x, v -> x.copy(appBar = v) },
        t("inbox.group", "inbox", "Group conversations", "One row per chat, channel or email thread", s.groupConversations) { x, v -> x.copy(groupConversations = v) },
        t("inbox.byRating", "inbox", "Group by rating", "Important, normal and not important apart", s.groupByRating) { x, v -> x.copy(groupByRating = v) },
        t("inbox.spam", "inbox", "Hide spam", "", s.hideSpam) { x, v -> x.copy(hideSpam = v) },
        t("inbox.keepUnread", "inbox", "Keep unread until I reply", "Otherwise opening a message marks it read", s.keepUnreadUntilReply, "read") { x, v -> x.copy(keepUnreadUntilReply = v) },
        t("inbox.markSource", "inbox", "Also mark read in the original app", "", s.markReadInSourceApp, "read") { x, v -> x.copy(markReadInSourceApp = v) },
        Entry("inbox.swipe", "inbox", "Swipe right / swipe left", "Done, snooze, important, rate, spam or unread", "swipe snooze done"),
        t("inbox.tap", "inbox", "Tap previews in the Message section", "Otherwise a tap opens the reply screen", s.tapPreviews) { x, v -> x.copy(tapPreviews = v) },
        Entry("inbox.followup", "inbox", "Follow-up reminders", "Remind me when nobody answers my reply", "waiting on others reminder snooze"),
        Entry("inbox.week", "inbox", "Work week starts on", "Used for “Start of next week” when snoozing", "snooze sunday monday"),
        Entry("inbox.signature", "inbox", "Email signature", "Added to emails you send", "signature reply"),
        Entry("inbox.names", "inbox", "Your names", "For spotting @mentions", "mention name"),
        Entry("look.design", "look", "Design", "Midnight, Lanes, Mono, Conversations and more", "theme skin color view"),
        Entry("look.mode", "look", "Light or dark", "", "dark light mode night"),
        Entry("look.text", "look", "Text size", "", "font size bigger"),
        t("look.compact", "look", "Compact rows", "Fit more messages on screen", s.compact, "dense") { x, v -> x.copy(compact = v) },
        t("look.rtl", "look", "Right-to-left layout", "For Hebrew and Arabic", s.rtl, "hebrew arabic") { x, v -> x.copy(rtl = v) },
        t("look.full", "look", "Full screen", "Hides Android's Back, Home and Recents buttons", s.fullScreen) { x, v -> x.copy(fullScreen = v) },
        t("rating.auto", "rating", "Auto-rate new messages", "Shown with a dashed tag until you confirm", s.autoRate, "learn") { x, v -> x.copy(autoRate = v) },
        Entry("rating.conf", "rating", "How sure before auto-rating", "", "confidence"),
        t("rating.suggest", "rating", "Suggest ratings, categories and labels", "Shown in the long-press window", s.suggest) { x, v -> x.copy(suggest = v) },
        Entry("rating.vips", "rating", "VIPs", "People who always go on top", "vip people"),
        Entry("rating.rules", "rating", "Rules", "${st.rules.count { it.enabled }} active", "rule"),
        Entry("rating.learned", "rating", "What One Inbox learned", "View, forget or reset", "learning reset"),
        Entry("labels.cat", "labels", "Categories", "${st.user.categories.size} categories", "category"),
        Entry("labels.lab", "labels", "Labels", "${st.user.labels.size} labels", "label tag"),
        Entry("labels.restore", "labels", "Restore categories & labels", "Bring back names still used by messages, rules or learning", "recover"),
        Entry("notif.level", "notifications", "Notify me about", s.notify.label, "alert"),
        t("notif.quiet", "notifications", "Quiet hours", "%02d:00–%02d:00; important and VIP still come through".format(s.quietStart, s.quietEnd), s.quietHours, "night silent") { x, v -> x.copy(quietHours = v) },
        t("notif.digest", "notifications", "Daily digest of low-importance messages", "Instead of one notification each", s.digestOn) { x, v -> x.copy(digestOn = v) },
        t("notif.hide", "notifications", "Hide message text in notifications and the widget", "", s.hidePreviews, "privacy preview") { x, v -> x.copy(hidePreviews = v) },
        t("widget.imp", "widget", "Widget: important messages only", "Otherwise unread count and the top messages", s.widgetImportantOnly) { x, v -> x.copy(widgetImportantOnly = v) },
        t("sec.lock", "security", "App lock", "Fingerprint, face or screen lock to open", s.appLock, "fingerprint face pin password") { x, v -> x.copy(appLock = v) },
        Entry("adv.copy", "advanced", "Copy settings", "Layout, labels and preferences as JSON", "export backup"),
        Entry("about.version", "about", "Version", com.oneinbox.app.BuildConfig.VERSION_NAME, "about"),
    )
}

private fun topicSummary(id: String, st: InboxState, vm: MainViewModel): String {
    val s = st.settings
    return when (id) {
        "accounts" -> "${st.accounts.size} signed in · ${(s.connectedApps + st.user.customApps.map { it.id }).distinct().size} from notifications"
        "sync" -> vm.c.cloud.status.value.let { if (!it.on) "Off" else if (it.lastRun > 0) "On · synced ${fmtTime(it.lastRun)}" else "On" }
        "inbox" -> "${st.user.sections.size} sections · last ${s.recentDays} days"
        "look" -> "${s.theme.label} · ${when (s.mode) { Mode.LIGHT -> "light"; Mode.DARK -> "dark"; Mode.SYSTEM -> "like the phone" }}" + if (s.compact) " · compact" else ""
        "rating" -> (if (s.autoRate) "Auto-rate on" else "Auto-rate off") + " · ${st.rules.count { it.enabled }} rules · ${st.user.vips.size} VIPs"
        "labels" -> "${st.user.categories.size} categories · ${st.user.labels.size} labels"
        "notifications" -> s.notify.label + if (s.quietHours) " · quiet %02d:00–%02d:00".format(s.quietStart, s.quietEnd) else ""
        "widget" -> if (s.widgetImportantOnly) "Important only" else "Unread and top messages"
        "security" -> if (s.appLock) "App lock after ${if (s.lockAfterSeconds == 0) "leaving" else "${s.lockAfterSeconds} s"}" else "App lock off"
        "advanced" -> "Copy settings · data"
        "about" -> "Version ${com.oneinbox.app.BuildConfig.VERSION_NAME}"
        else -> ""
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val ctx = LocalContext.current
    vm.c.cloud.status.collectAsStateWithLifecycle().value
    val listenerOn = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    Page("Settings", "One Inbox version ${com.oneinbox.app.BuildConfig.VERSION_NAME}", onBack = { vm.back() }, scroll = vm.scrollFor("hub")) {
        SearchBox(vm.settingsQuery, "Search settings") { vm.settingsQuery = it }
        if (vm.settingsQuery.isNotBlank()) { SearchResults(vm, st); return@Page }

        // Things that need the user, first.
        st.accounts.filter { it.health == "expired" }.forEach { a ->
            Attention("${Apps.get(a.appId).name} (${a.address}) needs you to sign in again") { vm.go(Screen.SettingsPage("accounts")) }
        }
        if (!listenerOn && st.settings.connectedApps.isNotEmpty()) Attention("Notification access is off — WhatsApp and other apps aren't being read") { vm.go(Screen.SettingsPage("accounts")) }

        topics.groupBy { it.group }.forEach { (group, list) ->
            Label(group)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)) {
                list.forEachIndexed { i, t ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 62.dp).heightIn(min = 1.dp, max = 1.dp).background(p.line))
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { vm.go(Screen.SettingsPage(t.id)) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2), contentAlignment = Alignment.Center) { Icon(t.icon, null, tint = t.tint) }
                        Column(Modifier.weight(1f)) {
                            Text(t.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            if (t.id == "accounts" && st.accounts.isNotEmpty()) Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                (st.accounts.map { it.appId } + st.settings.connectedApps).distinct().take(6).forEach { AppTile(it, 18.dp) }
                                Text("  " + topicSummary(t.id, st, vm), color = p.muted, fontSize = 12.sp)
                            } else Text(topicSummary(t.id, st, vm), color = p.muted, fontSize = 12.sp)
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.muted)
                    }
                }
            }
        }
        Box(Modifier.height(24.dp))
    }
}

@Composable
private fun Attention(text: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x33FBBF24)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Warning, null, tint = Color(0xFFFBBF24))
        Text(text, color = p.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("Fix", color = p.accent, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SearchBox(value: String, hint: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = p.muted) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, "Clear") } })
}

@Composable
private fun SearchResults(vm: MainViewModel, st: InboxState) {
    val p = LocalPalette.current
    val q = vm.settingsQuery.trim().lowercase()
    val hits = entries(vm, st).filter { e ->
        val topic = topics.first { it.id == e.page }.title
        listOf(e.title, e.sub, e.words, topic).any { it.lowercase().contains(q) }
    }
    Label(if (hits.isEmpty()) "No settings match “${vm.settingsQuery.trim()}”" else "${hits.size} result${if (hits.size == 1) "" else "s"}")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)) {
        hits.forEachIndexed { i, e ->
            if (i > 0) Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(p.line))
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { vm.settingsHighlight = e.key; vm.go(Screen.SettingsPage(e.page)) }.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(topics.first { it.id == e.page }.title, color = p.muted, fontSize = 11.sp)
                    Text(e.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (e.sub.isNotBlank()) Text(e.sub, color = p.muted, fontSize = 12.sp)
                }
                // On/off settings change right here.
                val set = e.set
                if (e.on != null && set != null) Switch(e.on, { set(it) })
                else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.muted)
            }
        }
    }
}

/** A setting on a topic page; scrolled to and tinted when opened from a search result. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Item(vm: MainViewModel, key: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val hit = vm.settingsHighlight == key
    val req = remember { BringIntoViewRequester() }
    LaunchedEffect(hit) { if (hit) { kotlinx.coroutines.delay(250); req.bringIntoView(); kotlinx.coroutines.delay(2500); if (vm.settingsHighlight == key) vm.settingsHighlight = null } }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(req).clip(RoundedCornerShape(10.dp))
        .background(if (hit) p.accent.copy(alpha = 0.14f) else Color.Transparent).padding(horizontal = if (hit) 6.dp else 0.dp), content = content)
}

@Composable
fun SettingsPageScreen(vm: MainViewModel, id: String) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = st.settings
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val topic = topics.firstOrNull { it.id == id } ?: topics.first()
    var pending by remember { mutableStateOf<Provider?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        pending?.let { vm.completeSignIn(it, res.data) }; pending = null
    }
    val listenerOn = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    val all = entries(vm, st).associateBy { it.key }
    @Composable fun toggle(key: String) { val e = all.getValue(key); Item(vm, key) { SwitchRow(e.title, e.on == true, e.sub) { v -> e.set?.invoke(v) } } }
    @Composable fun choice(key: String, title: String, sub: String = "", content: @Composable () -> Unit) = Item(vm, key) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub.isNotBlank()) Text(sub, color = p.muted, fontSize = 12.sp)
            Box(Modifier.padding(top = 6.dp)) { content() }
        }
    }
    @Composable fun nav(key: String, title: String, sub: String, button: String = "Open", onClick: () -> Unit) = Item(vm, key) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, color = p.text); Text(sub, color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = onClick) { Text(button) }
        }
    }

    Page(topic.title, onBack = { vm.back() }, scroll = vm.scrollFor(id)) {
        when (id) {
            "accounts" -> {
                Item(vm, "acc.list") {
                    Label("Signed in · full history and replies", top = 0.dp)
                    if (st.accounts.isEmpty()) Text("None yet.", color = p.muted, fontSize = 13.sp)
                    st.accounts.sortedBy { it.source }.forEach { a ->
                        val expired = a.health == "expired"
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppTile(a.appId, 30.dp, warn = expired)
                            Column(Modifier.weight(1f)) {
                                Text(Apps.get(a.appId).name, color = p.text, fontWeight = FontWeight.SemiBold)
                                Text(if (expired) "${a.address} · sign-in expired" else "${a.address} · " + if (a.lastSync > 0) "synced ${fmtTime(a.lastSync)}" else "syncing",
                                    color = if (expired) p.important else p.muted, fontSize = 12.sp)
                            }
                            if (expired) TextButton(onClick = {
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
                }
                Item(vm, "acc.add") {
                    Button(onClick = { vm.go(Screen.AddApp) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Icon(Icons.Outlined.Add, null); Text("  Add an app or account") }
                }
                Item(vm, "acc.notif") {
                    Label("Read from notifications · new messages only")
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Notification access", color = p.text)
                            Text(if (listenerOn) "On" else "Off — needed to read these apps", color = if (listenerOn) p.muted else p.important, fontSize = 12.sp)
                        }
                        TextButton(onClick = { ctx.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text(if (listenerOn) "Manage" else "Turn on") }
                    }
                    val notifApps = (s.connectedApps.map { Apps.get(it) } + st.user.customApps.map { it.toApp() }).distinctBy { it.id }.sortedBy { it.name.lowercase() }
                    ChipFlow {
                        notifApps.take(8).forEach { a ->
                            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(p.surface2).clickable { manage = a.id }.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppTile(a.id, 22.dp); Text(a.name + if (a.id in s.mutedApps) " (paused)" else "", color = p.text, fontSize = 13.sp)
                            }
                        }
                    }
                    nav("acc.choose", "Choose apps", "${notifApps.size} chosen · all apps on this phone, with search", "Open") { vm.go(Screen.NotificationApps) }
                    TextButton(onClick = { vm.refresh() }) { Text(if (vm.syncing) "Checking…" else "Check for new messages now") }
                }
            }
            "sync" -> Item(vm, "sync.on") { PhoneSyncSettings(vm) }
            "inbox" -> {
                Item(vm, "inbox.sections") {
                    Label("Sections on the home screen", top = 0.dp)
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
                }
                choice("inbox.days", "Recent window", "Length of the “Last ${s.recentDays} days” section") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { vm.settings { it.copy(recentDays = (it.recentDays - 1).coerceAtLeast(1)) } }) { Text("−") }
                        Text("  ${s.recentDays} days  ", color = p.text, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { vm.settings { it.copy(recentDays = (it.recentDays + 1).coerceAtMost(30)) } }) { Text("+") }
                    }
                }
                Label("Home screen")
                toggle("inbox.appBar"); toggle("inbox.group"); toggle("inbox.byRating"); toggle("inbox.spam")
                Label("Reading and swiping")
                toggle("inbox.keepUnread"); toggle("inbox.markSource"); toggle("inbox.tap")
                choice("inbox.swipe", "Swipe right") { ChipFlow { SwipeAction.entries.forEach { a -> Pill(a.label, s.swipeRight == a, { vm.settings { it.copy(swipeRight = a) } }) } } }
                choice("inbox.swipe2", "Swipe left") { ChipFlow { SwipeAction.entries.forEach { a -> Pill(a.label, s.swipeLeft == a, { vm.settings { it.copy(swipeLeft = a) } }) } } }
                Label("Replies and follow-ups")
                choice("inbox.followup", "Remind me when nobody answers within", "Tracked in “Waiting on others”") {
                    ChipFlow { listOf(0 to "Off", 1 to "1 day", 2 to "2 days", 3 to "3 days", 7 to "1 week").forEach { (d, l) -> Pill(l, s.followUpDays == d, { vm.settings { it.copy(followUpDays = d) } }) } }
                }
                choice("inbox.week", "Work week starts on", "Used for “Start of next week” when snoozing") {
                    ChipFlow { listOf(7 to "Sunday", 1 to "Monday").forEach { (d, l) -> Pill(l, s.weekStart == d, { vm.settings { it.copy(weekStart = d) } }) } }
                }
                Item(vm, "inbox.signature") {
                    var sig by remember { mutableStateOf(s.signature) }
                    OutlinedTextField(sig, { sig = it; vm.settings { st2 -> st2.copy(signature = it) } }, Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 2, label = { Text("Email signature") })
                }
                Item(vm, "inbox.names") {
                    var names by remember { mutableStateOf(s.myNames) }
                    OutlinedTextField(names, { names = it; vm.settings { st2 -> st2.copy(myNames = it) } }, Modifier.fillMaxWidth().padding(top = 8.dp),
                        singleLine = true, label = { Text("Your names, for spotting @mentions") }, placeholder = { Text("e.g. Avi, Avraham") })
                }
            }
            "look" -> {
                Item(vm, "look.design") {
                    Label("Design · tap one to switch", top = 0.dp)
                    ThemeId.entries.chunked(2).forEach { row ->
                        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { t ->
                                val tp = palette(t, t.nativeDark)
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).border(2.dp, if (s.theme == t) p.accent else p.line, RoundedCornerShape(16.dp))
                                    .clickable { vm.pickTheme(t) }.padding(8.dp)) {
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
                }
                choice("look.mode", "Light or dark") { Segmented(listOf(Mode.LIGHT to "Light", Mode.DARK to "Dark", Mode.SYSTEM to "Like the phone"), s.mode) { m -> vm.settings { it.copy(mode = m) } } }
                choice("look.text", "Text size") { Segmented(listOf(0.9f to "Small", 1f to "Medium", 1.15f to "Large"), s.textScale) { v -> vm.settings { it.copy(textScale = v) } } }
                toggle("look.compact"); toggle("look.rtl"); toggle("look.full")
            }
            "rating" -> {
                toggle("rating.auto")
                choice("rating.conf", "Auto-rate only when One Inbox is", "Very sure = fewer, safer guesses") {
                    ChipFlow { Learner.Confidence.entries.forEach { c -> Pill(c.label, s.confidence == c.key, { vm.settings { it.copy(confidence = c.key) } }) } }
                }
                toggle("rating.suggest")
                Label("People and rules")
                nav("rating.vips", "VIPs", st.user.vips.joinToString().ifBlank { "None yet" }, "Manage") { vm.sheet = Sheet.Vips }
                nav("rating.rules", "Rules", "${st.rules.count { it.enabled }} active · they override learning") { vm.go(Screen.Rules) }
                nav("rating.learned", "What One Inbox learned", "${vm.learned().size} senders, groups, apps and words", "View") { vm.go(Screen.Learned) }
                TextButton(onClick = { if (confirmReset) { vm.resetLearning(); confirmReset = false } else confirmReset = true }) {
                    Text(if (confirmReset) "Tap again to forget everything learned" else "Reset learning", color = p.important)
                }
                var how by remember { mutableStateOf(false) }
                TextButton(onClick = { how = !how }) { Icon(Icons.Outlined.AutoAwesome, null); Text(if (how) "  Hide how learning works" else "  How learning works") }
                if (how) Text(
                    "Each time you rate, categorize or label a message — including swiping it to Important or Spam — One Inbox notes four signals: " +
                        "the sender (strongest), the group or channel, the app, and words in the subject.\n\n" +
                        "When a new message arrives it adds up how you treated earlier messages that share those signals. If one rating clearly leads, " +
                        "the message is auto-rated and gets a dashed tag; the long-press window shows the suggestion and the reason.\n\n" +
                        "Priority: your own rating, then your rules, then learning.",
                    color = p.text, fontSize = 13.sp, lineHeight = 19.sp,
                )
            }
            "labels" -> {
                Item(vm, "labels.cat") { Label("Categories", top = 0.dp); ListEditor(st.user.categories, "New category", vm::addCategory, vm::removeCategory) }
                Item(vm, "labels.lab") { Label("Labels"); ListEditor(st.user.labels, "New label", vm::addLabel, vm::removeLabel) }
                Item(vm, "labels.restore") {
                    TextButton(onClick = {
                        scope.launch {
                            val (c, l) = com.oneinbox.app.cloud.ListRecovery.recover(vm.c.repo)
                            vm.say(if (c + l == 0) "Nothing missing to restore" else "Restored $c categories and $l labels")
                        }
                    }, Modifier.padding(top = 8.dp)) { Text("Restore categories & labels") }
                    Text("Brings back names still used by messages, rules or learning, and from the daily copies of these lists.", color = p.muted, fontSize = 12.sp)
                }
            }
            "notifications" -> {
                Text("Apps read from notifications already alert you themselves. These are for Gmail, Outlook and Teams, snoozes, follow-ups and the digest.", color = p.muted, fontSize = 12.sp)
                choice("notif.level", "Notify me about") { ChipFlow { NotifyLevel.entries.forEach { n -> Pill(n.label, s.notify == n, { vm.settings { it.copy(notify = n) } }) } } }
                toggle("notif.quiet"); toggle("notif.digest")
                if (s.digestOn) choice("notif.digestTime", "Digest time") { ChipFlow { listOf(8, 13, 18).forEach { h -> Pill("%02d:00".format(h), s.digestHour == h, { vm.settings { it.copy(digestHour = h) } }) } } }
                TextButton(onClick = { vm.sheet = Sheet.Digest }) { Text("Preview today's digest") }
                toggle("notif.hide")
            }
            "widget" -> {
                toggle("widget.imp")
                Text("Add it from your home screen: long-press an empty spot › Widgets › One Inbox. Each widget has its own ≡ button for sections, light or dark, and text size.",
                    color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
            "security" -> {
                toggle("sec.lock")
                if (s.appLock) {
                    choice("sec.after", "Lock after leaving One Inbox for") {
                        ChipFlow { listOf(0 to "Immediately", 30 to "30 seconds", 60 to "1 minute", 300 to "5 minutes").forEach { (v, l) -> Pill(l, s.lockAfterSeconds == v, { vm.settings { it.copy(lockAfterSeconds = v) } }) } }
                    }
                    TextButton(onClick = { vm.locked = true }) { Text("Lock now") }
                }
                Text("Messages, passwords, sign-ins and what One Inbox learns stay on this phone. Nothing is sent anywhere except to the services you connect, when you reply or sync.",
                    color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
            }
            "advanced" -> {
                nav("adv.copy", "Copy settings", "Layout, labels and preferences as JSON", "Copy") {
                    vm.exportSettings { json ->
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("One Inbox settings", json))
                        vm.say("Copied")
                    }
                }
            }
            "about" -> {
                Item(vm, "about.version") {
                    Text("One Inbox", color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Version ${com.oneinbox.app.BuildConfig.VERSION_NAME}", color = p.muted)
                    Text("Privacy: https://github.com/markovitsyar-code/OneInbox/blob/main/PRIVACY.md", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        Box(Modifier.height(24.dp))
    }
    manage?.let { a -> com.oneinbox.app.ui.connect.ManageAppSheet(vm, a) { manage = null } }
}

/** The full list of apps read from notifications, with search; the Accounts page shows only a few. */
@Composable
fun NotificationAppsScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    var manage by remember { mutableStateOf<String?>(null) }
    val chosen = (st.settings.connectedApps.map { Apps.get(it) } + st.user.customApps.map { it.toApp() }).distinctBy { it.id }
    val list = chosen.filter { q.isBlank() || it.name.contains(q.trim(), true) }.sortedBy { it.name.lowercase() }
    Page("Apps read from notifications", "${chosen.size} chosen", onBack = { vm.back() }, scroll = vm.scrollFor("notifapps")) {
        SearchBox(q, "Search these apps") { q = it }
        list.forEach { a ->
            val paused = a.id in st.settings.mutedApps
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { manage = a.id }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTile(a.id, 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(a.name, color = p.text)
                    Text(if (paused) "Paused" else if (st.accounts.any { it.appId == a.id }) "Notifications trigger an instant check" else "New messages as they arrive",
                        color = if (paused) p.important else p.muted, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Manage ${a.name}", tint = p.muted)
            }
        }
        if (list.isEmpty()) Text(if (q.isBlank()) "None yet." else "No chosen app matches.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        Button(onClick = { vm.go(Screen.AddApp) }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Icon(Icons.Outlined.Add, null); Text("  Add an app") }
    }
    manage?.let { a -> com.oneinbox.app.ui.connect.ManageAppSheet(vm, a) { manage = null } }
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
