package dev.trellis.app.desktop

import androidx.compose.ui.text.TextRange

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
 * 斜杠触发：光标前一个字符正好是 `/`，且它在行首或空白之后。
 *
 * 不做「打字打到一半的斜杠」判断，是因为 `10/3`、`docs/a.md` 这类内容太常见；
 * 要求 `/` 前面是空白（或行首），才能把「打命令」和「写路径」分开。
 */
internal fun slashTriggerStart(text: String, cursor: Int): Int? {
    if (cursor <= 0 || cursor > text.length) return null
    if (text[cursor - 1] != '/') return null
    if (insideCodeFence(text, cursor)) return null
    val before = cursor - 2
    if (before >= 0 && !text[before].isWhitespace()) return null
    return cursor - 1
}

/** 光标还在 `/{query}` 这段里就返回 query；移出去（或打了空格/换行）返回 null。 */
internal fun slashQueryAt(text: String, slashStart: Int, cursor: Int): String? {
    if (slashStart < 0 || cursor <= slashStart || cursor > text.length) return null
    if (slashStart >= text.length || text[slashStart] != '/') return null
    val query = text.substring(slashStart + 1, cursor)
    if (query.any { it.isWhitespace() || it == '/' }) return null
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
        text[slashStart] == '/'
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
    add(ShortcutHint(action = "在命令 / 概念菜单里选择", keys = "↑ ↓ · 回车 / Tab"))
    add(ShortcutHint(action = "关掉浮层或这份菜单", keys = "Esc"))
}

/**
 * 给 WebView 页内「菜单」浮层的 JSON（评审 D-05）。
 *
 * 只推生效键位；末尾用一个空 items 的分组标题承载说明「当前编辑器不支持自定义键位」——
 * `tools/web-editor/src/ui/overlays.js` 只读 `title` 和 `items`，所以不用改 Web 资源构建链。
 */
internal fun markdownWebviewMenuJson(): String {
    val hints = webviewShortcutHints()
    fun items(list: List<ShortcutHint>): String = list.joinToString(prefix = "[", postfix = "]") { hint ->
        "{\"action\":" + jsonQuote(hint.action) + ",\"keys\":" + jsonQuote(hint.keys) + "}"
    }
    val note = "当前编辑器不支持自定义键位；可在设置 → 编辑器切到「单文本」使用完整快捷键。"
    return "[{\"title\":\"页面\",\"items\":" + items(hints.filter { !it.owned }) + "}," +
        "{\"title\":\"编辑器\",\"items\":" + items(hints.filter { it.owned }) + "}," +
        "{\"title\":" + jsonQuote(note) + ",\"items\":[]}]"
}

/**
 * 编辑器自己处理的按键，和页面级快捷键一起显示在一张清单里（名称叫「菜单」）。
 *
 * 编辑器键位从生效注册表来（[markdownShortcutHintLines]）：用户改过键位后清单立刻跟着变，
 * 不会出现「说明书写的和按键对不上」。页面级快捷键不归编辑器分发，固定列在后面。
 */
internal fun markdownShortcutHints(bindings: List<MarkdownBinding> = defaultMarkdownBindings): List<ShortcutHint> =
    buildList {
        addAll(markdownShortcutHintLines(bindings))
        add(ShortcutHint(action = "保存", keys = platformShortcutLabel("Ctrl/Cmd+S"), owned = false))
        add(ShortcutHint(action = "新建笔记", keys = platformShortcutLabel("Ctrl/Cmd+N"), owned = false))
        add(ShortcutHint(action = "打开 / 关闭这份菜单", keys = platformShortcutLabel("Ctrl/Cmd+/"), owned = false))
        add(ShortcutHint(action = "在光标处打开命令菜单", keys = "/"))
        add(ShortcutHint(action = "在命令菜单里选择", keys = "↑ ↓ · 回车"))
        add(ShortcutHint(action = "自动续写列表 / 引用", keys = "回车"))
        add(ShortcutHint(action = "Tab / Shift+Tab 缩进", keys = "Tab / Shift+Tab"))
        add(ShortcutHint(action = "关掉命令菜单或这份菜单", keys = "Esc"))
    }
