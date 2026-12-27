package dev.trellis.app.checkin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.trellis.domain.checkin.CheckInCard
import kotlinx.coroutines.launch

@Composable
internal fun DesktopDetail(
    model: CheckInRuntime,
    cards: List<CheckInCard>,
    current: CheckInCard,
    shared: Modifier,
    onSelect: (String) -> Unit,
    onConfirm: (CheckInCard) -> Unit,
    onExit: () -> Unit,
    show: (Panel) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var request by remember { mutableStateOf<String?>(null) }
    var back by remember(current.id) { mutableStateOf(false) }
    val index = cards.indexOfFirst { it.id == current.id }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = cards.size > 1 && maxWidth >= 736.dp && maxHeight >= 396.dp
        val calendar = maxWidth >= (if (cards.size > 1) 1060.dp else 750.dp)
        val width = minOf(428.dp, (maxHeight - 132.dp) * (cardWidth / cardHeight),
            maxWidth - (if (rail) 400.dp else 24.dp) - (if (calendar) 324.dp else 0.dp)).coerceAtLeast(cardWidth)
        val height = cardHeight * (width / cardWidth)
        fun select(delta: Int) {
            val next = cards.getOrNull(index + delta) ?: return
            if (request != null) return
            back = false
            if (rail) request = next.id else onSelect(next.id)
        }
        LaunchedEffect(rail) {
            if (!rail) request = null
            focus.requestFocus()
        }
        @Composable fun stage(card: CheckInCard) {
            val rotation by animateFloatAsState(if (back) 180f else 0f, tween(340))
            Box(shared.size(width, height).graphicsLayer {
                cameraDistance = 18f * density
                rotationY = if (rotation > 90f) rotation - 180f else rotation
            }) {
                if (rotation > 90f) CheckInCardBack(card, { back = false },
                    { show(Panel.HISTORY) }, { show(Panel.DETAIL) }, Modifier.fillMaxSize())
                else CheckInCardFace(card, { back = true }, { onConfirm(card) }, Modifier.fillMaxSize())
            }
        }
        @Composable fun controls() {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (cards.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ select(-1) }, enabled = index > 0 && request == null) { Text("‹ 上一张") }
                    Text("${index + 1} / ${cards.size}", Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ select(1) }, enabled = index < cards.lastIndex && request == null) { Text("下一张 ›") }
                }
                if (!back) Row {
                    TextButton({ back = true }) { Text("翻面") }
                    if (!calendar) TextButton({ show(Panel.HISTORY) }) { Text("历史记录") }
                    TextButton({ show(Panel.DETAIL) }) { Text("管理") }
                } else Spacer(Modifier.height(48.dp))
            }
        }
        Row(Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                Key.DirectionLeft -> { select(-1); true }
                Key.DirectionRight -> { select(1); true }
                Key.Escape -> { if (back) back = false else onExit(); true }
                else -> false
            }
        }.focusable(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (rail) {
                Box(Modifier.width(width + 400.dp).fillMaxHeight()) {
                    CheckInPool(cards, false, onConfirm, Modifier.fillMaxSize(), current.id, request,
                        onSettled = { request = null; onSelect(it) }, stageWidth = width, stageContent = { stage(it) })
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 14.dp)
                        .offset(y = height / 2 + 4.dp).width(width), contentAlignment = Alignment.Center) {
                        controls()
                    }
                }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    stage(current)
                    Spacer(Modifier.height(12.dp))
                    controls()
                }
            }
            if (calendar) key(current.id) {
                Surface(Modifier.widthIn(max = 374.dp).weight(1f, fill = false).padding(10.dp),
                    shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("历史记录", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text("本月 ${current.monthTotal} 天    最长连续 ${current.longest} 天",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        History(model, current) { command ->
                            scope.launch { model.save(current, command, current.today.date) }
                        }
                    }
                }
            }
        }
    }
}
