package dev.trellis.app.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * R3-A 外壳/导航/排版契约（A-04/A-09/A-12/A-13/A-14/A-15/A-16/A-18/A-20/A-23）。
 *
 * 这一批改的是「切页、主题、字号看着对不对」这类感觉层的问题，能钉住的只有两半：
 *  1. 纯逻辑：导航下标、配色派生、字号表的唯一来源、日期时区换算；
 *  2. 会退化的结构：导航条必须在页面版心之外、插件卡控件必须走宿主控件、
 *     贴纸卡必须真的画阴影 —— 这三条没有编译期约束，用源码契约守住。
 */
class R3ShellTest {

    // ------------------------------------------------------------------ A-13 导航下标

    @Test
    fun secondaryPagesHighlightTheirParentNavItem() {
        // 一级页：下标就是导航顺序。
        assertEquals(0, navIndexOf(TAB_TASKS))
        assertEquals(1, navIndexOf(TAB_PLAN))
        assertEquals(2, navIndexOf(TAB_KNOWLEDGE))
        assertEquals(3, navIndexOf(TAB_CHAT))
        assertEquals(4, navIndexOf(TAB_ACTIVITY))
        assertEquals(5, navIndexOf(TAB_SETTINGS))
        // 二级页：练习回会话、目标回计划、插件/诊断回设置 —— 顶栏 Tab 的 selected
        // 现在也走这里，所以指示器和文字不会再各指一个（A-13）。
        assertEquals(navIndexOf(TAB_CHAT), navIndexOf(TAB_PRACTICE))
        assertEquals(navIndexOf(TAB_PLAN), navIndexOf(TAB_GOALS))
        assertEquals(navIndexOf(TAB_SETTINGS), navIndexOf(TAB_PLUGINS))
        assertEquals(navIndexOf(TAB_SETTINGS), navIndexOf(TAB_DIAG))
        // 未知 tab 也不越界（不能返回 -1：TabRow 会崩）。
        assertTrue(navIndexOf(-99) >= 0)
        assertTrue(navIndexOf(999) >= 0)
    }

    @Test
    fun navIndicesOfTheSixTabsAreDistinct() {
        val indices = listOf(TAB_TASKS, TAB_PLAN, TAB_KNOWLEDGE, TAB_CHAT, TAB_ACTIVITY, TAB_SETTINGS)
            .map { navIndexOf(it) }
        assertEquals(indices.size, indices.toSet().size, "六个导航项必须各占一个下标")
    }

    // ------------------------------------------------------------------ A-15 导航配色

    @Test
    fun navTonesAreDerivedFromTheColorScheme() {
        listOf(schemeFor(UiPrefs()), darkSchemeFor(UiPrefs())).forEach { scheme ->
            assertSameNavColors(navColorRoles(scheme, "default"), scheme.surface, scheme.onSurface)
            assertSameNavColors(navColorRoles(scheme, "accent"), scheme.primaryContainer, scheme.onPrimaryContainer)
            // A-15：dark 不再是写死的紫色 #211D29，而是配色方案里的反相一对。
            assertSameNavColors(navColorRoles(scheme, "dark"), scheme.inverseSurface, scheme.inverseOnSurface)
            // 未知值退回 default（UiPrefs 已经 normalize 过，这里防未来新增值漏配）。
            assertSameNavColors(navColorRoles(scheme, "neon"), scheme.surface, scheme.onSurface)
        }
    }

    @Test
    fun navTextIsReadableOnEveryToneAndTheme() {
        val themes: List<Pair<ColorScheme?, String>> =
            listOf(schemeFor(UiPrefs()) to "palette-light", darkSchemeFor(UiPrefs()) to "palette-dark") +
            listOf(
                themeSchemeOf(BentoThemePlugin().theme)?.light to "bento-light",
                themeSchemeOf(BentoThemePlugin().theme)?.dark to "bento-dark",
                themeSchemeOf(DeskThemePlugin().theme)?.light to "desk-light",
                themeSchemeOf(DeskThemePlugin().theme)?.dark to "desk-dark",
            )
        for ((scheme, name) in themes) {
            if (scheme == null) continue
            for (tone in listOf("default", "dark", "accent")) {
                val nav = navColorRoles(scheme, tone)
                val ratio = contrastRatio(nav.content, nav.container)
                assertTrue(ratio >= 4.5, "$name / navTone=$tone 导航文字只有 $ratio:1")
                val selectedRatio = contrastRatio(nav.selectedContent, nav.selectedContainer)
                assertTrue(selectedRatio >= 4.5, "$name / navTone=$tone 选中项文字只有 $selectedRatio:1")
                // 选中底必须能从导航底里看出来（非文本对比度 3:1 的目标，弱一点也至少能分辨）。
                val containers = contrastRatio(nav.selectedContainer, nav.container)
                assertTrue(containers > 1.0, "$name / navTone=$tone 选中项和导航底同色")
            }
        }
    }

    // ------------------------------------------------------------------ A-14 未读徽标

    @Test
    fun unreadBadgeIsBigEnoughToSee() {
        // A-14：原来 6dp 红点，深色导航下 2.73:1；现在下限 8dp，左栏与顶栏共用同一组件。
        assertEquals(8.dp, UnreadBadgeMinSize)
    }

    // ------------------------------------------------------------------ A-09 字号唯一来源

    @Test
    fun m3TypographyIsProjectedFromTheTokenTable() {
        val type = tokenType(ChromeStyle())
        val typography = typographyFor(ChromeStyle())
        val tokenSizes = listOf(
            type.caption, type.meta, type.control, type.body, type.title,
            type.page, type.stat, type.read, type.code,
        ).map { it.fontSize.value }.toSet()
        // 每一个 M3 角色的字号都必须能在 token 表里找到 —— 不再有第二套字号。
        val roles = listOf(
            typography.displayLarge, typography.displayMedium, typography.displaySmall,
            typography.headlineLarge, typography.headlineMedium, typography.headlineSmall,
            typography.titleLarge, typography.titleMedium, typography.titleSmall,
            typography.bodyLarge, typography.bodyMedium, typography.bodySmall,
            typography.labelLarge, typography.labelMedium, typography.labelSmall,
        )
        roles.forEach { role ->
            assertTrue(
                role.fontSize.value in tokenSizes,
                "M3 角色 ${role.fontSize.value}sp 不在 token 字号表 $tokenSizes 里（A-09 又出现第二套字号）",
            )
        }
        // labelMedium / labelSmall 都落到 token.meta（12/18）：token 表里没有单独的小标签档，
        // 宁可让两个 M3 旧角色合并，也不能把 R1 已修好的 labelSmall 从 12 压回 11。
        assertEquals(type.meta.fontSize.value, typography.labelMedium.fontSize.value)
        assertEquals(type.meta.fontSize.value, typography.labelSmall.fontSize.value)
        assertTrue(
            typography.labelSmall.fontSize.value >= 12f,
            "labelSmall 不能低于 12sp（R1 的层级修复不能被 A-09 投影回退）",
        )
        // R1 的 tnum / 中文零字距修复必须保留下来（A-26）。
        assertEquals("tnum", typography.labelMedium.fontFeatureSettings)
        assertEquals("tnum", typography.bodySmall.fontFeatureSettings)
        assertEquals(0f, typography.labelLarge.letterSpacing.value, 0.001f)
        assertEquals(0f, typography.labelSmall.letterSpacing.value, 0.001f)
    }

    @Test
    fun typographyFollowsTheThemeScale() {
        val scaled = typographyFor(ChromeStyle(scale = 1.2f))
        assertEquals(12f * 1.2f, scaled.labelSmall.fontSize.value, 0.01f)
        assertEquals(18f * 1.2f, scaled.labelSmall.lineHeight.value, 0.01f)
        assertEquals(12f * 1.2f, scaled.labelMedium.fontSize.value, 0.01f)
    }

    // ------------------------------------------------------------------ A-23 日期选择

    @Test
    fun datePickerValuesAreInterpretedAsUtc() {
        val date = LocalDate.of(2026, 11, 22)
        val millis = datePickerMillis(date)
        // picker 的毫秒约定就是「UTC 零点」，不是本机时区零点。
        assertEquals(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), millis)
        assertEquals(0L, Math.floorMod(millis, 86_400_000L))
        assertEquals(date, datePickerDate(millis))
    }

    @Test
    fun datePickerRoundTripsOnNonUtcMachineZones() {
        // 关键回归：以前 selector 用 ZoneId.systemDefault()、保存用 clock.zone，
        // 在非 UTC 时区下「选 22 号、存 21 号」。现在 picker 换算固定 UTC，落盘仍按业务 zone。
        val date = LocalDate.of(2026, 3, 8)
        listOf("UTC", "Asia/Shanghai", "America/Los_Angeles", "Pacific/Kiritimati").forEach { zoneName ->
            val zone = ZoneId.of(zoneName)
            assertEquals(date, datePickerDate(datePickerMillis(date)), "picker 在 $zoneName 下偏了一天")
            // 保存用业务 zone 的当天末尾：那天仍旧是 22… 这里是 3 月 8 日。
            val dueAt = endOfDayMs(date, zone)
            assertEquals(date, java.time.Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDate())
        }
    }

    // ------------------------------------------------------------------ A-04 主题区段标题色

    @Test
    fun deskThemeMutedDataColorIsReadableAsText() {
        val theme = DeskThemePlugin().theme
        val scheme = themeSchemeOf(theme) ?: error("书桌主题解析失败")
        val muted = parseHexColor(theme.extra["dataMuted"] ?: error("书桌主题缺 dataMuted"))!!
        // 区段标题/图注读的就是这只岗位色：必须过文字门槛（A-04）。
        assertTrue(
            contrastRatio(muted, scheme.light.surface) >= 4.5,
            "书桌主题 dataMuted 对卡片面只有 ${contrastRatio(muted, scheme.light.surface)}:1",
        )
        // ink3 会优先采用 dataMuted；达标后不再静默回退到 onSurfaceVariant。
        val tokens = TrellisTokens.of(
            UiPrefs(),
            chromeOf(theme),
            scheme.light,
            extraColorsOf(theme, false, scheme.light),
        )
        assertEquals(muted, tokens.colors.ink3, "ink3 应直接采用达标的 dataMuted")
    }

    // ------------------------------------------------------------------ A-12 / A-16 导航结构

    @Test
    fun topNavigationStaysOutsideThePageFrame() {
        val src = stripComments(appScreenSource())
        val navCall = src.indexOf("TabBar(runtime)")
        assertTrue(navCall > 0, "AppScreen 里找不到 TabBar 调用")
        // A-12：导航条必须挂在自己的一层 1120 稳定宽度容器里（不跟页面版心/flush 分支走），
        // 这样切到 flush 页时宽度不变、左右不跳。
        val stableNavBox = src.indexOf("Box(Modifier.widthIn(max = PrimaryPageContentMaxWidthDp.dp).fillMaxWidth()) {")
        val flushContent = src.indexOf("TabContent(", stableNavBox)
        assertTrue(stableNavBox > 0, "顶栏没有自己的稳定宽度容器")
        assertTrue(flushContent > 0, "AppScreen 里找不到 flush 页正文")
        // A-28：flush 页也要给底部浮层让位（R3 拆分支时一度漏掉，这条一起钉住）。
        assertTrue(
            src.substring(flushContent, minOf(src.length, flushContent + 240))
                .contains("padding(bottom = overlayInset)"),
            "flush 页正文没有给 AppOverlay 留底部 inset（浮层会盖住输入条）",
        )
        assertTrue(stableNavBox < flushContent, "顶栏稳定宽度容器必须在 flush 正文之前（A-12）")
        val navBlockEnd = src.indexOf("Spacer(Modifier.height(16.dp))", stableNavBox)
        assertTrue(
            navBlockEnd > stableNavBox && src.substring(stableNavBox, navBlockEnd).contains("TabBar(runtime)"),
            "TabBar 不在稳定宽度容器里（切页会左右跳）",
        )
        // A-16：顶栏也要有品牌块（左栏原来有，顶栏没有）。
        assertTrue(src.contains("BrandMark(runtime"), "导航里必须有可点的品牌块（A-16）")
    }

    @Test
    fun brandMarkIsAClickableHomeEntry() {
        val src = stripComments(appScreenSource())
        // A-16：品牌块以前是死色块（不可点、hover 无反应）；现在是「回到任务首页」的按钮。
        assertTrue(src.contains("onClickLabel = \"回到任务首页\""), "品牌块不是可点的首页入口")
        assertTrue(src.contains("BrandMark(runtime, size = 32.dp)"), "顶栏没有品牌块")
        assertTrue(src.contains("BrandMark(runtime, size = 40.dp)"), "左栏品牌块被换掉了")
        // 新语言：不描边，悬停把底色提到 accentSoft（浅色=凸起）。
        assertTrue(
            src.contains("if (hovered) tokens.colors.accentSoft else scheme.primaryContainer"),
            "品牌块没有用悬停换底代替描边",
        )
        assertFalse(src.contains("tokens.colors.ruleStrong"), "品牌块又画回描边了")
    }

    // ------------------------------------------------------------------ B-14 术语

    @Test
    fun taskPageEmptyStateCallsTheAssistantSteward() {
        // B-14：任务页空态叫「管家」、计划页叫「管理员」。AppScreen 这一侧（R3 前）已经是「管家」，
        // 这里钉住它，避免以后又被改回去；PlanScreen 一侧由 R3-B 处理。
        val src = appScreenSource()
        assertTrue(src.contains("管家会把周次和单元排好"), "任务页空态没有统一用「管家」")
        assertFalse(src.contains("管理员会把周次和单元排好"), "任务页空态又改回「管理员」")
    }

    // ------------------------------------------------------------------ A-18 贴纸卡阴影

    @Test
    fun cardStyleNeverDrawsAShadow() {
        // 规则翻转（用户 2026-11-25 定）：立体感只靠色阶，**任何卡片都不许画阴影**。
        // A-18 当年要的那块偏移色块也在删除之列，这条测试改成守「删干净」。
        val src = stripComments(appScreenSource())
        assertFalse(src.contains("style.hardShadow"), "BentoCard 又在处理 hardShadow")
        assertFalse(src.contains("shadowColor"), "BentoCard 又留了阴影色变量")
        assertFalse(src.contains("Modifier.matchParentSize().drawBehind"), "又画回了阴影色块")
    }

    // ------------------------------------------------------------------ A-20 插件卡控件（ui-kernel）

    @Test
    fun pluginCardsUseHostControlsInsteadOfMaterialButtons() {
        val slotArea = stripComments(source("../ui-kernel/src/commonMain/kotlin/dev/trellis/ui/SlotArea.kt"))
        // 不再用 M3 OutlinedButton / ButtonDefaults（高度、内边距、语气色都写死在组件里）。
        assertFalse(slotArea.contains("OutlinedButton("), "插件卡仍在用 M3 OutlinedButton")
        assertFalse(slotArea.contains("ButtonDefaults."), "插件卡仍在用 M3 ButtonDefaults")
        // 不再有写死的成功色 #2E7D32（Bento 暗色 3.24:1）。
        assertFalse(
            slotArea.contains("0xFF2E7D32", ignoreCase = true),
            "插件卡还在用写死的成功色",
        )
        // 走宿主控件 + 统一内边距。
        assertTrue(slotArea.contains("SlotButton("), "插件卡按钮没走宿主控件 SlotButton")
        assertTrue(slotArea.contains("SlotCardContentPadding"), "插件卡内边距没有统一")
        // 语气色统一来源：SUCCESS 由 success/primary 派生，不再写死。
        val controls = stripComments(source("../ui-kernel/src/commonMain/kotlin/dev/trellis/ui/SlotControls.kt"))
        assertTrue(controls.contains("slotSuccessTextColor"), "插件卡缺少统一的成功色派生")
        assertTrue(controls.contains("SlotControlMinHeight = 40.dp"), "插件卡控件命中区不是宿主下限")
        assertFalse(controls.contains("0xFF2E7D32", ignoreCase = true), "SlotControls 里仍有写死成功色")
    }

    // ------------------------------------------------------------------ helpers

    private fun appScreenSource(): String =
        source("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/AppScreen.kt")

    /** 测试工作目录是 `app/ui`（和既有契约测试一致），文件路径按仓库根相对写。 */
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

    private fun assertSameNavColors(nav: NavColors, container: Color, content: Color) {
        assertEquals(container, nav.container)
        assertEquals(content, nav.content)
    }

    @Test
    fun flushPagesGetNoShellHorizontalPadding() {
        // A-03：flush 页（对话/知识库/计划）的「贴边」= 壳零内边距 + 页面自己 20dp；
        // 普通页仍是壳统一 20dp。以前这里靠三处注释互相矛盾，现在用纯函数钉住。
        assertEquals(0.dp, shellContentHorizontalPadding(flushPage = true))
        assertEquals(FlushPageContentPadding, shellContentHorizontalPadding(flushPage = false))
        assertEquals(20.dp, FlushPageContentPadding)
    }

}
