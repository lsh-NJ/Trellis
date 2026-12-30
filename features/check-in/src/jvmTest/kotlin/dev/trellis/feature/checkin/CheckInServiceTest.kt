package dev.trellis.feature.checkin

import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import dev.trellis.domain.checkin.CheckInResult.*
import dev.trellis.domain.plan.tree.*
import java.nio.file.Files
import java.sql.DriverManager
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.test.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest

class CheckInServiceTest {
    private val home = Files.createTempDirectory("check-in-test")
    private var now = LocalDate.parse("2026-12-28") // Monday
    private val day get() = now.toString()
    private val root = CheckInLink(TreePlanId("p"), PlanNodeRef(PlanNodeKind.PLAN, "p"))
    private val topic = CheckInLink(TreePlanId("p"), PlanNodeRef(PlanNodeKind.THEME, "os"))
    private val path = home.resolve("check-ins/check-in.db")
    private fun open(name: String = "check-in.db") = openSqliteCheckInService(
        path.resolveSibling(name), { now }, { now.atStartOfDay(ZoneId.of("America/New_York")).toInstant().toEpochMilli() },
    ) { it == root || it == topic }

    private var db = open()
    @AfterTest fun cleanup() {
        db.close()
        home.toFile().deleteRecursively()
    }

    private fun request(c: CheckInCommand, id: String = "a", version: String? = null) =
        CheckInRequest(UUID.randomUUID().toString(), id, c, day, version)

    private suspend fun card() = (db.cards() + db.cards(archived = true)).single()
    private suspend fun save(c: CheckInCommand, id: String = "a") {
        val version = if (c is Lifecycle || c is ChangeMode) card().version else null
        assertEquals(SAVED, db.submit(request(c, id, version)), c.toString())
    }

    private suspend fun stats(streak: Int, total: Int, longest: Int = streak) {
        val c = card()
        assertEquals(listOf(streak, total, longest), listOf(c.streak, c.total, c.longest))
    }

    @Test fun morningRunAcrossYearAndRestart() = runTest {
        save(Create("晨跑", day, weekdays = setOf(1, 3, 5)))
        save(Confirm(day))
        now = now.plusDays(2)
        save(Confirm(day))
        now = now.plusDays(1)
        assertEquals(DayState.REST, card().today.state)
        assertEquals(REJECTED, db.submit(request(Confirm(day))))
        now = now.plusDays(1)
        stats(2, 2)
        assertEquals(DayState.PENDING, card().today.state)
        val friday = day
        now = now.plusDays(1)
        stats(0, 2, 2)
        save(Confirm(friday, backfill = true))
        stats(3, 3)
        val first = db.month("a", "2027-01").first()
        assertTrue(first.backfilled)
        assertEquals(2, first.level)
        assertEquals(1, card().monthTotal)
        save(Undo(friday, first.confirmationIds))
        stats(0, 2, 2)
        val snapshot = card()
        db.close()
        db = open()
        assertEquals(snapshot, card())
        assertEquals(DayState.MISSED, db.month("a", "2027-01").first().state)
    }

    @Test fun undoRebuildsAllLevelsAndLongest() = runTest {
        val start = now.minusDays(29)
        save(Create("阅读", start.toString()))
        stats(0, 0)
        repeat(30) { save(Confirm(start.plusDays(it.toLong()).toString(), backfill = it < 29)) }
        val days = card().heatmap.filter { it.state == DayState.DONE }
        assertEquals(listOf(1, 2, 3, 4, 5), listOf(1, 3, 7, 14, 30).map { days[it - 1].level })
        val split = days[14]
        save(Undo(split.date, split.confirmationIds))
        stats(15, 29, 15)
        save(Confirm(split.date, backfill = true))
        stats(30, 30)
        assertEquals(5, card().today.level)
    }

    @Test fun weeklyRulesAreProspectiveAndModesLock() = runTest {
        save(Create("阅读", day))
        save(Confirm(day))
        now = now.plusDays(1)
        save(Schedule(setOf(3)))
        save(Schedule(setOf(5)))
        assertEquals(setOf(5), card().nextWeekdays)
        assertEquals(DayState.PENDING, card().today.state)
        now = now.plusDays(1)
        assertEquals(DayState.REST, card().today.state)
        stats(0, 1, 1)
        assertEquals(REJECTED, db.submit(request(ChangeMode(CheckInMode.CONTINUOUS), version = card().version)))
        assertEquals(REJECTED, db.submit(request(Schedule(emptySet()))))
    }

    @Test fun continuousConfirmUndoAndInterrupt() = runTest {
        save(Create("戒糖", day))
        save(ChangeMode(CheckInMode.CONTINUOUS))
        now = now.plusDays(3)
        stats(4, 4)
        save(Confirm(day))
        save(Undo(day, card().today.confirmationIds))
        stats(4, 4)
        assertTrue(card().today.confirmationIds.isEmpty())
        assertEquals(REJECTED, db.submit(request(Schedule(setOf(1)))))
        assertEquals(REJECTED, db.submit(request(Confirm(now.minusDays(1).toString(), true))))
        save(Lifecycle(Transition.INTERRUPT))
        stats(0, 3, 3)
        assertEquals(DayState.INTERRUPTED, card().today.state)
        assertEquals(REJECTED, db.submit(request(Lifecycle(Transition.RESTART), version = card().version)))
        now = now.plusDays(1)
        save(Lifecycle(Transition.RESTART))
        stats(1, 4, 3)
    }

    @Test fun windowDoesNotResetStreakOrUseElapsedHours() = runTest {
        now = LocalDate.parse("2027-01-03")
        save(Create("坚持", now.minusDays(99).toString(), CheckInMode.CONTINUOUS))
        stats(100, 100)
        val grid = card().heatmap
        assertEquals(91, grid.size)
        assertEquals(1, date(grid.first().date).dayOfWeek.value)
        assertEquals(3, grid.first().level) // Day 10 of 100 is the first visible day.
        assertEquals(5, grid.last().level)
        now = LocalDate.parse("2027-03-15") // New York DST
        stats(171, 171)
    }

    @Test fun archivingFreezesAndSeparatesPeriods() = runTest {
        save(Create("戒糖", now.minusDays(1).toString(), CheckInMode.CONTINUOUS))
        val old = card().version
        save(Lifecycle(Transition.ARCHIVE))
        assertTrue(db.cards().isEmpty())
        now = now.plusMonths(1)
        stats(2, 2)
        assertEquals(REJECTED, db.submit(request(Confirm(day))))
        assertEquals(STALE, db.submit(request(Lifecycle(Transition.REOPEN), version = old)))
        save(Lifecycle(Transition.REOPEN))
        stats(1, 3, 2)
        assertEquals(REJECTED, db.submit(request(Confirm(now.minusDays(4).toString(), true))))
    }

    @Test fun orderAndIndependentLinks() = runTest {
        save(Create("OS", day, links = setOf(root)))
        save(Link(topic, true))
        save(Create("阅读", day), "b")
        save(Move("a"), "b")
        save(Edit(description = "试卷"))
        save(Confirm(day, source = topic))
        assertEquals(ALREADY_CONFIRMED, db.submit(request(Confirm(day, source = root))))
        save(Link(topic, false))
        save(Link(root, false))
        assertTrue(db.cards(linkedTo = root).isEmpty())
        assertEquals(STALE, db.submit(request(Confirm(day, source = root))))
        assertEquals(listOf("b", "a"), db.cards().map { it.id })
        assertEquals(1, db.cards().last().total)
        assertEquals("试卷", db.cards().last().settings.description)
    }

    @Test fun sameRequestIsIdempotentIncludingAfterMidnight() = runTest {
        val create = request(Create("阅读", day))
        assertEquals(SAVED, db.submit(create))
        assertEquals(REJECTED, db.submit(create.copy(command = Create("其他", day))))
        val stale = request(Confirm(day))
        val results = coroutineScope { List(12) { async { db.submit(request(Confirm(day))) } }.awaitAll() }
        assertEquals(1, results.count { it == SAVED })
        assertEquals(11, results.count { it == ALREADY_CONFIRMED })
        now = now.plusDays(1)
        assertEquals(SAVED, db.submit(create))
        assertEquals(STALE, db.submit(stale))
        assertEquals(2, db.exportEvents().size)
    }

    @Test fun selectiveUndoConvergesWithConcurrentOfflineConfirmation() = runTest {
        save(Create("晨跑", day))
        open("b.db").use { b ->
            b.importEvents(db.exportEvents())
            save(Confirm(day))
            save(Undo(day, card().today.confirmationIds))
            assertEquals(SAVED, b.submit(request(Confirm(day))))
            db.importEvents(b.exportEvents())
            b.importEvents(db.exportEvents())
            stats(1, 1)
            assertEquals(db.cards(), b.cards())
            assertEquals(0, b.importEvents(db.exportEvents()))
            open("c.db").use { c ->
                for ((key, bytes) in db.exportEvents().entries.reversed()) {
                    c.importEvents(mapOf(key to bytes))
                }
                assertEquals(emptySet(), c.unresolvedEventIds())
                assertEquals(db.cards(), c.cards())
            }
        }
    }

    @Test fun invalidBatchAndDatabaseWriteFailureAreAtomic() = runTest {
        save(Create("早睡", day))
        open("other.db").use { other ->
            assertFailsWith<IllegalArgumentException> {
                other.importEvents(db.exportEvents() + ("bad" to byteArrayOf(0)))
            }
            assertTrue(other.exportEvents().isEmpty())
        }
        DriverManager.getConnection("jdbc:sqlite:$path").use { sql ->
            sql.createStatement().use {
                it.execute("CREATE TRIGGER fail BEFORE INSERT ON checkin_event BEGIN SELECT RAISE(ABORT,'failed'); END")
            }
        }
        assertEquals(STORAGE_ERROR, db.submit(request(Confirm(day))))
        stats(0, 0)
        db.close()
        db = open()
        assertEquals(1, db.exportEvents().size)
    }

    @Test fun archiveGapAndSameDayReopenAreNotCountedTwice() = runTest {
        save(Create("阅读", day))
        save(Confirm(day))
        save(Lifecycle(Transition.ARCHIVE))
        save(Lifecycle(Transition.REOPEN))
        assertEquals(now.plusDays(1).toString(), card().periodStart)
        assertEquals(REJECTED, db.submit(request(Confirm(day))))
        assertEquals(REJECTED, db.submit(request(Confirm(now.minusDays(1).toString(), true))))
        now = now.plusDays(1)
        save(Confirm(day))
        stats(1, 2)
        save(Lifecycle(Transition.ARCHIVE))
        now = now.plusDays(4)
        save(Lifecycle(Transition.REOPEN))
        assertEquals(REJECTED, db.submit(request(Confirm(now.minusDays(1).toString(), true))))
        save(Confirm(day))
        stats(1, 3)
    }

    @Test fun offlineDailyHistoryWinsOverConcurrentModeChange() = runTest {
        save(Create("阅读", now.minusDays(20).toString()))
        open("b.db").use { b ->
            b.importEvents(db.exportEvents())
            save(ChangeMode(CheckInMode.CONTINUOUS))
            save(Confirm(day))
            assertEquals(SAVED, b.submit(request(Confirm(day))))
            db.importEvents(b.exportEvents())
            b.importEvents(db.exportEvents())
            assertEquals(db.cards(), b.cards())
            assertEquals(CheckInMode.DAILY, card().settings.mode)
            stats(1, 1)
            assertEquals(2, db.unresolvedEventIds().size)
            assertEquals(db.unresolvedEventIds(), b.unresolvedEventIds())
        }
    }

    @Test fun missingParentsResolveWhenCreateArrivesAndWrongContentCannotReplaceIt() = runTest {
        save(Create("阅读", day))
        save(Confirm(day))
        val records = db.exportEvents()
        val first = records.keys.first()
        open("b.db").use { b ->
            b.importEvents(records - first)
            assertTrue(b.cards().isEmpty())
            assertEquals(1, b.unresolvedEventIds().size)
            b.importEvents(records)
            assertTrue(b.unresolvedEventIds().isEmpty())
            assertFailsWith<IllegalArgumentException> {
                b.importEvents(mapOf(first to records.getValue(first) + byteArrayOf(32)))
            }
            assertEquals(db.cards(), b.cards())
        }
    }

    @Test fun invalidDatesTargetsAndLinksLeaveNoTrace() = runTest {
        assertEquals(REJECTED, db.submit(request(Create("a", "2026-02-30"))))
        assertEquals(REJECTED, db.submit(request(Create("a", now.plusDays(1).toString()))))
        assertEquals(REJECTED, db.submit(request(Create("a", day, weekdays = setOf(0)))))
        assertEquals(REJECTED, db.submit(request(Create("a", day, links = setOf(root.copy(plan = TreePlanId("other")))))))
        assertTrue(db.exportEvents().isEmpty())
        save(Create("a", day))
        assertEquals(REJECTED, db.submit(request(Confirm(now.minusDays(1).toString(), true))))
        assertEquals(REJECTED, db.submit(request(Confirm(now.plusDays(1).toString()))))
        assertEquals(REJECTED, db.submit(request(Confirm(day, true))))
        assertEquals(1, db.exportEvents().size)
    }

    @Test fun futureDatabaseVersionFailsClosed() = runTest {
        save(Create("a", day))
        db.close()
        DriverManager.getConnection("jdbc:sqlite:$path").use { sql ->
            sql.createStatement().use { it.execute("PRAGMA user_version=99") }
        }
        assertFailsWith<IllegalStateException> { open() }
        DriverManager.getConnection("jdbc:sqlite:$path").use { sql ->
            sql.createStatement().use { it.execute("PRAGMA user_version=1") }
        }
        db = open()
        assertEquals("a", card().settings.name)
    }

    @Test fun zeroVersionWithTablesAlreadyCreatedIsRepairedInsteadOfCrashing() = runTest {
        // Android SQLDroid 把 execute("PRAGMA user_version=1") 当查询，游标不读就不写库：
        // 表已建好但版本还是 0。再打开时必须补版本，不能撞 CREATE TABLE already exists。
        save(Create("旧库", day))
        db.close()
        DriverManager.getConnection("jdbc:sqlite:$path").use { sql ->
            sql.createStatement().use { it.execute("PRAGMA user_version=0") }
        }
        db = open()
        assertEquals("旧库", card().settings.name)
        db.close()
        DriverManager.getConnection("jdbc:sqlite:$path").use { sql ->
            sql.createStatement().use { st ->
                st.executeQuery("PRAGMA user_version").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
            }
        }
        db = open()
        assertEquals("旧库", card().settings.name)
    }

    @Test fun interruptedBeforeArchiveNeverAccruesWhileArchived() = runTest {
        save(Create("戒糖", now.minusDays(2).toString(), CheckInMode.CONTINUOUS))
        save(Confirm(day))
        save(Lifecycle(Transition.INTERRUPT))
        save(Lifecycle(Transition.ARCHIVE))
        now = now.plusWeeks(2)
        stats(0, 2, 2)
        save(Lifecycle(Transition.REOPEN))
        stats(1, 3, 2)
        assertFalse(card().interrupted)
    }

    @Test fun batchRollsBackIfSecondInsertFails() = runTest {
        save(Create("跑步", day))
        save(Confirm(day))
        open("target.db").use { other ->
            DriverManager.getConnection("jdbc:sqlite:" + path.resolveSibling("target.db")).use { sql ->
                sql.createStatement().use {
                    it.execute("""CREATE TRIGGER fail_second BEFORE INSERT ON checkin_event
                        WHEN (SELECT COUNT(*) FROM checkin_event) > 0
                        BEGIN SELECT RAISE(ABORT, 'second'); END""")
                }
            }
            assertFailsWith<java.sql.SQLException> { other.importEvents(db.exportEvents()) }
            assertTrue(other.exportEvents().isEmpty())
        }
        open("target.db").use { assertTrue(it.exportEvents().isEmpty()) }
    }
}
