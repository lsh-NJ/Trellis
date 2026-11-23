package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 聊天记录要能落盘、能重开、坏一个文件不能带崩列表。 */
class ChatStoreTest {

    private fun tempHome(): File = Files.createTempDirectory("trellis-chat-test").toFile()

    private fun session(id: String, title: String, at: Long, text: String = "你好"): ChatSession = ChatSession(
        id = id,
        title = title,
        createdAt = at,
        updatedAt = at,
        lines = listOf(
            ChatLine(1, ChatRole.User, text, at),
            ChatLine(2, ChatRole.Assistant, "在，说吧", at + 1),
            ChatLine(3, ChatRole.Step, "第 1 步：list_events", at + 2),
            ChatLine(4, ChatRole.Status, "—— 本轮完成", at + 3),
        ),
    )

    @Test
    fun aCustomTitleFileIsNotTreatedAsABrokenConversation() {
        // 回归：titles.json 放在 chat/ 里，以前会被 list() 当成坏会话 quarantine 掉，
        // 于是「改过名」在下一轮/重启后静默回到默认标题（R1 对抗审查 P1）。
        val home = tempHome()
        ChatStore(home).save(session("chat-1", "第一句发言", 1_000L))
        ChatTitleStore(home).set("chat-1", "我改过的名字")

        val store = ChatStore(home)
        val listed = store.list()
        assertEquals(listOf("chat-1"), listed.map { it.id })
        assertNull(store.read("titles"), "titles.json 不是会话，read 应直接跳过")
        val bad = File(home, "chat").listFiles { f -> f.name.contains(".bad-") } ?: emptyArray()
        assertEquals(0, bad.size, "titles.json 被当成坏会话留档了：${bad.map { it.name }}")

        val name = ChatTitleStore(home).load()[listed.single().id]
        assertEquals("我改过的名字", chatDisplayTitle(listed.single(), name))
    }

    @Test
    fun aConversationSurvivesASaveAndReload() {
        val home = tempHome()
        ChatStore(home).save(session("chat-1", "把首页排成三列", 1_000L))

        // 同一个目录换一个实例读，模拟「关掉程序再打开」
        val again = ChatStore(home).read("chat-1")
        assertTrue(again != null, "没有读回来")
        assertEquals("把首页排成三列", again!!.title)
        assertEquals(4, again.lines.size)
        assertEquals(ChatRole.User, again.lines[0].role)
        assertEquals(1_000L, again.lines[0].atMs)
        assertEquals(ChatRole.Step, again.lines[2].role)
    }

    @Test
    fun theListIsSortedByRecentTalk() {
        val store = ChatStore(tempHome())
        store.save(session("chat-old", "旧的", 1_000L))
        store.save(session("chat-new", "新的", 9_000L))
        store.save(session("chat-mid", "中间", 5_000L))

        assertEquals(listOf("chat-new", "chat-mid", "chat-old"), store.list().map { it.id })
    }

    @Test
    fun deletingRemovesTheFileAndTheEntry() {
        val home = tempHome()
        val store = ChatStore(home)
        store.save(session("chat-1", "删我", 1_000L))
        store.delete("chat-1")

        assertNull(store.read("chat-1"))
        assertTrue(store.list().isEmpty())
        assertTrue(!File(File(home, "chat"), "chat-1.json").exists())
    }

    @Test
    fun aCorruptedFileIsIgnoredInsteadOfCrashingTheList() {
        val home = tempHome()
        val store = ChatStore(home)
        store.save(session("chat-good", "好的", 2_000L))
        File(File(home, "chat"), "chat-bad.json").writeText("{ 这不是 JSON", Charsets.UTF_8)

        val list = store.list()
        assertEquals(listOf("chat-good"), list.map { it.id })
        assertNull(store.read("chat-bad"))
    }

    @Test
    fun aFileWithABomIsStillReadable() {
        val home = tempHome()
        val store = ChatStore(home)
        store.save(session("chat-bom", "带 BOM", 3_000L))
        val file = File(File(home, "chat"), "chat-bom.json")
        file.writeText("\uFEFF" + file.readText(Charsets.UTF_8), Charsets.UTF_8)

        // PowerShell 写出来的 UTF-8 文件常带 BOM，读不了就等于会话凭空消失。
        assertTrue(store.read("chat-bom") != null)
    }

    @Test
    fun anEmptyHomeIsAnEmptyList() {
        assertTrue(ChatStore(tempHome()).list().isEmpty())
    }

    @Test
    fun theUnreadMarkSurvivesAReloadAndOldFilesDefaultToRead() {
        val home = tempHome()
        ChatStore(home).save(session("steward", "管家", 1_000L).copy(unread = true))
        assertTrue(ChatStore(home).read("steward")!!.unread, "主动消息的未读应该能落盘")

        // 旧会话文件没有 unread 字段：默认已读。升级后不该凭空冒出一排红点。
        File(File(home, "chat"), "chat-legacy.json").writeText(
            """{"id":"chat-legacy","title":"旧的","createdAt":1,"updatedAt":2,"lines":[]}""",
            Charsets.UTF_8,
        )
        assertEquals(false, ChatStore(home).read("chat-legacy")!!.unread)
    }

    @Test
    fun theStewardKindSurvivesAReloadAndOldFilesDefaultToManager() {
        val home = tempHome()
        ChatStore(home).save(session("steward", "管家", 1_000L).copy(kind = SessionKind.Steward))

        // 换实例读：kind 要能落盘（否则重启后管家变成普通会话，人格和主动消息入口就断了）。
        assertEquals(SessionKind.Steward, ChatStore(home).read("steward")!!.kind)
        // 普通会话是默认值，旧文件没有 kind 字段时按 Manager 处理。
        ChatStore(home).save(session("chat-1", "普通对话", 2_000L))
        assertEquals(SessionKind.Manager, ChatStore(home).read("chat-1")!!.kind)
        File(File(home, "chat"), "chat-legacy.json").writeText(
            """{"id":"chat-legacy","title":"旧的","createdAt":1,"updatedAt":2,"lines":[]}""",
            Charsets.UTF_8,
        )
        assertEquals(SessionKind.Manager, ChatStore(home).read("chat-legacy")!!.kind)
    }

    @Test
    fun aProposalAndItsDecisionSurviveAReload() {
        val home = tempHome()
        val proposal = StewardProposal(
            id = "prop-1",
            title = "把 1 件没做完的挪到明天",
            detail = "本周还有 1 件没做。",
            changes = listOf(
                StewardChange.Move("网络层", "occ_1", "2026-11-05"),
                StewardChange.Place("运输层", "unit_9", "2026-11-06"),
            ),
        )
        val lines = listOf(
            ChatLine(1, ChatRole.User, "今天做什么？", 1_000L),
            ChatLine(
                id = 2,
                role = ChatRole.Assistant,
                text = "早上好。",
                atMs = 1_001L,
                proposal = proposal,
                proposalState = ProposalState.Dismissed,
            ),
        )
        ChatStore(home).save(
            ChatSession(
                id = "steward",
                title = "管家",
                createdAt = 1_000L,
                updatedAt = 1_001L,
                lines = lines,
                kind = SessionKind.Steward,
            ),
        )

        val again = ChatStore(home).read("steward")!!.lines[1]
        assertEquals(proposal, again.proposal)
        assertEquals(ProposalState.Dismissed, again.proposalState)
    }

    @Test
    fun aPracticeProposalAndItsDecisionSurviveAReload() {
        val home = tempHome()
        val practice = PracticeProposal(
            id = "practice-1",
            planId = "pln_1",
            planTitle = "数据结构速通",
            subject = "数据结构",
            exerciseId = "ds-1",
            title = "学完「线性表」，练一道题？",
            detail = "题库里有匹配「数据结构」的练习。",
        )
        ChatStore(home).save(
            ChatSession(
                id = "steward",
                title = "管家",
                createdAt = 1_000L,
                updatedAt = 1_001L,
                lines = listOf(
                    ChatLine(1, ChatRole.User, "继续", 1_000L),
                    ChatLine(
                        id = 2,
                        role = ChatRole.Assistant,
                        text = "学完「线性表」了。",
                        atMs = 1_001L,
                        practiceProposal = practice,
                        practiceState = PracticeProposalState.Accepted,
                    ),
                ),
                kind = SessionKind.Steward,
            ),
        )

        val again = ChatStore(home).read("steward")!!.lines[1]
        assertEquals(practice, again.practiceProposal)
        assertEquals(PracticeProposalState.Accepted, again.practiceState)
    }

    @Test
    fun savingLeavesNoTempFileBehind() {
        val home = tempHome()
        val store = ChatStore(home)
        store.save(session("chat-1", "第一次", 1_000L))
        store.save(session("chat-1", "第二次", 2_000L))

        val chatDir = File(home, "chat")
        val leftovers = chatDir.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }
        assertTrue(leftovers.isEmpty(), "写盘应该先写临时文件再原子替换，不应留下 " + leftovers.map { it.name })
        assertEquals("第二次", store.read("chat-1")!!.title)
    }

    @Test
    fun aBrokenSessionFileIsKeptAsABackupInsteadOfDeleted() {
        val home = tempHome()
        val store = ChatStore(home)
        val chatDir = File(home, "chat").apply { mkdirs() }
        File(chatDir, "chat-bad.json").writeText("{ 写了一半", Charsets.UTF_8)

        assertNull(store.read("chat-bad"))
        // 原始文件已经不在原来的名字下，但改名留了档：用户的半截记录还在盘上，能人工救。
        assertTrue(!File(chatDir, "chat-bad.json").exists())
        val backups = chatDir.listFiles().orEmpty().filter { it.name.startsWith("chat-bad.json.bad-") }
        assertEquals(1, backups.size, "坏文件应该改名留档")
        assertTrue(backups.single().readText(Charsets.UTF_8).contains("写了一半"))
    }

    @Test
    fun toolTraceSurvivesASaveAndReload() {
        val home = tempHome()
        val at = 5_000L
        val trace = ChatToolTrace(
            tool = "plan_week",
            description = "把某一周排出来",
            arguments = """{"week":"2026-W45"}""",
            result = "排好了 7 条",
            isError = false,
        )
        ChatStore(home).save(
            ChatSession(
                id = "chat-tool",
                title = "排本周",
                createdAt = at,
                updatedAt = at,
                lines = listOf(ChatLine(1, ChatRole.Step, "第 1 步：plan_week", at, tool = trace)),
            ),
        )

        val line = ChatStore(home).read("chat-tool")!!.lines.single()
        assertEquals("第 1 步：plan_week", line.text)
        assertEquals(trace, line.tool, "展开工具详情要能跨重启保留")
    }

    @Test
    fun hostNotesInsideAToolDetailSurviveAReload() {
        val home = tempHome()
        val at = 6_000L
        val trace = ChatToolTrace(
            tool = "plan_week",
            description = "把某一周排出来",
            arguments = """{"week":"2026-W45"}""",
            result = "排好了 7 条",
            isError = false,
            notes = listOf("第 1 步输出格式不对（里面没有 JSON），已让它重说"),
        )
        ChatStore(home).save(
            ChatSession(
                id = "chat-tool",
                title = "排本周",
                createdAt = at,
                updatedAt = at,
                lines = listOf(ChatLine(1, ChatRole.Step, "第 1 步：plan_week", at, tool = trace)),
            ),
        )

        val line = ChatStore(home).read("chat-tool")!!.lines.single()
        // 宿主的纠错记录跟着工具详情走：重启后点开那一步还能看到「为什么重说过」。
        assertEquals(trace.notes, line.tool?.notes)

        // 旧会话文件里的 tool 没有 notes 字段：读回空列表而不是 null，界面不用额外判空。
        File(File(home, "chat"), "chat-legacy-tool.json").writeText(
            """{"id":"chat-legacy-tool","title":"旧的","createdAt":1,"updatedAt":2,"lines":[
                {"id":1,"role":"Step","text":"第 1 步：plan_week","atMs":1,
                 "tool":{"tool":"plan_week","description":"排周","arguments":"{}","result":"好了","isError":false}}
            ]}""".trimIndent(),
            Charsets.UTF_8,
        )
        val legacy = ChatStore(home).read("chat-legacy-tool")!!.lines.single()
        assertEquals(emptyList<String>(), legacy.tool?.notes)
    }
}
