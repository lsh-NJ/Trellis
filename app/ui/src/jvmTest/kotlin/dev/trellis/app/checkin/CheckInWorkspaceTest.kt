package dev.trellis.app.checkin

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformRootForTest
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import org.jetbrains.skia.Surface
import androidx.compose.ui.unit.Density
import dev.trellis.app.desktop.*
import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.*
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalComposeUiApi::class)
class CheckInWorkspaceTest {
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

    @Test fun editScheduleBackfillUndoAndRestore() = runBlocking {
        host { app ->
            val m = app.checkIns
            val now = m.stamp
            assertTrue(m.save(null, Create("阅读", "2026-12-01"), now))
            assertTrue(m.save(null, Create("英语听力", now), now))
            fun first() = m.active.first()
            assertTrue(m.save(first(), Edit(name = "每日阅读"), now))
            assertTrue(m.save(first(), Schedule(setOf(1, 3, 5)), now))
            assertEquals(setOf(1, 3, 5), first().nextWeekdays)
            suspend fun yesterday() = m.month(first().id, YearMonth.from(end))!![25]
            assertTrue(m.save(first(), historyAction(first(), yesterday())!!, now))
            assertTrue(yesterday().backfilled)
            assertTrue(m.save(first(), historyAction(first(), first().today)!!, now))
            assertEquals(2, first().streak)
            assertTrue(m.save(first(), historyAction(first(), yesterday())!!, now))
            assertEquals(1, first().total)
            assertTrue(m.save(first(), Lifecycle(Transition.ARCHIVE), now))
            assertNull(historyAction(m.archived.single(), yesterday()))
            assertTrue(m.save(m.archived.single(), Lifecycle(Transition.REOPEN), now))
            assertEquals("2026-12-28", first().periodStart)
            assertTrue(m.save(first(), Move(null), now))
        }
        host(tree = false) { app ->
            val m = app.checkIns
            assertEquals(listOf("英语听力", "每日阅读"), m.active.map { it.settings.name })
            assertEquals(1, m.active.last().total)
            assertTrue(m.archived.isEmpty())
        }
    }

    @Test fun continuousAndDayBoundary() = runBlocking {
        host { app ->
            val m = app.checkIns
            val stamp = m.stamp
            assertTrue(m.save(null, Create("戒糖", "2026-12-24", CheckInMode.CONTINUOUS), stamp))
            fun card() = m.active.single()
            assertEquals(4, card().total)
            assertTrue(m.save(card(), Confirm(stamp), stamp))
            assertTrue(m.save(card(), historyAction(card(), card().today)!!, stamp))
            assertEquals(4, card().total)
            assertTrue(m.save(card(), Lifecycle(Transition.INTERRUPT), stamp))
            assertEquals(3, card().total)
            app.clock.setSimulatedDate(end.plusDays(1))
            assertFalse(m.save(card(), Lifecycle(Transition.RESTART), stamp))
            assertTrue(m.save(card(), Lifecycle(Transition.RESTART), m.stamp))
            assertEquals(1, card().streak)
            assertEquals(4, card().total)
        }
    }

    @Test fun renderWallInDesktopShell() = runBlocking {
        host { app ->
            val m = app.checkIns
            app.currentTab = TAB_PLAN
            m.visible = true
            fun shot(name: String, w: Int, h: Int) {
                val scene = ImageComposeScene(width = w, height = h, density = Density(1f)) {
                    AppTheme(app.uiPrefs, app.themeScheme(false), chrome = app.chromeStyle(), extra = app.extraColors(false)) {
                        AppScreen(app)
                    }
                }
                try {
                    scene.render().use { image ->
                        image.encodeToData()!!.use { File("build/check-in-$name.png").writeBytes(it.bytes) }
                    }
                } finally { scene.close() }
            }
            shot("empty", 1100, 700)
            sampleCards().take(8).forEachIndexed { i, item ->
                if (i == 4) {
                    assertTrue(m.save(null, item.settings.copy(mode = CheckInMode.CONTINUOUS,
                        start = end.minusDays(item.streak.toLong() - 1).toString()), m.stamp))
                } else {
                    var date = LocalDate.parse(item.settings.start)
                    app.clock.setSimulatedDate(date)
                    assertTrue(m.save(null, item.settings, date.toString()))
                    item.heatmap.dropLast(1).forEach { day ->
                        if (day.state == DayState.DONE) {
                            date = LocalDate.parse(day.date)
                            app.clock.setSimulatedDate(date)
                            assertTrue(m.save(m.active.last(), Confirm(day.date), day.date))
                        }
                    }
                    app.clock.setSimulatedDate(end)
                    m.refresh()
                }
                if (i < 6) assertTrue(m.save(m.active.last(), Confirm(m.stamp), m.stamp))
            }
            shot("wall", 1300, 1030)
            shot("compact", 650, 720)
        }
    }

    @Test fun dragInThirtyCardWallAndReopen() = runBlocking {
        host { app ->
            val model = app.checkIns
            repeat(30) { assertTrue(model.save(null, Create("卡片$it", model.stamp), model.stamp)) }
            var move: Pair<CheckInCard, String?>? = null
            val scene = ImageComposeScene(width = 810, height = 500, density = Density(1f)) {
                AppTheme(app.uiPrefs) {
                    CheckInWall(model.active, rememberLazyGridState(), true,
                        { fail("排序时打开了卡片") }, { fail("排序时触发了打卡") },
                        { card, before -> move = card to before })
                }
            }
            try {
                fun send(type: PointerEventType, x: Float) {
                    scene.sendPointerEvent(type, Offset(x, 100f), type = PointerType.Touch)
                    scene.render().close()
                }
                scene.render().close()
                send(PointerEventType.Press, 110f)
                send(PointerEventType.Move, 150f)
                send(PointerEventType.Move, 520f)
                send(PointerEventType.Release, 520f)
                val (card, before) = assertNotNull(move)
                assertEquals(model.active[2].id, before)
                assertTrue(model.save(card, Move(before), model.stamp))
            } finally { scene.close() }
        }
        host { app ->
            val order = listOf(1, 0) + (2..29)
            assertEquals(order.map { "卡片$it" }, app.checkIns.active.map { it.settings.name })
        }
    }

    @Test fun createAndOpenHistoryThroughUi() = exerciseDesktop(false)
    @Test fun switchAndReturnToScrolledWall() = exerciseDesktop(true)

    @OptIn(InternalComposeUiApi::class)
    private fun exerciseDesktop(many: Boolean) = runBlocking {
        val size = if (many) IntSize(1340, 780) else IntSize(800, 850)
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
            suspend fun find(label: String): SemanticsNode {
                repeat(60) {
                    frame()
                    roots.flatMap { it.semanticsOwner.rootSemanticsNode.walk().toList() }.lastOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                    }?.let { return it }
                    delay(16)
                }
                error("找不到 $label")
            }
            suspend fun click(label: String) {
                val action = find(label).config.getOrNull(SemanticsActions.OnClick)
                assertTrue(action?.action?.invoke() == true, label)
            }
            fun shot(name: String) = surface.makeImageSnapshot().use { image ->
                image.encodeToData()!!.use { File("build/check-in-$name.png").writeBytes(it.bytes) }
            }
            try {
                app.currentTab = TAB_PLAN
                if (many) {
                    val examples = sampleCards()
                    repeat(30) { i ->
                        val item = examples[i % examples.size].settings
                        val cmd = item.copy(name = item.name + " " + (i + 1), mode = CheckInMode.CONTINUOUS,
                            start = end.minusDays(i.toLong()).toString())
                        assertTrue(app.checkIns.save(null, cmd, app.checkIns.stamp))
                    }
                }
                scene.setContent {
                    AppTheme(app.uiPrefs, app.themeScheme(false), chrome = app.chromeStyle(), extra = app.extraColors(false)) {
                        AppScreen(app)
                    }
                }
                click("打卡")
                suspend fun settle() { repeat(20) { delay(30); frame() } }
                if (many) {
                    settle()
                    val scroll = roots.flatMap { it.semanticsOwner.rootSemanticsNode.walk().toList() }
                        .firstNotNullOf { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action }
                    assertTrue(scroll(18))
                    settle()
                    val name = "英语听力 20"
                    val y = find(name).boundsInRoot.top
                    click(name)
                    frame()
                    repeat(4) { delay(32); frame() }
                    shot("detail-transition")
                    settle()
                    find("20 / 30")
                    find("本月 20 天    最长连续 20 天")
                    shot("detail")
                    click("26")
                    find("2026-12-26  已达成")
                    click("下一张 ›")
                    settle()
                    find("21 / 30")
                    find("本月 21 天    最长连续 21 天")
                    find("选择日期查看记录。带点为补签，✓ 为主动确认。")
                    click("翻面")
                    settle()
                    find("返回正面")
                    shot("detail-back")
                    click("返回正面")
                    settle()
                    click("每日阅读 19")
                    settle()
                    find("19 / 30")
                    click("‹ 返回收藏墙")
                    settle()
                    assertEquals(y, find(name).boundsInRoot.top, 1f)
                    return@host
                }
                click("创建第一张卡片")
                find("创建打卡")
                val fields = roots.flatMap { it.semanticsOwner.rootSemanticsNode.walk().toList() }
                    .mapNotNull { it.config.getOrNull(SemanticsActions.SetText)?.action }
                assertTrue(fields[fields.size - 3](AnnotatedString("每日写作")))
                assertTrue(fields.last()(AnnotatedString("2026-12-26")))
                repeat(6) { delay(30); frame() }
                shot("form")
                click("创建打卡")
                click("每日写作")
                settle()
                click("历史记录")
                click("27")
                click("确认今天")
                find("撤销打卡")
                shot("history")
                assertEquals(1, app.checkIns.active.single().total)
                click("撤销打卡")
                find("确认今天")
                assertEquals(0, app.checkIns.active.single().total)
                click("26")
                click("确认补签")
                find("撤销打卡")
                assertEquals(1, app.checkIns.active.single().total)
                assertTrue(app.checkIns.active.single().heatmap.last { it.date == "2026-12-26" }.backfilled)
            } finally { scene.close(); surface.close() }
        }
    }
}
