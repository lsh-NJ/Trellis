package dev.trellis.app.desktop

/**
 * 管家给的一条模板化建议。
 *
 * 建议不是模型自由发挥：条目由规则从计划事实里挑出来（逾期的最多挪几件、更早欠下的
 * 补排一两个），模型只负责把话说顺。用户点「一键采纳」才会真正执行 —— 执行走的是
 * 计划后端已有的命令（[StewardChange.Move] → `moveOccurrence`、
 * [StewardChange.Place] → `placeUnit`），不是让模型自己去调工具。
 *
 * 卡片渲染在管家消息下面；采纳/先这样之后 [ProposalState] 记下结果，
 * 免得重启后又冒出来一条「要不要采纳」。
 */
data class StewardProposal(
    val id: String,
    /** 一句话标题：要做什么。 */
    val title: String,
    /** 为什么要做：事实依据，保持一两句。 */
    val detail: String,
    val changes: List<StewardChange>,
) {
    val dayCount: Int get() = changes.map { it.day }.distinct().size
}

enum class ProposalState { Open, Adopted, Dismissed }

/**
 * 一次采纳的结构化结果（E-22）。
 *
 * 以前执行完只留一个 `ProposalState.Adopted`：哪怕 3 条里只成功 1 条，卡片上也写「已采纳」，
 * 用户既不知道哪几条没成、也没法只重试失败项或撤销。这里把事实一次记全：
 * - [moved]/[placed]：真的改成功的条数（挪动 / 补排分开）；
 * - [failedIndexes]：没成功的几条在 `proposal.changes` 里的下标（重试时只跑这几条）；
 * - [failures]：与失败项一一对应的人话原因（后端返回的错误，不贴堆栈）；
 * - [undoTokens]：每条成功命令的撤销 token，撤销时逐条 `undoLast`（过期了照实提示）。
 *
 * 纯数据、能落盘（ChatStore 手写 encode/parse），旧会话读不到就是 null。
 */
data class ProposalAdoptionResult(
    /**
     * 这次采纳改的是哪份计划（E-22 审查 P2）。
     *
     * 重试/撤销时如果用户已经切到别的计划，不能再拿 `planFocusId` 猜：撤销 token 属于
     * 原来那份计划，猜错会撤销失败、重试更可能把改动落到错误的计划上。
     */
    val planId: String? = null,
    val moved: Int = 0,
    val placed: Int = 0,
    val failures: List<String> = emptyList(),
    val failedIndexes: List<Int> = emptyList(),
    val undoTokens: List<String> = emptyList(),
) {
    /** 真正改动成功的条数。 */
    val succeeded: Int get() = moved + placed

    /** 没成功的条数（等于失败原因条数；旧数据兜底看 failedIndexes）。 */
    val failed: Int get() = if (failures.isNotEmpty()) failures.size else failedIndexes.size

    /** 全部成功（含「一条都没失败」的旧数据）。 */
    val complete: Boolean get() = failed == 0

    /** 部分失败：有成功也有失败 —— 这种结果不能再写成笼统的「已采纳」。 */
    val partial: Boolean get() = succeeded > 0 && failed > 0

    /** 人话摘要（回执/卡片共用）：成功几条、失败几条，失败原因另起一行。 */
    fun summary(prefix: String): String = buildString {
        append(prefix)
        if (complete) {
            append(describeSucceeded()).append("。")
            return@buildString
        }
        append("成功 ").append(succeeded).append(" 条")
        if (succeeded > 0) append("（").append(describeSucceeded()).append("）")
        append("、失败 ").append(failed).append(" 条。")
        if (failures.isNotEmpty()) append("没成的原因：").append(failures.take(3).joinToString("；"))
        if (failures.size > 3) append(" 等 ").append(failures.size).append(" 条")
    }

    private fun describeSucceeded(): String = when {
        moved > 0 && placed > 0 -> "挪了 " + moved + " 件、补排了 " + placed + " 个"
        moved > 0 -> "挪了 " + moved + " 件"
        placed > 0 -> "补排了 " + placed + " 个"
        else -> "没有改动"
    }
}

/**
 * 自动采纳的准入判断：开关打开、应用不在前台、今天还没到上限。
 *
 * 用户把管家的权限放开到「无限重排」以后，`autoAdoptDailyLimit = 0` 表示不限条数；
 * 其余值仍按天计数。真正执行前还要过 [isAutoAdoptable] 的类型白名单。
 */
internal fun autoAdoptAllowed(
    settings: StewardSettings,
    appFocused: Boolean,
    adoptedToday: Int,
): Boolean = settings.autoAdopt &&
    !appFocused &&
    (settings.autoAdoptDailyLimit <= 0 || adoptedToday < settings.autoAdoptDailyLimit)

/**
 * 类型白名单：挪动（Move）和补排欠账（Place）都允许自动采纳。
 *
 * 用户明确给了管家「无限重排」的权限：两类改动都走计划后端已有命令，
 * 都可以在计划页再拖回去 / 撤销，所以不再按类型限制。
 */
internal fun StewardProposal.isAutoAdoptable(): Boolean = changes.isNotEmpty()

/** 一条可执行的改动。日期都是 `YYYY-MM-DD`（应用内日期，时钟可被开发者模式拨动）。 */
sealed interface StewardChange {
    val title: String
    val day: String

    /** 把已有的排期挪到另一天。 */
    data class Move(
        override val title: String,
        val occurrenceId: String,
        override val day: String,
    ) : StewardChange

    /** 把还没排进任何一周的欠账节点放到某天。 */
    data class Place(
        override val title: String,
        val unitId: String,
        override val day: String,
    ) : StewardChange
}

/** 从计划视图里摘出来、构造建议要用的最小信息。 */
internal data class StewardOverdueItem(
    val occurrenceId: String,
    val title: String,
    val day: String,
)

internal data class StewardBacklogItem(val unitId: String, val title: String)

/**
 * 规则生成建议。
 *
 * 做两件事：逾期的挪到「明天及以后（可跨到下周）」；更早欠下的补排一两个；
 * 一次最多动 3 件 + 2 个，剩下的留给下次。没有可动的就返回 null（宁可不建议）。
 */
internal object StewardProposals {

    private const val MAX_MOVES = 3
    private const val MAX_PLACES = 2

    fun build(
        today: java.time.LocalDate,
        weekEnd: java.time.LocalDate,
        overdue: List<StewardOverdueItem>,
        backlog: List<StewardBacklogItem>,
        id: String,
    ): StewardProposal? {
        if (overdue.isEmpty() && backlog.isEmpty()) return null
        // 「无限重排」从本周一直排到下周周日：本周排不下、或今天已经在周末时，
        // 建议可以落到下一周，而不是硬塞回今天。
        val horizonEnd = maxOf(
            weekEnd,
            today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY))
                .plusWeeks(1),
        )
        val days = buildList {
            var day = today.plusDays(1)
            while (!day.isAfter(horizonEnd)) {
                add(day)
                day = day.plusDays(1)
            }
            if (isEmpty()) add(today)
        }

        val changes = mutableListOf<StewardChange>()
        overdue.take(MAX_MOVES).forEachIndexed { index, item ->
            val target = days[index % days.size].toString()
            // 已经在这一天就不用挪（理论上不会发生，防御一下）。
            if (target != item.day) changes += StewardChange.Move(item.title, item.occurrenceId, target)
        }
        backlog.take(MAX_PLACES).forEachIndexed { index, item ->
            val target = days[minOf(index, days.size - 1)].toString()
            changes += StewardChange.Place(item.title, item.unitId, target)
        }
        if (changes.isEmpty()) return null

        val moves = changes.count { it is StewardChange.Move }
        val places = changes.count { it is StewardChange.Place }
        val title = when {
            moves > 0 && places > 0 -> "把 $moves 件没做完的往后挪，顺手排 $places 个欠账"
            moves > 0 -> "把 $moves 件没做完的挪到之后几天"
            else -> "把 $places 个更早欠下的排进之后几天"
        }
        val detail = buildString {
            append("本周还有 ${overdue.size} 件没做")
            if (backlog.isNotEmpty()) append("、更早欠下 ${backlog.size} 个")
            append("；从明天到 $horizonEnd 还有 ${days.size} 天可以放。")
            append("先动这几件，剩下的下次再说。")
        }
        return StewardProposal(id = id, title = title, detail = detail, changes = changes)
    }
}
