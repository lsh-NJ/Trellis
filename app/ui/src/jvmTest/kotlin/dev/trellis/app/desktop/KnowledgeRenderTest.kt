package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 知识库页的离屏渲染（P3 用）：先种几篇笔记，再画整页。
 *
 * 为什么不用 ShellRenderTest 里那个空态：空态只有一句话和一个按钮，
 * 看不出列表行、编辑器卡面、概念栏这些真正要改的东西。
 */
class KnowledgeRenderTest {

    private fun seedHome(): File {
        val home = Files.createTempDirectory("trellis-kb").toFile().apply { deleteOnExit() }
        val notes = File(home, "knowledge/notes").apply { mkdirs() }
        val now = "2026-11-24T20:00:00+08:00"

        fun note(id: String, title: String, concepts: String, body: String) {
            File(notes, "$id.md").writeText(
                buildString {
                    append("---\n")
                    append("title: ").append(title).append('\n')
                    append("created: ").append(now).append('\n')
                    append("updated: ").append(now).append('\n')
                    if (concepts.isNotEmpty()) append("concepts: ").append(concepts).append('\n')
                    append("---\n\n")
                    append(body)
                },
            )
        }

        note(
            "n1",
            "雾面玻璃的层级",
            "[雾面玻璃, 高程]",
            """
            # 雾面玻璃的层级

            用阴影切割模块，而不是画线。[[雾面玻璃]]的三条不变量：

            - 浅色是凸起，深色是凹陷
            - 需要强调的部分一定相对更浅
            - 警告块脱离这套体系，扁平化

            ## 高程

            [[高程]]只在浮层和胶囊上出现，内容层不加。
            """.trimIndent(),
        )
        note(
            "n2",
            "滑动胶囊的凹槽",
            "[滑动胶囊, 凹槽]",
            """
            # 滑动胶囊的凹槽

            浅色背景下，[[凹槽]]是深色块，阴影往槽里打。

            胶囊永远比槽更浅，阴影也投进槽里——这是[[滑动胶囊]]的全部规则。
            """.trimIndent(),
        )
        note(
            "n3",
            "排版与行距",
            threadIsOptionalConcepts(),
            """
            # 排版与行距

            行距加大一点，卡片里的行与行之间留一口气。

            文字不要全铺在同一个大背景上，分组要成块。
            """.trimIndent(),
        )
        return home
    }

    /** 空的 concepts 行：验证「有 frontmatter 但没概念」的笔记也能正常列出。 */
    private fun threadIsOptionalConcepts(): String = ""

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersKnowledgeWithNotes() {
        runBlocking {
            val runtime = AppRuntime.create(seedHome())
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                runtime.currentTab = TAB_KNOWLEDGE
                // tab 是全局对象里的状态，同进程里别的测试可能把它切到「网络」；这里钉回「笔记」。
                KnowledgeGraphViewState.tab = KnowledgeTab.Notes
                // 打开一篇笔记，渲染出真正的编辑器卡面（空态看不出正文区）。
                // 离屏环境起不了 WebView：切到 Compose 编辑器，才看得到正文排版。
                runtime.updateEditorMode(MARKDOWN_EDITOR_COMPOSE)
                runtime.openKnowledgeReveal("n1", 0, 0)
                val scene = ImageComposeScene(width = 2880, height = 1800, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        AppScreen(runtime)
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 5_000, "知识库页没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-knowledge.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath + " (" + bytes.size + " 字节)")
            } finally {
                runtime.shutdown()
            }
        }
    }
}
