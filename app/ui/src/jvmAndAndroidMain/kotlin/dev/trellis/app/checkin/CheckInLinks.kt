package dev.trellis.app.checkin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.trellis.domain.checkin.*
import dev.trellis.domain.checkin.CheckInCommand.*
import dev.trellis.domain.plan.tree.*
import kotlinx.coroutines.launch

internal fun TreePlanSnapshot.checkInPaths(): Map<CheckInLink, String> = buildMap {
    if (plan.isArchived) return@buildMap
    val parents = themes.associateBy { it.id }
    fun path(parent: TreeThemeId?, title: String): String {
        val names = mutableListOf(title)
        var next = parent
        while (next != null && names.size <= parents.size) {
            val theme = parents[next] ?: break
            names.add(theme.title)
            next = theme.parentId
        }
        names.add(plan.title)
        return names.asReversed().joinToString(" › ")
    }
    fun putNode(kind: PlanNodeKind, id: String, name: String) {
        put(CheckInLink(plan.id, PlanNodeRef(kind, id)), name)
    }
    putNode(PlanNodeKind.PLAN, plan.id.value, plan.title)
    themes.forEach { putNode(PlanNodeKind.THEME, it.id.value, path(it.parentId, it.title)) }
    actions.forEach { putNode(PlanNodeKind.ACTION, it.id.value, path(it.themeId, it.title)) }
}

@Composable
internal fun CardLinks(model: CheckInRuntime, card: CheckInCard, submit: (CheckInCommand) -> Unit) {
    var targets by remember { mutableStateOf<Map<CheckInLink, String>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { targets = model.targets() }
    val available = targets
    if (available == null) {
        LinearProgressIndicator()
        return
    }
    val linked = card.settings.links
    Text(card.settings.name, fontWeight = FontWeight.Bold)
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text("搜索计划、主题或行动") })
    val matches = (linked + available.keys).filter {
        it in linked || available[it].orEmpty().contains(query.trim(), true)
    }
    if (matches.isEmpty()) Text("没有可关联的节点")
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
        items(matches) { link ->
            val kind = when (link.node.kind) {
                PlanNodeKind.PLAN -> "计划"
                PlanNodeKind.THEME -> "主题"
                PlanNodeKind.ACTION -> "行动"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(available[link] ?: "关联计划暂不可用 · " + link.node.id.takeLast(6))
                }
                TextButton({ submit(Link(link, link !in linked)) }, enabled = !model.saving) {
                    Text(if (link in linked) "解除关联" else "关联")
                }
            }
        }
    }
}

@Composable
internal fun NodeLinks(model: CheckInRuntime, link: CheckInLink, title: String, dismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    if (creating) {
        CheckInPanel(model, null, Panel.EDIT, {}, { creating = false }, dismiss, source = link)
        return
    }
    fun save(card: CheckInCard, command: CheckInCommand) {
        scope.launch { model.save(card, command, card.today.date) }
    }
    Dialog(onDismissRequest = { if (!model.saving) dismiss() }) {
        Surface(shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.widthIn(max = 470.dp).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2)
                    TextButton(dismiss, enabled = !model.saving) { Text("关闭") }
                }
                model.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    if (model.stamp.isEmpty()) TextButton({ scope.launch { model.refresh() } }) { Text("重试") }
                }
                Text("关联后，长按节点标题即可打卡。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索已有打卡") })
                val cards = model.active.filter { it.settings.name.contains(search.trim(), true) }
                    .sortedByDescending { link in it.settings.links }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    items(cards, key = { it.id }) { card ->
                        val linked = link in card.settings.links
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CheckInIcon(card.settings.icon, cardPalette(card.settings.color).accent, Modifier.size(24.dp))
                            Column(Modifier.weight(1f).padding(8.dp)) {
                                Text(card.settings.name)
                                Text("连续 ${card.streak} 天 · ${card.settings.start} 起", style = MaterialTheme.typography.bodySmall)
                            }
                            if (linked) TextButton({ save(card, Confirm(card.today.date, source = link)) },
                                enabled = !model.saving && card.canConfirm()) {
                                Text(if (card.canConfirm()) "确认今天" else card.statusLabel())
                            }
                            TextButton({ save(card, Link(link, !linked)) }, enabled = !model.saving) {
                                Text(if (linked) "解除关联" else "关联")
                            }
                        }
                    }
                }
                Button({ creating = true }, Modifier.fillMaxWidth(), enabled = !model.saving && model.stamp.isNotEmpty()) {
                    Text("创建并关联")
                }
            }
        }
    }
}
