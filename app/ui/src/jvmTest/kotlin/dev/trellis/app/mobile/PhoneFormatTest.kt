package dev.trellis.app.mobile

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 截止时间是“这一天结束前”，不是“这一天开始”。 */
class PhoneFormatTest {

    @Test
    fun endOfDayIsAfterStartOfDayAndBeforeNextDay() {
        val day = LocalDate.of(2026, 11, 21)
        assertTrue(endOfDayMs(day) > startOfDayMs(day))
        assertTrue(endOfDayMs(day) < startOfDayMs(day.plusDays(1)))
        assertEquals(0L, (endOfDayMs(day) - startOfDayMs(day)) % 1_000L)
    }

    @Test
    fun todayDueDateIsNotAlreadyOverdueAtNoon() {
        val day = LocalDate.of(2026, 11, 21)
        val noon = day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue(endOfDayMs(day) > noon, "今天 23:59 到期不应该在中午就逾期")
    }

    @Test
    fun endOfDayStoredForADayShowsOnlyDayName() {
        val day = LocalDate.of(2026, 11, 21)
        val zone = java.time.ZoneId.systemDefault()
        val noon = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals("今天", dueLabel(endOfDayMs(day), noon))
        assertEquals("明天", dueLabel(endOfDayMs(day.plusDays(1)), noon))
        assertEquals("今天 20:51", dueLabel(day.atTime(20, 51).atZone(zone).toInstant().toEpochMilli(), noon))
    }
}
