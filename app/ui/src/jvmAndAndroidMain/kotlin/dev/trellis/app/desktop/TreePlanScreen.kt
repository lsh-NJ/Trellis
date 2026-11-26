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
    var addKind by remember { mutableStateOf<TreePlanAddKind?>(null) }
    var showMilestone by remember { mutableStateOf(false) }
    var showWorkLog by remember { mutableStateOf(false) }
    var showDocEditor by remember { mutableStateOf(false) }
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
                onAddTheme = { addKind = TreePlanAddKind.Theme },
                onAddAction = { addKind = TreePlanAddKind.Action },
                onEditDoc = { showDocEditor = true },
                onAddMilestone = { showMilestone = true },
                onAddWorkLog = { showWorkLog = true },
            )
        }
    }

    if (showCreate) {
        TreePlanCreateDialog(
            runtime = runtime,
            onDismiss = { showCreate = false },
        )
    }
    val dialogSnapshot = runtime.treePlanSnapshot
    val dialogKind = addKind
    if (dialogKind != null && dialogSnapshot != null) {
        TreePlanNodeDialog(
            runtime = runtime,
            snapshot = dialogSnapshot,
            kind = dialogKind,
            onDismiss = { addKind = null },
        )
    }
    if (showDocEditor && dialogSnapshot != null) {
        TreePlanDocDialog(
            runtime = runtime,
            onDismiss = { showDocEditor = false },
        )
    }
    if (showMilestone && dialogSnapshot != null) {
        TreePlanMilestoneDialog(
            runtime = runtime,
            planId = dialogSnapshot.plan.id,
            onDismiss = { showMilestone = false },
        )
    }
    if (showWorkLog && dialogSnapshot != null) {
        TreePlanWorkDialog(
            runtime = runtime,
            planId = dialogSnapshot.plan.id,
            onDismiss = { showWorkLog = false },
        )
    }
}

private enum class TreePlanAddKind { Theme, Action }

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
    onAddTheme: () -> Unit,
    onAddAction: () -> Unit,
    onEditDoc: () -> Unit,
    onAddMilestone: () -> Unit,
    onAddWorkLog: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val scope = rememberCoroutineScope()
    val snapshot = runtime.treePlanSnapshot
    val plan = snapshot?.plan
    var collapsed by remember(plan?.id) { mutableStateOf<Set<String>>(emptySet()) }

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
                item {
                    ChromeSectionHeader("主题与行动") {
                        TrellisButton(
                            label = "＋ 主题",
                            onClick = onAddTheme,
                            kind = TrellisButtonKind.Tonal,
                            enabled = !plan.isArchived,
                            height = 30.dp,
                        )
                        Spacer(Modifier.width(tokens.space.s))
                        TrellisButton(
                            label = "＋ 行动",
                            onClick = onAddAction,
                            kind = TrellisButtonKind.Solid,
                            enabled = !plan.isArchived,
                            height = 30.dp,
                        )
                    }
                }
                item {
                    TreePlanTree(
                        snapshot = snapshot,
                        archived = plan.isArchived,
                        collapsed = collapsed,
                        onToggleTheme = { themeId ->
                            collapsed = if (themeId in collapsed) collapsed - themeId else collapsed + themeId
                        },
                        onToggleAction = { action ->
                            if (!plan.isArchived) {
                                scope.launch { runtime.setTreeActionDone(action.id, !action.done) }
                            }
                        },
                        onStartTimer = { action ->
                            if (!plan.isArchived) {
                                runtime.openTreeActionTimer(
                                    planId = plan.id,
                                    node = PlanNodeRef(PlanNodeKind.ACTION, action.id.value),
                                    title = action.title,
                                )
                            }
                        },
                    )
                }
                item {
                    ChromeSectionHeader("计划文档") {
                        TrellisButton(
                            label = "编辑",
                            onClick = onEditDoc,
                            kind = TrellisButtonKind.Solid,
                            enabled = !plan.isArchived,
                            height = 30.dp,
                        )
                    }
                }
                item { TreePlanDocCard(doc = runtime.treePlanDoc) }
                item {
                    ChromeSectionHeader("里程碑") {
                        TrellisButton(
                            label = "＋ 里程碑",
                            onClick = onAddMilestone,
                            kind = TrellisButtonKind.Tonal,
                            enabled = !plan.isArchived,
                            height = 30.dp,
                        )
                    }
                }
                item {
                    TreePlanMilestonesCard(
                        milestones = snapshot.milestones,
                        archived = plan.isArchived,
                        onToggle = { milestone ->
                            if (!plan.isArchived) {
                                scope.launch { runtime.setTreeMilestoneDone(milestone.id, !milestone.done) }
                            }
                        },
                    )
                }
                item {
                    ChromeSectionHeader("工作记录") {
                        TrellisButton(
                            label = "补记",
                            onClick = onAddWorkLog,
                            kind = TrellisButtonKind.Solid,
                            enabled = !plan.isArchived,
                            height = 30.dp,
                        )
                    }
                }
                item { TreePlanWorkLogCard(workLogs = snapshot.workLogs) }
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
private fun TreePlanTree(
    snapshot: TreePlanSnapshot,
    archived: Boolean,
    collapsed: Set<String>,
    onToggleTheme: (String) -> Unit,
    onToggleAction: (TreeAction) -> Unit,
    onStartTimer: (TreeAction) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val themesByParent = snapshot.themes.groupBy { it.parentId }
    val actionsByParent = snapshot.actions.groupBy { it.themeId }
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.s, vertical = tokens.space.s),
        ) {
            if (snapshot.themes.isEmpty() && snapshot.actions.isEmpty()) {
                Column(
                    modifier = Modifier.padding(horizontal = tokens.space.l, vertical = tokens.space.l),
                    verticalArrangement = Arrangement.spacedBy(tokens.space.s),
                ) {
                    Text("还没有主题", style = tokens.type.control, color = tokens.colors.ink)
                    Text(
                        "先建一个主题，把行动放进去；行动是可以勾选的待办，主题本身没有完成状态。",
                        style = tokens.type.meta,
                        color = tokens.colors.ink3,
                    )
                }
            } else {
                themesByParent[null].orEmpty().forEach { theme ->
                    TreePlanThemeBranch(
                        theme = theme,
                        depth = 0,
                        themesByParent = themesByParent,
                        actionsByParent = actionsByParent,
                        archived = archived,
                        collapsed = collapsed,
                        onToggleTheme = onToggleTheme,
                        onToggleAction = onToggleAction,
                        onStartTimer = onStartTimer,
                    )
                }
                actionsByParent[null].orEmpty().forEach { action ->
                    TreePlanActionRow(
                        action = action,
                        depth = 0,
                        archived = archived,
                        onToggle = { onToggleAction(action) },
                        onStartTimer = { onStartTimer(action) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TreePlanThemeBranch(
    theme: TreeTheme,
    depth: Int,
    themesByParent: Map<TreeThemeId?, List<TreeTheme>>,
    actionsByParent: Map<TreeThemeId?, List<TreeAction>>,
    archived: Boolean,
    collapsed: Set<String>,
    onToggleTheme: (String) -> Unit,
    onToggleAction: (TreeAction) -> Unit,
    onStartTimer: (TreeAction) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val expanded = theme.id.value !in collapsed
    val (done, total) = treeThemeStats(theme.id, themesByParent, actionsByParent)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleTheme(theme.id.value) }
            .padding(
                start = (depth * 18).dp + tokens.space.s,
                end = tokens.space.s,
                top = tokens.space.s,
                bottom = tokens.space.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (expanded) "−" else "+",
            style = tokens.type.control,
            color = tokens.colors.ink3,
            modifier = Modifier.width(16.dp),
        )
        Text(
            theme.title,
            style = tokens.type.control,
            color = tokens.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            done.toString() + "/" + total + " 行动",
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
    }
    if (expanded) {
        themesByParent[theme.id].orEmpty().forEach { child ->
            TreePlanThemeBranch(
                theme = child,
                depth = depth + 1,
                themesByParent = themesByParent,
                actionsByParent = actionsByParent,
                archived = archived,
                collapsed = collapsed,
                onToggleTheme = onToggleTheme,
                onToggleAction = onToggleAction,
                onStartTimer = onStartTimer,
            )
        }
        actionsByParent[theme.id].orEmpty().forEach { action ->
            TreePlanActionRow(
                action = action,
                depth = depth + 1,
                archived = archived,
                onToggle = { onToggleAction(action) },
                onStartTimer = { onStartTimer(action) },
            )
        }
    }
}

@Composable
private fun TreePlanActionRow(
    action: TreeAction,
    depth: Int,
    archived: Boolean,
    onToggle: () -> Unit,
    onStartTimer: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = (depth * 18).dp + tokens.space.s + 16.dp,
                end = tokens.space.s,
                top = tokens.space.xs,
                bottom = tokens.space.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChromeCheckbox(
            checked = action.done,
            onCheckedChange = onToggle,
            enabled = !archived,
        )
        Spacer(Modifier.width(tokens.space.s))
        Text(
            action.title,
            style = tokens.type.control,
            color = if (action.done) tokens.colors.ink3 else tokens.colors.ink,
            textDecoration = if (action.done) TextDecoration.LineThrough else null,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!archived && !action.done) {
            Spacer(Modifier.width(tokens.space.s))
            Text(
                "计时",
                style = tokens.type.meta,
                color = tokens.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radius.pill))
                    .clickable(onClick = onStartTimer)
                    .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
            )
        }
        if (action.done) {
            Spacer(Modifier.width(tokens.space.s))
            Text("完成", style = tokens.type.meta, color = tokens.colors.ink3)
        }
    }
}

private fun treeThemeStats(
    themeId: TreeThemeId,
    themesByParent: Map<TreeThemeId?, List<TreeTheme>>,
    actionsByParent: Map<TreeThemeId?, List<TreeAction>>,
): Pair<Int, Int> {
    var done = actionsByParent[themeId].orEmpty().count { it.done }
    var total = actionsByParent[themeId].orEmpty().size
    themesByParent[themeId].orEmpty().forEach { child ->
        val (childDone, childTotal) = treeThemeStats(child.id, themesByParent, actionsByParent)
        done += childDone
        total += childTotal
    }
    return done to total
}

@Composable
private fun TreePlanDocCard(doc: String?) {
    val tokens = LocalTrellisTokens.current
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.xl, vertical = tokens.space.l),
            verticalArrangement = Arrangement.spacedBy(tokens.space.s),
        ) {
            if (doc.isNullOrBlank()) {
                Text("还没有计划文档", style = tokens.type.control, color = tokens.colors.ink)
                Text(
                    "Agent 会依据这份文档建主题和行动；你也可以先写下目标、验收和想学的范围。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            } else {
                val preview = doc.lineSequence().take(8).joinToString("\n")
                MarkdownText(
                    text = preview,
                    bodyStyle = tokens.type.body,
                    selectable = false,
                )
            }
        }
    }
}

@Composable
private fun TreePlanMilestonesCard(
    milestones: List<TreeMilestone>,
    archived: Boolean,
    onToggle: (TreeMilestone) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.l, vertical = tokens.space.s),
            verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
        ) {
            if (milestones.isEmpty()) {
                Text(
                    "还没有里程碑。它只是更粗的勾选标记，不设日期，也不驱动计划状态。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    modifier = Modifier.padding(horizontal = tokens.space.s, vertical = tokens.space.s),
                )
            } else {
                milestones.forEach { milestone ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = tokens.space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChromeCheckbox(
                            checked = milestone.done,
                            onCheckedChange = { onToggle(milestone) },
                            enabled = !archived,
                        )
                        Spacer(Modifier.width(tokens.space.s))
                        Text(
                            milestone.title,
                            style = tokens.type.control,
                            color = if (milestone.done) tokens.colors.ink3 else tokens.colors.ink,
                            textDecoration = if (milestone.done) TextDecoration.LineThrough else null,
                            modifier = Modifier.weight(1f),
                        )
                        if (milestone.done) {
                            Text("完成", style = tokens.type.meta, color = tokens.colors.ink3)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TreePlanWorkLogCard(workLogs: List<TreeWorkLog>) {
    val tokens = LocalTrellisTokens.current
    TrellisCardGroup {
        Column(
            modifier = Modifier.padding(horizontal = tokens.space.l, vertical = tokens.space.s),
            verticalArrangement = Arrangement.spacedBy(tokens.space.xs),
        ) {
            if (workLogs.isEmpty()) {
                Text(
                    "还没有记录时间。时间只负责记录投入，不会改变计划或行动的完成状态。",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    modifier = Modifier.padding(horizontal = tokens.space.s, vertical = tokens.space.s),
                )
            } else {
                workLogs.take(6).forEach { log ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            treeMinutesLabel(log.minutes),
                            style = tokens.type.control,
                            color = tokens.colors.ink,
                            modifier = Modifier.width(90.dp),
                        )
                        Text(
                            log.note.ifBlank { treeWorkSourceLabel(log) },
                            style = tokens.type.meta,
                            color = tokens.colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            treeLogDateLabel(log.loggedAt),
                            style = tokens.type.meta,
                            color = tokens.colors.ink3,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TreePlanDocDialog(runtime: AppRuntime, onDismiss: () -> Unit) {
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
private fun TreePlanMilestoneDialog(runtime: AppRuntime, planId: TreePlanId, onDismiss: () -> Unit) {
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
private fun TreePlanWorkDialog(runtime: AppRuntime, planId: TreePlanId, onDismiss: () -> Unit) {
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

private fun treeWorkSourceLabel(log: TreeWorkLog): String = when (log.source) {
    TreeWorkSource.TIMER -> "计时"
    TreeWorkSource.MANUAL -> "补记"
    TreeWorkSource.SYSTEM -> "系统"
}

private fun treeLogDateLabel(ms: Long): String {
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.monthValue.toString() + "月" + date.dayOfMonth + "日"
}

@Composable
private fun TreePlanNodeDialog(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    kind: TreePlanAddKind,
    onDismiss: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    var title by remember { mutableStateOf("") }
    var currentThemeId by remember { mutableStateOf<TreeThemeId?>(null) }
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
