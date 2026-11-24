package dev.trellis.app.desktop

/**
 * 对话流里的一行。
 *
 * [Step] 是 agent 干活时的过程（第几步、调了哪个工具、返回什么），
 * 和用户/助手的正式发言分开：过程可以很长，而且用户不一定要读，
 * 所以界面上用更小的字号、更灰的颜色。
 *
 * [Plan] 是 agent 开工前排的工作清单（见 [PlanStep]）。它和 [Step] 的区别是
 * **先有清单、再逐条打勾**：步骤是它自己定的、用户能提前看见的，
 * 而不是事后的一串调用日志。清单显示在右侧常驻栏（收起时贴在输入框上方），
 * 让人一眼知道它打算干什么、干到哪了。
 *
 * [Status] 是**一轮的界标**：完成 / 已停止 / 出错。流式回答的麻烦是它没有
 * 「话说完了」这个动作 —— 字停下来可能只是模型在喘气，也可能真的结束了。
 * 每一轮末尾压一条界标，用户不用猜。
 *
 * [Receipt] 是**系统回执**：不是模型说的话，而是宿主在用户点了某个动作之后
 * 记一笔「刚才发生了什么」（例如「一键采纳」挪了几条、补排了几个）。
 * 它单独成行渲染成低调的一条，不冒充 agent 的回答，也不参与模型上下文。
 *
 * [atMs] 只用于显示时间（聊天记录要能看出「哪天说的」）；不参与模型上下文。
 *
 * 旧会话文件里不会有 [Receipt]（它比这条约定晚出现）：读到老数据时只是没有这类行，
 * 不需要迁移。
 */
enum class ChatRole { User, Assistant, Step, Status, Plan, Receipt }

/**
 * 一轮最终是怎么结束的。
 *
 * 为什么要有它：以前「这一轮失败没有」靠中文字符串匹配（`text.contains("没做成")`），
 * 于是用户自己点「停止生成」也会被判成失败、弹一个红框说「这一轮没做成」——
 * **这既不是真的，也把用户的主动操作说成了事故**。状态是事实，应该由写这行的人
 * （宿主）在写的时候记下来，而不是事后从句子里猜。
 *
 * [None] 是默认值，也是旧会话的兼容值：老数据没有这个字段，读出来就是 None
 * （[legacyTurnStateOf] 在 ChatStore 反序列化时会把能认出的旧界标补上）。
 */
enum class TurnState {
    /** 不知道 / 不是一轮的界标（普通过程行、系统回执都可能是 None）。 */
    None,

    /** 这一轮正常跑完了。 */
    Ok,

    /** 这一轮失败了（异常、模型报错、工具链断）。 */
    Failed,

    /** 用户主动停止。**不是失败**：不弹红框、不追问「为什么」。 */
    Cancelled,
}

/**
 * 旧会话文件没有 `turnState` 字段时，从旧的界标文案反推一次（读出即迁移）。
 *
 * 只在这里做字符串识别：迁移完之后界面读的是枚举，不再靠中文猜状态。
 * 认不出（例如老版本写下的采纳摘要行）就返回 [TurnState.None]，当作普通记录。
 */
internal fun legacyTurnStateOf(statusText: String): TurnState {
    val text = statusText.trim()
    return when {
        text.isEmpty() -> TurnState.None
        // 「没排成」是自动排周计划失败时写的旧界标（E-04 自动回合）；
        // 漏掉它，旧会话里那次失败会被当成 None（普通记录），看起来像排成功了。
        text.contains("没做成") || text.contains("没排成") || text.contains("出错") -> TurnState.Failed
        text.contains("已停止") -> TurnState.Cancelled
        text.contains("本轮完成") || text.contains("已排") -> TurnState.Ok
        else -> TurnState.None
    }
}

/**
 * E-07：把异常换成一句人话。
 *
 * 以前 `t.message`（英文异常、服务端原文、甚至整段栈）被直接当成回答正文贴出来：
 * 用户既看不懂，也分不清是网络、key 还是模型返回坏了。这里只做**一层翻译**：
 * 认得出的常见故障给人话，认不出的保留第一行原始信息（去掉栈/类名噪声），
 * 后面由失败块配「重试」按钮 —— 原始细节仍可在诊断/app.log 里查。
 *
 * 纯函数，单测在 R3ChatTest 钉住，不依赖异常类型（不同平台/客户端抛的不一样）。
 */
internal fun chatErrorText(error: Throwable): String = chatErrorText(error.message ?: error::class.simpleName)

/** 同 [chatErrorText]，输入是原始错误文本。 */
internal fun chatErrorText(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return "没有拿到具体原因（可以点重试）"
    val lower = text.lowercase()
    return when {
        "unknownhost" in lower || "name or service not known" in lower || "无法解析" in text ->
            "找不到模型服务器地址：检查网络和设置里的 endpoint 是否写对。"
        "connection refused" in lower || "connectexception" in lower || "拒绝连接" in text ->
            "连不上模型服务器：服务没启动或地址/端口不对。"
        "timeout" in lower || "timed out" in lower || "超时" in text ->
            "等模型响应超时了：网络慢或服务端繁忙，可以重试。"
        "401" in lower || "unauthorized" in lower || "invalid api key" in lower || "authentication" in lower ->
            "模型服务不认这把 key（可能填错/过期）：去「设置 → 模型 API」重新导入。"
        "403" in lower || "forbidden" in lower ->
            "模型服务拒绝了这次请求（权限/额度/网关限制），检查账号或网关设置。"
        "429" in lower || "rate limit" in lower || "too many requests" in lower ->
            "请求太频繁被限流了：等一会儿再点重试。"
        Regex("(?:http\\s*)?5\\d\\d").containsMatchIn(lower) ->
            "模型服务端暂时不可用（5xx）：不是你的操作问题，稍后重试。"
        "eof" in lower || "connection reset" in lower || "broken pipe" in lower || "closed" in lower ->
            "连接中途断了：网络不稳定，可以重试。"
        // 认不出的错误：保留第一行、去掉 Java 类名前缀与栈帧，最多 180 字，别把栈贴进正文。
        else -> "出了意外：" + text.lineSequence().first { it.isNotBlank() }
            .replace(Regex("^(java|kotlin|okhttp3|io\\.ktor)\\.[\\w.$]+(?::\\s*)?"), "")
            .removeSuffix(".").trim().take(180)
    }
}

/**
 * 清单上一条的状态。
 *
 * [Skipped] 和「没做成」分开记：失败是「试了、砸了」，跳过是「前一步砸了，
 * 这一步根本没跑」—— 后者不该被算进失败数里。
 *
 * [Awaiting] 是「已经跑完、等用户点头才进下一步」：计划工作流每段结束都停在这里，
 * 用户点了宿主摆的「开始下一步」才变成 [Done]。它和 [Running] 的区别是「不是宿主在跑，是人在看」。
 */
enum class PlanStepState { Pending, Running, Awaiting, Done, Failed, Skipped }

/**
 * 清单里的一步。
 *
 * [tool] 由宿主在工具开跑时填（模型不用报）；[impact] 是「这一步会改什么」，
 * 用户对「会不会动我的东西」的焦虑比「成功没有」更强，所以单列一行。
 * [dependsOn] 存的是**步序号**（0 开始）：前一步失败时，依赖它的步骤自动变 [PlanStepState.Skipped]。
 */
data class PlanStep(
    val text: String,
    val state: PlanStepState = PlanStepState.Pending,
    val tool: String = "",
    val note: String = "",
    val impact: String = "",
    val undoable: Boolean = false,
    val ms: Long = 0L,
    val startedMs: Long = 0L,
    val dependsOn: List<Int> = emptyList(),
)

/**
 * 一次工具调用的详情（过程行里那条「· 查了学习计划」点开之后看到的东西）。
 *
 * 为什么单独存：参数和结果经常是几十行 JSON，塞进过程行文本会把折叠区撑爆；
 * 文本行只留人话摘要，细节点开看。
 */
data class ChatToolTrace(
    val tool: String,
    val description: String,
    val arguments: String,
    val result: String,
    val isError: Boolean,
    /**
     * 工具已经开始跑、结果还没回来。
     *
     * 只用于界面上的「运行中…」状态；持久化后仍为 true 说明上次没跑完
     * （进程被杀/网络断），读回来时会被收尾成 false。
     */
    val running: Boolean = false,
    /**
     * 宿主在上一步纠正过模型的记录（「输出格式不对，已让它重说」/「想调不存在的工具」）。
     *
     * 这些是模型和宿主之间的返工，不进过程列表；只在工具详情里露一行，谁要查再点开看。
     * 旧会话没有这个字段，读回来是空。
     */
    val notes: List<String> = emptyList(),
)

data class ChatLine(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val atMs: Long = 0L,
    val plan: List<PlanStep> = emptyList(),
    /** 清单出来/全部结束的时间，用于「已完成 · 5.6s」和完成 1.5s 后自动收起。 */
    val planStartedMs: Long = 0L,
    val planFinishedMs: Long = 0L,
    /**
     * 管家消息附带的模板化建议（渲染成卡片，点「一键采纳」直接执行）。
     *
     * 普通对话没有这个字段；管家会话里也可能没有（没有可改的事就不建议）。
     */
    val proposal: StewardProposal? = null,
    /** 建议被采纳/被「先这样」之后记下来，重启后卡片不再显示按钮。 */
    val proposalState: ProposalState = ProposalState.Open,
    /**
     * 采纳结果（E-22）：成功几条、失败几条、失败原因、以及可撤销的 token。
     *
     * 以前采纳只有一个 [ProposalState]：部分失败也写「已采纳」，用户既看不到哪几条没成，
     * 也没法只重试失败项。现在结果结构化落在这条建议行上 —— 成功/失败分开计数，
     * 失败项带可读原因，撤销 token 也一起存（重启后仍能撤销，过期则照实说）。
     *
     * 旧会话没有这个字段：读出来是 null，卡片按「已采纳（旧记录，没有明细）」渲染。
     */
    val proposalAdoption: ProposalAdoptionResult? = null,
    /**
     * 学习单元完成后，AI 提议练一道题（模板生成，见 [PracticeProposal]）。
     *
     * 普通对话没有这个字段；管家会话里只在「刚学完一个单元、题库里有匹配的题」
     * 且这一单元还没提议过时出现。
     */
    val practiceProposal: PracticeProposal? = null,
    /** 接受/先不练之后记下来，重启后卡片不再显示按钮。 */
    val practiceState: PracticeProposalState = PracticeProposalState.Open,
    /**
     * 工具调用详情（有就渲染成一条可展开的工具行）。
     *
     * 旧会话没有这个字段：过程行还是纯文本，展开后按老样子平铺。
     */
    val tool: ChatToolTrace? = null,
    /**
     * 这一轮生成/更新的计划文档 id（知识库「计划文档」里的计划 id 或草稿 id）。
     *
     * 计划工作流每段结束都会带回一个链接，对话里渲染成可点的「总计划文档」；
     * 点了直接跳到知识库对应文档。空 = 这一轮没碰文档。
     */
    val docLinkId: String = "",
    val docLinkLabel: String = "",
    /** 文档链接要落到哪一周（周文档）；空 = 总文档。 */
    val docLinkWeek: String = "",
    /**
     * 这条清单属于哪一段计划工作流（`plan_flow` jobId）；空 = 模型自己列的行动清单。
     *
     * 为什么要分开：流程的清单由宿主按 `job_step` 同步，模型自己的 `set_plan`/`step_done`
     * 绝不能改到它 —— 之前两者共用同一条行，模型一勾就把流程状态勾错了。
     */
    val workflowJobId: String = "",
    /**
     * 这一轮最终怎么结束的；只有 [ChatRole.Status] 行才有意义（其它角色是 [TurnState.None]）。
     *
     * 旧会话没有这个字段：默认 [TurnState.None]，反序列化时由 [legacyTurnStateOf]
     * 把能认出的旧界标补上（见 ChatStore 的 parse）。
     *
     * 界面只读这个枚举判断「成功/没做成/已停止」，不再靠中文字符串匹配 ——
     * 用户点「停止生成」是 Cancelled，不是失败。
     */
    val turnState: TurnState = TurnState.None,
    /**
     * 系统回执要不要挂「去计划页看」的入口。
     *
     * 只有**计划类**回执（采纳管家建议、自动采纳）才该跳计划页；练习提议失败之类
     * 的回执跟计划页没关系，挂上去只会把人带错地方。旧会话没有这个字段时按 false 读
     * （迁移出来的采纳摘要由 ChatStore 单独补成 true）。
     */
    val receiptPlanLink: Boolean = false,
    /**
     * 这一轮模型要用户拍板的一问（`ask_choices`）：问题 + 选项（E-24）。
     *
     * 以前提问卡只活在 AppRuntime 的内存字段里，切会话/重启即丢；现在跟着这一轮的行存盘。
     * 普通对话绝大多数行没有这个字段，旧会话文件也不会有 —— 默认 null，不需要迁移。
     */
    val ask: ChatAsk? = null,
    /** 提问卡的状态；[ask] 为空时无意义。旧会话没有这个字段，按 [AskState.Open] 读。 */
    val askState: AskState = AskState.Open,
    /** 用户点选的那一项原话；只有 [AskState.Answered] 才有值（答完在历史里给出标记）。 */
    val askAnswer: String = "",
)

/**
 * 一个问题下面的一个选项（竖排列表里的一行）。
 *
 * [label] 是那行短名（「看建议」），[text] 是点了之后真正发给 agent 的
 * 原话 —— 让用户挑，而不是替用户决定要不要动数据。
 */
data class ChatChoice(val label: String, val text: String)

/**
 * 模型这一轮要用户拍板的一次提问（`ask_choices`）。
 *
 * 为什么带 [question]：以前只把选项摆到输入框上方，用户不知道自己点的是哪个问题的答案；
 * 问题现在和选项一起渲染成这一轮回复里的一块（结论之后），点一项就等于回了它一句。
 *
 * E-24 起**随 [ChatLine.ask] 落盘**：以前它只活在内存里，切个会话或重启应用，
 * 模型刚问出口的一问就静默消失。现在问题和选项跟着那一轮的行一起存，
 * 未答的切回来能还原；答完/跳过的状态记在 [ChatLine.askState] 上，
 * 重启后不会再弹一张已经答过的卡。
 */
data class ChatAsk(
    /** 一句话问题；模型没写 question 时给兜底文案「选一个」。 */
    val question: String,
    val options: List<ChatChoice>,
)

/**
 * 提问卡的状态（E-24）。
 *
 * 只记三种事实，不猜用户意图：
 * - [Open]：还没回答。切走再回来、重启后都能接着答；
 * - [Answered]：用户点了某一项，答案原文记在 [ChatLine.askAnswer]；
 * - [Expired]：用户没答就去说了别的 —— 新起一轮后，旧问题不再算「当前这一问」。
 *
 * 旧会话没有这个字段：读出来只要是 [Open]，且那一问之后没有新的用户发言，
 * 就仍可回答（见 AppRuntime.openChat 的还原条件）。
 */
enum class AskState { Open, Answered, Expired }

/**
 * 这段会话是谁。
 *
 * 默认是 [Manager]：和插件管理员对话，意图分类器按这句话选工具、拼提示词。
 * [Steward] 是「管家」那一段常驻会话：人格更克制，主动说话（晨/夜仪式），
 * 手里是**全量工具集**、同一套审批闸门 —— 界面和普通会话完全一样，
 * 区别只在提示词、主动消息入口和会话身份。
 */
enum class SessionKind { Manager, Steward }

/**
 * 一段会话。对话记录按会话存盘，关掉程序再打开还能接着聊。
 *
 * [title] 取第一句用户发言（截断）；[updatedAt] 用来排序和显示「最近说过话」。
 *
 * [unread] 只表示「这段里有用户还没看过的主动消息」——目前的来源是
 * 管家会话的晨/夜仪式（`AppRuntime.stewardRuntime`）。
 * 用户自己发起的一轮不算未读：那时他人就在对话页。打开会话即清掉；
 * 旧会话文件没有这个字段，按已读处理（不要一升级就满屏红点）。
 */
data class ChatSession(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lines: List<ChatLine>,
    val unread: Boolean = false,
    /** 旧会话文件没有这个字段，默认 [SessionKind.Manager]。 */
    val kind: SessionKind = SessionKind.Manager,
    /**
     * 更早对话的交接摘要（上下文分层里的 L2）。
     *
     * 生成时机：历史涨过 token 预算、宿主把最老的一段折进这里（见 [dev.trellis.ai.memory.planWindow]）。
     * 落盘是为了重开应用后还接得住上下文；旧文件没有这个字段，读回来是空串 —— 等价于「还没折叠过」。
     * 原文不会被删：它仍在 [lines] 里，只是不再每轮都喂给模型。
     */
    val checkpoint: String = "",
)
