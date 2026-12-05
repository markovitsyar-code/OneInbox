package com.oneinbox.app.ui.home

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import com.oneinbox.app.data.SwipeAction
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.appId
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.Avatar
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.Pill
import com.oneinbox.app.ui.Screen
import com.oneinbox.app.ui.Sheet
import com.oneinbox.app.ui.Tag
import com.oneinbox.app.ui.fmtFull
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val brain = st.brain
    val waiting = remember(st) { brain.waiting(st.messages, now) }
    val sections = st.user.sections
    val sortTarget = sections.firstOrNull { it.type == "unread" } ?: sections.firstOrNull { it.type != "body" && it.type != "others" }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Header(vm, st, waiting.size, waiting.count { brain.rating(it) == Rating.IMPORTANT }, waiting.map { brain.canon(it.from) }.distinct().size, sortTarget)
            Warnings(vm, st)
            if (st.settings.appBar) AppBar(vm, st, waiting)
            FilterBar(vm, st)
            Sections(vm, st, sections, sortTarget?.id)
        }
        vm.selection?.let { sel -> BulkBar(vm, sel.size, Modifier.align(Alignment.BottomCenter)) }
    }
}

// ---------------- header (differs per design) ----------------

@Composable
private fun Header(vm: MainViewModel, st: InboxState, n: Int, imp: Int, people: Int, sortTarget: SectionDto?) {
    val p = LocalPalette.current
    val theme = st.settings.theme
    val filterOn = !st.user.globalFilter.toDomain().isEmpty
    val cur = SortBy.of(sortTarget?.sort)
    val setSort: (SortBy) -> Unit = { s -> sortTarget?.let { vm.setSort(it.id, s) } }
    val iconBtn = @Composable { icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, dot: Boolean, onClick: () -> Unit ->
        Box {
            IconButton(onClick = onClick, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (theme == ThemeId.MONO) Color.Transparent else p.surface)) {
                Icon(icon, desc, tint = p.text)
            }
            if (dot) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp).clip(CircleShape).background(p.accent))
        }
    }
    val search = @Composable { iconBtn(Icons.Outlined.Search, "Search", false) { vm.go(Screen.Search) } }
    val filter = @Composable { iconBtn(Icons.Outlined.FilterList, "Filter all sections", filterOn) { vm.sheet = Sheet.FilterFor(null) } }
    val settings = @Composable { iconBtn(Icons.Outlined.Menu, "Settings", false) { vm.go(Screen.Settings) } }
    // Check every connected account now; spins while checking.
    val refresh = @Composable {
        if (vm.syncing) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = p.accent) }
        else iconBtn(Icons.Outlined.Refresh, "Check for new messages", false) { vm.refresh() }
    }
    val fakeSearch = @Composable { text: String, mod: Modifier ->
        Row(mod.height(48.dp).clip(RoundedCornerShape(24.dp)).background(p.surface).clickable { vm.go(Screen.Search) }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = p.muted)
            Text(text, color = p.muted, fontSize = 15.sp, maxLines = 1)
        }
    }
    when (theme) {
        ThemeId.MIDNIGHT -> {
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Inbox", color = p.text, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                Text(" · $n", color = p.accent, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                search(); filter(); refresh(); settings()
            }
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp).clip(RoundedCornerShape(11.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(11.dp)).padding(3.dp)) {
                SortBy.entries.forEach { s ->
                    Box(Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(8.dp)).background(if (s == cur) p.surface2 else Color.Transparent).clickable { setSort(s) },
                        contentAlignment = Alignment.Center) {
                        Text(if (s == SortBy.APP) "App" else s.label, color = if (s == cur) p.accent else p.muted, fontSize = 12.sp, fontWeight = if (s == cur) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
        ThemeId.CLARITY -> {
            Row(Modifier.padding(start = 20.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMM")), color = p.muted, fontSize = 13.sp)
                    Row { Text("Waiting for you ", color = p.text, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall); Text("$n", color = p.accent, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall) }
                }
                refresh(); settings()
            }
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fakeSearch("Search sender, label, text…", Modifier.weight(1f)); filter()
            }
            Row(Modifier.padding(start = 14.dp, top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SortBy.entries.forEach { s -> Pill(s.label, s == cur, { setSort(s) }) }
            }
        }
        ThemeId.LANES -> {
            Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Needs reply", color = p.text, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                    Text("$n unread · $imp important", color = p.muted, fontSize = 12.sp)
                }
                search(); refresh(); settings()
            }
            Row(Modifier.padding(start = 14.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Sort: ${cur.label}", true, { sortTarget?.let { vm.cycleSort(it.id) } }, Icons.AutoMirrored.Filled.Sort)
                Pill("Filter", filterOn, { vm.sheet = Sheet.FilterFor(null) }, Icons.Outlined.FilterList)
            }
        }
        ThemeId.MONO -> {
            Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ONE INBOX", color = p.text, fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                search(); refresh(); settings()
            }
            Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$n", color = p.text, fontWeight = FontWeight.Black, fontSize = 80.sp, letterSpacing = (-4).sp, lineHeight = 80.sp)
                Column(Modifier.padding(bottom = 10.dp)) {
                    Text("messages waiting", color = p.muted, fontSize = 14.sp)
                    Row { Text("for your reply · ", color = p.muted, fontSize = 14.sp); Text("$imp important", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                SortBy.entries.forEach { s ->
                    Column(Modifier.clickable { setSort(s) }.padding(vertical = 8.dp)) {
                        Text((if (s == SortBy.APP) "APP" else s.label.uppercase()), color = if (s == cur) p.text else p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                        Box(Modifier.padding(top = 6.dp).height(3.dp).width(40.dp).background(if (s == cur) p.accent else Color.Transparent))
                    }
                }
                Column(Modifier.clickable { vm.sheet = Sheet.FilterFor(null) }.padding(vertical = 8.dp)) {
                    Text("FILTER +", color = if (filterOn) p.text else p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                }
            }
        }
        ThemeId.CONVERSATIONS -> {
            val h = LocalTime.now().hour
            Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) { Text("Me", color = p.onAccent, fontWeight = FontWeight.ExtraBold) }
                Column(Modifier.weight(1f)) {
                    Text(if (h < 12) "Good morning" else if (h < 18) "Good afternoon" else "Good evening", color = p.muted, fontSize = 13.sp)
                    Text(if (people == 1) "1 person is waiting" else "$people people are waiting", color = p.text, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                }
                refresh(); settings()
            }
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fakeSearch("Search people, groups, labels…", Modifier.weight(1f)); filter()
            }
            Row(Modifier.padding(start = 14.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("★ Importance", cur == SortBy.IMPORTANCE, { setSort(SortBy.IMPORTANCE) })
                Pill("By app", cur == SortBy.APP, { setSort(SortBy.APP) })
                Pill("Newest", cur == SortBy.DATE, { setSort(SortBy.DATE) })
            }
        }
    }
}

// ---------------- warnings: notification access, expired sign-ins ----------------

@Composable
private fun Warnings(vm: MainViewModel, st: InboxState) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val listenerOn = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    val banner = @Composable { text: String, button: String, onClick: () -> Unit ->
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp).clip(RoundedCornerShape(12.dp)).background(p.warn.copy(alpha = 0.18f)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Warning, null, Modifier.size(18.dp), tint = p.text)
            Text(text, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onClick) { Text(button) }
        }
    }
    if (!listenerOn) banner("Turn on notification access so One Inbox can read WhatsApp, Viber, Slack and other apps", "Turn on") {
        ctx.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    st.accounts.filter { it.health == "expired" }.forEach { a ->
        banner("${a.address} sign-in expired — new messages aren't syncing", "Fix") { vm.go(Screen.Settings) }
    }
}

// ---------------- app shortcut bar ----------------

@Composable
private fun AppBar(vm: MainViewModel, st: InboxState, waiting: List<com.oneinbox.app.domain.Message>) {
    val p = LocalPalette.current
    val g = st.user.globalFilter.toDomain()
    val appsSeen = (st.messages.map { it.appId } + st.accounts.map { it.appId }).distinct()
        .filter { it.isNotBlank() && it !in st.settings.mutedApps }
        // A fixed order (by how many messages each app has), so tiles don't move while you pick several.
        .sortedWith(compareByDescending<String> { id -> st.messages.count { it.appId == id } }.thenBy { Apps.get(it).name })
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppBarItem(if (g.apps.size > 1) "${g.apps.size}" else "All", if (g.apps.isEmpty()) p.accent else null, waiting.size, label = if (g.apps.isEmpty()) "All" else "Show all apps") { vm.setFilter(null, g.copy(apps = emptySet())) }
        appsSeen.forEach { id ->
            val on = id in g.apps
            val expired = st.accounts.any { it.appId == id && it.health == "expired" }
            Column(
                Modifier.width(48.dp).clickable { vm.toggleAppFilter(id) }.semantics { contentDescription = "${Apps.get(id).name}, ${waiting.count { it.appId == id }} unread" }
                    ,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.border(2.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(2.dp)) {
                    AppTile(id, 40.dp, badge = waiting.count { it.appId == id }, warn = expired)
                }
                Text(Apps.get(id).name.substringBefore(' '), color = if (g.apps.isNotEmpty() && !on) p.muted.copy(alpha = 0.5f) else p.muted, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}


@Composable
private fun AppBarItem(text: String, ring: Color?, badge: Int, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(48.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.border(2.dp, ring ?: Color.Transparent, RoundedCornerShape(14.dp)).padding(2.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.surface2), contentAlignment = Alignment.Center) {
                Text(text, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (badge > 0) Box(Modifier.align(Alignment.TopEnd).clip(CircleShape).background(p.important).padding(horizontal = 5.dp)) {
                Text("$badge", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(label, color = p.muted, fontSize = 10.sp)
    }
}

// ---------------- active filters ----------------

@Composable
private fun FilterBar(vm: MainViewModel, st: InboxState) {
    val g = st.user.globalFilter.toDomain()
    val chips = g.chips()
    if (chips.isEmpty()) return
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        chips.forEach { (k, v, l) ->
            Row(Modifier.clip(RoundedCornerShape(8.dp)).background(p.surface2).clickable { vm.setFilter(null, g.without(k, v)) }.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(l, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Outlined.Close, "Remove $l", Modifier.size(14.dp).padding(start = 2.dp), tint = p.text)
            }
        }
        TextButton(onClick = { vm.setFilter(null, com.oneinbox.app.domain.Filter()) }) { Text("Clear all") }
    }
}

// ---------------- sections ----------------

@Composable
private fun ColumnScope.Sections(vm: MainViewModel, st: InboxState, sections: List<SectionDto>, sortTargetId: String?) {
    val p = LocalPalette.current
    if (sections.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No sections on the home screen.", color = p.muted)
            TextButton(onClick = { vm.go(Screen.Settings) }) { Text("Add sections in Settings") }
        }
        return
    }
    val heights = remember { mutableStateMapOf<String, Int>() }
    val live = remember { mutableStateMapOf<String, Float>() }
    val density = LocalDensity.current
    Column(Modifier.weight(1f).padding(top = 8.dp)) {
        sections.forEachIndexed { i, s ->
            val sp = if (i == 0) p else p.asSheet()
            val weight = live[s.id] ?: s.weight
            val mod = if (s.collapsed) Modifier else Modifier.weight(weight.coerceAtLeast(0.01f))
            Column(
                mod.fillMaxWidth()
                    .onSizeChanged { heights[s.id] = it.height }
                    .clip(if (i == 0) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = p.sheetRadius, topEnd = p.sheetRadius))
                    .background(sp.bg),
            ) {
                if (i > 0) {
                    // Drag handle: resizes this section and the one above it.
                    val prev = sections[i - 1]
                    Box(
                        Modifier.fillMaxWidth().height(18.dp).semantics { contentDescription = "Drag to resize ${title(s, st)}" }
                            .resizeHandle(s.id, prev.id, heights, live, sections, vm, density.density),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.width(42.dp).height(4.dp).clip(CircleShape).background(sp.muted.copy(alpha = 0.55f))) }
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides sp) {
                    SectionBody(vm, st, s, s.id == sortTargetId)
                }
            }
        }
    }
}

/** Converts a vertical drag into new weights for the two sections around the handle. */
private fun Modifier.resizeHandle(
    curId: String, prevId: String, heights: Map<String, Int>, live: MutableMap<String, Float>,
    sections: List<SectionDto>, vm: MainViewModel, density: Float,
): Modifier = this.then(Modifier.pointerInput(curId, prevId) {
    var hp = 0f; var hc = 0f
    val min = 56f * density
    detectVerticalDragGestures(
        onDragStart = {
            hp = (heights[prevId] ?: 0).toFloat(); hc = (heights[curId] ?: 0).toFloat()
            // Express every open section's weight in pixels so the proportions stay exact while dragging.
            sections.filter { !it.collapsed }.forEach { s -> live[s.id] = (heights[s.id] ?: 1).toFloat() }
            // A collapsed neighbour opens when the drag ends (setWeights un-collapses every section it is given).
            live.putIfAbsent(prevId, hp); live.putIfAbsent(curId, hc)
        },
        onDragEnd = {
            val collapse = buildSet { if ((live[prevId] ?: min) <= min + 2) add(prevId); if ((live[curId] ?: min) <= min + 2) add(curId) }
            val w = live.toMap().mapValues { (k, v) -> if (k in collapse) 200f else v }
            vm.setWeights(w, collapse)
            live.clear()
        },
        onDragCancel = { live.clear() },
    ) { change, dy ->
        change.consume()
        val total = hp + hc
        val np = ((live[prevId] ?: hp) + dy).coerceIn(min, total - min)
        live[prevId] = np; live[curId] = total - np
    }
})

private fun title(s: SectionDto, st: InboxState): String = s.title.ifBlank {
    when (s.type) { "unread" -> "Unread · waiting for reply"; "all" -> "Last ${st.settings.recentDays} days"; "body" -> "Message"; "others" -> "Waiting on others"; "snoozed" -> "Snoozed"; else -> "Custom" }
}

@Composable
private fun SectionBody(vm: MainViewModel, st: InboxState, dto: SectionDto, isSortTarget: Boolean) {
    val p = LocalPalette.current
    val s = dto.toDomain()
    val now = System.currentTimeMillis()
    val isSent = s.type == SectionType.OTHERS
    val isList = s.type != SectionType.BODY && !isSent
    val rows = if (isList) remember(st, dto) { st.brain.sectionRows(st.messages, s, st.user.globalFilter.toDomain(), st.settings.recentDays, now) } else emptyList()
    val openSent = if (isSent) remember(st, dto) { sentRows(st, s, now) } else emptyList()
    val count = when { isList -> rows.size.toString(); isSent -> openSent.size.toString(); else -> "" }
    val controls = isList || isSent
    val sectionChips = s.filter.chips()

    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 40.dp).clickable { vm.toggleCollapse(dto.id) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (dto.collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Outlined.ExpandMore, if (dto.collapsed) "Expand" else "Collapse", Modifier.size(18.dp), tint = p.text)
            Text(title(dto, st), color = p.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(count, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (controls && !isSortTarget) Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(p.surface2).clickable { vm.cycleSort(dto.id) }.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.Sort, "Sort", Modifier.size(14.dp), tint = p.text)
            Text(" " + if (isSent && s.sort == SortBy.IMPORTANCE) "Due" else s.sort.label.substringBefore(' '), color = p.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        if (controls) {
            IconButton(onClick = { vm.sheet = Sheet.FilterFor(dto.id) }) { Icon(Icons.Outlined.FilterList, "Filter this section", tint = if (sectionChips.isNotEmpty()) p.accent else p.text) }
            IconButton(onClick = { vm.toggleSelection() }) { Icon(Icons.Outlined.Checklist, "Select messages", tint = if (vm.selection != null) p.accent else p.text) }
        }
        IconButton(onClick = { vm.toggleMaximize(dto.id) }) {
            Icon(if (vm.maximized == dto.id) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull, if (vm.maximized == dto.id) "Restore sections" else "Maximize", Modifier.size(18.dp), tint = p.text)
        }
    }
    if (dto.collapsed) return
    if (sectionChips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        sectionChips.forEach { (k, v, l) -> Box(Modifier.clickable { vm.setFilter(dto.id, s.filter.without(k, v)) }) { Tag("$l  ✕") } }
    }
    when (s.type) {
        SectionType.BODY -> BodyView(vm, st)
        SectionType.OTHERS -> OthersList(vm, st, openSent)
        else -> MessageList(vm, st, rows, s.sort, compact = s.type == SectionType.RECENT, emptyText = when {
            !st.user.globalFilter.toDomain().isEmpty || !s.filter.isEmpty -> "No messages match these filters."
            s.type == SectionType.UNREAD -> "All caught up — nothing is waiting for you."
            else -> "No messages here."
        })
    }
}

@Composable
private fun MessageList(vm: MainViewModel, st: InboxState, rows: List<com.oneinbox.app.domain.Row>, sort: SortBy, compact: Boolean, emptyText: String) {
    val p = LocalPalette.current
    if (rows.isEmpty()) { Text(emptyText, color = p.muted, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(28.dp)); return }
    val theme = st.settings.theme
    val brain = st.brain
    val grouped = sort == SortBy.IMPORTANCE && (st.settings.groupByRating || theme == ThemeId.LANES)
    val byApp = sort == SortBy.APP
    val card = theme == ThemeId.CLARITY && p.bg != LocalPalette.current.sheet
    // In Clarity the first section is a white card: rows take the card's colour.
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides if (card) p.copy(bg = p.surface) else p) {
    val elevatorState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxWidth()) {
    LazyColumn(state = elevatorState, modifier = 
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).let { if (card) it.clip(RoundedCornerShape(20.dp)).background(p.surface) else it },
        contentPadding = PaddingValues(bottom = if (vm.selection != null) 120.dp else 18.dp),
    ) {
        var prevKey: String? = null
        rows.forEachIndexed { i, row ->
            val key = when { grouped -> brain.rating(row.message)?.key ?: "none"; byApp -> row.message.appId; else -> null }
            if (key != null && key != prevKey) {
                val n = rows.count { r -> (if (grouped) brain.rating(r.message)?.key ?: "none" else r.message.appId) == key }
                val color = if (grouped) p.rating(Rating.of(key)) else Color(Apps.get(key).color)
                val name = if (grouped) Rating.of(key)?.label ?: "Not rated yet" else Apps.get(key).name
                item(key = "h_$key") { GroupHeader(name, n, color) }
            }
            prevKey = key
            item(key = row.message.id) {
                MessageRow(
                    row = row, index = i, brain = brain, theme = theme, compact = compact || st.settings.compact,
                    groupedByRating = grouped, swipeRight = st.settings.swipeRight, swipeLeft = st.settings.swipeLeft,
                    selecting = vm.selection != null, selected = vm.selection?.contains(row.message.id) == true,
                    highlighted = vm.previewId == row.message.id,
                    onOpen = { vm.open(row.message.id) },
                    onLongPress = { vm.sheet = Sheet.Rate(listOf(row.message.id), false) },
                    onSwipe = { vm.swipe(it, row.message.id) },
                    onRsvp = { r -> com.oneinbox.app.domain.RsvpResponse.of(r)?.let { vm.rsvp(row.message.id, it) } },
                )
            }
        }
    }
    com.oneinbox.app.ui.Elevator(elevatorState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
    }
}

@Composable
private fun BodyView(vm: MainViewModel, st: InboxState) {
    val p = LocalPalette.current
    val m = st.messages.firstOrNull { it.id == vm.previewId }
    if (m == null) { Text("Tap a message to preview it here.", color = p.muted, modifier = Modifier.padding(24.dp)); return }
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTile(m.appId)
                Column(Modifier.weight(1f)) {
                    Text(m.from, color = p.text, fontWeight = FontWeight.Bold)
                    Text("${Apps.get(m.appId).name}${if (m.group.isNotBlank()) " · ${m.group}" else ""} · ${fmtFull(m.ts)}", color = p.muted, fontSize = 12.sp)
                }
            }
            Text(m.subject, color = p.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            Tags(m, st.brain)
            Text(m.body, color = p.text, fontSize = 14.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Reply", true, { vm.go(Screen.Reply(m.id)) })
                Pill("Rate & label", false, { vm.sheet = Sheet.Rate(listOf(m.id), false) }, Icons.AutoMirrored.Outlined.Label)
                Pill(if (m.status == Status.WAITING) "Done" else "Unread", false, { vm.toggleDone(m) }, Icons.Outlined.TaskAlt)
            }
        }
    }
}

/** "Waiting on others", filtered and sorted like any other section (Importance = most overdue first). */
private fun sentRows(st: InboxState, s: com.oneinbox.app.domain.Section, now: Long): List<com.oneinbox.app.domain.SentItem> {
    val global = st.user.globalFilter.toDomain()
    // The filters work on messages: look at each sent item as a message to "To", with its subject.
    fun asMessage(x: com.oneinbox.app.domain.SentItem) = com.oneinbox.app.domain.Message(
        x.id, x.appId, x.account, com.oneinbox.app.domain.Source.NOTIFICATION, x.to, x.subject, x.subject, x.ts, status = Status.REPLIED)
    val list = st.sent.filter { it.state == SentState.OPEN }.filter { x ->
        val m = asMessage(x)
        // Status filters describe messages, not follow-ups: ignore them here.
        global.copy(status = null).matches(m, st.brain, now) && s.filter.copy(status = null).matches(m, st.brain, now)
    }
    return when (s.sort) {
        SortBy.DATE -> list.sortedByDescending { it.ts }
        SortBy.APP -> list.sortedWith(compareBy<com.oneinbox.app.domain.SentItem> { Apps.get(it.appId).name }.thenBy { it.due })
        SortBy.IMPORTANCE -> list.sortedBy { it.due }
    }
}

@Composable
private fun OthersList(vm: MainViewModel, st: InboxState, open: List<com.oneinbox.app.domain.SentItem>) {
    val p = LocalPalette.current
    if (open.isEmpty()) { Text("Nobody owes you an answer right now.", color = p.muted, modifier = Modifier.padding(24.dp)); return }
    val elevatorState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxWidth()) {
    LazyColumn(state = elevatorState, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp), contentPadding = PaddingValues(bottom = if (vm.selection != null) 120.dp else 18.dp)) {
        items(open, key = { it.id }) { s -> SentRow(vm, st, s) }
    }
    com.oneinbox.app.ui.Elevator(elevatorState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** One "Waiting on others" item: swipe (same actions as messages), tap for follow-up options, select for bulk actions. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SentRow(vm: MainViewModel, st: InboxState, s: com.oneinbox.app.domain.SentItem) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val overdue = s.due < now
    val selecting = vm.selection != null
    val selected = vm.selection?.contains(s.id) == true
    val right = st.settings.swipeRight; val left = st.settings.swipeLeft
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> { vm.swipeSent(right, s.id); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.EndToStart -> { vm.swipeSent(left, s.id); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.Settled -> {}
        }
    }
    fun label(a: SwipeAction) = when (a) { SwipeAction.DONE, SwipeAction.SPAM -> "Answered"; SwipeAction.SNOOZE -> "Remind later"; SwipeAction.UNREAD -> "Waiting"; else -> "Options" }
    SwipeToDismissBox(
        state = state, enableDismissFromStartToEnd = !selecting, enableDismissFromEndToStart = !selecting,
        backgroundContent = {
            val dir = state.dismissDirection
            val a = if (dir == SwipeToDismissBoxValue.EndToStart) left else right
            Box(Modifier.fillMaxSize().background(if (dir == SwipeToDismissBoxValue.Settled) Color.Transparent else if (a == SwipeAction.SNOOZE) Color(0xFFB45309) else Color(0xFF15803D)).padding(horizontal = 22.dp),
                contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart) {
                if (dir != SwipeToDismissBoxValue.Settled) Text(label(a), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().background(if (selected) p.accent.copy(alpha = 0.10f) else p.bg)
                .combinedClickable(
                    onClick = { if (selecting) vm.toggleSelect(s.id) else vm.sheet = Sheet.FollowUp(s.id) },
                    onLongClick = { if (selecting) vm.toggleSelect(s.id) else { vm.toggleSelection(); vm.toggleSelect(s.id) } },
                ).padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selecting) Box(
                Modifier.align(Alignment.CenterVertically).size(24.dp).clip(CircleShape)
                    .background(if (selected) p.accent else Color.Transparent).border(2.dp, if (selected) p.accent else p.muted, CircleShape),
            )
            AppTile(s.appId, 28.dp)
            Column(Modifier.weight(1f)) {
                Row { Text("To ${s.to}", color = p.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1); Text(fmtTime(s.ts), color = p.muted, fontSize = 12.sp) }
                Text(s.subject, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (overdue) Tag("Follow up · ${((now - s.due) / 86_400_000L).coerceAtLeast(1)}d overdue", p.important)
                    else Tag("Follow up ${com.oneinbox.app.domain.Snooze.describe(s.due, now)}")
                    if (s.nudges > 0) Tag("Nudged ${s.nudges}×")
                }
            }
        }
    }
}

// ---------------- bulk selection bar ----------------

@Composable
private fun BulkBar(vm: MainViewModel, n: Int, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.navigationBarsPadding().padding(10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.text).padding(6.dp)) {
        Text(if (n == 0) "Tap messages to select" else "$n selected", color = p.bg, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
        Row {
            @Composable fun b(label: String, action: () -> Unit) = TextButton(onClick = action, modifier = Modifier.weight(1f)) { Text(label, color = p.bg, fontSize = 12.sp, maxLines = 1) }
            b("Done") { vm.bulk("done") }
            b("Snooze") { vm.bulk("snooze") }
            b("Rate") { vm.bulk("rate") }
            b("Unread") { vm.bulk("unread") }
            IconButton(onClick = { vm.toggleSelection() }) { Icon(Icons.Outlined.Close, "Exit selection", tint = p.bg) }
        }
    }
}
