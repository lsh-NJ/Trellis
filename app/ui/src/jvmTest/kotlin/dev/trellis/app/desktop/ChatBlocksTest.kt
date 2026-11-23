package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `blocksOf` 的回合分组 —— E-04 自动回合的回归测试。
 *
 * 背景：E-04 让自动回合（【代排】/【周计划】）不再写 User 行，只追加助手输出 + 界标。
 * 但分组逻辑原来把「Assistant 到达」当成「给当前轮填 reply」，于是一旦出现
 * `U1, A1, Status, A2(无 User), Status, U2` 这样的序列，A2 会把 A1 顶掉，
 * **上一轮的回答整条不渲染**（数据还在盘里，界面却看不见）。
 *
 * 修法：Status 是回合终点，看到界标就先把这一轮落块；自动回合没有 User 行开头时，
 * 上一条界标就是它和上一轮之间唯一的边界。
 */
class ChatBlocksTest {

    private var nextId = 1L

    private fun line(role: ChatRole, text: String, turnState: TurnState = TurnState.None) =
        ChatLine(id = nextId++, role = role, text = text, atMs = nextId * 1_000L, turnState = turnState)

    private fun linesOf(vararg specs: Pair<ChatRole, String>): List<ChatLine> =
        specs.map { (role, text) -> line(role, text) }

    @Test
    fun anAutoTurnWithoutAUserLineKeepsThePreviousReply() {
        // 用户第一轮 → 自动回合（【代排】周计划，无 User 行）→ 用户再说一句。
        val status = "—— 本轮完成"
        val lines = listOf(
            line(ChatRole.User, "帮我排这周"),
            line(ChatRole.Assistant, "A1"),
            line(ChatRole.Status, status, TurnState.Ok),
            line(ChatRole.Assistant, "A2"),
            line(ChatRole.Status, status, TurnState.Ok),
            line(ChatRole.User, "再改一下"),
        )

        val blocks = blocksOf(lines)
        val rounds = blocks.filterIsInstance<ChatBlock.Round>()

        // 两条完整的回答必须各占一轮：A2 不能覆盖 A1。
        assertEquals(listOf("A1", "A2"), rounds.mapNotNull { it.reply?.text })
        assertEquals("帮我排这周", rounds[0].user?.text)
        // 自动回合没有 User 行开头，但它自己是一轮。
        assertNull(rounds[1].user)
        assertEquals("A2", rounds[1].reply?.text)
        // 界标跟着自己的回合走，不能串到下一轮去。
        assertEquals(TurnState.Ok, rounds[0].status?.turnState)
        assertEquals(TurnState.Ok, rounds[1].status?.turnState)
        // 最后那句用户发言开了一个还没回答的回合（不是把 A2 挤掉）。
        assertEquals("再改一下", rounds.last().user?.text)
        assertNull(rounds.last()?.reply)
    }

    @Test
    fun aNormalRoundIsClosedByItsStatusAndTheNextUserStartsANewOne() {
        val lines = listOf(
            line(ChatRole.User, "第一问"),
            line(ChatRole.Assistant, "第一答"),
            line(ChatRole.Status, "—— 本轮完成", TurnState.Ok),
            line(ChatRole.User, "第二问"),
            line(ChatRole.Assistant, "第二答"),
            line(ChatRole.Status, "—— 本轮完成", TurnState.Ok),
        )

        val rounds = blocksOf(lines).filterIsInstance<ChatBlock.Round>()

        assertEquals(2, rounds.size)
        assertEquals(listOf("第一问", "第二问"), rounds.map { it.user?.text })
        assertEquals(listOf("第一答", "第二答"), rounds.map { it.reply?.text })
    }

    @Test
    fun aReceiptStaysItsOwnBlockAndDoesNotEatTheRound() {
        val lines = listOf(
            line(ChatRole.User, "采纳建议"),
            line(ChatRole.Assistant, "已按建议排好"),
            line(ChatRole.Status, "—— 本轮完成", TurnState.Ok),
            line(ChatRole.Receipt, "—— 已采纳管家建议：挪 2 件。"),
            line(ChatRole.User, "谢谢"),
        )

        val blocks = blocksOf(lines)
        val rounds = blocks.filterIsInstance<ChatBlock.Round>()

        assertEquals(2, rounds.size, "回执不能把前后两轮粘在一起：$blocks")
        assertEquals("已按建议排好", rounds[0].reply?.text)
        assertTrue(blocks.any { it is ChatBlock.Receipt })
        assertEquals("谢谢", rounds.last().user?.text)
    }

    @Test
    fun anAutoTurnAfterAFailedRoundStillShowsBothStatuses() {
        val lines = listOf(
            line(ChatRole.User, "排一下"),
            line(ChatRole.Assistant, "没排成，原因如下"),
            line(ChatRole.Status, "—— 没做成", TurnState.Failed),
            line(ChatRole.Assistant, "自动回合的说明"),
            line(ChatRole.Status, "—— 本周没排成，详见过程", TurnState.Failed),
        )

        val rounds = blocksOf(lines).filterIsInstance<ChatBlock.Round>()

        assertEquals(2, rounds.size)
        assertEquals(TurnState.Failed, rounds[0].status?.turnState)
        assertEquals(TurnState.Failed, rounds[1].status?.turnState)
        assertIs<ChatBlock.Round>(rounds[0])
    }
}
