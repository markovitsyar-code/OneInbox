package com.oneinbox.app.ui.reply

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ReplyAll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.data.AttachmentRef
import com.oneinbox.app.data.appId
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Kind
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.fmtFull
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

private val QUICK = mapOf(
    Kind.EMAIL to listOf("Thanks — I'll review and get back to you today.", "Approved. Please go ahead.", "Can we discuss tomorrow morning?"),
    Kind.TEAM to listOf("On it 👍", "Reviewing now, I'll reply within the hour.", "Can we hop on a quick call?"),
    Kind.CHAT to listOf("👍", "Sounds good!", "I'll call you later."),
    Kind.ISSUE to listOf("Looking into it — update by end of day.", "Can you attach the logs?", "Fixed, please verify."),
    Kind.WIKI to listOf("Good point — I'll update the page.", "Agreed.", "Let's discuss in the review."),
    Kind.CRM to listOf("Approved.", "Please hold — I need finance sign-off.", "Let's talk by phone."),
)

/** Someone you can write to, collected from the messages you've received. */
private data class Contact(val name: String, val address: String)

/** Recipients typed or picked so far, plus the address still being typed. */
private class Recipients(initial: List<String>) {
    val list = mutableStateListOf<String>().apply { addAll(initial) }
    var typed by mutableStateOf("")
    fun add(v: String) { val a = v.trim().trim(',', ';').trim(); if (a.isNotEmpty() && list.none { it.equals(a, true) }) list += a; typed = "" }
    fun reset(values: List<String>) { list.clear(); list.addAll(values); typed = "" }
    /** Everything to send to, including a complete address still in the box. */
    fun all(): List<String> = list + listOfNotNull(typed.trim().takeIf { it.contains('@') })
    fun joined() = all().joinToString(", ")
}

/**
 * Reply screen, Gmail style: what you write comes first, the conversation below it.
 *  - Email (Gmail, Outlook, any address + password account): Reply / Reply all / Forward, To, Cc, Bcc with address
 *    suggestions, subject, attachments, priority, scheduled send, read receipt, signature, follow-up reminder.
 *  - Teams, Slack, Jira, Confluence, Zoho (full connection): reply in the chat, as a comment or as a note.
 *  - Apps read from notifications: reply through the app's notification while it is showing.
 * A notification for an app that is also connected fully is answered through that connection.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReplyScreen(vm: MainViewModel, id: String) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val m = st.messages.firstOrNull { it.id == id }
    if (m == null) { Page("Message", onBack = { vm.back() }) { Text("This message is no longer here.", color = p.muted) }; return }
    val app = Apps.get(m.appId)
    val ctx = LocalContext.current
    val hasAccount = st.accounts.any { it.appId == m.appId }
    // The same message from the app's full connection, when this one only came as a notification.
    val full by produceState<Message?>(null, m.id, st.messages.size, hasAccount) {
        value = if (m.source == Source.NOTIFICATION && hasAccount) vm.c.repo.fullCopy(m) else null
    }
    val target = full ?: m
    val api = target.source != Source.NOTIFICATION
    val isMail = target.source == Source.GMAIL || target.source == Source.OUTLOOK || target.source == Source.IMAP
    val canSendByNotification = !api && vm.canReplyByNotification(m)
    val canSend = api || canSendByNotification

    val contacts = remember(st.messages.size) {
        st.messages.filter { it.fromAddress.contains('@') }
            .groupBy { it.fromAddress.lowercase() }
            .map { (_, ms) -> Contact(ms.first().from, ms.first().fromAddress) to ms.size }
            .sortedByDescending { it.second }.map { it.first }
    }
    fun nameOf(a: String) = contacts.firstOrNull { it.address.equals(a, true) }?.name

    var text by remember(id) { mutableStateOf(m.draft) }
    var mode by remember(id) { mutableStateOf(ReplyMode.REPLY) }
    val to = remember(id, target.id) { Recipients(listOfNotNull(target.fromAddress.takeIf { it.contains('@') })) }
    val cc = remember(id) { Recipients(emptyList()) }
    val bcc = remember(id) { Recipients(emptyList()) }
    var showCc by remember(id) { mutableStateOf(false) }
    val baseSubject = target.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")
    var subject by remember(id) { mutableStateOf("Re: $baseSubject") }
    var importance by remember(id) { mutableStateOf("normal") }
    var schedule by remember(id) { mutableStateOf<Pair<String, Long?>>("Now" to null) }
    var receipt by remember(id) { mutableStateOf(false) }
    var signature by remember(id) { mutableStateOf(true) }
    var followUp by remember(id) { mutableStateOf(st.settings.followUpDays) }
    var files by remember(id) { mutableStateOf(listOf<AttachmentRef>()) }
    var more by remember(id) { mutableStateOf(false) }
    var connect by remember { mutableStateOf(false) }

    // Keep the draft if the user leaves without sending.
    var sent by remember(id) { mutableStateOf(false) }
    val latest = rememberUpdatedState(text)
    val wasSent = rememberUpdatedState(sent)
    DisposableEffect(id) { onDispose { if (!wasSent.value && latest.value != m.draft) vm.saveDraft(id, latest.value) } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        files = files + uris.map { u ->
            var name = "file"; var size = 0L
            ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            AttachmentRef(u.toString(), name, ctx.contentResolver.getType(u) ?: "application/octet-stream", size)
        }
    }

    val send: () -> Unit = {
        when {
            text.isBlank() && files.isEmpty() && mode != ReplyMode.FORWARD -> vm.say("Write a reply first")
            isMail && mode == ReplyMode.FORWARD && to.all().isEmpty() -> vm.say("Add who to forward to")
            else -> {
                sent = true
                // Reply all: the thread's other recipients are added by the account; what's typed here is extra.
                val toLine = if (isMail && mode == ReplyMode.REPLY_ALL) "" else if (isMail) to.joined() else ""
                val ccLine = if (isMail && mode == ReplyMode.REPLY_ALL) (to.all().filterNot { it.equals(target.fromAddress, true) } + cc.all()).joinToString(", ") else cc.joined()
                vm.reply(id, ReplyRequest(
                    text = text.trim(), mode = if (isMail) mode else ReplyMode.REPLY, to = toLine, cc = ccLine, bcc = bcc.joined(),
                    subject = if (isMail) subject else "", importance = importance, attachments = files,
                    addSignature = isMail && signature, readReceipt = receipt,
                    followUpDays = if (api && app.kind != Kind.CHAT) followUp else 0,
                ), schedule.second)
            }
        }
    }

    Page(
        title = m.from,
        subtitle = "${app.name}${if (m.group.isNotBlank()) " · ${m.group}" else ""} · ${if (api) target.account else "via notification"}",
        onBack = { vm.back() },
        actions = {
            IconButton(onClick = { vm.go(Screen.Contact(st.brain.canon(m.from))) }) { Icon(Icons.Outlined.Person, "Contact: ${m.from}", tint = p.text) }
            IconButton(onClick = { vm.sheet = Sheet.SnoozeFor(listOf(id)) }) { Icon(Icons.Outlined.Schedule, "Snooze", tint = p.text) }
            IconButton(onClick = { vm.sheet = Sheet.Rate(listOf(id), false) }) { Icon(Icons.AutoMirrored.Outlined.Label, "Rate and label", tint = p.text) }
            IconButton(onClick = { vm.toggleDone(m) }) {
                Icon(if (m.status == Status.WAITING) Icons.Outlined.TaskAlt else Icons.AutoMirrored.Filled.Undo, if (m.status == Status.WAITING) "Mark done" else "Back to unread", tint = p.text)
            }
        },
    ) {
        // ---------------- compose (first) ----------------
        if (!canSend) CantReply(vm, m, app.name, hasAccount, Apps.fullConnection(m.appId) != null) { connect = true }
        else {
            if (!api) Text("Your reply goes through ${app.name}'s notification.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
            if (isMail) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ReplyMode.REPLY to "Reply", ReplyMode.REPLY_ALL to "Reply all", ReplyMode.FORWARD to "Forward").forEach { (md, label) ->
                        Pill(label, mode == md, {
                            mode = md
                            subject = (if (md == ReplyMode.FORWARD) "Fwd: " else "Re: ") + baseSubject
                            to.reset(if (md == ReplyMode.FORWARD) emptyList() else listOfNotNull(target.fromAddress.takeIf { it.contains('@') }))
                        }, icon = when (md) { ReplyMode.REPLY -> Icons.AutoMirrored.Filled.Reply; ReplyMode.REPLY_ALL -> Icons.AutoMirrored.Filled.ReplyAll; ReplyMode.FORWARD -> Icons.AutoMirrored.Filled.Forward })
                    }
                }
                Text("From ${target.account}", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                RecipientField("To", to, contacts, ::nameOf,
                    hint = if (mode == ReplyMode.FORWARD) "Type a name or email address" else "",
                    note = if (mode == ReplyMode.REPLY_ALL) "Everyone else on the thread is included" else "",
                    trailing = { if (!showCc) TextButton(onClick = { showCc = true }) { Text("Cc/Bcc") } })
                if (showCc) {
                    RecipientField("Cc", cc, contacts, ::nameOf)
                    RecipientField("Bcc", bcc, contacts, ::nameOf)
                }
                BasicLine("Subject", subject) { subject = it }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().padding(top = 10.dp),
                placeholder = { Text(when { app.kind == Kind.ISSUE || app.kind == Kind.WIKI -> "Write a comment"; app.kind == Kind.CRM -> "Write a note"; mode == ReplyMode.FORWARD -> "Add a message (optional)"; else -> "Write your reply" }) },
                minLines = if (isMail) 5 else 3,
            )
            if (isMail && signature) Text("— ${st.settings.signature}", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            if (files.isNotEmpty()) Box(Modifier.padding(top = 8.dp)) {
                ChipFlow { files.forEach { f -> Pill("${f.name}  ✕", false, { files = files - f }, Icons.Outlined.AttachFile) } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (api && (isMail || target.source == Source.TEAMS)) IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.AttachFile, "Attach files", tint = p.text) }
                if (api) TextButton(onClick = { more = !more }) { Text(if (more) "Fewer options" else "More options") }
                Box(Modifier.weight(1f))
                Button(onClick = send) {
                    Icon(Icons.AutoMirrored.Filled.Send, null)
                    Text("  " + if (schedule.second != null) "Schedule" else if (isMail && mode == ReplyMode.FORWARD) "Forward" else "Send")
                }
            }
            Box(Modifier.padding(top = 8.dp)) {
                ChipFlow { QUICK.getValue(app.kind).forEach { q -> Pill(q, false, { text = if (text.isBlank()) q else "$text $q" }) } }
            }
            if (api && more) {
                if (isMail) {
                    Label("Priority")
                    Segmented(listOf("low" to "Low", "normal" to "Normal", "high" to "High"), importance) { importance = it }
                } else if (target.source == Source.TEAMS) {
                    Label("Delivery")
                    Segmented(listOf("normal" to "Standard", "high" to "Important", "urgent" to "Urgent"), importance) { importance = it }
                }
                Label("Send")
                ChipFlow { scheduleOptions().forEach { (l, at) -> Pill(l, schedule.first == l, { schedule = l to at }) } }
                if (isMail) {
                    CheckRow("Request a read receipt", receipt) { receipt = it }
                    CheckRow("Add my signature", signature) { signature = it }
                }
                if (app.kind != Kind.CHAT) {
                    Label("Remind me to follow up if no answer")
                    ChipFlow { listOf(0 to "Off", 1 to "1 day", 2 to "2 days", 3 to "3 days", 7 to "1 week").forEach { (d, l) -> Pill(l, followUp == d, { followUp = d }) } }
                }
            }
        }

        if (m.invite.isNotBlank()) Invite(vm, m)

        // ---------------- the conversation ----------------
        HorizontalDivider(Modifier.padding(top = 18.dp, bottom = 4.dp), color = p.line)
        Label(if (app.kind == Kind.CHAT || app.kind == Kind.TEAM) "Conversation" else "Original message", top = 8.dp)
        if (app.kind == Kind.CHAT || app.kind == Kind.TEAM) ChatThread(st.brain.conversationOf(m, st.messages, System.currentTimeMillis()).ifEmpty { listOf(m) }, m.group.isNotBlank())
        else Original(target)
    }

    if (connect) com.oneinbox.app.ui.connect.ConnectOptionsSheet(vm, app) { connect = false }
}

/** Why a reply can't be sent from here, and the ways out. */
@Composable
private fun CantReply(vm: MainViewModel, m: Message, app: String, hasAccount: Boolean, canConnect: Boolean, onConnect: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.warn.copy(alpha = 0.16f)).padding(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Warning, null, Modifier.size(16.dp), tint = p.text)
            Text(
                if (hasAccount) "This message came from $app's notification and hasn't arrived through your $app account yet. Check now to fetch it, then reply here."
                else "This message came from $app's notification, which is gone, so One Inbox can't send the reply. " +
                    if (canConnect) "Connect $app fully to reply from here every time." else "Reply in $app instead.",
                color = p.text, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasAccount) Button(onClick = { vm.refresh() }) { Text(if (vm.syncing) "Checking…" else "Check now") }
            else if (canConnect) Button(onClick = onConnect) { Text("Connect $app") }
            OutlinedButton(onClick = { vm.openSourceApp(m) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Text("  Open $app") }
        }
    }
}

/** One line of the email header (Subject), Gmail style: label on the left, text after it, a rule below. */
@Composable
private fun BasicLine(label: String, value: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        BasicTextField(value, onChange, Modifier.weight(1f), singleLine = true,
            textStyle = TextStyle(color = p.text, fontSize = 15.sp), cursorBrush = SolidColor(p.accent))
    }
    HorizontalDivider(color = p.line)
}

/** To / Cc / Bcc: chips for each address, a box to type more, and matching people from your messages. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipientField(
    label: String, r: Recipients, contacts: List<Contact>, nameOf: (String) -> String?,
    hint: String = "", note: String = "", trailing: @Composable () -> Unit = {},
) {
    val p = LocalPalette.current
    val q = r.typed.trim().lowercase()
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        FlowRow(Modifier.weight(1f).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            r.list.forEach { a ->
                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(p.surface2).clickable { r.list.remove(a) }.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(nameOf(a) ?: a, color = p.text, fontSize = 13.sp)
                    Icon(Icons.Outlined.Close, "Remove $a", Modifier.padding(start = 4.dp).size(14.dp), tint = p.muted)
                }
            }
            Box(Modifier.widthIn(min = 140.dp).padding(vertical = 5.dp)) {
                if (r.typed.isEmpty() && r.list.isEmpty() && hint.isNotEmpty()) Text(hint, color = p.muted, fontSize = 15.sp)
                BasicTextField(
                    r.typed,
                    { v -> if (v.endsWith(",") || v.endsWith(";") || (v.endsWith(" ") && v.trim().contains('@'))) r.add(v) else r.typed = v },
                    Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 15.sp), cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { if (r.typed.isNotBlank()) r.add(r.typed) }),
                )
            }
        }
        trailing()
    }
    if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 64.dp, bottom = 4.dp))
    if (q.isNotEmpty()) {
        val hits = contacts.filter { (it.name.lowercase().contains(q) || it.address.lowercase().contains(q)) && r.list.none { a -> a.equals(it.address, true) } }.take(5)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(12.dp))) {
            hits.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { r.add(c.address) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(p.surface2), contentAlignment = Alignment.Center) {
                        Text(c.name.take(1).uppercase(), color = p.text, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(c.name, color = p.text, fontSize = 14.sp)
                        Text(c.address, color = p.muted, fontSize = 12.sp)
                    }
                }
            }
            if (r.typed.contains('@') && hits.none { it.address.equals(r.typed.trim(), true) }) {
                Row(Modifier.fillMaxWidth().clickable { r.add(r.typed) }.padding(horizontal = 12.dp, vertical = 12.dp)) {
                    Text("Use “${r.typed.trim()}”", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (hits.isEmpty()) Text("No match yet — type the full address", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        }
    }
    HorizontalDivider(color = p.line)
}

private fun scheduleOptions(): List<Pair<String, Long?>> {
    val now = LocalDateTime.now()
    val z = ZoneId.systemDefault()
    fun at(t: LocalDateTime) = t.atZone(z).toInstant().toEpochMilli()
    return listOf(
        "Now" to null,
        "In 1 hour" to at(now.plusHours(1)),
        "Tomorrow 08:00" to at(now.plusDays(1).withHour(8).withMinute(0)),
        "Next week" to at(now.with(TemporalAdjusters.next(DayOfWeek.SUNDAY)).withHour(9).withMinute(0)),
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(text, color = LocalPalette.current.text, fontSize = 14.sp)
    }
}

@Suppress("unused")
@Composable
private fun Limited(app: String, canReply: Boolean) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(10.dp)).background(p.warn.copy(alpha = 0.16f)).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Warning, null, Modifier.size(16.dp), tint = p.text)
        Text(
            if (canReply) "Read from $app's notification. Your reply goes through that notification; older history isn't available."
            else "The $app notification is gone, so this reply can't be sent from here. Use the button below to reply in $app.",
            color = p.text, fontSize = 12.sp, lineHeight = 17.sp,
        )
    }
}

@Composable
private fun ChatThread(msgs: List<Message>, group: Boolean) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        msgs.forEach { x ->
            Column(Modifier.padding(vertical = 4.dp).widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (group) Text(x.from, color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(x.body, color = p.text, fontSize = 15.sp)
                Text(fmtTime(x.ts), color = p.muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun Original(m: Message) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTile(m.appId, 28.dp)
            Column(Modifier.weight(1f)) {
                Text(m.from + if (m.fromAddress.isNotBlank() && m.fromAddress != m.from) " <${m.fromAddress}>" else "", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(fmtFull(m.ts), color = p.muted, fontSize = 12.sp)
            }
        }
        Text(m.subject, color = p.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
        Text(m.body, color = p.text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp))
        if (m.attachment.isNotBlank()) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AttachFile, null, Modifier.size(14.dp), tint = p.muted); Text(" ${m.attachment}", color = p.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Invite(vm: MainViewModel, m: Message) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(p.surface2).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Event, null, Modifier.size(16.dp), tint = p.text); Text("  ${m.invite}", color = p.text, fontWeight = FontWeight.SemiBold)
        }
        val answered = m.inviteResponse
        if (answered != null) Text(answered.label, color = p.regular, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        else Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.rsvp(m.id, RsvpResponse.ACCEPT) }) { Text("Accept") }
            OutlinedButton(onClick = { vm.rsvp(m.id, RsvpResponse.TENTATIVE) }) { Text("Maybe") }
            OutlinedButton(onClick = { vm.rsvp(m.id, RsvpResponse.DECLINE) }) { Text("Decline") }
        }
    }
}
