package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.DayOccurrence
import dev.trellis.domain.plan.StageView
import dev.trellis.domain.plan.UnitResourceView
import dev.trellis.domain.plan.WeekDay
import dev.trellis.domain.plan.WeekDayItem
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 计划页的「零件」：周刻度条、每日折叠卡、像素进度。
 *
 * 单个文件不是为了拆而拆：PlanScreen.kt 已经有 1200 多行，页面骨架（左栏 / 页头 / 复盘 / 对话框）
 * 和高密度的小控件混在一起，改一处要找半天。这里只放**没有页面级状态**的展示件：
 * 数据与动作一律经 [AppRuntime] 走，选中态由 `planSelectedWeek` / `planSelectedDay` 决定。
 *
 * 视觉约定（继续贴合计划页现有语言）：贴边、硬朗、少描边；数字一律等宽；
 * 选中用主题的浅强调底 + accent 线，不用 2dp 纯黑框（黑框在暖纸底上像报错）。
 */

// ---------------------------------------------------------------- 周刻度条

/**
 * 横向「刻度条」：一周一格，像尺子上的刻度——比原来一排 196dp 的大方框省地方，
 * 周数多了也能横着滚，不会把页面挤成两行。
 *
 * 选中周在刻度条上方写成一句「第 N 周 · 章节（日期区间）」：刻度本身只留短标签，
 * 完整信息放在这条标题上，扫一眼就知道现在看的是哪一周、讲什么。
 *
 * C-14/C-15：过去 / 未来 / 本周三种状态分开画；「今天这一周」即使不在承诺表里也固定
 * 出现在最前面（占位刻度，不可点）；右侧两个箭头解决「只能拖、不知道还有多长」。
 */
@Composable
internal fun PlanWeekTicker(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val cards = runtime.planWeekCards
    // C-14：承诺表里可能没有「今天这一周」（空壳计划，或跨周后还没补承诺）。
    // 刻度条最前面固定插一个「本周」占位刻度，别让用户以为这页和今天无关。
    val todayWeek = isoWeekOf(runtime.clock.today())
    val ticks = remember(cards, todayWeek) { weekTicksWithCurrent(cards, todayWeek) }
    Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "总览",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(tokens.space.s))
            Text("按周排", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            // C-04：成功提示走中性/主色、最多两行、5 秒后自己收；失败提示用 error。
            // 页面顶部已经有 planNotice 的红色提示条时，这里不再重复同一句。
            runtime.planMessage?.let { message ->
                val tone = planMessageTone(message, runtime.planNotice)
                val duplicateOfBanner = tone == PlanMessageTone.Error && runtime.planNotice == message
                if (!duplicateOfBanner) {
                    PlanMessageHint(message, tone)
                    Spacer(Modifier.width(tokens.space.s))
                }
            }
            Text(
                cards.size.toString() + " 周",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val selected = ticks.firstOrNull { it.week == runtime.planSelectedWeek }
        when {
            runtime.planPendingSelected -> Text(
                "待安排 · " + runtime.planPendingNodes.size + " 个节点",
                style = MaterialTheme.typography.titleSmall,
            )
            selected != null -> Text(
                buildString {
                    append(selected.label)
                    val range = selected.rangeLabel.ifBlank { isoWeekRangeLabel(selected.week) }
                    // C-16：章节兜底值里可能带 ISO 周号（`2026-W44 · 11.16 – 11.22`），
                    // 过一遍人话化；和下面括号里的区间重复时直接不显示。
                    val chapter = planChapterLabel(selected.chapter, selected.week, range)
                    if (chapter != null) append(" · ").append(chapter)
                    if (range.isNotBlank()) append("（").append(range).append("）")
                    if (selected.placeholder) append(" · 本周还没排") else if (!selected.scheduled) append(" · 还没排到天")
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!runtime.planPendingSelected) {
            val pixelTasks = remember(
                runtime.planDays,
                runtime.planQueueUnits,
                runtime.planScheduleMode,
            ) {
                planWeeklyPixelTasks(
                    days = runtime.planDays,
                    queueUnits = runtime.planQueueUnits,
                    queueMode = runtime.planScheduleMode == "queue",
                )
            }
            if (pixelTasks.isNotEmpty()) PlanWeeklyPixelProgress(pixelTasks)
        }
        if (ticks.isNotEmpty()) PlanWeekScale(runtime, ticks)
    }
}

/**
 * C-04：提示条的语义分区。
 *
 * 计划页只有一个 `planMessage` 字符串通道：成功（「已记到今天」）和失败（「复盘没生成」）
 * 以前都用 error 红渲染、还 maxLines=1，用户看不出哪句是成功、哪句要处理。
 * 这里只做**展示层**分类（AppRuntime 不在本轮写范围），失败另有 `planNotice` 红色条兜底。
 */
internal enum class PlanMessageTone { Success, Info, Error }

/** 把一条计划提示分成成功 / 中性 / 失败；空串返回 null（不渲染）。 */
internal fun planMessageTone(message: String?, notice: String?): PlanMessageTone {
    if (message.isNullOrBlank()) return PlanMessageTone.Info
    // 和错误提示条同一句：它已经是 error 语义，UI 会在上面渲染红色条。
    if (notice != null && notice == message) return PlanMessageTone.Error
    // 成功句多半以「已」开头，或写成「今天补了……」这类完成态。
    if (message.startsWith("已") || message.contains("已生成") ||
        message.startsWith("今天补了") || message.startsWith("每天投入已")
    ) {
        return PlanMessageTone.Success
    }
    // 「这周没有逾期的项。」也是正常信息，不能因为带「没」就判失败。
    if (message.contains("没有") && !message.contains("没能")) return PlanMessageTone.Info
    val failureHints = listOf(
        "没", "失败", "出错", "打不开", "读不出来", "不能", "无法", "稍后再试", "未知原因", "拒绝",
    )
    return if (failureHints.any { message.contains(it) }) PlanMessageTone.Error else PlanMessageTone.Info
}

/** 计划页一行提示：成功/中性 5 秒后收起，失败常驻直到下一次动作覆盖。 */
@Composable
private fun PlanMessageHint(message: String, tone: PlanMessageTone) {
    val tokens = LocalTrellisTokens.current
    var visible by remember(message, tone) { mutableStateOf(true) }
    if (tone != PlanMessageTone.Error) {
        LaunchedEffect(message, tone) {
            delay(5_000)
            visible = false
        }
    }
    if (!visible) return
    Text(
        message,
        style = tokens.type.meta,
        color = when (tone) {
            PlanMessageTone.Error -> MaterialTheme.colorScheme.error
            PlanMessageTone.Success -> tokens.colors.accent
            PlanMessageTone.Info -> tokens.colors.ink2
        },
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * C-14：把「当前周」固定进刻度表。
 *
 * 真周的 state 由后端给（past / current / future）；只在「承诺表里没有今天这周」时
 * 补一个占位刻度，`placeholder=true` 表示它不能点（真实周卡不存在，点了也没内容）。
 */
internal fun weekTicksWithCurrent(cards: List<PlanWeekCard>, currentWeek: String): List<PlanWeekCard> {
    if (cards.any { it.week == currentWeek }) return cards
    return listOf(
        PlanWeekCard(
            week = currentWeek,
            label = "本周",
            state = "current",
            scheduled = false,
            chapter = "",
            units = emptyList(),
            rangeLabel = isoWeekRangeLabel(currentWeek),
            unitCount = 0,
            placeholder = true,
        ),
    ) + cards
}

/**
 * 刻度条本体：LazyRow 放刻度，桌面端没有横向滚轮，按住拖动等于往右看（沿用原周条的手感）。
 * C-15：两侧加箭头，按一次滚三格；刻度下面压一条 1dp 发丝线，把一排刻度「坐」在同一条基线上。
 */
@Composable
private fun PlanWeekScale(runtime: AppRuntime, cards: List<PlanWeekCard>) {
    val tokens = LocalTrellisTokens.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // 换周之后把当前选中刻度滚进视野：周数多时不至于「点了却不知道滚去哪」。
    val selectedIndex = cards.indexOfFirst { it.week == runtime.planSelectedWeek }
    LaunchedEffect(runtime.planSelectedWeek, cards.size) {
        if (selectedIndex >= 0) listState.animateScrollToItem(selectedIndex)
    }
    val canScrollBack by remember(cards.size) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val canScrollForward by remember(cards.size) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last == null || last.index < info.totalItemsCount - 1
        }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeekScaleArrow("‹", enabled = canScrollBack) {
                scope.launch {
                    listState.animateScrollToItem((listState.firstVisibleItemIndex - 3).coerceAtLeast(0))
                }
            }
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            scope.launch { listState.scrollBy(-drag.x) }
                        }
                    },
            ) {
                items(cards, key = { it.week }) { card ->
                    PlanWeekTick(
                        card = card,
                        selected = !runtime.planPendingSelected && card.week == runtime.planSelectedWeek,
                        onClick = { runtime.selectPlanWeek(card.week) },
                    )
                }
                if (runtime.planPendingNodes.isNotEmpty()) {
                    item(key = "pending") {
                        PlanPendingTick(
                            count = runtime.planPendingNodes.size,
                            selected = runtime.planPendingSelected,
                            onClick = { runtime.selectPlanPending() },
                        )
                    }
                }
            }
            WeekScaleArrow("›", enabled = canScrollForward) {
                scope.launch {
                    val target = (listState.firstVisibleItemIndex + 3)
                        .coerceAtMost((cards.lastIndex).coerceAtLeast(0))
                    listState.animateScrollToItem(target)
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 2.dp), color = tokens.colors.rule)
    }
}

/** C-15：刻度条两端的小箭头（桌面端唯一可靠的横向翻页入口）。 */
@Composable
private fun WeekScaleArrow(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Box(
        modifier = Modifier
            .width(28.dp)
            .height(MinHitTarget)
            .clip(RoundedCornerShape(tokens.radius.control))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            style = tokens.type.control,
            color = if (enabled) tokens.colors.ink2 else tokens.colors.ink3.copy(alpha = 0.4f),
        )
    }
}

/**
 * 一个刻度：上面是周次（当前周直接写「本周」），中间一根竖刻，下面是这一周的日期区间。
 *
 * 选中 / 当前 / 过去 / 未来共用同一套几何：格子固定高 70dp，竖线都在 22dp 轨道里，
 * 选中只换底色、加粗与线高——这样一排刻度的上下边界永远对齐，不会出现「只有下边界被往下推」的错位感。
 * C-14：过去周压暗、刻线更短；未来周用正常墨色；当前周即使没选中也靠 accent 色认出来。
 */
@Composable
private fun PlanWeekTick(
    card: PlanWeekCard,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    val current = card.state == "current"
    val past = card.state == "past"
    val emphasized = selected || current
    // 只显示区间，不再只露一个起始日（C-14/C-16）。
    val range = card.rangeLabel.ifBlank { isoWeekRangeLabel(card.week) }
    Column(
        modifier = Modifier
            .width(88.dp)
            .height(70.dp)
            .clip(shape)
            .background(if (selected) tokens.colors.accentSoft.copy(alpha = 0.35f) else Color.Transparent)
            // 占位「本周」不是真周卡：可看不可点，避免落到一张不存在的周上。
            .clickable(enabled = !card.placeholder, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            if (current) "本周" else card.label,
            style = tokens.type.meta,
            fontFamily = AppFonts.mono,
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                emphasized -> tokens.colors.accent
                past -> tokens.colors.ink3
                else -> tokens.colors.ink2
            },
            maxLines = 1,
        )
        // 竖线固定在 22dp 轨道里：选中时只变高变粗，不影响格子几何；过去周更短更淡。
        Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(if (selected) 3.dp else 2.dp)
                    .height(if (selected) 22.dp else if (past) 10.dp else 14.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(
                        when {
                            emphasized -> tokens.colors.accent
                            past -> tokens.colors.ruleStrong.copy(alpha = 0.55f)
                            else -> tokens.colors.ruleStrong
                        },
                    ),
            )
        }
        Text(
            range,
            style = tokens.type.caption,
            fontFamily = AppFonts.mono,
            color = if (emphasized) tokens.colors.ink2 else tokens.colors.ink3,
            maxLines = 1,
        )
    }
}

/** 「待安排」那一个刻度：不是某一周，是一个集合；灰一档，但要在同一条刻度线上。 */
@Composable
private fun PlanPendingTick(count: Int, selected: Boolean, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    // 和 PlanWeekTick 同样的固定格高，保证「待安排」与周刻度在同一条基线上。
    Column(
        modifier = Modifier
            .width(88.dp)
            .height(70.dp)
            .clip(RoundedCornerShape(tokens.radius.control))
            .background(if (selected) tokens.colors.accentSoft.copy(alpha = 0.35f) else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            "待安排",
            style = tokens.type.meta,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) tokens.colors.accent else tokens.colors.ink3,
            maxLines = 1,
        )
        Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(if (selected) 3.dp else 2.dp)
                    .height(if (selected) 22.dp else 14.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (selected) tokens.colors.accent else tokens.colors.ruleStrong),
            )
        }
        Text(
            count.toString() + " 个",
            style = tokens.type.caption,
            fontFamily = AppFonts.mono,
            color = if (selected) tokens.colors.ink2 else tokens.colors.ink3,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- 文案与日期口径

/** C-16：单日统一写成「11月16日」；输入是 `yyyy-MM-dd`，解析失败就原样返回。 */
internal fun monthDayLabel(isoDay: String): String {
    val date = runCatching { LocalDate.parse(isoDay) }.getOrNull() ?: return isoDay
    return date.monthValue.toString() + "月" + date.dayOfMonth + "日"
}

/**
 * C-16：ISO 周号（`2026-W44`）在界面上只作为范围出现：`11.16 – 11.22`。
 *
 * 后端 `WeekView.rangeLabel` 已经是这个格式；这个函数只用于「只有周号、没有视图」的
 * 地方（比如待复盘周），避免把 `2026-W44` 直接摆给用户看。
 */
internal fun isoWeekRangeLabel(week: String): String {
    val start = isoWeekMonday(week) ?: return week
    return isoWeekDaySpan(start, start.plusDays(6))
}

/**
 * 周号 → 那一周的周一；输入不是 `YYYY-Www` 时返回 null（调用点原样回退，不抛）。
 *
 * C-07 顺手抽出来：阶段区间、复盘周号都要把 ISO 周换算成人看的日期。
 */
private fun isoWeekMonday(week: String): LocalDate? {
    val match = Regex("""^(\d{4})-W(\d{2})$""").find(week.trim()) ?: return null
    val year = match.groupValues[1].toInt()
    val number = match.groupValues[2].toInt()
    val jan4 = LocalDate.of(year, 1, 4)
    val week1Monday = jan4.with(java.time.temporal.WeekFields.ISO.dayOfWeek(), 1)
    return week1Monday.plusWeeks((number - 1).toLong())
}

/** 两个日期之间的人话区间：`11.16 – 11.22`（月日各补两位，跨年也能读）。 */
private fun isoWeekDaySpan(start: LocalDate, end: LocalDate): String = "%02d.%02d – %02d.%02d".format(
    start.monthValue, start.dayOfMonth, end.monthValue, end.dayOfMonth,
)

/**
 * 阶段周区间的人话写法：起止都是 ISO 周号时写成 `11.16 – 12.21`；否则原样返回。
 *
 * C-07 阶段展开时要给「这个阶段覆盖哪几周」，直接露 `W44–W48` 跟页面其它地方对不上。
 */
internal fun isoWeekSpanLabel(startWeek: String?, endWeek: String?): String {
    if (startWeek.isNullOrBlank() || endWeek.isNullOrBlank()) return ""
    val start = isoWeekMonday(startWeek) ?: return startWeek + " – " + endWeek
    val end = isoWeekMonday(endWeek)?.plusDays(6) ?: return startWeek + " – " + endWeek
    return isoWeekDaySpan(start, end)
}

/**
 * C-05：把 ISO 周号翻成「第 N 周（11.16 – 11.22）」。
 *
 * 周序号来自当前计划的周卡顺序（和刻度条上的「第 N 周」是同一份数据）；
 * 周卡里没有这个周（例如复盘欠的是更早的周）时只给日期区间，绝不把 `2026-W44` 露给用户。
 * 连周号都解析不了时原样返回，避免吞掉异常输入。
 */
internal fun planWeekHumanLabel(week: String, cards: List<PlanWeekCard>): String {
    val trimmed = week.trim()
    if (trimmed.isBlank()) return ""
    val range = isoWeekRangeLabel(trimmed)
    val index = cards.indexOfFirst { it.week == trimmed }
    if (index >= 0) {
        val ordinal = "第 " + (index + 1) + " 周"
        return if (range == trimmed) ordinal else ordinal + "（" + range + "）"
    }
    return range
}

/** C-21：时长统一成「约 N 分钟」。 */
internal fun approxMinutesLabel(minutes: Int): String = "约 " + minutes + " 分钟"

/**
 * C-16：周卡上「这一周在讲什么」的那一小段文字（[PlanWeekCard.chapter]）。
 *
 * 后端在「这周没有单元」时会用承诺标签兜底，值是 `2026-W44 · 11.16 – 11.22` 这种带 ISO 周号
 * 的组合；直接摆到刻度条上就露馅了，而且和同一行括号里的日期区间重复。这里统一：
 *  - 以 ISO 周号开头 → 只留后面的区间（没有后缀就用 [isoWeekRangeLabel] 现算）；
 *  - 得到的文字和旁边括号里的区间一样、或者就是周号本身 → 返回 null，调用点不再重复；
 *  - 真正的章节名原样返回。
 */
internal fun planChapterLabel(chapter: String, week: String, range: String): String? {
    val text = chapter.trim()
    if (text.isEmpty()) return null
    if (text == week) return null
    val isoWeekPrefix = Regex("""^(\d{4}-W\d{2})(?:\s*·\s*(.*))?$""").find(text)
    if (isoWeekPrefix != null) {
        val weekRange = isoWeekRangeLabel(isoWeekPrefix.groupValues[1])
        val rest = isoWeekPrefix.groupValues[2].trim()
        val label = if (rest.isEmpty()) weekRange else rest
        return label.takeIf { it.isNotBlank() && it != range }
    }
    return text.takeIf { it != range }
}

/**
 * C-22：队列模式下日折叠卡的空文案。
 *
 * 队列模式里「本周节点」卡已经用一句空态说明这周没排，下面日卡再报一次
 * 「这一周还没有完成记录」就是同一张卡里的两条空文案；这里让后者直接返回 null（不渲染）。
 */
internal fun planDayAccordionEmptyCopy(onlyCompleted: Boolean, queueEmpty: Boolean): String? = when {
    onlyCompleted && queueEmpty -> null
    onlyCompleted -> "这一周还没有完成记录。"
    else -> "这一周还没有排内容。"
}

/** B-06：计划节点行的副标题带上来来源（学习计划）与统一时长写法。 */
internal fun planNodeRowMeta(chapter: String, minutes: Int): String = buildString {
    append("学习计划")
    if (chapter.isNotBlank()) append(" · ").append(chapter)
    if (minutes > 0) append(" · ").append(approxMinutesLabel(minutes))
}

/** B-06：计划节点的到期标签与任务行同名径（今天 / 逾期 N 天）。 */
internal fun planNodeDueLabel(daysLate: Int): String =
    if (daysLate <= 0) "今天" else "逾期 " + daysLate + " 天"

/** C-19：日卡展开控件用 ▾/▸，不用 +/-（+ 在待办语境里会被读成「新增」）。 */
internal fun dayCardToggleGlyph(expanded: Boolean): String = if (expanded) "▾" else "▸"

// ---------------------------------------------------------------- 每日折叠

/**
 * 周视图的七天：一天一张折叠卡，今天默认摊开。
 *
 * 为什么不再用「上面一条日期格 + 下面一整块当天安排」：日期格只有 96dp 宽，放不下完成进度；
 * 展开的当天又离日期格很远，点完还得往下找。折叠卡把「哪天 / 几件 / 做到哪」和当天的节点
 * 放在同一个框里，扫一列就知道这周的负荷长什么样。
 */
@Composable
internal fun PlanDayAccordion(
    runtime: AppRuntime,
    controller: PlanDragController,
    /** queue 模式只看「当天完成了什么」：空的日子不画。 */
    onlyCompleted: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    val unscheduled = !onlyCompleted && runtime.planWeekCards
        .firstOrNull { it.week == runtime.planSelectedWeek }
        ?.scheduled == false
    // 展开状态跟「当前看的周」绑定：换周就重新落到那周的今天（或后端给的默认选中天）。
    var expandedDay by remember(runtime.planSelectedWeek) {
        mutableStateOf(runtime.planSelectedDay ?: runtime.planDays.firstOrNull { it.today }?.day)
    }
    Column(verticalArrangement = Arrangement.spacedBy(tokens.space.xs + 2.dp)) {
        if (unscheduled) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("这一周还没排", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "到了当周（或周日晚上）应用会自动把这一周排到每一天；也可以在上面选已经排好的周看看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val days = if (onlyCompleted) {
            runtime.planDays.filter { day -> day.items.any { it.status == "done" } }
        } else {
            runtime.planDays
        }
        if (days.isEmpty()) {
            // C-22：队列模式的空态由上面的「本周节点」卡统一给一句，这里不再叠第二条。
            planDayAccordionEmptyCopy(onlyCompleted, queueEmpty = runtime.planQueueUnits.isEmpty())?.let { copy ->
                Text(
                    copy,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        days.forEach { day ->
            val expanded = day.day == expandedDay
            PlanDayCard(
                runtime = runtime,
                controller = controller,
                day = day,
                expanded = expanded,
                onClick = {
                    if (expanded) {
                        expandedDay = null
                    } else {
                        expandedDay = day.day
                        // 展开哪一天就选中哪一天：节点行里的勾选/拖拽都跟着 planSelectedDay 走。
                        runtime.selectPlanDay(day.day)
                    }
                },
            )
        }
    }
}

/** 一天一张卡：标题行（周几 / 日期 / 像素进度 / N 件）常驻，点标题行展开或收起。 */
@Composable
private fun PlanDayCard(
    runtime: AppRuntime,
    controller: PlanDragController,
    day: WeekDay,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    val today = runtime.clock.today().toString()
    val droppable = day.day >= today
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val dropping = controller.payload != null && droppable && bounds.contains(controller.pointer)
    val total = day.items.size
    val done = day.items.count { it.status == "done" }
    val background = when {
        dropping -> tokens.colors.accentSoft.copy(alpha = 0.45f)
        expanded -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    }
    val border = when {
        dropping || expanded -> tokens.colors.ruleStrong
        else -> tokens.colors.rule
    }
    // 收起/换周后把这一天从拖拽命中表里摘掉：不然上一周同位置的旧矩形还留在表里，
    // 拖过去会落到一个页面上已经看不见的日子。
    DisposableEffect(day.day) {
        onDispose { controller.unregisterDay(day.day) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                bounds = coordinates.boundsInRoot()
                if (droppable) controller.registerDay(day.day, bounds)
            }
            .graphicsLayer { alpha = if (controller.payload != null && !droppable) 0.45f else 1f }
            .clip(shape)
            .background(background)
            .border(1.dp, border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                // C-19：标题行整行可点，命中区不低于 40dp（原来是 36dp 左右的窄条）。
                .defaultMinSize(minHeight = MinHitTarget)
                .padding(horizontal = tokens.space.m, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
        ) {
            Text(
                day.label.substringBefore(" "),
                style = tokens.type.control,
                fontWeight = if (day.today) FontWeight.SemiBold else FontWeight.Normal,
                color = if (day.today) tokens.colors.accent else tokens.colors.ink,
            )
            // C-16：日期统一「11月16日」，不再用等宽字写「11-16」。
            Text(
                monthDayLabel(day.day),
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (day.today) TodayTag()
            PlanPixelProgress(day.items)
            Spacer(Modifier.weight(1f))
            Text(
                total.toString() + " 件",
                style = tokens.type.meta,
                fontFamily = AppFonts.mono,
                color = if (total > 0) tokens.colors.ink2 else tokens.colors.ink3,
            )
            // C-19：▾/▸ 读作「展开/收起」；+/- 在待办语境里像「新增一行」。
            Text(
                dayCardToggleGlyph(expanded),
                style = tokens.type.control,
                color = tokens.colors.ink3,
            )
        }
        if (expanded) PlanDayBody(runtime, controller, day)
    }
}

/** 「今天」的小标签：和页头的小圆点语言不同，这里需要能读的字。 */
@Composable
private fun TodayTag() {
    val tokens = LocalTrellisTokens.current
    Box(
        Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(tokens.colors.accentSoft)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text("今天", style = tokens.type.caption, color = tokens.colors.onAccentSoft)
    }
}

/**
 * 像素进度：一个 occurrence 一格，11dp 方块 + 2dp 圆角。
 * 完成填主题强调色，未完成只留描边——一格一格的，扫一眼就知道还剩几个。
 *
 * 溢出保护：一天真的排了十几件时只画前 14 格，后面用「+N」收口，
 * 不把标题行撑成两行（那会把整列的高度差打乱）。
 */
@Composable
private fun PlanPixelProgress(items: List<WeekDayItem>) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(2.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (items.isEmpty()) {
            Text("—", style = tokens.type.caption, color = tokens.colors.ink3)
            return@Row
        }
        items.take(MAX_PIXELS).forEach { item ->
            val done = item.status == "done"
            Box(
                Modifier
                    .size(11.dp)
                    .clip(shape)
                    .then(
                        if (done) {
                            Modifier.background(tokens.colors.accent)
                        } else {
                            Modifier.border(1.dp, tokens.colors.ruleStrong, shape)
                        },
                    ),
            )
        }
        if (items.size > MAX_PIXELS) {
            Text(
                "+" + (items.size - MAX_PIXELS),
                style = tokens.type.caption,
                fontFamily = AppFonts.mono,
                color = tokens.colors.ink3,
            )
        }
    }
}

private const val MAX_PIXELS = 14

// ---------------------------------------------------------------- 展开的一天

/**
 * 展开后的一天：沿用原来「当天安排」的内容（勾选框 / 标题 / 章节 / 分钟 / 归因），
 * 只是从「页面下半部分」搬进了当天的卡里。
 */
@Composable
private fun PlanDayBody(
    runtime: AppRuntime,
    controller: PlanDragController,
    day: WeekDay,
) {
    val tokens = LocalTrellisTokens.current
    val view = runtime.planDayView?.takeIf { it.day == day.day }
    val today = runtime.clock.today().toString()
    val droppable = day.day >= today
    // 收起时把「整块落点」注销，免得拖拽还往一块已经不存在的地方落。
    DisposableEffect(day.day) {
        onDispose { controller.unregisterList() }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                if (droppable) controller.registerList(day.day, coordinates.boundsInRoot())
            }
            .padding(start = tokens.space.m, end = tokens.space.m, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.space.s),
    ) {
        HorizontalDivider(color = tokens.colors.rule)
        if (view == null) {
            Text(
                "这一天还没有排内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        // 窗口活动归因到各 occurrence 的时长：行尾显示「归因 N 分钟」。
        var attributed by remember(view.day) { mutableStateOf<Map<String, Long>>(emptyMap()) }
        LaunchedEffect(view.day) {
            attributed = runtime.activityOccurrenceMinutes(LocalDate.parse(view.day))
        }
        Text(
            view.headline,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        view.occurrences.forEach { occurrence ->
            PlanOccurrenceRow(runtime, controller, occurrence, attributed[occurrence.id] ?: 0L) {
                runtime.completePlanOccurrence(occurrence.id)
            }
        }
        if (view.occurrences.isEmpty() && view.completed.isEmpty()) {
            Text(
                "这一天还没排内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (view.completed.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "已完成 · " + view.completed.size,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "点一下可以改回没做",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            view.completed.forEach { done ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { runtime.uncompletePlanOccurrence(done.id) }
                        .padding(vertical = 2.dp),
                ) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ChromeIconGlyph(ChromeIcon.Check, MaterialTheme.colorScheme.onPrimary, Modifier.size(12.dp))
                    }
                    Text(
                        done.title,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = TextDecoration.LineThrough,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 一条节点：方形圆角勾选框（和任务页共用 `ChromeCheckbox`）+ 标题 + 硬朗的元信息。
 *
 * 勾选框只负责「做完」；点标题会把这条节点的**关联资源**展开在下面（B 站分集 / 网页 / 文档）。
 * 展开动作放在标题列而不是整行：整行还要留给拖拽，两个手势抢同一块区域会互相打架。
 */
@Composable
private fun PlanOccurrenceRow(
    runtime: AppRuntime,
    controller: PlanDragController,
    occurrence: DayOccurrence,
    attributedMs: Long,
    onComplete: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val tokens = LocalTrellisTokens.current
    val payload = PlanDragPayload.Occurrence(occurrence.id, occurrence.title, occurrence.minutes)
    // 展开态属于这一条节点：换天 / 重新排期后 id 变了就自动收起，不用手动 sync。
    var expanded by remember(occurrence.id) { mutableStateOf(false) }
    val resourceCount = occurrence.resources.size
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .planDragSource(
                payload = payload,
                controller = controller,
                onDragStart = { runtime.openPlanRearrange() },
                onDrop = { dropped, day ->
                    if (dropped is PlanDragPayload.Occurrence) {
                        runtime.planDragOccurrenceToDay(dropped.occurrenceId, day)
                    }
                    runtime.selectPlanDay(day)
                },
            )
            .graphicsLayer { alpha = if (controller.payload == payload) 0.35f else 1f }
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 行内勾选框和任务页共用同一个：同一个动作在三个页面里不该长三个样。
                .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChromeCheckbox(checked = false, onCheckedChange = onComplete)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(occurrence.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    buildString {
                        occurrence.startMinute?.let { minute ->
                            append("%02d:%02d".format(minute / 60, minute % 60)).append(" · ")
                        }
                        if (occurrence.chapter.isNotBlank()) append(occurrence.chapter).append(" · ")
                        // C-21：时长统一「约 N 分钟」，和任务页/待安排区一致。
                        append(approxMinutesLabel(occurrence.minutes))
                        append(" · ").append(unitKindLabel(occurrence.kind))
                        if (occurrence.carried) append(" · 上周顺延")
                        if (occurrence.movedCount > 0) append(" · 改过 ").append(occurrence.movedCount).append(" 次")
                    },
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val attributedMinutes = (attributedMs + 59_999L) / 60_000L
            if (attributedMinutes > 0L) {
                Text(
                    "归因 " + attributedMinutes + " 分钟",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            // C-20：删掉每行写死的「待做」——空复选框已经表达「还没做」，这一列纯重复。
            // 资源入口只用一个短标签，不摆按钮：数字是页面的主角，资源是补充。
            Text(
                when {
                    expanded -> "收起"
                    resourceCount > 0 -> "资源 " + resourceCount
                    else -> "▸"
                },
                style = tokens.type.caption,
                color = if (resourceCount > 0 || expanded) tokens.colors.accent else tokens.colors.ink3,
            )
        }
        if (expanded) PlanResourceList(occurrence.resources)
    }
}

/**
 * 节点展开后的关联资源列表。
 *
 * 数据来自后端 `unit_resource`（kind = bilibili / web / doc / other），这里只做展示与打开：
 * 有 url 的标题可点（`LocalUriHandler` 在桌面与 Android 上都能落到系统浏览器），
 * 没资源时明确说「还没有关联资源」——空着不解释会让人以为加载失败。
 */
@Composable
private fun PlanResourceList(resources: List<UnitResourceView>) {
    val tokens = LocalTrellisTokens.current
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 46.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
    ) {
        if (resources.isEmpty()) {
            Text(
                "还没有关联资源",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
            return@Column
        }
        resources.forEach { resource ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.space.m),
            ) {
                Text(
                    resourceKindLabel(resource.kind),
                    style = tokens.type.caption,
                    fontFamily = AppFonts.mono,
                    color = tokens.colors.accent,
                    modifier = Modifier.width(44.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    val titleModifier = if (resource.url.isNotBlank()) {
                        Modifier.clickable {
                            runCatching { uriHandler.openUri(resource.url) }
                        }
                    } else {
                        Modifier
                    }
                    Text(
                        resource.title,
                        modifier = titleModifier,
                        style = tokens.type.control,
                        color = if (resource.url.isNotBlank()) MaterialTheme.colorScheme.primary else tokens.colors.ink,
                        textDecoration = if (resource.url.isNotBlank()) TextDecoration.Underline else null,
                    )
                    if (resource.locator.isNotBlank()) {
                        Text(
                            resource.locator,
                            style = tokens.type.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 资源类型的中文短标签：和计划页其它「类型」一样用等宽字，不额外做图标。 */
private fun resourceKindLabel(kind: String): String = when (kind) {
    "bilibili" -> "B 站"
    "web" -> "网页"
    "doc" -> "文档"
    else -> "资料"
}

// ---------------------------------------------------------------- 阶段进度

/**
 * 右侧阶段进度栏的显示开关：宽窗 + 有阶段才显示。
 *
 * 判据用**窗口宽度**，不是页面自己的 `maxWidth`：计划页是 flush 页（外壳不套 20dp），正文列自己限宽 1120dp（再减左右各 20dp 内边距），
 * 所以 1440pt 的窗口里页面最多只量到 1080dp，永远够不到 `TrellisBreakpoints.medium`——拿页面宽度判
 * 会连宽屏也不显示右栏（联调踩过）。窗口宽度在 PlanScreen 里用 `LocalWindowInfo` 取，和知识库页同一套。
 */
/**
 * 阶段进度：**统一按主题算**（阶段完成 = 它的主题全部完成）。
 *
 * 以前同一栏里有的行显示节点数（0/7）、有的行显示主题数（0/2 主题），两种口径混在一起
 * 根本没法比较；而且节点数会被「这周排了几条」带偏。没有主题的老计划才退回节点 done/total，
 * 再老的退回周区间。
 */
private fun stageProgressLabel(stage: StageView): String {
    if (stage.topics.isNotEmpty()) {
        return stage.topics.count { it.complete }.toString() + "/" + stage.topics.size + " 主题"
    }
    if (stage.total > 0) return stage.done.toString() + "/" + stage.total
    // C-07：老计划没有主题/节点数时退回周区间，也写成日期（不再露 W44–W48）。
    return isoWeekSpanLabel(stage.weekStart, stage.weekEnd).ifBlank { "—" }
}

/** 进度条跟着标签的口径走：有主题按主题比例，老计划按节点比例。 */
private fun stageProgressFraction(stage: StageView): Float {
    if (stage.topics.isNotEmpty()) return stage.topics.count { it.complete }.toFloat() / stage.topics.size
    if (stage.total > 0) return stage.done.toFloat() / stage.total
    return 0f
}

internal fun shouldShowStageRail(windowWidthDp: Float, stageCount: Int): Boolean =
    windowWidthDp >= TrellisBreakpoints.medium && stageCount > 0

/**
 * C-07：右栏滚动条几何（纯函数，便于单测）。
 *
 * [startFraction] 是滑块顶部在轨道上的比例，[sizeFraction] 是滑块高度占轨道的比例；
 * [visible] 为 false 时不画（内容没超出视口）。
 */
internal data class StageRailScrollBar(
    val startFraction: Float,
    val sizeFraction: Float,
    val visible: Boolean,
)

/**
 * C-07：把滚动状态换算成滚动条几何。
 *
 * [viewportPx] 是滚动区视口高度；Compose 的 `ScrollState.maxValue` 是「内容高 - 视口高」，
 * 所以整条内容高 = viewport + max。max 为 0 表示不用滚，返回 [StageRailScrollBar.visible]=false。
 */
internal fun stageRailScrollBar(value: Int, max: Int, viewportPx: Float): StageRailScrollBar {
    if (max <= 0 || viewportPx <= 0f) return StageRailScrollBar(0f, 1f, false)
    val total = viewportPx + max
    val size = (viewportPx / total).coerceIn(0.08f, 1f)
    val progress = (value.toFloat() / max).coerceIn(0f, 1f)
    return StageRailScrollBar(progress * (1f - size), size, true)
}

/** C-07：右栏滚动提示文案；不需要滚动时返回 null（不占位、不撒谎）。 */
internal fun stageRailScrollHint(max: Int): String? =
    if (max > 0) "↕ 可滚动" else null

/**
 * 右侧阶段进度栏（宽屏才显示）：一列「阶段名 / 完成 M/N / 3dp 细进度条」，点一行跳到该阶段第一周。
 *
 * 为什么放右栏而不是塞进卡片：阶段是「整份计划的形状」，翻周时它要一直在——
 * 周卡只回答这一周，右栏回答「现在走到哪、后面还有几段」。
 *
 * C-07：原来整列一起滚，「阶段进度」标题和未滚到的阶段都随内容跑；阶段多时超出窗口高度
 * 看得见的部分直接被裁，且没有任何「还能往下翻」的提示。现在拆成**固定标题 + 可滚列表 +
 * 常显细滚动条**：verticalScroll 本身没被 heightIn/父容器吃掉（父 Row 有界），缺的是可见性。
 * 标题默认最多两行（不再一行省略），点右侧 ▸ 展开看周区间与主题明细。
 */
@Composable
internal fun PlanStageRail(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    val stages = runtime.planStages
    if (stages.isEmpty()) return
    val scrollState = rememberScrollState()
    // 视口高度只用来算滚动条滑块比例；0 时先不画滑块，量到后自然出现。
    var viewportPx by remember { mutableStateOf(0f) }
    // 一次只展开一个阶段：右栏只有 196dp，展开内容不该把整列撑成第二屏。
    var expandedStageId by remember { mutableStateOf<String?>(null) }
    val currentStageId = stages.firstOrNull { !it.complete }?.id ?: stages.lastOrNull()?.id
    Row(
        modifier = modifier
            .width(196.dp)
            // A-22 页面侧：窄窗（< TrellisBreakpoints.medium）这一栏整个不显示（判据见 shouldShowStageRail）；
            // flush 页把页面外层 20dp 内边距去掉了，右栏自己补回来，否则文字/进度条贴窗口右缘被裁。
            .fillMaxHeight()
            .padding(start = tokens.space.m, top = 2.dp, end = 20.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "阶段进度",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                // C-07：能滚的时候明说一句；不能滚就不写（不制造假提示）。
                stageRailScrollHint(scrollState.maxValue)?.let { hint ->
                    Text(
                        hint,
                        style = tokens.type.caption,
                        color = tokens.colors.ink3,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { viewportPx = it.height.toFloat() }
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(tokens.space.m),
            ) {
                stages.forEach { stage ->
                    val selected = stage.covers(runtime.planSelectedWeek) ||
                        (stage.weekStart == null && stage.id == currentStageId)
                    val expanded = expandedStageId == stage.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.radius.control))
                            .clickable {
                                stageFirstPlanWeek(runtime, stage)?.let { runtime.selectPlanWeek(it) }
                            }
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stage.name,
                                style = tokens.type.control,
                                color = if (selected) tokens.colors.ink else tokens.colors.ink2,
                                // C-07：标题不再一行就省略；长名字给两行，展开时完整给。
                                maxLines = if (expanded) Int.MAX_VALUE else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (expanded) "▾" else "▸",
                                style = tokens.type.caption,
                                color = tokens.colors.ink3,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(tokens.radius.control))
                                    .clickable { expandedStageId = if (expanded) null else stage.id }
                                    .padding(start = 4.dp),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stageProgressLabel(stage),
                                style = tokens.type.caption,
                                fontFamily = AppFonts.mono,
                                color = if (selected) tokens.colors.accent else tokens.colors.ink3,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(tokens.colors.rule),
                        ) {
                            val fraction = stageProgressFraction(stage)
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction)
                                    .height(3.dp)
                                    .background(if (selected) tokens.colors.accent else tokens.colors.ink3),
                            )
                        }
                        if (expanded) {
                            // 展开：周区间 + 阶段重点 + 主题清单（有主题才有这一行）。
                            val span = isoWeekSpanLabel(stage.weekStart, stage.weekEnd)
                            if (span.isNotBlank()) {
                                Text("周次 · " + span, style = tokens.type.caption, color = tokens.colors.ink3)
                            }
                            if (stage.focus.isNotBlank()) {
                                Text("重点 · " + stage.focus, style = tokens.type.caption, color = tokens.colors.ink3)
                            }
                            stage.topics.forEach { topic ->
                                Text(
                                    (if (topic.complete) "✓ " else "· ") + topic.name +
                                        " " + topic.done + "/" + topic.total,
                                    style = tokens.type.caption,
                                    color = if (topic.complete) tokens.colors.ink3 else tokens.colors.ink2,
                                )
                            }
                        }
                    }
                }
            }
        }
        // C-07：常显细滚动条（内容超出视口才有）——「能滚」本身也要看得见。
        val bar = stageRailScrollBar(scrollState.value, scrollState.maxValue, viewportPx)
        if (bar.visible) {
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .drawBehind {
                        val radius = CornerRadius(1.5.dp.toPx())
                        drawRoundRect(
                            color = tokens.colors.rule.copy(alpha = 0.7f),
                            size = Size(size.width, size.height),
                            cornerRadius = radius,
                        )
                        val thumbHeight = size.height * bar.sizeFraction
                        drawRoundRect(
                            color = tokens.colors.ink3,
                            topLeft = Offset(0f, size.height * bar.startFraction),
                            size = Size(size.width, thumbHeight),
                            cornerRadius = radius,
                        )
                    },
            )
        }
    }
}

/** 选中周是否落在这个阶段的 ISO 周号区间里（老计划）；不绑周的阶段由调用点按「当前阶段」判断。 */
private fun StageView.covers(week: String?): Boolean {
    val start = weekStart ?: return false
    val end = weekEnd ?: return false
    return week != null && week >= start && week <= end
}

/**
 * 阶段 → 计划里实际存在的周卡：优先区间内的第一张，其次区间后的第一张，最后退回最后一张。
 *
 * 阶段区间来自大纲，周卡来自实际排出来的周，两边不求严丝合缝，跳转不能跳进空周。
 */
private fun stageFirstPlanWeek(runtime: AppRuntime, stage: StageView): String? {
    val cards = runtime.planWeekCards
    val start = stage.weekStart
    val end = stage.weekEnd
    // 不绑周的阶段（新计划）：跳回当前周 / 第一张周卡，别让点击没反应。
    if (start == null || end == null) return cards.firstOrNull { it.week == runtime.planSelectedWeek }?.week
        ?: cards.firstOrNull()?.week
    return cards.firstOrNull { it.week >= start && it.week <= end }?.week
        ?: cards.firstOrNull { it.week >= start }?.week
        ?: cards.lastOrNull()?.week
}
