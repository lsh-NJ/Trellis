package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.*
import dev.trellis.domain.checkin.*
import dev.trellis.feature.checkin.openSqliteCheckInService
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalComposeUiApi::class)
class CheckInCardTest {
    private fun fixture(path: java.nio.file.Path? = null): CheckInCard = runBlocking {
        val temp = Files.createTempDirectory("trellis-checkin-render")
        val end = LocalDate.parse("2026-12-27")
        var now = end.minusDays(90)
        try {
            openSqliteCheckInService(path ?: temp.resolve("test.db"), { now }, { now.toEpochDay() * 86400000 }).use { db ->
                suspend fun save(cmd: CheckInCommand) {
                    val req = CheckInRequest(UUID.randomUUID().toString(), "book", cmd, now.toString())
                    assertEquals(CheckInResult.SAVED, db.submit(req))
                }
                save(CheckInCommand.Create("每日阅读", now.toString()))
                repeat(90) { i ->
                    if (i !in listOf(2, 9, 10, 15, 24, 26, 27, 31, 47, 55)) {
                        save(CheckInCommand.Confirm(now.toString()))
                    }
                    now = now.plusDays(1)
                }
                db.cards().single()
            }
        } finally {
            temp.toFile().deleteRecursively()
        }
    }

    private fun ImageComposeScene.shot(name: String, frame: Long = System.nanoTime()) {
        val data = render(frame).use { image -> image.encodeToData()!!.use { it.bytes } }
        assertTrue(data.size > 5000)
        File("build/check-in-$name.png").writeBytes(data)
    }

    @Test fun renderThemesAndIcons() {
        val card = fixture()
        assertEquals(34, card.streak)
        assertEquals(91, card.heatmap.size)
        val scene = ImageComposeScene(width = 1680, height = 880, density = Density(2f)) {
            Column(Modifier.fillMaxSize().background(Color(0xffedf2f0)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    for (dark in listOf(false, true)) MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
                        val shown = if (!dark) card else card.copy(settings = card.settings.copy(
                            name = "英语听力", icon = "headphones", color = "blue"))
                        CheckInCardFace(shown, {}, {}, Modifier.width(386.dp))
                    }
                }
                duotonePaths.keys.chunked(16).forEach { keys ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        keys.forEachIndexed { i, key ->
                            CheckInIcon(key, CardPalette(checkInColors.keys.elementAt(i % 8), false).accent, Modifier.size(32.dp))
                        }
                    }
                }
            }
        }
        try { scene.shot("themes") } finally { scene.close() }
        val narrow = ImageComposeScene(width = 640, height = 530, density = Density(2f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color(0xfff6f7fa)).padding(16.dp)) {
                    CheckInCardFace(card.copy(streak = 1234, total = 4321, settings = card.settings.copy(
                        name = "操作系统与计算机网络每日复习", icon = "laptop", color = "purple")), {}, {}, Modifier.fillMaxWidth())
                }
            }
        }
        try { narrow.shot("narrow") } finally { narrow.close() }
    }

    @Test fun spinesAndModes() {
        val card = fixture()
        val cards = listOf(
            Triple("英语听力", "headphones", "blue"), Triple("晨跑", "sneaker", "orange"),
            Triple("早睡", "moon", "purple"), Triple("戒糖", "leaf", "green"),
            Triple("算法练习", "laptop", "gold"), Triple("写日记", "pencil", "pink"),
        ).mapIndexed { i, (name, icon, color) ->
            val today = if (i < 4) card.today.copy(state = DayState.DONE, level = 3, confirmationIds = setOf("x")) else card.today
            card.copy(id = name, settings = card.settings.copy(name = name, icon = icon, color = color),
                today = today, streak = listOf(12, 6, 28, 9, 16, 21)[i])
        }
        assertEquals("阅\n读\n📚", verticalLabel("阅读 📚"))
        assertFalse(cards.first().canConfirm())
        assertTrue(cards.last().canConfirm())
        val scene = ImageComposeScene(width = 1620, height = 864, density = Density(2f)) {
            MaterialTheme {
                Row(Modifier.fillMaxSize().background(Color(0xffeff6f3)).padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    for (vertical in listOf(true, false)) {
                        Box {
                            cards.take(3).forEachIndexed { i, item ->
                                val position = if (vertical) Modifier.offset(x = spineStep*i).size(cardHeight, cardWidth)
                                    else Modifier.offset(y = spineStep*i).size(cardWidth, cardHeight)
                                DecorativeBack(item, vertical, {}, {}, position)
                            }
                        }
                        if (vertical) Spacer(Modifier.width(spineStep * 2 - 36.dp))
                    }
                }
            }
        }
        try { scene.shot("spines") } finally { scene.close() }
    }

    @Test fun tapDragHoldAndRelease() = runBlocking {
        val card = fixture()
        var clicks = 0
        var holds = 0
        var confirmedAt = 0L
        val scene = ImageComposeScene(width = 420, height = 320, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.White).padding(20.dp)) {
                    CheckInCardFace(card, { clicks++ }, { holds++; confirmedAt = System.nanoTime() }, Modifier.fillMaxWidth())
                }
            }
        }
        try {
            scene.render(System.nanoTime()).close()
            val at = Offset(95f, 90f)
            fun send(type: PointerEventType, where: Offset = at) {
                scene.sendPointerEvent(type, where, type = PointerType.Touch)
                scene.render(System.nanoTime()).close()
            }
            send(PointerEventType.Press)
            send(PointerEventType.Release)
            assertEquals(1, clicks)
            send(PointerEventType.Press)
            send(PointerEventType.Move, Offset(155f, 90f))
            send(PointerEventType.Release)
            assertEquals(0, holds)
            val started = System.nanoTime()
            send(PointerEventType.Press)
            // Frame time is independent of gesture timeout. Capture the half-press without sleeping.
            scene.render(started + 100_000_000L).close()
            scene.render(started + 360_000_000L).close()
            scene.shot("press", started + 370_000_000L)
            delay(720)
            scene.render(System.nanoTime()).close()
            send(PointerEventType.Release)
            assertEquals(1, holds)
            assertTrue(confirmedAt - started >= 590_000_000L, "长按过早提交")
            assertEquals(1, clicks)
        } finally { scene.close() }
    }

    @Test fun mouseHoldPersistsBeforeShowingSuccess() = runBlocking {
        val temp = Files.createTempDirectory("trellis-press")
        try {
            val path = temp.resolve("press.db")
            var shown by mutableStateOf(fixture(path))
            val day = LocalDate.parse(shown.today.date)
            openSqliteCheckInService(path, { day }, { day.toEpochDay() * 86400000 }).use { db ->
                var saves = 0
                val requested = CompletableDeferred<Unit>()
                val allowWrite = CompletableDeferred<Unit>()
                val write = async {
                    requested.await()
                    allowWrite.await()
                    val req = CheckInRequest(UUID.randomUUID().toString(), shown.id, CheckInCommand.Confirm(day.toString()),
                        day.toString(), shown.version)
                    assertEquals(CheckInResult.SAVED, db.submit(req))
                    shown = db.cards().single()
                }
                val scene = ImageComposeScene(width = 840, height = 650, density = Density(2f)) {
                    MaterialTheme {
                        Box(Modifier.fillMaxSize().background(Color(0xffedf2f0)).padding(20.dp)) {
                            CheckInCardFace(shown, {}, { saves++; requested.complete(Unit) }, Modifier.fillMaxWidth())
                        }
                    }
                }
                try {
                    scene.render(System.nanoTime()).close()
                    val where = Offset(340f, 220f)
                    fun press() = scene.sendPointerEvent(PointerEventType.Press, where, type = PointerType.Mouse,
                        buttons = PointerButtons(isPrimaryPressed = true))
                    fun release() = scene.sendPointerEvent(PointerEventType.Release, where, type = PointerType.Mouse)
                    press()
                    repeat(8) { delay(100); scene.render(System.nanoTime()).close() }
                    release()
                    assertEquals(1, saves)
                    assertEquals("长按打卡", shown.statusLabel())
                    allowWrite.complete(Unit)
                    write.await()
                    assertEquals(35, shown.streak)
                    assertEquals(81, shown.total)
                    assertEquals(5, shown.heatmap.last().level)
                    assertEquals("已打卡", shown.statusLabel())
                    scene.render(System.nanoTime()).close()
                    press()
                    repeat(8) { delay(100); scene.render(System.nanoTime()).close() }
                    release()
                    repeat(4) { delay(70); scene.render(System.nanoTime()).close() }
                    assertEquals(1, saves)
                    scene.shot("confirmed")
                } finally { write.cancel(); scene.close() }
            }
        } finally { temp.toFile().deleteRecursively() }
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun keyboardAndManagementFace() {
        val card = fixture()
        var back by mutableStateOf(false)
        var confirmations = 0
        val focus = FocusRequester()
        val scene = ImageComposeScene(width = 840, height = 650, density = Density(2f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color(0xffedf2f0)).padding(20.dp)) {
                    if (back) {
                        CheckInCardBack(card, { back = false }, {}, {}, Modifier.fillMaxWidth())
                    } else {
                        CheckInCardFace(card, { back = true }, { confirmations++ }, Modifier.fillMaxWidth().focusRequester(focus))
                    }
                }
            }
        }
        try {
            scene.render().close()
            focus.requestFocus()
            fun type(key: Key) {
                scene.sendKeyEvent(KeyEvent(key = key, type = KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key = key, type = KeyEventType.KeyUp))
                scene.render().close()
            }
            type(Key.Spacebar)
            assertEquals(1, confirmations)
            type(Key.Enter)
            assertTrue(back)
            scene.shot("back")
        } finally { scene.close() }
    }
}
