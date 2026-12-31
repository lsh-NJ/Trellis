package dev.trellis.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 一组固定文件的小型同步域：key 由宿主定义，值就是文件原始字节。
 *
 * 适合「整份文件就是用户资产」的配置/策展类数据（学习节奏、管家设置、计划颜色、
 * 活动分类规则、知识网络用户整理）。合并策略走引擎的通用文件规则：一边改直接同步，
 * 两边同时改保留本地版本并把远端版本落成冲突副本，不静默覆盖。
 *
 * key 白名单在构造时给定，远端传来的未知 key 直接拒绝，避免任意写文件。
 */
class KeyedFilesDomain(
    override val id: String,
    private val files: Map<String, File>,
) : SyncDomain {

    override suspend fun scanLocal(): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        buildMap {
            for ((key, file) in files) {
                if (!file.isFile) continue
                runCatching { file.readBytes() }.getOrNull()?.let { put(key, it) }
            }
        }
    }

    override suspend fun applyRemote(key: String, bytes: ByteArray?, deleted: Boolean) = withContext(Dispatchers.IO) {
        val file = files[key] ?: throw IllegalArgumentException("未知同步文件：$key")
        if (deleted) {
            if (file.isFile) file.delete()
            return@withContext
        }
        requireNotNull(bytes) { "收到非删除却没有内容：$key" }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp-" + System.nanoTime())
        try {
            tmp.writeBytes(bytes)
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
