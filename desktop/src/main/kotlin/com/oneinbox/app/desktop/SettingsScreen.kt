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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.Mode
import com.oneinbox.app.data.NotifyLevel
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.data.UserData
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.SwitchRow
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import com.oneinbox.app.ui.theme.palette
import com.oneinbox.app.winnotify.WindowsNotifications
import kotlinx.coroutines.launch

/** A full-window page with a back arrow and a centered, scrolling column. */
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
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Text(title, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(horizontal = 16.dp, vertical = 10.dp), content = content)
}

@Composable
fun SettingsScreen(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val s = st.settings
    val scope = rememberCoroutineScope()
    DeskPage("Settings", "One Inbox for Windows version $APP_VERSION", { vm.page = Page.HOME }) {
        // ---- Look ----
        Card("Design") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeId.entries.forEach { t ->
                    val tp = palette(t, if (s.mode == Mode.LIGHT) false else if (s.mode == Mode.DARK) true else p.dark)
                    val on = s.theme == t
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).border(if (on) 2.dp else 1.dp, if (on) p.accent else p.line, RoundedCornerShape(12.dp))
                        .clickable { vm.updateSettings { it.copy(theme = t, mode = if (t.nativeDark) Mode.DARK else it.mode) } }.padding(8.dp)) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(8.dp)).background(tp.bg).padding(6.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.fillMaxWidth(0.7f).heightIn(min = 6.dp, max = 6.dp).clip(RoundedCornerShape(3.dp)).background(tp.text))
                                Box(Modifier.fillMaxWidth().heightIn(min = 14.dp, max = 14.dp).clip(RoundedCornerShape(4.dp)).background(tp.surface))
                                Box(Modifier.fillMaxWidth(0.4f).heightIn(min = 6.dp, max = 6.dp).clip(RoundedCornerShape(3.dp)).background(tp.accent))
                            }
                        }
                        Text(t.label, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text(t.description, color = p.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Label("Light or dark")
            Segmented(listOf(Mode.LIGHT to "Light", Mode.DARK to "Dark", Mode.SYSTEM to "Like Windows"), s.mode) { m -> vm.updateSettings { it.copy(mode = m) } }
            Label("Text size: ${(s.textScale * 100).toInt()}%")
            Slider(s.textScale, { v -> vm.updateSettings { it.copy(textScale = (v * 20).toInt() / 20f) } }, valueRange = 0.85f..1.4f)
            SwitchRow("Compact rows", s.compact) { v -> vm.updateSettings { it.copy(compact = v) } }
            SwitchRow("App bar (filter by app at the top)", s.appBar) { v -> vm.updateSettings { it.copy(appBar = v) } }
            SwitchRow("Group by rating", s.groupByRating) { v -> vm.updateSettings { it.copy(groupByRating = v) } }
            SwitchRow("Right-to-left layout", s.rtl) { v -> vm.updateSettings { it.copy(rtl = v) } }
        }

        // ---- Accounts and apps ----
        Card("Accounts") {
            if (st.accounts.isEmpty()) Text("Nothing connected yet.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            st.accounts.sortedBy { it.source }.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppTile(a.appId, 32.dp, warn = a.health == "expired")
                    Column(Modifier.weight(1f)) {
                        Text("${Apps.get(a.appId).name} · ${a.address}", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (a.health == "expired") "Sign-in expired — reconnect" else if (a.lastSync > 0) "Synced ${fmtTime(a.lastSync)}" else "Waiting for first sync",
                            color = if (a.health == "expired") p.warn else p.muted, fontSize = 12.sp)
                    }
                    if (a.health == "expired") TextButton(onClick = { vm.dialog = Dialog.Connect(reconnectKind(a.source)) }) { Text("Reconnect") }
                    TextButton(onClick = { scope.launch { vm.g.auth.signOut(a); vm.say("${a.address} removed") } }) { Text("Remove") }
                }
            }
            Label("Connect")
            ChipFlow {
                Pill("Outlook + Teams", false, { vm.dialog = Dialog.Connect("microsoft") })
                Pill("Gmail", false, { vm.dialog = Dialog.Connect("google") })
                Pill("Other email", false, { vm.dialog = Dialog.Connect("imap") })
                Pill("Jira + Confluence", false, { vm.dialog = Dialog.Connect("atlassian") })
                Pill("Slack", false, { vm.dialog = Dialog.Connect("slack") })
                Pill("Zoho CRM", false, { vm.dialog = Dialog.Connect("zoho") })
            }
        }

        WindowsNotificationsCard(vm, st)
        CloudCard(vm)

        // ---- Inbox behaviour ----
        Card("Inbox") {
            SwitchRow("Keep messages unread until I reply or mark done", s.keepUnreadUntilReply, "Off: opening a message marks it read") { v -> vm.updateSettings { it.copy(keepUnreadUntilReply = v) } }
            SwitchRow("Group conversations", s.groupConversations) { v -> vm.updateSettings { it.copy(groupConversations = v) } }
            SwitchRow("Hide spam", s.hideSpam) { v -> vm.updateSettings { it.copy(hideSpam = v) } }
            SwitchRow("Also mark read in the original app", s.markReadInSourceApp) { v -> vm.updateSettings { it.copy(markReadInSourceApp = v) } }
            Label("“Last N days” section: ${s.recentDays} days")
            Slider(s.recentDays.toFloat(), { v -> vm.updateSettings { it.copy(recentDays = v.toInt()) } }, valueRange = 1f..30f)
            Label("Follow-up reminder after replying")
            Segmented(listOf(0 to "Off", 1 to "1 day", 3 to "3 days", 7 to "7 days"), s.followUpDays) { d -> vm.updateSettings { it.copy(followUpDays = d) } }
            Label("Week starts on")
            Segmented(listOf(7 to "Sunday", 1 to "Monday", 6 to "Saturday"), s.weekStart) { d -> vm.updateSettings { it.copy(weekStart = d) } }
            Label("Email signature")
            var sig by remember { mutableStateOf(s.signature) }
            OutlinedTextField(sig, { sig = it; vm.updateSettings { st0 -> st0.copy(signature = it) } }, Modifier.fillMaxWidth(), minLines = 2)
            Label("My names (to find @mentions)")
            var names by remember { mutableStateOf(s.myNames) }
            OutlinedTextField(names, { names = it; vm.updateSettings { st0 -> st0.copy(myNames = it) } }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("e.g. Yaron, Yaron M") })
        }

        // ---- Learning ----
        Card("Rating and learning") {
            SwitchRow("Auto-rate new messages from what One Inbox learned", s.autoRate) { v -> vm.updateSettings { it.copy(autoRate = v) } }
            SwitchRow("Show suggestions when rating", s.suggest) { v -> vm.updateSettings { it.copy(suggest = v) } }
            Label("How sure before auto-rating")
            Segmented(Learner.Confidence.entries.map { it.key to it.label }, s.confidence) { c -> vm.updateSettings { it.copy(confidence = c) } }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.page = Page.RULES }) { Text("Rules (${st.rules.size})") }
                OutlinedButton(onClick = { vm.page = Page.LEARNED }) { Text("What One Inbox learned") }
            }
        }

        // ---- Sections, categories, labels ----
        Card("Sections") {
            st.user.sections.filter { it.type != "body" }.forEachIndexed { i, sec ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sectionTitle(sec, st), color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.moveSection(sec.id, -1) }, enabled = i > 0) { Text("Up") }
                    TextButton(onClick = { vm.dialog = Dialog.EditSection(sec.id) }) { Text("Edit") }
                    TextButton(onClick = { vm.removeSection(sec.id) }) { Text("Remove") }
                }
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.dialog = Dialog.EditSection(null) }) { Text("Add a custom section") }
                val missing = listOf("unread", "all", "others", "snoozed").filter { t -> st.user.sections.none { it.type == t } }
                missing.forEach { t -> OutlinedButton(onClick = { vm.saveSection(SectionDto(t, t)) }) { Text("Add " + sectionTitle(SectionDto(t, t), st)) } }
                TextButton(onClick = { vm.updateUser { it.copy(sections = UserData.defaultSections()) } }) { Text("Reset") }
            }
        }
        Card("Categories and labels") {
            ListEditor("Categories", st.user.categories, "", { c -> vm.addCategory(c) }) { c -> vm.updateUser { it.copy(categories = it.categories - c) } }
            ListEditor("Labels", st.user.labels, "#", { l -> vm.addLabel(l) }) { l -> vm.updateUser { it.copy(labels = it.labels - l) } }
            val scope2 = rememberCoroutineScope()
            TextButton(onClick = {
                scope2.launch {
                    val (c, l) = com.oneinbox.app.cloud.ListRecovery.recover(vm.repo)
                    vm.say(if (c + l == 0) "Nothing missing to restore" else "Restored $c categories and $l labels")
                }
            }, Modifier.padding(top = 6.dp)) { Text("Restore categories & labels") }
        }

        // ---- Notifications ----
        Card("Windows notifications from One Inbox") {
            Segmented(NotifyLevel.entries.map { it to it.label }, s.notify) { n -> vm.updateSettings { it.copy(notify = n) } }
            SwitchRow("Quiet hours ${s.quietStart}:00–${s.quietEnd}:00 (VIPs still come through)", s.quietHours) { v -> vm.updateSettings { it.copy(quietHours = v) } }
        }

        // ---- Advanced ----
        Card("Advanced") {
            Text("Sign-in apps (the same ones the phone uses). Change them only if you made new ones.", color = p.muted, fontSize = 12.sp)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.dialog = Dialog.Connect("google") }) { Text("Google app" + if (vm.g.auth.isGoogleConfigured) " ✓" else "") }
                OutlinedButton(onClick = { vm.dialog = Dialog.Connect("microsoft") }) { Text("Microsoft app" + if (vm.g.auth.isMicrosoftConfigured) " ✓" else "") }
            }
            Label("Drawing (if the window doesn't redraw properly; restart One Inbox after changing)")
            var render by remember { mutableStateOf(vm.repo.kv("ui.render") ?: "standard") }
            Segmented(listOf("standard" to "Standard", "opengl" to "Compatible", "software" to "Safe (slower)"), render) { r -> render = r; vm.repo.putKv("ui.render", r) }
            Text("Your data is in ${vm.g.dir.absolutePath}", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Box(Modifier.heightIn(min = 40.dp))
    }
}

private fun reconnectKind(source: String) = when (source) {
    "GMAIL" -> "google"; "OUTLOOK", "TEAMS" -> "microsoft"; "JIRA", "CONFLUENCE" -> "atlassian"; "SLACK" -> "slack"; "ZOHO" -> "zoho"; else -> "imap"
}

@Composable
private fun ListEditor(title: String, items: List<String>, prefix: String, add: (String) -> Unit, remove: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Label(title)
    ChipFlow { items.forEach { v -> Pill("$prefix$v  ✕", false, { remove(v) }) } }
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.width(260.dp).onEnter { if (text.isNotBlank()) { add(text.trim()); text = "" } }, singleLine = true, placeholder = { Text("New ${title.lowercase().dropLast(1)}") })
        TextButton(onClick = { if (text.isNotBlank()) { add(text.trim()); text = "" } }) { Text("Add") }
    }
}

@Composable
private fun WindowsNotificationsCard(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val wn = vm.g.windowsNotifications
    val access by wn.access.collectAsState()
    val seen by wn.seenApps.collectAsState()
    LaunchedEffect(Unit) { wn.refreshStatus() }
    Card("WhatsApp and other apps (from Windows notifications)") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when (access) {
                "Allowed" -> "On — One Inbox reads new messages from the Windows notification center"
                "Unavailable" -> "Available when One Inbox is installed from its package"
                else -> "Off — set it up to see WhatsApp Desktop messages here"
            }, color = if (access == "Allowed") p.text else p.warn, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (access != "Allowed" && access != "Unavailable") Button(onClick = { vm.dialog = Dialog.WindowsSetup }) { Text("Set up") }
        }
        Label("Apps to read")
        val read = WindowsNotifications.readApps(st.settings.connectedApps)
        val candidates = (listOf("whatsapp", "telegram", "signal", "messenger", "discord", "viber") +
            seen.mapNotNull { WindowsNotifications.appIdFor(it) } + read).distinct()
        ChipFlow {
            candidates.forEach { id ->
                val full = st.accounts.any { it.appId == id }
                Pill(Apps.get(id).name + if (full) " (connected fully)" else "", id in read && !full, {
                    vm.updateSettings { s -> s.copy(connectedApps = if (id in read) read - id else read + id) }
                })
            }
        }
        Text("Apps connected with a sign-in (Outlook, Teams, Gmail, Slack…) come in through their connection, not their notifications.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CloudCard(vm: DesktopVm) {
    val p = LocalPalette.current
    val c by vm.g.cloud.collectAsState()
    val scope = rememberCoroutineScope()
    var newPass by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf(false) }
    Card("Sync with your phone (Google Drive)") {
        if (!c.on) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Off. Turn it on to see the same done, snoozed, rated and labeled messages — and WhatsApp messages — on the phone and the PC.",
                    color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Button(onClick = { vm.dialog = Dialog.CloudSetup }) { Text("Turn on") }
            }
            return@Card
        }
        Text("On · ${vm.g.syncAccount()}", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(when {
            c.running -> "Syncing…"
            c.error != null -> c.error!!
            c.lastRun > 0 -> "Last synced ${fmtTime(c.lastRun)}" + if (c.devices.isNotEmpty()) " · with ${c.devices.joinToString()}" else " · no other device yet"
            else -> "Waiting for the first sync"
        }, color = if (c.error != null) p.warn else p.muted, fontSize = 13.sp)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.launch { vm.g.cloudNow() } }) { Text("Sync now") }
            OutlinedButton(onClick = { changing = !changing }) { Text("Change passphrase") }
            TextButton(onClick = { scope.launch { vm.g.turnOffCloud(false); vm.say("Sync turned off") } }) { Text("Turn off") }
            TextButton(onClick = { scope.launch { vm.g.turnOffCloud(true); vm.say("Sync off — synced data removed from Google Drive") } }) { Text("Turn off and remove synced data") }
        }
        if (changing) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(newPass, { newPass = it }, Modifier.width(300.dp), singleLine = true, label = { Text("New passphrase (same on the phone)") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Button(onClick = { if (newPass.length >= 8) { vm.g.changePassphrase(newPass); changing = false; newPass = ""; vm.say("Passphrase changed — change it on the phone too") } else vm.say("At least 8 characters") }) { Text("Save") }
        }
    }
}

// ---------------- rules and learning ----------------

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

