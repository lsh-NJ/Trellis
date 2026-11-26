package dev.trellis.app.desktop

import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreePlanId

/**
 * 新计划模块的计时目标。
 *
 * 旧计划节点计时要靠 occurrence + session；新模块没有 session 表，计时结束直接写一条
 * TreeWorkLog。节点为空表示计到整份计划。
 */
internal data class TreeTimerTarget(
    val planId: TreePlanId,
    val node: PlanNodeRef?,
    val title: String,
)
