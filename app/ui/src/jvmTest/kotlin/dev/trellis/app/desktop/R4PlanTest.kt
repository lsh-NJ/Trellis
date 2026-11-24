package dev.trellis.app.desktop

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R4-B 计划/目标/活动的纯逻辑钉子。
 *
 * 覆盖：C-16 日期格式收敛、C-18 像素条宽度预算、C-22/C-30 空态去重与称呼、
 * C-28 时长单位、C-26 目标弹窗校验、F-35 活动页「今天」去重与时间轴说明。
 * 只测不依赖 Compose 渲染的函数，不写脆弱的截图断言。
 */
class R4PlanTest {

    private val zone: ZoneId = ZoneOffset.UTC

    private fun nowMs(day: String): Long =
        LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun dueMs(day: String): Long =
        LocalDate.parse(day).atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()

    // ---------------------------------------------------------------- C-16 日期格式

    @Test
    fun singleDateIsWrittenAsMonthDay() {
        assertEquals("11月16日", monthDayLabel("2026-11-16"))
        assertEquals("1月5日", monthDayLabel("2027-01-05"))
        // 解析不了就原样返回，不吞异常输入。
        assertEquals("下周", monthDayLabel("下周"))
    }

    @Test
    fun weekRangeUsesDottedMonthDay() {
        assertEquals("11.16 – 11.22", isoWeekRangeLabel("2026-W47"))
        // 周号解析不了时原样返回，不抛。
        assertEquals("W47", isoWeekRangeLabel("W47"))
    }

    @Test
    fun dueLabelUsesTheSameSingleDateFormat() {
        val today = "2026-11-16"
        // 远期用「11月20日 到期」，不再出现 `11-20`。
        assertEquals("11月20日 到期", dueLabel(dueMs("2026-11-20"), done = false, nowMs = nowMs(today), zone = zone))
        // 已完成但没赶上：原定 + 同一种日期写法（措辞从「原本」统一成「原定」）。
        assertEquals("原定 11月14日 到期", dueLabel(dueMs("2026-11-14"), done = true, nowMs = nowMs(today), zone = zone))
        assertEquals("11月17日 完成", dueLabel(dueMs("2026-11-17"), done = true, nowMs = nowMs(today), zone = zone))
        assertFalse(
            dueLabel(dueMs("2026-11-20"), done = false, nowMs = nowMs(today), zone = zone)!!.contains("11-20"),
            "单日日期不该再出现 `11-20` 这种短横线写法",
        )
    }

    @Test
    fun weekDerivedChapterDoesNotLeakIsoWeek() {
        // 后端「这周没单元」时的兜底值：`2026-W44 · 11.16 – 11.22`，不能原样露给用户。
        assertNull(planChapterLabel("2026-W44 · 11.16 – 11.22", "2026-W44", "11.16 – 11.22"))
        assertNull(planChapterLabel("2026-W44", "2026-W44", "11.16 – 11.22"))
        // 真章节名保留；只是恰好等于区间时才去重。
        assertEquals("第 2 章 · 检索", planChapterLabel("第 2 章 · 检索", "2026-W44", "11.16 – 11.22"))
        assertNull(planChapterLabel("", "2026-W44", "11.16 – 11.22"))
        // 带周号前缀但后缀是人话区间：保留区间，不露周号。
        assertEquals(
            "11.09 – 11.15",
            planChapterLabel("2026-W45 · 11.09 – 11.15", "2026-W45", "11.16 – 11.22"),
        )
    }

    @Test
    fun rearrangeHintsAlsoHideIsoWeekAndDashDates() {
        assertEquals("30 分钟 · 原定 11月16日", rearrangeOccurrenceHint("", 30, "2026-11-16"))
        assertEquals(
            "第 3 节 · 45 分钟 · 原定 11月17日",
            rearrangeOccurrenceHint("第 3 节", 45, "2026-11-17"),
        )
        assertEquals("11.02 – 11.08 欠下 · 25 分钟", rearrangeBacklogHint("2026-W45", 25))
        assertFalse(rearrangeBacklogHint("2026-W45", 25).contains("W45"))
    }

    // ---------------------------------------------------------------- C-28 时长单位

    @Test
    fun dragLabelsUseMinutesInsteadOfPrime() {
        assertEquals("30 分钟", planDragMinutesLabel(30))
        assertFalse(planDragMinutesLabel(30).contains("′"))
    }

    // ---------------------------------------------------------------- C-18 像素条宽度

    private fun samplePixelTasks(count: Int): List<PlanWeeklyPixelTask> =
        (1..count).map { index ->
            PlanWeeklyPixelTask(
                id = index.toString(),
                title = "任务 $index",
                weight = if (index % 3 == 0) 3 else 1,
                state = PlanWeeklyPixelState.TODO,
                minutes = 20,
            )
        }

    @Test
    fun pixelPackingHonorsTheWidthBudgetWhenItCan() {
        val tasks = samplePixelTasks(8)
        val natural = assertNotNull(packWeeklyPixelTasks(tasks), "默认（无上限）应有解")
        // 预算放到自然宽度上：结果不变。
        val unbounded = assertNotNull(packWeeklyPixelTasks(tasks, maxUnits = natural.width))
        assertEquals(natural.width, unbounded.width)
        // 预算收紧到 6 格：能降行就降行，结果宽度必须 ≤ 6。
        val narrow = assertNotNull(packWeeklyPixelTasks(tasks, maxUnits = 6))
        assertTrue(narrow.width <= 6, "窄窗下像素条宽度应压进预算，实际 ${narrow.width}")
    }

    @Test
    fun pixelPackingKeepsSomePackingEvenWhenBudgetIsImpossible() {
        // 预算小到任何解都放不下：宁可挤一点也不能让整块进度消失。
        val packing = assertNotNull(packWeeklyPixelTasks(samplePixelTasks(9), maxUnits = 1))
        assertTrue(packing.width >= 1)
    }

    @Test
    fun pixelWidthBudgetShrinksWithTheWindow() {
        val wide = pixelMaxUnitsForWidth(1120f, showLegend = true)
        val narrow = pixelMaxUnitsForWidth(420f, showLegend = true)
        assertTrue(wide > narrow, "宽窗能铺的格数应更多：$wide vs $narrow")
        assertTrue(narrow >= 1)
        // 图例在窄窗下折叠，像素条因此能多拿一点宽度。
        assertTrue(pixelMaxUnitsForWidth(420f, showLegend = false) > narrow)
        assertTrue(pixelLegendVisible(1120f))
        assertFalse(pixelLegendVisible(400f))
    }

    // ---------------------------------------------------------------- C-22 / C-30 空态

    @Test
    fun queueModeEmptyCopyIsNotRepeated() {
        // 队列卡已经说了「这一周还没有节点」，日折叠卡不再叠第二条空文案。
        assertNull(planDayAccordionEmptyCopy(onlyCompleted = true, queueEmpty = true))
        // 队列里有节点、但一条都没完成：这时「还没有完成记录」是有信息量的。
        assertEquals("这一周还没有完成记录。", planDayAccordionEmptyCopy(onlyCompleted = true, queueEmpty = false))
        // 普通日视图：这一周没排内容。
        assertEquals("这一周还没有排内容。", planDayAccordionEmptyCopy(onlyCompleted = false, queueEmpty = false))
    }

    // ---------------------------------------------------------------- C-26 目标弹窗校验

    @Test
    fun goalFormValidatesInPlace() {
        assertEquals("标题不能为空。", goalFormError("  ", ""))
        assertNull(goalFormError("读完一本书", ""))
        assertNull(goalFormError("读完一本书", "2027-05-01"))
        val badDeadline = assertNotNull(goalFormError("读完一本书", "05/01"))
        assertTrue(badDeadline.contains("YYYY-MM-DD"), "截止日期错误要给出格式示例：$badDeadline")
    }

    // ---------------------------------------------------------------- F-35 活动页

    @Test
    fun activitySubtitleDoesNotRepeatToday() {
        val day = LocalDate.parse("2026-11-24")
        // 日/任务视图的日期在下面日期行，副标题不再重复。
        assertEquals("", activitySubtitle(ActivityMode.Day, day, day, day))
        assertEquals("", activitySubtitle(ActivityMode.Task, day, day, day))
        // dayShortLabel 是 `M.d`，不补前导零（和计划页周区间同一写法）。
        assertEquals("11.1 – 11.24", activitySubtitle(ActivityMode.Range, day, LocalDate.parse("2026-11-01"), day))
        assertEquals("分类规则", activitySubtitle(ActivityMode.Rules, day, day, day))
    }

    @Test
    fun timelineCaptionOnlyShowsWithData() {
        assertNull(timelineCaption(hasSegments = false), "空数据下不描述不存在的「每小时一行」")
        val caption = assertNotNull(timelineCaption(hasSegments = true))
        assertTrue(caption.contains("每小时一行"))
    }
}
