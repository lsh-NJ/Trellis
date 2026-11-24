package dev.trellis.app.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R3 知识库/编辑器收尾（评审 D-06/08/11/12/14/16/17/18，A-04）里能纯函数化的部分。
 *
 * 界面外观（颜色、灰按钮、提示条）由离屏渲染/人工验收；这里钉住「行为契约」：
 * 中文后能弹斜杠菜单、点击空白不改正文、空态按搜索分流、WebView 不假装支持 AI 补全、
 * 标题行高必须比正文高一档。
 */
class R3KnowledgeTest {

    // ---- D-08 斜杠菜单：中文前导与全角斜杠 ----

    @Test
    fun slashOpensAfterChineseText() {
        assertEquals(2, slashTriggerStart("中文/", 3))
        assertEquals(3, slashTriggerStart("中文\n/", 4))
        // 中文标点（文字角色）之后也可以，中文输入法里很常见。
        assertEquals(2, slashTriggerStart("好，/", 3))
    }

    @Test
    fun fullwidthSlashOpensTheMenu() {
        val text = "中文／"
        assertEquals(2, slashTriggerStart(text, text.length))
        assertEquals(0, slashTriggerStart("／", 1))
        // 全角斜杠后的过滤词照常读出来，选中命令时整段被删掉。
        assertEquals("bt", slashQueryAt("／bt", 0, 3))
        val result = applySlashCommand("中文／h1", 2, 5, markdownCommand("h1")!!)
        assertTrue(result.text.startsWith("# "))
        assertFalse(result.text.contains("／"))
    }

    @Test
    fun slashAfterAsciiLettersOrDigitsStillDoesNotOpen() {
        // 放宽的前导只包括中文：路径/分数不能误弹菜单。
        assertNull(slashTriggerStart("10/3", 3))
        assertNull(slashTriggerStart("docs/a.md", 5))
        assertNull(slashTriggerStart("v1／", 3))
    }

    // ---- D-12 空白点击：只移光标，不改正文 ----

    @Test
    fun clickingBelowTextOnlyMovesTheCaret() {
        val before = TextFieldValue("正文第一段\n\n第二段", TextRange(0))
        val after = caretAtEnd(before)
        // 文本一字不改（不插换行 → 不会触发自动保存/撤销帧），只把光标放到末尾。
        assertEquals(before.text, after.text)
        assertEquals(TextRange(before.text.length), after.selection)
    }

    @Test
    fun caretAtEndIsIdempotentWhenAlreadyAtTheEnd() {
        val value = TextFieldValue("正文", TextRange(2))
        assertEquals(value, caretAtEnd(value))
    }

    @Test
    fun belowTextBottomUsesTheClickTolerance() {
        // 最后一行底部 y=100：点 101 仍在文字上，点 120 才算空白。
        assertFalse(isBelowTextBottom(101f, 100f, 8f))
        assertTrue(isBelowTextBottom(120f, 100f, 8f))
    }

    @Test
    fun newParagraphAtEndStillExistsForDoubleClick() {
        // 双击末尾空白/回车仍要能另起一段（需求里保留的入口）。
        val value = newParagraphAtEnd(TextFieldValue("正文", TextRange(2)))
        assertEquals("正文\n\n", value.text)
    }

    // ---- D-06 `。。。` AI 补全说明：WebView 不假装支持 ----

    @Test
    fun webviewMenuExplainsAiFillAndOnlyOnCompose() {
        val menu = markdownWebviewMenuJson()
        assertTrue(menu.contains("。。。"), "菜单里要写清 AI 补全的语法")
        assertTrue(menu.contains("单文本"), "要说明只有单文本编辑器能补")
        // 段落式提示条只在正文出现槽位时出现，平时不占一行。
        assertFalse(webviewNeedsAiFillNotice("普通正文"))
        assertTrue(webviewNeedsAiFillNotice("RAG 的定义：。。。"))
    }

    @Test
    fun composeMenuListsTheAiFillGesture() {
        val hints = markdownShortcutHints()
        assertTrue(
            hints.any { it.action.contains("。。。") && it.action.contains("AI 补全") },
            "单文本编辑器的「菜单」里要有 AI 补全的语法说明",
        )
    }

    // ---- D-11 标题行高/字号阶梯 ----

    @Test
    fun headingScaleIsStrictlyDescending() {
        val scales = (1..6).map(::markdownHeadingScale)
        assertEquals(scales.sortedDescending(), scales)
        assertTrue(scales.first() > 1f)
        assertEquals(1f, scales.last())
    }

    @Test
    fun editorHeadingLineHeightIsTallerThanBodyForTopLevels() {
        // 正文行高在编辑器里是 26sp；H1/H2/H3 必须各自比正文高一档（标题不再被 26sp 锁死）。
        val body = 26f
        for (level in 1..3) {
            val lineHeight = editorHeadingLineHeightSp(level, 16f)
            assertTrue(lineHeight > body, "H$level 行高 $lineHeight 应大于正文 $body")
        }
        // 级别越高留白越多：H1 > H2 > H3 > H4。
        val heights = (1..4).map { editorHeadingLineHeightSp(it, 16f) }
        assertEquals(heights.sortedDescending(), heights)
    }

    @Test
    fun editorHeadingLineHeightFollowsTheThemeFontSize() {
        // 主题/用户字号缩放时行高跟着走，不能写死成 26sp。
        val small = editorHeadingLineHeightSp(1, 14f)
        val large = editorHeadingLineHeightSp(1, 20f)
        assertTrue(large > small)
    }

    // ---- D-11 离屏渲染：标题段落样式（ParagraphStyle 行高）不能把编辑器渲染搞崩 ----

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersHeadingParagraphStyleWithoutCrashing() {
        val home = Files.createTempDirectory("trellis-r3-knowledge-ui").toFile().apply { deleteOnExit() }
        val runtime = runBlocking { AppRuntime.create(home) }
        val body = "# 一级标题\n\n正文一段，用来对比标题行高与段前留白。\n\n## 二级标题\n\n正文二。"
        val scene = ImageComposeScene(width = 1200, height = 600, density = Density(2f)) {
            AppTheme(
                prefs = runtime.uiPrefs,
                themeScheme = runtime.themeScheme(dark = false),
                dark = false,
                chrome = runtime.chromeStyle(),
                extra = runtime.extraColors(dark = false),
            ) {
                MarkdownDocumentEditor(
                    noteId = "note-r3-heading",
                    body = body,
                    onBodyChange = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        repeat(3) { scene.render() }
        val image = scene.render()
        scene.close()
        val out = File("build/ui-shot-r3-heading.png")
        out.parentFile.mkdirs()
        val bytes = image.encodeToData()?.bytes ?: error("PNG 编码失败")
        out.writeBytes(bytes)
        runBlocking { runtime.shutdown() }
        assertTrue(bytes.size > 5_000, "标题渲染截图像素太少：" + bytes.size)
    }

    // ---- D-18 空态：按「有没有搜索」分流 ----

    @Test
    fun noteListEmptyHintDistinguishesNoNotesFromNoMatches() {
        val noNotes = noteListEmptyHint("")
        val noMatches = noteListEmptyHint("不存在的关键词")
        assertTrue(noNotes.contains("还没有笔记"))
        assertTrue(noMatches.contains("没有匹配"))
        assertNotEquals(noNotes, noMatches)
        // 只有空白也算「没在搜索」。
        assertEquals(noNotes, noteListEmptyHint("   "))
    }
}
