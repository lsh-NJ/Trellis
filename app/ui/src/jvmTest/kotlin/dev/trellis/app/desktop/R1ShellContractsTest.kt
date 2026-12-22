package dev.trellis.app.desktop

import androidx.compose.ui.unit.dp
import dev.trellis.ui.ExtraColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R1-A 的框架契约（A-05 / A-06 / A-17 / A-21 / A-22 / A-26）。
 *
 * 这一批改的多是「感觉」层面的东西（行尾不跳、命中区够大、页头有标题），
 * 能单测的是其中**会退化的那一半**：
 *  - 命中区下限是个常量，写小了就是一整屏控件一起变小；
 *  - 两栏阈值以前同时存在 760 和 900 两个值（代码 + 注释），这里把它钉成一个；
 *  - 数字角色是不是真的带 tnum、次级文字角色是不是真的过 AA；
 *  - 任务页副标题是不是真的由两个数字拼出来（而不是一句写死的装饰文案）。
 */
class R1ShellContractsTest {

    private fun tokens(dark: Boolean = false): TrellisTokens = TrellisTokens.of(
        UiPrefs(),
        ChromeStyle(),
        if (dark) darkSchemeFor(UiPrefs()) else schemeFor(UiPrefs()),
        ExtraColors(),
    )

    @Test
    fun interactiveHitTargetIsAtLeastFortyDp() {
        // A-17：ChromeChip / ChromeTextLink / ChromeCheckbox / IconAction 的命中区都读这个常量。
        // 评审实测 28/32/40/44 四档并存，这个断言保证「又有人把它调回 28」时先红。
        assertEquals(40.dp, MinHitTarget)
    }

    @Test
    fun taskPageSwitchesToTwoColumnsOnlyAtNineHundredDp() {
        // A-22：任务页以前读 760 分栏、下一行又用 900 判右栏宽度，注释也写 900。
        // 现在唯一来源是 TrellisBreakpoints.twoColumn，值取 900。
        assertEquals(900f, TrellisBreakpoints.twoColumn)
        assertTrue(TrellisBreakpoints.compact < TrellisBreakpoints.twoColumn)
        assertTrue(TrellisBreakpoints.twoColumn < TrellisBreakpoints.medium)
    }

    @Test
    fun metaAndControlUseTabularNumbers() {
        // A-26：meta/control 大量承载会变的数字（条数、分钟、7/12），tnum 让字宽恒定。
        val type = tokens().type
        assertEquals("tnum", type.meta.fontFeatureSettings)
        assertEquals("tnum", type.control.fontFeatureSettings)
        assertEquals("tnum", type.stat.fontFeatureSettings)
    }

    @Test
    fun secondaryTextRolesPassAaOnBothModes() {
        // A-05：次级文字不再 copy(alpha=0.6~0.8) 压暗；ink2 / ink3 是文本角色，
        // 必须满足 WCAG AA（≥4.5:1），暗/浅两套都要成立。
        listOf(false, true).forEach { dark ->
            val colors = tokens(dark).colors
            listOf("ink2" to colors.ink2, "ink3" to colors.ink3).forEach { (label, color) ->
                val ratio = contrastRatio(color, colors.surface)
                assertTrue(ratio >= 4.5, "dark=$dark 的 $label 对表面只有 $ratio:1")
            }
        }
    }

    @Test
    fun taskPageSubtitleReportsRealCounts() {
        // A-21：页头副标题只报真实统计（未完成条数 / 学习计划待办节点数），不是装饰句。
        assertEquals("2 条未完成 · 学习计划 6 个节点", taskPageSubtitle(2, 6))
        assertEquals("", taskPageSubtitle(0, 0))
        assertEquals("学习计划 6 个节点", taskPageSubtitle(0, 6))
    }
}
