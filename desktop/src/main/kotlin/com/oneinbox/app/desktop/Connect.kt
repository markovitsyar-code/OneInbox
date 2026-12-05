package com.oneinbox.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.auth.Browser
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.sync.AutoConfig
import com.oneinbox.app.sync.MailPresets
import com.oneinbox.app.sync.MailServers
import com.oneinbox.app.sync.SlackConnector
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.theme.LocalPalette
import kotlinx.coroutines.launch

// ---------------- building blocks ----------------

@Composable
fun Step(n: Int, text: String, extra: @Composable ColumnScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
            Text("$n", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(text, color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
            extra()
        }
    }
}

@Composable
fun LinkButton(text: String, url: String) {
    OutlinedButton(onClick = { Browser.open(url) }, Modifier.padding(top = 6.dp)) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Text("  $text")
    }
}

@Composable
fun CopyBox(label: String, value: String, vm: DesktopVm, lines: Int = 1) {
    val p = LocalPalette.current
    val clip = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.muted, fontSize = 11.sp)
            SelectionContainer { Text(value, color = p.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = lines.coerceAtLeast(1) * 12) }
        }
        TextButton(onClick = { clip.setText(AnnotatedString(value)); vm.say("Copied") }) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp)); Text(" Copy") }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, secret: Boolean = false, hint: String = "") {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(label) },
        placeholder = { if (hint.isNotBlank()) Text(hint) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable
private fun Privacy() {
    Text("Saved encrypted for your Windows user on this PC (Windows data protection), and kept when One Inbox is upgraded. Sent only to that service.",
        color = LocalPalette.current.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 14.dp))
}

/** Busy flag, error text and a runner for connect dialogs. */
private class Busy { var on by mutableStateOf(false); var error by mutableStateOf<String?>(null) }

@Composable
private fun ConnectFooter(busy: Busy, label: String = "Connect", onCancel: () -> Unit, onGo: () -> Unit) = Footer {
    busy.error?.let { Text(it, color = LocalPalette.current.important, fontSize = 13.sp, modifier = Modifier.weight(1f)) }
    OutlinedButton(onClick = onCancel) { Text("Cancel") }
    Button(onClick = onGo, enabled = !busy.on) {
        if (busy.on) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("  Checking…") } else Text(label)
    }
}

// ---------------- connect dialogs ----------------

@Composable
fun ConnectDialog(vm: DesktopVm, st: InboxState, kind: String) {
    val busy = remember { Busy() }
    val scope = rememberCoroutineScope()
    val close = { vm.dialog = null }
    fun go(block: suspend () -> String) {
        busy.on = true; busy.error = null
        scope.launch {
            runCatching { block() }
                .onSuccess { msg -> busy.on = false; vm.dialog = null; vm.say(msg); vm.refresh() }
                .onFailure { busy.on = false; busy.error = it.message ?: "Couldn't connect" }
        }
    }
    val p = LocalPalette.current
    when (kind) {
        "google" -> {
            var id by remember { mutableStateOf(vm.g.auth.googleClientId()) }
            var secret by remember { mutableStateOf(vm.g.auth.googleClientSecret()) }
            DialogFrame("Sign in with Google", "Gmail · uses the Google Cloud project you made for One Inbox", close,
                footer = { ConnectFooter(busy, "Save and sign in", close) {
                    if (!id.trim().endsWith(".apps.googleusercontent.com") || secret.isBlank()) busy.error = "Paste the client ID and client secret"
                    else { vm.g.auth.setGoogleApp(id, secret); go {
                        val accs = vm.g.auth.signIn(Provider.GOOGLE).getOrThrow(); "${accs.first().address} connected — getting your mail…" } }
                } }) {
                Text("On the PC, Google needs a “Desktop app” sign-in client from your Google Cloud project (the same project as the phone app).",
                    color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
                Step(1, "Open Google Cloud › APIs & Services › Credentials in your One Inbox project.") { LinkButton("Open console.cloud.google.com", "https://console.cloud.google.com/apis/credentials") }
                Step(2, "Create credentials › OAuth client ID › Application type: Desktop app › Name: One Inbox for Windows › Create.")
                Step(3, "Copy the Client ID and Client secret shown, and paste them here:")
                Field(id, { id = it.trim() }, "Client ID", hint = "…apps.googleusercontent.com")
                Field(secret, { secret = it.trim() }, "Client secret", secret = true)
                Text("Your browser opens for sign-in. If Google says the app isn't verified, choose Continue (it's your own app).",
                    color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                Privacy()
            }
        }
        "microsoft" -> {
            var id by remember { mutableStateOf(vm.g.auth.microsoftClientId()) }
            var tenant by remember { mutableStateOf(vm.g.auth.microsoftTenant()) }
            DialogFrame("Sign in with Microsoft", "Outlook mail and Teams chats", close,
                footer = { ConnectFooter(busy, "Save and sign in", close) {
                    if (id.trim().length < 32) busy.error = "Paste the Application (client) ID"
                    else { vm.g.auth.setMicrosoftApp(id, tenant); go {
                        val accs = vm.g.auth.signIn(Provider.MICROSOFT).getOrThrow(); "${accs.first().address} connected — getting mail and chats…" } }
                } }) {
                Text("Use the same Microsoft app registration as on the phone. It needs one more redirect address for the PC:",
                    color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
                Step(1, "Open Microsoft Entra › App registrations › One Inbox.") { LinkButton("Open entra.microsoft.com", "https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade") }
                Step(2, "Authentication › Add a platform (or Add URI under “Mobile and desktop applications”) and add this address, then Save:") {
                    CopyBox("Redirect address", "http://localhost", vm)
                }
                Step(3, "Copy the Application (client) ID from Overview and paste it here:")
                Field(id, { id = it.trim() }, "Application (client) ID", hint = "1a2b3c4d-…")
                Field(tenant, { tenant = it.trim() }, "Directory (tenant) ID — only for single-organization apps")
                Text("No registration yet? Follow “Connect Outlook and Teams” in the user guide: New registration, permissions Mail.ReadWrite, Mail.Send, Calendars.ReadWrite, Chat.ReadWrite, User.Read, offline_access.",
                    color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp))
                Privacy()
            }
        }
        "imap" -> {
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var user by remember { mutableStateOf("") }
            var advanced by remember { mutableStateOf(false) }
            var imapHost by remember { mutableStateOf("") }
            var smtpHost by remember { mutableStateOf("") }
            var imapPort by remember { mutableStateOf("993") }
            var smtpPort by remember { mutableStateOf("465") }
            val preset = MailPresets.forEmail(email)
            LaunchedEffect(email) {
                if (!email.contains('@') || email.substringAfter('@').length < 4) return@LaunchedEffect
                kotlinx.coroutines.delay(600)
                val s = preset?.servers ?: runCatching { AutoConfig.lookup(email) }.getOrNull() ?: MailPresets.guess(email)
                imapHost = s.imapHost; smtpHost = s.smtpHost; imapPort = s.imapPort.toString(); smtpPort = s.smtpPort.toString()
            }
            DialogFrame("Add an email account", "Any email by address and password (IMAP/SMTP)", close,
                footer = { ConnectFooter(busy, "Connect", close) {
                    if (!email.contains('@') || password.isBlank()) { busy.error = "Enter the email address and password"; return@ConnectFooter }
                    val sp = smtpPort.toIntOrNull() ?: 465
                    val servers = MailServers(imapHost.ifBlank { "imap." + email.substringAfter('@') }, imapPort.toIntOrNull() ?: 993, true,
                        smtpHost.ifBlank { "smtp." + email.substringAfter('@') }, sp, sp == 465, sp == 587)
                    go {
                        vm.g.imap.test(servers, user.ifBlank { email }, password).getOrThrow()
                        vm.g.imap.save(email.trim(), user.ifBlank { email }.trim(), password, preset?.appId ?: "imap", servers)
                        "$email connected — getting your messages…"
                    }
                } }) {
                Field(email, { email = it.trim() }, "Email address")
                Field(password, { password = it }, "Password or app password", secret = true)
                preset?.let { pr ->
                    Text(pr.passwordHelp, color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                    pr.passwordLink?.let { LinkButton("Make an app password", it) }
                }
                TextButton(onClick = { advanced = !advanced }, Modifier.padding(top = 6.dp)) { Text(if (advanced) "Hide server settings" else "Server settings") }
                if (advanced) {
                    Field(user, { user = it.trim() }, "User name (if not the email address)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(imapHost, { imapHost = it.trim() }, "IMAP server") }
                        Box(Modifier.width(100.dp)) { Field(imapPort, { imapPort = it.trim() }, "Port") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(smtpHost, { smtpHost = it.trim() }, "SMTP server") }
                        Box(Modifier.width(100.dp)) { Field(smtpPort, { smtpPort = it.trim() }, "Port") }
                    }
                }
                Privacy()
            }
        }
        "atlassian" -> {
            var site by remember { mutableStateOf("") }
            var email by remember { mutableStateOf("") }
            var token by remember { mutableStateOf("") }
            var jira by remember { mutableStateOf(true) }
            var conf by remember { mutableStateOf(true) }
            DialogFrame("Connect Jira and Confluence", "Atlassian Cloud · API token", close,
                footer = { ConnectFooter(busy, "Connect", close) {
                    if (site.isBlank() || !email.contains('@') || token.isBlank()) { busy.error = "Fill in the site, your Atlassian email and the API token"; return@ConnectFooter }
                    if (!jira && !conf) { busy.error = "Choose Jira, Confluence or both"; return@ConnectFooter }
                    go {
                        val (j, cf) = vm.g.atlassian.test(site, email, token)
                        val accs = vm.g.atlassian.save(site, email, token, j.takeIf { jira }, cf.takeIf { conf })
                        if (accs.isEmpty()) throw IllegalStateException("The token works, but this account has no access on that site")
                        "Connected ${accs.joinToString(" and ") { if (it.source == "JIRA") "Jira" else "Confluence" }}"
                    }
                } }) {
                Text("One Atlassian API token connects both: comments on your issues, issues assigned to you, comments on your pages and mentions. Your reply is posted as a comment.",
                    color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
                Step(1, "Create an API token named One Inbox and copy it.") { LinkButton("Open id.atlassian.com", "https://id.atlassian.com/manage-profile/security/api-tokens") }
                Step(2, "Fill in your site, the email you sign in to Atlassian with, and paste the token.")
                Field(site, { site = it }, "Site", hint = "yourcompany.atlassian.net")
                Field(email, { email = it }, "Atlassian email")
                Field(token, { token = it }, "API token", secret = true)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(jira, { jira = it }); Text("Jira", color = p.text); Box(Modifier.width(16.dp))
                    Checkbox(conf, { conf = it }); Text("Confluence", color = p.text)
                }
                Privacy()
            }
        }
        "slack" -> {
            var token by remember { mutableStateOf("") }
            DialogFrame("Connect Slack", "User token from a small Slack app", close,
                footer = { ConnectFooter(busy, "Connect", close) {
                    if (token.isBlank()) busy.error = "Paste the User OAuth Token"
                    else go { val info = vm.g.slack.test(token); vm.g.slack.save(token, info); "Slack connected (${info[0]})" }
                } }) {
                Text("Already connected Slack on the phone? Paste the same token. Otherwise:", color = p.text, fontSize = 14.sp)
                Step(1, "Open Slack's app page: Create New App › From a manifest › pick your workspace.") { LinkButton("Open api.slack.com/apps", "https://api.slack.com/apps?new_app=1") }
                Step(2, "Choose YAML, replace what's there with this, then Next › Create:") { CopyBox("Slack app manifest", SlackConnector.MANIFEST, vm, 6) }
                Step(3, "Install to Workspace › Allow. Then OAuth & Permissions › copy the User OAuth Token (xoxp-…):")
                Field(token, { token = it.trim() }, "User OAuth Token", secret = true, hint = "xoxp-…")
                Privacy()
            }
        }
        "zoho" -> {
            var region by remember { mutableStateOf("com") }
            var clientId by remember { mutableStateOf("") }
            var secret by remember { mutableStateOf("") }
            var code by remember { mutableStateOf("") }
            DialogFrame("Connect Zoho CRM", "Self client · one-time code", close,
                footer = { ConnectFooter(busy, "Connect", close) {
                    if (clientId.isBlank() || secret.isBlank() || code.isBlank()) busy.error = "Fill in the client ID, client secret and code"
                    else go { val g = vm.g.zoho.exchange(region, clientId, secret, code); vm.g.zoho.save(region, clientId, secret, g); "Zoho CRM connected (${g.userName})" }
                } }) {
                Step(1, "Your Zoho region (from your Zoho address, e.g. crm.zoho.eu = Europe):") {
                    ChipFlow { vm.g.zoho.regions.forEach { (k, l) -> Pill(l, region == k, { region = k }) } }
                }
                Step(2, "Open the Zoho API console › Add Client › Self Client › Create. Copy the Client ID and Client Secret:") {
                    LinkButton("Open api-console.zoho.$region", "https://api-console.zoho.$region/")
                }
                Field(clientId, { clientId = it.trim() }, "Client ID")
                Field(secret, { secret = it.trim() }, "Client secret", secret = true)
                Step(3, "In the same Self Client › Generate Code. Scope below, 10 minutes, Create, copy the code:") {
                    CopyBox("Scope", "ZohoCRM.modules.ALL,ZohoCRM.users.READ", vm)
                }
                Field(code, { code = it.trim() }, "Code", hint = "1000.…")
                Privacy()
            }
        }
        else -> DialogFrame("Connect", "", close) { Text("Unknown service", color = p.muted) }
    }
}

// ---------------- Windows notifications (WhatsApp Desktop) ----------------

@Composable
fun WindowsSetupDialog(vm: DesktopVm) {
    val p = LocalPalette.current
    val wn = vm.g.windowsNotifications
    val access by wn.access.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { wn.refreshStatus() }
    // Keep checking while the dialog is open, so the tick appears as soon as Windows allows it.
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2500); wn.refreshStatus() } }
    val ok = access == "Allowed"
    val close = { vm.repo.putKv("win.setupDone", "1"); vm.dialog = null; if (ok) wn.start() }
    DialogFrame("Read WhatsApp from Windows notifications", "One-time setup · about a minute", close,
        footer = { Footer {
            if (!ok) TextButton(onClick = close) { Text("Skip for now") }
            Button(onClick = close) { Text(if (ok) "Done" else "Close") }
        } }) {
        if (!wn.available) {
            Text("This only works in One Inbox installed from its installer package (OneInbox….msix).", color = p.important, fontSize = 14.sp)
            return@DialogFrame
        }
        Text("New WhatsApp Desktop messages appear in the Windows notification center. One Inbox reads them from there, the same way the phone app reads phone notifications.",
            color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Step(1, "Click “Ask Windows now” and choose Yes if Windows asks “Let One Inbox access your notifications?”. This also adds One Inbox to the list in step 2.") {
            OutlinedButton(onClick = { scope.launch { wn.requestAccess() } }, Modifier.padding(top = 6.dp)) { Text("Ask Windows now") }
            wn.lastError.collectAsState().value?.let { Text("Windows said: $it", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
        Step(2, "If it isn't allowed yet: open Windows Settings › Privacy & security › Notifications (not System › Notifications). Turn on “Notification access” and, in the list below it, One Inbox.") {
            OutlinedButton(onClick = { Browser.openSettings("ms-settings:privacy-notifications") }, Modifier.padding(top = 6.dp)) { Text("Open Windows Settings") }
        }
        Step(3, "In WhatsApp Desktop: Settings › Notifications › turn on message notifications and “Show previews”. Without previews the notification has no text.")
        Row(Modifier.fillMaxWidth().padding(top = 18.dp).clip(RoundedCornerShape(12.dp)).background(if (ok) p.accent.copy(alpha = 0.14f) else p.surface2).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ok) Icon(Icons.Outlined.CheckCircle, null, tint = p.accent) else CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(when (access) {
                "Allowed" -> "All set — new WhatsApp messages will show in One Inbox"
                "Denied" -> "Not allowed yet: do step 2"
                "Unspecified" -> "Waiting for step 1"
                "Unavailable" -> "The notification reader wasn't found — reinstall One Inbox from its package"
                else -> "Checking… ($access)"
            }, color = p.text, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------- Google Drive sync ----------------

@Composable
fun CloudSetupDialog(vm: DesktopVm) {
    val p = LocalPalette.current
    val busy = remember { Busy() }
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    val close = { vm.dialog = null }
    DialogFrame("Sync with your phone", "Through your Google Drive", close,
        footer = { ConnectFooter(busy, "Sign in with Google and turn on", close) {
            when {
                !vm.g.auth.isGoogleConfigured -> busy.error = "First enter the Google app's client ID and secret (Settings › Advanced, or Connect Gmail)"
                pass.length < 8 -> busy.error = "Use a passphrase of at least 8 characters"
                pass != pass2 -> busy.error = "The two passphrases are different"
                else -> {
                    busy.on = true; busy.error = null
                    scope.launch {
                        vm.g.turnOnCloud(pass).onSuccess { busy.on = false; vm.dialog = null; vm.say("Sync is on ($it)") }
                            .onFailure { busy.on = false; busy.error = it.message ?: "Couldn't turn sync on" }
                    }
                }
            }
        } }) {
        Text("Done, snooze, ratings, categories, labels, “Waiting on others”, rules, what One Inbox learned, and WhatsApp messages read on one device appear on the other. " +
            "Passwords and sign-ins stay on each device.", color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Text("Everything is kept in a hidden One Inbox space in your Google Drive (it doesn't appear in your Drive files), encrypted with a passphrase that never leaves your devices.",
            color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
        Label("Sync passphrase — use the same one on the phone")
        Field(pass, { pass = it }, "Passphrase", secret = true)
        Field(pass2, { pass2 = it }, "Passphrase again", secret = true)
        Text("Forget it and you can set a new one on both devices; nothing else is lost.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        if (!vm.g.auth.isGoogleConfigured) {
            Text("Needs the Google “Desktop app” client ID and secret first.", color = p.warn, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            TextButton(onClick = { vm.dialog = Dialog.Connect("google") }) { Text("Enter them (Connect Gmail)") }
        }
    }
}

// ---------------- first run ----------------

@Composable
fun FirstRun(vm: DesktopVm, st: InboxState) {
    if (vm.repo.kv("win.firstRun") == "1" || vm.dialog != null) return
    val p = LocalPalette.current
    DialogFrame("Welcome to One Inbox", "All your messages in one place", { vm.repo.putKv("win.firstRun", "1") },
        footer = { Footer { Button(onClick = { vm.repo.putKv("win.firstRun", "1") }) { Text("Start") } } }) {
        Text("Connect what you use. You can do any of this later in Settings (≡).", color = p.text, fontSize = 14.sp)
        val rows = listOf(
            Triple("WhatsApp Desktop", "Read from Windows notifications") { vm.repo.putKv("win.firstRun", "1"); vm.dialog = Dialog.WindowsSetup },
            Triple("Sync with your phone", "Through Google Drive") { vm.repo.putKv("win.firstRun", "1"); vm.dialog = Dialog.CloudSetup },
            Triple("Outlook and Teams", "Microsoft sign-in") { vm.repo.putKv("win.firstRun", "1"); vm.dialog = Dialog.Connect("microsoft") },
            Triple("Gmail", "Google sign-in") { vm.repo.putKv("win.firstRun", "1"); vm.dialog = Dialog.Connect("google") },
            Triple("Other email", "Address and password") { vm.repo.putKv("win.firstRun", "1"); vm.dialog = Dialog.Connect("imap") },
        )
        rows.forEach { (t, s, go) ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(p.surface2).clickable(onClick = go).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t, color = p.text, fontWeight = FontWeight.Bold)
                    Text(s, color = p.muted, fontSize = 12.sp)
                }
                Text("Set up ›", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        }
        if (st.accounts.isNotEmpty()) Text("${st.accounts.size} account(s) already connected.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

// ---------------- add an app or account (same idea as the phone's "Add an app or account") ----------------

@Composable
fun AddAppDialog(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    val seen by vm.g.windowsNotifications.seenApps.collectAsState()
    val read = com.oneinbox.app.winnotify.WindowsNotifications.readApps(st.settings.connectedApps)
    val needle = q.trim()
    fun match(name: String) = needle.isEmpty() || name.contains(needle, true)

    // Sign-in connections: full history and replies from One Inbox.
    val full = listOf(
        Triple("microsoft", "Outlook + Teams", "outlook"), Triple("google", "Gmail", "gmail"),
        Triple("imap", "Other email (Yahoo, iCloud, work mail…)", "imap"), Triple("atlassian", "Jira + Confluence", "jira"),
        Triple("slack", "Slack", "slack"), Triple("zoho", "Zoho CRM", "zoho"),
    ).filter { (_, name, _) -> match(name) || (needle.isNotEmpty() && listOf("teams", "confluence", "email", "mail").any { it.contains(needle, true) && name.contains(it, true) }) }
    // Apps that show Windows notifications: the ones seen on this PC first, then the known list.
    val seenIds = seen.mapNotNull { com.oneinbox.app.winnotify.WindowsNotifications.appIdFor(it) }
    val seenUnknown = seen.filter { com.oneinbox.app.winnotify.WindowsNotifications.appIdFor(it) == null && !it.contains("One Inbox", true) }
    val known = (seenIds + com.oneinbox.app.domain.Apps.catalog.map { it.id }).distinct()
        .filter { it !in read && match(com.oneinbox.app.domain.Apps.get(it).name) }

    DialogFrame("Add an app or account", "Sign in for full history and replies, or read any app's Windows notifications", { vm.dialog = null }, width = 620.dp) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
            placeholder = { Text("Type an app's name — e.g. Claude, ChatGPT, GitHub, Teams") })
        if (full.isNotEmpty()) {
            Label("Sign in · full history and replies")
            full.forEach { (kind, name, appId) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.dialog = Dialog.Connect(kind) }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    com.oneinbox.app.ui.AppTile(appId, 30.dp)
                    Text(name, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("Sign in ›", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Label("Read from Windows notifications · new messages only")
        val unknownHits = seenUnknown.filter { match(it) }
        (unknownHits.map { it to null as String? } + known.take(if (needle.isEmpty()) 16 else 40).map { com.oneinbox.app.domain.Apps.get(it).name to it }).forEach { (name, id) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable { if (id != null) vm.addNotificationApp(id) else vm.addCustomNotificationApp(name); vm.say("$name will be read from Windows notifications") }
                .padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.oneinbox.app.ui.AppTile(id ?: "custom", 30.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, color = p.text, fontSize = 14.sp)
                    if (id == null || id in seenIds) Text("Seen on this PC", color = p.muted, fontSize = 12.sp)
                }
                Text("Add", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (needle.length >= 2 && unknownHits.none { it.equals(needle, true) } && known.none { com.oneinbox.app.domain.Apps.get(it).name.equals(needle, true) }) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.addCustomNotificationApp(needle); vm.say("$needle will be read from Windows notifications") }
                .padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(androidx.compose.material.icons.Icons.Filled.Add, null, tint = p.accent)
                Text("Add “$needle” — read its Windows notifications", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text("For apps read from notifications, the app must be running on this PC with its Windows notifications on. One Inbox shows new messages from then on; answer them in the app itself.",
            color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 12.dp))
    }
}
