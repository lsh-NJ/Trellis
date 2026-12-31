package dev.trellis.app.desktop

import androidx.compose.ui.unit.sp
import dev.trellis.app.checkin.NodeCheckInButton
import dev.trellis.app.checkin.NodeCheckInMenu
import dev.trellis.app.checkin.nodeCheckIn
import dev.trellis.domain.checkin.CheckInLink
import dev.trellis.app.mobile.Forest
import dev.trellis.app.mobile.LocalForest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.trellis.app.mobile.Gap
import dev.trellis.app.mobile.PhoneField
import dev.trellis.app.mobile.SheetHeading
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreeActionId
import dev.trellis.domain.plan.tree.TreeMilestone
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreePlanSummary
import dev.trellis.domain.plan.tree.TreeTheme
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreeWorkLog
import dev.trellis.domain.plan.tree.TreeWorkSource
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 计划页 v2（2026-11-27 起）：按 docs/design/plan-module-mvp.html 复刻。
 *
 * 结构 = 左计划列表 / 中主列 / 右辅助栏；所有标题都进卡，卡外不再放区段标题。
 * 数据仍来自 TreePlanSnapshot；计时在本版接计划根/主题/行动三种目标。
 */
@Composable
internal fun TreePlanScreen(runtime: AppRuntime, modifier: Modifier = Modifier, compactLayout: Boolean = false) {
    var showCreate by remember { mutableStateOf(false) }
    var showPlanPicker by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    var showMilestone by remember { mutableStateOf(false) }
    var showDocEditor by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runtime.refreshTreePlans() }

    val snapshot = runtime.treePlanSnapshot
    val plan = snapshot?.plan
    val selected = runtime.treePlanSelection?.takeIf { it.first == plan?.id }?.second
    val selectNode: (PlanNodeRef) -> Unit = { node ->
        if (plan != null && runtime.treePlanFocusId == plan.id) runtime.treePlanSelection = plan.id to node
    }
    val stats = if (snapshot != null) {
        computeTreePlanStats(snapshot, runtime.clock.today(), runtime.clock.zone)
    } else {
        null
    }
    val effectiveSelected = selected?.takeIf { treeNodeExists(it, snapshot) }
        ?: plan?.let { PlanNodeRef(PlanNodeKind.PLAN, it.id.value) }
    var draft by remember(plan?.id) { mutableStateOf<TreeNodeDraft?>(null) }
    var savingNode by remember(plan?.id) { mutableStateOf(false) }
    var chooseLocation by remember(plan?.id) { mutableStateOf(false) }
    var collapsed by remember(plan?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDelete by remember(plan?.id) { mutableStateOf<TreeDeleteTarget?>(null) }
    var deleting by remember(plan?.id) { mutableStateOf(false) }

    fun newNode(kind: TreePlanAddKind, parent: TreeThemeId?) {
        if (snapshot == null || snapshot.plan.isArchived || savingNode) return
        if (parent != null && snapshot.themes.none { it.id == parent }) return
        collapsed = collapsed - treeThemePath(parent, snapshot.themes).map { it.id.value }.toSet()
        draft = TreeNodeDraft(kind, parent, title = draft?.takeIf { it.editing == null }?.title.orEmpty())
    }

    fun editNode(ref: PlanNodeRef) {
        if (snapshot == null || snapshot.plan.isArchived || savingNode) return
        draft = when (ref.kind) {
            PlanNodeKind.THEME -> snapshot.themes.firstOrNull { it.id.value == ref.id }?.let {
                TreeNodeDraft(TreePlanAddKind.Theme, it.parentId, it.title, editing = ref)
            }
            PlanNodeKind.ACTION -> snapshot.actions.firstOrNull { it.id.value == ref.id }?.let {
                TreeNodeDraft(TreePlanAddKind.Action, it.themeId, it.title, editing = ref)
            }
            PlanNodeKind.PLAN -> null
        }
        collapsed = collapsed - treeThemePath(draft?.parent, snapshot.themes).map { it.id.value }.toSet()
    }

    fun saveNode() {
        val pending = draft ?: return
        if (snapshot == null || snapshot.plan.isArchived || savingNode || pending.title.isBlank()) return
        savingNode = true
        scope.launch {
            try {
                val ref = if (pending.editing != null) {
                    pending.editing.takeIf { runtime.updateTreeNode(snapshot.plan.id, it, pending.parent, pending.title.trim()) }
                } else when (pending.kind) {
                    TreePlanAddKind.Theme ->
                        runtime.createTreeTheme(snapshot.plan.id, pending.parent, pending.title.trim())
                            ?.let { PlanNodeRef(PlanNodeKind.THEME, it.value) }
                    TreePlanAddKind.Action ->
                        runtime.createTreeAction(snapshot.plan.id, pending.parent, pending.title.trim())
                            ?.let { PlanNodeRef(PlanNodeKind.ACTION, it.value) }
                }
                if (ref != null) {
                    if (compactLayout && pending.editing != null) {
                        collapsed = collapsed - treeThemePath(pending.parent, snapshot.themes).map { it.id.value }.toSet()
                    }
                    selectNode(ref)
                    draft = null
                } else {
                    draft = pending.copy(error = runtime.treePlanMessage ?: "保存失败")
                }
            } finally {
                savingNode = false
            }
        }
    }

    fun requestDeletePlan() {
        val snap = snapshot ?: return
        if (savingNode || deleting) return
        pendingDelete = TreeDeleteTarget.Plan(
            planId = snap.plan.id,
            title = snap.plan.title,
            themeCount = snap.summary.themeCount,
            actionCount = snap.summary.actionCount,
        )
    }

    fun requestDeleteNode(ref: PlanNodeRef) {
        val snap = snapshot ?: return
        if (snap.plan.isArchived || savingNode || deleting) return
        pendingDelete = when (ref.kind) {
            PlanNodeKind.THEME -> snap.themes.firstOrNull { it.id.value == ref.id }?.let { theme ->
                val (childThemes, actionCount) = treeThemeDeleteCounts(snap, theme.id)
                TreeDeleteTarget.Theme(theme.id, theme.title, childThemes, actionCount)
            }
            PlanNodeKind.ACTION -> snap.actions.firstOrNull { it.id.value == ref.id }?.let { action ->
                TreeDeleteTarget.Action(action.id, action.title)
            }
            PlanNodeKind.PLAN -> null
        }
    }

    val modalEdit = compactLayout && draft?.editing != null
    val editor: @Composable (Int) -> Unit = { depth ->
        draft?.let { pending ->
            TreeNodeInlineEditor(
                draft = pending,
                depth = depth,
                saving = savingNode,
                onTitle = { draft = pending.copy(title = it, error = null) },
                onLocation = { chooseLocation = true },
                onSave = ::saveNode,
                onCancel = { draft = null },
            )
        }
    }
    val runningRef = runtime.treeTimerTarget?.node

    // 页头回执：4 秒后自动收起，别让它变成常驻噪音。
    LaunchedEffect(runtime.treePlanMessage) {
        if (runtime.treePlanMessage != null) {
            delay(4_000)
            runtime.treePlanMessage = null
        }
    }

    val selectPlan: (TreePlanId) -> Unit = { id ->
        if (!savingNode) {
            showPlanPicker = false
            scope.launch { runtime.selectTreePlan(id) }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = !compactLayout && maxWidth >= 1180.dp
        Column(Modifier.fillMaxSize()) {
            if (compactLayout) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChromeButton("切换计划", { showPlanPicker = true }, filled = false, minHeight = 48.dp)
                    ChromeTextLink("＋ 新建计划", onClick = { showCreate = true })
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (!compactLayout) {
                    TreePlanSidebar(
                        runtime = runtime,
                        search = search,
                        onSearch = { search = it },
                        showArchived = showArchived,
                        onToggleArchived = { showArchived = !showArchived },
                        onCreate = { showCreate = true },
                        onSelect = selectPlan,
                    )
                    ListSidebarSplitter()
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (snapshot == null || stats == null) {
                        TreePlanEmpty(onCreate = { showCreate = true })
                    } else {
                        val startTimer: (PlanNodeRef, String) -> Unit = { ref, title ->
                            if (!snapshot.plan.isArchived) {
                                if (runtime.openTreeActionTimer(snapshot.plan.id, ref, title)) {
                                    // 桌面计划页的计时只走右栏内联卡，不再弹独立计时窗；
                                    // 手机（compactLayout）没有右栏，保留 timerVisible 让底部悬浮气泡显示。
                                    if (!compactLayout) runtime.hideTimerWindow()
                                    runtime.startTimer()
                                } else if (runtime.treePlanMessage == null) {
                                    runtime.treePlanMessage = "上一段计时还没结束：先结束并记入，或取消它，再开新的。"
                                }
                            }
                        }
                        val selectedParent = treeCreationParent(effectiveSelected, snapshot)
                        val addTheme = { newNode(TreePlanAddKind.Theme, selectedParent) }
                        val addAction = { newNode(TreePlanAddKind.Action, selectedParent) }
                        val toggleBranch: (String) -> Unit = { id ->
                            if (draft == null || treeThemePath(draft?.parent, snapshot.themes).none { it.id.value == id }) {
                                collapsed = if (id in collapsed) collapsed - id else collapsed + id
                            }
                        }
                        if (wide) {
                            Row(Modifier.fillMaxSize()) {
                                TreePlanMain(
                                    runtime = runtime,
                                    snapshot = snapshot,
                                    stats = stats,
                                    selected = effectiveSelected,
                                    runningRef = runningRef,
                                    onSelect = selectNode,
                                    onStartTimer = startTimer,
                                    onArchive = { archived ->
                                        scope.launch { runtime.setTreePlanArchived(snapshot.plan.id, archived) }
                                    },
                                    onDeletePlan = ::requestDeletePlan,
                                    onDeleteNode = ::requestDeleteNode,
                                    onAddTheme = addTheme,
                                    onAddAction = addAction,
                                    onAddUnder = ::newNode,
                                    onEditNode = ::editNode,
                                    collapsed = collapsed,
                                    onToggleCollapse = toggleBranch,
                                    draft = draft,
                                    editor = editor,
                                    onEditDoc = { showDocEditor = true },
                                    onAddMilestone = { showMilestone = true },
                                    modifier = Modifier.weight(1f),
                                )
                                TreePlanRail(
                                    runtime = runtime,
                                    snapshot = snapshot,
                                    stats = stats,
                                    selected = effectiveSelected,
                                    onSelect = selectNode,
                                    onStartTimer = startTimer,
                                    onEditDoc = { showDocEditor = true },
                                    onAddMilestone = { showMilestone = true },
                                    onAddAction = addAction,
                                    onAddActionUnder = { newNode(TreePlanAddKind.Action, it) },
                                    onStopTimer = { note -> scope.launch { runtime.stopTimerAndLog(note) } },
                                    modifier = Modifier.width(324.dp).fillMaxHeight(),
                                )
                            }
                        } else {
                            TreePlanMain(
                                runtime = runtime,
                                snapshot = snapshot,
                                stats = stats,
                                selected = effectiveSelected,
                                runningRef = runningRef,
                                onSelect = selectNode,
                                onStartTimer = startTimer,
                                onArchive = { archived ->
                                    scope.launch { runtime.setTreePlanArchived(snapshot.plan.id, archived) }
                                },
                                onDeletePlan = ::requestDeletePlan,
                                onDeleteNode = ::requestDeleteNode,
                                onAddTheme = addTheme,
                                onAddAction = addAction,
                                onAddUnder = ::newNode,
                                onEditNode = ::editNode,
                                collapsed = collapsed,
                                onToggleCollapse = toggleBranch,
                                draft = draft.takeUnless { modalEdit },
                                editor = editor,
                                onEditDoc = { showDocEditor = true },
                                onAddMilestone = { showMilestone = true },
                                compactTimer = true,
                                horizontalPadding = if (compactLayout) 16.dp else 28.dp,
                                compactHeader = compactLayout,
                                onStopTimer = { note -> scope.launch { runtime.stopTimerAndLog(note) } },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPlanPicker) {
        TreePlanPickerSheet(
            runtime = runtime,
            onDismiss = { showPlanPicker = false },
            onSelect = selectPlan,
        )
    }

    if (showCreate) {
        TreePlanCreateDialog(runtime = runtime, onDismiss = { showCreate = false })
    }
    val dialogSnapshot = runtime.treePlanSnapshot
    val pending = draft
    if (modalEdit && pending != null && dialogSnapshot != null) {
        val location = (listOf(dialogSnapshot.plan.title) +
            treeThemePath(pending.parent, dialogSnapshot.themes).map { it.title }).joinToString(" / ")
        TreeNodeEditDialog(
            draft = pending,
            location = location,
            saving = savingNode,
            onTitle = { draft = pending.copy(title = it, error = null) },
            onLocation = { chooseLocation = true },
            onSave = ::saveNode,
            onDismiss = { if (!savingNode) draft = null },
        )
    }
    if (chooseLocation && pending != null && dialogSnapshot != null) {
        TreeNodeLocationDialog(
            snapshot = dialogSnapshot,
            initialParent = pending.parent,
            onDismiss = { chooseLocation = false },
            onApply = { parent ->
                chooseLocation = false
                if (!modalEdit) {
                    collapsed = collapsed - treeThemePath(parent, dialogSnapshot.themes).map { it.id.value }.toSet()
                }
                draft = pending.copy(parent = parent, error = null)
            },
            movingTheme = pending.editing?.takeIf { it.kind == PlanNodeKind.THEME }?.let { TreeThemeId(it.id) },
            editing = pending.editing != null,
        )
    }
    if (showDocEditor && dialogSnapshot != null) {
        TreePlanDocDialog(runtime = runtime, onDismiss = { showDocEditor = false })
    }
    if (showMilestone && dialogSnapshot != null) {
        TreePlanMilestoneDialog(
            runtime = runtime,
            planId = dialogSnapshot.plan.id,
            onDismiss = { showMilestone = false },
        )
    }
    pendingDelete?.let { target ->
        val message = when (target) {
            is TreeDeleteTarget.Plan ->
                "计划「" + target.title + "」下的 " + target.themeCount + " 个主题、" + target.actionCount +
                    " 个行动，以及里程碑、工作记录和计划文档都会一起删除，删除后无法恢复。"
            is TreeDeleteTarget.Theme ->
                if (target.childThemeCount == 0 && target.actionCount == 0) {
                    "删除主题「" + target.title + "」后无法恢复；指向它的里程碑和工作记录会保留，但解除关联。"
                } else {
                    "主题「" + target.title + "」下还有 " + target.childThemeCount + " 个子主题、" +
                        target.actionCount + " 个行动，会一起删除；指向它们的里程碑和工作记录会保留，但解除关联。删除后无法恢复。"
                }
            is TreeDeleteTarget.Action ->
                "删除行动「" + target.title + "」后无法恢复；指向它的里程碑和工作记录会保留，但解除关联。"
        }
        TreeDeleteConfirmDialog(
            title = when (target) {
                is TreeDeleteTarget.Plan -> "删除这份计划？"
                is TreeDeleteTarget.Theme -> if (target.childThemeCount > 0 || target.actionCount > 0) "删除这个主题及其中内容？" else "删除这个主题？"
                is TreeDeleteTarget.Action -> "删除这个行动？"
            },
            message = message,
            confirming = deleting,
            onConfirm = {
                if (deleting) return@TreeDeleteConfirmDialog
                deleting = true
                scope.launch {
                    when (target) {
                        is TreeDeleteTarget.Plan -> runtime.deleteTreePlan(target.planId)
                        is TreeDeleteTarget.Theme -> runtime.deleteTreeTheme(
                            target.themeId,
                            cascade = target.childThemeCount > 0 || target.actionCount > 0,
                        )
                        is TreeDeleteTarget.Action -> runtime.deleteTreeAction(target.actionId)
                    }
                    deleting = false
                    pendingDelete = null
                }
            },
            onDismiss = { if (!deleting) pendingDelete = null },
        )
    }

}

internal enum class TreePlanAddKind { Theme, Action }

internal sealed interface TreeDeleteTarget {
    val title: String

    data class Plan(
        val planId: TreePlanId,
        override val title: String,
        val themeCount: Int,
        val actionCount: Int,
    ) : TreeDeleteTarget

    data class Theme(
        val themeId: TreeThemeId,
        override val title: String,
        val childThemeCount: Int,
        val actionCount: Int,
    ) : TreeDeleteTarget

    data class Action(
        val actionId: TreeActionId,
        override val title: String,
    ) : TreeDeleteTarget
}

/** 返回该主题下（不含自己）的全部子主题数和行动数，供级联删除确认说明范围。 */
private fun treeThemeDeleteCounts(snapshot: TreePlanSnapshot, themeId: TreeThemeId): Pair<Int, Int> {
    val ids = mutableSetOf(themeId.value)
    val queue = ArrayDeque<String>()
    queue.add(themeId.value)
    while (queue.isNotEmpty()) {
        val id = queue.removeFirst()
        snapshot.themes.filter { it.parentId?.value == id }.forEach {
            ids += it.id.value
            queue.add(it.id.value)
        }
    }
    val actions = snapshot.actions.count { it.themeId?.value in ids }
    return (ids.size - 1) to actions
}

// ---------------------------------------------------------------------------
// 左栏：计划列表
// ---------------------------------------------------------------------------

@Composable
private fun TreePlanSidebar(
    runtime: AppRuntime,
    search: String,
    onSearch: (String) -> Unit,
    showArchived: Boolean,
    onToggleArchived: () -> Unit,
    onCreate: () -> Unit,
    onSelect: (TreePlanId) -> Unit,
) {
    val t = LocalTrellisTokens.current
    ListSidebar(
        modifier = Modifier
            .padding(start = 28.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(t.radius.card))
            .background(Brush.verticalGradient(listOf(t.colors.panelTop, t.colors.panelBottom))),
        kicker = "PLANS",
        title = "学习计划",
        count = 0,
        actionIcon = "＋",
        onAction = onCreate,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(t.radius.small))
                .background(t.colors.sunken)
                .padding(horizontal = t.space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = search,
                onValueChange = onSearch,
                singleLine = true,
                textStyle = t.type.meta.merge(TextStyle(color = t.colors.ink)),
                cursorBrush = SolidColor(t.colors.accent),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (search.isEmpty()) {
                        Text("搜索计划", style = t.type.meta, color = t.colors.ink3)
                    }
                    inner()
                },
            )
            if (search.isNotEmpty()) {
                Text(
                    "×",
                    style = t.type.control,
                    color = t.colors.ink3,
                    modifier = Modifier
                        .clip(RoundedCornerShape(t.radius.pill))
                        .clickable { onSearch("") }
                        .padding(horizontal = t.space.xs),
                )
            }
        }
        Spacer(Modifier.height(t.space.s))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            treePlanPickerRows(runtime, search, showArchived, onToggleArchived, onSelect)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TreePlanPickerSheet(runtime: AppRuntime, onDismiss: () -> Unit, onSelect: (TreePlanId) -> Unit) {
    val tokens = LocalTrellisTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = tokens.radius.overlay, topEnd = tokens.radius.overlay),
    ) {
        TreePlanPickerContent(runtime, onSelect)
    }
}

@Composable
internal fun TreePlanPickerContent(runtime: AppRuntime, onSelect: (TreePlanId) -> Unit) {
    var search by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(start = Gap.xl, end = Gap.xl, bottom = Gap.xl),
        verticalArrangement = Arrangement.spacedBy(Gap.m),
    ) {
        SheetHeading("切换计划")
        PhoneField(search, { search = it }, placeholder = "搜索计划")
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(Gap.xs),
        ) {
            treePlanPickerRows(
                runtime, search, showArchived, { showArchived = !showArchived }, onSelect, rowHeight = 52.dp,
            )
        }
    }
}

private fun LazyListScope.treePlanPickerRows(
    runtime: AppRuntime,
    search: String,
    showArchived: Boolean,
    onToggleArchived: () -> Unit,
    onSelect: (TreePlanId) -> Unit,
    rowHeight: Dp = 0.dp,
) {
    val query = search.trim()
    val all = runtime.treePlanAll
    val matched = all.filter {
        query.isEmpty() || it.plan.title.contains(query, ignoreCase = true) || it.plan.goal.contains(query, ignoreCase = true)
    }
    val active = matched.filterNot { it.plan.isArchived }
    val archived = matched.filter { it.plan.isArchived }
    val archivedVisible = query.isNotEmpty() || showArchived || archived.any { it.plan.id == runtime.treePlanFocusId }

    if (matched.isEmpty()) {
        item { TreeSidebarEmpty(if (all.isEmpty()) "还没有计划" else "没有匹配的计划") }
    }
    if (active.isNotEmpty()) {
        item { TreeSidebarLabel("进行中 · " + active.size) }
        treePlanRows(active, runtime, rowHeight, onSelect)
    }
    if (archived.isNotEmpty()) {
        item {
            TreeSidebarLabel(
                text = (if (archivedVisible) "⌄  " else "›  ") + "已归档 · " + archived.size,
                onClick = onToggleArchived.takeIf {
                    query.isEmpty() && archived.none { entry -> entry.plan.id == runtime.treePlanFocusId }
                },
            )
        }
        if (archivedVisible) treePlanRows(archived, runtime, rowHeight, onSelect)
    }
}

private fun LazyListScope.treePlanRows(
    plans: List<TreePlanSummary>,
    runtime: AppRuntime,
    rowHeight: Dp,
    onSelect: (TreePlanId) -> Unit,
) {
    items(plans, key = { it.plan.id.value }) { summary ->
        TreePlanSidebarRow(
            summary = summary,
            planColor = if (LocalForest.current) Forest.plan(summary.plan.id.value) else runtime.focusPlanColor(summary.plan.id.value),
            selected = summary.plan.id == runtime.treePlanFocusId,
            minHeight = rowHeight,
            onClick = { onSelect(summary.plan.id) },
        )
    }
}

@Composable
private fun TreeSidebarLabel(text: String, onClick: (() -> Unit)? = null) {
    val t = LocalTrellisTokens.current
    Text(
        text,
        style = t.type.caption,
        color = t.colors.ink3,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = t.space.s, vertical = t.space.xs)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
}

@Composable
private fun TreeSidebarEmpty(text: String) {
    val t = LocalTrellisTokens.current
    Text(
        text,
        style = t.type.meta,
        color = t.colors.ink3,
        modifier = Modifier.padding(horizontal = t.space.s, vertical = t.space.s),
    )
}

@Composable
private fun TreePlanSidebarRow(
    summary: TreePlanSummary,
    planColor: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    minHeight: Dp,
    onClick: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val plan = summary.plan
    val shape = RoundedCornerShape(t.radius.small)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minHeight)
            .semantics { this.selected = selected }
            .clip(shape)
            .background(if (selected) t.colors.accentSoft.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = t.space.s, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(planColor),
        )
        Spacer(Modifier.width(t.space.s))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                plan.title,
                style = t.type.control,
                color = if (selected) t.colors.accent else if (plan.isArchived) t.colors.ink2 else t.colors.ink,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    plan.isArchived -> "已归档 · 历史保留"
                    summary.actionCount > 0 -> summary.themeCount.toString() + " 主题 · 行动 " + summary.doneActionCount + "/" + summary.actionCount
                    else -> "空计划 · 可以直接计时"
                },
                style = t.type.caption,
                color = t.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(t.space.s))
        Text(
            treeShortMinutes(summary.loggedMinutes),
            style = t.type.caption,
            color = t.colors.ink3,
            fontWeight = FontWeight.Medium,
        )
    }
}

// ---------------------------------------------------------------------------
// 中列：页头 / 指标 / 主题树 / 最近投入
// ---------------------------------------------------------------------------

@Composable
private fun TreePlanMain(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    runningRef: PlanNodeRef?,
    onSelect: (PlanNodeRef) -> Unit,
    onStartTimer: (PlanNodeRef, String) -> Unit,
    onArchive: (Boolean) -> Unit,
    onDeletePlan: () -> Unit,
    onDeleteNode: (PlanNodeRef) -> Unit,
    onAddTheme: () -> Unit,
    onAddAction: () -> Unit,
    onAddUnder: (TreePlanAddKind, TreeThemeId?) -> Unit,
    onEditNode: (PlanNodeRef) -> Unit,
    collapsed: Set<String>,
    onToggleCollapse: (String) -> Unit,
    draft: TreeNodeDraft?,
    editor: @Composable (Int) -> Unit,
    onEditDoc: () -> Unit,
    onAddMilestone: () -> Unit,
    compactTimer: Boolean = false,
    horizontalPadding: Dp = 28.dp,
    compactHeader: Boolean = false,
    onStopTimer: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val t = LocalTrellisTokens.current
    val plan = snapshot.plan
    val listState = rememberLazyListState()
    LaunchedEffect(plan.id, draft?.kind, draft?.parent) {
        if (draft != null && listState.layoutInfo.visibleItemsInfo.none { it.key == "topics" }) {
            val topicsIndex = 2 + (if (plan.isArchived) 1 else 0) +
                (if (runtime.treePlanMessage != null) 1 else 0) + (if (compactTimer) 2 else 0)
            listState.scrollToItem(topicsIndex)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxHeight(),
        state = listState,
        contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = t.space.l, bottom = t.space.xl),
        verticalArrangement = Arrangement.spacedBy(t.space.l),
    ) {
        item {
            TreePlanHeader(
                plan = plan,
                summary = snapshot.summary,
                planColor = if (LocalForest.current) Forest.plan(plan.id.value) else runtime.focusPlanColor(plan.id.value),
                compact = compactHeader,
                onEditDoc = onEditDoc,
                onArchive = { onArchive(!plan.isArchived) },
                onDelete = onDeletePlan,
            )
        }
        if (plan.isArchived) {
            item { TreeArchiveBanner(onRestore = { onArchive(false) }) }
        }
        runtime.treePlanMessage?.let { message ->
            item { TreeMessageBanner(message) { runtime.treePlanMessage = null } }
        }
        if (compactTimer) {
            item {
                TreeTimerCard(
                    runtime = runtime,
                    snapshot = snapshot,
                    selected = selected,
                    onStartTimer = onStartTimer,
                    onStopTimer = onStopTimer,
                )
            }
        }
        item { TreeMetrics(stats = stats, summary = snapshot.summary, compact = compactHeader) }
        if (compactTimer) {
            item {
                TreeRhythmCard(
                    stats = stats,
                    archived = plan.isArchived,
                    horizontal = true,
                )
            }
        }
        item(key = "topics") {
            TreeTopicsCard(
                runtime = runtime,
                snapshot = snapshot,
                stats = stats,
                selected = selected,
                runningRef = runningRef,
                collapsed = collapsed,
                onToggleCollapse = onToggleCollapse,
                onSelect = onSelect,
                onStartTimer = onStartTimer,
                onAddTheme = onAddTheme,
                onAddAction = onAddAction,
                onAddUnder = onAddUnder,
                onEditNode = onEditNode,
                onDeleteNode = onDeleteNode,
                compact = compactHeader,
                draft = draft,
                editor = editor,
            )
        }
        item {
            TreeRecentCard(
                logs = stats.logsByRecency,
                stats = stats,
                pathOf = { ref -> if (ref == null) "整份计划" else treeNodePath(ref, snapshot) },
                onOpenActivity = { log ->
                    val day = log?.let {
                        Instant.ofEpochMilli(it.loggedAt - 1).atZone(stats.zone).toLocalDate()
                    } ?: stats.today
                    runtime.openActivityDay(day.toString())
                },
            )
        }
        item {
            Text(
                "计划不设完成状态。行动是可勾选的待办；里程碑是更粗的标记；时间只负责记录投入。",
                style = t.type.caption,
                color = t.colors.ink3,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TreePlanHeader(
    plan: dev.trellis.domain.plan.tree.TreePlan,
    summary: TreePlanSummary,
    planColor: androidx.compose.ui.graphics.Color,
    onEditDoc: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    compact: Boolean = false,
) {
    val t = LocalTrellisTokens.current
    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanColorDot(planColor)
                Text(plan.title, style = t.type.page)
            }
            if (plan.goal.isNotBlank()) Text(plan.goal, style = t.type.body, color = t.colors.ink2)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChromeButton("计划文档", onEditDoc, filled = false, minHeight = 48.dp)
                ChromeButton(if (plan.isArchived) "恢复跟踪" else "归档计划", onArchive, filled = false, minHeight = 48.dp)
                ChromeButton("删除计划", onDelete, filled = false, destructive = true, minHeight = 48.dp)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "PLAN MODULE · 主题与行动",
                style = t.type.caption,
                color = t.colors.ink3,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanColorDot(planColor)
                Text(plan.title, style = t.type.page, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
            }
            if (plan.goal.isNotBlank()) {
                Text(plan.goal, style = t.type.meta, color = t.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.space.s)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(t.colors.accent))
                Text(
                    "持续记录 · 不设完成状态 · 里程碑 " + summary.doneMilestoneCount + "/" + summary.milestoneCount +
                        " · 行动 " + summary.doneActionCount + "/" + summary.actionCount,
                    style = t.type.caption,
                    color = t.colors.ink3,
                )
            }
        }
        Spacer(Modifier.width(t.space.l))
        Row(horizontalArrangement = Arrangement.spacedBy(t.space.s), verticalAlignment = Alignment.CenterVertically) {
            TrellisButton(label = "计划文档", onClick = onEditDoc, kind = TrellisButtonKind.Ghost, height = 32.dp)
            TrellisButton(
                label = if (plan.isArchived) "恢复跟踪" else "归档计划",
                onClick = onArchive,
                kind = TrellisButtonKind.Solid,
                height = 32.dp,
            )
            ChromeButton("删除计划", onDelete, filled = false, destructive = true, minHeight = 32.dp)
        }
    }
}

@Composable
private fun TreeArchiveBanner(onRestore: () -> Unit) {
    val t = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .background(t.colors.sunken)
            .padding(horizontal = t.space.l, vertical = t.space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "已归档 · 没有任何完成要求；历史与统计保留，之后可以随时恢复。",
            style = t.type.meta,
            color = t.colors.ink2,
            modifier = Modifier.weight(1f),
        )
        Text(
            "恢复跟踪",
            style = t.type.meta,
            color = t.colors.accent,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(t.radius.pill))
                .clickable(onClick = onRestore)
                .padding(horizontal = t.space.s, vertical = t.space.xs),
        )
    }
}

@Composable
private fun TreeMessageBanner(message: String, onDismiss: () -> Unit) {
    val t = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .background(t.colors.accentSoft.copy(alpha = 0.5f))
            .padding(horizontal = t.space.l, vertical = t.space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, style = t.type.meta, color = t.colors.ink2, modifier = Modifier.weight(1f))
        TreeTextAction("知道了", onClick = onDismiss)
    }
}

@Composable
private fun TreeTextAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val t = LocalTrellisTokens.current
    Text(
        label,
        style = t.type.caption,
        color = if (enabled) t.colors.accent else t.colors.ink3,
        modifier = Modifier
            .clip(RoundedCornerShape(t.radius.pill))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = t.space.s, vertical = 2.dp),
    )
}

@Composable
private fun TreeNoteField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val t = LocalTrellisTokens.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = t.type.caption.merge(TextStyle(color = t.colors.ink)),
        cursorBrush = SolidColor(t.colors.accent),
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(t.radius.small))
            .background(t.colors.sunken)
            .padding(horizontal = t.space.m, vertical = 7.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(placeholder, style = t.type.caption, color = t.colors.ink3)
            inner()
        },
    )
}

@Composable
private fun TreeMetrics(stats: TreePlanStats, summary: TreePlanSummary, compact: Boolean = false) {
    val t = LocalTrellisTokens.current
    if (compact) {
        TrellisCardGroup(outlined = true) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row {
                    TreeMetricCell("累计投入", treeTodayMinutes(stats.totalMinutes), "", Modifier.weight(1f))
                    TreeMetricCell("本周投入", treeTodayMinutes(stats.weekMinutes), "", Modifier.weight(1f))
                }
                TrellisDivider()
                Row {
                    TreeMetricCell("今天投入", treeTodayMinutes(stats.todayMinutes), "", Modifier.weight(1f))
                    if (!LocalForest.current || summary.actionCount > 0) TreeMetricCell("已完成行动", "${summary.doneActionCount} / ${summary.actionCount}", "", Modifier.weight(1f))
                }
            }
        }
        return
    }
    TrellisCardGroup(outlined = true) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = t.space.l, vertical = t.space.m),
            horizontalArrangement = Arrangement.spacedBy(t.space.l),
        ) {
            TreeMetricCell("TOTAL INVESTED", treeTodayMinutes(stats.totalMinutes), "只记录投入，不设目标", Modifier.weight(1f))
            TrellisVerticalDivider(Modifier.height(42.dp))
            TreeMetricCell("THIS WEEK", treeTodayMinutes(stats.weekMinutes), "自周一 · " + stats.weekStartLabel, Modifier.weight(1f))
            TrellisVerticalDivider(Modifier.height(42.dp))
            TreeMetricCell(
                "TODAY",
                treeTodayMinutes(stats.todayMinutes),
                stats.todayLabel + if (stats.todayMinutes > 0) " · 已记录" else " · 还没有记录",
                Modifier.weight(1f),
            )
            TrellisVerticalDivider(Modifier.height(42.dp))
            TreeMetricCell(
                "ACTIONS",
                if (summary.actionCount > 0) summary.doneActionCount.toString() + " / " + summary.actionCount else "未设",
                "待办 · 完成不影响计划",
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TreeMetricCell(label: String, value: String, hint: String, modifier: Modifier = Modifier) {
    val t = LocalTrellisTokens.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(value, style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (hint.isNotBlank()) Text(hint, style = t.type.caption, color = t.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TreeTopicsCard(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    runningRef: PlanNodeRef?,
    collapsed: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onSelect: (PlanNodeRef) -> Unit,
    onStartTimer: (PlanNodeRef, String) -> Unit,
    onAddTheme: () -> Unit,
    onAddAction: () -> Unit,
    onAddUnder: (TreePlanAddKind, TreeThemeId?) -> Unit,
    onEditNode: (PlanNodeRef) -> Unit,
    onDeleteNode: (PlanNodeRef) -> Unit,
    compact: Boolean,
    draft: TreeNodeDraft?,
    editor: @Composable (Int) -> Unit,
) {
    val t = LocalTrellisTokens.current
    val plan = snapshot.plan
    val scope = rememberCoroutineScope()
    TrellisCardGroup(outlined = true) {
        Column(Modifier.fillMaxWidth().padding(start = t.space.l, end = t.space.l, top = t.space.l, bottom = t.space.s)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("TOPICS", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("主题", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                    Text(
                        "像文件夹一样组织；行动是待办，计划不设完成",
                        style = t.type.caption,
                        color = t.colors.ink3,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(t.space.s), verticalAlignment = Alignment.CenterVertically) {
                    TrellisButton(label = "＋ 行动", onClick = onAddAction, kind = TrellisButtonKind.Ghost, enabled = !plan.isArchived, height = 30.dp)
                    TrellisButton(label = "＋ 主题", onClick = onAddTheme, kind = TrellisButtonKind.Primary, enabled = !plan.isArchived, height = 30.dp)
                }
            }
            Spacer(Modifier.height(t.space.s))
            TreeRootRow(
                link = CheckInLink(plan.id, PlanNodeRef(PlanNodeKind.PLAN, plan.id.value)),
                planTitle = plan.title,
                stats = stats,
                childThemeCount = snapshot.themes.count { it.parentId == null },
                selected = selected?.kind == PlanNodeKind.PLAN,
                running = runningRef?.kind == PlanNodeKind.PLAN,
                onClick = { onSelect(PlanNodeRef(PlanNodeKind.PLAN, plan.id.value)) },
                onTimer = { onStartTimer(PlanNodeRef(PlanNodeKind.PLAN, plan.id.value), plan.title) },
                onAdd = if (plan.isArchived) null else { kind -> onAddUnder(kind, null) },
            )
            val themesByParent = snapshot.themes.groupBy { it.parentId?.value }
            val actionsByParent = snapshot.actions.groupBy { it.themeId?.value }
            themesByParent[null].orEmpty().forEach { theme ->
                TreeThemeBranch(
                    theme = theme,
                    depth = 0,
                    themesByParent = themesByParent,
                    actionsByParent = actionsByParent,
                    stats = stats,
                    selected = selected,
                    runningRef = runningRef,
                    archived = plan.isArchived,
                    collapsed = collapsed,
                    onToggleCollapse = onToggleCollapse,
                    onSelect = onSelect,
                    onStartTimer = onStartTimer,
                    onAddUnder = onAddUnder,
                    onEditNode = onEditNode,
                    onDeleteNode = onDeleteNode,
                    compact = compact,
                    draft = draft,
                    editor = editor,
                    onToggleAction = { action ->
                        scope.launch { runtime.setTreeActionDone(action.id, !action.done) }
                    },
                )
            }
            if (draft?.kind == TreePlanAddKind.Theme && draft.parent == null) editor(0)
            actionsByParent[null].orEmpty().forEach { action ->
                val ref = PlanNodeRef(PlanNodeKind.ACTION, action.id.value)
                TreeActionRow(
                    action = action, depth = 0, stats = stats, selected = selected,
                    running = runningRef == ref, archived = plan.isArchived,
                    onClick = { onSelect(ref) },
                    onToggle = { scope.launch { runtime.setTreeActionDone(action.id, !action.done) } },
                    onStartTimer = { onStartTimer(ref, action.title) },
                    compact = compact,
                    onEdit = if (draft == null) ({ onEditNode(ref) }) else null,
                    onDelete = if (draft == null) ({ onDeleteNode(ref) }) else null,
                )
            }
            if (draft?.kind == TreePlanAddKind.Action && draft.parent == null) editor(0)
            if (snapshot.themes.isEmpty() && snapshot.actions.isEmpty() && draft == null) {
                Text(
                    "还没有主题。空计划也可以直接开始——在计划根上计时，需要组织内容时再慢慢加。",
                    style = t.type.meta,
                    color = t.colors.ink3,
                    modifier = Modifier.padding(horizontal = t.space.s, vertical = t.space.m),
                )
            }
        }
    }
}

@Composable
private fun TreeRootRow(
    link: CheckInLink,
    planTitle: String,
    stats: TreePlanStats,
    childThemeCount: Int,
    selected: Boolean,
    running: Boolean,
    onClick: () -> Unit,
    onTimer: () -> Unit,
    onAdd: ((TreePlanAddKind) -> Unit)?,
) {
    val t = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .background(
                when {
                    running -> t.colors.accentSoft.copy(alpha = 0.7f)
                    selected -> t.colors.accentSoft.copy(alpha = 0.42f)
                    else -> androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = t.space.s, vertical = t.space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f).then(if (onAdd != null) Modifier.nodeCheckIn(link, planTitle) else Modifier), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.space.xs)) {
                Text(
                    planTitle,
                    style = t.type.control,
                    color = if (running) t.colors.accent else t.colors.ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                TreeTag(if (running) "计时中" else "计划")
            }
            Text(
                "今天 " + treeTodayMinutes(stats.todayMinutes) + " · 最近 " + treeLastLabel(stats.planLastAtMillis, stats) + " · " +
                    childThemeCount + " 个子主题",
                style = t.type.caption,
                color = t.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(treeShortMinutes(stats.totalMinutes), style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            if (!LocalForest.current) Text("今天 " + treeTodayMinutes(stats.todayMinutes), style = t.type.caption, color = t.colors.ink3)
        }
        Spacer(Modifier.width(t.space.s))
        if (onAdd != null) NodeCheckInButton(link, planTitle)
        TreeTimerButton(running = running, onClick = onTimer)
        if (onAdd != null) TreeBranchAddMenu(onAdd) { close -> NodeCheckInMenu(link, planTitle, close) }
    }
}

@Composable
private fun TreeThemeBranch(
    theme: TreeTheme,
    depth: Int,
    themesByParent: Map<String?, List<TreeTheme>>,
    actionsByParent: Map<String?, List<TreeAction>>,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    runningRef: PlanNodeRef?,
    archived: Boolean,
    collapsed: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onSelect: (PlanNodeRef) -> Unit,
    onStartTimer: (PlanNodeRef, String) -> Unit,
    onToggleAction: (TreeAction) -> Unit,
    onAddUnder: (TreePlanAddKind, TreeThemeId?) -> Unit,
    onEditNode: (PlanNodeRef) -> Unit,
    onDeleteNode: (PlanNodeRef) -> Unit,
    compact: Boolean,
    draft: TreeNodeDraft?,
    editor: @Composable (Int) -> Unit,
) {
    val t = LocalTrellisTokens.current
    val id = theme.id.value
    val expanded = id !in collapsed
    val kids = themesByParent[id].orEmpty()
    val acts = actionsByParent[id].orEmpty()
    val hasKids = kids.isNotEmpty() || acts.isNotEmpty() || draft?.parent == theme.id
    val selectedRow = selected?.kind == PlanNodeKind.THEME && selected.id == id
    val runningRow = runningRef?.kind == PlanNodeKind.THEME && runningRef.id == id
    val link = CheckInLink(theme.planId, PlanNodeRef(PlanNodeKind.THEME, id))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .background(
                when {
                    runningRow -> t.colors.accentSoft.copy(alpha = 0.7f)
                    selectedRow -> t.colors.accentSoft.copy(alpha = 0.42f)
                    else -> androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .clickable { onSelect(PlanNodeRef(PlanNodeKind.THEME, id)) }
            .padding(start = t.space.xs + (depth * 18).dp, end = t.space.s, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreeCaret(
            expanded = expanded,
            enabled = hasKids,
            onClick = { onToggleCollapse(id) },
        )
        Column(Modifier.weight(1f).then(if (!archived) Modifier.nodeCheckIn(link, theme.title) else Modifier), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                theme.title,
                style = t.type.control,
                color = if (selectedRow || runningRow) t.colors.accent else t.colors.ink,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "今天 " + treeTodayMinutes(stats.themeToday[id] ?: 0) +
                    " · 最近 " + treeLastLabel(stats.lastAt[id], stats) +
                    (if (kids.isNotEmpty()) " · " + kids.size + " 个子主题" else "") +
                    (if (acts.isNotEmpty()) " · 行动 " + (stats.themeDone[id] ?: 0) + "/" + (stats.themeTotal[id] ?: 0) else ""),
                style = t.type.caption,
                color = t.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(treeShortMinutes(stats.themeMinutes[id] ?: 0), style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            if (!LocalForest.current) Text("今天 " + treeTodayMinutes(stats.themeToday[id] ?: 0), style = t.type.caption, color = t.colors.ink3)
        }
        Spacer(Modifier.width(t.space.s))
        if (!archived) NodeCheckInButton(link, theme.title)
        TreeTimerButton(
            enabled = !archived,
            running = runningRow,
            onClick = { onStartTimer(PlanNodeRef(PlanNodeKind.THEME, id), theme.title) },
        )
        if (!archived) {
            val add: (TreePlanAddKind) -> Unit = { onAddUnder(it, theme.id) }
            if (compact) TreeNodeMenu(
                title = theme.title,
                onAdd = add,
                onEdit = { onEditNode(PlanNodeRef(PlanNodeKind.THEME, id)) },
                onDelete = { onDeleteNode(PlanNodeRef(PlanNodeKind.THEME, id)) },
            ) { close -> NodeCheckInMenu(link, theme.title, close) } else TreeBranchAddMenu(add)
        }
    }
    if (!compact && selectedRow && !archived && draft == null) {
        TreeNodeEditAction(
            onEdit = { onEditNode(PlanNodeRef(PlanNodeKind.THEME, id)) },
            onDelete = { onDeleteNode(PlanNodeRef(PlanNodeKind.THEME, id)) },
        )
    }
    if (expanded) {
        kids.forEach { child ->
            TreeThemeBranch(
                theme = child,
                depth = depth + 1,
                themesByParent = themesByParent,
                actionsByParent = actionsByParent,
                stats = stats,
                selected = selected,
                runningRef = runningRef,
                archived = archived,
                collapsed = collapsed,
                onToggleCollapse = onToggleCollapse,
                onSelect = onSelect,
                onStartTimer = onStartTimer,
                onToggleAction = onToggleAction,
                onAddUnder = onAddUnder,
                onEditNode = onEditNode,
                onDeleteNode = onDeleteNode,
                compact = compact,
                draft = draft,
                editor = editor,
            )
        }
        if (draft?.kind == TreePlanAddKind.Theme && draft.parent == theme.id) editor(depth + 1)
        acts.forEach { action ->
            val ref = PlanNodeRef(PlanNodeKind.ACTION, action.id.value)
            TreeActionRow(
                action = action,
                depth = depth + 1,
                stats = stats,
                selected = selected,
                running = runningRef == ref,
                archived = archived,
                onClick = { onSelect(ref) },
                onToggle = { onToggleAction(action) },
                onStartTimer = { onStartTimer(ref, action.title) },
                compact = compact,
                onEdit = if (draft == null) ({ onEditNode(ref) }) else null,
                onDelete = if (draft == null) ({ onDeleteNode(ref) }) else null,
            )
        }
        if (draft?.kind == TreePlanAddKind.Action && draft.parent == theme.id) editor(depth + 1)
    }
}

@Composable
private fun TreeActionRow(
    action: TreeAction,
    depth: Int,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    running: Boolean,
    archived: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    onStartTimer: () -> Unit,
    compact: Boolean,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)? = null,
) {
    val t = LocalTrellisTokens.current
    val id = action.id.value
    val selectedRow = selected?.kind == PlanNodeKind.ACTION && selected.id == id
    val link = CheckInLink(action.planId, PlanNodeRef(PlanNodeKind.ACTION, id))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .background(
                when {
                    running -> t.colors.accentSoft.copy(alpha = 0.7f)
                    selectedRow -> t.colors.accentSoft.copy(alpha = 0.42f)
                    else -> androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .clickable(onClick = onClick)
            .padding(start = t.space.xs + (depth * 18 + 26).dp, end = t.space.s, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreeActionCheck(checked = action.done, enabled = !archived, onClick = onToggle)
        Spacer(Modifier.width(t.space.s))
        Text(
            action.title,
            style = t.type.control,
            color = when {
                running -> t.colors.accent
                action.done -> t.colors.ink3
                else -> t.colors.ink
            },
            textDecoration = if (action.done) TextDecoration.LineThrough else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).then(if (!archived) Modifier.nodeCheckIn(link, action.title) else Modifier),
        )
        Text(treeShortMinutes(stats.actionMinutes[id] ?: 0), style = t.type.meta, color = t.colors.ink3)
        Spacer(Modifier.width(t.space.s))
        if (!archived) NodeCheckInButton(link, action.title)
        TreeTimerButton(enabled = !archived, running = running, onClick = onStartTimer)
        if (compact && !archived) {
            if (onEdit != null) TreeNodeMenu(title = action.title, onEdit = onEdit, onDelete = onDelete) { close -> NodeCheckInMenu(link, action.title, close) }
            else Spacer(Modifier.width(TreeNodeMenuSize))
        }
    }
    if (!compact && selectedRow && !archived && onEdit != null) {
        TreeNodeEditAction(onEdit = onEdit, onDelete = onDelete)
    }
}

@Composable
private fun TreeNodeEditAction(onEdit: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onDelete != null) {
            ChromeButton("删除", onClick = onDelete, filled = false, destructive = true, minHeight = 48.dp)
        }
        ChromeButton("修改", onClick = onEdit, filled = false, minHeight = 48.dp)
    }
}

// ---------------------------------------------------------------------------
// 右栏：计时 / 里程碑 / 文档 / Agent
// ---------------------------------------------------------------------------

@Composable
private fun TreePlanRail(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    onSelect: (PlanNodeRef) -> Unit,
    onStartTimer: (PlanNodeRef, String) -> Unit,
    onEditDoc: () -> Unit,
    onAddMilestone: () -> Unit,
    onAddAction: () -> Unit,
    onAddActionUnder: (TreeThemeId?) -> Unit,
    onStopTimer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalTrellisTokens.current
    val scroll = rememberScrollState()
    Column(
        modifier = modifier.verticalScroll(scroll).padding(start = t.space.s, end = t.space.xl, top = t.space.l, bottom = t.space.xl),
        verticalArrangement = Arrangement.spacedBy(t.space.l),
    ) {
        TreeTimerCard(
            runtime = runtime,
            snapshot = snapshot,
            selected = selected,
            onStartTimer = onStartTimer,
            onStopTimer = onStopTimer,
        )
        TreeRhythmCard(
            stats = stats,
            archived = snapshot.plan.isArchived,
        )
        TreeMilestoneCard(
            runtime = runtime,
            milestones = snapshot.milestones,
            archived = snapshot.plan.isArchived,
            pathOf = { ref -> ref?.let { treeNodePath(it, snapshot) } },
            onAddMilestone = onAddMilestone,
        )
        TreeDocCard(doc = runtime.treePlanDoc, archived = snapshot.plan.isArchived, onEditDoc = onEditDoc)
        TreeAgentCard(
            snapshot = snapshot,
            stats = stats,
            selected = selected,
            onAddAction = onAddAction,
            onAddActionUnder = onAddActionUnder,
            onEditDoc = onEditDoc,
        )
        Text(
            "计划不设完成状态；行动可勾选，计时不会替你勾。",
            style = t.type.caption,
            color = t.colors.ink3,
        )
    }
}

@Composable
private fun TreeTimerCard(
    runtime: AppRuntime,
    snapshot: TreePlanSnapshot,
    selected: PlanNodeRef?,
    onStartTimer: (PlanNodeRef, String) -> Unit,
    onStopTimer: (String) -> Unit,
) {
    val t = LocalTrellisTokens.current
    val plan = snapshot.plan
    val treeTarget = runtime.treeTimerTarget
    val attached = treeTarget != null
    val paused = attached && !runtime.timerRunning
    val targetTitle = if (attached) treeTarget?.title.orEmpty() else selected?.let { treeNodePath(it, snapshot) }.orEmpty()
    val forest = LocalForest.current
    val seconds = when {
        !attached -> 0
        forest && runtime.timerMode == FocusMode.Countdown ->
            (runtime.timerTotalSeconds - runtime.timerElapsedSeconds).coerceAtLeast(0)
        else -> runtime.timerElapsedSeconds
    }
    val clock = if (forest && seconds >= 3600) "${seconds / 3600}:" + treeClockLabel(seconds % 3600)
        else treeClockLabel(seconds)
    var note by remember(plan.id) { mutableStateOf("") }

    var confirmCancel by remember(plan.id, treeTarget) { mutableStateOf(false) }
    var editingNote by remember(plan.id, attached) { mutableStateOf(false) }
    val tint = when {
        !attached -> null
        paused -> Forest.paused
        else -> Forest.overview
    }
    TrellisCardGroup(outlined = true, surfaceTint = tint) {
        Column(Modifier.fillMaxWidth().padding(t.space.l), verticalArrangement = Arrangement.spacedBy(t.space.s)) {
            if (forest) {
                Text(when {
                    attached && runtime.timerPendingCredit -> "待记入"
                    attached && runtime.timerFinished -> "时间到"
                    paused -> "Ⅱ  已暂停"
                    attached -> "●  正在专注"
                    else -> "专注计时"
                }, style = t.type.control, color = if (paused) t.colors.ink else Forest.link)
                Text(targetTitle.ifBlank { "选一个主题或行动" }, modifier = Modifier.align(Alignment.CenterHorizontally),
                    style = t.type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("FOCUS TIMER", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (attached) TreeTag(if (paused) "已暂停" else "计时中")
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.space.s)) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(t.colors.accent))
                    Text(
                        targetTitle.ifBlank { "选一个主题或行动" },
                        style = t.type.meta,
                        color = t.colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                clock,
                modifier = if (forest) Modifier.align(Alignment.CenterHorizontally) else Modifier,
                style = if (forest) t.type.stat.copy(fontSize = 44.sp, lineHeight = 54.sp) else t.type.stat,
                color = when {
                    paused -> t.colors.ink2
                    attached -> t.colors.accent
                    else -> t.colors.ink
                },
                fontWeight = FontWeight.SemiBold,
            )
            if (!forest || plan.isArchived) Text(
                when {
                    plan.isArchived -> "计划已归档，恢复后才能继续计时。"
                    paused -> "已暂停；继续后这段仍然算同一次计时。"
                    attached -> "满 1 分钟才记录，结束后不会自动勾选行动。"
                    else -> "先选一个主题或行动；空计划可以直接在计划根上计时。"
                },
                style = t.type.caption,
                color = t.colors.ink3,
            )
            if (forest) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.space.s)) {
                    if (attached) {
                        if (!runtime.timerFinished && !runtime.timerPendingCredit) ChromeButton(
                            if (paused) "继续" else "暂停", { runtime.toggleTimerPause() },
                            Modifier.weight(1f), enabled = !plan.isArchived, filled = false, minHeight = 48.dp)
                        ChromeButton(runtime.endTimerLabel, { onStopTimer(note); note = "" },
                            Modifier.weight(1.4f), enabled = !plan.isArchived, minHeight = 48.dp)
                    } else {
                        ChromeButton("开始计时", { selected?.let { onStartTimer(it, treeNodePath(it, snapshot)) } },
                            Modifier.weight(1f), enabled = !plan.isArchived && selected != null, minHeight = 48.dp)
                    }
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(t.space.s), verticalAlignment = Alignment.CenterVertically) {
                if (!attached) {
                    TrellisButton(
                        label = "开始计时",
                        onClick = {
                            selected?.let { onStartTimer(it, treeNodePath(it, snapshot)) }
                        },
                        kind = TrellisButtonKind.Primary,
                        enabled = !plan.isArchived && selected != null,
                        height = 32.dp,
                    )
                } else {
                    TrellisButton(
                        label = if (paused) "继续" else "暂停",
                        onClick = { runtime.toggleTimerPause() },
                        kind = TrellisButtonKind.Solid,
                        enabled = !plan.isArchived,
                        height = 32.dp,
                    )
                    TrellisButton(
                        label = runtime.endTimerLabel,
                        onClick = {
                            onStopTimer(note)
                            note = ""
                        },
                        kind = TrellisButtonKind.Primary,
                        enabled = !plan.isArchived,
                        height = 32.dp,
                    )
                }
            }
            if (attached) {
                if (forest) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (confirmCancel) {
                        ChromeButton("保留计时", { confirmCancel = false }, filled = false, minHeight = 48.dp)
                        ChromeButton("确认放弃", { runtime.closeTimer() }, destructive = true, minHeight = 48.dp)
                    } else {
                        HomeCardAction(if (editingNote) "收起备注" else if (note.isBlank()) "添加备注" else "修改备注") {
                            editingNote = !editingNote
                        }
                        if (!plan.isArchived) HomeCardAction("取消这次计时") { confirmCancel = true }
                    }
                } else TreeTextAction("取消这次计时", enabled = !plan.isArchived) { runtime.closeTimer() }
                if (!forest || editingNote) TreeNoteField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = "这次计时的备注（可选）",
                )
            }

        }
    }
}

/**
 * 节奏卡：每天一个点，点连起来就是「坚持」。
 *
 * 「在场」只看投入记录：那天有计时或补记（工作记录）就亮一个点，行动勾选不算专注。
 * 不存计数器，所以补记/删记录/拨日期/归档之后数字不会和事实打架。
 * 计划归档后停在归档那天。
 *
 * [horizontal] 是窄窗形态：主列很宽，把统计、点阵、提示摊成一行，避免点阵被拉散。
 */
@Composable
private fun TreeRhythmCard(
    stats: TreePlanStats,
    archived: Boolean,
    horizontal: Boolean = false,
) {
    val t = LocalTrellisTokens.current
    TrellisCardGroup(outlined = true) {
        if (horizontal) {
            Column(
                Modifier.fillMaxWidth().padding(t.space.l),
                verticalArrangement = Arrangement.spacedBy(t.space.m),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.space.xl),
                ) {
                    Column(Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TreeRhythmKicker(stats, archived)
                        TreeRhythmBig(stats)
                        Text(
                            "坚持 " + stats.presenceDays.size + " 天 · 最长连续 " + stats.longestStreak + " 天",
                            style = t.type.caption,
                            color = t.colors.ink3,
                        )
                    }
                    TreeRhythmGrid(stats, Modifier.width(300.dp))
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    treeRhythmHint(stats, archived),
                    style = t.type.caption,
                    color = t.colors.ink3,
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(t.space.l),
                verticalArrangement = Arrangement.spacedBy(t.space.m),
            ) {
                TreeRhythmKicker(stats, archived, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.Bottom) {
                    TreeRhythmBig(stats)
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 4.dp)) {
                        Text(
                            "坚持 " + stats.presenceDays.size + " 天",
                            style = t.type.meta,
                            color = t.colors.ink2,
                        )
                        Text(
                            "最长连续 " + stats.longestStreak + " 天",
                            style = t.type.caption,
                            color = t.colors.ink3,
                        )
                    }
                }
                TreeRhythmGrid(stats)
                TrellisDivider()
                Text(
                    treeRhythmHint(stats, archived),
                    style = t.type.caption,
                    color = t.colors.ink3,
                )
            }
        }
    }
}

@Composable
private fun TreeRhythmKicker(
    stats: TreePlanStats,
    archived: Boolean,
    modifier: Modifier = Modifier,
) {
    val t = LocalTrellisTokens.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (LocalForest.current) "学习节奏" else "RHYTHM",
            style = t.type.caption,
            color = t.colors.ink3,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (archived) {
                "归档 " + stats.rhythmAnchor.monthValue + "/" + stats.rhythmAnchor.dayOfMonth
            } else {
                "本周 " + stats.weekPresence + " 天"
            },
            style = t.type.caption,
            color = t.colors.ink3,
        )
    }
}

@Composable
private fun TreeRhythmBig(stats: TreePlanStats) {
    val t = LocalTrellisTokens.current
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            stats.currentStreak.toString(),
            style = t.type.stat,
            color = if (stats.currentStreak > 0) t.colors.accent else t.colors.ink3,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "天连续",
            style = t.type.meta,
            color = t.colors.ink2,
            modifier = Modifier.padding(start = t.space.xs, bottom = 5.dp),
        )
    }
}

@Composable
private fun TreeRhythmGrid(stats: TreePlanStats, modifier: Modifier = Modifier) {
    val t = LocalTrellisTokens.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Text(
                    label,
                    style = t.type.caption,
                    color = t.colors.ink3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        stats.rhythmDays.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                week.forEach { day -> TreeRhythmCell(day, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TreeRhythmCell(day: TreeRhythmDay, modifier: Modifier = Modifier) {
    val t = LocalTrellisTokens.current
    Box(modifier.height(18.dp), contentAlignment = Alignment.Center) {
        when {
            day.future -> Box(Modifier.size(3.dp).clip(CircleShape).background(t.colors.rule))
            day.present -> Box(Modifier.size(8.dp).clip(CircleShape).background(t.colors.accent))
            else -> Box(Modifier.size(5.dp).clip(CircleShape).background(t.colors.ink3.copy(alpha = 0.22f)))
        }
        if (day.anchor) {
            Box(
                Modifier
                    .size(15.dp)
                    .border(1.dp, t.colors.accent.copy(alpha = 0.45f), CircleShape),
            )
        }
    }
}

private fun treeRhythmHint(stats: TreePlanStats, archived: Boolean): String = when {
    archived -> "节奏停在归档那天；历史累计 " + stats.presenceDays.size + " 天。"
    stats.todayPresent -> "今天已投入 " + treeTodayMinutes(stats.todayMinutes) + "，已计入在场。"
    stats.currentStreak > 0 -> "今天还没有投入记录；一次计时或补记就能接上。"
    else -> "开始一次计时，今天就算在场。"
}

@Composable
private fun TreeMilestoneCard(
    runtime: AppRuntime,
    milestones: List<TreeMilestone>,
    archived: Boolean,
    pathOf: (PlanNodeRef?) -> String?,
    onAddMilestone: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val scope = rememberCoroutineScope()
    val sorted = milestones.sortedWith(compareBy<TreeMilestone> { it.done }.thenBy { it.sortOrder })
    val done = milestones.count { it.done }
    TrellisCardGroup(outlined = true) {
        Column(Modifier.fillMaxWidth().padding(t.space.l), verticalArrangement = Arrangement.spacedBy(t.space.s)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("MILESTONES", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("里程碑", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.space.s)) {
                    Text(
                        if (milestones.isEmpty()) "未设" else done.toString() + " / " + milestones.size,
                        style = t.type.meta,
                        color = t.colors.ink3,
                        fontWeight = FontWeight.Medium,
                    )
                    if (!archived) TreeIconChip(label = "＋", onClick = onAddMilestone, size = 26.dp)
                }
            }
            Text("代替阶段；不设日期，不绑定完成状态。", style = t.type.caption, color = t.colors.ink3)
            if (sorted.isEmpty()) {
                Text("还没有里程碑。它是唯一的勾选标记，随时可以加。", style = t.type.meta, color = t.colors.ink3)
            } else {
                sorted.forEach { milestone ->
                    TreeMilestoneRow(
                        milestone = milestone,
                        nodePath = pathOf(milestone.node),
                        enabled = !archived,
                        onToggle = {
                            scope.launch { runtime.setTreeMilestoneDone(milestone.id, !milestone.done) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeMilestoneRow(
    milestone: TreeMilestone,
    nodePath: String?,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = t.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreeCheckMark(checked = milestone.done, size = 18.dp)
        Spacer(Modifier.width(t.space.s))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                milestone.title,
                style = t.type.control,
                color = if (milestone.done) t.colors.ink2 else t.colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    nodePath != null && milestone.done -> nodePath + " · 已标记"
                    nodePath != null -> nodePath
                    milestone.done -> "已标记 · 不绑定主题"
                    else -> "未设日期 · 不驱动计划状态"
                },
                style = t.type.caption,
                color = t.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TreeDocCard(doc: String?, archived: Boolean, onEditDoc: () -> Unit) {
    val t = LocalTrellisTokens.current
    val excerpt = doc.orEmpty()
        .lineSequence()
        .map { it.trim().trimStart('-', '*', '•').trim() }
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .take(3)
        .joinToString(" ")
    TrellisCardGroup(outlined = true) {
        Column(Modifier.fillMaxWidth().padding(t.space.l), verticalArrangement = Arrangement.spacedBy(t.space.s)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("PLAN DOC", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("计划文档", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                }
                Text("AGENT BASIS", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
            }
            if (excerpt.isBlank()) {
                Text(
                    "还没有计划文档。Agent 创建行动节点前会先读它。",
                    style = t.type.meta,
                    color = t.colors.ink3,
                )
            } else {
                Text(excerpt, style = t.type.meta, color = t.colors.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            TrellisButton(
                label = if (excerpt.isBlank()) "起草计划文档" else "查看全文",
                onClick = onEditDoc,
                kind = TrellisButtonKind.Ghost,
                enabled = !archived,
                height = 28.dp,
            )
        }
    }
}

@Composable
private fun TreeAgentCard(
    snapshot: TreePlanSnapshot,
    stats: TreePlanStats,
    selected: PlanNodeRef?,
    onAddAction: () -> Unit,
    onAddActionUnder: (TreeThemeId?) -> Unit,
    onEditDoc: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val plan = snapshot.plan
    if (plan.isArchived) return
    val selectedPath = selected?.let { treeNodePath(it, snapshot) }.orEmpty()
    val openTheme = snapshot.themes.firstOrNull { theme ->
        snapshot.actions.none { it.themeId == theme.id } && snapshot.themes.none { it.parentId == theme.id }
    }
    val text = when {
        snapshot.plan.goal.isBlank() && snapshot.themes.isEmpty() ->
            "这份计划还没有文档和主题。先写下目标与验收，再让 Agent 依据文档建行动。"
        openTheme != null ->
            "「" + treeNodePath(PlanNodeRef(PlanNodeKind.THEME, openTheme.id.value), snapshot) +
                "」下还没有行动。Agent 只按计划文档建行动，文档改了建议也会变。"
        else ->
            "「" + selectedPath.ifBlank { plan.title } + "」下面还有 " + (snapshot.summary.actionCount - snapshot.summary.doneActionCount) +
                " 个未完成行动。Agent 只按计划文档建行动，文档改了建议也会变。"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.card))
            .background(t.colors.accentSoft.copy(alpha = 0.42f))
            .padding(t.space.l),
        verticalArrangement = Arrangement.spacedBy(t.space.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.space.s)) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(t.colors.accent), contentAlignment = Alignment.Center) {
                Text("✦", style = t.type.caption, color = t.colors.onAccent)
            }
            Text("Agent 建议", style = t.type.control, color = t.colors.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("ADMIN", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
        }
        Text(text, style = t.type.meta, color = t.colors.ink2)
        if (snapshot.themes.isEmpty()) {
            TrellisButton(
                label = "起草计划文档",
                onClick = onEditDoc,
                kind = TrellisButtonKind.Ghost,
                height = 28.dp,
            )
        } else {
            TrellisButton(
                label = if (openTheme != null) "＋ 在「" + openTheme.title + "」下加行动" else "＋ 再添加一个行动",
                onClick = { onAddActionUnder(openTheme?.id) },
                kind = TrellisButtonKind.Ghost,
                height = 28.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 最近投入
// ---------------------------------------------------------------------------

@Composable
private fun TreeRecentCard(
    logs: List<TreeWorkLog>,
    stats: TreePlanStats,
    pathOf: (PlanNodeRef?) -> String,
    onOpenActivity: (TreeWorkLog?) -> Unit,
) {
    val t = LocalTrellisTokens.current
    TrellisCardGroup(outlined = true) {
        Column(Modifier.fillMaxWidth().padding(start = t.space.l, end = t.space.l, top = t.space.l, bottom = t.space.s)) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(t.radius.small))
                    .clickable(onClickLabel = "打开活动") { onOpenActivity(null) },
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    if (!LocalForest.current) Text("WORK LOG", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("最近投入 ›", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                }
                TreeWeekBars(stats = stats)
            }
            Spacer(Modifier.height(t.space.s))
            if (logs.isEmpty()) {
                Text(
                    "还没有投入记录。可到活动页补记。",
                    style = t.type.meta,
                    color = t.colors.ink3,
                    modifier = Modifier.padding(vertical = t.space.m),
                )
            } else {
                logs.take(8).forEach { log ->
                    TreeLogRow(
                        log = log,
                        stats = stats,
                        path = pathOf(log.node),
                        onClick = { onOpenActivity(log) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeLogRow(log: TreeWorkLog, stats: TreePlanStats, path: String, onClick: (() -> Unit)?) {
    val t = LocalTrellisTokens.current
    val date = Instant.ofEpochMilli(log.loggedAt).atZone(stats.zone).toLocalDate()
    val time = Instant.ofEpochMilli(log.loggedAt).atZone(stats.zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = t.space.xs, vertical = t.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(64.dp)) {
            Text(treeDayLabel(date, stats.today), style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            Text(time, style = t.type.caption, color = t.colors.ink3)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(path.ifBlank { "整份计划" }, style = t.type.control, color = t.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                log.note.ifBlank { treeWorkSourceLabel(log) + "记录" },
                style = t.type.caption,
                color = t.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(treeShortMinutes(log.minutes), style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(t.space.s))
        Text(
            treeWorkSourceLabel(log),
            style = t.type.caption,
            color = if (log.source == TreeWorkSource.TIMER) t.colors.accent else t.colors.ink3,
            modifier = Modifier
                .clip(RoundedCornerShape(t.radius.pill))
                .background(if (log.source == TreeWorkSource.TIMER) t.colors.accentSoft.copy(alpha = 0.5f) else t.colors.sunken)
                .padding(horizontal = t.space.s, vertical = 1.dp),
        )
    }
}

@Composable
private fun TreeWeekBars(stats: TreePlanStats) {
    val t = LocalTrellisTokens.current
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        stats.weekDays.forEachIndexed { index, day ->
            val minutes = stats.weekDayMinutes.getOrElse(index) { 0 }
            val max = stats.weekDayMinutes.maxOrNull()?.coerceAtLeast(1) ?: 1
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    Modifier
                        .width(12.dp)
                        .height((2 + minutes * 26 / max).dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (day == stats.today) t.colors.accent else t.colors.ruleStrong.copy(alpha = 0.45f)),
                )
                Text(treeWeekdayLabel(day), style = t.type.caption, color = t.colors.ink3)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 小零件
// ---------------------------------------------------------------------------

@Composable
private fun TreePlanEmpty(onCreate: () -> Unit) {
    val t = LocalTrellisTokens.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(t.space.m),
        ) {
            Text("还没有计划", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
            Text(
                "计划只需要一个名字；目标可写可不写。主题、行动、里程碑都可以以后慢慢补，空计划也能直接开始计时。",
                style = t.type.meta,
                color = t.colors.ink2,
            )
            TrellisButton(label = "新建计划", onClick = onCreate, kind = TrellisButtonKind.Primary, height = 34.dp)
        }
    }
}

@Composable
private fun TreeTag(text: String) {
    val t = LocalTrellisTokens.current
    Text(
        text,
        style = t.type.caption,
        color = t.colors.accent,
        modifier = Modifier
            .clip(RoundedCornerShape(t.radius.pill))
            .background(t.colors.accentSoft.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun TreeCaret(expanded: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val t = LocalTrellisTokens.current
    Box(
        modifier = Modifier.size(18.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (!enabled) return@Box
        Canvas(Modifier.size(9.dp)) {
            val s = this.size.minDimension
            val stroke = s * 0.16f
            val tint = t.colors.ink3
            if (expanded) {
                drawLine(tint, Offset(s * 0.15f, s * 0.32f), Offset(s * 0.5f, s * 0.68f), stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(s * 0.5f, s * 0.68f), Offset(s * 0.85f, s * 0.32f), stroke, cap = StrokeCap.Round)
            } else {
                drawLine(tint, Offset(s * 0.32f, s * 0.15f), Offset(s * 0.68f, s * 0.5f), stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(s * 0.68f, s * 0.5f), Offset(s * 0.32f, s * 0.85f), stroke, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun TreeTimerButton(enabled: Boolean = true, running: Boolean = false, onClick: () -> Unit) {
    val t = LocalTrellisTokens.current
    val shape = RoundedCornerShape(t.radius.small)
    Box(
        modifier = Modifier
            .size(26.dp)
            .trellisContact(shape)
            .clip(shape)
            .background(if (running) t.colors.accentSoft.copy(alpha = 0.75f) else t.colors.surface)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TreeTimerGlyph(13.dp, if (!enabled) t.colors.ink3 else t.colors.accent)
    }
}

@Composable
private fun TreeIconChip(label: String, onClick: () -> Unit, size: Dp = 28.dp) {
    val t = LocalTrellisTokens.current
    val shape = RoundedCornerShape(t.radius.small)
    Box(
        modifier = Modifier
            .size(size)
            .trellisContact(shape)
            .clip(shape)
            .background(t.colors.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = t.type.meta, color = t.colors.ink2)
    }
}

@Composable
private fun TreeActionCheck(checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val t = LocalTrellisTokens.current
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(shape)
            .background(if (checked) t.colors.accent else t.colors.sunken)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) CheckMark(size = 11.dp, tint = t.colors.onAccent)
    }
}

@Composable
private fun TreeCheckMark(checked: Boolean, size: Dp) {
    val t = LocalTrellisTokens.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(if (checked) t.colors.accent else t.colors.sunken),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) CheckMark(size = size * 0.62f, tint = t.colors.onAccent)
    }
}

@Composable
private fun TreeTimerGlyph(size: Dp, tint: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = s * 0.11f
        drawCircle(tint, radius = s * 0.33f, center = Offset(s * 0.5f, s * 0.58f), style = Stroke(width = stroke))
        drawLine(tint, Offset(s * 0.33f, s * 0.16f), Offset(s * 0.67f, s * 0.16f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint, Offset(s * 0.5f, s * 0.16f), Offset(s * 0.5f, s * 0.30f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint, Offset(s * 0.5f, s * 0.58f), Offset(s * 0.5f, s * 0.40f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

// ---------------------------------------------------------------------------
// 统计与格式化
// ---------------------------------------------------------------------------

internal fun treeNodeExists(ref: PlanNodeRef, snapshot: TreePlanSnapshot?): Boolean {
    if (snapshot == null) return false
    return when (ref.kind) {
        PlanNodeKind.PLAN -> ref.id == snapshot.plan.id.value
        PlanNodeKind.THEME -> snapshot.themes.any { it.id.value == ref.id }
        PlanNodeKind.ACTION -> snapshot.actions.any { it.id.value == ref.id }
    }
}

internal fun treeNodePath(ref: PlanNodeRef, snapshot: TreePlanSnapshot): String {
    return when (ref.kind) {
        PlanNodeKind.PLAN -> snapshot.plan.title
        PlanNodeKind.THEME -> {
            val byId = snapshot.themes.associateBy { it.id.value }
            val parts = mutableListOf<String>()
            var id: String? = ref.id
            var guard = 0
            while (id != null && guard < 64) {
                val theme = byId[id] ?: break
                parts.add(0, theme.title)
                id = theme.parentId?.value
                guard++
            }
            (listOf(snapshot.plan.title) + parts).joinToString(" / ")
        }
        PlanNodeKind.ACTION -> {
            val action = snapshot.actions.firstOrNull { it.id.value == ref.id } ?: return snapshot.plan.title
            val themeId = action.themeId?.value
            val base = if (themeId != null) {
                treeNodePath(PlanNodeRef(PlanNodeKind.THEME, themeId), snapshot)
            } else {
                snapshot.plan.title
            }
            base + " / " + action.title
        }
    }
}

private fun treeTodayMinutes(minutes: Int): String = if (minutes <= 0) "0m" else treeShortMinutes(minutes)

private fun treeShortMinutes(minutes: Int): String {
    if (minutes <= 0) return "—"
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours <= 0 -> rest.toString() + "m"
        rest == 0 -> hours.toString() + "h"
        else -> hours.toString() + "h " + rest + "m"
    }
}

private fun treeClockLabel(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return m.toString().padStart(2, '0') + ":" + s.toString().padStart(2, '0')
}

private fun treeLastLabel(atMillis: Long?, stats: TreePlanStats): String {
    if (atMillis == null) return "—"
    val at = Instant.ofEpochMilli(atMillis).atZone(stats.zone)
    val date = at.toLocalDate()
    return when (date) {
        stats.today -> at.format(DateTimeFormatter.ofPattern("HH:mm"))
        stats.today.minusDays(1) -> "昨天 " + at.format(DateTimeFormatter.ofPattern("HH:mm"))
        else -> date.monthValue.toString() + "/" + date.dayOfMonth
    }
}

private fun treeDayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    else -> date.monthValue.toString() + "/" + date.dayOfMonth
}

private fun treeWeekdayLabel(date: LocalDate): String = when (date.dayOfWeek) {
    DayOfWeek.MONDAY -> "一"
    DayOfWeek.TUESDAY -> "二"
    DayOfWeek.WEDNESDAY -> "三"
    DayOfWeek.THURSDAY -> "四"
    DayOfWeek.FRIDAY -> "五"
    DayOfWeek.SATURDAY -> "六"
    DayOfWeek.SUNDAY -> "日"
}

internal fun treeWeekdayName(date: LocalDate): String = "周" + treeWeekdayLabel(date)
