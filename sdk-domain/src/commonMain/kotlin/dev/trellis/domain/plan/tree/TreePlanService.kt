package dev.trellis.domain.plan.tree

/**
 * 「计划 → 主题 → 行动」模块的领域服务。
 *
 * 约定：
 * - 计划没有完成状态；归档是唯一终态，归档后所有写操作都失败。
 * - 主题可以嵌套，行动是叶子；行动完成不改变主题/计划状态。
 * - 所有时间都是 epoch 毫秒；模块不知道时区与「今天」。
 * - 实现必须在一个事务里完成校验 + 写入。
 */
interface TreePlanService : AutoCloseable {

    override fun close() {}

    suspend fun createPlan(title: String, goal: String = ""): TreePlan

    suspend fun plans(includeArchived: Boolean = false): List<TreePlanSummary>

    suspend fun plan(planId: TreePlanId): TreePlan?

    suspend fun snapshot(planId: TreePlanId): TreePlanSnapshot?

    suspend fun updatePlan(planId: TreePlanId, title: String, goal: String)

    suspend fun setPlanArchived(planId: TreePlanId, archived: Boolean)

    /** 删除计划连同其全部主题/行动/里程碑/工作记录。 */
    suspend fun deletePlan(planId: TreePlanId)

    suspend fun createTheme(planId: TreePlanId, parentThemeId: TreeThemeId?, title: String): TreeTheme

    suspend fun renameTheme(themeId: TreeThemeId, title: String)

    /** 移动主题；会拒绝移动到自身或自己的子树下（防环）。 */
    suspend fun moveTheme(themeId: TreeThemeId, parentThemeId: TreeThemeId?)

    /** cascade=false 时主题下有子主题或行动会拒绝；cascade=true 整棵子树删除。 */
    suspend fun deleteTheme(themeId: TreeThemeId, cascade: Boolean = false)

    suspend fun createAction(planId: TreePlanId, themeId: TreeThemeId?, title: String): TreeAction

    suspend fun renameAction(actionId: TreeActionId, title: String)

    suspend fun setActionDone(actionId: TreeActionId, done: Boolean)

    suspend fun deleteAction(actionId: TreeActionId)

    suspend fun createMilestone(planId: TreePlanId, node: PlanNodeRef? = null, title: String): TreeMilestone

    suspend fun renameMilestone(milestoneId: TreeMilestoneId, title: String)

    suspend fun setMilestoneDone(milestoneId: TreeMilestoneId, done: Boolean)

    suspend fun deleteMilestone(milestoneId: TreeMilestoneId)

    /** node 为空表示记到计划整份；传了主题/行动则必须属于 planId 且未被删除。 */
    suspend fun addWorkLog(
        planId: TreePlanId,
        node: PlanNodeRef?,
        minutes: Int,
        source: TreeWorkSource,
        note: String = "",
    ): TreeWorkLog

    suspend fun deleteWorkLog(workLogId: TreeWorkLogId)

    /**
     * 在 [day] 给节点打一次卡（node 为空 = 计划根）。
     *
     * 幂等：同一天同一节点已有记录时直接返回那一条，不报错、不产生第二条。
     * 打卡只表示「这天在场」，不改变行动/主题/计划的完成状态。
     */
    suspend fun checkIn(
        planId: TreePlanId,
        node: PlanNodeRef? = null,
        day: Int,
        source: TreeCheckInSource = TreeCheckInSource.MANUAL,
        note: String = "",
    ): TreeCheckIn

    /** 撤销 [day] 的手动打卡；返回是否真的删掉了一条。 */
    suspend fun removeCheckIn(
        planId: TreePlanId,
        node: PlanNodeRef? = null,
        day: Int,
    ): Boolean
}
