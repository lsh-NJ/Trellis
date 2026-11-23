package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 「菜单」清单按编辑器生成（评审 D-05）。
 *
 * WebView（段落式）默认编辑器里，单文本编辑器的 17 条自定义键位一条都不生效；
 * 清单不能再把那份说明书直接摆出来。这里钉三件事：
 *  1. WebView 清单里有真正生效的页面键 / Tiptap 键；
 *  2. WebView 清单里没有只在单文本编辑器里才生效的键；
 *  3. 末尾带「当前编辑器不支持自定义键位」说明，并且它是空 items 的说明段（不改 Web 资源就能渲染）。
 */
class KnowledgeEditorMenuTest {

    /** 清单里的按键按当前平台渲染（macOS 是 ⌘/⇧），断言也要走同一个函数。 */
    private fun keys(raw: String): String = platformShortcutLabel(raw)

    @Test
    fun webviewMenuListsEffectiveKeys() {
        val json = markdownWebviewMenuJson()
        // 页面级键（main.js capture 后转给宿主）
        assertTrue(json.contains("保存"), "WebView 菜单要有保存")
        assertTrue(json.contains(keys("Ctrl/Cmd+S")))
        // Tiptap 内置键
        assertTrue(json.contains(keys("Ctrl/Cmd+B")), "粗体在 Tiptap 里生效")
        assertTrue(json.contains(keys("Ctrl/Cmd+Z")), "撤销在 Tiptap 里生效")
        // 斜杠菜单与概念补全（overlays.js）
        assertTrue(json.contains("[["), "实际 json：$json")
    }

    @Test
    fun webviewMenuHidesComposeOnlyBindings() {
        val json = markdownWebviewMenuJson()
        // 这些是单文本编辑器 MarkdownKeys.kt 的默认键位，在 WebView 里按下没反应。
        val composeOnly = listOf(
            "Ctrl/Cmd+Shift+K", // 任务清单
            "Ctrl/Cmd+Shift+L", // 无序列表
            "Ctrl/Cmd+Shift+O", // 有序列表
            "Ctrl/Cmd+Shift+T", // 表格
            "Ctrl/Cmd+Shift+I", // 图片
            "Ctrl/Cmd+0", // 正文
            "Ctrl/Cmd+K", // 链接：单文本专属
        )
        for (raw in composeOnly) {
            assertFalse(json.contains(keys(raw)), "WebView 清单不该出现无效键位 " + keys(raw))
        }
    }

    @Test
    fun webviewMenuCarriesEditorSwitchHint() {
        val json = markdownWebviewMenuJson()
        assertTrue(json.contains("不支持自定义键位"), "WebView 菜单要有「不支持自定义键位」说明")
        assertTrue(json.contains("单文本"), "要告诉用户怎么拿到完整清单")
        assertTrue(json.contains("\"items\":[]"), "说明放成空 items 分组，不用改 Web 资源")
    }

    @Test
    fun webviewHintsHaveBothSectionsAndNoDuplicates() {
        val hints = webviewShortcutHints()
        assertTrue(hints.any { !it.owned }, "要有页面级快捷键")
        assertTrue(hints.any { it.owned }, "要有编辑器级快捷键")
        assertEquals(
            hints.size,
            hints.map { it.action + "|" + it.keys }.distinct().size,
            "清单里不该有重复行",
        )
    }

    @Test
    fun composeMenuKeepsFullShortcutList() {
        // 单文本（Compose）编辑器仍保留来自生效注册表的完整清单（17 条 + 页面/手势行）。
        val hints = markdownShortcutHints(defaultMarkdownBindings)
        assertTrue(hints.count { it.owned } >= defaultMarkdownBindings.size)
        assertTrue(hints.any { it.keys == platformShortcutLabel("Ctrl/Cmd+B") })
    }

    @Test
    fun emptyDocumentExamplesAreReadyToInsert() {
        // 空文档提示卡的 2–3 个示例：标签不重复、语法非空，点一下能直接填进正文（评审 D-04）。
        assertTrue(knowledgeWritingExamples.size in 2..3)
        assertEquals(
            knowledgeWritingExamples.size,
            knowledgeWritingExamples.map { it.label }.distinct().size,
        )
        for (example in knowledgeWritingExamples) {
            assertTrue(example.label.isNotBlank())
            assertTrue(example.snippet.isNotBlank())
        }
        assertTrue(knowledgeWritingExamples.any { it.snippet.startsWith("#") })
        assertTrue(knowledgeWritingExamples.any { it.snippet.contains("[[") })
        assertTrue(knowledgeWritingExamples.any { it.snippet.contains("。。。") })
    }
}
