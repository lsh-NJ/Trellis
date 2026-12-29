package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.app.mobile.PhoneApp
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PhonePlanTimerBarTest {
    private fun tempHome(): File = Files.createTempDirectory("trellis-phone-plan-timer").toFile().apply { deleteOnExit() }

    @Test
    fun startingPlanTimerKeepsBottomTimerBarVisible() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val plan = assertNotNull(runtime.createTreePlan("计算机网络"))
        val action = assertNotNull(runtime.createTreeAction(plan, null, "读完第 3 章"))
        runtime.treePlanSelection = plan to PlanNodeRef(PlanNodeKind.ACTION, action.value)
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val windowInfo = object : WindowInfo {
                    override val isWindowFocused = true
                    override val containerSize = IntSize(780, 1688)
                }
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val surface = Surface.makeRasterN32Premul(780, 1688)
        val scene = CanvasLayersComposeScene(density = Density(2f), size = IntSize(780, 1688), composeSceneContext = context)
        fun SemanticsNode.descendants(): Sequence<SemanticsNode> = sequenceOf(this) + children.asSequence().flatMap { it.descendants() }
        fun nodes() = roots.flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }
        fun frame() { surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()) }
        fun findClick(label: String): SemanticsNode? = nodes().lastOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true && n.config.getOrNull(SemanticsActions.OnClick) != null
        }
        suspend fun waitClick(label: String): SemanticsNode {
            repeat(100) { frame(); delay(20); findClick(label)?.let { return it } }
            error("no clickable text: $label; texts=" + nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text } ?: emptyList() }.take(80))
        }
        scene.setContent { PhoneApp(runtime, startTab = 1) }
        try {
            repeat(30) { frame(); delay(20) }
            val start = waitClick("开始计时")
            assertNotNull(start.config.getOrNull(SemanticsActions.OnClick)?.action).invoke()
            repeat(30) { frame(); delay(20) }
            assertTrue(runtime.timerRunning, "计划计时应当已经运行")
            assertNotNull(runtime.treeTimerTarget, "应当记在计划节点上")
            assertTrue(runtime.timerVisible, "手机计划计时也应让底部计时气泡可见")
            val texts = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text } ?: emptyList() }
            assertTrue(texts.any { Regex("^\\d{1,2}:\\d{2}$").matches(it) }, "底部气泡应显示 0:01 这样的计时读数：$texts")
            File("build/ui-shot-phone-plan-timer.png").apply { parentFile?.mkdirs() }
                .writeBytes(surface.makeImageSnapshot().use { it.encodeToData()!!.bytes })
        } finally {
            scene.close(); surface.close(); runtime.shutdown();
        }
    }
}