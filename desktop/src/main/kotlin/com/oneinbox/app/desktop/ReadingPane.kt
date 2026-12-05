package com.oneinbox.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.ReplyAll
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.AttachmentRef
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.ReplyMode
import com.oneinbox.app.data.ReplyRequest
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Kind
import com.oneinbox.app.domain.Message
import com.oneinbox.app.domain.RsvpResponse
import com.oneinbox.app.domain.Source
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.Avatar
import com.oneinbox.app.ui.fmtFull
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.home.Tags
import com.oneinbox.app.ui.theme.LocalPalette
import java.io.File

@Composable
fun ReadingPane(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val m = vm.openId?.let { id -> st.messages.firstOrNull { it.id == id } }
    if (m == null) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.Inbox, null, Modifier.size(56.dp), tint = p.muted.copy(alpha = 0.5f))
            Text("Pick a message to read it here", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
            Text("Right-click a message for more · Ctrl+F search · Ctrl+R refresh", color = p.muted.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        return
    }
    val app = Apps.get(m.appId)
    val now = System.currentTimeMillis()
    val thread = remember(st, m.id) { st.brain.conversationOf(m, st.messages, now).filter { it.id != m.id }.takeLast(6) }
    val draft = vm.draft?.takeIf { it.messageId == m.id }
    Column(Modifier.fillMaxSize()) {
        // Toolbar
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Bar("Reply", Icons.AutoMirrored.Outlined.Reply) { vm.startReply(m.id, ReplyMode.REPLY) }
            if (app.kind == Kind.EMAIL) {
                Bar("Reply all", Icons.AutoMirrored.Outlined.ReplyAll) { vm.startReply(m.id, ReplyMode.REPLY_ALL) }
                Bar("Forward", Icons.AutoMirrored.Outlined.Forward) { vm.startReply(m.id, ReplyMode.FORWARD) }
            }
            Box(Modifier.weight(1f))
            Bar("Done", Icons.Outlined.DoneAll) { vm.done(listOf(m.id)); vm.openId = null }
            Bar(if (m.status == Status.WAITING) "Mark read" else "Mark unread", Icons.Outlined.MarkEmailUnread) {
                if (m.status == Status.WAITING) vm.done(listOf(m.id), expand = false) else vm.unread(listOf(m.id))
            }
            Bar("Snooze", Icons.Outlined.Schedule) { vm.dialog = Dialog.Snooze(listOf(m.id)) }
            Bar("Rate & label", Icons.Outlined.Label) { vm.dialog = Dialog.Rate(listOf(m.id), false) }
            Bar("Close", Icons.Outlined.Close) { vm.openId = null; vm.draft = null }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(p.line))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 18.dp)) {
            if (m.subject.isNotBlank()) Text(m.subject, color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(m.from, m.appId, 44.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.from, color = p.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (m.fromAddress.isNotBlank() && m.fromAddress != m.from) Text("  <${m.fromAddress}>", color = p.muted, fontSize = 13.sp)
                    }
                    Text(buildString {
                        append(app.name); if (m.group.isNotBlank()) append(" · ${m.group}")
                        if (m.account.isNotBlank()) append(" · to ${m.account}")
                        if (m.source == Source.NOTIFICATION) append(" · from notification")
                    }, color = p.muted, fontSize = 12.sp)
                }
                Text(fmtFull(m.ts), color = p.muted, fontSize = 12.sp)
            }
            Box(Modifier.padding(top = 10.dp)) { Tags(m, st.brain) }
            if (m.invite.isNotBlank()) {
                Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface2).padding(14.dp)) {
                    Text("📅 " + m.invite, color = p.text, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RsvpResponse.entries.forEach { r ->
                            val on = m.inviteResponse == r
                            if (on) Button(onClick = {}) { Text(r.label) } else OutlinedButton(onClick = { vm.rsvp(m.id, r) }) { Text(r.label) }
                        }
                    }
                }
            }
            if (m.attachment.isNotBlank()) Text("📎 " + m.attachment, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            SelectionContainer {
                Text(m.body, color = p.text, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 16.dp))
            }
            if (thread.isNotEmpty()) {
                Text("Earlier in this conversation", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 24.dp, bottom = 6.dp))
                thread.reversed().forEach { t ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2)
                        .clickable { vm.open(t.id) }.padding(12.dp)) {
                        Row { Text(t.from, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f)); Text(fmtTime(t.ts, now), color = p.muted, fontSize = 12.sp) }
                        Text(t.body, color = p.muted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (draft != null) Composer(vm, st, m, draft.mode)
    }
}

@Composable
private fun Bar(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val p = LocalPalette.current
    Tip(label) {
        TextButton(onClick = onClick) {
            Icon(icon, null, Modifier.size(18.dp), tint = p.text)
            Text(" $label", color = p.text, fontSize = 13.sp)
        }
    }
}

private data class Contact(val name: String, val address: String)

/** Gmail-style reply: To/Cc/Bcc with suggestions, subject, text, attachments, send now or later. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Composer(vm: DesktopVm, st: InboxState, m: Message, startMode: ReplyMode) {
    val p = LocalPalette.current
    val app = Apps.get(m.appId)
    val target = remember(m.id, st.messages.size) { if (m.source == Source.NOTIFICATION) vm.repo.fullCopy(m) ?: m else m }
    val api = target.source != Source.NOTIFICATION
    val isMail = target.source == Source.GMAIL || target.source == Source.OUTLOOK || target.source == Source.IMAP
    val contacts = remember(st.messages.size) {
        st.messages.filter { it.fromAddress.contains('@') }.groupBy { it.fromAddress.lowercase() }
            .map { (_, ms) -> Contact(ms.first().from, ms.first().fromAddress) to ms.size }.sortedByDescending { it.second }.map { it.first }
    }
    var mode by remember(m.id, startMode) { mutableStateOf(startMode) }
    var text by remember(m.id) { mutableStateOf(m.draft) }
    val to = remember(m.id, mode) { mutableStateListOf<String>().apply { if (mode != ReplyMode.FORWARD) target.fromAddress.takeIf { it.contains('@') }?.let { add(it) } } }
    val cc = remember(m.id) { mutableStateListOf<String>() }
    val bcc = remember(m.id) { mutableStateListOf<String>() }
    var showCc by remember(m.id) { mutableStateOf(false) }
    val base = target.subject.replace(Regex("^((re|fwd?):\\s*)+", RegexOption.IGNORE_CASE), "")
    var subject by remember(m.id, mode) { mutableStateOf((if (mode == ReplyMode.FORWARD) "Fwd: " else "Re: ") + base) }
    var importance by remember(m.id) { mutableStateOf("normal") }
    var signature by remember(m.id) { mutableStateOf(true) }
    var followUp by remember(m.id) { mutableStateOf(st.settings.followUpDays) }
    val files = remember(m.id) { mutableStateListOf<AttachmentRef>() }
    var sending by remember { mutableStateOf(false) }
    var laterMenu by remember { mutableStateOf(false) }
    var sent by remember(m.id) { mutableStateOf(false) }

    val latest = rememberUpdatedState(text)
    val wasSent = rememberUpdatedState(sent)
    DisposableEffect(m.id) { onDispose { if (!wasSent.value && latest.value != m.draft) vm.saveDraft(m.id, latest.value) } }

    if (!api) {
        Column(Modifier.fillMaxWidth().background(p.surface).padding(18.dp)) {
            Text("This message came from a ${app.name} notification.", color = p.text, fontWeight = FontWeight.SemiBold)
            Text("Answer it in ${app.name} — One Inbox can't send through ${app.name} on Windows. Marking it done here also marks it done on your phone (with sync on).",
                color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.done(listOf(m.id)); vm.draft = null }) { Text("Mark done") }
                OutlinedButton(onClick = { vm.draft = null }) { Text("Close") }
            }
        }
        return
    }

    fun send(at: Long?) {
        when {
            text.isBlank() && files.isEmpty() && mode != ReplyMode.FORWARD -> vm.say("Write a reply first")
            isMail && mode == ReplyMode.FORWARD && to.isEmpty() -> vm.say("Add who to forward to")
            else -> {
                sending = true
                val toLine = if (isMail && mode == ReplyMode.REPLY_ALL) "" else if (isMail) to.joinToString(", ") else ""
                val ccLine = if (isMail && mode == ReplyMode.REPLY_ALL) (to.filterNot { it.equals(target.fromAddress, true) } + cc).joinToString(", ") else cc.joinToString(", ")
                vm.send(m.id, ReplyRequest(
                    text = text.trim(), mode = if (isMail) mode else ReplyMode.REPLY, to = toLine, cc = ccLine, bcc = bcc.joinToString(", "),
                    subject = if (isMail) subject else "", importance = importance, attachments = files.toList(),
                    addSignature = isMail && signature, followUpDays = if (app.kind != Kind.CHAT) followUp else 0,
                ), at) { ok -> sending = false; if (ok) sent = true }
            }
        }
    }

    Column(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 18.dp, vertical = 12.dp)
        .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.Enter) { send(null); true } else false }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when (mode) { ReplyMode.REPLY -> "Reply"; ReplyMode.REPLY_ALL -> "Reply all"; ReplyMode.FORWARD -> "Forward" } +
                " · from ${target.account.ifBlank { app.name }}", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (isMail) ReplyMode.entries.forEach { md ->
                TextButton(onClick = { mode = md }) {
                    Text(when (md) { ReplyMode.REPLY -> "Reply"; ReplyMode.REPLY_ALL -> "All"; ReplyMode.FORWARD -> "Forward" },
                        color = if (mode == md) p.accent else p.muted, fontSize = 12.sp, fontWeight = if (mode == md) FontWeight.Bold else FontWeight.Normal)
                }
            }
            IconButton(onClick = { vm.draft = null }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, "Close", Modifier.size(18.dp), tint = p.muted) }
        }
        if (isMail) {
            RecipientField("To", to, contacts, trailing = { if (!showCc) TextButton(onClick = { showCc = true }) { Text("Cc Bcc") } })
            if (showCc) { RecipientField("Cc", cc, contacts); RecipientField("Bcc", bcc, contacts) }
            Line("Subject") { Plain(subject, { subject = it }) }
        }
        Box(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 110.dp, max = 260.dp).clip(RoundedCornerShape(10.dp))
            .border(1.dp, p.line, RoundedCornerShape(10.dp)).padding(12.dp)) {
            if (text.isEmpty()) Text("Write your reply… (Ctrl+Enter to send)", color = p.muted, fontSize = 14.sp)
            BasicTextField(text, { text = it }, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                textStyle = TextStyle(color = p.text, fontSize = 14.sp, lineHeight = 20.sp), cursorBrush = SolidColor(p.accent))
        }
        if (files.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            files.forEach { f ->
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(p.surface2).padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("📎 ${f.name}", color = p.text, fontSize = 12.sp)
                    Icon(Icons.Outlined.Close, "Remove", Modifier.padding(start = 4.dp).size(14.dp).clickable { files.remove(f) }, tint = p.muted)
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { send(null) }, enabled = !sending) { Text(if (sending) "Sending…" else "Send") }
            Box {
                OutlinedButton(onClick = { laterMenu = true }, enabled = !sending) { Text("Send later") }
                DropdownMenu(laterMenu, { laterMenu = false }) {
                    com.oneinbox.app.domain.Snooze.options(System.currentTimeMillis()).forEach { o ->
                        DropdownMenuItem(text = { Text(o.label) }, onClick = { laterMenu = false; send(o.at) })
                    }
                }
            }
            if (isMail || app.kind == Kind.TEAM) Tip("Attach files") {
                IconButton(onClick = { pickFiles().forEach { files += it } }) { Icon(Icons.Outlined.AttachFile, "Attach", tint = p.text) }
            }
            Box(Modifier.weight(1f))
            if (isMail) {
                Checkbox(signature, { signature = it }); Text("Signature", color = p.muted, fontSize = 12.sp)
                Box(Modifier.width(8.dp))
                Text("Importance", color = p.muted, fontSize = 12.sp)
                listOf("low", "normal", "high").forEach { i ->
                    TextButton(onClick = { importance = i }) { Text(i.replaceFirstChar { it.uppercase() }, color = if (importance == i) p.accent else p.muted, fontSize = 12.sp) }
                }
            }
            if (app.kind != Kind.CHAT) {
                Text("Remind me", color = p.muted, fontSize = 12.sp)
                listOf(0 to "Off", 1 to "1d", 3 to "3d", 7 to "7d").forEach { (d, l) ->
                    TextButton(onClick = { followUp = d }) { Text(l, color = if (followUp == d) p.accent else p.muted, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun Line(label: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.muted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
        Box(Modifier.weight(1f)) { content() }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(p.line))
}

@Composable
private fun Plain(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null) {
    val p = LocalPalette.current
    BasicTextField(value, onChange, modifier.fillMaxWidth().onPreviewKeyEvent { e ->
        if (onDone != null && e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.Comma || e.key == Key.Semicolon)) { onDone(); true } else false
    }, singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipientField(label: String, list: MutableList<String>, contacts: List<Contact>, trailing: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    fun nameOf(a: String) = contacts.firstOrNull { it.address.equals(a, true) }?.name
    fun add(a: String) { val t = a.trim().trimEnd(',', ';'); if (t.isNotEmpty() && list.none { it.equals(t, true) }) list += t; q = "" }
    Line(label) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEach { a ->
                        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(p.surface2).padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(nameOf(a) ?: a, color = p.text, fontSize = 13.sp)
                            Icon(Icons.Outlined.Close, "Remove $a", Modifier.padding(start = 4.dp).size(14.dp).clickable { list.remove(a) }, tint = p.muted)
                        }
                    }
                    Box(Modifier.width(220.dp).padding(vertical = 4.dp)) { Plain(q, { q = it }, onDone = { add(q) }) }
                }
                trailing()
            }
            val needle = q.trim().lowercase()
            if (needle.length >= 1) {
                val hits = contacts.filter { (it.name.lowercase().contains(needle) || it.address.lowercase().contains(needle)) && list.none { a -> a.equals(it.address, true) } }.take(5)
                hits.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { add(c.address) }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.name, null, 24.dp)
                        Text(c.name, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(c.address, color = p.muted, fontSize = 12.sp)
                    }
                }
                if (needle.contains('@') && hits.none { it.address.equals(needle, true) }) {
                    Text("Add “${q.trim()}”", color = p.accent, fontSize = 13.sp, modifier = Modifier.clickable { add(q) }.padding(vertical = 6.dp))
                }
            }
        }
    }
}

/** Windows file picker for attachments. */
private fun pickFiles(): List<AttachmentRef> {
    val d = java.awt.FileDialog(null as java.awt.Frame?, "Attach files", java.awt.FileDialog.LOAD)
    d.isMultipleMode = true
    d.isVisible = true
    return d.files.orEmpty().map { f: File ->
        AttachmentRef(f.toURI().toString(), f.name, runCatching { java.nio.file.Files.probeContentType(f.toPath()) }.getOrNull() ?: "application/octet-stream", f.length())
    }
}

