package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R3-B 计划页的纯逻辑钉子（C-05 / C-07 / C-12）。
 *
 * 只测不依赖 Compose 渲染的部分：周号人话化、阶段栏滚动条几何、复盘提醒的显示条件。
 * 避免把 UI 断言写成截图脆断言。
 */
class R3PlanTest {

    private fun card(week: String): PlanWeekCard = PlanWeekCard(
        week = week,
        label = "第 N 周",
        state = "future",
        scheduled = true,
        chapter = "",
        units = emptyList(),
        rangeLabel = "",
        unitCount = 0,
    )

    // ---------------------------------------------------------------- C-05 复盘周号

    @Test
    fun reviewWeekBecomesOrdinalAndRange() {
        val cards = listOf(card("2026-W45"), card("2026-W46"), card("2026-W47"))
        assertEquals("第 3 周（11.16 – 11.22）", planWeekHumanLabel("2026-W47", cards))
        assertEquals("第 1 周（11.02 – 11.08）", planWeekHumanLabel("2026-W45", cards))
    }

    @Test
    fun reviewWeekOutsideCardsFallsBackToRangeOnly() {
        // 欠复盘的是更早的周（已不在当前周卡里）：只给日期区间，绝不露 ISO 周号。
        val cards = listOf(card("2026-W47"))
        assertEquals("11.09 – 11.15", planWeekHumanLabel("2026-W46", cards))
    }

    @Test
    fun reviewWeekMalformedIsReturnedAsIs() {
        // 解析不了就原样返回，不吞掉异常输入（页面至少还能看出后台给了什么）。
        assertEquals("下周", planWeekHumanLabel("下周", emptyList()))
        assertEquals("", planWeekHumanLabel("  ", emptyList()))
    }

    @Test
    fun isoWeekRangeLabelUsesSameDateFormat() {
        assertEquals("11.16 – 11.22", isoWeekRangeLabel("2026-W47"))
        // ISO 周跨年：2027-W01 从 2027-01-04 开始（2026 最后一周是 W53）。
        assertEquals("01.04 – 01.10", isoWeekRangeLabel("2027-W01"))
    }

    // ---------------------------------------------------------------- C-07 阶段栏

    @Test
    fun stageSpanLabelReadsAsDateRange() {
        // 阶段区间用日期，不和页面上的「第 N 周（11.16 – 11.22）」冲突。
        assertEquals("11.16 – 11.29", isoWeekSpanLabel("2026-W47", "2026-W48"))
        assertEquals("", isoWeekSpanLabel(null, "2026-W48"))
        // 解析不了时保持原样（老计划的阶段周号可能不是标准格式）。
        assertEquals("W44 – W48", isoWeekSpanLabel("W44", "W48"))
    }

    @Test
    fun stageRailHasNoBarWhenContentFits() {
        val bar = stageRailScrollBar(value = 0, max = 0, viewportPx = 320f)
        assertFalse(bar.visible, "内容没超出视口时不该画滚动条")
        assertNull(stageRailScrollHint(0), "不能滚就不要给「可滚动」假提示")
    }

    @Test
    fun stageRailBarTracksScrollPosition() {
        val atTop = stageRailScrollBar(value = 0, max = 100, viewportPx = 300f)
        assertTrue(atTop.visible)
        assertEquals(0f, atTop.startFraction)
        assertTrue(atTop.sizeFraction > 0f && atTop.sizeFraction < 1f)

        val atBottom = stageRailScrollBar(value = 100, max = 100, viewportPx = 300f)
        // 滑块顶 = 进度 × (1 - 滑块高)；到底时正好贴在轨道底部。
        assertEquals(1f - atBottom.sizeFraction, atBottom.startFraction, absoluteTolerance = 0.0001f)

        val middle = stageRailScrollBar(value = 50, max = 100, viewportPx = 300f)
        assertTrue(middle.startFraction > atTop.startFraction)
        assertTrue(middle.startFraction < atBottom.startFraction)
        assertNotNull(stageRailScrollHint(100))
    }

    @Test
    fun stageRailBarClampsTinyViewport() {
        // 视口被压到很小时滑块最矮只占 8%，但仍然可见、位置不越界。
        val bar = stageRailScrollBar(value = 999, max = 999_999, viewportPx = 10f)
        assertTrue(bar.visible)
        assertTrue(bar.sizeFraction >= 0.08f)
        assertTrue(bar.startFraction in 0f..1f)
    }

    // ---------------------------------------------------------------- C-12 复盘提醒

    @Test
    fun reviewNudgeOnlyWhenThereIsSomethingToDo() {
        assertFalse(planReviewNeedsTopNudge(pendingWeek = null, reviewableWeek = null))
        assertTrue(planReviewNeedsTopNudge(pendingWeek = "2026-W46", reviewableWeek = null))
        // 周日当天：本周还没复盘，reviewableWeek 有值。
        assertTrue(planReviewNeedsTopNudge(pendingWeek = null, reviewableWeek = "2026-W47"))
        assertTrue(planReviewNeedsTopNudge(pendingWeek = "2026-W46", reviewableWeek = "2026-W47"))
    }
}
