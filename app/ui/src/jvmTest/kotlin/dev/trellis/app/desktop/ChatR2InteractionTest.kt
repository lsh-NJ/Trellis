package dev.trellis.app.desktop

import androidx.compose.ui.input.key.Key
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * R2-C 对话交互的纯逻辑与持久化测试（E-23 / E-24 / E-26 / E-31 / E-32 / E-33）。
 *
 * 这些函数被 ChatScreen/AppRuntime 直接调用：钉住「提问卡可落盘可还原」「日期分隔口径」
 * 「数字键映射」「文案表与复制剥壳」「右栏默认展开规则」。
 */
class ChatR2InteractionTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-chat-r2").toFile().apply { deleteOnExit() }

    private fun at(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
        day.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun askLine(id: Long, atMs: Long, state: AskState = AskState.Open, answer: String = "") = ChatLine(
        id = id,
        role = ChatRole.Assistant,
        text = "先读一下你的计划。",
        atMs = atMs,
        ask = ChatAsk(
            question = "这周先从哪块开始？",
            options = listOf(ChatChoice("先补最紧的", "先补最紧的那一项"), ChatChoice("按原计划", "按原计划继续")),
        ),
        askState = state,
        askAnswer = answer,
    )

    // ---------------------------------------------------------------- E-24 提问卡持久化

    @Test
    fun theAskCardSurvivesASaveAndReloadWithStateAndAnswer() {
        val home = tempHome()
        val now = 1_700_000_000_000L
        ChatStore(home).save(
            ChatSession(
                id = "chat-ask",
                title = "提问",
                createdAt = now,
                updatedAt = now,
                lines = listOf(
                    ChatLine(1, ChatRole.User, "排一下这周", now),
                    askLine(2, now + 1, AskState.Open),
                    ChatLine(3, ChatRole.User, "先补最紧的", now + 2),
                    askLine(4, now + 3, AskState.Answered, "先补最紧的那一项"),
                    askLine(5, now + 4, AskState.Expired),
                ),
            ),
        )

        val lines = assertNotNull(ChatStore(home).read("chat-ask")).lines
        assertEquals(5, lines.size)
        val open = assertNotNull(lines[1].ask, "提问卡必须落盘")
        assertEquals("这周先从哪块开始？", open.question)
        assertEquals(listOf("先补最紧的", "按原计划"), open.options.map { it.label })
        assertEquals("按原计划继续", open.options[1].text)
        assertEquals(AskState.Open, lines[1].askState)
        assertEquals(AskState.Answered, lines[3].askState)
        assertEquals("先补最紧的那一项", lines[3].askAnswer)
        assertEquals(AskState.Expired, lines[4].askState)
    }

    @Test
    fun anOldSessionWithoutAskFieldsStillReadsAsNoCard() {
        val home = tempHome()
        File(File(home, "chat"), "chat-old.json").apply { parentFile.mkdirs() }.writeText(
            """
            {"id":"chat-old","title":"旧会话","createdAt":1,"updatedAt":2,"lines":[
              {"id":1,"role":"User","text":"你好","atMs":1000},
              {"id":2,"role":"Assistant","text":"在，说吧","atMs":2000},
              {"id":3,"role":"Status","text":"—— 本轮完成","atMs":3000}
            ]}
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val lines = assertNotNull(ChatStore(home).read("chat-old")).lines
        assertTrue(lines.all { it.ask == null }, "旧数据不能凭空长出一张提问卡")
        assertTrue(lines.all { it.askState == AskState.Open && it.askAnswer.isEmpty() })
    }

    /**
     * E-24 的还原语义（走真实 AppRuntime）：
     * - 未答的卡切走再切回还能答；
     * - 答过的/过期的不会重新变成「还有一问没答」。
     */
    @Test
    fun onlyAnUnansweredAskIsRestoredWhenSwitchingSessions() = runBlocking {
        val home = tempHome()
        val now = 1_700_000_000_000L
        val store = ChatStore(home)
        store.save(
            ChatSession(
                id = "chat-pending",
                title = "等我答",
                createdAt = now,
                updatedAt = now,
                lines = listOf(ChatLine(1, ChatRole.User, "排一下", now), askLine(2, now + 1)),
            ),
        )
        store.save(
            ChatSession(
                id = "chat-answered",
                title = "答过了",
                createdAt = now,
                updatedAt = now,
                lines = listOf(
                    ChatLine(1, ChatRole.User, "排一下", now),
                    askLine(2, now + 1, AskState.Answered, "按原计划继续"),
                ),
            ),
        )
        store.save(
            ChatSession(
                id = "chat-other",
                title = "别的",
                createdAt = now,
                updatedAt = now,
                lines = listOf(ChatLine(1, ChatRole.User, "在吗", now)),
            ),
        )

        val runtime = AppRuntime.create(home)
        try {
            runtime.openChat("chat-pending")
            assertEquals("这周先从哪块开始？", runtime.chatAsk?.question, "未答的卡切回来要还原")

            runtime.openChat("chat-other")
            assertNull(runtime.chatAsk, "别的会话不该看到这张卡")

            runtime.openChat("chat-pending")
            assertEquals("这周先从哪块开始？", runtime.chatAsk?.question, "再切回来仍可答")

            runtime.openChat("chat-answered")
            assertNull(runtime.chatAsk, "答过的卡重启/切回都不能再弹出来")
        } finally {
            runtime.shutdown()
        }
    }

    // ---------------------------------------------------------------- E-25/E-26 日期分隔

    @Test
    fun aThreadAcrossDaysGetsDateDividers() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 11, 24)
        val yesterday = today.minusDays(1)
        val old = today.minusDays(9)
        val lastYear = today.minusYears(1)
        val lines = listOf(
            ChatLine(1, ChatRole.User, "上周的旧事", at(lastYear, zone)),
            ChatLine(2, ChatRole.Assistant, "记得", at(lastYear, zone) + 1),
            ChatLine(3, ChatRole.Status, "—— 本轮完成", at(lastYear, zone) + 2),
            ChatLine(4, ChatRole.User, "前几天", at(old, zone)),
            ChatLine(5, ChatRole.Assistant, "嗯", at(old, zone) + 1),
            ChatLine(6, ChatRole.Status, "—— 本轮完成", at(old, zone) + 2),
            ChatLine(7, ChatRole.User, "昨天的事", at(yesterday, zone)),
            ChatLine(8, ChatRole.Assistant, "昨天", at(yesterday, zone) + 1),
            ChatLine(9, ChatRole.Status, "—— 本轮完成", at(yesterday, zone) + 2),
            ChatLine(10, ChatRole.User, "今天", at(today, zone)),
            ChatLine(11, ChatRole.Assistant, "今天", at(today, zone) + 1),
            ChatLine(12, ChatRole.Status, "—— 本轮完成", at(today, zone) + 2),
        )
        val now = at(today, zone) + 12 * 60 * 60 * 1000

        val timeline = chatTimeline(blocksOf(lines), now = now, zone = zone)
        val days = timeline.filterIsInstance<ChatTimelineItem.Day>().map { it.label }
        assertEquals(
            listOf(
                lastYear.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")),
                old.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd")),
                "昨天",
                "今天",
            ),
            days,
        )
        // 分隔行只插在跨天处：同一天的 3 行会归成一个回合块，共用一格分隔。
        assertEquals(4, timeline.count { it is ChatTimelineItem.Entry })
        assertEquals(4, timeline.count { it is ChatTimelineItem.Day })
        // 时间戳为 0 的旧行不插分隔，别瞎猜是哪天。
        assertEquals("", chatDayLabel(0L, now, zone))
    }

    @Test
    fun dayLabelsUseTodayYesterdayThenMonthDay() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 11, 24)
        val now = at(today, zone) + 3_600_000L
        assertEquals("今天", chatDayLabel(at(today, zone), now, zone))
        assertEquals("昨天", chatDayLabel(at(today.minusDays(1), zone), now, zone))
        assertEquals("11-03", chatDayLabel(at(today.minusDays(21), zone), now, zone))
        assertEquals("2025-12-01", chatDayLabel(at(LocalDate.of(2025, 12, 1), zone), now, zone))
    }

    // ---------------------------------------------------------------- E-23 数字键直选

    @Test
    fun onlyDigitsOneToSixMapToChoices() {
        assertEquals(0, digitChoiceIndex(Key.One))
        assertEquals(5, digitChoiceIndex(Key.Six))
        // 别的键一律交还给输入/快捷键，绝不吞键。
        assertNull(digitChoiceIndex(Key.Zero))
        assertNull(digitChoiceIndex(Key.Seven))
        assertNull(digitChoiceIndex(Key.Enter))
        assertNull(digitChoiceIndex(Key.Escape))
    }

    @Test
    fun theCardTellsUsersAboutNumberShortcutsAndScroll() {
        // E-23：编号是键盘提示，不只是装饰。
        assertEquals("数字键 1–2 直选", askShortcutHint(2))
        assertEquals("数字键 1–6 直选", askShortcutHint(6))
        assertNull(askShortcutHint(0))
    }

    // ---------------------------------------------------------------- E-31 文案与复制剥壳

    @Test
    fun theCopyTextIsTheSameStrippedTextThatIsRendered() {
        val raw = "先说结论。<||DSML||calls><||DSML||invoke name=\"read_plan\">\n{}\n" +
            "</||DSML||parameter></||DSML||invoke></||DSML||calls>"
        assertEquals("先说结论。", copyTextOf(raw), "复制必须和正文一样剥掉协议壳")
        assertEquals("干净的一句话", copyTextOf("  干净的一句话  "))
        // 空内容：界面要照实说「没有可复制的内容」，不能假装复制成功。
        assertEquals("", copyTextOf("<||DSML||calls><||DSML||invoke name=\"x\"></||DSML||invoke></||DSML||calls>"))
    }

    @Test
    fun oneTerminologyForStopAndDataChanges() {
        assertEquals("停止生成", ChatCopy.stop)
        assertEquals("改动 3 处", ChatCopy.dataChanges(3))
        assertEquals("已复制", ChatCopy.copied)
        assertEquals("没有可复制的内容", ChatCopy.nothingToCopy)
        assertEquals("已回答：按原计划继续", ChatCopy.answered("按原计划继续"))
        assertEquals("已回答", ChatCopy.answered(""))
    }

    /** 源码契约：禁止再用旧术语/旧复制文案，防止改回三套叫法（E-31）。 */
    @Test
    fun chatSourcesDoNotReintroduceTheOldTerminology() {
        val dir = File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop")
        val chat = stripKotlinComments(File(dir, "ChatScreen.kt").readText())
        val panel = stripKotlinComments(File(dir, "PlanPanel.kt").readText())

        assertTrue(!chat.contains("中止并停止本轮"), "ChatScreen 仍有旧叫法「中止并停止本轮」")
        assertTrue(!panel.contains("中止并停止本轮"), "PlanPanel 仍有旧叫法「中止并停止本轮」")
        assertTrue(!panel.contains("ChromeTextLink(\"停止\""), "PlanPanel 仍有「停止」叫法")
        assertTrue(!chat.contains("note = \"已复制\""), "复制提示仍是写死的「已复制」")
        assertTrue(!chat.contains("改动了 \" + diff.size"), "数据改动仍有「改动了 N 处」")
    }

    private fun stripKotlinComments(source: String): String {
        val noBlock = source.replace(Regex("""/\*[\s\S]*?\*/"""), "")
        return noBlock.replace(Regex("""(?m)^\s*//.*$"""), "")
    }

    // ---------------------------------------------------------------- E-32 右栏默认展开

    private fun roundLines(planState: PlanStepState, planLineId: Long = 2L): List<ChatLine> = listOf(
        ChatLine(1, ChatRole.User, "排一下", 1_000L),
        ChatLine(
            planLineId,
            ChatRole.Plan,
            "",
            1_001L,
            // Done 用全完成的清单（否则第二步还 Pending，右栏本来就该展开）。
            plan = if (planState == PlanStepState.Done) {
                listOf(
                    PlanStep("第一步", state = PlanStepState.Done),
                    PlanStep("第二步", state = PlanStepState.Done),
                )
            } else {
                listOf(PlanStep("第一步", state = planState), PlanStep("第二步"))
            },
        ),
        ChatLine(planLineId + 1, ChatRole.Assistant, "开始吧", 1_002L),
        ChatLine(planLineId + 2, ChatRole.Status, "—— 本轮完成", 1_003L, turnState = TurnState.Ok),
    )

    @Test
    fun onlyAnUnfinishedLatestRoundOpensTheSidebarByDefault() {
        val running = roundLines(PlanStepState.Running)
        assertTrue(planSidebarOpensByDefault(running, running[1]), "最近一轮还没跑完，默认展开")

        val done = roundLines(PlanStepState.Done)
        assertTrue(!planSidebarOpensByDefault(done, done[1]), "已经结束的最近一轮不默认占右栏")

        // 历史轮：清单出现在后来的用户发言之前 → 默认收起。
        val history = roundLines(PlanStepState.Running) + listOf(
            ChatLine(10, ChatRole.User, "后来又说了一句", 2_000L),
            ChatLine(11, ChatRole.Assistant, "嗯", 2_001L),
            ChatLine(12, ChatRole.Status, "—— 本轮完成", 2_002L, turnState = TurnState.Ok),
        )
        assertTrue(!planSidebarOpensByDefault(history, history[1]), "历史清单不能一打开就铺开")
        assertTrue(!planLineIsLatestRound(history, history[1]))
    }

    @Test
    fun thePanelCaptionSaysWhichRoundAndWhichPlan() {
        val running = roundLines(PlanStepState.Running)
        assertEquals(
            "第 1 轮 · 计划「计算机网络」",
            planPanelCaption(running, running[1], "计算机网络"),
        )
        // 历史清单不贴当前计划名（会张冠李戴）。
        val history = running + listOf(
            ChatLine(10, ChatRole.User, "后来又说了一句", 2_000L),
            ChatLine(11, ChatRole.Assistant, "嗯", 2_001L),
            ChatLine(12, ChatRole.Status, "—— 本轮完成", 2_002L, turnState = TurnState.Ok),
        )
        assertEquals("第 1 轮 · 历史清单", planPanelCaption(history, history[1], "计算机网络"))
        assertEquals("", planPanelCaption(history, null, "计算机网络"))
    }

    @Test
    fun anOpenAskIsMatchedByItsAnchoredLineNotJustTheLastOne() {
        // R2 审查 P1：管家会话里可能同时有两张 Open 卡（旧卡 + 自主轮新卡），
        // 用户答的必须是屏幕上那张，不能永远标最后一张。
        val old = askLine(11, 1_000L)
        val fresh = askLine(12, 2_000L)
        val chat = listOf(
            ChatLine(10, ChatRole.User, "先看看", 500L),
            old,
            ChatLine(13, ChatRole.Assistant, "自主检查", 1_500L),
            fresh,
        )
        assertEquals(1, pickOpenAskIndex(chat, anchorLineId = 11L))
        assertEquals(3, pickOpenAskIndex(chat, anchorLineId = 12L))
        // 锚点行已经被答过/过期：不要误标它，退回最后一张 Open。
        val answered = chat.toMutableList().also { it[1] = old.copy(askState = AskState.Answered) }
        assertEquals(3, pickOpenAskIndex(answered, anchorLineId = 11L))
        // 没有锚点（旧数据/后台轮）时保持旧行为。
        assertEquals(3, pickOpenAskIndex(chat, anchorLineId = null))
    }

    @Test
    fun noOpenAskMeansNoIndex() {
        val answered = askLine(21, 1_000L, state = AskState.Answered, answer = "先补最紧")
        assertEquals(-1, pickOpenAskIndex(listOf(answered), anchorLineId = 21L))
        assertEquals(-1, pickOpenAskIndex(emptyList(), anchorLineId = null))
    }

}
