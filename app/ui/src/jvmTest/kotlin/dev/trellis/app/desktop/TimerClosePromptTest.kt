package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * C-02 关窗确认的两条回归：
 *
 * 1. P1：「继续计时」以前只关掉确认卡片，不恢复计时器的运行态 —— `requestCloseTimer`
 *    先把 `timerRunning` 置成了 false，`cancelTimerClose` 没有还原，用户以为按钮没生效；
 * 2. P0：计划节点的 session 一旦 `endSession` 就会计入实际投入（还可能触发自动完成），
 *    所以「不记入」对计划节点是假丢弃。后端没有标记丢弃/删除 session 的命令，
 *    界面因此不提供这条路，运行时也挡住误调用。
 */
class TimerClosePromptTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-timer-close-test").toFile().apply { deleteOnExit() }

    @Test
    fun planNodesDoNotOfferDiscard() {
        val plan = timerCloseChoices(onPlanNode = true)
        assertFalse(plan.canDiscard, "计划节点不能提供「不记入」：结束 session 就会计入投入")
        assertTrue(plan.discardBlockedReason?.contains("不能丢弃") == true, plan.discardBlockedReason.orEmpty())

        val task = timerCloseChoices(onPlanNode = false)
        assertTrue(task.canDiscard, "待办任务记的是分钟数，丢弃是真的丢弃")
        assertNull(task.discardBlockedReason)
    }

    @Test
    fun continueTimingResumesTheTimerWhenItWasRunning() = runTest {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.addTask("写周报")
            runtime.openTimer(runtime.tasks.single())
            runtime.startTimer()
            runtime.timerTick(seconds = 60)
            assertTrue(runtime.timerRunning, "开始后应在跑")

            runtime.requestCloseTimer()
            assertTrue(runtime.timerClosePromptVisible)
            assertFalse(runtime.timerRunning, "弹确认时先暂停，秒表不能在弹窗后面继续走")

            runtime.cancelTimerClose()
            assertFalse(runtime.timerClosePromptVisible)
            assertTrue(runtime.timerRunning, "点「继续计时」要真的接着跑，不是只把弹窗收掉")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun continueTimingKeepsTheTimerPausedWhenItWasPaused() = runTest {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.addTask("背单词")
            runtime.openTimer(runtime.tasks.single())
            runtime.startTimer()
            runtime.timerTick(seconds = 30)
            runtime.toggleTimerPause()
            assertFalse(runtime.timerRunning)

            runtime.requestCloseTimer()
            assertTrue(runtime.timerClosePromptVisible)
            runtime.cancelTimerClose()
            assertFalse(runtime.timerRunning, "本来就是暂停态：恢复后不能自己跑起来")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun discardingAPlanNodeTimerIsRefusedBecauseTheSessionWouldStillCount() = runTest {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.openOccurrenceTimer("pln_test", "occ_test", "测试节点")
            runtime.startTimer()
            runtime.timerTick(seconds = 120)

            runtime.requestCloseTimer()
            assertTrue(runtime.timerClosePromptVisible)

            // 防御路径：即使有人（旧界面/脚本）调到丢弃，也不能结束 session 关窗。
            runtime.confirmCloseTimerDiscard()
            assertTrue(runtime.timerClosePromptVisible, "计划节点不能丢弃：确认卡片必须留在原地")
            assertTrue(runtime.timerVisible, "窗口不能被关掉")
            assertTrue(
                runtime.planMessage.orEmpty().contains("不能丢弃"),
                "要告诉用户为什么只能记入或继续计时：" + runtime.planMessage,
            )
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun closingWithoutAnyElapsedTimeClosesDirectly() = runTest {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.addTask("空计时")
            runtime.openTimer(runtime.tasks.single())
            runtime.startTimer()
            // 没到一秒：没东西可记，直接关，不打扰用户。
            runtime.requestCloseTimer()
            assertFalse(runtime.timerClosePromptVisible)
            assertFalse(runtime.timerVisible)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun loggedMinutesStillRoundUp() {
        assertEquals(0, minutesToLog(0))
        assertEquals(0, minutesToLog(1))
        assertEquals(0, minutesToLog(59))
    }

    @Test
    fun foregroundRefreshCatchesUpAndSkipsExplicitlyPausedTime() = runTest {
        val runtime = AppRuntime.create(tempHome())
        var realtimeMs = 10_000L
        runtime.focusElapsedRealtimeMs = { realtimeMs }
        try {
            runtime.addTask("正计时")
            runtime.openTimer(runtime.tasks.single())
            runtime.chooseTimerMode(FocusMode.Stopwatch)
            runtime.startTimer()

            realtimeMs += 90_500
            runtime.onWindowFocused()
            runtime.timerTick()
            assertEquals(90, runtime.timerElapsedSeconds)
            realtimeMs += 500
            runtime.toggleTimerPause()
            assertEquals(91, runtime.timerElapsedSeconds)

            realtimeMs += 600_000
            runtime.onWindowFocused()
            assertEquals(91, runtime.timerElapsedSeconds)
            runtime.toggleTimerPause()
            realtimeMs += 30_000
            runtime.stopTimerAndLog()
            assertEquals(121, runtime.timerElapsedSeconds)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun countdownRecoveredAfterSleepClosesFocusAtDeadline() = runTest {
        val runtime = AppRuntime.create(tempHome())
        var realtimeMs = 10_000L
        runtime.focusElapsedRealtimeMs = { realtimeMs }
        try {
            runtime.addTask("倒计时")
            runtime.openTimer(runtime.tasks.single())
            runtime.chooseTimerMode(FocusMode.Countdown)
            runtime.chooseTimerMinutes(5)
            runtime.startTimer()

            realtimeMs += 420_750
            runtime.onWindowFocused()
            runtime.timerTick()
            assertTrue(runtime.timerFinished)
            assertFalse(runtime.timerRunning)
            assertEquals(300, runtime.timerElapsedSeconds)
            val interval = checkNotNull(runtime.activeFocus).intervals.single()
            assertEquals(interval.fromMs + 300_000, interval.toMs)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun todoTimerDefaultsToStopwatchWithoutCountdownTotal() = runTest {
        val runtime = AppRuntime.create(tempHome())
        try {
            runtime.addTask("待办正计时")
            runtime.openTimer(runtime.tasks.single())
            assertEquals(FocusMode.Stopwatch, runtime.timerMode)
            runtime.startTimer()
            assertEquals(0, runtime.timerTotalSeconds, "正计时不该预置倒计时总时长")
            runtime.timerTick(seconds = 120)
            assertEquals(120, runtime.timerElapsedSeconds)
            assertFalse(runtime.timerFinished, "正计时不会在等时点自动结束")
        } finally {
            runtime.shutdown()
        }
    }
}
