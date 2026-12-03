package dev.trellis.app.desktop

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import dev.trellis.ui.ExtraColors
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 影的契约测试（v3.1，2026-11-27 用户拍板「B 就行」）。
 *
 * 只允许两档影：
 *  - 接触影：可点控件，0 1px 2px 量级；
 *  - 浮层影：对话框/菜单/Toast，0 12px 32px 量级。
 *
 * 内容块（卡片、面板、右栏）**没有环境影**，仍旧靠色阶分家。
 * 谁给卡片加了投影、或把接触影放大成环境影，这里先失败。
 */
class ShadowContractTest {

    private fun tokens(dark: Boolean): TrellisTokens {
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        return TrellisTokens.of(UiPrefs(), ChromeStyle(), scheme, ExtraColors())
    }

    private fun source(name: String): String =
        File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/" + name).readText()

    @Test
    fun contactShadowStaysSmallAndClose() {
        val s = tokens(dark = false).shadow.contact
        assertTrue(s.blur in 1.5.dp..3.dp, "接触影的模糊必须在 1.5–3dp，实际=" + s.blur)
        assertTrue(s.offsetY in 0.5.dp..2.dp, "接触影的纵向偏移必须在 0.5–2dp，实际=" + s.offsetY)
        assertTrue(s.layers in 4..8, "接触影叠 4–8 层就够，实际=" + s.layers)
    }

    @Test
    fun overlayShadowStaysSoftButVisible() {
        val s = tokens(dark = false).shadow.overlay
        assertTrue(s.blur >= 24.dp, "浮层影的模糊不能小于 24dp，实际=" + s.blur)
        assertTrue(s.offsetY >= 8.dp, "浮层影要有明显的纵向下沉，实际=" + s.offsetY)
        assertEquals(6, tokens(dark = false).shadow.overlayNear.layers)
    }

    @Test
    fun contentBlocksHaveNoAmbientShadow() {
        // 卡片/面板的抬升必须还是 0：v3 的「内容层不用影分家」没有被这次改动推翻。
        assertEquals(0.dp, tokens(dark = false).elevation.card)
        val kit = source("TrellisKit.kt")
        assertTrue(
            "internal fun Modifier.trellisRaised(elevation: Dp, shape: Shape): Modifier = this" in kit,
            "trellisRaised 必须保持 no-op；内容块的抬升只能靠色阶",
        )
        assertTrue("Modifier.shadow(" !in kit, "TrellisKit 里不许再用 Modifier.shadow（颜色 alpha 会被吃掉）")
    }

    @Test
    fun shadowColorFollowsTheme() {
        val light = tokens(dark = false)
        val dark = tokens(dark = true)
        // 浅色：墨色、低 alpha；深色：纯黑、更重——深色底上墨绿会发灰。
        assertTrue(light.colors.shadowContact.alpha in 0.04f..0.10f, "浅色接触影 alpha 应在 4–10%")
        assertTrue(light.colors.shadowOverlay.alpha in 0.12f..0.22f, "浅色浮层影 alpha 应在 12–22%")
        assertTrue(dark.colors.shadowContact.red < 0.05f && dark.colors.shadowContact.green < 0.05f, "深色影必须是纯黑")
        assertTrue(dark.colors.shadowContact.alpha >= 0.25f, "深色接触影要更重才能切开")
        // 浅色下顶部高光是白；深色下只留一丝，不能当描边用。
        assertTrue(light.colors.shadowContactRim.alpha > 0.35f)
        assertTrue(dark.colors.shadowContactRim.alpha <= 0.10f)
    }

    @Test
    fun controlsUseContactShadowButCardGroupsDoNot() {
        val chrome = source("Chrome.kt")
        assertTrue("trellisButtonSurface(" in chrome, "Chrome 按钮和动作片应共用按钮表面")
        val kit = source("TrellisKit.kt")
        val surface = kit.substringAfter("internal fun Modifier.trellisButtonSurface(").substringBefore("@Composable")
        assertTrue("if (enabled && raised) Modifier.trellisContact(CircleShape)" in surface, "只有可用的立体按钮绘制接触影")
        // 卡片分组函数体里不许出现影的调用（这里用入口片段做粗断言，防止有人顺手加环境影）。
        val cardGroup = kit.substringAfter("internal fun TrellisCardGroup(").substringBefore("@Composable")
        assertTrue(
            "trellisContact" !in cardGroup && "trellisOverlay" !in cardGroup && "trellisShadow" !in cardGroup,
            "TrellisCardGroup 不许加任何投影",
        )
    }
}
