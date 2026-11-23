package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * R1 对话页信息架构的纯逻辑测试：E-15（元信息只播报一次）、E-17（折叠头摘要）、
 * E-21（会话自定义名）、E-27（回合数口径）。
 *
 * 这些函数被 ChatScreen 直接调用，钉住格式/口径，避免以后又各处自己拼字符串。
 */
class ChatRoundInfoTest {

    // ---------------------------------------------------------------- E-15 元信息

    @Test
    fun roundMetaUsesOneUnifiedFormat() {
        // 2026-11-23 10:24:16（Asia/Shanghai 之外也是本机时区，这里只校验时分秒位）。
        val end = 1_764_000_000_000L
        val expectedTime = java.time.Instant.ofEpochMilli(end)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        assertEquals("$expectedTime · 4 步 · 7.5s", roundMetaLabel(endAtMs = end, steps = 4, durationMs = 7_500L))
        // 没有耗时（旧数据/算不出来）时只留时间 + 步数，不写 0.0s。
        assertEquals("$expectedTime · 2 步", roundMetaLabel(endAtMs = end, steps = 2, durationMs = 0L))
    }

    @Test
    fun aRoundWithoutAnEndTimestampHasNoMeta() {
        assertEquals("", roundMetaLabel(endAtMs = 0L, steps = 3, durationMs = 1_000L))
    }

    @Test
    fun chatDurationHasExactlyOneFormat() {
        assertEquals("7.5s", formatChatDuration(7_500L))
        assertEquals("75.3s", formatChatDuration(75_300L))
        assertEquals("", formatChatDuration(0L))
        assertEquals("", formatChatDuration(-5L))
    }

    // ---------------------------------------------------------------- E-17 折叠摘要

    private var nextId = 1L

    private fun step(text: String, tool: ChatToolTrace? = null) =
        ChatLine(id = nextId++, role = ChatRole.Step, text = text, atMs = nextId * 1_000L, tool = tool)

    private fun tool(name: String, error: Boolean) = ChatToolTrace(
        tool = name,
        description = "",
        arguments = "{}",
        result = "",
        isError = error,
    )

    @Test
    fun theFoldedHeaderSaysStepsAndFailures() {
        val steps = listOf(
            ChatLine(id = nextId++, role = ChatRole.Step, text = "思考：先看看", atMs = 1L),
            step("第 1 步：read_plan", tool("read_plan", error = false)),
            step("第 2 步：update_plan", tool("update_plan", error = true)),
            ChatLine(id = nextId++, role = ChatRole.Step, text = "出错了：网络断开", atMs = 4L),
        )

        assertEquals(2, processFailureCount(steps))
        // 4 行都会渲染成折叠行，所以是 4 步；失败 2 条（工具报错 + 宿主的「出错了」）。
        assertEquals("4 步 · 2 个失败", processFoldSummary(steps))
    }

    @Test
    fun hiddenLegacyRowsAreNotCountedAsSteps() {
        // 旧会话的「它说完了」成功收尾行不渲染，不能算进步数，否则折叠头和展开后对不上。
        val steps = listOf(
            ChatLine(id = nextId++, role = ChatRole.Step, text = "它说完了", atMs = 1L),
            step("第 1 步：read_plan", tool("read_plan", error = false)),
        )
        // 没有失败时不写「0 个失败」——这是把「正常」写成了统计项。
        assertEquals("1 步", processFoldSummary(steps))
        assertEquals(0, processFailureCount(steps))
        // 回合尾部的元信息与折叠头共用同一个步数口径。
        assertEquals(1, visibleProcessStepCount(steps))
    }

    // ---------------------------------------------------------------- E-27 会话量词

    private fun session(
        id: String,
        kind: SessionKind = SessionKind.Manager,
        title: String = "第一句用户发言",
        lines: List<ChatLine>,
    ) = ChatSession(
        id = id,
        title = title,
        createdAt = 1_000L,
        updatedAt = 1_000L,
        lines = lines,
        kind = kind,
    )

    @Test
    fun aManagerSessionCountsRoundsNotUserBubblesOnly() {
        val lines = listOf(
            ChatLine(1, ChatRole.User, "第一问", 1L),
            ChatLine(2, ChatRole.Assistant, "第一答", 2L),
            ChatLine(3, ChatRole.Status, "—— 本轮完成", 3L, turnState = TurnState.Ok),
            // 自动回合：没有 User 行，但它同样是一回合。
            ChatLine(4, ChatRole.Assistant, "自动说一句", 4L),
            ChatLine(5, ChatRole.Status, "—— 本轮完成", 5L, turnState = TurnState.Ok),
            ChatLine(6, ChatRole.User, "第二问", 6L),
        )
        // 按 blocksOf 的回合分组算：两个完整回合 + 末尾那句还没回答的用户发言各算一回合。
        assertEquals("3 回合", chatSessionCountLabel(session("c1", lines = lines)))
    }

    @Test
    fun aStewardSessionSaysMessagesInsteadOfZeroRounds() {
        val lines = listOf(
            ChatLine(1, ChatRole.Assistant, "早上好", 1L),
            ChatLine(2, ChatRole.Receipt, "—— 挪了 2 件", 2L),
            ChatLine(3, ChatRole.Assistant, "晚上见", 3L),
        )
        val label = chatSessionCountLabel(session("steward", kind = SessionKind.Steward, lines = lines))
        assertEquals("2 条", label)
        assertFalse(label.contains("0 轮"), "管家会话不能显示 0 轮：$label")
    }

    @Test
    fun theSessionRowShowsTimeAndCountWithoutADanglingSeparator() {
        // updatedAt = 0（旧数据）时没有时间，副标题只剩量词，不能是「 · 3 回合」。
        val noTime = session("c2", lines = listOf(ChatLine(1, ChatRole.User, "问", 0L)))
            .copy(updatedAt = 0L)
        assertEquals("1 回合", chatSessionMetaLine(noTime, now = 2_000L))
    }

    // ---------------------------------------------------------------- E-21 会话自定义名

    private fun tempHome(): File = Files.createTempDirectory("trellis-chat-title-test").toFile()

    @Test
    fun aCustomNameOverridesTheFirstMessageTitleAndSurvivesReload() {
        val home = tempHome()
        ChatTitleStore(home).set("chat-1", "  网络复习  ")
        // 换一个实例读，模拟重启。
        assertEquals(mapOf("chat-1" to "网络复习"), ChatTitleStore(home).load())

        val session = session("chat-1", title = "第一句用户发言", lines = emptyList())
        assertEquals("网络复习", chatDisplayTitle(session, "网络复习"))
        // 没改过名的会话回退现有标题逻辑。
        assertEquals("第一句用户发言", chatDisplayTitle(session, null))
        // 标题为空（新对话/旧数据）时给占位。
        assertEquals("新对话", chatDisplayTitle(session.copy(title = " "), null))
    }

    @Test
    fun clearingTheNameFallsBackToTheDefaultTitle() {
        val home = tempHome()
        val store = ChatTitleStore(home)
        store.set("chat-1", "临时名字")
        store.set("chat-1", "   ")
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun aBrokenTitlesFileIsIgnoredInsteadOfCrashingTheChatPage() {
        val home = tempHome()
        File(File(home, "chat"), "titles.json").apply { parentFile?.mkdirs() }
            .writeText("{ 这不是 JSON", Charsets.UTF_8)
        assertTrue(ChatTitleStore(home).load().isEmpty())
        // 坏文件也不该挡住改名：写一次就恢复。
        ChatTitleStore(home).set("chat-1", "还行")
        assertEquals("还行", ChatTitleStore(home).load()["chat-1"])
    }
}
