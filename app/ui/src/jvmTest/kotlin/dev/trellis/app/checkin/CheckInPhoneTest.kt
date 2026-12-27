package dev.trellis.app.checkin

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntSize
import dev.trellis.app.mobile.PhoneApp
import dev.trellis.app.mobile.PhoneTab
import kotlinx.coroutines.delay
import org.jetbrains.skia.Surface
import androidx.compose.ui.unit.Density
import dev.trellis.app.desktop.*
import dev.trellis.domain.checkin.*
import dev.trellis.domain.plan.tree.*
import dev.trellis.domain.checkin.CheckInCommand.*
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.*
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalComposeUiApi::class)
class CheckInPhoneTest {
    private val end = LocalDate.parse("2026-12-27")
    private val home = Files.createTempDirectory("trellis-check-in-wall").toFile()

    @AfterTest fun cleanup() { home.deleteRecursively() }

    private suspend fun host(tree: Boolean = true, block: suspend (AppRuntime) -> Unit) {
        val app = AppRuntime.create(home, planTreeEnabled = tree)
        try {
            app.clock.setSimulatedDate(end)
            app.checkIns.refresh()
            assertEquals(end.toString(), app.checkIns.stamp)
            block(app)
        } finally { app.shutdown() }
    }

    @Test fun phoneGestures() = exercise(IntSize(390, 844), true)
    @Test fun tabletWithLegacyPlans() = exercise(IntSize(834, 1112), false)

    @OptIn(InternalComposeUiApi::class)
    private fun exercise(size: IntSize, tree: Boolean) = runBlocking {
        host(tree) { app ->
            val roots = mutableSetOf<RootForTest>()
            val context = object : ComposeSceneContext {
                override val platformContext = object : PlatformContext by PlatformContext.Empty {
                    override val windowInfo = object : WindowInfo {
                        override val isWindowFocused = true
                        override val containerSize = size
                    }
                    override val rootForTestListener = object : PlatformContext.RootForTestListener {
                        override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                        override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                    }
                }
            }
            val surface = Surface.makeRasterN32Premul(size.width, size.height)
            val scene = CanvasLayersComposeScene(density = Density(1f), size = size, composeSceneContext = context)
            fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequenceOf(this) + children.asSequence().flatMap { it.walk() }
            fun frame() = scene.render(surface.canvas.asComposeCanvas(), System.nanoTime())
            fun nodes() = roots.flatMap { it.semanticsOwner.unmergedRootSemanticsNode.walk().toList() }
            fun find(label: String) = nodes().lastOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            } ?: error("找不到 $label")
            suspend fun click(label: String) {
                val button = roots.flatMap { it.semanticsOwner.rootSemanticsNode.walk().toList() }.last {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true &&
                        it.config.getOrNull(SemanticsActions.OnClick) != null
                }
                assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke(), label)
                repeat(8) { delay(25); frame() }
            }
            fun shot(name: String) = surface.makeImageSnapshot().use { image ->
                image.encodeToData()!!.use { File("build/check-in-$name.png").writeBytes(it.bytes) }
            }
            fun send(type: PointerEventType, point: Offset) {
                scene.sendPointerEvent(type, point, type = PointerType.Touch)
                frame()
            }
            suspend fun settle(n: Int = 8) { repeat(n) { delay(25); frame() } }
            suspend fun hold(point: Offset) {
                send(PointerEventType.Press, point)
                settle(27)
            }
            try {
                app.updateUiPrefs(app.uiPrefs.copy(appearance = if (tree) "light" else "dark"))
                val m = app.checkIns
                val link = if (tree) {
                    val plan = app.treePlanService.createPlan("期末复习")
                    val parent = app.treePlanService.createTheme(plan.id, null, "操作系统")
                    val theme = app.treePlanService.createTheme(plan.id, parent.id, "进程调度")
                    app.treePlanService.createAction(plan.id, theme.id, "完成试卷")
                    app.refreshTreePlans(plan.id)
                    CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.THEME, theme.id.value))
                } else null
                scene.setContent { PhoneApp(app, startTab = PhoneTab.Plan.ordinal) }
                settle()
                click("打卡")
                find("创建第一张卡片")
                val examples = sampleCards()
                for ((i, item) in examples.withIndex()) {
                    val cmd = item.settings.copy(start = end.minusDays(item.streak.toLong()).toString(),
                        mode = if (i == 0) CheckInMode.CONTINUOUS else CheckInMode.DAILY,
                        links = if (i == 1 || i == 2) setOfNotNull(link) else emptySet())
                    assertTrue(m.save(null, cmd, m.stamp))
                    if (i == 0) { settle(); find("每日阅读") }
                }
                settle()
                shot(if (tree) "phone-page" else "tablet-page")
                find("1 / 9")
                if (!tree) {
                    click("›")
                    settle(24)
                    find("2 / 9")
                    return@host
                }
                val stage = Offset(190f, 240f)
                send(PointerEventType.Press, stage)
                send(PointerEventType.Release, stage)
                settle(18)
                find("返回正面")
                shot("phone-back")
                click("返回正面")
                settle(16)
                val spine = Offset(42f, 535f)
                send(PointerEventType.Press, spine)
                send(PointerEventType.Move, spine - Offset(0f, 35f))
                send(PointerEventType.Move, spine - Offset(0f, 145f))
                shot("phone-pull")
                send(PointerEventType.Release, spine - Offset(0f, 145f))
                settle(24)
                find("2 / 9")
                hold(stage)
                // After confirmation the same pointer must not also switch cards.
                send(PointerEventType.Move, stage - Offset(115f, 0f))
                send(PointerEventType.Release, stage - Offset(115f, 0f))
                settle()
                assertEquals(1, m.active[1].total)
                find("2 / 9")
                send(PointerEventType.Press, stage)
                send(PointerEventType.Move, stage - Offset(40f, 0f))
                send(PointerEventType.Move, stage - Offset(135f, 0f))
                send(PointerEventType.Release, stage - Offset(135f, 0f))
                settle(24)
                find("3 / 9")
                hold(spine)
                send(PointerEventType.Release, spine)
                settle()
                assertTrue(m.active.first().today.confirmationIds.isNotEmpty())
                find("3 / 9")
                val rail = Offset(330f, 520f)
                send(PointerEventType.Press, rail)
                for (delta in listOf(35f, 110f, 180f, 270f)) {
                    send(PointerEventType.Move, rail - Offset(delta, 0f))
                }
                send(PointerEventType.Release, rail - Offset(270f, 0f))
                settle(12)
                find("3 / 9")
                shot("phone-scrolled")
                click("全部")
                shot("phone-library")
                click("每日阅读")
                find("1 / 9")
                click("历史")
                find("历史记录")
                shot("phone-history")
                click("关闭")
                click("学习计划")
                settle()
                val scroll = nodes().firstNotNullOf { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action }
                assertTrue(scroll(4))
                settle()
                shot("phone-tree")
                val title = find("进程调度").boundsInRoot.center
                hold(title)
                shot("phone-links")
                val choice = find("晨跑").boundsInRoot.center
                send(PointerEventType.Move, choice)
                send(PointerEventType.Release, choice)
                settle()
                assertEquals(1, m.active[2].total)
                assertFalse(app.treePlanSnapshot!!.actions.single().done)
                val more = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("进程调度，更多操作") == true }
                assertTrue(more.config[SemanticsActions.OnClick].action!!.invoke())
                settle()
                click("管理打卡 · 2")
                find("创建并关联")
                shot("phone-node")
            } finally { scene.close(); surface.close() }
        }
    }
}
