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
import androidx.compose.ui.text.AnnotatedString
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
class CheckInLinkTest {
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

    @Test fun linksFollowIdentityAndRejectStaleNodes() = runBlocking {
        host { app ->
            val service = app.treePlanService
            val m = app.checkIns
            val plan = service.createPlan("期末")
            val parent = service.createTheme(plan.id, null, "OS")
            val theme = service.createTheme(plan.id, parent.id, "调度")
            val task = service.createAction(plan.id, theme.id, "试卷")
            val node = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.ACTION, task.id.value))
            val root = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.PLAN, plan.id.value))
            assertEquals("期末 › OS › 调度 › 试卷", m.targets()[node])
            val date = m.stamp
            assertTrue(m.save(null, Create("每日练习", date, links = setOf(root, node)), date))
            fun card() = m.active.single()
            service.updateAction(task.id, null, "新试卷")
            assertEquals("期末 › 新试卷", m.targets()[node])
            assertTrue(m.save(card(), Confirm(date, source = node), date))
            assertTrue(m.save(card(), Confirm(date, source = root), date))
            assertEquals(1, card().total)
            service.deleteAction(task.id)
            service.createAction(plan.id, null, "新试卷")
            assertFalse(node in m.targets())
            assertFalse(m.save(card(), Confirm(date, source = node), date))
            assertTrue(m.save(card(), Link(node, false), date))
            assertFalse(m.save(card(), Link(node, true), date))
            assertFalse(m.save(null, Create("无效关联", date, links = setOf(node)), date))
            service.setPlanArchived(plan.id, true)
            assertFalse(m.save(card(), Confirm(date, source = root), date))
            assertTrue(m.save(card(), Link(root, false), date))
            assertTrue(card().settings.links.isEmpty())
        }
        host(tree = false) { app ->
            assertEquals(1, app.checkIns.active.single().total)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun pressAndSlideInRealTree() = runBlocking {
        val size = IntSize(1480, 1000)
        host { app ->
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
                        it.config.getOrNull(SemanticsActions.OnClick) != null &&
                        (label != "打卡" || it.config.getOrNull(SemanticsProperties.ContentDescription) == null)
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
                val m = app.checkIns
                val plans = app.treePlanService
                val plan = plans.createPlan("期末复习")
                val parent = plans.createTheme(plan.id, null, "操作系统")
                val child = plans.createTheme(plan.id, parent.id, "进程调度")
                val action = plans.createAction(plan.id, child.id, "完成试卷")
                val root = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.PLAN, plan.id.value))
                val theme = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.THEME, child.id.value))
                val task = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.ACTION, action.id.value))
                app.refreshTreePlans(plan.id)
                assertTrue(m.save(null, Create("每日阅读", m.stamp, links = setOf(theme, root)), m.stamp))
                assertTrue(m.save(null, Create("整理笔记", m.stamp, icon = "pencil", color = "blue", links = setOf(theme)), m.stamp))
                assertTrue(m.save(null, Create("试题复盘", m.stamp, links = setOf(task)), m.stamp))
                app.currentTab = TAB_PLAN
                scene.setContent {
                    AppTheme(app.uiPrefs, app.themeScheme(false), chrome = app.chromeStyle(), extra = app.extraColors(false)) {
                        AppScreen(app)
                    }
                }
                settle()
                shot("tree")
                val point = find("进程调度").boundsInRoot.center
                hold(point)
                shot("tree-picker")
                find("整理笔记")
                send(PointerEventType.Release, point)
                settle()
                assertTrue(m.active.all { it.total == 0 })
                hold(point)
                val choice = find("整理笔记").boundsInRoot.center
                send(PointerEventType.Move, choice)
                send(PointerEventType.Release, choice)
                settle()
                assertEquals(listOf(0, 1, 0), m.active.map { it.total })
                hold(point)
                find("已打卡")
                send(PointerEventType.Move, Offset(10f, 10f))
                send(PointerEventType.Release, Offset(10f, 10f))
                settle()
                assertEquals(listOf(0, 1, 0), m.active.map { it.total })
                val leaf = find("完成试卷").boundsInRoot.center
                hold(leaf)
                send(PointerEventType.Release, leaf)
                settle()
                assertEquals(listOf(0, 1, 1), m.active.map { it.total })
                assertNull(app.treePlanSelection)
                val planTitle = nodes().filter {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "期末复习" } == true
                }.maxBy { it.boundsInRoot.top }.boundsInRoot.center
                hold(planTitle)
                send(PointerEventType.Release, planTitle)
                settle()
                assertTrue(m.active.all { it.total == 1 })
                val snapshot = plans.snapshot(plan.id)!!
                assertFalse(snapshot.actions.single().done)
                assertTrue(snapshot.workLogs.isEmpty())
                send(PointerEventType.Press, leaf)
                send(PointerEventType.Release, leaf)
                settle()
                assertEquals(task.node, app.treePlanSelection?.second)
                val button = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("完成试卷，管理打卡") == true }
                assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                settle()
                find("创建并关联")
                shot("tree-links")
                click("解除关联")
                assertTrue(m.active.last().settings.links.isEmpty())
                click("关联")
                assertEquals(setOf(task), m.active.last().settings.links)
                click("创建并关联")
                val fields = nodes().mapNotNull { it.config.getOrNull(SemanticsActions.SetText)?.action }
                assertTrue(fields[fields.size - 3](AnnotatedString("每日一题")))
                settle()
                click("创建打卡")
                assertEquals(setOf(task), m.active.last().settings.links)
                click("打卡")
                settle()
                click("每日一题")
                settle(20)
                click("管理")
                click("关联计划 · 1")
                find("期末复习 › 操作系统 › 进程调度 › 完成试卷")
                shot("card-links")
                click("关联")
                assertEquals(2, m.active.last().settings.links.size)
                click("解除关联")
                assertEquals(1, m.active.last().settings.links.size)
            } finally { scene.close(); surface.close() }
        }
    }
}
