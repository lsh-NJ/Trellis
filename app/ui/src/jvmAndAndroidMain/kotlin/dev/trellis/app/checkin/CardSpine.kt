package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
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

/** Only the exposed strip participates in hit testing. The pool owns scrolling and extraction. */
@Composable
internal fun CardSpine(
    card: CheckInCard,
    vertical: Boolean,
    onOpen: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cardPalette(card.settings.color)
    val shape = RoundedCornerShape(13.dp)
    val stops = listOf(colors.end, colors.spine)
    val background = if (vertical) Brush.horizontalGradient(stops) else Brush.verticalGradient(stops)
    val strip = modifier.cardPress(card, colors.accent, onOpen, onConfirm)
        .shadow(4.dp, shape).background(background, shape)
        .semantics { contentDescription = "${card.settings.name}，连续 ${card.streak} 天" }
    if (vertical) {
        Column(strip.width(58.dp).height(252.dp).padding(vertical = 14.dp),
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
        Row(strip.height(62.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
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
