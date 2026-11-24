package dev.trellis.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.CommitmentUnitView
import dev.trellis.domain.plan.WeekDay
import dev.trellis.feature.learning.PlanUnitBand
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 计划页的周像素进度。
 *
 * 布局由 [packPixelTasks] 生成，渲染层再按“固定 9dp 单元 + 3dp 任务缝”重新铺一遍：
 * 同一个任务的多格之间用同色桥接，所以任务内部连续；任务与任务之间才有缝。
 * 路径不是“每格一个圆角矩形”拼出来的，而是先求整个任务的联合外轮廓，再对轮廓上的
 * 每一个转角（包括 L 形的内侧凹角）统一做 2dp 圆角。
 */
internal enum class PlanWeeklyPixelState { DONE, NEXT, TODO }

internal data class PlanWeeklyPixelTask(
    val id: String,
    val title: String,
    val weight: Int,
    val state: PlanWeeklyPixelState,
    /** C-17：悬停时显示「约 N 分钟」；测试构造可省略。 */
    val minutes: Int = 0,
)

internal fun planWeeklyPixelWeight(minutes: Int): Int = when (PlanUnitBand.labelOf(minutes)) {
    "小" -> 1
    "中" -> 2
    else -> 3
}

/**
 * 把当前选中周的任务摊平成像素任务。
 *
 * day 模式用七天里的 occurrence；queue 模式没有铺天，用本周承诺节点。
 * “下一件”是第一个未完成项；后面的未完成项都算普通待做。
 */
internal fun planWeeklyPixelTasks(
    days: List<WeekDay>,
    queueUnits: List<CommitmentUnitView>,
    queueMode: Boolean,
): List<PlanWeeklyPixelTask> {
    data class RawTask(val id: String, val title: String, val minutes: Int, val done: Boolean)

    val raw = if (queueMode && queueUnits.isNotEmpty()) {
        queueUnits.map { unit ->
            RawTask(
                id = unit.id,
                title = unit.title,
                minutes = unit.estimateMinutes,
                done = unit.state == "done",
            )
        }
    } else {
        days.flatMap { day ->
            day.items.map { item ->
                RawTask(
                    id = item.occurrenceId,
                    title = item.title,
                    minutes = item.minutes,
                    done = item.status == "done",
                )
            }
        }
    }
    if (raw.isEmpty()) return emptyList()
    val nextIndex = raw.indexOfFirst { !it.done }
    return raw.mapIndexed { index, item ->
        PlanWeeklyPixelTask(
            id = item.id,
            title = item.title,
            weight = planWeeklyPixelWeight(item.minutes),
            minutes = item.minutes,
            state = when {
                item.done -> PlanWeeklyPixelState.DONE
                index == nextIndex -> PlanWeeklyPixelState.NEXT
                else -> PlanWeeklyPixelState.TODO
            },
        )
    }
}

// C-18：像素条的宽度天花板。9dp 单元 + 3dp 缝，排得越宽图例被挤得越狠，所以窄窗下先降行数、
// 再隐藏图例，别让图例被压成一条缝。
internal const val PixelUnitDp = 9
internal const val PixelGapDp = 3

/** 右侧「N / M px · k 件」与图例至少要占的宽度（宽窗）。 */
private const val PixelSideReserveDp = 250f

/** 窄窗下只留右侧百分比时，给百分比与间距的占位。 */
private const val PixelSideReserveCompactDp = 96f

/** 窄于此宽度不再画图例，只留进度百分比（C-18：图例可折叠）。 */
internal const val PixelLegendMinWidthDp = 560f

/** C-18：这个宽度下还放得下图例吗。 */
internal fun pixelLegendVisible(availableWidthDp: Float): Boolean =
    availableWidthDp >= PixelLegendMinWidthDp

/** C-18：给定可用宽度，像素条最多铺几个单元（先扣掉右侧文字/图例的占位）。 */
internal fun pixelMaxUnitsForWidth(availableWidthDp: Float, showLegend: Boolean): Int {
    val reserve = if (showLegend) PixelSideReserveDp else PixelSideReserveCompactDp
    val usable = (availableWidthDp - reserve).coerceAtLeast(PixelUnitDp.toFloat())
    return ((usable + PixelGapDp) / (PixelUnitDp + PixelGapDp)).toInt().coerceAtLeast(1)
}

/**
 * 周条优先用两行：它更像进度条，宽度也可以自然拉长。
 * 两行无解时退回紧凑模式（最多三行）。
 *
 * C-18：[maxUnits] 是当前宽度能铺下的最大格数（见 [pixelMaxUnitsForWidth]）；
 * 两行放不下就先试三行，还是放不下才回退到原来的无上限方案
 * （宁可挤一点，也不让整块进度消失）。
 */
internal fun packWeeklyPixelTasks(
    tasks: List<PlanWeeklyPixelTask>,
    maxUnits: Int = Int.MAX_VALUE,
): PixelPacking? {
    if (tasks.isEmpty()) return null
    val weights = tasks.map { it.weight }
    val candidates = sequenceOf(
        packPixelTasks(weights, rows = 2),
        packPixelTasksCompact(weights, maxRows = 3),
        // 极少数顺序约束把可行解堵死时，宁可牺牲“严格从左到右”，也别让整块进度消失。
        packPixelTasks(weights, rows = 3, keepSequence = false),
        packPixelTasks(weights, rows = 2, keepSequence = false),
    ).filterNotNull()
    if (maxUnits == Int.MAX_VALUE) return candidates.firstOrNull()
    return candidates.firstOrNull { it.width <= maxUnits } ?: candidates.firstOrNull()
}

@Composable
internal fun PlanWeeklyPixelProgress(
    tasks: List<PlanWeeklyPixelTask>,
    modifier: Modifier = Modifier,
) {
    if (tasks.isEmpty()) return
    // C-18：先量出这一行实际有多宽，再决定像素条能铺多宽、图例要不要折叠。
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthDp = maxWidth.value
        val showLegend = pixelLegendVisible(availableWidthDp)
        val maxUnits = pixelMaxUnitsForWidth(availableWidthDp, showLegend)
        val packing = remember(tasks, maxUnits) { packWeeklyPixelTasks(tasks, maxUnits) }
            ?: return@BoxWithConstraints
        val tokens = LocalTrellisTokens.current
        val doneUnits = tasks.filter { it.state == PlanWeeklyPixelState.DONE }.sumOf { it.weight }
        val totalUnits = tasks.sumOf { it.weight }
        val doneTasks = tasks.count { it.state == PlanWeeklyPixelState.DONE }
        val percent = if (totalUnits > 0) (doneUnits * 100f / totalUnits).roundToInt() else 0
        val doneColor = tokens.colors.accent
        // C-17：「下一件」用 accent 的浅一档，不再用警告色——它只是「接下来做这个」，不是问题。
        val nextColor = tokens.colors.accent.copy(alpha = 0.55f)
        val todoColor = tokens.colors.ruleStrong.copy(alpha = 0.30f)
        val shape = RoundedCornerShape(tokens.radius.control)
        // 任务内部连接、外轮廓和凹角都在一个 Path 里完成；这里不画单元边框。
        val unit = PixelUnitDp.dp
        val gap = PixelGapDp.dp
        val radius = 2.dp
        val boardWidth = unit * packing.width + gap * (packing.width - 1).coerceAtLeast(0)
        val boardHeight = unit * packing.height + gap * (packing.height - 1).coerceAtLeast(0)
        // C-17：9dp 格子纯装饰、不可交互；这里把指针位置换算成格子 → 任务，悬停时在右侧显示标题。
        var hoveredIndex by remember(tasks) { mutableStateOf(-1) }
        val pitchPx = with(LocalDensity.current) { (unit + gap).toPx() }
        val hovered = tasks.getOrNull(hoveredIndex)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.space.m),
        ) {
            Box(
                modifier = Modifier
                    .background(tokens.colors.sunken.copy(alpha = 0.36f), shape)
                    .border(1.dp, tokens.colors.rule, shape)
                    .padding(7.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .size(boardWidth, boardHeight)
                        .pointerInput(packing, pitchPx) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    when (event.type) {
                                        PointerEventType.Move, PointerEventType.Enter -> {
                                            val position = event.changes.firstOrNull()?.position
                                            if (position != null) {
                                                val cell = PixelCell(
                                                    (position.x / pitchPx).toInt(),
                                                    (position.y / pitchPx).toInt(),
                                                )
                                                hoveredIndex = packing.placements
                                                    .indexOfFirst { cell in it.cells }
                                            }
                                        }
                                        PointerEventType.Exit -> hoveredIndex = -1
                                    }
                                }
                            }
                        }
                        .semantics {
                            contentDescription = "本周像素进度：完成 $doneUnits / $totalUnits 像素，" +
                                "$doneTasks / ${tasks.size} 件任务"
                        },
                ) {
                    val unitPx = unit.toPx()
                    val gapPx = gap.toPx()
                    val radiusPx = radius.toPx()
                    packing.placements.forEach { placement ->
                        val color = when (tasks[placement.taskIndex].state) {
                            PlanWeeklyPixelState.DONE -> doneColor
                            PlanWeeklyPixelState.NEXT -> nextColor
                            PlanWeeklyPixelState.TODO -> todoColor
                        }
                        drawPath(
                            path = roundedTaskPath(placement.cells, unitPx, gapPx, radiusPx),
                            color = color,
                        )
                    }
                }
            }
            // C-18：窄窗下整块图例收起，只留最右边的百分比；像素条的宽度预算也随之放大。
            if (showLegend) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "本周像素",
                            style = tokens.type.control,
                            color = tokens.colors.ink2,
                        )
                        Spacer(Modifier.width(tokens.space.s))
                        Text(
                            "$doneUnits / $totalUnits px",
                            style = tokens.type.meta,
                            fontFamily = AppFonts.mono,
                            color = tokens.colors.ink,
                        )
                        Text(
                            "  ·  $doneTasks / ${tasks.size} 件",
                            style = tokens.type.meta,
                            color = tokens.colors.ink2,
                        )
                    }
                    // 图例行常驻；鼠标停在某块像素上时，这一行改显示那一件的标题（C-17）。
                    // 固定高度，悬停切换不会把卡片高度撑来撑去。
                    Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
                        if (hovered != null) {
                            Text(
                                "「" + hovered.title + "」 · " + approxMinutesLabel(hovered.minutes),
                                style = tokens.type.caption,
                                color = tokens.colors.ink2,
                                maxLines = 1,
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
                            ) {
                                WeekPixelLegendDot(doneColor)
                                Text("完成", style = tokens.type.caption, color = tokens.colors.ink3)
                                WeekPixelLegendDot(nextColor)
                                Text("下一件", style = tokens.type.caption, color = tokens.colors.ink3)
                                WeekPixelLegendDot(todoColor)
                                Text("待做", style = tokens.type.caption, color = tokens.colors.ink3)
                                Text(
                                    "小1 · 中2 · 大3",
                                    style = tokens.type.caption,
                                    color = tokens.colors.ink3,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
            Text(
                "$percent%",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = AppFonts.mono,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.ink,
            )
        }
    }
}

@Composable
private fun WeekPixelLegendDot(color: Color) {
    Box(
        Modifier
            // C-17：图例点从 7dp 放大到 10dp，和 9dp 像素格同量级。
            .size(10.dp)
            .background(color, RoundedCornerShape(1.dp)),
    )
}

// ---------------------------------------------------------------- 联合轮廓 + 圆角

private data class MosaicRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

private data class GridEdge(
    val fromX: Int,
    val fromY: Int,
    val toX: Int,
    val toY: Int,
)

/**
 * 先求“任务格子 + 内部连接块”的并集，再输出一条带圆角的联合外轮廓。
 *
 * 用压缩网格而不是逐格画矩形，是因为圆角必须落在整个任务的转角上：
 * - L 的外角要圆；
 * - L 的内侧凹角也要圆；
 * - 3 格直条、2 格直条和单格共用同一条路径算法。
 */
internal fun roundedTaskPath(
    cells: List<PixelCell>,
    unit: Float,
    gap: Float,
    radius: Float,
): Path {
    val path = Path().apply { fillType = PathFillType.NonZero }
    if (cells.isEmpty()) return path
    val occupiedCells = cells.toHashSet()
    val pitch = unit + gap
    val rects = ArrayList<MosaicRect>(cells.size * 2)

    for ((x, y) in cells) {
        val left = x * pitch
        val top = y * pitch
        rects += MosaicRect(left, top, left + unit, top + unit)
        // 同一任务内部没有视觉间隙：相邻格之间补一条同色连接块。
        if (PixelCell(x + 1, y) in occupiedCells) {
            rects += MosaicRect(left + unit, top, (x + 1) * pitch, top + unit)
        }
        if (PixelCell(x, y + 1) in occupiedCells) {
            rects += MosaicRect(left, top + unit, left + unit, (y + 1) * pitch)
        }
    }

    val xs = rects.flatMap { listOf(it.left, it.right) }.distinct().sorted()
    val ys = rects.flatMap { listOf(it.top, it.bottom) }.distinct().sorted()
    if (xs.size < 2 || ys.size < 2) return path
    val cellCountX = xs.size - 1
    val cellCountY = ys.size - 1
    val occupied = Array(cellCountY) { BooleanArray(cellCountX) }
    for (yi in 0 until cellCountY) {
        val cy = (ys[yi] + ys[yi + 1]) / 2f
        for (xi in 0 until cellCountX) {
            val cx = (xs[xi] + xs[xi + 1]) / 2f
            occupied[yi][xi] = rects.any { rect ->
                cx > rect.left && cx < rect.right && cy > rect.top && cy < rect.bottom
            }
        }
    }

    val edges = ArrayList<GridEdge>()
    for (yi in 0 until cellCountY) {
        for (xi in 0 until cellCountX) {
            if (!occupied[yi][xi]) continue
            if (yi == 0 || !occupied[yi - 1][xi]) edges += GridEdge(xi, yi, xi + 1, yi)
            if (xi == cellCountX - 1 || !occupied[yi][xi + 1]) {
                edges += GridEdge(xi + 1, yi, xi + 1, yi + 1)
            }
            if (yi == cellCountY - 1 || !occupied[yi + 1][xi]) {
                edges += GridEdge(xi + 1, yi + 1, xi, yi + 1)
            }
            if (xi == 0 || !occupied[yi][xi - 1]) edges += GridEdge(xi, yi + 1, xi, yi)
        }
    }

    val byStart = edges.associateBy { it.fromX to it.fromY }
    val usedStarts = HashSet<Pair<Int, Int>>()
    for (first in edges) {
        if (first.fromX to first.fromY in usedStarts) continue
        val vertices = ArrayList<Pair<Int, Int>>()
        var edge = first
        while (true) {
            val start = edge.fromX to edge.fromY
            if (!usedStarts.add(start)) break
            vertices += start
            if (edge.toX == first.fromX && edge.toY == first.fromY) break
            edge = byStart[edge.toX to edge.toY] ?: break
        }
        if (vertices.size < 3) continue
        val points = vertices.map { (x, y) -> Offset(xs[x], ys[y]) }
        val simplified = removeCollinear(points)
        if (simplified.size >= 3) appendRoundedLoop(path, simplified, radius)
    }
    return path
}

private fun removeCollinear(points: List<Offset>): List<Offset> {
    if (points.size < 3) return points
    val result = ArrayList<Offset>(points.size)
    for (i in points.indices) {
        val previous = points[(i - 1 + points.size) % points.size]
        val current = points[i]
        val next = points[(i + 1) % points.size]
        val sameX = kotlin.math.abs(previous.x - current.x) < 0.01f &&
            kotlin.math.abs(current.x - next.x) < 0.01f
        val sameY = kotlin.math.abs(previous.y - current.y) < 0.01f &&
            kotlin.math.abs(current.y - next.y) < 0.01f
        if (!sameX && !sameY) result += current
    }
    return result
}

private fun appendRoundedLoop(path: Path, points: List<Offset>, radius: Float) {
    val n = points.size
    for (i in 0 until n) {
        val previous = points[(i - 1 + n) % n]
        val current = points[i]
        val next = points[(i + 1) % n]
        val inLength = (current - previous).getDistance()
        val outLength = (next - current).getDistance()
        if (inLength < 0.01f || outLength < 0.01f) continue
        val r = min(radius, min(inLength / 2f, outLength / 2f))
        val inUnit = (current - previous) / inLength
        val outUnit = (next - current) / outLength
        val inPoint = current - inUnit * r
        val outPoint = current + outUnit * r
        if (i == 0) path.moveTo(inPoint.x, inPoint.y) else path.lineTo(inPoint.x, inPoint.y)
        if (r > 0.01f) {
            path.quadraticTo(current.x, current.y, outPoint.x, outPoint.y)
        } else {
            path.lineTo(outPoint.x, outPoint.y)
        }
    }
    path.close()
}
