package dev.trellis.app.desktop

import dev.trellis.app.mobile.Forest
import dev.trellis.app.mobile.LocalForest

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.activity.FocusSession
import dev.trellis.app.mobile.PhoneButton
import dev.trellis.app.mobile.Touch
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class FocusTarget(val title: String, val path: String, val open: () -> Unit)
internal data class FocusSlice(val session: FocusSession, val from: Long, val to: Long)
internal data class FocusDay(val date: LocalDate, val slices: List<FocusSlice>) {
    val totalMs: Long = slices.sumOf { it.to - it.from }
}

internal fun focusDay(date: LocalDate, sessions: List<FocusSession>, zone: ZoneId, now: Long): FocusDay {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return FocusDay(date, sessions.flatMap { session ->
        session.intervals.mapNotNull { interval ->
            val from = maxOf(interval.fromMs, start)
            val to = minOf(interval.toMs ?: now, end)
            if (to > from) FocusSlice(session, from, to) else null
        }
    }.sortedBy { it.from })
}

internal fun focusDuration(ms: Long): String {
    if (ms in 1..59_999) return "<1′"
    val minutes = ms / 60_000
    return when {
        minutes < 60 -> "${minutes}′"
        minutes % 60 == 0L -> "${minutes / 60}h"
        else -> "${minutes / 60}h ${minutes % 60}′"
    }
}

private val FocusDate = DateTimeFormatter.ofPattern("M.d")
private val FocusTime = DateTimeFormatter.ofPattern("HH:mm")
private fun focusTime(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).format(FocusTime)

@Composable
internal fun FocusTargetPicker(runtime: AppRuntime, dismiss: () -> Unit) {
    var targets by remember { mutableStateOf<List<FocusTarget>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(runtime) {
        try {
            targets = runtime.focusTargets()
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("选择专注目标") }, text = {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            when {
                failed -> Text("目标读取失败")
                targets == null -> Text("正在读取目标…")
                targets.isNullOrEmpty() -> Text("当前没有可计时的计划行动或待办。")
            }
            targets.orEmpty().forEach { target ->
                Column(Modifier.fillMaxWidth().clickable { dismiss(); target.open() }.padding(vertical = 10.dp)) {
                    Text(target.title)
                    Text(target.path, style = LocalTrellisTokens.current.type.meta)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayFocusCard(
    day: FocusDay,
    zone: ZoneId,
    colorOf: (String?) -> Color,
    active: FocusSession?,
    activeLabel: String,
    onStart: (() -> Unit)?,
    onAddRecord: () -> Unit,
    onEditRecord: (FocusSession) -> Unit,
    mobile: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    val rows = day.slices.filter { it.session.id != active?.id }.groupBy { it.session.id }.values.toList()
    TrellisCardGroup(Modifier.padding(bottom = 2.dp), outlined = true) {
        Column(Modifier.padding(20.dp)) {
            if (mobile) {
                Text("专注记录", style = tokens.type.title)
                Spacer(Modifier.height(tokens.space.s))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
                    verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
                ) {
                    if (onStart != null) PhoneButton("开始专注", onStart)
                    PhoneButton("＋ 补记", onAddRecord, filled = onStart == null)
                }
                Spacer(Modifier.height(tokens.space.s))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("专注记录", Modifier.weight(1f), style = tokens.type.title)
                    if (onStart != null) ChromeTextLink("开始专注", onClick = onStart)
                    ChromeTextLink("＋ 补记", onClick = onAddRecord)
                }
            }
            active?.let { session ->
                val slices = day.slices.filter { it.session.id == session.id }
                val periods = slices.map { focusIntervalLabel(it, day.date, zone) }.toMutableList()
                if (session.intervals.last().toMs == null) {
                    val start = slices.lastOrNull()?.from ?: session.intervals.last().fromMs
                    val runningPeriod = focusTime(start, zone) + " – 进行中"
                    if (periods.isEmpty()) periods += runningPeriod else periods[periods.lastIndex] = runningPeriod
                }
                FocusRow(session, periods, activeLabel + " · " + focusDuration(slices.sumOf { it.to - it.from }),
                    colorOf(session.planId))
            }
            if (rows.isEmpty() && active == null) Text("当天还没有专注记录。", Modifier.padding(top = 14.dp), style = tokens.type.body)
            val scroll = rememberScrollState()
            var lastMaximum by remember(day.date) { mutableStateOf(0) }
            LaunchedEffect(day.date, scroll.maxValue) {
                val max = scroll.maxValue
                if (max != Int.MAX_VALUE) {
                    if (scroll.value >= lastMaximum) scroll.scrollTo(max)
                    lastMaximum = max
                }
            }
            Column(Modifier.heightIn(max = 360.dp)
                .scrollFade(tokens.colors.surface, { scroll.canScrollBackward }).verticalScroll(scroll)) {
                rows.forEach { slices ->
                    val first = slices.first()
                    TrellisDivider()
                    val continuation = first.session.startedAt < day.date.atStartOfDay(zone).toInstant().toEpochMilli()
                    FocusRow(
                        first.session, slices.map { focusIntervalLabel(it, day.date, zone) },
                        focusDuration(slices.sumOf { it.to - it.from }),
                        colorOf(first.session.planId), continuation,
                        onEdit = { onEditRecord(first.session) },
                        wholeRowButton = mobile,
                    )
                }
            }
        }
    }
}

internal fun focusIntervalLabel(slice: FocusSlice, day: LocalDate, zone: ZoneId): String {
    val from = Instant.ofEpochMilli(slice.from).atZone(zone)
    val to = Instant.ofEpochMilli(slice.to).atZone(zone)
    val seconds = to.toLocalDate() == day && from.hour == to.hour && from.minute == to.minute
    val format = if (seconds) DateTimeFormatter.ofPattern("HH:mm:ss") else FocusTime
    val end = if (to.toLocalDate() > day) "24:00" else to.format(format)
    return from.format(format) + " – " + end
}

@Composable
private fun FocusRow(
    session: FocusSession,
    periods: List<String>,
    duration: String,
    color: Color,
    continuation: Boolean = false,
    onEdit: (() -> Unit)? = null,
    wholeRowButton: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    val row = if (wholeRowButton && onEdit != null) {
        Modifier.fillMaxWidth().heightIn(min = Touch)
            .clip(RoundedCornerShape(tokens.radius.small))
            .clickable(role = Role.Button, onClickLabel = "修改专注记录", onClick = onEdit)
            .padding(horizontal = tokens.space.xs)
    } else Modifier
    Column(row.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(7.dp).background(color, RoundedCornerShape(2.dp)))
            Text(session.title, Modifier.weight(1f), style = tokens.type.body)
            Text(duration, style = tokens.type.meta)
            if (wholeRowButton && onEdit != null) {
                Text("›", style = tokens.type.control, color = tokens.colors.ink2,
                    modifier = Modifier.clearAndSetSemantics {})
            } else if (onEdit != null) ChromeTextLink("修改", onClick = onEdit)
        }
        periods.forEach { Text(it, style = tokens.type.meta, color = tokens.colors.ink2) }
        val extra = listOf(
            session.subtitle, if (continuation) "续自前日" else "",
            if (session.status == "estimated") "起止时间按原投入时长推算" else "",
        ).filter { it.isNotBlank() }
        if (extra.isNotEmpty()) {
            Text(extra.joinToString(" · "), style = tokens.type.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (session.note.isNotBlank()) Text(session.note, style = tokens.type.meta, color = tokens.colors.ink2)
    }
}

@Composable
internal fun WeekFocusCard(
    days: List<FocusDay>, today: LocalDate, zone: ZoneId, colorOf: (String?) -> Color, onDay: (LocalDate) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    var selected by remember(days) { mutableStateOf<FocusSlice?>(null) }
    val hourHeight = 40.dp
    val scroll = rememberScrollState()
    LaunchedEffect(days.firstOrNull()?.date) {
        val focusHour = if (days.any { it.date == today }) java.time.LocalTime.now(zone).hour - 6 else 8
        val maximum = snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
        scroll.scrollTo(maximum * focusHour.coerceIn(0, 12) / 12)
    }
    TrellisCardGroup(outlined = true) {
        Column(Modifier.padding(16.dp)) {
            Text("专注时间表", style = tokens.type.title)
            Row(Modifier.padding(vertical = 10.dp)) {
                Spacer(Modifier.width(44.dp))
                days.forEach { day ->
                    Column(Modifier.weight(1f).clickable { onDay(day.date) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(day.date.format(FocusDate), style = tokens.type.meta,
                            color = if (day.date == today) tokens.colors.accent else tokens.colors.ink)
                        Text(if (day.totalMs > 0) focusDuration(day.totalMs) else "—", style = tokens.type.caption,
                            maxLines = 1)
                    }
                }
            }
            val visibleHeight = 480.dp
            Box(Modifier.fillMaxWidth().height(visibleHeight)
                .scrollFade(tokens.colors.surface, { scroll.canScrollBackward }, { scroll.canScrollForward })) {
                Row(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Column(Modifier.width(44.dp)) {
                        repeat(24) { hour ->
                            Text("${hour.toString().padStart(2, '0')}:00", Modifier.height(hourHeight), style = tokens.type.caption)
                        }
                    }
                    days.forEach { day ->
                        Box(Modifier.weight(1f).height(hourHeight * 24)
                            .background(if (day.date == today) tokens.colors.accent.copy(alpha = .08f) else Color.Transparent)) {
                            Column {
                                repeat(24) { Box(Modifier.height(hourHeight)) { TrellisDivider() } }
                            }
                            val dayStart = day.date.atStartOfDay(zone).toInstant().toEpochMilli()
                            val actualDayMs = day.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - dayStart
                            day.slices.forEach { slice ->
                                val y = (slice.from - dayStart).toFloat() / actualDayMs * 24
                                val length = (slice.to - slice.from).toFloat() / actualDayMs * 24
                                val color = colorOf(slice.session.planId)
                                val label = slice.session.title + " · " + focusIntervalLabel(slice, day.date, zone) + " · " + focusDuration(slice.to - slice.from)
                                Box(Modifier.offset(y = hourHeight * y).fillMaxWidth().padding(horizontal = 2.dp)
                                    .height((hourHeight * length).coerceAtLeast(1.dp)).clip(RoundedCornerShape(3.dp))
                                    .background(color).onFocusChanged { if (it.isFocused) selected = slice }.clickable { selected = slice }
                                    .semantics { contentDescription = label }) {
                                    if (hourHeight * length >= 32.dp) Text(focusTime(slice.from, zone) + " " + slice.session.title, Modifier.padding(3.dp),
                                        style = tokens.type.caption, color = if (color.luminance() > .18f) Color(0xFF111111) else Color.White,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            val names = days.flatMap { it.slices }.map { it.session }.distinctBy { it.planId }
            if (names.isNotEmpty()) {
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    names.forEach { session ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(colorOf(session.planId), RoundedCornerShape(2.dp)))
                            Text(session.subtitle.substringBefore(" › ").ifBlank { "计划" }, style = tokens.type.caption)
                        }
                    }
                }
            }
            val detail = selected
            Text(
                when {
                    detail != null -> {
                        val date = Instant.ofEpochMilli(detail.from).atZone(zone).toLocalDate()
                        val endTime = if (Instant.ofEpochMilli(detail.to).atZone(zone).toLocalDate() > date) "24:00" else focusTime(detail.to, zone)
                        "${date.format(FocusDate)} · ${focusTime(detail.from, zone)}–$endTime · ${focusDuration(detail.to - detail.from)}　${detail.session.title}　${detail.session.subtitle}"
                    }
                    days.all { it.slices.isEmpty() } -> "本周还没有专注记录。"
                    else -> "选择时间块查看记录"
                },
                Modifier.padding(top = 12.dp), style = tokens.type.body,
            )
        }
    }
}

@Composable
internal fun RangeFocusCard(days: List<FocusDay>, onDay: (LocalDate) -> Unit) {
    val tokens = LocalTrellisTokens.current
    val max = (days.maxOfOrNull { it.totalMs } ?: 0).coerceAtLeast(1)
    val first = days.firstOrNull()?.date ?: return
    val weeks = (List(first.dayOfWeek.value - 1) { null } + days).chunked(7)
    TrellisCardGroup(outlined = true) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (days.size <= 14) "每日专注" else "专注日历", style = tokens.type.title)
            when {
                days.size <= 14 -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    days.forEach { day ->
                        Column(Modifier.width(46.dp).clickable { onDay(day.date) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (day.totalMs > 0) focusDuration(day.totalMs) else "—", style = tokens.type.caption)
                            Box(Modifier.height(84.dp).padding(vertical = 3.dp), contentAlignment = Alignment.BottomCenter) {
                                Box(Modifier.width(20.dp).height((78.dp * (day.totalMs.toFloat() / max)).coerceAtLeast(1.dp))
                                    .background(tokens.colors.accent, RoundedCornerShape(3.dp)))
                            }
                            Text(day.date.format(FocusDate), style = tokens.type.caption)
                        }
                    }
                }
                days.size <= 45 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        "一二三四五六日".forEach { Text(it.toString(), Modifier.weight(1f), style = tokens.type.caption) }
                        Text("周合计", Modifier.width(57.dp), style = tokens.type.caption)
                    }
                    val totals = weeks.map { week -> week.filterNotNull().sumOf { it.totalMs } }
                    val maxWeek = totals.maxOrNull()?.coerceAtLeast(1) ?: 1
                    weeks.forEachIndexed { index, week ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            repeat(7) { day ->
                                FocusTile(week.getOrNull(day), max, Modifier.weight(1f), onDay)
                            }
                            Column(Modifier.width(57.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(focusDuration(totals[index]), style = tokens.type.meta, maxLines = 1)
                                FocusTotalBar(totals[index], maxWeek)
                            }
                        }
                    }
                }
                else -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val cellWidth = if (days.size > 120) 20.dp else 26.dp
                        var lastMonth: java.time.YearMonth? = null
                        weeks.forEach { week ->
                            val month = week.filterNotNull().first().date.let(java.time.YearMonth::from)
                            Column(Modifier.width(cellWidth), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(if (lastMonth != month) month.monthValue.toString() + "月" else "",
                                    Modifier.height(18.dp), style = tokens.type.caption, maxLines = 1)
                                repeat(7) { index ->
                                    FocusTile(week.getOrNull(index), max, Modifier.fillMaxWidth(), onDay, compact = true)
                                }
                            }
                            lastMonth = month
                        }
                    }
                    val months = days.groupBy { java.time.YearMonth.from(it.date) }.mapValues { (_, records) ->
                        records.sumOf { it.totalMs }
                    }
                    val maxMonth = months.values.maxOrNull()?.coerceAtLeast(1) ?: 1
                    months.forEach { (month, total) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("$month", Modifier.width(56.dp), style = tokens.type.meta)
                            Box(Modifier.weight(1f)) { FocusTotalBar(total, maxMonth) }
                            Text(focusDuration(total), Modifier.width(60.dp), style = tokens.type.meta, maxLines = 1)
                        }
                    }
                }
            }
            if (days.size > 14) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("少", style = tokens.type.caption)
                    for (level in (if (LocalForest.current) 0 else 1)..4) {
                        Box(Modifier.size(width = 13.dp, height = 9.dp)
                            .background(focusHeatColor(level), RoundedCornerShape(2.dp)))
                    }
                    Text("多", style = tokens.type.caption)
                }
            }
        }
    }
}

@Composable
private fun FocusTotalBar(total: Long, max: Long) {
    val tokens = LocalTrellisTokens.current
    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(tokens.colors.rule)) {
        Box(Modifier.fillMaxWidth(total.toFloat() / max).fillMaxHeight().background(tokens.colors.accent))
    }
}

@Composable
private fun focusHeatColor(level: Int): Color {
    if (LocalForest.current) return Forest.heat[level]
    val accent = LocalTrellisTokens.current.colors.accent
    return if (level == 0) MaterialTheme.colorScheme.surfaceVariant else accent.copy(alpha = if (level == 4) 1f else level * .18f)
}

@Composable
private fun FocusTile(day: FocusDay?, max: Long, modifier: Modifier, onDay: (LocalDate) -> Unit, compact: Boolean = false) {
    val tokens = LocalTrellisTokens.current
    val base = modifier.height(if (compact) 24.dp else 34.dp)
    if (day == null) {
        Spacer(base)
        return
    }
    val level = if (LocalForest.current) Forest.heatLevel(day.totalMs) else kotlin.math.ceil(day.totalMs.toDouble() * 4 / max).toInt()
    val background = focusHeatColor(level)
    Box(base.clip(RoundedCornerShape(4.dp)).background(background).clickable { onDay(day.date) }
        .semantics { contentDescription = "${day.date} · ${focusDuration(day.totalMs)}" }, contentAlignment = Alignment.Center) {
        Text(day.date.dayOfMonth.toString(), style = tokens.type.caption,
            color = if (level == 4) tokens.colors.onAccent else tokens.colors.ink)
    }
}

@Composable
internal fun PlanColorDot(color: Color) {
    Box(Modifier.size(7.dp).background(color, RoundedCornerShape(2.dp)))
}

private fun Modifier.scrollFade(surface: Color, top: () -> Boolean, bottom: () -> Boolean = { false }): Modifier =
    drawWithContent {
        drawContent()
        val height = 26.dp.toPx().coerceAtMost(size.height / 2)
        if (height <= 0) return@drawWithContent
        if (top()) {
            drawRect(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)), endY = height),
                size = Size(size.width, height))
        }
        if (bottom()) {
            val start = size.height - height
            drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface), startY = start, endY = size.height),
                topLeft = Offset(0f, start), size = Size(size.width, height))
        }
    }
