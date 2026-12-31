package dev.trellis.app.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeCanvas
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
import dev.trellis.app.desktop.AppRuntime
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

/**
 * 手机「我的」页重排：区段顺序跟桌面设置页同一条线，配置块在最上面。
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PhoneMeLayoutTest {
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

        fun texts(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()

        /** 画面里所有文字 → 所在语义节点上沿的最小值。 */
        fun tops(): Map<String, Float> {
            val out = LinkedHashMap<String, Float>()
            for (node in nodes()) {
                val top = node.boundsInRoot.top
                for (text in texts(node)) {
                    out[text] = minOf(out[text] ?: Float.MAX_VALUE, top)
                }
            }
            return out
        }

        fun frame(t: Long) {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), t)
        }

        fun writeShot(path: String) {
            File(path).apply { parentFile?.mkdirs() }
                .writeBytes(surface.makeImageSnapshot().use { it.encodeToData()!!.bytes })
        }
    }

    private fun harness(runtime: AppRuntime, heightDp: Int = 3000, fontScale: Float = 1f): Harness {
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val w = 390
        val h = heightDp
        val surface = Surface.makeRasterN32Premul(w, h)
        val scene = CanvasLayersComposeScene(
            density = Density(1f, fontScale), size = IntSize(w, h), composeSceneContext = context,
        )
        scene.setContent {
            PhoneTheme(runtime) {
                Box(Modifier.fillMaxSize()) { MePage(runtime) {} }
            }
        }
        return Harness(scene, surface, roots)
    }

    @Test
    fun configIsOnTopAndSectionsFollowDesktopOrder() = runBlocking {
        val home = Files.createTempDirectory("trellis-me-layout").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val h = harness(runtime)
        try {
            h.frame(0L)
            val tops = h.tops()
            val anchors = listOf(
                "模型 API", "主题包", "每天预计投入", "笔记自动完成",
                "管家", "活动数据源", "诊断", "高级 / 开发者", "关于",
            )
            for (label in anchors) assertTrue(label in tops, "重排后的「我的」页找不到 `$label`")
            val positions = anchors.map { tops.getValue(it) }
            assertEquals(positions.sorted(), positions, "区段顺序应为桌面设置页的顺序：$anchors")

            // 桌面「配置」组的四行都在最上面，并且整行可点。
            val configLabels = listOf("模型 API", "账号", "多端同步", "插件")
            for (label in configLabels) {
                assertTrue(tops.getValue(label) < tops.getValue("主题包"), "配置项 `$label` 应在「外观」之上")
                val row = h.nodes().firstOrNull { node ->
                    label in h.texts(node) && node.config.getOrNull(SemanticsActions.OnClick) != null
                }
                assertTrue(row != null, "配置项 `$label` 应整行可点")
                assertEquals(Role.Button, row!!.config.getOrNull(SemanticsProperties.Role))
            }
            h.writeShot("build/phone-me-layout.png")
        } finally {
            h.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun largeFontStillKeepsMobileOrderAndTouchTargets() = runBlocking {
        val home = Files.createTempDirectory("trellis-me-layout-13").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val h = harness(runtime, heightDp = 4200, fontScale = 1.3f)
        try {
            h.frame(0L)
            val tops = h.tops()
            assertTrue(tops.getValue("模型 API") < tops.getValue("主题包"))
            assertTrue(tops.getValue("每天预计投入") < tops.getValue("管家"))
            val configRows = h.nodes().filter { node ->
                h.texts(node).any { it == "模型 API" || it == "账号" || it == "多端同步" || it == "插件" } &&
                    node.config.getOrNull(SemanticsActions.OnClick) != null
            }
            assertTrue(configRows.size >= 4, "1.3 倍字号下配置四行仍应在：${configRows.size}")
            for (row in configRows.take(4)) {
                assertTrue(row.boundsInRoot.height >= 48f, "配置行触控高度应 ≥ 48dp：${row.boundsInRoot}")
            }
        } finally {
            h.close()
            runtime.shutdown()
            home.deleteRecursively()
        }
    }
}
