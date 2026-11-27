package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreeMilestone
import dev.trellis.domain.plan.tree.TreePlanSummary
import dev.trellis.domain.plan.tree.TreeTheme
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreeWorkLog
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

// 页面部分已迁到 TreePlanPage.kt（v2 重做）；这里只保留对话框和小工具。

@Composable
internal fun TreePlanDocDialog(runtime: AppRuntime, onDismiss: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    var text by remember { mutableStateOf(runtime.treePlanDoc.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = {
            Text("计划文档", style = tokens.type.title, color = tokens.colors.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                Text(
                    "Agent 依据这份文档建主题和行动；不确定的地方写清目标与验收即可。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                BasicTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(tokens.radius.card))
                        .background(tokens.colors.surface)
                        .padding(tokens.space.m),
                    textStyle = tokens.type.body.merge(TextStyle(color = tokens.colors.ink)),
                    cursorBrush = SolidColor(tokens.colors.accent),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                "用 Markdown 写计划文档…",
                                style = tokens.type.meta,
                                color = tokens.colors.ink3,
                            )
                        }
                        inner()
                    },
                )
                error?.let {
                    Text(it, style = tokens.type.meta, color = tokens.colors.danger)
                }
            }
        },
        confirmButton = {
            TrellisButton(
                label = if (saving) "保存中…" else "保存",
                onClick = {
                    if (saving) return@TrellisButton
                    saving = true
                    scope.launch {
                        val ok = runtime.saveTreePlanDoc(text)
                        saving = false
                        if (ok) onDismiss() else error = runtime.treePlanMessage ?: "保存失败"
                    }
                },
                kind = TrellisButtonKind.Primary,
                enabled = !saving,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = { if (!saving) onDismiss() },
                kind = TrellisButtonKind.Ghost,
                enabled = !saving,
                height = 32.dp,
            )
        },
    )
}

@Composable
internal fun TreePlanMilestoneDialog(runtime: AppRuntime, planId: TreePlanId, onDismiss: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = {
            Text("添加里程碑", style = tokens.type.title, color = tokens.colors.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                Text(
                    "里程碑代替阶段：只勾选，不设日期，也不改变计划状态。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                ChromeTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    placeholder = "例如：能独立写出最短路三种解法",
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, style = tokens.type.meta, color = tokens.colors.danger)
                }
            }
        },
        confirmButton = {
            TrellisButton(
                label = if (saving) "添加中…" else "添加",
                onClick = {
                    if (saving) return@TrellisButton
                    saving = true
                    scope.launch {
                        val id = runtime.createTreeMilestone(planId, title)
                        saving = false
                        if (id != null) onDismiss() else error = runtime.treePlanMessage ?: "添加失败"
                    }
                },
                kind = TrellisButtonKind.Primary,
                enabled = title.trim().isNotEmpty() && !saving,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = { if (!saving) onDismiss() },
                kind = TrellisButtonKind.Ghost,
                enabled = !saving,
                height = 32.dp,
            )
        },
    )
}

@Composable
internal fun TreePlanWorkDialog(runtime: AppRuntime, planId: TreePlanId, onDismiss: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    var minutesText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = {
            Text("补记工作记录", style = tokens.type.title, color = tokens.colors.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                Text(
                    "记到整份计划；只记录投入，不勾行动。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                ChromeTextField(
                    value = minutesText,
                    onValueChange = { minutesText = it.filter { ch -> ch.isDigit() }; error = null },
                    placeholder = "分钟数",
                    modifier = Modifier.fillMaxWidth(),
                )
                ChromeTextField(
                    value = note,
                    onValueChange = { note = it; error = null },
                    placeholder = "备注（可空）",
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, style = tokens.type.meta, color = tokens.colors.danger)
                }
            }
        },
        confirmButton = {
            TrellisButton(
                label = if (saving) "记录中…" else "记录",
                onClick = {
                    if (saving) return@TrellisButton
                    val minutes = minutesText.toIntOrNull()
                    if (minutes == null || minutes <= 0) {
                        error = "分钟数要大于 0"
                        return@TrellisButton
                    }
                    saving = true
                    scope.launch {
                        val ok = runtime.addTreePlanWorkLog(
                            planId = planId,
                            node = null,
                            minutes = minutes,
                            source = TreeWorkSource.MANUAL,
                            note = note,
                        )
                        saving = false
                        if (ok) onDismiss() else error = runtime.treePlanMessage ?: "记录失败"
                    }
                },
                kind = TrellisButtonKind.Primary,
                enabled = minutesText.isNotBlank() && !saving,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = { if (!saving) onDismiss() },
                kind = TrellisButtonKind.Ghost,
                enabled = !saving,
                height = 32.dp,
            )
        },
    )
}

internal fun treeWorkSourceLabel(log: TreeWorkLog): String = when (log.source) {
    TreeWorkSource.TIMER -> "计时"
    TreeWorkSource.MANUAL -> "补记"
    TreeWorkSource.SYSTEM -> "系统"
}

private fun treeLogDateLabel(ms: Long): String {
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.monthValue.toString() + "月" + date.dayOfMonth + "日"
}

@Composable
internal fun TreePlanNodeDialog(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    kind: TreePlanAddKind,
    initialThemeId: TreeThemeId? = null,
    onDismiss: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    var title by remember { mutableStateOf("") }
    var currentThemeId by remember { mutableStateOf(initialThemeId) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val themesByParent = snapshot.themes.groupBy { it.parentId }
    val children = themesByParent[currentThemeId].orEmpty()
    val path = treeThemePath(currentThemeId, snapshot.themes)
    val location = if (path.isEmpty()) {
        "计划根"
    } else {
        "计划根 / " + path.joinToString(" / ") { it.title }
    }
    val noun = if (kind == TreePlanAddKind.Theme) "主题" else "行动"

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = {
            Text("新建" + noun, style = tokens.type.title, color = tokens.colors.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                Text(
                    if (kind == TreePlanAddKind.Theme) {
                        "主题像文件夹，可以继续嵌套，也可以放行动。"
                    } else {
                        "行动是叶子，可勾完成；完成不会改变主题或计划的状态。"
                    },
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                ChromeTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    placeholder = noun + "名称",
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "位置：" + location,
                    style = tokens.type.meta,
                    color = tokens.colors.ink2,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
                ) {
                    Text(
                        "计划根",
                        style = tokens.type.meta,
                        color = tokens.colors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.radius.pill))
                            .clickable { currentThemeId = null }
                            .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                    )
                    if (currentThemeId != null) {
                        Text(
                            "返回上一级",
                            style = tokens.type.meta,
                            color = tokens.colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.radius.pill))
                                .clickable { currentThemeId = path.dropLast(1).lastOrNull()?.id }
                                .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
                ) {
                    if (children.isEmpty()) {
                        Text(
                            "当前层级没有子主题；可以直接建在这里。",
                            style = tokens.type.meta,
                            color = tokens.colors.ink3,
                            modifier = Modifier.padding(horizontal = tokens.space.s),
                        )
                    } else {
                        children.forEach { child ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(tokens.radius.control))
                                    .clickable { currentThemeId = child.id }
                                    .padding(horizontal = tokens.space.s, vertical = tokens.space.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(child.title, style = tokens.type.control, color = tokens.colors.ink, modifier = Modifier.weight(1f))
                                Text("进入 ›", style = tokens.type.meta, color = tokens.colors.ink3)
                            }
                        }
                    }
                }
                error?.let {
                    Text(it, style = tokens.type.meta, color = tokens.colors.danger)
                }
            }
        },
        confirmButton = {
            TrellisButton(
                label = if (saving) "创建中…" else "创建",
                onClick = {
                    if (saving) return@TrellisButton
                    saving = true
                    scope.launch {
                        val id = when (kind) {
                            TreePlanAddKind.Theme -> runtime.createTreeTheme(
                                planId = snapshot.plan.id,
                                parentThemeId = currentThemeId,
                                title = title,
                            )
                            TreePlanAddKind.Action -> runtime.createTreeAction(
                                planId = snapshot.plan.id,
                                themeId = currentThemeId,
                                title = title,
                            )
                        }
                        saving = false
                        if (id != null) onDismiss() else error = runtime.treePlanMessage ?: ("新建" + noun + "失败")
                    }
                },
                kind = TrellisButtonKind.Primary,
                enabled = title.trim().isNotEmpty() && !saving,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = { if (!saving) onDismiss() },
                kind = TrellisButtonKind.Ghost,
                enabled = !saving,
                height = 32.dp,
            )
        },
    )
}

private fun treeThemePath(themeId: TreeThemeId?, themes: List<TreeTheme>): List<TreeTheme> {
    val result = mutableListOf<TreeTheme>()
    var cursor = themeId
    val guard = mutableSetOf<String>()
    while (cursor != null && guard.add(cursor.value)) {
        val theme = themes.firstOrNull { it.id == cursor } ?: break
        result.add(0, theme)
        cursor = theme.parentId
    }
    return result
}

@Composable
internal fun TreePlanCreateDialog(runtime: AppRuntime, onDismiss: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    var name by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = {
            Text("新建计划", style = tokens.type.title, color = tokens.colors.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                Text(
                    "计划没有完成状态；主题、行动、里程碑都可以以后补。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
                ChromeTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    placeholder = "计划名称，例如：操作系统",
                    modifier = Modifier.fillMaxWidth(),
                )
                ChromeTextField(
                    value = goal,
                    onValueChange = { goal = it; error = null },
                    placeholder = "目标（可空）",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                )
                error?.let {
                    Text(it, style = tokens.type.meta, color = tokens.colors.danger)
                }
            }
        },
        confirmButton = {
            TrellisButton(
                label = if (saving) "创建中…" else "创建",
                onClick = {
                    if (saving) return@TrellisButton
                    saving = true
                    scope.launch {
                        val id = runtime.createTreePlan(name, goal)
                        saving = false
                        if (id != null) onDismiss() else error = runtime.treePlanMessage ?: "新建计划失败"
                    }
                },
                kind = TrellisButtonKind.Primary,
                enabled = name.trim().isNotEmpty() && !saving,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = { if (!saving) onDismiss() },
                kind = TrellisButtonKind.Ghost,
                enabled = !saving,
                height = 32.dp,
            )
        },
    )
}

private fun treeMinutesLabel(minutes: Int): String {
    if (minutes <= 0) return "0 分钟"
    if (minutes < 60) return minutes.toString() + " 分钟"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) hours.toString() + " 小时" else hours.toString() + " 小时 " + rest + " 分"
}
