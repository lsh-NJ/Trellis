package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.sync.SyncConfig
import dev.trellis.sync.SyncStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * F-10：同步冲突的**只读**列表。
 *
 * 以前设置页只在同步报告里念一句「冲突 N」，全应用没有入口看到底哪个文件冲突了、
 * 两边各是什么版本。这里直接读 [SyncStore] 维护的冲突账本
 * `<home>/sync/conflicts.jsonl`（每同步出一处冲突就追加一行），把
 * **文件路径 / 时间 / 域 / 本机与远端摘要**摆出来。
 *
 * 刻意不提供「保留本机 / 保留远端」按钮：同步引擎现在没有这个机制——冲突时它按规则
 * 挑一份作为当前文件（多数情况是本机改动优先），另一份写成 `sync/conflicts/` 下的副本，
 * 不会自动合并。界面必须如实说明，并提供「打开冲突目录」让用户自己取回内容，
 * 而不是放两个按了没用的按钮（评审 F-10 的原话：别假装能解决）。
 *
 * 读取只做 `readText`/`length` 这类只读操作；**坏行、坏文件一律跳过**，不抛异常——
 * 同步账本是 append-only 的文本，写了一半的行完全可能出现，设置页不能因此打不开。
 */

/** 一条冲突记录；字段来自 [dev.trellis.sync.encodeConflictRecord] 写下的 JSON 行。 */
internal data class SyncConflictRow(
    /** 账本记录时间（epoch ms）；解析不到就是 null，界面不编时间。 */
    val at: Long?,
    /** 同步域：`notes` / `plan-docs`；认不出的域原样保留。 */
    val domain: String,
    /** 域内相对路径（文件域就是文件相对路径）。 */
    val key: String,
    /** 远端版本是不是一次删除。 */
    val remoteDeleted: Boolean,
    /** 远端内容 sha256（删除时为空串）。 */
    val remoteSha: String,
    /** 远端版本 HLC（只用于展示/排查）。 */
    val remoteHlc: String,
    /** 远端副本相对 `<home>/sync/` 的路径；远端删除时没有内容，为 null。 */
    val copyPath: String?,
    /** 本机当前这个文件还在不在。 */
    val localExists: Boolean,
    /** 本机当前文件大小（字节）；不存在为 0。 */
    val localSize: Long,
    /** 冲突副本文件在不在（账本可能早于手动清理）。 */
    val copyExists: Boolean,
    /** 冲突副本大小（字节）。 */
    val copySize: Long,
)

private val conflictJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 域 id → 本机目录（和 [dev.trellis.sync.TrellisSyncService] 装配的 FileTreeDomain 一致）。 */
internal fun syncDomainLocalRoot(home: File, domain: String): File? = when (domain) {
    SyncConfig.DOMAIN_NOTES -> File(File(home, "knowledge"), "notes")
    SyncConfig.DOMAIN_PLAN_DOCS -> File(File(home, "knowledge"), "plan-docs")
    else -> null
}

/** 域 id → 界面上的短名；认不出的域原样显示，别把用户数据藏起来。 */
internal fun syncDomainLabel(domain: String): String = when (domain) {
    SyncConfig.DOMAIN_CHECK_INS -> "打卡事件"
    SyncConfig.DOMAIN_NOTES -> "笔记"
    SyncConfig.DOMAIN_PLAN_DOCS -> "计划文档"
    "plans-tree" -> "计划与待办"
    "plans-files" -> "计划颜色"
    "activity-focus" -> "专注记录"
    "activity-taxonomy" -> "活动分类"
    "activity-attribution" -> "任务归因"
    "concepts" -> "概念库"
    "knowledge-graph" -> "知识网络"
    "prefs" -> "共享偏好"
    "steward-memory" -> "管家记忆"
    "exam-attempts" -> "练习作答"
    else -> domain.ifBlank { "未知域" }
}

/**
 * 读冲突账本，**最新的在前**。
 *
 * - 文件不存在 / 读不了：返回空列表（从没冲突过是常态，不是错误）；
 * - 单行坏掉：跳过该行，继续读别的；
 * - 只做只读访问（`length`/`exists`），不修改同步目录。
 */
internal fun readSyncConflicts(home: File): List<SyncConflictRow> {
    // 用 SyncStore 定位 `<home>/sync/`：目录约定只写在 :sync 模块里，这里不另猜路径。
    val syncDir = runCatching { SyncStore(home).dir }.getOrNull() ?: return emptyList()
    val log = File(syncDir, "conflicts.jsonl")
    if (!log.isFile) return emptyList()
    val lines = runCatching { log.readLines(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
    return lines.asReversed().mapNotNull { line -> parseSyncConflictLine(home, syncDir, line) }
}

/** 解析一行冲突账本；坏行返回 null（调用方跳过）。测试直接调这个函数。 */
internal fun parseSyncConflictLine(home: File, syncDir: File, line: String): SyncConflictRow? {
    val text = line.trim().removePrefix("\uFEFF").trim()
    if (text.isEmpty()) return null
    val root = runCatching { conflictJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    return runCatching { conflictRowOf(home, syncDir, root) }.getOrNull()
}

private fun conflictRowOf(home: File, syncDir: File, root: JsonObject): SyncConflictRow? {
    val key = root["key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val domain = root["domain"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val copyPath = root["copyPath"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    val local = localFileOf(home, domain, key)
    val copy = copyFileOf(syncDir, copyPath)
    return SyncConflictRow(
        at = root["at"]?.jsonPrimitive?.longOrNull,
        domain = domain,
        key = key,
        remoteDeleted = root["remoteDeleted"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
        remoteSha = root["remoteSha"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        remoteHlc = root["remoteHlc"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        copyPath = copyPath,
        localExists = local?.isFile == true,
        localSize = local?.takeIf { it.isFile }?.length() ?: 0L,
        copyExists = copy?.isFile == true,
        copySize = copy?.takeIf { it.isFile }?.length() ?: 0L,
    )
}

/** key → 本机文件；带 `..` 之类的越界 key 直接拒绝（远端账本也是不可信输入）。 */
private fun localFileOf(home: File, domain: String, key: String): File? {
    val root = syncDomainLocalRoot(home, domain) ?: return null
    val normalized = key.replace('\\', '/').trim('/')
    if (normalized.isEmpty()) return null
    val segments = normalized.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
    return runCatching {
        val rootPath = root.canonicalFile
        val file = File(root, normalized).canonicalFile
        if (file.path.startsWith(rootPath.path + File.separator)) file else null
    }.getOrNull()
}

/** copyPath 是相对 `<home>/sync/` 的账本路径；同样不允许越界。 */
private fun copyFileOf(syncDir: File, copyPath: String?): File? {
    if (copyPath.isNullOrBlank()) return null
    val normalized = copyPath.replace('\\', '/').trim('/')
    val segments = normalized.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
    return runCatching {
        val rootPath = syncDir.canonicalFile
        val file = File(syncDir, normalized).canonicalFile
        if (file.path.startsWith(rootPath.path + File.separator)) file else null
    }.getOrNull()
}

/** 本机一侧的摘要：在不在、多大。不读正文，避免设置页碰到隐私内容。 */
internal fun conflictLocalSummary(row: SyncConflictRow): String =
    if (row.domain == SyncConfig.DOMAIN_CHECK_INS) "本机保留原记录，异常事件已隔离"
    else if (row.localExists) "本机：文件在，${formatByteSize(row.localSize)}" else "本机：文件已不存在"

/** 远端一侧的摘要：删除 / sha 前 8 位 + 副本大小。 */
internal fun conflictRemoteSummary(row: SyncConflictRow): String = when {
    row.remoteDeleted -> "远端：已删除（没有内容可恢复）"
    row.copyExists -> "远端：${row.remoteSha.take(8).ifBlank { "（无摘要）" }}，副本 ${formatByteSize(row.copySize)}"
    else -> "远端：${row.remoteSha.take(8).ifBlank { "（无摘要）" }}（副本文件已不在）"
}

/** 冲突时间：`11-24 15:02`；解析不到时间就不写（不拿 now 冒充）。 */
internal fun formatConflictTime(epochMs: Long?, zone: ZoneId): String? {
    if (epochMs == null || epochMs <= 0L) return null
    return Instant.ofEpochMilli(epochMs).atZone(zone).format(conflictTimeFormatter)
}

private val conflictTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/** 大小只给一位小数，够判断「是不是同一个版本」即可。 */
internal fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * 冲突列表：只读详情 + 说明 + 打开目录入口。
 *
 * [rows] 已按最新在前排好；[total] 是账本里的总条数（列表可能只显示最近 [visibleLimit] 条）。
 */
@Composable
internal fun SyncConflictPanel(
    rows: List<SyncConflictRow>,
    total: Int,
    zone: ZoneId,
    onOpenConflictsFolder: () -> Unit,
    visibleLimit: Int = 20,
) {
    if (rows.isEmpty()) return
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(shape)
            .background(tokens.colors.sunken.copy(alpha = 0.35f))
            .border(1.dp, tokens.colors.rule, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "同步冲突（" + total + "）",
                style = tokens.type.control,
                color = tokens.colors.ink,
                modifier = Modifier.weight(1f),
            )
            ChromeTextLink("打开冲突目录", onClick = onOpenConflictsFolder)
        }
        Text(
            "文件冲突保留副本，可手动取回。异常打卡事件单独隔离，不会覆盖本机记录。",
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
        rows.take(visibleLimit).forEach { row ->
            ConflictRowView(row, zone)
        }
        if (total > visibleLimit) {
            Text(
                "只显示最近 $visibleLimit 条，账本里还有 " + (total - visibleLimit) + " 条（见冲突目录）。",
                style = tokens.type.caption,
                color = tokens.colors.ink3,
            )
        }
    }
}

@Composable
private fun ConflictRowView(row: SyncConflictRow, zone: ZoneId) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.control))
            .background(tokens.colors.surface.copy(alpha = 0.6f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                syncDomainLabel(row.domain) + " · " + row.key,
                style = tokens.type.meta,
                color = tokens.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            formatConflictTime(row.at, zone)?.let { time ->
                Spacer(Modifier.width(6.dp))
                Text(time, style = tokens.type.caption, color = tokens.colors.ink3)
            }
        }
        Text(conflictLocalSummary(row), style = tokens.type.caption, color = tokens.colors.ink3)
        Text(conflictRemoteSummary(row), style = tokens.type.caption, color = tokens.colors.ink3)
        row.copyPath?.let { path ->
            Text(
                "副本：" + (if (row.copyExists) "sync/" + path else "sync/" + path + "（已不在）"),
                style = tokens.type.caption,
                color = tokens.colors.ink3,
            )
        }
    }
}
