package dev.trellis.app.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.trellis.ui.ExtraColors
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/**
 * R4-A 外壳 / 任务页 / 主题契约（A-27/A-29/A-30/A-31/A-32、B-05/09/10/11/12/13/15/16）。
 *
 * 这一批基本是 P2 的「感觉层」问题，能自动守住的是两类：
 *  1. **纯逻辑**：主题字族映射、大字号下的控件最小高度、按钮禁用配色、计时按钮状态、
 *     下周预告选周、空态示例、导航文案常量；
 *  2. **结构契约（源码字符串）**：语义角色（toggleable/selectable）、快捷键提示只在聚焦时出现、
 *     完成态不再整行染色、间距走 token 阶梯 —— 这些没有编译期约束，只能钉源码。
 *
 * 再加一个**离屏渲染**用例：主题 1.2 × 系统字号 1.15 下把勾选框 / chip / 按钮画出来，
 * 证明大字号场景不抛异常、不是空白图（A-30 的可视证据）。
 */
class R4ShellTest {

    // ------------------------------------------------------------------ A-29 主题字族

    @Test
    fun themeFontFamiliesReachTheTypeScale() {
        // A-29：以前 labelFamily/titleFamily/displayFamily 校验通过但完全不生效。
        // 现在三族分别落到「小标/控件」「标题/页标题」「大数字读数」。
        assertEquals(AppFonts.families.mono, themeFontFamily("mono"))
        assertEquals(AppFonts.families.serif, themeFontFamily("serif"))
        assertEquals(AppFonts.families.condensed, themeFontFamily("condensed"))
        assertEquals(FontFamily.Default, themeFontFamily("default"))

        val themed = tokenType(
            ChromeStyle(
                labelFamily = "mono",
                titleFamily = "serif",
                displayFamily = "condensed",
            ),
        )
        assertEquals(AppFonts.families.mono, themed.caption.fontFamily, "labelFamily 没落到 caption")
        assertEquals(AppFonts.families.mono, themed.meta.fontFamily, "labelFamily 没落到 meta")
        assertEquals(AppFonts.families.mono, themed.control.fontFamily, "labelFamily 没落到 control")
        assertEquals(AppFonts.families.serif, themed.title.fontFamily, "titleFamily 没落到 title")
        assertEquals(AppFonts.families.serif, themed.page.fontFamily, "titleFamily 没落到 page")
        assertEquals(AppFonts.families.condensed, themed.stat.fontFamily, "displayFamily 没落到 stat")
        // 正文固定系统字体（中文长文可读性优先），等宽只留给 code。
        assertEquals(FontFamily.Default, themed.body.fontFamily, "正文不该跟主题换字族")
        assertEquals(FontFamily.Default, themed.read.fontFamily, "正文不该跟主题换字族")
        assertEquals(AppFonts.families.mono, themed.code.fontFamily, "code 应恒为等宽")

        // M3 typography 是 token 的投影，字族也必须一起投过去（A-09 的唯一来源原则）。
        val typography = typographyFor(
            ChromeStyle(labelFamily = "mono", titleFamily = "serif", displayFamily = "condensed"),
        )
        assertEquals(AppFonts.families.mono, typography.labelLarge.fontFamily)
        assertEquals(AppFonts.families.serif, typography.titleLarge.fontFamily)
        assertEquals(AppFonts.families.condensed, typography.displayLarge.fontFamily)

        // 默认主题（三族 default）仍然是系统字体，不能因为实现 A-29 把默认观感带跑。
        val plain = tokenType(ChromeStyle())
        listOf(plain.meta, plain.title, plain.stat).forEach {
            assertEquals(FontFamily.Default, it.fontFamily, "默认主题的字族被改成了非系统字体")
        }
    }

    // ------------------------------------------------------------------ A-30 大字号

    @Test
    fun controlMinimumHeightFitsLargeFontLineHeight() {
        // 主题 1.2 × 系统字号 1.15：勾选框原来固定 20dp，而 meta 行高 = 18×1.2×1.15 ≈ 24.84dp。
        val tokens = TrellisTokens.of(
            UiPrefs(),
            ChromeStyle(scale = 1.2f),
            schemeFor(UiPrefs()),
            ExtraColors(),
        )
        val checkboxSide = textFittingMinHeight(tokens.type.meta, fontScale = 1.15f, floor = 20.dp)
        assertTrue(
            checkboxSide > 20.dp,
            "勾选框视觉边长（$checkboxSide）没有随大字号长高，✓ 会被裁",
        )
        assertEquals(24.84.dp.value, checkboxSide.value, 0.15f)

        // chip：28dp 下限 + 上下 4dp 内边距，必须容得下 control 行高（20×1.2×1.15 = 27.6dp）。
        val line = textFittingMinHeight(tokens.type.control, fontScale = 1.15f, floor = 0.dp)
        assertEquals(27.6f, line.value, 0.15f)
        val chipInner = 28.dp.value + tokens.space.xs.value * 2
        assertTrue(chipInner >= line.value, "chip 内容区（$chipInner）容不下行高（${line.value}）")
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun largeFontComponentSheetRendersOffscreen() {
        // 离屏证据：主题缩放 1.2 × 系统字号 1.15，把受影响的自绘控件一起画一遍。
        val scene = ImageComposeScene(
            width = 420,
            height = 320,
            density = Density(1f, 1.15f),
        ) {
            AppTheme(
                prefs = UiPrefs(),
                themeScheme = schemeFor(UiPrefs()),
                dark = false,
                chrome = ChromeStyle(scale = 1.2f),
                extra = ExtraColors(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChromeCheckbox(checked = true, onCheckedChange = {})
                        ChromeCheckbox(checked = false, onCheckedChange = {})
                        ChromeChip("今天", selected = true, onClick = {})
                        ChromeChip("全部", onClick = {})
                    }
                    ChromeButton("添加", onClick = {})
                    ChromeButton("添加（禁用）", enabled = false, onClick = {})
                    ChromeButton("次要（禁用）", enabled = false, filled = false, onClick = {})
                    Text("大字号下这一行也不能被裁", style = LocalTrellisTokens.current.type.control)
                }
            }
        }
        val image = scene.render()
        scene.close()
        val bytes = image.encodeToData()?.bytes ?: error("PNG 编码失败")
        assertTrue(bytes.size > 2_000, "大字号组件离屏图太小了，八成是空白画面：" + bytes.size)
        // 留一张给评审看（和既有 ui-shot-* 同一个目录，不入库）。
        val out = File("build/ui-shot-r4-large-font.png")
        out.parentFile?.mkdirs()
        out.writeBytes(bytes)
    }

    @Test
    fun fixedHeightControlsAreGone() {
        val chrome = stripComments(chromeSource())
        // 旧实现：chip 用固定 height(28dp) / 勾选框用固定 size(20dp)。
        assertFalse(chrome.contains("height(visualHeight)"), "chip 又用固定高度了（大字号会裁）")
        assertFalse(chrome.contains(".size(20.dp)\n"), "勾选框又写死 20dp 了（大字号会裁 ✓）")
        assertTrue(chrome.contains("textFittingMinHeight("), "控件没有按行高算最小尺寸")
        assertTrue(chrome.contains("defaultMinSize(minWidth = visualSide"), "勾选框没有用 defaultMinSize 兜住")
    }

    // ------------------------------------------------------------------ A-31 无障碍语义

    @Test
    fun selfDrawnTogglesExposeRolesAndKeyboardToggle() {
        val chrome = stripComments(chromeSource())
        // 勾选框：toggleable + Role.Checkbox + stateDescription（空格/回车可切换）。
        assertTrue(chrome.contains("toggleable("), "勾选框还在用无 role 的 clickable")
        assertTrue(chrome.contains("role = Role.Checkbox"), "勾选框缺 Checkbox 角色")
        assertTrue(chrome.contains("stateDescription = if (checked)"), "勾选框缺 stateDescription")
        // 分段：selectable + Role.Tab（单选语义）。
        val kit = stripComments(source("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/TrellisKit.kt"))
        assertTrue(chrome.contains("TrellisSegmented(segments, selectedIndex, onSelect, modifier, minTargetHeight)"))
        assertTrue(kit.contains("selectable("), "分段还在用无 role 的 clickable")
        assertTrue(kit.contains("role = Role.Tab"), "分段缺 Tab 角色")
        assertTrue(kit.contains("stateDescription = if (selected)"), "分段缺 stateDescription")
    }

    // ------------------------------------------------------------------ A-32 导航忙碌态

    @Test
    fun navLabelsNeverChangeWhileBusy() {
        assertEquals("任务", navLabel(TAB_TASKS))
        assertEquals("计划", navLabel(TAB_PLAN))
        assertEquals("知识库", navLabel(TAB_KNOWLEDGE))
        assertEquals("对话", navLabel(TAB_CHAT))
        assertEquals("活动", navLabel(TAB_ACTIVITY))
        assertEquals("设置", navLabel(TAB_SETTINGS))

        val src = stripComments(appScreenSource())
        assertFalse(
            src.contains("navLabel(tab) + \" ···\""),
            "忙碌态又把「···」拼进导航标签了（文字会跳）",
        )
        assertTrue(src.contains("NavBusyDot("), "忙碌态没有独立脉冲点")
        assertTrue(src.contains("rememberInfiniteTransition("), "忙碌脉冲不是独立动画")
    }

    // ------------------------------------------------------------------ B-05 指标字号

    @Test
    fun kpiNumbersShareOneStatRole() {
        // B-05：以前「逾期 0」36sp、「待办 2」28sp。A-10 已经把大数字统一到 token.stat，
        // 这里钉住它不会被加回另一档字号。
        val src = stripComments(appScreenSource())
        assertFalse(src.contains("displaySmall"), "任务页又出现 displaySmall（36sp）读数")
        assertFalse(src.contains("36.sp"), "任务页又写死 36sp 读数")
        assertEquals(28f, tokenType(ChromeStyle()).stat.fontSize.value)
        // 今日盘点的四格与右栏本周计划都读同一个 stat 角色。
        assertTrue(src.contains("style = tokens.type.stat"), "今日盘点的大数字没走 token.stat")
        assertTrue(src.contains("style = LocalTrellisTokens.current.type.stat"), "KPI 大数字没走 token.stat")
    }

    // ------------------------------------------------------------------ B-09 计时中禁用

    @Test
    fun timerButtonIsDisabledWhileTimerRuns() {
        val running = timerButtonUi(timerOpen = true)
        assertFalse(running.enabled, "计时中「开始计时」仍可点（会结束上一节点并重置计时）")
        assertEquals("计时中…", running.label)
        assertNotNull(running.hint, "计时中禁用必须说明原因")
        assertTrue(running.hint!!.contains("小窗"), "说明没有告诉用户去哪结束本次计时")

        val idle = timerButtonUi(timerOpen = false)
        assertTrue(idle.enabled)
        assertEquals("开始计时", idle.label)
        assertNull(idle.hint)

        val src = stripComments(appScreenSource())
        assertTrue(src.contains("enabled = timerButton.enabled"), "计时按钮没有接 UI 禁用态")
    }

    // ------------------------------------------------------------------ B-10 禁用按钮

    @Test
    fun disabledButtonsDropThePrimaryFill() {
        val scheme = schemeFor(UiPrefs())
        val tokens = TrellisTokens.of(UiPrefs(), ChromeStyle(), scheme, ExtraColors()).colors
        val disabled = chromeButtonPaint(
            enabled = false,
            filled = true,
            destructive = false,
            pressed = false,
            hovered = false,
            scheme = scheme,
            tokens = tokens,
        )
        // B-10：禁用不再满色主色，而是凹陷中性底 + 墨色次级文字。
        assertEquals(scheme.surfaceVariant, disabled.background)
        assertEquals(tokens.ink3, disabled.text)
        // 危险按钮禁用也不该继续报警（不再是红色）。
        val disabledDanger = chromeButtonPaint(
            enabled = false,
            filled = true,
            destructive = true,
            pressed = false,
            hovered = false,
            scheme = scheme,
            tokens = tokens,
        )
        assertEquals(scheme.surfaceVariant, disabledDanger.background)
        // 可用态仍然是主色实心，不能把正常按钮也一起降级。
        val enabledPaint = chromeButtonPaint(
            enabled = true,
            filled = true,
            destructive = false,
            pressed = false,
            hovered = false,
            scheme = scheme,
            tokens = tokens,
        )
        assertEquals(scheme.primary, enabledPaint.background)
        assertEquals(scheme.onPrimary, enabledPaint.text)
    }

    @Test
    fun singleGlyphButtonsUseTheCircularFootprint() {
        assertTrue(isSingleButtonGlyph("←"))
        assertTrue(isSingleButtonGlyph("𠀀"))
        assertFalse(isSingleButtonGlyph("返回"))
        assertFalse(isSingleButtonGlyph(""))
    }

    // ------------------------------------------------------------------ B-11 分组层级

    @Test
    fun groupHeaderAndCountUseDifferentTiers() {
        val src = stripComments(appScreenSource())
        // B-11：分组名用 control 字级，计数用 meta + 凹陷胶囊；「已完成」不再把数字拼进标题。
        val groupLabel = src.substringAfter("private fun GroupLabel(").substringBefore("@Composable")
        assertTrue(groupLabel.contains("style = tokens.type.control"), "分组标题没有用 control 字级")
        assertTrue(groupLabel.contains("\" 项\""), "计数没有独立文案（还和标题拼在一起）")
        assertTrue(groupLabel.contains("RoundedCornerShape(percent = 50)"), "计数没有独立的胶囊外形")
        assertFalse(src.contains("\"已完成 · \""), "「已完成」又把计数拼进标题了")
    }

    // ------------------------------------------------------------------ B-12 快捷键提示

    @Test
    fun shortcutHintOnlyShowsWhileInputFocused() {
        assertEquals("ENTER 添加 · ESC 清空", TaskInputShortcutHint)
        val src = stripComments(appScreenSource())
        // 常量只出现一次（定义处），界面上不再有常驻的那一行。
        assertEquals(
            1,
            Regex(Regex.escape("\"ENTER 添加 · ESC 清空\"")).findAll(src).count(),
            "快捷键提示仍是常驻文案，没有收敛到常量/聚焦态",
        )
        assertTrue(src.contains("onFocusChanged { inputFocused = it.isFocused }"), "没有跟踪输入框焦点")
        assertTrue(src.contains("if (inputFocused)"), "快捷键提示没有按焦点出现")
        assertTrue(src.contains("TaskInputShortcutHint"), "聚焦提示没有用统一常量")
    }

    // ------------------------------------------------------------------ B-13 空态引导

    @Test
    fun emptyStateOffersClickableExamples() {
        assertTrue(TaskEmptyStateExamples.size in 2..3, "空态示例应为 2–3 条")
        TaskEmptyStateExamples.forEach { assertTrue(it.isNotBlank(), "空态示例不能是空串") }
        val src = stripComments(appScreenSource())
        assertTrue(src.contains("TaskEmptyStateExamples.forEach"), "空态没有渲染可点示例")
        assertTrue(src.contains("draft = example"), "示例没有填进输入框")
        assertTrue(src.contains("taskFocus.requestFocus()"), "点示例后没有把焦点交给输入框")
    }

    // ------------------------------------------------------------------ B-15 完成态

    @Test
    fun completedRowsAreNotTinted() {
        val src = stripComments(appScreenSource())
        // B-15：完成态只用对勾 + 删除线；整行 primaryContainer 30% 淡底会和逾期红打架。
        assertFalse(
            src.contains("primaryContainer.copy(alpha = 0.30f)"),
            "完成行又整行染色了",
        )
        assertTrue(src.contains("TextDecoration.LineThrough"), "完成行没有删除线")
    }

    // ------------------------------------------------------------------ B-16 第二信息层

    @Test
    fun nextWeekPreviewPicksTheNextScheduledWeek() {
        fun card(week: String, placeholder: Boolean = false) = PlanWeekCard(
            week = week,
            label = "第 1 周",
            state = "planned",
            scheduled = true,
            chapter = "第 2 章",
            units = emptyList(),
            rangeLabel = "11.23 – 11.29",
            unitCount = 0,
            placeholder = placeholder,
        )
        assertEquals(
            "2026-W48",
            nextWeekPreview(listOf(card("2026-W48"), card("2026-W49")), "2026-W47")?.week,
        )
        // 本周本身不算「下周」。
        assertNull(nextWeekPreview(listOf(card("2026-W47")), "2026-W47"))
        // 占位刻度不是真周，不能被当成下周预告。
        assertNull(nextWeekPreview(listOf(card("2026-W48", placeholder = true)), "2026-W47"))
        assertNull(nextWeekPreview(emptyList(), "2026-W47"))

        val src = stripComments(appScreenSource())
        assertTrue(src.contains("NextWeekPreviewCard(runtime)"), "任务页没有接下周预告卡")
        assertTrue(src.contains("下周预告"), "下周预告卡没有标题")
    }

    // ------------------------------------------------------------------ A-27 间距阶梯

    @Test
    fun shellSpacingUsesTheTokenLadder() {
        val files = mapOf(
            "AppScreen.kt" to appScreenSource(),
            "Chrome.kt" to chromeSource(),
            "ListSidebar.kt" to source("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/ListSidebar.kt"),
        )
        val spacers = Regex("""Spacer\(Modifier\.(height|width)\((\d+)\.dp\)\)""")
        val forbidden = setOf(6, 7, 10, 14, 18, 20)
        files.forEach { (name, raw) ->
            val src = stripComments(raw)
            val values = spacers.findAll(src).map { it.groupValues[2].toInt() }.toSet()
            val bad = values.intersect(forbidden)
            assertTrue(bad.isEmpty(), "$name 里还有不在阶梯上的 Spacer 间距：$bad（A-27）")
        }
        // 卡片内边距仍统一 18dp（宿主卡 / 插件卡同一个值），没有第三档。
        assertTrue(stripComments(appScreenSource()).contains("padding(18.dp)"))
    }

    // ------------------------------------------------------------------ helpers

    private fun appScreenSource(): String =
        source("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/AppScreen.kt")

    private fun chromeSource(): String =
        source("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/Chrome.kt")

    /** 测试工作目录是 `app/ui`（和既有契约测试一致），文件路径按模块根相对写。 */
    private fun source(relative: String): String {
        val file = File(relative)
        val resolved = if (file.isFile) file else File("../$relative")
        assertTrue(resolved.isFile, "找不到源码 $relative（测试工作目录应位于 app/ui）")
        return resolved.readText()
    }

    private fun stripComments(text: String): String {
        val withoutBlock = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(text, "")
        return withoutBlock.lineSequence()
            .joinToString("\n") { line ->
                val idx = line.indexOf("//")
                if (idx >= 0) line.substring(0, idx) else line
            }
    }
}
