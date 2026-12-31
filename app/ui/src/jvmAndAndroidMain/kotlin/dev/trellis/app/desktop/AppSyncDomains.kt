package dev.trellis.app.desktop

import dev.trellis.activity.ActivityStore
import dev.trellis.activity.Attribution
import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.activity.FocusSessionStore
import dev.trellis.activity.attributionSyncKey
import dev.trellis.feature.plan.tree.TreePlanSyncStore
import dev.trellis.sync.KeyedFilesDomain
import dev.trellis.sync.SyncConfig
import dev.trellis.sync.SyncDomain
import dev.trellis.sync.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.io.File

/**
 * 宿主侧的业务同步域：计划与待办、活动与专注、概念库与知识网络、共享偏好。
 *
 * 只把「跨设备有意义的用户资产」接进来：
 * - 计划树按记录级同步（计划/主题/行动/里程碑/工作记录），删除走引擎墓碑；
 * - 活动页只同步已结束的专注记录、分类规则与知识网络；原始 AW 采集事件、
 *   活动采集设置、进行中的计时器都留在本机；
 * - 概念库按概念记录同步（定义 + 别名），不从笔记正文自动学别名；
 * - 共享偏好只是几份整文件配置，走通用文件域（并发修改保留冲突副本）。
 */
internal fun buildAppSyncDomains(home: File, enabled: Set<String>): List<SyncDomain> = buildList {
    if (SyncConfig.DOMAIN_PLANS in enabled) {
        add(TreePlanSyncDomain(TreePlanSyncStore(File(home, "plans/plan-tree.db").toPath())))
        add(
            KeyedFilesDomain(
                id = "plans-files",
                files = mapOf("colors.json" to File(home, "plans/colors.json")),
            ),
        )
    }
    if (SyncConfig.DOMAIN_ACTIVITY in enabled) {
        add(
            FocusSessionSyncDomain(
                FocusSessionStore(
                    database = File(home, "activity/activity.db"),
                    legacyDatabase = File(home, "plans/plan.db"),
                ),
            ),
        )
        add(
            KeyedFilesDomain(
                id = "activity-taxonomy",
                files = mapOf("taxonomy.json" to File(home, "activity/taxonomy.json")),
            ),
        )
        add(AttributionSyncDomain(File(home, "activity/activity.db")))
    }
    if (SyncConfig.DOMAIN_CONCEPTS in enabled) {
        add(ConceptSyncDomain(ConceptMetaStore(home)))
        add(
            KeyedFilesDomain(
                id = "knowledge-graph",
                files = mapOf("graph.user.json" to File(home, "knowledge/graph.user.json")),
            ),
        )
    }
    if (SyncConfig.DOMAIN_PREFS in enabled) {
        add(
            KeyedFilesDomain(
                id = "prefs",
                files = mapOf(
                    "study.json" to File(home, "study.json"),
                    "steward/settings.json" to File(home, "steward/settings.json"),
                ),
            ),
        )
        add(LineLogSyncDomain("steward-memory", File(home, "steward/memory.jsonl")))
    }
    if (SyncConfig.DOMAIN_PRACTICE in enabled) {
        add(LineLogSyncDomain("exam-attempts", File(home, "exams/attempts.jsonl")))
    }
}

/** 计划树记录域：逐条缓冲远端变更，flush 时按依赖顺序一次事务落库。 */
internal class TreePlanSyncDomain(private val store: TreePlanSyncStore) : SyncDomain {
    override val id: String = "plans-tree"

    private val pending = LinkedHashMap<String, ByteArray?>()

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) { store.snapshot() }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        synchronized(pending) { pending[key] = if (deleted) null else bytes }
    }

    override suspend fun flushRemote() {
        val batch = synchronized(pending) {
            val copy = pending.toMap()
            pending.clear()
            copy
        }
        if (batch.isNotEmpty()) withContext(Dispatchers.IO) { store.applyChanges(batch) }
    }
}

/** 专注记录域：只同步已结束的会话；进行中的计时留在设备本地。 */
internal class FocusSessionSyncDomain(private val store: FocusSessionStore) : SyncDomain {
    override val id: String = "activity-focus"

    private val pending = LinkedHashMap<String, ByteArray?>()

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        store.exportClosedSessions().associate { it.id to encodeFocusSession(it) }
    }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        synchronized(pending) { pending[key] = if (deleted) null else bytes }
    }

    override suspend fun flushRemote() {
        val batch = synchronized(pending) {
            val copy = pending.toMap()
            pending.clear()
            copy
        }
        if (batch.isEmpty()) return
        val changes = batch.mapValues { (key, bytes) -> bytes?.let { decodeFocusSession(key, it) } }
        withContext(Dispatchers.IO) { store.applySyncedSessions(changes) }
    }
}

/** 概念库域：按概念记录同步定义与别名；远端更新后笔记的派生缓存由下次打开/保存重算。 */
internal class ConceptSyncDomain(private val store: ConceptMetaStore) : SyncDomain {
    override val id: String = "concepts"

    private val pending = LinkedHashMap<String, ByteArray?>()

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) { store.syncSnapshot() }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        synchronized(pending) { pending[key] = if (deleted) null else bytes }
    }

    override suspend fun flushRemote() {
        val batch = synchronized(pending) {
            val copy = pending.toMap()
            pending.clear()
            copy
        }
        if (batch.isEmpty()) return
        val ok = withContext(Dispatchers.IO) { store.applySyncRecords(batch) }
        check(ok) { "概念库写入失败" }
    }
}

/** 任务归因域：按稳定 key（创建时就确定的时间段/任务/来源）同步，数据库自增 id 不跨端。 */
internal class AttributionSyncDomain(private val database: File) : SyncDomain {
    override val id: String = "activity-attribution"

    private val pending = LinkedHashMap<String, ByteArray?>()

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        ActivityStore.open(database.toPath()).use { store ->
            store.allAttributions().associate { attributionSyncKey(it) to encodeAttribution(it) }
        }
    }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        synchronized(pending) { pending[key] = if (deleted) null else bytes }
    }

    override suspend fun flushRemote() {
        val batch = synchronized(pending) {
            val copy = pending.toMap()
            pending.clear()
            copy
        }
        if (batch.isEmpty()) return
        withContext(Dispatchers.IO) {
            ActivityStore.open(database.toPath()).use { store ->
                val connection = store.connection
                connection.autoCommit = false
                try {
                    for ((key, bytes) in batch) {
                        if (bytes == null) {
                            store.deleteAttributionBySyncKey(key)
                        } else {
                            store.upsertAttributionBySyncKey(decodeAttribution(key, bytes))
                        }
                    }
                    connection.commit()
                } catch (t: Throwable) {
                    runCatching { connection.rollback() }
                    throw t
                } finally {
                    connection.autoCommit = true
                }
            }
        }
    }
}

/**
 * 追加式日志域（管家记忆、练习作答记录）：一行就是一条不可变记录，key = 行内容的哈希。
 *
 * 两端各写各的行 → 取并集去重；同一个 key 重复应用只保留一行。删除通过行哈希移除。
 */
internal class LineLogSyncDomain(
    override val id: String,
    private val file: File,
) : SyncDomain {

    private val pending = LinkedHashMap<String, ByteArray?>()

    private fun readLines(): List<String> =
        if (!file.isFile) emptyList()
        else runCatching { file.readLines(Charsets.UTF_8).filter { it.isNotBlank() } }.getOrDefault(emptyList())

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        readLines().associate { line -> sha256Hex(line.toByteArray(Charsets.UTF_8)) to line.toByteArray(Charsets.UTF_8) }
    }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        val normalized = if (deleted || bytes == null) null else bytes.toString(Charsets.UTF_8).trimEnd('\r', '\n')
        synchronized(pending) { pending[key] = normalized?.toByteArray(Charsets.UTF_8) }
    }

    override suspend fun flushRemote() {
        val batch = synchronized(pending) {
            val copy = pending.toMap()
            pending.clear()
            copy
        }
        if (batch.isEmpty()) return
        withContext(Dispatchers.IO) {
            synchronized(this@LineLogSyncDomain) {
                val lines = readLines().toMutableList()
                val keys = lines.map { sha256Hex(it.toByteArray(Charsets.UTF_8)) }.toMutableSet()
                var changed = false
                for ((key, bytes) in batch) {
                    if (bytes == null) {
                        if (keys.remove(key)) {
                            lines.removeAll { sha256Hex(it.toByteArray(Charsets.UTF_8)) == key }
                            changed = true
                        }
                    } else {
                        val line = bytes.toString(Charsets.UTF_8).trimEnd('\r', '\n')
                        if (line.isNotBlank() && keys.add(key)) {
                            lines += line
                            changed = true
                        }
                    }
                }
                if (changed) writeLines(lines)
            }
        }
    }

    private fun writeLines(lines: List<String>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp-" + System.nanoTime())
        val text = if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n"
        try {
            tmp.writeText(text, Charsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}

internal fun encodeAttribution(a: Attribution): ByteArray = buildJsonObject {
    put("from_ms", a.fromMs)
    put("to_ms", a.toMs)
    put("task_ref", a.taskRef)
    put("source", a.source)
    put("confidence", a.confidence)
    put("status", a.status)
    put("reason", a.reason?.let(::JsonPrimitive) ?: JsonNull)
    put("created_at", a.createdAt)
    put("updated_at", a.updatedAt)
}.toString().toByteArray(Charsets.UTF_8)

internal fun decodeAttribution(key: String, bytes: ByteArray): Attribution {
    val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject
    val row = Attribution(
        fromMs = root.attLong("from_ms") ?: throw IllegalArgumentException("归因缺少开始时间：$key"),
        toMs = root.attLong("to_ms") ?: throw IllegalArgumentException("归因缺少结束时间：$key"),
        taskRef = root.attString("task_ref").orEmpty(),
        source = root.attString("source").orEmpty(),
        confidence = (root["confidence"] as? JsonPrimitive)?.doubleOrNull ?: 1.0,
        status = root.attString("status").orEmpty(),
        reason = root.attString("reason"),
        createdAt = root.attLong("created_at") ?: 0L,
        updatedAt = root.attLong("updated_at") ?: 0L,
    )
    require(attributionSyncKey(row) == key) { "归因 key 与内容不一致：$key" }
    return row
}

internal fun encodeFocusSession(s: FocusSession): ByteArray = buildJsonObject {
    put("id", s.id)
    put("task_ref", s.taskRef)
    put("title", s.title)
    put("subtitle", s.subtitle)
    put("plan_id", s.planId?.let(::JsonPrimitive) ?: JsonNull)
    put("last_seen_ms", s.lastSeenMs)
    put("status", s.status)
    put("intervals", buildJsonArray {
        for (interval in s.intervals) {
            add(
                buildJsonObject {
                    put("from_ms", interval.fromMs)
                    put(
                        "to_ms",
                        interval.toMs?.let(::JsonPrimitive) ?: JsonNull,
                    )
                },
            )
        }
    })
    put("note", s.note)
    put("work_log_id", s.workLogId?.let(::JsonPrimitive) ?: JsonNull)
    put("credit_task", s.creditTask)
}.toString().toByteArray(Charsets.UTF_8)

internal fun decodeFocusSession(key: String, bytes: ByteArray): FocusSession {
    val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject
    val id = root.focusString("id") ?: throw IllegalArgumentException("专注记录缺少 id：$key")
    require(id == key) { "专注记录 key 与 id 不一致：$key" }
    val status = root.focusString("status").orEmpty()
    require(status == "closed" || status == "recovered") { "只接受已结束的专注记录：$key" }
    val intervals = (root["intervals"] as? kotlinx.serialization.json.JsonArray)
        ?.map { element ->
            val obj = element.jsonObject
            FocusInterval(
                fromMs = obj["from_ms"]?.jsonPrimitive?.longOrNull
                    ?: throw IllegalArgumentException("专注记录缺少开始时间：$key"),
                toMs = (obj["to_ms"] as? JsonPrimitive)?.longOrNull
                    ?: throw IllegalArgumentException("专注记录缺少结束时间：$key"),
            )
        }.orEmpty()
    require(intervals.isNotEmpty()) { "专注记录缺少时间段：$key" }
    return FocusSession(
        id = id,
        taskRef = root.focusString("task_ref").orEmpty(),
        title = root.focusString("title").orEmpty(),
        subtitle = root.focusString("subtitle").orEmpty(),
        planId = root.focusString("plan_id"),
        intervals = intervals,
        lastSeenMs = root.focusLong("last_seen_ms") ?: intervals.last().toMs ?: 0L,
        status = status,
        startedAt = intervals.first().fromMs,
        timer = null,
        note = root.focusString("note").orEmpty(),
        workLogId = root.focusString("work_log_id"),
        creditTask = (root["credit_task"] as? JsonPrimitive)?.contentOrNull == "true",
    )
}

private fun JsonObject.focusString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject.focusLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

private fun JsonObject.attString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject.attLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
