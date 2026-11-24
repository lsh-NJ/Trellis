package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.trellis.kernel.api.PluginInfo
import dev.trellis.kernel.capability.Capabilities
import dev.trellis.kernel.core.CapabilityId
import dev.trellis.kernel.extension.Contribution
import dev.trellis.kernel.extension.ServiceBinding
import dev.trellis.kernel.extension.displayName
import dev.trellis.kernel.plugin.PluginState
import kotlinx.coroutines.launch

/**
 * 插件管理。
 *
 * **默认折叠**：不点开时一行只回答两个问题  「这是谁」「它活着吗」。
 * 贡献清单和错误都在详情里，因为那是要看的时候才看的，
 * 平时铺开会把「哪些插件出问题了」这个最重要的信息淹掉。
 *
 * 这一页不在导航里：从设置页的「插件」那块进来（左侧导航会把「设置」点亮）。
 */
@Composable
fun PluginsScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    // 装插件：选择 → 安装 → 结果。`installing` 期间按钮禁用，避免连点装两遍。
    var installing by remember { mutableStateOf(false) }
    // 成功/失败都留在页面上（不能只 console/log）：用户需要知道刚才那一下有没有成。
    var installResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val tokens = LocalTrellisTokens.current

    /**
     * 选文件并安装。
     *
     * 选择器是阻塞的系统面板，所以先在外面选完再进协程；选中的文件是用户自己的，
     * **不要删**（手机端删的是壳复制出来的临时副本，桌面这里不是）。
     */
    fun startInstall() {
        if (installing) return
        val file = HostPlatform.choosePluginArchive() ?: return
        installing = true
        installResult = null
        scope.launch {
            installResult = installResultMessage(file.name, runtime.installPluginArchive(file))
            installing = false
        }
    }

    Column(modifier) {
        // 二级页统一头部：返回箭头贴在标题左边（之前是一行小字「← 返回设置」，像脚注）。
        // F-11：副标题不再展示开发者口吻的绝对路径（路径在「打开目录」里给），
        // 页级主操作改成真正的按钮——之前这一页根本没有安装入口。
        ChromeSecondaryHeader(
            title = "插件",
            subtitle = "插件给应用加能力与卡片；从压缩包安装，在这里启用、授权、卸载。",
            onBack = { runtime.currentTab = TAB_SETTINGS },
            trailing = {
                ChromeButton(
                    label = if (installing) "安装中…" else "安装插件…",
                    onClick = { startInstall() },
                    enabled = !installing,
                )
                ChromeTextLink("打开目录", onClick = { runtime.openPluginsFolder() })
            },
        )
        Spacer(Modifier.height(12.dp))

        installResult?.let { (ok, text) ->
            Text(
                text,
                style = tokens.type.meta,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
            Spacer(Modifier.height(6.dp))
        }

        // 「彻底删除」不可撤销，所以要点两下：第一下只是把按钮换成确认，第二下才真删。
        // 记住的是 id 不是整条记录  记录会被刷新换掉，id 不会。
        // 声明必须放在 LazyColumn 外面：LazyListScope 不是 @Composable 上下文，remember 在那里不合法。
        var purgeArmed by remember { mutableStateOf<String?>(null) }

        val plugins = runtime.pluginInfos
        if (plugins.isEmpty()) {
            // 空态也要给同一个主按钮：页头那个离得远，内容区空着只会让人以为没救。
            // 不能在这里 return：插件全删光的时候，回收站恰恰是最该看见的东西。
            // F-25：空态说「这页能做什么」，不再用插件作者视角解释内部文件名。
            Text("还没有装插件。插件能给应用加卡片、主题和设置项。")
            Spacer(Modifier.height(8.dp))
            ChromeButton(
                label = if (installing) "安装中…" else "安装插件…",
                onClick = { startInstall() },
                enabled = !installing,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "点「安装插件…」选一个 .zip 压缩包即可；压缩包里需要带插件清单（manifest.json）和入口文件。",
                style = tokens.type.meta,
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(plugins, key = { it.manifest.id.value }) { info ->
                val id = info.manifest.id.value
                val (declared, granted) = runtime.capabilitiesOf(info.manifest.id)
                PluginCard(
                    info = info,
                    expanded = id in expanded,
                    lastUsedMs = runtime.lastUsedAt(id),
                    providesTheme = runtime.pluginProvidesTheme(id),
                    themeActive = runtime.themeIsActiveFrom(id),
                    onToggle = { expanded = if (id in expanded) expanded - id else expanded + id },
                    contributions = runtime.contributionsOf(info.manifest.id),
                    services = runtime.servicesOf(info.manifest.id),
                    declared = declared,
                    granted = granted,
                    onGrant = {
                        scope.launch { runtime.grantAndReload(info.manifest.id, declared) }
                    },
                    onEdit = { runtime.askInChat("改造插件 " + id + "：") },
                    onDisable = { scope.launch { runtime.disablePlugin(id) } },
                    onRemove = { scope.launch { runtime.removePlugin(id) } },
                )
            }

            // 停用的插件单独列在下面  它们不加载，但用户应该能看见并启用回来
            val bin = runtime.recycleBin
            // 删掉的插件同时被记进了停用清单（否则重启会自己回来），
            // 但它属于回收站，不该混在「已停用」里  混着看会以为删除没生效。
            val disabled = runtime.disabledPlugins - bin.map { it.id }.toSet()
            if (disabled.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(10.dp))
                    Text("已停用", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "不加载，但文件和数据都还在。启用一次就回来。",
                        style = tokens.type.meta,
                    )
                }
                items(disabled.map { it.value }.sorted(), key = { "disabled-" + it }) { rawId ->
                    DisabledRow(
                        runtime = runtime,
                        rawId = rawId,
                        onEnable = { scope.launch { runtime.enablePlugin(rawId) } },
                        onRemove = { scope.launch { runtime.removePlugin(rawId) } },
                    )
                }
            }

            if (bin.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(10.dp))
                    Text("回收站", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "删掉的插件在这里等 7 天，到期连插件文件带数据一起清掉。" +
                            "点「还原」就全回来；不想等这 7 天就点「彻底删除」，" +
                            "那一下不可撤销，只有日志留着。",
                        style = tokens.type.meta,
                    )
                }
                items(bin, key = { "bin-" + it.id.value }) { entry ->
                    val raw = entry.id.value
                    RecycleRow(
                        entry = entry,
                        armed = purgeArmed == raw,
                        onArm = { purgeArmed = raw },
                        onCancel = { purgeArmed = null },
                        onRestore = { scope.launch { runtime.enablePlugin(raw) } },
                        onPurge = {
                            purgeArmed = null
                            scope.launch { runtime.purgePlugin(raw) }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 安装结果的文案与成败（纯函数，单测在这里钉）。
 *
 * [error] 为 null 表示成功；失败时把内核/解析器给的原因原样带上——
 * 「装失败了但不知道 why」是最难查的一类问题。
 */
internal fun installResultMessage(fileName: String, error: String?): Pair<Boolean, String> =
    if (error == null) {
        true to ("已安装「" + fileName + "」，下方列表已刷新")
    } else {
        false to ("安装失败：" + error)
    }

@Composable
private fun RecycleRow(
    entry: RecycleEntry,
    armed: Boolean,
    onArm: () -> Unit,
    onCancel: () -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(LocalTrellisTokens.current.colors.ink3, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (armed) {
                        "确认之后，插件文件和它的全部数据立刻清掉，只有日志留着。"
                    } else {
                        entry.id.value + "　还有 " + entry.daysLeft(System.currentTimeMillis()) + " 天"
                    },
                    style = tokens.type.meta,
                )
            }
            if (armed) {
                ChromeTextLink("算了", onClick = onCancel)
                ChromeButton("确认彻底删除", onClick = onPurge, destructive = true)
            } else {
                ChromeTextLink("还原", onClick = onRestore)
                ChromeTextLink("彻底删除", onClick = onArm, danger = true)
            }
        }
    }
}

@Composable
private fun DisabledRow(
    runtime: AppRuntime,
    rawId: String,
    onEnable: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val id = dev.trellis.kernel.core.PluginId(rawId)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(LocalTrellisTokens.current.colors.ink3, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(runtime.nameOf(id), style = MaterialTheme.typography.titleSmall)
                Text(rawId, style = tokens.type.meta)
            }
            ChromeTextLink("启用", onClick = onEnable)
            ChromeTextLink("删除", onClick = onRemove, danger = true)
        }
    }
}

@Composable
private fun PluginCard(
    info: PluginInfo,
    expanded: Boolean,
    lastUsedMs: Long?,
    providesTheme: Boolean,
    themeActive: Boolean,
    onToggle: () -> Unit,
    contributions: List<Contribution>,
    services: List<ServiceBinding>,
    declared: Set<CapabilityId>,
    granted: Set<CapabilityId>,
    onGrant: () -> Unit,
    onEdit: () -> Unit,
    onDisable: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {

            // ---- 折叠时只有这一行 ----
            //
            // 悬停时多给一句「上次用」。插件页原本只能回答「这是谁、活着没」，
            // 回答不了「我上次用它是什么时候」——主题这种不产生卡片的插件尤其明显。
            var hovered by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            when (awaitPointerEvent().type) {
                                PointerEventType.Enter -> hovered = true
                                PointerEventType.Exit -> hovered = false
                                else -> Unit
                            }
                        }
                    }
                },
            ) {
                StatusDot(info.state)
                Spacer(Modifier.width(10.dp))
                Text(
                    info.manifest.name.ifBlank { info.manifest.id.value },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (hovered) {
                    val hint = usageHint(System.currentTimeMillis(), lastUsedMs, providesTheme, themeActive)
                    if (hint != null) {
                        Text(hint, style = tokens.type.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                    }
                }
                Text(stateLabel(info.state), style = MaterialTheme.typography.labelMedium, color = stateColor(info.state))
                Spacer(Modifier.width(4.dp))
                ChromeTextLink(if (expanded) "收起" else "详情", onClick = onToggle)
            }

            // ---- 展开后的详情 ----
            if (expanded) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Field("标识", info.manifest.id.value)
                Field("版本", info.manifest.version.toString())
                Field("来源", loaderLabel(info.manifest.loader))
                Field(
                    "类型",
                    if (info.manifest.required) "必需插件（不可卸载）" else "普通插件（可卸载）",
                )
                // 说明和用法：没有这两行，用户只能靠反复开关插件找不同
                if (info.manifest.description.isNotBlank()) {
                    Field("说明", info.manifest.description)
                }
                if (info.manifest.usage.isNotBlank()) {
                    Field("用法", info.manifest.usage)
                }
                if (info.manifest.limitation.isNotBlank()) {
                    Field("局限", info.manifest.limitation)
                }

                // ---- 权限 ----
                //
                // 「授权」放在这里而不是启动时的模态框，有两个原因：
                //  1. 内核启动过程中界面还没起来，弹框会死锁
                //  2. 它本来就该是一个**看得见、改得动**的状态，
                //     而不是弹一次就消失、之后不知道去哪儿找
                if (declared.isNotEmpty()) {
                    Section("权限（" + granted.size + " / " + declared.size + "）")
                    for (capability in declared.sortedBy { it.value }) {
                        val ok = capability in granted
                        Text(
                            (if (ok) " 已授予　" else " 未授予　") + Capabilities.describe(capability),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                    val missing = declared - granted
                    if (missing.isNotEmpty()) {
                        ChromeButton(
                            label = "授予缺少的 " + missing.size + " 项（会重载插件）",
                            onClick = onGrant,
                            filled = false,
                        )
                    }
                }

                val total = contributions.size + services.size
                Section("贡献（" + total + "）")
                if (total == 0) {
                    Text(
                        "什么都没贡献  它加载成功了，但没往任何挂载点上放东西。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                for (s in services) {
                    Text(" 服务　" + s.contract.displayName(), style = MaterialTheme.typography.bodySmall)
                }
                for (c in contributions) {
                    Text(
                        " 卡片　" + c.pointId.value + "    " + c.id,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (info.errors.isNotEmpty()) {
                    Section("错误（" + info.errors.size + "）")
                    for (e in info.errors) {
                        Text(
                            "[" + e.code.code + "] " + e.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                if (!info.manifest.required && info.state != PluginState.DISPOSED) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChromeTextLink("让 AI 改", onClick = onEdit)
                        ChromeTextLink("停用", onClick = onDisable)
                        if (info.manifest.builtin) {
                            // 内置插件的代码编译在应用里，删不掉  只能停用
                            Text(
                                "内置插件无法删除（代码在应用里）",
                                style = tokens.type.meta,
                            )
                        } else {
                            ChromeTextLink("删除", onClick = onRemove, danger = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    val tokens = LocalTrellisTokens.current
    Row(Modifier.padding(vertical = 1.dp)) {
        Text(label, style = tokens.type.meta, modifier = Modifier.width(48.dp))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun StatusDot(state: PluginState) {
    Box(Modifier.size(10.dp).background(stateColor(state), CircleShape))
}

/**
 * 插件状态色走 token（批 5）：原来写死的 #2E7D32/#C62828/#EF6C00 在深色主题下
 * 只有 3.0–3.4:1，换主题也不跟着变。`ok` 角色在 Bento（荧光青柠对白底不够）会退回
 * primary，这正是想要的行为——状态点永远清楚，不靠一种特定颜色认状态。
 */
@Composable
private fun stateColor(state: PluginState): Color {
    val tokens = LocalTrellisTokens.current
    return when (state) {
        PluginState.ACTIVE -> tokens.colors.ok
        PluginState.FAILED -> tokens.colors.danger
        PluginState.SKIPPED, PluginState.UNAVAILABLE -> tokens.colors.warn
        else -> tokens.colors.ink3
    }
}

private fun stateLabel(state: PluginState): String = when (state) {
    PluginState.ACTIVE -> "已加载"
    PluginState.FAILED -> "失败"
    PluginState.SKIPPED -> "已跳过"
    PluginState.UNAVAILABLE -> "本设备不可用"
    PluginState.DISPOSED -> "已卸载"
    else -> state.name
}

/**
 * 悬停时那句提示。
 *
 * 主题类插件先说「在用 / 上次用」，普通插件只说「上次用」；
 * 没有任何可说的就返回 null —— 这一行不长东西，悬停时布局才不跳。
 */
internal fun usageHint(
    nowMs: Long,
    lastUsedMs: Long?,
    providesTheme: Boolean,
    themeActive: Boolean,
): String? = when {
    themeActive && lastUsedMs != null ->
        "正在使用 · " + PluginUsageStore.describe(nowMs, lastUsedMs)
    themeActive -> "正在使用"
    lastUsedMs != null -> "上次用：" + PluginUsageStore.describe(nowMs, lastUsedMs)
    providesTheme -> "还没用过"
    else -> null
}

private fun loaderLabel(loader: String): String = when (loader) {
    "builtin" -> "内置（编译进应用）"
    "dsl" -> "声明式（磁盘上的 JSON）"
    "script" -> "脚本（会跑的代码，关在沙箱里）"
    "catalog" -> "目录"
    else -> loader
}
