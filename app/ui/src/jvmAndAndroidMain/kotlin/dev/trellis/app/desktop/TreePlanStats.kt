package dev.trellis.app.desktop

import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreeWorkLog
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 计划页的派生统计（纯函数，不依赖 Compose）。
 *
 * 树上的「总投入/今天/最近」、指标条的本周/今天、最近投入的顺序，都从同一份快照算出来；
 * 让它可以单测，也方便手机端复用。
 */
/** 节奏网格里的一格：某一天在不在场。 */
internal data class TreeRhythmDay(
    val date: LocalDate,
    val present: Boolean,
    val manual: Boolean,
    val anchor: Boolean,
    val future: Boolean,
)

internal data class TreePlanStats(
    val totalMinutes: Int,
    val weekMinutes: Int,
    val todayMinutes: Int,
    /** 计划级「在场」：手动打卡 ∪ 有工作记录 ∪ 有行动完成。 */
    val presenceDays: Set<LocalDate>,
    /** 只有手动打卡的那部分，用来判断今天是不是点过打卡。 */
    val checkInDays: Set<LocalDate>,
    val currentStreak: Int,
    val longestStreak: Int,
    val weekPresence: Int,
    val todayPresent: Boolean,
    val todayManualCheckIn: Boolean,
    val todayDoneActions: Int,
    val rhythmAnchor: LocalDate,
    val rhythmDays: List<TreeRhythmDay>,
    val themeCount: Int,
    val themeMinutes: Map<String, Int>,
    val themeToday: Map<String, Int>,
    val themeDone: Map<String, Int>,
    val themeTotal: Map<String, Int>,
    val actionMinutes: Map<String, Int>,
    val lastAt: Map<String, Long>,
    val planLastAtMillis: Long?,
    val logsByRecency: List<TreeWorkLog>,
    val today: LocalDate,
    val zone: ZoneId,
    val weekStartLabel: String,
    val todayLabel: String,
    val weekDays: List<LocalDate>,
    val weekDayMinutes: List<Int>,
)

internal fun computeTreePlanStats(snapshot: TreePlanSnapshot, today: LocalDate, zone: ZoneId): TreePlanStats {
    val themeById = snapshot.themes.associateBy { it.id.value }
    val actionById = snapshot.actions.associateBy { it.id.value }
    val themeMinutes = mutableMapOf<String, Int>()
    val themeToday = mutableMapOf<String, Int>()
    val actionMinutes = mutableMapOf<String, Int>()
    val lastAt = mutableMapOf<String, Long>()
    var planLast: Long? = null
    var weekMinutes = 0
    var todayMinutes = 0
    val weekStart = today.with(DayOfWeek.MONDAY)
    val weekDays = (0..6).map { weekStart.plusDays(it.toLong()) }
    val weekDayMinutes = MutableList(7) { 0 }

    fun themeChain(start: String?): List<String> {
        val out = mutableListOf<String>()
        var cur = start
        var guard = 0
        while (cur != null && guard < 64) {
            out += cur
            cur = themeById[cur]?.parentId?.value
            guard++
        }
        return out
    }

    snapshot.workLogs.forEach { log ->
        val date = Instant.ofEpochMilli(log.loggedAt).atZone(zone).toLocalDate()
        planLast = maxOf(planLast ?: log.loggedAt, log.loggedAt)
        val index = weekDays.indexOf(date)
        if (index >= 0) {
            weekMinutes += log.minutes
            weekDayMinutes[index] += log.minutes
        }
        if (date == today) todayMinutes += log.minutes
        val ref = log.node
        val ids: List<String> = when (ref?.kind) {
            PlanNodeKind.ACTION -> {
                val themeId = actionById[ref.id]?.themeId?.value
                listOf(ref.id) + themeChain(themeId)
            }
            PlanNodeKind.THEME -> themeChain(ref.id)
            PlanNodeKind.PLAN, null -> emptyList()
        }
        if (ref?.kind == PlanNodeKind.ACTION) {
            actionMinutes[ref.id] = (actionMinutes[ref.id] ?: 0) + log.minutes
            lastAt[ref.id] = maxOf(lastAt[ref.id] ?: log.loggedAt, log.loggedAt)
        }
        ids.forEach { id ->
            themeMinutes[id] = (themeMinutes[id] ?: 0) + log.minutes
            lastAt[id] = maxOf(lastAt[id] ?: log.loggedAt, log.loggedAt)
            if (date == today) themeToday[id] = (themeToday[id] ?: 0) + log.minutes
        }
    }

    val themeDone = mutableMapOf<String, Int>()
    val themeTotal = mutableMapOf<String, Int>()
    fun countTheme(id: String): Pair<Int, Int> {
        var done = snapshot.actions.count { it.themeId?.value == id && it.done }
        var total = snapshot.actions.count { it.themeId?.value == id }
        snapshot.themes.filter { it.parentId?.value == id }.forEach { child ->
            val (childDone, childTotal) = countTheme(child.id.value)
            done += childDone
            total += childTotal
        }
        themeDone[id] = done
        themeTotal[id] = total
        return done to total
    }
    snapshot.themes.filter { it.parentId == null }.forEach { countTheme(it.id.value) }

    val checkInDays = snapshot.checkIns.map { LocalDate.ofEpochDay(it.day.toLong()) }.toSet()
    val presenceDays = buildSet {
        addAll(checkInDays)
        snapshot.workLogs.forEach { add(Instant.ofEpochMilli(it.loggedAt).atZone(zone).toLocalDate()) }
        snapshot.actions.forEach { action ->
            action.doneAt?.let { add(Instant.ofEpochMilli(it).atZone(zone).toLocalDate()) }
        }
    }
    val anchor = snapshot.plan.archivedAt
        ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        ?: today
    val currentStreak = if (snapshot.plan.isArchived) {
        treeStreakEndingOn(presenceDays, anchor)
    } else {
        treeCurrentStreak(presenceDays, today)
    }
    val anchorWeekStart = anchor.with(DayOfWeek.MONDAY)
    val gridStart = anchorWeekStart.minusWeeks(3)
    val rhythmDays = (0 until 28).map { offset ->
        val date = gridStart.plusDays(offset.toLong())
        TreeRhythmDay(
            date = date,
            present = date in presenceDays,
            manual = date in checkInDays,
            anchor = date == anchor,
            future = date > anchor,
        )
    }
    val todayDoneActions = snapshot.actions.count { action ->
        action.done && action.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today } == true
    }

    val logs = snapshot.workLogs.sortedByDescending { it.loggedAt }
    return TreePlanStats(
        totalMinutes = snapshot.summary.loggedMinutes,
        weekMinutes = weekMinutes,
        todayMinutes = todayMinutes,
        presenceDays = presenceDays,
        checkInDays = checkInDays,
        currentStreak = currentStreak,
        longestStreak = treeLongestStreak(presenceDays),
        weekPresence = presenceDays.count { it >= anchorWeekStart && it <= anchorWeekStart.plusDays(6) },
        todayPresent = today in presenceDays,
        todayManualCheckIn = today in checkInDays,
        todayDoneActions = todayDoneActions,
        rhythmAnchor = anchor,
        rhythmDays = rhythmDays,
        themeCount = snapshot.summary.themeCount,
        themeMinutes = themeMinutes,
        themeToday = themeToday,
        themeDone = themeDone,
        themeTotal = themeTotal,
        actionMinutes = actionMinutes,
        lastAt = lastAt,
        planLastAtMillis = planLast,
        logsByRecency = logs,
        today = today,
        zone = zone,
        weekStartLabel = (today.with(DayOfWeek.MONDAY).monthValue).toString() + "/" + today.with(DayOfWeek.MONDAY).dayOfMonth,
        todayLabel = (today.monthValue).toString() + "/" + today.dayOfMonth + " " + treeWeekdayName(today),
        weekDays = weekDays,
        weekDayMinutes = weekDayMinutes,
    )
}

/**
 * 连续天数：今天在场就从今天数；今天还没到场、但昨天在场，就从昨天数——
 * 当天还没结束，不能因为「今天还没开始」把连续打断。
 */
internal fun treeCurrentStreak(days: Set<LocalDate>, today: LocalDate): Int {
    if (days.isEmpty()) return 0
    val start = when {
        today in days -> today
        today.minusDays(1) in days -> today.minusDays(1)
        else -> return 0
    }
    return treeStreakEndingOn(days, start)
}

/** 从 [day] 往前数的连续在场天数；[day] 不在场就是 0（归档计划用严格口径）。 */
internal fun treeStreakEndingOn(days: Set<LocalDate>, day: LocalDate): Int {
    var cursor = day
    var count = 0
    while (cursor in days) {
        count++
        cursor = cursor.minusDays(1)
    }
    return count
}

/** 历史最长连续段。 */
internal fun treeLongestStreak(days: Set<LocalDate>): Int {
    if (days.isEmpty()) return 0
    var best = 0
    var run = 0
    var previous: LocalDate? = null
    days.sorted().forEach { day ->
        run = if (previous != null && previous!!.plusDays(1) == day) run + 1 else 1
        if (run > best) best = run
        previous = day
    }
    return best
}

