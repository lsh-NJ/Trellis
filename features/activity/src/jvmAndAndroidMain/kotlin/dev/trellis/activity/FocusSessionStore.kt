package dev.trellis.activity

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.sql.Connection
import java.time.OffsetDateTime

data class FocusInterval(val fromMs: Long, val toMs: Long? = null)

data class FocusSession(
    val id: String,
    val taskRef: String,
    val title: String,
    val subtitle: String,
    val planId: String?,
    val intervals: List<FocusInterval>,
    val lastSeenMs: Long,
    val status: String = "open",
    val startedAt: Long = intervals.first().fromMs,
)

class FocusSessionStore(private val database: File, private val legacyDatabase: File) : AutoCloseable {
    private var initialized = false
    private var checkedRecovery = false
    private var owner: FileChannel? = null
    private var activeId: String? = null

    @Synchronized
    fun save(session: FocusSession) {
        if (owner == null) owner = checkNotNull(tryOwn()) { "已有另一个 Trellis 实例在记录专注" }
        try {
            access { db -> transaction(db) { writeSession(db, session) } }
            activeId = session.id.takeIf { session.status == "open" }
        } finally {
            if (activeId == null) close()
        }
    }

    @Synchronized
    fun discard(id: String) {
        if (owner == null) owner = checkNotNull(tryOwn()) { "已有另一个 Trellis 实例在记录专注" }
        try {
            access { db ->
                transaction(db) {
                    for (table in listOf("focus_interval", "focus_session")) {
                        val key = if (table == "focus_interval") "session_id" else "id"
                        db.prepareStatement("DELETE FROM $table WHERE $key = ?").use {
                            it.setString(1, id)
                            it.executeUpdate()
                        }
                    }
                }
            }
        } finally {
            if (activeId == null || activeId == id) close()
        }
    }

    @Synchronized
    override fun close() {
        owner?.close()
        owner = null
        activeId = null
        checkedRecovery = false
    }

    private fun tryOwn(): FileChannel? {
        database.parentFile.mkdirs()
        val lockFile = File(database.parentFile, "focus.lock")
        val channel = FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        try {
            if (channel.tryLock() != null) return channel
        } catch (_: OverlappingFileLockException) {
            // 同一个 JVM 的另一个运行时也可能正持有锁。
        } catch (error: Exception) {
            channel.close()
            throw error
        }
        channel.close()
        return null
    }

    @Synchronized
    fun sessions(fromMs: Long, toMs: Long): List<FocusSession> = access { db ->
        db.prepareStatement(
            """SELECT s.*, i.started_at AS interval_from, i.ended_at AS interval_to
               FROM focus_session s JOIN focus_interval i ON i.session_id = s.id
               WHERE s.status != 'open' AND i.started_at < ? AND i.ended_at > ?
               ORDER BY s.started_at, s.id, i.ordinal""",
        ).use { query ->
            query.setLong(1, toMs)
            query.setLong(2, fromMs)
            query.executeQuery().use { rows ->
                val records = linkedMapOf<String, FocusSession>()
                while (rows.next()) {
                    val id = rows.getString("id")
                    val start = rows.getLong("interval_from")
                    val end = rows.getLong("interval_to")
                    val interval = FocusInterval(start, end)
                    val record = records[id] ?: FocusSession(
                        id, rows.getString("task_ref"), rows.getString("title"), rows.getString("subtitle"),
                        rows.getString("plan_id"), emptyList(), rows.getLong("last_seen_at"), rows.getString("status"),
                        rows.getLong("started_at"),
                    )
                    records[id] = record.copy(intervals = record.intervals + interval)
                }
                records.values.toList()
            }
        }
    }

    private fun <T> access(block: (Connection) -> T): T {
        database.parentFile.mkdirs()
        val existed = database.exists()
        return Sqlite.open(database.absolutePath).use { db ->
            db.createStatement().use { it.execute("PRAGMA busy_timeout = 1500") }
            if (!initialized || !existed) {
                initialize(db)
                initialized = true
            }
            if (!checkedRecovery || owner == null && activeId == null) {
                if (owner != null) {
                    recover(db)
                    checkedRecovery = true
                } else {
                    tryOwn()?.use {
                        recover(db)
                        checkedRecovery = true
                    }
                }
            }
            block(db)
        }
    }

    private fun recover(db: Connection) = transaction(db) {
        db.createStatement().use { sql ->
            sql.executeUpdate("""UPDATE focus_interval SET ended_at = MAX(started_at, (
                SELECT last_seen_at FROM focus_session WHERE id = session_id))
                WHERE ended_at IS NULL AND session_id IN (SELECT id FROM focus_session WHERE status = 'open')""")
            sql.executeUpdate("""UPDATE focus_session SET status = 'recovered', ended_at = (
                SELECT MAX(ended_at) FROM focus_interval WHERE session_id = focus_session.id)
                WHERE status = 'open'""")
        }
    }

    private fun initialize(db: Connection) = transaction(db) {
        db.createStatement().use { sql ->
            sql.executeUpdate("""CREATE TABLE IF NOT EXISTS focus_session (
                id TEXT PRIMARY KEY, task_ref TEXT NOT NULL, title TEXT NOT NULL, subtitle TEXT NOT NULL,
                plan_id TEXT, started_at INTEGER NOT NULL, ended_at INTEGER, last_seen_at INTEGER NOT NULL,
                status TEXT NOT NULL, created_at INTEGER NOT NULL)""")
            sql.executeUpdate("""CREATE TABLE IF NOT EXISTS focus_interval (
                session_id TEXT NOT NULL REFERENCES focus_session(id) ON DELETE CASCADE, ordinal INTEGER NOT NULL,
                started_at INTEGER NOT NULL, ended_at INTEGER, PRIMARY KEY (session_id, ordinal))""")
            sql.executeUpdate("CREATE INDEX IF NOT EXISTS idx_focus_interval_time ON focus_interval(started_at, ended_at)")
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS focus_migration (id TEXT PRIMARY KEY)")
            val migrated = sql.executeQuery("SELECT id FROM focus_migration WHERE id = 'legacy'").use { it.next() }
            if (!migrated) {
                if (legacyDatabase.isFile) importLegacy(db)
                sql.executeUpdate("INSERT INTO focus_migration(id) VALUES ('legacy')")
            }
        }
    }

    private fun importLegacy(db: Connection) {
        Sqlite.open(legacyDatabase.absolutePath).use { legacy ->
            legacy.createStatement().use { query ->
                val hasSessions = query.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='session'",
                ).use { it.next() }
                if (!hasSessions) return
                query.executeQuery(
                    """SELECT s.id, s.occurrence_id, s.started_at, s.ended_at,
                              COALESCE(u.title,t.title,o.id) AS title, u.chapter, v.plan_id, p.title AS plan_title
                       FROM session s JOIN occurrence o ON o.id=s.occurrence_id
                       LEFT JOIN plan_unit u ON u.id=o.unit_id LEFT JOIN todo t ON t.id=o.todo_id
                       LEFT JOIN commitment c ON c.id=o.commitment_id
                       LEFT JOIN plan_version v ON v.id=COALESCE(c.plan_version_id,u.plan_version_id)
                       LEFT JOIN plan pl ON pl.id=v.plan_id LEFT JOIN process p ON p.id=pl.process_id
                       WHERE s.ended_at IS NOT NULL AND s.source != 'activity'""",
                ).use { rows ->
                    while (rows.next()) {
                        val from = OffsetDateTime.parse(rows.getString("started_at")).toInstant().toEpochMilli()
                        val to = OffsetDateTime.parse(rows.getString("ended_at")).toInstant().toEpochMilli()
                        if (to <= from) continue
                        val path = listOfNotNull(rows.getString("plan_title"), rows.getString("chapter"))
                            .filter { it.isNotBlank() }.joinToString(" › ")
                        writeSession(db, FocusSession(
                            rows.getString("id"), "occurrence:" + rows.getString("occurrence_id"),
                            rows.getString("title"), path, rows.getString("plan_id"),
                            listOf(FocusInterval(from, to)), to, "closed",
                        ))
                    }
                }
            }
        }
    }

    private fun writeSession(db: Connection, session: FocusSession) {
        db.prepareStatement("DELETE FROM focus_interval WHERE session_id = ?").use {
            it.setString(1, session.id)
            it.executeUpdate()
        }
        db.prepareStatement("INSERT OR REPLACE INTO focus_session VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)").use {
            it.setString(1, session.id)
            it.setString(2, session.taskRef)
            it.setString(3, session.title)
            it.setString(4, session.subtitle)
            it.setString(5, session.planId)
            it.setLong(6, session.startedAt)
            session.intervals.last().toMs?.let { end -> it.setLong(7, end) } ?: it.setNull(7, java.sql.Types.BIGINT)
            it.setLong(8, session.lastSeenMs)
            it.setString(9, session.status)
            it.setLong(10, session.startedAt)
            it.executeUpdate()
        }
        db.prepareStatement("INSERT INTO focus_interval VALUES (?, ?, ?, ?)").use { insert ->
            session.intervals.forEachIndexed { index, interval ->
                insert.setString(1, session.id)
                insert.setInt(2, index)
                insert.setLong(3, interval.fromMs)
                interval.toMs?.let { end -> insert.setLong(4, end) } ?: insert.setNull(4, java.sql.Types.BIGINT)
                insert.executeUpdate()
            }
        }
    }

    private fun <T> transaction(db: Connection, block: () -> T): T {
        db.autoCommit = false
        try {
            return block().also { db.commit() }
        } catch (error: Throwable) {
            db.rollback()
            throw error
        } finally {
            db.autoCommit = true
        }
    }
}
