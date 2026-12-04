package com.oneinbox.app.ui.sheets

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.appId
import com.oneinbox.app.data.Repository
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.ConvFilter
import com.oneinbox.app.domain.DateRange
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Learner
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.Snooze
import com.oneinbox.app.domain.StatusFilter
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.Avatar
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Segmented
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.SheetFrame
import com.oneinbox.app.ui.fmtFull
import com.oneinbox.app.ui.home.MessageRow
import com.oneinbox.app.ui.theme.LocalPalette
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar

@Composable
fun SheetHost(vm: MainViewModel, st: InboxState) {
    when (val s = vm.sheet) {
        is Sheet.Rate -> RateSheet(vm, st, s.ids, s.multi)
        is Sheet.SnoozeFor -> SnoozeSheet(vm, s.ids)
        is Sheet.FilterFor -> FilterSheet(vm, st, s.sectionId)
        is Sheet.FollowUp -> FollowUpSheet(vm, st, s.id)
        Sheet.NewRule -> NewRuleSheet(vm, st)
        Sheet.Vips -> VipSheet(vm, st)
        Sheet.AddSection -> AddSectionSheet(vm, st)
        Sheet.Digest -> DigestSheet(vm, st)
        null -> {}
    }
}

@Composable
private fun Footer(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

// ---------------- rate, categorize, label ----------------

@Composable
fun RateSheet(vm: MainViewModel, st: InboxState, ids: List<String>, multi: Boolean) {
    val p = LocalPalette.current
    val m = st.messages.firstOrNull { it.id == ids.first() } ?: run { vm.sheet = null; return }
    val brain = st.brain
    val name = brain.canon(m.from)
    var rating by remember { mutableStateOf(if (multi) null else m.rating) }
    var category by remember { mutableStateOf(if (multi) "" else m.category) }
    var labels by remember { mutableStateOf(if (multi) emptyList() else m.labels) }
    var query by remember { mutableStateOf("") }
    var newCat by remember { mutableStateOf<String?>(null) }
    var alsoSender by remember { mutableStateOf(false) }
    var makeRule by remember { mutableStateOf(false) }
    var vip by remember { mutableStateOf(name in st.user.vips) }
    val learner = brain.learner
    val sr = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.RATING, name) else emptyList()
    val sc = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.CATEGORY, name).filter { it.share >= 0.2 }.take(2).map { it.value } else emptyList()
    val sl = if (st.settings.suggest && !multi) learner.suggest(m, Learner.What.LABEL, name).map { it.value }.filter { it in st.user.labels && it !in labels }.take(4) else emptyList()
    val others = if (multi) 0 else st.messages.count { it.from == m.from && it.id != m.id }

    SheetFrame(
        "Rate & label", if (multi) "${ids.size} selected messages" else "${m.from} · ${m.subject}", { vm.sheet = null },
        footer = { Footer {
            OutlinedButton(onClick = { vm.sheet = null }) { Text("Cancel") }
            Button(onClick = { vm.rate(ids, multi, rating, category, labels, alsoSender, makeRule, if (multi) null else vip) }, modifier = Modifier.weight(1f)) { Text("Save") }
        } },
    ) {
        Label("Importance", top = 4.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Rating.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { r ->
                        val on = rating == r
                        Row(
                            Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
                                .border(if (on) 2.dp else 1.dp, if (on) p.accent else p.line, RoundedCornerShape(14.dp))
                                .background(if (on) p.accent.copy(alpha = 0.12f) else p.bg)
                                .clickable(role = Role.RadioButton) { rating = if (on) null else r }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(p.rating(r)))
                            Column {
                                Text(r.label, color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (sr.firstOrNull()?.value == r.key) Text("✦ Suggested", color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
        sr.firstOrNull()?.let { Text("✦ " + Learner.reason(it, m, name), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        brain.ruleFor(m).rule?.takeIf { !multi }?.let { Text("Rule: " + brain.ruleText(it), color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        if (!multi) Box(Modifier.padding(top = 10.dp)) { Pill("★ VIP — always put $name on top", vip, { vip = !vip }) }

        Label("Category")
        ChipFlow {
            (sc + st.user.categories.filter { it !in sc }).forEach { c ->
                Pill((if (c in sc && category != c) "✦ " else "") + c, category == c, { category = if (category == c) "" else c })
            }
            Pill("New category", false, { newCat = "" }, Icons.Outlined.Add)
        }
        newCat?.let { nc ->
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nc, { newCat = it }, Modifier.weight(1f), label = { Text("Category name") }, singleLine = true)
                Button(onClick = { if (nc.isNotBlank()) { vm.addCategory(nc); category = nc.trim(); newCat = null } }) { Text("Add") }
            }
        }

        Label("Labels")
        ChipFlow {
            if (labels.isEmpty()) Text("No labels yet", color = p.muted, fontSize = 13.sp)
            labels.forEach { l -> Pill("#$l  ✕", true, { labels = labels - l }) }
        }
        val addOrCreate = {
            val t = query.trim()
            if (t.isNotEmpty()) {
                val existing = st.user.labels.firstOrNull { it.equals(t, true) }
                if (existing == null) vm.addLabel(t)
                val v = existing ?: t
                if (v !in labels) labels = labels + v
                query = ""
            }
        }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true,
            label = { Text("Find or create a label") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { addOrCreate() }),
        )
        Column(Modifier.padding(top = 8.dp)) {
            if (query.isNotBlank()) {
                ChipFlow {
                    st.user.labels.filter { it.contains(query.trim(), true) && it !in labels }.forEach { l -> Pill("#$l", false, { labels = labels + l; query = "" }) }
                    if (st.user.labels.none { it.equals(query.trim(), true) }) Pill("Create “${query.trim()}”", false, addOrCreate, Icons.Outlined.Add)
                }
            } else {
                if (sl.isNotEmpty()) {
                    Text("✦ Suggested from how you labelled similar messages", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                    ChipFlow { sl.forEach { l -> Pill("✦ #$l", false, { labels = labels + l }) } }
                }
                Text("All labels", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                ChipFlow { st.user.labels.filter { it !in labels && it !in sl }.forEach { l -> Pill("#$l", false, { labels = labels + l }) } }
            }
        }
        if (!multi) {
            CheckRow("Always do this for messages from $name (creates a rule)", makeRule) { makeRule = it }
            if (others > 0) CheckRow("Also apply to the other $others messages from ${m.from}", alsoSender) { alsoSender = it }
        }
    }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Checkbox) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(text, color = LocalPalette.current.text, fontSize = 14.sp)
    }
}

// ---------------- snooze ----------------

@Composable
fun SnoozeSheet(vm: MainViewModel, ids: List<String>) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val weekStart = java.time.DayOfWeek.of(vm.state.value.settings.weekStart)
    SheetFrame("Snooze" + if (ids.size > 1) " ${ids.size} messages" else "", "Hidden until then, then back on top of Unread", { vm.sheet = null }) {
        Snooze.options(now, weekStart = weekStart).forEach { o ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { vm.snooze(ids, o.at) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(o.label, color = p.text, fontSize = 15.sp)
                    Text(fmtFull(o.at), color = p.muted, fontSize = 12.sp)
                }
                Icon(Icons.Outlined.Schedule, null, tint = p.muted)
            }
        }
        OutlinedButton(onClick = {
            val c = Calendar.getInstance()
            DatePickerDialog(ctx, { _, y, mo, d ->
                TimePickerDialog(ctx, { _, h, mi ->
                    val at = LocalDateTime.of(y, mo + 1, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    vm.snooze(ids, at)
                }, 9, 0, true).show()
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Pick a date and time") }
    }
}

// ---------------- filters (also used by Search) ----------------

@Composable
fun FilterForm(st: InboxState, f: Filter, onChange: (Filter) -> Unit) {
    val now = System.currentTimeMillis()
    val visible = st.brain.visible(st.messages, now)
    val apps = (visible.map { it.appId } + st.accounts.map { it.appId }).distinct()
    val senders = visible.map { st.brain.canon(it.from) }.distinct().sorted()
    val groups = visible.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
    fun <T> toggle(set: Set<T>, v: T) = if (v in set) set - v else set + v

    Label("Source app")
    ChipFlow { apps.forEach { a -> Pill(Apps.get(a).name, a in f.apps, { onChange(f.copy(apps = toggle(f.apps, a))) }) } }
    Label("Ratings, categories and labels to match")
    ChipFlow {
        Pill("Mine and automatic", f.includeAuto, { onChange(f.copy(includeAuto = true)) })
        Pill("Only the ones I set", !f.includeAuto, { onChange(f.copy(includeAuto = false)) })
    }
    Text(if (f.includeAuto) "Includes ratings from learning and rules, and categories and labels from rules."
        else "Ignores automatic ratings, categories and labels — matches only what you set yourself.",
        color = LocalPalette.current.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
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
fun FilterSheet(vm: MainViewModel, st: InboxState, sectionId: String?) {
    val isNew = sectionId == "new"
    val section = st.user.sections.firstOrNull { it.id == sectionId }
    var f by remember { mutableStateOf(if (sectionId == null) st.user.globalFilter.toDomain() else section?.filter?.toDomain() ?: Filter()) }
    var name by remember { mutableStateOf("") }
    val now = System.currentTimeMillis()
    val n = st.messages.count { f.matches(it, st.brain, now) }
    SheetFrame(
        if (isNew) "New section" else "Filter",
        when { isNew -> "Pick any combination of filters"; sectionId == null -> "Applies to every section"; else -> "Only this section" },
        { vm.sheet = null },
        footer = { Footer {
            OutlinedButton(onClick = { f = Filter() }) { Text("Clear") }
            Button(onClick = {
                if (isNew) vm.addSection(SectionType.CUSTOM, name.ifBlank { f.chips().take(2).joinToString(" + ") { it.third }.ifBlank { "Custom section" } }, f)
                else { vm.setFilter(sectionId, f); vm.sheet = null }
            }, Modifier.weight(1f)) { Text(if (isNew) "Add section · $n" else "Apply · $n match") }
        } },
    ) {
        if (isNew) OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Section name") }, singleLine = true)
        OutlinedTextField(f.q, { f = f.copy(q = it) }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
            label = { Text("Text or query") }, placeholder = { Text("words, or from: app: label: rate:") })
        FilterForm(st, f) { f = it }
    }
}

// ---------------- follow-ups ----------------

@Composable
fun FollowUpSheet(vm: MainViewModel, st: InboxState, id: String) {
    val p = LocalPalette.current
    val s = st.sent.firstOrNull { it.id == id } ?: run { vm.sheet = null; return }
    val now = System.currentTimeMillis()
    val overdue = s.due < now
    var text by remember { mutableStateOf("Hi ${s.to.substringBefore(' ')}, just following up on “${s.subject}”. Any update?") }
    SheetFrame("Follow up with ${s.to}", "${Apps.get(s.appId).name} · you wrote ${fmtFull(s.ts)}", { vm.sheet = null },
        footer = { Footer {
            OutlinedButton(onClick = { vm.setSentState(id, SentState.ANSWERED) }) { Text("They answered") }
            OutlinedButton(onClick = { vm.setSentState(id, SentState.STOPPED) }) { Text("Stop") }
            Button(onClick = {
                val target = s.replyToId
                if (target.isNotBlank() && st.messages.any { it.id == target }) {
                    vm.reply(target, com.oneinbox.app.data.ReplyRequest(text = text), null)
                }
                vm.followUpSent(id)
            }, Modifier.weight(1f)) { Text("Send") }
        } },
    ) {
        Text(s.subject, color = p.text, fontWeight = FontWeight.Bold)
        Text(if (overdue) "No answer yet — follow-up was due ${Snooze.describe(s.due, now)}" else "Reminder set for ${Snooze.describe(s.due, now)}",
            color = if (overdue) p.important else p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("Follow-up message") }, minLines = 3)
        if (s.replyToId.isBlank() || st.messages.none { it.id == s.replyToId }) Text(
            "The original message is no longer here, so send the follow-up from ${Apps.get(s.appId).name}. Tapping Send just resets the reminder.",
            color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

// ---------------- rules, VIPs, sections, digest ----------------

@Composable
fun NewRuleSheet(vm: MainViewModel, st: InboxState) {
    var field by remember { mutableStateOf(RuleField.FROM) }
    var value by remember { mutableStateOf("") }
    var rating by remember { mutableStateOf<Rating?>(Rating.IMPORTANT) }
    var category by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var vip by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    val brain = st.brain
    val candidate = Rule("preview", field, value, rating, category, label, vip)
    val matches = if (value.isBlank()) 0 else st.messages.count { brain.ruleMatches(candidate, it) }
    val suggestions = when (field) {
        RuleField.FROM -> st.messages.map { brain.canon(it.from) }.distinct().sorted()
        RuleField.GROUP -> st.messages.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
        RuleField.APP -> st.messages.map { it.appId }.distinct()
        RuleField.SUBJECT -> emptyList()
    }.filter { value.isBlank() || it.contains(value, true) }.take(12)
    SheetFrame("New rule", "Applies to existing and new messages", { vm.sheet = null },
        footer = { Footer {
            OutlinedButton(onClick = { vm.sheet = null }) { Text("Cancel") }
            Button(onClick = {
                if (value.isBlank()) vm.say("Fill in who or what the rule is for")
                else if (rating == null && category.isBlank() && label.isBlank() && !vip) vm.say("Choose at least one thing the rule does")
                else { vm.addRule(candidate.copy(id = Repository.newId(), value = value.trim())); vm.sheet = null }
            }, Modifier.weight(1f)) { Text("Save rule") }
        } },
    ) {
        Label("When", top = 4.dp)
        Segmented(RuleField.entries.map { it to it.label.substringBefore(' ').replace("Subject", "Subject") }, field) { field = it; value = "" }
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true,
            label = { Text(when (field) { RuleField.FROM -> "Sender name or address"; RuleField.APP -> "App"; RuleField.GROUP -> "Group or channel"; RuleField.SUBJECT -> "Subject contains" }) })
        if (suggestions.isNotEmpty()) Box(Modifier.padding(top = 6.dp)) {
            ChipFlow { suggestions.forEach { s -> Pill(if (field == RuleField.APP) Apps.get(s).name else s, value == s, { value = s }) } }
        }
        Label("Then rate as")
        ChipFlow {
            Pill("Don't change", rating == null, { rating = null })
            Rating.entries.forEach { r -> Pill(r.label, rating == r, { rating = r }) }
        }
        Label("Category")
        ChipFlow { (listOf("") + st.user.categories).forEach { c -> Pill(c.ifBlank { "None" }, category == c, { category = c }) } }
        Label("Add label")
        ChipFlow { (listOf("") + st.user.labels).forEach { l -> Pill(if (l.isBlank()) "None" else "#$l", label == l, { label = l }) } }
        CheckRow("Treat as VIP (always on top, always notify)", vip) { vip = it }
        Text("$matches messages match right now", color = p.muted, fontSize = 12.sp)
    }
}

@Composable
fun VipSheet(vm: MainViewModel, st: InboxState) {
    val p = LocalPalette.current
    val candidates = st.messages.map { st.brain.canon(it.from) }.distinct().filter { it !in st.user.vips }.sorted()
    SheetFrame("VIPs", "Always on top of Unread and always notify", { vm.sheet = null }) {
        if (st.user.vips.isEmpty()) Text("No VIPs yet.", color = p.muted)
        st.user.vips.sorted().forEach { v ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(v, null, 36.dp)
                Text(v, color = p.text, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.toggleVip(v) }) { Text("Remove") }
            }
        }
        Label("Add a VIP")
        ChipFlow { candidates.take(30).forEach { c -> Pill(c, false, { vm.toggleVip(c) }, Icons.Outlined.Add) } }
    }
}

@Composable
fun AddSectionSheet(vm: MainViewModel, st: InboxState) {
    val p = LocalPalette.current
    val has = { t: String -> st.user.sections.any { it.type == t } }
    @Composable fun option(title: String, sub: String, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, color = p.text, fontSize = 15.sp); Text(sub, color = p.muted, fontSize = 12.sp) }
            Icon(Icons.Outlined.Add, null, tint = p.muted)
        }
    }
    SheetFrame("Add a section", "It appears on the home screen; reorder it in Settings", { vm.sheet = null }) {
        if (!has("unread")) option("Unread · waiting for reply", "Messages that still need your reply") { vm.addSection(SectionType.UNREAD) }
        if (!has("all")) option("Last ${st.settings.recentDays} days", "Everything, read or not") { vm.addSection(SectionType.RECENT) }
        if (!has("body")) option("Message", "Reads the selected message") { vm.addSection(SectionType.BODY) }
        if (!has("others")) option("Waiting on others", "Messages you sent that still need an answer") { vm.addSection(SectionType.OTHERS) }
        if (!has("snoozed")) option("Snoozed", "Messages you put aside, with their return time") { vm.addSection(SectionType.SNOOZED) }
        option("Important only", "Rated or auto-rated important") { vm.addSection(SectionType.CUSTOM, "Important only", Filter(ratings = setOf("important"))) }
        option("Mentions me", "@mentions from Teams, Slack and more") { vm.addSection(SectionType.CUSTOM, "Mentions me", Filter(mention = true)) }
        option("Work chat", "Teams and Slack") { vm.addSection(SectionType.CUSTOM, "Work chat", Filter(apps = setOf("teams", "slack"))) }
        option("From filters…", "Any combination of app, rating, label, sender…") { vm.sheet = Sheet.FilterFor("new") }
        option("Restore default layout", "Unread · Last days · Waiting on others · Message") { vm.resetLayout(); vm.sheet = null }
    }
}

@Composable
fun DigestSheet(vm: MainViewModel, st: InboxState) {
    val p = LocalPalette.current
    val list = st.brain.digest(st.messages, System.currentTimeMillis())
    SheetFrame("Today's digest", if (st.settings.digestOn) "Arrives at %02d:00 instead of separate notifications".format(st.settings.digestHour) else "Digest is off — this is a preview",
        { vm.sheet = null },
        footer = { if (list.isNotEmpty()) Footer { Button(onClick = { vm.markDone(list.map { it.id }); vm.sheet = null }, Modifier.weight(1f)) { Text("Mark all ${list.size} as read") } } },
    ) {
        if (list.isEmpty()) Text("Nothing low-priority waiting.", color = p.muted)
        list.groupBy { it.appId }.forEach { (app, ms) ->
            Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTile(app, 22.dp); Text("${Apps.get(app).name} · ${ms.size}", color = p.muted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            ms.forEach { m -> Text("${m.from} — ${m.subject}", color = p.text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(vertical = 3.dp)) }
        }
    }
}
