package dev.trellis.app.desktop

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreePlanSummary
import kotlinx.coroutines.launch

/**
 * 「主题 + 行动」计划页的 Step 3 骨架。
 *
 * 这一版只接：计划列表、当前计划、新建、归档/恢复、概览和空态。
 * 主题/行动树在 Step 4 接；计划文档和里程碑在 Step 5 接。
 */
@Composable
internal fun TreePlanScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    var showCreate by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runtime.refreshTreePlans() }

    Row(modifier.fillMaxSize()) {
        TreePlanSidebar(
            runtime = runtime,
            showArchived = showArchived,
            onToggleArchived = { showArchived = !showArchived },
            onCreate = { showCreate = true },
            onSelect = { id -> scope.launch { runtime.selectTreePlan(id) } },
        )
        ListSidebarSplitter()
        Box(Modifier.weight(1f).fillMaxHeight()) {
            TreePlanMain(
                runtime = runtime,
                onCreate = { showCreate = true },
                onArchive = { id, archived -> scope.launch { runtime.setTreePlanArchived(id, archived) } },
            )
        }
    }

    if (showCreate) {
        TreePlanCreateDialog(
            runtime = runtime,
            onDismiss = { showCreate = false },
        )
    }
}

@Composable
private fun TreePlanSidebar(
    runtime: AppRuntime,
    showArchived: Boolean,
    onToggleArchived: () -> Unit,
    onCreate: () -> Unit,
    onSelect: (TreePlanId) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val active = runtime.treePlanAll.filter { !it.plan.isArchived }
    val archived = runtime.treePlanAll.filter { it.plan.isArchived }
    val archivedVisible = showArchived || archived.any { it.plan.id == runtime.treePlanFocusId }

    Column(
        modifier = Modifier
            .width(ListSidebarState.width)
            .fillMaxHeight()
            .padding(start = tokens.space.m, end = tokens.space.s),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = tokens.space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "计划",
                style = tokens.type.control,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                runtime.treePlanAll.size.toString(),
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = tokens.space.xs, bottom = tokens.space.xs),
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                "新建计划",
                style = tokens.type.meta,
                color = tokens.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radius.pill))
                    .clickable(onClick = onCreate)
                    .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
        ) {
            item {
                TreePlanSidebarLabel("进行中")
            }
            if (active.isEmpty()) {
                item {
                    Text(
                        "还没有计划",
                        style = tokens.type.meta,
                        color = tokens.colors.ink3,
                        modifier = Modifier.padding(horizontal = tokens.space.s, vertical = tokens.space.s),
                    )
                }
            } else {
                items(active, key = { it.plan.id.value }) { summary ->
                    TreePlanSidebarRow(
                        summary = summary,
                        selected = summary.plan.id == runtime.treePlanFocusId,
                        onClick = { onSelect(summary.plan.id) },
                    )
                }
            }
            if (archived.isNotEmpty()) {
                item {
                    TreePlanSidebarLabel(
                        text = "已归档 · " + archived.size,
                        onClick = onToggleArchived,
                    )
                }
                if (archivedVisible) {
                    items(archived, key = { it.plan.id.value }) { summary ->
                        TreePlanSidebarRow(
                            summary = summary,
                            selected = summary.plan.id == runtime.treePlanFocusId,
                            onClick = { onSelect(summary.plan.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TreePlanSidebarLabel(text: String, onClick: (() -> Unit)? = null) {
    val tokens = LocalTrellisTokens.current
    Text(
        text,
        style = tokens.type.meta,
        color = tokens.colors.ink3,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.space.s, vertical = tokens.space.xs)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
}

@Composable
private fun TreePlanSidebarRow(
    summary: TreePlanSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val plan = summary.plan
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .listRowSurface(selected = selected, hovered = false)
            .clickable(onClick = onClick)
            .padding(horizontal = tokens.space.m, vertical = tokens.space.s),
    ) {
        Text(
            plan.title,
            style = tokens.type.control,
            color = if (plan.isArchived) tokens.colors.ink3 else tokens.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            when {
                plan.isArchived -> "已归档"
                summary.actionCount > 0 -> summary.doneActionCount.toString() + " / " + summary.actionCount + " 行动"
                plan.goal.isNotBlank() -> plan.goal
                else -> "进行中"
            },
            style = tokens.type.meta,
            color = tokens.colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TreePlanMain(
    runtime: AppRuntime,
    onCreate: () -> Unit,
    onArchive: (TreePlanId, Boolean) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val snapshot = runtime.treePlanSnapshot
    val plan = snapshot?.plan

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = PrimaryPageContentMaxWidthDp.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                ChromePageHeader(
                    title = "计划",
                    subtitle = plan?.title ?: "还没有计划",
                    actions = {
                        if (plan != null) {
                            TrellisButton(
                                label = if (plan.isArchived) "恢复" else "归档",
                                onClick = { onArchive(plan.id, !plan.isArchived) },
                                kind = TrellisButtonKind.Ghost,
                                height = 32.dp,
                            )
                        }
                        TrellisButton(
                            label = "新建计划",
                            onClick = onCreate,
                            kind = TrellisButtonKind.Solid,
                            height = 32.dp,
                        )
                    },
                )
            }

            runtime.treePlanMessage?.let { message ->
                item {
                    TrellisNotice(
                        level = TrellisNoticeLevel.Info,
                        title = "计划",
                    ) {
                        TrellisNoticeText(message)
                    }
                }
            }

            if (plan == null) {
                item {
                    TreePlanEmpty(onCreate)
                }
            } else {
                item { ChromeSectionHeader("概览") }
                item { TreePlanOverview(snapshot) }
                if (plan.isArchived) {
                    item {
                        TrellisNotice(level = TrellisNoticeLevel.Warn, title = "计划已归档") {
                            TrellisNoticeText("历史记录仍保留；恢复计划后才能继续添加内容。")
                        }
                    }
                }
                item { ChromeSectionHeader("主题与行动") }
                item { TreePlanTreePlaceholder(snapshot) }
            }
        }
    }
}

@Composable
private fun TreePlanEmpty(onCreate: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.xl, vertical = tokens.space.xl),
            verticalArrangement = Arrangement.spacedBy(tokens.space.s),
        ) {
            Text("还没有计划", style = tokens.type.title, color = tokens.colors.ink)
            Text(
                "计划只需要一个名字；目标可写可不写。主题、行动、里程碑都可以以后慢慢补。",
                style = tokens.type.body,
                color = tokens.colors.ink2,
            )
            Spacer(Modifier.height(tokens.space.xs))
            TrellisButton(
                label = "新建计划",
                onClick = onCreate,
                kind = TrellisButtonKind.Primary,
                height = 36.dp,
            )
        }
    }
}

@Composable
private fun TreePlanOverview(snapshot: TreePlanSnapshot) {
    val tokens = LocalTrellisTokens.current
    val plan = snapshot.plan
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.xl, vertical = tokens.space.l),
            verticalArrangement = Arrangement.spacedBy(tokens.space.m),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    plan.title,
                    style = tokens.type.title,
                    color = tokens.colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (plan.isArchived) "已归档" else "进行中",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            }
            if (plan.goal.isNotBlank()) {
                Text(
                    plan.goal,
                    style = tokens.type.body,
                    color = tokens.colors.ink2,
                )
            } else {
                Text(
                    "还没有写目标",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.space.l),
            ) {
                TreePlanStat("主题", snapshot.summary.themeCount.toString(), Modifier.weight(1f))
                TreePlanStat(
                    "行动",
                    snapshot.summary.doneActionCount.toString() + " / " + snapshot.summary.actionCount,
                    Modifier.weight(1f),
                )
                TreePlanStat(
                    "里程碑",
                    snapshot.summary.doneMilestoneCount.toString() + " / " + snapshot.summary.milestoneCount,
                    Modifier.weight(1f),
                )
                TreePlanStat("投入", treeMinutesLabel(snapshot.summary.loggedMinutes), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TreePlanStat(label: String, value: String, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    Column(modifier) {
        Text(value, style = tokens.type.control, color = tokens.colors.ink, maxLines = 1)
        Text(label, style = tokens.type.meta, color = tokens.colors.ink3)
    }
}

@Composable
private fun TreePlanTreePlaceholder(snapshot: TreePlanSnapshot) {
    val tokens = LocalTrellisTokens.current
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.xl, vertical = tokens.space.xl),
            verticalArrangement = Arrangement.spacedBy(tokens.space.s),
        ) {
            if (snapshot.themes.isEmpty() && snapshot.actions.isEmpty()) {
                Text("还没有主题", style = tokens.type.control, color = tokens.colors.ink)
                Text(
                    "先建一个主题，把行动放进去；行动是可以勾选的待办，主题本身没有完成状态。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            } else {
                Text(
                    "已有 " + snapshot.summary.themeCount + " 个主题、" + snapshot.summary.actionCount + " 个行动",
                    style = tokens.type.control,
                    color = tokens.colors.ink,
                )
                Text(
                    "主题像文件夹，可以继续嵌套；行动放进主题里，勾选只影响行动自己。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            }
        }
    }
}

@Composable
private fun TreePlanCreateDialog(runtime: AppRuntime, onDismiss: () -> Unit) {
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
