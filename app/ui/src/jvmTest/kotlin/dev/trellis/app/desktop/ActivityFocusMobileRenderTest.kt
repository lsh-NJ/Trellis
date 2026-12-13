package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.app.mobile.PhoneTheme
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ActivityFocusMobileRenderTest {
    private fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
        sequenceOf(this) + children.asSequence().flatMap { it.descendants() }

    @Test
    fun darkPhoneKeepsFullSizeActionsAndPaintsTheSecondarySurface(): Unit = runBlocking {
        verifyFocusCard("dark", "build/ui-shot-activity-focus-mobile.png")
    }

    @Test
    fun lightPhoneKeepsFullSizeActionsAndPaintsTheSecondarySurface(): Unit = runBlocking {
        verifyFocusCard("light", "build/ui-shot-activity-focus-mobile-light.png")
    }

    private suspend fun verifyFocusCard(appearance: String, path: String) {
        val home = Files.createTempDirectory("trellis-focus-mobile").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = appearance))
        val date = LocalDate.of(2026, 12, 13)
        val zone = ZoneOffset.UTC
        val start = date.atTime(9, 0).toInstant(zone).toEpochMilli()
        val end = start + 45 * 60_000
        val record = FocusSession(
            "test", "focus:", "阅读课程资料", "学习计划 / 第一章", null,
            listOf(FocusInterval(start, end)), end, status = "closed",
        )
        var started = 0
        var added = 0
        var edited: FocusSession? = null
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val surface = Surface.makeRasterN32Premul(640, 540)
        val scene = CanvasLayersComposeScene(density = Density(2f), size = IntSize(640, 540), composeSceneContext = context)
        fun render() {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), System.nanoTime())
        }
        scene.setContent {
            PhoneTheme(runtime) {
                val accent = LocalTrellisTokens.current.colors.accent
                DayFocusCard(
                    day = focusDay(date, listOf(record), zone, end),
                    zone = zone,
                    colorOf = { accent },
                    active = null,
                    activeLabel = "",
                    onStart = { started++ },
                    onAddRecord = { added++ },
                    onEditRecord = { edited = it },
                    mobile = true,
                )
            }
        }
        try {
            repeat(3) { render() }
            val nodes = roots.flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }
            fun button(label: String): SemanticsNode = nodes.single { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            }
            val startButton = button("开始专注")
            val addButton = button("＋ 补记")
            val row = nodes.single { it.config.getOrNull(SemanticsActions.OnClick)?.label == "修改专注记录" }
            assertFalse(nodes.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "修改" } == true })
            for (node in listOf(startButton, addButton, row)) {
                assertTrue(node.boundsInRoot.height >= 96f)
                assertTrue(node.boundsInRoot.width >= 96f)
            }
            assertTrue(startButton.boundsInRoot.right <= addButton.boundsInRoot.left)

            val png = surface.makeImageSnapshot().use { frame ->
                checkNotNull(frame.encodeToData()).use { it.bytes }
            }
            File(path).writeBytes(png)
            val pixels = ImageIO.read(png.inputStream())
            fun brightness(x: Float, y: Float): Int {
                val rgb = pixels.getRGB(x.toInt(), y.toInt())
                return ((rgb shr 16 and 255) + (rgb shr 8 and 255) + (rgb and 255)) / 3
            }
            val bounds = addButton.boundsInRoot
            val bodyY = bounds.top + bounds.height * 0.80f
            val shoulderY = bounds.top + bounds.height * 0.23f
            val radius = bounds.height / 2
            val rise = bounds.center.y - shoulderY
            val edgeInset = radius - sqrt(radius * radius - rise * rise)
            val body = brightness(bounds.center.x, bodyY)
            val card = brightness(pixels.width * 0.85f, bodyY)
            val interior = brightness(bounds.center.x, shoulderY)
            val shoulder = brightness(ceil(bounds.left + edgeInset), shoulderY)
            assertTrue(abs(body - card) >= 12, "次按钮与卡面需有独立色阶（按钮=$body，卡面=$card）")
            assertTrue(abs(interior - body) <= 2, "玻璃中间应保持均匀纯色（上方=$interior，下方=$body）")
            assertTrue(shoulder - body >= 4, "弧形肩部应能看到反光（肩部=$shoulder，按钮=$body）")
            val primary = startButton.boundsInRoot
            val primaryBody = brightness(primary.center.x, bodyY)
            val primaryShoulder = brightness(ceil(primary.left + edgeInset), shoulderY)
            // 按到白色的亮度距离归一，消除两种底色的影响。
            val primaryReflection = (primaryShoulder - primaryBody).toFloat() / (255 - primaryBody)
            val secondaryReflection = (shoulder - body).toFloat() / (255 - body)
            assertTrue(abs(primaryReflection - secondaryReflection) <= 0.045f,
                "主次按钮应使用相同的反光强度（主=$primaryReflection，次=$secondaryReflection）")

            fun tap(position: Offset) {
                scene.sendPointerEvent(PointerEventType.Press, position, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, position, type = PointerType.Touch)
                render()
            }
            tap(startButton.boundsInRoot.center)
            tap(addButton.boundsInRoot.center)
            tap(Offset(row.boundsInRoot.left + 10f, row.boundsInRoot.center.y))
            assertEquals(1, started)
            assertEquals(1, added)
            assertEquals(record, edited)
        } finally {
            scene.close()
            surface.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }
}
