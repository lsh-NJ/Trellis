package dev.trellis.app.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 知识库左右两栏里的零件：笔记列表、概念 chips、概念列表、概念详情、搜索结果。
 *
 * 这些都只是「把数据画出来 + 把点击回调出去」，不读文件、不调模型——
 * 页面（[KnowledgeScreen]）负责状态与落盘，这一层只保证放得下、点得到。
 */

internal fun knowledgeTimeLabel(ms: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").format(Instant.ofEpochMilli(ms).atZone(zone))

/**
 * 提示条（Snackbar）自动消失的时间（评审 D-26）。
 *
 * 定在 3–4 秒区间中间：太短读不完一句话，太长会一直挡着正文；删笔记的「撤销」是另一条
 * 独立通道（5 秒），不受这个值影响。
 */
internal const val KNOWLEDGE_NOTICE_TIMEOUT_MS: Long = 3_500L

/** 会让提示条走错误色的前缀（评审 D-26：导入失败以前和普通提示一个颜色）。 */
private val knowledgeNoticeErrorPrefixes: List<String> = listOf(
    "保存失败",
    "导入失败",
    "导出失败",
    "删除失败",
    "撤销失败",
    "AI 整理失败",
    "AI 补全失败",
    "AI 没配置",
    "这篇笔记的文件不见了",
)

/**
 * 提示条是不是错误（评审 D-26）。
 *
 * 用明确前缀而不是包含匹配：正文里出现「失败」两个字的消息（例如「AI 补全失败：…」以外的
 * 用户内容）不该被染红；结构化类型在页面里跨 30 多个赋值点，前缀是最小且可测的收口方式。
 */
internal fun knowledgeMessageIsError(message: String): Boolean =
    knowledgeNoticeErrorPrefixes.any { message.startsWith(it) }

/**
 * 状态条字符数的口径（评审 D-24）。
 *
 * 数的是正文原文长度（含 `#`、`**`、`[[…]]` 这些 Markdown 标记），不是渲染后看到的字数；
 * 文案里直接写清楚，避免用户拿它和字数统计工具对不上。
 */
internal fun knowledgeCharCountLabel(body: String): String = body.length.toString() + " 字符（含标记）"

/**
 * 保存状态的相对时间（评审 D-24）。
 *
 * 以前直接把 `savedAtMs` 格式化成 `MM-dd HH:mm`，看起来像文件修改时间；
 * 这里按距现在远近说人话：刚刚 / N 分钟前 / 今天 HH:mm / MM-dd HH:mm。
 */
internal fun knowledgeSavedLabel(savedAtMs: Long, nowMs: Long, zone: ZoneId): String {
    val elapsed = (nowMs - savedAtMs).coerceAtLeast(0)
    val suffix = when {
        elapsed < 60_000L -> "刚刚"
        elapsed < 60L * 60_000L -> (elapsed / 60_000L).toString() + " 分钟前"
        else -> {
            val saved = Instant.ofEpochMilli(savedAtMs).atZone(zone)
            val now = Instant.ofEpochMilli(nowMs).atZone(zone)
            if (saved.toLocalDate() == now.toLocalDate()) {
                DateTimeFormatter.ofPattern("HH:mm").format(saved)
            } else {
                DateTimeFormatter.ofPattern("MM-dd HH:mm").format(saved)
            }
        }
    }
    return "已保存 · " + suffix
}

/**
 * 页面级提示条（Snackbar 式，评审 D-26）。
 *
 * 以前它排在页头下面的布局流里，出现/消失会把正文整体顶一下；改成浮层后不再影响排版，
 * 3–4 秒自动收起（见 [KNOWLEDGE_NOTICE_TIMEOUT_MS]），也可以点 × 立刻关掉。
 */
@Composable
internal fun KnowledgeSnackbar(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** 可选的动作（评审 D-23：导出的文件「在文件夹中显示」）。 */
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = LocalTrellisTokens.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .widthIn(max = 560.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (isError) scheme.errorContainer.copy(alpha = 0.92f) else scheme.surface.copy(alpha = 0.97f),
            )
            .border(
                1.dp,
                if (isError) scheme.error.copy(alpha = 0.6f) else scheme.outlineVariant.copy(alpha = 0.8f),
                RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = tokens.type.meta,
            color = if (isError) scheme.error else scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        // 动作按钮（评审 D-23）：与 × 同排，只在调用方给了回调时出现。
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = tokens.type.meta,
                color = scheme.primary,
                modifier = Modifier
                    .clip(ControlShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            "×",
            style = tokens.type.meta,
            color = scheme.onSurfaceVariant,
            modifier = Modifier
                .clip(ControlShape)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 页头禁用 chip 的悬停说明（评审 D-25）。
 *
 * 不用系统 tooltip：知识库页头在 SwingPanel（WebView）上方，浮层类组件容易被重量级面板
 * 盖住；这里就是同一页里的一块小浮层，两套编辑器都看得见。
 */
@Composable
internal fun KnowledgeHeaderHint(text: String, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    Box(
        modifier = modifier
            .widthIn(max = 320.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f))
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.inverseOnSurface,
        )
    }
}

/** 左栏顶部的「笔记 / 概念」切换：两个小按钮，选中态用主色浅底。 */
@Composable
internal fun KnowledgePaneTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(ControlShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * 笔记列表空态文案（评审 D-18）。
 *
 * 以前不管有没有搜索、是不是一篇都没有，固定写「没有匹配的笔记」——用户第一次进来、
 * 明明只是还没有笔记，却看到「没有匹配」，以为搜索出了问题。现在：
 * - 没搜（query 为空）→ 说「还没有笔记」；
 * - 搜了没结果 → 才说「没有匹配的笔记」。
 */
internal fun noteListEmptyHint(query: String): String =
    if (query.isBlank()) "还没有笔记，点上方「新建笔记」开始" else "没有匹配的笔记"

/** 笔记列表；query 过滤在页面里做（概念搜索走 [KnowledgeSearchResults]）。 */
@Composable
internal fun NoteListPanel(
    notes: List<NoteSummary>,
    selectedId: String?,
    zone: ZoneId,
    emptyHint: String,
    onSelect: (String) -> Unit,
    onDelete: ((NoteSummary) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    if (notes.isEmpty()) {
        Text(
            emptyHint,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(8.dp),
        )
        return
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(notes, key = { it.id }) { note ->
            NoteListRow(
                note = note,
                selected = note.id == selectedId,
                zone = zone,
                onClick = { onSelect(note.id) },
                onDelete = onDelete?.let { delete -> { delete(note) } },
            )
        }
    }
}

@Composable
private fun NoteListRow(
    note: NoteSummary,
    selected: Boolean,
    zone: ZoneId,
    onClick: () -> Unit,
    /** null = 这个列表里不提供删除（评审 D-14：没有回调就不画 ×，不留死按钮）。 */
    onDelete: (() -> Unit)?,
    metaOverride: String? = null,
) {
    // 行样式与对话页会话行同一套（ListSidebar.kt 的 listRowSurface / ListRowSelectionBar）：
    // 46dp 高、4dp 圆角、选中浅主色 + 左侧竖条、hover 淡底。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .listRowSurface(selected, hovered)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 与对话页会话行同一套骨架：竖条贴着行的左缘（不额外内缩），文字前 8dp。
        ListRowSelectionBar(selected)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                displayTitle(note.title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                metaOverride ?: (knowledgeTimeLabel(note.updatedAt, zone) + " · " + note.chars + " 字符"),
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 删除 × 只在 hover 或选中时出现（评审 D-15）：常驻的 × 会让每行都是危险动作。
        // 但**位置常驻**：以前用 AnimatedVisibility 插拔，hover 时标题可读宽度跟着跳（对抗审查 P1）。
        // 现在固定 40dp 占位，只让透明度淡入；命中区也补齐到 MinHitTarget。
        // 评审 D-14：没有 onDelete（如概念详情/只读列表）就连占位也不画，避免死按钮。
        if (onDelete != null) {
            val deleteAlpha by animateFloatAsState(
                targetValue = if (hovered || selected) 1f else 0f,
                label = "noteDeleteAlpha",
            )
            Box(
                modifier = Modifier.size(MinHitTarget),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "×",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .alpha(deleteAlpha)
                        .clip(ControlShape)
                        .clickable(enabled = deleteAlpha > 0.01f, onClick = onDelete)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * 「计划文档」分类里的一行：id 用来打开（计划 id 或草稿 id），label 是能认出来的标题。
 */
internal data class PlanDocListEntry(val id: String, val label: String)

/**
 * 知识库左栏「计划文档」分类下的一行（计划文档 / 草稿共用）。
 *
 * 和笔记行同一套骨架（`listRowSurface` / `ListRowSelectionBar`：46dp、选中竖条、hover 底），
 * 但计划文档只读、不能删，所以不画 ×；草稿用一个 [meta] 小字标出来。
 */
@Composable
internal fun PlanDocListRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    meta: String? = null,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .listRowSurface(selected, hovered)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListRowSelectionBar(selected)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta != null) {
                Text(
                    meta,
                    style = LocalTrellisTokens.current.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 知识库左栏的「计划文档」分类：计划与草稿都能直接点开（只读，见 [PlanDocPage]）。
 *
 * 评审 D-32：以前不管有没有内容都永久占两行（分类标题 + 「还没有计划文档」空态），
 * 行也永远不选中。现在：
 *  - **空的时候只占一行**：`计划文档 · 暂无` 合成一行，不再多占一行空态；
 *  - **有内容时可折叠**：点分类标题收起/展开，默认展开但用户可以把它折走，把空间还给笔记列表；
 *  - 计划行标「只读」：点开是整页只读预览（选择态在只读页里无法回显，用文案说明这个行为，
 *    而不是让一行看起来能选中却永远不高亮）。
 */
@Composable
internal fun PlanDocListSection(
    plans: List<PlanDocListEntry>,
    drafts: List<PlanDocListEntry>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    val empty = plans.isEmpty() && drafts.isEmpty()
    // 有内容时才允许折叠；空态固定一行，不记折叠状态（没有可折的东西）。
    var expanded by remember(plans.size, drafts.size) { mutableStateOf(true) }
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (empty) Modifier else Modifier.clickable { expanded = !expanded })
                .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "计划文档",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (empty) {
                // 评审 D-32：空态压到同一行，只留一句「暂无」，不占第二行。
                Text(
                    "· 暂无",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 4.dp),
                )
            } else {
                Text(
                    (plans.size + drafts.size).toString(),
                    style = tokens.type.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (expanded) "▾" else "▸",
                    style = tokens.type.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (empty || !expanded) return@Column
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 200.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            plans.forEach { entry ->
                PlanDocListRow(
                    label = entry.label,
                    selected = false,
                    meta = "只读",
                    onClick = { onOpen(entry.id) },
                )
            }
            // 草稿排在计划后面：它是「计划工作流第一步」写下的总计划，等计划建好就被收养（adoptDraft）。
            drafts.forEach { entry ->
                PlanDocListRow(
                    label = entry.label,
                    selected = false,
                    meta = "草稿 · 只读",
                    onClick = { onOpen(entry.id) },
                )
            }
        }
    }
}

/**
 * 笔记底部的「本笔记涉及的概念」：点 chip 看概念详情，点 × 熄灭（删引用），
 * 末尾一个输入框手动补概念（AI 抽不到时用户自己标，是 §4「手动兜底」的入口）。
 */
@Composable
internal fun NoteConceptChips(
    concepts: List<String>,
    onOpenConcept: (String) -> Unit,
    onRemoveConcept: (String) -> Unit,
    onAddConcept: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }

    fun submit() {
        val name = normalizeConceptName(input)
        input = ""
        if (name.isNotEmpty()) onAddConcept(name)
    }

    val tokens = LocalTrellisTokens.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "概念",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (name in concepts) {
            ConceptChip(
                name = name,
                onOpen = { onOpenConcept(name) },
                onRemove = { onRemoveConcept(name) },
            )
        }
        if (concepts.isEmpty()) {
            Text(
                "还没有概念",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
        // 评审 D-17：输入框要有「输入框」的外观（和页头搜索框同一套 ChromeTextField）。
        ChromeTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier
                .width(180.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    ) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
            placeholder = "＋ 添加概念，回车确认",
        )
    }
}

/**
 * 右栏的「本篇概念」：当前这篇笔记点亮的词，竖着放。
 *
 * 和左栏的「概念」tab 分工：左栏是全局概念索引（所有笔记）；这里是这篇笔记自己
 * 涉及的概念，点开看详情、× 熄灭（只从这篇笔记删引用）、下面输入框手动补。
 * 用 [FlowRow] 自动换行，窄侧栏也放得下。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteConceptPanel(
    concepts: List<String>,
    removedConcepts: List<String>,
    onOpenConcept: (String) -> Unit,
    onRemoveConcept: (String) -> Unit,
    onAddConcept: (String) -> Unit,
    onRestoreConcept: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 空态「AI 整理」按钮；null = 页面没接（不画假按钮）。 */
    onAiOrganize: (() -> Unit)? = null,
) {
    var input by remember { mutableStateOf("") }
    val tokens = LocalTrellisTokens.current
    // D-28：空态里的「手动添加」要真的把焦点交给输入框（以前写「在下面加」但输入框在视觉上很远）。
    val inputFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // 「已移除（仅本篇）」默认收起；刚移除一个概念时，标题旁边闪一下亮色「＋1」。
    var showRemoved by remember { mutableStateOf(false) }
    var pulseVisible by remember { mutableStateOf(false) }
    var lastRemovedCount by remember { mutableStateOf(removedConcepts.size) }
    LaunchedEffect(removedConcepts.size) {
        if (removedConcepts.size > lastRemovedCount && removedConcepts.isNotEmpty()) {
            pulseVisible = true
            delay(1600)
            pulseVisible = false
        }
        lastRemovedCount = removedConcepts.size
    }

    fun submit() {
        val name = normalizeConceptName(input)
        input = ""
        if (name.isNotEmpty()) onAddConcept(name)
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "本篇概念",
                style = MaterialTheme.typography.labelLarge,
                fontFamily = AppFonts.mono,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            // 评审 D-28：0 个概念时不显示「0」——计数只有非空才有意义。
            if (concepts.isNotEmpty()) {
                Text(
                    concepts.size.toString(),
                    style = tokens.type.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // 评审 D-16：× 的真实语义是「从本篇移除标注」，不是删概念库。
        // 面板上直接写清楚，避免用户以为点一下概念就没了（概念库数据在 concepts.json）。
        if (concepts.isNotEmpty() || removedConcepts.isNotEmpty()) {
            Text(
                "× 只从本篇移除标注，概念库不受影响；原文保留，可随时恢复。",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
            )
        }
        if (concepts.isEmpty()) {
            // 评审 D-28：空态不再只留一句「在下面加」——给两个**真按钮**：
            // 「AI 整理」真的跑整理，「手动添加」把焦点交给下面的输入框。
            Text(
                "这篇还没有概念：可以让 AI 从正文里抽一轮，也可以直接手动加。",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onAiOrganize != null) {
                    ChromeButton(label = "AI 整理", onClick = onAiOrganize, filled = true)
                }
                ChromeButton(
                    label = "手动添加",
                    onClick = { scope.launch { inputFocus.requestFocusWhenReady() } },
                    filled = false,
                )
            }
        } else {
            // 概念多的时候只占一段固定高度、内部滚动，别把下面的目录挤没；
            // 添加概念输入框留在滚动区外，始终可见。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 164.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (name in concepts) {
                        ConceptChip(
                            name = name,
                            onOpen = { onOpenConcept(name) },
                            onRemove = { onRemoveConcept(name) },
                        )
                    }
                }
            }
        }
        if (removedConcepts.isNotEmpty()) {
            RemovedConceptHeader(
                count = removedConcepts.size,
                expanded = showRemoved,
                pulseVisible = pulseVisible,
                onToggle = { showRemoved = !showRemoved },
            )
            if (showRemoved) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (name in removedConcepts) {
                        RemovedConceptChip(
                            name = name,
                            onRestore = { onRestoreConcept(name) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 评审 D-17：以前这里是一个裸 BasicTextField，没有底色/描边，看起来像一句说明文字；
        // 换成和页头搜索框同一套 ChromeTextField，一眼能看出「这里能输入」。
        ChromeTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .focusRequester(inputFocus)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    ) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
            placeholder = "＋ 添加概念，回车确认",
        )
    }
}

/** 「已移除（仅本篇）N」这一行：点一下展开/收起；刚移除一个时闪一下亮色 `＋1`。 */
@Composable
private fun RemovedConceptHeader(
    count: Int,
    expanded: Boolean,
    pulseVisible: Boolean,
    onToggle: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // 评审 D-16：这里是「本篇移除了标注」，不是「概念库删了」。
            (if (expanded) "已移除（仅本篇）▾" else "已移除（仅本篇）▸") + " " + count,
            style = tokens.type.control,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        AnimatedVisibility(
            visible = pulseVisible,
            enter = fadeIn() + scaleIn(initialScale = 0.7f),
            exit = fadeOut(),
        ) {
            Text(
                "＋1",
                style = tokens.type.caption,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(ControlShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
    }
}

/** 已移除（仅本篇）的概念：划掉灰显，点 ↩ 恢复（正文里重新出现一处标记）。 */
@Composable
private fun RemovedConceptChip(
    name: String,
    onRestore: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .clip(ControlShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .padding(start = 9.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            textDecoration = TextDecoration.LineThrough,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        Text(
            "↩",
            style = tokens.type.caption,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(ControlShape)
                .clickable(onClick = onRestore)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ConceptChip(
    name: String,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .clip(ControlShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .padding(start = 9.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clickable(onClick = onOpen)
                .padding(vertical = 4.dp),
        )
        Text(
            "×",
            style = tokens.type.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(ControlShape)
                .clickable(onClick = onRemove)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

/** 概念列表：一行 = 概念名 + 篇数/次数 + 最近更新。 */
@Composable
internal fun ConceptListPanel(
    concepts: List<ConceptSummary>,
    selectedName: String?,
    zone: ZoneId,
    emptyHint: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    if (concepts.isEmpty()) {
        Text(
            emptyHint,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(8.dp),
        )
        return
    }
    val selectedKey = selectedName?.let(::conceptKey)
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(concepts, key = { conceptKey(it.name) }) { concept ->
            val selected = conceptKey(concept.name) == selectedKey
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .hoverable(interaction)
                    .listRowSurface(selected, hovered)
                    .clickable { onSelect(concept.name) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ListRowSelectionBar(selected)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        concept.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        concept.noteCount.toString() + " 篇 · " + concept.mentionCount + " 次 · " +
                            knowledgeTimeLabel(concept.updatedAt, zone),
                        style = tokens.type.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 概念详情：一句定义（可改）+ 来源笔记（点「定位」跳回正文命中处）+ 相关概念。
 *
 * 定义存在 `<home>/knowledge/concepts.json`（[ConceptMetaStore]），不进笔记正文；
 * 来源片段每次从笔记文件现算，所以删掉笔记里的引用，这里也自动变少。
 */
/** 概念详情里的一行引用：点一下跳回正文命中处。 */
@Composable
private fun ConceptMentionRow(
    mention: ConceptMention,
    zone: ZoneId,
    onLocate: (ConceptMention) -> Unit,
    muted: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .clickable { onLocate(mention) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                displayTitle(mention.noteTitle),
                style = MaterialTheme.typography.bodyMedium,
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                knowledgeTimeLabel(mention.noteUpdatedAt, zone),
                style = tokens.type.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            mention.snippet,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ConceptDetailPanel(
    detail: ConceptDetail?,
    definition: String,
    definitionStatus: String,
    zone: ZoneId,
    onDefinitionChange: (String) -> Unit,
    onLocate: (ConceptMention) -> Unit,
    onOpenRelated: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 「其他提到」默认收起：没标注的笔记只是碰巧提到，不该和归属混在一起。
    var showOthers by remember(detail?.summary?.name) { mutableStateOf(false) }
    val tokens = LocalTrellisTokens.current
    if (detail == null) {
        Box(modifier.fillMaxWidth().padding(24.dp)) {
            Text(
                "选一个概念看它出现在哪些笔记里。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Column(modifier.fillMaxWidth()) {
        Text(detail.summary.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            detail.summary.noteCount.toString() + " 篇笔记提到 · 共 " + detail.summary.mentionCount + " 次",
            style = tokens.type.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        Text(
            "定义",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(ControlShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ControlShape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            BasicTextField(
                value = definition,
                onValueChange = onDefinitionChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium.merge(
                    TextStyle(color = MaterialTheme.colorScheme.onSurface),
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box {
                        if (definition.isEmpty()) {
                            Text(
                                "给这个概念写一句定义；AI 会自动补，可以改。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        inner()
                    }
                },
            )
        }
        if (definitionStatus.isNotEmpty()) {
            Text(
                definitionStatus,
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))

        Text(
            "标注过的笔记（点一下跳回正文）",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(detail.mentions, key = { it.noteId }) { mention ->
                ConceptMentionRow(mention, zone, onLocate)
            }
            if (detail.others.isNotEmpty()) {
                item(key = "others-header") {
                    Text(
                        (if (showOthers) "▾ 其他提到（未标注） " else "▸ 其他提到（未标注） ") +
                            detail.others.size,
                        style = tokens.type.control,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ControlShape)
                            .clickable { showOthers = !showOthers }
                            .padding(vertical = 6.dp, horizontal = 2.dp),
                    )
                }
                if (showOthers) {
                    items(detail.others, key = { "other-" + it.noteId }) { mention ->
                        ConceptMentionRow(mention, zone, onLocate, muted = true)
                    }
                }
            }
        }

        if (detail.related.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                "常一起出现",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (related in detail.related) {
                    Box(
                        modifier = Modifier
                            .clip(ControlShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .clickable { onOpenRelated(related.name) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Text(related.name, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** 搜索命中：概念一组、笔记一组；点哪个进哪个（笔记带正文命中位置，点开会跳过去）。 */
@Composable
internal fun KnowledgeSearchResults(
    hits: SearchHits,
    selectedNoteId: String?,
    selectedConceptName: String?,
    zone: ZoneId,
    onOpenNote: (NoteSearchHit) -> Unit,
    onOpenConcept: (String) -> Unit,
    /**
     * 搜索结果行里的 ×（评审 D-14）：以前传的是空回调，× 是死按钮。
     * 现在接页面的**同一套软删除**（`KnowledgeStore.trashNote` + 撤销条 + 二次确认），
     * 不绕过回收站；null 时才不画 ×。
     */
    onDeleteNote: ((NoteSummary) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    if (hits.concepts.isEmpty() && hits.notes.isEmpty()) {
        Text(
            "没有匹配的概念或笔记",
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(8.dp),
        )
        return
    }
    val selectedKey = selectedConceptName?.let(::conceptKey)
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (hits.concepts.isNotEmpty()) {
            item { SectionLabel("概念") }
            items(hits.concepts, key = { "concept:" + conceptKey(it.name) }) { concept ->
                val selected = conceptKey(concept.name) == selectedKey
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(ControlShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        )
                        .clickable { onOpenConcept(concept.name) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        concept.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        // 评审 D-33：概念没有本页详情（v1.3 起概念详情只在网络浮窗里看），
                        // 点一行会切到网络并居中该节点——把这件事写在行上，不让点击像「莫名跳页」。
                        concept.noteCount.toString() + " 篇 · → 网络",
                        style = tokens.type.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (hits.notes.isNotEmpty()) {
            item { SectionLabel("笔记") }
            items(hits.notes, key = { "note:" + it.summary.id }) { hit ->
                NoteListRow(
                    note = hit.summary,
                    selected = hit.summary.id == selectedNoteId,
                    zone = zone,
                    onClick = { onOpenNote(hit) },
                    onDelete = onDeleteNote?.let { delete -> { delete(hit.summary) } },
                    metaOverride = hit.snippet,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = LocalTrellisTokens.current.type.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** 左下角偶尔用到的空态提示（现在只有概念栏在用，留着统一风格）。 */
@Composable
internal fun KnowledgeHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = LocalTrellisTokens.current.type.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(8.dp),
    )
}
