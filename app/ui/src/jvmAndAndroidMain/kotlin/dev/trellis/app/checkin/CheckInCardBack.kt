package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.domain.checkin.CheckInCard
import dev.trellis.domain.checkin.CheckInMode

/** Management face. The host supplies actions and resolves links against the current plan tree. */
@Composable
internal fun CheckInCardBack(
    card: CheckInCard,
    onReturn: () -> Unit,
    onHistory: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cardPalette(card.settings.color)
    val shape = RoundedCornerShape(18.dp)
    val cycle = when {
        card.settings.mode == CheckInMode.CONTINUOUS -> "持续坚持"
        card.settings.weekdays.size == 7 -> "每天确认"
        else -> "每周" + card.settings.weekdays.sorted().joinToString("、") { "一二三四五六日"[it - 1].toString() }
    }
    Column(modifier.shadow(6.dp, shape).background(Brush.linearGradient(listOf(colors.start, colors.end)), shape)
        .padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckInIcon(card.settings.icon, colors.accent, Modifier.size(25.dp))
            Text(card.settings.name, Modifier.weight(1f).padding(start = 8.dp), fontSize = 18.sp,
                color = colors.ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onReturn) { Text("返回正面", color = colors.accent) }
        }
        HorizontalDivider(color = colors.edge.copy(alpha = .25f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Text(cycle + "  ·  " + card.settings.start.replace('-', '.') + " 起", color = colors.muted, fontSize = 13.sp)
            if (card.settings.description.isNotBlank()) {
                Text(card.settings.description, color = colors.ink, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (card.settings.links.isNotEmpty()) Text("关联节点 ${card.settings.links.size} 个", color = colors.muted, fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceAround) {
            listOf("最长连续" to card.longest, "本月" to card.monthTotal, "累计" to card.total).forEach { (label, days) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = colors.muted, fontSize = 13.sp)
                    Text("$days 天", color = colors.accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        HorizontalDivider(color = colors.edge.copy(alpha = .25f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onHistory) { Text("历史记录", color = colors.accent) }
            TextButton(onManage) { Text("管理卡片", color = colors.accent) }
        }
    }
}
