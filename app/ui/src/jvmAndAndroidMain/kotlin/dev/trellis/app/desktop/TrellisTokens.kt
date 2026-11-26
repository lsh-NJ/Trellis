package dev.trellis.app.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.ui.ExtraColors

/**
 * 设计 token：宿主界面里**所有**间距、圆角、行高、字级、颜色角色都从这里取。
 *
 * 为什么要有这一层（2026-11-06 UI 评审的诊断）：
 * 以前颜色有三套来源（M3 ColorScheme / ExtraColors 岗位色 / 各处写死的 `Color(0x…)`），
 * 几何量则是 982 处 dp 字面量加 12 种圆角；主题包声明了圆角 3，控件却写死 6、
 * 插件卡用 12 —— 同一屏上三种圆角语言。这个文件把「能设计的东西」收成一等公民，
 * 组件只许读角色，不许再写数字。
 *
 * 和 M3 的关系：**不是替代，是收敛**。`MaterialTheme.colorScheme` 仍然由主题包
 * 决定（[TokenColors] 只是把它的语义重新命名成设计角色，再加两个它没有的：
 * 发丝线 [TokenColors.rule] 与必须过 3:1 的 [TokenColors.ruleStrong]）；
 * 字号角色是 M3 Typography 的**唯一来源**（A-09）：`AppTheme.typographyFor` 把每个
 * M3 角色映射到 [TokenType] 的一档，界面里不管读 `MaterialTheme.typography.*` 还是
 * `tokens.type.*`，看到的都是这张表，不会再出现「文档写 20/28、代码里 11sp」的漂移。
 *
 * 卡片边界这条线的语义在 2026-11-22 R0 清算时定死在配色装配层：
 * `ColorScheme.outlineVariant` = 卡片边界（对表面与页面底 ≥3:1，宿主卡片直接读它），
 * [TokenColors.rule] = 由它压回来的装饰发丝线。等宿主卡片统一改读
 * [TokenColors.ruleStrong]（见 A-01 的后续集成项），outlineVariant 才可以放回浅色发丝线。
 *
 * 密度：**不缩放 [Density]**。以前 compact 是把 Density 乘 1.12，连文字一起放大
 * 12%，于是「紧凑」比「标准」还大。密度只该改行高和内边距（[TokenRows]），
 * 字号由 [UiPrefs.fontScale] 单独管。
 */
@Immutable
internal data class TrellisTokens(
    val colors: TokenColors,
    val type: TokenType,
    val space: TokenSpace,
    val radius: TokenRadius,
    val rows: TokenRows,
    val elevation: TokenElevation = TokenElevation(),
    /** 阴影档位（v3.1）：只给控件和浮层，内容块没有环境影。 */
    val shadow: TokenShadow = TokenShadow(),
    /**
     * 发丝线宽度。
     *
     * 规范要求 0.5px「恒为 1 物理像素」，但那条结论是在**浏览器**里量的：CSS 会把
     * 0.5px 吸附成整像素。Compose 走 Skia，不做吸附——0.5dp 在 1× 屏上按 50% 覆盖
     * 抗锯齿，画出来是「半强度的 1px」，比不画还糟。所以按密度给值：
     * 2× 及以上 0.5dp（正好 1 物理像素），1× 用 1dp。
     */
    val hairline: Dp = 1.dp,
    /** 当前皮肤（classic / mist）。组件需要按皮肤改布局时读它，而不是自己猜。 */
    val skin: String = SKIN_CLASSIC,
) {
    companion object {
        fun of(
            prefs: UiPrefs,
            chrome: ChromeStyle,
            scheme: ColorScheme,
            extra: ExtraColors,
            /** 屏幕像素密度；决定发丝线宽度（见 [TrellisTokens.hairline]）。 */
            density: Float = 1f,
        ): TrellisTokens {
            val mist = prefs.skin == SKIN_MIST
            val dark = scheme.background.luminance() < 0.5f
            return TrellisTokens(
                colors = tokenColors(scheme, extra, mist, dark),
                type = tokenType(chrome, mist),
                space = TokenSpace(),
                radius = if (mist) {
                    TokenRadius(
                        control = 10.dp,
                        // 用户显式改过圆角就用他的；没改过（FOLLOW_THEME_RADIUS）跟皮肤走。
                        card = if (prefs.radius < 0) 14.dp else prefs.radius.dp,
                        overlay = 16.dp,
                        micro = 4.dp,
                        small = 8.dp,
                    )
                } else {
                    TokenRadius(
                        control = chrome.controlRadius.dp,
                        card = if (prefs.radius < 0) chrome.cardRadius.dp else prefs.radius.dp,
                    )
                },
                rows = TokenRows.of(prefs.density, mist),
                hairline = if (density >= 2f) 0.5.dp else 1.dp,
                skin = if (mist) SKIN_MIST else SKIN_CLASSIC,
            )
        }

        /** 只给预览/离屏测试用；真实界面一律由 [AppTheme] 注入。 */
        fun fallback(): TrellisTokens = of(UiPrefs(), ChromeStyle(), lightColorScheme(), ExtraColors())
    }
}

/** 颜色角色：一屏最多 3 个强调来源（accent / mark / danger-warn），其余交给 ink 阶梯。 */
@Immutable
internal data class TokenColors(
    /** 页面底。 */
    val bg: Color,
    /**
     * 卡片/浮层表面。
     *
     * 卡片与页面底只差 1.07–1.09:1（A-01），所以「卡片在哪」全靠描边：宿主卡片
     * 读的是配色方案的 `outlineVariant`，装配层保证它对表面与页面底都 ≥3:1
     * （见 [CARD_LINE_CONTRAST_MIN]）。容器色本身不承担这个职责。
     */
    val surface: Color,
    /** 凹下去的底（分组底、轨道、输入框内底）。 */
    val sunken: Color,
    /** 正文墨色。 */
    val ink: Color,
    /** 次级文字。 */
    val ink2: Color,
    /** 元信息：时间、计数、注释；**不达 AA 的浅灰不再出现在文字上**。 */
    val ink3: Color,
    /**
     * 装饰发丝线：卡片分隔，不承担「控件边界」职责，不要求 3:1。
     *
     * 它不是主题声明的那个浅色值，而是把卡片边界线（≥3:1 的 outlineVariant）
     * 往表面压回 [HAIRLINE_DIM_TOWARD_SURFACE] 之后的重量（约 1.2–1.5:1）——
     * 边界线抬了，分隔线不跟着变粗。
     */
    val rule: Color,
    /** 强线：控件边界、表格线、未选中单选框，保证对表面 ≥3:1。 */
    val ruleStrong: Color,
    /** 动作色（按钮、选中、链接）。 */
    val accent: Color,
    val onAccent: Color,
    /** 强调底（选中行底、AI 建议底）。 */
    val accentSoft: Color,
    val onAccentSoft: Color,
    /** 荧光笔：只用来标 AI 撰写与概念高亮，绝不当正文色。 */
    val mark: Color,
    val onMark: Color,
    val dayDone: Color,
    val onDayDone: Color,
    val danger: Color,
    val warn: Color,
    /** 完成/通过，保证对表面可读（主题给的是底色的场合退回 accent）。 */
    val ok: Color,
    /** 信息/中性数据，复用 tertiary。 */
    val info: Color,
    /** 页面底渐变两端（雾面皮肤用；经典皮肤两者都等于 [bg]）。 */
    val bgTop: Color = bg,
    val bgBottom: Color = bg,
    /**
     * 二级背景：大块容器（侧栏、对话区、编辑卡）的底。
     *
     * 它比页面底亮，但**不是纯白**——这样容器内部的重点组件（卡片、气泡、输入条）
     * 才能用纯白的 [surface] 再往上抬一层。三层：bg < surfaceBase < surface。
     */
    val surfaceBase: Color = surface,
    /** 背景块的渐变两端：顶部更接近主题底，底部更接近白一点点（淡渐变，不是曲面）。 */
    val panelTop: Color = surfaceBase,
    val panelBottom: Color = surfaceBase,
    /** 浮层面：对话框、菜单、提示条。经典皮肤等于 [surface]。 */
    val surfaceRaised: Color = surface,
    /** 材质边界：卡面外沿。**只做锐化**，不承担分割（分割用 [rule]）。 */
    val edge: Color = rule,
    /** 悬停叠加层（浅 5%／深 6%）。 */
    val hoverTint: Color = Color.Transparent,
    /** 按下叠加层（浅 10%／深 12%）。 */
    val pressTint: Color = Color.Transparent,
    /** 聚焦环与选中描边（强调色 55%）。 */
    val accentLine: Color = accent.copy(alpha = 0.55f),
    /** 凸起块投到背景上的阴影色（内容块**不用**，保留给历史调用点）。 */
    val shadowAmbient: Color = ink.copy(alpha = 0.10f),
    /** 凹陷块顶部压暗的内阴影色。 */
    val shadowInner: Color = ink.copy(alpha = 0.16f),
    /** 凹陷块底部的微亮（让槽有厚度，而不是一块死色）。 */
    val shadowHighlight: Color = Color.White.copy(alpha = 0.55f),
    /**
     * 接触影：可点控件贴地的那一层（v3.1）。
     *
     * 只给按钮、动作片、chip、计时钮、复选框载体；**内容块不许用**。浅色用墨绿、
     * 深色用纯黑——深色底上墨绿会发灰。
     */
    val shadowContact: Color = ink.copy(alpha = 0.06f),
    /** 接触影顶部 2dp 的软高光，替代一条硬内描边。 */
    val shadowContactRim: Color = Color.White.copy(alpha = 0.48f),
    /** 浮层影：对话框、菜单、Toast。 */
    val shadowOverlay: Color = ink.copy(alpha = 0.16f),
    /** 浮层影的近端第二层，让浮层和底之间有一道更实的接触。 */
    val shadowOverlayNear: Color = ink.copy(alpha = 0.08f),
)

/** 字号角色。行高与字号成对出现，避免「11sp 用了 22 行高」这种隐性放大。 */
@Immutable
internal data class TokenType(
    /** 11/16：最短的元信息。 */
    val caption: TextStyle,
    /** 12/18：标签、状态、列表副行。 */
    val meta: TextStyle,
    /** 13/20/500：控件文字。 */
    val control: TextStyle,
    /** 14/22：界面正文。 */
    val body: TextStyle,
    /** 16/24/600：卡片标题、区段标题。 */
    val title: TextStyle,
    /** 20/28/600：页标题。 */
    val page: TextStyle,
    /** 28/34/600 等宽数字：KPI、读数。 */
    val stat: TextStyle,
    /** 16/28：长文阅读（对话正文、笔记正文）。 */
    val read: TextStyle,
    /** 13/20：代码与时间戳。 */
    val code: TextStyle,
)

/**
 * 高程：**不用线分割层级**，靠阴影。
 *
 * 规则（用户 2026-11-24 定的）：浅色是「凸起」、深色是「凹陷」，要着重表现的那块一定相对更浅。
 * 所以凸起块往外投阴影，凹陷块往里吃阴影；线的职责到这里就结束了。
 */
@Immutable
internal data class TokenElevation(
    /**
     * 卡片/分组块的抬升。
     *
     * **0**：对照真实样张（DSH 设置页），内容卡没有任何可见投影——它靠「比页面底更浅」分家。
     * 投影只留给浮层（对话框/菜单）和凹槽里的胶囊。规范第 75 行本来也是这么写的。
     */
    val card: Dp = 0.dp,
    /** 凹槽里的胶囊：抬升要小，阴影落在槽里而不是飞出槽外。 */
    val pill: Dp = 2.dp,
    /** 浮层（对话框、菜单）。 */
    val overlay: Dp = 20.dp,
    /** 凹陷块顶部内阴影的扩散高度。 */
    val sunken: Dp = 3.dp,
)

/**
 * 阴影的一档：模糊半径、纵向偏移、叠几层环。
 *
 * 颜色不进这里——同一档在浅色/深色下要用不同的颜色（浅色墨绿、深色纯黑），
 * 由 [TokenColors.shadowContact] 等角色提供。
 */
@Immutable
internal data class ShadowSpec(
    val blur: Dp,
    val offsetY: Dp,
    val layers: Int,
)

/**
 * 影的档位（v3.1 · 2026-11-27 用户拍板「B 就行」）。
 *
 * - [contact]：只给可点控件。0 1px 2px，肉眼只在控件近旁一带，离开卡片就散掉；
 * - [overlay] / [overlayNear]：只给浮层（对话框、菜单、Toast），双层叠出大气层。
 *
 * **内容块没有环境影**：卡片、面板、右栏仍旧靠色阶分家（比背景亮=凸起），
 * 这条是 v3 的底线。谁想给卡片加投影，先看一眼 ShadowContractTest。
 */
@Immutable
internal data class TokenShadow(
    val contact: ShadowSpec = ShadowSpec(blur = 2.dp, offsetY = 1.dp, layers = 6),
    val overlay: ShadowSpec = ShadowSpec(blur = 32.dp, offsetY = 12.dp, layers = 18),
    val overlayNear: ShadowSpec = ShadowSpec(blur = 6.dp, offsetY = 2.dp, layers = 6),
)

/** 间距阶梯：4 的倍数，只有这七档。 */
@Immutable
internal data class TokenSpace(
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val huge: Dp = 48.dp,
)

/** 圆角：控件一档、卡片一档、浮层一档，胶囊单独一档。 */
@Immutable
internal data class TokenRadius(
    val control: Dp,
    val card: Dp,
    val overlay: Dp = 12.dp,
    val pill: Dp = 999.dp,
    /** 微装饰：色点、进度条端、迷你标签（扫出来 65 处 2–4dp 全靠这一档收口）。 */
    val micro: Dp = 4.dp,
    /** 中间档：小标签、缩略图（雾面阶梯 8）。 */
    val small: Dp = 8.dp,
)

/**
 * 行高：密度的**唯一**落点。
 *
 * 这三档不是随便定的：32 是「一屏能扫完的任务表」，40 是「有目标的点击行」
 * （44 是触摸底线，桌面行不需要），48 是「宽松到能喘气」。控件高度这一轮不动，
 * 仍是 [ControlHeight] 的 44dp，等批 2 的统一组件再按场景取 32/36/40。
 */
@Immutable
internal data class TokenRows(
    val compact: Dp,
    val standard: Dp,
    val comfortable: Dp,
    /** 当前密度对应的行高，组件直接用这个。 */
    val active: Dp,
) {
    companion object {
        fun of(density: String, mist: Boolean = false): TokenRows {
            // 雾面：舒适档 40→36（规范 §2.6），宽松档 48→44。
            val standard = if (mist) 36.dp else 40.dp
            val relaxed = if (mist) 44.dp else 48.dp
            return when (density) {
                "compact" -> TokenRows(32.dp, standard, relaxed, 32.dp)
                "relaxed" -> TokenRows(32.dp, standard, relaxed, relaxed)
                else -> TokenRows(32.dp, standard, relaxed, standard)
            }
        }
    }
}

internal val LocalTrellisTokens = staticCompositionLocalOf { TrellisTokens.fallback() }

// ---------------------------------------------------------------------------
// 派生：主题/偏好 → 角色
// ---------------------------------------------------------------------------

private fun tokenColors(
    scheme: ColorScheme,
    extra: ExtraColors,
    mist: Boolean = false,
    dark: Boolean = false,
): TokenColors {
    // 强线必须真的看得见：主题给的 outline 不够 3:1 就退到 onSurfaceVariant。
    // 这不是「兜底配色」——目标主题都会自己把 outline 调到 3:1 以上，这里是防
    // 第三方主题包把边界线交成 2:1 的浅灰（评审里 Bento 的卡片线就是这么来的）。
    val ruleStrong = if (contrastRatio(scheme.outline, scheme.surface) >= 3.0) {
        scheme.outline
    } else {
        scheme.onSurfaceVariant
    }
    // 完成色：主题的 success 是「底」（青柠那种），不能直接当文字；当文字不达标就用动作色。
    val ok = if (contrastRatio(extra.success, scheme.surface) >= 4.5) extra.success else scheme.primary
    // 发丝线：配色层的 outlineVariant 已经被抬成 3:1 的卡片边界，这里压回装饰重量，
    // 免得所有分隔线跟着变成硬边（A-01 只要求卡片可辨，不要求每一条线都变粗）。
    val rule = hairlineFor(scheme.outlineVariant, scheme.surface)
    // 元信息色也是**文字**，必须过 4.5。暗色下 dataMuted 只被推到 3:1（它是岗位色，
    // 主要给图表），所以当文字不达标时退到 onSurfaceVariant —— 它是保证了正文级对比的。
    val ink3 = if (contrastRatio(extra.dataMuted, scheme.surface) >= 4.5) {
        extra.dataMuted
    } else {
        scheme.onSurfaceVariant
    }
    // 雾面皮肤：三级线、状态叠加、渐变底全部从墨色派生，不新增硬编码色值——
    // 这样主题包（书桌/Bento）换配色时，雾面的层次关系还是对的。
    val inkBase = scheme.onSurface
    val mistEdge = inkBase.copy(alpha = if (dark) 0.05f else 0.06f)
    val mistRule = inkBase.copy(alpha = 0.10f)
    val mistHover = inkBase.copy(alpha = if (dark) 0.06f else 0.05f)
    val mistPress = inkBase.copy(alpha = if (dark) 0.12f else 0.10f)
    // 底渐变两端：上端往卡面提（两个明暗模式卡面都比底亮），下端往黑压。
    val mistTop = lerp(scheme.background, scheme.surface, 0.30f)
    val mistBottom = lerp(scheme.background, Color.Black, if (dark) 0.10f else 0.03f)
    // 雾面皮肤的三级中性色是**固定的**：页面底、背景块、功能组件。
    // 用户 2026-11-25 定：主题色只改强调色（accent/选中/按钮），这几层灰不随主题漂；
    // 背景块必须和浅灰底明显分开，否则「大块融进背景」。
    // 页面底再压一点：好让「淡主题色的背景块」稳稳落在灰底和纯白之间。
    val gBg = if (dark) Color(0xFF141614) else Color(0xFFE7E7E3)
    val gBgTop = if (dark) Color(0xFF171A17) else Color(0xFFEAEAE6)
    val gBgBottom = if (dark) Color(0xFF111311) else Color(0xFFE2E2DE)
    // 背景块 = **淡主题色**，不是灰：从近白往主题色里掺一点，做竖向渐变。
    // 这样它既和页面灰底分开，又和纯白的功能组件分开（色相 + 明度两层差）。
    val tint = if (dark) Color.White else scheme.primary
    val gPanel = if (dark) {
        Color(0xFF1E211E)
    } else {
        lerp(Color.White, tint, 0.075f)
    }
    val gPanelTop = if (dark) {
        Color(0xFF1C1F1C)
    } else {
        // 顶部只掺 4%：几乎白，但带一点主题色的冷。
        lerp(Color.White, tint, 0.04f)
    }
    val gPanelBottom = if (dark) {
        Color(0xFF232623)
    } else {
        // 底部掺 11%：纸面往下沉的那口气。
        lerp(Color.White, tint, 0.11f)
    }
    val gSurface = if (dark) Color(0xFF2A2D2A) else Color.White
    val gSunken = if (dark) Color(0xFF0E100E) else Color(0xFFE4E4E1)

    return TokenColors(
        bg = if (mist) gBg else scheme.background,
        bgTop = if (mist) gBgTop else scheme.background,
        bgBottom = if (mist) gBgBottom else scheme.background,
        surface = if (mist) gSurface else scheme.surface,
        // 背景层（侧栏、对话区、编辑卡）：主题底往上提 35%——同色系、明显不是纯白。
        // 整屏只有两种东西：背景（主题色的块）+ 功能组件（纯白/强调色）。
        // 取 35% 而不是 60%：再亮就成「白色的块」了，功能组件的白也就不突出了。
        surfaceBase = if (mist) gPanel else scheme.surface,
        // 背景块内部只做极淡的渐变（固定 246→250），不是曲面高光，只是让「一块面」有点体积。
        panelTop = if (mist) gPanelTop else scheme.surface,
        panelBottom = if (mist) gPanelBottom else scheme.surface,
        surfaceRaised = if (mist) gSurface else scheme.surface,
        // 凹槽必须和页面底拉开：浅色压暗 6%，深色提亮 6%。直接用 surfaceVariant 会跟着主题漂。
        sunken = if (mist) gSunken else scheme.surfaceVariant,
        ink = scheme.onSurface,
        ink2 = scheme.onSurfaceVariant,
        ink3 = ink3,
        // 阴影在深色底上要靠纯黑才切得开，浅色底上用墨色更自然（纯黑会显脏）。
        // 浅色底的阴影要够浓才「切得开」：0.15 在米白底上几乎看不见（实测只剩贴边的一条灰）。
        // 规范第 75 行：内容层不用阴影分家。所以这里只留一丝（约 2–4 级明暗），
        // 分离主要靠色阶（卡面比底亮一档），阴影只是让边缘不发硬。
        shadowAmbient = if (dark) Color.Black.copy(alpha = 0.45f) else Color(0xFF1E2B36).copy(alpha = 0.07f),
        // 「克制」：内阴影只要让人看出这是凹槽，不该抢视线。
        shadowInner = if (dark) Color.Black.copy(alpha = 0.35f) else Color(0xFF1E2B36).copy(alpha = 0.13f),
        shadowHighlight = if (dark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.55f),
        // v3.1：接触影比环境影重一点，因为它的作用范围只有控件近旁 2dp。
        shadowContact = if (dark) Color.Black.copy(alpha = 0.35f) else Color(0xFF1E2B36).copy(alpha = 0.06f),
        // 深色底上不能用白高光当描边（会发灰光），只留一丝。
        shadowContactRim = if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.48f),
        shadowOverlay = if (dark) Color.Black.copy(alpha = 0.55f) else Color(0xFF1E2B36).copy(alpha = 0.16f),
        shadowOverlayNear = if (dark) Color.Black.copy(alpha = 0.30f) else Color(0xFF1E2B36).copy(alpha = 0.08f),
        rule = if (mist) mistRule else rule,
        ruleStrong = ruleStrong,
        edge = if (mist) mistEdge else ruleStrong,
        hoverTint = if (mist) mistHover else Color.Transparent,
        pressTint = if (mist) mistPress else Color.Transparent,
        // 雾面皮肤的强调色再压深一档：主题给的绿偏亮，铺在白卡上「跳」得不够稳。
        // 浅色下往黑压 22%，深色下保持主题色（暗底上再压会更糊）。
        accent = if (mist) lerp(scheme.primary, Color.Black, if (dark) 0f else 0.22f) else scheme.primary,
        onAccent = scheme.onPrimary,
        // 浅底（选中行、图标圆片）也跟着沉一档，免得它比强调色本身还亮。
        accentSoft = if (mist) {
            lerp(scheme.primaryContainer, scheme.primary, if (dark) 0f else 0.18f)
        } else {
            scheme.primaryContainer
        },
        onAccentSoft = scheme.onPrimaryContainer,
        accentLine = if (mist) {
            lerp(scheme.primary, Color.Black, if (dark) 0f else 0.22f).copy(alpha = 0.55f)
        } else {
            scheme.primary.copy(alpha = 0.55f)
        },
        mark = extra.mark,
        onMark = extra.onMark,
        dayDone = extra.dayDone,
        onDayDone = extra.onDayDone,
        danger = extra.danger,
        warn = extra.warning,
        ok = ok,
        info = scheme.tertiary,
    )
}

/**
 * 主题字族 → 实际字体（A-29）。
 *
 * 主题包的 `type.labelFamily / titleFamily / displayFamily` 以前**通过了校验却完全不生效**：
 * [ChromeStyle] 把值收下了，[tokenType] 却一律用 `FontFamily.Default`。现在它们真的落到
 * 字号角色上，但按「这一档主要排什么」分开：
 *  - label → caption / meta / control（小标、计数、控件文字）；
 *  - title → title / page（卡片标题、页标题）；
 *  - display → stat（KPI 大数字、读数）。
 *
 * 为什么正文（body / read）不跟主题换：中文长文可读性优先。包里只有 Barlow Condensed
 * 与 IBM Plex Mono，都没有 CJK 字形，中文会回退系统字体；小标/标题里数字与英文得到
 * 主题的「编辑感」，正文则保持系统字体。这也是 `docs/examples/bento-style.md` 里
 * 「宿主换字族与字号」承诺的落点。
 */
internal fun themeFontFamily(name: String): FontFamily = when (name) {
    "mono" -> AppFonts.families.mono
    "serif" -> AppFonts.families.serif
    "condensed" -> AppFonts.families.condensed
    // default 与任何未知值都退回系统字体（ThemePacks 已经校验过，这里只是保底）。
    else -> FontFamily.Default
}

/**
 * A-30：控件视觉尺寸必须容得下字级行高。
 *
 * 主题缩放（`ChromeStyle.scale` 1.2）× 系统字号（`fontScale` 1.15）下，固定 20dp 的
 * 勾选框 / 28dp 的 chip 会把 ✓ 和标签裁掉。这里把 token 行高按系统字号换算成 dp，
 * 与设计下限取大者作为视觉最小尺寸；组件用 `defaultMinSize` 承接，内容变大时只长不裁。
 */
internal fun textFittingMinHeight(style: TextStyle, fontScale: Float, floor: Dp): Dp {
    val lineHeight = with(Density(1f, fontScale)) { style.lineHeight.toDp() }
    return maxOf(floor, lineHeight)
}

/**
 * 字号角色。`chrome.scale` 是主题包给的整页缩放（0.85–1.2），乘在字号和行高上。
 *
 * 字族由主题的三档声明决定（见 [themeFontFamily]）：label / title / display 各管一档；
 * 正文固定系统字体，[TokenType.code] 固定等宽。中文在 mono / condensed 里没有字形时
 * 按平台回退，只影响数字与拉丁字母的观感，不影响可读性。
 */
internal fun tokenType(chrome: ChromeStyle, mist: Boolean = false): TokenType {
    val s = chrome.scale
    val labelFamily = themeFontFamily(chrome.labelFamily)
    val titleFamily = themeFontFamily(chrome.titleFamily)
    val displayFamily = themeFontFamily(chrome.displayFamily)
    fun role(
        size: Int,
        line: Int,
        weight: FontWeight = FontWeight.Normal,
        family: FontFamily = FontFamily.Default,
        features: String? = null,
    ): TextStyle = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = (size * s).sp,
        lineHeight = (line * s).sp,
        // A-09/A-26：字距归零写在**这张唯一字号表**里。以前 M3 typography 另抄一份 0 字距，
        // 现在 M3 由 token 派生（见 AppTheme.typographyFor），中文标签的字距修复只需维护一处。
        letterSpacing = 0.sp,
        fontFeatureSettings = features,
    )
    return TokenType(
        caption = role(11, 16, family = labelFamily),
        // A-26：meta / control 大量用于「3 条」「12 分钟」「7/12」这类**会变的数字**，
        // 比例字宽下每换一个数字整行就轻微抖一下。tnum 只改数字字形，中文标签不受影响。
        meta = role(12, 18, family = labelFamily, features = "tnum"),
        control = role(13, 20, FontWeight.Medium, family = labelFamily, features = "tnum"),
        // 正文固定系统字体：中文长文不跟主题换族（A-29 的取舍，见 themeFontFamily）。
        body = role(14, 22),
        // 雾面把卡片标题与页标题各提一档（16→18、20→26）：14 的正文配 20 的页标题
        // 在桌面视距下层级不够，规范 §2.5 的比值是 1.25× 与 1.86×。
        title = if (mist) {
            role(18, 25, FontWeight.SemiBold, family = titleFamily)
        } else {
            role(16, 24, FontWeight.SemiBold, family = titleFamily)
        },
        page = if (mist) {
            role(26, 33, FontWeight.SemiBold, family = titleFamily)
        } else {
            role(20, 28, FontWeight.SemiBold, family = titleFamily)
        },
        // 等宽数字：读数变化时字宽不跳（KPI、进度、时长）。
        stat = role(28, 34, FontWeight.SemiBold, family = displayFamily, features = "tnum"),
        read = role(16, 28),
        code = role(13, 20, FontWeight.Normal, AppFonts.mono),
    )
}

/**
 * 三档断点（dp）。批 6 起不再到处写魔法数：<720 窄窗（手机/半屏）、720–1100 中窗、
 * >1100 宽窗。任务页两栏、知识库右栏、计划抽屉都按这三档决定形态。
 */
internal object TrellisBreakpoints {
    const val compact = 720f

    /**
     * 两栏阈值（900dp）：任务页从这里开始「左清单 + 右 340dp 盘点栏」。
     *
     * A-22：这里原来写 760，而任务页自己的注释又写「< 900 单列」——窗口 760–899
     * 实际已经分栏，代码和注释互相矛盾。统一取 900：扣掉左侧导航（88dp）和页面
     * 内边距（40dp）之后，两栏各自还剩下 ≥ 380dp 的可读宽度。
     */
    const val twoColumn = 900f

    const val medium = 1100f
}
