package dev.trellis.app.desktop

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import dev.trellis.ui.ExtraColors
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 发丝线契约（v3.2，2026-11-27 用户拍板「分割线也加一下」）。
 *
 * 只允许两种线：卡片外沿（outlined）和同层分隔（TrellisDivider）。
 * 宽度只能来自 tokens.hairline：2× 屏 0.5dp（1 物理像素），1× 屏回退 1dp。
 */
class HairlineContractTest {

    private fun source(name: String): String =
        File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/" + name).readText()

    private fun tokens(density: Float): TrellisTokens =
        TrellisTokens.of(UiPrefs(), ChromeStyle(), lightColorScheme(), ExtraColors(), density = density)

    @Test
    fun hairlineFollowsDensity() {
        assertEquals(0.5.dp, tokens(2f).hairline)
        assertEquals(0.5.dp, tokens(3f).hairline)
        assertEquals(1.dp, tokens(1f).hairline)
    }

    @Test
    fun cardEdgeAndDividersAreProvidedByTheKit() {
        val kit = source("TrellisKit.kt")
        assertTrue("outlined: Boolean = false" in kit, "TrellisCardGroup 必须提供 outlined 开关")
        assertTrue("border(t.hairline, t.colors.edge, shape)" in kit, "卡片外沿必须用 tokens.hairline + colors.edge")
        assertTrue("internal fun TrellisDivider(" in kit, "必须提供 TrellisDivider")
        assertTrue("internal fun TrellisVerticalDivider(" in kit, "必须提供 TrellisVerticalDivider")
    }

    @Test
    fun planPageUsesTheTokensAndDoesNotHandDrawLines() {
        val page = source("TreePlanPage.kt")
        assertTrue("TrellisCardGroup(outlined = true)" in page, "计划页作为样板必须启用卡片外沿")
        assertTrue("TrellisVerticalDivider(" in page, "指标条必须用纵向分隔线")
        // 横向分隔线（TrellisDivider）仍由 Kit 提供；计划页当前没有需要它的位置（底栏文案已删）。
        // 不许页面自己写 0.5dp 当线；也不许用 1dp 画假分割线。
        assertTrue("height(0.5.dp)" !in page, "页面里不许手写 0.5dp 线")
        assertTrue("width(0.5.dp)" !in page, "页面里不许手写 0.5dp 线")
        assertTrue("height(1.dp)" !in page, "页面里不许手写 1dp 线")
    }
}
