package dev.trellis.app.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.app.desktop.AppRuntime
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

/**
 * 手机无轨道滑动胶囊的离屏验证：30dp 色片、无轨道、48dp 触控区、点击换选、
 * 大字号长高、窄容器自动露出选中项。
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class TracklessSegmentedTest {
    private class Harness(
        val scene: ComposeScene,
        val surface: Surface,
        val roots: MutableSet<RootForTest>,
    ) : AutoCloseable {
        override fun close() {
            scene.close()
            surface.close()
        }

        fun frame(timeNanos: Long): BufferedImage {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), timeNanos)
            val png = surface.makeImageSnapshot().use { it.encodeToData()!!.bytes }
            return ImageIO.read(ByteArrayInputStream(png))
        }

        fun png(timeNanos: Long): ByteArray {
            frame(timeNanos)
            return surface.makeImageSnapshot().use { it.encodeToData()!!.bytes }
        }

        private fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
            sequenceOf(this) + children.asSequence().flatMap { it.descendants() }

        fun tabs(): List<SemanticsNode> = roots
            .flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }
            .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            .sortedBy { it.boundsInRoot.left }
    }

    private fun BufferedImage.rgb(x: Int, y: Int): Triple<Int, Int, Int> {
        val rgb = this.getRGB(x, y)
        return Triple((rgb shr 16) and 255, (rgb shr 8) and 255, rgb and 255)
    }

    private fun assertFill(img: BufferedImage, x: Int, y: Int) {
        val (r, g, b) = img.rgb(x, y)
        assertTrue(
            r in 199..204 && g in 234..239 && b in 218..224,
            "色片应为 80% #BCE8D4 叠白（约 201,237,221），实际 ($r,$g,$b) @ $x,$y",
        )
    }

    private fun assertBlank(img: BufferedImage, x: Int, y: Int) {
        val (r, g, b) = img.rgb(x, y)
        assertTrue(r >= 250 && g >= 250 && b >= 250, "未选中项背后不应有轨道，实际 ($r,$g,$b) @ $x,$y")
    }

    private fun withRuntime(block: (AppRuntime) -> Unit) {
        val home: File = Files.createTempDirectory("trellis-trackless").toFile()
        val runtime = runBlocking { AppRuntime.create(home) }
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        try { block(runtime) } finally {
            runBlocking { runCatching { runtime.shutdown() } }
            home.deleteRecursively()
        }
    }

    private fun newHarness(
        runtime: AppRuntime,
        selected: MutableIntState,
        items: List<String> = listOf("日", "周", "范围"),
        widthDp: Int = 360,
        fontScale: Float = 1f,
    ): Harness {
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val surface = Surface.makeRasterN32Premul(widthDp * 2, 240 * 2)
        val scene = CanvasLayersComposeScene(
            density = Density(2f, fontScale),
            size = IntSize(widthDp * 2, 240 * 2),
            composeSceneContext = context,
        )
        scene.setContent {
            PhoneTheme(runtime) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    TracklessSegmented(items, selected.intValue, { selected.intValue = it })
                }
            }
        }
        return Harness(scene, surface, roots)
    }

    private fun Harness.tap(node: SemanticsNode) {
        val center = node.boundsInRoot.center
        scene.sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
        scene.sendPointerEvent(PointerEventType.Release, center, type = PointerType.Touch)
    }

    @Test
    fun tracklessPillSitsOnContentAndLeavesNoTrack() = withRuntime { runtime ->
        val selected = mutableIntStateOf(0)
        val h = newHarness(runtime, selected)
        try {
            val img = h.frame(0L)
            val tabs = h.tabs()
            assertEquals(3, tabs.size, "应有三枚 Role.Tab 选项")
            assertEquals(listOf("日", "周", "范围"), tabs.map { it.config[SemanticsProperties.Text].first().text })
            assertTrue(tabs[0].config.getOrNull(SemanticsProperties.Selected) == true)
            assertTrue(tabs[1].config.getOrNull(SemanticsProperties.Selected) == false)
            for (tab in tabs) {
                assertTrue(tab.boundsInRoot.width >= 96f, "每枚选项至少 48dp 宽：${tab.boundsInRoot}")
                assertTrue(tab.boundsInRoot.height >= 96f, "每枚选项至少 48dp 高：${tab.boundsInRoot}")
            }
            val total = tabs.last().boundsInRoot.right - tabs.first().boundsInRoot.left
            assertTrue(total < 360f * 1.4f, "组应按内容收宽，不再铺满：${total / 2}dp")
            // 选中色片：底部留白处（文字已结束）取像素，应为 80% #BCE8D4 叠白。
            val selectedCenter = tabs[0].boundsInRoot.center
            assertFill(img, selectedCenter.x.toInt(), selectedCenter.y.toInt() + 22)
            // 未选中项背后不该再有凹槽轨道。
            val otherCenter = tabs[1].boundsInRoot.center
            assertBlank(img, otherCenter.x.toInt(), otherCenter.y.toInt() + 22)
            // 色片只有 30dp 高：在文字左侧的空列（x = 12dp）量色片竖向高度。
            val span = fillSpan(img, tabs[0].boundsInRoot.left.toInt() + 24, tabs[0].boundsInRoot.top.toInt(), tabs[0].boundsInRoot.bottom.toInt())
            assertTrue(span in 56..62, "默认色片高 30dp，实测 ${span / 2f}dp")
            File("build/trackless-forest.png").apply { parentFile?.mkdirs() }
                .writeBytes(h.png(0L))
        } finally {
            h.close()
        }
    }

    @Test
    fun clickingMovesTheSamePillAndSelectsTheTarget() = withRuntime { runtime ->
        val selected = mutableIntStateOf(0)
        val h = newHarness(runtime, selected)
        try {
            var t = 0L
            h.frame(t)
            h.tap(h.tabs()[1])
            repeat(30) { t += 16_000_000L; h.frame(t) }
            assertEquals(1, selected.intValue, "点「周」应把选中项换到第 2 项")
            val tabs = h.tabs()
            assertTrue(tabs[1].config.getOrNull(SemanticsProperties.Selected) == true)
            assertTrue(tabs[0].config.getOrNull(SemanticsProperties.Selected) == false)
            val img = h.frame(t)
            val center = tabs[1].boundsInRoot.center
            assertFill(img, center.x.toInt(), center.y.toInt() + 22)
            assertBlank(img, tabs[0].boundsInRoot.center.x.toInt(), center.y.toInt() + 22)
        } finally {
            h.close()
        }
    }

    @Test
    fun largeFontGrowsPillHeightButKeepsTouchTarget() = withRuntime { runtime ->
        val selected = mutableIntStateOf(0)
        val h = newHarness(runtime, selected, fontScale = 1.3f)
        try {
            val img = h.frame(0L)
            val tab = h.tabs()[0]
            assertTrue(tab.boundsInRoot.height >= 96f, "大字号下触控区仍不低于 48dp")
            // 从文字左侧空列取样，避免把字形当成色片。
            val cx = tab.boundsInRoot.left.toInt() + 24
            val top = tab.boundsInRoot.top.toInt()
            val bottom = tab.boundsInRoot.bottom.toInt()
            val longest = fillSpan(img, cx, top, bottom)
            // 字体放大后文字实测行高 23.5dp，色片高 23.5 + 8 = 31.5dp；默认字号封在 30dp 下限。
            assertTrue(longest in 62..70, "1.3 倍字号下色片应随行高长到 31.5dp 左右，实测 ${longest / 2f}dp")
        } finally {
            h.close()
        }
    }

    @Test
    fun narrowRowScrollsToRevealSelectedItem() = withRuntime { runtime ->
        val selected = mutableIntStateOf(2)
        val h = newHarness(runtime, selected, items = listOf("第一阶段", "第二阶段", "第三个阶段"), widthDp = 200)
        try {
            var t = 0L
            h.frame(t)
            repeat(30) { t += 16_000_000L; h.frame(t) }
            val tabs = h.tabs()
            assertTrue(tabs[2].boundsInRoot.right <= 400f + 0.5f, "选中项应滚进可视区：${tabs[2].boundsInRoot}")
            assertTrue(tabs[0].boundsInRoot.left < 0f || tabs[0].boundsInRoot.width < 140f,
                "窄容器里前面的选项应被滚出左侧：${tabs[0].boundsInRoot}")
        } finally {
            h.close()
        }
    }

    private fun fillSpan(img: BufferedImage, x: Int, top: Int, bottom: Int): Int {
        var run = 0
        var longest = 0
        for (y in top until bottom) {
            val (r, g, b) = img.rgb(x, y)
            val isFill = r in 199..204 && g in 234..239 && b in 218..224
            if (isFill) { run++; longest = maxOf(longest, run) } else run = 0
        }
        return longest
    }
}
