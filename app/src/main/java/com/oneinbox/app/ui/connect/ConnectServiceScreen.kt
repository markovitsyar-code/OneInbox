package com.oneinbox.app.ui.connect

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.auth.Provider
import com.oneinbox.app.data.metaValue
import com.oneinbox.app.sync.SlackConnector
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.theme.LocalPalette

/**
 * Connecting a service that needs a key made on its own website: the steps, links and copy buttons,
 * the fields to paste into, and a Connect button that checks the key before saving it (encrypted, on this phone).
 */
@Composable
fun ConnectServiceScreen(vm: MainViewModel, service: String, fixAccount: String?) {
    LaunchedEffect(service) { vm.serviceError = null }
    when (service) {
        "microsoft" -> MicrosoftSetup(vm)
        "atlassian" -> AtlassianSetup(vm, fixAccount)
        "slack" -> SlackSetup(vm)
        "zoho" -> ZohoSetup(vm)
        else -> Page("Connect", onBack = { vm.back() }) { Text("Unknown service") }
    }
}

// ---------------- shared pieces ----------------

@Composable
private fun Step(n: Int, title: String, content: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
            Text("$n", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
            content()
        }
    }
}

@Composable
private fun LinkButton(text: String, url: String) {
    val ctx = LocalContext.current
    OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
        modifier = Modifier.padding(top = 6.dp)) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Text("  $text")
    }
}

/** Text to copy (a redirect address, a manifest), shown in a box with a Copy button. */
@Composable
private fun CopyBox(label: String, value: String, vm: MainViewModel, maxLines: Int = 3) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(value, color = p.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = maxLines, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        IconButton(onClick = {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, value))
            vm.say("$label copied")
        }) { Icon(Icons.Outlined.ContentCopy, "Copy $label", tint = p.text) }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, secret: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, hint: String = "") {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(label) },
        placeholder = if (hint.isNotEmpty()) ({ Text(hint) }) else null,
        visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard),
        trailingIcon = if (secret) ({ IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide" else "Show") } }) else null)
}

@Composable
private fun ConnectBar(vm: MainViewModel, label: String = "Connect", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp)) {
        Button(onClick = onClick, Modifier.fillMaxWidth(), enabled = !vm.serviceBusy) {
            if (vm.serviceBusy) { CircularProgressIndicator(Modifier.size(18.dp)); Text("  Checking…") } else Text(label)
        }
    }
}

@Composable
private fun ErrorAndPrivacy(vm: MainViewModel) {
    val p = LocalPalette.current
    vm.serviceError?.let { Text(it, color = p.important, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp)) }
    Text("The key is checked once, then saved encrypted with this phone's secure key store. It's sent only to that service, never included in backups, " +
        "and kept when you install a newer version of One Inbox.",
        color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 14.dp, bottom = 20.dp))
}

// ---------------- Microsoft (Outlook + Teams) ----------------

@Composable
private fun MicrosoftSetup(vm: MainViewModel) {
    val p = LocalPalette.current
    var id by remember { mutableStateOf(vm.microsoftAppId()) }
    var tenant by remember { mutableStateOf(vm.microsoftTenant()) }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res -> vm.completeSignIn(Provider.MICROSOFT, res.data) }
    Page("Sign in with Microsoft", "Outlook mail and Teams chats · one-time setup", { vm.back() },
        bottom = { ConnectBar(vm, "Save and sign in") { vm.microsoftSignIn(id, tenant)?.let { signIn.launch(it) } } }) {
        Text("Microsoft lets an app read your mail and Teams chats only after the app is registered with them. You do it once, for free, in about 5 minutes — " +
            "it gives you an ID to paste below. Do it on a computer if you can; the phone works too.", color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Step(1, "Open Microsoft Entra and sign in with the account you want to connect.") { LinkButton("Open entra.microsoft.com", "https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade") }
        Step(2, "Tap New registration. Name: One Inbox. Supported account types: “Accounts in any organizational directory and personal Microsoft accounts”.")
        Step(3, "Under Redirect URI choose “Public client/native (mobile & desktop)” and paste this address, then tap Register:") { CopyBox("Redirect address", "com.oneinbox.app://auth", vm, 1) }
        Step(4, "Open API permissions › Add a permission › Microsoft Graph › Delegated permissions, and add: Mail.ReadWrite, Mail.Send, Calendars.ReadWrite, Chat.ReadWrite, User.Read, offline_access.") {
            CopyBox("Permissions", "Mail.ReadWrite Mail.Send Calendars.ReadWrite Chat.ReadWrite User.Read offline_access", vm, 2)
        }
        Step(5, "Go back to Overview and copy the Application (client) ID. Paste it here:")
        Field(id, { id = it.trim() }, "Application (client) ID", hint = "1a2b3c4d-…")
        Label("Only if you chose “this organizational directory only” in step 2")
        Field(tenant, { tenant = it.trim() }, "Directory (tenant) ID (optional)")
        Text("Work account? Many companies only allow apps their IT approved. If Microsoft says “Need admin approval”, send your IT admin the ID and the permissions above.",
            color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 12.dp))
        ErrorAndPrivacy(vm)
    }
}

// ---------------- Jira + Confluence ----------------

@Composable
private fun AtlassianSetup(vm: MainViewModel, fixAccount: String?) {
    val existing = vm.state.value.accounts.firstOrNull { it.id == fixAccount }
    var site by remember { mutableStateOf(existing?.metaValue("site").orEmpty()) }
    var email by remember { mutableStateOf(existing?.metaValue("email").orEmpty()) }
    var token by remember { mutableStateOf("") }
    var jira by remember { mutableStateOf(true) }
    var conf by remember { mutableStateOf(true) }
    val p = LocalPalette.current
    Page("Connect Jira and Confluence", "Atlassian Cloud · API token", { vm.back() },
        bottom = { ConnectBar(vm) { vm.connectAtlassian(site, email, token, jira, conf) } }) {
        Text("One Atlassian API token connects both. One Inbox then shows comments on issues you're assigned, reported or watching, issues newly assigned to you, " +
            "comments on your Confluence pages and anything that mentions you — and your reply is posted as a comment.", color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Step(1, "Open your Atlassian account's API tokens page and tap Create API token. Name it One Inbox, choose how long it lasts, and copy it.") {
            LinkButton("Open id.atlassian.com", "https://id.atlassian.com/manage-profile/security/api-tokens")
        }
        Step(2, "Fill in your site, the email you sign in to Atlassian with, and paste the token.")
        Field(site, { site = it }, "Site", keyboard = KeyboardType.Uri, hint = "yourcompany.atlassian.net")
        Field(email, { email = it }, "Atlassian email", keyboard = KeyboardType.Email)
        Field(token, { token = it }, "API token", secret = true)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(jira, { jira = it }); Text("Jira", color = p.text); Box(Modifier.width(16.dp))
            Checkbox(conf, { conf = it }); Text("Confluence", color = p.text)
        }
        Text("Jira Server / Data Center (your own server) isn't supported yet — it's read from the Jira app's notifications instead.", color = p.muted, fontSize = 12.sp)
        ErrorAndPrivacy(vm)
    }
}

// ---------------- Slack ----------------

@Composable
private fun SlackSetup(vm: MainViewModel) {
    var token by remember { mutableStateOf("") }
    val p = LocalPalette.current
    Page("Connect Slack", "User token from a small Slack app", { vm.back() },
        bottom = { ConnectBar(vm) { vm.connectSlack(token) } }) {
        Text("Slack lets apps read your messages through a small app you add to your workspace. One Inbox then shows your direct and group messages, " +
            "and channel messages that @mention you, from the last two weeks — and replies as you (in channels, in the message's thread).",
            color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Step(1, "Open Slack's app page, tap Create New App › From a manifest, and pick your workspace.") { LinkButton("Open api.slack.com/apps", "https://api.slack.com/apps?new_app=1") }
        Step(2, "Choose YAML, replace what's there with this, then Next › Create:") { CopyBox("Slack app manifest", SlackConnector.MANIFEST, vm, 6) }
        Step(3, "Tap Install to Workspace and Allow. (Some workspaces need an admin to approve the app first.)")
        Step(4, "Open OAuth & Permissions and copy the User OAuth Token — it starts with xoxp-. Paste it here:")
        Field(token, { token = it.trim() }, "User OAuth Token", secret = true, hint = "xoxp-…")
        ErrorAndPrivacy(vm)
    }
}

// ---------------- Zoho CRM ----------------

@Composable
private fun ZohoSetup(vm: MainViewModel) {
    var region by remember { mutableStateOf("com") }
    var clientId by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val p = LocalPalette.current
    Page("Connect Zoho CRM", "Self client · one-time code", { vm.back() },
        bottom = { ConnectBar(vm) { vm.connectZoho(region, clientId, secret, code) } }) {
        Text("One Inbox shows open tasks other people gave you and notes they add, and your reply is added as a note on the record.",
            color = p.text, fontSize = 14.sp, lineHeight = 20.sp)
        Step(1, "Which Zoho region is your account in? (It's in your Zoho address, e.g. crm.zoho.eu = Europe.)") {
            ChipFlow { vm.c.zoho.regions.forEach { (k, l) -> Pill(l, region == k, { region = k }) } }
        }
        Step(2, "Open the Zoho API console, tap Add Client › Self Client › Create. Copy the Client ID and Client Secret into the boxes below.") {
            LinkButton("Open api-console.zoho.$region", "https://api-console.zoho.$region/")
        }
        Field(clientId, { clientId = it.trim() }, "Client ID")
        Field(secret, { secret = it.trim() }, "Client secret", secret = true)
        Step(3, "In the same Self Client, open Generate Code. Paste this into Scope, pick 10 minutes, add a description, tap Create and copy the code:") {
            CopyBox("Scope", "ZohoCRM.modules.ALL,ZohoCRM.users.READ", vm, 1)
        }
        Field(code, { code = it.trim() }, "Code", hint = "1000.…")
        Text("The code works once and only for a few minutes — tap Connect right after pasting it.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        ErrorAndPrivacy(vm)
    }
}
