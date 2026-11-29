package dev.trellis.feature.plan.tree

import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.PlanTreeException
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreeActionId
import dev.trellis.domain.plan.tree.TreeCheckIn
import dev.trellis.domain.plan.tree.TreeCheckInId
import dev.trellis.domain.plan.tree.TreeCheckInSource
import dev.trellis.domain.plan.tree.TreeMilestone
import dev.trellis.domain.plan.tree.TreeMilestoneId
import dev.trellis.domain.plan.tree.TreePlan
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanService
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreePlanSummary
import dev.trellis.domain.plan.tree.TreeTheme
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreeWorkLog
import dev.trellis.domain.plan.tree.TreeWorkLogId
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.nio.file.Path
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID

/** 桌面/安卓共用的 SQLite 实现。 */
fun openSqliteTreePlanService(
    databasePath: Path,
    nowMs: () -> Long,
): TreePlanService = SqliteTreePlanService(TreePlanDatabase.open(databasePath), nowMs)

/** 测试用内存库。 */
fun inMemoryTreePlanService(nowMs: () -> Long): TreePlanService =
    SqliteTreePlanService(TreePlanDatabase.inMemory(), nowMs)

internal class SqliteTreePlanService(
    private val database: TreePlanDatabase,
    private val nowMs: () -> Long,
) : TreePlanService {

    private val lock = Any()

    override suspend fun createPlan(title: String, goal: String): TreePlan = write { c ->
        val now = nowMs()
        val plan = TreePlan(
            id = TreePlanId(newId("pln_")),
            title = cleanTitle(title),
            goal = cleanGoal(goal),
            createdAt = now,
        )
        c.prepareStatement(
            "INSERT INTO plan(id, title, goal, created_at, archived_at) VALUES (?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, plan.id.value)
            ps.setString(2, plan.title)
            ps.setString(3, plan.goal)
            ps.setLong(4, plan.createdAt)
            ps.setNull(5, java.sql.Types.INTEGER)
            ps.executeUpdate()
        }
        plan
    }

    override suspend fun plans(includeArchived: Boolean): List<TreePlanSummary> = read { c ->
        val where = if (includeArchived) "" else "WHERE archived_at IS NULL"
        c.prepareStatement(
            "SELECT * FROM plan $where ORDER BY CASE WHEN archived_at IS NULL THEN 0 ELSE 1 END, created_at DESC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreePlanSummary>()
                while (rs.next()) {
                    val plan = rs.toPlan()
                    out += summary(c, plan)
                }
                out
            }
        }
    }

    override suspend fun plan(planId: TreePlanId): TreePlan? = read { c -> queryPlan(c, planId) }

    override suspend fun snapshot(planId: TreePlanId): TreePlanSnapshot? = read { c ->
        val plan = queryPlan(c, planId)
        if (plan == null) {
            null
        } else {
            val themes = queryThemes(c, planId)
            val actions = queryActions(c, planId)
            val milestones = queryMilestones(c, planId)
            val workLogs = queryWorkLogs(c, planId)
            TreePlanSnapshot(
                plan = plan,
                themes = themes,
                actions = actions,
                milestones = milestones,
                workLogs = workLogs,
                checkIns = queryCheckIns(c, planId),
                summary = summary(c, plan),
            )
        }
    }

    override suspend fun updatePlan(planId: TreePlanId, title: String, goal: String) = writeUnit { c ->
        requirePlan(c, planId)
        c.prepareStatement("UPDATE plan SET title = ?, goal = ? WHERE id = ?").use { ps ->
            ps.setString(1, cleanTitle(title))
            ps.setString(2, cleanGoal(goal))
            ps.setString(3, planId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun setPlanArchived(planId: TreePlanId, archived: Boolean) = writeUnit { c ->
        val plan = queryPlan(c, planId) ?: throw PlanTreeException("计划不存在")
        val archivedAt = if (archived) (plan.archivedAt ?: nowMs()) else null
        c.prepareStatement("UPDATE plan SET archived_at = ? WHERE id = ?").use { ps ->
            if (archivedAt == null) ps.setNull(1, java.sql.Types.INTEGER) else ps.setLong(1, archivedAt)
            ps.setString(2, planId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun deletePlan(planId: TreePlanId) = writeUnit { c ->
        queryPlan(c, planId) ?: throw PlanTreeException("计划不存在")
        c.prepareStatement("DELETE FROM plan WHERE id = ?").use { ps ->
            ps.setString(1, planId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun createTheme(
        planId: TreePlanId,
        parentThemeId: TreeThemeId?,
        title: String,
    ): TreeTheme = write { c ->
        requirePlan(c, planId)
        val parent = parentThemeId?.let { requireThemeInPlan(c, it, planId) }
        val now = nowMs()
        val theme = TreeTheme(
            id = TreeThemeId(newId("thm_")),
            planId = planId,
            parentId = parent?.id,
            title = cleanTitle(title),
            sortOrder = nextThemeSort(c, planId, parent?.id),
            createdAt = now,
        )
        c.prepareStatement(
            "INSERT INTO plan_theme(id, plan_id, parent_id, title, sort_order, created_at) VALUES (?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, theme.id.value)
            ps.setString(2, planId.value)
            if (parent == null) ps.setNull(3, java.sql.Types.VARCHAR) else ps.setString(3, parent.id.value)
            ps.setString(4, theme.title)
            ps.setInt(5, theme.sortOrder)
            ps.setLong(6, theme.createdAt)
            ps.executeUpdate()
        }
        theme
    }

    override suspend fun renameTheme(themeId: TreeThemeId, title: String) = writeUnit { c ->
        val theme = requireTheme(c, themeId)
        requirePlan(c, theme.planId)
        c.prepareStatement("UPDATE plan_theme SET title = ? WHERE id = ?").use { ps ->
            ps.setString(1, cleanTitle(title))
            ps.setString(2, themeId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun moveTheme(themeId: TreeThemeId, parentThemeId: TreeThemeId?) = writeUnit { c ->
        val theme = requireTheme(c, themeId)
        requirePlan(c, theme.planId)
        val parent = parentThemeId?.let { requireThemeInPlan(c, it, theme.planId) }
        if (parent != null) {
            var cursor: TreeTheme? = parent
            while (cursor != null) {
                if (cursor.id == themeId) throw PlanTreeException("不能把主题移动到自己的子树里")
                cursor = cursor.parentId?.let { queryTheme(c, it) }
            }
        }
        c.prepareStatement("UPDATE plan_theme SET parent_id = ?, sort_order = ? WHERE id = ?").use { ps ->
            if (parent == null) ps.setNull(1, java.sql.Types.VARCHAR) else ps.setString(1, parent.id.value)
            ps.setInt(2, nextThemeSort(c, theme.planId, parent?.id))
            ps.setString(3, themeId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun deleteTheme(themeId: TreeThemeId, cascade: Boolean) = writeUnit { c ->
        val theme = requireTheme(c, themeId)
        requirePlan(c, theme.planId)
        val childThemes = queryChildThemes(c, theme.planId, themeId)
        val childActions = queryActions(c, theme.planId, themeId)
        if (!cascade && (childThemes.isNotEmpty() || childActions.isNotEmpty())) {
            throw PlanTreeException("主题里还有内容；先移走或选择整棵删除")
        }
        val themeIds = mutableSetOf(themeId.value)
        val actionIds = mutableSetOf<String>()
        if (cascade) {
            val queue = ArrayDeque<String>()
            queue.add(themeId.value)
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                for (child in queryChildThemes(c, theme.planId, TreeThemeId(id))) {
                    themeIds += child.id.value
                    queue.add(child.id.value)
                }
                for (action in queryActions(c, theme.planId, TreeThemeId(id))) actionIds += action.id.value
            }
            clearTargets(c, theme.planId, PlanNodeKind.THEME, themeIds)
            clearTargets(c, theme.planId, PlanNodeKind.ACTION, actionIds)
        } else {
            clearTargets(c, theme.planId, PlanNodeKind.THEME, setOf(themeId.value))
        }
        c.prepareStatement("DELETE FROM plan_theme WHERE id = ?").use { ps ->
            ps.setString(1, themeId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun createAction(
        planId: TreePlanId,
        themeId: TreeThemeId?,
        title: String,
    ): TreeAction = write { c ->
        requirePlan(c, planId)
        themeId?.let { requireThemeInPlan(c, it, planId) }
        val action = TreeAction(
            id = TreeActionId(newId("act_")),
            planId = planId,
            themeId = themeId,
            title = cleanTitle(title),
            createdAt = nowMs(),
            sortOrder = nextActionSort(c, planId, themeId),
        )
        c.prepareStatement(
            "INSERT INTO plan_action(id, plan_id, theme_id, title, done, created_at, done_at, sort_order) " +
                "VALUES (?, ?, ?, ?, 0, ?, NULL, ?)",
        ).use { ps ->
            ps.setString(1, action.id.value)
            ps.setString(2, planId.value)
            if (themeId == null) ps.setNull(3, java.sql.Types.VARCHAR) else ps.setString(3, themeId.value)
            ps.setString(4, action.title)
            ps.setLong(5, action.createdAt)
            ps.setInt(6, action.sortOrder)
            ps.executeUpdate()
        }
        action
    }

    override suspend fun renameAction(actionId: TreeActionId, title: String) = writeUnit { c ->
        val action = requireAction(c, actionId)
        requirePlan(c, action.planId)
        c.prepareStatement("UPDATE plan_action SET title = ? WHERE id = ?").use { ps ->
            ps.setString(1, cleanTitle(title))
            ps.setString(2, actionId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun setActionDone(actionId: TreeActionId, done: Boolean) = writeUnit { c ->
        val action = requireAction(c, actionId)
        requirePlan(c, action.planId)
        val doneAt = if (done) (action.doneAt ?: nowMs()) else null
        c.prepareStatement("UPDATE plan_action SET done = ?, done_at = ? WHERE id = ?").use { ps ->
            ps.setInt(1, if (done) 1 else 0)
            if (doneAt == null) ps.setNull(2, java.sql.Types.INTEGER) else ps.setLong(2, doneAt)
            ps.setString(3, actionId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun deleteAction(actionId: TreeActionId) = writeUnit { c ->
        val action = requireAction(c, actionId)
        requirePlan(c, action.planId)
        clearTargets(c, action.planId, PlanNodeKind.ACTION, setOf(actionId.value))
        c.prepareStatement("DELETE FROM plan_action WHERE id = ?").use { ps ->
            ps.setString(1, actionId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun createMilestone(
        planId: TreePlanId,
        node: PlanNodeRef?,
        title: String,
    ): TreeMilestone = write { c ->
        requirePlan(c, planId)
        node?.let { requireNode(c, planId, it) }
        val milestone = TreeMilestone(
            id = TreeMilestoneId(newId("mst_")),
            planId = planId,
            node = node,
            title = cleanTitle(title),
            createdAt = nowMs(),
            sortOrder = nextMilestoneSort(c, planId),
        )
        c.prepareStatement(
            "INSERT INTO plan_milestone(id, plan_id, target_kind, target_id, title, done, created_at, done_at, sort_order) " +
                "VALUES (?, ?, ?, ?, ?, 0, ?, NULL, ?)",
        ).use { ps ->
            ps.setString(1, milestone.id.value)
            ps.setString(2, planId.value)
            if (node == null) {
                ps.setNull(3, java.sql.Types.VARCHAR)
                ps.setNull(4, java.sql.Types.VARCHAR)
            } else {
                ps.setString(3, node.kind.name)
                ps.setString(4, node.id)
            }
            ps.setString(5, milestone.title)
            ps.setLong(6, milestone.createdAt)
            ps.setInt(7, milestone.sortOrder)
            ps.executeUpdate()
        }
        milestone
    }

    override suspend fun renameMilestone(milestoneId: TreeMilestoneId, title: String) = writeUnit { c ->
        val milestone = requireMilestone(c, milestoneId)
        requirePlan(c, milestone.planId)
        c.prepareStatement("UPDATE plan_milestone SET title = ? WHERE id = ?").use { ps ->
            ps.setString(1, cleanTitle(title))
            ps.setString(2, milestoneId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun setMilestoneDone(milestoneId: TreeMilestoneId, done: Boolean) = writeUnit { c ->
        val milestone = requireMilestone(c, milestoneId)
        requirePlan(c, milestone.planId)
        val doneAt = if (done) (milestone.doneAt ?: nowMs()) else null
        c.prepareStatement("UPDATE plan_milestone SET done = ?, done_at = ? WHERE id = ?").use { ps ->
            ps.setInt(1, if (done) 1 else 0)
            if (doneAt == null) ps.setNull(2, java.sql.Types.INTEGER) else ps.setLong(2, doneAt)
            ps.setString(3, milestoneId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun deleteMilestone(milestoneId: TreeMilestoneId) = writeUnit { c ->
        val milestone = requireMilestone(c, milestoneId)
        requirePlan(c, milestone.planId)
        c.prepareStatement("DELETE FROM plan_milestone WHERE id = ?").use { ps ->
            ps.setString(1, milestoneId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun addWorkLog(
        planId: TreePlanId,
        node: PlanNodeRef?,
        minutes: Int,
        source: TreeWorkSource,
        note: String,
    ): TreeWorkLog = write { c ->
        requirePlan(c, planId)
        node?.let { requireNode(c, planId, it) }
        if (minutes <= 0) throw PlanTreeException("工作记录时长必须大于 0 分钟")
        val log = TreeWorkLog(
            id = TreeWorkLogId(newId("wlg_")),
            planId = planId,
            node = node,
            minutes = minutes,
            loggedAt = nowMs(),
            source = source,
            note = cleanNote(note),
        )
        c.prepareStatement(
            "INSERT INTO plan_work_log(id, plan_id, target_kind, target_id, minutes, logged_at, source, note) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, log.id.value)
            ps.setString(2, planId.value)
            if (node == null) {
                ps.setNull(3, java.sql.Types.VARCHAR)
                ps.setNull(4, java.sql.Types.VARCHAR)
            } else {
                ps.setString(3, node.kind.name)
                ps.setString(4, node.id)
            }
            ps.setInt(5, minutes)
            ps.setLong(6, log.loggedAt)
            ps.setString(7, source.name)
            ps.setString(8, log.note)
            ps.executeUpdate()
        }
        log
    }

    override suspend fun deleteWorkLog(workLogId: TreeWorkLogId) = writeUnit { c ->
        val log = queryWorkLog(c, workLogId) ?: throw PlanTreeException("工作记录不存在")
        requirePlan(c, log.planId)
        c.prepareStatement("DELETE FROM plan_work_log WHERE id = ?").use { ps ->
            ps.setString(1, workLogId.value)
            ps.executeUpdate()
        }
    }

    override suspend fun checkIn(
        planId: TreePlanId,
        node: PlanNodeRef?,
        day: Int,
        source: TreeCheckInSource,
        note: String,
    ): TreeCheckIn = write { c ->
        requirePlan(c, planId)
        val target = node ?: PlanNodeRef(PlanNodeKind.PLAN, planId.value)
        requireNode(c, planId, target)
        val existing = queryCheckIn(c, planId, target, day)
        if (existing != null) {
            existing
        } else {
            val checkIn = TreeCheckIn(
                id = TreeCheckInId(newId("chk_")),
                planId = planId,
                node = target,
                day = day,
                source = source,
                note = cleanCheckInNote(note),
                createdAt = nowMs(),
            )
            c.prepareStatement(
                "INSERT INTO plan_check_in(id, plan_id, node_kind, node_id, day, source, note, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            ).use { ps ->
                ps.setString(1, checkIn.id.value)
                ps.setString(2, planId.value)
                ps.setString(3, target.kind.name)
                ps.setString(4, target.id)
                ps.setInt(5, day)
                ps.setString(6, source.name)
                ps.setString(7, checkIn.note)
                ps.setLong(8, checkIn.createdAt)
                ps.executeUpdate()
            }
            checkIn
        }
    }

    override suspend fun removeCheckIn(
        planId: TreePlanId,
        node: PlanNodeRef?,
        day: Int,
    ): Boolean = write { c ->
        requirePlan(c, planId)
        val target = node ?: PlanNodeRef(PlanNodeKind.PLAN, planId.value)
        requireNode(c, planId, target)
        c.prepareStatement(
            "DELETE FROM plan_check_in WHERE plan_id = ? AND node_kind = ? AND node_id = ? AND day = ?",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.setString(2, target.kind.name)
            ps.setString(3, target.id)
            ps.setInt(4, day)
            ps.executeUpdate() > 0
        }
    }

    // ---------------------------------------------------------------- 事务/查询

    private fun <T> read(block: (Connection) -> T): T = synchronized(lock) {
        block(database.connection)
    }

    private fun writeUnit(block: (Connection) -> Unit) {
        write { c -> block(c); Unit }
    }

    private fun <T> write(block: (Connection) -> T): T = synchronized(lock) {
        val c = database.connection
        val previousAutoCommit = c.autoCommit
        c.autoCommit = false
        try {
            val result = block(c)
            c.commit()
            result
        } catch (t: Throwable) {
            runCatching { c.rollback() }
            throw t
        } finally {
            c.autoCommit = previousAutoCommit
        }
    }

    private fun queryPlan(c: Connection, id: TreePlanId): TreePlan? =
        c.prepareStatement("SELECT * FROM plan WHERE id = ?").use { ps ->
            ps.setString(1, id.value)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toPlan() else null }
        }

    private fun queryTheme(c: Connection, id: TreeThemeId): TreeTheme? =
        c.prepareStatement("SELECT * FROM plan_theme WHERE id = ?").use { ps ->
            ps.setString(1, id.value)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toTheme() else null }
        }

    private fun queryAction(c: Connection, id: TreeActionId): TreeAction? =
        c.prepareStatement("SELECT * FROM plan_action WHERE id = ?").use { ps ->
            ps.setString(1, id.value)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toAction() else null }
        }

    private fun queryMilestone(c: Connection, id: TreeMilestoneId): TreeMilestone? =
        c.prepareStatement("SELECT * FROM plan_milestone WHERE id = ?").use { ps ->
            ps.setString(1, id.value)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toMilestone() else null }
        }

    private fun queryWorkLog(c: Connection, id: TreeWorkLogId): TreeWorkLog? =
        c.prepareStatement("SELECT * FROM plan_work_log WHERE id = ?").use { ps ->
            ps.setString(1, id.value)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toWorkLog() else null }
        }

    private fun queryThemes(c: Connection, planId: TreePlanId): List<TreeTheme> =
        c.prepareStatement("SELECT * FROM plan_theme WHERE plan_id = ? ORDER BY sort_order, created_at").use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeTheme>()
                while (rs.next()) out += rs.toTheme()
                out
            }
        }

    private fun queryActions(c: Connection, planId: TreePlanId): List<TreeAction> =
        c.prepareStatement("SELECT * FROM plan_action WHERE plan_id = ? ORDER BY sort_order, created_at").use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeAction>()
                while (rs.next()) out += rs.toAction()
                out
            }
        }

    private fun queryActions(c: Connection, planId: TreePlanId, themeId: TreeThemeId): List<TreeAction> =
        c.prepareStatement(
            "SELECT * FROM plan_action WHERE plan_id = ? AND theme_id = ? ORDER BY sort_order, created_at",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.setString(2, themeId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeAction>()
                while (rs.next()) out += rs.toAction()
                out
            }
        }

    private fun queryChildThemes(c: Connection, planId: TreePlanId, parentId: TreeThemeId): List<TreeTheme> =
        c.prepareStatement(
            "SELECT * FROM plan_theme WHERE plan_id = ? AND parent_id = ? ORDER BY sort_order, created_at",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.setString(2, parentId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeTheme>()
                while (rs.next()) out += rs.toTheme()
                out
            }
        }

    private fun queryMilestones(c: Connection, planId: TreePlanId): List<TreeMilestone> =
        c.prepareStatement("SELECT * FROM plan_milestone WHERE plan_id = ? ORDER BY sort_order, created_at").use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeMilestone>()
                while (rs.next()) out += rs.toMilestone()
                out
            }
        }

    private fun queryCheckIn(c: Connection, planId: TreePlanId, node: PlanNodeRef, day: Int): TreeCheckIn? =
        c.prepareStatement(
            "SELECT * FROM plan_check_in WHERE plan_id = ? AND node_kind = ? AND node_id = ? AND day = ?",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.setString(2, node.kind.name)
            ps.setString(3, node.id)
            ps.setInt(4, day)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toCheckIn() else null }
        }

    private fun queryCheckIns(c: Connection, planId: TreePlanId): List<TreeCheckIn> =
        c.prepareStatement(
            "SELECT * FROM plan_check_in WHERE plan_id = ? ORDER BY day, created_at",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeCheckIn>()
                while (rs.next()) out += rs.toCheckIn()
                out
            }
        }

    private fun queryWorkLogs(c: Connection, planId: TreePlanId): List<TreeWorkLog> =
        c.prepareStatement(
            "SELECT * FROM plan_work_log WHERE plan_id = ? ORDER BY logged_at DESC, id DESC",
        ).use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs ->
                val out = mutableListOf<TreeWorkLog>()
                while (rs.next()) out += rs.toWorkLog()
                out
            }
        }

    private fun requirePlan(c: Connection, planId: TreePlanId): TreePlan {
        val plan = queryPlan(c, planId) ?: throw PlanTreeException("计划不存在")
        if (plan.isArchived) throw PlanTreeException("计划已归档，不能再修改")
        return plan
    }

    private fun requireTheme(c: Connection, themeId: TreeThemeId): TreeTheme =
        queryTheme(c, themeId) ?: throw PlanTreeException("主题不存在")

    private fun requireThemeInPlan(c: Connection, themeId: TreeThemeId, planId: TreePlanId): TreeTheme {
        val theme = requireTheme(c, themeId)
        if (theme.planId != planId) throw PlanTreeException("主题不属于这个计划")
        return theme
    }

    private fun requireAction(c: Connection, actionId: TreeActionId): TreeAction =
        queryAction(c, actionId) ?: throw PlanTreeException("行动不存在")

    private fun requireMilestone(c: Connection, milestoneId: TreeMilestoneId): TreeMilestone =
        queryMilestone(c, milestoneId) ?: throw PlanTreeException("里程碑不存在")

    private fun requireNode(c: Connection, planId: TreePlanId, node: PlanNodeRef) {
        when (node.kind) {
            PlanNodeKind.PLAN -> if (node.id != planId.value) throw PlanTreeException("节点不属于这个计划")
            PlanNodeKind.THEME -> requireThemeInPlan(c, TreeThemeId(node.id), planId)
            PlanNodeKind.ACTION -> {
                val action = requireAction(c, TreeActionId(node.id))
                if (action.planId != planId) throw PlanTreeException("行动不属于这个计划")
            }
        }
    }

    private fun nextThemeSort(c: Connection, planId: TreePlanId, parentId: TreeThemeId?): Int {
        val sql = if (parentId == null) {
            "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM plan_theme WHERE plan_id = ? AND parent_id IS NULL"
        } else {
            "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM plan_theme WHERE plan_id = ? AND parent_id = ?"
        }
        return c.prepareStatement(sql).use { ps ->
            ps.setString(1, planId.value)
            if (parentId != null) ps.setString(2, parentId.value)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }
    }

    private fun nextActionSort(c: Connection, planId: TreePlanId, themeId: TreeThemeId?): Int {
        val sql = if (themeId == null) {
            "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM plan_action WHERE plan_id = ? AND theme_id IS NULL"
        } else {
            "SELECT COALESCE(MAX(sort_order), 0) + 1 FROM plan_action WHERE plan_id = ? AND theme_id = ?"
        }
        return c.prepareStatement(sql).use { ps ->
            ps.setString(1, planId.value)
            if (themeId != null) ps.setString(2, themeId.value)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }
    }

    private fun nextMilestoneSort(c: Connection, planId: TreePlanId): Int =
        c.prepareStatement("SELECT COALESCE(MAX(sort_order), 0) + 1 FROM plan_milestone WHERE plan_id = ?").use { ps ->
            ps.setString(1, planId.value)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }

    private fun clearTargets(
        c: Connection,
        planId: TreePlanId,
        kind: PlanNodeKind,
        ids: Set<String>,
    ) {
        for (id in ids) {
            c.prepareStatement(
                "UPDATE plan_milestone SET target_kind = NULL, target_id = NULL " +
                    "WHERE plan_id = ? AND target_kind = ? AND target_id = ?",
            ).use { ps ->
                ps.setString(1, planId.value)
                ps.setString(2, kind.name)
                ps.setString(3, id)
                ps.executeUpdate()
            }
            c.prepareStatement(
                "UPDATE plan_work_log SET target_kind = NULL, target_id = NULL " +
                    "WHERE plan_id = ? AND target_kind = ? AND target_id = ?",
            ).use { ps ->
                ps.setString(1, planId.value)
                ps.setString(2, kind.name)
                ps.setString(3, id)
                ps.executeUpdate()
            }
        }
    }

    private fun summary(c: Connection, plan: TreePlan): TreePlanSummary {
        val themeCount = count(c, "SELECT COUNT(*) FROM plan_theme WHERE plan_id = ?", plan.id.value)
        val actionCount = count(c, "SELECT COUNT(*) FROM plan_action WHERE plan_id = ?", plan.id.value)
        val doneActionCount = count(
            c,
            "SELECT COUNT(*) FROM plan_action WHERE plan_id = ? AND done = 1",
            plan.id.value,
        )
        val milestoneCount = count(c, "SELECT COUNT(*) FROM plan_milestone WHERE plan_id = ?", plan.id.value)
        val doneMilestoneCount = count(
            c,
            "SELECT COUNT(*) FROM plan_milestone WHERE plan_id = ? AND done = 1",
            plan.id.value,
        )
        val loggedMinutes = c.prepareStatement(
            "SELECT COALESCE(SUM(minutes), 0) FROM plan_work_log WHERE plan_id = ?",
        ).use { ps ->
            ps.setString(1, plan.id.value)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }
        return TreePlanSummary(
            plan = plan,
            themeCount = themeCount,
            actionCount = actionCount,
            doneActionCount = doneActionCount,
            milestoneCount = milestoneCount,
            doneMilestoneCount = doneMilestoneCount,
            loggedMinutes = loggedMinutes,
        )
    }

    private fun count(c: Connection, sql: String, id: String): Int =
        c.prepareStatement(sql).use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
        }

    private fun ResultSet.toPlan(): TreePlan = TreePlan(
        id = TreePlanId(getString("id")),
        title = getString("title"),
        goal = getString("goal").orEmpty(),
        createdAt = getLong("created_at"),
        archivedAt = nullableLong("archived_at"),
    )

    private fun ResultSet.toTheme(): TreeTheme = TreeTheme(
        id = TreeThemeId(getString("id")),
        planId = TreePlanId(getString("plan_id")),
        parentId = getString("parent_id")?.let(::TreeThemeId),
        title = getString("title"),
        sortOrder = getInt("sort_order"),
        createdAt = getLong("created_at"),
    )

    private fun ResultSet.toAction(): TreeAction = TreeAction(
        id = TreeActionId(getString("id")),
        planId = TreePlanId(getString("plan_id")),
        themeId = getString("theme_id")?.let(::TreeThemeId),
        title = getString("title"),
        done = getInt("done") == 1,
        createdAt = getLong("created_at"),
        doneAt = nullableLong("done_at"),
        sortOrder = getInt("sort_order"),
    )

    private fun ResultSet.toMilestone(): TreeMilestone = TreeMilestone(
        id = TreeMilestoneId(getString("id")),
        planId = TreePlanId(getString("plan_id")),
        node = nullableTarget("target_kind", "target_id"),
        title = getString("title"),
        done = getInt("done") == 1,
        createdAt = getLong("created_at"),
        doneAt = nullableLong("done_at"),
        sortOrder = getInt("sort_order"),
    )

    private fun ResultSet.toCheckIn(): TreeCheckIn = TreeCheckIn(
        id = TreeCheckInId(getString("id")),
        planId = TreePlanId(getString("plan_id")),
        node = PlanNodeRef(PlanNodeKind.valueOf(getString("node_kind")), getString("node_id")),
        day = getInt("day"),
        source = TreeCheckInSource.valueOf(getString("source")),
        note = getString("note").orEmpty(),
        createdAt = getLong("created_at"),
    )

    private fun ResultSet.toWorkLog(): TreeWorkLog = TreeWorkLog(
        id = TreeWorkLogId(getString("id")),
        planId = TreePlanId(getString("plan_id")),
        node = nullableTarget("target_kind", "target_id"),
        minutes = getInt("minutes"),
        loggedAt = getLong("logged_at"),
        source = TreeWorkSource.valueOf(getString("source")),
        note = getString("note").orEmpty(),
    )

    private fun ResultSet.nullableLong(column: String): Long? {
        val v = getLong(column)
        return if (wasNull()) null else v
    }

    private fun ResultSet.nullableTarget(kindColumn: String, idColumn: String): PlanNodeRef? {
        val kind = getString(kindColumn) ?: return null
        val id = getString(idColumn) ?: return null
        return PlanNodeRef(PlanNodeKind.valueOf(kind), id)
    }

    private fun cleanTitle(raw: String): String {
        val title = raw.trim()
        if (title.isEmpty()) throw PlanTreeException("名称不能为空")
        if (title.length > 120) throw PlanTreeException("名称最多 120 字")
        return title
    }

    private fun cleanGoal(raw: String): String {
        val goal = raw.trim()
        if (goal.length > 2000) throw PlanTreeException("目标最多 2000 字")
        return goal
    }

    private fun cleanCheckInNote(raw: String): String {
        val note = raw.trim()
        if (note.length > 200) throw PlanTreeException("打卡备注最多 200 字")
        return note
    }

    private fun cleanNote(raw: String): String {
        val note = raw.trim()
        if (note.length > 1000) throw PlanTreeException("记录备注最多 1000 字")
        return note
    }

    private fun newId(prefix: String): String =
        prefix + UUID.randomUUID().toString().replace("-", "").take(16)

    override fun close() {
        database.close()
    }
}
