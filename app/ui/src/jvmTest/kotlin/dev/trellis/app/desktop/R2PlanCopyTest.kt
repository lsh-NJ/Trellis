package dev.trellis.app.desktop

import dev.trellis.domain.Task
import dev.trellis.domain.TaskId
import dev.trellis.domain.TaskStatus
import dev.trellis.domain.plan.WeekDay
import dev.trellis.domain.plan.WeekDayItem
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R2-B 的纯逻辑钉子：统计口径（B-01/02/03）、日期格式（C-16）、周刻度状态（C-14）、
 * 像素条 hover 数据（C-17）、计划页文案通道（C-04）与时长写法（C-21）。
 *
 * 只测不依赖 Compose 渲染的纯函数，避免把 UI 测试写成截图脆断言。
 */
class R2PlanCopyTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 11, 23) // 周一

    private fun at(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun task(
        id: String,
        done: Boolean = false,
        due: LocalDate? = null,
        completed: LocalDate? = null,
        minutes: Int = 0,
    ): Task = Task(
        id = TaskId(id),
        title = id,
        status = if (done) TaskStatus.DONE else TaskStatus.TODO,
        dueAt = due?.let { at(it, 20) },
        completedAt = completed?.let { at(it, 9) },
        spentMinutes = minutes,
        createdAt = at(today.minusDays(7), 8),
    )

    private fun node(id: String, daysLate: Int, minutes: Int = 15): PlanNodeRow = PlanNodeRow(
        planId = "pln_a",
        planTitle = "计划 A",
        occurrenceId = id,
        title = id,
        chapter = "第一章",
        minutes = minutes,
        day = today.minusDays(daysLate.toLong()).toString(),
        daysLate = daysLate,
    )

    private fun group(vararg nodes: PlanNodeRow): PlanNodeGroup = PlanNodeGroup(
        planId = "pln_a",
        planTitle = "计划 A",
        nodes = nodes.toList(),
        total = nodes.size,
    )

    // ---------------------------------------------------------------- B-01/B-02

    @Test
    fun todayBoardCountsMergeTasksAndPlanNodes() {
        val tasks = listOf(
            task("dueToday", due = today),
            task("overdue", due = today.minusDays(1)),
            task("doneToday", done = true, completed = today, minutes = 30),
            task("doneYesterday", done = true, completed = today.minusDays(1)),
        )
        val counts = todayBoardCounts(
            tasks = tasks,
            planGroups = listOf(group(node("planToday", 0), node("planLate", 2))),
            planDoneToday = 1,
            nowMs = at(today, 10),
            dayStartMs = at(today, 0),
            dayEndMs = at(today, 23),
        )

        // 今天要做 = 任务今天到期 1 + 计划节点今天排到 1；逾期两边各 1。
        assertEquals(1, counts.taskDueToday)
        assertEquals(1, counts.planDueToday)
        assertEquals(2, counts.dueToday)
        assertEquals(1, counts.taskOverdue)
        assertEquals(1, counts.planOverdue)
        assertEquals(2, counts.overdue)
        // 今天完成 = 任务今天完成的 1 + 计划节点今天完成的 1；昨天完成的不算。
        assertEquals(1, counts.taskDoneToday)
        assertEquals(1, counts.planDoneToday)
        assertEquals(2, counts.doneToday)
        assertEquals(30, counts.taskMinutes)
    }

    @Test
    fun todayCompletionPercentIsScopedToTodayAndNeverFakesAnEmptyDay() {
        assertEquals(
            33,
            todayCompletionPercent(
                TodayBoardCounts(
                    taskDueToday = 1, planDueToday = 1,
                    taskOverdue = 1, planOverdue = 1,
                    taskDoneToday = 1, planDoneToday = 1,
                    taskMinutes = 0,
                ),
            ),
        )
        assertNull(
            todayCompletionPercent(
                TodayBoardCounts(0, 0, 0, 0, 0, 0, 0),
            ),
        )
    }

    @Test
    fun weekStreakStopsAtMondayAndNeedsToday() {
        val monday = LocalDate.of(2026, 11, 23)
        val tuesday = monday.plusDays(1)
        val tasks = listOf(
            task("mon", done = true, completed = monday),
            // 上周日完成了，但「本周连续」不应把它算进来。
            task("lastSunday", done = true, completed = monday.minusDays(1)),
        )
        // 今天（周一）有完成 → 连续 1 天。
        assertEquals(1, weekStreakDays(tasks, planDoneToday = false, today = monday, zone = zone))
        // 到了周二、当天没完成 → 0，而不是拿周一的存量凑。
        assertEquals(0, weekStreakDays(tasks, planDoneToday = false, today = tuesday, zone = zone))
        // 周二当天也完成 → 2 天，仍不跨到上周。
        assertEquals(
            2,
            weekStreakDays(
                tasks + task("tue", done = true, completed = tuesday),
                planDoneToday = false,
                today = tuesday,
                zone = zone,
            ),
        )
        // 计划节点今天完成也算今天有记录（后端没给节点完成日）。
        assertEquals(1, weekStreakDays(tasks, planDoneToday = true, today = monday, zone = zone))
    }

    // ---------------------------------------------------------------- C-16

    @Test
    fun singleDatesUseMonthDayAndRangesUseDots() {
        assertEquals("11月16日", monthDayLabel("2026-11-16"))
        assertEquals("not-a-date", monthDayLabel("not-a-date"))
        assertEquals("11.16 – 11.22", isoWeekRangeLabel("2026-W47"))
        // 认不出的周号原样返回，不吞内容。
        assertEquals("下周", isoWeekRangeLabel("下周"))
    }

    // ---------------------------------------------------------------- C-14

    @Test
    fun weekTicksAlwaysContainTheCurrentWeek() {
        val card = PlanWeekCard(
            week = "2026-W47",
            label = "第 1 周",
            state = "past",
            scheduled = true,
            chapter = "第一章",
            units = listOf("单元"),
            rangeLabel = "11.16 – 11.22",
            unitCount = 1,
        )
        val filled = weekTicksWithCurrent(listOf(card), "2026-W47")
        assertEquals(1, filled.size)
        assertEquals("past", filled.first().state)

        val ticks = weekTicksWithCurrent(listOf(card), "2026-W48")
        assertEquals(2, ticks.size)
        val placeholder = ticks.first()
        assertEquals("2026-W48", placeholder.week)
        assertEquals("current", placeholder.state)
        assertEquals("11.23 – 11.29", placeholder.rangeLabel)
        assertTrue(placeholder.placeholder)
    }

    // ---------------------------------------------------------------- C-04

    @Test
    fun planMessagesAreSplitIntoSuccessInfoAndErrorChannels() {
        assertEquals(PlanMessageTone.Success, planMessageTone("已记到今天。", null))
        assertEquals(PlanMessageTone.Success, planMessageTone("复盘已生成：2026-W47", null))
        assertEquals(PlanMessageTone.Info, planMessageTone("这周没有逾期的项。", null))
        assertEquals(PlanMessageTone.Error, planMessageTone("复盘没生成，稍后再试。", null))
        // 和错误提示条同一句：归 error，由页面上的红色条渲染。
        assertEquals(PlanMessageTone.Error, planMessageTone("计划库打不开：x", "计划库打不开：x"))
    }

    // ---------------------------------------------------------------- C-17/C-19/C-21

    @Test
    fun weeklyPixelTasksKeepMinutesSoHoverCanShowTitleAndDuration() {
        val days = listOf(
            WeekDay(
                day = "2026-11-23",
                label = "周一",
                today = true,
                items = listOf(
                    WeekDayItem(occurrenceId = "o1", title = "跑通最小检索", status = "planned", minutes = 30),
                ),
            ),
        )
        val tasks = planWeeklyPixelTasks(days, emptyList(), queueMode = false)
        assertEquals(30, tasks.single().minutes)
        assertEquals("跑通最小检索", tasks.single().title)
    }

    @Test
    fun planNodeCopyUnifiesSourceDurationAndDueLabel() {
        assertEquals("学习计划 · 第一章 · 约 15 分钟", planNodeRowMeta("第一章", 15))
        assertEquals("学习计划", planNodeRowMeta("", 0))
        assertEquals("今天", planNodeDueLabel(0))
        assertEquals("逾期 3 天", planNodeDueLabel(3))
        assertEquals("约 15 分钟", approxMinutesLabel(15))
        assertEquals("▸", dayCardToggleGlyph(expanded = false))
        assertEquals("▾", dayCardToggleGlyph(expanded = true))
    }
}
