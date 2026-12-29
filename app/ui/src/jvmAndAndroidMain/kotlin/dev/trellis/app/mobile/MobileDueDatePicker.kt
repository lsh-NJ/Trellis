package dev.trellis.app.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.app.desktop.ContentShape
import dev.trellis.app.desktop.LocalTrellisTokens
import dev.trellis.app.desktop.trellisRadius
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * 待办日期：从「今天 / 明天 / 下周(+7 天) / 清空」四个固定按钮，改成一份跟随日历的日期弹层。
 *
 * 这里只放日期算法与纯 UI，不碰持久化：选中后谁去保存由 TodayPage 决定。
 */

/** 下一个周一（不是简单的 +7 天）。 */
internal fun nextMonday(today: LocalDate): LocalDate =
    today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))

internal data class QuickDueDate(val label: String, val date: LocalDate)

/** 快捷日：今天、明天、下周一；跟明天撞车（今天是周日）时不重复塞一项。 */
internal fun quickDueDates(today: LocalDate): List<QuickDueDate> = buildList {
    add(QuickDueDate("今天", today))
    add(QuickDueDate("明天", today.plusDays(1)))
    val monday = nextMonday(today)
    if (monday != today.plusDays(1)) add(QuickDueDate("下周一", monday))
}

/** 快捷卡的副行：12/29 周二。 */
internal fun dueDateQuickMeta(date: LocalDate): String =
    date.monthValue.toString() + "/" + date.dayOfMonth.toString() + " " + weekdayOnly(date)

/** 详情/入口文案：今天 · 12月29日 周二；不是今天时只留绝对日期（近的说 昨天）。 */
internal fun dueDateWithWeekday(date: LocalDate, today: LocalDate): String {
    val absolute = date.monthValue.toString() + "月" + date.dayOfMonth + "日 " + weekdayOnly(date)
    val relative = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> null
    }
    return if (relative == null) absolute else relative + " · " + absolute
}

/** 主按钮文案：排到今天 / 排到明天 / 排到 1月4日。 */
internal fun dueDateActionLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "排到今天"
    today.plusDays(1) -> "排到明天"
    else -> "排到 " + date.monthValue + "月" + date.dayOfMonth + "日"
}

/** 一整月按周一分栏，前后补齐到完整周。 */
internal fun dueMonthGrid(month: YearMonth): List<LocalDate> {
    val first = month.atDay(1)
    val start = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val days = ((first.dayOfWeek.value - 1) + month.lengthOfMonth() + 6) / 7 * 7
    return (0 until days).map { start.plusDays(it.toLong()) }
}

/** 日期入口（输入框下方 / 详情一行）。指向同一个月历弹层。 */
@Composable
internal fun DueDateChip(
    date: LocalDate?,
    today: LocalDate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    val forest = LocalForest.current
    val background = if (forest) Forest.secondary else MaterialTheme.colorScheme.secondaryContainer
    val foreground = if (forest) Forest.onSecondary else MaterialTheme.colorScheme.onSecondaryContainer
    val shape = RoundedCornerShape(trellisRadius(ContentShape.SingleLine, tokens.radius))
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Touch)
            .clip(shape)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.DateRange,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = date?.let { dueDateWithWeekday(it, today) } ?: "选择日期",
            style = tokens.type.meta.copy(fontWeight = FontWeight.SemiBold),
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("›", style = MaterialTheme.typography.titleMedium, color = foreground.copy(alpha = 0.75f))
    }
}

/** 添加框与任务详情共用的「排到哪天」弹层内容。 */
@Composable
internal fun DueDatePickerContent(
    taskTitle: String,
    current: LocalDate?,
    today: LocalDate,
    onPick: (LocalDate?) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    var selected by remember(current, today) { mutableStateOf(current ?: today) }
    var month by remember(current, today) { mutableStateOf(YearMonth.from(current ?: today)) }
    val days = remember(month) { dueMonthGrid(month) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gap.xl).padding(bottom = Gap.xxl)) {
        SheetHeading("排到哪天", taskTitle)
        Spacer(Modifier.height(Gap.l))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            quickDueDates(today).forEach { quick ->
                QuickDateTile(
                    label = quick.label,
                    meta = dueDateQuickMeta(quick.date),
                    selected = quick.date == selected,
                    modifier = Modifier.weight(1f),
                    onClick = { selected = quick.date; month = YearMonth.from(quick.date) },
                )
            }
        }
        Spacer(Modifier.height(Gap.m))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PhoneButton("‹", { month = month.minusMonths(1) }, filled = false, accessibilityLabel = "上个月")
            Text(
                month.year.toString() + "年" + month.monthValue + "月",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            PhoneButton("›", { month = month.plusMonths(1) }, filled = false, accessibilityLabel = "下个月")
        }
        Spacer(Modifier.height(Gap.xs))
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Text(
                    label,
                    style = tokens.type.caption,
                    color = tokens.colors.ink3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        days.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    val isSelected = date == selected
                    val inMonth = YearMonth.from(date) == month
                    val isToday = date == today && inMonth
                    Box(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clickable {
                                selected = date
                                if (!inMonth) month = YearMonth.from(date)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                                .border(
                                    width = if (isToday && !isSelected) 1.5.dp else 0.dp,
                                    color = if (isToday && !isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                style = tokens.type.body.copy(
                                    fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isToday -> MaterialTheme.colorScheme.primary
                                    !inMonth -> tokens.colors.ink3.copy(alpha = 0.45f)
                                    else -> tokens.colors.ink
                                },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Gap.m))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically) {
            if (current != null) {
                PhoneButton("清除日期", { onPick(null) }, filled = false)
            }
            PhoneButton(
                dueDateActionLabel(selected, today),
                { onPick(selected) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickDateTile(
    label: String,
    meta: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(trellisRadius(ContentShape.Block, tokens.radius))
    Column(
        modifier
            .height(58.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else LocalCardColor.current,
            )
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else tokens.colors.rule,
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            style = tokens.type.meta.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else tokens.colors.ink,
        )
        Text(
            meta,
            style = tokens.type.caption,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else tokens.colors.ink3,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DueDatePickerSheet(
    taskTitle: String,
    current: LocalDate?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        DueDatePickerContent(taskTitle = taskTitle, current = current, today = today, onPick = onPick)
    }
}
