package com.oneinbox.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.FilterDto
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.ConvFilter
import com.oneinbox.app.domain.DateRange
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.Snooze
import com.oneinbox.app.domain.StatusFilter
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.fmtFull
import com.oneinbox.app.ui.theme.LocalPalette
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun Dialogs(vm: DesktopVm, st: InboxState) {
    when (val d = vm.dialog) {
        null -> {}
        is Dialog.Rate -> RateDialog(vm, st, d.ids, d.multi)
        is Dialog.Snooze -> SnoozeDialog(vm, st, d.ids, d.sent)
        is Dialog.EditFilter -> FilterDialog(vm, st, d.sectionId)
        is Dialog.EditSection -> SectionDialog(vm, st, d.sectionId)
        is Dialog.Connect -> ConnectDialog(vm, st, d.kind)
        Dialog.WindowsSetup -> WindowsSetupDialog(vm)
        Dialog.CloudSetup -> CloudSetupDialog(vm)
        Dialog.AddApp -> AddAppDialog(vm, st)
    }
}

/** A centered card over a dimmed window. Clicking outside or pressing Esc closes it. */
@Composable
fun DialogFrame(
    title: String, subtitle: String = "", onDismiss: () -> Unit, width: Dp = 560.dp,
    footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = width).fillMaxWidth(0.92f).heightIn(max = 820.dp).padding(vertical = 24.dp)
            .shadow(24.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(p.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (subtitle.isNotBlank()) Text(subtitle, color = p.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close", tint = p.text) }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 14.dp), content = content)
            if (footer != null) Box(Modifier.fillMaxWidth().background(p.surface2.copy(alpha = 0.5f)).padding(horizontal = 22.dp, vertical = 12.dp)) { footer() }
        }
    }
}

@Composable
fun Footer(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = content)

// ---------------- rate, categorize, label ----------------

@Composable
private fun RateDialog(vm: DesktopVm, st: InboxState, ids: List<String>, multi: Boolean) {
    val p = LocalPalette.current
    val m = st.messages.firstOrNull { it.id == ids.first() } ?: run { vm.dialog = null; return }
    val brain = st.brain
    val name = brain.canon(m.from)
    var rating by remember { mutableStateOf(if (multi) null else m.rating) }
    var categories by remember { mutableStateOf(if (multi) emptyList() else m.categories) }
    var labels by remember { mutableStateOf(if (multi) emptyList() else m.labels) }
    var alsoSender by remember { mutableStateOf(false) }
    var makeRule by remember { mutableStateOf(false) }
    var vip by remember { mutableStateOf(name in st.user.vips) }
    val learner = brain.learner
    val sr = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.RATING, name) else emptyList()
    val sc = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.CATEGORY, name).filter { it.share >= 0.2 }.map { it.value }.filter { it in st.user.categories && it !in categories }.take(3) else emptyList()
    val sl = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.LABEL, name).map { it.value }.filter { it in st.user.labels && it !in labels }.take(4) else emptyList()
    val others = if (multi) 0 else st.messages.count { it.from == m.from && it.id != m.id }

    DialogFrame("Rate & label", if (multi) "${ids.size} selected messages" else "${m.from} · ${m.subject.ifBlank { m.body.take(60) }}", { vm.dialog = null },
        footer = { Footer {
            OutlinedButton(onClick = { vm.dialog = null }) { Text("Cancel") }
            Button(onClick = { vm.rate(ids, multi, rating, categories, labels, alsoSender, makeRule, if (multi) null else vip) }) { Text("Save") }
        } }) {
        Label("Importance", top = 6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Rating.entries.forEach { r ->
                val on = rating == r
                Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                    .border(if (on) 2.dp else 1.dp, if (on) p.accent else p.line, RoundedCornerShape(12.dp))
                    .background(if (on) p.accent.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { rating = if (on) null else r }.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(p.rating(r)))
                        Text(" " + r.label, color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    if (sr.firstOrNull()?.value == r.key) Text("✦ Suggested", color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        sr.firstOrNull()?.let { Text("✦ " + Learner.reason(it, m, name), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        brain.ruleFor(m).rule?.takeIf { !multi }?.let { Text("Rule: " + brain.ruleText(it), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        if (!multi) Box(Modifier.padding(top = 10.dp)) { Pill("★ VIP — always put $name on top", vip, { vip = !vip }) }
        Label("Categories")
        TagPicker("category", "", categories, st.user.categories, sc, { categories = it }, vm::addCategory)
        Label("Labels")
        TagPicker("label", "#", labels, st.user.labels, sl, { labels = it }, vm::addLabel)
        if (!multi) {
            CheckRow("Always do this for messages from $name (creates a rule)", makeRule) { makeRule = it }
            if (others > 0) CheckRow("Also apply to the other $others messages from ${m.from}", alsoSender) { alsoSender = it }
        }
    }
}

/** Categories and labels work the same way: chosen chips, find or create, suggestions, the full list. */
@Composable
private fun TagPicker(noun: String, prefix: String, chosen: List<String>, all: List<String>, suggested: List<String>,
                      onChange: (List<String>) -> Unit, create: (String) -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    val plural = if (noun.endsWith("y")) noun.dropLast(1) + "ies" else noun + "s"
    ChipFlow {
        if (chosen.isEmpty()) Text("No $plural yet", color = p.muted, fontSize = 13.sp)
        chosen.forEach { v -> Pill("$prefix$v  ✕", true, { onChange(chosen - v) }) }
    }
    val addOrCreate = {
        val t = query.trim()
        if (t.isNotEmpty()) {
            val existing = all.firstOrNull { it.equals(t, true) }
            if (existing == null) create(t)
            val v = existing ?: t
            if (v !in chosen) onChange(chosen + v)
            query = ""
        }
    }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp).onEnter { addOrCreate() }, singleLine = true,
        label = { Text("Find or create a $noun") })
    Column(Modifier.padding(top = 8.dp)) {
        if (query.isNotBlank()) {
            ChipFlow {
                all.filter { it.contains(query.trim(), true) && it !in chosen }.forEach { v -> Pill("$prefix$v", false, { onChange(chosen + v); query = "" }) }
                if (all.none { it.equals(query.trim(), true) }) Pill("Create “${query.trim()}”", false, addOrCreate, Icons.Outlined.Add)
            }
        } else {
            if (suggested.isNotEmpty()) {
                Text("✦ Suggested from how you sorted similar messages", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                ChipFlow { suggested.forEach { v -> Pill("✦ $prefix$v", false, { onChange(chosen + v) }) } }
            }
            Text("All $plural", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            ChipFlow { all.filter { it !in chosen && it !in suggested }.forEach { v -> Pill("$prefix$v", false, { onChange(chosen + v) }) } }
        }
    }
}

fun Modifier.onEnter(action: () -> Unit) = onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { action(); true } else false
}

@Composable
fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(text, color = LocalPalette.current.text, fontSize = 14.sp)
    }
}

// ---------------- snooze ----------------

@Composable
private fun SnoozeDialog(vm: DesktopVm, st: InboxState, ids: List<String>, sent: Boolean) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val weekStart = java.time.DayOfWeek.of(st.settings.weekStart)
    var day by remember { mutableStateOf(LocalDate.now().plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE)) }
    var time by remember { mutableStateOf("09:00") }
    val pick: (Long) -> Unit = { at -> if (sent) vm.snoozeSent(ids, at) else vm.snooze(ids, at) }
    DialogFrame(if (sent) "Remind me later" else "Snooze" + if (ids.size > 1) " ${ids.size} messages" else "",
        if (sent) "When to remind you again if there's no answer" else "Hidden until then, then back on top of Unread", { vm.dialog = null }, width = 460.dp) {
        Snooze.options(now, weekStart = weekStart).forEach { o ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { pick(o.at) }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(o.label, color = p.text, fontSize = 15.sp)
                    Text(fmtFull(o.at), color = p.muted, fontSize = 12.sp)
                }
                Icon(Icons.Outlined.Schedule, null, tint = p.muted)
            }
        }
        Label("Pick a date and time")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(day, { day = it }, Modifier.weight(1f), singleLine = true, label = { Text("Date (YYYY-MM-DD)") })
            OutlinedTextField(time, { time = it }, Modifier.width(110.dp), singleLine = true, label = { Text("Time") })
            Button(onClick = {
                val at = runCatching { LocalDateTime.of(LocalDate.parse(day.trim()), LocalTime.parse(time.trim().padStart(5, '0'))).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
                if (at == null || at <= System.currentTimeMillis()) vm.say("Pick a date and time in the future") else pick(at)
            }) { Text("Set") }
        }
    }
}

// ---------------- filters ----------------

@Composable
fun FilterForm(st: InboxState, f: Filter, onChange: (Filter) -> Unit) {
    val now = System.currentTimeMillis()
    val visible = st.brain.visible(st.messages, now)
    val apps = (visible.map { it.appId } + st.accounts.map { it.appId }).distinct()
    val senders = visible.map { st.brain.canon(it.from) }.distinct().sorted()
    val groups = visible.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
    fun <T> toggle(set: Set<T>, v: T) = if (v in set) set - v else set + v
    OutlinedTextField(f.q, { onChange(f.copy(q = it)) }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, label = { Text("Words anywhere in the message") })
    Label("Source app")
    ChipFlow { apps.forEach { a -> Pill(Apps.get(a).name, a in f.apps, { onChange(f.copy(apps = toggle(f.apps, a))) }) } }
    Label("Ratings, categories and labels to match")
    ChipFlow {
        Pill("Mine and automatic", f.includeAuto, { onChange(f.copy(includeAuto = true)) })
        Pill("Only the ones I set", !f.includeAuto, { onChange(f.copy(includeAuto = false)) })
    }
    Label("Rating")
    ChipFlow {
        Rating.entries.forEach { r -> Pill(r.label, r.key in f.ratings, { onChange(f.copy(ratings = toggle(f.ratings, r.key))) }) }
        Pill("Not rated", "none" in f.ratings, { onChange(f.copy(ratings = toggle(f.ratings, "none"))) })
    }
    Label("Category")
    ChipFlow { st.user.categories.forEach { c -> Pill(c, c in f.categories, { onChange(f.copy(categories = toggle(f.categories, c))) }) } }
    Label("Label")
    ChipFlow { st.user.labels.forEach { l -> Pill("#$l", l in f.labels, { onChange(f.copy(labels = toggle(f.labels, l))) }) } }
    Label("Sender")
    ChipFlow { senders.take(40).forEach { s -> Pill(s, s in f.senders, { onChange(f.copy(senders = toggle(f.senders, s))) }) } }
    if (groups.isNotEmpty()) {
        Label("Group / channel")
        ChipFlow { groups.forEach { g -> Pill(g, g in f.groups, { onChange(f.copy(groups = toggle(f.groups, g))) }) } }
    }
    Label("Subject contains")
    OutlinedTextField(f.subject, { onChange(f.copy(subject = it)) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("e.g. invoice") })
    Label("Date")
    ChipFlow {
        Pill("Any time", f.date == null, { onChange(f.copy(date = null)) })
        DateRange.entries.forEach { d -> Pill(d.label, f.date == d, { onChange(f.copy(date = d)) }) }
    }
    Label("Status")
    ChipFlow {
        Pill("Any", f.status == null, { onChange(f.copy(status = null)) })
        StatusFilter.entries.forEach { s -> Pill(s.label, f.status == s, { onChange(f.copy(status = s)) }) }
    }
    Label("Conversation")
    ChipFlow {
        Pill("Any", f.conv == null, { onChange(f.copy(conv = null)) })
        ConvFilter.entries.forEach { c -> Pill(c.label, f.conv == c, { onChange(f.copy(conv = c)) }) }
    }
    Label("More")
    ChipFlow {
        Pill("Has attachment", f.attachment, { onChange(f.copy(attachment = !f.attachment)) })
        Pill("Mentions me", f.mention, { onChange(f.copy(mention = !f.mention)) })
        Pill("Auto-rated", f.autoRated, { onChange(f.copy(autoRated = !f.autoRated)) })
        Pill("VIP senders", f.vip, { onChange(f.copy(vip = !f.vip)) })
    }
}

@Composable
private fun FilterDialog(vm: DesktopVm, st: InboxState, sectionId: String?) {
    val section = st.user.sections.firstOrNull { it.id == sectionId }
    var f by remember { mutableStateOf(if (sectionId == null) st.user.globalFilter.toDomain() else section?.filter?.toDomain() ?: Filter()) }
    val now = System.currentTimeMillis()
    val n = st.messages.count { f.matches(it, st.brain, now) }
    DialogFrame("Filter", if (sectionId == null) "Applies to every section" else "Only “${section?.let { sectionTitle(it, st) }}”", { vm.dialog = null },
        footer = { Footer {
            OutlinedButton(onClick = { f = Filter() }) { Text("Clear") }
            Button(onClick = { vm.setFilter(sectionId, f); vm.dialog = null }) { Text("Apply · $n match") }
        } }) { FilterForm(st, f) { f = it } }
}

// ---------------- sections ----------------

@Composable
private fun SectionDialog(vm: DesktopVm, st: InboxState, sectionId: String?) {
    val existing = st.user.sections.firstOrNull { it.id == sectionId }
    var name by remember { mutableStateOf(existing?.title.orEmpty()) }
    var f by remember { mutableStateOf(existing?.filter?.toDomain() ?: Filter()) }
    val isCustom = existing == null || existing.type == "custom"
    DialogFrame(if (existing == null) "New section" else "Edit “${sectionTitle(existing, st)}”", "Name, filter and place on the home screen", { vm.dialog = null },
        footer = { Footer {
            if (existing != null) TextButton(onClick = { vm.removeSection(existing.id); vm.dialog = null }) { Text("Remove section") }
            Box(Modifier.weight(1f))
            OutlinedButton(onClick = { vm.dialog = null }) { Text("Cancel") }
            Button(onClick = {
                val title = name.trim().ifBlank { if (isCustom) f.chips().take(2).joinToString(" + ") { it.third }.ifBlank { "Custom section" } else "" }
                vm.saveSection((existing ?: SectionDto(Repo.id(), "custom")).copy(title = title, filter = FilterDto.from(f)))
                vm.dialog = null
            }) { Text("Save") }
        } }) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
            label = { Text(if (isCustom) "Section name" else "Name (empty = default)") })
        if (existing != null) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.moveSection(existing.id, -1) }) { Text("Move up") }
            OutlinedButton(onClick = { vm.moveSection(existing.id, 1) }) { Text("Move down") }
        }
        FilterForm(st, f) { f = it }
    }
}

private object Repo { fun id() = java.util.UUID.randomUUID().toString() }

// ---------------- toast ----------------

@Composable
fun BoxScope.ToastHost(vm: DesktopVm) {
    val p = LocalPalette.current
    val t = vm.toast ?: return
    LaunchedEffect(t.id) { kotlinx.coroutines.delay(if (t.undo != null) 6000 else 3500); if (vm.toast?.id == t.id) vm.toast = null }
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).widthIn(max = 560.dp).shadow(12.dp, RoundedCornerShape(12.dp))
        .clip(RoundedCornerShape(12.dp)).background(if (p.dark) Color(0xFFE6EAF0) else Color(0xFF1F2733)).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(t.text, color = if (p.dark) Color(0xFF0B0E13) else Color.White, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp).weight(1f, fill = false))
        t.undo?.let { u -> TextButton(onClick = { vm.toast = null; vm.launch { u() } }) { Text("Undo", color = if (p.dark) Color(0xFF0F766E) else Color(0xFF2DD4BF), fontWeight = FontWeight.Bold) } }
    }
}
