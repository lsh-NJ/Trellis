package dev.trellis.feature.checkin

import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import dev.trellis.domain.plan.tree.PlanNodeKind
import java.time.LocalDate
import java.util.TreeMap
import java.util.UUID
import kotlinx.serialization.Serializable

internal fun date(text: String): LocalDate {
    require(text.length == 10)
    return LocalDate.parse(text).also { require(it.year in 1..9999) }
}

internal fun validId(id: String) = id.isNotBlank() && id.length <= 256
private fun CheckInLink.valid() = validId(plan.value) && validId(node.id) &&
    (node.kind != PlanNodeKind.PLAN || plan.value == node.id)
private fun Set<Int>.validDays() = isNotEmpty() && all { it in 1..7 }

@Serializable
internal data class Event(
    val schema: Int,
    val seq: Long,
    val actor: String,
    val occurredMs: Long,
    val request: CheckInRequest,
    val confirmationMode: CheckInMode?,
) {
    val id get() = request.requestId
    val card get() = request.cardId
    val day get() = date(request.expectedDate)

    fun validate() {
        require(schema == 1 && seq in 1 until Long.MAX_VALUE && validId(actor) && validId(card))
        require(UUID.fromString(id).toString() == id)
        val today = day
        require((request.command is Confirm) == (confirmationMode != null))
        val version = request.expectedVersion
        when (val c = request.command) {
            is Create -> {
                require(version == null && date(c.start) <= today && c.weekdays.validDays())
                require(c.name.isNotBlank() && c.icon.isNotBlank() && c.color.isNotBlank())
                require(c.links.all { it.valid() })
                require(c.mode == CheckInMode.DAILY || c.weekdays.size == 7)
            }
            is Edit -> require(listOfNotNull(c.name, c.icon, c.color, c.description).isNotEmpty() &&
                listOfNotNull(c.name, c.icon, c.color).none { it.isBlank() })
            is Schedule -> require(c.weekdays.validDays())
            is Confirm -> {
                require(if (c.backfill) date(c.date) < today else date(c.date) == today)
                require(c.source?.valid() != false)
            }
            is Undo -> require(date(c.date) <= today && c.observed.isNotEmpty())
            is Link -> require(c.target.valid())
            is Move -> require(c.beforeId?.let(::validId) != false)
            is Lifecycle, is ChangeMode -> require(!version.isNullOrBlank())
        }
    }
}

internal val eventOrder = compareBy<Event>({ it.seq }, { it.actor }, { it.id })

/** Half-open intervals. Archiving freezes the observation date, interrupting excludes that day. */
internal data class Period(
    val start: LocalDate,
    var end: LocalDate? = null,
    var frozen: LocalDate? = null,
) {
    operator fun contains(day: LocalDate) = day >= start && (end == null || day < end)
}

internal class CardState(first: Event) {
    var config = first.request.command as Create
    var version = first.id
    var archivedOn: LocalDate? = null
    var interruptedOn: LocalDate? = null
    val periods = mutableListOf(Period(date(config.start)))
    private val schedules = TreeMap<LocalDate, Set<Int>>().apply { put(periods.first().start, config.weekdays) }
    val marks = mutableMapOf<LocalDate, MutableMap<String, Boolean>>()
    private val withdrawn = mutableMapOf<String, LocalDate>()
    private var everConfirmed = false
    val continuous get() = config.mode == CheckInMode.CONTINUOUS
    val canChangeMode get() = !continuous && !everConfirmed && periods.size == 1 && archivedOn == null
    fun weekdays(day: LocalDate): Set<Int> = schedules.floorEntry(day)?.value ?: config.weekdays
    fun due(day: LocalDate) = continuous || day.dayOfWeek.value in weekdays(day)

    /** Incoming independent confirmations must coexist, including ones later selectively undone. */
    fun apply(event: Event, local: Boolean): CheckInResult {
        val request = event.request
        val c = request.command
        val day = event.day
        if (request.expectedVersion != null && request.expectedVersion != version &&
            (local || c is Lifecycle || c is ChangeMode)) return CheckInResult.STALE
        if (archivedOn != null && c !is Lifecycle && (local || c !is Confirm)) return CheckInResult.REJECTED
        when (c) {
            is Create -> return CheckInResult.REJECTED
            is Edit -> config = config.copy(
                name = c.name ?: config.name, icon = c.icon ?: config.icon,
                color = c.color ?: config.color, description = c.description ?: config.description,
            )
            is ChangeMode -> {
                if (!canChangeMode || c.mode == config.mode) return CheckInResult.REJECTED
                config = config.copy(mode = c.mode, weekdays = (1..7).toSet())
                schedules.clear()
                version = event.id
            }
            is Schedule -> {
                if (continuous) return CheckInResult.REJECTED
                schedules[day.plusDays(1)] = c.weekdays
            }
            is Confirm -> {
                if (event.confirmationMode != config.mode) return CheckInResult.STALE
                val target = date(c.date)
                // A same-day reopen starts tomorrow. Today's cell belongs to the frozen period.
                if (!c.backfill && target < periods.last().start && local) return CheckInResult.REJECTED
                if (local && c.source != null && c.source !in config.links) return CheckInResult.STALE
                if ((continuous && c.backfill) || !due(target) || periods.none { target in it }) {
                    return CheckInResult.REJECTED
                }
                val active = marks.getOrPut(target) { mutableMapOf() }
                if (local && active.isNotEmpty()) return CheckInResult.ALREADY_CONFIRMED
                active[event.id] = c.backfill
                everConfirmed = true
            }
            is Undo -> {
                val target = date(c.date)
                val active = marks[target] ?: return CheckInResult.STALE
                // Concurrent undos may refer to the same facts. Missing predecessors still need replay.
                if (local && !active.keys.containsAll(c.observed)) return CheckInResult.STALE
                val missing = c.observed.any { it !in active && withdrawn[it] != target }
                for (id in c.observed) if (active.remove(id) != null) withdrawn[id] = target
                if (missing) return CheckInResult.STALE
            }
            is Link -> config = config.copy(links = if (c.enabled) config.links + c.target else config.links - c.target)
            is Move -> Unit // Global order has its own projection.
            is Lifecycle -> {
                val current = periods.last()
                if (day < current.start || day < (interruptedOn ?: current.start)) return CheckInResult.STALE
                when (c.action) {
                    Transition.ARCHIVE -> {
                        if (archivedOn != null) return CheckInResult.REJECTED
                        archivedOn = day
                        if (current.end == null) {
                            current.end = day.plusDays(1)
                            current.frozen = day
                        }
                    }
                    Transition.INTERRUPT -> {
                        if (!continuous || current.end != null) return CheckInResult.REJECTED
                        interruptedOn = day
                        current.end = day
                    }
                    Transition.RESTART -> {
                        if (archivedOn != null || interruptedOn == null || day <= interruptedOn) return CheckInResult.REJECTED
                        periods += Period(day)
                        interruptedOn = null
                    }
                    Transition.REOPEN -> {
                        val closed = archivedOn ?: return CheckInResult.REJECTED
                        if (day < closed) return CheckInResult.STALE
                        periods += Period(maxOf(day, closed.plusDays(1)))
                        archivedOn = null
                        interruptedOn = null
                    }
                }
                version = event.id
            }
        }
        return CheckInResult.SAVED
    }
}

internal fun replay(events: List<Event>, conflicts: MutableSet<String>): CardState? {
    var state: CardState? = null
    // An offline daily confirmation wins over a concurrent change to continuous mode.
    // Never reinterpret an existing daily mark as a continuous-mode confirmation.
    val hasDailyHistory = events.any { it.confirmationMode == CheckInMode.DAILY }
    for (e in events) {
        if (hasDailyHistory && e.request.command is ChangeMode) {
            conflicts.add(e.id)
            continue
        }
        if (state == null && e.request.command is Create) state = CardState(e)
        else if (state?.apply(e, local = false) != CheckInResult.SAVED) conflicts.add(e.id)
    }
    return state
}

internal fun orderedCards(events: List<Event>): List<String> {
    val ids = mutableListOf<String>()
    for (e in events) when (val c = e.request.command) {
        is Create -> if (e.card !in ids) ids.add(e.card)
        is Move -> if (c.beforeId != e.card && ids.remove(e.card)) {
            val at = ids.indexOf(c.beforeId)
            ids.add(if (at < 0) ids.size else at, e.card)
        }
        else -> Unit
    }
    return ids
}
