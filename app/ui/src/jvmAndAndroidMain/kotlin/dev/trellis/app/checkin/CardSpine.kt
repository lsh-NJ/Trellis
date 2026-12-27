package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.app.desktop.AppFonts
import dev.trellis.domain.checkin.CheckInCard
import java.text.BreakIterator

/** One complete, opaque reverse. The next card covers all but the title band. */
@Composable
internal fun DecorativeBack(
    card: CheckInCard,
    vertical: Boolean,
    onOpen: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cardPalette(card.settings.color)
    val shape = RoundedCornerShape(17.dp)
    val stops = listOf(colors.end, colors.spine)
    val background = if (vertical) Brush.horizontalGradient(stops) else Brush.verticalGradient(stops)
    val surface = modifier.cardPress(card, colors.accent, onOpen, onConfirm)
        .clip(shape).background(background)
        .semantics { contentDescription = "${card.settings.name}，连续 ${card.streak} 天" }
    Box(surface) {
        val inset = if (vertical) Modifier.padding(start = spineStep) else Modifier.padding(top = spineStep)
        Box(inset.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val pitch = 11.dp.toPx()
                for (i in 0..7) for (j in 0..7) {
                    if (i+j > 7 || (i+2*j)%4 == 1) continue
                    val dot = pitch * .64f
                    val origin = Offset(size.width - (i+1)*pitch, j*pitch)
                    val tint = colors.accent.copy(alpha = .16f * (8-i-j)/8f)
                    drawRoundRect(tint, origin, Size(dot,dot), CornerRadius(dot*.2f))
                    drawRoundRect(tint, Offset(i*pitch, size.height-(j+1)*pitch), Size(dot,dot), CornerRadius(dot*.2f))
                }
                val line = colors.accent.copy(alpha = .17f)
                val margin = 14.dp.toPx()
                if (vertical) drawLine(line, Offset(0f, margin), Offset(0f, size.height-margin))
                else drawLine(line, Offset(margin, 0f), Offset(size.width-margin, 0f))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CheckInIcon(card.settings.icon, colors.accent.copy(alpha = .29f), Modifier.size(82.dp))
                Spacer(Modifier.height(9.dp))
                Text("TRELLIS", fontFamily = AppFonts.mono, fontSize = 10.sp, letterSpacing = 3.sp,
                    color = colors.accent.copy(alpha = .7f))
            }
        }
        TitleBand(card, vertical, colors)
    }
}

internal val spineStep = 58.dp

@Composable
private fun TitleBand(card: CheckInCard, vertical: Boolean, colors: CardPalette) {
    if (vertical) {
        Column(Modifier.width(spineStep).fillMaxHeight().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CheckInIcon(card.settings.icon, colors.accent, Modifier.size(26.dp))
            Spacer(Modifier.height(12.dp))
            Text(verticalLabel(card.settings.name), Modifier.weight(1f), fontSize = 16.sp,
                lineHeight = 22.sp, color = colors.ink, fontWeight = FontWeight.SemiBold,
                maxLines = 5, overflow = TextOverflow.Ellipsis)
            Text(card.streak.toString(), fontFamily = AppFonts.condensed, color = colors.accent,
                fontSize = if (card.streak >= 1000) 16.sp else 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            StatusMark(card, colors.accent, Modifier.size(17.dp))
        }
    } else {
        Row(Modifier.fillMaxWidth().height(spineStep).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CheckInIcon(card.settings.icon, colors.accent, Modifier.size(24.dp))
            Text(card.settings.name, Modifier.weight(1f), color = colors.ink, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${card.streak} 天", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            StatusMark(card, colors.accent, Modifier.size(17.dp))
        }
    }
}

internal fun verticalLabel(title: String): String {
    val chars = BreakIterator.getCharacterInstance().apply { setText(title) }
    val lines = mutableListOf<String>()
    var start = chars.first()
    while (lines.size < 6) {
        val end = chars.next()
        if (end == BreakIterator.DONE) break
        val symbol = title.substring(start, end)
        if (symbol.isNotBlank()) lines += symbol
        start = end
    }
    return (if (lines.size > 5) lines.take(4) + "…" else lines).joinToString("\n")
}
