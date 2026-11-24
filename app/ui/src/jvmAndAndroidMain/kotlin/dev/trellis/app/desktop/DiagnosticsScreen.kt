package dev.trellis.app.desktop

import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.unit.dp
import dev.trellis.kernel.audit.Actor
import dev.trellis.kernel.audit.AuditEntry
import dev.trellis.kernel.audit.AuditOutcome
import dev.trellis.kernel.diag.KernelError
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 诊断：这一页能做什么。
 *
 * 上面是「最近操作」—— 装、启用、停用、删除、彻底删除都留一行，重启之后还在
 * （`~/.trellis/audit.log`）。用户问「谁把插件删了」时，这里就是答案。
 * 下面是「出过什么事」—— 全部内核错误，按发生顺序。
 *
 * 这一页不在导航里：从设置页的「诊断」那块进来（左侧导航会把「设置」点亮）。
 *
 * R2 F-19：
 * - 每条错误补上发生时间（[KernelError.atMs] 本来就有，只是页面没显示）；
 * - 「最近操作」标出总数，超过 20 条时明说「仅显示最近 20 条」，不再静默截断；
 * - 页头加「复制本页」与「导出诊断包」：导出走 [HostPlatform.chooseExportFile]
 *   系统保存面板，内容含 `app.log` 路径、JDK 模块自检和内核错误；
 * - 页头状态行给出 `app.log` 的路径，导出文件里也含同一份。
 *
 * 为什么没有「清空」：审计日志和内核错误都归内核所有（`kernel.audit` / `kernel.errors`），
 * 界面不能也不该就地抹掉证据；真要清，删数据目录里的 `audit.log` 后重启。
 */
@Composable
fun DiagnosticsScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val actions = runtime.auditEntries
    val errors = runtime.kernelErrors
    val tokens = LocalTrellisTokens.current
    var note by remember { mutableStateOf<String?>(null) }

    /** 当前这一页的完整文本；复制与导出共用，保证两边内容一致。 */
    fun pageText(): String = buildDiagnosticsPageText(
        runtimeReport = runtime.diagnosticsReport(),
        actions = actions,
        errors = errors,
        generatedAtMs = System.currentTimeMillis(),
    )

    Column(modifier) {
        ChromeSecondaryHeader(
            title = "诊断",
            // F-25：副标题不再用「内核记下的事，不是插件自己说的」这种开发者口吻，
            // 直接说这一页能做什么（看什么、能带走什么）。
            subtitle = "插件安装/启停记录与内核报错；可复制或导出成一份诊断包。",
            onBack = { runtime.currentTab = TAB_SETTINGS },
            trailing = {
                ChromeChip(
                    label = "复制本页",
                    onClick = {
                        HostPlatform.copyToClipboard(pageText())
                        note = "已复制诊断页全文（含最近操作与内核错误）。"
                    },
                )
                Spacer(Modifier.width(6.dp))
                ChromeChip(
                    label = "导出诊断包",
                    onClick = {
                        // 导出是同步的：系统面板 + 一次 writeText，文件很小，不用切线程。
                        val report = pageText()
                        val target = HostPlatform.chooseExportFile(diagnosticsFileName(System.currentTimeMillis()))
                        note = if (target == null) {
                            "已取消导出。"
                        } else {
                            runCatching { target.writeText(report, Charsets.UTF_8) }
                                .fold(
                                    onSuccess = { "已导出：" + target.absolutePath + "（含 app.log 路径）" },
                                    onFailure = { "导出失败：" + (it.message ?: it.javaClass.simpleName) },
                                )
                        }
                    },
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        note?.let {
            Text(it, style = tokens.type.meta, color = tokens.colors.ink3)
            Spacer(Modifier.height(6.dp))
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Text("最近操作", style = MaterialTheme.typography.titleSmall)
                Text(
                    "装 / 启用 / 停用 / 删除 / 彻底删除，只记内核自己做的事",
                    style = tokens.type.meta,
                )
                Text(
                    diagnosticsActionCountLine(actions.size) +
                        " · 日志：" + File(runtime.home, "audit.log").absolutePath,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                Spacer(Modifier.height(6.dp))
            }

            if (actions.isEmpty()) {
                item {
                    Text("还没有操作记录。下次装插件或删插件，这里会多一行。")
                    Spacer(Modifier.height(18.dp))
                }
            } else {
                // 最近的排最上面：查「刚才谁干的」没人想从最后一行往上翻。
                itemsIndexed(actions.asReversed().take(DIAGNOSTICS_ACTION_LIMIT)) { _, entry ->
                    AuditCard(entry)
                }
                item { Spacer(Modifier.height(18.dp)) }
            }

            item {
                Text("内核错误", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (errors.isEmpty()) "诊断页只收错误；正常动作在上面" else
                        "共 " + errors.size + " 条，最近的排最下面",
                    style = tokens.type.meta,
                )
                Spacer(Modifier.height(6.dp))
            }

            if (errors.isEmpty()) {
                item { Text("干干净净，一条错误都没有。") }
            } else {
                itemsIndexed(errors) { _, e ->
                    ErrorCard(e)
                }
            }
        }
    }
}

/** 内核错误卡：时间 + 错误码 + 插件 + 详情。F-19 之前这里没有时间。 */
@Composable
private fun ErrorCard(e: KernelError) {
    val tokens = LocalTrellisTokens.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                clockText(e.atMs) + " · [" + e.code.code + "] " + e.code.title,
                style = MaterialTheme.typography.labelMedium,
                color = if (e.code.recoverable) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            // 跨模块的公开属性不能智能转换，先取到局部变量
            val owner = e.pluginId
            if (owner != null) {
                Text("插件 " + owner.value, style = tokens.type.meta)
            }
            Text(e.detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 「最近操作」只渲染这么多条是有意的；超过时由 [diagnosticsActionCountLine] 说出来。 */
internal const val DIAGNOSTICS_ACTION_LIMIT: Int = 20

/**
 * 「最近操作」的计数说明。
 *
 * F-19 之前是 `.take(20)` 静默截断：日志有 80 条时页面只画 20 条，谁也不知道少了。
 */
internal fun diagnosticsActionCountLine(total: Int): String = when {
    total <= 0 -> "共 0 条"
    total <= DIAGNOSTICS_ACTION_LIMIT -> "共 " + total + " 条"
    else -> "共 " + total + " 条 · 仅显示最近 " + DIAGNOSTICS_ACTION_LIMIT + " 条"
}

/**
 * 诊断页的完整导出文本：给 AI 的诊断报告（含 app.log 路径、JDK 模块自检）+
 * 这一页自己渲染的审计记录与内核错误。
 *
 * 单独抽成纯函数是为了能测：不接界面、不碰文件，时间与时区由参数决定。
 */
internal fun buildDiagnosticsPageText(
    runtimeReport: String,
    actions: List<AuditEntry>,
    errors: List<KernelError>,
    generatedAtMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String = buildString {
    appendLine("【Trellis 诊断页】")
    appendLine("生成时间：" + diagnosticStamp(generatedAtMs, zone))
    appendLine("导出内容 = 给 AI 的诊断报告 + 最近操作 + 内核错误；app.log 的路径在报告里。")
    appendLine()
    appendLine("===== 运行时诊断报告 =====")
    appendLine(runtimeReport.trimEnd())
    appendLine()
    appendLine("===== 最近操作（" + diagnosticsActionCountLine(actions.size) + "）=====")
    if (actions.isEmpty()) {
        appendLine("（还没有操作记录）")
    } else {
        // 与页面一致：最近的排最上面，最多 20 条，超出由计数行说明。
        actions.asReversed().take(DIAGNOSTICS_ACTION_LIMIT).forEach { entry ->
            appendLine(
                diagnosticActionLine(entry, zone),
            )
        }
        if (actions.size > DIAGNOSTICS_ACTION_LIMIT) {
            appendLine("（另有 " + (actions.size - DIAGNOSTICS_ACTION_LIMIT) + " 条更早的记录没有导出）")
        }
    }
    appendLine()
    appendLine("===== 内核错误（共 " + errors.size + " 条）=====")
    if (errors.isEmpty()) {
        appendLine("（没有错误）")
    } else {
        errors.forEach { e ->
            appendLine(
                clockText(e.atMs, zone) + " [" + e.code.code + "] " + e.code.title +
                    " · 插件 " + (e.pluginId?.value ?: "-") + " · " + e.detail,
            )
        }
    }
}

/** 导出文本里的一行审计记录；和页面卡片同一套字段顺序。 */
internal fun diagnosticActionLine(entry: AuditEntry, zone: ZoneId = ZoneId.systemDefault()): String =
    clockText(entry.atMs, zone) + " · " + actorLabel(entry.actor) + " · " + actionLabel(entry.action) +
        " · " + entry.pluginId?.value.orEmpty() +
        " · " + if (entry.outcome == AuditOutcome.FAILED) "失败" else "成功" +
        " · " + entry.detail

/** 导出文件名：`trellis-diagnostics-20261123-213000.txt`；不带目录，交给系统面板选位置。 */
internal fun diagnosticsFileName(atMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    "trellis-diagnostics-" + Instant.ofEpochMilli(atMs).atZone(zone).format(diagFileStamp) + ".txt"

@Composable
private fun AuditCard(entry: AuditEntry) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                actorLabel(entry.actor) + " · " + actionLabel(entry.action) +
                    " · " + entry.pluginId?.value.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (entry.outcome == AuditOutcome.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Text(
                clockText(entry.atMs) + " · " + entry.detail,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun actorLabel(actor: Actor): String = when (actor) {
    Actor.USER -> "你"
    Actor.AGENT -> "管理员"
    Actor.SYSTEM -> "系统"
}

private fun actionLabel(action: String): String = when (action) {
    "install" -> "装上"
    "enable" -> "启用"
    "disable" -> "停用"
    "remove" -> "删除"
    "purge" -> "彻底删除"
    "purge_expired" -> "到期清理"
    else -> action
}

private val auditClock: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
private val diagFileStamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
private val diagStamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/** 页面与导出共用：`MM-dd HH:mm:ss`（本地时区）。 */
private fun clockText(atMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(atMs).atZone(zone).format(auditClock)

/** 导出头部用的完整时间；测试传 UTC，结果才稳定。 */
private fun diagnosticStamp(atMs: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(atMs).atZone(zone).format(diagStamp)

/** 仅测试用：把「固定 epoch 毫秒 → 名字」的时区钉在 UTC，避免跟着机器时区飘。 */
internal fun diagnosticsFileNameUtc(atMs: Long): String = diagnosticsFileName(atMs, ZoneOffset.UTC)
