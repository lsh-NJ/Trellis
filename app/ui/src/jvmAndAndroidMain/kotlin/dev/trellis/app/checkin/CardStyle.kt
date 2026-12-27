package dev.trellis.app.checkin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser

internal val checkInColors = mapOf(
    "mint" to Color(0xff00885c), "blue" to Color(0xff1675bd),
    "orange" to Color(0xffc75913), "purple" to Color(0xff8148c6),
    "green" to Color(0xff298345), "gold" to Color(0xffac7200),
    "pink" to Color(0xffce4068), "teal" to Color(0xff00808d),
)

internal class CardPalette(key: String, dark: Boolean) {
    private val base = checkInColors[key] ?: checkInColors.getValue("mint")
    private val paper = if (dark) Color(0xff151a20) else Color.White
    val ink = if (dark) Color(0xfff3f7fa) else Color(0xff172724)
    val muted = lerp(ink, paper, .30f)
    val accent = if (dark) lerp(base, Color.White, .57f) else lerp(base, Color.Black, .24f)
    val edge = if (dark) base else lerp(base, Color.Black, .10f)
    val start = lerp(paper, base, if (dark) .09f else .025f)
    val end = lerp(paper, base, if (dark) .26f else .115f)
    val spine = lerp(paper, base, if (dark) .32f else .18f)
    val empty = lerp(end, ink, .055f)
    val levels = listOf(.21f, .39f, .63f, .91f).map { lerp(end, if (dark) accent else base, it) } + accent
}

@Composable
internal fun cardPalette(key: String): CardPalette {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .4f
    return remember(key, dark) { CardPalette(key, dark) }
}

@Composable
internal fun CheckInIcon(key: String, tint: Color, modifier: Modifier) {
    val (fill, outline) = remember(key) {
        val paths = duotonePaths[key] ?: duotonePaths.getValue("book")
        PathParser().parsePathString(paths.first).toPath() to PathParser().parsePathString(paths.second).toPath()
    }
    Canvas(modifier) {
        scale(size.minDimension / 256f, pivot = Offset.Zero) {
            drawPath(fill, tint, alpha = .24f)
            drawPath(outline, tint)
        }
    }
}
