package dev.trellis.app.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.trellis.app.mobile.PhoneField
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
internal fun TreeDeleteConfirmDialog(
    title: String,
    message: String,
    confirming: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    AlertDialog(
        onDismissRequest = { if (!confirming) onDismiss() },
        containerColor = tokens.colors.surfaceRaised,
        shape = RoundedCornerShape(tokens.radius.overlay),
        title = { Text(title, style = tokens.type.title, color = tokens.colors.ink) },
        text = { Text(message, style = tokens.type.meta, color = tokens.colors.ink2) },
        confirmButton = {
            TrellisButton(
                label = if (confirming) "删除中…" else "确认删除",
                onClick = onConfirm,
                kind = TrellisButtonKind.Danger,
                enabled = !confirming,
                height = 32.dp,
            )
        },
        dismissButton = {
            TrellisButton(
                label = "取消",
                onClick = onDismiss,
                kind = TrellisButtonKind.Ghost,
                enabled = !confirming,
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

internal data class TreeNodeDraft(
    val kind: TreePlanAddKind,
    val parent: TreeThemeId?,
    val title: String = "",
    val error: String? = null,
    val editing: PlanNodeRef? = null,
)

internal fun treeCreationParent(selected: PlanNodeRef?, snapshot: TreePlanSnapshot): TreeThemeId? =
    when (selected?.kind) {
        PlanNodeKind.THEME -> snapshot.themes.firstOrNull { it.id.value == selected.id }?.id
        PlanNodeKind.ACTION -> snapshot.actions.firstOrNull { it.id.value == selected.id }?.themeId
        else -> null
    }

@Composable
internal fun TreeBranchAddMenu(
    onAdd: (TreePlanAddKind) -> Unit,
    extra: @Composable (() -> Unit) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TrellisButton(
            label = "＋",
            modifier = Modifier.semantics { contentDescription = "在此处新建" },
            onClick = { open = true },
            kind = TrellisButtonKind.Ghost,
            height = 32.dp,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("新建子主题") },
                onClick = { open = false; onAdd(TreePlanAddKind.Theme) },
            )
            DropdownMenuItem(
                text = { Text("新建行动") },
                onClick = { open = false; onAdd(TreePlanAddKind.Action) },
            )
            extra { open = false }
        }
    }
}

internal val TreeNodeMenuSize = 40.dp

@Composable
internal fun TreeNodeMenu(
    title: String,
    onEdit: () -> Unit,
    onAdd: ((TreePlanAddKind) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    extra: @Composable (() -> Unit) -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    var open by remember { mutableStateOf(false) }
    Box {
        TrellisButton(
            label = "⋯",
            modifier = Modifier.semantics { contentDescription = "$title，更多操作" },
            onClick = { open = true },
            kind = TrellisButtonKind.Ghost,
            height = TreeNodeMenuSize,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("修改") }, onClick = { open = false; onEdit() })
            if (onAdd != null) {
                DropdownMenuItem(text = { Text("新建子主题") }, onClick = { open = false; onAdd(TreePlanAddKind.Theme) })
                DropdownMenuItem(text = { Text("新建行动") }, onClick = { open = false; onAdd(TreePlanAddKind.Action) })
            }
            if (onDelete != null) {
                DropdownMenuItem(
                    text = { Text("删除", color = tokens.colors.danger) },
                    onClick = { open = false; onDelete() },
                )
            }
            extra { open = false }
        }
    }
}

@Composable
internal fun TreeNodeEditDialog(
    draft: TreeNodeDraft,
    location: String,
    saving: Boolean,
    onTitle: (String) -> Unit,
    onLocation: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val kind = if (draft.kind == TreePlanAddKind.Theme) "主题" else "行动"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.colors.surfaceRaised,
        shape = RoundedCornerShape(t.radius.overlay),
        title = { Text("修改$kind", style = t.type.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(t.space.s)) {
                Text("${kind}名称", style = t.type.meta)
                PhoneField(draft.title, onTitle, placeholder = "${kind}名称", enabled = !saving)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(t.radius.small))
                        .clickable(enabled = !saving, onClickLabel = "更改位置", onClick = onLocation),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.space.s),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("所在位置", style = t.type.meta)
                        Text(location, style = t.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("更改 ›", style = t.type.control, color = t.colors.accent)
                }
                draft.error?.let { Text(it, style = t.type.meta, color = t.colors.danger) }
            }
        },
        dismissButton = { ChromeButton("取消", onDismiss, enabled = !saving, filled = false, minHeight = 48.dp) },
        confirmButton = {
            ChromeButton(if (saving) "保存中…" else "保存", onSave,
                enabled = !saving && draft.title.isNotBlank(), minHeight = 48.dp)
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TreeNodeInlineEditor(
    draft: TreeNodeDraft,
    depth: Int,
    saving: Boolean,
    onTitle: (String) -> Unit,
    onLocation: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val t = LocalTrellisTokens.current
    val focus = remember { FocusRequester() }
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(draft.kind, draft.parent) {
        focus.requestFocus()
        reveal.bringIntoView()
    }
    Column(
        Modifier.fillMaxWidth()
            .padding(start = (depth.coerceAtMost(5) * 18).dp, top = t.space.xs, bottom = t.space.xs)
            .bringIntoViewRequester(reveal),
        verticalArrangement = Arrangement.spacedBy(t.space.xs),
    ) {
        ChromeTextField(
            value = draft.title,
            onValueChange = onTitle,
            placeholder = if (draft.kind == TreePlanAddKind.Theme) "主题名称" else "行动名称",
            enabled = !saving,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { event ->
                if (saving || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Enter -> { onSave(); true }
                    Key.Escape -> { onCancel(); true }
                    else -> false
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChromeTextLink("更改位置", onLocation, enabled = !saving)
            Spacer(Modifier.weight(1f))
            ChromeTextLink("取消", onCancel, enabled = !saving)
            TrellisButton(
                label = if (saving) "保存中…" else if (draft.editing != null) "保存" else "创建",
                onClick = onSave,
                enabled = draft.title.isNotBlank() && !saving,
                kind = TrellisButtonKind.Primary,
                height = 32.dp,
            )
        }
        draft.error?.let { Text(it, style = t.type.meta, color = t.colors.danger) }
    }
}

@Composable
internal fun TreeNodeLocationDialog(
    snapshot: TreePlanSnapshot,
    initialParent: TreeThemeId?,
    onDismiss: () -> Unit,
    onApply: (TreeThemeId?) -> Unit,
    movingTheme: TreeThemeId? = null,
    editing: Boolean = false,
) {
    val t = LocalTrellisTokens.current
    val path = remember(snapshot.themes, initialParent) { treeThemePath(initialParent, snapshot.themes) }
    var expanded by remember { mutableStateOf(path.map { it.id }.toSet()) }
    var selected by remember { mutableStateOf(initialParent) }
    val children = remember(snapshot.themes, movingTheme) {
        // Removing the moving theme from traversal also removes every descendant.
        snapshot.themes.filterNot { it.id == movingTheme }.groupBy { it.parentId }
    }
    val selectedPath = treeThemePath(selected, snapshot.themes)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.colors.surfaceRaised,
        title = { Text(if (editing) "选择新位置" else "选择创建位置", style = t.type.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(t.space.s)) {
                Text(
                    (listOf(snapshot.plan.title) + selectedPath.map { it.title }).joinToString(" / "),
                    style = t.type.meta,
                    color = t.colors.ink2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    TreeLocationRow(snapshot.plan.title, 0, selected == null, onSelect = { selected = null })
                    TreeLocationBranches(
                        parent = null, depth = 1, children = children, selected = selected, expanded = expanded,
                        onSelect = { selected = it },
                        onExpand = { id -> expanded = if (id in expanded) expanded - id else expanded + id },
                    )
                }
            }
        },
        confirmButton = {
            TrellisButton("使用此位置", { onApply(selected) }, kind = TrellisButtonKind.Primary, height = 32.dp)
        },
        dismissButton = {
            TrellisButton("取消", onDismiss, kind = TrellisButtonKind.Ghost, height = 32.dp)
        },
    )
}

@Composable
private fun TreeLocationBranches(
    parent: TreeThemeId?,
    depth: Int,
    children: Map<TreeThemeId?, List<TreeTheme>>,
    selected: TreeThemeId?,
    expanded: Set<TreeThemeId>,
    onSelect: (TreeThemeId) -> Unit,
    onExpand: (TreeThemeId) -> Unit,
) {
    children[parent].orEmpty().forEach { theme ->
        val open = theme.id in expanded
        TreeLocationRow(
            title = theme.title,
            depth = depth,
            selected = selected == theme.id,
            expanded = open,
            onSelect = { onSelect(theme.id) },
            onToggle = if (children[theme.id].isNullOrEmpty()) null else { { onExpand(theme.id) } },
        )
        if (open) TreeLocationBranches(theme.id, depth + 1, children, selected, expanded, onSelect, onExpand)
    }
}

@Composable
internal fun TreeLocationRow(
    title: String,
    depth: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    expanded: Boolean = false,
    onToggle: (() -> Unit)? = null,
    kindLabel: String? = null,
) {
    val t = LocalTrellisTokens.current
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(t.radius.small))
            .then(if (selected) Modifier.background(t.colors.accentSoft) else Modifier)
            .clickable(onClick = onSelect)
            .padding(start = (depth.coerceAtMost(5) * 16).dp, end = t.space.s, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggle == null) Spacer(Modifier.width(38.dp)) else {
            TrellisButton(
                label = if (expanded) "⌄" else "›",
                modifier = Modifier.semantics {
                    contentDescription = (if (expanded) "折叠 " else "展开 ") + title
                },
                onClick = onToggle,
                kind = TrellisButtonKind.Ghost,
                height = 32.dp,
            )
        }
        Text(title, style = t.type.control, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        kindLabel?.let { Text(it, Modifier.padding(horizontal = t.space.xs), style = t.type.caption, color = t.colors.ink3) }
        if (selected) Text("✓", style = t.type.control, color = t.colors.accent)
    }
}

internal fun treeThemePath(themeId: TreeThemeId?, themes: List<TreeTheme>): List<TreeTheme> {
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
