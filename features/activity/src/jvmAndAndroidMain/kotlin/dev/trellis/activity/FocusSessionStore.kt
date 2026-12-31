package dev.trellis.activity

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.sql.Connection
import java.time.OffsetDateTime

const val MIN_FOCUS_SECONDS = 60
const val MIN_FOCUS_MS = MIN_FOCUS_SECONDS * 1_000L

data class FocusInterval(val fromMs: Long, val toMs: Long? = null)

data class FocusTimerCheckpoint(
    val totalSeconds: Int,
    val selectedMinutes: Int,
    val elapsedSeconds: Int,
    val elapsedAtResumeSeconds: Int,
    val sampleMs: Long?,
    val bootCount: Int?,
    val finished: Boolean,
    val pendingNote: String? = null,
)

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
    val timer: FocusTimerCheckpoint? = null,
    val note: String = "",
    val workLogId: String? = null,
    val creditTask: Boolean = false,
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
            if (session.status == "open") activeId = session.id
            else if (activeId == session.id) activeId = null
        } finally {
            if (activeId == null) close()
        }
    }

    private fun deleteSession(db: Connection, id: String) {
        for (table in listOf("focus_timer", "focus_record_detail", "focus_interval", "focus_session")) {
            val key = if (table == "focus_session") "id" else "session_id"
            db.prepareStatement("DELETE FROM $table WHERE $key = ?").use {
                it.setString(1, id)
                it.executeUpdate()
            }
        }
    }

    @Synchronized
    fun discard(id: String) {
        if (owner == null) owner = checkNotNull(tryOwn()) { "已有另一个 Trellis 实例在记录专注" }
        try {
            access { db ->
                transaction(db) { deleteSession(db, id) }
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

    /** 恢复时接管仍然打开的计时会话，防止另一个实例同时操作。 */
    @Synchronized
    fun takeOpenTimer(): FocusSession? {
        if (owner == null) owner = checkNotNull(tryOwn()) { "已有另一个 Trellis 实例在记录专注" }
        try {
            return access { db ->
                db.createStatement().use { sql ->
                    sql.executeQuery(
                        """SELECT s.*, i.started_at AS interval_from, i.ended_at AS interval_to,
                                  t.total_seconds, t.selected_minutes, t.elapsed_seconds, t.elapsed_at_resume,
                                  t.sample_ms, t.boot_count, t.finished, t.pending_note
                           FROM focus_session s JOIN focus_timer t ON t.session_id = s.id
                           JOIN focus_interval i ON i.session_id = s.id
                           WHERE s.status = 'open' ORDER BY s.started_at DESC, s.id, i.ordinal""",
                    ).use read@{ rows ->
                        if (!rows.next()) return@read null
                        val id = rows.getString("id")
                        val timer = FocusTimerCheckpoint(
                            rows.getInt("total_seconds"), rows.getInt("selected_minutes"), rows.getInt("elapsed_seconds"),
                            rows.getInt("elapsed_at_resume"), rows.getLong("sample_ms").takeUnless { rows.wasNull() },
                            rows.getInt("boot_count").takeUnless { rows.wasNull() }, rows.getInt("finished") != 0,
                            rows.getString("pending_note"),
                        )
                        val first = FocusSession(
                            id, rows.getString("task_ref"), rows.getString("title"), rows.getString("subtitle"),
                            rows.getString("plan_id"), emptyList(), rows.getLong("last_seen_at"),
                            rows.getString("status"), rows.getLong("started_at"), timer,
                        )
                        val intervals = buildList {
                            do {
                                val start = rows.getLong("interval_from")
                                val end = rows.getLong("interval_to").takeUnless { rows.wasNull() }
                                add(FocusInterval(start, end))
                            } while (rows.next() && rows.getString("id") == id)
                        }
                        first.copy(intervals = intervals)
                    }
                }
            }.also { activeId = it?.id }
        } finally {
            if (activeId == null) close()
        }
    }

    @Synchronized
    fun sessions(fromMs: Long, toMs: Long): List<FocusSession> = access { db ->
        db.prepareStatement(
            """$recordQuery WHERE s.status IN ('closed', 'recovered')
               AND EXISTS (SELECT 1 FROM focus_interval hit WHERE hit.session_id = s.id
                   AND hit.started_at < ? AND hit.ended_at > ? AND hit.ended_at > hit.started_at)
               ORDER BY s.started_at, s.id, i.ordinal""",
        ).use { query ->
            query.setLong(1, toMs)
            query.setLong(2, fromMs)
            query.executeQuery().use(::readRecords)
        }
    }

    /**
     * 多端同步用：导出所有已结束（closed / recovered）的专注记录。
     *
     * 进行中的会话（status=open）和计时器检查点不外传：它们属于当前设备，
     * 结束后才成为可共享的专注记录。
     */
    @Synchronized
    fun exportClosedSessions(): List<FocusSession> = access { db ->
        db.createStatement().use { query ->
            query.executeQuery(
                "$recordQuery WHERE s.status IN ('closed', 'recovered') ORDER BY s.started_at, s.id, i.ordinal",
            ).use(::readRecords)
        }
    }

    /**
     * 多端同步用：把远端拉下来的专注记录写入本地库（null = 删除）。
     *
     * 只接受已结束的会话；若本地同 id 的会话还在计时中则跳过，不覆盖本机正在跑的计时。
     * 全部变更在一个事务里提交。
     */
    @Synchronized
    fun applySyncedSessions(changes: Map<String, FocusSession?>) {
        if (changes.isEmpty()) return
        access { db ->
            transaction(db) {
                for ((id, session) in changes) {
                    if (session == null) {
                        deleteSession(db, id)
                        continue
                    }
                    require(session.id == id) { "专注记录 id 不一致：$id" }
                    val active = db.prepareStatement("SELECT status FROM focus_session WHERE id = ?").use { ps ->
                        ps.setString(1, id)
                        ps.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
                    }
                    if (active == "open") continue
                    require(session.status == "closed" || session.status == "recovered") {
                        "只同步已结束的专注记录：$id"
                    }
                    require(session.intervals.isNotEmpty() && session.intervals.all { it.toMs != null }) {
                        "专注记录缺少结束时间：$id"
                    }
                    writeSession(db, session.copy(timer = null))
                }
            }
        }
    }

    @Synchronized
    fun pendingChanges(): List<FocusSession> = access { db ->
        db.createStatement().use { query ->
            query.executeQuery(
                "$recordQuery WHERE s.status IN ('saving', 'deleting', 'reassigning') ORDER BY s.started_at, s.id, i.ordinal",
            ).use(::readRecords)
        }
    }

    @Synchronized
    fun linkedWorkLogIds(): Set<String> = access { db ->
        db.createStatement().use { query ->
            query.executeQuery(
                """SELECT COALESCE(d.work_log_id, 'wlg_focus_' || s.id)
                   FROM focus_session s LEFT JOIN focus_record_detail d ON d.session_id = s.id
                   WHERE s.status != 'open' AND s.task_ref LIKE 'tree:%'""",
            ).use { rows -> buildSet { while (rows.next()) add(rows.getString(1)) } }
        }
    }

    private val recordQuery = """SELECT s.*, i.started_at AS interval_from, i.ended_at AS interval_to,
        d.note, d.work_log_id, d.credit_task
        FROM focus_session s JOIN focus_interval i ON i.session_id = s.id
        LEFT JOIN focus_record_detail d ON d.session_id = s.id"""

    private fun readRecords(rows: java.sql.ResultSet): List<FocusSession> {
        val records = linkedMapOf<String, FocusSession>()
        while (rows.next()) {
            val id = rows.getString("id")
            val interval = FocusInterval(rows.getLong("interval_from"), rows.getLong("interval_to"))
            val record = records[id] ?: FocusSession(
                id, rows.getString("task_ref"), rows.getString("title"), rows.getString("subtitle"),
                rows.getString("plan_id"), emptyList(), rows.getLong("last_seen_at"), rows.getString("status"),
                rows.getLong("started_at"), note = rows.getString("note").orEmpty(),
                workLogId = rows.getString("work_log_id"), creditTask = rows.getInt("credit_task") != 0,
            )
            records[id] = record.copy(intervals = record.intervals + interval)
        }
        return records.values.toList()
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
                WHERE ended_at IS NULL AND session_id IN (
                    SELECT id FROM focus_session WHERE status = 'open'
                    AND id NOT IN (SELECT session_id FROM focus_timer))""")
            // Only orphaned desktop sessions are finalized here. Android checkpoints can still resume.
            val shortIds = sql.executeQuery("""SELECT s.id FROM focus_session s
                JOIN focus_interval i ON i.session_id = s.id
                WHERE s.status = 'open' AND s.id NOT IN (SELECT session_id FROM focus_timer)
                GROUP BY s.id HAVING SUM(i.ended_at - i.started_at) < $MIN_FOCUS_MS""").use { rows ->
                buildList { while (rows.next()) add(rows.getString(1)) }
            }
            shortIds.forEach { deleteSession(db, it) }
            sql.executeUpdate("""UPDATE focus_session SET status = 'recovered', ended_at = (
                SELECT MAX(ended_at) FROM focus_interval WHERE session_id = focus_session.id)
                WHERE status = 'open' AND id NOT IN (SELECT session_id FROM focus_timer)""")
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
            sql.executeUpdate("""CREATE TABLE IF NOT EXISTS focus_timer (
                session_id TEXT PRIMARY KEY REFERENCES focus_session(id) ON DELETE CASCADE,
                total_seconds INTEGER NOT NULL, selected_minutes INTEGER NOT NULL, elapsed_seconds INTEGER NOT NULL,
                elapsed_at_resume INTEGER NOT NULL, sample_ms INTEGER, boot_count INTEGER,
                finished INTEGER NOT NULL, pending_note TEXT)""")
            sql.executeUpdate("""CREATE TABLE IF NOT EXISTS focus_record_detail (
                session_id TEXT PRIMARY KEY REFERENCES focus_session(id) ON DELETE CASCADE,
                note TEXT NOT NULL, work_log_id TEXT, credit_task INTEGER NOT NULL)""")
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
        db.prepareStatement("DELETE FROM focus_timer WHERE session_id = ?").use {
            it.setString(1, session.id)
            it.executeUpdate()
        }
        session.timer?.let { timer ->
            db.prepareStatement("INSERT INTO focus_timer VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)").use {
                it.setString(1, session.id)
                it.setInt(2, timer.totalSeconds)
                it.setInt(3, timer.selectedMinutes)
                it.setInt(4, timer.elapsedSeconds)
                it.setInt(5, timer.elapsedAtResumeSeconds)
                timer.sampleMs?.let { sample -> it.setLong(6, sample) } ?: it.setNull(6, java.sql.Types.BIGINT)
                timer.bootCount?.let { boot -> it.setInt(7, boot) } ?: it.setNull(7, java.sql.Types.INTEGER)
                it.setInt(8, if (timer.finished) 1 else 0)
                it.setString(9, timer.pendingNote)
                it.executeUpdate()
            }
        }
        db.prepareStatement("DELETE FROM focus_record_detail WHERE session_id = ?").use {
            it.setString(1, session.id)
            it.executeUpdate()
        }
        if (session.note.isNotBlank() || session.workLogId != null || session.creditTask) {
            db.prepareStatement("INSERT INTO focus_record_detail VALUES (?, ?, ?, ?)").use {
                it.setString(1, session.id)
                it.setString(2, session.note)
                it.setString(3, session.workLogId)
                it.setInt(4, if (session.creditTask) 1 else 0)
                it.executeUpdate()
            }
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
