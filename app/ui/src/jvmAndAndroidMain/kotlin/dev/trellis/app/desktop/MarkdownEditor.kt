package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 知识库的 Markdown 编辑器（外壳）。
 *
 * 真正的编辑体验在 [MarkdownDocumentEditor]：整篇正文是一个输入面，光标不在的
 * 地方把 Markdown 标记折叠成样式，光标进去时标记还原（marktext 的做法）。
 *
 * 这个文件只留三件页面级的东西：
 *  - [MarkdownEditor] 很薄的入口，页面不必知道编辑器的细节；
 *  - [EditorChip] / [MarkdownMenuOverlay]：页头的「目录」「菜单」与菜单浮层；
 *  - [requestFocusWhenReady]：安全的焦点请求（等布局就绪，失败安静放弃，见函数注释）。
 */

/**
 * 页头「格式」面板 → 正文编辑器的命令通道（评审 D-07/D-13）。
 *
 * 为什么用 CompositionLocal 而不是给平台分派函数加参数：`PlatformMarkdownEditor` 的签名在
 * expect/actual 三份文件里（common / jvm / android），加一个只给格式面板用的参数要同时改三处
 * 平台文件；而这条通道只影响宿主自己的两个编辑器实现（[MarkdownDocumentEditor] /
 * [MarkdownWebEditor]），用 CompositionLocal 可以不动平台分派层——缺省 null 时编辑器行为不变。
 */
internal class MarkdownFormatBridge {
    /** 页头点了哪条命令；编辑器执行后清空。 */
    var pendingCommand by mutableStateOf<MarkdownCommand?>(null)

    /** 页头点了撤销还是重做。 */
    var pendingHistory by mutableStateOf<MarkdownHistoryAction?>(null)

    /**
     * 当前编辑器能不能从外部插入格式。
     *
     * 段落式（WebView/Tiptap）的页面 JS 只暴露了 `setMarkdown`/`revealRange`，没有「在光标处
     * 插入」的桥，所以格式面板要标灰并说明，不假装能执行；单文本编辑器由自己声明 true。
     */
    var supportsFormatting by mutableStateOf(false)

    /**
     * 当前编辑器做不了的命令 id（面板标灰并说明，评审 D-07「做不到的动作标灰」）。
     *
     * 单文本编辑器是空集；段落式（WebView）只有链接/图片两条做不了（见
     * [markdownWebviewUnsupportedCommandIds]），其余命令交给 Tiptap 命令 API 执行。
     */
    var disabledCommandIds by mutableStateOf<Set<String>>(emptySet())

    /** 单文本编辑器撤销栈的可用状态（WebView 用 Tiptap 自带历史，恒为可用）。 */
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    /**
     * 段落式编辑器里「切到单文本」的入口（评审 D-06）。
     *
     * `。。。` AI 补全只有单文本编辑器实现；段落式做不到就不装作能做：WebView 里给一条
     * 说明 + 这个回调，由页面把它接到 `runtime.updateEditorMode(MARKDOWN_EDITOR_COMPOSE)`。
     * 页面没接（null）时 WebView 只显示说明、不显示按钮。
     */
    var onSwitchToCompose: (() -> Unit)? = null

    fun requestCommand(command: MarkdownCommand) {
        pendingCommand = command
    }

    fun requestUndo() {
        pendingHistory = MarkdownHistoryAction.Undo
    }

    fun requestRedo() {
        pendingHistory = MarkdownHistoryAction.Redo
    }
}

/** 格式面板里的撤销/重做请求。 */
internal enum class MarkdownHistoryAction { Undo, Redo }

internal val LocalMarkdownFormatBridge = compositionLocalOf<MarkdownFormatBridge?> { null }

/** 页面入口：正文编辑器。参数语义见 [MarkdownDocumentEditor]。 */
@Composable
internal fun MarkdownEditor(
    noteId: String,
    body: String,
    onBodyChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    conceptNames: List<String> = emptyList(),
    onDeleteAiLine: ((String) -> Unit)? = null,
    reveal: TextRange? = null,
    revealToken: Int = 0,
    onPageShortcut: ((String) -> Unit)? = null,
    onEditingFinished: (() -> Unit)? = null,
    onRequestAiFill: (suspend (String, Int) -> String?)? = null,
    /** 编辑器形态：[MARKDOWN_EDITOR_COMPOSE]（默认）/ [MARKDOWN_EDITOR_WEBVIEW]（段落式实验）。 */
    editorMode: String = MARKDOWN_EDITOR_COMPOSE,
    /** 生效的快捷键（设置页改过键位后由页面传入）。 */
    bindings: List<MarkdownBinding> = defaultMarkdownBindings,
    /** 「菜单」（快捷键清单）是否打开。 */
    menuOpen: Boolean = false,
    /** 编辑器里的菜单被关掉时回调（WebView 版在页面里画，点遮罩/Esc 后要同步状态）。 */
    onMenuClosed: () -> Unit = {},
    /** 页头「格式」面板的命令通道；null = 不接（别的调用点不受影响）。 */
    formatBridge: MarkdownFormatBridge? = null,
) {
    // 真正落到哪个编辑器由平台决定：桌面默认 Compose，设置页「编辑器」可切段落式
    // （JavaFX WebView + Tiptap；`TRELLIS_EDITOR` 环境变量仍可强制），
    // 安卓只有 Compose 版（没有 JavaFX，也不该为了一段文字引入 WebView）。
    CompositionLocalProvider(LocalMarkdownFormatBridge provides formatBridge) {
        PlatformMarkdownEditor(
            noteId = noteId,
            body = body,
            onBodyChange = onBodyChange,
            modifier = modifier,
            conceptNames = conceptNames,
            onDeleteAiLine = onDeleteAiLine,
            reveal = reveal,
            revealToken = revealToken,
            onPageShortcut = onPageShortcut,
            onEditingFinished = onEditingFinished,
            onRequestAiFill = onRequestAiFill,
            editorMode = editorMode,
            bindings = bindings,
            menuOpen = menuOpen,
            onMenuClosed = onMenuClosed,
        )
    }
}

/**
 * 安全地请求焦点：焦点节点要等这一帧布局跑完才挂得上，而 LaunchedEffect 在首帧布局之前
 * 就可能执行；这时直接 `requestFocus()` 会抛 `FocusRequester is not initialized`，
 * 异常没人接会把整个组合取消掉——窗口还在，但界面不再响应（表现为卡死，只能重启）。
 *
 * 所以先等一帧，失败再等一帧重试，最多三次；仍然失败就安静放弃：焦点不是功能必需，
 * 不能让它把页面弄崩。调用点：进页面、概念「定位」后把焦点交回正文。
 */
internal suspend fun FocusRequester.requestFocusWhenReady(): Boolean {
    repeat(3) {
        withFrameNanos { }
        val focused = try {
            requestFocus()
            true
        } catch (notReady: IllegalStateException) {
            false
        }
        if (focused) return true
    }
    return false
}

/**
 * 页头的小开关（AI 整理、格式、目录、导出、菜单）：比 [ChromeButton] 矮一档，一行放得下五个。
 *
 * [enabled] = false 时按钮变灰、不响应点击；[onHoverChanged] 让页面在悬停时给出说明
 * （评审 D-25：不再「看起来能点、点了静默无效」）。
 */
@Composable
internal fun EditorChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onHoverChanged: ((Boolean) -> Unit)? = null,
    /** 可选的前置图标（评审 D-19）：主操作给一个辨识符号，不再和普通文字 chip 同权重。 */
    icon: String? = null,
    /**
     * 描边（评审 D-19）：主操作（AI 整理）用描边把它和「目录/菜单」这类轻开关分开；
     * 其余 chip 保持透明底，避免整排按钮都变成同样重的描边块。
     */
    outlined: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val accent = MaterialTheme.colorScheme.primary
    val scheme = MaterialTheme.colorScheme
    // 悬停状态回报给页面（只有禁用态需要说明；启用态不需要额外文案）。
    LaunchedEffect(hovered) { onHoverChanged?.invoke(hovered) }
    Box(
        modifier = modifier
            .clip(ControlShape)
            .background(
                when {
                    !enabled -> Color.Transparent
                    active -> accent.copy(alpha = 0.14f)
                    hovered -> accent.copy(alpha = 0.08f)
                    outlined -> scheme.surface.copy(alpha = 0.6f)
                    else -> Color.Transparent
                },
            )
            .then(
                if (outlined) {
                    Modifier.border(
                        1.dp,
                        scheme.outlineVariant.copy(alpha = if (enabled) 0.9f else 0.45f),
                        ControlShape,
                    )
                } else {
                    Modifier
                },
            )
            // 禁用的 chip 仍要能收到 hover（不然 tooltip 永远不出现），所以 hoverable 单独挂一份。
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val tone = when {
            !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
            active || outlined -> scheme.onSurface
            else -> scheme.onSurfaceVariant
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!icon.isNullOrBlank()) {
                Text(
                    icon,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (enabled) accent else tone,
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = AppFonts.mono,
                fontWeight = if (active || outlined) FontWeight.SemiBold else FontWeight.Normal,
                color = tone,
            )
        }
    }
}

/** 快捷键按键帽：行级代码样式（mono + 浅底 + 细边），一眼能看出「这是要按的键」。 */
@Composable
internal fun ShortcutKeyCap(label: String, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = tokens.type.caption,
            fontFamily = AppFonts.mono,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 「菜单」：格式命令（可点执行）+ 快捷键参考 + 左侧标记图例（评审 D-20/D-21/D-29）。
 *
 * 以前这里只有一张只读快捷键清单，用户点不了任何东西（评审 D-20）。现在分三段：
 *  1. **格式命令**：复用 `markdownCommands` 唯一命令表，点一条就在光标处执行（和页头「格式」
 *     面板同一条通道；WebView 里做不到的链接/图片标灰并说明，不假装能点）；
 *  2. **快捷键参考**：按「格式快捷键 / 编辑操作 / 页面」分组，动作名不夹按键（评审 D-21）；
 *  3. **左侧标记图例**：正文左边 gutter 的符号说明，普通段落不画标记（评审 D-29）。
 *
 * 菜单与编辑器共用同一个 [LocalMarkdownFormatBridge]，所以这里的命令按钮和页头「格式」面板
 * 行为一致，不需要在菜单里另写一套插入逻辑。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarkdownMenuSheet(
    modifier: Modifier = Modifier,
    bindings: List<MarkdownBinding> = defaultMarkdownBindings,
    /** 执行完一条格式命令后回调（页面用来关掉浮层）。 */
    onCommand: () -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    val scheme = MaterialTheme.colorScheme
    val bridge = LocalMarkdownFormatBridge.current
    val supported = bridge?.supportsFormatting == true
    val disabledIds = bridge?.disabledCommandIds.orEmpty()
    val hintGroups = remember(bindings) { markdownShortcutHintGroups(bindings) }
    Column(
        modifier = modifier
            .width(400.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surface)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // 评审 D-20：名字不能再叫「菜单」却只有说明书——这里是命令 + 快捷键。
                "命令与快捷键",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                fontFamily = AppFonts.mono,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "点空白处关闭",
                style = tokens.type.meta,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        Column(
            Modifier
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // ---- 1. 格式命令（可点执行）----
            MenuSectionLabel("格式命令")
            Text(
                if (supported) {
                    "点一条命令，插入到当前光标处；和页头「格式」面板同一份命令表。"
                } else {
                    "当前编辑面还没接上命令通道；可以在正文里敲 / 使用同一份命令表。"
                },
                style = tokens.type.meta,
                color = if (supported) scheme.onSurfaceVariant else scheme.error,
            )
            for ((_, commands) in markdownCommandGroups()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (command in commands) {
                        val blocked = command.id in disabledIds
                        FormatPanelChip(
                            label = command.label,
                            hint = if (blocked) command.hint + "（手打）" else command.hint,
                            enabled = supported && !blocked,
                            onClick = {
                                bridge?.requestCommand(command)
                                onCommand()
                            },
                        )
                    }
                }
            }
            // ---- 2. 快捷键参考（分组，评审 D-21）----
            for ((title, hints) in hintGroups) {
                MenuSection(title, hints)
            }
            // ---- 3. 左侧标记图例（评审 D-29）----
            MenuSectionLabel("左侧标记图例")
            Text(
                "H1–H6 标题 · • 列表 · ☑ 任务 · ▍ 引用 · { } 代码 · ▦ 表格 · ∑ 公式 · AI 块；" +
                    "普通段落不画标记。优先看光标所在的那一段。",
                style = tokens.type.meta,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MenuSectionLabel(title: String) {
    val tokens = LocalTrellisTokens.current
    Text(
        title,
        style = tokens.type.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 3.dp),
    )
}

@Composable
private fun MenuSection(title: String, hints: List<ShortcutHint>) {
    if (hints.isEmpty()) return
    MenuSectionLabel(title)
    for (hint in hints) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                hint.action,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            ShortcutKeyCap(hint.keys)
        }
    }
}

/** 菜单浮层：半透明遮罩 + 居中清单；点遮罩（失焦/点别处）就关。 */
@Composable
internal fun MarkdownMenuOverlay(
    onClose: () -> Unit,
    bindings: List<MarkdownBinding> = defaultMarkdownBindings,
) {
    val scrim = remember { MutableInteractionSource() }
    val sheet = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.16f))
            .clickable(interactionSource = scrim, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.clickable(interactionSource = sheet, indication = null, onClick = {}),
        ) {
            MarkdownMenuSheet(bindings = bindings, onCommand = onClose)
        }
    }
}

/**
 * 页头「格式」面板（评审 D-07）：常驻入口 + 可点击的命令面板。
 *
 * 命令表只有一份（[markdownCommands]），斜杠菜单、快捷键注册表、这块面板都读它；
 * 面板里点一条 = 让当前编辑器在光标处执行同一条纯函数命令，不在面板里另写一套插入逻辑。
 *
 * 段落式（WebView/Tiptap）没有「从宿主在光标处插入」的桥，命令按钮一律标灰并写明原因，
 * 撤销/重做也交给 Tiptap 自带历史——不重复造一套必然对不上的历史。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarkdownFormatPanel(
    bridge: MarkdownFormatBridge?,
    modifier: Modifier = Modifier,
    onClose: () -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    val scheme = MaterialTheme.colorScheme
    val supported = bridge?.supportsFormatting == true
    val disabledIds = bridge?.disabledCommandIds.orEmpty()
    // 段落式（WebView）的命令由页面里的 Tiptap 执行，只有少数几条做不了——
    // 用「存在做不了的命令」认出它，面板据此换说明文案。
    val webviewMode = disabledIds.isNotEmpty()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.35f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "格式",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(10.dp))
            FormatPanelChip(
                label = "撤销",
                enabled = supported && bridge?.canUndo == true,
                onClick = { bridge?.requestUndo() },
            )
            Spacer(Modifier.width(4.dp))
            FormatPanelChip(
                label = "重做",
                enabled = supported && bridge?.canRedo == true,
                onClick = { bridge?.requestRedo() },
            )
            Spacer(Modifier.weight(1f))
            FormatPanelChip(label = "关闭", enabled = true, onClick = onClose)
        }
        Text(
            when {
                !supported -> "当前编辑面还没接上命令通道；可以在正文里敲 / 使用同一份命令表。"
                webviewMode -> "段落式编辑器（Tiptap）：命令交给页面执行；标灰的两条（链接/图片）" +
                    "需要手打语法。撤销/重做走 Tiptap 自带历史。"
                else -> "点一条命令，插入到当前光标处；也可以用斜杠菜单或快捷键。"
            },
            style = tokens.type.meta,
            color = if (supported) scheme.onSurfaceVariant else scheme.error,
        )
        Column(
            Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for ((group, commands) in markdownCommandGroups()) {
                Text(
                    group.label,
                    style = tokens.type.meta,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (command in commands) {
                        val blocked = command.id in disabledIds
                        FormatPanelChip(
                            label = command.label,
                            // 做不了的命令把提示换成「要手打的语法」，而不是假装点了会执行。
                            hint = if (blocked) command.hint + "（手打）" else command.hint,
                            enabled = supported && !blocked,
                            onClick = { bridge?.requestCommand(command) },
                        )
                    }
                }
            }
        }
    }
}

/** 面板里的一个命令按钮：禁用时灰字 + 不响应点击（不做「看起来能点、点了没反应」）。 */
@Composable
private fun FormatPanelChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    hint: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier = Modifier
            .clip(ControlShape)
            .background(
                when {
                    !enabled -> scheme.surfaceVariant.copy(alpha = 0.25f)
                    hovered -> scheme.primary.copy(alpha = 0.10f)
                    else -> scheme.surface
                },
            )
            .border(1.dp, scheme.outlineVariant.copy(alpha = if (enabled) 0.8f else 0.4f), ControlShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.45f),
        )
        if (hint.isNotEmpty()) {
            Spacer(Modifier.width(5.dp))
            Text(
                hint,
                style = tokens.type.meta,
                fontFamily = AppFonts.mono,
                color = if (enabled) {
                    scheme.onSurfaceVariant.copy(alpha = 0.8f)
                } else {
                    scheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
            )
        }
    }
}
