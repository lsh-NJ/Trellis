package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.delay
import org.jetbrains.skia.Surface
import dev.trellis.app.mobile.PhoneTheme
import dev.trellis.app.mobile.Forest
import dev.trellis.app.mobile.PhoneApp
import dev.trellis.app.mobile.forestBackdrop
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Step 3 计划页骨架的视觉冒烟：计划列表 + 概览 + 空主题卡。
 *
 * 截图写到 app/ui/build/ui-shot-plan-tree-*.png，2× 像素（1440×900 逻辑）。
 */
@OptIn(ExperimentalComposeUiApi::class)
class TreePlanRenderTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-plan-tree-render").toFile().apply { deleteOnExit() }

    private fun render(
        runtime: AppRuntime,
        fileName: String,
        height: Int = 1800,
        width: Int = 2880,
        dark: Boolean = false,
        content: @Composable () -> Unit = { AppScreen(runtime) },
    ): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(2f)) {
            AppTheme(
                prefs = runtime.uiPrefs,
                themeScheme = runtime.themeScheme(dark),
                dark = dark,
                chrome = runtime.chromeStyle(),
                extra = runtime.extraColors(false),
            ) {
                content()
            }
        }
        try {
            val bytes = scene.render().encodeToData()?.bytes
            assertTrue(bytes != null && bytes.size > 5_000, "计划页骨架没渲染出图")
            val out = File(fileName)
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("  截图已写出: " + out.absolutePath + "  (" + bytes.size + " 字节)")
            return bytes
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersSingleSurfacePlanPickerAtPhoneWidth(): Unit = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            runtime.createTreePlan("ACM")
            runtime.createTreePlan("AI 应用")
            render(runtime, "build/ui-shot-plan-picker-phone.png", height = 570, width = 720) {
                PhoneTheme(runtime) {
                    Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                        TreePlanPickerContent(runtime, onSelect = {})
                    }
                }
            }
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun creationUsesSelectedThemeOrActionParent() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = requireNotNull(runtime.createTreePlan("算法"))
            val theme = requireNotNull(runtime.createTreeTheme(planId, null, "图论"))
            val nested = requireNotNull(runtime.createTreeTheme(planId, theme, "遍历"))
            val action = requireNotNull(runtime.createTreeAction(planId, nested, "手写 BFS"))
            val rootAction = requireNotNull(runtime.createTreeAction(planId, null, "复盘"))
            val snapshot = requireNotNull(runtime.treePlanSnapshot)

            assertNull(treeCreationParent(PlanNodeRef(PlanNodeKind.PLAN, planId.value), snapshot))
            assertNull(treeCreationParent(PlanNodeRef(PlanNodeKind.ACTION, rootAction.value), snapshot))
            assertEquals(theme, treeCreationParent(PlanNodeRef(PlanNodeKind.THEME, theme.value), snapshot))
            assertEquals(nested, treeCreationParent(PlanNodeRef(PlanNodeKind.ACTION, action.value), snapshot))
            assertEquals(listOf(theme, nested), treeThemePath(nested, snapshot.themes).map { it.id })
        } finally {
            runtime.shutdown()
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun inlineCreateReceivesEnterAndEscapeAtPhoneWidth() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        var saves = 0
        var cancels = 0
        val scene = ImageComposeScene(width = 640, height = 350, density = Density(2f)) {
            AppTheme(
                prefs = runtime.uiPrefs,
                themeScheme = runtime.themeScheme(false),
                dark = false,
                chrome = runtime.chromeStyle(),
                extra = runtime.extraColors(false),
            ) {
                TreeNodeInlineEditor(
                    draft = TreeNodeDraft(TreePlanAddKind.Action, null, "手写 BFS"),
                    depth = 5,
                    saving = false,
                    onTitle = {},
                    onLocation = {},
                    onSave = { saves++ },
                    onCancel = { cancels++ },
                )
            }
        }
        try {
            repeat(4) { scene.render() }
            scene.sendKeyEvent(KeyEvent(key = Key.Enter, type = KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(key = Key.Escape, type = KeyEventType.KeyDown))
            assertEquals(1, saves)
            assertEquals(1, cancels)
        } finally {
            scene.close()
            runtime.shutdown()
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun phoneNodeSelectionKeepsRowsStableAndMenuOpensEditor() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val plan = requireNotNull(runtime.createTreePlan("期末复习"))
        val theme = requireNotNull(runtime.createTreeTheme(plan, null, "网络信息安全"))
        val destination = requireNotNull(runtime.createTreeTheme(plan, null, "计算机网络"))
        val action = requireNotNull(runtime.createTreeAction(plan, null, "整理笔记"))
        val roots = mutableSetOf<RootForTest>()
        val context = object : ComposeSceneContext {
            override val platformContext = object : PlatformContext by PlatformContext.Empty {
                override val windowInfo = object : WindowInfo {
                    override val isWindowFocused = true
                    override val containerSize = IntSize(360, 1400)
                }
                override val rootForTestListener = object : PlatformContext.RootForTestListener {
                    override fun onRootForTestCreated(root: PlatformRootForTest) { roots += root }
                    override fun onRootForTestDisposed(root: PlatformRootForTest) { roots -= root }
                }
            }
        }
        val surface = Surface.makeRasterN32Premul(360, 1400)
        val scene = CanvasLayersComposeScene(density = Density(1f), size = IntSize(360, 1400), composeSceneContext = context)
        fun SemanticsNode.descendants(): Sequence<SemanticsNode> =
            sequenceOf(this) + children.asSequence().flatMap { it.descendants() }
        fun nodes() = roots.flatMap { it.semanticsOwner.rootSemanticsNode.descendants().toList() }
        fun frame() {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), System.nanoTime())
        }
        suspend fun text(label: String): SemanticsNode {
            repeat(30) {
                frame()
                nodes().lastOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }?.let { return it }
                delay(16)
            }
            error("Missing label: $label")
        }
        fun click(node: SemanticsNode) = requireNotNull(node.config.getOrNull(SemanticsActions.OnClick)?.action).invoke()
        fun snapshot(filename: String) {
            surface.makeImageSnapshot().use { image ->
                image.encodeToData()?.use { File("build/$filename").writeBytes(it.bytes) }
            }
        }
        scene.setContent { PhoneTheme(runtime) { Box(Modifier.fillMaxSize().forestBackdrop()) {
            TreePlanScreen(runtime, compactLayout = true)
        } } }
        try {
            repeat(5) { frame(); delay(15) }
            val following = text("计算机网络").boundsInRoot.top
            runtime.treePlanSelection = plan to PlanNodeRef(PlanNodeKind.THEME, theme.value)
            frame()
            assertEquals(following, text("计算机网络").boundsInRoot.top)
            assertTrue(nodes().none { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "修改" } == true })
            snapshot("phone-tree-selection.png")
            for ((name, kind) in listOf("网络信息安全" to "主题", "整理笔记" to "行动")) {
                click(nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("$name，更多操作") == true })
                frame()
                click(text("修改"))
                frame()
                text("修改$kind")
                if (kind == "主题") {
                    repeat(16) { delay(16); frame() }
                    snapshot("phone-tree-edit.png")
                    click(nodes().first { it.config.getOrNull(SemanticsActions.OnClick)?.label == "更改位置" })
                    frame()
                    text("选择新位置")
                    click(text("计算机网络"))
                    click(text("使用此位置"))
                    frame()
                }
                val input = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
                requireNotNull(input.config.getOrNull(SemanticsActions.SetText)?.action).invoke(AnnotatedString(name + "（已改）"))
                frame()
                click(text("保存"))
                repeat(15) { delay(15); frame() }
            }
            val saved = requireNotNull(runtime.treePlanSnapshot)
            val edited = saved.themes.first { it.id == theme }
            assertEquals("网络信息安全（已改）", edited.title)
            assertEquals(destination, edited.parentId)
            assertEquals("整理笔记（已改）", saved.actions.first { it.id == action }.title)

            // 手机端 ⋯ 菜单里也能删除行动：先确认再删。
            click(nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("整理笔记（已改），更多操作") == true })
            frame()
            click(text("删除"))
            frame()
            text("删除这个行动？")
            click(text("确认删除"))
            repeat(15) { delay(15); frame() }
            val afterDelete = requireNotNull(runtime.treePlanSnapshot)
            assertTrue(afterDelete.actions.none { it.id == action })
        } finally {
            scene.close()
            surface.close()
            runtime.shutdown()
        }
    }

    @Test
    fun rendersTreePlanSkeleton() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统", "把进程、内存和调度吃透"))
            val theme = runtime.treePlanService.createTheme(planId, null, "进程与调度")
            val child = runtime.treePlanService.createTheme(planId, theme.id, "调度策略")
            runtime.treePlanService.createTheme(planId, null, "内存管理")
            runtime.treePlanService.createTheme(planId, null, "文件系统")
            runtime.treePlanService.createAction(planId, child.id, "读 CFS 调度器")
            runtime.treePlanService.createAction(planId, theme.id, "整理进程状态笔记")
            val done = runtime.treePlanService.createAction(planId, null, "画一张进程状态图")
            runtime.treePlanService.setActionDone(done.id, true)
            runtime.saveTreePlanDoc("# 目标\n\n- 理解进程状态与调度\n- 能独立解释 CFS 的基本思路\n\n## 验收\n\n- 画出一张状态图\n- 写一篇调度笔记")
            val milestone = requireNotNull(runtime.createTreeMilestone(planId, "能独立解释 CFS 调度"))
            runtime.setTreeMilestoneDone(milestone, true)
            runtime.createTreeMilestone(planId, "能把进程状态图讲清")
            runtime.addTreePlanWorkLog(
                planId,
                PlanNodeRef(PlanNodeKind.THEME, theme.id.value),
                50,
                TreeWorkSource.MANUAL,
                "补记：读完调度章节",
            )
            runtime.addTreePlanWorkLog(
                planId,
                PlanNodeRef(PlanNodeKind.ACTION, done.id.value),
                25,
                TreeWorkSource.MANUAL,
                "状态图草稿",
            )
            val archivedId = requireNotNull(runtime.createTreePlan("已归档的旧计划"))
            runtime.setTreePlanArchived(archivedId, true)
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN

            render(runtime, "build/ui-shot-plan-tree-skeleton.png")
            render(runtime, "build/ui-shot-plan-tree-details.png", height = 3200)
            assertTrue(runtime.treePlanSnapshot?.summary?.themeCount == 4, "测试数据没进快照")
            assertTrue(runtime.treePlanAll.size == 2, "应有一个进行中 + 一个归档计划")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersPlanRhythm(): Unit = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            val planId = requireNotNull(runtime.createTreePlan("英语", "把听力撑到能跟上一集播客"))
            val theme = runtime.treePlanService.createTheme(planId, null, "每日听力")
            runtime.treePlanService.createTheme(planId, null, "口语")
            runtime.treePlanService.createAction(planId, theme.id, "精听一集 Short Wave")
            runtime.treePlanService.createAction(planId, null, "跟读 10 分钟")
            val today = runtime.clock.today()
            // 用「投入记录」造历史：把时钟拨到那天记一笔，再拨回来。
            // 连续 12 天（从昨天往回），再往前留几段断档做纹理。
            for (offset in 1L..12L) {
                runtime.clock.setSimulatedDate(today.minusDays(offset))
                runtime.treePlanService.addWorkLog(planId, null, 20, TreeWorkSource.TIMER, "专注")
            }
            listOf(14L, 15L, 16L, 19L, 22L, 23L).forEach { offset ->
                runtime.clock.setSimulatedDate(today.minusDays(offset))
                runtime.treePlanService.addWorkLog(planId, null, 15, TreeWorkSource.MANUAL, "补记")
            }
            runtime.clock.setSimulatedDate(null)
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN

            render(runtime, "build/ui-shot-plan-rhythm.png")
            runtime.addTreePlanWorkLog(
                planId = planId,
                node = PlanNodeRef(PlanNodeKind.THEME, theme.id.value),
                minutes = 25,
                source = TreeWorkSource.MANUAL,
                note = "精听一集",
            )
            render(runtime, "build/ui-shot-plan-rhythm-done.png")
            assertTrue(runtime.treePlanSnapshot!!.workLogs.any {
                java.time.Instant.ofEpochMilli(it.loggedAt)
                    .atZone(runtime.clock.zone).toLocalDate() == today
            })
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun forestCalendarUsesAbsoluteFocusMinutes() = runBlocking {
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4),
            listOf(0, 1, 29, 30, 89, 90, 179, 180).map { Forest.heatLevel(it * 60_000L) })
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
            val today = runtime.clock.today()
            val days = (29L downTo 0L).map { offset ->
                val date = today.minusDays(offset)
                val ms = listOf(0L, 12L, 60L, 0L, 120L, 215L, 40L)[offset.toInt() % 7] * 60_000
                val session = dev.trellis.activity.FocusSession("x", "x", "复习", "", null,
                    listOf(dev.trellis.activity.FocusInterval(0L, ms)), ms)
                FocusDay(date, if (ms == 0L) emptyList() else listOf(FocusSlice(session, 0L, ms)))
            }
            var headerHeight = 0
            render(runtime, "build/forest-calendar.png", width = 720, height = 1450) {
                PhoneTheme(runtime) {
                    Column(Modifier.fillMaxSize().forestBackdrop().padding(16.dp)) {
                        Box(Modifier.onSizeChanged { headerHeight = it.height }) {
                            ActivityHeader(runtime, {}, ActivityMode.Range, {}, today, today, {},
                                days.first().date, today, {}, {}, {}, null, {})
                        }
                        Box(Modifier.padding(vertical = 12.dp)) {
                            ActivitySummary(days.sumOf { it.totalMs }, "累计专注", null, days.count { it.totalMs > 0 })
                        }
                        RangeFocusCard(days) {}
                    }
                }
            }
            assertTrue(headerHeight in 1..260, "360dp 宽度下活动标题和范围控制应在 130dp 内，实际 ${headerHeight / 2}dp")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersRunningTreeTimer() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统", "把进程、内存和调度吃透"))
            val theme = runtime.treePlanService.createTheme(planId, null, "进程与调度")
            runtime.treePlanService.createTheme(planId, theme.id, "调度策略")
            runtime.treePlanService.createAction(planId, theme.id, "读 CFS 调度器")
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN

            runtime.openTreeActionTimer(planId, PlanNodeRef(PlanNodeKind.THEME, theme.id.value), "进程与调度")
            runtime.hideTimerWindow()
            runtime.startTimer()
            runtime.timerTick(90)
            render(runtime, "build/ui-shot-plan-tree-timer.png")
            assertTrue(runtime.treeTimerTarget != null)
            runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
            render(runtime, "build/forest-running.png", width = 780, height = 1680) {
                PhoneApp(runtime, startTab = 1)
            }
            runtime.toggleTimerPause()
            render(runtime, "build/forest-paused.png", width = 780, height = 1680) {
                PhoneApp(runtime, startTab = 1)
            }
            runtime.stopTimerAndLog("渲染计时")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersDarkTreePlan(): Unit = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统", "把进程、内存和调度吃透"))
            val theme = runtime.treePlanService.createTheme(planId, null, "进程与调度")
            runtime.treePlanService.createTheme(planId, theme.id, "调度策略")
            runtime.treePlanService.createAction(planId, theme.id, "整理进程状态笔记")
            runtime.saveTreePlanDoc("# 目标\n\n- 理解进程状态与调度")
            runtime.createTreeMilestone(planId, "能独立解释 CFS 调度")
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN
            render(runtime, "build/ui-shot-plan-tree-dark.png", dark = true)
            assertNotNull(runtime.treePlanSnapshot)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersNarrowTreePlan(): Unit = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统"))
            runtime.treePlanService.createTheme(planId, null, "进程与调度")
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN
            render(runtime, "build/ui-shot-plan-tree-narrow.png", width = 2200)
            assertNotNull(runtime.treePlanSnapshot)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersEmptyTreePlan() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
        try {
            runtime.currentTab = TAB_PLAN
            render(runtime, "build/ui-shot-plan-tree-empty.png")
            assertTrue(runtime.treePlanSnapshot == null, "空库不该有快照")
        } finally {
            runtime.shutdown()
        }
    }
}
