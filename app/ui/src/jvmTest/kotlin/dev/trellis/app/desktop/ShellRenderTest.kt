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
 * 外壳 + 各一级页的离屏渲染（P2 用）。
 *
 * 和图样测试的分工：那边只画一个组件，这边画**整扇窗**（导航 + 页头 + 版心 + 页面本身），
 * 所以能看见外壳改动的真实效果。
 */
class ShellRenderTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-shell").toFile().apply { deleteOnExit() }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun shoot(runtime: AppRuntime, tab: Int, label: String): ByteArray {
        runtime.currentTab = tab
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
        return try {
            val bytes = scene.render().encodeToData()?.bytes
            assertTrue(bytes != null && bytes.size > 5_000, label + " 没渲染出图：" + bytes?.size)
            val out = File("build/ui-shot-shell-" + label + ".png")
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("  截图: " + out.absolutePath + " (" + bytes.size + " 字节)")
            bytes
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersShellOnEveryTopPage() {
        runBlocking {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
            shoot(runtime, TAB_TASKS, "tasks")
            shoot(runtime, TAB_KNOWLEDGE, "knowledge")
            shoot(runtime, TAB_ACTIVITY, "activity")
            shoot(runtime, TAB_CHAT, "chat")
        } finally {
            runtime.shutdown()
        }
        }
    }
}
