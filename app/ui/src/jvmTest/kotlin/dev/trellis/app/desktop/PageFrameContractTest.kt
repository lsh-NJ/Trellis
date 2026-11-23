package dev.trellis.app.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 页面版心 / 断点契约（A-07 / A-08）。
 *
 * 背景：评审发现同一个窗口里四页正文宽 1080 / 804 / 678 / 1072，「1120 居中」只对任务页成立；
 * 断点则散落成 760 / 900 / 1024 / 1100 / 1280 五套。这类问题编译期完全看不出来，
 * 也最容易在后续改动里悄悄回来，所以像 [LineRoleContractTest] 一样用源码契约钉住：
 *
 * - 一级页版心只有 1120 一档；计划页是 flush 页，自己限 1120，页内卡片不再叠 widthIn；
 * - 二级页（目标 / 练习）统一 980 一档；
 * - 断点只引用 [TrellisBreakpoints] 三档，页面里不再出现 1280f 这类魔法数。
 */
class PageFrameContractTest {

    private val sourceDir = File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop")

    private fun source(name: String): String {
        val file = File(sourceDir, name)
        assertTrue(file.isFile, "找不到源码 $file（测试工作目录应位于 app/ui）")
        return stripComments(file.readText())
    }

    /** 去掉 // 行注释与 /* */ 块注释：注释里提到旧宽度/断点不算数。 */
    private fun stripComments(text: String): String {
        val withoutBlock = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(text, "")
        return withoutBlock.lineSequence()
            .joinToString("\n") { line ->
                val idx = line.indexOf("//")
                if (idx >= 0) line.substring(0, idx) else line
            }
    }

    private fun normalize(text: String): String = text.replace(Regex("""\s+"""), " ").trim()

    private fun assertContains(source: String, snippet: String, where: String) {
        assertTrue(
            normalize(source).contains(normalize(snippet)),
            "$where 应使用统一写法，但源码里找不到：\n$snippet",
        )
    }

    private fun assertNotContains(source: String, snippet: String, where: String) {
        assertFalse(
            normalize(source).contains(normalize(snippet)),
            "$where 不应再出现旧写法：\n$snippet",
        )
    }

    @Test
    fun `一级页 1120 二级页 980`() {
        assertEquals(1120, PrimaryPageContentMaxWidthDp, "一级页版心是 1120")
        assertEquals(980, SecondaryPageContentMaxWidthDp, "二级页版心是 980")
        assertTrue(
            SecondaryPageContentMaxWidthDp < PrimaryPageContentMaxWidthDp,
            "二级页应该比一级页窄一档，层级才看得出来",
        )
    }

    @Test
    fun `计划页自限 1120 且页内卡片不再叠宽度`() {
        val plan = source("PlanScreen.kt")
        assertContains(plan, "widthIn(max = PrimaryPageContentMaxWidthDp.dp)", "计划页正文列")
        // A-08：页内卡片曾经再写一遍 widthIn(max = 1120.dp)，宽屏上等于白算一次。
        assertNotContains(plan, ".widthIn(max = 1120.dp)", "计划页卡片壳 PlanCard")
    }

    @Test
    fun `活动页宽度只由外壳定义`() {
        val activity = source("ActivityScreen.kt")
        // A-08：活动页不是 flush 页，外壳已经套了 1120 + 左右 20dp；页面再自己 widthIn/padding
        // 会让正文比别的页窄，也会把「贴边」的视觉线对不齐。
        assertNotContains(activity, "widthIn(max = 1120.dp)", "活动页正文列 / ActivityCard")
        assertNotContains(activity, "padding(horizontal = 4.dp)", "活动页正文列")
    }

    @Test
    fun `二级页统一 980 且不再出现 760 或 980 字面量`() {
        listOf("GoalScreen.kt", "PracticeScreen.kt").forEach { name ->
            val src = source(name)
            assertContains(src, "widthIn(max = SecondaryPageContentMaxWidthDp.dp)", "$name 页面版心")
            assertNotContains(src, "widthIn(max = 980.dp)", "$name 卡片叠加宽度")
            assertNotContains(src, "widthIn(max = 760.dp)", "$name 旧二级页宽度")
        }
    }

    @Test
    fun `计划页断点只引用 TrellisBreakpoints`() {
        val plan = source("PlanScreen.kt")
        val parts = source("PlanPageParts.kt")
        // A-07：1280f 是站外第五个断点，抽屉/右栏的宽窄判断统一回 medium（1100）。
        assertNotContains(plan, "1280f", "PlanScreen 抽屉断点")
        assertContains(plan, "TrellisBreakpoints.medium", "PlanScreen 抽屉断点")
        assertContains(parts, "TrellisBreakpoints.medium", "PlanStageRail 显示条件")
        // 三档之外不再出现第四档魔法数（下一个整百的窗口宽度判断）。
        assertNotContains(plan, "1024f", "PlanScreen 断点")
        assertNotContains(parts, "1100f", "PlanPageParts 断点")
    }
}
