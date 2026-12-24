package dev.trellis.app.mobile

import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.app.desktop.TrellisTokens

internal val LocalForest = staticCompositionLocalOf { false }
internal val LocalOverviewSurface = staticCompositionLocalOf { false }

internal object Forest {
    val primary = Color(0xFF216F54)
    val secondary = Color(0xFFDDF1E8)
    val onSecondary = Color(0xFF175941)
    val selected = Color(0xFFCEF0D9)
    val link = Color(0xFF176448)
    val ink = Color(0xFF222B2A)
    val muted = Color(0xFF53615F)
    val card = Color.White.copy(alpha = .88f)
    val overview = Color.White.copy(alpha = .48f)
    val navigation = Color.White.copy(alpha = .94f)
    val paused = Color(0xFFFFEBD5)
    val heat = listOf(Color(0xFFEDF2EE), Color(0xFFD1ECDC), Color(0xFF98D5B8), Color(0xFF53B18A), Color(0xFF24795B))
    fun heatLevel(ms: Long) = when {
        ms <= 0 -> 0
        ms < 30 * 60_000L -> 1
        ms < 90 * 60_000L -> 2
        ms < 180 * 60_000L -> 3
        else -> 4
    }
    val historical = Color(0xFF92D5AB)
    private val plans = listOf(Color(0xFF20856E), Color(0xFF467AC0), Color(0xFF8969BC), Color(0xFFB96129))
    fun plan(id: String) = plans[id.hashCode().mod(plans.size)]
    val scheme = lightColorScheme(
        primary = primary, onPrimary = Color.White, primaryContainer = selected, onPrimaryContainer = Color(0xFF154B36),
        secondary = onSecondary, onSecondary = Color.White, secondaryContainer = secondary, onSecondaryContainer = onSecondary,
        background = Color(0xFFF6F8F5), onBackground = ink, surface = Color.White, onSurface = ink,
        surfaceVariant = Color(0xFFE9F1ED), onSurfaceVariant = muted, outline = muted,
        outlineVariant = Color(0xFFDDE9E3), error = Color(0xFF9B302C), errorContainer = Color(0xFFFCE7E5),
    )

    fun tokens(base: TrellisTokens) = base.copy(
        colors = base.colors.copy(
            ink = ink, ink2 = muted, ink3 = muted, accent = primary, accentSoft = selected,
            surface = Color.White, surfaceRaised = Color.White, sunken = scheme.surfaceVariant,
            rule = scheme.outlineVariant, edge = Color.White.copy(alpha = .64f), danger = scheme.error,
        ),
        type = base.type.copy(
            meta = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
            body = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
            stat = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        ),
        radius = base.radius.copy(card = 14.dp),
    )
}

// Window-relative, independent of list scroll and timer ticks.
internal fun Modifier.forestBackdrop() = drawWithCache {
    val top = Brush.horizontalGradient(listOf(Color(0xFFD2EFE6), Color(0xFFF1F6D7)))
    val bottomLeft = Color(0xFFDCF2F0)
    val bottomRight = Color(0xFFE6F4DE)
    val left = Brush.verticalGradient(listOf(bottomLeft.copy(alpha = 0f), bottomLeft))
    val right = Brush.radialGradient(listOf(bottomRight, bottomRight.copy(alpha = 0f)),
        center = Offset(size.width, size.height), radius = size.minDimension.coerceAtLeast(1f))
    val fog = Brush.radialGradient(listOf(Forest.scheme.background, Forest.scheme.background.copy(alpha = 0f)),
        radius = (size.maxDimension * .56f).coerceAtLeast(1f))
    onDrawBehind {
        drawRect(top)
        drawRect(left)
        drawRect(right)
        drawRect(fog)
    }
}
