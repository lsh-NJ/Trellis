package dev.trellis.app.checkin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

internal enum class Panel(val title: String) {
    LINKS("关联计划"), DETAIL("卡片详情"), EDIT("编辑卡片"), HISTORY("历史记录"), RULE("打卡规则"),
    ARCHIVE("归档卡片"), REOPEN("重新开启"), INTERRUPT("记录中断"), RESTART("重新开始")
}

@Composable
internal fun CheckInPanel(
    model: CheckInRuntime,
    card: CheckInCard?,
    panel: Panel,
    onPanel: (Panel) -> Unit,
    onClose: () -> Unit,
    onCreated: () -> Unit,
    source: CheckInLink? = null,
) {
    val scope = rememberCoroutineScope()
    val stamp = remember(card?.id) { model.stamp }
    fun dismiss() {
        if (!model.saving) {
            model.error = null
            onClose()
        }
    }
    fun submit(command: CheckInCommand) {
        scope.launch {
            val request = if (command is Create && source != null) command.copy(links = setOf(source)) else command
            if (model.save(card, request, stamp)) {
                when {
                    card == null -> { onCreated(); onClose() }
                    panel == Panel.HISTORY || panel == Panel.LINKS -> Unit
                    command is Lifecycle -> onClose()
                    else -> onPanel(Panel.DETAIL)
                }
            }
        }
    }
    Dialog(onDismissRequest = ::dismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (source != null) "创建并关联" else if (card == null) "新建打卡" else panel.title, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    if (card != null && panel != Panel.DETAIL) {
                        TextButton({ model.error = null; onPanel(Panel.DETAIL) }, enabled = !model.saving) { Text("返回") }
                    }
                    TextButton(::dismiss, enabled = !model.saving) { Text("关闭") }
                }
                model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (model.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                key(panel) {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (panel == Panel.EDIT) CardEditor(card, stamp, model.saving, ::submit)
                        else if (card != null) when (panel) {
                            Panel.LINKS -> CardLinks(model, card, ::submit)
                            Panel.DETAIL -> {
                                Details(card, onPanel) { submit(Confirm(card.today.date)) }
                                if (!card.archived && (model.treeEnabled || card.settings.links.isNotEmpty())) {
                                    TextButton({ onPanel(Panel.LINKS) }) { Text("关联计划 · " + card.settings.links.size) }
                                }
                            }
                            Panel.HISTORY -> History(model, card, ::submit)
                            Panel.RULE -> ChangeRule(card, model.saving, ::submit)
                            else -> {
                                val (action, message) = when (panel) {
                                    Panel.ARCHIVE -> Transition.ARCHIVE to "归档后停止累计，历史记录将保留。"
                                    Panel.REOPEN -> Transition.REOPEN to "保留累计天数，重新计算连续天数。当天归档又开启的卡片从明天开始。"
                                    Panel.INTERRUPT -> Transition.INTERRUPT to "今天不计入坚持天数，连续记录将中断。最早明天可以重新开始。"
                                    Panel.RESTART -> Transition.RESTART to "从今天开始新的一段，之前的累计天数保留。"
                                    else -> error("无效操作")
                                }
                                Text(card.settings.name, fontWeight = FontWeight.Bold)
                                Text(message)
                                Button({ submit(Lifecycle(action)) }, enabled = !model.saving) { Text("确认" + panel.title) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Details(card: CheckInCard, show: (Panel) -> Unit, confirm: () -> Unit) {
    CheckInCardFace(card, { show(Panel.HISTORY) }, confirm, Modifier.fillMaxWidth())
    Text(card.settings.name, fontWeight = FontWeight.Bold)
    if (card.settings.description.isNotBlank()) Text(card.settings.description)
    val continuous = card.settings.mode == CheckInMode.CONTINUOUS
    Text(if (continuous) "持续坚持" else "每日确认 · " + cycle(card.settings.weekdays))
    if (card.nextWeekdays != card.settings.weekdays) Text("明天起 · " + cycle(card.nextWeekdays))
    Text("最长连续 ${card.longest} 天    本月 ${card.monthTotal} 天")
    val waiting = card.periodStart > card.today.date
    if (waiting) Text("${card.periodStart} 开始新的记录")
    Row {
        TextButton({ show(Panel.HISTORY) }) { Text("历史记录") }
        if (!card.archived) {
            TextButton({ show(Panel.EDIT) }) { Text("编辑") }
            if (!continuous) TextButton({ show(Panel.RULE) }) { Text("调整规则") }
        }
    }
    HorizontalDivider()
    Row {
        if (card.archived) Button({ show(Panel.REOPEN) }) { Text("重新开启") }
        else {
            if (continuous && !waiting) {
                val action = if (card.interrupted) Panel.RESTART else Panel.INTERRUPT
                TextButton({ show(action) }, enabled = card.today.state != DayState.INTERRUPTED) { Text(action.title) }
            }
            TextButton({ show(Panel.ARCHIVE) }, enabled = !waiting) { Text("归档") }
        }
    }
    if (card.today.state == DayState.INTERRUPTED && !card.archived) Text("今天已中断，最早明天重新开始。")
}

private const val WEEK = "一二三四五六日"
private fun cycle(days: Set<Int>) = if (days.size == 7) "每天" else
    "每周" + days.sorted().joinToString("、") { WEEK[it - 1].toString() }

@Composable
private fun WeekSelector(days: Set<Int>, update: (Set<Int>) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        WEEK.forEachIndexed { i, name ->
            val day = i + 1
            val active = day in days
            val palette = MaterialTheme.colorScheme
            Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(9.dp))
                .background(if (active) palette.primary else palette.surfaceVariant)
                .semantics { selected = active }
                .clickable { update(if (active) days - day else days + day) }, contentAlignment = Alignment.Center) {
                Text(name.toString(), color = if (active) palette.onPrimary else palette.onSurfaceVariant)
            }
        }
    }
    if (days.isEmpty()) Text("至少选择一天", color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ChangeRule(card: CheckInCard, saving: Boolean, submit: (CheckInCommand) -> Unit) {
    var days by remember { mutableStateOf(card.nextWeekdays) }
    var switch by remember { mutableStateOf(false) }
    Text(card.settings.name, fontWeight = FontWeight.Bold)
    if (card.canChangeMode) FilterChip(switch, { switch = !switch }, { Text("改为持续坚持") })
    if (switch) Text("从 ${card.settings.start} 起按自然日连续累计，保存后无法切回每日确认。")
    else {
        Text("选择应打卡日，明天起生效。今天和过去的记录不变。")
        WeekSelector(days) { days = it }
    }
    Button({ submit(if (switch) ChangeMode(CheckInMode.CONTINUOUS) else Schedule(days)) },
        enabled = !saving && (switch || days.isNotEmpty() && days != card.nextWeekdays)) { Text("保存规则") }
}

@Composable
private fun CardEditor(card: CheckInCard?, today: String, saving: Boolean, submit: (CheckInCommand) -> Unit) {
    val initial = card?.settings
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var start by remember { mutableStateOf(initial?.start ?: today) }
    var mode by remember { mutableStateOf(initial?.mode ?: CheckInMode.DAILY) }
    var days by remember { mutableStateOf((1..7).toSet()) }
    var icon by remember { mutableStateOf(initial?.icon ?: "book") }
    var color by remember { mutableStateOf(initial?.color ?: "mint") }
    val date = runCatching { LocalDate.parse(start) }.getOrNull()
    val valid = date != null && date.year in 1..9999 && start <= today
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("打卡名称") })
    OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), maxLines = 3, label = { Text("说明（可选）") })
    if (initial == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CheckInMode.entries.forEach { item ->
                FilterChip(mode == item, { mode = item }, { Text(if (item == CheckInMode.DAILY) "每日确认" else "持续坚持") })
            }
        }
        if (mode == CheckInMode.DAILY) WeekSelector(days) { days = it }
        else Text("从开始日期起自动累计。长按仅标记主动确认，中断需单独记录。", fontSize = 13.sp)
        OutlinedTextField(start, { start = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, isError = !valid,
            label = { Text("开始日期（YYYY-MM-DD）") })
        if (!valid) Text("请输入有效日期，不能晚于今天", color = MaterialTheme.colorScheme.error)
    }
    val accent = cardPalette(color).accent
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        checkInColors.forEach { (key, tint) ->
            Box(Modifier.size(30.dp).clip(CircleShape).background(tint)
                .semantics { contentDescription = key; selected = color == key }
                .clickable { color = key }, contentAlignment = Alignment.Center) {
                if (color == key) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
    duotonePaths.keys.chunked(8).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { key ->
                CheckInIcon(key, accent, Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (key == icon) accent.copy(alpha = .16f) else Color.Transparent)
                    .semantics { contentDescription = key; selected = key == icon }
                    .clickable { icon = key }.padding(5.dp))
            }
        }
    }
    Button({
        submit(if (initial == null) Create(name.trim(), start, mode,
            if (mode == CheckInMode.DAILY) days else (1..7).toSet(), icon, color, description.trim())
        else Edit(name.trim(), icon, color, description.trim()))
    }, Modifier.fillMaxWidth(), enabled = !saving && name.isNotBlank() && valid &&
        (mode == CheckInMode.CONTINUOUS || days.isNotEmpty())) {
        Text(if (initial == null) "创建打卡" else "保存修改")
    }
}

@Composable
internal fun History(model: CheckInRuntime, card: CheckInCard, submit: (CheckInCommand) -> Unit) {
    val today = LocalDate.parse(card.today.date)
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var days by remember { mutableStateOf(emptyList<CheckInDay>()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(month, card, model.saving) {
        if (!model.saving) days = model.month(card.id, month).orEmpty()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ days = emptyList(); chosen = null; month = month.minusMonths(1) },
            enabled = month > YearMonth.parse(card.settings.start.take(7))) { Text("上月") }
        Text(month.toString(), Modifier.weight(1f), fontWeight = FontWeight.Bold)
        TextButton({ days = emptyList(); chosen = null; month = month.plusMonths(1) },
            enabled = month < YearMonth.from(today)) { Text("下月") }
    }
    val palette = cardPalette(card.settings.color)
    Row(Modifier.fillMaxWidth()) {
        WEEK.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it.toString()) } }
    }
    val offset = month.atDay(1).dayOfWeek.value - 1
    repeat((offset + month.lengthOfMonth() + 6) / 7) { row ->
        Row(Modifier.fillMaxWidth()) {
            repeat(7) { col ->
                val i = row * 7 + col - offset
                val day = days.getOrNull(i)
                Box(Modifier.weight(1f).height(38.dp).padding(1.dp), contentAlignment = Alignment.Center) {
                    if (day != null) {
                        val done = day.state == DayState.DONE
                        val shape = RoundedCornerShape(8.dp)
                        Box(Modifier.fillMaxSize().clip(shape)
                            .background(if (done) palette.spine else Color.Transparent)
                            .then(if (day.date == chosen) Modifier.border(1.dp, palette.accent, shape) else Modifier)
                            .clickable { chosen = day.date }, contentAlignment = Alignment.Center) {
                            Text((i + 1).toString() + when {
                                day.backfilled -> "·"
                                card.settings.mode == CheckInMode.CONTINUOUS && day.confirmationIds.isNotEmpty() -> "✓"
                                else -> ""
                            }, color = when (day.state) {
                                DayState.DONE -> palette.accent
                                DayState.MISSED, DayState.PENDING -> palette.ink
                                else -> palette.muted.copy(alpha = .55f)
                            })
                        }
                    }
                }
            }
        }
    }
    val item = days.firstOrNull { it.date == chosen }
    if (item == null) Text("选择日期查看记录。带点为补签，✓ 为主动确认。", fontSize = 13.sp)
    else {
        val action = historyAction(card, item)
        Text(item.date + "  " + when (item.state) {
            DayState.DONE -> if (item.backfilled) "已补签" else "已达成"
            DayState.MISSED -> "漏签"
            DayState.REST -> "休息日"
            DayState.PENDING -> "待确认"
            DayState.INTERRUPTED -> "中断日"
            DayState.FUTURE -> "未来日期"
            DayState.OUTSIDE -> "不在记录期间"
        })
        if (action != null) Button({ submit(action) }, enabled = !model.saving) {
            Text(when (action) {
                is Undo -> if (card.settings.mode == CheckInMode.CONTINUOUS) "撤销主动确认" else "撤销打卡"
                is Confirm -> if (action.backfill) "确认补签" else "确认今天"
                else -> error("无效日期操作")
            })
        }
    }
}

internal fun historyAction(card: CheckInCard, day: CheckInDay): CheckInCommand? = when {
    card.archived || day.date > card.today.date -> null
    day.confirmationIds.isNotEmpty() -> Undo(day.date, day.confirmationIds)
    day.date == card.today.date && card.canConfirm() -> Confirm(day.date)
    day.state == DayState.MISSED && day.date < card.today.date -> Confirm(day.date, backfill = true)
    else -> null
}
