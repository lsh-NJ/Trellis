package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 过程区样张：思考行与工具行在折叠/展开两种状态下的样子。
 *
 * 为什么单独拍：这些行只在「一轮正在进行」时出现，整页渲染里很难稳定复现。
 */
class ChatProcessRenderTest {

    private fun trace(tool: String, args: String, result: String, running: Boolean = false) =
        ChatToolTrace(
            tool = tool,
            description = tool,
            arguments = args,
            result = result,
            isError = false,
            running = running,
        )

    private fun step(id: Long, text: String = "", tool: ChatToolTrace? = null) =
        ChatLine(id = id, role = ChatRole.Step, text = text, tool = tool)

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersProcessRows() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-chat").toFile().apply { deleteOnExit() }
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                val steps = listOf(
                    step(
                        1,
                        "思考：先看计划里这周还有哪些节点没排。\n" +
                            "总分清一遍，再把落后的两天挪到周三周四。\n" +
                            "别把周末占满。",
                    ),
                    step(2, tool = trace("read_plan", "{\"planId\":\"pln_1\"}", "{\"units\": 12}")),
                    step(3, tool = trace("search_web", "{\"q\":\"雾面玻璃\"}", "3 条结果", running = true)),
                    step(4, "思考：接下来把这两条并进同一个会话。"),
                )
                val scene = ImageComposeScene(width = 1720, height = 1100, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        Column(Modifier.fillMaxSize().background(LocalTrellisTokens.current.colors.bg).padding(40.dp)) {
                            ProcessRows(
                                steps = steps,
                                running = true,
                                openStepId = null,
                                maxHeight = 900.dp,
                                onToggle = {},
                            )
                        }
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 3_000, "过程区没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-chat-process.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }
}
