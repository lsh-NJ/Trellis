package dev.trellis.app.desktop

import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.activity.FocusSessionStore
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class FocusRecordLedgerTest {
    @Test
    fun manualTargetsFollowTreeHierarchyAndRejectArchivedNodes() = runTest {
        val home = Files.createTempDirectory("trellis-focus-target").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        try {
            val plan = assertNotNull(runtime.createTreePlan("算法"))
            val theme = assertNotNull(runtime.createTreeTheme(plan, null, "图论"))
            val child = assertNotNull(runtime.createTreeTheme(plan, theme, "遍历"))
            val action = assertNotNull(runtime.createTreeAction(plan, child, "手写 BFS"))
            runtime.addTask("待办")
            val root = PlanNodeRef(PlanNodeKind.PLAN, plan.value)
            val themeNode = PlanNodeRef(PlanNodeKind.THEME, theme.value)
            val actionNode = PlanNodeRef(PlanNodeKind.ACTION, action.value)
            val childNode = PlanNodeRef(PlanNodeKind.THEME, child.value)
            val tree = runtime.focusRecordTrees().single()
            assertEquals(root, tree.target.node)
            assertEquals(themeNode, tree.children.single().target.node)
            val actionTarget = tree.children.single().children.single().children.single().target
            assertEquals(actionNode, actionTarget.node)
            assertEquals(listOf(root, themeNode, childNode, actionNode), tree.pathTo(actionTarget))

            runtime.treePlanSelection = plan to root
            val rootTarget = assertNotNull(runtime.selectedPlanFocusRecordTarget())
            assertEquals(root, rootTarget.node)
            runtime.treePlanSelection = plan to themeNode
            val selected = assertNotNull(runtime.selectedPlanFocusRecordTarget())
            assertEquals(themeNode, selected.node)
            runtime.treePlanSelection = plan to actionNode
            assertEquals(actionNode, runtime.selectedPlanFocusRecordTarget()?.node)

            val end = runtime.clock.nowMs()
            val intervals = listOf(FocusInterval(end - 60_000, end))
            runtime.addManualFocusRecord("root", rootTarget, intervals, "")
            runtime.addManualFocusRecord("parent", selected, intervals, "")
            assertEquals(setOf(root, themeNode), runtime.treePlanService.snapshot(plan)?.workLogs?.map { it.node }?.toSet())
            runtime.setTreePlanArchived(plan, true)
            assertNull(runtime.selectedPlanFocusRecordTarget())
            assertTrue(runtime.focusRecordTrees().isEmpty())
            assertFailsWith<IllegalArgumentException> {
                runtime.addManualFocusRecord("invalid-archive", selected, intervals, "")
            }
        } finally {
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun manualRecordIsSharedWithThePlanAndRevisionsKeepTheSameWorkLog() = runTest {
        val home = Files.createTempDirectory("trellis-focus-edit").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        try {
            val plan = assertNotNull(runtime.createTreePlan("算法"))
            val action = assertNotNull(runtime.createTreeAction(plan, null, "手写 BFS"))
            val node = PlanNodeRef(PlanNodeKind.ACTION, action.value)
            val day = runtime.clock.today().minusDays(2)
            val next = day.plusDays(1)
            val start = day.atTime(23, 50).atZone(runtime.clock.zone).toInstant().toEpochMilli()
            val firstEnd = start + 5 * 60_000
            val secondStart = start + 15 * 60_000
            val end = secondStart + 20 * 60_000
            val initial = FocusSession(
                "manual", treeFocusRef(plan.value, node), "手写 BFS", "算法", plan.value,
                listOf(FocusInterval(start, firstEnd), FocusInterval(secondStart, end)),
                end, status = "closed", note = "遍历", workLogId = focusWorkLogId("manual"),
            )

            val target = runtime.focusRecordTrees().single().children.single().target
            assertEquals(node, target.node)
            runtime.addManualFocusRecord(initial.id, target, initial.intervals, initial.note)
            val before = runtime.focusSessions(day, day).single()
            assertEquals(initial.intervals, before.intervals, "编辑跨日记录需要读回同一会话的所有时段")
            assertEquals(initial.id, runtime.focusSessions(next, next).single().id)
            val work = assertNotNull(runtime.treePlanSnapshot).workLogs.single()
            assertEquals(25, work.minutes)
            assertEquals(node, work.node)
            assertEquals(end, work.loggedAt)
            assertEquals("遍历", work.note)

            val revisedEnd = end + 10 * 60_000
            runtime.changeFocusRecord(before.copy(
                intervals = listOf(initial.intervals.first(), FocusInterval(secondStart, revisedEnd)),
                lastSeenMs = revisedEnd, note = "复杂度",
            ))
            val updated = assertNotNull(runtime.treePlanSnapshot).workLogs.single()
            assertEquals(work.id, updated.id)
            assertEquals(35, updated.minutes)
            assertEquals("复杂度", updated.note)
            val current = runtime.focusSessions(next, next).single()
            runtime.changeFocusRecord(current, delete = true)
            assertTrue(assertNotNull(runtime.treePlanSnapshot).workLogs.isEmpty())
            assertTrue(runtime.focusSessions(day, next).isEmpty())
        } finally {
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun existingPlanOnlyLogsAreEditableAndAnInterruptedWriteIsRetried() = runTest {
        val home = Files.createTempDirectory("trellis-focus-old-edit").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        try {
            val plan = assertNotNull(runtime.createTreePlan("旧投入"))
            val day = runtime.clock.today().minusDays(1)
            val end = day.atTime(10, 0).atZone(runtime.clock.zone).toInstant().toEpochMilli()
            val log = runtime.treePlanService.addWorkLog(plan, null, 30, TreeWorkSource.MANUAL, loggedAtMs = end)
            val old = runtime.focusSessions(day, day).single()
            assertEquals(log.id.value, old.workLogId)
            assertEquals("estimated", old.status)
            assertEquals(FocusInterval(end - 30 * 60_000, end), old.intervals.single())

            // 模拟活动账本已保存修改，但计划账本尚未来得及更新。
            FocusSessionStore(File(home, "activity/activity.db"), File(home, "plans/plan.db")).use {
                it.save(old.copy(status = "saving", intervals = listOf(FocusInterval(end - 10 * 60_000, end))))
            }
            val repaired = runtime.focusSessions(day, day).single()
            assertEquals("closed", repaired.status)
            assertEquals(log.id, assertNotNull(runtime.treePlanSnapshot).workLogs.single().id)
            assertEquals(10, assertNotNull(runtime.treePlanSnapshot).workLogs.single().minutes)
            runtime.changeFocusRecord(repaired, delete = true)
            assertTrue(runtime.focusSessions(day, day).isEmpty())
        } finally {
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun taskCreditIsRevisedAndRemovedRatherThanAddedAgain() = runTest {
        val home = Files.createTempDirectory("trellis-focus-task-edit").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        try {
            runtime.addTask("待办")
            val task = runtime.tasks.single()
            val day = runtime.clock.today().minusDays(1)
            val start = day.atTime(10, 0).atZone(runtime.clock.zone).toInstant().toEpochMilli()
            val end = start + 10 * 60_000
            val record = FocusSession(
                "task-record", "task:" + task.id.value, task.title, "待办", null,
                listOf(FocusInterval(start, end)), end, status = "closed", creditTask = true,
            )
            runtime.changeFocusRecord(record)
            assertEquals(10, runtime.planService.task(task.id)?.spentMinutes)
            val newEnd = end + 10 * 60_000
            val revised = record.copy(intervals = listOf(FocusInterval(start, newEnd)), lastSeenMs = newEnd)
            runtime.changeFocusRecord(revised)
            assertEquals(20, runtime.planService.task(task.id)?.spentMinutes)
            runtime.changeFocusRecord(revised, delete = true)
            assertEquals(0, runtime.planService.task(task.id)?.spentMinutes)
            assertTrue(runtime.focusSessions(day, day).isEmpty())
        } finally {
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun startAndEndLabelsAndPickersCoverMidnight() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.parse("2026-12-07")
        val from = Instant.parse("2026-12-07T23:50:00Z").toEpochMilli()
        val to = Instant.parse("2026-12-08T00:00:00Z").toEpochMilli()
        val record = FocusSession("one", "focus:", "专注", "", null, listOf(FocusInterval(from, to)), to)
        assertEquals("23:50 – 24:00", focusIntervalLabel(FocusSlice(record, from, to), day, zone))
        val nextDay = assertNotNull(focusRecordTimestamp(from, zone, date = day.plusDays(1)))
        assertEquals(to, focusRecordTimestamp(nextDay, zone, time = LocalTime.MIDNIGHT))

        val original = Instant.parse("2026-12-07T23:50:42.123Z").toEpochMilli()
        assertEquals(original, focusRecordTimestamp(original, zone, time = LocalTime.of(23, 50)))
        val ny = ZoneId.of("America/New_York")
        val beforeGap = Instant.parse("2026-03-08T06:10:00Z").toEpochMilli()
        assertNull(focusRecordTimestamp(beforeGap, ny, time = LocalTime.of(2, 10)))
    }
}
