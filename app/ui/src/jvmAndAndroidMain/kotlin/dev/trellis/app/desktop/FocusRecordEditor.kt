package dev.trellis.app.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.domain.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.PlanNodeRef
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val recordDateLabel = DateTimeFormatter.ofPattern("uuuu年M月d日")
private val recordTimeLabel = DateTimeFormatter.ofPattern("HH:mm")
private val recordTimeWithSeconds = DateTimeFormatter.ofPattern("HH:mm:ss")

internal fun focusRecordTimestamp(ms: Long, zone: ZoneId, date: LocalDate? = null, time: LocalTime? = null): Long? {
    val original = Instant.ofEpochMilli(ms).atZone(zone)
    val originalTime = original.toLocalTime()
    val pickedTime = if (time != null && time.hour == originalTime.hour && time.minute == originalTime.minute) originalTime else time
    val local = (date ?: original.toLocalDate()).atTime(pickedTime ?: originalTime)
    val offsets = zone.rules.getValidOffsets(local)
    val offset = original.offset.takeIf { it in offsets } ?: offsets.firstOrNull() ?: return null
    return local.toInstant(offset).toEpochMilli()
}

private data class FocusDateTimePick(val index: Int, val from: Boolean, val date: Boolean)

@Composable
internal fun FocusRecordEditor(
    runtime: AppRuntime,
    day: LocalDate,
    existing: FocusSession?,
    task: Task? = null,
    onDismiss: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val scope = rememberCoroutineScope()
    val zone = runtime.clock.zone
    // 只有从待办详情进来才锁目标；活动页点开一条旧的待办记录时，仍保持原来的「更换关联」入口。
    val taskBound = task != null
    val id = remember(existing?.id) { existing?.id ?: UUID.randomUUID().toString() }
    val initial = remember(existing?.id, day) {
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = if (day == runtime.clock.today()) runtime.clock.nowMs()
            else day.atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        existing?.intervals ?: listOf(FocusInterval(maxOf(dayStart, end - 30 * 60_000), end))
    }
    var intervals by remember(id, day) { mutableStateOf(initial) }
    var dateTimePick by remember(id) { mutableStateOf<FocusDateTimePick?>(null) }
    var title by remember(id) { mutableStateOf(existing?.title.orEmpty()) }
    var note by remember(id) { mutableStateOf(existing?.note.orEmpty()) }
    var target by remember(id, task?.id) {
        mutableStateOf(if (existing == null && task == null) runtime.selectedPlanFocusRecordTarget() else null)
    }
    val originalTarget = existing?.takeIf { it.taskRef.startsWith("tree:") }?.let { record ->
        record.planId?.let { planId ->
            FocusRecordTarget(TreePlanId(planId), record.treeFocusNode() ?: PlanNodeRef(PlanNodeKind.PLAN, planId), record.title, record.subtitle)
        }
    }
    var targets by remember { mutableStateOf<List<FocusRecordBranch>?>(null) }
    var expanded by remember { mutableStateOf<Set<PlanNodeRef>>(emptySet()) }
    var targetError by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(picking) {
        if (picking) {
            try {
                val trees = runtime.focusRecordTrees()
                targets = trees
                expanded = (target ?: originalTarget)?.let { selected -> trees.flatMap { it.pathTo(selected) }.toSet() }
                    ?: trees.singleOrNull()?.let { setOf(it.target.node) }.orEmpty()
                targetError = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                targetError = true
            }
        }
    }

    fun submit() {
        if (saving) return
        val selected = target
        if (existing == null && task == null && selected == null) {
            error = "请选择计划、主题或行动。"
            return
        }
        val parsed = if (deleting) emptyList() else {
            if (intervals.any { interval -> checkNotNull(interval.toMs) <= interval.fromMs }) {
                error = "结束时间须晚于开始时间。"
                return
            }
            val parsed = intervals.sortedBy { it.fromMs }
            val end = checkNotNull(parsed.last().toMs)
            if (end > runtime.clock.nowMs()) {
                error = "结束时间不能晚于现在。"
                return
            }
            parsed
        }
        saving = true
        error = null
        scope.launch {
            try {
                when {
                    deleting -> runtime.changeFocusRecord(checkNotNull(existing), delete = true)
                    existing == null -> if (task != null) {
                        runtime.addManualTaskFocusRecord(task, id, parsed, note.trim())
                    } else {
                        runtime.addManualFocusRecord(id, checkNotNull(selected), parsed, note.trim())
                    }
                    else -> runtime.changeFocusRecord(existing.copy(
                        title = if (existing.taskRef == "focus:") title.trim().ifBlank { "专注" } else existing.title,
                        intervals = parsed,
                        startedAt = parsed.first().fromMs,
                        lastSeenMs = checkNotNull(parsed.last().toMs),
                        note = note.trim(),
                    ), target = selected)
                }
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "保存失败，请重试。"
            } finally {
                saving = false
            }
        }
    }

    dateTimePick?.let { pick ->
        val interval = intervals[pick.index]
        val timestamp = if (pick.from) interval.fromMs else checkNotNull(interval.toMs)
        val local = Instant.ofEpochMilli(timestamp).atZone(zone)
        fun apply(value: Long?) {
            if (value == null) {
                error = "该日期的这个时间不存在，请另选时间。"
            } else {
                intervals = intervals.toMutableList().also {
                    it[pick.index] = if (pick.from) interval.copy(fromMs = value) else interval.copy(toMs = value)
                }
                error = null
            }
            dateTimePick = null
        }
        if (pick.date) {
            ActivityDatePicker(local.toLocalDate(), { dateTimePick = null }, showModeToggle = false) {
                apply(focusRecordTimestamp(timestamp, zone, date = it))
            }
        } else {
            FocusClockPicker(
                label = if (pick.from) "选择开始时间" else "选择结束时间",
                initial = local.toLocalTime(),
                onDismiss = { dateTimePick = null },
            ) { apply(focusRecordTimestamp(timestamp, zone, time = it)) }
        }
        return
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = t.colors.surfaceRaised,
        shape = RoundedCornerShape(t.radius.overlay),
        title = { Text(when {
            deleting -> "删除专注记录"
            picking -> "选择关联对象"
            existing != null -> "修改专注记录"
            else -> "补记专注"
        }, style = t.type.title) },
        text = {
            Column(
                Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(t.space.s),
            ) {
                when {
                    deleting -> Text("删除「${existing?.title}」的这段专注？")
                    picking -> {
                        when {
                            targetError -> Text("读取计划失败。")
                            targets == null -> Text("正在读取计划…")
                            targets.isNullOrEmpty() -> Text("还没有可关联的计划，请先在计划页创建。")
                            else -> targets.orEmpty().forEach { branch ->
                                FocusTargetBranch(
                                    branch, 0, target ?: originalTarget, expanded,
                                    onToggle = { node -> expanded = if (node in expanded) expanded - node else expanded + node },
                                    onSelect = { target = it; picking = false },
                                )
                            }
                        }
                    }
                    else -> {
                        if (taskBound) {
                            // 从待办进来：关联对象已经锁定，不进入只会列计划树的「选择关联对象」。
                            Text(task?.title ?: existing?.title ?: "待办", style = t.type.control)
                            Text("待办", style = t.type.meta, color = t.colors.ink3)
                        } else if (existing == null || runtime.planTreeEnabled) {
                            Text(target?.title ?: existing?.title ?: "尚未选择关联对象", style = t.type.control)
                            ChromeButton(
                                if (target != null || existing != null) "更换关联" else "选择关联对象",
                                onClick = { picking = true; error = null },
                                enabled = !saving,
                                filled = false,
                                minHeight = 48.dp,
                            )
                            (target?.subtitle ?: existing?.subtitle)?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = t.type.meta, color = t.colors.ink3)
                            }
                        }
                        if (existing?.taskRef == "focus:" && target == null) {
                            ChromeTextField(title, { title = it }, Modifier.fillMaxWidth(), placeholder = "专注名称")
                        } else if (existing != null && !taskBound && !runtime.planTreeEnabled) {
                            Text(existing.title, style = t.type.control)
                        }
                        intervals.forEachIndexed { index, interval ->
                            if (intervals.size > 1) Text("时段 ${index + 1}", style = t.type.caption)
                            FocusDateTimeRow("开始", interval.fromMs, zone, saving) { date ->
                                dateTimePick = FocusDateTimePick(index, from = true, date = date)
                            }
                            FocusDateTimeRow("结束", checkNotNull(interval.toMs), zone, saving) { date ->
                                dateTimePick = FocusDateTimePick(index, from = false, date = date)
                            }
                        }
                        ChromeTextField(note, { note = it }, Modifier.fillMaxWidth(), placeholder = "备注（可选）", enabled = !saving)
                    }
                }
                error?.let { Text(it, style = t.type.meta, color = t.colors.danger) }
            }
        },
        confirmButton = {
            if (!picking) TrellisButton(
                label = if (deleting) "删除" else "保存",
                onClick = ::submit,
                enabled = !saving && (existing != null || target != null || task != null),
                kind = if (deleting) TrellisButtonKind.Danger else TrellisButtonKind.Primary,
            )
        },
        dismissButton = {
            Row {
                if (!deleting && !picking && existing != null) {
                    ChromeTextLink("删除", { deleting = true; error = null }, enabled = !saving, danger = true)
                }
                ChromeTextLink(if (picking) "返回" else "取消", {
                    when {
                        picking -> picking = false
                        deleting -> { deleting = false; error = null }
                        else -> onDismiss()
                    }
                }, enabled = !saving)
            }
        },
    )
}

@Composable
private fun FocusTargetBranch(
    branch: FocusRecordBranch,
    depth: Int,
    selected: FocusRecordTarget?,
    expanded: Set<PlanNodeRef>,
    onToggle: (PlanNodeRef) -> Unit,
    onSelect: (FocusRecordTarget) -> Unit,
) {
    val target = branch.target
    val open = target.node in expanded
    TreeLocationRow(
        title = target.title,
        depth = depth,
        selected = selected?.planId == target.planId && selected.node == target.node,
        onSelect = { onSelect(target) },
        expanded = open,
        onToggle = if (branch.children.isEmpty()) null else ({ onToggle(target.node) }),
        kindLabel = when (target.node.kind) {
            PlanNodeKind.PLAN -> "计划"
            PlanNodeKind.THEME -> "主题"
            PlanNodeKind.ACTION -> "行动"
        },
    )
    if (open) branch.children.forEach { child ->
        FocusTargetBranch(child, depth + 1, selected, expanded, onToggle, onSelect)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusDateTimeRow(label: String, ms: Long, zone: ZoneId, saving: Boolean, onPick: (Boolean) -> Unit) {
    val t = LocalTrellisTokens.current
    val local = Instant.ofEpochMilli(ms).atZone(zone)
    Column(verticalArrangement = Arrangement.spacedBy(t.space.xs)) {
        Text(label, style = t.type.meta)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(t.space.xs)) {
            ChromeButton(local.format(recordDateLabel), { onPick(true) }, enabled = !saving, filled = false,
                accessibilityLabel = "选择${label}日期")
            val timeFormat = if (local.second == 0) recordTimeLabel else recordTimeWithSeconds
            ChromeButton(local.format(timeFormat), { onPick(false) }, enabled = !saving, filled = false,
                accessibilityLabel = "选择${label}时间")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FocusClockPicker(label: String, initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val t = LocalTrellisTokens.current
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(0.94f),
            color = t.colors.surfaceRaised,
            shape = RoundedCornerShape(t.radius.overlay),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, style = t.type.title)
                Spacer(Modifier.height(t.space.m))
                TimePicker(state = state, layoutType = TimePickerLayoutType.Vertical)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ChromeTextLink("取消", onDismiss)
                    TrellisButton("确定", { onPick(LocalTime.of(state.hour, state.minute)) }, kind = TrellisButtonKind.Primary)
                }
            }
        }
    }
}
