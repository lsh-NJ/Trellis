package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import dev.trellis.ui.LocalExtraColors
import kotlinx.coroutines.delay

/**
 * 工作流清单的常驻视图。
 *
 * 两种形态、同一份数据：
 * - [PlanSidebar]：右侧 296dp 常驻栏。**默认形态** —— 用户等待时眼睛在对话线程上，
 *   清单必须和线程同屏，且线程滚动它不动；
 * - [PlanDock]：关掉右栏后贴在输入框上方的常驻条，一行摘要 + 展开按钮。
 *   「常驻」是硬要求：关闭只是换个形态，不是让清单消失。
 *
 * 状态形状优先于颜色（勾 / 叉 / 脉冲点 / 虚线框），颜色只做辅助 ——
 * 只靠颜色区分状态，色盲用户读不出进度。
 */
@Composable
fun PlanSidebar(
    line: ChatLine,
    running: Boolean,
    diffCount: Int,
    /** 这一轮现在能不能安全撤销（由 AppRuntime 按固化快照判断；false 时不写「可撤销」）。 */
    undoable: Boolean,
    /** 这一轮已经撤销过了：页脚/摘要改说「已撤销」，不再提「不能安全撤销」。 */
    undone: Boolean = false,
    /** E-32：标题下的一句话：「第 2 轮 · 计划「…」」/「第 2 轮 · 历史清单」。 */
    caption: String = "",
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onDiff: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 296.dp,
) {
    val plan = line.plan
    val status = planStatus(plan, running)
    var collapsed by remember(line.id, status) { mutableStateOf(false) }

    // 全部结束 1.5s 后自动收成摘要：收起≠消失，点标题还能展开回看每一步。
    LaunchedEffect(line.id, status) {
        if (status == PlanStatus.Done) {
            delay(1500)
            collapsed = true
        }
    }

    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current

    Column(
        modifier
            .width(width)
            .fillMaxHeight()
            .padding(top = 12.dp, bottom = 12.dp)
            .clip(
                RoundedCornerShape(
                    topStart = 0.dp,
                    topEnd = tokens.radius.card,
                    bottomEnd = tokens.radius.card,
                    bottomStart = 0.dp,
                ),
            )
            // 执行清单是**背景块**：淡主题色渐变，和左栏/对话区同一套；不描边。
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(tokens.colors.panelTop, tokens.colors.panelBottom),
                ),
            ),
    ) {
        // 标题行：执行清单 2/4 + 状态 + 关闭
        Row(
            Modifier.fillMaxWidth().height(40.dp).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "执行清单",
                style = tokens.type.meta,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.8.sp,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                settledCount(plan).toString() + "/" + plan.size,
                style = tokens.type.meta,
                fontFamily = FontFamily.Monospace,
                color = if (status == PlanStatus.Done) extra.accentText else scheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (status == PlanStatus.Running) {
                Text(
                    "进行中",
                    style = tokens.type.meta,
                    fontFamily = FontFamily.Monospace,
                    color = extra.warning,
                )
                Spacer(Modifier.width(8.dp))
            }
            if (collapsed) {
                ChromeActionChip("展开", onClick = { collapsed = false })
                Spacer(Modifier.width(6.dp))
            }
            // 关闭也是功能动作：给一块自己的载体，不用裸字。
            ChromeActionChip("×", onClick = onClose, compact = true)
        }

        // E-32：历史会话里的旧清单要标清「属于哪一轮/哪份计划」，别冒充当前进度。
        if (caption.isNotBlank()) {
            Text(
                caption,
                style = tokens.type.meta,
                color = tokens.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            )
        }

        if (collapsed) {
            PlanSummaryRow(
                line = line,
                diffCount = diffCount,
                undoable = undoable,
                undone = undone,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        } else {
            // 进度条：完成数 / 总数，靛色
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(extra.dataTrack),
            ) {
                val fraction = if (plan.isEmpty()) 0f else settledCount(plan).toFloat() / plan.size
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(extra.data),
                )
            }

            Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                plan.forEachIndexed { index, step ->
                    PlanStepRow(index, step, plan.size == index + 1)
                }
            }
        }

        Spacer(Modifier.weight(1f))
        PlanFooter(
            status = status,
            running = running,
            diffCount = diffCount,
            undoable = undoable,
            undone = undone,
            onUndo = onUndo,
            onDiff = onDiff,
            onStop = onStop,
        )
    }
}

/** 右栏关掉后的常驻条：一行摘要，任何时刻都能展开回去。 */
@Composable
fun PlanDock(
    line: ChatLine,
    running: Boolean,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    /** E-32：属于哪一轮/哪份计划；常驻条只有一行空间，拼在标题后面。 */
    caption: String = "",
) {
    val plan = line.plan
    val status = planStatus(plan, running)
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    val current = plan.firstOrNull { it.state == PlanStepState.Running }
        ?: plan.firstOrNull { it.state == PlanStepState.Pending }

    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(tokens.radius.control))
            // 同 PlanSidebar：常驻条也是背景块，不描边。
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(tokens.colors.panelTop, tokens.colors.panelBottom),
                ),
            )
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlanStepGlyph(if (current?.state == PlanStepState.Running) PlanStepState.Running else status.glyph())
        Spacer(Modifier.width(8.dp))
        // 标题是「计量」（1/3 · 第几轮），退成次级；真正要读的是右边那句当前步骤。
        Text(
            if (caption.isBlank()) "执行清单 " + settledCount(plan) + "/" + plan.size
            else "执行清单 " + settledCount(plan) + "/" + plan.size + " · " + caption,
            style = tokens.type.meta,
            fontFamily = FontFamily.Monospace,
            color = tokens.colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // 计量部分最多占 220dp：再长就截断，把宽度让给当前步骤那句话。
            modifier = Modifier.widthIn(max = 220.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            current?.text ?: status.label(),
            style = tokens.type.control,
            color = tokens.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.weight(1f))
        if (running) {
            // E-31：停止动作全站统一叫「停止生成」。
            ChromeActionChip(ChatCopy.stop, onClick = onStop, danger = true)
            Spacer(Modifier.width(6.dp))
        }
        ChromeActionChip("展开", onClick = onOpen)
    }
}

@Composable
private fun PlanSummaryRow(
    line: ChatLine,
    diffCount: Int,
    undoable: Boolean,
    undone: Boolean,
    modifier: Modifier,
) {
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    val plan = line.plan
    val counts = planOutcomeCounts(plan)
    // E-08：折叠摘要和页脚必须同一口径 —— 完成/失败/跳过分开算，不能把失败、跳过
    // 也写成「已完成」；没有 diff 时不提「可撤销」。
    val undoText = undoSummaryText(diffCount, undoable, undone)
    // 折叠摘要也是一块**功能组件**：白底 + 圆角，压在淡主题色的背景块上。
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.control))
            .background(tokens.colors.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlanStepGlyph(if (counts.failed > 0) PlanStepState.Failed else PlanStepState.Done)
            Spacer(Modifier.width(8.dp))
            Text(
                planOutcomeSummary(plan),
                style = tokens.type.control,
                fontWeight = FontWeight.Medium,
            )
            // E-15：耗时不在右栏重复播报 —— 时间/步数/耗时只由对话回合尾部那一行统一给出。
        }
        Spacer(Modifier.height(6.dp))
        // 一行副信息：受影响步骤数、撤销可用性。
        // 不再写「改动 N 处」——那个数是「步骤自报的影响」，和宿主实际 diff 不是一回事，
        // 两行并排会出现「改动 3 处」+「本轮没有改动」自相矛盾（评审 E-08）。
        // 也不写耗时：同一组数字一屏只出现一次（评审 E-15）。
        val parts = buildList {
            val impacted = plan.count { it.impact.isNotBlank() }
            if (impacted > 0) add("涉及 " + impacted + " 步")
            if (undoText != null) add(undoText)
        }
        if (parts.isNotEmpty()) {
            Text(
                parts.joinToString(" · "),
                style = tokens.type.meta,
                color = if (counts.failed > 0) extra.danger else tokens.colors.ink3,
            )
        }
    }
}

/** 清单里完成 / 失败 / 跳过分开统计；三档互不包含。 */
internal data class PlanOutcomeCounts(val done: Int, val failed: Int, val skipped: Int) {
    val settled: Int get() = done + failed + skipped
}

internal fun planOutcomeCounts(plan: List<PlanStep>): PlanOutcomeCounts = PlanOutcomeCounts(
    done = plan.count { it.state == PlanStepState.Done },
    failed = plan.count { it.state == PlanStepState.Failed },
    skipped = plan.count { it.state == PlanStepState.Skipped },
)

/** 折叠摘要里的统计口径：完成/失败/跳过分开说，不再把总数写成「已完成」。 */
internal fun planOutcomeSummary(plan: List<PlanStep>): String {
    val counts = planOutcomeCounts(plan)
    val parts = mutableListOf("已完成 " + counts.done + " 步")
    if (counts.failed > 0) parts += "失败 " + counts.failed + " 步"
    if (counts.skipped > 0) parts += "跳过 " + counts.skipped + " 步"
    return parts.joinToString(" · ")
}

/**
 * 摘要/页脚里「能不能撤销」的统一说法。
 *
 * 没有 diff（这一轮没改宿主状态）时返回 null —— 这时不该提「可撤销」，
 * 更不能和页脚「本轮没有改动」互相矛盾。
 */
internal fun undoSummaryText(diffCount: Int, undoable: Boolean, undone: Boolean = false): String? = when {
    diffCount <= 0 -> null
    // 撤销成功后右栏/摘要不该还说「不能安全撤销」：说已经撤销过。
    undone -> "已撤销"
    undoable -> "可撤销"
    else -> "不能安全撤销"
}

@Composable
private fun PlanStepRow(index: Int, step: PlanStep, last: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    val active = step.state == PlanStepState.Running
    val awaiting = step.state == PlanStepState.Awaiting
    // 正在跑的那一步是这一屏的重点：白底（其余行透明，落在背景块上）。
    val rowBg = when {
        active -> tokens.colors.surface
        awaiting -> tokens.colors.surface.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    val titleColor = when (step.state) {
        PlanStepState.Pending -> scheme.onSurfaceVariant.copy(alpha = 0.85f)
        PlanStepState.Running -> scheme.onSurface
        PlanStepState.Awaiting -> scheme.onSurface
        PlanStepState.Done -> scheme.onSurfaceVariant.copy(alpha = 0.75f)
        PlanStepState.Failed -> extra.danger
        PlanStepState.Skipped -> scheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .clip(RoundedCornerShape(tokens.radius.control))
                .background(rowBg)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
                PlanStepGlyph(step.state)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (index + 1).toString().padStart(2, '0'),
                        style = tokens.type.meta,
                        fontFamily = FontFamily.Monospace,
                        color = tokens.colors.ink3,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        step.text,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            textDecoration = if (step.state == PlanStepState.Done ||
                                step.state == PlanStepState.Skipped
                            ) {
                                TextDecoration.LineThrough
                            } else {
                                null
                            },
                        ),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    stepMeta(step, active),
                    style = tokens.type.meta,
                    fontFamily = FontFamily.Monospace,
                    color = if (step.state == PlanStepState.Failed) {
                        extra.danger
                    } else {
                        scheme.onSurfaceVariant.copy(alpha = 0.85f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 当前步展开：在做什么 / 会改动什么 / 能不能撤销 —— 三行，都是用户此刻最想问的。
        AnimatedVisibility(visible = active) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp, end = 12.dp)
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(tokens.radius.control))
                    .background(tokens.colors.surface)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    "这一步在做什么" + (if (step.tool.isNotBlank()) "：" + step.tool else ""),
                    style = tokens.type.caption.copy(fontSize = 11.5.sp),
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    "会改动：" + (step.impact.ifBlank { "未知（等它做完再看）" }),
                    style = tokens.type.caption.copy(fontSize = 11.5.sp),
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    if (step.undoable) "✓ 可撤销，随时能回退" else "· 提交后生效，不能撤销",
                    style = tokens.type.caption.copy(fontSize = 11.5.sp),
                    color = if (step.undoable) extra.accentText else scheme.onSurfaceVariant,
                )
            }
        }

        // 步骤之间不再画分隔线：靠行内边距和状态字形分隔（拒绝一切线）。
        if (!last) Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun PlanFooter(
    status: PlanStatus,
    running: Boolean,
    diffCount: Int,
    undoable: Boolean,
    undone: Boolean,
    onUndo: () -> Unit,
    onDiff: () -> Unit,
    onStop: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    Column {
        // 页脚不再画分隔线：留白就是分隔。
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                running -> {
                    ChromeActionChip(ChatCopy.stop, onClick = onStop, danger = true)
                }
                // E-08：有 diff 才谈撤销；但「能不能撤销」看运行时的固化判断，
                // 不能安全撤销时只给「看差异」，不写「可撤销」。
                diffCount > 0 -> {
                    if (undoable) {
                        ChromeActionChip("撤销这次改动", onClick = onUndo)
                        Spacer(Modifier.width(6.dp))
                    }
                    ChromeActionChip("看差异", onClick = onDiff)
                    if (undone) {
                        Text(
                            "已撤销这次改动",
                            style = tokens.type.meta,
                            fontFamily = FontFamily.Monospace,
                            color = extra.accentText,
                        )
                    } else if (!undoable) {
                        Text(
                            "改动不能安全撤销",
                            style = tokens.type.meta,
                            fontFamily = FontFamily.Monospace,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    Text(
                        // 说清范围：没有可回滚的界面改动，不等于这一轮什么都没干。
                        if (status == PlanStatus.Failed) "本轮有失败步骤" else "没有可回滚的界面改动",
                        style = tokens.type.meta,
                        fontFamily = FontFamily.Monospace,
                        color = if (status == PlanStatus.Failed) extra.danger else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanStepGlyph(state: PlanStepState) {
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        when (state) {
            PlanStepState.Pending -> Box(
                Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    // 未开始 = 一个凹下去的浅槽，不描边。
                    .background(tokens.colors.sunken),
            )
            PlanStepState.Awaiting -> Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(extra.warning.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(extra.warning),
                )
            }
            PlanStepState.Running -> {
                // 脉冲点而不是转圈：清单是「进度」，转圈是「等待」；转圈看久了会以为卡住。
                val pulse = rememberInfiniteTransition(label = "plan-pulse")
                val alpha by pulse.animateFloat(
                    initialValue = 0.35f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(700, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "plan-pulse-alpha",
                )
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(extra.warning.copy(alpha = alpha)),
                )
            }
            PlanStepState.Done -> Canvas(Modifier.size(14.dp)) {
                drawRoundRect(
                    color = extra.data,
                    size = Size(size.width, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.28f),
                )
                val s = size.minDimension
                val stroke = s * 0.16f
                drawLine(
                    color = Color.White,
                    start = Offset(s * 0.26f, s * 0.52f),
                    end = Offset(s * 0.44f, s * 0.70f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(s * 0.44f, s * 0.70f),
                    end = Offset(s * 0.76f, s * 0.32f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            PlanStepState.Failed -> Canvas(Modifier.size(14.dp)) {
                drawRoundRect(
                    color = extra.danger,
                    size = Size(size.width, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.28f),
                )
                val s = size.minDimension
                val stroke = s * 0.15f
                drawLine(
                    color = Color.White,
                    start = Offset(s * 0.32f, s * 0.32f),
                    end = Offset(s * 0.68f, s * 0.68f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(s * 0.68f, s * 0.32f),
                    end = Offset(s * 0.32f, s * 0.68f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            PlanStepState.Skipped -> Canvas(Modifier.size(14.dp)) {
                drawRoundRect(
                    color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    size = Size(size.width, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.28f),
                    style = Stroke(
                        width = 1.2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 2.5f)),
                    ),
                )
                drawLine(
                    color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                    start = Offset(size.width * 0.3f, size.height * 0.5f),
                    end = Offset(size.width * 0.7f, size.height * 0.5f),
                    strokeWidth = 1.2f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private enum class PlanStatus { Waiting, Awaiting, Running, Done, Failed }

private fun PlanStatus.glyph(): PlanStepState = when (this) {
    PlanStatus.Waiting -> PlanStepState.Pending
    PlanStatus.Awaiting -> PlanStepState.Awaiting
    PlanStatus.Running -> PlanStepState.Running
    PlanStatus.Done -> PlanStepState.Done
    PlanStatus.Failed -> PlanStepState.Failed
}

private fun PlanStatus.label(): String = when (this) {
    PlanStatus.Waiting -> "等它开始"
    PlanStatus.Awaiting -> "等待你确认"
    PlanStatus.Running -> "正在执行"
    PlanStatus.Done -> "已完成"
    PlanStatus.Failed -> "有失败步骤"
}

private fun settledCount(plan: List<PlanStep>): Int = plan.count {
    it.state == PlanStepState.Done || it.state == PlanStepState.Failed || it.state == PlanStepState.Skipped
}

private fun planStatus(plan: List<PlanStep>, running: Boolean): PlanStatus {
    if (plan.isEmpty()) return PlanStatus.Waiting
    val failed = plan.any { it.state == PlanStepState.Failed }
    val allSettled = plan.all {
        it.state == PlanStepState.Done || it.state == PlanStepState.Failed || it.state == PlanStepState.Skipped
    }
    return when {
        allSettled -> if (failed) PlanStatus.Failed else PlanStatus.Done
        plan.any { it.state == PlanStepState.Awaiting } -> PlanStatus.Awaiting
        running || plan.any { it.state == PlanStepState.Running } -> PlanStatus.Running
        else -> PlanStatus.Waiting
    }
}

private fun stepMeta(step: PlanStep, active: Boolean): String = when (step.state) {
    PlanStepState.Done -> "完成" + if (step.ms > 0) " · " + durationText(step.ms) else ""
    // E-10：写按钮真名（宿主摆的是「开始下一步」，不是「继续」）。
    PlanStepState.Awaiting -> "等待确认 · 点「" + PlanWorkflow.ADVANCE_LABEL + "」进入下一段"
    PlanStepState.Running -> "正在执行" + if (step.ms > 0) " · " + durationText(step.ms) else ""
    PlanStepState.Failed -> "失败" + if (step.note.isNotBlank()) " · " + step.note else ""
    PlanStepState.Skipped -> "跳过" + if (step.note.isNotBlank()) " · " + step.note else ""
    PlanStepState.Pending -> if (active) "开始" else "等待"
}

private fun durationText(ms: Long): String = when {
    ms <= 0 -> ""
    ms < 1000 -> String.format("%.2fs", ms / 1000.0)
    ms < 60_000 -> String.format("%.1fs", ms / 1000.0)
    else -> String.format("%.1fmin", ms / 60_000.0)
}
