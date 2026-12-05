package com.oneinbox.app.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.ui.theme.LocalPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// ---------- formatting ----------

fun fmtTime(ts: Long, now: Long = System.currentTimeMillis()): String {
    val z = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(ts).atZone(z)
    val today = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
    return when {
        d.toLocalDate() == today -> d.format(DateTimeFormatter.ofPattern("HH:mm"))
        d.toLocalDate() == today.minusDays(1) -> "Yesterday"
        d.toLocalDate().isAfter(today.minusDays(7)) -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        else -> d.format(DateTimeFormatter.ofPattern("d MMM"))
    }
}

fun fmtFull(ts: Long): String = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm"))

fun initials(name: String) = name.replace(Regex("[#@]"), "").split(Regex("\\s+")).filter { it.isNotBlank() }.take(2)
    .joinToString("") { it.take(1) }.uppercase()

private val AVATARS = listOf(0xFFFDE68A, 0xFFFBCFE8, 0xFFBFDBFE, 0xFFC7D2FE, 0xFFBBF7D0, 0xFFDDD6FE, 0xFFFED7AA, 0xFFE9D5FF, 0xFFA5F3FC)
fun avatarColor(name: String) = Color(AVATARS[name.sumOf { it.code } % AVATARS.size])

// ---------- small building blocks ----------

@Composable
fun AppTile(appId: String, size: Dp = 40.dp, corner: Dp = size * 0.3f, badge: Int = 0, warn: Boolean = false) {
    val a = Apps.get(appId)
    val p = LocalPalette.current
    Box {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(corner)).background(Color(a.color)),
            contentAlignment = Alignment.Center,
        ) { Text(a.letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp) }
        if (badge > 0) Box(
            Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).clip(CircleShape).background(p.important).padding(horizontal = 5.dp),
        ) { Text(badge.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        if (warn) Box(Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(12.dp).clip(CircleShape).background(p.warn).border(2.dp, p.bg, CircleShape))
    }
}

@Composable
fun Avatar(name: String, appId: String?, size: Dp = 48.dp) {
    val p = LocalPalette.current
    Box {
        Box(Modifier.size(size).clip(CircleShape).background(avatarColor(name)), contentAlignment = Alignment.Center) {
            Text(initials(name), color = Color(0xFF1E1B4B), fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.33f).sp)
        }
        if (appId != null) Box(
            Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(20.dp).clip(CircleShape)
                .background(Color(Apps.get(appId).color)).border(2.dp, p.bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(Apps.get(appId).letter.take(1), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold) }
    }
}

@Composable
fun Tag(text: String, color: Color? = null, dashed: Boolean = false) {
    val p = LocalPalette.current
    val fg = color ?: p.muted
    val m = Modifier.clip(RoundedCornerShape(10.dp)).let {
        when {
            dashed -> it.border(1.dp, fg, RoundedCornerShape(10.dp))
            color != null -> it.background(color.copy(alpha = 0.16f))
            else -> it.background(p.surface2)
        }
    }
    Text(text, modifier = m.padding(horizontal = 8.dp, vertical = 2.dp), color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
fun RatingTag(r: Rating, auto: Boolean, rule: Boolean) {
    val p = LocalPalette.current
    Tag(r.label + when { auto -> " · auto"; rule -> " · rule"; else -> "" }, p.rating(r), dashed = auto)
}

@Composable
fun Pill(text: String, on: Boolean, onClick: () -> Unit, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(
        modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (on) p.accent else p.surface)
            .border(1.dp, if (on) p.accent else p.line, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = if (on) p.onAccent else p.text)
        Text(text, color = if (on) p.onAccent else p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
fun Label(text: String, top: Dp = 18.dp) {
    Text(text, color = LocalPalette.current.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = top, bottom = 8.dp))
}

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), color = LocalPalette.current.accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 26.dp, bottom = 4.dp))
}

@Composable
fun SwitchRow(title: String, checked: Boolean, sub: String = "", onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp)
            if (sub.isNotBlank()) Text(sub, color = p.muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (v, l) ->
            SegmentedButton(selected = v == selected, onClick = { onSelect(v) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
            }
        }
    }
}

/** Full-screen page with a back arrow and title. */
@Composable
fun Page(title: String, subtitle: String = "", onBack: () -> Unit, actions: @Composable () -> Unit = {}, bottom: @Composable () -> Unit = {},
         scroll: androidx.compose.foundation.ScrollState? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.background(p.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.text) }
            Column(Modifier.weight(1f)) {
                Text(title, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 0.dp).background(p.line).heightIn(min = 1.dp, max = 1.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll ?: rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), content = content)
        bottom()
    }
}

/** True when Android's Back / Home / Recents bar should stay hidden (Settings › Full screen). */
val LocalFullScreen = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Extra content run inside every sheet (Android: hides the navigation buttons in the sheet's window). */
val LocalSheetExtra = androidx.compose.runtime.staticCompositionLocalOf<@Composable () -> Unit> { {} }

/** Bottom sheet with a title, a close button and scrolling content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetFrame(title: String, subtitle: String = "", onDismiss: () -> Unit, footer: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        LocalSheetExtra.current()
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, color = p.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close", tint = p.text) }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 12.dp), content = content)
        Box(Modifier.navigationBarsPadding()) { footer() }
    }
}

@Composable
fun Spacer8() = Spacer(Modifier.width(8.dp))

/**
 * The "elevator": a scroll bar at the right of a list. Drag the handle to move quickly through a long section,
 * or tap the track to jump there. Shared by the phone and the Windows app.
 */
@Composable
fun Elevator(state: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo.size
    if (total == 0 || visible == 0 || (visible >= total && state.firstVisibleItemIndex == 0 && !state.canScrollForward)) return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.width(22.dp).fillMaxHeight()) {
        val trackH = constraints.maxHeight.toFloat()
        val minThumb = with(density) { 44.dp.toPx() }
        val thumbH = (trackH * visible / total).coerceIn(minThumb.coerceAtMost(trackH), trackH)
        val firstSize = info.visibleItemsInfo.first().size.coerceAtLeast(1)
        val pos = state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset.toFloat() / firstSize
        val range = (total - visible).coerceAtLeast(1)
        val top = ((trackH - thumbH) * (pos / range)).coerceIn(0f, (trackH - thumbH).coerceAtLeast(0f))
        val latestTop = androidx.compose.runtime.rememberUpdatedState(top)
        fun jumpTo(y: Float) {
            val f = (y / (trackH - thumbH).coerceAtLeast(1f)).coerceIn(0f, 1f)
            scope.launch { state.scrollToItem((f * range).toInt().coerceIn(0, total - 1)) }
        }
        Box(Modifier.align(Alignment.TopCenter).width(4.dp).fillMaxHeight().clip(androidx.compose.foundation.shape.CircleShape).background(p.line)
            .pointerInput(total) { detectTapGestures { o -> jumpTo(o.y - thumbH / 2) } })
        var dragY by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        Box(
            Modifier.align(Alignment.TopCenter).offset { androidx.compose.ui.unit.IntOffset(0, top.toInt()) }
                .width(22.dp).height(with(density) { thumbH.toDp() })
                .pointerInput(total, trackH) {
                    detectVerticalDragGestures(onDragStart = { dragY = latestTop.value }) { change, dy ->
                        change.consume(); dragY += dy; jumpTo(dragY)
                    }
                }
                .semantics { contentDescription = "Scroll" },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(7.dp).fillMaxHeight().clip(androidx.compose.foundation.shape.CircleShape).background(p.accent.copy(alpha = 0.75f))) }
    }
}
