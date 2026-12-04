package com.oneinbox.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.Rule
import com.oneinbox.app.domain.RuleField
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.StatusFilter
import com.oneinbox.app.data.Repository
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.Avatar
import com.oneinbox.app.ui.ChipFlow
import com.oneinbox.app.ui.Label
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Page
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.SectionTitle
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.Tag
import com.oneinbox.app.ui.home.MessageRow
import com.oneinbox.app.ui.sheets.FilterForm
import com.oneinbox.app.ui.theme.LocalPalette

private val PRESETS = listOf(
    "Important & unread" to Filter(ratings = setOf("important"), status = StatusFilter.UNREAD),
    "Mentions me" to Filter(mention = true),
    "Attachments · last 7 days" to Filter(attachment = true, date = com.oneinbox.app.domain.DateRange.DAYS_7),
    "Work chat (Teams + Slack)" to Filter(apps = setOf("teams", "slack")),
    "Auto-rated by learning" to Filter(autoRated = true),
    "VIP senders" to Filter(vip = true),
    "Groups waiting for me" to Filter(conv = com.oneinbox.app.domain.ConvFilter.GROUP, status = StatusFilter.UNREAD),
    "Spam review" to Filter(ratings = setOf("spam")),
)

// ---------------- search ----------------

@Composable
fun SearchScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    var f by remember { mutableStateOf(Filter()) }
    var showFilters by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val source = if (f.status == StatusFilter.SNOOZED) st.messages else st.brain.visible(st.messages, now)
    val results = if (f.isEmpty) emptyList() else st.brain.sort(source.filter { f.matches(it, st.brain, now) }, SortBy.IMPORTANCE)

    Page("Search", onBack = { vm.back() },
        actions = { IconButton(onClick = { showFilters = !showFilters }) { Icon(Icons.Outlined.FilterList, "Filters", tint = if (showFilters) p.accent else p.text) } },
        bottom = {
            if (!f.isEmpty) Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.rememberSearch(f.q); vm.setFilter(null, f); vm.back(); vm.say("Filter applied to all sections") }, Modifier.weight(1f)) { Text("Filter my views") }
                Button(onClick = { vm.rememberSearch(f.q); vm.addSection(SectionType.CUSTOM, f.chips().take(2).joinToString(" + ") { it.third }, f); vm.back() }, Modifier.weight(1f)) { Text("Save as section") }
            }
        },
    ) {
        OutlinedTextField(f.q, { f = f.copy(q = it) }, Modifier.fillMaxWidth(), singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Search… try from:dana label:contracts") })
        if (f.chips().isNotEmpty()) Box(Modifier.padding(top = 8.dp)) {
            ChipFlow { f.chips().forEach { (k, v, l) -> Pill("$l  ✕", true, { f = f.without(k, v) }) } }
        }
        if (showFilters) FilterForm(st, f) { f = it }
        if (f.isEmpty) {
            if (st.user.recentSearches.isNotEmpty()) {
                Label("Recent")
                ChipFlow { st.user.recentSearches.forEach { q -> Pill(q, false, { f = Filter(q = q) }, Icons.Outlined.Search) } }
            }
            Label("Suggested searches")
            ChipFlow { PRESETS.forEach { (n, pf) -> Pill(n, false, { f = pf }) } }
            Label("Search any field — combine freely")
            Text("from:dana   app:teams   label:contracts   cat:sales   rate:important   group:family   subject:invoice   is:unread   has:attachment",
                color = p.muted, fontSize = 13.sp, lineHeight = 22.sp)
            Text("Different fields combine with AND; several values in one field mean OR.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        } else {
            Label("${results.size} result${if (results.size == 1) "" else "s"} · long-press to rate")
            results.forEachIndexed { i, m ->
                MessageRow(
                    com.oneinbox.app.domain.Row(m, listOf(m.id)), i, st.brain, st.settings.theme, false, false,
                    st.settings.swipeRight, st.settings.swipeLeft, false, false, false,
                    onOpen = { vm.rememberSearch(f.q); vm.open(m.id) },
                    onLongPress = { vm.sheet = Sheet.Rate(listOf(m.id), false) },
                    onSwipe = { vm.swipe(it, m.id) },
                )
            }
        }
    }
}

// ---------------- one contact across apps ----------------

@Composable
fun ContactScreen(vm: MainViewModel, name: String) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val brain = st.brain
    val msgs = st.messages.filter { brain.canon(it.from) == name }.sortedByDescending { it.ts }
    val apps = msgs.map { it.appId }.distinct()
    val aliases = msgs.map { it.from }.distinct().filter { it != name }
    val vip = name in st.user.vips
    val first = name.split(" ").first().lowercase().filter { it.isLetter() }
    val similar = st.messages.map { it.from }.distinct().filter { brain.canon(it) != name && first.length > 2 && it.lowercase().startsWith(first) }
    var linking by remember { mutableStateOf(false) }

    Page(name, "${msgs.size} messages · ${apps.size} app${if (apps.size == 1) "" else "s"}", { vm.back() },
        actions = { IconButton(onClick = { vm.toggleVip(name) }) { Icon(if (vip) Icons.Outlined.Star else Icons.Outlined.StarBorder, if (vip) "Remove VIP" else "Make VIP", tint = if (vip) p.vip else p.text) } }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(name, null, 64.dp)
            Column {
                Text(name, color = p.text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                if (vip) Text("★ VIP — always on top", color = p.vip, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (aliases.isNotEmpty()) Text("Also appears as ${aliases.joinToString()}", color = p.muted, fontSize = 13.sp)
            }
        }
        Label("Reaches you on")
        ChipFlow { apps.forEach { a -> val addr = msgs.firstOrNull { it.appId == a && it.fromAddress.isNotBlank() }?.fromAddress; Pill(Apps.get(a).name + (addr?.let { " · $it" } ?: ""), false, {}) } }
        if (similar.isNotEmpty()) {
            Label("Same person?")
            similar.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(s, color = p.text); Text("Similar name — link to merge into one contact", color = p.muted, fontSize = 12.sp) }
                    Button(onClick = { vm.link(s, name) }) { Text("Link") }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { linking = !linking }) { Text("Link another sender") }
            if (aliases.isNotEmpty()) TextButton(onClick = { vm.unlink(name) }) { Text("Unlink all") }
        }
        if (linking) ChipFlow {
            st.messages.map { brain.canon(it.from) }.distinct().filter { it != name }.sorted().take(40).forEach { o -> Pill(o, false, { vm.link(o, name); linking = false }) }
        }
        Label("Always rate messages from $name as")
        ChipFlow { Rating.entries.forEach { r -> Pill(r.label, false, { vm.quickRule(name, r) }) } }
        Label("All messages, every app")
        msgs.forEachIndexed { i, m ->
            MessageRow(com.oneinbox.app.domain.Row(m, listOf(m.id)), i, brain, st.settings.theme, true, false,
                st.settings.swipeRight, st.settings.swipeLeft, false, false, false,
                onOpen = { vm.open(m.id) }, onLongPress = { vm.sheet = Sheet.Rate(listOf(m.id), false) }, onSwipe = { vm.swipe(it, m.id) })
        }
    }
}

// ---------------- rules ----------------

@Composable
fun RulesScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    Page("Rules", "Your own rating wins, then rules, then learning", { vm.back() }) {
        if (st.rules.isEmpty()) Text("No rules yet.", color = p.muted)
        st.rules.forEach { r ->
            val n = st.messages.count { st.brain.ruleMatches(r.copy(enabled = true), it) }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(st.brain.ruleText(r), color = p.text, fontSize = 15.sp)
                    Text("$n matching messages", color = p.muted, fontSize = 12.sp)
                }
                Switch(r.enabled, { vm.setRuleEnabled(r.id, it) })
                IconButton(onClick = { vm.deleteRule(r.id) }) { Icon(Icons.Outlined.Delete, "Delete rule", tint = p.text) }
            }
        }
        Button(onClick = { vm.sheet = Sheet.NewRule }, Modifier.fillMaxWidth().padding(top = 14.dp)) { Icon(Icons.Outlined.Add, null); Text("  New rule") }
        OutlinedButton(onClick = { vm.go(Screen.Learned) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Icon(Icons.Outlined.AutoAwesome, null); Text("  What the app has learned") }
        Text("Tip: in the long-press window, tick “Always do this for messages from…” to turn a rating into a rule.", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

// ---------------- what the app has learned ----------------

@Composable
fun LearnedScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val learned = remember(st) { vm.learned() }
    fun display(key: String): String {
        val t = key.substringAfter(':')
        return when (key.substringBefore(':')) {
            "s" -> st.messages.firstOrNull { it.from.lowercase() == t || st.brain.canon(it.from).lowercase() == t }?.let { st.brain.canon(it.from) } ?: t
            "g" -> st.messages.firstOrNull { it.group.lowercase() == t }?.group ?: t
            "a" -> Apps.get(t).name
            else -> "“$t”"
        }
    }
    Page("What the app has learned", "From every rating, category and label you set", { vm.back() }) {
        Text("Senders count most, then groups, then apps and words in the subject. “Make rule” turns a pattern into a fixed rule; the bin forgets it.",
            color = p.muted, fontSize = 13.sp)
        if (learned.isEmpty()) Text("Nothing learned yet — rate a few messages.", color = p.muted, modifier = Modifier.padding(top = 20.dp))
        listOf("s" to "Senders", "g" to "Groups & channels", "a" to "Apps", "w" to "Words in subjects").forEach { (k, title) ->
            val rows = learned.entries.filter { it.key.startsWith("$k:") }.sortedByDescending { it.value.total }.take(if (k == "w") 12 else 25)
            if (rows.isEmpty()) return@forEach
            SectionTitle(title)
            rows.forEach { (key, s) ->
                val top = s.ratings.maxByOrNull { it.value }
                val total = s.ratings.values.sum()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(display(key), color = p.text, fontSize = 15.sp)
                        Text(listOfNotNull(
                            top?.let { "${Rating.of(it.key)?.label} ${it.value} of $total×" },
                            s.categories.maxByOrNull { it.value }?.key,
                            s.labels.maxByOrNull { it.value }?.key?.let { "#$it" },
                        ).joinToString(" · "), color = p.muted, fontSize = 12.sp)
                    }
                    if (k != "w" && top != null) TextButton(onClick = {
                        val field = when (k) { "s" -> RuleField.FROM; "g" -> RuleField.GROUP; else -> RuleField.APP }
                        val value = if (k == "a") key.substringAfter(':') else display(key)
                        vm.addRule(Rule(Repository.newId(), field, value, Rating.of(top.key)))
                    }) { Text("Make rule") }
                    IconButton(onClick = { vm.forget(key) }) { Icon(Icons.Outlined.Delete, "Forget ${display(key)}", tint = p.text) }
                }
            }
        }
    }
}
