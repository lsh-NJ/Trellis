package dev.trellis.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.activity.AppSlice
import dev.trellis.activity.CategorySlice
import dev.trellis.activity.ClassificationExplanation
import dev.trellis.activity.DaySummary
import dev.trellis.activity.RangeSummary
import dev.trellis.activity.Segment
import dev.trellis.ui.LocalCardStyle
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
internal fun ActivityScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(ActivityMode.Day) }
    // 从计划页「AI 自动完成」卡片点「学习 · 网页标题」过来时直接落在归因那天；
    // 其余进入方式照旧落在今天。
    var selectedDay by remember { mutableStateOf(runtime.pendingActivityDay ?: LocalDate.now()) }
    var rangeStart by remember { mutableStateOf(LocalDate.now().minusDays(6)) }
    var rangeEnd by remember { mutableStateOf(LocalDate.now()) }

    var daySummary by remember { mutableStateOf<DaySummary?>(null) }
    var daySegments by remember { mutableStateOf<List<Segment>>(emptyList()) }
    var rangeSummary by remember { mutableStateOf<RangeSummary?>(null) }
    var loading by remember { mutableStateOf(false) }

    // 同步成功一次就加一，让下面的 LaunchedEffect 重新取数；同步失败只显示一句话，不清空已有画面。
    var reloadTick by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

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

    LaunchedEffect(mode, selectedDay, reloadTick) {
        if (mode != ActivityMode.Day) return@LaunchedEffect
        loading = true
        daySummary = runtime.activityDay(noonOf(selectedDay))
        daySegments = runtime.activitySegments(noonOf(selectedDay))
        loading = false
    }

    LaunchedEffect(mode, rangeStart, rangeEnd, reloadTick) {
        if (mode != ActivityMode.Range) return@LaunchedEffect
        loading = true
        rangeSummary = runtime.activityRange(noonOf(rangeStart), noonOf(rangeEnd))
        loading = false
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
            mode = mode,
            onMode = { mode = it },
            selectedDay = selectedDay,
            onDay = { selectedDay = it },
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            onPickStart = { showStartPicker = true },
            onPickEnd = { showEndPicker = true },
            onQuickRange = { days ->
                rangeEnd = LocalDate.now()
                rangeStart = rangeEnd.minusDays(days)
            },
            message = message,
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
            ActivityMode.Day -> DayView(
                summary = daySummary,
                segments = daySegments,
                loading = loading,
                hideUntracked = hideUntracked,
                onHideUntrackedChange = { hideUntracked = it },
                onOpenDetail = { detail = it },
            )

            ActivityMode.Range -> RangeView(
                summary = rangeSummary,
                loading = loading,
                hideUntracked = hideUntracked,
                onHideUntrackedChange = { hideUntracked = it },
            )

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

    if (showStartPicker) {
        ActivityDatePicker(
            initial = rangeStart,
            onDismiss = { showStartPicker = false },
            onPick = { picked ->
                rangeStart = picked
                if (rangeEnd < rangeStart) rangeEnd = rangeStart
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
                if (rangeStart > rangeEnd) rangeStart = rangeEnd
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

internal enum class ActivityMode { Day, Range, Rules, Task }

/**
 * 页头：页面标题 + 视图切换 + 日期导航。
 *
 * A-21：一级页要有自己的标题。导航高亮只回答「在哪一页」，不等于页面标题；
 * 标题下副标题给出「现在看的是哪段时间 + 上次同步」，把原来散在日期行里的同步时间收上来，
 * 同一句话只播报一次（日/范围两种视图的日期行不再各挂一份 syncLabel）。
 */
@Composable
private fun ActivityHeader(
    runtime: AppRuntime,
    mode: ActivityMode,
    onMode: (ActivityMode) -> Unit,
    selectedDay: LocalDate,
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
        ChromePageHeader(
            title = "活动",
            // F-35：日/任务视图的日期已经在下面日期行里，副标题不再重复一遍「今天…」，
            // 否则紧挨着的「今天」会出现两次；范围/规则视图照旧给区间或视图名。
            subtitle = listOfNotNull(
                activitySubtitle(mode, selectedDay, rangeStart, rangeEnd).ifBlank { null },
                syncLabel(runtime),
            ).joinToString(" · "),
            // 「同步」不是视图，是页级动作：放页头右侧，不和四个视图并列（否则等于没有主次）。
            actions = { ChromeTextLink("同步", onClick = onSync) },
        )

        Spacer(Modifier.height(12.dp))

        // 四个视图是同一件事的四种看法：分段控件（单选），不是四个并列按钮。
        val modes = listOf(ActivityMode.Day, ActivityMode.Range, ActivityMode.Rules, ActivityMode.Task)
        ChromeSegmented(
            segments = listOf("日视图", "范围总览", "分类规则", "任务时间"),
            selectedIndex = modes.indexOf(mode).coerceAtLeast(0),
            onSelect = { onMode(modes[it]) },
        )

        Spacer(Modifier.height(12.dp))

        if (mode == ActivityMode.Day || mode == ActivityMode.Task) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeButton(label = "‹", onClick = { onDay(selectedDay.minusDays(1)) }, filled = false)
                Text(
                    dayLabel(selectedDay),
                    style = MaterialTheme.typography.titleMedium,
                )
                ChromeButton(label = "›", onClick = { onDay(selectedDay.plusDays(1)) }, filled = false)
                // F-35：日期标签本身就以「今天」开头，按钮改成「回到今天」，不再两个「今天」并排。
                ChromeButton(
                    label = "回到今天",
                    onClick = { onDay(LocalDate.now()) },
                    filled = false,
                    enabled = selectedDay != LocalDate.now(),
                )
            }
        } else if (mode == ActivityMode.Range) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeButton(label = dayShortLabel(rangeStart), onClick = onPickStart, filled = false)
                Text("到", style = tokens.type.caption)
                ChromeButton(label = dayShortLabel(rangeEnd), onClick = onPickEnd, filled = false)
                Spacer(Modifier.width(4.dp))
                ChromeButton(label = "最近 7 天", onClick = { onQuickRange(6) }, filled = false)
                ChromeButton(label = "最近 30 天", onClick = { onQuickRange(29) }, filled = false)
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
    ActivityMode.Day, ActivityMode.Task -> ""
    ActivityMode.Range -> dayShortLabel(rangeStart) + " – " + dayShortLabel(rangeEnd)
    ActivityMode.Rules -> "分类规则"
}

/** 日视图：统计条 → 时间轴（全天概览 + 分钟网格）→ 分类占比 → 分类树 → 应用排行 → 未分类折叠块。 */
@Composable
private fun DayView(
    summary: DaySummary?,
    segments: List<Segment>,
    loading: Boolean,
    hideUntracked: Boolean,
    onHideUntrackedChange: (Boolean) -> Unit,
    onOpenDetail: (Segment) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedCategoryPath by remember { mutableStateOf<List<String>?>(null) }
    var uncategorizedOpen by remember { mutableStateOf(false) }

    if (summary == null) {
        Text(
            if (loading) "正在读取活动数据…" else "今天还没有活动数据（先确认 ActivityWatch 在运行）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val selectedSlice = summary.categories.firstOrNull { it.categoryId == selectedCategoryId }
    val appRows = remember(segments, selectedCategoryPath) {
        appRowsFrom(segments, selectedCategoryPath)
    }
    val uncategorized = remember(segments) {
        segments.filter { it.categoryId == ActivityCategoryUncategorized }.sortedByDescending { it.durationMs }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ActivityCard {
                Text("今天", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    ActivityStat("活跃", formatDuration(summary.activeMs))
                    ActivityStat("离开", formatDuration(summary.afkMs))
                    ActivityStat("有记录", formatDuration(summary.observedMs))
                    ActivityStat("其他", formatDuration((summary.observedMs - summary.activeMs - summary.afkMs).coerceAtLeast(0)))
                    ActivityStat("记录", summary.segmentCount.toString() + " 条")
                }
            }
        }

        item {
            TimelineCard(summary = summary, segments = segments, onOpenDetail = onOpenDetail)
        }

        item {
            CategoryPieCard(
                title = "分类占比",
                slices = summary.categories,
                hideUntracked = hideUntracked,
                onHideUntrackedChange = onHideUntrackedChange,
            )
        }

        item {
            ActivityCard {
                Text("分类", style = MaterialTheme.typography.titleSmall)
                if (summary.categories.isEmpty()) {
                    Text(
                        "今天没有可分类的活动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    orderedCategories(summary.categories).forEach { slice ->
                        CategoryRow(
                            slice = slice,
                            selected = slice.categoryId == selectedCategoryId,
                            onClick = {
                                if (selectedCategoryId == slice.categoryId) {
                                    selectedCategoryId = null
                                    selectedCategoryPath = null
                                } else {
                                    selectedCategoryId = slice.categoryId
                                    selectedCategoryPath = slice.name
                                }
                            },
                        )
                    }
                    if (selectedSlice != null) {
                        Text(
                            "已只看「" + selectedSlice.path + "」，再点一次取消。",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            ActivityCard {
                Text("应用排行", style = MaterialTheme.typography.titleSmall)
                if (appRows.isEmpty()) {
                    Text(
                        "没有匹配的应用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val maxMs = appRows.maxOf { it.durationMs }.coerceAtLeast(1)
                    appRows.forEach { row ->
                        AppRow(row = row, maxMs = maxMs)
                    }
                }
            }
        }

        if (uncategorized.isNotEmpty()) {
            item {
                ActivityCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { uncategorizedOpen = !uncategorizedOpen },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("未分类", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            formatDuration(uncategorized.sumOf { it.durationMs }) + if (uncategorizedOpen) " 收起" else " 展开",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (uncategorizedOpen) {
                        Spacer(Modifier.height(8.dp))
                        uncategorized.take(20).forEach { segment ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenDetail(segment) }
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    segment.app ?: UnknownApp,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    formatDuration(segment.durationMs),
                                    style = tokens.type.meta,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            "点一条看窗口标题、网址和归类原因。",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 范围总览：一段日期按分类/应用汇总，全部按时长倒序。 */
@Composable
private fun RangeView(
    summary: RangeSummary?,
    loading: Boolean,
    hideUntracked: Boolean,
    onHideUntrackedChange: (Boolean) -> Unit,
) {
    if (summary == null) {
        Text(
            if (loading) "正在汇总这段日期…" else "还没有可以汇总的活动数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ActivityCard {
                Text(
                    dayShortLabel(LocalDate.ofInstant(Instant.ofEpochMilli(summary.fromMs), ZoneId.systemDefault())) +
                        " – " +
                        dayShortLabel(LocalDate.ofInstant(Instant.ofEpochMilli(summary.toMs - 1), ZoneId.systemDefault())) +
                        "（" + summary.days + " 天）",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    ActivityStat("活跃", formatDuration(summary.activeMs))
                    ActivityStat("离开", formatDuration(summary.afkMs))
                    ActivityStat("有记录", formatDuration(summary.observedMs))
                    ActivityStat("天数", summary.days.toString() + " 天")
                }
            }
        }

        item {
            CategoryPieCard(
                title = "分类占比",
                slices = summary.categories,
                hideUntracked = hideUntracked,
                onHideUntrackedChange = onHideUntrackedChange,
            )
        }

        item {
            ActivityCard {
                Text("这段时间的分类（按时长）", style = MaterialTheme.typography.titleSmall)
                if (summary.categories.isEmpty()) {
                    Text(
                        "这段时间没有可分类的活动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val maxMs = summary.categories.maxOf { it.totalMs }.coerceAtLeast(1)
                    summary.categories.forEach { slice ->
                        RangeCategoryRow(slice = slice, maxMs = maxMs)
                    }
                }
            }
        }

        if (summary.topApps.isNotEmpty()) {
            item {
                ActivityCard {
                    Text("应用排行", style = MaterialTheme.typography.titleSmall)
                    val maxMs = summary.topApps.maxOf { it.durationMs }.coerceAtLeast(1)
                    summary.topApps.forEach { slice ->
                        RangeAppRow(slice = slice, maxMs = maxMs)
                    }
                }
            }
        }
    }
}

/** 日视图时间轴：上面一条 24 小时概览，下面按小时分行的分钟网格。 */
@Composable
private fun TimelineCard(summary: DaySummary, segments: List<Segment>, onOpenDetail: (Segment) -> Unit) {
    val tokens = LocalTrellisTokens.current
    ActivityCard {
        Text("时间轴", style = MaterialTheme.typography.titleSmall)
        // F-35：没有数据时下面根本没有「每小时一行」，说明跟着数据一起出现，不再先描述一张空网格。
        timelineCaption(segments.isNotEmpty())?.let { caption ->
            Spacer(Modifier.height(4.dp))
            Text(
                caption,
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))

        val track = MaterialTheme.colorScheme.surfaceVariant
        val span = (summary.dayEndMs - summary.dayStartMs).coerceAtLeast(1)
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
                    .pointerInput(segments) {
                        detectTapGestures { offset ->
                            if (size.width <= 0) return@detectTapGestures
                            val ms = summary.dayStartMs + (offset.x / size.width * span).toLong()
                            // 碎片在 24 小时比例下常常只有 1px 宽，允许点偏 8px 找最近的一段。
                            val toleranceMs = (span * 8f / size.width).toLong()
                            val nearest = segments.minByOrNull { segment -> distanceTo(segment, ms) }
                            if (nearest != null && distanceTo(nearest, ms) <= toleranceMs) onOpenDetail(nearest)
                        }
                    },
            ) {
                segments.forEach { segment ->
                    val x = ((segment.fromMs - summary.dayStartMs).toFloat() / span) * size.width
                    val w = ((segment.toMs - segment.fromMs).toFloat() / span) * size.width
                    drawRect(
                        color = tintOf(segment.color),
                        topLeft = Offset(x, 0f),
                        size = Size(w.coerceAtLeast(1f), size.height),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("0", "6", "12", "18", "24").forEach { hour ->
                Text(hour, style = tokens.type.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(14.dp))
        val hours = remember(segments, summary.dayStartMs) { activeHourRange(summary.dayStartMs, segments) }
        if (hours == null) {
            Text(
                "今天还没有记录到活动。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            HourMinuteGrid(
                dayStartMs = summary.dayStartMs,
                hours = hours,
                segments = segments,
                track = track,
                onOpenDetail = onOpenDetail,
            )
            Spacer(Modifier.height(10.dp))
            TimelineLegend(segments = segments)
        }
    }
}

/** 分钟网格左侧小时标签的宽度，刻度行与格子行都按它对齐。 */
private val HourLabelWidth = 46.dp

private const val MinuteMs = 60_000L
private const val HourMs = 3_600_000L

/** 一分钟格：代表片段是这一分钟里重叠时间最长的那个。 */
private data class MinuteCell(val segment: Segment, val coverage: Float)

private class MinuteRow(val hour: Int, val cells: List<MinuteCell?>)

/** F-35：时间轴说明只在真有分钟网格时出现；空数据下不提「每小时一行」。 */
internal fun timelineCaption(hasSegments: Boolean): String? =
    if (!hasSegments) {
        null
    } else {
        "上面一条是全天概览；下面每小时一行、每格一分钟，颜色是这一分钟里占时最多的分类。点格子看这一段在干什么。"
    }

/** 只列出有活动的小时，避免 24 行里大半是空白。 */
private fun activeHourRange(dayStartMs: Long, segments: List<Segment>): IntRange? {
    if (segments.isEmpty()) return null
    val first = ((segments.minOf { it.fromMs } - dayStartMs).coerceAtLeast(0L) / HourMs).toInt().coerceIn(0, 23)
    val last = ((segments.maxOf { it.toMs } - dayStartMs - 1).coerceAtLeast(0L) / HourMs).toInt().coerceIn(0, 23)
    return first..last
}

/** 每分钟取「重叠时间最长」的片段作为该格的代表；coverage 是它占这一分钟的比例，用来调色块深浅。 */
private fun minuteRows(dayStartMs: Long, hours: IntRange, segments: List<Segment>): List<MinuteRow> {
    if (segments.isEmpty()) return emptyList()
    val sorted = segments.sortedBy { it.fromMs }
    return hours.map { hour ->
        val cells = ArrayList<MinuteCell?>(60)
        for (minute in 0 until 60) {
            val start = dayStartMs + hour * HourMs + minute * MinuteMs
            val end = start + MinuteMs
            var best: Segment? = null
            var bestOverlap = 0L
            for (segment in sorted) {
                if (segment.fromMs >= end) break
                val overlap = minOf(segment.toMs, end) - maxOf(segment.fromMs, start)
                if (overlap > bestOverlap) {
                    bestOverlap = overlap
                    best = segment
                }
            }
            cells += if (best == null) {
                null
            } else {
                MinuteCell(best, (bestOverlap.toFloat() / MinuteMs).coerceIn(0f, 1f))
            }
        }
        MinuteRow(hour, cells)
    }
}

private fun hourLabel(hour: Int): String = when {
    hour >= 24 -> "24:00"
    hour < 10 -> "0$hour:00"
    else -> "$hour:00"
}

/** 分钟热力网格：每行一小时、每格一分钟，点格子打开该分钟代表片段的详情。 */
@Composable
private fun HourMinuteGrid(
    dayStartMs: Long,
    hours: IntRange,
    segments: List<Segment>,
    track: Color,
    onOpenDetail: (Segment) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val rows = remember(dayStartMs, hours, segments) { minuteRows(dayStartMs, hours, segments) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(HourLabelWidth))
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(60) { minute ->
                    Box(Modifier.weight(1f)) {
                        if (minute % 15 == 0) {
                            Text(
                                minute.toString(),
                                style = tokens.type.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hourLabel(row.hour),
                    style = tokens.type.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(HourLabelWidth),
                    textAlign = TextAlign.End,
                )
                Spacer(Modifier.width(8.dp))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    row.cells.forEach { cell ->
                        val base = Modifier
                            .weight(1f)
                            .height(13.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (cell == null) {
                                    track.copy(alpha = 0.35f)
                                } else {
                                    tintOf(cell.segment.color).copy(alpha = 0.35f + 0.65f * cell.coverage)
                                },
                            )
                        Box(
                            modifier = if (cell == null) base else base.clickable { onOpenDetail(cell.segment) },
                        )
                    }
                }
            }
        }
        Text(
            "只显示有活动的小时（" + hourLabel(hours.first) + "–" + hourLabel(hours.last + 1) +
                "）；空白格是 AFK 或没采集到。",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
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
                color = tintOf(first.color),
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
private fun CategoryRow(slice: CategorySlice, selected: Boolean, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(((slice.depth - 1).coerceAtLeast(0) * 14).dp))
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(tintOf(slice.color)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            slice.name.lastOrNull() ?: "未分类",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (slice.depth <= 1) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (slice.directMs != slice.totalMs) {
                "直接 " + formatDuration(slice.directMs) + " / 合计 " + formatDuration(slice.totalMs)
            } else {
                formatDuration(slice.totalMs)
            },
            style = tokens.type.meta,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 范围总览的分类行：细进度条 + 名称 + 合计时长。 */
@Composable
private fun RangeCategoryRow(slice: CategorySlice, maxMs: Long) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(((slice.depth - 1).coerceAtLeast(0) * 14).dp))
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(tintOf(slice.color)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                slice.path,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (slice.depth <= 1) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatDuration(slice.totalMs),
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
                    .fillMaxWidth((slice.totalMs.toFloat() / maxMs).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(tintOf(slice.color)),
            )
        }
    }
}

/** 应用排行一行：应用名 + 主分类 + 时长 + 细进度条。 */
@Composable
private fun AppRow(row: AppRowData, maxMs: Long) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    row.app,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.categoryPath.joinToString(" / "),
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                formatDuration(row.durationMs),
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
                    .fillMaxWidth((row.durationMs.toFloat() / maxMs).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun RangeAppRow(slice: AppSlice, maxMs: Long) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                slice.app,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatDuration(slice.durationMs),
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
                    .fillMaxWidth((slice.durationMs.toFloat() / maxMs).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary),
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
                ChromeTextLink("归到任务…", onClick = onAssignTask)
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
private fun ActivityDatePicker(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = noonOf(initial))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(dateOf(it)) }
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    ) {
        DatePicker(state = state)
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
    val style = LocalCardStyle.current
    val shape = RoundedCornerShape(style.radius)
    val container = if (style.filled) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    val shadowColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 硬阴影要留出右下角 4dp，否则会画到邻居卡片上。
            .then(if (style.hardShadow) Modifier.padding(end = 4.dp, bottom = 4.dp) else Modifier),
    ) {
        if (style.hardShadow) {
            Box(
                Modifier.matchParentSize().drawBehind {
                    drawRoundRect(
                        color = shadowColor,
                        topLeft = Offset(4.dp.toPx(), 4.dp.toPx()),
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(style.radius.toPx()),
                    )
                },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 版心宽度由外壳统一限 1120（A-08）；卡片不再叠 widthIn，否则宽屏上正文会比别的页窄。
                .clip(shape)
                .background(container)
                .then(
                    if (style.border) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    } else {
                        Modifier
                    },
                )
                .padding(18.dp),
        ) {
            content()
        }
    }
}

// ------------------------------------------------------------------ 数据/格式化小工具

private const val ActivityCategoryUncategorized = "uncategorized"
private const val UnknownApp = "（未知）"

private data class AppRowData(val app: String, val durationMs: Long, val categoryPath: List<String>)

/** 按应用聚合片段，取占时最多的分类作主分类；[categoryPath] 非空时只算该分类及子类。 */
private fun appRowsFrom(segments: List<Segment>, categoryPath: List<String>?): List<AppRowData> {
    val filtered = if (categoryPath == null) {
        segments
    } else {
        segments.filter { it.category.take(categoryPath.size) == categoryPath }
    }
    return filtered.groupBy { it.app ?: UnknownApp }
        .map { (app, list) ->
            val main = list.groupBy { it.category }
                .maxByOrNull { entry -> entry.value.sumOf { it.durationMs } }
                ?.key
                ?: listOf(ActivityCategoryUncategorized)
            AppRowData(app = app, durationMs = list.sumOf { it.durationMs }, categoryPath = main)
        }
        .sortedByDescending { it.durationMs }
        .take(12)
}

/** 点到时间轴上某毫秒时光标离片段有多远；点在片段里为 0。 */
private fun distanceTo(segment: Segment, ms: Long): Long = when {
    ms < segment.fromMs -> segment.fromMs - ms
    ms > segment.toMs -> ms - segment.toMs
    else -> 0L
}

/** 分类树顺序：大类按 total 倒序，每个大类后面紧跟它自己的小类（同样按 total 倒序）。 */
private fun orderedCategories(slices: List<CategorySlice>): List<CategorySlice> {
    fun walk(parent: List<String>): List<CategorySlice> =
        slices.filter { it.name.size == parent.size + 1 && it.name.take(parent.size) == parent }
            .sortedByDescending { it.totalMs }
            .flatMap { listOf(it) + walk(it.name) }
    return walk(emptyList())
}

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

private fun dateOf(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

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

private fun dayLabel(date: LocalDate): String {
    val today = LocalDate.now()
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