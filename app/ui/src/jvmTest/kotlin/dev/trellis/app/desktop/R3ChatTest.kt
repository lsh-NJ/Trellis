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
 * R3-D 对话/管家修复的纯逻辑回归（E-06/07/08/09/10/13/16/18/20/22）。
 *
 * 这些条目要么是「状态/原因只能来自真实数据」，要么是「两处文案必须同一口径」，
 * 全部抽成了可单测的函数；界面只负责把它们摆出来。
 */
class R3ChatTest {

    private var nextId = 1L

    private fun tempHome(): File = Files.createTempDirectory("trellis-r3-chat-test").toFile()

    private fun userLine(text: String) =
        ChatLine(id = nextId++, role = ChatRole.User, text = text, atMs = nextId * 1_000L)

    private fun assistantLine(text: String) =
        ChatLine(id = nextId++, role = ChatRole.Assistant, text = text, atMs = nextId * 1_000L)

    private fun statusLine(text: String, state: TurnState) =
        ChatLine(id = nextId++, role = ChatRole.Status, text = text, atMs = nextId * 1_000L, turnState = state)

    private fun round(
        user: ChatLine? = null,
        plan: ChatLine? = null,
        steps: List<ChatLine> = emptyList(),
        reply: ChatLine? = null,
        status: ChatLine? = null,
    ) = ChatBlock.Round(user, plan, steps, reply, status)

    // ---------------------------------------------------------------- E-09 状态文案

    @Test
    fun planThreadEntryNeverSaysDoneWhenAStepFailed() {
        val failed = listOf(
            PlanStep("定目标", PlanStepState.Done),
            PlanStep("调研", PlanStepState.Failed),
            PlanStep("排周", PlanStepState.Skipped),
        )
        // 全部收尾也有失败：不能写「已完成」（旧实现的 bug）。
        assertEquals("执行计划 · 有失败步骤", planThreadStatusText(failed))
        assertEquals(
            "执行计划 · 已完成",
            planThreadStatusText(listOf(PlanStep("a", PlanStepState.Done), PlanStep("b", PlanStepState.Skipped))),
        )
        assertEquals(
            "执行计划 · 等待确认",
            planThreadStatusText(listOf(PlanStep("a", PlanStepState.Done), PlanStep("b", PlanStepState.Awaiting))),
        )
        assertEquals(
            "执行计划 · 进行中",
            planThreadStatusText(listOf(PlanStep("a", PlanStepState.Done), PlanStep("b", PlanStepState.Pending))),
        )
    }

    // ---------------------------------------------------------------- E-10 指路文案

    @Test
    fun checklistPointsAtTheRealButtonName() {
        val steps = workflowChecklistSteps(
            jobState = "awaiting_user",
            phases = listOf(
                WorkflowPhaseSnapshot("goal", "running"),
                WorkflowPhaseSnapshot("master", "pending"),
            ),
        )
        val notes = steps.map { it.note }
        assertTrue(notes.any { it.contains(PlanWorkflow.ADVANCE_LABEL) }, "指路要写按钮真名：$notes")
        assertFalse(notes.any { it.contains("「继续」") }, "「继续」不是界面上的按钮名：$notes")
    }

    // ---------------------------------------------------------------- E-07 错误映射

    @Test
    fun rawExceptionsBecomeReadableReasons() {
        val network = chatErrorText(IllegalStateException("java.net.UnknownHostException: api.example.com"))
        assertTrue(network.contains("找不到模型服务器地址"), network)

        val timeout = chatErrorText("request timed out after 30000ms")
        assertTrue(timeout.contains("超时"), timeout)

        val auth = chatErrorText("HTTP 401 Unauthorized: invalid api key")
        assertTrue(auth.contains("key"), auth)

        val server = chatErrorText("HTTP 503 Service Unavailable")
        assertTrue(server.contains("服务端") && server.contains("5xx"), server)

        val unknown = chatErrorText("java.lang.IllegalStateException: boom at stack line 1\n\tat foo.Bar")
        assertTrue(unknown.contains("boom"), unknown)
        assertFalse(unknown.contains("java.lang.IllegalStateException"), "认不出的错误也不能把类名/栈贴出来：$unknown")
        assertFalse(unknown.contains("at foo.Bar"), "认不出的错误也不能把栈贴出来：$unknown")

        assertTrue(chatErrorText(null as String?).contains("没有拿到具体原因"))
    }

    // ---------------------------------------------------------------- E-06 / E-20 失败块原因

    @Test
    fun statusLandmarksAreNotReasons() {
        // 这些是「这一轮怎么了」，不是「为什么」，不能填进原因一栏。
        assertTrue(isStatusLandmarkText("—— 本轮没做成，原因见上"))
        assertTrue(isStatusLandmarkText("—— 本轮出错，停在上面那行"))
        assertTrue(isStatusLandmarkText("—— 本周没排成"))
        assertTrue(isStatusLandmarkText("—— 已停止"))
        assertFalse(isStatusLandmarkText("模型服务不认这把 key"))
    }

    @Test
    fun failureReasonPrefersRealCauseOverLandmark() {
        val failedRound = round(
            user = userLine("帮我排一下这周"),
            steps = listOf(
                ChatLine(
                    id = nextId++,
                    role = ChatRole.Step,
                    text = "第 1 步：plan_week",
                    atMs = nextId * 1_000L,
                    tool = ChatToolTrace(
                        tool = "plan_week",
                        description = "",
                        arguments = "{}",
                        result = "计划文档缺失",
                        isError = true,
                    ),
                ),
            ),
            reply = assistantLine("出错了：计划文档缺失，先补计划文档。"),
            status = statusLine("—— 本轮没做成，原因见上", TurnState.Failed),
        )
        val reason = roundFailureReason(failedRound)
        assertTrue(reason.contains("计划文档缺失"), reason)
        assertFalse(reason.contains("本轮没做成"), "界标不能被当成原因：$reason")
        assertEquals("plan_week", roundFailureStepText(failedRound))
    }

    @Test
    fun weeklyPlanFailureCarriesTheRealReason() {
        // E-20：「本周没排成」是界标；原因在模型/工具那条答复里，不能只显示「完成」。
        val weekly = round(
            reply = assistantLine("本周没排成：计划文档缺失，无法读取大纲。"),
            status = statusLine("—— 本周没排成", TurnState.Failed),
        )
        val reason = roundFailureReason(weekly)
        assertTrue(reason.contains("计划文档缺失"), reason)
        assertTrue(reason != "本周没排成", "不能只复读界标：$reason")
        assertTrue(reason.length > "本周没排成".length, "要把界标后面的具体原因带出来：$reason")
    }

    // ---------------------------------------------------------------- E-13 / E-18 贴底判定

    @Test
    fun onlyALastFullyVisibleItemCountsAsNearBottom() {
        assertTrue(isNearBottom(lastIndex = 9, totalCount = 10, lastEndOffset = 1000, viewportEndOffset = 1000))
        // 最后一项只露出一半：不算贴底（用户上翻了）。
        assertFalse(isNearBottom(lastIndex = 9, totalCount = 10, lastEndOffset = 1400, viewportEndOffset = 1000))
        // 还有后面的项没露出来：肯定不在底部。
        assertFalse(isNearBottom(lastIndex = 7, totalCount = 10, lastEndOffset = 900, viewportEndOffset = 1000))
        // 容差内（滚动惯性/像素取整）。
        assertTrue(isNearBottom(lastIndex = 9, totalCount = 10, lastEndOffset = 1040, viewportEndOffset = 1000))
        assertTrue(isNearBottom(lastIndex = 0, totalCount = 0, lastEndOffset = 0, viewportEndOffset = 1000))
    }

    // ---------------------------------------------------------------- E-16 主动消息元信息

    @Test
    fun proactiveMessagesDoNotReportZeroSteps() {
        val end = 1_764_000_000_000L
        val time = java.time.Instant.ofEpochMilli(end)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        // 没有步骤就不写「· 0 步」（主动消息不是执行了 0 步的回合）。
        assertEquals(time, roundMetaLabel(endAtMs = end, steps = 0, durationMs = 0L))
        // 有步骤时仍按 E-15 的统一格式。
        assertEquals("$time · 3 步 · 2.0s", roundMetaLabel(endAtMs = end, steps = 3, durationMs = 2_000L))
    }

    // ---------------------------------------------------------------- E-08 执行清单口径

    @Test
    fun planSummaryAndFooterShareOneOutcomeSource() {
        val plan = listOf(
            PlanStep("a", PlanStepState.Done),
            PlanStep("b", PlanStepState.Failed),
            PlanStep("c", PlanStepState.Skipped),
        )
        // 完成/失败/跳过三档互不包含；不会把失败、跳过也算成「已完成」。
        assertEquals("已完成 1 步 · 失败 1 步 · 跳过 1 步", planOutcomeSummary(plan))
        // 没有 diff 时摘要/页脚都不提「可撤销」——这就是 E-08 的矛盾来源。
        assertNull(undoSummaryText(diffCount = 0, undoable = false))
        assertEquals("可撤销", undoSummaryText(diffCount = 3, undoable = true))
        assertEquals("不能安全撤销", undoSummaryText(diffCount = 3, undoable = false))
    }

    // ---------------------------------------------------------------- E-22 采纳部分失败

    @Test
    fun partialAdoptionIsRenderedAsPartialNotAdopted() {
        val partial = ProposalAdoptionResult(
            moved = 1,
            placed = 0,
            failures = listOf("第二章：找不到这条任务"),
            failedIndexes = listOf(1),
            undoTokens = listOf("undo-1"),
        )
        assertEquals(1, partial.succeeded)
        assertEquals(1, partial.failed)
        assertTrue(partial.partial)
        assertFalse(partial.complete)
        // 卡片标题不能再笼统写「已采纳」。
        assertEquals("部分失败：成功 1 条 · 失败 1 条", proposalAdoptionHeadline(partial))
        val summary = partial.summary("已采纳管家建议：")
        assertTrue(summary.contains("失败 1 条"), summary)
        assertTrue(summary.contains("第二章"), "失败原因要照实带给用户：$summary")

        val complete = ProposalAdoptionResult(moved = 2, placed = 1)
        assertTrue(complete.complete)
        assertEquals("已采纳 · 挪了 2 件、补排了 1 个", proposalAdoptionHeadline(complete))
        // 旧会话只有「已采纳」没有明细：不编数字。
        assertTrue(proposalAdoptionHeadline(null).contains("旧记录"))
    }

    @Test
    fun adoptionResultSurvivesSaveAndReload() {
        val home = tempHome()
        val adoption = ProposalAdoptionResult(
            // E-22 审查 P2：采纳时记下计划 id，重试/撤销不能拿「当前聚焦计划」猜。
            planId = "pln_adopt",
            moved = 2,
            placed = 1,
            failures = listOf("第三章：日期不合法"),
            failedIndexes = listOf(2),
            undoTokens = listOf("u-1", "u-2", "u-3"),
        )
        val proposal = StewardProposal(
            id = "prop-1",
            title = "挪 3 件",
            detail = "",
            changes = listOf(
                StewardChange.Move("第一章", "occ-1", "2026-11-25"),
                StewardChange.Move("第二章", "occ-2", "2026-11-26"),
                StewardChange.Place("第三章", "unit-3", "2026-11-27"),
            ),
        )
        ChatStore(home).save(
            ChatSession(
                id = "chat-adopt",
                title = "采纳",
                createdAt = 1_000L,
                updatedAt = 2_000L,
                lines = listOf(
                    ChatLine(
                        id = 7,
                        role = ChatRole.Assistant,
                        text = "建议",
                        atMs = 1_500L,
                        proposal = proposal,
                        proposalState = ProposalState.Adopted,
                        proposalAdoption = adoption,
                    ),
                ),
            ),
        )
        val reloaded = assertNotNull(ChatStore(home).read("chat-adopt"))
        val line = reloaded.lines.single()
        assertEquals(ProposalState.Adopted, line.proposalState)
        assertEquals(adoption, line.proposalAdoption, "成功/失败清单、撤销 token 与计划 id 要能重启后还原")
        assertEquals("pln_adopt", line.proposalAdoption?.planId)
    }

    @Test
    fun oldSessionsWithoutAdoptionReadAsNoDetail() {
        val home = tempHome()
        ChatStore(home).save(
            ChatSession(
                id = "chat-old",
                title = "旧会话",
                createdAt = 1_000L,
                updatedAt = 2_000L,
                lines = listOf(
                    ChatLine(
                        id = 1,
                        role = ChatRole.Assistant,
                        text = "建议",
                        atMs = 1_500L,
                        proposal = StewardProposal(
                            id = "prop-old",
                            title = "挪 1 件",
                            detail = "",
                            changes = listOf(StewardChange.Move("旧任务", "occ-old", "2026-11-25")),
                        ),
                        proposalState = ProposalState.Adopted,
                    ),
                ),
            ),
        )
        val line = assertNotNull(ChatStore(home).read("chat-old")).lines.single()
        assertNull(line.proposalAdoption, "旧会话没有明细字段，读出来应为 null，不能判坏")
        // 旧文件不会被这次升级塞进空字段。
        val raw = File(home, "chat/chat-old.json").readText(Charsets.UTF_8)
        assertFalse(raw.contains("proposalAdoption"), "没有明细的旧会话不该被写入新字段：$raw")
    }
}
