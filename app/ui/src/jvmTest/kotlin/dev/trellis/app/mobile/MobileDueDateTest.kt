package dev.trellis.app.mobile

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

/** 待办日期选择：快捷日、月历分栏与文案的纯逻辑。 */
class MobileDueDateTest {
    private val tuesday = LocalDate.of(2026, 12, 29)

    @Test
    fun quickDatesAreRelativeButCarryRealDates() {
        val quick = quickDueDates(tuesday)
        assertEquals(listOf("今天", "明天", "下周一"), quick.map { it.label })
        assertEquals(tuesday, quick[0].date)
        assertEquals(LocalDate.of(2026, 12, 30), quick[1].date)
        assertEquals(LocalDate.of(2027, 1, 4), quick[2].date, "下周一不是简单的 +7 天")
    }

    @Test
    fun quickDatesDoNotRepeatWhenMondayCollidesWithTomorrow() {
        val sunday = LocalDate.of(2026, 12, 27)
        assertEquals(listOf("今天", "明天"), quickDueDates(sunday).map { it.label })
    }

    @Test
    fun monthGridStartsOnMondayAndCoversWholeWeeks() {
        val grid = dueMonthGrid(YearMonth.of(2026, 12))
        assertEquals(35, grid.size)
        assertEquals(LocalDate.of(2026, 11, 30), grid.first())
        assertEquals(DayOfWeek.MONDAY, grid.first().dayOfWeek)
        assertEquals(31, grid.count { it.monthValue == 12 })
    }

    @Test
    fun labelsMatchTheApprovedCopy() {
        assertEquals("今天 · 12月29日 周二", dueDateWithWeekday(tuesday, tuesday))
        assertEquals("12月30日 周三", dueDateWithWeekday(tuesday.plusDays(1), tuesday).removePrefix("明天 · "))
        assertEquals("12/29 周二", dueDateQuickMeta(tuesday))
        assertEquals("排到今天", dueDateActionLabel(tuesday, tuesday))
        assertEquals("排到明天", dueDateActionLabel(tuesday.plusDays(1), tuesday))
        assertEquals("排到 1月4日", dueDateActionLabel(LocalDate.of(2027, 1, 4), tuesday))
    }
}