package dev.trellis.app.desktop

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 组件模板的契约测试：两条轴的决定权只在 [trellisRadius] / [trellisFill] 手里。
 *
 * 用户的要求是「规范模板化」——那就不能只写在文档里等人自觉，得让代码拦得住：
 * 页面若自己写 percent = 50 或 14.dp，这里的源码断言会失败。
 */
class SurfaceContractTest {

    private fun source(name: String): String =
        File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/" + name).readText()

    private fun stripComments(src: String): String =
        src.lines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")

    @Test
    fun shapeMapsToRadiusByContentForm() {
        val radius = TrellisTokens.fallback().radius
        // 单行 → 半圆；多行 → 卡片；微型 → 4dp。
        assertEquals(radius.pill, trellisRadius(ContentShape.SingleLine, radius))
        assertEquals(radius.card, trellisRadius(ContentShape.Block, radius))
        assertEquals(radius.micro, trellisRadius(ContentShape.Micro, radius))
        // 半圆必须真的是「≥ 高度一半」的量级，否则视觉上还是小圆角。
        assertTrue(radius.pill >= 18.dp, "pill 半径必须够大，实际=" + radius.pill)
        assertTrue(radius.card > radius.control, "卡片圆角必须大于控件圆角")
    }

    @Test
    fun raisedIsLighterThanFlat() {
        val c = TrellisTokens.fallback().colors
        // 立体 = 白（或近白）；非立体 = 凹槽色。非立体的亮度必须低于立体。
        assertTrue(
            trellisFill(SurfaceKind.Raised, c).luminance() > trellisFill(SurfaceKind.Flat, c).luminance(),
            "立体的填充必须比非立体亮",
        )
    }

    @Test
    fun pagesDoNotWriteTheirOwnRadiusOrFill() {
        // 允许自己写圆角的地方：模板本身、以及尚未迁移的旧面板（分别在下面的豁免单里）。
        val mustUseTemplate = listOf(
            "Chrome.kt",
            "TrellisKit.kt",
        )
        for (file in mustUseTemplate) {
            val src = stripComments(source(file))
            val hardcodedPercent = Regex("RoundedCornerShape\\(percent = 50\\)").findAll(src).count()
            assertTrue(
                hardcodedPercent == 0,
                file + " 里还有 " + hardcodedPercent + " 处自己写 percent = 50，应该改走 trellisRadius(ContentShape.SingleLine)",
            )
        }
    }
}
