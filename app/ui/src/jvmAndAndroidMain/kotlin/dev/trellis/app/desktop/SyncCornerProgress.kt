package dev.trellis.app.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.sync.SyncProgress
import dev.trellis.sync.SyncReport
import kotlinx.coroutines.delay

/**
 * **手动同步**的角落阶段卡片（贴角落、有边框、无阴影）。
 *
 * - 只响应用户手动触发（设置页“立即同步”/重试/重置后重传/手机“立即同步”）；
 * - 进行中按数据域分阶段推进：进度条填充与“同步中 3/13 · 活动专注”都来自同步引擎的
 *   真实阶段回调；
 * - 同步完成后进度补满，短暂显示 “已更新 N 项 / 已同步 N 项 / 同步失败”，约 2–3 秒后自动收起；
 * - 不用多层浮起阴影（手机上会叠影），只用平面底 + 细边。
 */
@Composable
internal fun SyncCornerProgress(runtime: AppRuntime, modifier: Modifier = Modifier) {
    var running by remember { mutableStateOf(false) }
    var finishedLabel by remember { mutableStateOf<String?>(null) }
    var lastReport by remember { mutableStateOf(runtime.syncReport) }

    LaunchedEffect(runtime.syncRunning) {
        if (runtime.syncRunning) {
            // 自动同步走另一套无感样式，这里不露面。
            if (!runtime.syncManual) {
                running = false
                finishedLabel = null
                return@LaunchedEffect
            }
            finishedLabel = null
            delay(180)
            if (runtime.syncRunning && runtime.syncManual) running = true
        } else {
            running = false
            if (!runtime.syncManual) return@LaunchedEffect
            val report = runtime.syncReport
            if (report == null || report === lastReport) {
                finishedLabel = null
            } else {
                lastReport = report
                val text = syncCornerLabel(report)
                finishedLabel = text
                if (text != null) {
                    val stayMs = if (report.pulled + report.conflicts > 0) 3200L else 2000L
                    delay(stayMs)
                    if (!runtime.syncRunning && runtime.syncManual) finishedLabel = null
                }
            }
        }
    }

    val progress = runtime.syncProgress
    val isRunning = running && runtime.syncManual
    val visible = isRunning || finishedLabel != null
    val text = if (isRunning) syncProgressText(progress) else finishedLabel.orEmpty()
    val targetFraction = if (isRunning) syncProgressFraction(progress) else 1f
    val fraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 240),
        label = "syncCornerFill",
    )
    val stages = if (isRunning) progress?.total ?: 0 else 0

    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.card)
    val trackShape = RoundedCornerShape(tokens.radius.micro)
    val trackColor = tokens.colors.sunken

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(240)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .width(188.dp)
                .clip(shape)
                .background(tokens.colors.surfaceRaised)
                .border(1.dp, tokens.colors.rule, shape)
                .padding(horizontal = tokens.space.m, vertical = tokens.space.s),
        ) {
            Text(
                text = text,
                style = tokens.type.meta,
                color = tokens.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(trackShape)
                    .background(trackColor),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawStageBar(fraction, stages, tokens.colors.accent, trackColor)
                }
            }
        }
    }
}

/**
 * **自动同步**的无感提示：贴在窗口/页面边缘的一条很细的进度条 + 一行很小的字。
 *
 * - 后台同步超过约 0.45 秒才出现，无卡片底、无阴影；
 * - 进行中显示“同步中 3/13 · 活动专注”（很小、次级墨色）和阶段进度；
 * - 结束后只有真正拉到了远端更新才短暂显示“已更新 N 项”，约 2.4 秒后消失；
 * - 没有变化、只有本地上传、或失败时自动同步不打扰（错误仍在设置页的多端同步里看）。
 */
@Composable
internal fun AutoSyncEdgeProgress(runtime: AppRuntime, modifier: Modifier = Modifier) {
    var running by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var lastReport by remember { mutableStateOf(runtime.syncReport) }

    LaunchedEffect(runtime.syncRunning) {
        if (runtime.syncRunning) {
            if (runtime.syncManual) {
                running = false
                hint = null
                return@LaunchedEffect
            }
            hint = null
            delay(450)
            if (runtime.syncRunning && !runtime.syncManual) running = true
        } else {
            running = false
            if (runtime.syncManual) return@LaunchedEffect
            val report = runtime.syncReport
            if (report == null || report === lastReport) {
                hint = null
            } else {
                lastReport = report
                val text = syncAutoCornerLabel(report)
                hint = text
                if (text != null) {
                    delay(2400)
                    if (!runtime.syncRunning && !runtime.syncManual) hint = null
                }
            }
        }
    }

    val progress = runtime.syncProgress
    val isRunning = running && !runtime.syncManual
    val visible = isRunning || hint != null
    val text = if (isRunning) syncProgressText(progress) else hint.orEmpty()
    val targetFraction = if (isRunning) syncProgressFraction(progress) else 1f
    val fraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 240),
        label = "autoSyncEdgeFill",
    )
    val stages = if (isRunning) progress?.total ?: 0 else 0
    val tokens = LocalTrellisTokens.current
    val trackShape = RoundedCornerShape(tokens.radius.micro)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(320)),
        modifier = modifier,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(2.dp)
                    .clip(trackShape)
                    .background(tokens.colors.sunken.copy(alpha = 0.7f)),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawStageBar(fraction, stages, tokens.colors.accent.copy(alpha = 0.8f), tokens.colors.sunken)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = text,
                style = tokens.type.caption,
                color = tokens.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStageBar(
    fraction: Float,
    stages: Int,
    fillColor: androidx.compose.ui.graphics.Color,
    trackColor: androidx.compose.ui.graphics.Color,
) {
    val filled = size.width * fraction.coerceIn(0f, 1f)
    if (filled > 0f) {
        drawRoundRect(
            color = fillColor,
            topLeft = Offset.Zero,
            size = Size(filled, size.height),
            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
        )
    }
    // 阶段分隔：按数据域数量切成小段，能看出总共有几段、现在走到哪一段。
    if (stages in 2..16) {
        val gap = 1.5.dp.toPx()
        for (index in 1 until stages) {
            val x = size.width * index / stages
            drawRect(
                color = trackColor,
                topLeft = Offset(x - gap / 2f, 0f),
                size = Size(gap, size.height),
            )
        }
    }
}

/** 手动同步结束后角落里的那一句；没有值得提示的变化就返回 null（整块不出现）。 */
internal fun syncCornerLabel(report: SyncReport): String? {
    if (!report.ok) return "同步失败"
    val updates = report.pulled + report.conflicts
    if (updates > 0) return "已更新 $updates 项"
    if (report.pushed > 0) return "已同步 ${report.pushed} 项"
    return null
}

/** 自动同步结束后的极小提示：只在拉到远端更新/处理冲突时出现，其它情况保持无感。 */
internal fun syncAutoCornerLabel(report: SyncReport): String? {
    if (!report.ok) return null
    val updates = report.pulled + report.conflicts
    return if (updates > 0) "已更新 $updates 项" else null
}

/** 数据域 id → 阶段名（角落进度条文案用）。 */
internal fun syncProgressDomainLabel(domainId: String?): String = when (domainId) {
    "notes" -> "笔记"
    "plan-docs" -> "计划文档"
    "plans-tree" -> "计划与待办"
    "plans-files" -> "计划颜色"
    "activity-focus" -> "专注记录"
    "activity-taxonomy" -> "活动分类"
    "activity-attribution" -> "任务归因"
    "concepts" -> "概念库"
    "knowledge-graph" -> "知识网络"
    "prefs" -> "共享偏好"
    "steward-memory" -> "管家记忆"
    "exam-attempts" -> "练习作答"
    "check-ins" -> "打卡"
    else -> domainId.orEmpty()
}

/** 进行中的阶段文案：阶段序号 + 当前数据域。 */
internal fun syncProgressText(progress: SyncProgress?): String {
    if (progress == null || progress.total <= 0) return "同步中…"
    val total = progress.total
    val completed = progress.completed.coerceIn(0, total)
    val domain = syncProgressDomainLabel(progress.domainId)
    return if (progress.domainId != null && domain.isNotBlank()) {
        "同步中 ${(completed + 1).coerceAtMost(total)}/$total · $domain"
    } else {
        "同步中 $completed/$total"
    }
}

/** 进行中的进度条填充：已完成的域算整段，当前域算半段，避免刚进入某域时进度不动。 */
internal fun syncProgressFraction(progress: SyncProgress?): Float {
    if (progress == null || progress.total <= 0) return 0f
    val inFlight = if (progress.domainId != null) 0.5f else 0f
    return ((progress.completed + inFlight) / progress.total).coerceIn(0f, 1f)
}
