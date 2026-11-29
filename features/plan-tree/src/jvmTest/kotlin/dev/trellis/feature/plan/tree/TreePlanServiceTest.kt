package dev.trellis.feature.plan.tree

import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.PlanTreeException
import dev.trellis.domain.plan.tree.TreeWorkSource
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TreePlanServiceTest {

    private fun service(): Pair<dev.trellis.domain.plan.tree.TreePlanService, () -> Long> {
        var now = 1_000L
        val svc = inMemoryTreePlanService { now++ }
        return svc to { now }
    }

    @Test
    fun planCrudAndEmptySummary(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("操作系统", "把进程与内存吃透")
            assertEquals("操作系统", plan.title)
            assertEquals("把进程与内存吃透", plan.goal)
            assertFalse(plan.isArchived)

            val summaries = svc.plans()
            assertEquals(1, summaries.size)
            assertEquals(0, summaries.single().actionCount)
            assertEquals(0, summaries.single().loggedMinutes)

            svc.updatePlan(plan.id, "操作系统 2", "")
            assertEquals("操作系统 2", svc.plan(plan.id)?.title)

            svc.setPlanArchived(plan.id, true)
            assertTrue(svc.plan(plan.id)!!.isArchived)
            assertTrue(svc.plans().isEmpty())
            assertEquals(1, svc.plans(includeArchived = true).size)

            assertFailsWith<PlanTreeException> { svc.createTheme(plan.id, null, "不能改归档计划") }
            svc.setPlanArchived(plan.id, false)
            assertFalse(svc.plan(plan.id)!!.isArchived)
        } finally {
            svc.close()
        }
    }

    @Test
    fun checkInsAreIdempotentAndScopedToPlan(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("英语")
            val other = svc.createPlan("数学")
            val day = java.time.LocalDate.of(2026, 11, 27).toEpochDay().toInt()

            val first = svc.checkIn(plan.id, null, day)
            assertEquals(PlanNodeKind.PLAN, first.node.kind)
            assertEquals(plan.id.value, first.node.id)
            assertEquals(1, svc.snapshot(plan.id)!!.checkIns.size)

            // 同一天同一节点重复打卡是幂等的，不产生第二条。
            val again = svc.checkIn(plan.id, null, day)
            assertEquals(first.id, again.id)
            assertEquals(1, svc.snapshot(plan.id)!!.checkIns.size)
            assertEquals(0, svc.snapshot(other.id)!!.checkIns.size)

            // 主题/行动上的打卡保留节点，计划级读取能看到。
            val theme = svc.createTheme(plan.id, null, "听力")
            val themed = svc.checkIn(plan.id, PlanNodeRef(PlanNodeKind.THEME, theme.id.value), day)
            assertEquals(PlanNodeKind.THEME, themed.node.kind)
            assertEquals(2, svc.snapshot(plan.id)!!.checkIns.size)

            // 撤销只删指定节点那一天。
            assertTrue(svc.removeCheckIn(plan.id, null, day))
            assertFalse(svc.removeCheckIn(plan.id, null, day))
            assertEquals(1, svc.snapshot(plan.id)!!.checkIns.size)

            // 别的计划的节点不能借来打卡。
            assertFailsWith<PlanTreeException> {
                svc.checkIn(other.id, PlanNodeRef(PlanNodeKind.THEME, theme.id.value), day)
            }

            svc.setPlanArchived(plan.id, true)
            assertFailsWith<PlanTreeException> { svc.checkIn(plan.id, null, day + 1) }
            assertEquals(1, svc.snapshot(plan.id)!!.checkIns.size)
        } finally {
            svc.close()
        }
    }

    @Test
    fun nestedThemesAndActionsKeepPlanStateIndependent(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("操作系统")
            val root = svc.createTheme(plan.id, null, "内核")
            val child = svc.createTheme(plan.id, root.id, "调度")
            val action = svc.createAction(plan.id, child.id, "读调度器")
            val rootAction = svc.createAction(plan.id, null, "整理笔记")

            var snapshot = svc.snapshot(plan.id)!!
            assertEquals(2, snapshot.themes.size)
            assertEquals(2, snapshot.actions.size)
            assertEquals(root.id, snapshot.themes.single { it.id == child.id }.parentId)
            assertEquals(child.id, snapshot.actions.single { it.id == action.id }.themeId)
            assertNull(snapshot.actions.single { it.id == rootAction.id }.themeId)
            assertEquals(0, snapshot.summary.doneActionCount)
            assertFalse(snapshot.plan.isArchived)

            svc.setActionDone(action.id, true)
            snapshot = svc.snapshot(plan.id)!!
            assertTrue(snapshot.actions.single { it.id == action.id }.done)
            assertEquals(1, snapshot.summary.doneActionCount)
            assertFalse(snapshot.plan.isArchived)
            assertFalse(snapshot.themes.single { it.id == child.id }.title.isBlank())

            svc.setActionDone(action.id, false)
            assertFalse(svc.snapshot(plan.id)!!.actions.single { it.id == action.id }.done)
        } finally {
            svc.close()
        }
    }

    @Test
    fun moveThemeRejectsCyclesAndCrossPlanParents(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("A")
            val other = svc.createPlan("B")
            val root = svc.createTheme(plan.id, null, "根")
            val child = svc.createTheme(plan.id, root.id, "子")
            val otherTheme = svc.createTheme(other.id, null, "别处")

            assertFailsWith<PlanTreeException> { svc.moveTheme(root.id, root.id) }
            assertFailsWith<PlanTreeException> { svc.moveTheme(root.id, child.id) }
            assertFailsWith<PlanTreeException> { svc.moveTheme(root.id, otherTheme.id) }

            svc.moveTheme(child.id, null)
            val moved = svc.snapshot(plan.id)!!.themes.single { it.id == child.id }
            assertNull(moved.parentId)
        } finally {
            svc.close()
        }
    }

    @Test
    fun deletingThemeRequiresExplicitCascadeAndClearsTargets(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("系统")
            val theme = svc.createTheme(plan.id, null, "主题")
            val action = svc.createAction(plan.id, theme.id, "行动")
            val milestone = svc.createMilestone(
                plan.id,
                PlanNodeRef(PlanNodeKind.ACTION, action.id.value),
                "里程碑",
            )
            val log = svc.addWorkLog(
                plan.id,
                PlanNodeRef(PlanNodeKind.ACTION, action.id.value),
                25,
                TreeWorkSource.MANUAL,
            )

            assertFailsWith<PlanTreeException> { svc.deleteTheme(theme.id) }
            svc.deleteTheme(theme.id, cascade = true)
            val snapshot = svc.snapshot(plan.id)!!
            assertTrue(snapshot.themes.isEmpty())
            assertTrue(snapshot.actions.isEmpty())
            assertNull(snapshot.milestones.single { it.id == milestone.id }.node)
            assertNull(snapshot.workLogs.single { it.id == log.id }.node)
        } finally {
            svc.close()
        }
    }

    @Test
    fun workLogsAndMilestonesValidateTargetsAndSummarizeMinutes(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("英语")
            val other = svc.createPlan("数学")
            val action = svc.createAction(plan.id, null, "背单词")
            val otherAction = svc.createAction(other.id, null, "做题")

            svc.addWorkLog(plan.id, null, 20, TreeWorkSource.MANUAL, "补记")
            svc.addWorkLog(plan.id, PlanNodeRef(PlanNodeKind.ACTION, action.id.value), 35, TreeWorkSource.TIMER)
            val milestone = svc.createMilestone(plan.id, PlanNodeRef(PlanNodeKind.PLAN, plan.id.value), "第一阶段")
            svc.setMilestoneDone(milestone.id, true)

            val snapshot = svc.snapshot(plan.id)!!
            assertEquals(55, snapshot.summary.loggedMinutes)
            assertEquals(1, snapshot.summary.milestoneCount)
            assertEquals(1, snapshot.summary.doneMilestoneCount)
            assertTrue(snapshot.milestones.single().done)
            assertEquals(2, snapshot.workLogs.size)

            assertFailsWith<PlanTreeException> {
                svc.addWorkLog(plan.id, PlanNodeRef(PlanNodeKind.ACTION, otherAction.id.value), 10, TreeWorkSource.MANUAL)
            }
            assertFailsWith<PlanTreeException> { svc.addWorkLog(plan.id, null, 0, TreeWorkSource.MANUAL) }
        } finally {
            svc.close()
        }
    }

    @Test
    fun deletingNodesAndPlanCascades(): Unit = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("待删")
            val theme = svc.createTheme(plan.id, null, "主题")
            val action = svc.createAction(plan.id, theme.id, "行动")
            val milestone = svc.createMilestone(plan.id, PlanNodeRef(PlanNodeKind.ACTION, action.id.value), "里程碑")
            svc.addWorkLog(plan.id, PlanNodeRef(PlanNodeKind.ACTION, action.id.value), 12, TreeWorkSource.MANUAL)
            svc.deleteAction(action.id)
            val snap = svc.snapshot(plan.id)!!
            assertNull(snap.milestones.single { it.id == milestone.id }.node)
            assertNull(snap.workLogs.single().node)

            svc.deletePlan(plan.id)
            assertNull(svc.snapshot(plan.id))
            assertNull(svc.plan(plan.id))
        } finally {
            svc.close()
        }
    }


    @Test
    fun archivedPlanRejectsAllWrites() = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("归档")
            val theme = svc.createTheme(plan.id, null, "主题")
            val action = svc.createAction(plan.id, theme.id, "行动")
            val milestone = svc.createMilestone(plan.id, null, "里程碑")
            val log = svc.addWorkLog(plan.id, null, 10, TreeWorkSource.MANUAL)
            svc.setPlanArchived(plan.id, true)

            assertFailsWith<PlanTreeException> { svc.updatePlan(plan.id, "改名", "") }
            assertFailsWith<PlanTreeException> { svc.createAction(plan.id, theme.id, "新行动") }
            assertFailsWith<PlanTreeException> { svc.setActionDone(action.id, true) }
            assertFailsWith<PlanTreeException> { svc.renameMilestone(milestone.id, "改名") }
            assertFailsWith<PlanTreeException> { svc.addWorkLog(plan.id, null, 5, TreeWorkSource.MANUAL) }
            assertFailsWith<PlanTreeException> { svc.deleteWorkLog(log.id) }
            svc.setPlanArchived(plan.id, false)
            svc.setActionDone(action.id, true)
            assertTrue(svc.snapshot(plan.id)!!.actions.single().done)
        } finally {
            svc.close()
        }
    }

    @Test
    fun renamesAndDeletesUpdateSnapshot() = runBlocking {
        val (svc, _) = service()
        try {
            val plan = svc.createPlan("改名")
            val theme = svc.createTheme(plan.id, null, "旧主题")
            val action = svc.createAction(plan.id, theme.id, "旧行动")
            val milestone = svc.createMilestone(plan.id, null, "旧里程碑")
            val log = svc.addWorkLog(plan.id, null, 15, TreeWorkSource.MANUAL)

            svc.renameTheme(theme.id, "新主题")
            svc.renameAction(action.id, "新行动")
            svc.renameMilestone(milestone.id, "新里程碑")
            var snapshot = svc.snapshot(plan.id)!!
            assertEquals("新主题", snapshot.themes.single().title)
            assertEquals("新行动", snapshot.actions.single().title)
            assertEquals("新里程碑", snapshot.milestones.single().title)

            svc.deleteMilestone(milestone.id)
            svc.deleteWorkLog(log.id)
            snapshot = svc.snapshot(plan.id)!!
            assertTrue(snapshot.milestones.isEmpty())
            assertTrue(snapshot.workLogs.isEmpty())
        } finally {
            svc.close()
        }
    }

    @Test
    fun sqliteFileSurvivesReopen(): Unit = runBlocking {
        val dir = Files.createTempDirectory("plan-tree-test-")
        val db = dir.resolve("plan-tree.db")
        var now = 1_000L
        try {
            openSqliteTreePlanService(db) { now++ }.use { svc ->
                val plan = svc.createPlan("持久化")
                svc.createTheme(plan.id, null, "主题")
                svc.createAction(plan.id, null, "行动")
                svc.addWorkLog(plan.id, null, 40, TreeWorkSource.MANUAL)
            }
            openSqliteTreePlanService(db) { now++ }.use { svc ->
                val plan = svc.plans().single()
                assertEquals("持久化", plan.plan.title)
                assertEquals(1, plan.themeCount)
                assertEquals(1, plan.actionCount)
                assertEquals(40, plan.loggedMinutes)
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
