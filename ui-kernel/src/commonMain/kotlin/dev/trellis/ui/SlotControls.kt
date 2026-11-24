package dev.trellis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.kernel.slot.SlotTone

/**
 * 插件卡里的宿主控件（A-20）。
 *
 * 为什么要在 ui-kernel 里再写一套小按钮，而不是直接用 :app:ui 的 ChromeButton：
 * 依赖方向是 `:app:ui → :ui-kernel`，反过来引用会成环。所以宿主控件的**几何规则**
 * （命中区、内边距、圆角来源、语气色推导）在这一层按同一套值落一份，
 * 颜色仍然只取 MaterialTheme / [ExtraColors]，换主题自动跟随。
 *
 * 和宿主 ChromeButton 的取舍（写进 R3 报告）：
 * - 高度取 40dp（宿主 `MinHitTarget`），桌面可点区下限；M3 OutlinedButton 默认也是
 *   40dp，但边框/内边距/语气色不受主题控制，正是 A-20 要收掉的部分；
 * - 内边距 16/8，和宿主 ChromeButton 一致（原来插件卡按钮是 M3 默认 12，卡内边距 12）；
 * - 圆角跟 [LocalCardStyle]（本模块拿不到 :app:ui 的 TokenRadius），主题切 3/8dp 时
 *   按钮与卡片边缘同一档，不会出现「卡圆、按钮方」。
 */

/** 插件卡内控件的最小高度：和宿主命中区下限一致。 */
internal val SlotControlMinHeight = 40.dp

/** 插件卡内容内边距：与宿主卡片（18dp）统一，原来这里是 12dp。 */
internal val SlotCardContentPadding = 18.dp

/**
 * 语气 → 文字/描边颜色。
 *
 * A-20 的重点是 SUCCESS：原来写死 `Color(0xFF2E7D32)`，Bento 暗色下对卡片面只有
 * 3.24:1（读不出来），而且完全不跟主题。这里的规则和宿主 `tokens.colors.ok` 一样：
 * 主题的 success 能当文字用（对表面 ≥4.5:1）就用它，否则退回动作色。
 */
@Composable
internal fun slotToneColor(tone: SlotTone): Color {
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    return when (tone) {
        SlotTone.MUTED -> scheme.onSurfaceVariant
        SlotTone.ACCENT -> scheme.primary
        SlotTone.DANGER -> scheme.error
        SlotTone.SUCCESS -> slotSuccessTextColor(extra.success, scheme.surface, scheme.primary)
        SlotTone.DEFAULT -> scheme.onSurface
    }
}

/** 纯函数版（可单测）：success 当文字不达标时退回 primary，规则与宿主 token 一致。 */
internal fun slotSuccessTextColor(success: Color, surface: Color, primary: Color): Color =
    if (contrastRatio(success, surface) >= 4.5) success else primary

/**
 * 插件卡里的按钮：替代 M3 `OutlinedButton`。
 *
 * 和 M3 的差别只在「宿主说了算」的部分：命中区 40dp、内边距 16/8、圆角跟卡片样式、
 * 描边读主题的 outline（≥3:1）、语气色走 [slotToneColor]；结构仍是「描边小按钮」，
 * 不引入新视觉语言。
 */
@Composable
internal fun SlotButton(
    label: String,
    tone: SlotTone,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // ACCENT 保持原来的「强调底」读法（以前是 primaryContainer 底 + onPrimaryContainer 字），
    // 其余语气走描边 + 语气色文字；默认按钮不再带 M3 的默认填充。
    val accentFilled = tone == SlotTone.ACCENT
    val content = if (accentFilled) scheme.onPrimaryContainer else slotToneColor(tone)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(LocalCardStyle.current.radius)
    val container = when {
        !enabled -> Color.Transparent
        accentFilled -> scheme.primaryContainer
        hovered -> content.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val borderColor = when {
        !enabled -> scheme.outlineVariant
        accentFilled -> scheme.primaryContainer
        else -> scheme.outline
    }
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = SlotControlMinHeight)
            .clip(shape)
            .background(container)
            .border(1.dp, borderColor, shape)
            // 按压/涟漪反馈用默认 indication：换成宿主控件后曾把 indication 置 null，
            // 点插件卡按钮会像「没点上」（R3 审查 P2）。
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) content else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 相对亮度对比度（WCAG）。ui-kernel 不能引用 :app:ui 的 Palette，这里保留最小一份。 */
private fun contrastRatio(a: Color, b: Color): Double {
    val la = a.luminance().toDouble()
    val lb = b.luminance().toDouble()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05) / (lo + 0.05)
}
