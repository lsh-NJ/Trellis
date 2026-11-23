package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 对话域文案一致性（P2 三连）：
 *
 * 1. 撤销成功后右栏/摘要不能继续说「不能安全撤销」；
 * 2. 「撤销记录没了」的两种原因（重启 vs 被 12 轮窗口淘汰）要分开措辞；
 * 3. 窄窗侧栏只在**宽度真正跨断点**时按默认值重置，重新进入组合不抢用户的选择；
 * 4. 旧界标「没排成」（E-04 自动排周失败）要迁移成 Failed。
 */
class ChatCopyConsistencyTest {

    // ---------------------------------------------------------------- P2 撤销后的文案

    @Test
    fun anUndoneRoundSaysUndoneInsteadOfCantUndoSafely() {
        // 撤销成功后：diff 还在，但不能再撤第二次 —— 文案说「已撤销」。
        assertEquals("已撤销", undoSummaryText(diffCount = 2, undoable = false, undone = true))
        // 撤销前仍然是原来那套。
        assertEquals("可撤销", undoSummaryText(diffCount = 2, undoable = true, undone = false))
        assertEquals("不能安全撤销", undoSummaryText(diffCount = 2, undoable = false, undone = false))
        // 没有 diff 时两版都不提撤销。
        assertNull(undoSummaryText(diffCount = 0, undoable = false, undone = true))
        assertNull(undoSummaryText(diffCount = 0, undoable = true, undone = false))
    }

    @Test
    fun evictedAndRestartedRoundsAreExplainedDifferently() {
        val evicted = roundUndoMissingHint(evicted = true)
        val restarted = roundUndoMissingHint(evicted = false)

        assertTrue(evicted.contains("12"), "被淘汰的轮次要说清 12 轮窗口：$evicted")
        assertTrue(restarted.contains("重启"), "重启丢的轮次才说重启：$restarted")
        assertFalse(evicted == restarted, "两种原因不能共用一句「重启后」")
    }

    // ---------------------------------------------------------------- P2 窄窗侧栏

    @Test
    fun theBreakpointDefaultIsAppliedOnlyWhenTheWidthActuallyCrosses() {
        // 第一次组合：还没应用过默认布局。
        assertTrue(shouldApplyBreakpoint(compact = true, appliedBreakpoint = -1))
        assertTrue(shouldApplyBreakpoint(compact = false, appliedBreakpoint = -1))

        // 同一断点内重新进入组合（切页再回来）：不重置，用户手动展开的状态保住。
        assertFalse(shouldApplyBreakpoint(compact = true, appliedBreakpoint = breakpointCode(true)))
        assertFalse(shouldApplyBreakpoint(compact = false, appliedBreakpoint = breakpointCode(false)))

        // 宽度真的跨断点：各应用一次。
        assertTrue(shouldApplyBreakpoint(compact = false, appliedBreakpoint = breakpointCode(true)))
        assertTrue(shouldApplyBreakpoint(compact = true, appliedBreakpoint = breakpointCode(false)))
    }

    // ---------------------------------------------------------------- P2 旧界标「没排成」

    @Test
    fun aLegacyWeeklyPlanFailureIsMigratedToFailed() {
        assertEquals(TurnState.Failed, legacyTurnStateOf("—— 本周没排成，详见过程"))
        // 原有的映射不能被这行改动带偏。
        assertEquals(TurnState.Ok, legacyTurnStateOf("—— 本周已排"))
        assertEquals(TurnState.Failed, legacyTurnStateOf("—— 本轮没做成，原因见上"))
        assertEquals(TurnState.Cancelled, legacyTurnStateOf("—— 已停止"))
        assertEquals(TurnState.None, legacyTurnStateOf("—— 已采纳管家建议：挪 2 件。"))
    }

    // ---------------------------------------------------------------- P2 回执跳转按来源

    @Test
    fun onlyPlanReceiptsCarryThePlanPageLinkThroughASaveAndReload() {
        val home = Files.createTempDirectory("trellis-receipt-test").toFile().apply { deleteOnExit() }
        ChatStore(home).save(
            ChatSession(
                id = "chat-receipts",
                title = "回执",
                createdAt = 1L,
                updatedAt = 2L,
                lines = listOf(
                    ChatLine(1, ChatRole.Receipt, "练习提议没开始：题库里找不到这道题。", 1_000L),
                    ChatLine(2, ChatRole.Receipt, "已采纳管家建议：挪 2 件。", 2_000L, receiptPlanLink = true),
                ),
            ),
        )

        val reloaded = ChatStore(home).read("chat-receipts")!!
        assertEquals(2, reloaded.lines.size)
        assertFalse(reloaded.lines[0].receiptPlanLink, "练习失败回执不该挂「去计划页看」")
        assertTrue(reloaded.lines[1].receiptPlanLink, "计划类回执要保留跳转入口")
    }

    @Test
    fun aLegacyAdoptionStatusUpgradedToAReceiptKeepsItsPlanLink() {
        val home = Files.createTempDirectory("trellis-receipt-legacy-test").toFile().apply { deleteOnExit() }
        File(File(home, "chat"), "chat-legacy-receipt.json").apply { parentFile.mkdirs() }.writeText(
            """
            {"id":"chat-legacy-receipt","title":"旧回执","createdAt":1,"updatedAt":2,"lines":[
              {"id":1,"role":"Status","text":"—— 已采纳管家建议：挪 2 件。","atMs":1000}
            ]}
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val line = assertNotNull(ChatStore(home).read("chat-legacy-receipt")).lines.single()
        assertEquals(ChatRole.Receipt, line.role, "旧采纳摘要读出来要升级成回执")
        assertTrue(line.receiptPlanLink, "升级出来的采纳回执本来就该给计划页入口")
    }
}
