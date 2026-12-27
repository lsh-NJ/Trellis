package dev.trellis.app.checkin

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import dev.trellis.domain.checkin.CheckInCard
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal val cardWidth = 336.dp
internal val cardHeight = 256.dp

internal fun poolLength(count: Int) =
    if (count == 0) 0.dp else cardHeight + spineStep * (count - 1)

/** The exposed title is part of a full reverse. Only the stack axis scrolls. */
@Composable
internal fun CheckInPool(
    cards: List<CheckInCard>,
    vertical: Boolean,
    onConfirm: (CheckInCard) -> Unit,
    modifier: Modifier = Modifier,
    initialId: String? = null,
    request: String? = null,
    onSettled: (String) -> Unit = {},
    stageWidth: Dp = cardWidth,
    stageContent: (@Composable (CheckInCard) -> Unit)? = null,
) {
    if (cards.isEmpty()) return
    key(vertical, cards.map { it.id }) {
        var selected by remember { mutableStateOf(initialId ?: cards.first().id) }
        val settled by rememberUpdatedState(onSettled)
        var moving by remember { mutableStateOf<String?>(null) }
        var drag by remember { mutableFloatStateOf(0f) }
        var scroll by remember { mutableFloatStateOf(0f) }
        var busy by remember { mutableStateOf(false) }
        var glide by remember { mutableStateOf<Job?>(null) }
        val animation = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val gap = 36.dp
        val inset = 14.dp
        val count = cards.size - 1
        val step = with(density) { spineStep.toPx() }
        val travel = with(density) { ((if (vertical) (cardWidth + cardHeight) / 2 else cardWidth) + gap).toPx() }
        fun finish(id: String, commit: Boolean) {
            if (busy) return
            glide?.cancel()
            moving = id
            busy = true
            scope.launch {
                try {
                    animation.snapTo(drag)
                    animation.animateTo(if (commit) 1f else 0f, tween(if (commit) 490 else 200)) {
                        drag = value
                    }
                    if (commit) selected = id
                } finally {
                    moving = null
                    drag = 0f
                    busy = false
                    settled(selected)
                }
            }
        }
        BoxWithConstraints(modifier.clipToBounds()) {
            val window = if (vertical) maxWidth else maxHeight
            val length = poolLength(count)
            val limit = with(density) { (length + inset * 2 - window).toPx().coerceAtLeast(0f) }
            val leading = with(density) { maxOf(inset, (window - length) / 2).toPx() }
            val poolStart = with(density) {
                if (vertical) Offset(leading, (inset + cardHeight + gap).toPx())
                else Offset(inset.toPx(), leading)
            }
            val stageScale = stageWidth / cardWidth
            val stage = with(density) {
                if (vertical) Offset((maxWidth - cardWidth).toPx()/2, inset.toPx())
                else Offset((inset + cardWidth + gap + (stageWidth - cardWidth) / 2).toPx(),
                    (maxHeight - cardHeight).toPx()/2 - if (stageContent != null) 48.dp.toPx() else 0f)
            }
            fun slot(index: Int): Offset {
                val axis = index * step - scroll.coerceIn(0f, limit)
                return poolStart + if (vertical) Offset(axis, 0f) else Offset(0f, axis)
            }
            fun browse(delta: Float) {
                if (!busy && moving == null) scroll = (scroll.coerceIn(0f, limit) + delta).coerceIn(0f, limit)
            }
            fun settleScroll(speed: Float) {
                if (!vertical || limit <= 0f) return
                val from = scroll.coerceIn(0f, limit)
                val projected = (from + (speed * .12f).coerceIn(-step * 5, step * 5)).coerceIn(0f, limit)
                val target = if (limit - projected < step / 2) limit else (projected / step).roundToInt() * step
                glide?.cancel()
                glide = scope.launch {
                    Animatable(from).animateTo(target.coerceIn(0f, limit), tween(230)) { scroll = value }
                }
            }
            fun reveal(index: Int) {
                val y = index * step
                val extent = with(density) { (window - inset * 2).toPx() }
                scroll = scroll.coerceIn(0f, limit).coerceIn(y + step - extent.coerceAtLeast(step), y).coerceIn(0f, limit)
            }
            LaunchedEffect(Unit) {
                if (initialId != null) {
                    val index = cards.indexOfFirst { it.id == initialId }
                    scroll = (index * step - with(density) { window.toPx() } / 2).coerceIn(0f, limit)
                }
            }
            val pool = cards.filterNot { it.id == selected }
            LaunchedEffect(request) {
                if (request != null && !busy && moving == null) {
                    val target = pool.indexOfFirst { it.id == request }
                    if (target >= 0) {
                        reveal(target)
                        finish(request, true)
                    } else settled(selected)
                }
            }
            val incoming = pool.firstOrNull { it.id == moving }
            val returning = if (incoming == null) pool else cards.filterNot { it.id == incoming.id }
            val oldSlots = pool.mapIndexed { i, card -> card.id to i }.toMap()
            val newSlots = returning.mapIndexed { i, card -> card.id to i }.toMap()
            // Open the previous card's slot only after the selected reverse has lifted.
            val swap = ((drag - .46f) / .54f).coerceIn(0f, 1f)
            fun position(card: CheckInCard, index: Int): Offset {
                val start = slot(index)
                if (swap == 0f || card.id == moving) return start
                return start + (slot(newSlots.getValue(card.id)) - start) * swap
            }

            for (card in cards) {
                val current = card.id == selected
                val picked = card.id == moving
                val index = if (current) newSlots[card.id] ?: 0 else oldSlots.getValue(card.id)
                val start = if (current && incoming == null) stage else position(card, index)
                val axisPos = if (vertical) start.x else start.y
                if (!current && !picked && (axisPos + with(density) { cardHeight.toPx() } < -step ||
                        axisPos > with(density) { window.toPx() } + step)) continue
                key(card.id) {
                    val flight = when {
                        current -> 1f - swap
                        picked -> drag
                        else -> 0f
                    }
                    val turn = ((flight - .30f) / .65f).coerceIn(0f, 1f)
                    val face = turn >= .5f
                    val shift = if (vertical) with(density) { (cardWidth - cardHeight).toPx()/2 } else 0f
                    val centered = start + Offset(-shift, shift)
                    val along = if (vertical) Offset(0f, -travel) else Offset(travel, 0f)
                    val center = centered + along * flight + (stage - centered - along) * turn
                    val pos = if (face) center else center + Offset(shift, -shift)
                    val level = when {
                        picked && face -> cards.size + 2f
                        current && flight > .35f -> -1f // Leave the emerging title in front of the old face.
                        current -> index + .5f
                        else -> index.toFloat()
                    }
                    val hover = remember { MutableInteractionSource() }
                    val hovered by hover.collectIsHoveredAsState()
                    val peek by animateFloatAsState(if (hovered && !vertical && moving == null && !current) 8f else 0f, tween(130))
                    val gestures = if (current) Modifier else Modifier.hoverable(hover)
                        .pointerInput(vertical, limit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    if (e.type == PointerEventType.Press || e.type == PointerEventType.Scroll) glide?.cancel()
                                    if (e.type == PointerEventType.Scroll) {
                                        val wheel = e.changes.first().scrollDelta
                                        browse((if (vertical && wheel.x != 0f) wheel.x else wheel.y) * step)
                                        e.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }.pointerInput(card.id, vertical, limit) {
                            val tracker = VelocityTracker()
                            var distance = 0f
                            var browsing = false
                            var locked = false
                            detectDragGestures(
                                onDragStart = { locked = false; browsing = false; distance = 0f; tracker.resetTracking() },
                                onDragCancel = { if (moving == card.id) finish(card.id, false) },
                                onDragEnd = {
                                    if (moving == card.id) finish(card.id, drag >= .22f)
                                    else if (vertical && browsing) settleScroll(tracker.calculateVelocity().x)
                                },
                            ) { change, delta ->
                                if (!busy) {
                                    val axis = if (vertical) delta.x else delta.y
                                    val lift = if (vertical) -delta.y else delta.x
                                    if (!locked) {
                                        browsing = abs(axis) > abs(lift)
                                        if (!browsing) moving = card.id
                                        locked = true
                                    }
                                    if (browsing) {
                                        distance -= axis
                                        if (vertical) tracker.addPosition(change.uptimeMillis, Offset(distance, 0f))
                                        browse(-axis)
                                    } else drag = (drag + lift / travel).coerceIn(0f, .92f)
                                    change.consume()
                                }
                            }
                        }
                    val layer = Modifier.zIndex(level).offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                        .then(gestures).graphicsLayer {
                            if (face && moving != null) {
                                scaleX = 1f + (stageScale - 1f) * turn
                                scaleY = scaleX
                            }
                            translationX = peek.dp.toPx()
                            cameraDistance = 18f * this.density
                            rotationY = if (face) (turn - 1f) * 180f else turn * 180f
                            rotationZ = if (!vertical) 0f else if (face) (1f - turn) * 90f else -90f * turn
                        }
                    val confirm = { if (!busy && moving == null) onConfirm(card) }
                    Box(layer) {
                        if (current && moving == null && stageContent != null) {
                            Box(Modifier.size(cardWidth, cardHeight), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                Box(Modifier.requiredSize(stageWidth, cardHeight * stageScale)) { stageContent(card) }
                            }
                        } else if (face) {
                            CheckInCardFace(card, {}, confirm, Modifier.size(cardWidth, cardHeight))
                        } else {
                            val size = if (vertical) Modifier.size(cardHeight, cardWidth) else Modifier.size(cardWidth, cardHeight)
                            DecorativeBack(card, vertical, { if (moving == null) finish(card.id, true) }, confirm, size)
                        }
                    }
                }
            }
        }
    }
}
