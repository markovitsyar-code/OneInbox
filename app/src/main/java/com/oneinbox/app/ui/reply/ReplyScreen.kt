package com.oneinbox.app.ui.reply

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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

/**
 * Reply screen. What it offers depends on the connection:
 *  - Gmail / Outlook (full connection): reply, reply all, forward, Cc/Bcc, subject, attachments, priority,
 *    scheduled send, read receipt, signature, follow-up reminder; meeting invites (Outlook) can be answered.
 *  - Teams (full connection): chat thread, delivery importance, scheduled send, follow-up reminder.
 *  - Everything read from notifications: chat thread and a reply sent through the app's own notification.
 */
@Composable
fun ReplyScreen(vm: MainViewModel, id: String) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val m = st.messages.firstOrNull { it.id == id }
    if (m == null) { Page("Message", onBack = { vm.back() }) { Text("This message is no longer here.", color = p.muted) }; return }
    val app = Apps.get(m.appId)
    val api = m.source != Source.NOTIFICATION
    val isMail = m.source == Source.GMAIL || m.source == Source.OUTLOOK
    val ctx = LocalContext.current

    var text by remember(id) { mutableStateOf(m.draft) }
    var mode by remember(id) { mutableStateOf(ReplyMode.REPLY) }
    var to by remember(id) { mutableStateOf(m.fromAddress) }
    var cc by remember(id) { mutableStateOf("") }
    var bcc by remember(id) { mutableStateOf("") }
    var showCc by remember(id) { mutableStateOf(false) }
    var subject by remember(id) { mutableStateOf("Re: " + m.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")) }
    var importance by remember(id) { mutableStateOf("normal") }
    var schedule by remember(id) { mutableStateOf<Pair<String, Long?>>("Now" to null) }
    var receipt by remember(id) { mutableStateOf(false) }
    var signature by remember(id) { mutableStateOf(true) }
    var followUp by remember(id) { mutableStateOf(st.settings.followUpDays) }
    var files by remember(id) { mutableStateOf(listOf<AttachmentRef>()) }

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

    val canSendByNotification = !api && vm.canReplyByNotification(m)
    val send: () -> Unit = {
        if (text.isBlank() && files.isEmpty()) vm.say("Write a reply first")
        else { sent = true; vm.reply(id, ReplyRequest(
            text = text.trim(), mode = mode, to = if (isMail) to else "", cc = cc, bcc = bcc,
            subject = if (isMail) subject else "", importance = importance, attachments = files,
            addSignature = isMail && signature, readReceipt = receipt,
            followUpDays = if (api && app.kind != Kind.CHAT) followUp else 0,
        ), schedule.second) }
    }

    Page(
        title = m.from, subtitle = "${app.name}${if (m.group.isNotBlank()) " · ${m.group}" else ""} · ${if (api) m.account else "via notification"}",
        onBack = { vm.back() },
        actions = {
            IconButton(onClick = { vm.go(Screen.Contact(st.brain.canon(m.from))) }) { Icon(Icons.Outlined.Person, "Contact: ${m.from}", tint = p.text) }
            IconButton(onClick = { vm.sheet = Sheet.SnoozeFor(listOf(id)) }) { Icon(Icons.Outlined.Schedule, "Snooze", tint = p.text) }
            IconButton(onClick = { vm.sheet = Sheet.Rate(listOf(id), false) }) { Icon(Icons.AutoMirrored.Outlined.Label, "Rate and label", tint = p.text) }
            IconButton(onClick = { vm.toggleDone(m) }) {
                Icon(if (m.status == Status.WAITING) Icons.Outlined.TaskAlt else Icons.AutoMirrored.Filled.Undo, if (m.status == Status.WAITING) "Mark done" else "Back to unread", tint = p.text)
            }
        },
        bottom = {
            Row(Modifier.fillMaxWidth().imePadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!api && !canSendByNotification) {
                    Button(onClick = { vm.openSourceApp(m) }, Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Text("  Reply in ${app.name}")
                    }
                } else {
                    if (api) IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.AttachFile, "Attach files", tint = p.text) }
                    Button(onClick = send, Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.Send, null)
                        Text("  " + if (schedule.second != null) "Schedule" else "Send")
                    }
                }
            }
        },
    ) {
        if (!api) Limited(app.name, canSendByNotification)

        // The conversation (chats and Teams) or the original email.
        if (app.kind == Kind.CHAT || app.kind == Kind.TEAM) ChatThread(st.brain.conversationOf(m, st.messages, System.currentTimeMillis()).ifEmpty { listOf(m) }, m.group.isNotBlank())
        else Original(m)

        if (m.invite.isNotBlank()) Invite(vm, m)

        if (isMail) {
            Box(Modifier.padding(top = 14.dp)) {
                Segmented(listOf(ReplyMode.REPLY to "Reply", ReplyMode.REPLY_ALL to "Reply all", ReplyMode.FORWARD to "Forward"), mode) {
                    mode = it
                    val base = m.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")
                    subject = (if (it == ReplyMode.FORWARD) "Fwd: " else "Re: ") + base
                    to = if (it == ReplyMode.FORWARD) "" else m.fromAddress
                }
            }
            Text("From ${m.account}", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
                label = { Text("To") }, placeholder = { Text(if (mode == ReplyMode.REPLY_ALL) "Everyone on the thread" else "") })
            if (showCc) {
                OutlinedTextField(cc, { cc = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Cc") },
                    placeholder = { Text(if (mode == ReplyMode.REPLY_ALL) "Everyone else on the thread" else "") })
                OutlinedTextField(bcc, { bcc = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Bcc") })
            } else TextButton(onClick = { showCc = true }) { Text("+ Cc / Bcc") }
            OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Subject") })
        }

        Label("Quick replies · tap to insert")
        ChipFlow { QUICK.getValue(app.kind).forEach { q -> Pill(q, false, { text = if (text.isBlank()) q else "$text $q" }) } }

        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text(if (app.kind == Kind.ISSUE) "Comment" else "Your reply") }, minLines = if (isMail) 6 else 3,
        )
        if (isMail && signature) Text("— ${st.settings.signature}", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        if (files.isNotEmpty()) Box(Modifier.padding(top = 8.dp)) {
            ChipFlow { files.forEach { f -> Pill("${f.name}  ✕", false, { files = files - f }, Icons.Outlined.AttachFile) } }
        }

        if (api) {
            Label("Sending options")
            if (isMail) {
                Text("Priority", color = p.muted, fontSize = 12.sp)
                Segmented(listOf("low" to "Low", "normal" to "Normal", "high" to "High"), importance) { importance = it }
            } else if (m.source == Source.TEAMS) {
                Text("Delivery", color = p.muted, fontSize = 12.sp)
                Segmented(listOf("normal" to "Standard", "high" to "Important", "urgent" to "Urgent"), importance) { importance = it }
            }
            Text("Send", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            ChipFlow { scheduleOptions().forEach { (l, at) -> Pill(l, schedule.first == l, { schedule = l to at }) } }
            if (isMail) {
                CheckRow("Request a read receipt", receipt) { receipt = it }
                CheckRow("Add my signature", signature) { signature = it }
            }
            if (app.kind != Kind.CHAT) {
                Text("Remind me to follow up if no answer", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                ChipFlow { listOf(0 to "Off", 1 to "1 day", 2 to "2 days", 3 to "3 days", 7 to "1 week").forEach { (d, l) -> Pill(l, followUp == d, { followUp = d }) } }
            }
        }
    }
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
