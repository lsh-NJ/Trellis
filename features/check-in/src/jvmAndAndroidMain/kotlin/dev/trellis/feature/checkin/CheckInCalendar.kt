package dev.trellis.feature.checkin

import dev.trellis.domain.checkin.*
import java.time.LocalDate
import java.time.YearMonth

private fun level(n: Int) = when {
    n >= 30 -> 5
    n >= 14 -> 4
    n >= 7 -> 3
    n >= 3 -> 2
    else -> 1
}

/** Accumulate from the first period, materializing only visible dates. */
internal class CheckInCalendar(
    private val state: CardState,
    private val today: LocalDate,
    private val from: LocalDate = today.minusWeeks(12).minusDays(today.dayOfWeek.value - 1L),
    private val length: Int = 91,
) {
    private val until = from.plusDays(length.toLong())
    private val visible = mutableMapOf<LocalDate, CheckInDay>()
    private var total = 0
    private var longest = 0
    private var streak = 0
    private var monthTotal = 0

    init {
        val month = YearMonth.from(today)
        for (period in state.periods) {
            streak = 0
            val observed = minOf(today, period.frozen ?: today)
            var day = period.start
            while (day <= observed && day in period) {
                val marks = state.marks[day]
                val status = when {
                    !state.due(day) -> DayState.REST
                    state.continuous || !marks.isNullOrEmpty() -> {
                        total++
                        streak++
                        longest = maxOf(longest, streak)
                        if (day.year == month.year && day.monthValue == month.monthValue) monthTotal++
                        DayState.DONE
                    }
                    day < observed -> {
                        streak = 0
                        DayState.MISSED
                    }
                    else -> DayState.PENDING
                }
                if (day >= from && day < until) {
                    visible[day] = CheckInDay(
                        day.toString(), status, if (status == DayState.DONE) level(streak) else 0,
                        !marks.isNullOrEmpty() && marks.values.all { it }, marks?.keys?.toSet().orEmpty(),
                    )
                }
                day = day.plusDays(1)
            }
            if (period.end != null && period.frozen == null) {
                val interrupted = checkNotNull(period.end)
                if (interrupted <= today) {
                    streak = 0
                    visible[interrupted] = CheckInDay(interrupted.toString(), DayState.INTERRUPTED)
                }
            }
        }
    }

    private fun cell(day: LocalDate) = visible[day] ?: CheckInDay(
        day.toString(), if (day > today) DayState.FUTURE else DayState.OUTSIDE,
    )

    fun cells() = List(length) { cell(from.plusDays(it.toLong())) }

    fun card(id: String) = CheckInCard(
        id, state.version, state.config.copy(weekdays = state.weekdays(today).toSet(), links = state.config.links.toSet()),
        state.archivedOn != null, state.interruptedOn != null, state.canChangeMode,
        state.periods.last().start.toString(),
        streak, total, longest, monthTotal, cell(today), cells(), state.weekdays(today.plusDays(1)).toSet(),
    )
}
