package dev.trellis.app.checkin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.trellis.domain.checkin.*

private const val HOLD_MS = 600L

internal fun CheckInCard.canConfirm() = !archived && !interrupted && periodStart <= today.date &&
    (today.state == DayState.PENDING ||
        settings.mode == CheckInMode.CONTINUOUS && today.state == DayState.DONE && today.confirmationIds.isEmpty())

internal fun CheckInCard.statusLabel() = when {
    archived -> "已归档"
    interrupted -> "已中断"
    periodStart > today.date -> "尚未开始"
    today.state == DayState.REST -> "休息日"
    canConfirm() -> if (settings.mode == CheckInMode.CONTINUOUS) "长按确认" else "长按打卡"
    today.state == DayState.DONE -> if (settings.mode == CheckInMode.CONTINUOUS) "已确认" else "已打卡"
    else -> "未开始"
}

/** The owner supplies the commit and updates the snapshot only after persistence succeeds. */
@Composable
internal fun Modifier.cardPress(
    card: CheckInCard,
    tint: Color,
    onOpen: () -> Unit,
    onConfirm: () -> Unit,
): Modifier {
    val open by rememberUpdatedState(onOpen)
    val confirm by rememberUpdatedState(onConfirm)
    val latest by rememberUpdatedState(card)
    val enabled = card.canConfirm()
    val window = LocalWindowInfo.current
    var contact by remember(card.id) { mutableStateOf<Offset?>(null) }
    var tilt by remember(card.id) { mutableStateOf(Offset.Zero) }
    val pressure by animateFloatAsState(if (contact != null) 1f else 0f, tween(if (contact != null) 90 else 180))
    val progress by animateFloatAsState(
        if (contact != null && enabled) 1f else 0f,
        tween(if (contact != null) HOLD_MS.toInt() else 90, easing = LinearEasing),
    )
    val shape = RoundedCornerShape(17.dp)
    return graphicsLayer {
        this.shape = shape
        shadowElevation = (8f - pressure * 6f).dp.toPx()
        ambientShadowColor = Color.Black.copy(alpha = .45f)
        spotShadowColor = Color.Black.copy(alpha = .48f)
        translationY = 2.5.dp.toPx() * pressure
        rotationX = tilt.y * -2.5f * pressure
        rotationY = tilt.x * 2.5f * pressure
        cameraDistance = 16f * density
    }.graphicsLayer {
        this.shape = shape
        shadowElevation = (2f - pressure * 1.6f).dp.toPx()
        spotShadowColor = Color.Black.copy(alpha = .4f)
    }.drawWithContent {
        // The underlay is visible only past the curved lower edge, never a solid stripe.
        val radius = CornerRadius(17.dp.toPx())
        val depth = 1.25.dp.toPx() * (1f - pressure * .83f)
        drawRoundRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .13f),
            tint.copy(alpha = .33f), Color.Black.copy(alpha = .18f))),
            topLeft = Offset(-tilt.x * pressure * depth, depth), size = size, cornerRadius = radius)
        drawContent()
        drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = .7f),
            Color.White.copy(alpha = .16f), tint.copy(alpha = .10f))),
            cornerRadius = radius, style = Stroke(.9.dp.toPx()))
        if (progress > 0f) {
            val x = 18.dp.toPx()
            val y = size.height - 6.dp.toPx()
            drawLine(tint, Offset(x, y), Offset(x + (size.width - x * 2) * progress, y),
                3.dp.toPx(), StrokeCap.Round)
        }
    }.semantics(mergeDescendants = true) {
        role = Role.Button
        stateDescription = card.statusLabel()
        onClick("打开卡片") { open(); true }
        if (enabled) onLongClick("确认今天") { confirm(); true }
    }.onKeyEvent {
        if (it.type != KeyEventType.KeyUp) false else when (it.key) {
            Key.Enter -> { open(); true }
            Key.Spacebar -> { if (enabled) confirm(); true }
            else -> false
        }
    }.focusable().pointerInput(card.id, card.today.date, window.isWindowFocused) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val pressed = latest
            val origin = down.position
            tilt = Offset(origin.x * 2 / size.width - 1, origin.y * 2 / size.height - 1)
            contact = origin
            try {
                val finished = withTimeoutOrNull(HOLD_MS) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.singleOrNull() ?: break
                        if (change.isConsumed || change.id != down.id ||
                            (change.position - origin).getDistance() > viewConfiguration.touchSlop ||
                            change.position.x !in 0f..size.width.toFloat() ||
                            change.position.y !in 0f..size.height.toFloat()) break
                        if (change.changedToUp()) {
                            change.consume()
                            if (change.uptimeMillis - down.uptimeMillis < 180L) open()
                            break
                        }
                        if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                    }
                    true
                }
                if (finished == null) {
                    if (pressed == latest && pressed.canConfirm()) confirm()
                    // A committed hold owns this pointer until release, even after the version changes.
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            } finally {
                contact = null
            }
        }
    }
}
