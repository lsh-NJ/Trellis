package dev.trellis.domain.plan.tree

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class TreePlanId(val value: String) {
    override fun toString(): String = value
}

@JvmInline
@Serializable
value class TreeThemeId(val value: String) {
    override fun toString(): String = value
}

@JvmInline
@Serializable
value class TreeActionId(val value: String) {
    override fun toString(): String = value
}

@JvmInline
@Serializable
value class TreeMilestoneId(val value: String) {
    override fun toString(): String = value
}

@JvmInline
@Serializable
value class TreeWorkLogId(val value: String) {
    override fun toString(): String = value
}

@JvmInline
@Serializable
value class TreeCheckInId(val value: String) {
    override fun toString(): String = value
}

/**
 * 「主题 + 行动」计划本身。
 *
 * 计划没有完成状态，也不能设目标日期；结束时只有归档。
 * 计划根也可以直接承载行动，所以不强制先建主题。
 */
@Serializable
data class TreePlan(
    val id: TreePlanId,
    val title: String,
    val goal: String = "",
    val createdAt: Long,
    val archivedAt: Long? = null,
) {
    val isArchived: Boolean get() = archivedAt != null
}

/** 主题是文件夹：可以有子主题，也可以放行动；主题自己永远没有完成状态。 */
@Serializable
data class TreeTheme(
    val id: TreeThemeId,
    val planId: TreePlanId,
    val parentId: TreeThemeId? = null,
    val title: String,
    val sortOrder: Int,
    val createdAt: Long,
)

/** 行动是叶子，也是待办；完成只是行动自己的状态。 */
@Serializable
data class TreeAction(
    val id: TreeActionId,
    val planId: TreePlanId,
    val themeId: TreeThemeId? = null,
    val title: String,
    val done: Boolean = false,
    val createdAt: Long,
    val doneAt: Long? = null,
    val sortOrder: Int,
)

/** 里程碑取代阶段：只勾选，不设日期，不驱动计划状态。 */
@Serializable
data class TreeMilestone(
    val id: TreeMilestoneId,
    val planId: TreePlanId,
    val node: PlanNodeRef? = null,
    val title: String,
    val done: Boolean = false,
    val createdAt: Long,
    val doneAt: Long? = null,
    val sortOrder: Int,
)

@Serializable
enum class TreeWorkSource {
    TIMER,
    MANUAL,
    SYSTEM,
}

/**
 * 一条工作记录。它是「时间只负责记录投入」的落点：
 * 不改变计划/主题/行动完成状态，也不要求先有行动。
 */
@Serializable
data class TreeWorkLog(
    val id: TreeWorkLogId,
    val planId: TreePlanId,
    val node: PlanNodeRef? = null,
    val minutes: Int,
    val loggedAt: Long,
    val source: TreeWorkSource,
    val note: String = "",
)

@Serializable
enum class PlanNodeKind {
    PLAN,
    THEME,
    ACTION,
}

/** 计划内节点引用；计划根节点 id 就是 planId。 */
@Serializable
data class PlanNodeRef(
    val kind: PlanNodeKind,
    val id: String,
)

/** 打卡来源：手动点的，还是导入/补录的。自动在场由工作记录与行动完成另算，不落这张表。 */
@Serializable
enum class TreeCheckInSource {
    MANUAL,
    IMPORT,
}

/**
 * 一天的一条「在场」记录。
 *
 * 只存手动打卡；计划/主题/行动哪一天有工作记录、有行动完成，由读取侧和打卡日求并集。
 * [day] 是 epoch day（设备时区的 LocalDate.toEpochDay），模块自己不取「今天」。
 * 同一个节点同一天最多一条（唯一键由存储层保证）。
 */
@Serializable
data class TreeCheckIn(
    val id: TreeCheckInId,
    val planId: TreePlanId,
    val node: PlanNodeRef,
    val day: Int,
    val source: TreeCheckInSource = TreeCheckInSource.MANUAL,
    val note: String = "",
    val createdAt: Long,
)

@Serializable
data class TreePlanSummary(
    val plan: TreePlan,
    val themeCount: Int,
    val actionCount: Int,
    val doneActionCount: Int,
    val milestoneCount: Int,
    val doneMilestoneCount: Int,
    val loggedMinutes: Int,
)

/** 页面一次读取所需的完整快照；排序由存储层保证。 */
@Serializable
data class TreePlanSnapshot(
    val plan: TreePlan,
    val themes: List<TreeTheme>,
    val actions: List<TreeAction>,
    val milestones: List<TreeMilestone>,
    val workLogs: List<TreeWorkLog>,
    val checkIns: List<TreeCheckIn> = emptyList(),
    val summary: TreePlanSummary,
)

/** 结构或状态不允许时的统一异常；UI 直接展示 message。 */
class PlanTreeException(message: String) : IllegalArgumentException(message)
