package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 会话记录的落盘目录：`<home>/chat/<id>.json`。
 *
 * 为什么自己拼 JSON 而不用序列化插件：app:desktop 没有接 kotlinx-serialization
 * 的编译器插件（`@Serializable` 生成不了 serializer），而会话结构很小、字段稳定，
 * 手写 30 行比为一个文件引入插件+版本迁移划算。
 *
 * 写盘必须原子：先写同目录的 `.tmp` 再 `ATOMIC_MOVE` 覆盖，避免进程崩溃/磁盘满时
 * 留下半截 JSON、让整段会话从列表里无声消失。读失败的文件改名成 `.bad-<时间戳>`
 * 留档（不删），下次 `list()` 不再看见它。
 *
 * 读失败一律当「没有这段会话」：聊天记录坏一个文件，不能把程序带崩。
 */
/** 自定义会话名旁挂文件；放在 `chat/` 下但**不是会话文件**，list/read 必须跳过它。 */
internal const val CHAT_TITLE_FILE = "titles.json"

internal class ChatStore(home: File, private val log: (String) -> Unit = {}) {
    private val dir = File(home, "chat")

    init {
        dir.mkdirs()
    }

    fun list(): List<ChatSession> {
        // titles.json 与今后的旁挂元数据不是会话；以前没跳过它，会被 parse 判坏后 quarantine 掉，
        // 于是「改过名的会话」在下一轮/重启后静默回到默认标题（对抗审查 P1）。
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".json") && file.name != CHAT_TITLE_FILE
        } ?: return emptyList()
        return files.mapNotNull { file -> read(file.nameWithoutExtension) }
            .sortedByDescending { it.updatedAt }
    }

    fun read(id: String): ChatSession? {
        if (id == CHAT_TITLE_FILE.removeSuffix(".json")) return null
        val file = File(dir, "$id.json")
        if (!file.isFile) return null
        val raw = runCatching { file.readText(Charsets.UTF_8).removePrefix("\uFEFF") }.getOrElse { error ->
            log("会话文件读不出来（$id）：${error.message ?: error::class.simpleName}")
            quarantine(file, id)
            return null
        }
        val session = runCatching { parse(raw) }.getOrElse { error ->
            log("会话文件解析失败（$id）：${error.message ?: error::class.simpleName}")
            quarantine(file, id)
            return null
        }
        if (session == null) {
            log("会话文件格式不对，已留档（$id）")
            quarantine(file, id)
        }
        return session
    }

    fun save(session: ChatSession) {
        dir.mkdirs()
        val target = File(dir, "${session.id}.json")
        val tmp = File(dir, "${session.id}.json.tmp")
        runCatching {
            tmp.writeText(encode(session).toString(), Charsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                // 极少数文件系统不支持原子替换：退化成普通替换，至少不会留下半截文件。
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure { error ->
            runCatching { tmp.delete() }
            log("会话没能写进磁盘（${session.id}）：${error.message ?: error::class.simpleName}")
        }
    }

    /** 坏文件改名留档，避免下一次 `list()` 继续把它当会话读。 */
    private fun quarantine(file: File, id: String) {
        runCatching {
            val stamp = System.currentTimeMillis()
            val backup = File(dir, "$id.json.bad-$stamp")
            if (file.renameTo(backup)) {
                log("坏掉的会话文件已留档：${backup.name}")
            }
        }
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    private fun parse(raw: String): ChatSession? = runCatching {
        val root = Json.parseToJsonElement(raw).jsonObject
        val lines = root["lines"]?.jsonArray?.mapNotNull { element ->
            val line = element.jsonObject
            val parsedRole = ChatRole.entries.firstOrNull { it.name == line["role"]?.jsonPrimitive?.content }
                ?: return@mapNotNull null
            val text = line["text"]?.jsonPrimitive?.content ?: ""
            // 旧版本把「采纳结果」写成一条 Status 行，而 Status 只在失败时被渲染 ——
            // 那些记录一直存在但用户从来看不见。读出来时升成 Receipt（一次性的数据迁移），
            // 老会话里的采纳摘要也能正常显示；新数据直接就是 Receipt。
            val role = if (parsedRole == ChatRole.Status &&
                (text.contains("已采纳管家建议") || text.contains("自动采纳管家建议"))
            ) {
                ChatRole.Receipt
            } else {
                parsedRole
            }
            ChatLine(
                id = line["id"]?.jsonPrimitive?.long ?: 0L,
                role = role,
                text = text,
                atMs = line["atMs"]?.jsonPrimitive?.long ?: 0L,
                plan = line["plan"]?.jsonArray?.mapNotNull { element ->
                    val step = element.jsonObject
                    val state = PlanStepState.entries
                        .firstOrNull { it.name == step["state"]?.jsonPrimitive?.content }
                        ?: PlanStepState.Pending
                    PlanStep(
                        text = step["text"]?.jsonPrimitive?.content ?: "",
                        state = state,
                        tool = step["tool"]?.jsonPrimitive?.content ?: "",
                        note = step["note"]?.jsonPrimitive?.content ?: "",
                        impact = step["impact"]?.jsonPrimitive?.content ?: "",
                        undoable = step["undoable"]?.jsonPrimitive?.booleanOrNull == true,
                        ms = step["ms"]?.jsonPrimitive?.long ?: 0L,
                        startedMs = step["startedMs"]?.jsonPrimitive?.long ?: 0L,
                        dependsOn = step["dependsOn"]?.jsonArray
                            ?.mapNotNull { it.jsonPrimitive.content.toIntOrNull() } ?: emptyList(),
                    )
                } ?: emptyList(),
                planStartedMs = line["planStartedMs"]?.jsonPrimitive?.long ?: 0L,
                planFinishedMs = line["planFinishedMs"]?.jsonPrimitive?.long ?: 0L,
                proposal = line["proposal"]?.jsonObject?.let { parseProposal(it) },
                proposalState = ProposalState.entries
                    .firstOrNull { it.name == line["proposalState"]?.jsonPrimitive?.content }
                    ?: ProposalState.Open,
                // E-22：采纳结果（成功/失败清单 + 撤销 token）。旧会话没有这个对象，读成 null。
                proposalAdoption = line["proposalAdoption"]?.jsonObject?.let { parseAdoption(it) },
                practiceProposal = line["practice"]?.jsonObject?.let { parsePractice(it) },
                practiceState = PracticeProposalState.entries
                    .firstOrNull { it.name == line["practiceState"]?.jsonPrimitive?.content }
                    ?: PracticeProposalState.Open,
                tool = line["tool"]?.jsonObject?.let { trace ->
                    ChatToolTrace(
                        tool = trace["tool"]?.jsonPrimitive?.content ?: "",
                        description = trace["description"]?.jsonPrimitive?.content ?: "",
                        arguments = trace["arguments"]?.jsonPrimitive?.content ?: "",
                        result = trace["result"]?.jsonPrimitive?.content ?: "",
                        isError = trace["isError"]?.jsonPrimitive?.booleanOrNull == true,
                        // 上次退出时还没跑完的工具不会自己复活，读回来一律当已结束。
                        running = false,
                        notes = trace["notes"]?.jsonArray
                            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
                    )
                },
                docLinkId = line["docLinkId"]?.jsonPrimitive?.content ?: "",
                docLinkLabel = line["docLinkLabel"]?.jsonPrimitive?.content ?: "",
                docLinkWeek = line["docLinkWeek"]?.jsonPrimitive?.content ?: "",
                workflowJobId = line["workflowJobId"]?.jsonPrimitive?.content ?: "",
                // 旧会话没有 turnState：先按旧界标文案反推一次（读出即迁移），
                // 之后界面只读枚举，不再判断中文字符串。新记录直接写枚举名。
                turnState = line["turnState"]?.jsonPrimitive?.content?.let { name ->
                    TurnState.entries.firstOrNull { it.name == name }
                } ?: if (role == ChatRole.Status) {
                    legacyTurnStateOf(text)
                } else {
                    TurnState.None
                },
                // 旧文件没有这个字段；从 Status 升上来的采纳摘要属于计划类回执，补上入口。
                receiptPlanLink = line["receiptPlanLink"]?.jsonPrimitive?.booleanOrNull
                    ?: (role == ChatRole.Receipt && parsedRole == ChatRole.Status),
                // E-24：提问卡随这一行落盘；旧会话没有 ask 字段，读出来就是 null（不会凭空弹卡）。
                ask = line["ask"]?.jsonObject?.let { parseAsk(it) },
                askState = AskState.entries
                    .firstOrNull { it.name == line["askState"]?.jsonPrimitive?.content }
                    ?: AskState.Open,
                askAnswer = line["askAnswer"]?.jsonPrimitive?.content ?: "",
            )
        } ?: emptyList()
        ChatSession(
            id = root["id"]?.jsonPrimitive?.content ?: return@runCatching null,
            title = root["title"]?.jsonPrimitive?.content ?: "新对话",
            createdAt = root["createdAt"]?.jsonPrimitive?.long ?: 0L,
            updatedAt = root["updatedAt"]?.jsonPrimitive?.long ?: 0L,
            lines = lines,
            // 旧文件没有这个字段：默认已读。升级后不该凭空冒出一排红点。
            unread = root["unread"]?.jsonPrimitive?.booleanOrNull == true,
            // 旧文件没有 kind：默认是普通的管理员会话。
            kind = SessionKind.entries
                .firstOrNull { it.name == root["kind"]?.jsonPrimitive?.content }
                ?: SessionKind.Manager,
            // 旧文件没有检查点：空串就是「还没折叠过」，不需要额外迁移。
            checkpoint = root["checkpoint"]?.jsonPrimitive?.content ?: "",
        )
    }.getOrNull()

    private fun parseProposal(root: JsonObject): StewardProposal? {
        val changes = root["changes"]?.jsonArray?.mapNotNull { element ->
            val change = element.jsonObject
            val title = change["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val day = change["day"]?.jsonPrimitive?.content ?: return@mapNotNull null
            when (change["kind"]?.jsonPrimitive?.content) {
                "move" -> change["occurrenceId"]?.jsonPrimitive?.content?.let { StewardChange.Move(title, it, day) }
                "place" -> change["unitId"]?.jsonPrimitive?.content?.let { StewardChange.Place(title, it, day) }
                else -> null
            }
        } ?: return null
        if (changes.isEmpty()) return null
        return StewardProposal(
            id = root["id"]?.jsonPrimitive?.content ?: return null,
            title = root["title"]?.jsonPrimitive?.content.orEmpty(),
            detail = root["detail"]?.jsonPrimitive?.content.orEmpty(),
            changes = changes,
        )
    }

    /**
     * E-22：采纳结果的读侧。
     *
     * 缺字段一律按空处理（旧会话本来就不该有这个对象）；只有整对象为空/缺 token 才退化成
     * 「有结果但没明细」的形态，绝不能因为一段旧 JSON 把整段会话判坏。
     */
    private fun parseAdoption(root: JsonObject): ProposalAdoptionResult {
        fun strings(name: String): List<String> = root[name]?.jsonArray
            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        return ProposalAdoptionResult(
            planId = root["planId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
            moved = root["moved"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            placed = root["placed"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            failures = strings("failures"),
            failedIndexes = strings("failedIndexes").mapNotNull { it.toIntOrNull() },
            undoTokens = strings("undoTokens"),
        )
    }

    /** E-24：提问卡（问题 + 编号选项）的读侧；选项缺 label/text 的行直接跳过。 */
    private fun parseAsk(root: JsonObject): ChatAsk? {
        val question = root["question"]?.jsonPrimitive?.content?.trim().orEmpty()
        val options = root["options"]?.jsonArray?.mapNotNull { element ->
            val option = element.jsonObject
            val label = option["label"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (label.isEmpty()) return@mapNotNull null
            val text = option["text"]?.jsonPrimitive?.content?.trim().orEmpty().ifEmpty { label }
            ChatChoice(label, text)
        }.orEmpty()
        // 没有选项的画不出可点的卡：当作没有这一问，别在界面上留一张空壳。
        if (question.isEmpty() || options.isEmpty()) return null
        return ChatAsk(question = question, options = options)
    }

    private fun parsePractice(root: JsonObject): PracticeProposal? {
        val planId = root["planId"]?.jsonPrimitive?.content ?: return null
        val exerciseId = root["exerciseId"]?.jsonPrimitive?.content ?: return null
        return PracticeProposal(
            id = root["id"]?.jsonPrimitive?.content ?: return null,
            planId = planId,
            planTitle = root["planTitle"]?.jsonPrimitive?.content.orEmpty(),
            subject = root["subject"]?.jsonPrimitive?.content.orEmpty(),
            exerciseId = exerciseId,
            title = root["title"]?.jsonPrimitive?.content.orEmpty(),
            detail = root["detail"]?.jsonPrimitive?.content.orEmpty(),
        )
    }

    private fun encode(session: ChatSession): JsonObject = buildJsonObject {
        put("id", session.id)
        put("title", session.title)
        put("createdAt", session.createdAt)
        put("updatedAt", session.updatedAt)
        // 只写 true：已读是默认值，不往每份会话里塞一个 false。
        if (session.unread) put("unread", true)
        // 只写 steward：普通管理员会话是默认值，不写进每份文件。
        if (session.kind != SessionKind.Manager) put("kind", session.kind.name)
        // 没有检查点就不写字段：绝大多数会话文件不该因为这次升级多出一行空值。
        if (session.checkpoint.isNotBlank()) put("checkpoint", session.checkpoint)
        putJsonArray("lines") {
            session.lines.forEach { line ->
                add(
                    buildJsonObject {
                        put("id", line.id)
                        put("role", line.role.name)
                        put("text", line.text)
                        put("atMs", line.atMs)
                        if (line.planStartedMs > 0L) put("planStartedMs", line.planStartedMs)
                        if (line.planFinishedMs > 0L) put("planFinishedMs", line.planFinishedMs)
                        line.proposal?.let { proposal ->
                            put(
                                "proposal",
                                buildJsonObject {
                                    put("id", proposal.id)
                                    put("title", proposal.title)
                                    put("detail", proposal.detail)
                                    putJsonArray("changes") {
                                        proposal.changes.forEach { change ->
                                            add(
                                                buildJsonObject {
                                                    when (change) {
                                                        is StewardChange.Move -> {
                                                            put("kind", "move")
                                                            put("occurrenceId", change.occurrenceId)
                                                        }
                                                        is StewardChange.Place -> {
                                                            put("kind", "place")
                                                            put("unitId", change.unitId)
                                                        }
                                                    }
                                                    put("title", change.title)
                                                    put("day", change.day)
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        if (line.proposalState != ProposalState.Open) {
                            put("proposalState", line.proposalState.name)
                        }
                        // E-22：采纳明细只写给真采纳过的行；没有结果的行（旧会话/未采纳）不写字段。
                        line.proposalAdoption?.let { adoption ->
                            put(
                                "proposalAdoption",
                                buildJsonObject {
                                    adoption.planId?.let { put("planId", it) }
                                    if (adoption.moved > 0) put("moved", adoption.moved)
                                    if (adoption.placed > 0) put("placed", adoption.placed)
                                    if (adoption.failures.isNotEmpty()) {
                                        putJsonArray("failures") { adoption.failures.forEach { add(it) } }
                                    }
                                    if (adoption.failedIndexes.isNotEmpty()) {
                                        putJsonArray("failedIndexes") {
                                            adoption.failedIndexes.forEach { add(it.toString()) }
                                        }
                                    }
                                    if (adoption.undoTokens.isNotEmpty()) {
                                        putJsonArray("undoTokens") { adoption.undoTokens.forEach { add(it) } }
                                    }
                                },
                            )
                        }
                        line.practiceProposal?.let { practice ->
                            put(
                                "practice",
                                buildJsonObject {
                                    put("id", practice.id)
                                    put("planId", practice.planId)
                                    put("planTitle", practice.planTitle)
                                    put("subject", practice.subject)
                                    put("exerciseId", practice.exerciseId)
                                    put("title", practice.title)
                                    put("detail", practice.detail)
                                },
                            )
                        }
                        if (line.practiceState != PracticeProposalState.Open) {
                            put("practiceState", line.practiceState.name)
                        }
                        // 只有真的带文档链接的行才写这两个字段，旧会话文件不受影响。
                        if (line.docLinkId.isNotBlank()) {
                            put("docLinkId", line.docLinkId)
                            put("docLinkLabel", line.docLinkLabel)
                            if (line.docLinkWeek.isNotBlank()) put("docLinkWeek", line.docLinkWeek)
                        }
                        if (line.workflowJobId.isNotBlank()) put("workflowJobId", line.workflowJobId)
                        // 只写 true：默认是没有入口，不往每份会话里塞 false。
                        if (line.receiptPlanLink) put("receiptPlanLink", true)
                        // E-24：只给真的挂了提问卡的行写 ask；状态只写非默认值，
                        // 没答过的卡不写 askState（读侧默认就是 Open），旧文件不多任何字段。
                        line.ask?.let { ask ->
                            put(
                                "ask",
                                buildJsonObject {
                                    put("question", ask.question)
                                    putJsonArray("options") {
                                        ask.options.forEach { choice ->
                                            add(
                                                buildJsonObject {
                                                    put("label", choice.label)
                                                    put("text", choice.text)
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                            if (line.askState != AskState.Open) put("askState", line.askState.name)
                            if (line.askAnswer.isNotBlank()) put("askAnswer", line.askAnswer)
                        }
                        // 只写非默认值：绝大多数过程行/旧角色都不带状态，不该每个文件多一行。
                        if (line.turnState != TurnState.None) put("turnState", line.turnState.name)
                        line.tool?.let { trace ->
                            put(
                                "tool",
                                buildJsonObject {
                                    put("tool", trace.tool)
                                    if (trace.description.isNotEmpty()) put("description", trace.description)
                                    put("arguments", trace.arguments)
                                    put("result", trace.result)
                                    if (trace.isError) put("isError", true)
                                    if (trace.running) put("running", true)
                                    if (trace.notes.isNotEmpty()) {
                                        putJsonArray("notes") {
                                            trace.notes.forEach { add(it) }
                                        }
                                    }
                                },
                            )
                        }
                        if (line.plan.isNotEmpty()) {
                            putJsonArray("plan") {
                                line.plan.forEach { step ->
                                    add(
                                        buildJsonObject {
                                            put("text", step.text)
                                            put("state", step.state.name)
                                            if (step.tool.isNotEmpty()) put("tool", step.tool)
                                            if (step.note.isNotEmpty()) put("note", step.note)
                                            if (step.impact.isNotEmpty()) put("impact", step.impact)
                                            if (step.undoable) put("undoable", true)
                                            if (step.startedMs > 0L) put("startedMs", step.startedMs)
                                            if (step.ms > 0L) put("ms", step.ms)
                                            if (step.dependsOn.isNotEmpty()) {
                                                putJsonArray("dependsOn") {
                                                    step.dependsOn.forEach { add(it.toString()) }
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * 会话自定义名称（E-21）。
 *
 * 会话标题本身是「第一句用户发言」（见 `AppRuntime.persistChat`），不能拿它当改名载体：
 * 每一轮结束都会重新落盘标题，直接改 `ChatSession.title` 会在下一轮被写回原句。
 * 所以自定义名独立存 `<home>/chat/titles.json`（id → 名称），原会话文件一个字节都不动；
 * 读取时优先用它，没改过名的会话（含全部旧数据）回退 [ChatSession.title]。
 *
 * 这是纯附加数据：文件缺失/读坏一律当「没有改过名」，不影响会话本身能不能打开。
 */
internal class ChatTitleStore(home: File) {
    private val file = File(File(home, "chat"), CHAT_TITLE_FILE)

    fun load(): Map<String, String> {
        if (!file.isFile) return emptyMap()
        val raw = runCatching { file.readText(Charsets.UTF_8).removePrefix("\uFEFF") }.getOrNull()
            ?: return emptyMap()
        return runCatching {
            Json.parseToJsonElement(raw).jsonObject.mapNotNull { (id, value) ->
                val name = value.jsonPrimitive.content.trim()
                if (id.isBlank() || name.isEmpty()) null else id to name
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    /** 传空串/空白 = 恢复默认标题（删掉这条自定义名）。 */
    fun set(id: String, name: String?) {
        if (id.isBlank()) return
        val cleaned = name?.trim().orEmpty()
        val current = load().toMutableMap()
        if (cleaned.isEmpty()) current.remove(id) else current[id] = cleaned
        file.parentFile?.mkdirs()
        runCatching {
            file.writeText(
                buildJsonObject { current.forEach { (key, value) -> put(key, value) } }.toString(),
                Charsets.UTF_8,
            )
        }
    }
}

/** 会话显示名：自定义名优先，否则回退现有标题逻辑（首句用户发言）；空标题给「新对话」。 */
internal fun chatDisplayTitle(session: ChatSession, customName: String?): String =
    customName?.trim()?.takeIf { it.isNotEmpty() }
        ?: session.title.trim().ifBlank { "新对话" }

/** 给会话列表显示「今天 14:03 / 昨天 / 10-22」。 */
internal fun chatTimeLabel(ms: Long, now: Long = System.currentTimeMillis()): String {
    if (ms <= 0L) return ""
    val zone = java.time.ZoneId.systemDefault()
    val time = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        time.toLocalDate() == today -> time.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        time.toLocalDate() == today.minusDays(1) -> "昨天"
        time.year == today.year -> time.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd"))
        else -> time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }
}
