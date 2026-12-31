package dev.trellis.app.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 手机浮层的视觉参数。宿主在安全区域内定位，遮罩与虚化各应用一次。 */
internal enum class MobileOverlayKind(
    val radius: Dp,
    val maxWidth: Dp,
    val sideMargin: Dp,
    val padding: PaddingValues,
    val scrimAlpha: Float,
    val backdropBlur: Dp,
    val enterMillis: Int,
) {
    Confirm(28.dp, 360.dp, 22.dp, PaddingValues(22.dp, 25.dp, 22.dp, 21.dp), .18f, 6.dp, 240),
    Sheet(28.dp, 560.dp, 12.dp, PaddingValues(20.dp, 10.dp, 20.dp, 20.dp), .17f, 4.dp, 320),
    Menu(21.dp, 175.dp, 12.dp, PaddingValues(horizontal = 8.dp, vertical = 6.dp), .07f, 0.dp, 180);

    fun scrim(forest: Boolean, fallback: Color): Color {
        val tint = when {
            !forest -> fallback
            this == Menu -> Color(0xFF123B30)
            else -> Color(0xFF153E34)
        }
        return tint.copy(alpha = scrimAlpha)
    }
}

/**
 * 放在 PhoneTheme 内。父布局先留出 sideMargin，再居中或对齐锚点。
 * 原生阴影近似样片的双层软影。窗口已有阴影时传 drawShadow = false。
 */
@Composable
internal fun MobileOverlaySurface(
    kind: MobileOverlayKind,
    modifier: Modifier = Modifier,
    drawShadow: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val forest = LocalForest.current
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(kind.radius)
    val fill = if (forest) Color(0xF5FBFFFD) else scheme.surface
    val edge = if (forest) Color.White.copy(alpha = .75f) else scheme.outlineVariant
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
        Column(
            modifier = Modifier.widthIn(max = kind.maxWidth)
                .then(modifier)
                .then(if (drawShadow) Modifier.shadow(12.dp, shape, clip = false) else Modifier)
                .clip(shape)
                .background(fill)
                .border(1.dp, edge, shape)
                .padding(kind.padding),
            content = content,
        )
    }
}
