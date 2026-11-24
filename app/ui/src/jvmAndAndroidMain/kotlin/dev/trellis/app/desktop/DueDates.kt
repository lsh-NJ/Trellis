package dev.trellis.app.desktop

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 截止时间的显示与换算。
 *
 * 两件事分开放，是因为测试要直接钉住它们：
 *  - [endOfDayMs]：界面上选的是「哪一天」，存的是那天 23:59:59。
 *    用 00:00 当截止时间会出现「今天到期」在凌晨就变逾期。
 *  - [dueLabel]：给人看的一句话。日期越远越具体（11月16日），越近越相对（今天/明天），
 *    逾期不喊「已逾期」——用一个轻一点的「逾期 N 天」。
 *
 * C-16：单日日期全站只有一套写法——[monthDayLabel] 的「11月16日」。
 * 这里以前自己拼 `11-16`，和计划页的「11月16日」、周刻度的「11.16 – 11.22」一起成了三套。
 */
internal fun endOfDayMs(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
    date.atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()

/** C-16：单日统一「11月16日」，不再输出 `11-16` 这种短横线写法。 */
internal fun dateLabel(date: LocalDate): String = monthDayLabel(date.toString())

internal fun dueLabel(
    dueAt: Long?,
    done: Boolean,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    if (dueAt == null) return null
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val dueDay = Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(today, dueDay)
    return when {
        // C-16：「原定」和计划页重排抽屉里同一个词，不再「原本 / 原定」两套。
        done && days < 0 -> "原定 " + dateLabel(dueDay) + " 到期"
        done -> dateLabel(dueDay) + " 完成"
        days == 0L -> "今天到期"
        days == 1L -> "明天到期"
        days > 1L -> dateLabel(dueDay) + " 到期"
        else -> "逾期 " + (-days) + " 天"
    }
}
