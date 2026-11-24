package dev.trellis.app.desktop

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * R4 知识库/编辑器 P2 收尾（评审 D-19/20/21/23/27/28/29/30/31/32/33/34）。
 *
 * 界面外观（chip 层级、版心宽度、空态按钮）由离屏/人工验收；这里钉住能纯函数化的契约：
 * 目录计数是总数不是可见行数、快捷键清单分组去重、任务清单符号统一、导出不再出现两个 H1、
 * 搜索防抖窗口在 200–300ms、WebView 菜单明确指向页头「格式」面板。
 */
class R4KnowledgeTest {

    private val nowMs: Long = Instant.parse("2026-11-24T12:00:00Z").toEpochMilli()

    private fun note(title: String, body: String): KnowledgeNote = KnowledgeNote(
        id = "n_r4",
        title = title,
        body = body,
        createdAt = nowMs,
        updatedAt = nowMs,
    )

    // ---- D-31 标题模型：目录含标题 + 导出不重复 H1 ----

    @Test
    fun exportDoesNotAddASecondLevelOneHeading() {
        // 正文已经用 H1 当下一个标题（哪怕和笔记标题不同名），导出不再补一个 H1，
        // 否则文件里会同时出现「笔记标题 H1」和「正文 H1」两个一级标题。
        val markdown = exportNoteMarkdown(note("长笔记", "# 别人的标题\n\n正文"))
        assertEquals("# 别人的标题\n\n正文\n", markdown)
    }

    @Test
    fun exportStillKeepsTheTitleWhenBodyOnlyHasSubheadings() {
        // 正文只有 ## 及以下时标题不在正文里，导出仍要把笔记标题补成唯一的 H1。
        val markdown = exportNoteMarkdown(note("长笔记", "## 公式示例\n\n正文"))
        assertTrue(markdown.startsWith("# 长笔记\n\n## 公式示例"))
        assertEquals(1, Regex("(?m)^# ").findAll(markdown).count())
    }

    @Test
    fun outlineCountsAllHeadingsNotJustVisibleRows() {
        // 评审 D-27：折叠以后可见行变少，但目录头部的计数必须是标题总数。
        val roots = parseOutline("# 一\n\n## 一.1\n\n### 一.1.1\n\n## 一.2\n")
        assertEquals(4, countOutlineItems(roots))
        val allRows = flattenOutline(roots, emptySet())
        val collapsedRows = flattenOutline(roots, setOf(roots.first().offset, roots.first().children.first().offset))
        assertEquals(4, allRows.size)
        assertTrue(collapsedRows.size < allRows.size, "折叠后可见行应该变少")
        assertEquals(4, countOutlineItems(roots), "计数不能跟着折叠变")
    }

    // ---- D-21 快捷键清单：分组 + 去重 + 动作名不夹按键 ----

    @Test
    fun shortcutGroupsAreDedupedAndKeepActionNamesFreeOfKeys() {
        val groups = markdownShortcutHintGroups(defaultMarkdownBindings)
        assertEquals(listOf("格式快捷键", "编辑操作", "页面"), groups.map { it.first })
        val all = groups.flatMap { it.second }
        assertEquals(all.size, all.map { it.action + "|" + it.keys }.distinct().size, "清单里不该有重复行")
        // 动作名只写动作：缩进这一行的动作不该再复读一遍按键（评审 D-21 的反例）。
        val indent = all.first { it.keys == "Tab / Shift+Tab" }
        assertEquals("缩进 / 取消缩进", indent.action)
        assertFalse(indent.action.contains("Tab"), "动作名里不该夹按键")
        // 按键放在键帽列：每条动作与按键都不为空。
        for (hint in all) {
            assertTrue(hint.action.isNotBlank())
            assertTrue(hint.keys.isNotBlank())
        }
    }

    @Test
    fun gestureHintsStayInTheirOwnGroup() {
        // 手势（/、↑ ↓、Esc、Tab）和 17 条格式快捷键分开放：格式组只装命令标签。
        val groups = markdownShortcutHintGroups(defaultMarkdownBindings)
        val format = groups.first { it.first == "格式快捷键" }.second
        val gesture = groups.first { it.first == "编辑操作" }.second
        assertEquals(defaultMarkdownBindings.size, format.size)
        assertTrue(format.none { it.keys == "Tab / Shift+Tab" })
        assertTrue(gesture.any { it.keys == "Tab / Shift+Tab" })
        assertTrue(gesture.any { it.action.contains("AI 补全") && it.action.contains("。。。") })
    }

    // ---- D-20 菜单：命令可点 + WebView 明确指向「格式」 ----

    @Test
    fun webviewMenuPointsAtTheFormatPanelInsteadOfPretendingToBeCommands() {
        val menu = markdownWebviewMenuJson()
        assertTrue(menu.contains("页头「格式」"), "WebView 浮层只是快捷键参考，要指路到格式面板")
        // 可执行命令仍然给全（链接/图片两条除外），这样工具栏/页头按钮有同一张表。
        val executable = markdownCommands.filter { it.id !in markdownWebviewUnsupportedCommandIds }
        assertTrue(executable.isNotEmpty())
        assertTrue(executable.all { markdownWebviewCommandScript(it.id) != null })
    }

    // ---- D-29 gutter：任务清单符号和段落式编辑器统一 ----

    @Test
    fun taskListUsesTheSameCheckboxMarkerAsTheWebEditor() {
        val paragraphs = groupDocumentParagraphs(
            scanDocumentLines("- [ ] 待办\n- [x] 已完成\n\n- 普通列表\n\n普通正文段落\n"),
        )
        val markers = paragraphs.map { it.marker }
        assertTrue(markers.contains("\u2611"), "任务清单画 ☑（和 Tiptap 的 taskList 一致）")
        assertTrue(markers.contains("\u2022"), "普通无序列表仍是 •")
        assertTrue(markers.contains("\u00B6"), "普通段落的标记仍由 paragraphMarker 给出（绘制层跳过）")
    }

    // ---- D-33 搜索防抖 ----

    @Test
    fun searchDebounceWindowIsInTheReviewedRange() {
        assertTrue(
            KNOWLEDGE_SEARCH_DEBOUNCE_MS in 200L..300L,
            "评审要求 200–300ms 防抖，实际 $KNOWLEDGE_SEARCH_DEBOUNCE_MS",
        )
    }
}
