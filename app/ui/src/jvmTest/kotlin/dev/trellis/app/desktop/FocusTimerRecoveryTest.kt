package dev.trellis.app.desktop

import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSessionStore
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class FocusTimerRecoveryTest {
    private fun tempHome(): File = Files.createTempDirectory("trellis-focus-restore").toFile()

    private suspend fun runtime(home: File, time: () -> Long, boot: Int = 1): AppRuntime =
        AppRuntime.create(home, planTreeEnabled = true).also {
            it.focusElapsedRealtimeMs = time
            it.focusBootCount = { boot }
            it.restoreFocusTimer()
        }

    private fun store(home: File) = FocusSessionStore(
        File(home, "activity/activity.db"), File(home, "plans/plan.db"),
    )

    @Test
    fun onlyActiveTimeCountsTowardTheFirstMinute() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val app = runtime(home, { uptime })
        try {
            app.addTask("专注")
            for (seconds in listOf(59, 60)) {
                app.openTimer(app.tasks.single())
                app.chooseTimerMode(FocusMode.Stopwatch)
                app.startTimer()
                uptime += 30_000
                app.toggleTimerPause()
                uptime += 120_000
                app.toggleTimerPause()
                uptime += (seconds - 30) * 1000L
                app.stopTimerAndLog()
                assertNull(app.activeFocus)
                assertFalse(app.timerVisible)
                val expected = if (seconds == 60) 1 else 0
                assertEquals(expected, app.planService.task(app.tasks.single().id)?.spentMinutes)
                store(home).use {
                    assertEquals(expected, it.sessions(0, Long.MAX_VALUE).size)
                    assertNull(it.takeOpenTimer())
                }
            }
        } finally {
            app.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun stopwatchNotificationUsesStableAnchorAndReopensOnlyItsOwnSession() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val app = runtime(home, { uptime })
        try {
            app.addTask("正计时")
            app.openTimer(app.tasks.single())
            app.chooseTimerMode(FocusMode.Stopwatch)
            assertNull(app.focusNotificationState())
            app.startTimer()
            val running = assertNotNull(app.focusNotificationState())
            assertEquals(FocusNotificationDisplay.Running(10_000, countdown = false), running.display)

            uptime += 17_000
            app.timerTick()
            assertEquals(running, app.focusNotificationState())
            app.toggleTimerPause()
            assertEquals(FocusNotificationDisplay.Paused(17), app.focusNotificationState()?.display)

            uptime += 60_000
            app.toggleTimerPause()
            assertEquals(
                FocusNotificationDisplay.Running(70_000, countdown = false),
                app.focusNotificationState()?.display,
            )
            app.hideTimerWindow()
            assertFalse(app.revealFocusTimer("obsolete-session"))
            assertFalse(app.timerVisible)
            assertTrue(app.revealFocusTimer(running.sessionId))
            assertTrue(app.timerVisible)
            app.stopTimerAndLog()
            assertNull(app.focusNotificationState())
            assertFalse(app.revealFocusTimer(running.sessionId))
        } finally {
            app.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun countdownNotificationMovesItsDeadlineOnExtensionAndStopsAtZero() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val app = runtime(home, { uptime })
        try {
            app.addTask("倒计时")
            app.openTimer(app.tasks.single())
            app.chooseTimerMode(FocusMode.Countdown)
            app.chooseTimerMinutes(5)
            app.startTimer()
            val running = assertNotNull(app.focusNotificationState())
            assertEquals(FocusNotificationDisplay.Running(310_000, countdown = true), running.display)
            uptime += 51_000
            app.timerTick()
            assertEquals(running, app.focusNotificationState())

            app.extendTimer(5)
            assertEquals(
                FocusNotificationDisplay.Running(610_000, countdown = true),
                app.focusNotificationState()?.display,
            )
            uptime = 610_000
            assertTrue(app.revealFocusTimer(running.sessionId))
            assertEquals(FocusNotificationDisplay.Finished, app.focusNotificationState()?.display)
        } finally {
            app.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun countdownRestoresPastItsDeadlineEvenWithoutAHeartbeat() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val first = runtime(home, { uptime })
        first.addTask("倒计时")
        val task = first.tasks.single()
        first.openTimer(task)
        first.chooseTimerMode(FocusMode.Countdown)
        first.chooseTimerMinutes(5)
        first.startTimer()
        val session = assertNotNull(first.activeFocus)
        val start = session.startedAt
        first.shutdown()

        uptime += 420_000
        val recovered = runtime(home, { uptime })
        try {
            assertTrue(recovered.timerVisible)
            assertTrue(recovered.revealFocusTimer(session.id))
            assertTrue(recovered.timerFinished)
            assertFalse(recovered.timerRunning)
            assertEquals(task.id, recovered.timerTaskId)
            assertEquals(300, recovered.timerElapsedSeconds)
            assertEquals(start + 300_000, recovered.activeFocus?.intervals?.single()?.toMs)
            assertEquals(0, recovered.planService.task(task.id)?.spentMinutes)
            recovered.stopTimerAndLog()
            recovered.stopTimerAndLog()
            assertEquals(5, recovered.planService.task(task.id)?.spentMinutes)
            assertFalse(recovered.timerVisible)
        } finally {
            recovered.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun runningStopwatchResumesButPausesConservativelyAfterReboot() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val first = runtime(home, { uptime })
        first.addTask("正计时")
        first.openTimer(first.tasks.single())
        first.chooseTimerMode(FocusMode.Stopwatch)
        first.startTimer()
        first.shutdown()

        uptime += 91_000
        val sameBoot = runtime(home, { uptime })
        assertTrue(sameBoot.timerRunning)
        assertEquals(91, sameBoot.timerElapsedSeconds)
        sameBoot.shutdown()

        // Use an uptime greater than the old sample to prove boot identity drives the decision.
        uptime += 1_000_000
        val newBoot = runtime(home, { uptime }, boot = 2)
        try {
            assertFalse(newBoot.timerRunning)
            assertEquals(91, newBoot.timerElapsedSeconds)
            assertNotNull(newBoot.timerRecoveryMessage)
            uptime += 60_000
            newBoot.timerTick()
            assertEquals(91, newBoot.timerElapsedSeconds)
        } finally {
            newBoot.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun explicitPauseIsRestoredWithoutAccruingTime() = runTest {
        val home = tempHome()
        var uptime = 10_000L
        val first = runtime(home, { uptime })
        first.addTask("暂停")
        first.openTimer(first.tasks.single())
        first.chooseTimerMode(FocusMode.Stopwatch)
        first.startTimer()
        uptime += 17_000
        first.toggleTimerPause()
        first.shutdown()

        uptime += 360_000
        val recovered = runtime(home, { uptime })
        try {
            assertFalse(recovered.timerRunning)
            assertEquals(17, recovered.timerElapsedSeconds)
            recovered.toggleTimerPause()
            uptime += 11_000
            recovered.timerTick()
            assertEquals(28, recovered.timerElapsedSeconds)
        } finally {
            recovered.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun interruptedPlanSettlementReusesTheOriginalLog() = runTest {
        val home = tempHome()
        val first = runtime(home, { 30_000L })
        val plan = assertNotNull(first.createTreePlan("计划"))
        val action = assertNotNull(first.createTreeAction(plan, null, "行动"))
        val node = PlanNodeRef(PlanNodeKind.ACTION, action.value)
        first.openTreeActionTimer(plan, node, "行动")
        first.startTimer()
        val open = assertNotNull(first.activeFocus)
        val end = open.startedAt + 90_000
        val existing = first.treePlanService.addWorkLog(
            plan, node, 2, TreeWorkSource.TIMER, "第一次提交",
            focusSessionId = open.id, loggedAtMs = end,
        )
        first.shutdown()
        store(home).use {
            it.save(open.copy(
                intervals = listOf(FocusInterval(open.startedAt, end)),
                lastSeenMs = end,
                timer = assertNotNull(open.timer).copy(elapsedSeconds = 90, sampleMs = null, pendingNote = "第一次提交"),
            ))
        }

        val recovered = runtime(home, { 500_000L })
        try {
            assertTrue(recovered.timerPendingCredit)
            assertEquals(node, recovered.treeTimerTarget?.node)
            recovered.stopTimerAndLog()
            assertEquals(existing, recovered.treePlanService.snapshot(plan)?.workLogs?.single())
            assertFalse(recovered.timerVisible)
        } finally {
            recovered.shutdown()
            home.deleteRecursively()
        }
    }

    @Test
    fun taskCreditSurvivesRuntimeRestartAndStaleTaskEdits() = runTest {
        val home = tempHome()
        val first = runtime(home, { 30_000L })
        first.addTask("待办")
        val task = first.tasks.single()
        first.openTimer(task)
        first.startTimer()
        val open = assertNotNull(first.activeFocus)
        val end = open.startedAt + 90_000
        first.planService.logFocusTime(task.id, 2, open.id)
        first.planService.save(task.copy(title = "已编辑"))
        first.shutdown()
        store(home).use {
            it.save(open.copy(
                intervals = listOf(FocusInterval(open.startedAt, end)),
                lastSeenMs = end,
                timer = assertNotNull(open.timer).copy(elapsedSeconds = 90, sampleMs = null, pendingNote = "计时"),
            ))
        }

        val recovered = runtime(home, { 500_000L })
        try {
            assertTrue(recovered.timerPendingCredit)
            recovered.stopTimerAndLog()
            val result = assertNotNull(recovered.planService.task(task.id))
            assertEquals(2, result.spentMinutes)
            assertEquals("已编辑", result.title)
            assertFalse(recovered.timerVisible)
        } finally {
            recovered.shutdown()
            home.deleteRecursively()
        }
    }
}
