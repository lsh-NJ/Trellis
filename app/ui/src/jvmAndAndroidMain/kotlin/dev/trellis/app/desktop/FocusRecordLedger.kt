package dev.trellis.app.desktop

import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreeWorkLog
import kotlin.math.abs

internal data class FocusRecordTarget(
    val planId: TreePlanId,
    val node: PlanNodeRef,
    val title: String,
    val subtitle: String,
)

internal fun TreePlanSnapshot.manualFocusTarget(node: PlanNodeRef, allowArchived: Boolean = false): FocusRecordTarget? {
    if (plan.isArchived && !allowArchived) return null
    val title = when (node.kind) {
        PlanNodeKind.THEME -> themes.firstOrNull { it.id.value == node.id }?.title
        PlanNodeKind.ACTION -> actions.firstOrNull { it.id.value == node.id }?.title
        PlanNodeKind.PLAN -> plan.title.takeIf { node.id == plan.id.value }
    } ?: return null
    return FocusRecordTarget(plan.id, node, title, treeNodePath(node, this))
}

internal data class FocusRecordBranch(val target: FocusRecordTarget, val children: List<FocusRecordBranch> = emptyList()) {
    fun pathTo(target: FocusRecordTarget): List<PlanNodeRef> {
        if (this.target.planId != target.planId) return emptyList()
        if (this.target.node == target.node) return listOf(this.target.node)
        val childPath = children.firstNotNullOfOrNull { it.pathTo(target).takeIf { path -> path.isNotEmpty() } }
        return if (childPath == null) emptyList() else listOf(this.target.node) + childPath
    }
}

internal fun TreePlanSnapshot.manualFocusTree(): FocusRecordBranch? {
    val root = manualFocusTarget(PlanNodeRef(PlanNodeKind.PLAN, plan.id.value)) ?: return null
    val childThemes = themes.groupBy { it.parentId }
    val childActions = actions.groupBy { it.themeId }
    fun branches(parent: TreeThemeId?): List<FocusRecordBranch> = buildList {
        childThemes[parent].orEmpty().forEach { theme ->
            val target = checkNotNull(manualFocusTarget(PlanNodeRef(PlanNodeKind.THEME, theme.id.value)))
            add(FocusRecordBranch(target, branches(theme.id)))
        }
        childActions[parent].orEmpty().forEach { action ->
            val target = checkNotNull(manualFocusTarget(PlanNodeRef(PlanNodeKind.ACTION, action.id.value)))
            add(FocusRecordBranch(target))
        }
    }
    return FocusRecordBranch(root, branches(null))
}

internal fun focusWorkLogId(sessionId: String): String = "wlg_focus_" + sessionId

internal fun treeFocusRef(planId: String, node: PlanNodeRef?): String =
    "tree:$planId/" + (node?.let { "${it.kind.name.lowercase()}:${it.id}" } ?: "")

internal fun FocusSession.treeFocusNode(): PlanNodeRef? {
    val target = taskRef.removePrefix("tree:$planId/")
    val kind = PlanNodeKind.entries.firstOrNull { target.startsWith(it.name.lowercase() + ":") } ?: return null
    return PlanNodeRef(kind, target.substringAfter(':'))
}

internal fun FocusSession.focusDurationMs(): Long = intervals.sumOf { checkNotNull(it.toMs) - it.fromMs }

internal fun FocusSession.focusMinutes(): Int =
    ((focusDurationMs() + 59_999L) / 60_000L)
        .coerceIn(1, Int.MAX_VALUE.toLong()).toInt()

internal fun TreeWorkLog.asFocusRecord(snapshot: TreePlanSnapshot): FocusSession {
    val target = node
    val title = when (target?.kind) {
        PlanNodeKind.THEME -> snapshot.themes.firstOrNull { it.id.value == target.id }?.title
        PlanNodeKind.ACTION -> snapshot.actions.firstOrNull { it.id.value == target.id }?.title
        else -> null
    } ?: snapshot.plan.title
    return FocusSession(
        id = id.value,
        taskRef = treeFocusRef(planId.value, node),
        title = title,
        subtitle = if (title == snapshot.plan.title) "" else snapshot.plan.title,
        planId = planId.value,
        intervals = listOf(FocusInterval(loggedAt - minutes * 60_000L, loggedAt)),
        lastSeenMs = loggedAt,
        status = "estimated",
        note = note,
        workLogId = id.value,
    )
}

/** 老桌面计时的计划行没有关联 ID。只有同一目标、近乎同时结束且时长相符才认作一条记录。 */
internal fun TreeWorkLog.matchesUnlinkedFocus(session: FocusSession): Boolean =
    session.workLogId == null && session.taskRef == treeFocusRef(planId.value, node) &&
        session.status == "closed" && source == dev.trellis.domain.plan.tree.TreeWorkSource.TIMER &&
        abs(loggedAt - (session.intervals.last().toMs ?: Long.MIN_VALUE / 2)) <= 2_000 &&
        abs(minutes - session.focusMinutes()) <= 1
