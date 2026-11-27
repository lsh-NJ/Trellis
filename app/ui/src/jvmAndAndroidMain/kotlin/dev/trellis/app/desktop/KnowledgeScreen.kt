package dev.trellis.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 单槽补全最多等这么久：超时就当这次没补上，用户可以重试。 */
private const val AI_FILL_TIMEOUT_MS: Long = 60_000

/** 「定位」请求：等目标笔记真正载入后再选中命中处。 */
private data class PendingReveal(val noteId: String, val start: Int, val end: Int)

/** 搜索防抖窗口（评审 D-33）：输入停顿这么久之后才真正读文件、建索引。 */
internal const val KNOWLEDGE_SEARCH_DEBOUNCE_MS: Long = 250L

/**
 * 提示条上的一次性动作（评审 D-23：导入/导出成功后「在文件夹中显示」）。
 *
 * [message] 记下它属于哪条提示：提示一换，旧动作就不再渲染，避免「点了执行上一次的动作」。
 */
internal data class KnowledgeNoticeAction(
    val message: String,
    val label: String,
    val run: () -> Unit,
)

/**
 * 保存结果：页面据此决定提示文案、状态条颜色，以及能不能切走。
 *
 * 失败时页面**不动**编辑缓冲（[loaded]/[title]/[body] 原样保留），只记一条失败状态；
 * 切换笔记 / 新建 / 切 tab 先过 [requiresSaveResolution]，不静默丢字。
 */
internal sealed interface SaveOutcome {
    /** 没有选中笔记：没有可写的东西。 */
    data object NothingToSave : SaveOutcome

    /** 编辑缓冲和文件一致：不需要写盘。 */
    data object Unchanged : SaveOutcome

    /** 写盘成功。 */
    data class Saved(val savedAtMs: Long) : SaveOutcome

    /** 写盘失败：缓冲必须留着，界面显示错误并给出「重试保存」。 */
    data class Failed(val error: String) : SaveOutcome
}

/**
 * Ctrl/Cmd+S 要写的提示：只有真落盘（含「本来就没改」）才返回「已保存」。
 *
 * 失败 / 没选中笔记时返回 null——上一帧的「保存失败」留在界面上，
 * 不能被一句「已保存」盖掉（评审 D-02）。
 */
internal fun saveShortcutMessage(outcome: SaveOutcome): String? = when (outcome) {
    is SaveOutcome.Saved, SaveOutcome.Unchanged -> "已保存"

    SaveOutcome.NothingToSave, is SaveOutcome.Failed -> null
}

/** 有未落盘的缓冲时必须先让用户选「重试 / 放弃并切换」，不能静默切走（评审 D-03）。 */
internal fun requiresSaveResolution(failure: String?): Boolean = !failure.isNullOrBlank()

/** 底部状态条：文案 + 是否用错误色。 */
internal data class KnowledgeSaveStatus(val text: String, val isError: Boolean)

/**
 * 由页面状态算出状态条文案；纯函数，便于在无 UI 环境测「失败态不被已保存盖掉」。
 *
 * @param savedLabel 已保存时的时间标签（页面按应用内时钟格式化，纯逻辑不碰时钟）。
 */
internal fun knowledgeSaveStatus(
    loaded: Boolean,
    dirty: Boolean,
    failure: String?,
    savedLabel: String?,
    extracting: Boolean,
): KnowledgeSaveStatus {
    val base = when {
        // 失败态优先级最高：只要缓冲没落盘，就不显示「已保存」。
        failure != null -> KnowledgeSaveStatus(failure, isError = true)
        !loaded -> KnowledgeSaveStatus("还没有选中笔记", isError = false)
        // 改过还没落盘就说「未保存」（评审 D-24）：以前只写「编辑中…（自动保存）」，用户
        // 看不出这一刻文件里其实还是旧内容；自动保存仍在跑（600ms 后落盘）。
        dirty -> KnowledgeSaveStatus("未保存 · 自动保存中…", isError = false)
        savedLabel != null -> KnowledgeSaveStatus(savedLabel, isError = false)
        else -> KnowledgeSaveStatus("", isError = false)
    }
    if (!extracting) return base
    return base.copy(text = if (base.text.isEmpty()) "AI 整理中…" else base.text + " · AI 整理中…")
}

/**
 * 被保存失败拦下的切换动作：界面给「重试保存 / 放弃并切换 / 取消」，
 * 重试成功或用户明确放弃后再把它执行掉。
 */
private class BlockedSwitch(val label: String, val action: () -> Unit)

/**
 * 删除后的 5 秒撤销条：记住「删的是哪篇（用于文案） + 回收站凭据（用于移回）」。
 *
 * 做成一次性对象而不是只存 noteId：回收站文件名里带删除时刻，撤销必须把同一份文件
 * 挪回去（评审 D-15）。
 */
private class PendingTrashUndo(val summary: NoteSummary, val trashed: KnowledgeTrashedNote)

/** 空文档提示卡里的可点示例：标签 + 点一下填进正文的语法（评审 D-04）。 */
internal data class KnowledgeWritingExample(val label: String, val snippet: String)

/**
 * 空笔记时给初学者的三个起点：分别对应 `/` 命令、`[[` 概念标注、`。。。` AI 补全。
 *
 * 点一下不是「打开菜单」而是直接把语法填进正文——两种编辑器都走同一条 `onBodyChange`
 * （段落式编辑器会由页面把整篇正文重新灌回 WebView），桥接不用改（评审 D-04）。
 */
internal val knowledgeWritingExamples: List<KnowledgeWritingExample> = listOf(
    KnowledgeWritingExample(label = "＋ 小标题", snippet = "# 小标题\n"),
    KnowledgeWritingExample(label = "＋ 概念标注", snippet = "[[Transformer]]"),
    KnowledgeWritingExample(label = "＋ AI 补全", snippet = "。。。"),
)

/**
 * 一次写盘之后的统一收尾策略（纯函数，页面照它改状态）：
 *
 * - 成功：[clearFailure] 清掉失败条与被拦下的切换（否则文件已更新还挂红条、还被拦切换），
 *   并清理这篇笔记的旧恢复草稿；
 * - 失败：记下失败原因（[failure]），页面显示错误态并拦切换。
 */
internal data class SaveSettlement(
    val clearFailure: Boolean,
    val recoveryCleanupNoteId: String?,
    val failure: String?,
)

/** 由写盘结果算出要做的收尾；所有直接 `store.save` 的路径共用这一条判定。 */
internal fun settleSaveOutcome(success: Boolean, noteId: String?, failure: String? = null): SaveSettlement =
    if (success) {
        SaveSettlement(clearFailure = true, recoveryCleanupNoteId = noteId, failure = null)
    } else {
        SaveSettlement(clearFailure = false, recoveryCleanupNoteId = null, failure = failure ?: "保存失败")
    }

/**
 * 恢复草稿目录名：`notes/.recovery/`。
 *
 * 放在笔记目录**里面**是为了跟笔记一起备份/同步，而不是做成笔记：
 * [KnowledgeStore.noteFiles] 只扫 `notes/` 这一层的 `.md` 文件，子目录里的文件不会进
 * 列表、搜索、概念索引，所以这里写多少都不污染正常笔记（P1）。
 */
internal const val KNOWLEDGE_RECOVERY_DIR_NAME: String = ".recovery"

internal fun knowledgeRecoveryDir(notesDir: File): File =
    File(notesDir, KNOWLEDGE_RECOVERY_DIR_NAME)

/** 文件名里只留安全字符：noteId 本身受 [noteIdPattern] 约束，这里再兜一层防路径越界。 */
private fun knowledgeRecoverySafeId(noteId: String): String =
    noteId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "note" }

/** 恢复草稿文件名：`<noteId>-<yyyyMMdd_HHmmss>.md`；同一秒重复失败会另加序号。 */
internal fun knowledgeRecoveryFileName(noteId: String, atMs: Long, zone: ZoneId): String {
    val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
        .format(Instant.ofEpochMilli(atMs).atZone(zone))
    return knowledgeRecoverySafeId(noteId) + "-" + stamp + noteFileExtension
}

/** 从文件里读回来的一份恢复草稿。 */
internal data class KnowledgeRecoveryDraft(val note: KnowledgeNote, val file: File)

/**
 * 把没能写回正常笔记文件的编辑缓冲写成恢复草稿；返回落盘的文件，写不进去返回 null。
 *
 * 这是最后一层兜底，它自己失败也只能返回 null，不能再抛给调用方。
 * 内容就是完整笔记 Markdown（frontmatter 里有标题/时间，正文原样），用户可以直接
 * 改名复制回 `notes/<id>.md` 找回。
 */
internal fun writeKnowledgeRecoveryDraft(notesDir: File, note: KnowledgeNote, zone: ZoneId): File? {
    val dir = knowledgeRecoveryDir(notesDir)
    if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return null
    return runCatching {
        val baseName = knowledgeRecoveryFileName(note.id, note.updatedAt, zone).removeSuffix(noteFileExtension)
        var target = File(dir, baseName + noteFileExtension)
        var suffix = 2
        while (target.exists()) {
            target = File(dir, baseName + "-" + suffix + noteFileExtension)
            suffix++
        }
        target.writeText(formatNoteMarkdown(note, zone), Charsets.UTF_8)
        target
    }.getOrNull()
}

/** 某篇笔记的全部恢复草稿，最新的在前（别的笔记的不动）。 */
internal fun knowledgeRecoveryDrafts(notesDir: File, noteId: String): List<File> {
    val dir = knowledgeRecoveryDir(notesDir)
    if (!dir.isDirectory) return emptyList()
    // 按整份文件名匹配：只靠前缀会把 id 是「n_a」的草稿和「n_a-x」的草稿混在一起。
    val namePattern = Regex(
        "^" + Regex.escape(knowledgeRecoverySafeId(noteId)) + "-\\d{8}_\\d{6}(-\\d+)?\\" + noteFileExtension + "$",
    )
    return runCatching {
        dir.listFiles { file -> file.isFile && namePattern.matches(file.name) }
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .orEmpty()
    }.getOrDefault(emptyList())
}

/** 保存成功后清理这篇笔记的旧恢复草稿；返回删掉的个数。 */
internal fun cleanupKnowledgeRecoveryDrafts(notesDir: File, noteId: String): Int =
    knowledgeRecoveryDrafts(notesDir, noteId).count { runCatching { it.delete() }.getOrDefault(false) }

/** 读回最新一份恢复草稿（标题 + 正文）；没有 / 读坏返回 null。 */
internal fun readLatestKnowledgeRecoveryDraft(
    notesDir: File,
    noteId: String,
    zone: ZoneId,
): KnowledgeRecoveryDraft? = knowledgeRecoveryDrafts(notesDir, noteId).firstOrNull()?.let { file ->
    runCatching {
        val fallback = file.lastModified().takeIf { it > 0L } ?: 0L
        val note = parseNoteMarkdown(noteId, file.readText(Charsets.UTF_8), zone, fallback)
        KnowledgeRecoveryDraft(note, file)
    }.getOrNull()
}

/** 恢复草稿是用户资产：写 `<home>/app.log` 一行，日志本身失败不能影响主流程。 */
internal fun appendKnowledgeRecoveryLog(home: File, line: String) {
    runCatching {
        File(home, "app.log").appendText(
            "[" + Instant.now() + "] " + line + "\n",
            Charsets.UTF_8,
        )
    }
}

/** 页签的中文名：保存失败条与拦截文案要用。 */
private fun knowledgeTabLabel(tab: KnowledgeTab): String =
    if (tab == KnowledgeTab.Notes) "笔记" else "网络"

/**
 * 知识库页：左栏「笔记 / 概念 / 搜索结果」，右栏「笔记编辑器或概念详情」。
 *
 * 三块东西的关系（讨论稿 `docs/knowledge-base-draft.md` §2–§4）：
 *
 * - 笔记：`<home>/knowledge/notes/<id>.md`，frontmatter 里记 `concepts:`；
 * - 概念：索引每次从笔记现算，点亮 = 至少一篇笔记的 frontmatter 提到它；
 *    「熄灭」就是从所有笔记里删掉这条引用（本轮从当前笔记删）；
 * - 抽取：2026-11-16 起和保存脱钩——只有用户点页头「AI 整理」才让模型补一轮概念与空位
 *    （只建议、默认点亮、可删），失败不影响保存；没配模型就跳过，用户也可以手动添加。
 */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun KnowledgeScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    // 计划页「计划文档」跳过来时，知识库整页让给只读的计划文档。
    runtime.planDocBrowseId?.let { planId ->
        PlanDocPage(runtime, planId, { runtime.closePlanDocs() }, runtime.planDocBrowseWeek)
        return
    }
    // 「计划文档」分类：计划与草稿都能在知识库左栏直接只读打开（原来只能从计划页跳进来）。
    // planAll 平时由计划页维护，直接从导航进知识库时可能还是空的，补一次即可，别每次强制刷新焦点。
    LaunchedEffect(Unit) { if (runtime.planAll.isEmpty()) runtime.refreshPlan() }
    val planDocPlans = runtime.planAll
    // 草稿标题用文档第一个一级标题（计划工作流第一步只写了总计划，还没有计划标题可用）。
    // 只在进入页面 / 计划列表变化时读一遍文件：笔记正文每敲一个字都会重组，别把文件 IO 放进重组路径。
    val planDocDrafts = remember(planDocPlans) {
        runCatching {
            runtime.planDocStore.draftIds().map { draftId ->
                val firstHeading = runtime.planDocStore.readDraft(draftId)
                    ?.lineSequence()
                    ?.map { it.trim() }
                    ?.firstOrNull { it.startsWith("# ") }
                    ?.removePrefix("# ")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                PlanDocListEntry(draftId, firstHeading ?: ("总计划草稿 · " + draftId.take(8)))
            }
        }.getOrDefault(emptyList())
    }
    val tokens = LocalTrellisTokens.current
    val store = runtime.knowledgeStore
    val metaStore = remember(runtime) { ConceptMetaStore(runtime.home) }
    val clock = runtime.clock
    // 页面根保持一个兜底焦点，键盘事件才有接收者；编辑器组成后再把焦点交给它。
    val pageFocus = remember { FocusRequester() }
    // 标题输入框的焦点（评审 D-31：点目录里的文档标题，焦点回到标题）。
    val titleFocus = remember { FocusRequester() }
    // 中窗及以下：右栏（本篇概念 + 目录）默认收成 36dp 窄边，别把编辑区挤成一条缝。
    // 用户点窄边的箭头仍可强行展开——展开时按 240dp 给，不按他之前拖的宽度硬撑。
    val windowWidth = currentWindowWidth()
    val narrowRail = windowWidth < TrellisBreakpoints.medium.dp
    var railOverride by remember { mutableStateOf(false) }
    // 「目录」是否真的展开：窄窗默认收成 36dp 窄边，只有窗口够宽或用户点过展开（railOverride）
    // 才显示右栏。页头 chip 的高亮与点击都用这一份判定——以前 chip 读的是 visible、
    // 右栏读的是这个表达式，窄窗下就会出现「chip 亮了、右栏没展开」的假状态（评审 D-09）。
    val showSidebar = MarkdownSidebarState.visible && (!narrowRail || railOverride)
    // 编辑器形态提前算：页头「格式」面板的能力判定与正文排版用的是同一份解析结果
    // （平台在 JavaFX 起不来时还会回退单文本，真正的能力由编辑器自己的 SideEffect 纠正）。
    val webviewActive = resolvePlatformEditorMode(runtime.uiPrefs.editorMode) == MARKDOWN_EDITOR_WEBVIEW
    // 页面级提示条（保存/导入/删除等结果）：放在格式面板的切换回调之前，回调要用到它。
    var message by remember { mutableStateOf<String?>(null) }
    // 提示条上的可选动作（评审 D-23：导入/导出成功后「在文件夹中显示」）。
    // 和 message 绑定：换了一条提示，旧动作自动失效（见下面的 LaunchedEffect）。
    var noticeAction by remember { mutableStateOf<KnowledgeNoticeAction?>(null) }
    // 编辑卡右上角的工具栏：默认收成「≡」，悬停/点开才铺开。
    var noteToolbarPinned by remember { mutableStateOf(false) }
    // 页头「格式」面板的命令通道（评审 D-07/D-13）：面板点命令 → 编辑器在光标处执行。
    // 段落式（WebView）没有「从宿主插入」的桥，先声明不支持，挂上单文本编辑器后由它改成 true。
    val formatBridge = remember(webviewActive) {
        MarkdownFormatBridge().also { it.supportsFormatting = !webviewActive }
    }
    // 评审 D-06：`。。。` AI 补全只有单文本编辑器有；段落式里给「切到单文本」的诚实出口，
    // 走 runtime 的编辑器切换（写 ui.json，和设置页同一个入口），不假装支持。
    // `TRELLIS_EDITOR` 强制钉死编辑器时不显示这个按钮——那种模式下切了也不生效。
    formatBridge.onSwitchToCompose = if (
        resolvePlatformEditorMode(MARKDOWN_EDITOR_COMPOSE) == MARKDOWN_EDITOR_COMPOSE
    ) {
        {
            runtime.updateEditorMode(MARKDOWN_EDITOR_COMPOSE)
            message = "已切到单文本编辑器，行尾 。。。 的 AI 补全可用"
        }
    } else {
        null
    }

    var notes by remember { mutableStateOf(store.list()) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf<KnowledgeNote?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }
    var savedAtMs by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    // 搜索防抖后的关键词（评审 D-33）：输入框里的字立刻显示，真正读文件/建索引等停手 250ms。
    var debouncedQuery by remember { mutableStateOf("") }
    // 搜索结果放进 state、在协程里算（评审 D-33）：以前每个键都同步重读全部笔记文件。
    var searchHits by remember { mutableStateOf<SearchHits?>(null) }
    var deleteTarget by remember { mutableStateOf<NoteSummary?>(null) }
    // 删除后的撤销窗口（5 秒内可见）：撤销把回收站里的文件移回 notes/（评审 D-15）。
    var pendingTrashUndo by remember { mutableStateOf<PendingTrashUndo?>(null) }
    // 保存失败的可见状态：非空 = 内存缓冲还没落盘，状态条显示错误色并给「重试保存」。
    var saveFailure by remember { mutableStateOf<String?>(null) }
    // 被保存失败拦下的切换动作：等用户选「重试保存」或「放弃并切换」后再执行。
    var blockedSwitch by remember { mutableStateOf<BlockedSwitch?>(null) }
    // 两个视图页签：笔记 / 网络（v1.3 起「概念」并入网络）。放页内对象，切导航页回来还停在原 tab。
    var tab by remember { mutableStateOf(KnowledgeGraphViewState.tab) }
    var revealRange by remember { mutableStateOf<TextRange?>(null) }
    var revealToken by remember { mutableStateOf(0) }
    var shortcutsOpen by remember { mutableStateOf(false) }
    // 页头「格式」面板是否展开（评审 D-07）：常驻入口，展开的是同一份命令表。
    var formatOpen by remember { mutableStateOf(false) }
    // 状态条的相对时间要跟着走（评审 D-24）：每 30 秒刷一次「现在」，否则「刚刚」会一直挂着。
    var statusNowMs by remember { mutableStateOf(clock.nowMs()) }
    // 页头禁用 chip 的悬停说明（评审 D-25）。
    var headerHint by remember { mutableStateOf<String?>(null) }
    // 布局：左右两栏都能收起（宽度不记忆，每次进页面先都展开；目录宽度例外，见 MarkdownSidebarState）。
    var leftCollapsed by remember { mutableStateOf(false) }
    var collapsedOutline by remember { mutableStateOf(emptySet<Int>()) }
    var pendingReveal by remember { mutableStateOf<PendingReveal?>(null) }
    var extracting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var aiJob by remember { mutableStateOf<Job?>(null) }
    // 每篇笔记「上次交给 AI 时的正文基准」：比较时忽略 AI 标记/AI 补全/`:::ai` 块
    // （见 bodyForAiComparison），所以删标记、AI 补全本身都不算修过正文。
    val aiBaselines = remember { mutableStateMapOf<String, String>() }

    val concepts = remember(notes, loaded) { store.conceptIndex() }
    val outlineItems = remember(body) { parseOutline(body) }

    /** 目录「全部收起」要收的节点：所有带子标题的标题 offset。 */
    fun parentOffsets(items: List<OutlineItem>): List<Int> = items.flatMap { item ->
        if (item.children.isEmpty()) emptyList() else listOf(item.offset) + parentOffsets(item.children)
    }

    /** 概念库的身份表（规范名 + 别名）+ 索引里已有的概念：正文标注靠它解析成规范名。 */
    fun currentIdentities(): List<ConceptIdentity> {
        val known = LinkedHashMap<String, ConceptIdentity>()
        // 空白变体（「Matryoshka 表示学习 / Matryoshka表示学习」）算同一个身份。
        for (identity in metaStore.identities()) {
            if (isAcceptableConceptName(identity.name)) known.putIfAbsent(conceptIdentityKey(identity.name), identity)
        }
        for (summary in concepts) {
            if (isAcceptableConceptName(summary.name)) known.putIfAbsent(conceptIdentityKey(summary.name), ConceptIdentity(summary.name))
        }
        return known.values.toList()
    }

    // 概念详情 / 搜索要认识别名，所以身份表算在前面（概念库 + 索引现算）。
    val identities = remember(notes, loaded) { currentIdentities() }
    // 评审 D-33：搜索加 200–300ms 防抖 + 不在组合线程里读盘。
    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(KNOWLEDGE_SEARCH_DEBOUNCE_MS)
            debouncedQuery = query
        }
    }
    LaunchedEffect(debouncedQuery, identities, notes) {
        val keyword = debouncedQuery.trim()
        searchHits = if (keyword.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) { store.search(keyword, identities = identities) }
        }
    }

    /** 正文里要高亮的名字：只取「本文概念」+ 它们的别名（见 [highlightNamesForNote]）。 */
    fun conceptHighlightNames(): List<String> =
        highlightNamesForNote(loaded?.concepts.orEmpty(), currentIdentities())

    /** 用当前编辑缓冲构造要写盘的笔记（按正文重算概念归属）；调用方保证 [loaded] 非空。 */
    fun editedNote(note: KnowledgeNote): KnowledgeNote =
        synchronizeConceptMembership(
            note.copy(title = title, body = body, updatedAt = clock.nowMs()),
            currentIdentities(),
        )

    /**
     * 写盘收尾的唯一入口（P2）：所有直接 `store.save` 的路径都走它。
     *
     * 成功就不再挂红条、不再拦切换，并清理这篇笔记的旧恢复草稿；
     * 失败就记下失败态，等用户重试或明确放弃。
     */
    fun applySaveSettlement(settlement: SaveSettlement) {
        if (settlement.clearFailure) {
            saveFailure = null
            blockedSwitch = null
            // 上一帧若还是同一句保存失败，任务已完成就清掉；别的提示（导出/导入结果）不动。
            if (message?.startsWith("保存失败") == true) message = null
        }
        settlement.recoveryCleanupNoteId?.let { cleanupKnowledgeRecoveryDrafts(store.notesDir, it) }
        settlement.failure?.let { saveFailure = it }
    }

    fun settleWriteSuccess(noteId: String?) {
        applySaveSettlement(settleSaveOutcome(success = true, noteId = noteId))
    }

    fun settleWriteFailure(error: String) {
        applySaveSettlement(settleSaveOutcome(success = false, noteId = null, failure = error))
    }

    /**
     * 把当前编辑缓冲落盘，返回保存结果；调用方据此决定提示与能否切换。
     *
     * 失败时**不动** [loaded]/[title]/[body]：内存缓冲原样保留，只记 [saveFailure]，
     * 状态条显示错误色；切换笔记 / 新建 / 切 tab 会先被 [guardSwitch] 拦下（评审 D-02/D-03）。
     */
    fun persistNow(): SaveOutcome {
        val note = loaded ?: return SaveOutcome.NothingToSave
        val id = selectedId ?: return SaveOutcome.NothingToSave
        if (note.title == title && note.body == body) {
            // 缓冲和文件一致：挂着的失败状态已经不影响数据，顺手清掉；被拦下的切换也一并作废。
            settleWriteSuccess(id)
            return SaveOutcome.Unchanged
        }
        val updated = editedNote(note)
        if (!store.save(updated)) {
            val error = "保存失败：写不进 " + store.notesDir.absolutePath
            settleWriteFailure(error)
            return SaveOutcome.Failed(error)
        }
        loaded = updated
        savedAtMs = updated.updatedAt
        // 存成了就没有「待切换」要拦了；失败条随之收起（用户重新点一次目标即可）。
        settleWriteSuccess(id)
        notes = store.list()
        runtime.knowledgeNoteId = id
        return SaveOutcome.Saved(updated.updatedAt)
    }

    /**
     * 离开组合时兜底：保存失败不能静默丢缓冲（P1）。
     *
     * 失败判定与 [persistNow] 完全一致；真写不进去时把标题 + 正文 + 时间写成恢复草稿
     * （`notes/.recovery/<noteId>-<时间>.md`，不进正常列表/搜索/概念索引），并在 app.log
     * 记一行——最坏情况下用户也能从文件里把内容找回来。返回是否已落盘（或本来就不需要写）。
     */
    fun saveCurrent(): Boolean {
        val outcome = persistNow()
        if (outcome !is SaveOutcome.Failed) return true
        val note = loaded ?: return false
        val id = selectedId ?: return false
        val draft = writeKnowledgeRecoveryDraft(store.notesDir, editedNote(note), clock.zone)
        appendKnowledgeRecoveryLog(
            runtime.home,
            if (draft != null) {
                "知识库保存失败（" + outcome.error + "），已写恢复草稿：" + draft.absolutePath +
                    "；原笔记 " + id
            } else {
                "知识库保存失败（" + outcome.error + "），恢复草稿也写不进 " +
                    store.notesDir.absolutePath + "；未保存内容（笔记 " + id + "）已丢"
            },
        )
        return false
    }

    /** Ctrl/Cmd+S：「已保存」只在成功时写，失败保留错误状态让用户看见并重试（评审 D-02）。 */
    fun saveFromShortcut() {
        val outcome = persistNow()
        saveShortcutMessage(outcome)?.let { message = it }
    }

    /**
     * 切换闸门：先落盘（有需要的话）；失败就记下 [action] 并返回 false，
     * 界面弹出「重试保存 / 放弃并切换」，不静默丢字（评审 D-03）。
     */
    fun guardSwitch(label: String, action: () -> Unit = {}): Boolean {
        persistNow()
        if (requiresSaveResolution(saveFailure)) {
            blockedSwitch = BlockedSwitch(label, action)
            return false
        }
        return true
    }

    /** 真正切视图页签（不含保存判定）；清掉上一页的提示。 */
    fun applyTabSwitch(next: KnowledgeTab) {
        tab = next
        KnowledgeGraphViewState.tab = next
        message = null
    }

    /** 把编辑缓冲退回文件里的版本；只在用户明确选「放弃并切换」时调用。 */
    fun discardUnsavedEdits() {
        val note = loaded ?: return
        title = note.title
        body = note.body
        revision++
        saveFailure = null
        // 用户明确放弃这次修改：恢复草稿也不该在下次打开时复活，一起清掉。
        cleanupKnowledgeRecoveryDrafts(store.notesDir, note.id)
    }

    /** 失败条上的「重试保存」：成功就继续刚才被拦下的切换，仍失败就继续拦着。 */
    fun retryBlockedSave() {
        val blocked = blockedSwitch
        val outcome = persistNow()
        if (outcome is SaveOutcome.Failed) return
        blockedSwitch = null
        if (blocked != null) {
            blocked.action()
        } else {
            message = "已保存"
        }
    }

    /** 失败条上的「放弃并切换」：明确丢掉内存里的修改，再执行被拦下的动作。 */
    fun discardAndContinue() {
        val blocked = blockedSwitch ?: return
        discardUnsavedEdits()
        blockedSwitch = null
        blocked.action()
        message = "已放弃未保存的修改"
    }

    /** 切换视图页签：离开笔记时先落盘；保存失败就拦下，等用户选重试/放弃。 */
    fun switchTab(next: KnowledgeTab) {
        if (tab == next) return
        val apply = { applyTabSwitch(next) }
        if (tab == KnowledgeTab.Notes && !guardSwitch("切换到" + knowledgeTabLabel(next) + "视图", apply)) return
        apply()
    }

    /**
     * 导出当前笔记为独立 Markdown 文件（去掉 frontmatter 与 AI 标记）。
     *
     * 用编辑缓冲而不是文件里的旧内容：自动保存有 600ms 延迟，导出时看到什么就导出什么。
     */
    fun exportCurrentNote() {
        val base = loaded ?: return
        val snapshot = base.copy(title = title, body = body)
        val target = try {
            chooseMarkdownExportFile(markdownExportFileName(snapshot.title))
        } catch (error: Throwable) {
            message = "导出失败：打不开保存面板（" + (error.message ?: "未知错误") + "）"
            return
        } ?: return
        try {
            writeMarkdownExport(snapshot, target)
            // 评审 D-23：成功要说清落到哪个文件，并给「在文件夹中显示」；不再只报文件名。
            val text = "已导出 Markdown：" + target.absolutePath
            message = text
            noticeAction = KnowledgeNoticeAction(text, "在文件夹中显示") {
                HostPlatform.openFolder(target.parentFile ?: store.notesDir)
            }
        } catch (error: Throwable) {
            message = "导出失败：" + (error.message ?: "写不进 " + target.absolutePath)
        }
    }



    /**
     * 用户点页头「AI 整理」时整理这一篇：抽概念 + 补空位（保存仍然自动，互不触发）。
     *
     * 真正的业务副作用在共享的 [organizeKnowledgeNote] 里；这里只负责页面状态：
     * 取消上一轮、同步编辑缓冲、把结果消息显示出来。
     */
    fun organizeNote(id: String, force: Boolean = false) {
        val note = store.read(id) ?: return
        if (note.body.isBlank()) return
        val slots = findAiFillSlots(note.body)
        // force = 用户点了「AI 整理」：不再等「正文真的变过」，也不因正文短就跳过。
        if (!force && note.body.length < 40 && slots.isEmpty()) return
        if (!force && bodyForAiComparison(note.body) == aiBaselines[id]) return
        val client = runtime.llmClientOrNull()
        if (client == null) {
            message = if (force) {
                "AI 没配置：先在设置里导入模型，才能整理概念与建图建议"
            } else if (slots.isNotEmpty()) {
                "AI 没配置：补全空位需要先在设置里导入模型"
            } else {
                null
            }
            return
        }
        // 同一篇的整理请求后到先得：新请求取消旧的，避免两轮结果互相盖。
        aiJob?.cancel()
        aiJob = scope.launch {
            extracting = true
            try {
                val result = organizeKnowledgeNote(
                    runtime = runtime,
                    store = store,
                    metaStore = metaStore,
                    id = id,
                    client = client,
                )
                if (result.message.isNotBlank()) message = result.message
                // AI 整理内部自己 store.save：写盘结果也要走统一收口（P2）。
                // 失败挂红条并拦切换；成功清掉上一轮的失败态与旧恢复草稿。
                if (result.message.startsWith("保存失败")) {
                    settleWriteFailure(result.message)
                } else if (result.changed) {
                    settleWriteSuccess(id)
                }
                val latest = result.note ?: store.read(id) ?: return@launch
                aiBaselines[id] = bodyForAiComparison(latest.body)
                if (!result.changed) return@launch
                notes = store.list()
                if (selectedId == id) {
                    loaded = latest
                    savedAtMs = latest.updatedAt
                    runtime.knowledgeNoteId = id
                    // 正文补全只在用户没接着改的时候同步回编辑缓冲，避免盖掉刚打的字。
                    if (body == note.body) {
                        body = latest.body
                        revision++
                    }
                }
            } finally {
                extracting = false
            }
        }
    }

    /**
     * 编辑器里的「AI 补全」：只补光标所在的那一行。
     *
     * 上下文规则（用户定的）：该行所在段落 + 前后各两段 + 该行之前的直系标题链；
     * 整行只有 `。。。`、没有标签时，退化成用整篇正文当上下文。
     *
     * 补全成功后立刻写盘并同步 [loaded]/[notes]/[savedAtMs]/[aiBaselines]：
     * 否则下一次失焦整理会拿旧基线判断，把刚补的内容当成「正文变了」再整理一遍。
     *
     * @return 补全后的整篇正文（由编辑器落回自己的缓冲）；失败返回 null，并写 [message]。
     */
    suspend fun fillSingleSlot(draft: String, lineIndex: Int): String? {
        val id = selectedId ?: loaded?.id
        if (id == null) {
            message = "AI 补全失败：先选中一篇笔记"
            return null
        }
        val slot = findAiFillSlotAt(draft, lineIndex)
        if (slot == null) {
            message = "AI 补全失败：这一行已经不是空位了"
            return null
        }
        // 点击按钮本身可能让正文失焦、触发一次整篇整理；两边同时落盘会互相覆盖，先停掉整理。
        aiJob?.cancel()
        aiJob = null
        extracting = false
        val client = runtime.llmClientOrNull()
        if (client == null) {
            message = "AI 没配置：补全空位需要先在设置里导入模型"
            return null
        }
        val lineText = draft.replace("\r\n", "\n").split('\n').getOrNull(lineIndex)?.trimEnd().orEmpty()
        val messages = buildSingleSlotFillMessages(
            title = title.ifBlank { slot.lineText },
            headingChain = headingChainBefore(draft, lineIndex),
            context = if (slot.label.isEmpty()) draft else aiFillContextAround(draft, lineIndex),
            lineText = lineText,
            label = slot.label,
        )
        val raw = try {
            // 补全要的是一句人话，不能走 complete() 的 JSON mode（会被包成 {"content": "..."}）。
            withTimeoutOrNull(AI_FILL_TIMEOUT_MS) { client.completeText(messages) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            null
        }
        val text = raw?.let(::normalizeAiFillText).orEmpty()
        if (text.isEmpty()) {
            message = "AI 补全失败：这次没补上，可以再试一次"
            return null
        }
        // 等模型期间用户又改了正文：以他现在的文本为准，别拿旧草稿覆盖新内容。
        if (body != draft) {
            message = "AI 补全失败：等模型时正文又改了，可以再试一次"
            return null
        }
        val filled = applyAiFills(draft, mapOf(slot.id to text))
        if (filled.applied.isEmpty()) {
            message = "AI 补全失败：空位已经不在了"
            return null
        }
        val base = store.read(id) ?: loaded ?: return null
        // 以编辑缓冲为准：等模型期间用户可能又改了别的行，补全只动这一行。
        val next = synchronizeConceptMembership(
            base.copy(title = title, body = filled.body, updatedAt = clock.nowMs()),
            currentIdentities(),
        )
        if (!store.save(next)) {
            val error = "保存失败：写不进 " + store.notesDir.absolutePath
            // 补全后的正文没落盘：和普通保存失败一样挂红条、拦切换，别让文件已更新/未更新的状态说不清（P2）。
            settleWriteFailure(error)
            message = "AI 补全失败：保存失败，写不进 " + store.notesDir.absolutePath
            return null
        }
        // 这条路径是直接 store.save：成功也要收口，否则红条和拦截会残留（P2）。
        settleWriteSuccess(id)
        notes = store.list()
        aiBaselines[id] = bodyForAiComparison(next.body)
        if (selectedId == id && loaded?.id == id) {
            loaded = next
            savedAtMs = next.updatedAt
            body = filled.body
            revision++
        }
        runtime.knowledgeNoteId = id
        message = null
        return filled.body
    }

    fun createNote() {
        // 先过保存闸门：保存失败时不新建，避免当前缓冲被静默丢掉（评审 D-03）。
        val create = {
            val note = store.create()
            notes = store.list()
            selectedId = note.id
            message = null
        }
        if (guardSwitch("新建笔记", create)) create()
    }

    /**
     * 从外部 Markdown 文件导入笔记：先弹系统面板选文件，再交给 [KnowledgeStore.importNotes]。
     *
     * 导入是批操作：一篇坏文件只跳过它自己；成功后选中第一篇，用户能立刻看到结果。
     */
    fun importNotes() {
        val files = runCatching { chooseImportMarkdownFiles() }.getOrElse { error ->
            message = "导入失败：打不开文件面板（" + (error.message ?: "未知错误") + "）"
            return
        }
        if (files.isEmpty()) return
        val imported = runCatching { store.importNotes(files) }.getOrElse { error ->
            message = "导入失败：读不进文件（" + (error.message ?: "未知错误") + "）"
            return
        }
        if (imported.isEmpty()) {
            message = "导入失败：没有读到可用的 Markdown 文件"
            return
        }
        val first = imported.first()
        notes = store.list()
        // 评审 D-23：成功提示带上落到哪个目录，并能一键在文件夹里看到（和导出成对）。
        val messageText = if (imported.size == 1) {
            "已导入「" + displayTitle(first.title) + "」→ " + store.notesDir.absolutePath
        } else {
            "已导入 " + imported.size + " 篇笔记 → " + store.notesDir.absolutePath
        }
        // 选中导入的第一篇也要过保存闸门：当前缓冲没存成时不静默切走（评审 D-03）。
        val selectImported = { selectedId = first.id }
        if (guardSwitch("切换到「" + displayTitle(first.title) + "」", selectImported)) {
            selectImported()
            message = messageText
            noticeAction = KnowledgeNoticeAction(messageText, "在文件夹中显示") {
                HostPlatform.openFolder(store.notesDir)
            }
        }
    }

    fun selectNote(id: String) {
        if (id == selectedId) return
        // 切笔记清空上一轮的提示条（评审 D-26）：提示说的是上一篇的事，跟着跑到下一篇会误导。
        message = null
        // 切笔记前先落盘：失败就拦下并给「重试保存 / 放弃并切换」，不静默丢缓冲（评审 D-03）。
        val select = { selectedId = id }
        val label = "切换到「" + displayTitle(notes.firstOrNull { it.id == id }?.title ?: "") + "」"
        if (guardSwitch(label, select)) select()
    }

    /**
     * 打开并定位某篇笔记（网络图点节点、计划页「来自笔记」、搜索结果都走这里）。
     *
     * 同样先过保存闸门：保存失败时不切走，等用户选重试或放弃。
     */
    fun openNote(noteId: String, start: Int = -1, end: Int = -1) {
        // 和 selectNote 一样：换了笔记就清掉上一篇的提示条（评审 D-26）。
        if (noteId != selectedId) message = null
        val open = {
            applyTabSwitch(KnowledgeTab.Notes)
            selectedId = noteId
            if (start >= 0) pendingReveal = PendingReveal(noteId, start, end)
        }
        val label = "切换到「" + displayTitle(notes.firstOrNull { it.id == noteId }?.title ?: "") + "」"
        if (guardSwitch(label, open)) open()
    }

    /**
     * 删除笔记 = 软删除到 `knowledge/.trash/`，并给 5 秒撤销窗口（评审 D-15）。
     *
     * 回收站里的文件不参与列表/搜索/概念索引；7 天后由 [KnowledgeStore.cleanupTrash]
     * 在启动或列表刷新时清掉。这里仍保留「删的是当前打开的那篇就清空编辑缓冲」的行为。
     */
    fun deleteNote(target: NoteSummary) {
        val trashed = store.trashNote(target.id)
        if (trashed == null) {
            message = "删除失败：文件移不进回收站（可能被别的程序占用）"
            return
        }
        // 笔记都删了，它的恢复草稿也没有再载入的意义，一起清掉。
        cleanupKnowledgeRecoveryDrafts(store.notesDir, target.id)
        notes = store.list()
        // 不再用 message 播报删除：改成带上「撤销」的动作条，5 秒后自动收起。
        message = null
        pendingTrashUndo = PendingTrashUndo(target, trashed)
        if (target.id == selectedId) {
            // 用户明确删了这篇：内存里未保存的修改随文件一起放弃，失败条也一起收掉。
            loaded = null
            savedAtMs = null
            title = ""
            body = ""
            saveFailure = null
            blockedSwitch = null
            selectedId = notes.firstOrNull()?.id
        }
    }

    /** 撤销条「撤销」：把回收站文件移回 notes/，并重新选中它（评审 D-15）。 */
    fun undoDelete() {
        val pending = pendingTrashUndo ?: return
        pendingTrashUndo = null
        if (!store.restoreFromTrash(pending.trashed)) {
            message = "撤销失败：回收站里的文件移不回来（可能已被清理或原位置已有同名文件）"
            return
        }
        notes = store.list()
        message = "已撤销删除「" + displayTitle(pending.summary.title) + "」"
        // 切回被恢复的笔记也走保存闸门：当前若正有没落盘的缓冲，不能静默丢掉（评审 D-03）。
        val selectRestored = { selectedId = pending.trashed.noteId }
        if (guardSwitch("切换到「" + displayTitle(pending.summary.title) + "」", selectRestored)) {
            selectRestored()
        }
    }

    /**
     * 打开一个概念：切到「网络」并选中/居中那个节点（v1.3 起概念详情只在网络浮窗里看）。
     */
    fun openConcept(name: String) {
        val display = concepts.firstOrNull { conceptKey(it.name) == conceptKey(name) }?.name
            ?: normalizeConceptName(name)
        val key = conceptIdentityKey(display)
        KnowledgeGraphViewState.selectedKey = key
        KnowledgeGraphViewState.pendingCenterKey = key
        KnowledgeGraphViewState.suggestionsOpen = false
        switchTab(KnowledgeTab.Graph)
        message = null
    }

    /**
     * 人工标注概念：在正文里插 `[[原文=>概念名]]`（原文不在正文里就追加到文末）。
     *
     * 归属不在这里直接写 frontmatter——保存时统一按正文标记重算，
     * 所以人工和 AI 走的是同一条路（见 [synchronizeConceptMembership]）。
     */
    fun addConcept(name: String) {
        val note = loaded ?: return
        if (!isAcceptableConceptName(name)) {
            message = "「" + name + "」太短或太泛，不作为概念（至少 2 个字；英文缩写至少 3 个字母）"
            return
        }
        val canonical = resolveConceptName(name, currentIdentities())
        if (canonical.isEmpty()) return
        val nextBody = addConceptAnnotation(body, canonical, currentIdentities())
        if (nextBody == body) {
            persistNow()
            val pinned = loaded?.concepts?.any { conceptKey(it) == conceptKey(canonical) } == true
            message = if (pinned) {
                "「" + canonical + "」已经在概念里了"
            } else {
                "「" + canonical + "」已在概念库里，但正文里没有这个词；先把它写进正文再标注"
            }
            return
        }
        metaStore.ensureConcepts(listOf(canonical))
        body = nextBody
        revision++
        aiBaselines[note.id] = bodyForAiComparison(nextBody)
        // 保存失败时不要用「已标注」把错误盖掉：失败条与重试按钮还在等用户。
        if (persistNow() !is SaveOutcome.Failed) {
            message = "已标注「" + canonical + "」（正文里插入了 [[…]] 标记）"
        }
    }

    /** 右栏「已移除（仅本篇）」里点 ↩：重新在正文里插一处标注（墓碑由同步函数自动清掉）。 */
    fun restoreConcept(name: String) {
        addConcept(name)
        if (saveFailure == null) message = "已恢复「" + name + "」的标注"
    }

    /** 右栏 ×：把正文里这个概念的标记降级成纯文本 → 进「已移除（仅本篇）」（墓碑，可恢复；不删概念库）。 */
    fun removeConcept(name: String) {
        val note = loaded ?: return
        val key = conceptIdentityKey(name)
        val nextBody = stripConceptAnnotations(body, name, currentIdentities())
        if (nextBody == body) {
            message = "「" + name + "」正文里没有标记，无法删除标注"
            return
        }
        // 这里手动把概念写进墓碑：删掉的若是最后一个标记，正文已经没有 `[[…]]`，
        // 只靠同步函数会被「老笔记不做迁移」的分支当成旧数据保留下来。
        val canonical = resolveConceptName(name, currentIdentities()).ifBlank { name }
        val seeded = note.copy(
            title = title,
            body = nextBody,
            updatedAt = clock.nowMs(),
            concepts = note.concepts.filterNot { conceptIdentityKey(it) == key },
            removedConcepts = (note.removedConcepts + canonical).distinctBy(::conceptIdentityKey),
        )
        if (!store.save(seeded)) {
            val error = "保存失败：写不进 " + store.notesDir.absolutePath
            // 直接 store.save 失败：记下失败态（红条 + 拦切换），别留下「文件没改但界面当成功」的假象（P2）。
            settleWriteFailure(error)
            message = error
            return
        }
        // 直接 store.save 成功：统一收口清失败态与旧恢复草稿（P2）。
        settleWriteSuccess(note.id)
        body = nextBody
        revision++
        loaded = seeded
        savedAtMs = seeded.updatedAt
        notes = store.list()
        aiBaselines[note.id] = bodyForAiComparison(nextBody)
        // 评审 D-16：这里是「从本篇移除标注」，概念库不受影响——文案必须诚实。
        message = "已从本篇移除「" + name + "」的标注（原文保留，概念库不受影响；可在「已移除（仅本篇）」里恢复）"
    }

    /**
     * 搜索结果里点一篇笔记：切到这篇；正文里命中就选中命中处并滚动过去（标题命中只打开）。
     *
     * 复用「定位」管线：设 pendingReveal，等笔记载入后交给编辑器。
     */
    fun openSearchHit(hit: NoteSearchHit) {
        // 切笔记 + 定位都走 openNote：保存失败时统一被拦下（评审 D-03）。
        openNote(hit.summary.id, hit.start, hit.end)
    }

    // 进页面：接回上次那篇（AppRuntime 记着），没有就选最近更新的。
    // 焦点请求要等布局跑完，否则焦点节点还没挂上（见 MarkdownEditor.requestFocusWhenReady）。
    LaunchedEffect(Unit) {
        pageFocus.requestFocusWhenReady()
        selectedId = runtime.knowledgeNoteId?.takeIf { store.exists(it) } ?: notes.firstOrNull()?.id
    }

    // 别的页（计划页「AI 自动完成」）请求打开某篇笔记并选中证据片段。
    LaunchedEffect(runtime.pendingKnowledgeReveal, notes) {
        val target = runtime.pendingKnowledgeReveal ?: return@LaunchedEffect
        runtime.pendingKnowledgeReveal = null
        // 走 openNote：当前缓冲没存成时先拦下，别静默丢掉再跳走（评审 D-03）。
        openNote(target.noteId, target.start, target.end)
    }

    // 切换选中：从文件载入。读不到（被外部删了）就退到下一篇。
    LaunchedEffect(selectedId) {
        val id = selectedId
        if (id == null) {
            loaded = null
            title = ""
            body = ""
            savedAtMs = null
            revision = 0
            return@LaunchedEffect
        }
        val raw = store.read(id)
        if (raw == null) {
            message = "这篇笔记的文件不见了：" + id
            selectedId = notes.firstOrNull { it.id != id }?.id
            return@LaunchedEffect
        }
        // 打开时按正文重算一次「本文概念」缓存：老文件里可能留着早期 WebView 保存 bug
        // 转义过的 `\[\[…\]\]`，或 frontmatter 与正文对不上。不清算的话用户会看到
        // 「明明标了却还是 0 个概念 / 概念全进了已删除」。只有真的变了才写盘。
        val healed = synchronizeConceptMembership(raw, currentIdentities())
        if (healed != raw) {
            runCatching { store.save(healed) }
            notes = store.list()
        }
        loaded = healed
        // 上次离开页面时保存失败的话，恢复草稿里是比文件更新的缓冲：优先载入它。
        // 不载入的话，用户看到旧内容后随手一存就会把草稿当旧版本清掉（清理只在保存成功后发生）。
        val recovered = readLatestKnowledgeRecoveryDraft(store.notesDir, id, clock.zone)
        if (recovered != null) {
            title = recovered.note.title
            body = recovered.note.body
            message = "上次离开时这篇笔记没保存成功，已从恢复草稿载入：" +
                recovered.file.absolutePath + "（保存成功后自动清理）"
        } else {
            title = healed.title
            body = healed.body
        }
        savedAtMs = healed.updatedAt
        revision = 0
        runtime.knowledgeNoteId = id
        aiBaselines[id] = bodyForAiComparison(healed.body)
    }

    // 定位请求：等目标笔记载入后，把命中范围交给编辑器选中。
    LaunchedEffect(pendingReveal, selectedId, loaded) {
        val pending = pendingReveal ?: return@LaunchedEffect
        val note = loaded ?: return@LaunchedEffect
        if (note.id != pending.noteId || selectedId != pending.noteId) return@LaunchedEffect
        pendingReveal = null
        val start = pending.start.coerceIn(0, note.body.length)
        val end = pending.end.coerceIn(start, note.body.length)
        revealRange = TextRange(start, end)
        revealToken++
    }

    // 自动保存：停手 600ms 落盘。每次编辑 revision++，旧定时器自动作废。
    LaunchedEffect(revision) {
        if (revision == 0 || loaded == null) return@LaunchedEffect
        delay(600)
        persistNow()
    }

    // 删除撤销条只活 5 秒：超时自动收起。文件本身留在回收站（7 天后才清），
    // 这里收起的只是「一键撤销」的机会，不会把文件删掉。
    LaunchedEffect(pendingTrashUndo) {
        val shown = pendingTrashUndo ?: return@LaunchedEffect
        delay(5_000)
        if (pendingTrashUndo == shown) pendingTrashUndo = null
    }

    // 提示条统一 3–4 秒自动收起（评审 D-26）。删除撤销条是另一条独立通道，不受影响。
    LaunchedEffect(message) {
        val shown = message ?: return@LaunchedEffect
        delay(KNOWLEDGE_NOTICE_TIMEOUT_MS)
        if (message == shown) {
            message = null
            // 提示收起了，挂在它上面的动作也一起作废（评审 D-23）。
            if (noticeAction?.message == shown) noticeAction = null
        }
    }

    // 状态条的相对时间（评审 D-24）每 30 秒重算一次，页面闲置久了也不会一直显示「刚刚」。
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            statusNowMs = clock.nowMs()
        }
    }

    // 切页/关窗口时兜底：正在打的字不能留在内存里。
    // 真写不进去时 saveCurrent 会把标题 + 正文写成恢复草稿并记 app.log，不静默丢缓冲（P1）。
    DisposableEffect(Unit) {
        onDispose { saveCurrent() }
    }

    val dirty = loaded != null && (loaded!!.title != title || loaded!!.body != body)
    // 失败态压过「编辑中 / 已保存」，并且用错误色（评审 D-02/D-03）。
    val saveStatus = knowledgeSaveStatus(
        loaded = loaded != null,
        dirty = dirty,
        failure = saveFailure,
        savedLabel = savedAtMs?.let { knowledgeSavedLabel(it, statusNowMs, clock.zone) },
        extracting = extracting,
    )
    val filteredNotes = remember(notes, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            notes
        } else {
            notes.filter { displayTitle(it.title).contains(keyword, ignoreCase = true) }
        }
    }
    // 提示条是不是错误：口径收进纯函数（评审 D-26），导入失败也走错误色。
    val messageIsProblem = message?.let(::knowledgeMessageIsError) == true

    Box(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(pageFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val command = event.isCtrlPressed || event.isMetaPressed
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (command && event.key == Key.Slash) {
                    // 菜单挂在页面上：编辑面没有焦点时，按键也只会走到这里。
                    shortcutsOpen = !shortcutsOpen
                    true
                } else if (event.key == Key.Escape && shortcutsOpen) {
                    shortcutsOpen = false
                    true
                } else if (event.key == Key.Escape && formatOpen) {
                    formatOpen = false
                    true
                } else if (command) {
                    when (event.key) {
                        Key.S -> {
                            saveFromShortcut(); true
                        }

                        Key.N -> {
                            createNote(); true
                        }

                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            // 页头固定：主操作（AI 整理/格式/目录）、文件操作（导入…/导出…）、更多（⋯）三组。
            // 标题和正文一起滚，所以这些按钮不能跟着正文跑。
            // 页面本身已经贴边（AppScreen 对 flush 页不再套 20dp），页头自己留 20dp。
            val noteToolbarRow: @Composable () -> Unit = {
                Row(
                    Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                if (tab == KnowledgeTab.Notes) {
                    // 没有选中笔记时，依赖正文的动作 chip 一律禁用并在悬停时说明原因（评审 D-25），
                    // 不再「看起来能点、点了静默无效」。
                    val noteReady = loaded != null
                    fun hoverHint(enabled: Boolean, hint: String): (Boolean) -> Unit = { hovered ->
                        headerHint = when {
                            hovered && !enabled -> hint
                            headerHint == hint -> null
                            else -> headerHint
                        }
                    }
                    // 常显说明（不依赖禁用态）：给降级成「⋯」的菜单一个 tooltip（评审 D-19）。
                    fun tooltip(hint: String): (Boolean) -> Unit = { hovered ->
                        headerHint = when {
                            hovered -> hint
                            headerHint == hint -> null
                            else -> headerHint
                        }
                    }
                    // 评审 D-19：三组之间留一点距离，让「重操作」「文件操作」「更多」有主次，
                    // 不再四个同一权重的透明 chip 排成一排像标签。
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 主操作组：AI 整理是重操作，描边 + 图标把它和普通开关分开。
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EditorChip(
                                label = if (extracting) "整理中…" else "AI 整理",
                                active = extracting,
                                enabled = noteReady,
                                icon = "✦",
                                outlined = true,
                                onHoverChanged = hoverHint(noteReady, "先选中或新建一篇笔记，才能让 AI 整理"),
                                onClick = {
                                    // 缓冲没存成时不整理：整理读的是磁盘上的文件，会拿旧内容当基线。
                                    if (persistNow() !is SaveOutcome.Failed) {
                                        selectedId?.let { id -> organizeNote(id, force = true) }
                                    }
                                },
                            )
                            // 常驻「格式」入口（评审 D-07）：点开是 MarkdownCommands 那唯一一份命令表，
                            // 不再依赖「空文档时出现一次就消失」的提示。
                            EditorChip(
                                label = "格式",
                                active = formatOpen,
                                enabled = noteReady,
                                onHoverChanged = hoverHint(noteReady, "先选中或新建一篇笔记，才能插入格式"),
                                onClick = { formatOpen = !formatOpen },
                            )
                            EditorChip(
                                label = "目录",
                                // active 用「右栏是否真的展开」而不是 visible：窄窗下两者会分叉（评审 D-09）。
                                active = showSidebar,
                                onClick = {
                                    if (showSidebar) {
                                        MarkdownSidebarState.visible = false
                                        // 用户明确收起：清掉一次性强开，下次展开重新按当前窗口宽度判断。
                                        railOverride = false
                                    } else {
                                        MarkdownSidebarState.visible = true
                                        // 窄窗里点「目录」要真的展开右栏，否则 chip 亮了、右边还是窄边（评审 D-09）。
                                        railOverride = true
                                    }
                                },
                            )
                        }
                        // 文件操作组（评审 D-23）：导入/导出是成对动作，放在同一组、同样带省略号。
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EditorChip(
                                label = "导入…",
                                active = false,
                                // 导入不需要先选中笔记：它只往库里加文件。
                                onClick = { importNotes() },
                            )
                            EditorChip(
                                label = "导出…",
                                active = false,
                                enabled = noteReady,
                                onHoverChanged = hoverHint(noteReady, "先选中或新建一篇笔记，才能导出"),
                                onClick = { exportCurrentNote() },
                            )
                        }
                        // 评审 D-19：菜单只是「帮助/参考」，降成 ⋯，不和主操作抢同一个权重。
                        EditorChip(
                            label = "⋯",
                            active = shortcutsOpen,
                            onHoverChanged = tooltip("菜单：格式命令与快捷键"),
                            onClick = { shortcutsOpen = !shortcutsOpen },
                        )
                    }
                }
            }
            }

            // 保存失败的可见选择：不用系统 Dialog，就在页面里给它一条错误色状态条 +
            // 「重试保存 / 放弃并切换」。缓冲一直留在内存里，条一直挂到真正存成。
            if (saveFailure != null) {
                Spacer(Modifier.height(6.dp))
                KnowledgeSaveFailureBar(
                    failure = saveFailure!!,
                    blockedLabel = blockedSwitch?.label,
                    onRetry = { retryBlockedSave() },
                    onDiscard = { discardAndContinue() },
                    onCancel = { blockedSwitch = null },
                )
            }

            // 删除后的撤销条：5 秒内可把回收站里的笔记移回 notes/（评审 D-15）。
            pendingTrashUndo?.let { pending ->
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已删除「" + displayTitle(pending.summary.title) + "」，移到回收站（7 天后清理）",
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ChromeButton(label = "撤销", onClick = { undoDelete() }, filled = true)
                }
            }

            Spacer(Modifier.height(12.dp))

            // 有计划文档但一篇笔记都没有时也要露出左栏：不然「计划文档」分类根本不可见。
            if (notes.isEmpty() && concepts.isEmpty() && planDocPlans.isEmpty() && planDocDrafts.isEmpty()) {
                KnowledgeEmptyState(onCreate = { createNote() })
            } else {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (tab == KnowledgeTab.Graph) {
                        // 网络视图自带左栏/画布/右栏，整块替换「笔记 + 概念」那套布局。
                        // 顶部的「笔记/概念/网络」三 tab 由 KnowledgeGraphView 自己渲染，
                        // 保证进来以后仍有入口切回去。
                        KnowledgeGraphView(
                            runtime = runtime,
                            notesVersion = notes.hashCode(),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onSwitchTab = { switchTab(it) },
                            onOpenNote = { noteId, start, end ->
                                // 走 openNote：当前缓冲没存成时被拦下，不静默丢掉再跳走（评审 D-03）。
                                openNote(noteId, start, end)
                            },
                        )
                    } else {

                    // 左栏：笔记列表 / 全局概念索引。可以收成一条窄边。
                    // 和对话页共用 ListSidebar：标题/数量/动作/行样式同一套，宽度可拖。
                    if (leftCollapsed) {
                        Column(
                            Modifier.fillMaxHeight().width(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.height(2.dp))
                            EditorChip(
                                label = "›",
                                active = false,
                                onClick = { leftCollapsed = false },
                            )
                        }
                    } else {
                        // 左栏与正文卡同一套外壳：同样的上下缝、同样的圆角，三栏等高。
                        ListSidebar(
                            modifier = Modifier
                                .padding(start = 28.dp, top = 12.dp, bottom = 12.dp)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = tokens.radius.card,
                                        topEnd = 0.dp,
                                        bottomEnd = 0.dp,
                                        bottomStart = tokens.radius.card,
                                    ),
                                )
                                // 背景块：主题底 → 稍亮的淡渐变，把纯白留给功能组件。
                                .background(
                                    Brush.verticalGradient(listOf(tokens.colors.panelTop, tokens.colors.panelBottom)),
                                ),
                            kicker = "NOTES",
                            title = "笔记",
                            count = filteredNotes.size,
                            actionIcon = "＋",
                            onAction = { createNote() },
                            trailing = {
                                // 评审 D-23：导入已挪到页头，和「导出…」成对；左栏这里只留收起。
                                EditorChip(
                                    label = "‹",
                                    active = false,
                                    onClick = { leftCollapsed = true },
                                )
                            },
                        ) {
                            ChromeTextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = "搜索标题和正文",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            // 两级切换用滑动胶囊（C6：一级页里能直接选的选项都走胶囊）。
                            TrellisSegmented(
                                options = listOf("笔记", "网络"),
                                selectedIndex = 0,
                                onSelect = { index ->
                                    switchTab(if (index == 0) KnowledgeTab.Notes else KnowledgeTab.Graph)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            // 「计划文档」分类放「笔记」列表上方：计划与草稿都直接点开，不占笔记的选择/搜索逻辑。
                            PlanDocListSection(
                                plans = planDocPlans.map { plan ->
                                    PlanDocListEntry(plan.id, plan.title.ifBlank { "未命名计划" })
                                },
                                drafts = planDocDrafts,
                                onOpen = { runtime.openPlanDocs(it) },
                            )
                            Spacer(Modifier.height(8.dp))
                            val hits = searchHits
                            if (hits != null) {
                                KnowledgeSearchResults(
                                    hits = hits,
                                    selectedNoteId = selectedId,
                                    selectedConceptName = null,
                                    zone = clock.zone,
                                    onOpenNote = { openSearchHit(it) },
                                    onOpenConcept = { openConcept(it) },
                                    // 评审 D-14：搜索结果的 × 接真实删除（同一套软删除 + 撤销条 + 确认框）。
                                    onDeleteNote = { deleteTarget = it },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            } else {
                                NoteListPanel(
                                    notes = filteredNotes,
                                    selectedId = selectedId,
                                    zone = clock.zone,
                                    // 评审 D-18：空态按「有没有在搜索」分流，不再一律说「没有匹配」。
                                    emptyHint = noteListEmptyHint(query),
                                    onSelect = { selectNote(it) },
                                    onDelete = { deleteTarget = it },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            }
                        }
                    }
                    PaneDivider(onDrag = { delta -> ListSidebarState.resize(delta) })
                    // 主区：「标题 + 正文」一整块可滚动内容（v1.3 起概念详情改从网络浮窗看）。
                    run {
                        // 评审 D-30：正文列自己限宽 1120dp（与计划页同一档）居中。本页是 flush 页，
                        // 外壳不套居中列——只给正文列设上限，左栏仍贴导航栏，窄窗下正文照旧吃满。
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(top = 12.dp, bottom = 12.dp)
                                // 三栏同属一块工作台：中栏背景铺满自己的整列，不再只包住 1120 的正文列。
                                .background(
                                    Brush.verticalGradient(listOf(tokens.colors.panelTop, tokens.colors.panelBottom)),
                                ),
                        ) {
                        Column(
                            Modifier
                                .align(Alignment.TopCenter)
                                .widthIn(max = PrimaryPageContentMaxWidthDp.dp)
                                .fillMaxWidth()
                                .fillMaxHeight()
                                // 内边距：标题不再贴顶，正文不再贴边（C19）。
                                .padding(start = 26.dp, end = 26.dp, top = 24.dp, bottom = 14.dp),
                        ) {
                            val toolbarInteraction = remember { MutableInteractionSource() }
                            val toolbarHovered by toolbarInteraction.collectIsHoveredAsState()
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .hoverable(toolbarInteraction)
                                    .padding(bottom = 8.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                if (noteToolbarPinned || toolbarHovered) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        NoteToolbarToggle(
                                            active = noteToolbarPinned,
                                            onClick = { noteToolbarPinned = !noteToolbarPinned },
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        noteToolbarRow()
                                    }
                                } else {
                                    NoteToolbarToggle(
                                        active = false,
                                        onClick = { noteToolbarPinned = true },
                                    )
                                }
                            }
                            if (formatOpen) {
                                Spacer(Modifier.height(8.dp))
                                MarkdownFormatPanel(
                                    bridge = formatBridge,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClose = { formatOpen = false },
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            // 段落式（WebView）自己滚动，所以要「顶天立地」：标题下留一点、底栏上留一点，
                            // 高度吃满剩余空间；Compose 单文本框则跟着整页滚（需求：标题跟着正文走）。
                            val pageScroll = rememberScrollState()
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                Column(
                                    if (webviewActive) {
                                        Modifier.fillMaxSize().padding(top = 8.dp, bottom = 10.dp)
                                    } else {
                                        Modifier.fillMaxSize().verticalScroll(pageScroll)
                                    },
                                ) {
                                    if (loaded == null) {
                                        // 没有选中笔记就不渲染编辑面：输入不可能进到「任何文件之外」的缓冲（评审 D-01）。
                                        KnowledgeNoSelectionPlaceholder(
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp),
                                            hasNotes = notes.isNotEmpty(),
                                            onCreate = { createNote() },
                                        )
                                    } else {
                                        NoteTitleField(
                                            title = title,
                                            loaded = true,
                                            // 评审 D-31：目录里的文档标题可以点，焦点落回这个输入框。
                                            modifier = Modifier.focusRequester(titleFocus),
                                            onTitleChange = {
                                                title = it
                                                revision++
                                            },
                                        )
                                        // 标题与正文之间留一口气：卡片里两者挨着会像同一行。
                                        Spacer(Modifier.height(10.dp))
                                        // 空文档写作提示（评审 D-04）：WebView 下正文是一整块白画布，
                                        // Compose 下也只有一个淡淡的占位句；两种编辑器都在正文上方给这张卡。
                                        // 段落式编辑器是重量级 SwingPanel，Compose 浮层会被它盖住，
                                        // 所以放成正文上方的普通卡片，不做居中浮层。
                                        if (body.isEmpty()) {
                                            KnowledgeWritingHints(
                                                webviewActive = webviewActive,
                                                onInsert = { snippet ->
                                                    body = snippet
                                                    revision++
                                                },
                                            )
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        MarkdownEditor(
                                            noteId = selectedId.orEmpty(),
                                            body = body,
                                            onBodyChange = {
                                                body = it
                                                revision++
                                            },
                                            modifier = if (webviewActive) {
                                                Modifier.weight(1f).fillMaxWidth()
                                            } else {
                                                Modifier.fillMaxWidth()
                                            },
                                            reveal = revealRange,
                                            revealToken = revealToken,
                                            // WebView 模式有焦点时页面收不到键，由 JS 桥转发回来；
                                            // Compose 模式这两条页面快捷键本来就能收到，这里不会重复触发。
                                            onPageShortcut = { name ->
                                                when (name) {
                                                    // 和 Ctrl/Cmd+S 同一条路：只有真存成才提示「已保存」（评审 D-02）。
                                                    "save" -> saveFromShortcut()

                                                    "newNote" -> createNote()
                                                    "menu" -> shortcutsOpen = !shortcutsOpen
                                                }
                                            },
                                            conceptNames = conceptHighlightNames(),
                                            // 编辑器里输入 `。。。` 后点「AI 补全」：只补这一行，不整篇整理。
                                            onRequestAiFill = { draft, lineIndex -> fillSingleSlot(draft, lineIndex) },
                                            // 编辑器形态（评审意见一）与生效键位（评审意见三）都从 runtime 取：
                                            // 设置页改完立刻生效，不用重启。
                                            editorMode = runtime.uiPrefs.editorMode,
                                            bindings = runtime.markdownBindings,
                                            menuOpen = shortcutsOpen,
                                            onMenuClosed = { shortcutsOpen = false },
                                            // 页头「格式」面板的命令通道（评审 D-07/D-13）。
                                            formatBridge = formatBridge,
                                            onDeleteAiLine = { line ->
                                                val next = removeAiBlockLine(body, line)
                                                if (next != null) {
                                                    body = next
                                                    revision++
                                                    message = "已删掉一处 AI 内容"
                                                }
                                            },
                                            // 焦点离开正文只负责落盘（自动保存有 600ms 延迟）。
                                            // AI 分析已和保存脱钩：只在页头点「AI 整理」时跑，避免边写边调模型。
                                            onEditingFinished = { persistNow() },
                                        )
                                        if (!webviewActive) Spacer(Modifier.height(20.dp))
                                    }
                                }
                            }
                            // 底部状态条固定，不跟着正文滚走。
                            Row(
                                Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 字符数口径写清楚（评审 D-24）；没有选中笔记时这里留空，
                                // 「还没有选中笔记」只由右侧状态条说一次（评审 D-25 去重）。
                                Text(
                                    if (loaded == null) "" else knowledgeCharCountLabel(body),
                                    style = tokens.type.caption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    saveStatus.text,
                                    style = tokens.type.meta,
                                    color = if (saveStatus.isError) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    },
                                )
                            }
                        }
                        }
                        // 右栏：本篇概念 + 目录。宽度真可拖：拖动条挂在正文与右栏之间，
                        // 宽度记在 MarkdownSidebarState（切笔记/切页回来还在，和左栏 ListSidebar 同一做法）。
                        // 窄窗展开时固定 240dp、不挂拖动条——窄窗本来就没有空间再调宽度。
                        // 评审 D-27：收起入口统一为页头「目录」chip 和这一栏顶部的箭头（面板里的 × 已删）；
                        // 收起后留一条窄边（和左栏一致），点箭头再展开。
                        if (showSidebar) {
                            PaneDivider(
                                // 右栏在右侧：往左拖（drag.x < 0）才是加宽，所以取负。
                                onDrag = { delta -> MarkdownSidebarState.resize(-delta) },
                            )
                            Column(
                                Modifier.width(if (narrowRail) 240.dp else MarkdownSidebarState.width)
                                    .fillMaxHeight()
                                    // 右栏也是抬起的卡：与左栏、正文卡同一套缝与圆角。
                                    .padding(top = 12.dp, bottom = 12.dp, end = 28.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 0.dp,
                                            topEnd = tokens.radius.card,
                                            bottomEnd = tokens.radius.card,
                                            bottomStart = 0.dp,
                                        ),
                                    )
                                    .background(
                                        Brush.verticalGradient(listOf(tokens.colors.panelTop, tokens.colors.panelBottom)),
                                    ),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(end = 6.dp),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EditorChip(
                                        label = "›",
                                        active = false,
                                        onClick = { MarkdownSidebarState.visible = false },
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                NoteConceptPanel(
                                    concepts = loaded?.concepts.orEmpty(),
                                    removedConcepts = loaded?.removedConcepts.orEmpty(),
                                    onOpenConcept = { openConcept(it) },
                                    onRemoveConcept = { removeConcept(it) },
                                    onAddConcept = { addConcept(it) },
                                    onRestoreConcept = { restoreConcept(it) },
                                    // 评审 D-28：空态里的「AI 整理」走和页头同一条路（先落盘再整理）。
                                    onAiOrganize = {
                                        if (persistNow() !is SaveOutcome.Failed) {
                                            selectedId?.let { id -> organizeNote(id, force = true) }
                                        }
                                    },
                                )
                                Spacer(Modifier.height(12.dp))
                                MarkdownOutlinePanel(
                                    roots = outlineItems,
                                    collapsed = collapsedOutline,
                                    modifier = Modifier.weight(1f).fillMaxWidth().heightIn(min = 120.dp),
                                    onToggle = { item ->
                                        collapsedOutline = if (item.offset in collapsedOutline) {
                                            collapsedOutline - item.offset
                                        } else {
                                            collapsedOutline + item.offset
                                        }
                                    },
                                    onCollapseAll = {
                                        collapsedOutline = parentOffsets(outlineItems).toSet()
                                    },
                                    onExpandAll = { collapsedOutline = emptySet() },
                                    onJump = { item ->
                                        // 跳转复用「定位」管线：设 pendingReveal，等编辑器选中并滚动过去。
                                        val id = selectedId
                                        if (id != null) {
                                            pendingReveal = PendingReveal(id, item.offset, item.offset)
                                        }
                                    },
                                    // 评审 D-31：目录顶部含文档标题，点了把焦点交回标题输入框。
                                    title = displayTitle(title),
                                    onJumpTitle = { scope.launch { titleFocus.requestFocusWhenReady() } },
                                )
                            }
                        } else {
                            // 收起态：留一条窄边，点箭头展开（和左栏收起的样式一致）。
                            Spacer(Modifier.width(6.dp))
                            Column(
                                Modifier.fillMaxHeight().width(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Spacer(Modifier.height(2.dp))
                                EditorChip(
                                    label = "‹",
                                    active = false,
                                    onClick = {
                                        MarkdownSidebarState.visible = true
                                        // 中窗里「展开」是一次性的：窗口再变窄时不记得这次强开。
                                        railOverride = true
                                    },
                                )
                            }
                        }
                    }
                                    }
}
            }
        }

        // 提示条与页头悬停说明都是浮层（评审 D-26/D-25）：不占布局，出现/消失不顶动正文。
        message?.let { text ->
            // 动作只在「属于这条提示」时显示（评审 D-23）：避免旧动作跟着新提示出现。
            val action = noticeAction?.takeIf { it.message == text }
            KnowledgeSnackbar(
                text = text,
                isError = messageIsProblem,
                onDismiss = {
                    if (message == text) {
                        message = null
                        if (noticeAction?.message == text) noticeAction = null
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                actionLabel = action?.label,
                onAction = action?.let { act ->
                    {
                        act.run()
                        message = null
                        noticeAction = null
                    }
                },
            )
        }
        headerHint?.let { hint ->
            KnowledgeHeaderHint(
                text = hint,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 40.dp, end = 20.dp),
            )
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这篇笔记？") },
            text = {
                Text(
                    "「" + displayTitle(target.title) + "」会移到回收站（knowledge/.trash/），" +
                        "删除后 5 秒内可以点「撤销」；回收站保留 7 天，到期自动清理。",
                )
            },
            confirmButton = {
                ChromeButton(
                    "删除",
                    onClick = {
                        deleteNote(target)
                        deleteTarget = null
                    },
                    destructive = true,
                )
            },
            dismissButton = {
                ChromeButton("取消", onClick = { deleteTarget = null }, filled = false)
            },
        )
    }
}

/**
 * 保存失败的可见状态条：错误色底 + 一句原因 + 「重试保存 / 放弃并切换 / 取消」。
 *
 * 页面内轻量浮层，不弹系统 Dialog；[blockedLabel] 非空表示刚才那次切换被拦下了，
 * 这时才给「放弃并切换」（没有待切换动作时只留重试/取消）。
 */
@Composable
private fun KnowledgeSaveFailureBar(
    failure: String,
    blockedLabel: String?,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            failure,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            if (blockedLabel != null) {
                "这次修改还在内存里，没写进文件。" + blockedLabel + "已被拦下；可以重试，或明确放弃这次修改。"
            } else {
                "这次修改还在内存里，没写进文件。修好磁盘后点「重试保存」，或继续编辑。"
            },
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChromeButton(label = "重试保存", onClick = onRetry, filled = true)
            if (blockedLabel != null) {
                ChromeButton(label = "放弃并切换", onClick = onDiscard, filled = false, destructive = true)
                ChromeButton(label = "取消", onClick = onCancel, filled = false)
            }
        }
    }
}

/** 没有选中笔记时的编辑区占位：不渲染编辑器，避免输入进不到任何文件（评审 D-01）。 */
@Composable
private fun KnowledgeNoSelectionPlaceholder(
    modifier: Modifier = Modifier,
    /** 笔记库里有没有笔记（评审 D-18）：一篇都没有时说「还没有笔记」，而不是让用户去找不存在的列表。 */
    hasNotes: Boolean,
    onCreate: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 评审 D-18：有计划文档会撑出左栏，但「还没有笔记」这个事实必须还能看见。
            Text(if (hasNotes) "选择或新建一篇" else "还没有笔记", style = MaterialTheme.typography.titleMedium)
            Text(
                if (hasNotes) {
                    "左侧点一篇笔记开始编辑；也可以新建一篇。"
                } else {
                    "先新建一篇开始写；左侧的「计划文档」是只读的计划与草稿，不算笔记。"
                },
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            // 空态不用实心大绿按钮：淡强调底就够把视线引过来。
            ChromeButton(label = "新建笔记", onClick = onCreate, filled = false)
        }
    }
}

/**
 * 空文档写作提示卡（评审 D-04）。
 *
 * 默认的段落式编辑器下空笔记是一整块白画布，这里在正文上方给三条语法提示和三个可点示例。
 * 示例点击直接把语法填进正文（走页面自己的 `onBodyChange`）：两种编辑器共用同一条缓冲，
 * 段落式编辑器会把新正文重新灌进 WebView，所以不需要改 JS 资源或桥接。
 */
@Composable
private fun KnowledgeWritingHints(webviewActive: Boolean, onInsert: (String) -> Unit) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            "开始写这篇笔记",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            // 评审 D-06：`。。。` 是 AI 补全槽位的语法，提示卡里必须写，而且要说清哪个编辑器能用，
            // 不能让段落式用户照着写却等不到补全。
            "输入 / 插入标题、列表、代码块；输入 [[ 标注概念（[[原文 => 概念名]]）；" +
                "行尾输入 。。。 让 AI 补全这一行" +
                (if (webviewActive) "（段落式编辑器不支持，切到单文本后可用）。" else "。") +
                // 评审 D-31：标题就是页顶那一行，导出时它会成为文件里的 H1；正文不用再写同名大标题。
                "标题写在页顶；导出时它就是文件里的一级标题，正文里不必再写一个同名的 # 大标题。",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 点一下就把对应语法填进正文——比「先记住再手打」更适合刚从空白开始的用户。
            for (example in knowledgeWritingExamples) {
                EditorChip(
                    label = example.label,
                    active = false,
                    onClick = { onInsert(example.snippet) },
                )
            }
        }
    }
}

/** 标题行：编辑区顶部的大标题；没有笔记时禁用并给占位。 */
@Composable
private fun NoteTitleField(
    title: String,
    loaded: Boolean,
    onTitleChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 评审 D-11：笔记标题与正文 H1 原来同为 24sp（headlineSmall），「页面标题」和「一级标题」
    // 一样大，层级看不出来。这里提到 headlineMedium（28sp），正文 H1 仍是 24sp，两档拉开。
    // 28sp 的标题压在 15sp 正文上太抢；收到 24sp，和正文一级标题同档、靠字重分层。
    val titleStyle = MaterialTheme.typography.headlineSmall
    BasicTextField(
        value = title,
        onValueChange = onTitleChange,
        // 与正文左对齐：正文前面有 34dp 的 gutter（¶/H1 标记），标题补同样的缩进。
        modifier = modifier.fillMaxWidth().padding(start = 34.dp + 2.dp, end = 4.dp),
        enabled = loaded,
        singleLine = true,
        textStyle = titleStyle.merge(
            TextStyle(
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            ),
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            Box {
                if (title.isEmpty()) {
                    Text(
                        displayTitle(""),
                        style = titleStyle,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun KnowledgeEmptyState(onCreate: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("还没有笔记", style = MaterialTheme.typography.titleMedium)
            Text(
                "先写一篇：标题 + Markdown 正文，存成本地 .md 文件；点「AI 整理」让模型补概念与空位。",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            ChromeButton(label = "新建第一篇笔记", onClick = onCreate, filled = false)
        }
    }
}


/** 编辑卡工具栏的折叠把手：三横线，悬停/点击展开。 */
@Composable
private fun NoteToolbarToggle(active: Boolean, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.small)
    Box(
        modifier = Modifier
            .size(28.dp)
            .trellisContact(shape)
            .clip(shape)
            .background(if (active) tokens.colors.accentSoft.copy(alpha = 0.55f) else tokens.colors.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val stroke = 1.4.dp.toPx()
            for (i in 0..2) {
                val y = size.height * (0.2f + i * 0.3f)
                drawLine(
                    color = tokens.colors.ink2,
                    start = Offset(size.width * 0.12f, y),
                    end = Offset(size.width * 0.88f, y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
