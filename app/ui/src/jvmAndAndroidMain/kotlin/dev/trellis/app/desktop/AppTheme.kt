package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.trellis.ui.DynamicCardStyle
import dev.trellis.ui.ExtraColors
import dev.trellis.ui.LocalAppFonts
import dev.trellis.ui.LocalCardStyle
import dev.trellis.ui.LocalExtraColors

/**
 * 把用户/agent 改的界面偏好翻译成 Compose 主题。
 *
 * 只在这一层翻译：界面代码里继续用 MaterialTheme 的语义色、继续写 dp ——
 * 换配色不会让任何一处的对比度关系失效，改密度也不会让某个组件单独变形。
 *
 * 2026-11-06 之后多了 [TrellisTokens]：颜色/字号/间距/圆角/行高的**角色**
 * 在这里一次性算好，往下通过 [LocalTrellisTokens] 提供。组件该做的是读角色
 * （`tokens.radius.control`），不是再拍一个 `6.dp`。
 *
 * [themeScheme] 来自 L2 主题包（插件贡献、宿主校验过）；为空时落回
 * [schemeFor] / [darkSchemeFor] 生成的配色方案。两条路最终都是同一个 ColorScheme，
 * 界面层不需要知道现在用的是哪一种。
 *
 * 根部的 [Surface] 是「整页只认一个主题」的兜底：底色、正文默认颜色都在这里刷一次。
 * 少了它，窗口会用系统默认的白底，而里面的卡片/导航却按暗色方案取色，
 * 就会出现「一部分跟随、一部分不跟随」。
 */
@Composable
internal fun AppTheme(
    prefs: UiPrefs,
    themeScheme: ColorScheme? = null,
    dark: Boolean = false,
    chrome: ChromeStyle = ChromeStyle(),
    extra: ExtraColors = ExtraColors(),
    content: @Composable () -> Unit,
) {
    val base = LocalDensity.current
    val scheme = themeScheme ?: if (dark) darkSchemeFor(prefs) else schemeFor(prefs)
    val tokens = TrellisTokens.of(prefs, chrome, scheme, extra, base.density)
    // 字号要**乘**系统的缩放，而不是替换它。
    // 以前的写法是 `Density(..., prefs.fontScale)`，等于把用户在系统设置里调大的字号
    // 一律按 100% 处理 —— 视力不好的人把系统字体调到最大，进这个应用还是小的。
    //
    // 密度**不**乘在这里：compact 原来乘 1.12，把整页连字号一起放大 12%，
    // 「紧凑」反而比「标准」还大。密度只改行高/内边距，见 TrellisTokens.rows。
    val density = Density(base.density, base.fontScale * prefs.fontScale)
    // 卡片圆角：用户没显式改过就跟主题走（FOLLOW_THEME_RADIUS），改过就用他的。
    val cardRadius = tokens.radius.card
    val cardStyle = when (prefs.card) {
        "flat" -> DynamicCardStyle(border = false, radius = cardRadius)
        "filled" -> DynamicCardStyle(border = false, filled = true, radius = cardRadius)
        // bento：小圆角 + 硬阴影。圆角上限压到 4dp，否则投影跟着大圆角会糊掉。
        "bento" -> DynamicCardStyle(
            border = true,
            radius = cardRadius.coerceAtMost(4.dp),
            hardShadow = true,
        )
        else -> DynamicCardStyle(border = true, radius = cardRadius)
    }
    // M3 组件的圆角也走同一份 token：以前 Shapes 直接读 chrome，和插件卡（UiPrefs.radius）
    // 各写各的，于是 M3 卡片 3dp、插件卡 12dp 同屏。
    val control = tokens.radius.control
    val card = tokens.radius.card
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(control),
        small = RoundedCornerShape(control),
        medium = RoundedCornerShape(card),
        large = RoundedCornerShape(card),
        extraLarge = RoundedCornerShape(card),
    )
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typographyFor(chrome)) {
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalCardStyle provides cardStyle,
            LocalAppFonts provides AppFonts.families,
            LocalExtraColors provides extra,
            LocalTrellisTokens provides tokens,
        ) {
            // 雾面皮肤：整页铺一层竖向渐变底（上端往卡面提、下端往黑压），
            // 材质差就是从这里来的——卡面本身不必再加重描边。
            val mist = prefs.skin == SKIN_MIST
            Box(
                modifier = Modifier.fillMaxSize().then(
                    if (mist) {
                        Modifier.background(
                            Brush.verticalGradient(
                                listOf(tokens.colors.bgTop, tokens.colors.bgBottom),
                            ),
                        )
                    } else {
                        Modifier
                    },
                ),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = if (mist) Color.Transparent else MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    content = content,
                )
            }
        }
    }
}

/**
 * A-09：M3 的 Typography 不再是「第二套字号表」，而是 [TrellisTokens.type] 的投影。
 *
 * 以前这里另抄了一份 label 表（labelLarge 13/20、labelMedium 12/18、labelSmall 12/18），
 * 和 token 的 11/12/13 并存：同一个界面里两套字号系统，`labelMedium` 与 `labelSmall`
 * 甚至数值相同（评审实测 11sp 用了 79 处），改一档字号要记得改两处，迟早漂。
 * 现在每个 M3 角色都指向一个 token 角色 —— 存不存在 M3 这个名字，字号都只有一份来源。
 *
 * 映射原则：语义近的并过去，宁可让 M3 的老角色跟着降一档，也不新增字号。
 *  - display* / headline* → stat（大读数：28/34/600/tnum）
 *  - titleLarge → page（20/28）；titleMedium → title（16/24）；titleSmall → control（13/20/500）
 *  - bodyLarge → read（16/28）；bodyMedium → body（14/22）；bodySmall → meta（12/18）
 *  - labelLarge → control（13/20/500）；labelMedium / labelSmall → meta（12/18）
 *    （R1 已把 labelSmall 从 11 提到 12；这里不能为了「角色唯一」又压回 11——caption 只留给注解）
 *
 * tnum（A-26：会变的数字不抖）与 0 字距（中文标签不被拉丁字距撑开）都由 token 的
 * `role()` 统一带上，这里不再重复写一份，也不会再漏。
 *
 * 字族（A-29）：主题包的 labelFamily / titleFamily / displayFamily 现在真的生效——
 * [tokenType] 把三档分别落到「小标/控件」「标题/页标题」「大数字读数」上。主题包里只有
 * Barlow Condensed 与 IBM Plex Mono（都没有 CJK 字形），所以中文在这些档位按平台回退、
 * 数字与拉丁字母保留主题观感；正文（body/read）固定系统字体，中文长文可读性优先。
 * 等宽只留给本来就该等宽的 [TokenType.code]（代码、时间戳、计时器数字）。
 */
internal fun typographyFor(chrome: ChromeStyle): Typography {
    val type = tokenType(chrome)
    return Typography(
        displayLarge = type.stat,
        displayMedium = type.stat,
        displaySmall = type.stat,
        headlineLarge = type.stat,
        headlineMedium = type.stat,
        headlineSmall = type.stat,
        titleLarge = type.page,
        titleMedium = type.title,
        titleSmall = type.control,
        bodyLarge = type.read,
        bodyMedium = type.body,
        bodySmall = type.meta,
        labelLarge = type.control,
        labelMedium = type.meta,
        labelSmall = type.meta,
    )
}
