package dev.trellis.app.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.app.desktop.ActivityHeader
import dev.trellis.app.desktop.ActivityMode
import dev.trellis.app.desktop.AppRuntime
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

/**
 * 手机活动页的日 / 周 / 范围共用同一枚无轨道胶囊；旁边的日期控件随周期切换。
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PhoneActivityHeaderTracklessTest {
    private class Harness(
        val scene: ComposeScene,
        val surface: Surface,
        val roots: MutableSet<RootForTest>,
    ) : AutoCloseable {
        override fun close() { scene.close(); surface.close() }

        private fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
            sequenceOf(this) + children.asSequence().flatMap { it.descendants() }

        fun nodes(): List<SemanticsNode> = roots
            .flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }

        fun tabs(): List<SemanticsNode> = nodes()
            .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            .sortedBy { it.boundsInRoot.left }

        fun labels(): List<String> = nodes().flatMap { node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()
            val description = node.config.getOrNull(SemanticsProperties.ContentDescription) ?: emptyList()
            text + description
        }

        fun frame(t: Long) {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), t)
        }

        fun writeShot(path: String) {
            File(path).apply { parentFile?.mkdirs() }.writeBytes(
                surface.makeImageSnapshot().use { it.encodeToData()!!.bytes },
            )
        }
    }

    private fun harness(
        runtime: AppRuntime,
        mode: androidx.compose.runtime.MutableState<ActivityMode>,
        selectedDay: androidx.compose.runtime.MutableState<java.time.LocalDate>,
        fontScale: Float = 1f,
        widthDp: Int = 360,
        onHeaderHeight: (Int) -> Unit = {},
    ): Harness {
        val today = runtime.clock.today()
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val w = widthDp * 2
        val h = 600 * 2
        val surface = Surface.makeRasterN32Premul(w, h)
        val scene = CanvasLayersComposeScene(
            density = Density(2f, fontScale), size = IntSize(w, h), composeSceneContext = context,
        )
        scene.setContent {
            PhoneTheme(runtime) {
                Column(Modifier.fillMaxSize().background(Color.White)) {
                    Column(Modifier.onSizeChanged { onHeaderHeight(it.height) }) {
                        ActivityHeader(
                            runtime = runtime,
                            onBack = {},
                            mode = mode.value,
                            onMode = { mode.value = it },
                            selectedDay = selectedDay.value,
                            today = today,
                            onDay = { selectedDay.value = it },
                            rangeStart = today.minusDays(29),
                            rangeEnd = today,
                            onPickStart = {},
                            onPickEnd = {},
                            onQuickRange = {},
                            message = null,
                            onSync = {},
                        )
                    }
                }
            }
        }
        return Harness(scene, surface, roots)
    }

    private fun Harness.tap(node: SemanticsNode) {
        val c = node.boundsInRoot.center
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, c, type = androidx.compose.ui.input.pointer.PointerType.Touch)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, c, type = androidx.compose.ui.input.pointer.PointerType.Touch)
    }

    @Test
    fun threePeriodsShareOneTracklessCapsuleAndSwapTheirDateControl() = runBlocking {
        val home = Files.createTempDirectory("trellis-activity-header").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val mode = mutableStateOf(ActivityMode.Day)
        val selectedDay = mutableStateOf(runtime.clock.today())
        val h = harness(runtime, mode, selectedDay)
        try {
            var t = 0L
            h.frame(t)
            assertEquals(listOf("日", "周", "范围"), h.tabs().map { it.config[SemanticsProperties.Text].first().text })
            assertEquals(3, h.tabs().size)
            assertEquals(ActivityMode.Day, mode.value)
            assertTrue(h.labels().contains("前一天"))
            assertTrue(h.labels().contains("后一天"))
            h.writeShot("build/phone-activity-day-360.png")

            h.tap(h.tabs()[1])
            repeat(30) { t += 16_000_000L; h.frame(t) }
            assertEquals(ActivityMode.Week, mode.value, "点「周」应切到周视图")
            assertTrue(h.tabs()[1].config.getOrNull(SemanticsProperties.Selected) == true)
            assertTrue(h.labels().contains("上一周"))
            assertTrue(!h.labels().contains("前一天"))
            h.writeShot("build/phone-activity-week-360.png")

            h.tap(h.tabs()[2])
            repeat(30) { t += 16_000_000L; h.frame(t) }
            assertEquals(ActivityMode.Range, mode.value, "点「范围」应切到范围视图")
            assertTrue(h.tabs()[2].config.getOrNull(SemanticsProperties.Selected) == true)
            val rangeEntry = h.nodes().firstOrNull {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "选择日期范围"
            }
            assertNotNull(rangeEntry, "范围视图应出现日期范围入口" + h.labels())
            assertTrue(h.labels().any { it.contains("近 30 天") })
            h.writeShot("build/phone-activity-range-360.png")
        } finally {
            h.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun dayHeaderStillFitsAt360WithLargeFont() = runBlocking {
        val home = Files.createTempDirectory("trellis-activity-header-13").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val mode = mutableStateOf(ActivityMode.Day)
        val selectedDay = mutableStateOf(runtime.clock.today())
        var heightPx = 0
        val h = harness(runtime, mode, selectedDay, fontScale = 1.3f) { heightPx = it }
        try {
            h.frame(0L)
            h.frame(16_000_000L)
            h.writeShot("build/phone-activity-day-360-13.png")
            assertTrue(heightPx in 200..700, "360dp、1.3 倍字号下活动页头高度应在合理范围：${heightPx / 2}dp")
            val tabs = h.tabs()
            assertEquals(3, tabs.size)
            for (tab in tabs) assertTrue(tab.boundsInRoot.height >= 96f)
        } finally {
            h.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun rangeHeaderFitsAt412WithLargeFont() = runBlocking {
        val home = Files.createTempDirectory("trellis-activity-header-412").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val mode = mutableStateOf(ActivityMode.Range)
        val selectedDay = mutableStateOf(runtime.clock.today())
        var heightPx = 0
        val h = harness(runtime, mode, selectedDay, fontScale = 1.3f, widthDp = 412) { heightPx = it }
        try {
            h.frame(0L)
            h.frame(16_000_000L)
            h.writeShot("build/phone-activity-range-412-13.png")
            assertEquals(3, h.tabs().size)
            assertTrue(h.tabs()[2].config.getOrNull(SemanticsProperties.Selected) == true)
            assertTrue(h.labels().any { it.contains("近 30 天") })
            assertTrue(heightPx in 200..700)
        } finally {
            h.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }
}
