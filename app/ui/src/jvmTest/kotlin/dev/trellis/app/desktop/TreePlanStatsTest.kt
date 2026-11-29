package dev.trellis.app.desktop

import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreeActionId
import dev.trellis.domain.plan.tree.TreeCheckIn
import dev.trellis.domain.plan.tree.TreeCheckInId
import dev.trellis.domain.plan.tree.TreeCheckInSource
import dev.trellis.domain.plan.tree.TreeMilestone
import dev.trellis.domain.plan.tree.TreePlan
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreePlanSummary
import dev.trellis.domain.plan.tree.TreeTheme
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreeWorkLog
import dev.trellis.domain.plan.tree.TreeWorkLogId
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * 计划页派生统计的纯函数测试：时间要按节点冒泡、按今天/本周分桶，最近记录要倒序。
 */
class TreePlanStatsTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val today: LocalDate = LocalDate.of(2026, 11, 27) // 周五

    private fun ms(date: String, hour: Int): Long =
        Instant.parse(date + "T" + hour.toString().padStart(2, '0') + ":00:00Z").toEpochMilli()

    private fun log(id: String, node: PlanNodeRef?, minutes: Int, at: Long): TreeWorkLog =
        TreeWorkLog(
            id = TreeWorkLogId(id),
            planId = TreePlanId("p1"),
            node = node,
            minutes = minutes,
            loggedAt = at,
            source = TreeWorkSource.MANUAL,
        )

    @Test
    fun minutesBubbleToAncestorsAndSplitIntoBuckets() {
        val plan = TreePlan(TreePlanId("p1"), "操作系统", goal = "把调度吃透", createdAt = 0)
        val root = TreeTheme(TreeThemeId("t1"), plan.id, null, "进程与调度", 0, 0)
        val child = TreeTheme(TreeThemeId("t2"), plan.id, root.id, "调度策略", 0, 0)
        val action = TreeAction(TreeActionId("a1"), plan.id, child.id, "读 CFS 调度器", false, 0, null, 0)
        val actionRef = PlanNodeRef(PlanNodeKind.ACTION, "a1")
        val rootRef = PlanNodeRef(PlanNodeKind.THEME, "t1")
        val planRef = PlanNodeRef(PlanNodeKind.PLAN, "p1")

        val logs = listOf(
            log("l1", actionRef, 30, ms("2026-11-27", 10)),
            log("l2", rootRef, 20, ms("2026-11-26", 20)),
            log("l3", planRef, 10, ms("2026-11-23", 9)),
            log("l4", actionRef, 5, ms("2026-11-20", 8)),
        )
        val snapshot = TreePlanSnapshot(
            plan = plan,
            themes = listOf(root, child),
            actions = listOf(action),
            milestones = emptyList<TreeMilestone>(),
            workLogs = logs,
            summary = TreePlanSummary(
                plan = plan,
                themeCount = 2,
                actionCount = 1,
                doneActionCount = 0,
                milestoneCount = 0,
                doneMilestoneCount = 0,
                loggedMinutes = 65,
            ),
        )

        val stats = computeTreePlanStats(snapshot, today, zone)
        assertEquals(65, stats.totalMinutes)
        assertEquals(30, stats.todayMinutes)
        assertEquals(5, stats.logsByRecency.last().minutes)
        assertEquals(35, stats.actionMinutes["a1"])
        // 行动的时间同时冒到父主题和根主题；根主题自己还有一条 20 分钟。
        assertEquals(35, stats.themeMinutes["t2"])
        assertEquals(55, stats.themeMinutes["t1"])
        assertEquals(30, stats.themeToday["t2"])
        assertEquals(30, stats.themeToday["t1"])
        // 完成比也要递归：根主题里只有子主题下的 1 个行动。
        assertEquals(0, stats.themeDone["t1"])
        assertEquals(1, stats.themeTotal["t1"])
        // 周一只到周日：周五 30 + 周四 20 + 周一 10 = 60？周五 30 在、周四 20 在、周一 10 在、上周五 5 不在。
        assertEquals(60, stats.weekMinutes)
        // 柱状图按周一到周日排，周五是 index 4。
        assertEquals(30, stats.weekDayMinutes[4])
        // 最近一次是周五 10:00 的行动日志。
        assertEquals(ms("2026-11-27", 10), stats.lastAt["a1"])
        assertNotNull(stats.planLastAtMillis)
    }

    @Test
    fun presenceUnionsCheckInsLogsAndDoneActions() {
        val plan = TreePlan(TreePlanId("p1"), "英语", createdAt = 0)
        val action = TreeAction(TreeActionId("a1"), plan.id, null, "背 50 词", true, 0, ms("2026-11-23", 9), 0)
        val checkIns = listOf("2026-11-25", "2026-11-26", "2026-11-27").mapIndexed { index, day ->
            TreeCheckIn(
                id = TreeCheckInId("c" + index),
                planId = plan.id,
                node = PlanNodeRef(PlanNodeKind.PLAN, plan.id.value),
                day = LocalDate.parse(day).toEpochDay().toInt(),
                source = TreeCheckInSource.MANUAL,
                createdAt = ms(day, 20),
            )
        }
        val snapshot = TreePlanSnapshot(
            plan = plan,
            themes = emptyList(),
            actions = listOf(action),
            milestones = emptyList(),
            workLogs = listOf(log("l1", null, 25, ms("2026-11-24", 20))),
            checkIns = checkIns,
            summary = TreePlanSummary(
                plan = plan,
                themeCount = 0,
                actionCount = 1,
                doneActionCount = 1,
                milestoneCount = 0,
                doneMilestoneCount = 0,
                loggedMinutes = 25,
            ),
        )

        val stats = computeTreePlanStats(snapshot, today, zone)
        // 打卡 25/26/27 + 工作记录 24 + 行动完成 23：五天都在场。
        assertEquals(5, stats.presenceDays.size)
        assertEquals(5, stats.currentStreak)
        assertEquals(5, stats.longestStreak)
        assertEquals(5, stats.weekPresence)
        assertEquals(3, stats.checkInDays.size)
        assertNotNull(stats.todayPresent)
        assert(stats.todayPresent)
        assert(stats.todayManualCheckIn)
        assertEquals(0, stats.todayDoneActions)
        // 网格是「锚点所在周往前 3 周」的 28 天：11/2–11/29，最后两天是未来。
        assertEquals(LocalDate.parse("2026-11-02"), stats.rhythmDays.first().date)
        assertEquals(28, stats.rhythmDays.size)
        assert(stats.rhythmDays.last().future)
        assert(stats.rhythmDays.single { it.anchor }.date == today)
        assert(stats.rhythmDays.single { it.date == LocalDate.parse("2026-11-24") }.present)
    }

    @Test
    fun streakKeepsYesterdayGraceAndResetsAfterGap() {
        val days = setOf(
            LocalDate.parse("2026-11-23"),
            LocalDate.parse("2026-11-24"),
            LocalDate.parse("2026-11-25"),
            LocalDate.parse("2026-11-27"),
        )
        // 今天 11/27 在场：从今天数，11/26 断了，所以连续是 1。
        assertEquals(1, treeCurrentStreak(days, today))
        // 11/27 不在场、昨天 11/26 也不在：连续已经断了。
        assertEquals(0, treeCurrentStreak(days - LocalDate.parse("2026-11-27"), today))
        // 今天还没到场但昨天在场：宽限到昨天，连续不提前打断。
        assertEquals(
            2,
            treeCurrentStreak(
                setOf(LocalDate.parse("2026-11-25"), LocalDate.parse("2026-11-26")),
                today,
            ),
        )
        assertEquals(3, treeLongestStreak(days))
        assertEquals(0, treeLongestStreak(emptySet()))
    }
}
