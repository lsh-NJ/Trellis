package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * R4-E 运行时契约：计时兜底/术语/到点、重排计数、建议卡「调整中」、练习文案。
 *
 * 这一批大多是没有 GUI 也能测的纯逻辑，加上两个直接跑 [AppRuntime] 的交互用例
 *（计时入口兜底、建议卡协商草稿）。窗口是否可缩放、系统通知/提示音是否真的弹出来，
 * 属于「无真机无法验证」的部分，报告里单独列。
 */
class R4RuntimeTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-r4-runtime").toFile().apply { deleteOnExit() }

    // ------------------------------------------------------------------ B-09 计时入口兜底

    @Test
    fun anAlreadyStartedTimerIsKeptInsteadOfReset() {
        // 没有计时 / 没开始过：正常开新的。
        assertEquals(TimerOpenVerdict.Fresh, timerOpenVerdict(false, false, attached = true))
        assertEquals(TimerOpenVerdict.Fresh, timerOpenVerdict(true, false, attached = true))
        // 已经开始的「有主的」计时（挂在任务/计划节点上，含暂停、到点没记入）：只亮窗，不重置。
        assertEquals(TimerOpenVerdict.KeepExisting, timerOpenVerdict(true, true, attached = true))
        // 通用计时（插件动作开的）没有落账目标，保持旧的重开行为。
        assertEquals(TimerOpenVerdict.Fresh, timerOpenVerdict(true, true, attached = false))
    }

    @Test
    fun openingAnotherTaskWhileTheTimerRunsKeepsTheOldOne() = runTest {
        val runtime = AppRuntime.create(tempHome())
        runtime.addTask("第 1 章 计算机组成")
        runtime.addTask("第 2 章 操作系统")
        val first = runtime.tasks.first { it.title == "第 1 章 计算机组成" }
        val second = runtime.tasks.first { it.title == "第 2 章 操作系统" }

        runtime.openTimer(first)
        runtime.startTimer()
        runtime.timerTick(5)
        assertEquals(5, runtime.timerElapsedSeconds)

        // 第二波虽然禁了按钮，但运行时入口还有（任务行 ⏱ / 计划节点 / 插件动作）：
        // 以前这里会 endNodeSession + 清零，上一段计时静默消失。
        runtime.openTimer(second)
        assertEquals("第 1 章 计算机组成", runtime.timerTaskTitle, "上一段计时被换掉了")
        assertEquals(5, runtime.timerElapsedSeconds, "上一段计时被重置了")
        assertTrue(runtime.timerRunning, "上一段计时被暂停了")
        assertTrue(
            runtime.planMessage?.contains("计时窗还在计") == true,
            "运行时拦下入口时应当告诉用户原因，实际：" + runtime.planMessage,
        )
        runtime.closeTimer()
        runtime.shutdown()
    }

    // ------------------------------------------------------------------ C-24 / C-25 计时语义与到点

    @Test
    fun timerTermsAndLimitsAreShared() {
        // 起步分钟数与加时共用同一个 180 分钟上限。
        assertEquals(30 * 60, extendedTimerSeconds(25 * 60, 5))
        assertEquals(TIMER_MAX_MINUTES * 60, extendedTimerSeconds(175 * 60, 5))
        assertEquals(TIMER_MAX_MINUTES * 60, extendedTimerSeconds(TIMER_MAX_MINUTES * 60, 55))
        // 负数/0 不缩短总时长。
        assertEquals(25 * 60, extendedTimerSeconds(25 * 60, 0))
        assertEquals(25 * 60, extendedTimerSeconds(25 * 60, -5))
        assertEquals(TIMER_MAX_MINUTES, clampTimerMinutes(999))
    }

    @Test
    fun finishingACountdownSendsTheDesktopNotice() = runTest {
        val runtime = AppRuntime.create(tempHome())
        val notices = mutableListOf<Pair<String, String>>()
        runtime.notifier = Notifier { title, body -> notices += title to body }

        runtime.addTask("第 1 章 计算机组成")
        runtime.openTimer(runtime.tasks.first())
        runtime.chooseTimerMode(FocusMode.Countdown)
        runtime.startTimer()
        // C-25 审查 P2：通知只在失焦时发（前台有窗口内提示+提示音）；测试要模拟失焦。
        runtime.onWindowLostFocus()
        runtime.timerTick(runtime.timerTotalSeconds)

        assertTrue(runtime.timerFinished)
        assertFalse(runtime.timerRunning)
        assertEquals(1, notices.size, "到点应当发一条系统通知（C-25）")
        assertTrue(notices.first().first.contains("时间到"), "通知标题：" + notices.first().first)
        assertTrue(
            notices.first().second.contains("第 1 章 计算机组成"),
            "通知正文要带这次计时叫什么：" + notices.first().second,
        )
        runtime.closeTimer()
        runtime.shutdown()
    }

    @Test
    fun finishNoticeSaysWhatHappensNext() {
        val task = timerFinishedNotice("第 1 章", onPlanNode = false)
        assertTrue(task.first.contains("时间到"))
        assertTrue(task.second.contains("第 1 章"))
        // 计划节点到点后是「去勾/重排」，不是「记分钟」。
        assertTrue(timerFinishedNotice("单元 A", onPlanNode = true).second.contains("计划页"))
        assertTrue(timerFinishedNotice("", onPlanNode = false).second.contains("这次计时"))
    }

    // ------------------------------------------------------------------ C-29 重排计数

    @Test
    fun rearrangeCountIncludesThePendingPool() {
        assertEquals(0, planRearrangeTotalCount(0, 0, 0))
        assertEquals(6, planRearrangeTotalCount(2, 1, 3), "待安排池也摆在抽屉里，必须计数")
        // 防御性：负数（数据坏）按 0 算，不出现「重排 · -1」。
        assertEquals(2, planRearrangeTotalCount(-1, 0, 2))
    }

    // ------------------------------------------------------------------ E-25 建议卡「调整中」

    @Test
    fun negotiatingAProposalBringsItsTitleAndMarksTheCard() = runTest {
        val runtime = AppRuntime.create(tempHome())
        val proposal = StewardProposal(
            id = "proposal-1",
            title = "把周二的两节挪到周四",
            detail = "周二是空的，周四还欠两节。",
            changes = emptyList(),
        )
        runtime.chat += ChatLine(1, ChatRole.Assistant, "管家建议", 0, proposal = proposal)

        runtime.negotiateStewardProposal(1)
        assertTrue(1L in runtime.adjustingProposalLineIds, "点过之后卡片应当进入「调整中」")
        val draft = runtime.pendingChatPrompt.orEmpty()
        assertTrue(draft.contains("把周二的两节挪到周四"), "草稿要带建议标题（不再是无上下文的一句），实际：$draft")

        // 再点一次不重复写入（卡片已经不在可点状态）。
        runtime.negotiateStewardProposal(1)
        assertEquals(1, runtime.adjustingProposalLineIds.size)

        // 「先这样」之后回到终态集合，不再显示「调整中」。
        runtime.dismissStewardProposal(1)
        assertFalse(1L in runtime.adjustingProposalLineIds)
        assertEquals(ProposalState.Dismissed, runtime.chat.first { it.id == 1L }.proposalState)
        runtime.shutdown()
    }

    // ------------------------------------------------------------------ E-28 工具详情

    @Test
    fun longToolDetailIsFolded() {
        assertFalse(toolDetailIsLong("{}"))
        assertFalse(toolDetailIsLong("短结果"))
        assertTrue(toolDetailIsLong("x".repeat(401)), "超长文本应当折叠")
        assertTrue(toolDetailIsLong((1..8).joinToString("\n") { "第 $it 行" }), "超过 6 行应当折叠")
        assertEquals(6, TOOL_DETAIL_PREVIEW_LINES)
    }

    // ------------------------------------------------------------------ E-34 练习页文案

    @Test
    fun practiceSourceNeverLeaksAFilePath() {
        assertEquals("来源：题库", practiceSourceLabel(null))
        assertEquals("来源：题库 · 第 12 页", practiceSourceLabel(12))
        // 这个 helper 的入参已经不含路径；旧实现是直接拼 `exercise.sourcePath`，
        // 外部题库那版会把 /Users/… 印上屏。
        assertFalse(practiceSourceLabel(3).contains("/"))
    }

    // ------------------------------------------------------------------ 文案/结构契约（没有类型可断言的部分）

    private fun source(name: String): String =
        File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop", name).readText()

    private fun mainSource(): String =
        File("src/jvmMain/kotlin/dev/trellis/app/desktop/Main.kt").readText()

    @Test
    fun theOldJargonAndDuplicatePracticeParagraphAreGone() {
        val chat = source("ChatScreen.kt")
        assertFalse(chat.contains("\"宿主提示\""), "E-28：「宿主提示」应改成「系统提示」")
        assertTrue(chat.contains("系统提示"))
        // E-35：正文不再整段重复卡里的说明。
        assertFalse(chat.contains("现在练一道吗"))
        assertTrue(chat.contains("看看今天该学什么"), "F-33：首启示例应落在学习主线")
        assertFalse(chat.contains("现在装了哪些插件"))
    }

    @Test
    fun timerWindowCanBeResizedAndClosedWithConfirmation() {
        val main = mainSource()
        // C-23：不再固定 380×400 不可缩放。
        assertTrue(main.contains("resizable = true"))
        assertTrue(main.contains("minimumSize"))
        // C-25：提示音在运行时「到点那一次」发（HostPlatform.beep），窗口层不再持有 beep 状态
        // ——否则关窗重开会重复响（审查 P2）。
        assertFalse(main.contains("getDefaultToolkit().beep()"))
        assertTrue(source("AppRuntime.kt").contains("HostPlatform.beep()"))
        // F-32：AI 回答/计时进行中关窗先确认。
        assertTrue(main.contains("还有工作在进行"))
        // F-30：关于对话框给出可复制/可打开的版本与数据目录，不做假的「检查更新」。
        assertTrue(main.contains("复制版本"))
        assertTrue(main.contains("打开数据目录"))
        assertFalse(main.contains("label = \"检查更新\""), "F-30：没有更新后端，不做假的「检查更新」按钮")
    }

    @Test
    fun timerWindowShipsTheReworkedControls() {
        val timer = source("FocusTimer.kt")
        // C-23：控件换行（预设不再和 −/数字/+ 挤一行）。
        assertTrue(timer.contains("FlowRow"))
        // C-24：术语统一为「倒计时」，不再在窗口里写「番茄钟」。
        assertFalse(timer.contains("\"番茄钟"))
        // E-29 的选中在 MarkdownText 里；这里确认计时窗没有被顺手改坏。
        assertNotNull(timer.indexOf("formatClock(shown)").takeIf { it >= 0 })
    }

    @Test
    fun timerWindowMinimumSizeIsConvertedToPhysicalPixels() {
        // C-23 审查 P2：AWT minimumSize 是物理像素，Retina 2x 下不能还是 360dp 的数值。
        assertEquals(360 to 340, timerWindowMinimumPixels(1.0))
        assertEquals(720 to 680, timerWindowMinimumPixels(2.0))
        // 坏缩放兜底：不要出现 0/负数。
        assertEquals(180 to 170, timerWindowMinimumPixels(0.0))
        assertEquals(1440 to 1360, timerWindowMinimumPixels(99.0))
    }

    @Test
    fun cancellingTheDirectoryPickerNeverReturnsTheLastBrowsedFolder() {
        // F-21 审查 P1：macOS 取消时 directory 非空、file 为 null。
        val browsed = Files.createTempDirectory("trellis-pick").toFile()
        assertNull(resolveChosenDirectory(browsed.absolutePath, null))
        assertNull(resolveChosenDirectory(browsed.absolutePath, ""))
        assertNull(resolveChosenDirectory(null, "x"))
        // 真选中一个目录时才返回它。
        assertEquals(browsed, resolveChosenDirectory(browsed.parent, browsed.name))
        // 选中的是文件不是目录：拒绝。
        val file = File(browsed, "a.txt").apply { writeText("x") }
        assertNull(resolveChosenDirectory(browsed.absolutePath, "a.txt"))
        file.delete()
    }

}
