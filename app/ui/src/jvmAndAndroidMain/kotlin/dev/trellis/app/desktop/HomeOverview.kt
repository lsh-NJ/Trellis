package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.activity.FocusSession
import dev.trellis.app.mobile.Forest
import dev.trellis.app.mobile.LocalForest
import androidx.compose.ui.text.font.FontWeight
import dev.trellis.ui.DynamicCardStyle
import dev.trellis.ui.LocalCardStyle
import dev.trellis.ui.LocalSlotCardFrame
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class HomeFocusSummary(val days: List<FocusDay>, val today: LocalDate) {
    val todayMs: Long get() = days.last().totalMs
    private val weekDays = days.filter { it.date >= today.with(DayOfWeek.MONDAY) }
    val weekMs: Long = weekDays.sumOf { it.totalMs }
    val timeByPlan: Map<String, Long> = weekDays.flatMap { it.slices }
        .filter { it.session.planId != null }
        .groupBy { checkNotNull(it.session.planId) }
        .mapValues { (_, slices) -> slices.sumOf { it.to - it.from } }
    val recentPlanSlices: List<FocusSlice> = days.flatMap { it.slices }
        .filter { it.session.taskRef.startsWith("tree:") }
        .sortedByDescending { it.to }
}

internal fun summarizeHomeFocus(
    records: List<FocusSession>, today: LocalDate, zone: ZoneId, now: Long,
): HomeFocusSummary {
    val unique = records.distinctBy { it.id }
    return HomeFocusSummary(
        (6 downTo 0).map { focusDay(today.minusDays(it.toLong()), unique, zone, now) },
        today,
    )
}

internal data class HomeOverviewData(
    val focus: HomeFocusSummary? = null,
    val readFailed: Boolean = false,
    val updatedNotes: Int = 0,
    val completedTodayByPlan: Map<String, Int> = emptyMap(),
    val recentPlanRecord: FocusSession? = null,
)

internal val LocalHomeOverview = compositionLocalOf { HomeOverviewData() }
internal val LocalHomeCardStyle = compositionLocalOf<DynamicCardStyle?> { null }

/** Both home screens read the same ledger as Activity, including historical plan work logs. */
@Composable
internal fun HomeOverviewProvider(runtime: AppRuntime, content: @Composable () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = runtime.tick
    val today = runtime.clock.today()
    val zone = runtime.clock.zone
    var records by remember(today, zone) { mutableStateOf<List<FocusSession>?>(null) }
    var readFailed by remember(today, zone) { mutableStateOf(false) }
    var notes by remember(today, zone) { mutableStateOf(0) }
    var completedToday by remember(today, zone) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var recentPlanRecord by remember { mutableStateOf<FocusSession?>(null) }
    LaunchedEffect(runtime, today, zone, runtime.focusRevision, runtime.treePlanAll, runtime.syncReport) {
        try {
            records = runtime.focusSessions(today.minusDays(6), today)
            readFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            readFailed = true
        }
    }
    LaunchedEffect(runtime, today, zone, runtime.syncReport) {
        notes = withContext(Dispatchers.IO) {
            runCatching {
                val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                runtime.knowledgeStore.list().count { it.updatedAt in start until end }
            }.getOrDefault(0)
        }
    }
    LaunchedEffect(runtime, today, zone, runtime.treePlanAll, runtime.syncReport) {
        if (!runtime.planTreeEnabled) return@LaunchedEffect
        try {
            val snapshots = withContext(Dispatchers.IO) {
                runtime.treePlanAll.filterNot { it.plan.isArchived }.mapNotNull {
                    runtime.treePlanService.snapshot(it.plan.id)
                }
            }
            val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            completedToday = snapshots.associate { snapshot ->
                snapshot.plan.id.value to snapshot.actions.count { action ->
                    action.done && action.doneAt?.let { it in start until end } == true
                }
            }
            recentPlanRecord = snapshots.mapNotNull { snapshot ->
                snapshot.workLogs.maxByOrNull { it.loggedAt }?.asFocusRecord(snapshot)
            }.maxByOrNull { it.lastSeenMs }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            completedToday = emptyMap()
            recentPlanRecord = null
        }
    }
    val active = runtime.activeFocus
    val now = if (active != null) {
        @Suppress("UNUSED_VARIABLE") val tick = runtime.timerElapsedSeconds
        runtime.clock.nowMs()
    } else 0L
    val focus = remember(records, active, today, zone, now) {
        records?.let { summarizeHomeFocus(listOfNotNull(active) + it, today, zone, now) }
    }
    val cardStyle = LocalCardStyle.current.takeIf {
        runtime.uiPrefs.card != "bordered" || runtime.uiPrefs.radius != FOLLOW_THEME_RADIUS
    }
    CompositionLocalProvider(
        LocalHomeOverview provides HomeOverviewData(focus, readFailed, notes, completedToday, recentPlanRecord),
        LocalHomeCardStyle provides cardStyle,
        LocalSlotCardFrame provides { pluginStyle, body ->
            TrellisCardGroup(outlined = true, styleOverride = pluginStyle ?: cardStyle) {
                val padding = if (LocalForest.current) Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    else Modifier.padding(18.dp)
                Column(padding) { body() }
            }
        },
        content = content,
    )
}

/** Home actions share the glass secondary button and the mobile touch target. */
@Composable
internal fun HomeCardAction(label: String, onClick: () -> Unit) {
    if (LocalForest.current) {
        Row(Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Text(label, color = Forest.link)
            Text("  ›", color = Forest.link)
        }
    } else ChromeButton(label = label, onClick = onClick, filled = false, minHeight = 48.dp)
}

/** Cross-plan progress and recent focus, shared by desktop and phone. */
@Composable
internal fun HomeLearningOverview(runtime: AppRuntime) {
    val data = LocalHomeOverview.current
    val focus = data.focus
    val tokens = LocalTrellisTokens.current
    val scope = rememberCoroutineScope()
    val forest = LocalForest.current
    val plans = runtime.treePlanAll.filter {
        !it.plan.isArchived || (focus?.timeByPlan?.get(it.plan.id.value) ?: 0L) > 0
    }
    val recent = (focus?.recentPlanSlices?.firstOrNull { slice ->
        plans.any { it.plan.id.value == slice.session.planId && !it.plan.isArchived }
    }?.session ?: data.recentPlanRecord)?.takeIf { record ->
        plans.any { it.plan.id.value == record.planId && !it.plan.isArchived }
    }
    Column(verticalArrangement = Arrangement.spacedBy(tokens.space.m)) {
        if (recent != null) {
            val plan = plans.first { it.plan.id.value == recent.planId }
            val openPlan: () -> Unit = {
                scope.launch {
                    runtime.selectTreePlan(plan.plan.id)
                    runtime.treePlanSelection = recent.treeFocusNode()?.let { plan.plan.id to it }
                    runtime.currentTab = TAB_PLAN
                }
            }
            if (forest) {
                TrellisCardGroup(outlined = true, styleOverride = LocalHomeCardStyle.current) {
                    Row(Modifier.fillMaxWidth().clickable(onClick = openPlan).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val tint = Forest.plan(plan.plan.id.value)
                        Box(Modifier.size(48.dp).background(tint.copy(alpha = .12f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center) {
                            androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
                                val w = size.width
                                val folder = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(.08f*w, .2f*w)
                                    lineTo(.4f*w, .2f*w)
                                    lineTo(.5f*w, .32f*w)
                                    lineTo(.92f*w, .32f*w)
                                    lineTo(.92f*w, .84f*w)
                                    lineTo(.08f*w, .84f*w)
                                    close()
                                }
                                drawPath(folder, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),
                                    join = androidx.compose.ui.graphics.StrokeJoin.Round))
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("继续学习", style = tokens.type.meta, color = Forest.muted)
                            Text(recent.title.removePrefix(plan.plan.title + " / "), style = tokens.type.title,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (recent.title != plan.plan.title) Text(plan.plan.title, style = tokens.type.meta,
                                color = Forest.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("›", style = tokens.type.page, color = Forest.link)
                    }
                }
            } else BentoCard(title = "继续学习", trailing = { HomeCardAction("打开", openPlan) }) {
                Text(recent.title, style = tokens.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (recent.title != plan.plan.title) {
                    Text(plan.plan.title, style = tokens.type.meta, color = tokens.colors.ink3)
                }
            }
        }
        if (plans.isNotEmpty()) {
            BentoCard(title = "学习计划", trailing = {
                HomeCardAction("全部计划", onClick = { runtime.currentTab = TAB_PLAN })
            }) {
                val activeCount = plans.count { !it.plan.isArchived }
                if (!forest && activeCount > 0) Text("$activeCount 个进行中", style = tokens.type.meta, color = tokens.colors.ink3)
                if (!forest && focus?.timeByPlan?.isNotEmpty() == true) {
                    Text("本周专注分布", style = tokens.type.meta, color = tokens.colors.ink3)
                }
                var expanded by remember { mutableStateOf(false) }
                val hidden = if (forest && focus != null && focus.weekMs > 0 && !expanded)
                    plans.filter { (focus.timeByPlan[it.plan.id.value] ?: 0L) == 0L && it.doneActionCount == 0 }
                else emptyList()
                (plans - hidden.toSet()).sortedByDescending { focus?.timeByPlan?.get(it.plan.id.value) ?: 0L }.forEach { summary ->
                    val ms = focus?.timeByPlan?.get(summary.plan.id.value) ?: 0L
                    Column(Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(trellisRadius(ContentShape.Block, tokens.radius)))
                        .clickable {
                        scope.launch {
                            runtime.selectTreePlan(summary.plan.id)
                            runtime.treePlanSelection = null
                            runtime.currentTab = TAB_PLAN
                        }
                    }.heightIn(min = 48.dp).padding(vertical = tokens.space.s)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                            Text(summary.plan.title, Modifier.weight(1f), style = tokens.type.body,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (ms > 0L) Text(if (forest) focusDuration(ms).replace("′", "m") else focusDuration(ms), style = tokens.type.control, color = tokens.colors.accent)
                        }
                        if (ms > 0L && focus != null && focus.weekMs > 0) {
                            val fraction = (ms.toDouble() / focus.weekMs).coerceIn(0.0, 1.0).toFloat()
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.fillMaxWidth().height(if (forest) 8.dp else 4.dp)
                                .clip(RoundedCornerShape(trellisRadius(ContentShape.Micro, tokens.radius)))
                                .background(trellisFill(SurfaceKind.Flat, tokens.colors))) {
                                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                                    .clip(RoundedCornerShape(trellisRadius(ContentShape.Micro, tokens.radius)))
                                    .background(if (forest) Forest.plan(summary.plan.id.value) else tokens.colors.accent))
                            }
                        }
                        if (summary.doneActionCount > 0) {
                            val todayDone = data.completedTodayByPlan[summary.plan.id.value] ?: 0
                            val detail = buildList {
                                if (todayDone > 0) add("今日完成 $todayDone")
                                add("行动已完成 ${summary.doneActionCount}/${summary.actionCount}")
                            }.joinToString(" · ")
                            Text(detail, style = tokens.type.meta, color = tokens.colors.ink3)
                        }
                    }
                }
                if (hidden.isNotEmpty()) HomeCardAction("另有 ${hidden.size} 个计划") { expanded = true }
            }
        }
        if (focus != null && focus.days.any { it.totalMs > 0 }) {
            BentoCard(title = "最近七天", trailing = {
                HomeCardAction("活动", onClick = { runtime.openActivityDay(focus.today.toString()) })
            }) {
                val max = focus.days.maxOf { it.totalMs }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                    focus.days.forEach { day ->
                        Column(Modifier.weight(1f).clickable { runtime.openActivityDay(day.date.toString()) }
                            .semantics { contentDescription = "${day.date} · ${focusDuration(day.totalMs)}" },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.BottomCenter) {
                                val fraction = day.totalMs.toFloat() / max
                                if (day.totalMs > 0) Box(Modifier.fillMaxWidth(0.72f).height((fraction * 56).coerceAtLeast(3f).dp)
                                    .clip(RoundedCornerShape(trellisRadius(ContentShape.Micro, tokens.radius)))
                                    .background(if (forest && day.date != focus.today) Forest.historical else tokens.colors.accent))
                            }
                            Text(if (forest) day.date.dayOfMonth.toString() else "${day.date.monthValue}/${day.date.dayOfMonth}",
                                style = tokens.type.meta,
                                fontWeight = if (forest && day.date == focus.today) FontWeight.Bold else null,
                                color = if (day.date == focus.today) tokens.colors.accent else tokens.colors.ink3,
                                maxLines = 1)
                        }
                    }
                }
            }
        }
        if (data.updatedNotes > 0) {
            BentoCard(title = "知识积累", trailing = {
                HomeCardAction("笔记", onClick = { runtime.currentTab = TAB_KNOWLEDGE })
            }) {
                Text("今天更新 ${data.updatedNotes} 篇笔记", style = tokens.type.body)
            }
        }
    }
}
