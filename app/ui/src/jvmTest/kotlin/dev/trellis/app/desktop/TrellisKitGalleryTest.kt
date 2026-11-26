package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.trellis.ui.ExtraColors
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** 组件样张出图：浅色 + 深色各一张，1440dp × 1700dp @ 2×。 */
class TrellisKitGalleryTest {

    @OptIn(ExperimentalComposeUiApi::class)
    private fun shot(dark: Boolean, label: String): ByteArray {
        val prefs = UiPrefs(skin = SKIN_MIST)
        // 用**应用默认主题**（书桌）出图，而不是内置紫：样张要能代表真实观感。
        val desk = themeSchemeOf(DeskThemePlugin().theme)
        val scheme = desk?.let { if (dark) it.dark else it.light }
            ?: if (dark) darkSchemeFor(prefs) else schemeFor(prefs)
        val scene = ImageComposeScene(width = 2880, height = 1880, density = Density(2f)) {
            AppTheme(
                prefs = prefs,
                themeScheme = scheme,
                dark = dark,
                chrome = ChromeStyle(),
                extra = ExtraColors(),
            ) {
                TrellisKitGallery()
            }
        }
        return try {
            val bytes = scene.render().encodeToData()?.bytes
            assertTrue(bytes != null && bytes.size > 10_000, "$label 样张太小，八成空白：${bytes?.size}")
            val out = File("build/ui-shot-kit-$label.png")
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("  样张: " + out.absolutePath + " (" + bytes.size + " 字节)")
            bytes
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersKitInBothThemes() {
        shot(dark = false, label = "light")
        shot(dark = true, label = "dark")
    }
}
