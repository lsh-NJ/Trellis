package dev.trellis.app.desktop

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.trellis.app.mobile.Forest
import dev.trellis.app.mobile.LocalForest
import dev.trellis.app.mobile.TracklessSegmented

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.activity.AppSlice
import dev.trellis.activity.CategorySlice
import dev.trellis.activity.ClassificationExplanation
import dev.trellis.activity.FocusSession
import dev.trellis.activity.DaySummary
import dev.trellis.activity.RangeSummary
import dev.trellis.activity.Segment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 活动页：ActivityWatch 原始记录按分类整理后，回答「今天/这段时间花在哪了」。
 *
 * 页面只摆数据：分类、颜色、时长都是 `:features:activity` 的 ActivityAggregator 算好的，
 * 这里不做规则匹配，也不重新累计数字。
 *
 * 隐私：默认只显示「进程名 + 分类」；窗口标题、标签页 URL 收进点开后的详情浮层。
 * 未分类记录不占主视线，收在页面底部的折叠块里。
 */
@Composable
internal fun ActivityScreen(runtime: AppRuntime, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val today = runtime.clock.today()
    val zone = runtime.clock.zone

    val forest = LocalForest.current
    val planTint: (String?) -> Color = { id ->
        if (forest && id != null) Forest.plan(id) else runtime.focusPlanColor(id)
    }
    var mode by remember { mutableStateOf(ActivityMode.Day) }
    // 从计划页「AI 自动完成」卡片点「学习 · 网页标题」过来时直接落在归因那天；
    // 其余进入方式照旧落在今天。
    var selectedDay by remember { mutableStateOf(runtime.pendingActivityDay ?: today) }
    var rangeStart by remember { mutableStateOf(today.minusDays(29)) }
    var rangeEnd by remember { mutableStateOf(today) }

    var daySummary by remember(selectedDay) { mutableStateOf<DaySummary?>(null) }
    var daySegments by remember(selectedDay) { mutableStateOf<List<Segment>>(emptyList()) }
    var rangeSummary by remember { mutableStateOf<RangeSummary?>(null) }
    var showFocusTargets by remember { mutableStateOf(false) }
    var addFocusRecord by remember { mutableStateOf(false) }
    var editFocusRecord by remember { mutableStateOf<FocusSession?>(null) }
    val weekStart = selectedDay.minusDays((selectedDay.dayOfWeek.value - 1).toLong())
    val first = when (mode) {
        ActivityMode.Week -> weekStart
        ActivityMode.Range -> rangeStart
        else -> selectedDay
    }
    val last = when (mode) {
        ActivityMode.Week -> weekStart.plusDays(6)
        ActivityMode.Range -> rangeEnd
        else -> selectedDay
    }
    var focusSessions by remember(first, last) { mutableStateOf<List<FocusSession>>(emptyList()) }
    var focusReadError by remember(first, last) { mutableStateOf(false) }
    var focusLoading by remember(first, last) { mutableStateOf(true) }
    LaunchedEffect(first, last, mode, runtime.focusRevision, runtime.syncRevision) {
        if (mode !in listOf(ActivityMode.Day, ActivityMode.Week, ActivityMode.Range)) return@LaunchedEffect
        try {
            focusSessions = runtime.focusSessions(first, last)
            focusReadError = false
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            focusReadError = true
        } finally {
            focusLoading = false
        }
    }
    val active = runtime.activeFocus.takeIf { mode == ActivityMode.Day && selectedDay == today }
    val now = if (active != null) {
        @Suppress("UNUSED_VARIABLE") val tick = runtime.timerElapsedSeconds
        runtime.clock.nowMs()
    } else 0L
    val focusDays = remember(first, last, focusSessions, active, now, zone) {
        val records = focusSessions + listOfNotNull(active)
        generateSequence(first) { it.plusDays(1).takeUnless { next -> next > last } }
            .map { focusDay(it, records, zone, now) }.toList()
    }

    // 同步成功一次就加一，让下面的 LaunchedEffect 重新取数；同步失败只显示一句话，不清空已有画面。
    var reloadTick by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var rangeMessage by remember { mutableStateOf<String?>(null) }

    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Segment?>(null) }
    var classify by remember { mutableStateOf<Segment?>(null) }
    var assignSegment by remember { mutableStateOf<Segment?>(null) }

    // 饼图里是否隐藏「未追踪 / 未分类」：日视图和范围总览共用，切换视图时保持用户选择。
    var hideUntracked by remember { mutableStateOf(false) }

    // 进页面才开库，然后按 settings.json 的间隔轮询；离开页面时作用域取消，后台不再跑。
    LaunchedEffect(Unit) {
        // 上面已经把它当初始日期用了，这里只负责消费掉，免得下次进页面又跳回那天。
        runtime.pendingActivityDay = null
        runtime.ensureActivityEngine()
        while (true) {
            runtime.syncActivity()
            message = runtime.activityMessage
            reloadTick++
            delay(runtime.activitySyncIntervalMs)
        }
    }

    LaunchedEffect(mode, selectedDay, reloadTick, runtime.syncRevision) {
        if (mode != ActivityMode.Day) return@LaunchedEffect
        daySummary = runtime.activityDay(noonOf(selectedDay))
        daySegments = runtime.activitySegments(noonOf(selectedDay))
    }

    LaunchedEffect(mode, first, last, reloadTick, runtime.syncRevision) {
        if (mode != ActivityMode.Range && mode != ActivityMode.Week) return@LaunchedEffect
        rangeSummary = null
        rangeSummary = runtime.activityRange(noonOf(first), noonOf(last))
    }

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        // A-08：不要在这里再套 widthIn(1120) + 4dp 内边距。活动页不是 flush 页，
        // 外壳已经给了「1120 上限居中 + 左右各 20dp」；页面再叠一层只会让实际正文比别的页窄，
        // 也把「贴边」的视觉线对不齐。正文宽度只由外壳定义。
        ActivityHeader(
            runtime = runtime,
            onBack = onBack,
            mode = mode,
            onMode = { mode = it },
            selectedDay = selectedDay,
            today = today,
            onDay = { selectedDay = it },
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            onPickStart = { showStartPicker = true },
            onPickEnd = { showEndPicker = true },
            onQuickRange = { days ->
                rangeEnd = today
                rangeStart = rangeEnd.minusDays(days)
                rangeMessage = null
            },
            message = listOfNotNull(message, rangeMessage.takeIf { mode == ActivityMode.Range }, runtime.focusMessage, if (focusReadError) "专注记录读取失败" else null)
                .joinToString("\n").ifBlank { null },
            onSync = {
                scope.launch {
                    runtime.syncActivity()
                    message = runtime.activityMessage
                    reloadTick++
                }
            },
        )

        Spacer(Modifier.height(16.dp))

        when (mode) {
            ActivityMode.Day -> {
                if (selectedDay > today) {
                    Text("这一天还没到。")
                } else if (focusLoading) {
                    Text("正在读取专注记录…")
                } else {
                    val day = focusDays.first()
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item {
                            ActivitySummary(day.totalMs, "当日专注 · ${(day.slices.map { it.session.id } + listOfNotNull(active?.id)).distinct().size} 段",
                                daySummary?.takeIf { !it.isEmpty }?.activeMs)
                            if (focusSessions.any { it.status == "recovered" }) Text("已恢复中断的专注记录", style = LocalTrellisTokens.current.type.meta)
                        }
                        item {
                            val focus: @Composable () -> Unit = {
                                androidx.compose.runtime.key(selectedDay) {
                                    DayFocusCard(day, zone, planTint, active,
                                        when {
                                            runtime.timerRunning -> "进行中"
                                            runtime.timerFinished -> "计时结束"
                                            else -> "已暂停"
                                        },
                                        onStart = if (selectedDay == today) ({ showFocusTargets = true }) else null,
                                        onAddRecord = { addFocusRecord = true },
                                        onEditRecord = { editFocusRecord = it },
                                        mobile = onBack != null,
                                    )
                                }
                            }
                            val summary = daySummary
                            if (summary == null || daySegments.isEmpty()) {
                                focus()
                            } else BoxWithConstraints(Modifier.fillMaxWidth()) {
                                if (maxWidth >= 900.dp) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        Box(Modifier.weight(1.05f)) { focus() }
                                        Box(Modifier.weight(1f)) { TimelineCard(summary, daySegments) { detail = it } }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        focus()
                                        TimelineCard(summary, daySegments) { detail = it }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ActivityMode.Week, ActivityMode.Range -> {
                val week = mode == ActivityMode.Week
                val screen = rangeSummary?.takeIf { !it.isEmpty }
                val openDay: (LocalDate) -> Unit = { selectedDay = it; mode = ActivityMode.Day }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item {
                        ActivitySummary(focusDays.sumOf { it.totalMs }, if (week) "本周专注" else "累计专注",
                            screen?.activeMs, if (week) null else focusDays.count { it.totalMs > 0 })
                    }
                    item {
                        if (week) WeekFocusCard(focusDays, today, zone, planTint, openDay)
                        else RangeFocusCard(focusDays, openDay)
                    }
                    if (screen != null) item {
                        RangeScreenCards(screen, hideUntracked) { hideUntracked = it }
                    }
                }
            }

            ActivityMode.Rules -> ActivityRulesView(
                runtime = runtime,
                onChanged = { reloadTick++ },
            )

            ActivityMode.Task -> ActivityTaskView(
                runtime = runtime,
                dayMs = noonOf(selectedDay),
                onChanged = { reloadTick++ },
            )
        }
    }

    if (addFocusRecord || editFocusRecord != null) {
        FocusRecordEditor(runtime, selectedDay, editFocusRecord) {
            addFocusRecord = false
            editFocusRecord = null
        }
    }
    if (showFocusTargets) FocusTargetPicker(runtime) { showFocusTargets = false }

    if (showStartPicker) {
        ActivityDatePicker(
            initial = rangeStart,
            onDismiss = { showStartPicker = false },
            onPick = { picked ->
                rangeStart = picked
                rangeMessage = if (rangeEnd > rangeStart.plusDays(365)) "已将范围缩至 366 天。" else null
                rangeEnd = rangeEnd.coerceIn(rangeStart, rangeStart.plusDays(365))
                showStartPicker = false
            },
        )
    }

    if (showEndPicker) {
        ActivityDatePicker(
            initial = rangeEnd,
            onDismiss = { showEndPicker = false },
            onPick = { picked ->
                rangeEnd = picked
                rangeMessage = if (rangeStart < rangeEnd.minusDays(365)) "已将范围缩至 366 天。" else null
                rangeStart = rangeStart.coerceIn(rangeEnd.minusDays(365), rangeEnd)
                showEndPicker = false
            },
        )
    }

    detail?.let { segment ->
        SegmentDetailDialog(
            runtime = runtime,
            segment = segment,
            onDismiss = { detail = null },
            onClassify = {
                classify = segment
                detail = null
            },
            onAssignTask = {
                assignSegment = segment
                detail = null
            },
        )
    }

    assignSegment?.let { segment ->
        AssignTaskDialog(
            runtime = runtime,
            fromMs = segment.fromMs,
            toMs = segment.toMs,
            label = (segment.app ?: UnknownApp) + " · " + formatClock(segment.fromMs) + "-" + formatClock(segment.toMs),
            onDismiss = { assignSegment = null },
            onSaved = {
                assignSegment = null
                reloadTick++
            },
        )
    }

    classify?.let { segment ->
        QuickClassifyDialog(
            runtime = runtime,
            segment = segment,
            onDismiss = { classify = null },
            onSaved = {
                classify = null
                reloadTick++
            },
        )
    }
}

internal enum class ActivityMode { Day, Week, Range, Rules, Task }

/**
 * 页头：页面标题 + 视图切换 + 日期导航。
 *
 * A-21：一级页要有自己的标题。导航高亮只回答「在哪一页」，不等于页面标题；
 * 标题下副标题给出「现在看的是哪段时间 + 上次同步」，把原来散在日期行里的同步时间收上来，
 * 同一句话只播报一次（日/范围两种视图的日期行不再各挂一份 syncLabel）。
 */
@Composable
internal fun ActivityHeader(
    runtime: AppRuntime,
    onBack: (() -> Unit)?,
    mode: ActivityMode,
    onMode: (ActivityMode) -> Unit,
    selectedDay: LocalDate,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onQuickRange: (Long) -> Unit,
    message: String?,
    onSync: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onBack != null) ChromeButton("←", onBack, filled = false, accessibilityLabel = "返回", minHeight = 48.dp)
            ChromePageHeader(
                modifier = Modifier.weight(1f),
                title = "活动",
                // F-35：日/任务视图的日期已经在下面日期行里，副标题不再重复一遍「今天…」，
                // 否则紧挨着的「今天」会出现两次；范围/规则视图照旧给区间或视图名。
                subtitle = listOfNotNull(
                    if (onBack != null && mode == ActivityMode.Range) null
                    else activitySubtitle(mode, selectedDay, rangeStart, rangeEnd).ifBlank { null },
                    syncLabel(runtime),
                ).joinToString(" · "),
                // 「同步」不是视图，是页级动作：放页头右侧，不和四个视图并列（否则等于没有主次）。
                actions = {
                    ChromeTextLink("同步", onClick = onSync)
                    if (mode == ActivityMode.Rules && !runtime.planTreeEnabled) {
                        ChromeTextLink("任务时间", onClick = { onMode(ActivityMode.Task) })
                    }
                    ChromeTextLink("分类规则", onClick = { onMode(if (mode == ActivityMode.Rules) ActivityMode.Day else ActivityMode.Rules) })
                },
            )
        }

        val modes = listOf(ActivityMode.Day, ActivityMode.Week, ActivityMode.Range)
        val onPhone = onBack != null
        Spacer(Modifier.height(if (onPhone && mode == ActivityMode.Range) 6.dp else 12.dp))

        if (onPhone) {
            // 手机：日 / 周 / 范围共用同一处 TracklessSegmented 调用。切换周期只换
            // 它旁边的日期控件，胶囊仍在组合的同一位置（过渡不重建）。
            if (mode in modes) {
                PhoneActivityPeriodRow(
                    mode = mode,
                    onMode = onMode,
                    selectedDay = selectedDay,
                    today = today,
                    onDay = onDay,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    onPickStart = onPickStart,
                    onPickEnd = onPickEnd,
                    onQuickRange = onQuickRange,
                )
            } else {
                ChromeTextLink("返回活动", onClick = { onMode(ActivityMode.Day) })
                if (mode == ActivityMode.Task) {
                    Spacer(Modifier.height(12.dp))
                    PhoneActivityDayNav(selectedDay, today, onDay)
                }
            }
        } else {
            if (mode in modes) {
                ChromeSegmented(
                    segments = listOf("日", "周", "范围"),
                    selectedIndex = modes.indexOf(mode),
                    onSelect = { onMode(modes[it]) },
                    modifier = Modifier,
                    minTargetHeight = MinHitTarget,
                )
            } else {
                ChromeTextLink("返回活动", onClick = { onMode(ActivityMode.Day) })
            }
            Spacer(Modifier.height(12.dp))

            if (mode == ActivityMode.Day || mode == ActivityMode.Task) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActivityDateArrow(previous = true, description = "前一天") { onDay(selectedDay.minusDays(1)) }
                    Text(
                        dayLabel(selectedDay, today),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    ActivityDateArrow(previous = false, description = "后一天") { onDay(selectedDay.plusDays(1)) }
                    // F-35：日期标签本身就以「今天」开头，按钮改成「回到今天」，不再两个「今天」并排。
                    ChromeTextLink(
                        label = "回到今天",
                        onClick = { onDay(today) },
                        enabled = selectedDay != today,
                    )
                }
            } else if (mode == ActivityMode.Week) {
                val monday = selectedDay.minusDays((selectedDay.dayOfWeek.value - 1).toLong())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActivityDateArrow(previous = true, description = "上一周") { onDay(selectedDay.minusWeeks(1)) }
                    Text(dayShortLabel(monday) + " – " + dayShortLabel(monday.plusDays(6)), style = tokens.type.title)
                    ActivityDateArrow(previous = false, description = "下一周") { onDay(selectedDay.plusWeeks(1)) }
                    ChromeTextLink("回到本周", onClick = { onDay(today) }, enabled = today !in monday..monday.plusDays(6))
                }
            } else if (mode == ActivityMode.Range) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChromeButton(label = dayShortLabel(rangeStart), onClick = onPickStart, filled = false)
                    Text("到", style = tokens.type.caption)
                    ChromeButton(label = dayShortLabel(rangeEnd), onClick = onPickEnd, filled = false)
                    Spacer(Modifier.width(4.dp))
                    ChromeButton(label = "7 天", onClick = { onQuickRange(6) }, filled = false)
                    ChromeButton(label = "30 天", onClick = { onQuickRange(29) }, filled = false)
                    ChromeButton(label = "90 天", onClick = { onQuickRange(89) }, filled = false)
                }
            }
        }

        if (message != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                message!!,
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * 手机活动页的周期切换行：日 / 周 / 范围共用同一处 [TracklessSegmented] 调用，
 * 所以切周期时胶囊的过渡状态不会被重建。旁边的日期控件随周期换：
 * 日 → 前后一天，周 → 前后一周，范围 → 日期范围入口。
 * [FlowRow] 在窄屏或大字号时把日期控件折到下一行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneActivityPeriodRow(
    mode: ActivityMode,
    onMode: (ActivityMode) -> Unit,
    selectedDay: LocalDate,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onQuickRange: (Long) -> Unit,
) {
    val modes = listOf(ActivityMode.Day, ActivityMode.Week, ActivityMode.Range)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TracklessSegmented(
            items = listOf("日", "周", "范围"),
            selected = modes.indexOf(mode),
            onSelect = { onMode(modes[it]) },
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        when (mode) {
            ActivityMode.Day -> PhoneActivityDayNav(
                selectedDay, today, onDay, Modifier.align(Alignment.CenterVertically),
            )
            ActivityMode.Week -> PhoneActivityWeekNav(
                selectedDay, today, onDay, Modifier.align(Alignment.CenterVertically),
            )
            ActivityMode.Range -> PhoneRangeEntry(
                today, rangeStart, rangeEnd, onPickStart, onPickEnd, onQuickRange,
                Modifier.align(Alignment.CenterVertically),
            )
            else -> Unit
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneActivityDayNav(
    selectedDay: LocalDate,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 用 FlowRow 而不是 Row：360dp、大字号下日期标签与链接放不进一行时，
    // 整枚链接换到下一行，不会把「回到今天」挤成竖排单字。
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActivityDateArrow(previous = true, description = "前一天", minHeight = 48.dp) { onDay(selectedDay.minusDays(1)) }
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(
                dayLabel(selectedDay, today),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        ActivityDateArrow(previous = false, description = "后一天", minHeight = 48.dp) { onDay(selectedDay.plusDays(1)) }
        // F-35：日期标签本身就以「今天」开头，按钮改成「回到今天」，不再两个「今天」并排。
        ChromeTextLink(
            label = "回到今天",
            onClick = { onDay(today) },
            enabled = selectedDay != today,
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneActivityWeekNav(
    selectedDay: LocalDate,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    val monday = selectedDay.minusDays((selectedDay.dayOfWeek.value - 1).toLong())
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActivityDateArrow(previous = true, description = "上一周", minHeight = 48.dp) { onDay(selectedDay.minusWeeks(1)) }
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(dayShortLabel(monday) + " – " + dayShortLabel(monday.plusDays(6)), style = tokens.type.title)
        }
        ActivityDateArrow(previous = false, description = "下一周", minHeight = 48.dp) { onDay(selectedDay.plusWeeks(1)) }
        ChromeTextLink(
            "回到本周",
            onClick = { onDay(today) },
            enabled = today !in monday..monday.plusDays(6),
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

/**
 * 手机范围视图的日期入口：和周期胶囊同一行，点开底部面板选快捷范围与起止日期。
 * 快捷范围和起止日期都放在面板里，不再在页头摊开一行按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneRangeEntry(
    today: LocalDate,
    start: LocalDate,
    end: LocalDate,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onQuickRange: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    var expanded by remember { mutableStateOf(false) }
    val days = end.toEpochDay() - start.toEpochDay() + 1
    val period = if (end == today) "近 $days 天" else "共 $days 天"
    Column(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(tokens.radius.card))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "选择日期范围") {
                expanded = true
            }.padding(horizontal = tokens.space.xs),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("$period  ▾", style = tokens.type.control, color = tokens.colors.accent)
        Text(dayShortLabel(start) + " – " + dayShortLabel(end), style = tokens.type.meta, color = tokens.colors.ink2)
    }
    if (expanded) {
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(topStart = tokens.radius.overlay, topEnd = tokens.radius.overlay),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("选择日期范围", style = tokens.type.title)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (count in listOf(7L, 30L, 90L)) {
                        val active = end == today && days == count
                        ChromeButton("$count 天", {
                            expanded = false
                            onQuickRange(count - 1)
                        }, filled = active, modifier = Modifier.weight(1f).semantics { selected = active },
                            minHeight = 48.dp)
                    }
                }
                for ((label, date, pick) in listOf(Triple("开始日期", start, onPickStart), Triple("结束日期", end, onPickEnd))) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        expanded = false
                        pick()
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = tokens.type.body)
                        Text("$date  ›", style = tokens.type.body, color = tokens.colors.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityDateArrow(previous: Boolean, description: String, minHeight: Dp = ControlHeight, onClick: () -> Unit) {
    ChromeButton(
        label = if (previous) "←" else "→",
        onClick = onClick,
        filled = false,
        accessibilityLabel = description,
        minHeight = minHeight,
    )
}

/**
 * 页头副标题里的「现在看哪段」：范围视图给区间，规则视图没有日期。
 *
 * F-35：日/任务视图返回空串——日期行就在页头下面一行（「今天 11月24日 周一 ‹ › 回到今天」），
 * 副标题再写一遍「今天…」就会在同一屏出现两个「今天」。
 */
@Suppress("UNUSED_PARAMETER") // selectedDay 留给日/任务视图的空串语义，接口保持对称
internal fun activitySubtitle(
    mode: ActivityMode,
    selectedDay: LocalDate,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
): String = when (mode) {
    ActivityMode.Day, ActivityMode.Week, ActivityMode.Task -> ""
    ActivityMode.Range -> dayShortLabel(rangeStart) + " – " + dayShortLabel(rangeEnd)
    ActivityMode.Rules -> "分类规则"
}

@Composable
internal fun ActivitySummary(focusMs: Long, focusLabel: String, screenMs: Long?, recordedDays: Int? = null) {
    val tokens = LocalTrellisTokens.current
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
            Column {
                Text(focusDuration(focusMs), style = tokens.type.stat, color = tokens.colors.accent)
                Text(focusLabel, style = tokens.type.meta, color = tokens.colors.ink2)
            }
            if (recordedDays != null) ActivityStat("有专注记录", "$recordedDays 天")
            if (screenMs != null) ActivityStat("屏幕活跃", formatDuration(screenMs))
        }
        Spacer(Modifier.height(12.dp))
        TrellisDivider()
    }
}

@Composable
private fun RangeScreenCards(summary: RangeSummary, hideUntracked: Boolean, onHideUntrackedChange: (Boolean) -> Unit) {
    val pie: @Composable () -> Unit = {
        CategoryPieCard("屏幕分类占比", summary.categories, hideUntracked, onHideUntrackedChange)
    }
    val ranking: @Composable () -> Unit = {
        ActivityCard {
            Text("应用使用排行", style = LocalTrellisTokens.current.type.title)
            summary.topApps.take(10).forEach { RangeAppRow(it, summary.activeMs.coerceAtLeast(1)) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 900.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f)) { pie() }
                Box(Modifier.weight(1.4f)) { ranking() }
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            pie()
            ranking()
        }
    }
}

/** 日视图时间轴：按首尾活动裁切概览，分钟明细只列有活动的小时。 */
@Composable
private fun TimelineCard(summary: DaySummary, segments: List<Segment>, onOpenDetail: (Segment) -> Unit) {
    val tokens = LocalTrellisTokens.current
    ActivityCard {
        Text("屏幕时间轴", style = tokens.type.title)
        Spacer(Modifier.height(14.dp))
        val track = MaterialTheme.colorScheme.surfaceVariant
        val first = segments.minOf { it.fromMs }
        val last = segments.maxOf { it.toMs }
        val axisStart = summary.dayStartMs + (first - summary.dayStartMs) / HourMs * HourMs
        val axisEnd = (summary.dayStartMs + (last - summary.dayStartMs + HourMs - 1) / HourMs * HourMs)
            .coerceAtMost(summary.dayEndMs)
        val span = (axisEnd - axisStart).coerceAtLeast(1)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(track),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(segments, axisStart, span) {
                        detectTapGestures { offset ->
                            if (size.width <= 0) return@detectTapGestures
                            val ms = axisStart + (offset.x / size.width * span).toLong()
                            // 碎片在 24 小时比例下常常只有 1px 宽，允许点偏 8px 找最近的一段。
                            val toleranceMs = (span * 8f / size.width).toLong()
                            val nearest = segments.minByOrNull { segment -> distanceTo(segment, ms) }
                            if (nearest != null && distanceTo(nearest, ms) <= toleranceMs) onOpenDetail(nearest)
                        }
                    },
            ) {
                segments.forEach { segment ->
                    val x = ((segment.fromMs - axisStart).toFloat() / span) * size.width
                    val w = ((segment.toMs - segment.fromMs).toFloat() / span) * size.width
                    drawRect(
                        color = timelineColor(segment),
                        topLeft = Offset(x, 0f),
                        size = Size(w.coerceAtLeast(1f), size.height),
                    )
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth().height(24.dp)) {
            val step = listOf(1, 2, 3, 4, 6, 8, 12, 24).firstOrNull {
                maxWidth.value * (it * HourMs).toFloat() / span >= 54f
            } ?: 24
            fun label(ms: Long): String = if (ms == summary.dayEndMs) "24:00" else formatClock(ms)
            Text(label(axisStart), Modifier.align(Alignment.BottomStart), style = tokens.type.caption)
            Text(label(axisEnd), Modifier.align(Alignment.BottomEnd), style = tokens.type.caption)
            var tick = axisStart + step * HourMs
            while (tick < axisEnd && maxWidth.value * (axisEnd - tick).toFloat() / span >= 54f) {
                val x = maxWidth * ((tick - axisStart).toFloat() / span)
                Column(Modifier.offset(x = x - 22.dp).width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(1.dp).height(4.dp).background(tokens.colors.ruleStrong))
                    Text(label(tick), style = tokens.type.caption)
                }
                tick += step * HourMs
            }
        }

        Spacer(Modifier.height(14.dp))
        val hours = remember(segments, summary.dayStartMs, summary.dayEndMs) {
            activeHourRange(summary.dayStartMs, summary.dayEndMs, segments)
        }
        if (hours != null) {
            Text("分钟明细", style = tokens.type.meta, color = tokens.colors.ink2)
            Spacer(Modifier.height(6.dp))
            HourMinuteGrid(summary.dayStartMs, hours, segments, onOpenDetail)
            Spacer(Modifier.height(10.dp))
            TimelineLegend(segments)
        }
    }
}

/** 分钟网格左侧小时标签的宽度，刻度行与格子行都按它对齐。 */
private val HourLabelWidth = 46.dp

private const val MinuteMs = 60_000L
private const val HourMs = 3_600_000L

/** 一分钟格：代表片段是这一分钟里重叠时间最长的那个。 */
private data class MinuteCell(val segment: Segment)

private class MinuteRow(val hour: Int, val cells: List<MinuteCell?>)

/** F-35：时间轴说明只在真有分钟网格时出现；空数据下不提「每小时一行」。 */
internal fun timelineCaption(hasSegments: Boolean): String? =
    if (!hasSegments) {
        null
    } else {
        "上面一条是全天概览；下面每小时一行、每格一分钟，颜色是这一分钟里占时最多的分类。点格子看这一段在干什么。"
    }

/** 只列出有活动的小时，避免 24 行里大半是空白。 */
private fun activeHourRange(dayStartMs: Long, dayEndMs: Long, segments: List<Segment>): IntRange? {
    if (segments.isEmpty()) return null
    val first = ((segments.minOf { it.fromMs } - dayStartMs).coerceAtLeast(0L) / HourMs).toInt()
    val last = ((segments.maxOf { it.toMs }.coerceAtMost(dayEndMs) - dayStartMs - 1).coerceAtLeast(0L) / HourMs).toInt()
    return first..last
}

private fun minuteRows(dayStartMs: Long, hours: IntRange, segments: List<Segment>): List<MinuteRow> {
    val sorted = segments.sortedBy { it.fromMs }
    var cursor = 0
    return hours.mapNotNull { hour ->
        val cells = List(60) { minute ->
            val start = dayStartMs + hour * HourMs + minute * MinuteMs
            val end = start + MinuteMs
            while (cursor < sorted.size && sorted[cursor].toMs <= start) cursor++
            var best: Segment? = null
            var bestOverlap = 0L
            for (index in cursor until sorted.size) {
                val segment = sorted[index]
                if (segment.fromMs >= end) break
                val overlap = minOf(segment.toMs, end) - maxOf(segment.fromMs, start)
                if (overlap > bestOverlap) {
                    bestOverlap = overlap
                    best = segment
                }
            }
            best?.let { MinuteCell(it) }
        }
        if (cells.all { it == null }) null else MinuteRow(hour, cells)
    }
}

@Composable
private fun HourMinuteGrid(
    dayStartMs: Long,
    hours: IntRange,
    segments: List<Segment>,
    onOpenDetail: (Segment) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val rows = remember(dayStartMs, hours, segments) { minuteRows(dayStartMs, hours, segments) }
    val emptyCell = tokens.colors.ruleStrong.copy(alpha = 0.22f)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Spacer(Modifier.width(HourLabelWidth))
            repeat(4) { quarter ->
                Text(":" + (quarter * 15).toString().padStart(2, '0'), Modifier.weight(1f),
                    style = tokens.type.caption, color = tokens.colors.ink2)
            }
        }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(dayStartMs + row.hour * HourMs), Modifier.width(HourLabelWidth),
                    style = tokens.type.caption, color = tokens.colors.ink2)
                row.cells.chunked(15).forEach { quarter ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        quarter.forEach { cell ->
                            val base = Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(1.dp))
                                .background(cell?.let { timelineColor(it.segment) } ?: emptyCell)
                            Box(if (cell == null) base else base.clickable { onOpenDetail(cell.segment) })
                        }
                    }
                }
            }
        }
    }
}

private fun timelineColor(segment: Segment): Color = when (segment.color.uppercase()) {
    "#34D399" -> Color(0xFF567B9F)
    "#60A5FA" -> Color(0xFF5D8574)
    "#FB923C" -> Color(0xFFA87846)
    else -> lerp(tintOf(segment.color), Color(0xFF505762), 0.38f)
}

/** 时间轴图例：按分类汇总时长取前 8 个，色点和格子里的颜色一致（叶子分类）。 */
@Composable
private fun TimelineLegend(segments: List<Segment>) {
    val tokens = LocalTrellisTokens.current
    val items = remember(segments) { timelineLegend(segments) }
    if (items.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(item.color),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    item.label + " " + formatDuration(item.durationMs),
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private data class TimelineLegendItem(val label: String, val color: Color, val durationMs: Long)

private fun timelineLegend(segments: List<Segment>): List<TimelineLegendItem> =
    segments.groupBy { it.categoryId }
        .map { (_, group) ->
            val first = group.first()
            TimelineLegendItem(
                label = first.category.lastOrNull() ?: "未分类",
                color = timelineColor(first),
                durationMs = group.sumOf { it.durationMs },
            )
        }
        .sortedByDescending { it.durationMs }
        .take(8)

/**
 * 分类占比饼图：只切一级分类（[CategorySlice.totalMs] 已含子类，不会重复计数）。
 *
 * 「不显示未追踪」勾上后把「未分类」从图里去掉——它常是采集噪声或还没补规则的时间，
 * 想看「真正被归好类的时间花在哪」时用。图中空环用分类色，图例同时给时长和百分比。
 */
@Composable
private fun CategoryPieCard(
    title: String,
    slices: List<CategorySlice>,
    hideUntracked: Boolean,
    onHideUntrackedChange: (Boolean) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val data = remember(slices, hideUntracked) { pieSlices(slices, hideUntracked) }
    // 选中项放在卡片内：切换日期/勾选后数据变了，选中项如果不在图里就自动清空。
    var selectedId by remember(data) { mutableStateOf<String?>(null) }
    val selected = data.firstOrNull { it.categoryId == selectedId }
    val selectedChildren = remember(selected, slices) {
        selected?.let { childSlices(slices, it) } ?: emptyList()
    }

    ActivityCard {
        // F-36：开关贴着卡片标题放（不再 fillMaxWidth + weight 把它推到 800dp 外的右边缘）；
        // 它只影响这张图，所以和「分类占比」标题是一组，而不是孤零零挂在行尾。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(14.dp))
            Checkbox(checked = hideUntracked, onCheckedChange = onHideUntrackedChange)
            Spacer(Modifier.width(2.dp))
            Text(
                "不显示未追踪",
                style = tokens.type.control,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { onHideUntrackedChange(!hideUntracked) },
            )
        }
        Spacer(Modifier.height(10.dp))

        if (data.isEmpty()) {
            Text(
                if (hideUntracked) "隐藏未追踪后没有可显示的分类。" else "还没有可分类的活动。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val totalMs = data.sumOf { it.totalMs }.coerceAtLeast(1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActivityPie(
                    data = data,
                    totalMs = totalMs,
                    selectedId = selectedId,
                    onSelect = { id -> selectedId = if (selectedId == id) null else id },
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.forEach { slice ->
                        PieLegendRow(
                            slice = slice,
                            totalMs = totalMs,
                            selected = slice.categoryId == selectedId,
                            onClick = { selectedId = if (selectedId == slice.categoryId) null else slice.categoryId },
                        )
                    }
                }
            }
            if (selected != null) {
                Spacer(Modifier.height(12.dp))
                PieSelectionDetail(slice = selected, children = selectedChildren, shownTotalMs = totalMs)
            }
        }
    }
}

/**
 * 环形饼图本体：外环按分类色切分，环上直接标分类名（扇区太窄放不下就省略），
 * 点击扇区聚焦；中心显示合计时长，聚焦后改成选中分类的名字和时长。
 */
@Composable
private fun ActivityPie(
    data: List<CategorySlice>,
    totalMs: Long,
    selectedId: String?,
    onSelect: (String?) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)
    val tokens = LocalTrellisTokens.current
    val focus = data.firstOrNull { it.categoryId == selectedId }
    Box(modifier = Modifier.size(184.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(4.dp)
                .pointerInput(data, totalMs) {
                    detectTapGestures { offset ->
                        val radius = minOf(size.width, size.height) / 2f
                        val dx = offset.x - size.width / 2f
                        val dy = offset.y - size.height / 2f
                        val distance = sqrt(dx * dx + dy * dy)
                        if (distance > radius) return@detectTapGestures
                        val stroke = minOf(size.width, size.height) * 0.20f
                        // 点中心空白 = 取消聚焦。
                        if (distance < radius - stroke) {
                            onSelect(null)
                            return@detectTapGestures
                        }
                        val angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f) + 360f) % 360f
                        var cursor = 0f
                        data.forEach { slice ->
                            val sweep = slice.totalMs.toFloat() / totalMs * 360f
                            if (angle >= cursor && angle < cursor + sweep) {
                                onSelect(slice.categoryId)
                                return@detectTapGestures
                            }
                            cursor += sweep
                        }
                    }
                },
        ) {
            val stroke = size.minDimension * 0.20f
            val ringRadius = size.minDimension / 2f - stroke / 2f
            var start = -90f
            data.forEach { slice ->
                val sweep = slice.totalMs.toFloat() / totalMs * 360f
                val dimmed = selectedId != null && selectedId != slice.categoryId
                drawArc(
                    color = if (dimmed) tintOf(slice.color).copy(alpha = 0.28f) else tintOf(slice.color),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke),
                )

                // 标签贴着环的中线放；只画「未被压暗」的扇区，而且弧长要放得下文字。
                val showLabel = !dimmed && sweep >= 12f
                if (showLabel) {
                    val chord = 2f * ringRadius * sin(Math.toRadians(sweep.toDouble() / 2.0)).toFloat()
                    val label = slice.name.lastOrNull() ?: "未分类"
                    val style = TextStyle(
                        color = labelColorOn(tintOf(slice.color)),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val layout = textMeasurer.measure(AnnotatedString(label), style = style)
                    if (layout.size.width <= chord * 0.92f) {
                        val midRad = Math.toRadians((start + sweep / 2f).toDouble())
                        val cx = size.width / 2f + cos(midRad).toFloat() * ringRadius
                        val cy = size.height / 2f + sin(midRad).toFloat() * ringRadius
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(cx - layout.size.width / 2f, cy - layout.size.height / 2f),
                        )
                    }
                }
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (focus != null) (focus.name.lastOrNull() ?: "未分类") else formatDuration(totalMs),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (focus != null) {
                    formatDuration(focus.totalMs) + " · " + percentLabel(focus.totalMs, totalMs)
                } else {
                    "已显示"
                },
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PieLegendRow(
    slice: CategorySlice,
    totalMs: Long,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(tintOf(slice.color)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            slice.name.lastOrNull() ?: "未分类",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            formatDuration(slice.totalMs),
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            percentLabel(slice.totalMs, totalMs),
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 饼图聚焦后的详情：全路径、合计/占比、直接时长、直接子分类。 */
@Composable
private fun PieSelectionDetail(slice: CategorySlice, children: List<CategorySlice>, shownTotalMs: Long) {
    val tokens = LocalTrellisTokens.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(tintOf(slice.color)),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(slice.path, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "合计 " + formatDuration(slice.totalMs) +
                    " · 占已显示 " + percentLabel(slice.totalMs, shownTotalMs) +
                    (if (slice.directMs != slice.totalMs) " · 直接 " + formatDuration(slice.directMs) else ""),
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (children.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(
            "子分类：" + children.take(5).joinToString(" · ") { child ->
                (child.name.lastOrNull() ?: "未分类") + " " + formatDuration(child.totalMs)
            } + if (children.size > 5) " 等 " + children.size + " 项" else "",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "再点一次切片或图例取消聚焦。",
        style = tokens.type.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 分类树一行：缩进 + 颜色点 + 名称，右侧 direct/total；点击筛选应用排行。 */
@Composable
private fun RangeAppRow(slice: AppSlice, totalMs: Long) {
    val tokens = LocalTrellisTokens.current
    val color = slice.categoryColor?.let(::tintOf) ?: tokens.colors.accent
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(
                slice.app,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatDuration(slice.durationMs) + " · " + percentLabel(slice.durationMs, totalMs),
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((slice.durationMs.toFloat() / totalMs).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(color),
            )
        }
    }
}

/** 片段详情浮层：窗口标题、网址、分类、时间段，以及「为什么归到这里」；可顺手建规则归类。 */
@Composable
private fun SegmentDetailDialog(
    runtime: AppRuntime,
    segment: Segment,
    onDismiss: () -> Unit,
    onClassify: () -> Unit,
    onAssignTask: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val explanation by produceState<ClassificationExplanation?>(initialValue = null, segment) {
        value = runtime.activityExplain(segment.app, segment.title, segment.url)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!runtime.planTreeEnabled) ChromeTextLink("归到任务…", onClick = onAssignTask)
                ChromeTextLink("归到分类…", onClick = onClassify)
                ChromeTextLink("关闭", onClick = onDismiss)
            }
        },
        title = { Text("片段详情") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(segment.app ?: UnknownApp, style = MaterialTheme.typography.titleSmall)
                if (!segment.title.isNullOrBlank()) {
                    Text("标题：" + segment.title, style = MaterialTheme.typography.bodySmall)
                }
                if (!segment.url.isNullOrBlank()) {
                    Text("网址：" + segment.url, style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(tintOf(segment.color)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("分类：" + segment.category.joinToString(" / "), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "时间：" + formatClock(segment.fromMs) + " – " + formatClock(segment.toMs) +
                        "（" + formatDuration(segment.durationMs) + "）",
                    style = MaterialTheme.typography.bodySmall,
                )
                explanation?.let { info ->
                    val hit = info.chosen
                    if (hit.pattern != null) {
                        Text(
                            "命中规则：" + hit.pattern + "（" + hit.pathText + "）",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "没有规则命中，归到未分类。点「归到分类…」可以就地建一条规则。",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityDatePicker(
    initial: LocalDate,
    onDismiss: () -> Unit,
    showModeToggle: Boolean = true,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    ) {
        DatePicker(state = state, showModeToggle = showModeToggle)
    }
}

@Composable
private fun ActivityStat(label: String, value: String) {
    val tokens = LocalTrellisTokens.current
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = tokens.type.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 页内卡片壳：跟首页/计划页同一套卡片样式（圆角/填充/描边/硬阴影都听 [LocalCardStyle]）。
 *
 * A-18：以前永远画描边、硬阴影只在布局里缩进 4dp 却不画——「扁平无边框」和「贴纸」
 * 两种样式在活动卡上都不生效。现在按 `style.border` / `style.hardShadow` 走，
 * 和宿主卡片（SlotArea.SlotCard）同一套画法。
 */
@Composable
private fun ActivityCard(content: @Composable () -> Unit) {
    TrellisCardGroup(outlined = true) {
        Column(Modifier.padding(20.dp)) { content() }
    }
}

// ------------------------------------------------------------------ 数据/格式化小工具

private const val ActivityCategoryUncategorized = "uncategorized"
private const val UnknownApp = "（未知）"

private fun distanceTo(segment: Segment, ms: Long): Long = when {
    ms < segment.fromMs -> segment.fromMs - ms
    ms > segment.toMs -> ms - segment.toMs
    else -> 0L
}

/** 分类树顺序：大类按 total 倒序，每个大类后面紧跟它自己的小类（同样按 total 倒序）。 */
/** 饼图切片：只取一级分类；超过 8 个时把尾部并成「其他」，免得图例比饼还长。 */
private fun pieSlices(slices: List<CategorySlice>, hideUntracked: Boolean): List<CategorySlice> {
    val top = slices
        .filter { slice ->
            slice.depth == 1 &&
                slice.totalMs > 0 &&
                (!hideUntracked || slice.categoryId != ActivityCategoryUncategorized)
        }
        .sortedByDescending { it.totalMs }
    if (top.size <= 8) return top
    val rest = top.drop(7)
    return top.take(7) + CategorySlice(
        categoryId = "activity-other",
        name = listOf("其他"),
        color = "#9CA3AF",
        depth = 1,
        directMs = rest.sumOf { it.directMs },
        totalMs = rest.sumOf { it.totalMs },
    )
}

/** 百分比文案：≥10% 取整，小切片留一位小数（否则 0% 看不出有没有）。 */
private fun percentLabel(partMs: Long, totalMs: Long): String {
    if (totalMs <= 0L || partMs <= 0L) return "0%"
    val pct = partMs * 100.0 / totalMs
    return if (pct >= 10) {
        pct.roundToInt().toString() + "%"
    } else {
        ((pct * 10).roundToInt() / 10.0).toString() + "%"
    }
}

/** 饼图聚焦时列出的直接子分类（路径正好比父级多一层）。 */
private fun childSlices(slices: List<CategorySlice>, parent: CategorySlice): List<CategorySlice> =
    slices
        .filter { slice ->
            slice.categoryId != parent.categoryId &&
                slice.depth == parent.depth + 1 &&
                slice.name.size == parent.name.size + 1 &&
                slice.name.subList(0, parent.name.size) == parent.name
        }
        .sortedByDescending { it.totalMs }

/** 环上标签要贴在色块上，按亮度选深灰或白，别用主题色。 */
private fun labelColorOn(color: Color): Color {
    val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return if (luminance > 0.55f) Color(0xFF1F2937) else Color.White
}

/** 分类颜色是数据里的 `#RRGGBB`，不接主题语义色；非法值退回未分类灰。 */
private fun tintOf(hex: String): Color {
    val clean = hex.removePrefix("#")
    return runCatching {
        require(clean.length == 6)
        Color(("FF" + clean).toLong(16).toInt())
    }.getOrElse { Color(0xFF9CA3AF) }
}

/** 当天中午：日期换毫秒时统一用这个，避免时区/夏令时把「哪一天」算错。 */
private fun noonOf(date: LocalDate): Long =
    date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun formatClock(ms: Long): String =
    java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

private fun formatDuration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes <= 0 -> "0 分钟"
        minutes < 60 -> minutes.toString() + " 分钟"
        minutes % 60 == 0L -> (minutes / 60).toString() + " 小时"
        // C-21：时长单位统一写「分钟」，不用单字「分」。
        else -> (minutes / 60).toString() + " 小时 " + (minutes % 60) + " 分钟"
    }
}

private fun dayLabel(date: LocalDate, today: LocalDate): String {
    // C-16：单日日期借计划页同一套 monthDayLabel（「11月16日」），不再自己拼 M月d日。
    val day = monthDayLabel(date.toString())
    return when (date) {
        today -> "今天 " + day + " " + weekdayName(date)
        today.minusDays(1) -> "昨天 " + day + " " + weekdayName(date)
        else -> day + " " + weekdayName(date)
    }
}

/**
 * C-16：范围里的日期统一用 `11.16` 这种短写（页头副标题会拼成 `11.16 – 11.22`）；
 * 单日仍用「11月16日」，两种写法各管一种场景，不再混出五套。
 */
private fun dayShortLabel(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("M.d"))

private fun weekdayName(date: LocalDate): String = when (date.dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

/** 头部右侧小字：上次同步时间。 */
private fun syncLabel(runtime: AppRuntime): String {
    val syncedAt = runtime.activitySyncedAtMs ?: return "还没同步过"
    return "上次同步 " + formatClock(syncedAt)
}
