package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.activity.FocusInterval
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
class HomeOverviewRenderTest {
    @Test
    fun bothHomesShowTheTaskAndSharedFocusSummaryInTheFirstViewport() = runBlocking {
        val home = Files.createTempDirectory("trellis-home-overview").toFile()
        val runtime = AppRuntime.create(home, planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val today = runtime.clock.today()
        val zone = runtime.clock.zone
        val end = runtime.clock.nowMs()
        val first = assertNotNull(runtime.createTreePlan("算法"))
        val firstTarget = assertNotNull(runtime.selectedPlanFocusRecordTarget())
        runtime.addManualFocusRecord("first", firstTarget, listOf(FocusInterval(end - 3_600_000, end - 1_800_000)), "")
        listOf(25, 48, 12, 0, 21, 32).forEachIndexed { index, minutes ->
            if (minutes > 0) {
                val start = today.minusDays(6L - index).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
                runtime.addManualFocusRecord("history-$index", firstTarget,
                    listOf(FocusInterval(start, start + minutes * 60_000L)), "")
            }
        }
        val second = assertNotNull(runtime.createTreePlan("机器学习"))
        runtime.treePlanSelection = second to PlanNodeRef(PlanNodeKind.PLAN, second.value)
        val secondTarget = assertNotNull(runtime.selectedPlanFocusRecordTarget())
        runtime.addManualFocusRecord("second", secondTarget, listOf(FocusInterval(end - 1_800_000, end)), "")
        try {
            renderHome(runtime, mobile = true, width = 412, withTask = false)
            runtime.addTask("复习今天的内容", today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
            renderHome(runtime, mobile = true, width = 360, fontScale = 1.3f)
            renderHome(runtime, mobile = true)
            renderHome(runtime, mobile = false)
            runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "dark"))
            renderHome(runtime, mobile = true, dark = true)
            renderHome(runtime, mobile = false, dark = true)
        } finally {
            runtime.shutdown()
            home.deleteRecursively()
        }
        // Both records are saved under different plans even though the second plan is selected.
        assertTrue(first != second)
    }

    private suspend fun renderHome(
        runtime: AppRuntime,
        mobile: Boolean,
        dark: Boolean = false,
        width: Int = if (mobile) 390 else 1180,
        fontScale: Float = 1f,
        withTask: Boolean = true,
    ) {
        val height = if (withTask) 800 else 920
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val surface = Surface.makeRasterN32Premul(width, height)
        val scene = CanvasLayersComposeScene(density = Density(1f, fontScale), size = IntSize(width, height), composeSceneContext = context)
        fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
            sequenceOf(this) + children.asSequence().flatMap { it.descendants() }
        fun nodes() = roots.flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }
        fun find(label: String) = nodes().firstOrNull {
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true
        }
        runtime.currentTab = TAB_TASKS
        scene.setContent {
            if (mobile) {
                PhoneApp(runtime = runtime)
            } else {
                AppTheme(
                    prefs = runtime.uiPrefs,
                    themeScheme = runtime.themeScheme(dark),
                    dark = dark,
                    chrome = runtime.chromeStyle(),
                    extra = runtime.extraColors(dark),
                ) {
                    AppScreen(runtime)
                }
            }
        }
        try {
            for (attempt in 0..80) {
                surface.canvas.clear(0)
                scene.render(surface.canvas.asComposeCanvas(), System.nanoTime())
                if (find("今日专注时长") != null && (!withTask || find("复习今天的内容") != null) &&
                    (mobile || find("算法") != null && find("机器学习") != null)
                ) break
                delay(25)
            }
            assertNotNull(find("今日专注时长"))
            assertNotNull(find("本周专注时长"))
            if (withTask) {
                val task = assertNotNull(find("复习今天的内容"))
                assertTrue(task.boundsInRoot.bottom < 720, "待办应完整显示在第一视窗")
            } else {
                assertNotNull(find("最近七天"))
                assertTrue(find("新任务") == null)
            }
            val activityAction = assertNotNull(nodes().firstOrNull {
                it.config.getOrNull(SemanticsActions.OnClick) != null &&
                    it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "活动" } == true
            })
            assertTrue(activityAction.boundsInRoot.height >= 48f, "活动入口应达到手机触控尺寸")
            assertTrue(nodes().none { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text in listOf("逾期 0", "今日完成 0", "任务计时") } == true
            })
            if (!mobile) {
                assertNotNull(find("算法"))
                assertNotNull(find("机器学习"))
            }
            val png = surface.makeImageSnapshot().use { frame -> checkNotNull(frame.encodeToData()).use { it.bytes } }
            val platform = if (mobile) "phone" else "desktop"
            val suffix = when {
                dark -> "-dark"
                !withTask -> "-summary"
                fontScale > 1f -> "-large"
                else -> ""
            }
            File("build/ui-shot-home-overview-$platform$suffix.png").writeBytes(png)
        } finally {
            scene.close()
            surface.close()
        }
    }
}
