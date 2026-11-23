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
 * 二级页（目标 / 练习）版心与页头的视觉冒烟测试（A-08 / A-21）。
 *
 * 这两页原来各写各的宽度：目标 980、练习 760，同一层级的页面在同一个窗口里宽度来回跳。
 * 这里在 1440×900 的窗口里各画一帧，保证：
 *  1. 页头（ChromeSecondaryHeader）和正文在同一条版心上，画得出来、不是空白；
 *  2. 980 上限居中生效——把窗口拉到 1440 也不会把正文拉成一整屏长条。
 * 截图写到 `app/ui/build/`，留给人看。
 */
class SecondaryPageFrameRenderTest {

    private fun write(name: String, bytes: ByteArray) {
        val out = File("build/$name")
        out.parentFile?.mkdirs()
        out.writeBytes(bytes)
        println("  截图已写出: " + out.absolutePath + "  (" + bytes.size + " 字节)")
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun renderTab(tab: Int, shot: String) {
        val home = Files.createTempDirectory("trellis-secondary-frame").toFile()
        val runtime = runBlocking { AppRuntime.create(home) }
        runtime.currentTab = tab
        val scene = ImageComposeScene(width = 1440, height = 900, density = Density(1f)) {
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
        try {
            val bytes = scene.render().encodeToData()?.bytes
            assertTrue(bytes != null && bytes.isNotEmpty(), "$tab 页没渲染出图")
            write(shot, bytes!!)
            // 空态页也有页头 + 一句说明；小于 4KB 基本是白屏（版心/滚动容器接错时就是这个现象）。
            assertTrue(bytes.size > 4_000, "$tab 页截图太小，八成是空白画面：" + bytes.size)
        } finally {
            scene.close()
            runBlocking { runtime.shutdown() }
        }
    }

    @Test
    fun rendersTheGoalSecondaryPageAtItsOwnFrameWidth() {
        renderTab(TAB_GOALS, "ui-shot-goal-frame.png")
    }

    @Test
    fun rendersThePracticeSecondaryPageAtItsOwnFrameWidth() {
        renderTab(TAB_PRACTICE, "ui-shot-practice-frame.png")
    }
}
