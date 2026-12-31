@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.ai.HttpLlmClient
import dev.trellis.ai.LlmConfig
import dev.trellis.ai.LlmConfigLoader
import dev.trellis.ai.LlmImport
import dev.trellis.ai.LlmMessage
import dev.trellis.ai.LlmRole
import dev.trellis.kernel.slot.Slots
import dev.trellis.sync.SyncConfig
import dev.trellis.sync.SyncStore
import dev.trellis.user.UserRole
import dev.trellis.ui.SlotArea
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置：程序怎么陪你排计划，以及插件自己的开关。
 *
 * 宿主自己只认一项（[StudyPrefs.dailyMinutes]），其余都交给插件 ——
 * 「设置页分组」这个挂载点（`slot.settings.section`）就是给它们的。
 *
 * 版式与知识库/网络页同一套：区段标题（token 化的 [ChromeSectionHeader]）＋ 发丝分隔线，
 * 去掉了每块标题下的解释性长文案；只保留「当前值 / 安全提示」这类功能信息。
 * 外观七组各用一个「浅凹陷底 + 发丝边框」的组卡圈起来，组名加粗、用次级墨色；
 * 选项是横向胶囊（窄窗自动换行），一眼能看出「这是哪一组的取值」。
 * 插件管理和诊断也收在这里：两者都不常用，各占一个导航位不值当，
 * 所以导航是 任务 / 计划 / 知识库 / 对话 / 活动 / 设置 六条。
 *
 * 页头用 [ChromePageHeader]（R0 F-01：此前进页第一行就是「模型 API」）；
 * 同步状态只留一处：「多端同步」区是账号与同步的唯一控制台（F-09：未登录 → 先登录，
 * 登录后 → 开启/关闭，状态一律读 runtime 真实状态；账号区只留身份 + 链接）；
 * 同步错误一块 [SyncErrorHint]（R0 F-03）；冲突账本在其下只读列出（F-10，见
 * [SyncConflictPanel]）；开发者「清除数据」收在「高级」下面、统一 danger 语义（F-15）。
 *
 * R4：外观七组从「凹陷底 + 发丝边框」的组卡改回整页统一的「区段 + 发丝线 + 小标题」
 * 语言（F-26）；编辑器框架选择收进「高级 / 开发者」、改叫「兼容模式」并换成用户收益
 * 文案（F-27）；因此 [SETTINGS_ITEM_ORDER] 里不再有 `editor` 一项。
 */
@Composable
fun SettingsScreen(
    runtime: AppRuntime,
    modifier: Modifier = Modifier,
    // 离屏渲染测试用：直接落在某个二级页，省得为了截图去驱动点击。
    initialDetail: String? = null,
) {
    // F-12：页头右上角「插件 / 诊断」两个快捷 chip 要滚到对应区段，
    // 所以列表状态提到这里（LazyColumn 的 state），chip 才拿得到滚动入口。
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tokens = LocalTrellisTokens.current

    // 二级页：配置组的四行都进这里。标题由页头给，内容复用一级页那几段（showHeader = false）。
    var detail by remember { mutableStateOf(initialDetail) }
    val currentDetail = detail
    if (currentDetail != null) {
        Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .padding(start = SettingsContentGutterDp.dp)
                .widthIn(max = SettingsContentMaxWidthDp.dp)
                .fillMaxWidth(),
        ) {
            ChromeSecondaryHeader(
                title = when (currentDetail) {
                    "model" -> "模型 API"
                    "account" -> "账号"
                    "sync" -> "多端同步"
                    else -> "配置"
                },
                onBack = { detail = null },
            )
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                when (currentDetail) {
                    "model" -> ModelSection(runtime, showHeader = false)
                    "account" -> AccountSection(runtime, showHeader = false, onOpenSync = { detail = "sync" })
                    "sync" -> SyncSection(runtime, showHeader = false)
                }
            }
        }
        }
        return
    }

    // 表单页不需要 1120 那么宽。**靠左**而不是居中：
    // 居中时内容被甩到离导航很远的位置，左边空出一大片，读起来像「页面飘在中间」。
    // 现在左缘固定 32dp 沟（和其他页的版心同一条起跑线），多出来的宽度全留给右侧。
    Box(modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .padding(start = SettingsContentGutterDp.dp)
            .widthIn(max = SettingsContentMaxWidthDp.dp)
            .fillMaxWidth(),
        state = listState,
        // A-27：页面纵向节奏统一走 TokenSpace（16dp），不再用 20/24 这种散值。
        verticalArrangement = Arrangement.spacedBy(tokens.space.l),
        // 页头上面留一点呼吸：设置页不是 flush 页，外壳已经给了 16dp 外边距，
        // 这里只补 header 与内容之间的节奏（R0 F-01：此前第一行直接是「模型 API」）。
        contentPadding = PaddingValues(top = tokens.space.xs, bottom = tokens.space.xl),
    ) {
        // 页头：六个一级页此前只有设置页没有标题，进页第一眼不知道自己在哪。
        // 语气与计划页一致——标题 + 一句说明；插件/诊断各给一个快捷 chip（F-12），
        // 这两个页面不在导航里，以前要一路滚到第 10/12 项才看得见。
        item {
            ChromePageHeader(
                title = "设置",
                // C17：页头不再留解释性小字——标题自己就能说明白，说明句只是噪音。
                subtitle = null,
                actions = {
                    ChromeChip(
                        label = "插件",
                        onClick = {
                            scope.launch { listState.animateScrollToItem(settingsSectionIndex("plugins")) }
                        },
                    )
                    ChromeChip(
                        label = "诊断",
                        onClick = {
                            scope.launch { listState.animateScrollToItem(settingsSectionIndex("diagnostics")) }
                        },
                    )
                },
            )
        }

        // F-05：页头下面一行分组跳转索引。设置页已经很长（模型 → 账号 → 同步 →
        // 插件 → 外观 → 编辑器 → 学习 → 通知 → 快捷键 → 管家 → 诊断 → 高级），
        // 页头 chip 只解决插件/诊断两个入口；这里给「账号/同步/插件/外观/学习/高级」
        // 六个常用落点。下标统一由 SETTINGS_ITEM_ORDER 查，不数 item 个数。
        item {
            SettingsJumpIndex(
                onJump = { key ->
                    scope.launch { listState.animateScrollToItem(settingsSectionIndex(key)) }
                },
            )
        }

        // 模型 / 账号 / 同步 / 插件合成一块「配置」卡：一级页只留四行摘要，
        // 行尾写动作、点行进二级页（真正的按钮留到二级页里）。
        item { ConfigSection(runtime, onOpen = { detail = it }) }

        // 插件设置（slot.settings.section）：没有插件贡献时 SlotArea 自己什么都不画。
        // 紧跟「插件」区，让「装了什么」和「它们能配什么」挨着。
        item {
            SlotArea(
                runtime.kernel.extensions,
                Slots.SettingsSection,
                refreshKey = runtime.tick,
                onAction = { owner, action -> runtime.performSlotAction(owner, action) },
                layout = runtime.layoutFor(Slots.SettingsSection.id),
            )
        }

        item { AppearanceSection(runtime) }

        item { DailyBudgetSection(runtime) }

        // F-18：把原来分散在「笔记联动」和「管家」里的两个通知开关合并成一组；
        // 读写仍各自落回 ui.json / steward/settings.json 原有字段。
        item { NotificationSection(runtime) }

        item { MarkdownShortcutSection(runtime) }

        item { StewardSection(runtime) }

        // 诊断原先在导航里占一格，现在从这一块进去：它只在出事时才打开。
        item { DiagnosticsSection(runtime) }

        // F-16：调试能力收进「高级 / 开发者」，不再作为普通设置项常驻在页面底部。
        item { AdvancedSection(runtime) }
        if (runtime.devModeEnabled) item { DevTimeSection(runtime) }
        if (runtime.devModeEnabled) item { DevDataSection(runtime) }
    }
    }
}

/** 设置页正文列宽：表单页比内容页窄一档，约 40 个汉字一行。 */
private const val SettingsContentMaxWidthDp = 820

/** 正文列与导航之间的固定沟宽。 */
private const val SettingsContentGutterDp = 32

/**
 * 「配置」组：模型 API / 账号 / 多端同步 / 插件合成一块卡。
 *
 * 以前这四段各自一块，各有各的大绿按钮（导入 / 登录 / 配置），四个按钮悬在页面右缘、
 * 和内容隔了 1000dp——用户原话是「删掉雷霆大绿按钮」。现在一级页只留四行摘要，
 * 行尾写动作、点行进二级页，真正的按钮留到二级页里。
 */
@Composable
private fun ConfigSection(runtime: AppRuntime, onOpen: (String) -> Unit) {
    val effective = runtime.llmConfig()
    val account = runtime.account
    val plugins = runtime.pluginInfos
    val broken = plugins.count { it.errors.isNotEmpty() }
    val pluginStatus = when {
        plugins.isEmpty() -> "还没装插件"
        broken > 0 -> plugins.size.toString() + " 个 · " + broken + " 个有错误"
        else -> plugins.size.toString() + " 个 · 都在跑"
    }
    val config = runtime.syncConfig
    val isHttp = config.transport == SyncConfig.TRANSPORT_HTTP
    val syncNeedsLogin = isHttp && account == null
    // 行尾只写「配置」：未登录时点进去，二级页里本来就有「登录」按钮，
    // 一级页两行都写「登录」会分不清哪行是账号、哪行是同步。
    val syncAction = "配置"
    SettingsSection(title = "配置") {
        TrellisCardRow(
            title = "模型 API",
            subtitle = if (effective == null) "未配置" else llmConfigSummary(effective),
            icon = KitIcon.Sparkle,
            value = "导入",
            showChevron = true,
            onClick = { onOpen("model") },
        )
        TrellisCardRow(
            title = "账号",
            subtitle = account?.let { accountSectionStatus(it.displayName, it.role == UserRole.ADMIN) } ?: "未登录",
            icon = KitIcon.Person,
            value = if (account == null) "登录" else "管理",
            showChevron = true,
            onClick = { onOpen("account") },
        )
        TrellisCardRow(
            title = "多端同步",
            subtitle = when {
                syncNeedsLogin -> "需要先登录"
                !config.isValid() -> "未开启"
                else -> "已开启"
            },
            icon = KitIcon.Settings,
            value = syncAction,
            showChevron = true,
            onClick = { onOpen("sync") },
        )
        TrellisCardRow(
            title = "插件",
            subtitle = pluginStatus,
            icon = KitIcon.Menu,
            value = "进入",
            showChevron = true,
            onClick = { onOpen("plugins") },
        )
    }
}

/**
 * 设置页每个 LazyColumn 项的 key，顺序 = 真实发射顺序。
 *
 * F-12 把插件/诊断从页面底部提上来之后，页头 chip 需要「点哪滚哪」；
 * 滚动下标不能数 `item {}` 的个数——调试模式打开后会多出时间调试/清除数据两项，
 * 数出来的下标会漂。这里把顺序显式写死，[settingsSectionIndex] 只查这张表；
 * 以后往页面里插新区段时，必须同步改这里（jvmTest 有断言钉住顺序）。
 *
 * R2 F-05：页头下新增「分组跳转索引」项（key = `index`），所以它排在 header 之后。
 * R4 F-27：编辑器框架选择收进「高级 / 开发者」的「兼容模式」，主列表不再占一项，
 * 所以这里删掉 `editor`（跳转索引不指向它，其余 key 的相对顺序不变）。
 */
internal val SETTINGS_ITEM_ORDER: List<String> = listOf(
    "header",
    "index",
    "model-api",
    "account",
    "sync",
    "plugins",
    "plugin-settings",
    "appearance",
    "daily-budget",
    "notifications",
    "shortcuts",
    "steward",
    "diagnostics",
    "advanced",
)

/**
 * F-05：页头下那行分组跳转索引的落点。
 *
 * 只放六个高频落点（评审清单点名的顺序）；key 必须出现在 [SETTINGS_ITEM_ORDER] 里，
 * 顺序也要与真实发射顺序一致——jvmTest 钉住这两点，改页面时漏改这里会红。
 */
internal val SETTINGS_JUMP_TARGETS: List<Pair<String, String>> = listOf(
    "账号" to "account",
    "同步" to "sync",
    "插件" to "plugins",
    "外观" to "appearance",
    "学习" to "daily-budget",
    "高级" to "advanced",
)

/**
 * 区段 key → LazyColumn 下标；未知 key 落回页头（宁可不滚，也不滚错地方）。
 */
internal fun settingsSectionIndex(key: String): Int =
    SETTINGS_ITEM_ORDER.indexOf(key).takeIf { it >= 0 } ?: 0

/**
 * 设置页的临时提示是成功还是失败（[SyncSection]/配置对话框共用）。
 *
 * 现有返回值是手写的一句中文（`applySyncConfig`、`enableSyncWithAccount` 等），没有结构化
 * 结果类型；这里按「失败词」收一个最小集合，至少别把失败原因染成中性灰、也别把
 * 「已关闭同步」「已退出登录」这种正常结果染成错误红。
 */
internal fun settingsNoteIsError(text: String): Boolean =
    listOf("失败", "没写成", "不能为空", "先登录", "打不开", "没通过").any { text.contains(it) }

/**
 * F-05：分组跳转索引。
 *
 * 不做左侧子导航（设置页已经是单列、宽屏也够用），而是在页头下面放一行胶囊：
 * 点哪个用 `animateScrollToItem` 滚到对应区段。落点表在 [SETTINGS_JUMP_TARGETS]，
 * 下标由 [settingsSectionIndex] 从 [SETTINGS_ITEM_ORDER] 查——两处都不数 item 个数。
 */
@Composable
private fun SettingsJumpIndex(onJump: (String) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((label, key) in SETTINGS_JUMP_TARGETS) {
            ChromeChip(label = label, onClick = { onJump(key) })
        }
    }
}

// ---------------------------------------------------------------------------
// F-08 模型 API：可注入的最小连通性校验 + 编辑/清除/掩码
// ---------------------------------------------------------------------------

/**
 * 模型 API 的最小校验器：返回 null = 通过，否则是给人看的失败原因。
 *
 * 生产用 [realLlmProbe]，测试注入假实现——**测试里绝不发真网络**。
 */
internal typealias LlmProbe = suspend (LlmConfig) -> String?

/**
 * 正式校验：发一次最小请求（一句「只回复 ok」、关掉 JSON mode），用短超时。
 *
 * 失败一律翻成中文原因、绝不抛出：无网络、DNS 失败、超时、401 都只是「这次校验没过」，
 * 界面据此标红并给重试，而不是把异常正文丢给用户。
 */
internal val realLlmProbe: LlmProbe = { config ->
    try {
        withContext(Dispatchers.IO) {
            // maxTokens 压到 16：只需要知道「地址/key 能通」，不用等模型写正文。
            HttpLlmClient(config, timeoutSeconds = 12, maxTokens = 16)
                .completeText(listOf(LlmMessage(LlmRole.User, "只回复 ok")))
        }
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        llmProbeFailureMessage(t)
    }
}

/** 把一次探测失败翻成人话：超时 / DNS / 连不上 / 鉴权 / 404 各自说清。 */
internal fun llmProbeFailureMessage(error: Throwable): String {
    val detail = (error.message ?: "").lowercase()
    return when {
        error is java.net.SocketTimeoutException ||
            detail.contains("timed out") || detail.contains("timeout") ->
            "连接超时：网络太慢，或地址填成了不可达的域名。"
        error is java.net.UnknownHostException ||
            detail.contains("unknown host") || detail.contains("nodename nor servname") ->
            "找不到这个地址：检查 endpoint 的域名拼写，或先确认网络可用。"
        error is java.net.ConnectException ||
            detail.contains("connection refused") || detail.contains("network is unreachable") ||
            detail.contains("no route to host") ->
            "连不上服务器：检查网络/代理；本地模型要确认服务已经启动。"
        detail.contains("401") || detail.contains("403") ||
            detail.contains("unauthorized") || detail.contains("invalid api key") ->
            "key 被拒绝了（401/403）：检查是不是复制少了，或复制成了别的服务的 key。"
        detail.contains("404") ->
            "地址 404：endpoint 少了 /v1 或 /chat/completions，点「编辑」改一下。"
        else ->
            "请求失败（" + error.javaClass.simpleName + "）：" +
                (error.message?.take(160) ?: "没有更多信息") + "。"
    }
}

/** 一次「校验 + 写入」的结果；[verified]=false 表示存下来了但连通性校验没过（标红 + 可重试）。 */
internal data class LlmSaveResult(val ok: Boolean, val message: String, val verified: Boolean = true)

/**
 * F-08：先校验、通过了才落盘；写的是原来的 `llm.json` 格式（[LlmConfigLoader.save]）。
 *
 * 校验器可注入：生产用 [realLlmProbe]，测试传假函数，不发真网络。
 * 校验失败**不写文件**——这正是评审里「错 key 也报导入成功」的根因修复。
 */
internal suspend fun saveLlmConfigChecked(
    home: File,
    config: LlmConfig,
    probe: LlmProbe = realLlmProbe,
): LlmSaveResult {
    val failure = try {
        probe(config)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        // 校验器自己崩了也不能把文件写下去。
        llmProbeFailureMessage(t)
    }
    if (failure != null) {
        return LlmSaveResult(false, "校验没通过，配置没有写入：" + failure)
    }
    return try {
        LlmConfigLoader.save(home, config)
        LlmSaveResult(true, "已保存并通过连通性校验：" + llmConfigSummary(config))
    } catch (t: Throwable) {
        LlmSaveResult(false, "写 llm.json 失败：" + (t.message ?: t.javaClass.simpleName))
    }
}

/** 状态/提示共用的一行摘要：model @ host · key 尾号（本地服务没有 key，直接说清）。 */
internal fun llmConfigSummary(config: LlmConfig): String {
    val host = config.endpoint.substringAfter("://").substringBefore('/')
    // F-23：本地模型（Ollama 等）不需要 key，显示「key （空）」会让人以为配置缺了一块。
    val keyPart = if (config.apiKey.isBlank()) {
        "本地服务，无需 key"
    } else {
        "key " + maskApiKey(config.apiKey)
    }
    return config.model + " @ " + host + " · " + keyPart
}

/** 只露尾号：key 是密码，界面不该出现全文；短 key 连尾号也不给全。 */
internal fun maskApiKey(key: String): String {
    val clean = key.trim()
    if (clean.isEmpty()) return "（空）"
    if (clean.length <= 8) return "…" + clean.takeLast(2)
    return "…" + clean.takeLast(4)
}

/** 模型 API 的一次提示：error 决定红/灰。 */
private data class LlmNote(val text: String, val error: Boolean = false)

/**
 * 模型 API：导入 / 编辑 endpoint·model / 清除 / 显示 key 尾号。
 *
 * F-08 之前这里只有一个「导入」：导入即写盘（错 key 也报成功）、看不到当前 key、
 * 地址和模型写错只能重粘一遍、也没法清除。现在：
 * - 导入/编辑都先走一次最小校验（[saveLlmConfigChecked]），**校验没过不落盘**；
 * - 校验失败可以「仍要保存」（离线场景），保存后标红并给「重试」；
 * - 编辑只改 endpoint/model，key 沿用 `llm.json` 里已有的；
 * - 清除 = 删掉 `llm.json`，二次确认；
 * - 状态行只显示 key 尾号（[maskApiKey]）。
 */
@Composable
private fun ModelSection(runtime: AppRuntime, showHeader: Boolean = true) {
    val effective = runtime.llmConfig()
    val fileConfig = LlmConfigLoader.fromFile(runtime.home)
    val source = runtime.llmSource()
    val status = if (effective == null) {
        "未配置"
    } else {
        llmConfigSummary(effective) + if (source == "环境变量") " · 环境变量" else ""
    }
    var note by remember { mutableStateOf<LlmNote?>(null) }
    var importing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    /** 校验并保存；success 时关对话框，失败把原因原样交回对话框。 */
    suspend fun commit(config: LlmConfig, force: Boolean): LlmSaveResult {
        val result = saveLlmConfig(runtime.home, config, force)
        note = LlmNote(result.message, error = !result.ok || !result.verified)
        if (result.ok) {
            importing = false
            editing = false
        }
        return result
    }

    SettingsSection(
        title = "模型 API",
        showHeader = showHeader,
        status = status,
        action = {
            // F-06：主操作是真按钮（有边框/焦点环/悬停态），不是透明文字片。
            ChromeButton(
                label = if (effective == null) "导入" else "重新导入",
                onClick = { importing = true },
            )
        },
    ) {
        if (fileConfig == null && effective == null) {
            // 没配置时以前这一节是空的——卡片化之后就成了一个空盒子，现在给一句下一步。
            SettingsStatusLine("未配置")
        }
        if (fileConfig != null) {
            // 文件里的那份和生效的那份可能是两个来源（环境变量优先），分开说清楚。
            SettingsStatusLine(
                "llm.json：" + llmConfigSummary(fileConfig) +
                    if (source == "环境变量") "（当前生效的是环境变量，改文件不会覆盖它）" else "",
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (fileConfig != null) {
                ChromeTextLink("编辑地址/模型", onClick = { editing = true })
                ChromeTextLink("清除配置", onClick = { confirmClear = true }, danger = true)
            }
            // 有配置时给一次「再测一下」：网络/服务恢复后不用重新导入。
            if (effective != null) {
                ChromeTextLink(
                    if (probing) "校验中…" else "测试连接",
                    enabled = !probing,
                    onClick = {
                        scope.launch {
                            probing = true
                            val failure = try {
                                realLlmProbe(effective)
                            } catch (t: Throwable) {
                                llmProbeFailureMessage(t)
                            }
                            probing = false
                            note = if (failure == null) {
                                LlmNote("连接正常：" + llmConfigSummary(effective))
                            } else {
                                LlmNote("校验没通过：" + failure + " 检查后点「测试连接」重试。", error = true)
                            }
                        }
                    },
                )
            }
        }
        note?.let { SettingsStatusLine(it.text, error = it.error) }
        if (note?.error == true && fileConfig != null) {
            SettingsStatusLine("配置已保存在 llm.json 里，但连接校验没过；改好网络/key 后点「测试连接」重试即可。")
        }
    }

    if (importing) {
        ModelImportDialog(runtime, onDismiss = { importing = false }) {
            note = LlmNote(it.message, error = !it.ok || !it.verified)
        }
    }

    if (editing && fileConfig != null) {
        LlmConfigDialog(
            title = "编辑地址与模型",
            importMode = false,
            initialEndpoint = fileConfig.endpoint,
            initialModel = fileConfig.model,
            currentKey = fileConfig.apiKey,
            onDismiss = { editing = false },
            onSubmit = { config, force -> commit(config, force) },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除模型配置？") },
            text = {
                Text(
                    "会删除 llm.json，之后对话和 AI 功能都会停用，直到你重新导入。" +
                        if (source == "环境变量") " 环境变量里的 key 不会被改动，清除后它仍会生效。" else "",
                )
            },
            confirmButton = {
                ChromeButton(
                    label = "清除",
                    destructive = true,
                    onClick = {
                        confirmClear = false
                        val deleted = runCatching {
                            File(runtime.home, "llm.json").delete()
                        }.getOrDefault(false)
                        note = if (deleted) {
                            LlmNote("已清除 llm.json。重新导入后才会再调模型。")
                        } else {
                            LlmNote("没有清掉：文件可能不存在或没有写权限。", error = true)
                        }
                    },
                )
            },
            dismissButton = { ChromeTextLink("取消", onClick = { confirmClear = false }) },
        )
    }
}

@Composable
internal fun ModelImportDialog(
    runtime: AppRuntime,
    onDismiss: () -> Unit,
    onResult: (LlmSaveResult) -> Unit,
) {
    val current = LlmConfigLoader.fromFile(runtime.home)
    LlmConfigDialog(
        title = "导入模型 API",
        importMode = true,
        initialEndpoint = current?.endpoint ?: LlmConfigLoader.DEFAULT_ENDPOINT,
        initialModel = current?.model ?: LlmConfigLoader.DEFAULT_MODEL,
        currentKey = null,
        onDismiss = onDismiss,
        onSubmit = { config, force -> saveLlmConfig(runtime.home, config, force).also(onResult) },
    )
}

private suspend fun saveLlmConfig(home: File, config: LlmConfig, force: Boolean): LlmSaveResult {
    if (!force) return saveLlmConfigChecked(home, config)
    return try {
        LlmConfigLoader.save(home, config)
        LlmSaveResult(true, "已保存（未通过校验）：" + llmConfigSummary(config), verified = false)
    } catch (t: Exception) {
        LlmSaveResult(false, "写 llm.json 失败：" + (t.message ?: t.javaClass.simpleName))
    }
}

/**
 * 导入/编辑对话框：两种模式共用。
 *
 * 导入模式支持预设、自定义 Base URL 和模型，以及粘贴 key / JSON / 一行三段。
 * 编辑模式只给 endpoint 与 model 两栏，key 沿用文件里那份（不显示全文）。
 * 提交时先校验，失败停在对话框里给原因 + 「仍要保存」。
 */
@Composable
private fun LlmConfigDialog(
    title: String,
    importMode: Boolean,
    initialEndpoint: String,
    initialModel: String,
    currentKey: String?,
    onDismiss: () -> Unit,
    onSubmit: suspend (LlmConfig, Boolean) -> LlmSaveResult,
) {
    var raw by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf(initialEndpoint) }
    var model by remember { mutableStateOf(initialModel) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastConfig by remember { mutableStateOf<LlmConfig?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    fun submit(force: Boolean) {
        val config = if (importMode) {
            val parsed = LlmImport.parse(raw, endpoint, model)
            val parsedConfig = parsed.config
            if (parsedConfig == null) {
                error = parsed.error ?: "这段没法识别成一份配置。"
                return
            }
            parsedConfig
        } else {
            val key = currentKey.orEmpty()
            // F-23：本地服务的配置本来就没有 key，编辑地址/模型时不能因此被拦下。
            if (key.isBlank() && !LlmImport.isLocalEndpoint(endpoint)) {
                error = "llm.json 里没有可沿用的 key，请改用「重新导入」。"
                return
            }
            val parsed = LlmImport.parse(key, endpoint, model)
            val parsedConfig = parsed.config
            if (parsedConfig == null) {
                error = parsed.error ?: "地址或模型不合法。"
                return
            }
            parsedConfig
        }
        lastConfig = config
        busy = true
        error = null
        scope.launch {
            val result = onSubmit(config, force)
            busy = false
            if (result.ok) onDismiss() else error = result.message
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (importMode) {
                    Text(
                        "粘贴 API Key 或完整配置。完整配置中的地址和模型优先。设备本机的模型服务可留空 Key。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LlmImport.PRESETS.forEach { option ->
                            ChromeChip(
                                label = option.name,
                                selected = endpoint == option.endpoint && model == option.model,
                                onClick = {
                                    endpoint = option.endpoint
                                    model = option.model
                                    error = null
                                },
                            )
                        }
                    }
                    ChromeTextField(
                        value = raw,
                        onValueChange = { raw = it; error = null },
                        modifier = Modifier.fillMaxWidth().height(96.dp),
                        placeholder = "sk-…   或者   {\"endpoint\":\"…\",\"apiKey\":\"…\",\"model\":\"…\"}",
                        singleLine = false,
                    )
                    ChromeTextLink(
                        "从剪贴板粘贴",
                        onClick = {
                            val text = clipboard.getText()?.text
                            if (text.isNullOrBlank()) {
                                error = "剪贴板是空的。先把 key 复制下来。"
                            } else {
                                raw = text
                                error = null
                            }
                        },
                    )
                } else {
                    Text(
                        "只改地址与模型；key 沿用 llm.json 里已有的（" +
                            if (currentKey.isNullOrBlank()) {
                                "本地服务没有 key"
                            } else {
                                maskApiKey(currentKey.orEmpty())
                            } + "）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Base URL", style = MaterialTheme.typography.labelMedium)
                ChromeTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it; error = null },
                    placeholder = "https://api.example.com/v1",
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("模型", style = MaterialTheme.typography.labelMedium)
                ChromeTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    placeholder = "deepseek-chat",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) {
                    Text(
                        "正在校验连接…（无网络时会超时，不会写坏现有配置）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (lastConfig != null) {
                        ChromeTextLink(
                            "校验失败，仍要保存",
                            onClick = { if (!busy) submit(force = true) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            ChromeButton(
                label = if (busy) "校验中…" else "校验并保存",
                enabled = !busy && (
                    if (importMode) {
                        // F-23：选了本地预设时，不粘任何东西也可以（地址来自预设、key 可空）。
                        raw.isNotBlank() || LlmImport.isLocalEndpoint(endpoint)
                    } else {
                        endpoint.isNotBlank() && model.isNotBlank()
                    }
                    ),
                onClick = { submit(force = false) },
            )
        },
        dismissButton = {
            ChromeButton(label = "取消", onClick = onDismiss, filled = false, enabled = !busy)
        },
    )
}

/**
 * 多端同步：**账号与同步的唯一控制台**（F-09）。
 *
 * 状态一律读 runtime 的真实状态（`account` / `syncConfig` / `syncReport` / `syncError` /
 * `syncRunning`），流程固定成两步：**未登录 → 先登录；登录后 → 开启/关闭同步**。
 * 账号区不再重复播报同步状态，也不再出现「去改同步地址」这种用户做不到的指引
 * （HTTP 服务器地址与口令是内置的，界面上没有可改的输入框）。
 *
 * 默认同步笔记和计划文档，打卡可选。HTTP 模式下带登录 token；
 * 文件夹模式下两台设备填同一个目录即可。
 */
@Composable
private fun SyncSection(runtime: AppRuntime, showHeader: Boolean = true) {
    val config = runtime.syncConfig
    val report = runtime.syncReport
    val account = runtime.account
    val isHttp = config.transport == SyncConfig.TRANSPORT_HTTP
    // F-09：HTTP 模式下没登录就一定是「未登录」，不能因为配置文件里写着 enabled 就说「已开启」。
    val needsLogin = isHttp && account == null

    var open by remember { mutableStateOf(false) }
    var openLogin by remember { mutableStateOf(false) }
    var includeCheckIns by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_CHECK_INS in config.domains) }
    var includePlans by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_PLANS in config.domains) }
    var includeActivity by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_ACTIVITY in config.domains) }
    var includeConcepts by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_CONCEPTS in config.domains) }
    var includePrefs by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_PREFS in config.domains) }
    var includePractice by remember(config, open) { mutableStateOf(SyncConfig.DOMAIN_PRACTICE in config.domains) }
    var transport by remember(config.transport) { mutableStateOf(config.transport) }
    var path by remember(config.remotePath) { mutableStateOf(config.remotePath) }
    var baseUrl by remember(config.baseUrl, runtime.account?.serverUrl) {
        mutableStateOf(config.baseUrl.ifBlank { runtime.account?.serverUrl.orEmpty() })
    }
    var token by remember(config.token, runtime.account?.gatewayToken) {
        mutableStateOf(config.token.ifBlank { runtime.account?.gatewayToken.orEmpty() })
    }
    var note by remember { mutableStateOf<String?>(null) }
    var probe by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 错误只留一份：优先用 report.errors 里的干净原文（不含「拉取/推送」计数壳），
    // 启动失败这类还没有 report 的情况才退回 runtime.syncError。
    val errorText = when {
        report != null && report.errors.isNotEmpty() -> report.errors.joinToString("；")
        else -> runtime.syncError
    }

    // 「上次同步 HH:mm」：AppRuntime 不持有完成时刻，但 SyncStore 的 state.json 每轮都写。
    // 同步运行中不读，免得把上一轮的时间盖在「同步中…」上。页面离开再回来时重新读一次。
    var lastSyncAtMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(config.isValid(), report, runtime.syncRunning) {
        if (config.isValid() && !runtime.syncRunning) {
            // 读不到就是「还没有同步过」：以前用 now 兜底，等于编一个假时间。
            lastSyncAtMs = runCatching { SyncStore(runtime.home).loadState().lastSyncAt }.getOrNull()
                ?.takeIf { it > 0L }
        }
    }

    // F-10：冲突账本只读列表。同步跑完 / 配置变化 / 页面数据刷新时重读；
    // 坏行与读不到都在 readSyncConflicts 内部吞掉，设置页不会因此打不开。
    var conflicts by remember { mutableStateOf<List<SyncConflictRow>>(emptyList()) }
    var conflictDirNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(report, runtime.syncRunning, config.isValid(), runtime.tick) {
        // 同步进行中不读：账本可能正在写，且把上一轮冲突当「当前冲突」展示会误导（R3 审查 P2）。
        if (!runtime.syncRunning) conflicts = readSyncConflicts(runtime.home)
    }

    val status = when {
        runtime.syncRunning -> "同步中…"
        errorText != null -> "出错"
        needsLogin -> "未登录"
        !config.isValid() -> "未开启"
        isHttp -> "已登录 · 已开启"
        else -> "已开启 · 文件夹"
    }

    // 页级主操作：未登录 → 登录；登录后没开 → 开启；都就绪 → 配置。
    val primaryLabel = when {
        needsLogin -> "登录"
        !config.isValid() -> "开启"
        else -> "配置"
    }
    val enableSync: () -> Unit = {
        scope.launch {
            val result = runtime.enableSyncWithAccount()
            // 成功不重复播报：状态行与「上次同步」会显示真实结果；失败原因要留在页面上。
            note = result.takeUnless { it.startsWith("已开启同步：") }
        }
    }

    SettingsSection(
        title = "多端同步",
        showHeader = showHeader,
        status = status,
        action = {
            // F-06：页级主操作是按钮；开启同步/改配置都从这里进。
            ChromeButton(
                label = primaryLabel,
                onClick = {
                    when {
                        needsLogin -> openLogin = true
                        !config.isValid() && isHttp -> enableSync()
                        else -> open = true
                    }
                },
            )
        },
    ) {
        // F-09：错误块对任何状态都先展示（登录过期也属于同步错误），全页只有这一处错误。
        if (errorText != null) {
            syncErrorHint(errorText)?.let { hint ->
                Spacer(Modifier.height(6.dp))
                SyncErrorBlock(hint, running = runtime.syncRunning) {
                    if (needsLogin) openLogin = true else scope.launch { runtime.syncNow(manual = true) }
                }
            }
        }

        // F-22：开启同步前先交代「传什么、传到哪、是否加密、关掉后远端数据怎么办」。
        // 只写事实，不写营销句；HTTP / 文件夹两种传输的数据去向不同，分开说。
        SettingsStatusLine(syncPrivacyNote(isHttp, config.baseUrl, config.remotePath))
        SettingsStatusLine("同步范围：" + syncScopeSummary(config.domains))
        SettingsStatusLine(if (SyncConfig.DOMAIN_CHECK_INS in config.domains)
            "已选择打卡同步，含卡片说明、历史和关联 ID，远端明文保存。" else "打卡仅保存在本机，可在同步配置中开启。")

        if (needsLogin) {
            // C17：状态由下面的按钮承担，不再写「第一步/第二步」这种解说。
        } else if (!config.isValid()) {
            // 第 2 步：登录后开启同步。
            if (!isHttp) SettingsStatusLine("未开启")
        } else {
            // 已开启：只说明「同步到哪 / 以谁的身份」，状态本身在标题右侧。
            if (isHttp) {
                SettingsStatusLine("账号：" + (account?.displayName ?: "") + "（" + (account?.username ?: "") + "）")
                SettingsStatusLine("服务器：" + config.baseUrl)
            } else {
                SettingsStatusLine("远端目录：" + config.remotePath)
            }
            if (errorText == null) {
                report?.let {
                    Spacer(Modifier.height(2.dp))
                    SettingsStatusLine(syncSuccessLine(it, lastSyncAtMs, runtime.clock.zone))
                }
            }
            if (!isHttp || account != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 主操作：立即同步是这一区最常点的动作，给实心按钮和焦点环。
                    ChromeButton(
                        label = if (runtime.syncRunning) "同步中…" else "立即同步",
                        onClick = { if (!runtime.syncRunning) scope.launch { runtime.syncNow(manual = true) } },
                        enabled = !runtime.syncRunning,
                    )
                    if (isHttp && account != null) {
                        // 次操作：诊断用途，文字链即可。
                        ChromeTextLink(
                            "测试连接",
                            onClick = { scope.launch { probe = runtime.probeSyncConnection() } },
                        )
                    }
                    if (config.isValid()) {
                        ChromeTextLink(
                            "重置并重传",
                            onClick = {
                                scope.launch {
                                    note = runtime.resetSyncBaselinesAndResync()
                                }
                            },
                        )
                    }
                    // 账号与同步配置对不上时，真能修的一步是「用账号重新绑定」，不是改地址。
                    if (isHttp && isSyncAccountMismatch(errorText)) {
                        ChromeTextLink(
                            "用此账号重新开启同步",
                            onClick = enableSync,
                        )
                    }
                }
            }
        }

        // F-10：冲突列表与开关状态无关——账本是历史事实，关掉同步也应该能看。
        if (conflicts.isNotEmpty()) {
            SyncConflictPanel(
                rows = conflicts,
                total = conflicts.size,
                zone = runtime.clock.zone,
                onOpenConflictsFolder = {
                    val dir = File(SyncStore(runtime.home).dir, "conflicts")
                    conflictDirNote = if (HostPlatform.openFolder(dir)) {
                        null
                    } else {
                        "打不开冲突文件夹；路径：" + dir.absolutePath
                    }
                },
            )
        } else if ((report?.conflicts ?: 0) > 0) {
            // 报告说冲突过、账本却读不到：如实说清楚，别让用户以为没有冲突。
            SettingsStatusLine("本次同步有 ${report?.conflicts ?: 0} 个冲突，但冲突账本读不到细节（sync/conflicts.jsonl）。")
        }
        conflictDirNote?.let { SettingsStatusLine(it, error = true) }

        note?.let { SettingsStatusLine(it, error = settingsNoteIsError(it)) }
        probe?.let { raw ->
            // 测试连接的失败也是同一套网络错误，别把异常正文单独再倒一遍。
            val hint = if (raw.startsWith("连接失败")) {
                syncErrorHint(raw.removePrefix("连接失败："))
            } else {
                null
            }
            if (hint != null) {
                SettingsStatusLine("测试连接失败：" + hint.headline + hint.nextStep, error = true)
            } else {
                SettingsStatusLine(raw)
            }
        }
    }

    if (openLogin) {
        AccountLoginDialog(runtime) { openLogin = false }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("多端同步") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditorChip(
                            label = "文件夹",
                            active = transport == SyncConfig.TRANSPORT_FOLDER,
                            onClick = { transport = SyncConfig.TRANSPORT_FOLDER },
                        )
                        EditorChip(
                            label = "HTTP 服务",
                            active = transport == SyncConfig.TRANSPORT_HTTP,
                            onClick = { transport = SyncConfig.TRANSPORT_HTTP },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includeCheckIns, { includeCheckIns = it })
                        Text("同步打卡（含卡片说明、历史和关联 ID）")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includePlans, { includePlans = it })
                        Text("同步计划与待办（计划、主题、行动、里程碑、工作记录、计划颜色）")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includeActivity, { includeActivity = it })
                        Text("同步活动与专注（已结束的专注记录、分类规则）")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includeConcepts, { includeConcepts = it })
                        Text("同步概念与知识网络（定义、别名、手动整理）")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includePrefs, { includePrefs = it })
                        Text("同步共享偏好（学习节奏、管家设置与记忆）")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(includePractice, { includePractice = it })
                        Text("同步练习作答记录")
                    }
                    Text(
                        "知识库笔记与计划文档始终同步。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (transport == SyncConfig.TRANSPORT_HTTP) {
                        Text(
                            "同步服务器固定在 " + SyncConfig.DEFAULT_BASE_URL + "，地址与口令已内置，无需填写。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "同步数据以明文存储，关闭同步不会清除远端记录。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        // F-21：不再要求用户手打绝对路径——桌面给目录选择器（AWT/Swing），
                        // 手机没有等价 API（chooseDirectory 返回 null），回退成手输。
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChromeTextField(
                                value = path,
                                onValueChange = { path = it },
                                placeholder = syncFolderPlaceholder(),
                                modifier = Modifier.weight(1f),
                            )
                            ChromeButton(
                                label = "选择文件夹…",
                                filled = false,
                                onClick = {
                                    // 系统面板是阻塞的：选完再回 UI 线程写状态即可。
                                    HostPlatform.chooseDirectory("选择同步文件夹")?.let {
                                        path = it.absolutePath
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "两台设备填同一个目录即可。清空地址并保存等于关闭同步。" +
                                if (!HostPlatform.isDesktop) " 手机上暂不支持选文件夹，请手输路径。" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val enabled = if (transport == SyncConfig.TRANSPORT_HTTP) baseUrl.isNotBlank() else path.isNotBlank()
                    note = runtime.applySyncConfig(
                        enabled = enabled,
                        transport = transport,
                        remotePath = path,
                        baseUrl = baseUrl,
                        token = token,
                        includeCheckIns = includeCheckIns,
                        includePlans = includePlans,
                        includeActivity = includeActivity,
                        includeConcepts = includeConcepts,
                        includePrefs = includePrefs,
                        includePractice = includePractice,
                    )
                    open = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) { Text("取消") }
            },
        )
    }
}

/**
 * F-22：同步区那句「数据去哪」的事实说明。
 *
 * 评审只要求说清三件事：传到哪、是否加密、账号之间怎么隔离（含「关掉同步后远端数据还在」）。
 * 所以这里不写「安全可靠」这类形容词，只列可核对的事实：
 * - HTTP：上传到内置服务器，按账号一个用户目录，走 HTTPS（传输加密，服务端存的是明文 Markdown）；
 * - 文件夹：明文 Markdown 写进用户选的目录，是否加密取决于那块磁盘/网盘。
 */
internal fun syncPrivacyNote(isHttp: Boolean, baseUrl: String, remotePath: String): String =
    if (isHttp) {
        "会传到哪：上传知识库笔记与计划文档，以及勾选的计划与待办、已结束的专注记录、活动分类规则、" +
            "任务归因、概念定义与知识网络、共享偏好与管家记忆、练习作答记录（明文）到 " + baseUrl +
            " 上你这个账号自己的目录，传输走 HTTPS；服务端做的是账号隔离，不是端到端加密。" +
            "原始屏幕活动、会话、模型 key 不上传。关闭同步不会删除服务器上已有的数据。"
    } else {
        "会传到哪：把知识库笔记、计划文档，以及勾选的计划与待办、已结束的专注记录、活动分类规则、" +
            "任务归因、概念定义与知识网络、共享偏好与管家记忆、练习作答记录以明文写进「" + remotePath.ifBlank { "所选目录" } +
            "」；是否加密取决于这个目录所在的磁盘或网盘。原始屏幕活动、会话、模型 key 不会写进去。" +
            "关闭同步不会删除目录里已有的文件。"
    }

/** 设置页一行同步范围摘要：笔记与计划文档固定开启，其余按勾选列出。 */
internal fun syncScopeSummary(domains: Set<String>): String = buildList {
    add("笔记与计划文档")
    if (SyncConfig.DOMAIN_PLANS in domains) add("计划与待办")
    if (SyncConfig.DOMAIN_ACTIVITY in domains) add("活动与专注")
    if (SyncConfig.DOMAIN_CONCEPTS in domains) add("概念与知识网络")
    if (SyncConfig.DOMAIN_PREFS in domains) add("共享偏好")
    if (SyncConfig.DOMAIN_PRACTICE in domains) add("练习作答")
    if (SyncConfig.DOMAIN_CHECK_INS in domains) add("打卡")
}.joinToString("、")

/**
 * F-21：文件夹同步的占位提示按平台给。
 *
 * 评审原话是「占位符是 macOS 路径」——Windows 用户看到 `/Users/you/...` 会以为要装 macOS。
 * [osName] 可传，测试能钉住三条分支；手机没有选择器，直接说手输。
 */
internal fun syncFolderPlaceholder(
    osName: String = System.getProperty("os.name").orEmpty(),
    desktop: Boolean = HostPlatform.isDesktop,
): String = when {
    !desktop -> "输入同步文件夹的绝对路径（手机暂不支持选择文件夹）"
    osName.startsWith("Mac") || osName.startsWith("Darwin") -> "例如 /Users/you/TrellisSync"
    osName.startsWith("Windows") -> "例如 C:\\Users\\you\\TrellisSync"
    else -> "例如 /home/you/TrellisSync"
}

/**
 * 同步错误块：整页**唯一**的错误展示。
 *
 * 人话说明发生了什么、下一步点哪里；只有未知错误才把原文也摆出来（已知错误不糊服务端正文）。
 * 「重试」直接走现有的 [AppRuntime.syncNow]；正在同步时按钮显示同步中且不重复触发。
 */
@Composable
private fun SyncErrorBlock(hint: SyncErrorHint, running: Boolean, onRetry: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f))
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            hint.headline,
            style = tokens.type.control,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            hint.nextStep,
            style = tokens.type.meta,
            color = tokens.colors.ink2,
        )
        hint.rawDetail?.let {
            Text(
                "原文：$it",
                style = tokens.type.caption,
                color = tokens.colors.ink3,
            )
        }
        // 错误块里的唯一动作：重试是主操作，给按钮而不是透明 chip。
        ChromeButton(
            label = if (running) "同步中…" else "重试",
            onClick = { if (!running) onRetry() },
            enabled = !running,
            filled = false,
        )
    }
}

/**
 * F-29：账号页头状态。
 *
 * 只放「一眼认人」的信息：短显示名 + 角色。显示名过长就截断加省略号——页头状态栏
 * 只有一行、最长 420dp，长名字以前会被直接吃掉尾巴且没有任何提示；完整显示名在
 * 账号区正文里另外给一行，所以这里截断不丢信息。
 */
internal fun accountSectionStatus(displayName: String, admin: Boolean, maxChars: Int = 14): String {
    val name = displayName.trim().ifBlank { "（无显示名）" }
    val short = if (name.length <= maxChars) name else name.take(maxChars) + "…"
    return short + " · " + if (admin) "管理员" else "用户"
}

/**
 * F-20：登录/注册是否成功（决定关不关对话框）。
 *
 * 以前用 `startsWith("已")` 猜成功：失败信息只要以「已…」开头（例如「已验证失败」）
 * 也会被当成成功关窗；这里只认 AppRuntime 真正会返回的两句成功文案。
 */
internal fun accountDialogSucceeded(note: String?): Boolean {
    val text = note?.trim().orEmpty()
    return text.startsWith("已登录") || text.startsWith("已注册并登录")
}

/**
 * 账号：登录/注册/退出，以及「我是谁」。
 *
 * F-09：以前这一区自带一套「同步：已绑定 / 未开启 / 地址不一致」判断，和下面
 * 「多端同步」区各算各的，两边还会互相指路（账号说去改同步地址，同步说去账号登录）。
 * 现在这里只留身份 + 一个「管理多端同步」入口；同步状态、错误和冲突都归 SyncSection 一处。
 */
@Composable
private fun AccountSection(runtime: AppRuntime, onOpenSync: () -> Unit, showHeader: Boolean = true) {
    val account = runtime.account
    var open by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    // F-07：退出登录的二次确认。
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // F-29：状态行不再把「显示名 + 角色」整句塞进页头（长显示名会被 420dp 截断）。
    // 页头只留一个能一眼认人的短名 + 角色；完整显示名在正文里给。
    val status = account?.let {
        accountSectionStatus(it.displayName, it.role == UserRole.ADMIN)
    } ?: "未登录"

    SettingsSection(
        title = "账号",
        showHeader = showHeader,
        status = status,
        action = {
            // F-06：登录/切换账号是这一区的主操作。
            ChromeButton(
                label = if (account == null) "登录" else "切换账号",
                onClick = { open = true },
            )
        },
    ) {
        if (account == null) {
            // F-09：不再在这里播报同步状态；只说明登录是 HTTP 同步的前置条件。
            SettingsStatusLine("未登录")
        } else {
            // F-09：身份只放用户名/显示名/角色；服务器归属与同步状态统一在「多端同步」区看。
            SettingsStatusLine("用户：" + account.username + "（" + account.userId + "）")
            // F-29：页头状态里的显示名是截短版，完整版放正文，长名字不会丢信息。
            if (account.displayName.isNotBlank()) {
                SettingsStatusLine("显示名：" + account.displayName)
            }
            Spacer(Modifier.height(2.dp))
            // 账号区只留身份 + 链接：同步开关/状态/错误统一在「多端同步」区看。
            ChromeTextLink("管理多端同步 →", onClick = onOpenSync)
            Spacer(Modifier.height(4.dp))
            // F-07：退出登录是破坏性动作（同步会停），用 danger 按钮 + 二次确认；
            // 以前它和「立即同步」长得一样，点一下就退了。
            ChromeButton(
                label = "退出登录",
                onClick = { confirmLogout = true },
                destructive = true,
                filled = false,
            )
        }
        // 退出登录失败要说成错误色，别和普通说明混在一起（R3 审查 P2）。
        note?.let { SettingsStatusLine(it, error = settingsNoteIsError(it)) }
    }

    if (open) {
        AccountLoginDialog(runtime) { open = false }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            text = {
                Text(
                    "退出后会停止多端同步（本机数据都还在，远端数据也不会被删除）；" +
                        "以后重新登录同一账号，可以继续同步。",
                )
            },
            confirmButton = {
                ChromeButton(
                    label = "退出登录",
                    destructive = true,
                    onClick = {
                        confirmLogout = false
                        scope.launch { note = runtime.logoutAccount() }
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("取消", onClick = { confirmLogout = false })
            },
        )
    }
}

/**
 * 登录 / 注册对话框。
 *
 * F-09 从 AccountSection 里抽出来复用：「账号」区和「多端同步」区都能直接登录
 * （未登录时同步区的主操作就是登录）。字段和错误都留在对话框内部，关闭即丢——
 * 密码不会留在页面上，也不会复用页面级提示（评审 F-20 的同类问题）。
 */
@Composable
private fun AccountLoginDialog(runtime: AppRuntime, onDismiss: () -> Unit) {
    val serverUrl = SyncConfig.DEFAULT_BASE_URL
    val gatewayToken = SyncConfig.DEFAULT_TOKEN
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("login") }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val loggedIn = runtime.account != null

    /**
     * F-20：关闭对话框的唯一出口。
     *
     * 三个问题一起收口：密码清空（不留在内存里、下次打开不预填）、错误清空
     * （下次打开不该看到上次的「已登录/失败」）、以及**不**碰页面级提示。
     */
    fun close() {
        password = ""
        note = null
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { close() },
        title = { Text(if (loggedIn) "切换账号" else "登录 / 注册") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorChip("登录", active = mode == "login", onClick = { mode = "login" })
                    EditorChip("注册", active = mode == "register", onClick = { mode = "register" })
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "服务器：" + serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("用户名") },
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("密码（至少 8 位）") },
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (mode == "register") {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("显示名（可留空）") },
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = inviteCode,
                        onValueChange = { inviteCode = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("邀请码（第一个用户不需要）") },
                    )
                }
                note?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        note = if (mode == "login") {
                            runtime.loginAccount(serverUrl, gatewayToken, username, password)
                        } else {
                            runtime.registerAccount(serverUrl, gatewayToken, username, password, displayName, inviteCode)
                        }
                        busy = false
                        // F-20：只认真正的成功文案才关窗；失败留在窗里改，错误是这个对话框自己的状态。
                        if (accountDialogSucceeded(note)) {
                            password = ""
                            note = null
                            onDismiss()
                        }
                    }
                },
            ) { Text(if (mode == "login") "登录" else "注册") }
        },
        dismissButton = {
            TextButton(onClick = { close() }) { Text("取消") }
        },
    )
}

/**
 * F-14：深浅色的「跟随」专指**明暗**。
 *
 * 以前主题组里有「跟随配色方案」、深浅色组里有「跟随系统」、圆角组里有「跟随主题」，
 * 三个「跟随」各自跟的是不同东西，谁也说不清自己跟的是什么。现在术语拆开：
 * - 主题 = 换壳（配色方案 / 圆角 / 字体基因），选项写「内置配色 / 具体主题名」；
 * - 深浅色 = 明暗，选项写「跟随系统明暗 / 浅色 / 深色」；
 * - 圆角 = 「按主题（Ndp）」而不是「跟随主题」。
 */
internal fun appearanceChoiceLabel(key: String): String = when (key) {
    "light" -> "浅色"
    "dark" -> "深色"
    else -> "跟随系统明暗"
}

/** 主题组里「不启用主题包」那一项的说法；不要和深浅色的「跟随系统」混用同一个词。 */
internal const val BUILTIN_THEME_LABEL: String = "内置配色（不用主题包）"

/**
 * 外观：主题 / 深浅色 / 字号 / 密度 / 卡片 / 圆角 / 导航。
 *
 * 评审 P0 之一：这一页原来只有「主题」和「导航」，深浅色、字号、密度、卡片、圆角
 * 只能靠对话里的 agent 调 `set_ui` —— 用户看不见、也找不到入口。
 * 现在七组都在这里，每次改动立刻走 [AppRuntime.updateUiPrefs] 落盘并重建界面。
 *
 * 卡片样式会给到「硬边（bento）」这种具体选项，但圆角默认是**跟随主题**：
 * 圆角是主题的壳基因（Bento 3dp、书桌 8dp），用户手动改过才覆盖。
 */
@Composable
private fun AppearanceSection(runtime: AppRuntime) {
    val prefs = runtime.uiPrefs
    var message by remember { mutableStateOf("") }

    // builtin 永远可选；插件贡献的主题跟着插件的装载/停用来去。
    val themes = buildList {
        add("builtin" to BUILTIN_THEME_LABEL)
        addAll(runtime.themeOptions())
    }
    val currentKey = prefs.theme.ifBlank { "builtin" }
    val currentKnown = themes.any { it.first == currentKey }

    fun commit(next: UiPrefs, done: String) {
        val result = runtime.updateUiPrefs(next)
        message = if (result.startsWith("界面偏好已更新")) done else result
    }

    SettingsSection(
        title = "外观",
        // F-14：以前右上角把「深浅色 · 密度 · 字号」再念一遍，而每组下面已经标了选中项，
        // 摘要纯属重复。现在只留主题名——那是最能代表「这套壳」的一个词。
        status = themeLabel(prefs.theme),
    ) {
        AppearanceSegmentGroup(
            label = "主题（换壳）",
            options = themes.map { it.second },
            selectedIndex = themes.indexOfFirst { it.first == currentKey },
            onSelect = { index ->
                val (key, label) = themes[index]
                val result = runtime.applyTheme(key)
                message = if (result.startsWith("界面偏好已更新")) {
                    "主题已切到「" + label + "」"
                } else {
                    result
                }
            },
        )
        if (!currentKnown) {
            SettingsStatusLine(
                "当前存的主题「" + currentKey + "」已经不可用（插件停了或删了），界面回落到内置配色",
                error = true,
            )
        }

        AppearanceSegmentGroup(
            label = "深浅色（明暗）",
            options = APPEARANCES.map { appearanceChoiceLabel(it) },
            selectedIndex = APPEARANCES.indexOf(prefs.appearance),
            onSelect = { index ->
                val key = APPEARANCES[index]
                commit(prefs.copy(appearance = key), "深浅色已改成「" + appearanceChoiceLabel(key) + "」")
            },
        )

        // 皮肤是「材质与尺度」的上游（底色渐变、三级线、圆角阶梯、行高、发丝线），
        // 和主题包正交：主题管配色，皮肤管画法。P0 阶段先只在调试模式露出，
        // 等七个屏都迁完再决定要不要给普通用户看见。
        if (runtime.devModeEnabled) {
            AppearanceSegmentGroup(
                label = "皮肤（材质 · 开发者）",
                options = SKINS.map { skinLabel(it) },
                selectedIndex = SKINS.indexOf(prefs.skin),
                onSelect = { index ->
                    val key = SKINS[index]
                    commit(prefs.copy(skin = key), "皮肤已切到「" + skinLabel(key) + "」")
                },
            )
        }

        AppearanceSegmentGroup(
            label = "字号",
            options = FONT_SCALE_CHOICES.map { fontScaleLabel(it) },
            selectedIndex = FONT_SCALE_CHOICES.indexOf(prefs.fontScale),
            onSelect = { index ->
                val scale = FONT_SCALE_CHOICES[index]
                commit(prefs.copy(fontScale = scale), "字号已改成「" + fontScaleLabel(scale) + "」")
            },
        )

        AppearanceSegmentGroup(
            label = "密度",
            options = DENSITIES.map { densityLabel(it) },
            selectedIndex = DENSITIES.indexOf(prefs.density),
            onSelect = { index ->
                val key = DENSITIES[index]
                commit(prefs.copy(density = key), "密度已改成「" + densityLabel(key) + "」，行高跟着变")
            },
        )

        // 「卡片」与「圆角」两组已删：新皮肤把卡片形态与圆角写死成一套令牌，
        // 不再作为用户可调项——留着只会让人把已经调好的界面调坏。

        run {
            val navOptions = listOf("top" to "顶部标签栏", "left" to "左侧边栏（默认）")
            AppearanceSegmentGroup(
                label = "导航",
                options = navOptions.map { it.second },
                selectedIndex = navOptions.indexOfFirst { it.first == prefs.nav },
                onSelect = { index ->
                    val (key, label) = navOptions[index]
                    commit(prefs.copy(nav = key), "导航已改成「" + label + "」")
                },
            )
        }

        if (message.isNotBlank()) {
            SettingsStatusLine(message)
        }
    }
}

/**
 * 外观里的一组：小标题 + 横向选项。
 *
 * F-26：以前每组是一个「凹陷底 + 发丝边框」的组卡，而整页其它区段是「区段标题 + 发丝线」，
 * 一页里并存两套容器语言。这里选择**统一成区段式**（而不是把整页改成组卡）：
 * 设置页的扫读单位是「区段」，组卡会让外观区看起来像嵌了七个小页面，滚动时层级反而更乱；
 * 现在组名用和 [SettingsSubLabel] 一致的小标题样式，选项直接横排，全页只有一层容器。
 */
/**
 * 外观里的一组「滑动胶囊」。
 *
 * 规范 C6：一级页面里能直接选的选项用胶囊、不做二级页。胶囊比横排 chip 更能表达
 * 「同一组里选一个」，切换时指示板带弹性地滑过去。
 */
@Composable
private fun AppearanceSegmentGroup(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = tokens.type.control.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.colors.ink2,
            modifier = Modifier.padding(start = 2.dp, top = tokens.space.s, bottom = tokens.space.xs),
        )
        // 不传 fillMaxWidth：胶囊按内容收缩，槽跟着变窄（铺满时像工具栏）。
        // 再后移 12dp：贴卡片左缘时它比上面的行文字更靠左，视觉上「凸出去」一块。
        TrellisSegmented(
            options = options,
            selectedIndex = if (selectedIndex >= 0) selectedIndex else 0,
            onSelect = onSelect,
            modifier = Modifier.padding(start = tokens.space.s),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceGroup(
    label: String,
    content: @Composable FlowRowScope.() -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = tokens.type.control.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.colors.ink2,
            // 与设置页其它小标题同一套左边距/上下节奏（TokenSpace）。
            modifier = Modifier.padding(start = 6.dp, top = tokens.space.s, bottom = tokens.space.xs),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
            verticalArrangement = Arrangement.spacedBy(tokens.space.s),
        ) {
            content()
        }
    }
}

/**
 * 外观选项：横向胶囊。
 *
 * 选中态是「强调色边框 + 浅强调底 + ✓」，未选中是发丝线边框；hover 时边框收紧一档。
 * 不用 [ChromeListRow]：外观一组最多 6 个短选项，竖排会让 7 组占满整页、也更难看出
 * 「这些是同一组里的取值」。其他设置页（管家/每日投入）仍然是竖排行。
 */
@Composable
private fun AppearanceChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radius.pill)
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 32.dp)
            .clip(shape)
            .background(
                when {
                    selected -> tokens.colors.accentSoft.copy(alpha = 0.55f)
                    hovered -> tokens.colors.hoverTint
                    else -> Color.Transparent
                },
            )
            .border(
                if (focused) 2.dp else tokens.hairline,
                when {
                    focused || selected -> tokens.colors.accent.copy(alpha = 0.85f)
                    hovered -> tokens.colors.ruleStrong
                    else -> tokens.colors.rule
                },
                shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = tokens.space.m, vertical = tokens.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Text("✓", style = tokens.type.control, color = tokens.colors.accent)
            Spacer(Modifier.width(tokens.space.xs))
        }
        Text(
            label,
            style = tokens.type.control,
            color = tokens.colors.ink,
            maxLines = 1,
        )
    }
}

/** 圆角默认跟主题走；标签写「按主题（Ndp）」，把实际数字写出来，也不和深浅色抢「跟随」。 */
@Composable
private fun radiusLabel(radius: Int): String {
    val tokens = LocalTrellisTokens.current
    return if (radius == FOLLOW_THEME_RADIUS) {
        "按主题（" + tokens.radius.card.value.roundToInt() + "dp）"
    } else {
        radius.toString() + "dp"
    }
}

/** 字号档位：写百分比，不写「大/小」这种没有刻度的词。 */
private fun fontScaleLabel(scale: Float): String = when (scale) {
    0.85f -> "小 85%"
    1f -> "标准 100%"
    else -> "大 " + Math.round(scale * 100) + "%"
}

/**
 * F-27：编辑器框架选择不再是主设置项。
 *
 * 它挪进「高级 / 开发者」并改叫「兼容模式」（用户收益：段落式排版出问题时用单文本兜底），
 * 主列表因此少一项；`SETTINGS_ITEM_ORDER` 同步删掉 `editor`（跳转索引不指向它）。
 */

/**
 * 「每日预计投入」。
 *
 * 只有一个数：这个数唯一的去处是建计划时的每周容量。
 *
 * F-28：以前只能按 ±15 分钟一格挪，想改到 90 得一格一格点，也没有「回到默认」。
 * 现在三件事都能做：直接输入分钟数（回车/失焦生效，越界按 [StudyPrefs.normalized]
 * 夹到 15–240）、保留 ±15 一格微调、以及一键恢复默认 60 分钟。
 * 标题旁的旧状态行（「每天 N 分钟（一周约 M 小时）」）和下面的大数字重复，删掉。
 */
@Composable
private fun DailyBudgetSection(runtime: AppRuntime) {
    val prefs = runtime.studyPrefs
    // 输入框草稿：只在「确认」时写盘，避免输入 9（想打 90）时被立刻夹成 15。
    var draft by remember(prefs.dailyMinutes) { mutableStateOf(prefs.dailyMinutes.toString()) }
    var note by remember { mutableStateOf<String?>(null) }

    fun commit(raw: String) {
        val minutes = raw.trim().toIntOrNull()
        if (minutes == null) {
            draft = prefs.dailyMinutes.toString()
            note = "分钟数要填数字（" + MIN_DAILY_MINUTES + "–" + MAX_DAILY_MINUTES + "）。"
            return
        }
        runtime.setDailyMinutes(minutes)
        // 写盘后 StudyPrefs.normalized 可能改过值，草稿跟着真实值走。
        draft = runtime.studyPrefs.dailyMinutes.toString()
        note = null
    }

    SettingsSection(
        title = "每日预计投入",
        status = null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StepChip("−") { runtime.bumpDailyMinutes(-STEP_MINUTES) }
            ChromeTextField(
                value = draft,
                // 只收数字，最多 3 位（240 是上限）。
                onValueChange = { draft = it.filter { c -> c.isDigit() }.take(3) },
                placeholder = DEFAULT_DAILY_MINUTES.toString(),
                modifier = Modifier
                    .width(72.dp)
                    .onFocusChanged { if (!it.isFocused) commit(draft) }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                            commit(draft)
                            true
                        } else {
                            false
                        }
                    },
            )
            Text("分钟 / 天", style = MaterialTheme.typography.labelMedium)
            StepChip("+") { runtime.bumpDailyMinutes(STEP_MINUTES) }
            ChromeTextLink(
                "恢复默认",
                onClick = {
                    runtime.setDailyMinutes(DEFAULT_DAILY_MINUTES)
                    draft = runtime.studyPrefs.dailyMinutes.toString()
                    note = null
                },
            )
        }
        note?.let { SettingsStatusLine(it, error = true) }
    }
}

/**
 * F-18：通知总开关 = 两类通知任一开着。
 *
 * 两个来源本来是分开的两套开关（`ui.json` 的 `notifyAutoCompletion` /
 * `steward/settings.json` 的 `notifyDesktop`），语义也不一致。这里只合并**界面**：
 * 总开关只是把两者一起开/关，两个事件仍各自读写原来的字段，不迁移、不新增配置。
 */
internal fun notificationMasterOn(autoCompletion: Boolean, stewardDesktop: Boolean): Boolean =
    autoCompletion || stewardDesktop

/** 总开关关掉时，两类事件都置 false；打开时都置 true。 */
internal fun notificationAllSwitches(on: Boolean): Pair<Boolean, Boolean> = on to on

/**
 * 「通知」分组：一个总开关 + 两类事件 + 发送测试通知。
 *
 * - 笔记自动完成通知：落回 `ui.json` 的 `notifyAutoCompletion`（默认关）；
 * - 管家主动消息通知：落回 `steward/settings.json` 的 `notifyDesktop`（默认开）。
 *
 * 之所以不再各占一段：用户看到两个「通知开关」在不同区段里、行为描述还不一样，
 * 根本不知道哪个管哪件事。合并后「通知」是一个概念，事件是它的两条来源。
 */
@Composable
private fun NotificationSection(runtime: AppRuntime) {
    val prefs = runtime.uiPrefs
    val steward = runtime.stewardSettings
    var message by remember { mutableStateOf("") }

    val master = notificationMasterOn(prefs.notifyAutoCompletion, steward.notifyDesktop)
    // 「两类都开」只在两类都开时选中；总开关语义由 `master` 单独显示在区段状态里，
    // 否则单开一类也会把「两类都开」点亮（R2 审查 P2）。
    val bothOn = prefs.notifyAutoCompletion && steward.notifyDesktop

    fun setAutoCompletion(on: Boolean) {
        val result = runtime.updateUiPrefs(runtime.uiPrefs.copy(notifyAutoCompletion = on))
        message = if (result.startsWith("界面偏好已更新")) {
            if (on) "笔记自动完成时会弹桌面通知" else "笔记自动完成不再弹通知"
        } else {
            result
        }
    }

    fun setStewardDesktop(on: Boolean) {
        runtime.updateStewardSettings(runtime.stewardSettings.copy(notifyDesktop = on))
        message = if (on) "管家主动消息会弹桌面通知" else "管家主动消息不再弹通知"
    }

    SettingsSection(
        title = "通知",
        status = if (master) "开" else "关",
    ) {
        SettingsSubLabel("总开关")
        SettingsChoiceRow("通知开（两类都开）", selected = bothOn) {
            val (auto, desktop) = notificationAllSwitches(true)
            setAutoCompletion(auto)
            setStewardDesktop(desktop)
        }
        SettingsChoiceRow("全关（默认笔记通知本来就关）", selected = !master) {
            val (auto, desktop) = notificationAllSwitches(false)
            setAutoCompletion(auto)
            setStewardDesktop(desktop)
        }

        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("哪些事要通知")
        // 即时生效的二元用开关（规范 §3.3），不用「选中行」——选中行表达的是「单选组里的一个」。
        TrellisRow(
            title = "笔记自动完成（默认关）",
            onClick = { setAutoCompletion(!prefs.notifyAutoCompletion) },
            trailing = {
                TrellisSwitch(
                    checked = prefs.notifyAutoCompletion,
                    onCheckedChange = { setAutoCompletion(it) },
                )
            },
        )
        TrellisRow(
            title = "管家主动消息（默认开）",
            onClick = { setStewardDesktop(!steward.notifyDesktop) },
            trailing = {
                TrellisSwitch(
                    checked = steward.notifyDesktop,
                    onCheckedChange = { setStewardDesktop(it) },
                )
            },
        )

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChromeButton(
                label = "发送测试通知",
                filled = false,
                onClick = {
                    // 通知是尽力而为：桌面用命令行、手机用 NotificationManager，
                    // 发了不保证出现（系统权限关掉时静默失败），这里只说「已尝试发送」。
                    Notifier.create().notify("Trellis 通知测试", "如果你看到这条系统通知，说明桌面通知可用。")
                    message = "已尝试发送测试通知；没看到的话去系统设置里确认 Trellis 的通知权限。"
                },
            )
        }
        if (message.isNotBlank()) {
            SettingsStatusLine(message)
        }
    }
}

/**
 * F-13：改键只对 Compose 编辑器生效，WebView 路径还没接这套注册表。
 *
 * 所以整段在 WebView 模式下**禁用**（不是只挂一行灰字），并给一个「切到单文本」按钮；
 * 状态行也明说当前不可改——至少让用户看得见原因。
 */
internal fun shortcutsEditable(editorMode: String): Boolean =
    editorMode != MARKDOWN_EDITOR_WEBVIEW

/**
 * Markdown 快捷键：17 条编辑器命令的键位自定义。
 *
 * 默认表是 [defaultMarkdownBindings]，用户配置只存「和默认不同」的覆盖
 * （`<home>/markdown.json`，空串 = 解绑）。改键走 [AppRuntime.updateMarkdownBinding]：
 * 冲突 / 非法都由它当场拒绝并说清原因，界面不另写一套校验，免得两边口径对不上。
 * 键位只对 Compose 编辑器生效——WebView 实验路径还没接这套注册表（F-13）。
 */
@Composable
private fun MarkdownShortcutSection(runtime: AppRuntime) {
    val overrides = runtime.markdownKeys
    val bindings = runtime.markdownBindings.associateBy { it.commandId }
    val editorMode = runtime.uiPrefs.editorMode
    val editable = shortcutsEditable(editorMode)
    // 正在捕获键位的命令 id；null = 没有行处在改键态。
    var capturing by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }

    SettingsSection(
        title = "Markdown 快捷键",
        status = when {
            !editable -> "当前编辑器下不可改"
            overrides.isEmpty() -> null
            else -> overrides.size.toString() + " 条已改"
        },
    ) {
        if (!editable) {
            ChromeButton(
                label = "切到单文本后可改",
                filled = false,
                onClick = { message = runtime.updateEditorMode(MARKDOWN_EDITOR_COMPOSE) },
            )
        } else {
            for (command in markdownCommands) {
                ShortcutBindingRow(
                    command = command,
                    binding = bindings[command.id],
                    overridden = overrides.containsKey(command.id),
                    capturing = capturing == command.id,
                    onStartCapture = {
                        message = ""
                        capturing = command.id
                    },
                    onCancelCapture = { capturing = null },
                    onCaptured = { label ->
                        message = runtime.updateMarkdownBinding(command.id, label)
                        capturing = null
                    },
                    onUnbind = { message = runtime.updateMarkdownBinding(command.id, "") },
                    onReset = { message = runtime.resetMarkdownBinding(command.id) },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // F-06：设置页操作不再是透明 EditorChip；这是次要操作，用文字链。
                ChromeTextLink(
                    "全部恢复默认",
                    onClick = {
                        capturing = null
                        message = runtime.resetMarkdownBindings()
                    },
                )
            }
        }
        if (message.isNotBlank()) {
            SettingsStatusLine(message, error = isRejectedNote(message))
        }
    }
}

/**
 * 一条快捷键：命令名在左，当前键帽/「未绑定」在右，再跟「改键」和（改过才有的）「恢复」。
 *
 * 捕获态只给这一行挂 [FocusRequester] + `onPreviewKeyEvent`：焦点进不来时按键事件到不了这里，
 * 所以进入捕获态先等布局就绪再请求焦点（[requestFocusWhenReady] 失败会安静放弃，
 * 鼠标仍可用「取消」退出）。捕获期间所有 KeyDown 都吃掉，避免 Cmd+S 这类键漏到页面快捷键；
 * Esc 是唯一例外——它退出捕获，不消费。
 */
@Composable
private fun ShortcutBindingRow(
    command: MarkdownCommand,
    binding: MarkdownBinding?,
    overridden: Boolean,
    capturing: Boolean,
    onStartCapture: () -> Unit,
    onCancelCapture: () -> Unit,
    onCaptured: (String) -> Unit,
    onUnbind: () -> Unit,
    onReset: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val focus = remember { FocusRequester() }

    LaunchedEffect(capturing) {
        if (capturing) focus.requestFocusWhenReady()
    }

    val rowModifier = if (capturing) {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key == Key.Escape) {
                    onCancelCapture()
                    return@onPreviewKeyEvent false
                }
                val label = shortcutLabelForKey(
                    key = event.key,
                    ctrlCmd = event.isCtrlPressed || event.isMetaPressed,
                    shift = event.isShiftPressed,
                    alt = event.isAltPressed,
                )
                // 不合法的键（F1、方向键、只按 Shift…）不写配置，但捕获态也不能把它漏出去。
                if (label != null) onCaptured(label)
                true
            }
            .focusable()
    } else {
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            command.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (capturing) tokens.colors.accent else tokens.colors.ink,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (capturing) {
            Text(
                "按下新的组合键…（Esc 取消）",
                style = tokens.type.meta,
                // A-04：键位区说明文字也读 ink3。
                color = tokens.colors.ink3,
            )
            // 焦点请求失败时键盘事件到不了这一行，鼠标得有条退路。
            ChromeTextLink("取消", onClick = onCancelCapture)
        } else {
            if (binding == null) {
                Text("未绑定", style = tokens.type.meta, color = tokens.colors.ink3)
            } else {
                ShortcutKeyCap(platformShortcutLabel(binding.label))
            }
            // 行内次操作：文字链（有 40dp 命中区与焦点环，但不抢主操作的视觉重量）。
            ChromeTextLink("改键", onClick = onStartCapture)
            if (binding != null) {
                ChromeTextLink("解绑", onClick = onUnbind)
            }
            if (overridden) {
                ChromeTextLink("恢复", onClick = onReset)
            }
        }
    }
}

/** 这类 API 的拒绝文案都直说原因；只把「被拒绝」染成错误色，成功/说明保持弱色。 */
private fun isRejectedNote(text: String): Boolean =
    text.contains("不合法") || text.contains("占用") || text.contains("未知")

/**
 * 开发者 · 「高级 / 开发者」分组（F-16）。
 *
 * 这一组以前是页面底部一段常驻的「调试模式」：普通用户一眼看见，点开之后
 * 「+1 天 / +1 周」直接写真实结算、没有任何确认。现在：
 * - 调试开关收进「高级 / 开发者」，和数据目录入口、时间调试、清除数据放在一起；
 * - 开关本身仍落 `<home>/dev.json`；环境变量 `TRELLIS_DEV=1` 仍是启动级覆盖；
 * - 给「打开数据目录」入口（`HostPlatform.openFolder`；手机端由平台实现落到 exports）。
 */
@Composable
private fun AdvancedSection(runtime: AppRuntime) {
    val forced = runtime.devModeForcedByEnv
    val on = runtime.devModeEnabled
    var message by remember { mutableStateOf<String?>(null) }
    var dirNote by remember { mutableStateOf<String?>(null) }
    SettingsSection(
        title = "高级 / 开发者",
        // F-29：调试模式开没开，下面两行选项本身就写着；只有「被环境变量强制开启」是
        // 控件里看不出来的信息，才占用页头状态。
        status = if (forced) "调试模式被环境变量强制开启" else null,
    ) {
        SettingsSubLabel("数据")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChromeButton(
                label = "打开数据目录",
                filled = false,
                onClick = {
                    val ok = HostPlatform.openFolder(runtime.home)
                    dirNote = if (ok) {
                        "已在系统文件管理器里打开：" + runtime.home.absolutePath
                    } else {
                        "打不开文件管理器；数据目录是：" + runtime.home.absolutePath
                    }
                },
            )
        }
        SettingsStatusLine("数据目录：" + runtime.home.absolutePath + "（备份、迁移、看日志都从这里进）")
        dirNote?.let { SettingsStatusLine(it) }

        // F-27：编辑器框架选择从主列表收进这里，改叫「兼容模式」，文案说用户收益
        // （段落式排版好看/接近成品；出问题时用单文本兜底），不再写「WebView 还在补 X/Y/Z」的发布说明。
        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("编辑器兼容模式")
        val editorMode = runtime.uiPrefs.editorMode
        SettingsChoiceRow(
            "关闭（默认：段落式排版）",
            selected = editorMode != MARKDOWN_EDITOR_COMPOSE,
        ) {
            message = runtime.updateEditorMode(MARKDOWN_EDITOR_WEBVIEW)
        }
        SettingsChoiceRow(
            "打开（单文本编辑器）",
            selected = editorMode == MARKDOWN_EDITOR_COMPOSE,
        ) {
            message = runtime.updateEditorMode(MARKDOWN_EDITOR_COMPOSE)
        }
        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("调试模式")
        if (forced) {
            SettingsStatusLine("环境变量 TRELLIS_DEV=1 正在强制开启；这里只能决定下次不带它启动时开不开。")
        } else {
            SettingsChoiceRow("打开", selected = on) { message = runtime.setDebugMode(true) }
            SettingsChoiceRow("关闭（默认）", selected = !on) { message = runtime.setDebugMode(false) }
        }
        message?.let { SettingsStatusLine(it) }
    }
}

/** F-16：时间调试的每一种拨动；二次确认文案由 [devTimeConfirmText] 统一给。 */
internal enum class DevTimeAction(val label: String) {
    Apply("应用日期"),
    PlusDay("+1 天"),
    PlusWeek("+1 周"),
    Exit("退出模拟"),
}

/**
 * 拨日期前的二次确认文案。
 *
 * 必须写明「会写结算」——评审里这条问题的核心就是用户不知道拨一下会落盘真实结算。
 */
internal fun devTimeConfirmText(action: DevTimeAction): String = when (action) {
    DevTimeAction.Apply ->
        "把应用内今天拨到输入的日期？这会让计划立刻按新日期结算/补周，并把 missed / 结算事件写进真实数据。"
    DevTimeAction.PlusDay ->
        "把应用内今天往后拨 1 天？这会让计划立刻按新日期结算/补周，并把 missed / 结算事件写进真实数据。"
    DevTimeAction.PlusWeek ->
        "把应用内今天往后拨 1 周？这会让计划立刻按新日期结算/补周，并把 missed / 结算事件写进真实数据。"
    DevTimeAction.Exit ->
        "退出模拟、回到真实时间？计划会按真实日期重新结算，可能再写一轮 missed / 结算事件，改动的是真实数据。"
}

/**
 * 开发者 · 时间调试。
 *
 * 程序里很多逻辑是「时间推移才发生」的（周滚动、结算、结转、复盘、逾期、跨天）。
 * 靠改系统时钟既危险又影响别的应用，所以这里只拨**应用内今天**：
 * 计划后端、AI 工具、计划页都从同一个时钟取日期；计时器/超时仍走真实单调时间。
 *
 * 安全：拨日期会真的写 missed / 结算事件。2026-11-09 起调试模式本身就是明确授权，
 * 主数据目录也能拨（不再要求换 `TRELLIS_HOME`），此时卡片里红字提示先备份；
 * 演示目录（非默认 home）一直允许。界面只负责拨日期，写入仍走 AppRuntime.applySimulatedToday。
 * R2 F-16：每一次拨动（含 +1 天 / +1 周 / 退出模拟）都先弹二次确认。
 */
@Composable
private fun DevTimeSection(runtime: AppRuntime) {
    var draft by remember(runtime.simulatedToday) {
        mutableStateOf(runtime.simulatedToday?.toString() ?: runtime.clock.today().toString())
    }
    var note by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<DevTimeAction?>(null) }
    var pendingDate by remember { mutableStateOf<java.time.LocalDate?>(null) }
    val current = runtime.simulatedToday?.let {
        "模拟 " + it + "（真实 " + java.time.LocalDate.now() + "）"
    } ?: ("真实时间（" + runtime.clock.today() + "）")

    SettingsSection(title = "时间调试（开发者）", status = current) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChromeTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = "YYYY-MM-DD",
                modifier = Modifier.weight(1f),
            )
            // F-06：开发者区的主操作也走按钮（拨日期会真的写数据，要够显眼）。
            ChromeButton(
                label = "应用",
                onClick = {
                    val date = parseSimulatedDate(draft)
                    if (date == null) {
                        note = "日期要写成 2026-11-02 这种格式"
                    } else {
                        note = null
                        pendingDate = date
                        pending = DevTimeAction.Apply
                    }
                },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChromeTextLink("+1 天", onClick = { pending = DevTimeAction.PlusDay })
            ChromeTextLink("+1 周", onClick = { pending = DevTimeAction.PlusWeek })
            if (runtime.simulatedToday != null) {
                ChromeTextLink("退出模拟", onClick = { pending = DevTimeAction.Exit })
            }
        }
        // 除了拨日期，还能直接触发一次晨/晚总结：验证文案、建议卡和系统通知，不用等真实时间。
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChromeTextLink("触发晨间总结", onClick = { runtime.debugStewardRitual(morning = true) })
            ChromeTextLink("触发晚间总结", onClick = { runtime.debugStewardRitual(morning = false) })
        }
        note?.let { SettingsStatusLine(it, error = true) }
        if (!runtime.devClockAllowed) {
            SettingsStatusLine(
                runtime.devClockRejectedReason ?: "模拟时间没启用：先关掉再打开调试模式试试",
                error = true,
            )
        }
        if (runtime.devClockAllowed && runtime.devClockOnRealHome) {
            SettingsStatusLine(
                "当前是主数据目录（" + runtime.home.absolutePath +
                    "）：拨日期会真的写 missed / 结算事件，建议先备份",
                error = true,
            )
        }
    }

    val action = pending
    if (action != null) {
        AlertDialog(
            onDismissRequest = { pending = null; pendingDate = null },
            title = { Text(action.label + "？") },
            text = { Text(devTimeConfirmText(action)) },
            confirmButton = {
                ChromeButton(
                    label = "确认拨动",
                    onClick = {
                        when (action) {
                            DevTimeAction.Apply -> pendingDate?.let { runtime.applySimulatedToday(it) }
                            DevTimeAction.PlusDay -> runtime.jumpSimulatedDays(1)
                            DevTimeAction.PlusWeek -> runtime.jumpSimulatedWeeks(1)
                            DevTimeAction.Exit -> runtime.applySimulatedToday(null)
                        }
                        pending = null
                        pendingDate = null
                    },
                )
            },
            dismissButton = { ChromeTextLink("取消", onClick = { pending = null; pendingDate = null }) },
        )
    }
}

/** F-17：自动采纳每日上限的档位；0 = 不限（默认值不变，见 [StewardSettings.autoAdoptDailyLimit]）。 */
internal val AUTO_ADOPT_LIMIT_CHOICES: List<Int> = listOf(0, 1, 3, 5, 10)

/**
 * 每日上限夹取：0 表示不限，其余夹到 1–10。
 *
 * 和 [StewardSettings.normalized] 同一口径；设置页落盘前再过一遍，
 * 免得以后手改 `steward/settings.json` 写进 999 这种值。
 */
internal fun clampAutoAdoptDailyLimit(raw: Int): Int = raw.coerceIn(0, 10)

/**
 * F-34：管家时间输入。
 *
 * 底层 `steward/settings.json` 的 `morningTime` / `eveningTime` 本来就是任意 `HH:mm`，
 * 只是界面一直只给 4/5 个固定胶囊。这里保留胶囊当「常用值」，另给一行自定义输入：
 * 填 `HH:mm` 回车或点「用这个时间」生效，非法输入就地标红，不写盘。
 *
 * 抽成纯函数是为了能测（[parseStewardTimeInput]）：写坏了不落盘，退出后仍回到原值。
 */
internal fun parseStewardTimeInput(raw: String): String? {
    val match = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(raw.trim()) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return "%02d:%02d".format(hour, minute)
}

/** 一组礼物时间：常用值胶囊 + 「关」+ 自定义 `HH:mm` 输入。 */
@Composable
private fun StewardTimeRow(
    title: String,
    presets: List<String>,
    enabled: Boolean,
    time: String,
    onPick: (String) -> Unit,
    onOff: () -> Unit,
) {
    var draft by remember(time) { mutableStateOf(time) }
    var invalid by remember { mutableStateOf(false) }

    fun applyDraft() {
        val parsed = parseStewardTimeInput(draft)
        if (parsed == null) {
            invalid = true
        } else {
            invalid = false
            draft = parsed
            onPick(parsed)
        }
    }

    SettingsSubLabel(title)
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (preset in presets) {
            EditorChip(
                label = preset,
                active = enabled && time == preset,
                onClick = { draft = preset; invalid = false; onPick(preset) },
            )
        }
        EditorChip(label = "关", active = !enabled, onClick = { invalid = false; onOff() })
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChromeTextField(
            value = draft,
            onValueChange = { draft = it; invalid = false },
            placeholder = "HH:mm",
            modifier = Modifier
                .width(88.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                        applyDraft()
                        true
                    } else {
                        false
                    }
                },
        )
        ChromeTextLink("用这个时间", onClick = { applyDraft() })
        if (invalid) {
            Text(
                "要写成 HH:mm，例如 08:15",
                style = LocalTrellisTokens.current.type.meta,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * 管家：早晚两次主动问候的时间、自动采纳与每日上限、每周自动排周计划。
 *
 * 不摆「开关 AI」这种大词 —— 关掉某个仪式就是关掉那一条消息；通知开关
 * 已经收进上面的「通知」分组（F-18），这里不再重复。
 * 打开管家会话走普通对话页，人格和工具与管理员共用一套。
 */
@Composable
private fun StewardSection(runtime: AppRuntime) {
    val settings = runtime.stewardSettings
    // F-29：页头状态不再重复两组胶囊里已经写着的「晨 xx:xx · 晚 xx:xx」。
    SettingsSection(title = "管家") {
        // F-34：固定胶囊只是常用值，底层支持任意 HH:mm——两组都补「自定义」输入行。
        StewardTimeRow(
            title = "晨间问候",
            presets = listOf("07:30", "08:00", "08:30", "09:00", "10:00"),
            enabled = settings.morningEnabled,
            time = settings.morningTime,
            onPick = { time ->
                runtime.updateStewardSettings(settings.copy(morningEnabled = true, morningTime = time))
            },
            onOff = { runtime.updateStewardSettings(settings.copy(morningEnabled = false)) },
        )

        Spacer(Modifier.height(6.dp))
        StewardTimeRow(
            title = "晚间收尾",
            presets = listOf("21:30", "22:00", "22:30", "23:00"),
            enabled = settings.eveningEnabled,
            time = settings.eveningTime,
            onPick = { time ->
                runtime.updateStewardSettings(settings.copy(eveningEnabled = true, eveningTime = time))
            },
            onOff = { runtime.updateStewardSettings(settings.copy(eveningEnabled = false)) },
        )

        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("自动采纳")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EditorChip(
                label = "开",
                active = settings.autoAdopt,
                onClick = { runtime.updateStewardSettings(settings.copy(autoAdopt = true)) },
            )
            EditorChip(
                label = "关",
                active = !settings.autoAdopt,
                onClick = { runtime.updateStewardSettings(settings.copy(autoAdopt = false)) },
            )
        }

        // F-17：默认值不动（仍开），但每日上限要能调；0 = 不限，steam/settings.json
        // 的 autoAdoptDailyLimit 是既有字段，StewardSettings.normalized 会夹到 0..10。
        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("每日上限")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (limit in AUTO_ADOPT_LIMIT_CHOICES) {
                EditorChip(
                    label = if (limit == 0) "不限" else limit.toString() + " 条",
                    active = settings.autoAdoptDailyLimit == limit,
                    onClick = {
                        runtime.updateStewardSettings(
                            settings.copy(autoAdoptDailyLimit = clampAutoAdoptDailyLimit(limit)),
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        SettingsSubLabel("每周自动排周计划")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EditorChip(
                label = "开",
                active = settings.weeklyPlan,
                onClick = { runtime.updateStewardSettings(settings.copy(weeklyPlan = true)) },
            )
            EditorChip(
                label = "关",
                active = !settings.weeklyPlan,
                onClick = { runtime.updateStewardSettings(settings.copy(weeklyPlan = false)) },
            )
        }
        Spacer(Modifier.height(6.dp))
        SettingsLinkRow(label = "打开管家会话", status = "每天早晚问候") {
            runtime.ensureStewardSession()
            runtime.openChat(StewardRuntime.STEWARD_SESSION_ID)
            runtime.currentTab = TAB_CHAT
        }
    }
}

/** 插件页的入口：装插件、看贡献、授权能力这些事基本交给对话里的 agent。 */
@Composable
private fun PluginsSection(runtime: AppRuntime, showHeader: Boolean = true) {
    val plugins = runtime.pluginInfos
    val broken = plugins.count { it.errors.isNotEmpty() }
    val status = when {
        plugins.isEmpty() -> "还没有装插件"
        broken > 0 -> plugins.size.toString() + " 个 · " + broken + " 个有错误"
        else -> plugins.size.toString() + " 个 · 都在跑"
    }
    SettingsSection(title = "插件", showHeader = showHeader) {
        SettingsLinkRow(label = "打开插件页", status = status) {
            runtime.currentTab = TAB_PLUGINS
        }
    }
}

/** 诊断的入口：装插件、停用、删除都留一行记录，内核出过的错也在这里。 */
@Composable
private fun DiagnosticsSection(runtime: AppRuntime) {
    val errors = runtime.kernelErrors.size
    val status = if (errors == 0) "没有未处理的问题" else errors.toString() + " 条问题记录"
    SettingsSection(title = "诊断") {
        SettingsLinkRow(label = "打开诊断页", status = status) {
            runtime.currentTab = TAB_DIAG
        }
    }
}

// ---------------------------------------------------------------------------
// 小部件：区段标题 / 发丝线 / 选项行 / 状态行
// ---------------------------------------------------------------------------

/**
 * 区段 = 组标题（右侧可带当前值/动作）＋ **一整块卡**。
 *
 * P1 重做：以前是「标题 + 一条发丝线 + 内容」，整页读起来像一张连续的纸——
 * 用户原话是「所有文字都放在同一个大背景中，完全没有任何边界」。现在每组一块比页面底更浅的卡，
 * 组内不画任何线：边界靠明暗差，不靠线。
 */
@Composable
private fun SettingsSection(
    title: String,
    status: String? = null,
    action: (@Composable () -> Unit)? = null,
    // 二级页把标题放在页头，这里就不再重复一遍。
    showHeader: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth()) {
        if (showHeader) Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, bottom = tokens.space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = tokens.type.control,
                color = tokens.colors.ink2,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            run {
            // 区段标题走 token 组件（ink3 保证 4.5:1 对比），和计划页/详情页同一套语言。
            // 以前用图表区的 dataMuted：浅色主题下 12sp 灰字只有 2.99:1，17 段标题几乎看不清（R0 F-01）。
            if (status != null) {
                // F-29：页头状态最多一行、最长 420dp，长账号名/长模型名会被省略号吃掉。
                // 鼠标悬停时放宽到 3 行把全文露出来（不弹浮层：设置页在全站最外层，
                // 且 Popup 在部分平台会盖不住 WebView 之类的重量级面板）。
                var hovered by remember(status) { mutableStateOf(false) }
                Text(
                    status,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    maxLines = if (hovered) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .pointerInput(status) {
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
                )
            }
                if (action != null) {
                    Spacer(Modifier.width(8.dp))
                    action()
                }
            }
        }
        TrellisCardGroup {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = tokens.space.l, vertical = tokens.space.s),
                // 行与行之间留一口气：贴太紧时图标圆片和上下行会黏成一列。
                verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
            ) {
                // 标题藏起来了，但区段的主操作不能跟着丢：二级页把按钮放在卡片顶部右侧。
                if (!showHeader && action != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        action.invoke()
                    }
                    Spacer(Modifier.height(tokens.space.xs))
                }
                content()
            }
        }
    }
}

/** 选项行：和外观选项同一个组件，历史上分在两段代码里。 */
@Composable
private fun SettingsChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    ChromeListRow(title = label, selected = selected, onClick = onClick)
}

/** 链接行：名称在左、状态在右、末尾一个 ›，整行可点进二级页。 */
@Composable
private fun SettingsLinkRow(label: String, status: String, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.control))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            status,
            style = tokens.type.meta,
            // A-04：设置页的次级标签统一读 ink3（≥4.5:1）；图表区的 dataMuted 在浅色下只有 2.99:1。
            color = tokens.colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Text("›", style = MaterialTheme.typography.labelMedium, color = tokens.colors.ink3)
    }
}

/**
 * 行内状态/提示：普通行是弱墨色小字；**出错时升成独立警告模块**。
 *
 * C7：错误以前只是一行红字，和正文混在一起，扫读时会被跳过。改成 [TrellisNotice] 后
 * 它有自己的底色和图标，深浅两套也各自成立（暗底上用更低的叠加比例）。
 */
@Composable
private fun SettingsStatusLine(text: String, error: Boolean = false) {
    if (error) {
        TrellisNotice(
            level = TrellisNoticeLevel.Danger,
            title = "出了问题",
            modifier = Modifier.padding(vertical = 4.dp),
        ) {
            TrellisNoticeText(text)
        }
        return
    }
    Text(
        text,
        style = LocalTrellisTokens.current.type.meta,
        // A-04：说明/状态是 12sp 的小字，必须保证对比度；ink3 是唯一有 4.5:1 兜底的弱墨色。
        color = LocalTrellisTokens.current.colors.ink3,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/** 小节内的弱标签（主题 / 导航）。 */
@Composable
private fun SettingsSubLabel(text: String) {
    Text(
        text,
        style = LocalTrellisTokens.current.type.meta,
        // A-04：同上，组内小标签也读 ink3。
        color = LocalTrellisTokens.current.colors.ink3,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** 加减一格。一次 15 分钟：一小时是四格，手感比 5 分钟一档省事。 */
private const val STEP_MINUTES: Int = 15

@Composable
private fun StepChip(glyph: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = MaterialTheme.typography.bodyMedium)
    }
}


/**
 * 危险区 · 清除数据（开发者）。
 *
 * F-15：以前六个清空 chip 和普通设置项长得一样，没有危险视觉，用户也看不出删除不可逆。
 * 现在：
 * - 整组圈成一块 error 语义的「危险区」卡片，不可逆说明放在最显眼的位置；
 * - 五个按范围清空的入口统一走 danger 语义，按钮上直接写清删除范围；
 * - 「全部清空」单独一档，升为实心 danger 按钮，并**保留手输「清除」确认**（最不可逆的一步）。
 * 删什么、留什么全在 [DataWipe] 里定；这里只负责把「将删除/将保留」摊给用户看。
 */
@Composable
private fun DevDataSection(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val wipeScope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<WipeScope?>(null) }
    var typed by remember { mutableStateOf("") }
    // F-24：结果分两类显示——删掉了多少（摘要），以及哪些没删掉/为什么（单独一块红字）。
    // 以前把失败原因拼进同一行，读起来像是「文件列表里多了一项」。
    var headline by remember { mutableStateOf<String?>(null) }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }

    SettingsSection(
        title = "危险区 · 清除数据（开发者）",
        status = headline ?: "不可恢复",
    ) {
        DangerGroup {
            SettingsStatusLine(
                "下列操作只删本机 " + runtime.home.relativeOrName() +
                    " 里的数据；删掉不能撤销，也不会从远端同步回来。建议先备份整个数据目录。",
            )
            SettingsSubLabel("按范围清空")
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DangerWipeChip(WipeScope.Plans.title, WipeScope.Plans) { pending = it }
                DangerWipeChip(WipeScope.Chats.title, WipeScope.Chats) { pending = it }
                DangerWipeChip(WipeScope.Knowledge.title, WipeScope.Knowledge) { pending = it }
                DangerWipeChip(WipeScope.Activity.title, WipeScope.Activity) { pending = it }
                DangerWipeChip(WipeScope.Practice.title, WipeScope.Practice) { pending = it }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(tokens.hairline)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
            )
            SettingsSubLabel("全部清空（最不可逆）")
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DangerWipeChip(WipeScope.All.title, WipeScope.All, filled = true) { pending = it }
                Text(
                    "清完等于全新安装；需要重新登录。",
                    style = LocalTrellisTokens.current.type.caption,
                    color = LocalTrellisTokens.current.colors.ink3,
                )
            }
            SettingsStatusLine(
                "保留：llm.json、ui.json、study.json、markdown.json、dev.json、steward/settings.json、" +
                    "activity 下的分类与同步设置。全部清空后建议重启应用。",
            )
        }
        // 结果摘要 → 失败明细（分开渲染；失败项每条一行，不再塞进「删了 N 项」后面）。
        headline?.let { SettingsStatusLine(it, error = failures.isNotEmpty()) }
        if (failures.isNotEmpty()) {
            SettingsSubLabel("没删掉的部分")
            failures.forEach { reason -> SettingsStatusLine(reason, error = true) }
        }
    }

    val scope = pending
    if (scope != null) {
        AlertDialog(
            onDismissRequest = { pending = null; typed = "" },
            title = { Text(scope.title + "？") },
            text = {
                Column {
                    Text(
                        if (scope == WipeScope.All) {
                            "不可撤销。将删除数据目录下除配置外的全部内容：计划、会话、知识库、活动记录、练习记录、插件。\n\n" +
                                "会同时退出登录并停止多端同步；其他设备上已同步的数据不会被删除。"
                        } else {
                            scope.title + "（不可撤销）。会删除："
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    // F-24：不再列原始相对路径（plans/plan.db.bak-…），改成人能读的类别名。
                    for (label in wipeTargetLabels(runtime.home, DataWipe.targets(runtime.home, scope))) {
                        Text("· " + label)
                    }
                    if (scope == WipeScope.All) {
                        Spacer(Modifier.height(8.dp))
                        Text("保留 " + DataWipe.preservedPaths(runtime.home, scope).joinToString("、"))
                        Spacer(Modifier.height(8.dp))
                        Text("输入「清除」确认：")
                        ChromeTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            placeholder = "清除",
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {
                // F-15：确认按钮也走 danger 语义；「全部清空」仍要手输「清除」才可点。
                ChromeButton(
                    label = "确认清除",
                    destructive = true,
                    enabled = scope != WipeScope.All || typed.trim() == "清除",
                    onClick = {
                        wipeScope.launch {
                            val result = runtime.clearData(scope)
                            headline = wipeResultHeadline(result)
                            failures = result.failed
                            pending = null
                            typed = ""
                        }
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("取消", onClick = { pending = null; typed = "" })
            },
        )
    }
}

/**
 * F-24：清空数据的目标 → 人能读的类别名。
 *
 * 确认框以前直接列 `plans/plan.db.bak-20261123`、`knowledge/graph.cache.json` 这种相对路径，
 * 用户没法判断「这到底会删什么」。这里按 [DataWipe] 的固定目标表给中文名；
 * 拿不到对应名字时只显示文件名（不再整条路径），至少不露出内部目录结构。
 */
internal fun wipeTargetLabel(relativePath: String): String {
    val path = relativePath.trim().replace('\\', '/').trimEnd('/')
    return when {
        path.startsWith("plans/plan.db") -> "学习计划库（含备份）"
        path == "plans/docs" -> "计划文档"
        path == "plans/categories.json" -> "计划分类"
        path == "plans/sessions.json" -> "计划与周计划会话的绑定"
        path == "plans/auto-completions.json" -> "自动完成记录"
        path == "chat" -> "会话记录"
        path == "steward/digests" -> "管家每日摘要"
        path == "steward/memory.jsonl" -> "管家记忆"
        path == "steward/checkpoints.json" -> "管家仪式记录"
        path == "knowledge/notes" -> "知识库笔记"
        path == "knowledge/concepts.json" -> "概念库"
        path == "knowledge/graph.user.json" -> "知识网络（手动整理的部分）"
        path == "knowledge/graph.cache.json" -> "知识网络 AI 建议缓存"
        path.startsWith("activity/activity.db") -> "活动记录与任务归因（含备份）"
        path == "exams/attempts.jsonl" -> "练习作答记录"
        else -> path.substringAfterLast('/')
    }
}

/** [wipeTargetLabel] 的批量版：按类别去重（`plan.db` 与它的 5 个备份只算一行）。 */
internal fun wipeTargetLabels(home: java.io.File, targets: List<java.io.File>): List<String> =
    targets.map {
        // 正常都在 home 下；越界（理论上不会）就退回文件名，绝不抛异常把确认框弄坏。
        wipeTargetLabel(runCatching { it.relativeTo(home).path }.getOrDefault(it.name))
    }.distinct()

/** F-24：清空结果摘要。只报数量，失败原因由界面单独一块列。 */
internal fun wipeResultHeadline(result: WipeResult): String = when {
    result.failed.isEmpty() -> "已删除 " + result.deleted.size + " 项"
    result.deleted.isEmpty() -> "什么也没删掉（" + result.failed.size + " 项没删成）"
    else -> "已删除 " + result.deleted.size + " 项；另有 " + result.failed.size + " 项没删掉"
}

/**
 * 危险区外壳：error 语义的浅底 + 边框，和普通设置项一眼分开（F-15 的「分组」）。
 *
 * 不用 SettingsSection 再套一层标题：整张卡就是这一组的边界，标题上面已经写了
 * 「危险区 · 清除数据」，这里只负责视觉上把危险操作圈在一起。
 */
@Composable
private fun DangerGroup(content: @Composable ColumnScope.() -> Unit) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.18f))
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f), shape)
            // A-27：卡片内边距统一到 TokenSpace（16），不再和别处 12/18 混用。
            .padding(horizontal = tokens.space.l, vertical = tokens.space.m),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/**
 * 危险操作入口（F-15）。
 *
 * [filled]=false 是危险文字链（按范围清空那一排，统一 danger 色）；
 * [filled]=true 升成实心 danger 按钮，只给「全部清空」。
 */
@Composable
private fun DangerWipeChip(
    label: String,
    scope: WipeScope,
    filled: Boolean = false,
    onClick: (WipeScope) -> Unit,
) {
    if (filled) {
        ChromeButton(label = label, onClick = { onClick(scope) }, destructive = true)
    } else {
        ChromeTextLink(label, onClick = { onClick(scope) }, danger = true)
    }
}

/** 数据目录在界面上只显示最后两级，避免一长串 `/Users/...` 把标题挤掉。 */
private fun java.io.File.relativeOrName(): String {
    val parts = absolutePath.trimEnd('/').split('/').filter { it.isNotBlank() }
    return parts.takeLast(2).joinToString("/")
}
