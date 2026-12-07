package dev.trellis.app.desktop

import dev.trellis.kernel.storage.StorageBackend
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 把存储落到一个 JSON 文件里。
 *
 * 刻意做得很笨：整个数据集读进内存，每次写完整落盘一次。
 * 对「一个人自己的待办清单」这个量级完全够用，而且**没有并发和事务的坑**。
 *
 * 真正的 SQL 后端落地时替换这个类即可  内核只认 [StorageBackend] 接口，
 * 上层插件只认 `PlanService`，两边都不用改。
 */
class FileStorageBackend(private val file: File) : StorageBackend {

    private val json = Json { prettyPrint = true }
    private val serializer = MapSerializer(String.serializer(), MapSerializer(String.serializer(), String.serializer()))
    private val lock = Mutex()

    private val data: MutableMap<String, MutableMap<String, String>> = load()

    private fun load(): MutableMap<String, MutableMap<String, String>> {
        if (!file.exists()) return mutableMapOf()
        return try {
            json.decodeFromString(serializer, file.readText(Charsets.UTF_8).removePrefix("\uFEFF"))
                .mapValues { it.value.toMutableMap() }
                .toMutableMap()
        } catch (t: Exception) {
            // 存储文件坏了不该让 App 打不开  备份一份再从空开始
            val backup = File(file.parentFile, file.name + ".broken")
            runCatching { file.copyTo(backup, overwrite = true) }
            mutableMapOf()
        }
    }

    private fun persist(next: Map<String, Map<String, String>>) {
        val parent = file.absoluteFile.parentFile
        parent.mkdirs()
        val temporary = File.createTempFile("trellis-store-", ".tmp", parent)
        try {
            temporary.outputStream().use {
                it.write(json.encodeToString(serializer, next).toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    override suspend fun read(namespace: String, key: String): String? = lock.withLock {
        data[namespace]?.get(key)
    }

    override suspend fun write(namespace: String, key: String, value: String) = lock.withLock {
        val updated = data[namespace].orEmpty().toMutableMap().apply { put(key, value) }
        persist(data + (namespace to updated))
        data[namespace] = updated
    }

    override suspend fun delete(namespace: String, key: String) = lock.withLock {
        val updated = data[namespace]?.toMutableMap() ?: return@withLock
        if (updated.remove(key) == null) return@withLock
        persist(data + (namespace to updated))
        data[namespace] = updated
    }

    override suspend fun keys(namespace: String, prefix: String): List<String> = lock.withLock {
        data[namespace]?.keys?.filter { it.startsWith(prefix) }?.sorted().orEmpty()
    }

    override suspend fun clearNamespace(namespace: String): Int = lock.withLock {
        val removed = data[namespace]?.size ?: return@withLock 0
        persist(data - namespace)
        data.remove(namespace)
        removed
    }

    override suspend fun namespaces(): List<String> = lock.withLock {
        data.filterValues { it.isNotEmpty() }.keys.sorted()
    }

    override suspend fun sizeOf(namespace: String): Long = lock.withLock {
        data[namespace]?.entries?.sumOf { (k, v) ->
            (k.encodeToByteArray().size + v.encodeToByteArray().size).toLong()
        } ?: 0L
    }
}
