package dev.trellis.app.checkin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.trellis.domain.checkin.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

// Both drawing and hit testing use the same workspace-local pixels, even inside a scrolled tree.
internal class CheckInPicker(val link: CheckInLink, val cards: List<CheckInCard>, origin: Offset,
    size: IntSize, density: Density) {
    val step = with(density) { 68.dp.roundToPx() }
    val gap = with(density) { 8.dp.roundToPx() }
    private val narrow = size.width < with(density) { 620.dp.roundToPx() }
    private val above = origin.y > size.height / 2
    private val space = if (!narrow) size.height - gap * 2 else
        (if (above) origin.y.roundToInt() else size.height - origin.y.roundToInt()) - gap * 4
    val rows = (space / step).coerceIn(1, cards.size)
    val width = minOf(with(density) { 272.dp.roundToPx() },
        if (narrow) size.width - gap * 2 else size.width / 2 - gap * 4).coerceAtLeast(1)
    val x = if (narrow) (size.width - width) / 2 else
        if (origin.x < size.width / 2) origin.x.roundToInt() + gap * 3 else origin.x.roundToInt() - width - gap * 3
    val y = when {
        !narrow -> origin.y.roundToInt() - rows * step / 2
        above -> origin.y.roundToInt() - gap * 3 - rows * step
        else -> origin.y.roundToInt() + gap * 3
    }.coerceIn(gap, maxOf(gap, size.height - rows * step - gap))
    var first by mutableIntStateOf(0)
    var pointer by mutableStateOf(origin)
    var result by mutableStateOf<Pair<Int, String>?>(null)
    fun hit(): Int? {
        val dy = pointer.y - y
        if (pointer.x < x || pointer.x >= x + width || dy < 0 || dy >= rows * step || dy % step >= step - gap) return null
        return first + (dy / step).toInt()
    }
    fun edge(): Int = when {
        pointer.x < x || pointer.x >= x + width -> 0
        pointer.y in y.toFloat()..(y + gap * 2f) && first > 0 -> -1
        pointer.y in (y + rows * step - gap * 3f)..(y + rows * step).toFloat() && first + rows < cards.size -> 1
        else -> 0
    }
}

private class TreeAccess(val model: CheckInRuntime, val scope: CoroutineScope, val compact: Boolean) {
    val focus = FocusRequester()
    val byNode by derivedStateOf {
        model.active.flatMap { card -> card.settings.links.map { it to card } }.groupBy({ it.first }, { it.second })
    }
    var menu by mutableStateOf<Pair<CheckInLink, String>?>(null)
    var picker by mutableStateOf<CheckInPicker?>(null)
    var position = Offset.Zero
    var size = IntSize.Zero
    var pending by mutableStateOf<CheckInLink?>(null)
    var cancelled = false

    fun confirm(pick: CheckInPicker, index: Int) {
        val card = pick.cards[index]
        picker = pick
        pick.result = index to if (card.canConfirm()) "保存中…" else card.statusLabel()
        scope.launch {
            if (card.canConfirm()) {
                val ok = model.save(card, CheckInCommand.Confirm(card.today.date, source = pick.link), card.today.date)
                pick.result = index to if (ok) "✓ 已确认" else "未保存，请重试"
            }
            delay(1200)
            if (picker === pick) picker = null
        }
    }
}

private val LocalAccess = staticCompositionLocalOf<TreeAccess?> { null }

@Composable
internal fun TreeCheckIns(model: CheckInRuntime, modifier: Modifier, compact: Boolean = false, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val host = remember(model, compact) { TreeAccess(model, scope, compact) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (!focused) { host.cancelled = true; host.picker = null }
    }
    Box(modifier.onGloballyPositioned {
        host.position = it.positionInRoot()
        if (host.size != it.size) { host.cancelled = true; host.picker = null }
        host.size = it.size
    }.focusRequester(host.focus).onPreviewKeyEvent {
        if (it.key == Key.Escape && (host.pending != null || host.picker != null)) {
            host.cancelled = true
            host.picker = null
            true
        } else false
    }.focusable()) {
        CompositionLocalProvider(LocalAccess provides host) { content() }
        host.picker?.let { pick ->
            val direction = if (pick.result == null) pick.edge() else 0
            LaunchedEffect(pick, direction) {
                while (direction != 0 && pick.edge() == direction) {
                    delay(260)
                    if (pick.edge() == direction) pick.first += direction
                }
            }
            val density = LocalDensity.current
            for (row in 0 until pick.rows) {
                val index = pick.first + row
                val result = pick.result
                if (result != null && result.first != index) continue
                val card = pick.cards[index]
                val live = model.active.firstOrNull { it.id == card.id } ?: card
                val colors = cardPalette(live.settings.color)
                val hovered = index == pick.hit() && live.canConfirm()
                val scale by animateFloatAsState(if (hovered) 1.035f else 1f)
                Surface(Modifier.offset { IntOffset(pick.x, pick.y + row * pick.step) }
                    .size(with(density) { pick.width.toDp() }, with(density) { (pick.step - pick.gap).toDp() })
                    .graphicsLayer { scaleX = scale; scaleY = scale },
                    shape = RoundedCornerShape(13.dp), color = colors.spine, shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = if (hovered) .95f else .2f))) {
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CheckInIcon(live.settings.icon, colors.accent, Modifier.size(25.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                            Text(live.settings.name, color = colors.ink, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("连续 ${live.streak} 天", color = colors.muted, fontSize = 12.sp)
                        }
                        Text(result?.second ?: when {
                            !live.canConfirm() -> live.statusLabel()
                            hovered -> "松手打卡"
                            else -> "待确认"
                        },
                            color = colors.accent, fontSize = 13.sp)
                    }
                }
            }
        }
        host.menu?.let { (target, title) ->
            NodeLinks(model, target, title) { host.menu = null; model.error = null }
        }
    }
}

@Composable
internal fun NodeCheckInMenu(link: CheckInLink, title: String, close: () -> Unit) {
    val host = LocalAccess.current ?: return
    if (!host.compact) return
    val count = host.byNode[link].orEmpty().size
    DropdownMenuItem(text = { Text(if (count == 0) "关联打卡" else "管理打卡 · $count") },
        onClick = { close(); host.menu = link to title })
}

@Composable
internal fun NodeCheckInButton(link: CheckInLink, title: String) {
    val host = LocalAccess.current ?: return
    if (host.compact) return
    val count = host.byNode[link].orEmpty().size
    val colors = MaterialTheme.colorScheme
    Text(if (count == 0) "打卡" else "打卡 · $count",
        Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(8.dp))
            .background(if (count == 0) colors.surfaceVariant.copy(alpha = .35f) else colors.primaryContainer)
            .semantics { contentDescription = "$title，管理打卡" }
            .clickable { host.menu = link to title }.padding(horizontal = 7.dp, vertical = 6.dp),
        color = if (count == 0) colors.onSurfaceVariant else colors.onPrimaryContainer, fontSize = 12.sp)
}

@Composable
internal fun Modifier.nodeCheckIn(link: CheckInLink, title: String): Modifier {
    val host = LocalAccess.current ?: return this
    val linked = host.byNode[link] ?: return this
    val latest by rememberUpdatedState(linked)
    val density = LocalDensity.current
    val shift by animateFloatAsState(if (host.pending == link) 2f else 0f)
    var location by remember(link) { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { location = it.positionInRoot() }
        .graphicsLayer { translationY = shift.dp.toPx() }
        .semantics { onLongClick("关联打卡") { host.menu = link to title; true } }
        .pointerInput(link, density) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                val cards = latest
                val origin = location - host.position
                host.picker = null
                host.cancelled = false
                host.pending = link
                var active: CheckInPicker? = null
                try {
                    val short = withTimeoutOrNull(600L) {
                        while (true) {
                            val change = awaitPointerEvent().changes.singleOrNull() ?: break
                            if (!change.pressed || change.isConsumed || change.id != down.id ||
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                        true
                    }
                    if (short != null) return@awaitEachGesture
                    if (!host.cancelled && cards == latest) {
                        host.focus.requestFocus()
                        val pick = CheckInPicker(link, cards, origin + down.position, host.size, density)
                        if (cards.size == 1) host.confirm(pick, 0)
                        else { active = pick; host.picker = pick }
                    }
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull()
                        if (change == null || change.id != down.id || change.isConsumed) break
                        val released = change.changedToUp()
                        change.consume()
                        val pick = active
                        if (pick != null && host.picker === pick && !host.cancelled) {
                            pick.pointer = location - host.position + change.position
                            if (released) pick.hit()?.let { index ->
                                if (cards == latest && cards[index].canConfirm()) host.confirm(pick, index)
                            }
                        }
                        if (!change.pressed) break
                    }
                } finally {
                    if (active?.result == null && host.picker === active) host.picker = null
                    host.pending = null
                }
            }
        }
}
