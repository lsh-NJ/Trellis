package dev.trellis.activity

import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FocusSessionStoreTest {
    @Test
    fun recoversOnlyThroughHeartbeatAndExcludesThePause() = withStoreDirectory { db, legacy ->
        val store = FocusSessionStore(db, legacy)
        store.save(FocusSession("one", "task:a", "读笔记", "待办", null,
            listOf(FocusInterval(1000, 2000), FocusInterval(3000)), 62000))
        assertTrue(store.sessions(0, 69000).isEmpty())
        assertTrue(FocusSessionStore(db, legacy).sessions(0, 69000).isEmpty())
        store.close()

        val recovered = FocusSessionStore(db, legacy).sessions(0, 69000).single()
        assertEquals("recovered", recovered.status)
        assertEquals(listOf(FocusInterval(1000, 2000), FocusInterval(3000, 62000)), recovered.intervals)
        assertTrue(FocusSessionStore(db, legacy).sessions(2000, 3000).isEmpty())
        val late = FocusSessionStore(db, legacy).sessions(3000, 8000).single()
        assertEquals(1000L, late.startedAt)
        store.discard("one")
        assertTrue(store.sessions(0, 69000).isEmpty())
    }

    @Test
    fun dropsShortOrphansEvenWithALongPause() = withStoreDirectory { db, legacy ->
        FocusSessionStore(db, legacy).use {
            it.save(FocusSession("short", "task:a", "读笔记", "待办", null,
                listOf(FocusInterval(1000, 31000), FocusInterval(100000)), 129999))
        }
        FocusSessionStore(db, legacy).use { assertTrue(it.sessions(0, Long.MAX_VALUE).isEmpty()) }
    }

    @Test
    fun importsLegacyIntervalsOnceAndSkipsScreenAttribution() = withStoreDirectory { db, legacy ->
        Sqlite.open(legacy.absolutePath).use { con ->
            con.createStatement().use { sql ->
                listOf(
                    "CREATE TABLE session(id, occurrence_id, started_at, ended_at, source)",
                    "CREATE TABLE occurrence(id, unit_id, todo_id, commitment_id)",
                    "CREATE TABLE plan_unit(id, title, chapter, plan_version_id)",
                    "CREATE TABLE todo(id, title)",
                    "CREATE TABLE commitment(id, plan_version_id)",
                    "CREATE TABLE plan_version(id, plan_id)",
                    "CREATE TABLE plan(id, process_id)",
                    "CREATE TABLE process(id, title)",
                    "INSERT INTO occurrence VALUES ('o', 'u', NULL, NULL)",
                    "INSERT INTO plan_unit VALUES ('u', '读一章', '第二章', 'v')",
                    "INSERT INTO plan_version VALUES ('v', 'p')",
                    "INSERT INTO plan VALUES ('p', 'proc')",
                    "INSERT INTO process VALUES ('proc', '系统设计')",
                    "INSERT INTO session VALUES ('old', 'o', '2026-12-01T23:50:00+08:00', '2026-12-02T00:10:00+08:00', 'timer')",
                    "INSERT INTO session VALUES ('aw', 'o', '2026-12-01T23:50:00+08:00', '2026-12-02T00:10:00+08:00', 'activity')",
                ).forEach { sql.executeUpdate(it) }
            }
        }
        repeat(2) {
            val record = FocusSessionStore(db, legacy).sessions(0, Long.MAX_VALUE).single()
            assertEquals("old", record.id)
            assertEquals("系统设计 › 第二章", record.subtitle)
            assertEquals(Instant.parse("2026-12-01T16:10:00Z").toEpochMilli(), record.intervals.single().toMs)
        }
    }

    private fun withStoreDirectory(block: (File, File) -> Unit) {
        val dir = Files.createTempDirectory("activity-focus-test").toFile()
        try {
            block(File(dir, "activity.db"), File(dir, "plan.db"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
