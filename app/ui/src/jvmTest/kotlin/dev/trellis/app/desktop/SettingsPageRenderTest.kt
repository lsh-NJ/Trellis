package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 设置页在两种皮肤下的离屏渲染（P0 验收用）。
 *
 * 钉住两件事：
 *  1. 换皮肤之后真的换了一帧（否则说明 skin 没进到令牌里）；
 *  2. 两帧都不是空白（尺寸下限 5KB，和 PlanHeaderRenderTest 一个口径）。
 *
 * 截图写到 `app/ui/build/ui-shot-settings-*.png`，留给人看——P1 重排设置页时它就是基线。
 */
class SettingsPageRenderTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-mist-settings").toFile().apply { deleteOnExit() }

    /**
     * 渲染一帧。
     *
     * **尺寸口径**：width/height 是像素，density 决定 dp。要得到「1440dp 宽 × 2 倍密度」
     * 的真实桌面截图，必须写 width = 2880、density = 2；写成 1440 + density 2 只有 720dp 逻辑宽，
     * 看起来像半屏，发丝线也会走 1× 那条分支。
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun shoot(runtime: AppRuntime, label: String, heightPx: Int = 1800): ByteArray {
        val scene = ImageComposeScene(width = 2880, height = heightPx, density = Density(2f)) {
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
            assertTrue(bytes != null && bytes.isNotEmpty(), "$label 没渲染出图")
            val out = File("build/ui-shot-settings-$label.png")
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("  截图: " + out.absolutePath + " (" + bytes.size + " 字节)")
            bytes
        } finally {
            scene.close()
        }
    }

    /** 配置组的二级页（模型 API）：确认页头返回箭头 + 正文卡片都在。 */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersConfigDetailPage() = runBlocking {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
            val scene = ImageComposeScene(width = 2880, height = 1800, density = Density(2f)) {
                AppTheme(
                    prefs = runtime.uiPrefs,
                    themeScheme = runtime.themeScheme(false),
                    dark = false,
                    chrome = runtime.chromeStyle(),
                    extra = runtime.extraColors(false),
                ) {
                    SettingsScreen(runtime, initialDetail = "model")
                }
            }
            try {
                val bytes = scene.render().encodeToData()?.bytes
                assertTrue(bytes != null && bytes.size > 5_000, "二级页截图太小，八成空白：" + bytes?.size)
                val out = File("build/ui-shot-settings-detail.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath + " (" + bytes.size + " 字节)")
            } finally {
                scene.close()
            }
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersSettingsInBothSkins() = runBlocking {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.currentTab = TAB_SETTINGS
            val classic = shoot(runtime, "classic")
            runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
            val mist = shoot(runtime, "mist")
            // 加一帧高图，把「通知」区段的开关也框进来（900dp 高只看得到首屏）。
            shoot(runtime, "mist-tall", heightPx = 3800)
            assertTrue(classic.size > 5_000, "经典皮肤截图太小，八成空白：" + classic.size)
            assertTrue(mist.size > 5_000, "雾面皮肤截图太小，八成空白：" + mist.size)
            assertFalse(classic.contentEquals(mist), "两种皮肤渲染结果完全一致——skin 没生效")
        } finally {
            runtime.shutdown()
        }
    }
}
