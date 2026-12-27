package dev.trellis.feature.checkin

import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import java.nio.file.Path
import java.sql.SQLException
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One owner per home. Pass the host clock's today and nowMs, including simulated time. */
fun openSqliteCheckInService(
    databasePath: Path,
    today: () -> LocalDate,
    nowMs: () -> Long,
    linkExists: (CheckInLink) -> Boolean = { true },
): SqliteCheckInService {
    val connection = connect(databasePath)
    return try {
        SqliteCheckInService(CheckInDatabase(connection), today, nowMs, linkExists)
    } catch (failure: Throwable) {
        connection.close()
        throw failure
    }
}

class SqliteCheckInService internal constructor(
    private val db: CheckInDatabase,
    private val today: () -> LocalDate,
    private val nowMs: () -> Long,
    private val linkExists: (CheckInLink) -> Boolean,
) : CheckInService, AutoCloseable {
    private val lock = Any()
    private var closed = false
    private val records = mutableMapOf<String, Stored>()
    private val histories = mutableMapOf<String, MutableList<Event>>()
    private val states = mutableMapOf<String, CardState>()
    private val conflicts = mutableMapOf<String, Set<String>>()
    private var order = emptyList<String>()
    private var highWater = 0L
    private val summaries = mutableMapOf<String, CheckInCard>()

    init { publish(db.read()) }

    private suspend fun <T> locked(block: () -> T): T = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(!closed)
            block()
        }
    }

    /** Out-of-order delivery may resolve earlier missing dependencies; replay affected cards only. */
    private fun publish(batch: List<Stored>) {
        for (stored in batch) {
            val e = stored.event
            records[e.id] = stored
            highWater = maxOf(highWater, e.seq)
            histories.getOrPut(e.card) { mutableListOf() }.add(e)
        }
        for (id in batch.map { it.event.card }.distinct()) {
            summaries.remove(id)
            val events = histories.getValue(id)
            events.sortWith(eventOrder)
            val issues = mutableSetOf<String>()
            replay(events, issues)?.let { states[id] = it }
            conflicts[id] = issues
        }
        if (batch.any { it.event.request.command is Create || it.event.request.command is Move }) {
            order = orderedCards(records.values.map { it.event }.sortedWith(eventOrder))
        }
    }

    override suspend fun submit(request: CheckInRequest): CheckInResult = locked {
        records[request.requestId]?.let {
            return@locked if (it.event.request == request) CheckInResult.SAVED else CheckInResult.REJECTED
        }
        if (request.expectedDate != today().toString()) return@locked CheckInResult.STALE
        val stored = try {
            val mode = if (request.command is Confirm) states[request.cardId]?.config?.mode else null
            val event = Event(1, highWater + 1, db.actor, nowMs(), request, mode)
            // Detach mutable caller-owned sets before retaining an immutable wire record.
            Stored.decode(event.id, Stored(event).wire)
        } catch (_: IllegalArgumentException) {
            return@locked CheckInResult.REJECTED
        } catch (_: DateTimeParseException) {
            return@locked CheckInResult.REJECTED
        }
        val e = stored.event
        val c = e.request.command
        val history = histories[e.card].orEmpty()
        if (c is Create) {
            if (e.card in states || !c.links.all(linkExists)) return@locked CheckInResult.REJECTED
        } else {
            if (c is Link && c.enabled && !linkExists(c.target)) return@locked CheckInResult.REJECTED
            if (c is Confirm && c.source?.let(linkExists) == false) return@locked CheckInResult.STALE
            if (c is Move && (c.beforeId == e.card || c.beforeId != null && c.beforeId !in states)) {
                return@locked CheckInResult.REJECTED
            }
            val candidate = replay(history, mutableSetOf()) ?: return@locked CheckInResult.REJECTED
            val result = candidate.apply(e, local = true)
            if (result != CheckInResult.SAVED) return@locked result
        }
        try {
            db.append(listOf(stored))
        } catch (_: SQLException) {
            return@locked CheckInResult.STORAGE_ERROR
        }
        publish(listOf(stored))
        CheckInResult.SAVED
    }

    override suspend fun cards(archived: Boolean, linkedTo: CheckInLink?): List<CheckInCard> = locked {
        val now = today()
        val stamp = now.toString()
        order.mapNotNull { id ->
            val state = states.getValue(id)
            if ((state.archivedOn != null) != archived || linkedTo != null && linkedTo !in state.config.links) null
            else summaries[id]?.takeIf { it.today.date == stamp }
                ?: CheckInCalendar(state, now).card(id).also { summaries[id] = it }
        }
    }

    override suspend fun month(cardId: String, yearMonth: String): List<CheckInDay> = locked {
        val month = YearMonth.parse(yearMonth)
        val state = states[cardId] ?: return@locked emptyList()
        CheckInCalendar(state, today(), month.atDay(1), month.lengthOfMonth()).cells()
    }

    suspend fun exportEvents(): Map<String, ByteArray> = locked {
        records.mapValues { it.value.wire.toByteArray() }
    }

    /** Validate the entire batch before committing. Never overwrite an existing event ID. */
    suspend fun importEvents(events: Map<String, ByteArray>): Int = locked {
        val batch = events.mapNotNull { (id, bytes) ->
            require(bytes.size <= 65536)
            val wire = bytes.decodeToString(throwOnInvalidSequence = true)
            val known = records[id]
            if (known == null) Stored.decode(id, wire)
            else {
                require(known.wire == wire) { "打卡事件 ID 冲突 $id" }
                null
            }
        }
        if (batch.isNotEmpty()) {
            db.append(batch)
            publish(batch)
        }
        batch.size
    }

    suspend fun unresolvedEventIds(): Set<String> = locked { conflicts.values.flatten().toSet() }

    override fun close() = synchronized(lock) {
        if (!closed) {
            closed = true
            db.close()
        }
    }
}
