package dev.trellis.app.checkin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.trellis.app.desktop.AppFonts
import dev.trellis.domain.checkin.CheckInCard
import dev.trellis.domain.checkin.CheckInDay
import dev.trellis.domain.checkin.DayState

@Composable
internal fun CheckInCardFace(
    card: CheckInCard,
    onOpen: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cardPalette(card.settings.color)
    val shape = RoundedCornerShape(18.dp)
    BoxWithConstraints(
        modifier.cardPress(card, colors.accent, onOpen, onConfirm)
            .shadow(7.dp, shape).background(colors.edge, shape).padding(bottom = 3.dp)
            .clip(shape).background(Brush.linearGradient(listOf(colors.start, colors.end))),
    ) {
        val s = (maxWidth / 380.dp).coerceIn(.82f, 1.38f)
        val small = maxWidth < 330.dp
        val pad = 18.dp * s
        Canvas(Modifier.align(Alignment.TopEnd).size(90.dp * s, 44.dp * s)) {
            val step = size.width / 9
            for (x in 0..8) for (y in 0..3) {
                if (x - y * 2 > 2 && (x + y) % 3 != 0) {
                    drawRoundRect(colors.edge.copy(alpha = .06f + x * .012f),
                        Offset(step * x, step * y), Size(step * .76f, step * .76f), CornerRadius(step * .16f))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 15.dp * s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CheckInIcon(card.settings.icon, colors.accent, Modifier.size(32.dp * s))
                Spacer(Modifier.width(9.dp * s))
                Text(card.settings.name, Modifier.weight(1f), color = colors.ink, fontSize = 20.sp * s,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                Text((if (small) "" else "SINCE ") + card.settings.start.replace('-', '.'),
                    color = colors.muted, fontSize = 11.sp * s, fontFamily = AppFonts.mono, maxLines = 1)
            }
            Spacer(Modifier.height(18.dp * s))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("连续坚持", color = colors.muted, fontSize = 13.sp * s, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.Bottom) {
                        val digits = card.streak.toString()
                        Text(digits, fontFamily = AppFonts.condensed, fontWeight = FontWeight.Bold,
                            color = colors.accent, fontSize = (if (digits.length <= 2) 61 else 120 / digits.length).sp * s,
                            maxLines = 1, softWrap = false)
                        Text("天", Modifier.padding(start = 4.dp, bottom = 7.dp * s), color = colors.ink,
                            fontSize = 15.sp * s, fontWeight = FontWeight.Bold)
                    }
                    Text("累计 ${card.total} 天", color = colors.ink, fontSize = 13.sp * s, maxLines = 1)
                }
                Column(Modifier.fillMaxWidth(.63f)) {
                    CheckInHeatmap(card.heatmap, card.today.date, colors, s, card.settings.mode == dev.trellis.domain.checkin.CheckInMode.CONTINUOUS)
                }
            }
            Spacer(Modifier.height(16.dp * s))
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.edge.copy(alpha = .25f)))
            Spacer(Modifier.height(10.dp * s))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(colors.accent, Modifier.size(16.dp * s))
                Text("TRELLIS", Modifier.weight(1f).padding(start = 7.dp), color = colors.accent,
                    fontSize = 11.sp * s, fontFamily = AppFonts.mono, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                StatusMark(card, colors.accent, Modifier.size(17.dp * s))
                Text(card.statusLabel(), Modifier.padding(start = 6.dp), color = colors.accent,
                    fontSize = 13.sp * s, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BrandMark(color: Color, modifier: Modifier) = Canvas(modifier) {
    val step = size.width / 3
    for (i in 0..8) if (i != 2 && i != 4) {
        drawRoundRect(color, Offset(i % 3 * step, i / 3 * step), Size(step * .78f, step * .78f), CornerRadius(1.dp.toPx()))
    }
}

@Composable
internal fun StatusMark(card: CheckInCard, tint: Color, modifier: Modifier) = Canvas(modifier) {
    val w = size.width
    val checked = card.today.confirmationIds.isNotEmpty() && card.today.state == DayState.DONE
    drawCircle(tint, w * .44f, style = androidx.compose.ui.graphics.drawscope.Stroke(w * .095f))
    if (checked) {
        drawLine(tint, Offset(w * .27f, w * .49f), Offset(w * .44f, w * .66f), w * .1f, StrokeCap.Round)
        drawLine(tint, Offset(w * .44f, w * .66f), Offset(w * .74f, w * .34f), w * .1f, StrokeCap.Round)
    } else if (!card.canConfirm()) {
        drawLine(tint, Offset(w * .3f, w * .5f), Offset(w * .7f, w * .5f), w * .1f, StrokeCap.Round)
    }
}

@Composable
private fun CheckInHeatmap(days: List<CheckInDay>, today: String, palette: CardPalette, s: Float, continuous: Boolean) {
    val columns = days.chunked(7)
    Row(Modifier.fillMaxWidth()) {
        var lastLabel = -4
        columns.forEachIndexed { index, week ->
            val month = week.last().date.substring(5, 7)
            if (index == 0 || (week.any { it.date.endsWith("-01") } && index - lastLabel >= 3 && index <= columns.size - 3)) {
                lastLabel = index
            }
            Box(Modifier.weight(1f)) {
                if (lastLabel == index) Text(month.toInt().toString() + "月",
                    Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                    fontSize = 10.sp * s, color = palette.muted, maxLines = 1)
            }
        }
    }
    Spacer(Modifier.height(5.dp * s))
    Canvas(Modifier.fillMaxWidth().aspectRatio(13f / 7)) {
        val step = size.width / 13
        val side = step * .80f
        val radius = CornerRadius(side * .22f)
        days.forEachIndexed { i, d ->
            val origin = Offset(i / 7 * step, i % 7 * step)
            val box = Size(side, side)
            when (d.state) {
                DayState.FUTURE, DayState.OUTSIDE -> Unit
                DayState.REST -> drawCircle(palette.muted.copy(alpha = .45f), step * .09f, origin + box.center)
                DayState.DONE -> drawRoundRect(palette.levels[d.level - 1], origin, box, radius)
                DayState.INTERRUPTED, DayState.MISSED, DayState.PENDING -> drawRoundRect(palette.empty, origin, box, radius)
            }
            if (continuous && d.confirmationIds.isNotEmpty()) {
                val tick = if (d.level >= 4) palette.start else palette.ink
                val middle = origin + Offset(side * .43f, side * .67f)
                drawLine(tick, origin + Offset(side * .2f, side * .47f), middle, side * .13f, StrokeCap.Round)
                drawLine(tick, middle, origin + Offset(side * .8f, side * .3f), side * .13f, StrokeCap.Round)
            } else if (d.backfilled) {
                drawCircle(if (d.level >= 4) palette.start else palette.ink, side * .13f,
                    origin + Offset(side * .72f, side * .28f))
            }
            if (d.date == today) {
                val inset = side * .11f
                drawRoundRect(palette.ink, origin - Offset(inset, inset), Size(step * .98f, step * .98f),
                    radius, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }
    }
}
