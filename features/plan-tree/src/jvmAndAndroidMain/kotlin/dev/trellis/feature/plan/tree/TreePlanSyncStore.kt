package dev.trellis.feature.plan.tree

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.nio.file.Path
import java.sql.Connection
import java.sql.ResultSet

/**
 * 计划树的记录级同步读写口。
 *
 * 同步引擎按「一条业务记录 = 一个 key」比较本地与远端，因此这里把 5 张表拆成独立 JSON 记录：
 * `plan/<id>`、`theme/<id>`、`action/<id>`、`milestone/<id>`、`worklog/<id>`。
 * 新增/修改/删除（key 消失 → 引擎墓碑）都按记录传播；并发改同一条保留冲突副本。
 *
 * 不直接复制 SQLite 文件：远端拉下来的变更先在内存里缓冲，由 [applyChanges] 在一个事务里
 * 按外键依赖顺序落库（计划 → 主题父先子后 → 行动/里程碑/工作记录；删除反序），失败整批回滚。
 */
class TreePlanSyncStore(private val databasePath: Path) {

    /** 导出当前库里的全部记录；新设备首次同步/换机恢复都从这里拿全量。 */
    fun snapshot(): Map<String, ByteArray> {
        TreePlanDatabase.open(databasePath).use { database ->
            val connection = database.connection
            connection.createStatement().use { it.execute("PRAGMA busy_timeout = 3000") }
            val out = LinkedHashMap<String, ByteArray>()
            connection.createStatement().use { sql ->
                sql.executeQuery("SELECT * FROM plan ORDER BY id").use { rows ->
                    while (rows.next()) out["plan/" + rows.getString("id")] = encodePlan(rows)
                }
                sql.executeQuery("SELECT * FROM plan_theme ORDER BY plan_id, sort_order, id").use { rows ->
                    while (rows.next()) out["theme/" + rows.getString("id")] = encodeTheme(rows)
                }
                sql.executeQuery("SELECT * FROM plan_action ORDER BY plan_id, sort_order, id").use { rows ->
                    while (rows.next()) out["action/" + rows.getString("id")] = encodeAction(rows)
                }
                sql.executeQuery("SELECT * FROM plan_milestone ORDER BY plan_id, sort_order, id").use { rows ->
                    while (rows.next()) out["milestone/" + rows.getString("id")] = encodeMilestone(rows)
                }
                sql.executeQuery("SELECT * FROM plan_work_log ORDER BY plan_id, logged_at, id").use { rows ->
                    while (rows.next()) out["worklog/" + rows.getString("id")] = encodeWorkLog(rows)
                }
            }
            return out
        }
    }

    /**
     * 应用一批远端变更：value 为 null 表示删除该记录。
     *
     * 所有变更在同一事务里执行；任一条违反完整性约束（例如引用了不存在的计划）整批回滚。
     */
    fun applyChanges(changes: Map<String, ByteArray?>) {
        if (changes.isEmpty()) return
        TreePlanDatabase.open(databasePath).use { database ->
            val c = database.connection
            c.createStatement().use { it.execute("PRAGMA busy_timeout = 3000") }
            val records = changes.mapValues { (key, bytes) -> bytes?.let { decodeRecord(key, it) } }
            c.autoCommit = false
            try {
                // 删除：先叶子后父节点，避免触发不必要的级联歧义。
                for (kind in listOf("worklog", "action", "milestone", "theme", "plan")) {
                    for ((key, record) in records) {
                        if (record == null && key.startsWith("$kind/")) {
                            deleteRecord(c, record(kind, key))
                        }
                    }
                }
                // 写入：计划 → 主题（父先子后）→ 行动/里程碑/工作记录。
                for ((key, rec) in records) {
                    if (rec != null && rec.kind == "plan") upsertPlan(c, rec)
                }
                val pendingThemes = records.values.filterNotNull().filter { it.kind == "theme" }.toMutableList()
                while (pendingThemes.isNotEmpty()) {
                    var progressed = false
                    val iterator = pendingThemes.iterator()
                    while (iterator.hasNext()) {
                        val theme = iterator.next()
                        val parent = theme.parentId
                        if (parent == null || themeExists(c, parent)) {
                            upsertTheme(c, theme)
                            iterator.remove()
                            progressed = true
                        }
                    }
                    if (!progressed) {
                        throw IllegalStateException("主题的父节点缺失或成环：" + pendingThemes.joinToString { it.id })
                    }
                }
                for ((key, rec) in records) {
                    if (rec == null) continue
                    when (rec.kind) {
                        "action" -> upsertAction(c, rec)
                        "milestone" -> upsertMilestone(c, rec)
                        "worklog" -> upsertWorkLog(c, rec)
                    }
                }
                c.commit()
            } catch (t: Throwable) {
                runCatching { c.rollback() }
                throw t
            } finally {
                c.autoCommit = true
            }
        }
    }

    private data class SyncRecord(
        val kind: String,
        val id: String,
        val values: JsonObject,
    ) {
        val planId: String? get() = values.string("plan_id")
        val parentId: String? get() = values.string("parent_id")
    }

    private fun decodeRecord(key: String, bytes: ByteArray): SyncRecord {
        val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject
        val kind = root.string("kind") ?: throw IllegalArgumentException("同步记录缺少 kind：$key")
        val id = root.string("id") ?: throw IllegalArgumentException("同步记录缺少 id：$key")
        require(key == "$kind/$id") { "同步记录 key 与内容不一致：$key" }
        return SyncRecord(kind, id, root)
    }

    private fun record(kind: String, key: String): SyncRecord {
        val id = key.removePrefix("$kind/")
        return SyncRecord(kind, id, JsonObject(emptyMap()))
    }

    private fun encodePlan(rs: ResultSet): ByteArray = buildJsonObject {
        put("kind", "plan")
        put("id", rs.getString("id"))
        put("title", rs.getString("title"))
        put("goal", rs.getString("goal"))
        put("created_at", rs.getLong("created_at"))
        put("archived_at", rs.getLongNullable("archived_at"))
    }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeTheme(rs: ResultSet): ByteArray = buildJsonObject {
        put("kind", "theme")
        put("id", rs.getString("id"))
        put("plan_id", rs.getString("plan_id"))
        put("parent_id", rs.getString("parent_id"))
        put("title", rs.getString("title"))
        put("sort_order", rs.getInt("sort_order"))
        put("created_at", rs.getLong("created_at"))
    }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeAction(rs: ResultSet): ByteArray = buildJsonObject {
        put("kind", "action")
        put("id", rs.getString("id"))
        put("plan_id", rs.getString("plan_id"))
        put("theme_id", rs.getString("theme_id"))
        put("title", rs.getString("title"))
        put("done", rs.getInt("done") != 0)
        put("created_at", rs.getLong("created_at"))
        put("done_at", rs.getLongNullable("done_at"))
        put("sort_order", rs.getInt("sort_order"))
    }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeMilestone(rs: ResultSet): ByteArray = buildJsonObject {
        put("kind", "milestone")
        put("id", rs.getString("id"))
        put("plan_id", rs.getString("plan_id"))
        put("target_kind", rs.getString("target_kind"))
        put("target_id", rs.getString("target_id"))
        put("title", rs.getString("title"))
        put("done", rs.getInt("done") != 0)
        put("created_at", rs.getLong("created_at"))
        put("done_at", rs.getLongNullable("done_at"))
        put("sort_order", rs.getInt("sort_order"))
    }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeWorkLog(rs: ResultSet): ByteArray = buildJsonObject {
        put("kind", "worklog")
        put("id", rs.getString("id"))
        put("plan_id", rs.getString("plan_id"))
        put("target_kind", rs.getString("target_kind"))
        put("target_id", rs.getString("target_id"))
        put("minutes", rs.getInt("minutes"))
        put("logged_at", rs.getLong("logged_at"))
        put("source", rs.getString("source"))
        put("note", rs.getString("note"))
    }.toString().toByteArray(Charsets.UTF_8)

    private fun deleteRecord(c: Connection, rec: SyncRecord) {
        val table = tableOf(rec.kind)
        c.prepareStatement("DELETE FROM $table WHERE id = ?").use { ps ->
            ps.setString(1, rec.id)
            ps.executeUpdate()
        }
    }

    private fun themeExists(c: Connection, id: String): Boolean =
        c.prepareStatement("SELECT 1 FROM plan_theme WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { it.next() }
        }

    private fun upsertPlan(c: Connection, rec: SyncRecord) {
        val v = rec.values
        val updated = c.prepareStatement(
            "UPDATE plan SET title = ?, goal = ?, created_at = ?, archived_at = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, v.string("title").orEmpty())
            ps.setString(2, v.string("goal").orEmpty())
            ps.setLong(3, v.long("created_at") ?: 0L)
            setLongNullable(ps, 4, v.long("archived_at"))
            ps.setString(5, rec.id)
            ps.executeUpdate()
        }
        if (updated > 0) return
        c.prepareStatement(
            "INSERT INTO plan(id, title, goal, created_at, archived_at) VALUES (?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, rec.id)
            ps.setString(2, v.string("title").orEmpty())
            ps.setString(3, v.string("goal").orEmpty())
            ps.setLong(4, v.long("created_at") ?: 0L)
            setLongNullable(ps, 5, v.long("archived_at"))
            ps.executeUpdate()
        }
    }

    private fun upsertTheme(c: Connection, rec: SyncRecord) {
        val v = rec.values
        val updated = c.prepareStatement(
            "UPDATE plan_theme SET plan_id = ?, parent_id = ?, title = ?, sort_order = ?, created_at = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, v.string("plan_id").orEmpty())
            ps.setString(2, v.string("parent_id"))
            ps.setString(3, v.string("title").orEmpty())
            ps.setInt(4, v.long("sort_order")?.toInt() ?: 0)
            ps.setLong(5, v.long("created_at") ?: 0L)
            ps.setString(6, rec.id)
            ps.executeUpdate()
        }
        if (updated > 0) return
        c.prepareStatement(
            "INSERT INTO plan_theme(id, plan_id, parent_id, title, sort_order, created_at) VALUES (?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, rec.id)
            ps.setString(2, v.string("plan_id").orEmpty())
            ps.setString(3, v.string("parent_id"))
            ps.setString(4, v.string("title").orEmpty())
            ps.setInt(5, v.long("sort_order")?.toInt() ?: 0)
            ps.setLong(6, v.long("created_at") ?: 0L)
            ps.executeUpdate()
        }
    }

    private fun upsertAction(c: Connection, rec: SyncRecord) {
        val v = rec.values
        val updated = c.prepareStatement(
            "UPDATE plan_action SET plan_id = ?, theme_id = ?, title = ?, done = ?, created_at = ?, done_at = ?, sort_order = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, v.string("plan_id").orEmpty())
            ps.setString(2, v.string("theme_id"))
            ps.setString(3, v.string("title").orEmpty())
            ps.setInt(4, if (v.bool("done") == true) 1 else 0)
            ps.setLong(5, v.long("created_at") ?: 0L)
            setLongNullable(ps, 6, v.long("done_at"))
            ps.setInt(7, v.long("sort_order")?.toInt() ?: 0)
            ps.setString(8, rec.id)
            ps.executeUpdate()
        }
        if (updated > 0) return
        c.prepareStatement(
            "INSERT INTO plan_action(id, plan_id, theme_id, title, done, created_at, done_at, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, rec.id)
            ps.setString(2, v.string("plan_id").orEmpty())
            ps.setString(3, v.string("theme_id"))
            ps.setString(4, v.string("title").orEmpty())
            ps.setInt(5, if (v.bool("done") == true) 1 else 0)
            ps.setLong(6, v.long("created_at") ?: 0L)
            setLongNullable(ps, 7, v.long("done_at"))
            ps.setInt(8, v.long("sort_order")?.toInt() ?: 0)
            ps.executeUpdate()
        }
    }

    private fun upsertMilestone(c: Connection, rec: SyncRecord) {
        val v = rec.values
        val updated = c.prepareStatement(
            "UPDATE plan_milestone SET plan_id = ?, target_kind = ?, target_id = ?, title = ?, done = ?, created_at = ?, done_at = ?, sort_order = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, v.string("plan_id").orEmpty())
            ps.setString(2, v.string("target_kind"))
            ps.setString(3, v.string("target_id"))
            ps.setString(4, v.string("title").orEmpty())
            ps.setInt(5, if (v.bool("done") == true) 1 else 0)
            ps.setLong(6, v.long("created_at") ?: 0L)
            setLongNullable(ps, 7, v.long("done_at"))
            ps.setInt(8, v.long("sort_order")?.toInt() ?: 0)
            ps.setString(9, rec.id)
            ps.executeUpdate()
        }
        if (updated > 0) return
        c.prepareStatement(
            "INSERT INTO plan_milestone(id, plan_id, target_kind, target_id, title, done, created_at, done_at, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, rec.id)
            ps.setString(2, v.string("plan_id").orEmpty())
            ps.setString(3, v.string("target_kind"))
            ps.setString(4, v.string("target_id"))
            ps.setString(5, v.string("title").orEmpty())
            ps.setInt(6, if (v.bool("done") == true) 1 else 0)
            ps.setLong(7, v.long("created_at") ?: 0L)
            setLongNullable(ps, 8, v.long("done_at"))
            ps.setInt(9, v.long("sort_order")?.toInt() ?: 0)
            ps.executeUpdate()
        }
    }

    private fun upsertWorkLog(c: Connection, rec: SyncRecord) {
        val v = rec.values
        val updated = c.prepareStatement(
            "UPDATE plan_work_log SET plan_id = ?, target_kind = ?, target_id = ?, minutes = ?, logged_at = ?, source = ?, note = ? WHERE id = ?",
        ).use { ps ->
            ps.setString(1, v.string("plan_id").orEmpty())
            ps.setString(2, v.string("target_kind"))
            ps.setString(3, v.string("target_id"))
            ps.setInt(4, v.long("minutes")?.toInt() ?: 0)
            ps.setLong(5, v.long("logged_at") ?: 0L)
            ps.setString(6, v.string("source").orEmpty())
            ps.setString(7, v.string("note").orEmpty())
            ps.setString(8, rec.id)
            ps.executeUpdate()
        }
        if (updated > 0) return
        c.prepareStatement(
            "INSERT INTO plan_work_log(id, plan_id, target_kind, target_id, minutes, logged_at, source, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, rec.id)
            ps.setString(2, v.string("plan_id").orEmpty())
            ps.setString(3, v.string("target_kind"))
            ps.setString(4, v.string("target_id"))
            ps.setInt(5, v.long("minutes")?.toInt() ?: 0)
            ps.setLong(6, v.long("logged_at") ?: 0L)
            ps.setString(7, v.string("source").orEmpty())
            ps.setString(8, v.string("note").orEmpty())
            ps.executeUpdate()
        }
    }

    private fun tableOf(kind: String): String = when (kind) {
        "plan" -> "plan"
        "theme" -> "plan_theme"
        "action" -> "plan_action"
        "milestone" -> "plan_milestone"
        "worklog" -> "plan_work_log"
        else -> throw IllegalArgumentException("未知计划记录类型：$kind")
    }

    private fun setLongNullable(ps: java.sql.PreparedStatement, index: Int, value: Long?) {
        if (value == null) ps.setNull(index, java.sql.Types.INTEGER) else ps.setLong(index, value)
    }
}

private fun ResultSet.getLongNullable(column: String): Long? {
    val value = getLong(column)
    return if (wasNull()) null else value
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

private fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull
