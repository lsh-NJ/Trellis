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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.trellis.app.mobile.PhoneApp
import dev.trellis.app.mobile.dueDateActionLabel
import dev.trellis.app.mobile.dueDateWithWeekday
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface

/**
 * 手机今日页的日期分配与待办专注记录：整条路都在真实 Compose 场景里点一遍。
 *
 * 预览截图只能证明单帧排版，真正会丢的是状态接线：改期后有没有回到详情、
 * 补记保存后 spentMinutes / focus_session 是否同时更新、点记录能不能进修改弹窗。
 * 文案一律从 runtime 的「今天」推导，不在测试里写死某一天。
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class PhoneTodoDateFlowTest {
    private fun tempHome(): File = Files.createTempDirectory("trellis-phone-todo-flow").toFile().apply { deleteOnExit() }

    @Test
    fun datePickerAndFocusRecordEditorFlowThroughSharedUi() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = "light"))
        val today = runtime.clock.today()
        val tomorrow = today.plusDays(1)
        runtime.addTask("整理错题本：传输层三道题", dueAt = endOfDayMs(today))
        runtime.addTask("背 50 个网络术语")
        runtime.refresh()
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
        fun shot(name: String) {
            val out = File("build/ui-shot-phone-todo-$name.png")
            out.parentFile?.mkdirs()
            out.writeBytes(surface.makeImageSnapshot().use { it.encodeToData()!!.bytes })
        }
        fun hasText(label: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }
        fun clickNode(n: SemanticsNode) { requireNotNull(n.config.getOrNull(SemanticsActions.OnClick)?.action).invoke() }
        fun findClick(label: String): SemanticsNode? = nodes().lastOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true && n.config.getOrNull(SemanticsActions.OnClick) != null
        }
        suspend fun waitClick(label: String): SemanticsNode {
            repeat(100) { frame(); delay(20); findClick(label)?.let { return it } }
            error("no clickable text: $label; texts=" + nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text } ?: emptyList() }.take(80))
        }
        scene.setContent { PhoneApp(runtime, startTab = 0) }
        try {
            repeat(10) { frame(); delay(20) }
            shot("today")
            // 快速添加：日期入口默认今天；先改成明天，再写入一条任务，核对 dueAt。
            clickNode(waitClick(dueDateWithWeekday(today, today)))
            repeat(30) { frame(); delay(20) }
            assertTrue(hasText("排到哪天"), "输入框下面的日期入口应打开同一个日期弹层")
            clickNode(waitClick("明天"))
            repeat(20) { frame(); delay(20) }
            clickNode(waitClick(dueDateActionLabel(tomorrow, today)))
            repeat(30) { frame(); delay(20) }
            assertTrue(hasText(dueDateWithWeekday(tomorrow, today)), "选完后日期入口应显示明天")
            val input = nodes().firstOrNull { it.config.getOrNull(SemanticsActions.SetText) != null }
                ?: error("找不到待办输入框")
            requireNotNull(input.config.getOrNull(SemanticsActions.SetText)?.action)
                .invoke(AnnotatedString("明日交小结"))
            frame()
            val addButton = nodes().lastOrNull { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null &&
                    (n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.contains("加入") } == true ||
                        n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "+" } == true)
            }
            clickNode(requireNotNull(addButton) { "找不到加入按钮" })
            var added = 0
            while (runtime.tasks.none { it.title == "明日交小结" } && added < 120) { frame(); delay(20); added++ }
            val addedTask = runtime.tasks.single { it.title == "明日交小结" }
            assertEquals(tomorrow, Instant.ofEpochMilli(addedTask.dueAt!!).atZone(runtime.clock.zone).toLocalDate())
            frame()
            shot("added-tomorrow")

            clickNode(waitClick("整理错题本：传输层三道题"))
            repeat(30) { frame(); delay(20) }
            shot("detail")
            assertTrue(hasText("专注记录"), "详情应显示专注记录区")
            assertTrue(hasText("日期"), "详情应显示日期区")
            assertTrue(hasText("＋ 补记"), "详情应提供补记入口")
            clickNode(waitClick(dueDateWithWeekday(today, today)))
            repeat(30) { frame(); delay(20) }
            shot("picker")
            assertTrue(hasText("排到哪天"), "点日期入口应打开排到哪天弹层")

            clickNode(waitClick("明天"))
            repeat(20) { frame(); delay(20) }
            shot("picked-tomorrow")
            clickNode(waitClick(dueDateActionLabel(tomorrow, today)))
            repeat(30) { frame(); delay(20) }
            val taskAfter = runtime.tasks.first { it.title.startsWith("整理错题本") }
            val dueDay = Instant.ofEpochMilli(taskAfter.dueAt!!).atZone(runtime.clock.zone).toLocalDate()
            assertEquals(tomorrow, dueDay, "确认应把待办排到明天")
            assertTrue(hasText("专注记录"), "改期后应回到同一个任务详情")
            assertTrue(hasText(dueDateWithWeekday(tomorrow, today)), "详情的日期行应显示新日期")
            shot("rescheduled")

            clickNode(waitClick("＋ 补记"))
            repeat(30) { frame(); delay(20) }
            shot("focus-editor")
            assertTrue(hasText("补记专注"), "补记应复用活动页的专注记录弹窗")
            // 刚过零点时默认的 30 分钟会不足 1 分钟、保存会被校验拦住；那种时段不跑后半段。
            val dayStart = today.atStartOfDay(runtime.clock.zone).toInstant().toEpochMilli()
            if (runtime.clock.nowMs() - dayStart < 2 * 60_000) return@runBlocking
            clickNode(waitClick("保存"))
            var tries = 0
            while (runtime.tasks.first { it.title.startsWith("整理错题本") }.spentMinutes == 0 && tries < 120) {
                frame(); delay(30); tries++
            }
            val updated = runtime.tasks.first { it.title.startsWith("整理错题本") }
            assertTrue(updated.spentMinutes > 0, "保存专注记录后应同时记入待办的已投入分钟")
            val record = runtime.focusSessions(runtime.clock.today(), runtime.clock.today())
                .single { it.taskRef == "task:" + updated.id.value }
            assertEquals(updated.spentMinutes, record.focusMinutes(), "待办投入与专注记录必须是同一笔分钟数")
            repeat(30) { frame(); delay(20) }
            shot("record-saved")
            val duration = focusDuration(record.focusDurationMs())
            assertTrue(hasText(duration), "详情应列出刚补记的时长 $duration")
            val recordNode = nodes().lastOrNull { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.Text)
                    ?.any { it.text.contains("月") && it.text.contains("–") } == true
            }
            clickNode(requireNotNull(recordNode) { "应有可点击的待办专注记录行" })
            repeat(30) { frame(); delay(20) }
            shot("edit-dialog")
            assertTrue(hasText("修改专注记录"), "点待办里的记录应打开同一个修改专注记录弹窗")
            clickNode(waitClick("取消"))
            repeat(20) { frame(); delay(20) }
            clickNode(waitClick("开始计时"))
            repeat(30) { frame(); delay(20) }
            assertTrue(runtime.timerVisible, "待办开始计时也应显示底部计时气泡")
            assertTrue(runtime.timerRunning, "待办计时应当正在运行")
            val timerTexts = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text } ?: emptyList() }
            assertTrue(timerTexts.any { Regex("^\\d{1,2}:\\d{2}$").matches(it) }, "底部计时气泡应显示计时读数：$timerTexts")
            shot("todo-timer-bar")
        } finally {
            scene.close(); surface.close(); runtime.shutdown();
        }
    }
}