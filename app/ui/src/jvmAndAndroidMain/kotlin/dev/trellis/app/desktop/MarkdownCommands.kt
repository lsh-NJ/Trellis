package dev.trellis.app.desktop

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * 编辑器的「格式」入口，只有两份清单：
 *
 * - [markdownCommands]：斜杠菜单里的命令。用户敲 `/` 唤起、打几个字过滤、回车插入，
 *   编辑界面上**不再摆一排工具栏按钮**（按钮占一行高度，而且十个按钮也放不下十六种语法）；
 * - [markdownShortcutHints]：页头「菜单」里的快捷键清单。编辑器键位来自
 *   [MarkdownKeys.kt] 的注册表（默认 17 条 + 用户覆盖），键盘分发和清单读同一份
 *   生效键位，不会出现「说明书写的和实际按键不一致」。
 *
 * 命令都是纯函数（文本 + 选区 → 新文本 + 新选区），所以能在单测里钉住。
 */

/** 菜单里的分组，只影响排序和分组标题。 */
internal enum class MarkdownCommandGroup(val label: String) {
    Block("块级"),
    Inline("行内"),
    Insert("插入"),
}

internal data class MarkdownCommand(
    val id: String,
    val label: String,
    /** 命令的补充说明，菜单第二行显示。 */
    val hint: String,
    /** 过滤用的别名（拼音首字母、英文、常见叫法）。 */
    val keywords: List<String>,
    val group: MarkdownCommandGroup,
    val apply: (String, TextRange) -> MarkdownEditResult,
)

internal val markdownCommands: List<MarkdownCommand> = listOf(
    MarkdownCommand(
        id = "h1",
        label = "一级标题",
        hint = "# 大标题",
        keywords = listOf("h1", "biaoti", "bt", "title", "heading"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> setHeadingLevel(text, selection, 1) },
    ),
    MarkdownCommand(
        id = "h2",
        label = "二级标题",
        hint = "## 小节",
        keywords = listOf("h2", "biaoti", "bt", "heading"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> setHeadingLevel(text, selection, 2) },
    ),
    MarkdownCommand(
        id = "h3",
        label = "三级标题",
        hint = "### 更小的节",
        keywords = listOf("h3", "biaoti", "bt", "heading"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> setHeadingLevel(text, selection, 3) },
    ),
    MarkdownCommand(
        id = "paragraph",
        label = "正文",
        hint = "去掉标题层级",
        keywords = listOf("zhengwen", "zw", "text", "paragraph"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> clearHeading(text, selection) },
    ),
    MarkdownCommand(
        id = "bullet",
        label = "无序列表",
        hint = "- 一项",
        keywords = listOf("liebiao", "lb", "list", "bullet", "wuxu"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> toggleLineMarkdown(text, selection, "- ") },
    ),
    MarkdownCommand(
        id = "numbered",
        label = "有序列表",
        hint = "1. 第一步",
        keywords = listOf("liebiao", "lb", "list", "number", "youxu", "bianhao"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> toggleNumberedList(text, selection) },
    ),
    MarkdownCommand(
        id = "task",
        label = "任务清单",
        hint = "- [ ] 待办",
        keywords = listOf("renwu", "rw", "todo", "task", "qingdan", "checkbox"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> toggleTaskList(text, selection) },
    ),
    MarkdownCommand(
        id = "quote",
        label = "引用",
        hint = "> 引用一段",
        keywords = listOf("yinyong", "yy", "quote", "blockquote"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> toggleLineMarkdown(text, selection, "> ") },
    ),
    MarkdownCommand(
        id = "rule",
        label = "分割线",
        hint = "--- 横向分隔",
        keywords = listOf("fenge", "fg", "rule", "hr", "divider", "hengxian"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> insertHorizontalRule(text, selection) },
    ),
    MarkdownCommand(
        id = "codeblock",
        label = "代码块",
        hint = "``` 围栏",
        keywords = listOf("daima", "dm", "code", "fence", "codeblock"),
        group = MarkdownCommandGroup.Block,
        apply = { text, selection -> insertCodeBlock(text, selection) },
    ),
    MarkdownCommand(
        id = "bold",
        label = "粗体",
        hint = "**加粗**",
        keywords = listOf("cuti", "ct", "bold", "strong", "b"),
        group = MarkdownCommandGroup.Inline,
        apply = { text, selection -> toggleInlineMarkdown(text, selection, "**", "粗体") },
    ),
    MarkdownCommand(
        id = "italic",
        label = "斜体",
        hint = "*斜体*",
        keywords = listOf("xieti", "xt", "italic", "em", "i"),
        group = MarkdownCommandGroup.Inline,
        apply = { text, selection -> toggleInlineMarkdown(text, selection, "*", "斜体") },
    ),
    MarkdownCommand(
        id = "strike",
        label = "删除线",
        hint = "~~删掉~~",
        keywords = listOf("shanchuxian", "scx", "strike", "del"),
        group = MarkdownCommandGroup.Inline,
        apply = { text, selection -> toggleInlineMarkdown(text, selection, "~~", "删除线") },
    ),
    MarkdownCommand(
        id = "code",
        label = "行内代码",
        hint = "`代码`",
        keywords = listOf("daima", "dm", "code", "inline"),
        group = MarkdownCommandGroup.Inline,
        apply = { text, selection -> toggleInlineMarkdown(text, selection, "`", "代码") },
    ),
    MarkdownCommand(
        id = "link",
        label = "链接",
        hint = "[文字](url)",
        keywords = listOf("lianjie", "lj", "link", "url", "a"),
        group = MarkdownCommandGroup.Inline,
        apply = { text, selection -> insertMarkdownLink(text, selection) },
    ),
    MarkdownCommand(
        id = "table",
        label = "表格",
        hint = "2×2 空表",
        keywords = listOf("biaoge", "bg", "table"),
        group = MarkdownCommandGroup.Insert,
        apply = { text, selection -> insertMarkdownTable(text, selection) },
    ),
    MarkdownCommand(
        id = "image",
        label = "图片",
        hint = "![说明](url)",
        keywords = listOf("tupian", "tp", "image", "img", "pic"),
        group = MarkdownCommandGroup.Insert,
        apply = { text, selection -> insertMarkdownImage(text, selection) },
    ),
)

internal fun markdownCommand(id: String): MarkdownCommand? = markdownCommands.firstOrNull { it.id == id }

/**
 * 段落式（WebView/Tiptap）里执行同一条命令的 JS 片段；null = 这条命令做不到。
 *
 * 页面（`tools/web-editor/src/main.js`）末尾把 Tiptap 实例挂到了 `window.__trellisEditor`，
 * 所以宿主不需要改 Web 资源、也不用重打 bundle：直接 `executeScript` 调它的命令 API，
 * 和链式调用完全等价（`chain().focus()` 保证命令作用在页面当前选区上）。
 * 做不到的两条（链接要用户填 URL、图片没有对应扩展）返回 null，面板里标灰并说明。
 */
internal fun markdownWebviewCommandScript(commandId: String): String? = when (commandId) {
    "h1" -> "e.chain().focus().toggleHeading({ level: 1 }).run()"
    "h2" -> "e.chain().focus().toggleHeading({ level: 2 }).run()"
    "h3" -> "e.chain().focus().toggleHeading({ level: 3 }).run()"
    "paragraph" -> "e.chain().focus().setParagraph().run()"
    "bullet" -> "e.chain().focus().toggleBulletList().run()"
    "numbered" -> "e.chain().focus().toggleOrderedList().run()"
    "task" -> "e.chain().focus().toggleTaskList().run()"
    "quote" -> "e.chain().focus().toggleBlockquote().run()"
    "rule" -> "e.chain().focus().setHorizontalRule().run()"
    "codeblock" -> "e.chain().focus().toggleCodeBlock().run()"
    "bold" -> "e.chain().focus().toggleBold().run()"
    "italic" -> "e.chain().focus().toggleItalic().run()"
    "strike" -> "e.chain().focus().toggleStrike().run()"
    "code" -> "e.chain().focus().toggleCode().run()"
    "table" -> "e.chain().focus().insertTable({ rows: 2, cols: 2, withHeaderRow: true }).run()"
    // 链接需要用户输入 URL、页面没有图片扩展：从面板直接做只能假装成功，标灰更诚实。
    "link", "image" -> null
    else -> null
}

/** 段落式编辑器里做不了的命令 id（面板据此标灰并给「手打语法」提示）。 */
internal val markdownWebviewUnsupportedCommandIds: Set<String> =
    markdownCommands.map { it.id }.filter { markdownWebviewCommandScript(it) == null }.toSet()

/** 页头「格式」面板的分组顺序：命令表按组切开，面板照着画（评审 D-07）。 */
internal fun markdownCommandGroups(): List<Pair<MarkdownCommandGroup, List<MarkdownCommand>>> =
    MarkdownCommandGroup.entries.map { group ->
        group to markdownCommands.filter { it.group == group }
    }

/**
 * 撤销栈里的一帧：整篇文本 + 选区。
 *
 * 存整篇而不是 diff：笔记是纯文本、一篇几十 KB，几十步历史的内存代价可忽略；
 * diff 的坐标换算一旦出错（投影/折叠标记参与其中）就会撤销到错位置，得不偿失。
 */
internal data class MarkdownHistoryEntry(val text: String, val selection: TextRange)

/**
 * 编辑器本地的撤销/重做栈（评审 D-13）。
 *
 * 纯逻辑、不碰 Compose 状态，所以能在单测里钉住「连续打字合并成一步」「撤销后重做栈清空」
 * 这些边界。编辑器（[MarkdownDocumentEditor]）只在真正改字时调用 [record]。
 *
 * 合并规则：连续「单字符插入」（[isTypingChange]）且光标紧接上一次插入的位置，算同一步；
 * 换行、删除、命令插入、移动光标后打字都另起一步。这样一次撤销退掉一个词/一段输入，
 * 而不是一个字一个字退。
 */
internal class MarkdownHistory(private val limit: Int = 200) {
    private val undoStack = ArrayDeque<MarkdownHistoryEntry>()
    private val redoStack = ArrayDeque<MarkdownHistoryEntry>()

    /** 上一次连续打字的落点光标；null = 上一步不是打字（再打字要另起一步）。 */
    private var typingCursor: Int? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /**
     * 在改写之前记一帧。
     *
     * @param before 改写前的文本 + 选区
     * @param afterCursor 改写后的光标位置（打字合并要判断下一次插入是否紧接它）
     * @param typing 这次改动是不是单字符插入（见 [isTypingChange]）
     */
    fun record(before: MarkdownHistoryEntry, afterCursor: Int, typing: Boolean) {
        if (typing) {
            val previous = typingCursor
            if (previous != null && before.selection.min == previous) {
                // 同一串连续输入：不新增帧，只把落点往后挪；重做栈作废（历史分叉了）。
                typingCursor = afterCursor
                redoStack.clear()
                return
            }
        }
        undoStack.addLast(before)
        while (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
        typingCursor = if (typing) afterCursor else null
    }

    /** 撤销：返回要恢复的帧，并把当前状态压进重做栈；没得撤销返回 null。 */
    fun undo(current: MarkdownHistoryEntry): MarkdownHistoryEntry? {
        val target = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        typingCursor = null
        return target
    }

    /** 重做：返回要恢复的帧，并把当前状态压回撤销栈；没得重做返回 null。 */
    fun redo(current: MarkdownHistoryEntry): MarkdownHistoryEntry? {
        val target = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        typingCursor = null
        return target
    }

    /** 外部正文把编辑缓冲换掉（切笔记 / AI 补全回写）时清空历史：旧文本已经不可撤销。 */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
        typingCursor = null
    }
}

/**
 * 这次改动算不算「打字」：在折叠光标处插入一个非换行字符。
 *
 * 只在光标不动、前后文完全一致时成立——粘贴、删除、命令插入都会被判成「另起一步」，
 * 撤销一次就能退干净，不会出现「撤到一半把命令插的半截保留下来」。
 */
internal fun isTypingChange(before: TextFieldValue, after: TextFieldValue): Boolean {
    if (!before.selection.collapsed || !after.selection.collapsed) return false
    val at = before.selection.min
    if (at < 0 || at > before.text.length) return false
    if (after.text.length != before.text.length + 1) return false
    if (after.selection.min != at + 1) return false
    if (!after.text.startsWith(before.text.substring(0, at))) return false
    if (!after.text.endsWith(before.text.substring(at))) return false
    val inserted = after.text.getOrNull(at) ?: return false
    return inserted != '\n' && inserted != '\r'
}

/** 斜杠字符：半角 `/`，以及中文输入法打出的全角 `／`（评审 D-08：全角不认等于命令打不出来）。 */
internal fun isSlashChar(ch: Char): Boolean = ch == '/' || ch == '\uFF0F'

/**
 * `/` 前允许出现的字符（评审 D-08）。
 *
 * 行首、空白之后当然可以；**中文（CJK）之后也可以**——中文正文里连续打字时不会先敲空格，
 * 以前要求「前导空白」等于中文用户永远弹不出菜单（`正文/` 直接被当成路径）。
 * 仍然拒绝 ASCII 字母/数字之后，是为了不把 `10/3`、`docs/a.md` 这类内容误判成命令。
 */
internal fun slashAllowedBefore(prev: Char?): Boolean {
    if (prev == null) return true
    if (prev.isWhitespace()) return true
    return isCjkChar(prev)
}

/**
 * 是不是中文（含中文标点）字符：中日韩统一表意文字、扩展 A、兼容区，以及
 * 中日韩符号与标点、假名、全角形式。只用于「能不能在它后面唤起斜杠菜单」。
 */
internal fun isCjkChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x2E80..0x2EFF || // CJK 部首补充
        code in 0x3000..0x303F || // CJK 符号和标点
        code in 0x3040..0x30FF || // 平假名 / 片假名
        code in 0x3400..0x4DBF || // CJK 扩展 A
        code in 0x4E00..0x9FFF || // CJK 统一表意文字
        code in 0xF900..0xFAFF || // CJK 兼容表意文字
        code in 0xFF00..0xFFEF // 全角 / 半角形式（中文标点与全角字母）
}

/**
 * 斜杠触发：光标前一个字符正好是 `/`（或全角 `／`），且它在行首、空白之后或中文之后。
 *
 * 不做「打字打到一半的斜杠」判断，是因为 `10/3`、`docs/a.md` 这类内容太常见；
 * 拒绝 ASCII 字母/数字前导，才能把「打命令」和「写路径」分开（见 [slashAllowedBefore]）。
 */
internal fun slashTriggerStart(text: String, cursor: Int): Int? {
    if (cursor <= 0 || cursor > text.length) return null
    if (!isSlashChar(text[cursor - 1])) return null
    if (insideCodeFence(text, cursor)) return null
    val before = text.getOrNull(cursor - 2)
    if (!slashAllowedBefore(before)) return null
    return cursor - 1
}

/** 光标还在 `/{query}` 这段里就返回 query；移出去（或打了空格/换行/斜杠）返回 null。 */
internal fun slashQueryAt(text: String, slashStart: Int, cursor: Int): String? {
    if (slashStart < 0 || cursor <= slashStart || cursor > text.length) return null
    if (slashStart >= text.length || !isSlashChar(text[slashStart])) return null
    val query = text.substring(slashStart + 1, cursor)
    if (query.any { it.isWhitespace() || isSlashChar(it) }) return null
    return query
}

/**
 * 按 query 过滤命令：空的给全部，否则按「匹配得多像」排序。
 *
 * 排序规则：标签前缀 > 命令名前缀 > 别名前缀 > 标签包含 > 命令名包含 > 别名包含。
 * 这样敲 `b` 第一项就是粗体（而不是「代码块」），敲 `ct` 第一项是粗体、`picture`
 * 这类边缘命中排在后面——菜单默认选中第一项，排序直接决定回车插入了什么。
 */
internal fun filterMarkdownCommands(query: String): List<MarkdownCommand> {
    val keyword = query.trim().lowercase()
    if (keyword.isEmpty()) return markdownCommands
    data class Scored(val command: MarkdownCommand, val rank: Int)

    return markdownCommands.mapNotNull { command ->
        val label = command.label.lowercase()
        val rank = when {
            label.startsWith(keyword) -> 0
            command.id.startsWith(keyword) -> 1
            command.keywords.any { it.startsWith(keyword) } -> 2
            label.contains(keyword) -> 3
            command.id.contains(keyword) -> 4
            command.keywords.any { it.contains(keyword) } -> 5
            else -> return@mapNotNull null
        }
        Scored(command, rank)
    }.sortedWith(compareBy({ it.rank }, { it.command.id.length })).map { it.command }
}

/**
 * 选中命令：先把 `/{query}` 整段删掉，再把折叠光标放在 `/` 原来的位置，最后跑命令。
 *
 * 这样命令看到的正文是干净的（`**` 不会跟 `/粗` 粘在一起），插入的占位词也落在用户
 * 敲 `/` 的那一行。
 */
internal fun applySlashCommand(
    text: String,
    slashStart: Int,
    cursor: Int,
    command: MarkdownCommand,
): MarkdownEditResult {
    val hasToken = slashStart in 0 until text.length &&
        cursor > slashStart &&
        cursor <= text.length &&
        isSlashChar(text[slashStart])
    if (!hasToken) {
        return command.apply(text, TextRange(cursor.coerceIn(0, text.length)))
    }
    val cleared = text.removeRange(slashStart, cursor)
    return command.apply(cleared, TextRange(slashStart))
}

/** 光标是否落在围栏代码块里（```/~~~）：代码块里不唤起命令菜单。 */
internal fun insideCodeFence(text: String, cursor: Int): Boolean {
    var open = false
    var index = 0
    val limit = cursor.coerceIn(0, text.length)
    while (index < limit) {
        val lineEnd = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        val line = text.substring(index, lineEnd).trimStart()
        if (line.startsWith("```") || line.startsWith("~~~")) open = !open
        index = lineEnd + 1
    }
    return open
}

/** 当前是不是 macOS：快捷键说明按平台换符号（⌘ / ⇧ / ⌥）。 */
internal val shortcutUsesMacSymbols: Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/**
 * 把清单里的 `Ctrl/Cmd+Shift+X` 换成当前平台的写法：
 * macOS 是 `⇧⌘X`，其它平台是 `Ctrl+Shift+X`。
 *
 * [mac] 参数只给测试用，生产调用不用传。
 */
internal fun platformShortcutLabel(raw: String, mac: Boolean = shortcutUsesMacSymbols): String {
    if (!mac) return raw.replace("Ctrl/Cmd", "Ctrl")
    val parts = raw.split("+").map { it.trim() }.filter { it.isNotEmpty() }
    return buildString {
        // macOS 惯例：修饰键按 ⇧⌥⌘ 的顺序、字母放最后。
        if (parts.any { it == "Shift" }) append('⇧')
        if (parts.any { it == "Alt" }) append('⌥')
        if (parts.any { it == "Ctrl/Cmd" || it == "Ctrl" || it == "Cmd" }) append('⌘')
        for (part in parts) {
            when (part) {
                "Shift", "Alt", "Ctrl/Cmd", "Ctrl", "Cmd" -> Unit
                else -> append(part)
            }
        }
    }
}

/**
 * 「菜单」里的一行：动作在前、按键在后（人先找「我要做什么」，再顺便记快捷键）。
 *
 * [owned] 为 false 的是页面级快捷键（不在编辑器里分发）。
 */
internal data class ShortcutHint(
    val action: String,
    val keys: String,
    val owned: Boolean = true,
)

private fun jsonQuote(value: String): String = buildString {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            else -> append(ch)
        }
    }
    append('"')
}

/**
 * 段落式（WebView / Tiptap）编辑器里**真正生效**的键位清单（评审 D-05）。
 *
 * 和 [markdownShortcutHints] 分开：那份来自 [MarkdownKeys.kt] 的生效注册表，只有单文本
 * （Compose）编辑器在分发；WebView 的键盘由 Tiptap 内置键位 + 页面 JS 桥（tools/web-editor）
 * 决定，设置页里用户自定义的 17 条键位在这里一条都不生效。所以这里只列能在 WebView 里
 * 按出效果的键，一条无效的都不放。
 *
 * 键位来源：Tiptap 3 StarterKit 各扩展的 `addKeyboardShortcuts`（Mod-B / Mod-I /
 * Mod-Shift-s / Mod-e / Mod-z / Mod-Shift-z / Mod-Shift-7,8 / Mod-Shift-b / Mod-Alt-c /
 * Mod-Alt-1..6、Shift-Enter 软换行），以及 main.js 里 capture 的页面级键。
 */
internal fun webviewShortcutHints(): List<ShortcutHint> = buildList {
    // 页面级：WebView 有焦点时由页面 JS capture 后转给宿主（save / newNote / menu）。
    add(ShortcutHint(action = "保存", keys = platformShortcutLabel("Ctrl/Cmd+S"), owned = false))
    add(ShortcutHint(action = "新建笔记", keys = platformShortcutLabel("Ctrl/Cmd+N"), owned = false))
    add(ShortcutHint(action = "打开 / 关闭这份菜单", keys = platformShortcutLabel("Ctrl/Cmd+/"), owned = false))
    // 编辑器键位：Tiptap 内置。
    // 只列「按下去确定有反应」的键：Tiptap 的删除线是 Ctrl/Cmd+Shift+S，会被页面桥接
    // 的 Cmd+S（保存）先抢走；Shift+数字的列表键和 Alt 组合在不同键盘布局下不保证命中，
    // 所以宁可不写——列表/代码块用 `/` 斜杠菜单插入就够了，别再造一份假说明书。
    add(ShortcutHint(action = "粗体", keys = platformShortcutLabel("Ctrl/Cmd+B")))
    add(ShortcutHint(action = "斜体", keys = platformShortcutLabel("Ctrl/Cmd+I")))
    add(ShortcutHint(action = "行内代码", keys = platformShortcutLabel("Ctrl/Cmd+E")))
    add(ShortcutHint(action = "撤销", keys = platformShortcutLabel("Ctrl/Cmd+Z")))
    add(ShortcutHint(action = "重做", keys = platformShortcutLabel("Ctrl/Cmd+Shift+Z")))
    add(ShortcutHint(action = "一级 / 二级 / 三级标题", keys = platformShortcutLabel("Ctrl/Cmd+Alt+1 / 2 / 3")))
    add(ShortcutHint(action = "引用", keys = platformShortcutLabel("Ctrl/Cmd+Shift+B")))
    add(ShortcutHint(action = "软换行（不换段）", keys = "Shift+回车"))
    // 补全浮层与斜杠菜单：由页面 overlays 在 capture 阶段接管。
    add(ShortcutHint(action = "在光标处打开斜杠菜单", keys = "/"))
    add(ShortcutHint(action = "插入概念标注", keys = "[["))
    // 评审 D-06：`。。。` 是 AI 补全槽位的语法，菜单里必须有一句说明，否则只有老用户知道。
    add(ShortcutHint(action = "AI 补全（行尾输入 。。。 后按 Tab）", keys = "Tab"))
    add(ShortcutHint(action = "在命令 / 概念菜单里选择", keys = "↑ ↓ · 回车 / Tab"))
    add(ShortcutHint(action = "关掉浮层或这份菜单", keys = "Esc"))
}

/**
 * 段落式编辑器要不要显示「`。。。` AI 补全不可用」提示（评审 D-06）。
 *
 * 只有正文里真的出现槽位标记时才提示——用户没打算用这条语法，就不该常驻一条「不支持」。
 */
internal fun webviewNeedsAiFillNotice(body: String): Boolean = body.contains(AI_SLOT_MARKER)

/**
 * 给 WebView 页内「菜单」浮层的 JSON（评审 D-05）。
 *
 * 只推生效键位；末尾用一个空 items 的分组标题承载说明「当前编辑器不支持自定义键位」——
 * `tools/web-editor/src/ui/overlays.js` 只读 `title` 和 `items`，所以不用改 Web 资源构建链。
 * 说明里同时点明 `。。。` AI 补全只在单文本编辑器可用（评审 D-06：不做不了的承诺）。
 */
internal fun markdownWebviewMenuJson(): String {
    val hints = webviewShortcutHints()
    fun items(list: List<ShortcutHint>): String = list.joinToString(prefix = "[", postfix = "]") { hint ->
        "{\"action\":" + jsonQuote(hint.action) + ",\"keys\":" + jsonQuote(hint.keys) + "}"
    }
    // 评审 D-20：这份浮层只是**快捷键参考**（WebView 里没有可点的命令通道），
    // 明确告诉用户格式命令去页头「格式」面板点，不把说明书当操作面板。
    val note = "这份清单只是快捷键参考；要插入格式命令，点页头「格式」。" +
        "「。。。」AI 补全只在单文本编辑器可用（可在设置 → 编辑器切换）；" +
        "当前编辑器不支持自定义键位；正文左侧标记里普通段落显示为小圆点。"
    return "[{\"title\":\"页面\",\"items\":" + items(hints.filter { !it.owned }) + "}," +
        "{\"title\":\"编辑器\",\"items\":" + items(hints.filter { it.owned }) + "}," +
        "{\"title\":" + jsonQuote(note) + ",\"items\":[]}]"
}

/**
 * 单文本（Compose）编辑器的快捷键清单，按「格式快捷键 / 编辑操作 / 页面」分组（评审 D-21）。
 *
 * 三条口径（评审 D-21）：
 *  - **动作名只写动作**，不在动作里夹按键（`Tab / Shift+Tab 缩进` → `缩进 / 取消缩进`），
 *    按键统一放右边的键帽列；
 *  - **手势与快捷键分开**：`/`、`↑ ↓`、`Esc`、`Tab` 这些是按键手势，单列一组，
 *    不和 17 条「命令 + 快捷键」混排；
 *  - **去重**：同一「动作 + 按键」只保留一条（R2 之前清单里同一行出现过两次）。
 *
 * 编辑器键位从生效注册表来（[markdownShortcutHintLines]）：用户改过键位后清单立刻跟着变，
 * 不会出现「说明书写的和按键对不上」。页面级快捷键不归编辑器分发，固定列在最后一组。
 */
internal fun markdownShortcutHintGroups(
    bindings: List<MarkdownBinding> = defaultMarkdownBindings,
): List<Pair<String, List<ShortcutHint>>> = listOf(
    // 格式命令的快捷键：顺序跟 markdownCommands 走，菜单和斜杠菜单同序。
    "格式快捷键" to markdownShortcutHintLines(bindings),
    "编辑操作" to listOf(
        // 撤销/重做由单文本编辑器自己维护（评审 D-13），不占用户可覆盖的注册表键位。
        ShortcutHint(action = "撤销", keys = platformShortcutLabel("Ctrl/Cmd+Z")),
        ShortcutHint(action = "重做", keys = platformShortcutLabel("Ctrl/Cmd+Shift+Z")),
        ShortcutHint(action = "缩进 / 取消缩进", keys = "Tab / Shift+Tab"),
        // 评审 D-06：`。。。` 是 AI 补全槽位的语法，单文本的「菜单」里也写一句。
        ShortcutHint(action = "AI 补全这一行（行尾先输入 。。。）", keys = "Tab"),
        ShortcutHint(action = "在光标处打开命令菜单", keys = "/"),
        ShortcutHint(action = "在命令菜单里选择", keys = "↑ ↓ · 回车"),
        ShortcutHint(action = "自动续写列表 / 引用", keys = "回车"),
        ShortcutHint(action = "关掉命令菜单或这份菜单", keys = "Esc"),
    ),
    "页面" to listOf(
        ShortcutHint(action = "保存", keys = platformShortcutLabel("Ctrl/Cmd+S"), owned = false),
        ShortcutHint(action = "新建笔记", keys = platformShortcutLabel("Ctrl/Cmd+N"), owned = false),
        ShortcutHint(action = "打开 / 关闭这份菜单", keys = platformShortcutLabel("Ctrl/Cmd+/"), owned = false),
    ),
).map { (title, hints) ->
    // 去重放在这里：分组之间/组内都不允许出现同一「动作 + 按键」。
    title to hints.distinctBy { hint -> hint.action + "|" + hint.keys }
}

/**
 * 拍平的快捷键清单：页头菜单里按顺序列出所有分组。
 *
 * 保留平铺形态是为了「菜单里有没有这条」这类断言好写；分组标题见 [markdownShortcutHintGroups]。
 */
internal fun markdownShortcutHints(bindings: List<MarkdownBinding> = defaultMarkdownBindings): List<ShortcutHint> =
    markdownShortcutHintGroups(bindings).flatMap { it.second }
