package com.oneinbox.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.FilterDto
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.Settings
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.data.UserData
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.SwitchRow
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.palette
import com.oneinbox.app.winnotify.WindowsNotifications
import kotlinx.coroutines.launch

/*
 * Settings — the same topics, order and words as the phone app: a menu on the left (with search), the chosen
 * topic on the right. Rules and "What One Inbox learned" open as pages; Back returns to the same topic and scroll position.
 */

private data class Topic(val id: String, val title: String, val icon: ImageVector, val tint: Color, val group: String)

private val topics = listOf(
    Topic("accounts", "Accounts & apps", Icons.Outlined.People, Color(0xFF2DD4BF), "Connections"),
    Topic("sync", "Sync with your phone", Icons.Outlined.Sync, Color(0xFF60A5FA), "Connections"),
    Topic("inbox", "Inbox & sections", Icons.Outlined.Inbox, Color(0xFFA78BFA), "Inbox"),
    Topic("look", "Look", Icons.Outlined.Palette, Color(0xFFF472B6), "Inbox"),
    Topic("rating", "Rating & learning", Icons.Outlined.StarOutline, Color(0xFFFBBF24), "Inbox"),
    Topic("labels", "Categories & labels", Icons.Outlined.Sell, Color(0xFFFB923C), "Inbox"),
    Topic("notifications", "Notifications", Icons.Outlined.NotificationsNone, Color(0xFFF87171), "This PC"),
    Topic("security", "Security & privacy", Icons.Outlined.Lock, Color(0xFF94A3B8), "This PC"),
    Topic("advanced", "Advanced", Icons.Outlined.Settings, Color(0xFF94A3B8), "More"),
    Topic("about", "About", Icons.Outlined.Info, Color(0xFF94A3B8), "More"),
)

private class Entry(val key: String, val page: String, val title: String, val sub: String = "", val words: String = "",
                    val on: Boolean? = null, val set: ((Boolean) -> Unit)? = null)

private fun entries(vm: DesktopVm, st: InboxState): List<Entry> {
    val s = st.settings
    fun t(key: String, page: String, title: String, sub: String, on: Boolean, words: String = "", f: (Settings, Boolean) -> Settings) =
        Entry(key, page, title, sub, words, on) { v -> vm.updateSettings { f(it, v) } }
    return listOf(
        Entry("acc.add", "accounts", "Add a connection", "Outlook + Teams, Gmail, email, Slack, Jira, Confluence, Zoho", "connect sign in"),
        Entry("acc.list", "accounts", "Connected accounts", "Signed-in accounts, sign-in problems, remove an account", "outlook gmail teams slack jira zoho email"),
        Entry("acc.notif", "accounts", "Apps read from Windows notifications", "WhatsApp Desktop and others, and notification access", "whatsapp telegram signal notification access"),
        Entry("sync.on", "sync", "Sync with your phone", "Google Drive sync with the phone app", "drive passphrase android mobile"),
        Entry("inbox.sections", "inbox", "Home screen sections", "Add, rename, reorder or remove: Unread, Last days, Snoozed, Waiting on others…", "snoozed snooze waiting custom section"),
        Entry("inbox.days", "inbox", "Recent window", "Length of the “Last ${s.recentDays} days” section", "days last recent"),
        t("inbox.appBar", "inbox", "App shortcut bar", "Unread count per app; click to filter", s.appBar) { x, v -> x.copy(appBar = v) },
        t("inbox.group", "inbox", "Group conversations", "One row per chat, channel or email thread", s.groupConversations) { x, v -> x.copy(groupConversations = v) },
        t("inbox.byRating", "inbox", "Group by rating", "Important, normal and not important apart", s.groupByRating) { x, v -> x.copy(groupByRating = v) },
        t("inbox.spam", "inbox", "Hide spam", "", s.hideSpam) { x, v -> x.copy(hideSpam = v) },
        t("inbox.keepUnread", "inbox", "Keep unread until I reply", "Otherwise opening a message marks it read", s.keepUnreadUntilReply, "read") { x, v -> x.copy(keepUnreadUntilReply = v) },
        t("inbox.markSource", "inbox", "Also mark read in the original app", "", s.markReadInSourceApp, "read") { x, v -> x.copy(markReadInSourceApp = v) },
        Entry("inbox.followup", "inbox", "Follow-up reminders", "Remind me when nobody answers my reply", "waiting on others reminder snooze"),
        Entry("inbox.week", "inbox", "Work week starts on", "Used for “Start of next week” when snoozing", "snooze sunday monday"),
        Entry("inbox.signature", "inbox", "Email signature", "Added to emails you send", "signature reply"),
        Entry("inbox.names", "inbox", "Your names", "For spotting @mentions", "mention name"),
        Entry("look.design", "look", "Design", "Midnight, Lanes, Mono, Conversations and more", "theme skin color view"),
        Entry("look.mode", "look", "Light or dark", "", "dark light mode night"),
        Entry("look.text", "look", "Text size", "", "font size bigger"),
        t("look.compact", "look", "Compact rows", "Fit more messages on screen", s.compact, "dense") { x, v -> x.copy(compact = v) },
        t("look.rtl", "look", "Right-to-left layout", "For Hebrew and Arabic", s.rtl, "hebrew arabic") { x, v -> x.copy(rtl = v) },
        t("rating.auto", "rating", "Auto-rate new messages", "Shown with a dashed tag until you confirm", s.autoRate, "learn") { x, v -> x.copy(autoRate = v) },
        Entry("rating.conf", "rating", "How sure before auto-rating", "", "confidence"),
        t("rating.suggest", "rating", "Suggest ratings, categories and labels", "Shown when you rate a message", s.suggest) { x, v -> x.copy(suggest = v) },
        Entry("rating.vips", "rating", "VIPs", "People who always go on top", "vip people"),
        Entry("rating.rules", "rating", "Rules", "${st.rules.count { it.enabled }} active", "rule"),
        Entry("rating.learned", "rating", "What One Inbox learned", "View, forget or reset", "learning reset"),
        Entry("labels.cat", "labels", "Categories", "${st.user.categories.size} categories", "category"),
        Entry("labels.lab", "labels", "Labels", "${st.user.labels.size} labels", "label tag"),
        Entry("labels.restore", "labels", "Restore categories & labels", "Bring back names still used by messages, rules or learning", "recover"),
        Entry("notif.level", "notifications", "Notify me about", s.notify.label, "alert"),
        t("notif.quiet", "notifications", "Quiet hours", "%02d:00–%02d:00; VIPs still come through".format(s.quietStart, s.quietEnd), s.quietHours, "night silent") { x, v -> x.copy(quietHours = v) },
        Entry("sec.data", "security", "Where your data is kept", "Encrypted for your Windows user on this PC", "privacy password"),
        Entry("adv.apps", "advanced", "Sign-in apps", "Google and Microsoft app IDs", "google microsoft client id secret"),
        Entry("adv.draw", "advanced", "Drawing", "If the window doesn't redraw properly", "graphics display window"),
        Entry("about.version", "about", "Version", APP_VERSION, "about"),
    )
}

private fun summary(id: String, st: InboxState, access: String, cloud: AppGraph.CloudStatus): String {
    val s = st.settings
    return when (id) {
        "accounts" -> "${st.accounts.size} signed in · WhatsApp " + if (access == "Allowed") "on" else "off"
        "sync" -> if (!cloud.on) "Off" else if (cloud.error != null) "Problem" else if (cloud.lastRun > 0) "On · ${fmtTime(cloud.lastRun)}" else "On"
        "inbox" -> "${st.user.sections.count { it.type != "body" }} sections · last ${s.recentDays} days"
        "look" -> s.theme.label + " · " + when (s.mode) { Mode.LIGHT -> "light"; Mode.DARK -> "dark"; Mode.SYSTEM -> "like Windows" }
        "rating" -> (if (s.autoRate) "Auto-rate on" else "Auto-rate off") + " · ${st.rules.count { it.enabled }} rules"
        "labels" -> "${st.user.categories.size} categories · ${st.user.labels.size} labels"
        "notifications" -> s.notify.label
        "security" -> "Data kept encrypted on this PC"
        "advanced" -> "Sign-in apps · drawing"
        "about" -> "Version $APP_VERSION"
        else -> ""
    }
}

@Composable
fun SettingsScreen(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val access by vm.g.windowsNotifications.access.collectAsState()
    val cloud by vm.g.cloud.collectAsState()
    LaunchedEffect(Unit) { vm.g.windowsNotifications.refreshStatus() }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(300.dp).fillMaxHeight().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.page = Page.HOME; vm.settingsQuery = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.text) }
                Text("Settings", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = p.muted)
                Box(Modifier.weight(1f).padding(start = 8.dp)) {
                    if (vm.settingsQuery.isEmpty()) Text("Search settings", color = p.muted, fontSize = 14.sp)
                    BasicTextField(vm.settingsQuery, { vm.settingsQuery = it }, Modifier.fillMaxWidth(), singleLine = true,
                        textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent))
                }
                if (vm.settingsQuery.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear", Modifier.size(16.dp).clickable { vm.settingsQuery = "" }, tint = p.muted)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
                topics.groupBy { it.group }.forEach { (group, list) ->
                    Text(group.uppercase(), color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp))
                    list.forEach { t ->
                        val on = vm.settingsQuery.isBlank() && vm.settingsTopic == t.id
                        val warn = (t.id == "accounts" && st.accounts.any { it.health == "expired" }) || (t.id == "sync" && cloud.on && cloud.error != null)
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) p.surface2 else Color.Transparent)
                            .clickable { vm.settingsQuery = ""; vm.settingsTopic = t.id }.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(t.icon, null, Modifier.size(20.dp), tint = t.tint)
                            Column(Modifier.weight(1f)) {
                                Text(t.title, color = p.text, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                                Text(summary(t.id, st, access, cloud), color = if (warn) p.warn else p.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (warn) Icon(Icons.Outlined.Warning, "Needs attention", Modifier.size(16.dp), tint = p.warn)
                        }
                    }
                }
            }
            Text("One Inbox for Windows $APP_VERSION", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(p.line))
        val key = if (vm.settingsQuery.isNotBlank()) "search" else vm.settingsTopic
        val scroll = vm.scrollFor(key)
        Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 32.dp, vertical = 22.dp)) {
                if (vm.settingsQuery.isNotBlank()) SearchResults(vm, st) else TopicPage(vm, st, vm.settingsTopic)
                Box(Modifier.heightIn(min = 40.dp))
            }
        }
    }
}

@Composable
private fun SearchResults(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val q = vm.settingsQuery.trim().lowercase()
    val hits = entries(vm, st).filter { e -> listOf(e.title, e.sub, e.words, topics.first { it.id == e.page }.title).any { it.lowercase().contains(q) } }
    Text(if (hits.isEmpty()) "No settings match “${vm.settingsQuery.trim()}”" else "${hits.size} result${if (hits.size == 1) "" else "s"}",
        color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).background(p.surface)) {
        hits.forEachIndexed { i, e ->
            if (i > 0) Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(p.line))
            Row(Modifier.fillMaxWidth().clickable { vm.settingsHighlight = e.key; vm.settingsQuery = ""; vm.settingsTopic = e.page }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(topics.first { it.id == e.page }.title, color = p.muted, fontSize = 11.sp)
                    Text(e.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (e.sub.isNotBlank()) Text(e.sub, color = p.muted, fontSize = 12.sp)
                }
                val set = e.set
                if (e.on != null && set != null) Switch(e.on, { set(it) })
                else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.muted)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Item(vm: DesktopVm, key: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val hit = vm.settingsHighlight == key
    val req = remember { BringIntoViewRequester() }
    LaunchedEffect(hit) { if (hit) { kotlinx.coroutines.delay(200); req.bringIntoView(); kotlinx.coroutines.delay(2500); if (vm.settingsHighlight == key) vm.settingsHighlight = null } }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(req).clip(RoundedCornerShape(10.dp))
        .background(if (hit) p.accent.copy(alpha = 0.14f) else Color.Transparent).padding(horizontal = if (hit) 8.dp else 0.dp), content = content)
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Text(title.uppercase(), color = p.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(horizontal = 16.dp, vertical = 8.dp), content = content)
}

@Composable
private fun TopicPage(vm: DesktopVm, st: InboxState, id: String) {
    val p = LocalPalette.current
    val s = st.settings
    val scope = rememberCoroutineScope()
    val topic = topics.firstOrNull { it.id == id } ?: topics.first()
    val all = entries(vm, st).associateBy { it.key }
    @Composable fun toggle(key: String) { val e = all.getValue(key); Item(vm, key) { SwitchRow(e.title, e.on == true, e.sub) { v -> e.set?.invoke(v) } } }
    @Composable fun choice(key: String, title: String, sub: String = "", content: @Composable () -> Unit) = Item(vm, key) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub.isNotBlank()) Text(sub, color = p.muted, fontSize = 12.sp)
            Box(Modifier.padding(top = 6.dp)) { content() }
        }
    }
    @Composable fun nav(key: String, title: String, sub: String, button: String, onClick: () -> Unit) = Item(vm, key) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, color = p.text); Text(sub, color = p.muted, fontSize = 12.sp) }
            TextButton(onClick = onClick) { Text(button) }
        }
    }
    Text(topic.title, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)

    when (id) {
        "accounts" -> {
            Group("Signed in · full history and replies") {
                Item(vm, "acc.list") {
                    if (st.accounts.isEmpty()) Text("Nothing connected yet.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                    st.accounts.sortedBy { it.source }.forEach { a ->
                        val expired = a.health == "expired"
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppTile(a.appId, 32.dp, warn = expired)
                            Column(Modifier.weight(1f)) {
                                Text(Apps.get(a.appId).name, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(if (expired) "${a.address} · sign-in expired" else "${a.address} · " + if (a.lastSync > 0) "synced ${fmtTime(a.lastSync)}" else "waiting for first sync",
                                    color = if (expired) p.warn else p.muted, fontSize = 12.sp)
                            }
                            if (expired) TextButton(onClick = { vm.dialog = Dialog.Connect(reconnectKind(a.source)) }) { Text("Sign in again") }
                            TextButton(onClick = { scope.launch { vm.g.auth.signOut(a); vm.say("${a.address} removed") } }) { Text("Remove") }
                        }
                    }
                }
                Item(vm, "acc.add") {
                    var menu by remember { mutableStateOf(false) }
                    Box(Modifier.padding(vertical = 6.dp)) {
                        Button(onClick = { menu = true }) { Icon(Icons.Outlined.Add, null); Text("  Add a connection") }
                        DropdownMenu(menu, { menu = false }) {
                            listOf("microsoft" to "Outlook + Teams", "google" to "Gmail", "imap" to "Other email (address and password)",
                                "atlassian" to "Jira + Confluence", "slack" to "Slack", "zoho" to "Zoho CRM").forEach { (k, l) ->
                                DropdownMenuItem(text = { Text(l) }, onClick = { menu = false; vm.dialog = Dialog.Connect(k) })
                            }
                        }
                    }
                }
            }
            Group("Read from Windows notifications · new messages only") { Item(vm, "acc.notif") { WindowsNotificationsSection(vm, st) } }
        }
        "sync" -> Group("Google Drive") { Item(vm, "sync.on") { CloudSection(vm) } }
        "inbox" -> {
            Group("Sections on the home screen") {
                Item(vm, "inbox.sections") { SectionsEditor(vm, st) }
                choice("inbox.days", "Recent window", "Length of the “Last ${s.recentDays} days” section") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { vm.updateSettings { it.copy(recentDays = (it.recentDays - 1).coerceAtLeast(1)) } }) { Text("−") }
                        Text("  ${s.recentDays} days  ", color = p.text, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { vm.updateSettings { it.copy(recentDays = (it.recentDays + 1).coerceAtMost(30)) } }) { Text("+") }
                    }
                }
            }
            Group("Home screen") { toggle("inbox.appBar"); toggle("inbox.group"); toggle("inbox.byRating"); toggle("inbox.spam") }
            Group("Reading") { toggle("inbox.keepUnread"); toggle("inbox.markSource") }
            Group("Replies and follow-ups") {
                choice("inbox.followup", "Remind me when nobody answers within", "Tracked in “Waiting on others”") {
                    ChipFlow { listOf(0 to "Off", 1 to "1 day", 2 to "2 days", 3 to "3 days", 7 to "1 week").forEach { (d, l) -> Pill(l, s.followUpDays == d, { vm.updateSettings { it.copy(followUpDays = d) } }) } }
                }
                choice("inbox.week", "Work week starts on", "Used for “Start of next week” when snoozing") {
                    ChipFlow { listOf(7 to "Sunday", 1 to "Monday").forEach { (d, l) -> Pill(l, s.weekStart == d, { vm.updateSettings { it.copy(weekStart = d) } }) } }
                }
                Item(vm, "inbox.signature") {
                    var sig by remember { mutableStateOf(s.signature) }
                    OutlinedTextField(sig, { sig = it; vm.updateSettings { x -> x.copy(signature = it) } }, Modifier.fillMaxWidth().padding(vertical = 8.dp), minLines = 2, label = { Text("Email signature") })
                }
                Item(vm, "inbox.names") {
                    var names by remember { mutableStateOf(s.myNames) }
                    OutlinedTextField(names, { names = it; vm.updateSettings { x -> x.copy(myNames = it) } }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        singleLine = true, label = { Text("Your names, for spotting @mentions") }, placeholder = { Text("e.g. Avi, Avraham") })
                }
            }
        }
        "look" -> Group("Design") {
            Item(vm, "look.design") {
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeId.entries.forEach { t ->
                        val tp = palette(t, t.nativeDark)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).border(2.dp, if (s.theme == t) p.accent else p.line, RoundedCornerShape(12.dp))
                            .clickable { vm.updateSettings { it.copy(theme = t, mode = if (t.nativeDark) Mode.DARK else it.mode) } }.padding(8.dp)) {
                            Column(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(8.dp)).background(tp.bg).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.fillMaxWidth(0.6f).heightIn(min = 7.dp, max = 7.dp).clip(RoundedCornerShape(3.dp)).background(tp.accent))
                                listOf(1f, 0.8f, 0.6f).forEach { w -> Box(Modifier.fillMaxWidth(w).heightIn(min = 7.dp, max = 7.dp).clip(RoundedCornerShape(3.dp)).background(if (t == ThemeId.MONO) tp.text else tp.surface2)) }
                            }
                            Text(t.label, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                            Text(t.description, color = p.muted, fontSize = 10.sp, maxLines = 2)
                        }
                    }
                }
            }
            choice("look.mode", "Light or dark") { Segmented(listOf(Mode.LIGHT to "Light", Mode.DARK to "Dark", Mode.SYSTEM to "Like Windows"), s.mode) { m -> vm.updateSettings { it.copy(mode = m) } } }
            choice("look.text", "Text size") { Segmented(listOf(0.9f to "Small", 1f to "Medium", 1.15f to "Large"), s.textScale) { v -> vm.updateSettings { it.copy(textScale = v) } } }
            toggle("look.compact"); toggle("look.rtl")
        }
        "rating" -> {
            Group("Automatic rating") {
                toggle("rating.auto")
                choice("rating.conf", "Auto-rate only when One Inbox is", "Very sure = fewer, safer guesses") {
                    ChipFlow { Learner.Confidence.entries.forEach { c -> Pill(c.label, s.confidence == c.key, { vm.updateSettings { it.copy(confidence = c.key) } }) } }
                }
                toggle("rating.suggest")
            }
            Group("People and rules") {
                Item(vm, "rating.vips") {
                    Text("VIPs", color = p.text, modifier = Modifier.padding(top = 8.dp))
                    Text("Always on top. Add one from a message: Rate & label › VIP.", color = p.muted, fontSize = 12.sp)
                    Box(Modifier.padding(vertical = 6.dp)) { ChipFlow { st.user.vips.sorted().forEach { v -> Pill("$v  ✕", false, { vm.repo.toggleVip(v) }) } } }
                    if (st.user.vips.isEmpty()) Text("None yet", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
                nav("rating.rules", "Rules", "${st.rules.count { it.enabled }} active · they override learning", "Open") { vm.page = Page.RULES }
                nav("rating.learned", "What One Inbox learned", "${vm.repo.learnedSnapshot().size} senders, groups, apps and words", "View") { vm.page = Page.LEARNED }
            }
        }
        "labels" -> {
            Group("Categories") { Item(vm, "labels.cat") { ListEditor(st.user.categories, "", { c -> vm.addCategory(c) }) { c -> vm.updateUser { it.copy(categories = it.categories - c) } } } }
            Group("Labels") { Item(vm, "labels.lab") { ListEditor(st.user.labels, "#", { l -> vm.addLabel(l) }) { l -> vm.updateUser { it.copy(labels = it.labels - l) } } } }
            Item(vm, "labels.restore") {
                TextButton(onClick = {
                    scope.launch {
                        val (c, l) = com.oneinbox.app.cloud.ListRecovery.recover(vm.repo)
                        vm.say(if (c + l == 0) "Nothing missing to restore" else "Restored $c categories and $l labels")
                    }
                }, Modifier.padding(top = 8.dp)) { Text("Restore categories & labels") }
                Text("Brings back names still used by messages, rules or learning, and from the daily copies of these lists.", color = p.muted, fontSize = 12.sp)
            }
        }
        "notifications" -> Group("Windows notifications from One Inbox") {
            choice("notif.level", "Notify me about") { ChipFlow { NotifyLevel.entries.forEach { n -> Pill(n.label, s.notify == n, { vm.updateSettings { it.copy(notify = n) } }) } } }
            toggle("notif.quiet")
        }
        "security" -> Group("Your data") {
            Item(vm, "sec.data") {
                Text("Messages and settings are kept in ${vm.g.dir.absolutePath}. Passwords and sign-ins are encrypted with Windows data protection: only your Windows user on this PC can read them. " +
                    "Upgrades keep them; uninstalling One Inbox removes them.", color = p.text, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
        "advanced" -> {
            Group("Sign-in apps") {
                Item(vm, "adv.apps") {
                    Text("The Google and Microsoft apps you made for One Inbox (the same ones as the phone). Change them only if you made new ones.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.dialog = Dialog.Connect("google") }) { Text("Google app" + if (vm.g.auth.isGoogleConfigured) " ✓" else "") }
                        OutlinedButton(onClick = { vm.dialog = Dialog.Connect("microsoft") }) { Text("Microsoft app" + if (vm.g.auth.isMicrosoftConfigured) " ✓" else "") }
                    }
                }
            }
            Group("Drawing") {
                Item(vm, "adv.draw") {
                    var render by remember { mutableStateOf(vm.repo.kv("ui.render") ?: "standard") }
                    Text("If the window doesn't redraw properly. Restart One Inbox after changing.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    Box(Modifier.padding(vertical = 8.dp)) {
                        Segmented(listOf("standard" to "Standard", "opengl" to "Compatible", "software" to "Safe (slower)"), render) { r -> render = r; vm.repo.putKv("ui.render", r) }
                    }
                }
            }
        }
        "about" -> Group("One Inbox for Windows") {
            Item(vm, "about.version") {
                Text("Version $APP_VERSION", color = p.text, modifier = Modifier.padding(top = 8.dp))
                Text("Privacy: https://github.com/markovitsyar-code/OneInbox/blob/main/PRIVACY.md", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

/** Same as the phone: rename, reorder, remove and add sections. ("Message" is the reading pane here.) */
@Composable
private fun SectionsEditor(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val list = st.user.sections.filter { it.type != "body" }
    list.forEachIndexed { i, sec ->
        val fallback = sectionTitle(sec.copy(title = ""), st)
        var name by remember(sec.id) { mutableStateOf(sec.title.ifBlank { fallback }) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it; vm.saveSection(sec.copy(title = if (it.trim() == fallback) "" else it)) }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text(fallback) }, label = { Text(kindLabel(sec.type)) })
            IconButton(onClick = { vm.dialog = Dialog.EditFilter(sec.id) }) { Icon(Icons.Outlined.FilterList, "Filter this section", tint = p.muted) }
            IconButton(onClick = { vm.moveSection(sec.id, -1) }, enabled = i > 0) { Icon(Icons.Outlined.KeyboardArrowUp, "Move up") }
            IconButton(onClick = { vm.moveSection(sec.id, 1) }, enabled = i < list.size - 1) { Icon(Icons.Outlined.KeyboardArrowDown, "Move down") }
            IconButton(onClick = { vm.removeSection(sec.id) }) { Icon(Icons.Outlined.Delete, "Remove section") }
        }
    }
    var menu by remember { mutableStateOf(false) }
    val has = { t: String -> st.user.sections.any { it.type == t } }
    fun add(type: String, title: String = "", f: Filter = Filter()) {
        menu = false
        val id = if (type == "custom") java.util.UUID.randomUUID().toString() else type
        vm.saveSection(SectionDto(id, type, title, if (type == "unread") 3f else 2f, false, if (type == "unread" || type == "custom") "importance" else "date", FilterDto.from(f)))
        vm.say("Section added to your home screen")
    }
    Box(Modifier.padding(vertical = 10.dp)) {
        OutlinedButton(onClick = { menu = true }) { Icon(Icons.Outlined.Add, null); Text("  Add section") }
        DropdownMenu(menu, { menu = false }) {
            if (!has("unread")) DropdownMenuItem(text = { Text("Unread · waiting for reply") }, onClick = { add("unread") })
            if (!has("all")) DropdownMenuItem(text = { Text("Last ${st.settings.recentDays} days") }, onClick = { add("all") })
            if (!has("others")) DropdownMenuItem(text = { Text("Waiting on others") }, onClick = { add("others") })
            if (!has("snoozed")) DropdownMenuItem(text = { Text("Snoozed") }, onClick = { add("snoozed") })
            DropdownMenuItem(text = { Text("Important only") }, onClick = { add("custom", "Important only", Filter(ratings = setOf("important"))) })
            DropdownMenuItem(text = { Text("Mentions me") }, onClick = { add("custom", "Mentions me", Filter(mention = true)) })
            DropdownMenuItem(text = { Text("Work chat (Teams and Slack)") }, onClick = { add("custom", "Work chat", Filter(apps = setOf("teams", "slack"))) })
            DropdownMenuItem(text = { Text("From filters…") }, onClick = { menu = false; vm.dialog = Dialog.EditSection(null) })
            DropdownMenuItem(text = { Text("Restore default layout") }, onClick = { menu = false; vm.updateUser { it.copy(sections = UserData.defaultSections()) } })
        }
    }
}

private fun kindLabel(type: String) = when (type) {
    "unread" -> "Unread messages"; "all" -> "Recent messages"; "others" -> "Waiting on others"; "snoozed" -> "Snoozed"; else -> "Your filter"
}

private fun reconnectKind(source: String) = when (source) {
    "GMAIL" -> "google"; "OUTLOOK", "TEAMS" -> "microsoft"; "JIRA", "CONFLUENCE" -> "atlassian"; "SLACK" -> "slack"; "ZOHO" -> "zoho"; else -> "imap"
}

@Composable
private fun ListEditor(items: List<String>, prefix: String, add: (String) -> Unit, remove: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Box(Modifier.padding(top = 8.dp)) { ChipFlow { items.forEach { v -> Pill("$prefix$v  ✕", false, { remove(v) }) } } }
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.width(300.dp).onEnter { if (text.isNotBlank()) { add(text.trim()); text = "" } }, singleLine = true, placeholder = { Text("Add new") })
        Button(onClick = { if (text.isNotBlank()) { add(text.trim()); text = "" } }) { Text("Add") }
    }
}

@Composable
private fun WindowsNotificationsSection(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val wn = vm.g.windowsNotifications
    val access by wn.access.collectAsState()
    val seen by wn.seenApps.collectAsState()
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Notification access", color = p.text, fontSize = 15.sp)
            Text(when (access) {
                "Allowed" -> "On — reading new messages from the Windows notification center"
                "Unavailable" -> "Available when One Inbox is installed from its package"
                else -> "Off — set it up to see WhatsApp Desktop messages here"
            }, color = if (access == "Allowed") p.muted else p.warn, fontSize = 12.sp)
        }
        if (access != "Allowed" && access != "Unavailable") Button(onClick = { vm.dialog = Dialog.WindowsSetup }) { Text("Set up") }
    }
    val read = WindowsNotifications.readApps(st.settings.connectedApps)
    val candidates = (listOf("whatsapp", "telegram", "signal", "messenger", "discord") + seen.mapNotNull { WindowsNotifications.appIdFor(it) } + read).distinct()
    Text("Apps to read", color = p.text, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
    Box(Modifier.padding(vertical = 8.dp)) {
        ChipFlow {
            candidates.forEach { id ->
                val full = st.accounts.any { it.appId == id }
                Pill(Apps.get(id).name + if (full) " (signed in)" else "", id in read && !full, {
                    vm.updateSettings { s -> s.copy(connectedApps = if (id in read) read - id else read + id) }
                })
            }
        }
    }
    Text("Apps you're signed in to (Outlook, Teams, Gmail, Slack…) come in through their connection, not their notifications.",
        color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun CloudSection(vm: DesktopVm) {
    val p = LocalPalette.current
    val c by vm.g.cloud.collectAsState()
    val scope = rememberCoroutineScope()
    var newPass by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf(false) }
    if (!c.on) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Off. Turn it on to see the same done, snoozed, rated and labeled messages — and WhatsApp messages — on the phone and the PC.",
                color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Button(onClick = { vm.dialog = Dialog.CloudSetup }) { Text("Turn on") }
        }
        return
    }
    Text("On · ${vm.g.syncAccount()}", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
    Text(when {
        c.running -> "Syncing…"
        c.error != null -> c.error.orEmpty()
        c.lastRun > 0 -> "Last synced ${fmtTime(c.lastRun)}" + if (c.devices.isNotEmpty()) " · with ${c.devices.joinToString()}" else " · no other device yet"
        else -> "Waiting for the first sync"
    }, color = if (c.error != null) p.warn else p.muted, fontSize = 13.sp)
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { scope.launch { vm.g.cloudNow() } }) { Text("Sync now") }
        OutlinedButton(onClick = { changing = !changing }) { Text("Change passphrase") }
        TextButton(onClick = { scope.launch { vm.g.turnOffCloud(false); vm.say("Sync turned off") } }) { Text("Turn off") }
        TextButton(onClick = { scope.launch { vm.g.turnOffCloud(true); vm.say("Sync off — synced data removed from Google Drive") } }) { Text("Turn off and remove synced data") }
    }
    if (changing) Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(newPass, { newPass = it }, Modifier.width(300.dp), singleLine = true, label = { Text("New passphrase (same on the phone)") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Button(onClick = { if (newPass.length >= 8) { vm.g.changePassphrase(newPass); changing = false; newPass = ""; vm.say("Passphrase changed — change it on the phone too") } else vm.say("At least 8 characters") }) { Text("Save") }
    }
}

// ---------------- rules and learning (Back returns to the same place in Settings) ----------------

@Composable
fun DeskPage(title: String, subtitle: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.text) }
            Column {
                Text(title, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, color = p.muted, fontSize = 12.sp)
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(p.line))
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = 28.dp, vertical = 16.dp), content = content)
        }
    }
}

@Composable
fun RulesScreen(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    DeskPage("Rules", "Made from “Always do this for messages from…”", { vm.page = Page.SETTINGS }) {
        if (st.rules.isEmpty()) Text("No rules yet. Right-click a message › Rate, categorize & label › “Always do this…”.", color = p.muted)
        st.rules.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(st.brain.ruleText(r), color = if (r.enabled) p.text else p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(r.enabled, { vm.repo.setRuleEnabled(r.id, it) })
                IconButton(onClick = { vm.repo.deleteRule(r.id) }) { Icon(Icons.Outlined.Close, "Delete rule", tint = p.muted) }
            }
        }
    }
}

@Composable
fun LearnedScreen(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val signals = remember(version, st) { vm.repo.learnedSnapshot().entries.sortedByDescending { it.value.total }.take(200) }
    DeskPage("What One Inbox learned", "From how you rate, categorize and label", { vm.page = Page.SETTINGS }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.repo.resetLearning(); version++; vm.say("Learning reset") }) { Text("Forget everything") }
        }
        if (signals.isEmpty()) Text("Nothing yet.", color = p.muted, modifier = Modifier.padding(top = 10.dp))
        signals.forEach { (key, sig) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(key.substringAfter(':').ifBlank { key }, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text((sig.ratings.map { "${it.key} ×${it.value}" } + sig.categories.map { "${it.key} ×${it.value}" } + sig.labels.map { "#${it.key} ×${it.value}" }).joinToString(" · "),
                        color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { vm.repo.forgetSignal(key); version++ }) { Text("Forget") }
            }
        }
    }
}
