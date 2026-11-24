package dev.trellis.app.desktop

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R2-A 编辑器纯逻辑（评审 D-07/D-13/D-24/D-26）。
 *
 * 三块都不碰 UI：
 *  - [MarkdownHistory]：撤销/重做的合并与分叉规则（D-13）；
 *  - [markdownCommandGroups]：页头「格式」面板读的是不是那唯一一份命令表（D-07）；
 *  - 状态条/提示条的文案口径（D-24/D-26）。
 */
class MarkdownEditorR2Test {

    // ---- D-13：撤销/重做栈 ----

    private fun entry(text: String, cursor: Int = text.length) =
        MarkdownHistoryEntry(text, TextRange(cursor))

    @Test
    fun `连续打字合并成一步撤销`() {
        val history = MarkdownHistory()
        // "" -> "a" -> "ab" -> "abc"：三次单字符插入，光标一路往后。
        history.record(entry("", 0), afterCursor = 1, typing = true)
        history.record(entry("a", 1), afterCursor = 2, typing = true)
        history.record(entry("ab", 2), afterCursor = 3, typing = true)
        assertEquals(1, countUndoSteps(history))
        // 一次撤销回到空文档。
        assertEquals("", history.undo(entry("abc", 3))?.text)
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)
    }

    @Test
    fun `光标跳走再打字会另起一步`() {
        val history = MarkdownHistory()
        history.record(entry("", 0), afterCursor = 1, typing = true)
        history.record(entry("a", 1), afterCursor = 2, typing = true)
        // 光标回到开头再插入：和上一次落点（2）不连续，另起一步。
        history.record(entry("ab", 0), afterCursor = 1, typing = true)
        assertEquals(2, countUndoSteps(history))
    }

    @Test
    fun `换行和命令插入各算一步`() {
        val history = MarkdownHistory()
        history.record(entry("", 0), afterCursor = 1, typing = true)
        // 回车不是单字符插入（typing=false）。
        history.record(entry("a", 1), afterCursor = 2, typing = false)
        history.record(entry("a\n", 2), afterCursor = 5, typing = false)
        assertEquals(3, countUndoSteps(history))
    }

    @Test
    fun `撤销后新编辑会清掉重做栈`() {
        val history = MarkdownHistory()
        history.record(entry("", 0), afterCursor = 1, typing = false)
        history.undo(entry("a", 1))
        assertTrue(history.canRedo)
        history.record(entry("a", 1), afterCursor = 2, typing = false)
        assertFalse(history.canRedo, "历史分叉后旧的重做分支必须作废")
    }

    @Test
    fun `重做把状态压回撤销栈`() {
        val history = MarkdownHistory()
        history.record(entry("", 0), afterCursor = 1, typing = false)
        val undo = history.undo(entry("a", 1))
        assertEquals("", undo?.text)
        val redo = history.redo(entry("", 0))
        assertEquals("a", redo?.text)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `空栈撤销重做都返回 null`() {
        val history = MarkdownHistory()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertNull(history.undo(entry("x")))
        assertNull(history.redo(entry("x")))
    }

    @Test
    fun `历史有上限且 clear 清空`() {
        val history = MarkdownHistory(limit = 3)
        for (index in 0 until 10) {
            history.record(entry("t$index"), afterCursor = index, typing = false)
        }
        assertEquals(3, countUndoSteps(history))
        history.clear()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `单字符插入判定打字`() {
        val before = TextFieldValue("ab", TextRange(1))
        val after = TextFieldValue("axb", TextRange(2))
        assertTrue(isTypingChange(before, after))
    }

    @Test
    fun `粘贴换行删除和选区都不算单字符打字`() {
        // 粘贴多个字符
        assertFalse(isTypingChange(TextFieldValue("a", TextRange(1)), TextFieldValue("ahello", TextRange(6))))
        // 插入换行
        assertFalse(isTypingChange(TextFieldValue("a", TextRange(1)), TextFieldValue("a\n", TextRange(2))))
        // 删除
        assertFalse(isTypingChange(TextFieldValue("ab", TextRange(2)), TextFieldValue("a", TextRange(1))))
        // 有选区时替换
        assertFalse(isTypingChange(TextFieldValue("ab", TextRange(0, 2)), TextFieldValue("x", TextRange(1))))
    }

    /** 反复 undo 数出一共能退几步（用完再把栈恢复原样，避免影响后续断言）。 */
    private fun countUndoSteps(history: MarkdownHistory): Int {
        var steps = 0
        var current = entry("current")
        while (true) {
            val target = history.undo(current) ?: break
            steps++
            current = target
        }
        repeat(steps) { history.redo(current)?.let { current = it } }
        return steps
    }

    // ---- D-07：格式面板读的就是那一份命令表 ----

    @Test
    fun `格式面板覆盖命令表全部命令且分组齐全`() {
        val groups = markdownCommandGroups()
        assertEquals(MarkdownCommandGroup.entries.size, groups.size)
        val ids = groups.flatMap { it.second }.map { it.id }
        assertEquals(markdownCommands.map { it.id }.sorted(), ids.sorted(), "面板不能漏命令也不能自己造命令")
        for ((group, commands) in groups) {
            assertTrue(commands.isNotEmpty(), "分组 ${group.label} 不该是空的")
            assertTrue(commands.all { it.group == group })
        }
    }

    @Test
    fun `单文本菜单列出撤销和重做`() {
        val hints = markdownShortcutHints(defaultMarkdownBindings)
        assertTrue(hints.any { it.action == "撤销" }, "菜单里要有撤销（D-13）")
        assertTrue(hints.any { it.action == "重做" }, "菜单里要有重做（D-13）")
        // 这两条由编辑器自己分发，属于「编辑器」组而不是页面级快捷键。
        assertTrue(hints.first { it.action == "撤销" }.owned)
        assertTrue(hints.first { it.action == "重做" }.owned)
    }

    @Test
    fun `段落式编辑器能执行的命令都有 Tiptap 脚本`() {
        // 页面暴露了 window.__trellisEditor（main.js 末尾），宿主才能从格式面板执行命令；
        // 这里钉住「除了明确做不到的两条，其余命令都有脚本」，避免以后加命令忘了映射。
        val executable = markdownCommands.filter { it.id !in markdownWebviewUnsupportedCommandIds }
        assertEquals(
            listOf("image", "link"),
            markdownWebviewUnsupportedCommandIds.sorted(),
            "段落式里只应该有链接/图片两条做不到（需要 URL / 没有图片扩展）",
        )
        for (command in executable) {
            val script = markdownWebviewCommandScript(command.id)
            assertTrue(script != null, "命令 ${command.id} 缺少 WebView 执行脚本")
            assertTrue(script.contains("e.chain().focus()"), "脚本要先聚焦再执行：$script")
        }
        assertNull(markdownWebviewCommandScript("no-such-command"))
    }

    // ---- D-24：字符数口径 + 保存状态相对时间 ----

    @Test
    fun `字符数口径写明含标记`() {
        assertEquals("0 字符（含标记）", knowledgeCharCountLabel(""))
        // `**粗**` 数的是原文 5 个字符（两个 * + 一个字 + 两个 *），不是渲染后的 1 个字。
        assertEquals("5 字符（含标记）", knowledgeCharCountLabel("**粗**"))
    }

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millisAt(text: String): Long =
        ZonedDateTime.parse(text + "+08:00[Asia/Shanghai]").toInstant().toEpochMilli()

    @Test
    fun `保存状态按远近显示刚刚与分钟`() {
        val now = millisAt("2026-11-23T10:00:00")
        assertEquals("已保存 · 刚刚", knowledgeSavedLabel(now - 10_000L, now, zone))
        assertEquals("已保存 · 5 分钟前", knowledgeSavedLabel(now - 5 * 60_000L, now, zone))
    }

    @Test
    fun `保存状态今天显示钟点、隔天显示日期`() {
        val now = millisAt("2026-11-23T10:00:00")
        assertEquals("已保存 · 08:30", knowledgeSavedLabel(millisAt("2026-11-23T08:30:00"), now, zone))
        assertEquals("已保存 · 11-22 23:10", knowledgeSavedLabel(millisAt("2026-11-22T23:10:00"), now, zone))
    }

    @Test
    fun `未来时间不显示负数`() {
        val now = millisAt("2026-11-23T10:00:00")
        // 时钟误差导致 savedAt 比 now 大时，按「刚刚」处理。
        assertEquals("已保存 · 刚刚", knowledgeSavedLabel(now + 2_000L, now, zone))
    }

    // ---- D-26：提示条错误分类与超时 ----

    @Test
    fun `导入失败走错误色`() {
        assertTrue(knowledgeMessageIsError("导入失败：读不进文件（权限不足）"))
        assertTrue(knowledgeMessageIsError("保存失败：写不进 /x/notes"))
        assertTrue(knowledgeMessageIsError("AI 补全失败：这次没补上，可以再试一次"))
    }

    @Test
    fun `成功与中性提示不是错误`() {
        assertFalse(knowledgeMessageIsError("已导入「笔记」"))
        assertFalse(knowledgeMessageIsError("已保存"))
        assertFalse(knowledgeMessageIsError("已删除「概念」的标注（原文保留）"))
        // 正文里出现「失败」二字但前缀不是错误类型时，不该染红。
        assertFalse(knowledgeMessageIsError("「失败是成功之母」已加入概念库"))
    }

    @Test
    fun `提示条 3 到 4 秒自动消失`() {
        assertTrue(
            KNOWLEDGE_NOTICE_TIMEOUT_MS in 3_000L..4_000L,
            "评审 D-26 要求 3–4 秒，当前 $KNOWLEDGE_NOTICE_TIMEOUT_MS",
        )
    }
}
