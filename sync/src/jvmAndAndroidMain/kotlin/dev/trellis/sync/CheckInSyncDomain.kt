package dev.trellis.sync

import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** Immutable event IDs. Absence is never a deletion, even after a local database restore. */
class CheckInSyncDomain(
    private val export: suspend () -> Map<String, ByteArray>,
    private val ingest: suspend (Map<String, ByteArray>) -> Int,
    private val unresolved: suspend () -> Set<String>,
) : SyncDomain {
    override val id = SyncConfig.DOMAIN_CHECK_INS
    override suspend fun scanLocal() = export()
    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) {
        require(!deleted && bytes != null)
        ingest(mapOf(key to bytes))
    }

    internal suspend fun exchange(remote: SyncTransport, store: SyncStore, clock: HlcClock): SyncReport {
        val device = store.deviceId()
        val path = "heads/$id/$device.json"
        val local = scanLocal()
        val own = mutableMapOf<String, ObjectHead>()
        val heads = mutableMapOf<String, ObjectHead>()
        val blocked = mutableSetOf<String>()
        val incoming = mutableMapOf<String, ByteArray>()
        val errors = mutableListOf<String>()
        var pulled = 0
        var pushed = 0
        fun reject(key: String, head: ObjectHead, bytes: ByteArray? = null) {
            blocked += key
            val hash = sha256Hex("$key|$head".toByteArray())
            val file = File(store.dir, "conflicts/$id/$hash.conflict")
            if (!file.exists()) {
                file.parentFile.mkdirs()
                file.writeBytes(bytes ?: "异常打卡事件头，已跳过".toByteArray())
                store.recordConflict(id, key.take(256), head.hlc, head.sha256.take(64), head.deleted,
                    file.relativeTo(store.dir).invariantSeparatorsPath)
            }
        }
        // Inspect every device, including our own head even if LIST is temporarily incomplete.
        val listed = remote.list("heads/$id/").map { it.path }.toSet()
        for (file in listed + path) {
            val raw = remote.get(file)
            if (raw == null) {
                check(file !in listed) { "无法读取打卡索引，稍后重试" }
                continue
            }
            val index = decodeDeviceHeads(raw, strict = true)
            check(index != null && index.schema == DeviceHeads.SCHEMA && file == "heads/$id/${index.deviceId}.json") {
                "打卡索引损坏，已停止本轮交换"
            }
            if (file == path) own.putAll(index.objects)
            for ((key, head) in index.objects) {
                val previous = heads.putIfAbsent(key, head)
                if (head.deleted || head.size !in 1L..65536L || !SHA.matches(head.sha256) ||
                    key.length != 36 || runCatching { UUID.fromString(key).toString() }.getOrNull() != key ||
                    previous != null && previous.sha256 != head.sha256) reject(key, head)
            }
        }
        for ((key, head) in heads) {
            if (key in blocked) continue
            val bytes = local[key]
            if (bytes != null && sha256Hex(bytes) == head.sha256 && bytes.size.toLong() == head.size) continue
            try {
                val blob = remote.get("blobs/$id/${head.sha256}") ?: error("缺少打卡数据")
                if (bytes != null || blob.size.toLong() != head.size || sha256Hex(blob) != head.sha256) {
                    reject(key, head, blob.takeIf { it.size <= 65536 })
                } else incoming[key] = blob
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errors += "打卡拉取失败，下一轮重试" }
        }
        // The store validates the whole batch before writing. Isolate bad envelopes without losing good ones.
        suspend fun process(batch: Map<String, ByteArray>) {
            try {
                pulled += ingest(batch)
            } catch (bad: Exception) {
                if (bad !is IllegalArgumentException && bad !is java.time.DateTimeException &&
                    bad !is java.nio.charset.CharacterCodingException) throw bad
                if (batch.size == 1) {
                    val (key, bytes) = batch.entries.first()
                    reject(key, heads.getValue(key), bytes)
                } else {
                    val entries = batch.toList()
                    val mid = entries.size / 2
                    process(entries.take(mid).toMap())
                    process(entries.drop(mid).toMap())
                }
            }
        }
        if (incoming.isNotEmpty()) process(incoming)
        for ((key, bytes) in local) {
            if (key in heads) continue
            val sha = sha256Hex(bytes)
            remote.put("blobs/$id/$sha", bytes)
            own[key] = ObjectHead(clock.next(), sha, bytes.size.toLong())
            pushed++
        }
        // Only published heads count. Failed PUTs leave no optimistic baseline to suppress retries.
        if (pushed > 0) remote.put(path, encodeDeviceHeads(DeviceHeads(deviceId = device, objects = own)))
        val pending = unresolved().size
        if (pending > 0) errors += "有 $pending 条打卡事件待核对"
        if (blocked.isNotEmpty()) errors += "已隔离 ${blocked.size} 条异常打卡事件"
        return SyncReport(pulled, pushed, blocked.size, errors.distinct())
    }

    private companion object { val SHA = Regex("[0-9a-f]{64}") }
}
