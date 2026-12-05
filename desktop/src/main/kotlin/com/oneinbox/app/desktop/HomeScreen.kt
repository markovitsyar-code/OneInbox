package com.oneinbox.app.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.InboxState
import com.oneinbox.app.data.SectionDto
import com.oneinbox.app.data.appId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Filter
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.SectionType
import com.oneinbox.app.domain.SentState
import com.oneinbox.app.domain.SortBy
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.home.MessageRow
import com.oneinbox.app.ui.theme.LocalPalette
import java.awt.Cursor

@Composable
fun HomeScreen(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val waiting = remember(st) { st.brain.waiting(st.messages, now) }
    Column(Modifier.fillMaxSize()) {
        TopBar(vm, st, waiting.size, waiting.count { st.brain.rating(it) == Rating.IMPORTANT })
        if (st.settings.appBar) AppBar(vm, st, waiting)
        FilterBar(vm, st)
        Warnings(vm, st)
        Row(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            val density = LocalDensity.current
            var live by remember { mutableStateOf<Float?>(null) }
            val w = (live ?: vm.listWidth).coerceIn(340f, 900f)
            Column(Modifier.width(w.dp).fillMaxHeight()) { Sections(vm, st) }
            // Drag to make the list wider or narrower.
            Box(
                Modifier.width(7.dp).fillMaxHeight().pointerHoverIcon(PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)))
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { live?.let { vm.saveListWidth(it) }; live = null },
                            onDragCancel = { live = null },
                        ) { change, dx -> change.consume(); live = ((live ?: vm.listWidth) + dx / density.density).coerceIn(340f, 900f) }
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.width(1.dp).fillMaxHeight().background(p.line)) }
            Box(Modifier.weight(1f).fillMaxHeight()) { ReadingPane(vm, st) }
        }
    }
}

// ---------------- top bar ----------------

@Composable
private fun TopBar(vm: DesktopVm, st: InboxState, n: Int, imp: Int) {
    val p = LocalPalette.current
    val syncing by vm.g.syncing.collectAsState()
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(220.dp)) {
            Text("One Inbox", color = p.text, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            Text(if (n == 0) "All caught up" else "$n waiting · $imp important", color = p.muted, fontSize = 12.sp)
        }
        SearchField(vm, Modifier.weight(1f))
        Tip("Filter") { IconButton(onClick = { vm.dialog = Dialog.EditFilter(null) }) { Icon(Icons.Outlined.FilterList, "Filter", tint = p.text) } }
        Tip("Refresh (Ctrl+R)") {
            IconButton(onClick = { vm.refresh() }, enabled = !syncing) {
                if (syncing) CircularProgressIndicator(Modifier.size(18.dp), color = p.accent, strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Refresh, "Refresh", tint = p.text)
            }
        }
        Tip("Settings") { IconButton(onClick = { vm.page = Page.SETTINGS }) { Icon(Icons.Outlined.Menu, "Settings", tint = p.text) } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tip(text: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    TooltipArea(tooltip = {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(p.surface2).padding(horizontal = 8.dp, vertical = 4.dp)) { Text(text, color = p.text, fontSize = 12.sp) }
    }, delayMillis = 500) { content() }
}

@Composable
private fun SearchField(vm: DesktopVm, modifier: Modifier) {
    val p = LocalPalette.current
    val g = vm.repo.store.currentUser().globalFilter
    var q by remember { mutableStateOf(g.q) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(vm.focusSearch) { if (vm.focusSearch) { runCatching { focus.requestFocus() }; vm.focusSearch = false } }
    LaunchedEffect(q) { kotlinx.coroutines.delay(350); if (q != vm.repo.store.currentUser().globalFilter.q) vm.applySearch(q) }
    Row(modifier.padding(horizontal = 12.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = p.muted)
        Box(Modifier.weight(1f).padding(start = 8.dp)) {
            if (q.isEmpty()) Text("Search all messages (Ctrl+F)", color = p.muted, fontSize = 14.sp)
            BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent))
        }
        if (q.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear", Modifier.size(18.dp).clickable { q = ""; vm.applySearch("") }, tint = p.muted)
    }
}

// ---------------- app bar, filters, warnings ----------------

@Composable
private fun AppBar(vm: DesktopVm, st: InboxState, waiting: List<com.oneinbox.app.domain.Message>) {
    val p = LocalPalette.current
    val g = st.user.globalFilter.toDomain()
    val apps = (st.messages.map { it.appId } + st.accounts.map { it.appId }).distinct()
        .filter { it.isNotBlank() && it !in st.settings.mutedApps }
        .sortedWith(compareByDescending<String> { id -> st.messages.count { it.appId == id } }.thenBy { Apps.get(it).name })
    if (apps.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppChip(if (g.apps.isEmpty()) "All" else "All apps", null, waiting.size, g.apps.isEmpty()) { vm.setFilter(null, g.copy(apps = emptySet())) }
        apps.forEach { id ->
            val expired = st.accounts.any { it.appId == id && it.health == "expired" }
            AppChip(Apps.get(id).name, id, waiting.count { it.appId == id }, id in g.apps, expired) { vm.toggleAppFilter(id) }
        }
        Text(if (g.apps.isEmpty()) "Click apps to show only them" else "${g.apps.size} selected · click more to add", color = LocalPalette.current.muted, fontSize = 12.sp)
    }
}

@Composable
private fun AppChip(name: String, appId: String?, badge: Int, on: Boolean, warn: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.clip(RoundedCornerShape(20.dp)).border(1.dp, if (on) p.accent else p.line, RoundedCornerShape(20.dp))
        .background(if (on) p.accent.copy(alpha = 0.12f) else Color.Transparent).clickable(onClick = onClick)
        .padding(start = if (appId != null) 4.dp else 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (appId != null) AppTile(appId, 22.dp, warn = warn)
        Text(name, color = p.text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
        if (badge > 0) Box(Modifier.clip(CircleShape).background(p.important).padding(horizontal = 6.dp)) {
            Text("$badge", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FilterBar(vm: DesktopVm, st: InboxState) {
    val g = st.user.globalFilter.toDomain()
    val chips = g.chips().filter { it.first != "q" && it.first != "apps" }
    if (chips.isEmpty()) return
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        chips.forEach { (k, v, l) ->
            Row(Modifier.clip(RoundedCornerShape(8.dp)).background(p.surface2).clickable { vm.setFilter(null, g.without(k, v)) }
                .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(l, color = p.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Outlined.Close, "Remove $l", Modifier.size(14.dp).padding(start = 2.dp), tint = p.text)
            }
        }
        TextButton(onClick = { vm.setFilter(null, Filter(q = g.q, apps = g.apps)) }) { Text("Clear filters") }
    }
}

@Composable
private fun Warnings(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    val access by vm.g.windowsNotifications.access.collectAsState()
    val banner = @Composable { text: String, button: String, onClick: () -> Unit ->
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp).clip(RoundedCornerShape(10.dp)).background(p.warn.copy(alpha = 0.18f))
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Warning, null, Modifier.size(18.dp), tint = p.text)
            Text(text, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onClick) { Text(button) }
        }
    }
    if (vm.g.windowsNotifications.available && access == "Denied" && vm.repo.kv("win.setupDone") == "1")
        banner("One Inbox can't read Windows notifications, so new WhatsApp messages won't show here", "Fix") { vm.dialog = Dialog.WindowsSetup }
    st.accounts.filter { it.health == "expired" }.forEach { a ->
        banner("${a.address} sign-in expired — new messages aren't syncing", "Fix") { vm.settingsTopic = "accounts"; vm.page = Page.SETTINGS }
    }
    val cloud by vm.g.cloud.collectAsState()
    if (cloud.on && cloud.error != null) banner("Phone & PC sync: ${cloud.error}", "Open") { vm.settingsTopic = "sync"; vm.page = Page.SETTINGS }
}

// ---------------- sections ----------------

fun sectionTitle(s: SectionDto, st: InboxState): String = s.title.ifBlank {
    when (s.type) { "unread" -> "Unread · waiting for reply"; "all" -> "Last ${st.settings.recentDays} days"; "others" -> "Waiting on others"; "snoozed" -> "Snoozed"; else -> "Custom" }
}

@Composable
private fun ColumnScope.Sections(vm: DesktopVm, st: InboxState) {
    val p = LocalPalette.current
    // The "Message" section of the phone is the reading pane on the right here.
    val sections = st.user.sections.filter { it.type != "body" }
    if (sections.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No sections.", color = p.muted)
            TextButton(onClick = { vm.settingsTopic = "inbox"; vm.page = Page.SETTINGS }) { Text("Add sections in Settings") }
        }
        return
    }
    val heights = remember { mutableStateMapOf<String, Int>() }
    val live = remember { mutableStateMapOf<String, Float>() }
    val density = LocalDensity.current.density
    Column(Modifier.weight(1f)) {
        sections.forEachIndexed { i, s ->
            val sp = if (i == 0) p else p.asSheet()
            val weight = live[s.id] ?: s.weight
            val mod = if (s.collapsed) Modifier else Modifier.weight(weight.coerceAtLeast(0.01f))
            Column(mod.fillMaxWidth().onSizeChanged { heights[s.id] = it.height }
                .clip(if (i == 0) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = p.sheetRadius.coerceAtMost(18.dp), topEnd = p.sheetRadius.coerceAtMost(18.dp)))
                .background(sp.bg)) {
                if (i > 0) {
                    val prev = sections[i - 1]
                    Box(Modifier.fillMaxWidth().height(12.dp).pointerHoverIcon(PointerIcon(Cursor(Cursor.N_RESIZE_CURSOR)))
                        .pointerInput(s.id, prev.id) {
                            var hp = 0f; var hc = 0f
                            val min = 52f * density
                            detectVerticalDragGestures(
                                onDragStart = {
                                    hp = (heights[prev.id] ?: 0).toFloat(); hc = (heights[s.id] ?: 0).toFloat()
                                    sections.filter { !it.collapsed }.forEach { x -> live[x.id] = (heights[x.id] ?: 1).toFloat() }
                                    live.putIfAbsent(prev.id, hp); live.putIfAbsent(s.id, hc)
                                },
                                onDragEnd = {
                                    val collapse = buildSet { if ((live[prev.id] ?: min) <= min + 2) add(prev.id); if ((live[s.id] ?: min) <= min + 2) add(s.id) }
                                    vm.setWeights(live.toMap().mapValues { (k, v) -> if (k in collapse) 200f else v }, collapse)
                                    live.clear()
                                },
                                onDragCancel = { live.clear() },
                            ) { change, dy ->
                                change.consume()
                                val total = hp + hc
                                val np = ((live[prev.id] ?: hp) + dy).coerceIn(min, (total - min).coerceAtLeast(min))
                                live[prev.id] = np; live[s.id] = total - np
                            }
                        }, contentAlignment = Alignment.Center) {
                        Box(Modifier.width(42.dp).height(4.dp).clip(CircleShape).background(sp.muted.copy(alpha = 0.5f)))
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides sp) { SectionBody(vm, st, s) }
            }
        }
    }
}

@Composable
private fun ColumnScope.SectionBody(vm: DesktopVm, st: InboxState, dto: SectionDto) {
    val p = LocalPalette.current
    val s = dto.toDomain()
    val now = System.currentTimeMillis()
    val isSent = s.type == SectionType.OTHERS
    val rows = if (!isSent) remember(st, dto) { st.brain.sectionRows(st.messages, s, st.user.globalFilter.toDomain(), st.settings.recentDays, now) } else emptyList()
    val sent = if (isSent) remember(st) { st.sent.filter { it.state == SentState.OPEN }.sortedBy { it.due } } else emptyList()
    val count = if (isSent) sent.size else rows.size
    val selection = vm.selection
    val selecting = selection != null && vm.selectingSection == dto.id

    // Header
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable { vm.toggleCollapse(dto.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sectionTitle(dto, st), color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(start = 8.dp).clip(CircleShape).background(p.surface2).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text("$count", color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (!s.filter.isEmpty) Icon(Icons.Outlined.FilterList, "Filtered", Modifier.padding(start = 6.dp).size(14.dp), tint = p.accent)
        }
        if (!dto.collapsed) {
            if (!isSent && s.type != SectionType.SNOOZED) Tip("Sort: ${s.sort.label}") {
                TextButton(onClick = { vm.setSort(dto.id, s.sort.next()) }) {
                    Icon(Icons.Outlined.Sort, null, Modifier.size(16.dp), tint = p.muted)
                    Text(" " + s.sort.label, color = p.muted, fontSize = 12.sp)
                }
            }
            Tip("Filter this section") { IconButton(onClick = { vm.dialog = Dialog.EditFilter(dto.id) }, Modifier.size(34.dp)) { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp), tint = p.muted) } }
            Tip(if (selecting) "Stop selecting" else "Select several") {
                IconButton(onClick = { if (selecting) vm.selection = null else { vm.selectingSection = dto.id; vm.selection = emptySet() } }, Modifier.size(34.dp)) {
                    Icon(if (selecting) Icons.Outlined.Close else Icons.Outlined.Checklist, null, Modifier.size(18.dp), tint = if (selecting) p.accent else p.muted)
                }
            }
            Tip("Edit section") { IconButton(onClick = { vm.dialog = Dialog.EditSection(dto.id) }, Modifier.size(34.dp)) { Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = p.muted) } }
        }
        IconButton(onClick = { vm.toggleCollapse(dto.id) }, Modifier.size(34.dp)) {
            Icon(if (dto.collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, if (dto.collapsed) "Open" else "Close", tint = p.muted)
        }
    }
    if (dto.collapsed) return

    // Actions on the selected rows.
    if (selecting) {
        val ids = selection.orEmpty().toList()
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(10.dp)).background(p.accent.copy(alpha = 0.12f)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (ids.isEmpty()) "Pick messages" else "${ids.size} selected", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp).weight(1f))
            TextButton(onClick = { vm.selection = if (isSent) sent.map { it.id }.toSet() else rows.flatMap { it.ids }.toSet() }) { Text("All") }
            if (ids.isNotEmpty()) {
                if (isSent) {
                    ActionIcon("Answered", Icons.Outlined.DoneAll) { vm.sentDone(ids) }
                    ActionIcon("Remind me later", Icons.Outlined.Schedule) { vm.dialog = Dialog.Snooze(ids, sent = true) }
                    ActionIcon("Stop waiting", Icons.Outlined.Close) { vm.sentStop(ids) }
                } else {
                    ActionIcon("Done", Icons.Outlined.DoneAll) { vm.done(ids, expand = false) }
                    ActionIcon("Unread", Icons.Outlined.MarkEmailUnread) { vm.unread(ids) }
                    ActionIcon("Snooze", Icons.Outlined.Schedule) { vm.dialog = Dialog.Snooze(ids) }
                    ActionIcon("Important", Icons.Outlined.PriorityHigh) { vm.quickRate(ids, Rating.IMPORTANT) }
                    ActionIcon("Rate, categorize & label", Icons.Outlined.Label) { vm.dialog = Dialog.Rate(ids, true) }
                }
            }
        }
    }

    if (count == 0) {
        Text(when (s.type) {
            SectionType.UNREAD -> "Nothing waiting for a reply 🎉"
            SectionType.OTHERS -> "No one owes you an answer. Replies with a follow-up reminder show here."
            SectionType.SNOOZED -> "Nothing snoozed"
            else -> "No messages"
        }, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
        return
    }

    val elevatorState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxWidth().weight(1f)) {
    LazyColumn(state = elevatorState, modifier = Modifier.fillMaxWidth().padding(end = 14.dp)) {
        if (isSent) {
            itemsIndexed(sent, key = { _, it -> it.id }) { _, item -> SentRow(vm, item, selecting, item.id in selection.orEmpty(), now) }
        } else {
            itemsIndexed(rows, key = { _, r -> r.message.id }) { i, row ->
                val m = row.message
                ContextMenuArea(items = {
                    listOf(
                        ContextMenuItem("Open") { vm.open(m.id) },
                        ContextMenuItem("Reply") { vm.startReply(m.id, com.oneinbox.app.data.ReplyMode.REPLY) },
                        ContextMenuItem("Mark done") { vm.done(listOf(m.id)) },
                        ContextMenuItem(if (m.status == Status.WAITING) "Mark read" else "Mark unread") {
                            if (m.status == Status.WAITING) vm.done(listOf(m.id)) else vm.unread(row.ids)
                        },
                        ContextMenuItem("Snooze…") { vm.dialog = Dialog.Snooze(listOf(m.id)) },
                        ContextMenuItem("Rate, categorize & label…") { vm.dialog = Dialog.Rate(listOf(m.id), false) },
                        ContextMenuItem("Important") { vm.quickRate(row.ids, Rating.IMPORTANT) },
                        ContextMenuItem("Not important") { vm.quickRate(row.ids, Rating.NOT) },
                        ContextMenuItem("Spam") { vm.quickRate(row.ids, Rating.SPAM) },
                        ContextMenuItem("Select") { vm.selectingSection = dto.id; vm.selection = setOf(m.id) },
                    )
                }) {
                    HoverActions(vm, row.ids, m, selecting) { MessageRow(
                        row = row, index = i, brain = st.brain, theme = st.settings.theme, compact = st.settings.compact,
                        groupedByRating = st.settings.groupByRating, swipeRight = st.settings.swipeRight, swipeLeft = st.settings.swipeLeft,
                        selecting = selecting, selected = selecting && row.ids.any { it in selection.orEmpty() }, highlighted = vm.openId in row.ids,
                        onOpen = {
                            if (selecting) vm.selection = selection.orEmpty().let { sel -> if (row.ids.any { it in sel }) sel - row.ids.toSet() else sel + row.ids }
                            else vm.open(m.id)
                        },
                        onLongPress = { vm.dialog = Dialog.Rate(listOf(m.id), false) },
                        onSwipe = { a -> vm.swipe(m.id, a) },
                        onRsvp = { r -> com.oneinbox.app.domain.RsvpResponse.of(r)?.let { vm.rsvp(m.id, it) } },
                    ) }
                }
            }
        }
    }
    com.oneinbox.app.ui.Elevator(elevatorState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun ActionIcon(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val p = LocalPalette.current
    Tip(label) { IconButton(onClick = onClick, Modifier.size(36.dp)) { Icon(icon, label, Modifier.size(18.dp), tint = p.text) } }
}

@Composable
private fun SentRow(vm: DesktopVm, item: com.oneinbox.app.domain.SentItem, selecting: Boolean, selected: Boolean, now: Long) {
    val p = LocalPalette.current
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val overdue = item.due <= now
    Row(Modifier.fillMaxWidth().hoverable(hover).background(if (selected) p.accent.copy(alpha = 0.12f) else Color.Transparent)
        .clickable {
            if (selecting) vm.selection = vm.selection.orEmpty().let { if (item.id in it) it - item.id else it + item.id }
            else item.replyToId.takeIf { it.isNotBlank() && vm.repo.message(it) != null }?.let { vm.open(it) }
        }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppTile(item.appId, 32.dp)
        Column(Modifier.weight(1f)) {
            Text(item.to, color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subject.ifBlank { "(no subject)" }, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hovered && !selecting) {
            ActionIcon("Answered", Icons.Outlined.DoneAll) { vm.sentDone(listOf(item.id)) }
            ActionIcon("Remind me later", Icons.Outlined.Schedule) { vm.dialog = Dialog.Snooze(listOf(item.id), sent = true) }
            ActionIcon("Stop waiting", Icons.Outlined.Close) { vm.sentStop(listOf(item.id)) }
        } else {
            Column(horizontalAlignment = Alignment.End) {
                Text(if (overdue) "Follow up" else "Remind ${fmtTime(item.due, now)}", color = if (overdue) p.warn else p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("sent ${fmtTime(item.ts, now)}", color = p.muted, fontSize = 11.sp)
            }
        }
    }
}


/** On a PC there's no swiping: pointing at a message shows its quick actions on the right. */
@Composable
private fun HoverActions(vm: DesktopVm, ids: List<String>, m: com.oneinbox.app.domain.Message, selecting: Boolean, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(Modifier.fillMaxWidth().hoverable(hover)) {
        content()
        if (hovered && !selecting) {
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).shadow(6.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(10.dp)).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ActionIcon("Done", Icons.Outlined.DoneAll) { vm.done(listOf(m.id)) }
                ActionIcon("Snooze", Icons.Outlined.Schedule) { vm.dialog = Dialog.Snooze(listOf(m.id)) }
                if (m.status == Status.WAITING) ActionIcon("Mark read", Icons.Outlined.Drafts) { vm.done(ids, expand = false) }
                else ActionIcon("Mark unread", Icons.Outlined.MarkEmailUnread) { vm.unread(ids) }
                ActionIcon("Important", Icons.Outlined.PriorityHigh) { vm.quickRate(ids, Rating.IMPORTANT) }
                ActionIcon("Rate, categorize & label", Icons.Outlined.Label) { vm.dialog = Dialog.Rate(listOf(m.id), false) }
            }
        }
    }
}
