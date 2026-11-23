package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * E-01 的结构化回合状态：TurnState 落盘、旧会话兼容、系统回执角色。
 *
 * 这里钉两件事：
 * 1. 界面不再靠中文字符串判断「这一轮失败没有」——状态由写这行的人记成枚举；
 * 2. 老会话文件（没有 turnState 字段）读回来时只做一次性反推，**不丢行、不改写原文**。
 */
class ChatTurnStateTest {

    private fun tempHome(): File = Files.createTempDirectory("trellis-turnstate-test").toFile()

    private fun statusLine(id: Long, text: String) = ChatLine(
        id = id,
        role = ChatRole.Status,
        text = text,
        atMs = id * 1_000L,
    )

    // ---------------------------------------------------------------- 纯逻辑：旧界标反推

    @Test
    fun legacyStatusTextsMapToTheRightTurnState() {
        // 旧版本写下的界标：读出即迁移，之后界面只读枚举。
        assertEquals(TurnState.Ok, legacyTurnStateOf("—— 本轮完成"))
        assertEquals(TurnState.Failed, legacyTurnStateOf("—— 本轮没做成，原因见上"))
        assertEquals(TurnState.Failed, legacyTurnStateOf("—— 本轮出错，停在上面那行"))
        // 用户主动停止：不是失败。这正是以前被误判成红框的那一种。
        assertEquals(TurnState.Cancelled, legacyTurnStateOf("—— 已停止"))
        assertEquals(TurnState.Ok, legacyTurnStateOf("—— 本周已排"))
        // 认不出的（例如老版本的采纳摘要行）：保持 None，当普通记录。
        assertEquals(TurnState.None, legacyTurnStateOf("—— 已采纳管家建议：挪 2 件。"))
        assertEquals(TurnState.None, legacyTurnStateOf(""))
    }

    // ---------------------------------------------------------------- 新记录往返

    @Test
    fun turnStateSurvivesASaveAndReload() {
        val home = tempHome()
        ChatSession(
            id = "chat-1",
            title = "跑三轮",
            createdAt = 1_000L,
            updatedAt = 3_000L,
            lines = listOf(
                ChatLine(1, ChatRole.User, "帮我排一下这周", 1_000L),
                ChatLine(2, ChatRole.Assistant, "排好了。", 1_100L),
                statusLine(3, "—— 本轮完成").copy(turnState = TurnState.Ok),
                ChatLine(4, ChatRole.User, "再改一下", 2_000L),
                ChatLine(5, ChatRole.Assistant, "改到一半被停了。", 2_100L),
                statusLine(6, "—— 已停止").copy(turnState = TurnState.Cancelled),
                ChatLine(7, ChatRole.User, "算了重来", 3_000L),
                statusLine(8, "—— 本轮出错，停在上面那行").copy(turnState = TurnState.Failed),
            ),
        ).also { ChatStore(home).save(it) }

        val again = ChatStore(home).read("chat-1")!!
        assertEquals(8, again.lines.size)
        assertEquals(TurnState.Ok, again.lines[2].turnState)
        assertEquals(TurnState.Cancelled, again.lines[5].turnState)
        assertEquals(TurnState.Failed, again.lines[7].turnState)
        // 非 Status 行不该被误标：None 是默认值。
        assertEquals(TurnState.None, again.lines[1].turnState)
    }

    // ---------------------------------------------------------------- 旧会话（无字段）

    @Test
    fun aLegacySessionWithoutTurnStateIsReadWithoutLosingOrRewritingLines() {
        val home = tempHome()
        // 模拟升级前落下的文件：没有任何 turnState 字段。
        File(File(home, "chat"), "chat-legacy.json").apply { parentFile.mkdirs() }.writeText(
            """
            {"id":"chat-legacy","title":"旧对话","createdAt":1,"updatedAt":9,"lines":[
              {"id":1,"role":"User","text":"开始吧","atMs":1000},
              {"id":2,"role":"Assistant","text":"好的","atMs":1100},
              {"id":3,"role":"Status","text":"—— 本轮完成","atMs":1200},
              {"id":4,"role":"User","text":"停","atMs":2000},
              {"id":5,"role":"Status","text":"—— 已停止","atMs":2100}
            ]}
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val legacy = ChatStore(home).read("chat-legacy")!!
        // 不丢行：旧记录一条都不能少（坏一份会话等于丢一段记忆）。
        assertEquals(5, legacy.lines.size)
        assertEquals("开始吧", legacy.lines[0].text)
        // 强行迁移能认出的旧界标：完成 -> Ok，用户停止 -> Cancelled（不是 Failed）。
        assertEquals(TurnState.Ok, legacy.lines[2].turnState)
        assertEquals(TurnState.Cancelled, legacy.lines[4].turnState)

        // 再存一遍（相当于用户又在这段会话里说了一句）：行数与原文不变，
        // 且新文件把推断出的枚举写成显式字段，下次读不再靠文案反推。
        ChatStore(home).save(legacy.copy(updatedAt = 9_999L))
        val raw = File(File(home, "chat"), "chat-legacy.json").readText(Charsets.UTF_8)
        assertTrue(raw.contains("\"turnState\":\"Ok\""), "Ok 应该被写成显式字段：$raw")
        assertTrue(raw.contains("\"turnState\":\"Cancelled\""), "Cancelled 应该被写成显式字段：$raw")
        assertTrue(raw.contains("—— 已停止"), "原文不能被反推逻辑改写")

        val reloaded = ChatStore(home).read("chat-legacy")!!
        assertEquals(5, reloaded.lines.size)
        assertEquals(TurnState.Ok, reloaded.lines[2].turnState)
        assertEquals(TurnState.Cancelled, reloaded.lines[4].turnState)
    }

    @Test
    fun defaultTurnStateIsNotWrittenToDisk() {
        val home = tempHome()
        ChatStore(home).save(
            ChatSession(
                id = "chat-plain",
                title = "普通",
                createdAt = 1_000L,
                updatedAt = 1_000L,
                lines = listOf(ChatLine(1, ChatRole.User, "你好", 1_000L)),
            ),
        )
        val raw = File(File(home, "chat"), "chat-plain.json").readText(Charsets.UTF_8)
        assertTrue(!raw.contains("turnState"), "默认值不该塞进每一份会话文件：$raw")
    }

    // ---------------------------------------------------------------- 系统回执（E-03）

    @Test
    fun aLegacyAdoptionSummaryIsPromotedToAReceiptOnRead() {
        val home = tempHome()
        // 升级前的「一键采纳」把结果写成 Status 行，而 Status 行只在失败时渲染：
        // 那条记录一直躺在盘里、用户从没见过。读出来时升成 Receipt，历史里也看得见。
        File(File(home, "chat"), "chat-legacy.json").apply { parentFile.mkdirs() }.writeText(
            """
            {"id":"chat-legacy","title":"旧管家","createdAt":1,"updatedAt":9,"kind":"Steward","lines":[
              {"id":1,"role":"Assistant","text":"建议挪两件。","atMs":1000},
              {"id":2,"role":"Status","text":"—— 已采纳管家建议：挪 2 件、补排 1 个。","atMs":2000}
            ]}
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val legacy = ChatStore(home).read("chat-legacy")!!
        assertEquals(2, legacy.lines.size)
        assertEquals(ChatRole.Receipt, legacy.lines[1].role)
        // 认不出成败（旧摘要不是界标）：保持 None，别假装它是「本轮完成」。
        assertEquals(TurnState.None, legacy.lines[1].turnState)
        assertEquals("—— 已采纳管家建议：挪 2 件、补排 1 个。", legacy.lines[1].text)
    }

    @Test
    fun aSystemReceiptRoleSurvivesAReload() {
        val home = tempHome()
        ChatStore(home).save(
            ChatSession(
                id = "steward",
                title = "管家",
                createdAt = 1_000L,
                updatedAt = 2_000L,
                kind = SessionKind.Steward,
                lines = listOf(
                    ChatLine(1, ChatRole.Assistant, "建议挪一下。", 1_000L),
                    ChatLine(
                        id = 2,
                        role = ChatRole.Receipt,
                        text = "已采纳管家建议：挪 2 件、补排 1 个，1 条没成。",
                        atMs = 2_000L,
                    ),
                ),
            ),
        )

        val again = ChatStore(home).read("steward")!!
        assertEquals(2, again.lines.size)
        assertEquals(ChatRole.Receipt, again.lines[1].role)
        assertEquals("已采纳管家建议：挪 2 件、补排 1 个，1 条没成。", again.lines[1].text)
    }
}
