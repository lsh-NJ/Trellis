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
internal data class TreePlanStats(
    val totalMinutes: Int,
    val weekMinutes: Int,
    val todayMinutes: Int,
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

    val logs = snapshot.workLogs.sortedByDescending { it.loggedAt }
    return TreePlanStats(
        totalMinutes = snapshot.summary.loggedMinutes,
        weekMinutes = weekMinutes,
        todayMinutes = todayMinutes,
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

