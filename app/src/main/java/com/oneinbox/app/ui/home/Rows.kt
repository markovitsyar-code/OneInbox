package com.oneinbox.app.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneinbox.app.data.SwipeAction
import com.oneinbox.app.data.ThemeId
import com.oneinbox.app.domain.Apps
import com.oneinbox.app.domain.Brain
import com.oneinbox.app.domain.Rating
import com.oneinbox.app.domain.RatingSource
import com.oneinbox.app.domain.Row as MsgRow
import com.oneinbox.app.domain.Snooze
import com.oneinbox.app.domain.Status
import com.oneinbox.app.ui.Avatar
import com.oneinbox.app.ui.AppTile
import com.oneinbox.app.ui.RatingTag
import com.oneinbox.app.ui.Tag
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette

private fun swipeColor(a: SwipeAction) = when (a) {
    SwipeAction.DONE -> Color(0xFF15803D); SwipeAction.SNOOZE -> Color(0xFFB45309); SwipeAction.IMPORTANT -> Color(0xFFDC2626)
    SwipeAction.RATE -> Color(0xFF2563EB); SwipeAction.SPAM -> Color(0xFF57534E); SwipeAction.UNREAD -> Color(0xFF4338CA)
}

/**
 * One message row in any of the five designs, with swipe (left/right actions), tap and long-press (rate & label).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MessageRow(
    row: MsgRow,
    index: Int,
    brain: Brain,
    theme: ThemeId,
    compact: Boolean,
    groupedByRating: Boolean,
    swipeRight: SwipeAction,
    swipeLeft: SwipeAction,
    selecting: Boolean,
    selected: Boolean,
    highlighted: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onSwipe: (SwipeAction) -> Unit,
    onRsvp: ((String) -> Unit)? = null,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val m = row.message
    val state = rememberSwipeToDismissBoxState()
    // Act once the swipe settles, then spring the row back; the list itself updates from the data.
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> { onSwipe(swipeRight); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.EndToStart -> { onSwipe(swipeLeft); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.Settled -> {}
        }
    }
    val shape = when (theme) { ThemeId.LANES -> RoundedCornerShape(16.dp); ThemeId.CONVERSATIONS -> RoundedCornerShape(20.dp); else -> RoundedCornerShape(0.dp) }
    val rowBg = when {
        highlighted -> p.accent.copy(alpha = 0.10f)
        theme == ThemeId.LANES -> p.surface
        theme == ThemeId.CONVERSATIONS && m.status == Status.WAITING && brain.rating(m) == Rating.IMPORTANT -> p.surface
        else -> Color.Transparent
    }
    val label = buildString {
        if (m.status == Status.WAITING) append("Unread. ")
        append(m.from); if (m.group.isNotBlank()) append(" in ${m.group}")
        append(", ${Apps.get(m.appId).name}, ${m.subject}, ${fmtTime(m.ts)}. Long-press to rate and label.")
    }
    Column(Modifier.padding(bottom = if (theme == ThemeId.LANES) 8.dp else if (theme == ThemeId.CONVERSATIONS) 4.dp else 0.dp)) {
        SwipeToDismissBox(
            state = state,
            enableDismissFromStartToEnd = !selecting,
            enableDismissFromEndToStart = !selecting,
            backgroundContent = {
                val dir = state.dismissDirection
                val action = if (dir == SwipeToDismissBoxValue.EndToStart) swipeLeft else swipeRight
                Box(
                    Modifier.fillMaxSize().clip(shape).background(if (dir == SwipeToDismissBoxValue.Settled) Color.Transparent else swipeColor(action)).padding(horizontal = 22.dp),
                    contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
                ) { if (dir != SwipeToDismissBoxValue.Settled) Text(action.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            },
        ) {
            Box(
                Modifier.fillMaxWidth().clip(shape).background(if (rowBg == Color.Transparent) p.bg else rowBg)
                    .combinedClickable(
                        onClick = onOpen,
                        onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress() },
                    )
                    .semantics { contentDescription = label },
            ) {
                Row(Modifier.fillMaxWidth().padding(rowPadding(theme, compact)), verticalAlignment = if (theme == ThemeId.MIDNIGHT || theme == ThemeId.CONVERSATIONS) Alignment.CenterVertically else Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selecting) Box(
                        Modifier.align(Alignment.CenterVertically).size(24.dp).clip(CircleShape)
                            .background(if (selected) p.accent else Color.Transparent).border(2.dp, if (selected) p.accent else p.muted, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = p.onAccent) }
                    when (theme) {
                        ThemeId.MIDNIGHT -> {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(brain.rating(m)?.let { p.rating(it) } ?: Color.Transparent))
                            AppTile(m.appId, if (compact) 22.dp else 28.dp)
                        }
                        ThemeId.MONO -> Text(
                            "%02d".format(index + 1), fontWeight = FontWeight.Black, fontSize = 13.sp, modifier = Modifier.width(22.dp),
                            color = if (brain.rating(m) == Rating.IMPORTANT) p.accent else p.muted,
                        )
                        ThemeId.CONVERSATIONS -> Avatar(brain.canon(m.from), m.appId, if (compact) 38.dp else 48.dp)
                        ThemeId.CLARITY -> AppTile(m.appId, if (compact) 32.dp else 40.dp)
                        ThemeId.LANES -> {}
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        RowText(row, brain, theme, compact, groupedByRating)
                    }
                }
            }
        }
        if (m.invite.isNotBlank() && !compact) InviteBar(m.invite, m.inviteResponse?.label, onRsvp)
        if (theme != ThemeId.LANES && theme != ThemeId.CONVERSATIONS) HorizontalDivider(color = p.line, thickness = 1.dp)
    }
}

private fun rowPadding(theme: ThemeId, compact: Boolean) = when (theme) {
    ThemeId.LANES -> androidx.compose.foundation.layout.PaddingValues(14.dp, 12.dp)
    ThemeId.CONVERSATIONS -> androidx.compose.foundation.layout.PaddingValues(10.dp)
    ThemeId.MIDNIGHT -> androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = if (compact) 7.dp else 9.dp)
    else -> androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = if (compact) 8.dp else 11.dp)
}

@Composable
private fun RowText(row: MsgRow, brain: Brain, theme: ThemeId, compact: Boolean, groupedByRating: Boolean) {
    val p = LocalPalette.current
    val m = row.message
    val unread = m.status == Status.WAITING
    val app = Apps.get(m.appId)
    val vip = brain.isVip(m)
    val who = buildAnnotatedString {
        if (vip) withStyle(SpanStyle(color = p.vip)) { append("★ ") }
        append(m.from)
        if (row.count > 1) withStyle(SpanStyle(color = p.muted, fontWeight = FontWeight.Bold)) { append("  ${row.count}") }
        if (m.group.isNotBlank() && theme != ThemeId.MONO) withStyle(SpanStyle(color = p.muted, fontWeight = FontWeight.Normal)) { append(" · ${m.group}") }
    }
    val time = @Composable { Text(fmtTime(m.ts), color = p.muted, fontSize = 12.sp, maxLines = 1) }

    if (theme == ThemeId.MONO) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((app.name + if (m.group.isNotBlank()) " · ${m.group}" else "").uppercase(), color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            time()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (theme == ThemeId.LANES) Text(app.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(app.color)).padding(horizontal = 7.dp, vertical = 2.dp))
        Text(
            if (theme == ThemeId.MONO) buildAnnotatedString { if (vip) withStyle(SpanStyle(color = p.vip)) { append("★ ") }; append(m.from) } else who,
            color = p.text, fontSize = if (compact) 14.sp else 15.sp,
            fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (theme != ThemeId.MONO) time()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            (if (theme == ThemeId.CONVERSATIONS && m.group.isNotBlank()) "${m.group}: " else "") + m.subject,
            color = if (unread) p.text else p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (theme == ThemeId.CONVERSATIONS && unread) {
            val r = brain.rating(m)
            Box(Modifier.padding(start = 8.dp).clip(CircleShape).background(r?.let { p.rating(it) } ?: p.muted).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(if (r == Rating.IMPORTANT) "!" else row.count.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
    if (!compact) Tags(m, brain, hideRating = groupedByRating)
}

@Composable
fun Tags(m: com.oneinbox.app.domain.Message, brain: Brain, hideRating: Boolean = false) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val r = brain.rating(m)
    val src = brain.ratingSource(m)
    val cats = brain.categories(m)
    val labels = brain.labels(m)
    val any = m.back || m.isSnoozed(now) || (r != null && !hideRating) || cats.isNotEmpty() || labels.isNotEmpty() || m.status == Status.REPLIED || m.attachment.isNotBlank()
    if (!any) return
    Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (m.back) Tag("Back from snooze", p.important)
        m.snoozeUntil?.takeIf { it > now }?.let { Tag("until ${Snooze.describe(it, now)}") }
        if (r != null && !hideRating) RatingTag(r, auto = src == RatingSource.AUTO, rule = src == RatingSource.RULE)
        cats.take(2).forEach { Tag(it) }
        labels.take(3).forEach { Tag("#$it") }
        if (m.status == Status.REPLIED) Tag("↩ Replied")
        if (m.attachment.isNotBlank()) Icon(Icons.Outlined.AttachFile, "Has attachment", Modifier.size(14.dp), tint = p.muted)
    }
}

@Composable
private fun InviteBar(text: String, answered: String?, onRsvp: ((String) -> Unit)?) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(start = 56.dp, end = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Event, null, Modifier.size(14.dp), tint = p.muted)
            Text(text, color = p.muted, fontSize = 12.sp)
        }
        if (answered != null) Tag(answered, p.regular)
        else if (onRsvp != null) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.oneinbox.app.ui.Pill("Accept", true, { onRsvp("accept") })
            com.oneinbox.app.ui.Pill("Maybe", false, { onRsvp("tentative") })
            com.oneinbox.app.ui.Pill("Decline", false, { onRsvp("decline") })
        }
    }
}

@Composable
fun GroupHeader(title: String, count: Int, color: Color) {
    val p = LocalPalette.current
    Row(Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(title.uppercase(), color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
        Text(count.toString(), color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SnoozedNote(at: Long) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Schedule, null, Modifier.size(12.dp), tint = p.muted)
        Text(" until ${Snooze.describe(at, System.currentTimeMillis())}", color = p.muted, fontSize = 11.sp)
    }
}
