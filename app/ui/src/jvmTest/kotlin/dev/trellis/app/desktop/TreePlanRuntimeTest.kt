package dev.trellis.app.desktop

import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * Step 2：新计划模块的运行时入口。
 *
 * 这里不渲染页面，只验证「service 注入 → 列表/焦点/快照 → 新建/改名/归档/恢复/删除/补记」
 * 这一层；主题/行动节点操作在后续步骤接。
 */
class TreePlanRuntimeTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-plan-tree-runtime").toFile().apply { deleteOnExit() }

    @Test
    fun enabledRuntimeCreatesListsAndDeletesTreePlan() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            assertTrue(runtime.planTreeEnabled)
            assertTrue(runtime.planAll.isEmpty(), "新模块启动时不应再刷新旧计划")
            assertTrue(runtime.treePlanAll.isEmpty())
            assertNull(runtime.treePlanFocusId)
            assertNull(runtime.treePlanSnapshot)

            val id = assertNotNull(runtime.createTreePlan("操作系统", "把进程与内存吃透"))
            assertEquals("操作系统", runtime.treePlanSnapshot?.plan?.title)
            assertEquals(1, runtime.treePlanAll.size)
            assertTrue(runtime.treePlanMessage?.contains("已新建") == true)

            assertTrue(runtime.updateTreePlan(id, "操作系统 2", "新目标"))
            assertEquals("操作系统 2", runtime.treePlanSnapshot?.plan?.title)
            assertEquals("新目标", runtime.treePlanSnapshot?.plan?.goal)

            assertTrue(runtime.addTreePlanWorkLog(id, null, 25, TreeWorkSource.MANUAL, "补记"))
            assertEquals(25, runtime.treePlanSnapshot?.summary?.loggedMinutes)

            assertTrue(runtime.setTreePlanArchived(id, true))
            assertTrue(runtime.treePlanAll.single().plan.isArchived)
            assertTrue(runtime.treePlanSnapshot?.plan?.isArchived == true)
            assertTrue(runtime.setTreePlanArchived(id, false))
            assertFalse(runtime.treePlanAll.single().plan.isArchived)

            assertTrue(runtime.deleteTreePlan(id))
            assertTrue(runtime.treePlanAll.isEmpty())
            assertNull(runtime.treePlanSnapshot)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun focusFallsBackToActivePlanAndDeleteMovesFocus() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val first = assertNotNull(runtime.createTreePlan("A"))
            val second = assertNotNull(runtime.createTreePlan("B"))
            assertEquals(second, runtime.treePlanFocusId)

            runtime.setTreePlanArchived(second, true)
            runtime.selectTreePlan(first)
            assertEquals(first, runtime.treePlanFocusId)

            runtime.deleteTreePlan(first)
            assertEquals(second, runtime.treePlanFocusId)
            assertTrue(runtime.treePlanAll.single().plan.isArchived)
        } finally {
            runtime.shutdown()
        }
    }


    @Test
    fun createsNestedThemeAndActionAndTogglesAction() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("树"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "内核"))
            val childId = assertNotNull(runtime.createTreeTheme(planId, themeId, "调度"))
            val actionId = assertNotNull(runtime.createTreeAction(planId, childId, "读调度器"))
            assertNotNull(runtime.treePlanSnapshot?.themes?.firstOrNull { it.id == childId })
            assertNotNull(runtime.treePlanSnapshot?.actions?.firstOrNull { it.id == actionId })

            assertTrue(runtime.setTreeActionDone(actionId, true))
            assertTrue(runtime.treePlanSnapshot?.summary?.doneActionCount == 1)
            assertTrue(runtime.setTreeActionDone(actionId, false))
            assertTrue(runtime.treePlanSnapshot?.summary?.doneActionCount == 0)
        } finally {
            runtime.shutdown()
        }
    }


    @Test
    fun themeAndPlanTimerWriteWorkLogs() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("计时"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "主题"))

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.THEME, themeId.value), "主题")
            runtime.startTimer()
            runtime.timerTick(59)
            runtime.stopTimerAndLog()
            assertTrue(runtime.treePlanSnapshot?.workLogs.orEmpty().isEmpty())

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.THEME, themeId.value), "主题")
            runtime.hideTimerWindow()
            runtime.startTimer()
            runtime.timerTick(150)
            runtime.stopTimerAndLog()
            val themeLog = assertNotNull(runtime.treePlanSnapshot?.workLogs?.singleOrNull())
            assertEquals(PlanNodeKind.THEME, themeLog.node?.kind)
            assertEquals(themeId.value, themeLog.node?.id)
            assertEquals(3, themeLog.minutes)
            assertEquals(TreeWorkSource.TIMER, themeLog.source)

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.PLAN, planId.value), "计时")
            runtime.hideTimerWindow()
            runtime.startTimer()
            runtime.timerTick(61)
            runtime.stopTimerAndLog()
            val logs = runtime.treePlanSnapshot?.workLogs.orEmpty()
            assertEquals(2, logs.size)
            assertEquals(2, logs.first { it.node?.kind == PlanNodeKind.PLAN }.minutes)
            assertEquals(5, runtime.treePlanSnapshot?.summary?.loggedMinutes)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun pauseDoesNotCountAndStopKeepsNote() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("暂停"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "主题"))
            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.THEME, themeId.value), "主题")
            runtime.hideTimerWindow()
            runtime.startTimer()
            runtime.timerTick(60)
            runtime.toggleTimerPause()
            assertFalse(runtime.timerRunning)
            runtime.timerTick(300)
            runtime.toggleTimerPause()
            assertTrue(runtime.timerRunning)
            runtime.timerTick(60)
            runtime.stopTimerAndLog("复盘 Dijkstra")
            val log = assertNotNull(runtime.treePlanSnapshot?.workLogs?.singleOrNull())
            assertEquals(2, log.minutes)
            assertEquals("复盘 Dijkstra", log.note)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun savesPlanDocAddsMilestoneAndWorkLog() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("文档"))
            assertTrue(runtime.saveTreePlanDoc("# 目标\n\n- 一条"))
            assertEquals("# 目标\n\n- 一条", runtime.treePlanDoc)

            val milestone = assertNotNull(runtime.createTreeMilestone(planId, "第一个里程碑"))
            assertTrue(runtime.setTreeMilestoneDone(milestone, true))
            assertEquals(1, runtime.treePlanSnapshot?.summary?.doneMilestoneCount)

            assertTrue(runtime.addTreePlanWorkLog(planId, null, 30, TreeWorkSource.MANUAL, "补记"))
            assertEquals(30, runtime.treePlanSnapshot?.summary?.loggedMinutes)
            assertEquals("补记", runtime.treePlanSnapshot?.workLogs?.single()?.note)
        } finally {
            runtime.shutdown()
        }
    }


    @Test
    fun timerOnTreeActionWritesTimerWorkLog() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("计时"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "主题"))
            val actionId = assertNotNull(runtime.createTreeAction(planId, themeId, "读一章"))
            runtime.openTreeActionTimer(
                planId = planId,
                node = PlanNodeRef(PlanNodeKind.ACTION, actionId.value),
                title = "读一章",
            )
            assertTrue(runtime.timerOnPlanNode)
            runtime.startTimer()
            runtime.timerTick(90)
            runtime.stopTimerAndLog()

            val log = assertNotNull(runtime.treePlanSnapshot?.workLogs?.singleOrNull())
            assertEquals(TreeWorkSource.TIMER, log.source)
            assertTrue(log.minutes >= 1)
            assertFalse(runtime.timerVisible)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun flagOffKeepsOldPlanPathAndDoesNotOpenTreeDb() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = false)
        try {
            assertFalse(runtime.planTreeEnabled)
            assertTrue(runtime.treePlanAll.isEmpty())
            assertNull(runtime.treePlanSnapshot)
            assertFalse(File(runtime.home, "plans/plan-tree.db").exists())
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun deletesActionAndLeafThemeAndClearsSelection() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("删除叶子"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "主题"))
            val actionId = assertNotNull(runtime.createTreeAction(planId, themeId, "行动"))
            val keepAction = assertNotNull(runtime.createTreeAction(planId, themeId, "保留的行动"))

            runtime.treePlanSelection = planId to PlanNodeRef(PlanNodeKind.ACTION, actionId.value)
            assertTrue(runtime.deleteTreeAction(actionId))
            assertNull(runtime.treePlanSelection)
            assertTrue(runtime.treePlanMessage?.contains("已删除行动") == true)
            assertEquals(listOf(keepAction), runtime.treePlanSnapshot?.actions?.map { it.id })

            // 叶子主题（没有子主题/行动）可以直接删，不用级联。
            val leaf = assertNotNull(runtime.createTreeTheme(planId, null, "叶子主题"))
            runtime.treePlanSelection = planId to PlanNodeRef(PlanNodeKind.THEME, leaf.value)
            assertTrue(runtime.deleteTreeTheme(leaf))
            assertNull(runtime.treePlanSelection)
            assertTrue(runtime.treePlanMessage?.contains("已删除主题") == true)
            assertTrue(runtime.treePlanSnapshot?.themes?.none { it.id == leaf } == true)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun deletingThemeRequiresCascadeAndCascadesSubtree() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("级联"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "父主题"))
            val childId = assertNotNull(runtime.createTreeTheme(planId, themeId, "子主题"))
            val actionId = assertNotNull(runtime.createTreeAction(planId, childId, "行动"))
            val milestoneId = assertNotNull(runtime.createTreeMilestone(planId, "绑定行动的里程碑"))
            runtime.treePlanSnapshot?.let {
                runtime.treePlanService.addWorkLog(planId, PlanNodeRef(PlanNodeKind.ACTION, actionId.value), 15, TreeWorkSource.MANUAL, "绑定行动")
            }
            runtime.treePlanSelection = planId to PlanNodeRef(PlanNodeKind.THEME, themeId.value)

            assertFalse(runtime.deleteTreeTheme(themeId, cascade = false))
            assertTrue(runtime.treePlanMessage?.contains("主题里还有内容") == true)
            assertEquals(2, runtime.treePlanSnapshot?.themes?.size)
            assertEquals(1, runtime.treePlanSnapshot?.actions?.size)

            assertTrue(runtime.deleteTreeTheme(themeId, cascade = true))
            assertNull(runtime.treePlanSelection)
            assertTrue(runtime.treePlanSnapshot?.themes.orEmpty().isEmpty())
            assertTrue(runtime.treePlanSnapshot?.actions.orEmpty().isEmpty())
            // 指向被删节点的里程碑和工作记录保留，但解除关联。
            assertEquals(milestoneId, runtime.treePlanSnapshot?.milestones?.single()?.id)
            assertNull(runtime.treePlanSnapshot?.milestones?.single()?.node)
            assertTrue(runtime.treePlanSnapshot?.workLogs?.single()?.node == null)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun deleteRejectsTargetsWithActiveTimer() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = assertNotNull(runtime.createTreePlan("计时保护"))
            val themeId = assertNotNull(runtime.createTreeTheme(planId, null, "主题"))
            val actionId = assertNotNull(runtime.createTreeAction(planId, themeId, "行动"))

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.ACTION, actionId.value), "行动")
            assertFalse(runtime.deleteTreeAction(actionId))
            assertTrue(runtime.treePlanMessage?.contains("正在计时") == true)
            assertTrue(runtime.treePlanSnapshot?.actions?.any { it.id == actionId } == true)
            runtime.closeTimer()

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.THEME, themeId.value), "主题")
            assertFalse(runtime.deleteTreeTheme(themeId))
            assertTrue(runtime.treePlanMessage?.contains("正在计时") == true)
            assertTrue(runtime.treePlanSnapshot?.themes?.any { it.id == themeId } == true)
            runtime.closeTimer()

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.PLAN, planId.value), "计时保护")
            assertFalse(runtime.deleteTreePlan(planId))
            assertTrue(runtime.treePlanMessage?.contains("正在计时") == true)
            assertTrue(runtime.treePlanSnapshot!= null)
            runtime.closeTimer()

            assertTrue(runtime.deleteTreePlan(planId))
            assertNull(runtime.treePlanSnapshot)
        } finally {
            runtime.shutdown()
        }
    }
}
