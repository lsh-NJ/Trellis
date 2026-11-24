package dev.trellis.app.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.GoalView
import dev.trellis.domain.plan.MilestoneView
import dev.trellis.domain.plan.LearningPlanInfo

/**
 * 目标 / 项目二级页：从计划页头部的「目标」按钮进来。
 *
 * 这里只做三件事：看目标（含里程碑、关联的计划）、勾里程碑、建新目标/加里程碑。
 * 不做甘特图、不做进度百分比——目标的意义是「这件事为什么做、做完算什么样」，
 * 具体哪天做哪一件在计划页。
 */
@Composable
internal fun GoalScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    val colors = tokens.colors
    val goals = runtime.goals
    val active = goals.filter { it.status != "archived" }
    val archived = goals.filter { it.status == "archived" }
    var showCreate by remember { mutableStateOf(false) }
    var milestoneFor by remember { mutableStateOf<GoalView?>(null) }

    // A-08：二级页正文统一 980dp 居中（一级页是 1120）。外壳已经给了 1120 + 20dp 内边距，
    // 这里只把「二级页」再收窄一档并居中；卡片不再各自 widthIn，避免叠罗汉。
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                // 先 widthIn 再 fillMaxWidth：反过来的话 fillMaxWidth 会先把宽度钉死，
                // widthIn 的 max 会被压回外层上限，980 根本不生效（Compose 的 modifier 顺序坑）。
                .widthIn(max = SecondaryPageContentMaxWidthDp.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(tokens.space.m),
        ) {
            ChromeSecondaryHeader(
                title = "目标",
                subtitle = "先想清楚要什么，再让计划按这个目标排。",
                onBack = { runtime.closeGoalScreen() },
                trailing = {
                    ChromeTextLink("新建目标", onClick = { showCreate = true })
                },
            )
            runtime.goalMessage?.let { message ->
                Text(message, style = tokens.type.caption, color = colors.ink2)
            }
            if (goals.isEmpty()) {
                Text(
                    "还没有目标。目标是「为什么要学、做完算什么样」；计划和周表挂在目标下面。",
                    style = tokens.type.body,
                    color = colors.ink2,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(tokens.space.m)) {
                    Text("进行中 · ${active.size}", style = tokens.type.meta, color = colors.ink2)
                    active.forEach { goal ->
                        GoalCard(goal, runtime, onAddMilestone = { milestoneFor = goal })
                    }
                }
                if (archived.isNotEmpty()) {
                    Spacer(Modifier.height(tokens.space.s))
                    Column(verticalArrangement = Arrangement.spacedBy(tokens.space.m)) {
                        Text("已归档 · ${archived.size}", style = tokens.type.meta, color = colors.ink3)
                        archived.forEach { goal -> GoalCard(goal, runtime, onAddMilestone = null) }
                    }
                }
            }
            Spacer(Modifier.height(tokens.space.l))
        }
    }

    if (showCreate) {
        CreateGoalDialog(
            // C-26：校验失败/后端拒绝时不关弹窗、输入不清空，错误写在弹窗里；
            // 只有真的建成（runtime 返回新目标 id）才关。
            onSubmit = { title, kind, success, deadline ->
                val created = runtime.createGoal(
                    title = title,
                    kind = kind,
                    intent = "",
                    success = success,
                    deadline = deadline,
                )
                if (created != null) {
                    showCreate = false
                    null
                } else {
                    runtime.goalMessage ?: "目标没建成，检查一下输入。"
                }
            },
            onDismiss = { showCreate = false },
        )
    }
    milestoneFor?.let { goal ->
        AddMilestoneDialog(
            goalTitle = goal.title,
            onSubmit = { title, deadline ->
                // C-26：里程碑接口不返回结果，用「目标下的里程碑条数变没变」判断成功，
                // 失败时保留弹窗和输入，把错误就地显示。
                val before = runtime.goals.firstOrNull { it.id == goal.id }?.milestones.orEmpty().size
                runtime.addGoalMilestone(goal.id, title, deadline)
                val after = runtime.goals.firstOrNull { it.id == goal.id }?.milestones.orEmpty().size
                if (after > before) {
                    milestoneFor = null
                    null
                } else {
                    runtime.goalMessage ?: "里程碑没加上，检查一下输入。"
                }
            },
            onDismiss = { milestoneFor = null },
        )
    }
}

@Composable
private fun GoalCard(
    goal: GoalView,
    runtime: AppRuntime,
    onAddMilestone: (() -> Unit)?,
) {
    val tokens = LocalTrellisTokens.current
    val colors = tokens.colors
    val doneCount = goal.milestones.count { it.status == "done" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 版心宽度由页面统一限 SecondaryPageContentMaxWidthDp（A-08）；卡片不再叠 widthIn。
            .clip(RoundedCornerShape(tokens.radius.card))
            // 卡片边界读配色方案的 outlineVariant（装配层保证对 surface 与页面底 ≥3:1）；
            // 发丝线 rule 只给分隔线用，拿它描卡片边会让卡片重新溶进背景（A-01 余量）。
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(tokens.radius.card))
            .padding(tokens.space.l),
        verticalArrangement = Arrangement.spacedBy(tokens.space.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 标题占满中间、最多两行：目标名常常很长，不给它 weight 会把右边的
            // 「加里程碑 / 归档」挤到 0 宽（窄窗口下甚至完全点不到）。
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    goal.title,
                    style = tokens.type.title,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                    Text(
                        if (goal.kind == "project") "项目" else "目标",
                        style = tokens.type.caption,
                        color = colors.ink3,
                    )
                    goal.deadline?.let { Text("截止 $it", style = tokens.type.caption, color = colors.ink3) }
                }
            }
            Spacer(Modifier.width(tokens.space.m))
            if (onAddMilestone != null) {
                ChromeTextLink("加里程碑", onClick = onAddMilestone)
                Spacer(Modifier.width(tokens.space.s))
            }
            ChromeTextLink(
                if (goal.status == "archived") "恢复" else "归档",
                onClick = {
                    runtime.setGoalStatus(goal.id, if (goal.status == "archived") "active" else "archived")
                },
            )
        }
        if (goal.success.isNotBlank()) {
            Text("验收：" + goal.success, style = tokens.type.body, color = colors.ink2)
        }
        if (goal.intent.isNotBlank() && goal.intent.trim() != goal.title.trim() && goal.intent.trim() != goal.success.trim()) {
            Text("为了：" + goal.intent, style = tokens.type.body, color = colors.ink2)
        }
        if (goal.milestones.isNotEmpty()) {
            Text(
                "里程碑 $doneCount/${goal.milestones.size}",
                style = tokens.type.meta,
                color = colors.ink2,
            )
            goal.milestones.forEach { milestone ->
                MilestoneRow(milestone, runtime)
            }
        }
        if (goal.plans.isNotEmpty()) {
            Text("关联计划", style = tokens.type.meta, color = colors.ink3)
            goal.plans.forEach { plan -> PlanRow(plan, runtime) }
        }
        if (goal.status == "archived") {
            Text("已归档：不再接新计划，历史保留。", style = tokens.type.caption, color = colors.ink3)
        }
    }
}

@Composable
private fun MilestoneRow(milestone: MilestoneView, runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val colors = tokens.colors
    val done = milestone.status == "done"
    // C-09：删除里程碑此前点一下就直接消失，没有确认、也不是危险色。
    // 里程碑是「验收节点」，删错了要重新写一遍，所以这里加二次确认。
    var confirmDelete by remember(milestone.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = done,
            onCheckedChange = {
                if (done) runtime.uncompleteGoalMilestone(milestone.id)
                else runtime.completeGoalMilestone(milestone.id)
            },
        )
        // C-27：长标题要能被省略，不能把「删除」挤出屏幕。
        Text(
            milestone.title,
            style = tokens.type.body,
            color = if (done) colors.ink3 else colors.ink,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        milestone.deadline?.let {
            Spacer(Modifier.width(tokens.space.s))
            Text(it, style = tokens.type.caption, color = colors.ink3, maxLines = 1)
        }
        Spacer(Modifier.width(tokens.space.s))
        // danger = true：删除是破坏性动作，用 error 色和普通文字链区分。
        ChromeTextLink("删除", danger = true, onClick = { confirmDelete = true })
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这个里程碑？") },
            text = {
                Text(
                    "「" + milestone.title + "」删除后不会出现在目标里，也没有撤销入口。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                ChromeButton(
                    label = "确认删除",
                    destructive = true,
                    onClick = {
                        confirmDelete = false
                        runtime.removeGoalMilestone(milestone.id)
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("取消", onClick = { confirmDelete = false })
            },
        )
    }
}

@Composable
private fun PlanRow(plan: LearningPlanInfo, runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val colors = tokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.card))
            .clickable { runtime.openPlanNode(plan.id) }
            .padding(vertical = tokens.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // C-27：计划名同样可能很长，给标题 weight + 省略，状态固定在右侧。
        Text(
            plan.title,
            style = tokens.type.body,
            color = colors.ink,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(tokens.space.s))
        // 状态用中文：卡片上直接露 `active` 会被当成没翻译的漏网字段（验收 P1）。
        Text(planStatusLabel(plan.status), style = tokens.type.caption, color = colors.ink3)
    }
}

private fun planStatusLabel(status: String): String = when (status) {
    "active" -> "进行中"
    "paused" -> "暂停"
    "ended" -> "已结束"
    "abandoned" -> "已放弃"
    "planned" -> "已排"
    else -> status
}

/**
 * C-26：目标/里程碑弹窗的本地校验。
 *
 * 标题必填；截止日期可以留空，写了就必须是 `YYYY-MM-DD`（后端也只认这个）。
 * 返回 null 表示可以提交；校验失败时调用点把文案显示在弹窗里并保留输入。
 */
internal fun goalFormError(title: String, deadline: String): String? {
    if (title.isBlank()) return "标题不能为空。"
    val trimmed = deadline.trim()
    if (trimmed.isNotEmpty() && runCatching { java.time.LocalDate.parse(trimmed) }.isFailure) {
        return "截止日期要写成 YYYY-MM-DD（例如 2027-05-01）。"
    }
    return null
}

@Composable
private fun CreateGoalDialog(
    /** 成功返回 null；失败返回要就地显示的错误文案（C-26）。 */
    onSubmit: (title: String, kind: String, success: String, deadline: String?) -> String?,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("goal") }
    var success by remember { mutableStateOf("") }
    var deadline by remember { mutableStateOf("") }
    // C-26：错误在弹窗内就地显示，弹窗不因为校验失败而关闭/清空输入。
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建目标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题（这件事叫什么）") },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChromeTextLink(
                        if (kind == "goal") "· 目标" else "目标",
                        onClick = { kind = "goal" },
                    )
                    ChromeTextLink(
                        if (kind == "project") "· 项目" else "项目",
                        onClick = { kind = "project" },
                    )
                }
                OutlinedTextField(
                    value = success,
                    onValueChange = { success = it },
                    label = { Text("验收（怎么算做到了）") },
                    minLines = 2,
                )
                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text("截止日期（可选，2027-05-01）") },
                    singleLine = true,
                )
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            ChromeTextLink(
                "建好",
                onClick = {
                    val localError = goalFormError(title, deadline)
                    error = if (localError != null) {
                        localError
                    } else {
                        onSubmit(title.trim(), kind, success.trim(), deadline.trim().ifBlank { null })
                    }
                },
            )
        },
        dismissButton = { ChromeTextLink("取消", onClick = onDismiss) },
    )
}

@Composable
private fun AddMilestoneDialog(
    goalTitle: String,
    /** 成功返回 null；失败返回要就地显示的错误文案（C-26）。 */
    onSubmit: (title: String, deadline: String?) -> String?,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var deadline by remember { mutableStateOf("") }
    // C-26：错误就地显示；失败时弹窗保留、输入不清空。
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("给「$goalTitle」加里程碑") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("里程碑（做完什么算迈过一步）") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text("截止日期（可选）") },
                    singleLine = true,
                )
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            ChromeTextLink(
                "加上",
                onClick = {
                    val localError = goalFormError(title, deadline)
                    error = if (localError != null) {
                        localError
                    } else {
                        onSubmit(title.trim(), deadline.trim().ifBlank { null })
                    }
                },
            )
        },
        dismissButton = { ChromeTextLink("取消", onClick = onDismiss) },
    )
}
