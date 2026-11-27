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
 * 对话页样张（带真实消息）：用户气泡、助手回复、过程行。
 *
 * 空态看不出「二级背景 + 纯白重点组件」的层级，所以这里先种一段会话再画。
 */
class ChatPageRenderTest {

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersLongChatForEdgeFade() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-chatlong").toFile().apply { deleteOnExit() }
            val now = System.currentTimeMillis()
            val lines = mutableListOf<ChatLine>()
            var id = 1L
            repeat(10) { round ->
                lines += ChatLine(
                    id = id++,
                    role = ChatRole.User,
                    text = "第 " + (round + 1) + " 个问题：帮我把这一段计划重新排一下，别把周末占满。",
                    atMs = now - (600 - round * 10) * 1000L,
                )
                lines += ChatLine(
                    id = id++,
                    role = ChatRole.Assistant,
                    text = "第 " + (round + 1) + " 个回答：已经按周三、周四排好，周末留空。",
                    atMs = now - (590 - round * 10) * 1000L,
                )
            }
            val session = ChatSession(
                id = "c-long",
                title = "长对话",
                createdAt = now - 900_000,
                updatedAt = now,
                lines = lines,
            )
            ChatStore(home).save(session)
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                runtime.currentTab = TAB_CHAT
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
                assertTrue(bytes != null && bytes.size > 5_000)
                val out = File("build/ui-shot-chat-long.png")
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersChatWithMessages() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-chatpage").toFile().apply { deleteOnExit() }
            val now = System.currentTimeMillis()
            val trace = ChatToolTrace(
                tool = "read_plan",
                description = "读学习计划",
                arguments = "{}",
                result = "{\"units\": 12}",
                isError = false,
            )
            val session = ChatSession(
                id = "c1",
                title = "这周欠的节点怎么排",
                createdAt = now - 600_000,
                updatedAt = now - 60_000,
                lines = listOf(
                    ChatLine(id = 1, role = ChatRole.User, text = "帮我把这周欠的节点重排一下，别把周末占满。", atMs = now - 600_000),
                    ChatLine(id = 2, role = ChatRole.Step, text = "思考：先看这周哪些节点还没做。\n逾期两天，挪到周三周四更稳。", atMs = now - 590_000),
                    ChatLine(id = 3, role = ChatRole.Step, text = "", tool = trace, atMs = now - 580_000),
                    ChatLine(
                        id = 4,
                        role = ChatRole.Assistant,
                        text = "我把这周欠的两个节点挪到了周三和周四，周末空着。",
                        atMs = now - 570_000,
                    ),
                ),
            )
            ChatStore(home).save(session)

            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                runtime.currentTab = TAB_CHAT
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
                assertTrue(bytes != null && bytes.size > 5_000, "对话页没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-chat-page.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }
}
