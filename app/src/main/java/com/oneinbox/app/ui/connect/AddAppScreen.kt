package com.oneinbox.app.ui.connect

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.appId
import com.oneinbox.app.data.metaValue
import com.oneinbox.app.domain.AppInfo
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Kind
import com.oneinbox.app.domain.Source
import com.oneinbox.app.sync.MailPresets
import com.oneinbox.app.sync.MailServers
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.InstalledApp
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.SectionTitle
import com.oneinbox.app.ui.SheetFrame
import com.oneinbox.app.ui.theme.LocalPalette
import kotlinx.coroutines.launch

private val KIND_LABEL = mapOf(
    Kind.CHAT to "Chat (like WhatsApp)", Kind.TEAM to "Team chat (like Slack)", Kind.EMAIL to "Email",
    Kind.ISSUE to "Tasks and issues (like Jira)", Kind.WIKI to "Documents and wiki", Kind.CRM to "CRM and support",
)

/**
 * "Add an app": type a name, get matching apps installed on this phone and from the built-in list,
 * then pick one. Each choice leads to the right way of connecting it.
 */
@Composable
fun AddAppScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    var choose by remember { mutableStateOf<InstalledApp?>(null) }
    var options by remember { mutableStateOf<AppInfo?>(null) }
    var manage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.loadInstalled() }
    val installed = vm.installed
    val installedPkgs = installed?.map { it.packageName }?.toSet().orEmpty()

    // Ranked suggestions.
    val emailPresets = MailPresets.all.map { Apps.get(it.appId) } + Apps.get("imap")
    val emailHits = emailPresets.map { it to Apps.score(it.name + " email mail", q) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    val phoneHits = installed.orEmpty().map { it to Apps.score(it.label, q, it.packageName) }.filter { it.second > 0 }
        .sortedWith(compareByDescending<Pair<InstalledApp, Int>> { it.second }.thenByDescending { Apps.forPackage(it.first.packageName) != null })
        .map { it.first }.let { if (q.isBlank()) it.filter { a -> Apps.forPackage(a.packageName) != null } else it }.take(30)
    val catalogHits = Apps.catalog.filter { a -> a.packages.none { it in installedPkgs } && a.kind != Kind.EMAIL }
        .map { it to Apps.score(it.name, q) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(if (q.isBlank()) 12 else 20)

    Page("Add an app or account", "Type a name, then pick the right one", { vm.back() }) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("e.g. WhatsApp, Yahoo, monday, Webex") })

        // Email accounts first when the query looks like email, otherwise after the phone's apps.
        val emailFirst = q.contains("mail", true) || q.contains('@') || emailHits.any { Apps.score(it.name, q) >= 60 }
        @Composable fun emailBlock() {
            if (emailHits.isEmpty()) return
            SectionTitle("Email accounts")
            Text("Connect with your email address and password (or app password). Saved encrypted on this phone.", color = p.muted, fontSize = 12.sp)
            emailHits.forEach { a ->
                AppRow(a.id, a.name, if (a.id == "imap") "Any other provider — work or private email" else "Email address + password") {
                    vm.go(Screen.EmailAccount(a.id))
                }
            }
        }
        if (emailFirst) emailBlock()

        SectionTitle(if (q.isBlank()) "Messaging apps found on this phone" else "On this phone")
        when {
            installed == null -> Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp)); Text("  Looking at your apps…", color = p.muted)
            }
            phoneHits.isEmpty() -> Text(if (q.isBlank()) "None of the known apps are installed. Type a name to search all your apps." else "No installed app matches “$q”.", color = p.muted, fontSize = 13.sp)
            else -> phoneHits.forEach { a ->
                val known = Apps.forPackage(a.packageName)
                val status = when {
                    known == null -> "Not added yet — tap to add"
                    else -> connectionStatus(known.id, st.settings, st.accounts.any { it.appId == known.id }) ?: "Tap to connect"
                }
                InstalledRow(a, status) {
                    when {
                        known == null -> choose = a
                        Apps.fullConnection(known.id) != null -> options = known
                        known.id in st.settings.connectedApps -> manage = known.id
                        else -> vm.connectApp(known.id)
                    }
                }
            }
        }
        if (!emailFirst) emailBlock()

        if (catalogHits.isNotEmpty()) {
            SectionTitle(if (q.isBlank()) "Other apps One Inbox knows" else "Known apps not on this phone")
            catalogHits.forEach { a ->
                val full = Apps.fullConnection(a.id)
                val status = connectionStatus(a.id, st.settings, st.accounts.any { it.appId == a.id })
                AppRow(a.id, a.name, status ?: if (full != null) "Not on this phone — can still connect fully" else "Not installed — install it, then One Inbox reads its notifications") {
                    if (full != null) options = a
                    else a.packages.firstOrNull()?.let { pkg ->
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
        }
        if (st.user.customApps.isNotEmpty()) {
            SectionTitle("Apps you added")
            st.user.customApps.forEach { c ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppTile(c.id, 36.dp)
                    Column(Modifier.weight(1f)) { Text(c.name, color = p.text); Text(KIND_LABEL[Kind.valueOf(c.kind)].orEmpty(), color = p.muted, fontSize = 12.sp) }
                    TextButton(onClick = { vm.removeCustomApp(c.id) }) { Text("Remove") }
                }
            }
        }
    }

    choose?.let { app -> KindSheet(app, { choose = null }) { kind -> vm.addCustomApp(app, kind); choose = null } }
    options?.let { app -> ConnectOptionsSheet(vm, app) { options = null } }
    manage?.let { id -> ManageAppSheet(vm, id) { manage = null } }
}

@Composable
private fun AppRow(appId: String, title: String, sub: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppTile(appId, 36.dp)
        Column(Modifier.weight(1f)) { Text(title, color = p.text, fontSize = 15.sp); Text(sub, color = p.muted, fontSize = 12.sp) }
    }
}

@Composable
private fun InstalledRow(a: InstalledApp, status: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val bmp = remember(a.packageName) { a.icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() } }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (bmp != null) Image(bmp, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
        else Box(Modifier.size(36.dp))
        Column(Modifier.weight(1f)) { Text(a.label, color = p.text, fontSize = 15.sp); Text(status, color = p.muted, fontSize = 12.sp) }
    }
}

/** For an app One Inbox doesn't know yet: how should its messages be treated? */
@Composable
private fun KindSheet(app: InstalledApp, onDismiss: () -> Unit, onPick: (Kind) -> Unit) {
    val p = LocalPalette.current
    SheetFrame("Add ${app.label}", "One Inbox will read its new messages from its notifications. What kind of app is it?", onDismiss) {
        Kind.entries.forEach { k ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onPick(k) }, verticalAlignment = Alignment.CenterVertically) {
                Text(KIND_LABEL[k].orEmpty(), color = p.text, fontSize = 15.sp)
            }
        }
        Text("The kind only decides which reply screen it gets. You can remove the app later in Add an app › Apps you added.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** "Connected · …" line for an app, or null when it isn't connected. */
fun connectionStatus(appId: String, s: com.oneinbox.app.data.Settings, hasAccount: Boolean): String? = when {
    hasAccount -> "Connected · full connection"
    appId in s.connectedApps && appId in s.mutedApps -> "Connected · paused"
    appId in s.connectedApps -> "Connected · read from notifications"
    else -> null
}

/** The ways to connect an app: its full connection (if it has one) or its notifications. */
@Composable
fun ConnectOptionsSheet(vm: MainViewModel, app: AppInfo, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var pending by remember { mutableStateOf<Provider?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        pending?.let { vm.completeSignIn(it, res.data) }; pending = null; onDismiss()
    }
    @Composable fun option(title: String, sub: String, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 8.dp)) {
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(sub, color = p.muted, fontSize = 12.sp)
        }
    }
    SheetFrame("Connect ${app.name}", "Choose how", onDismiss) {
        when (Apps.fullConnection(app.id)) {
            "google" -> {
                option("Email address + app password", "Recommended · full connection, no registration. Read, reply, reply all and forward from One Inbox") {
                    onDismiss(); vm.go(Screen.EmailAccount("gmail"))
                }
                option("Sign in with Google", if (vm.googleReady) "Google's own sign-in page" else "Not available in this build yet (needs a Google registration)") {
                    if (vm.googleReady) vm.signInIntent(Provider.GOOGLE)?.let { pending = Provider.GOOGLE; signIn.launch(it) }
                    else note = "Sign in with Google needs the app registered with Google first (docs/SETUP.md, part 4). Use “Email address + app password” above instead — it works now and gives the same full connection."
                }
            }
            "microsoft" -> option("Sign in with Microsoft",
                if (vm.microsoftReady) "Outlook mail and Teams chats together, including the last days' history"
                else "Needs a free one-time Microsoft registration — tap for the steps") {
                if (vm.microsoftReady) vm.signInIntent(Provider.MICROSOFT)?.let { pending = Provider.MICROSOFT; signIn.launch(it) }
                else { onDismiss(); vm.go(Screen.ConnectService("microsoft")) }
            }
            "imap" -> option("Email address + password", "Full connection · saved encrypted on this phone") { onDismiss(); vm.go(Screen.EmailAccount(app.id)) }
            "atlassian" -> option("Atlassian API token", "Full connection for Jira and Confluence: recent issues, comments and mentions; reply with a comment") {
                onDismiss(); vm.go(Screen.ConnectService("atlassian"))
            }
            "slack" -> option("Slack token", "Full connection: direct messages, group messages and channels you're in, with history; reply as you") {
                onDismiss(); vm.go(Screen.ConnectService("slack"))
            }
            "zoho" -> option("Zoho CRM self client", "Full connection: your open tasks and new notes on your records; reply with a note") {
                onDismiss(); vm.go(Screen.ConnectService("zoho"))
            }
            else -> {}
        }
        if (app.packages.isNotEmpty()) option("Notifications only", "Nothing to enter. New messages as they arrive, replies while the notification is showing") { vm.connectApp(app.id); onDismiss() }
        note?.let { Text(it, color = p.important, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** Manage one connected app: pause, connect fully, remove. */
@Composable
fun ManageAppSheet(vm: MainViewModel, appId: String, onDismiss: () -> Unit) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val app = Apps.get(appId)
    val paused = appId in st.settings.mutedApps
    var connect by remember { mutableStateOf(false) }
    if (connect) { ConnectOptionsSheet(vm, app) { connect = false; onDismiss() }; return }
    @Composable fun option(title: String, sub: String, color: androidx.compose.ui.graphics.Color = p.text, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 8.dp)) {
            Text(title, color = color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(sub, color = p.muted, fontSize = 12.sp)
        }
    }
    SheetFrame(app.name, connectionStatus(appId, st.settings, st.accounts.any { it.appId == appId }) ?: "Not connected", onDismiss) {
        if (Apps.fullConnection(appId) != null && st.accounts.none { it.appId == appId })
            option("Connect fully", "Get its history and reply from One Inbox at any time") { connect = true }
        option(if (paused) "Resume" else "Pause", if (paused) "Read its new notifications again" else "Stop reading its notifications for now; it stays in your list") {
            vm.setPaused(appId, !paused); onDismiss()
        }
        option("Remove", "Stop reading it and take it off your list", p.important) { vm.disconnectApp(appId); onDismiss() }
    }
}

// ---------------- email address + password ----------------

@Composable
fun EmailAccountScreen(vm: MainViewModel, appId: String?, fixAccount: String?) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = st.accounts.firstOrNull { it.id == fixAccount }
    var email by remember { mutableStateOf(existing?.address.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(appId == "imap") }
    var user by remember { mutableStateOf(existing?.metaValue("username").orEmpty()) }
    val presetFromApp = appId?.let { MailPresets.byApp(it) }
    val preset = MailPresets.forEmail(email) ?: presetFromApp
    var servers by remember { mutableStateOf(existing?.let { vm.c.imap.servers(it) } ?: presetFromApp?.servers) }
    var lookedUp by remember { mutableStateOf<String?>(null) }

    // Fill in the servers from the address: known provider, then Thunderbird's directory, then a guess.
    LaunchedEffect(email) {
        val p2 = MailPresets.forEmail(email)
        if (p2 != null) { servers = p2.servers; return@LaunchedEffect }
        val domain = email.substringAfter('@', "")
        if (domain.contains('.') && existing == null && lookedUp != domain) {
            kotlinx.coroutines.delay(700)
            lookedUp = domain
            servers = vm.lookupServers(email) ?: MailPresets.guess(email)
        }
    }
    val s = servers ?: MailPresets.guess(email.ifBlank { "you@example.com" })

    Page(if (existing != null) "Reconnect ${existing.address}" else "Connect ${presetFromApp?.name ?: Apps.get(appId ?: "imap").name}",
        "Saved encrypted on this phone only", { vm.back() },
        bottom = {
            Row(Modifier.fillMaxWidth().padding(12.dp)) {
                Button(onClick = {
                    vm.connectEmail(email.trim(), user.trim(), password, preset?.appId ?: appId?.takeIf { it != "imap" } ?: "imap", s)
                }, Modifier.fillMaxWidth(), enabled = !vm.emailBusy) {
                    if (vm.emailBusy) { CircularProgressIndicator(Modifier.size(18.dp)); Text("  Checking…") } else Text("Connect")
                }
            }
        }) {
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Email address") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), enabled = existing == null)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
            label = { Text(if (preset != null && preset.passwordLink != null) "App password" else "Password") },
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide password" else "Show password") } })

        preset?.let { pr ->
            Text(pr.passwordHelp, color = p.text, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            pr.passwordLink?.let { link ->
                val google = link.contains("google.com")
                val address = email.trim()
                // Google pages accept the account to open as "authuser", so the app password is made for this address.
                val url = if (google && address.contains('@')) "$link?authuser=${Uri.encode(address)}" else link
                TextButton(onClick = {
                    if (google && !address.contains('@')) vm.say("Type the email address first, so the right Google account opens")
                    else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) {
                    Text(if (google && address.contains('@')) "Create an app password for $address" else "Create an app password")
                }
                if (google) Text(
                    "Check the account shown at the top right of Google's page. If it isn't $address, tap the picture and switch to it " +
                        "(or add it). App passwords need 2-Step Verification turned on for that account; some work and school accounts don't allow them.",
                    color = p.muted, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }
        vm.emailError?.let { Text(it, color = p.important, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Server settings", color = p.text)
                Text("${s.imapHost}:${s.imapPort} · ${s.smtpHost}:${s.smtpPort}", color = p.muted, fontSize = 12.sp)
            }
            Switch(advanced, { advanced = it })
        }
        if (advanced) {
            Label("Incoming mail (IMAP)")
            OutlinedTextField(s.imapHost, { servers = s.copy(imapHost = it.trim()) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Server") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(s.imapPort.toString(), { v -> v.toIntOrNull()?.let { servers = s.copy(imapPort = it) } }, Modifier.weight(1f), singleLine = true,
                    label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("SSL", color = p.text); Switch(s.imapSsl, { servers = s.copy(imapSsl = it) })
            }
            Label("Outgoing mail (SMTP)")
            OutlinedTextField(s.smtpHost, { servers = s.copy(smtpHost = it.trim()) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Server") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(s.smtpPort.toString(), { v -> v.toIntOrNull()?.let { servers = s.copy(smtpPort = it) } }, Modifier.weight(1f), singleLine = true,
                    label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("SSL", color = p.text); Switch(s.smtpSsl, { servers = s.copy(smtpSsl = it, smtpStartTls = !it) })
            }
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                label = { Text("User name (if not the email address)") })
        }
        Text("One Inbox signs in to these servers only, keeps the password encrypted with this phone's secure key store, and never includes it in backups.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
    }
}
