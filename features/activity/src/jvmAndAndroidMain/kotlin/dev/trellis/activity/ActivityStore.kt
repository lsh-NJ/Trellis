package dev.trellis.activity

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.Statement

/**
 * 原始事件的本地库（`<trellis home>/activity/activity.db`）。
 *
 * 定位：**程序访问活动数据的唯一入口**。上层（整理、聚合、给 AI 看什么）全部走这里，
 * 谁也不直连 aw-server —— 这样 AW 没开、AW 升级改了 schema、或者哪天换一个采集器，
 * 都只影响 `ActivitySync` 这一个文件。
 *
 * 表分三块：bucket 元信息 + 原始事件 + **区间归因**（哪段时间在做哪个任务）。
 * 刻意**不存分类结果**：分类规则会反复改，但原始事件不能因为改规则而需要重新采集。
 * 归因单独一张表，是因为它既不是采集数据、也不是分类规则 —— 是用户/AI 对时间的判断，
 * 必须独立于原始事件重算（见 [Attribution] 的注释）。
 */
class ActivityStore private constructor(val connection: Connection) : AutoCloseable {

    fun upsertBucket(bucket: AwBucket) {
        // 不用 `INSERT ... ON CONFLICT DO UPDATE`：那是 SQLite 3.24+ 的语法，
        // 而 minSdk 26 的 Android 8/9 自带 3.18/3.19/3.22，会直接报语法错误。
        // 桌面 sqlite-jdbc 是最新版，所以这个问题只在手机上出现。
        val previous = connection.autoCommit
        connection.autoCommit = false
        try {
            connection.prepareStatement(
                "INSERT OR IGNORE INTO aw_bucket(bucket, type, hostname, created_at, last_synced_ms) VALUES(?,?,?,?,0)",
            ).use { ps ->
                ps.setString(1, bucket.id)
                ps.setString(2, bucket.type)
                ps.setString(3, bucket.hostname)
                ps.setString(4, bucket.createdAt)
                ps.executeUpdate()
            }
            connection.prepareStatement(
                "UPDATE aw_bucket SET type = ?, hostname = ?, created_at = ? WHERE bucket = ?",
            ).use { ps ->
                ps.setString(1, bucket.type)
                ps.setString(2, bucket.hostname)
                ps.setString(3, bucket.createdAt)
                ps.setString(4, bucket.id)
                ps.executeUpdate()
            }
            connection.commit()
        } catch (t: Throwable) {
            connection.rollback()
            throw t
        } finally {
            connection.autoCommit = previous
        }
    }

    /**
     * 幂等写入。主键是 `(bucket, aw_id)`。
     *
     * 为什么要 UPDATE 而不是 INSERT OR IGNORE：aw-server 对**仍在进行中**的窗口会不断延长
     * 同一条事件的 `duration`。同步时故意重拉尾部几分钟，靠这里的 UPDATE 把变长的时长接上。
     *
     * 为什么时长取 `MAX(旧值, 新值)` 而不是直接覆盖：aw-server 会把**跨越查询区间边界**的事件
     * 裁剪到边界上（实测：同一个 589 分钟的 AFK 事件，`?start=05:00&end=06:00` 只返回 3600 秒，
     * 换成 `end=12:00` 返回 17347 秒）。同步是按天切窗拉的，如果直接覆盖，一条跨窗口的长事件
     * 会被反复削短 —— 最后库里剩下的时长取决于「最后一个窗口切在哪里」，那毫无意义。
     * 裁剪只会变短，所以取大值既保住完整时长，也不妨碍「正在进行的窗口」继续变长。
     * 代价：如果 aw-server 真的把某条事件改短了（纠正错误），这里看不见。接受这个代价，
     * 因为「少算」比「算错」更难发现。
     */
    fun upsertEvents(events: List<RawEvent>): Int {
        if (events.isEmpty()) return 0
        val previous = connection.autoCommit
        connection.autoCommit = false
        try {
            // 先 INSERT OR IGNORE，再统一 UPDATE。语义和原来的 UPSERT 一样：
            //  - 新事件插入；
            //  - 已存在的事件取更早的 ts_ms、更长的 dur_ms；
            //  - url 只在这次带了才覆盖，window bucket 不会把浏览器行的 url 抹掉。
            // 不用 `ON CONFLICT ... DO UPDATE` 是因为 SQLite 3.24+ 才支持，而 minSdk 26
            // 的 Android 8/9 自带 SQLite 3.18/3.19/3.22。
            connection.prepareStatement(
                "INSERT OR IGNORE INTO raw_event(bucket, aw_id, ts_ms, dur_ms, app, title, url, status) " +
                    "VALUES(?,?,?,?,?,?,?,?)",
            ).use { ps ->
                for (e in events) {
                    ps.setString(1, e.bucket)
                    ps.setLong(2, e.awId)
                    ps.setLong(3, e.tsMs)
                    ps.setLong(4, e.durMs)
                    ps.setString(5, e.app)
                    ps.setString(6, e.title)
                    ps.setString(7, e.url)
                    ps.setString(8, e.status)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            connection.prepareStatement(
                """
                UPDATE raw_event SET
                    ts_ms = MIN(ts_ms, ?),
                    dur_ms = MAX(dur_ms, ?),
                    app = ?,
                    title = ?,
                    -- url 只在浏览器 bucket 里有；window bucket 的同一行不该把已有的 url 抹成 null。
                    url = COALESCE(?, url),
                    status = ?
                WHERE bucket = ? AND aw_id = ?
                """.trimIndent(),
            ).use { ps ->
                for (e in events) {
                    ps.setLong(1, e.tsMs)
                    ps.setLong(2, e.durMs)
                    ps.setString(3, e.app)
                    ps.setString(4, e.title)
                    ps.setString(5, e.url)
                    ps.setString(6, e.status)
                    ps.setString(7, e.bucket)
                    ps.setLong(8, e.awId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            connection.commit()
            // 返回本轮写入/更新的事件数（不是 SQL 执行条数）：调用方拿它做同步统计。
            return events.size
        } catch (t: Throwable) {
            connection.rollback()
            throw t
        } finally {
            connection.autoCommit = previous
        }
    }

    /**
     * 这个 bucket 里最长的一条事件有多长。
     *
     * 同步用它当「补拉余量」：aw-server 裁剪边界事件，所以想完整拿到一条长事件，
     * 查询区间必须在它两侧都留出空间。余量取这个值，就等于「至少能装下我见过的最长事件」。
     */
    fun maxDurMs(bucket: String): Long =
        connection.prepareStatement("SELECT COALESCE(MAX(dur_ms), 0) FROM raw_event WHERE bucket = ?")
            .use { ps ->
                ps.setString(1, bucket)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
            }

    /** 这个 bucket 已经收进来的最晚结束时刻；0 = 还没有任何数据。 */
    fun maxEndMs(bucket: String): Long =
        connection.prepareStatement("SELECT COALESCE(MAX(ts_ms + dur_ms), 0) FROM raw_event WHERE bucket = ?")
            .use { ps ->
                ps.setString(1, bucket)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
            }

    fun lastSyncedMs(bucket: String): Long =
        connection.prepareStatement("SELECT last_synced_ms FROM aw_bucket WHERE bucket = ?").use { ps ->
            ps.setString(1, bucket)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

    fun setLastSyncedMs(bucket: String, ms: Long) {
        connection.prepareStatement("UPDATE aw_bucket SET last_synced_ms = ? WHERE bucket = ?").use { ps ->
            ps.setLong(1, ms)
            ps.setString(2, bucket)
            ps.executeUpdate()
        }
    }

    /** 按时间升序读原始事件。`bucket` 传 null = 所有 bucket 混在一起（window + afk）。 */
    fun eventsByRange(fromMs: Long, toMs: Long, bucket: String? = null): List<RawEvent> {
        val sql = buildString {
            append("SELECT bucket, aw_id, ts_ms, dur_ms, app, title, url, status FROM raw_event")
            append(" WHERE ts_ms < ? AND ts_ms + dur_ms > ?")
            if (bucket != null) append(" AND bucket = ?")
            append(" ORDER BY ts_ms ASC")
        }
        return connection.prepareStatement(sql).use { ps ->
            ps.setLong(1, toMs)
            ps.setLong(2, fromMs)
            if (bucket != null) ps.setString(3, bucket)
            ps.executeQuery().use { rs ->
                val out = ArrayList<RawEvent>()
                while (rs.next()) {
                    out += RawEvent(
                        bucket = rs.getString(1),
                        awId = rs.getLong(2),
                        tsMs = rs.getLong(3),
                        durMs = rs.getLong(4),
                        app = rs.getString(5),
                        title = rs.getString(6),
                        url = rs.getString(7),
                        status = rs.getString(8),
                    )
                }
                out
            }
        }
    }

    fun buckets(): List<AwBucket> =
        connection.prepareStatement("SELECT bucket, type, hostname, created_at FROM aw_bucket ORDER BY bucket")
            .use { ps ->
                ps.executeQuery().use { rs ->
                    val out = ArrayList<AwBucket>()
                    while (rs.next()) {
                        out += AwBucket(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4))
                    }
                    out
                }
            }

    fun count(): Int =
        connection.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM raw_event").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

    fun countOf(bucket: String): Int =
        connection.prepareStatement("SELECT COUNT(*) FROM raw_event WHERE bucket = ?").use { ps ->
            ps.setString(1, bucket)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

    /** 保留策略：删掉结束时间早于 `ms` 的事件。返回删掉的行数。 */
    fun pruneBefore(ms: Long): Int =
        connection.prepareStatement("DELETE FROM raw_event WHERE ts_ms + dur_ms < ?").use { ps ->
            ps.setLong(1, ms)
            ps.executeUpdate()
        }

    // ---------------------------------------------------------------------
    // 区间归因：哪段时间在做哪个任务
    // ---------------------------------------------------------------------

    /** 写入一条归因，返回新行 id；[Attribution.createdAt] / [Attribution.updatedAt] 为 0 时用当前时间。 */
    fun insertAttribution(row: Attribution): Long {
        val now = System.currentTimeMillis()
        connection.prepareStatement(
            """
            INSERT INTO activity_attribution(from_ms, to_ms, task_ref, source, confidence, status, reason, created_at, updated_at)
            VALUES(?,?,?,?,?,?,?,?,?)
            """.trimIndent(),
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, row.fromMs)
            ps.setLong(2, row.toMs)
            ps.setString(3, row.taskRef)
            ps.setString(4, row.source)
            ps.setDouble(5, row.confidence)
            ps.setString(6, row.status)
            ps.setString(7, row.reason)
            ps.setLong(8, row.createdAt.takeIf { it > 0 } ?: now)
            ps.setLong(9, row.updatedAt.takeIf { it > 0 } ?: now)
            ps.executeUpdate()
            ps.generatedKeys.use { keys -> return if (keys.next()) keys.getLong(1) else 0L }
        }
    }

    /** 改状态：AI 建议 → 接受（applied）/ 忽略（rejected）。返回是否真的改到行。 */
    fun updateAttributionStatus(id: Long, status: String): Boolean =
        connection.prepareStatement(
            "UPDATE activity_attribution SET status = ?, updated_at = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, status)
            ps.setLong(2, System.currentTimeMillis())
            ps.setLong(3, id)
            ps.executeUpdate() > 0
        }

    fun deleteAttribution(id: Long): Boolean =
        connection.prepareStatement("DELETE FROM activity_attribution WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate() > 0
        }

    /** 多端同步：按稳定 key 找到本地归因并更新可变字段；不存在则插入一条新行。 */
    fun upsertAttributionBySyncKey(row: Attribution) {
        val key = attributionSyncKey(row)
        val existing = allAttributions().firstOrNull { attributionSyncKey(it) == key }
        if (existing == null) {
            insertAttribution(row.copy(id = 0))
            return
        }
        connection.prepareStatement(
            "UPDATE activity_attribution SET confidence = ?, status = ?, reason = ?, updated_at = ? WHERE id = ?",
        ).use { ps ->
            ps.setDouble(1, row.confidence)
            ps.setString(2, row.status)
            ps.setString(3, row.reason)
            ps.setLong(4, row.updatedAt)
            ps.setLong(5, existing.id)
            ps.executeUpdate()
        }
    }

    /** 多端同步：删除本地所有对应同一稳定 key 的归因（正常只有一条）。 */
    fun deleteAttributionBySyncKey(key: String) {
        allAttributions().filter { attributionSyncKey(it) == key }.forEach { deleteAttribution(it.id) }
    }

    /** 与给定区间有交集的归因（含 proposed / rejected，AI 靠它判断哪些时间已经分析过）。 */
    fun attributionsInRange(fromMs: Long, toMs: Long): List<Attribution> =
        connection.prepareStatement(
            "SELECT * FROM activity_attribution WHERE from_ms < ? AND to_ms > ? ORDER BY from_ms, id",
        ).use { ps ->
            ps.setLong(1, toMs)
            ps.setLong(2, fromMs)
            val out = ArrayList<Attribution>()
            ps.executeQuery().use { rs -> while (rs.next()) out += rs.toAttribution() }
            out
        }

    fun allAttributions(): List<Attribution> =
        connection.prepareStatement("SELECT * FROM activity_attribution ORDER BY from_ms, id").use { ps ->
            val out = ArrayList<Attribution>()
            ps.executeQuery().use { rs -> while (rs.next()) out += rs.toAttribution() }
            out
        }

    private fun java.sql.ResultSet.toAttribution(): Attribution = Attribution(
        id = getLong("id"),
        fromMs = getLong("from_ms"),
        toMs = getLong("to_ms"),
        taskRef = getString("task_ref"),
        source = getString("source"),
        confidence = getDouble("confidence"),
        status = getString("status"),
        reason = getString("reason"),
        createdAt = getLong("created_at"),
        updatedAt = getLong("updated_at"),
    )

    override fun close() = connection.close()

    companion object {
        fun open(path: Path): ActivityStore {
            Files.createDirectories(path.toAbsolutePath().parent)
            val db = ActivityStore(Sqlite.open(path.toAbsolutePath().toString()))
            return try {
                db.apply()
                db
            } catch (error: Throwable) {
                runCatching { db.close() }
                throw error
            }
        }

        fun inMemory(): ActivityStore {
            val db = ActivityStore(Sqlite.openInMemory())
            db.apply()
            return db
        }

        private val SCHEMA_V1: List<String> = listOf(
            """
            CREATE TABLE IF NOT EXISTS schema_migration(
                version    INTEGER PRIMARY KEY,
                applied_at TEXT NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS aw_bucket(
                bucket         TEXT PRIMARY KEY,
                type           TEXT NOT NULL,
                hostname       TEXT,
                created_at     TEXT,
                last_synced_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS raw_event(
                bucket  TEXT    NOT NULL,
                aw_id   INTEGER NOT NULL,
                ts_ms   INTEGER NOT NULL,
                dur_ms  INTEGER NOT NULL,
                app     TEXT,
                title   TEXT,
                status  TEXT,
                PRIMARY KEY (bucket, aw_id)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_raw_event_ts ON raw_event(ts_ms)",
            "CREATE INDEX IF NOT EXISTS idx_raw_event_bucket_ts ON raw_event(bucket, ts_ms)",
        )

        /**
         * V3：区间归因表。
         *
         * 单独一张表而不是塞进 raw_event：归因是「人对时间的判断」，不是采集数据；
         * 原始事件重拉、分类规则改了都不该动它。区间用 `[from_ms, to_ms)` 表示，
         * 与片段边界无关，所以缓存/重算后归因依然落在正确的时间上。
         */
        private val SCHEMA_V3: List<String> = listOf(
            """
            CREATE TABLE IF NOT EXISTS activity_attribution(
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                from_ms    INTEGER NOT NULL,
                to_ms      INTEGER NOT NULL,
                task_ref   TEXT    NOT NULL,
                source     TEXT    NOT NULL,
                confidence REAL    NOT NULL DEFAULT 1.0,
                status     TEXT    NOT NULL DEFAULT 'applied',
                reason     TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_attribution_range ON activity_attribution(from_ms, to_ms)",
        )
    }

    private fun apply() {
        connection.createStatement().use { st ->
            st.execute("PRAGMA journal_mode = WAL")
            st.execute("PRAGMA busy_timeout = 3000")
            st.execute("PRAGMA synchronous = NORMAL")
            SCHEMA_V1.forEach { sql -> st.execute(sql) }
            migrate(st)
        }
    }

    /**
     * 逐版升级，新库和旧库走同一条路：V1 建表（不含 url），V2 给 `raw_event` 补 url。
     *
     * 为什么新库也不直接把 url 写进 V1 的 CREATE TABLE：那样「新建的库」和「升级来的库」
     * 会走两条 DDL 路径，以后加第三个字段时很容易只改到其中一条。统一走迁移，只有一处事实。
     */
    private fun migrate(st: Statement) {
        var version = st.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_migration").use { rs ->
            if (rs.next()) rs.getInt(1) else 0
        }
        if (version < 1) {
            record(st, 1)
            version = 1
        }
        if (version < 2) {
            // 先查列再加：迁移中途崩溃时重跑，不能因为「列已经存在」而报错卡死启动。
            if (!hasColumn(st, "raw_event", "url")) {
                st.execute("ALTER TABLE raw_event ADD COLUMN url TEXT")
            }
            record(st, 2)
        }
        if (version < 3) {
            SCHEMA_V3.forEach { sql -> st.execute(sql) }
            record(st, 3)
        }
    }

    private fun record(st: Statement, version: Int) {
        st.execute(
            "INSERT INTO schema_migration(version, applied_at) VALUES ($version, '${java.time.Instant.now()}')",
        )
    }

    private fun hasColumn(st: Statement, table: String, column: String): Boolean =
        st.executeQuery("PRAGMA table_info($table)").use { rs ->
            generateSequence { if (rs.next()) rs.getString("name") else null }.any { it == column }
        }
}
