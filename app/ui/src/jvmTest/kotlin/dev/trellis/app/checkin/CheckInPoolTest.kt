package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalComposeUiApi::class)
class CheckInPoolTest {
    companion object { private val cards by lazy { sampleCards() } }

    private fun ImageComposeScene.shot(name: String) {
        render(System.nanoTime()).use { image ->
            image.encodeToData()!!.use { File("build/check-in-$name.png").writeBytes(it.bytes) }
        }
    }

    @Test fun lastCardFullyVisibleAndScrollable() {
        assertEquals(256.dp, poolLength(1))
        assertEquals(372.dp, poolLength(3))
        assertEquals(662.dp, poolLength(8))
        for (vertical in listOf(true, false)) for (n in listOf(1,3,8)) {
            val scene = ImageComposeScene(if (vertical) 410 else 736, if (vertical) 654 else 490) {
                MaterialTheme {
                    CheckInPool(cards.take(n+1), vertical, {}, Modifier.fillMaxSize().background(Color(0xffedf4f1)))
                }
            }
            try {
                val name = if (vertical) "phone" else "desktop"
                scene.shot("$name-$n")
                if (n == 8) {
                    val at = if (vertical) Offset(240f,420f) else Offset(130f,320f)
                    scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, 20f))
                    scene.shot("$name-end")
                }
            } finally { scene.close() }
        }
    }

    @Test fun pullSecondCardThenConfirmOnStage() = runBlocking {
        val confirmed = mutableListOf<String>()
        val scene = ImageComposeScene(410,654) {
            MaterialTheme {
                CheckInPool(cards.take(4), true, { confirmed += it.id }, Modifier.fillMaxSize().background(Color(0xffedf4f1)))
            }
        }
        try {
            fun send(type: PointerEventType, y: Float) {
                scene.sendPointerEvent(type, Offset(102f, y), type = PointerType.Touch)
                scene.render(System.nanoTime()).close()
            }
            scene.render(System.nanoTime()).close()
            send(PointerEventType.Press, 410f)
            send(PointerEventType.Move, 382f)
            send(PointerEventType.Move, 280f)
            scene.shot("extract")
            send(PointerEventType.Release, 280f)
            repeat(16) { delay(40); scene.render(System.nanoTime()).close() }
            scene.shot("extracted")
            send(PointerEventType.Press, 140f)
            repeat(8) { delay(100); scene.render(System.nanoTime()).close() }
            send(PointerEventType.Release, 140f)
            assertEquals(listOf(cards[2].id), confirmed)
        } finally { scene.close() }
    }

    @Test fun desktopCancelThenClickLastBack() = runBlocking {
        val confirmed = mutableListOf<String>()
        val scene = ImageComposeScene(736,490) {
            MaterialTheme {
                CheckInPool(cards.take(4), false, { confirmed += it.id }, Modifier.fillMaxSize())
            }
        }
        try {
            fun send(type: PointerEventType, x: Float, y: Float) {
                scene.sendPointerEvent(type, Offset(x,y), type = PointerType.Touch)
                scene.render(System.nanoTime()).close()
            }
            suspend fun confirmStage() {
                send(PointerEventType.Press, 510f, 200f)
                repeat(8) { delay(95); scene.render(System.nanoTime()).close() }
                send(PointerEventType.Release, 510f, 200f)
            }
            scene.render(System.nanoTime()).close()
            send(PointerEventType.Press, 90f, 86f)
            send(PointerEventType.Move, 125f, 86f)
            send(PointerEventType.Release, 125f, 86f)
            repeat(8) { delay(40); scene.render(System.nanoTime()).close() }
            confirmStage()
            send(PointerEventType.Press, 180f, 325f)
            send(PointerEventType.Release, 180f, 325f)
            repeat(16) { delay(40); scene.render(System.nanoTime()).close() }
            confirmStage()
            assertEquals(listOf(cards[0].id, cards[3].id), confirmed)
        } finally { scene.close() }
    }
}
