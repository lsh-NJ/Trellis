package dev.trellis.app.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.domain.plan.LearningPlanInfo
import dev.trellis.feature.learning.PlanUnitBand
import dev.trellis.ui.LocalCardStyle
import kotlinx.coroutines.launch

/**
 * 页面版心的两档宽度（A-08）。
 *
 * 一级页（任务 / 活动 / 设置等）吃外壳的 [PrimaryPageContentMaxWidthDp] 居中列；
 * 计划页是 flush 页（左栏贴导航栏、正文贴右边界），外壳不再套居中列，所以由本页自己按同一档限宽。
 * 二级页（目标 / 练习）收窄一档到 [SecondaryPageContentMaxWidthDp]：从一级页进来要有层级差，
 * 长行也更好读。页内卡片不再各自 widthIn，避免「1120 里再套 1120」的叠罗汉。
 */
internal const val PrimaryPageContentMaxWidthDp = 1120

/** 二级页（目标 / 练习）正文上限，见 [PrimaryPageContentMaxWidthDp]。 */
internal const val SecondaryPageContentMaxWidthDp = 980

/** 单元类型的界面后缀：学习 / 实践 / 复习。 */
internal fun unitKindLabel(kind: String): String = when (kind) {
    "practice" -> "实践"
    "review" -> "复习"
    else -> "学习"
}

/** 一周一格的卡片数据。字段全部来自 `MapView` + `WeekView`，这里只是拼在一起好排。 */
internal data class PlanWeekCard(
    val week: String,
    val label: String,
    val state: String,
    /** 这一周是否已经排到具体某天。false = 还在「待安排」里吃灰（灰卡）。 */
    val scheduled: Boolean,
    val chapter: String,
    val units: List<String>,
    val rangeLabel: String,
    val unitCount: Int,
    /**
     * C-14：这不是承诺表里的真周，而是「今天这一周」的占位刻度。
     * 计划还没排到本周时也要让用户看见「本周在哪」，但它点不开（没有对应的周视图）。
     */
    val placeholder: Boolean = false,
)

/**
 * 计划页：上面是整个计划（一周一格刻度），下面是选中那一周的七天折叠卡。
 *
 * 这一页只做三件事：把后端算好的 view model 摆开、把「选了哪周哪天」记在运行时、把勾选转发给命令。
 * 周次怎么切、还剩几件、哪条该顺延——都是 `:features:learning-process` 算的，页面里不做四则运算。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlanScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    // 进页面才开库：不进计划页的人不该为 SQLite 付启动时间。
    LaunchedEffect(Unit) {
        runtime.refreshPlan()
        runtime.refreshAutoCompletions()
    }
    val dragController = remember { PlanDragController() }
    // 抽屉打开时把内容整块让开：日期格（尤其周五～周日）不能被抽屉盖住，否则拖不过去。
    val panelWidth by animateDpAsState(
        targetValue = if (runtime.planRearrangeOpen) 296.dp else 0.dp,
        animationSpec = tween(durationMillis = 220),
        label = "rearrange-panel-width",
    )

    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    // C-06：计划文档改成**页内浮层**打开。原来点「计划文档」会切到知识库页，
    // 想回计划得自己点导航，且回来时周/天选中态全要重新找；页内浮层不离开计划页。
    var docOpen by remember { mutableStateOf(false) }
    var docPlanId by remember { mutableStateOf<String?>(null) }
    var docWeek by remember { mutableStateOf<String?>(null) }
    Box(
        modifier = modifier.onGloballyPositioned { coordinates -> rootOrigin = coordinates.positionInRoot() },
    ) {
        // 右栏 / 抽屉的显示条件看**窗口**宽度：本页是 flush 页，外壳不套 1120 列，正文列自己限宽 1120dp（再减本页左右各 20dp 内边距），
        // 1440pt 的窗口里 maxWidth 最多 1080dp，拿页面宽度判永远够不到 medium 断点。
        val windowWidthDp = currentWindowWidth().value
        // 抽屉打开时内容永远让开 296dp：盖在日期格上会让「拖到某天」的落点被遮住（现场复现过）。
        // 窄窗让不开（296 抽屉 + 232 列表 + 日卡会把中间列压成一列字），就在抽屉打开期间先把
        // 左侧计划列表收起来，把宽度让给日卡；收起抽屉后列表原样回来。
        // A-07：这里原来写死 1280f，是全站第五个断点；统一回 TrellisBreakpoints 三档之一。
        val drawerOverlays = windowWidthDp < TrellisBreakpoints.medium
        val hideListForDrawer = drawerOverlays && runtime.planRearrangeOpen
        Row(Modifier.fillMaxSize().padding(end = panelWidth)) {
            if (!hideListForDrawer) {
                PlanList(runtime)
                ListSidebarSplitter()
            }
            // 正文列自己限宽 1120 居中：本页现在是 flush 页（外壳不再套 1120 居中列），
            // 不设上限的话 2K/4K 窗口会把周卡拉成一整屏长条。窄窗下它照旧吃满剩余宽度。
            // 宽度取 [PrimaryPageContentMaxWidthDp]（与外壳同一档），页内卡片不再重复 widthIn。
            Box(Modifier.weight(1f).fillMaxHeight()) {
                LazyColumn(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = PrimaryPageContentMaxWidthDp.dp)
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                // 页头：计划页此前没有页标题，左边 232dp 的列表里孤零零一个「计划」。
                // 计划级动作（重排 / 计划设置）从周卡标题行搬到页头右上角，和周卡内容解耦。
                item {
                    PlanHeader(
                        runtime = runtime,
                        onOpenPlanDoc = {
                            // C-06 第 1 步：把目标计划记在页面状态里，浮层自己读文档，
                            // 不再走 AppRuntime.openPlanDocs（那条路会切 currentTab）。
                            runtime.planFocusId?.let { id ->
                                docPlanId = id
                                docWeek = null
                                docOpen = true
                            }
                        },
                    )
                }
                // 错误提示条：不随 refreshPlan 消失，用户点「知道了」才收。
                runtime.planNotice?.let { notice -> item { PlanErrorBanner(notice) { runtime.dismissPlanNotice() } } }
                if (runtime.isSimulatingTime) item { PlanSimulatedBanner(runtime) }
                // C-12：周日/欠复盘的提醒提到页头附近——原来复盘卡埋在 7 张日卡后面，
                // 周日打开计划页根本看不到「该总结了」。
                if (planReviewNeedsTopNudge(runtime.planPendingReviewWeek, runtime.planReviewableWeek)) {
                    item { PlanReviewNudge(runtime) }
                }
                if (runtime.planRhythmHasNews) item { PlanRhythmCard(runtime) }

                // C-10：库打不开时即使上一轮还有 planTitle 残留，也要进错误态——
                // 继续渲染旧周数据会让用户以为「刷新成功、只是没计划」。
                if (runtime.planDbError != null || runtime.planTitle == null) {
                    item { PlanEmpty(runtime) }
                } else {
                    // 阶段进度只在宽屏右栏常驻（见下方 PlanStageRail）：这里不再重复一条阶段条。
                    item { PlanWeekTicker(runtime) }
                    if (runtime.planPendingSelected) {
                        item { PendingDetail(runtime) }
                    } else {
                        item { WeekDetail(runtime, dragController) }
                        if (runtime.planAutoCompletions.isNotEmpty() || runtime.planAutoCompletionBlockedCount > 0) {
                            item { PlanAutoCompletionCard(runtime) }
                        }
                    }
                }
                }
            }
            // 宽屏右栏：阶段进度常驻。抽屉打开时先让位——296 抽屉 + 232 列表 + 196 右栏
            // 会把中间内容列压成一列字（现场复现过「计划」一字一行）；收起抽屉再回来。
            if (!runtime.planRearrangeOpen && shouldShowStageRail(windowWidthDp, runtime.planStages.size)) {
                PlanStageRail(runtime)
            }
        }
        AnimatedVisibility(
            visible = runtime.planRearrangeOpen,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            PlanRearrangeDrawer(runtime, dragController)
        }
        PlanDragGhost(dragController, rootOrigin)
    }
    if (runtime.planSettingsOpen) PlanSettingsDialog(runtime)
    // C-06：页内只读浮层。打开期间用户仍能看见/操作后面的计划页，关掉就回到原位置。
    if (docOpen) {
        docPlanId?.let { planId ->
            PlanDocDialog(
                runtime = runtime,
                planId = planId,
                selectedWeek = docWeek,
                onSelectWeek = { docWeek = it },
                onClose = { docOpen = false },
            )
        }
    }
}

/**
 * 左侧计划列表：和对话页/知识库共用 `ListSidebar` 骨架（贴边、可拖宽、同一套行样式）。
 *
 * 已完成的计划（[AppRuntime.completedPlanIds]，由 `refreshPlan` 按「阶段全完成 + 待安排池空」算好）
 * 从原分类里摘出来，收进底部固定的「已完成」折叠组：
 * - 进行中的计划仍留在原分类下，分类被摘空就整段不画（不留只有标题的空分组）；
 * - 已完成默认收起，标题带数量；组内行与分类里的行是同一套 [PlanSidebarRow]、同一个 `selectPlan`，
 *   计划完成只影响分组位置，不影响用户点开查看/操作。
 */
@Composable
private fun PlanList(runtime: AppRuntime) {
    val visible = runtime.planAll.filter { it.status != "ended" }
    val completed = visible.filter { it.id in runtime.completedPlanIds }
    val active = visible.filter { it.id !in runtime.completedPlanIds }
    val grouped = active.groupBy { runtime.planCategories[it.id] ?: "未分类" }
    ListSidebar(
        title = "学习计划",
        // 头部只数分类里还在进行的那些：完成数由底部「已完成 N」自己报，不重复计。
        count = active.size,
        actionLabel = "",
        onAction = null,
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            grouped.forEach { (category, plans) ->
                if (plans.isEmpty()) return@forEach
                Text(
                    category,
                    style = LocalTrellisTokens.current.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                )
                plans.forEach { plan ->
                    PlanCategorySidebarRow(runtime, plan)
                }
            }
        }
        if (completed.isNotEmpty()) {
            PlanCompletedGroup(runtime, completed)
        }
    }
}

/** 分类下的一行计划：子标题按状态切换（已放弃 / 进行中 / 草稿 / 已排）。 */
@Composable
private fun PlanCategorySidebarRow(runtime: AppRuntime, plan: LearningPlanInfo) {
    PlanSidebarRow(
        title = plan.title,
        planColor = runtime.focusPlanColor(plan.id),
        sub = when {
            // 放弃的计划还留在左栏（历史还能回来看），但要和进行中的一眼分开。
            plan.status == "abandoned" -> "已放弃"
            plan.id == runtime.planFocusId -> "进行中"
            plan.status == "draft" -> "草稿"
            else -> "已排"
        },
        selected = runtime.planFocusId == plan.id,
        muted = plan.status == "abandoned",
        onClick = { runtime.selectPlan(plan.id) },
    )
}

/**
 * 底部固定的「已完成」分组：标题带数量、默认收起，展开后最多占 220dp（内部滚动），
 * 保证它下面的列表头始终留在视野里。行复用 [PlanSidebarRow]，选中态与分类里的计划一致。
 */
@Composable
private fun PlanCompletedGroup(runtime: AppRuntime, plans: List<LearningPlanInfo>) {
    val tokens = LocalTrellisTokens.current
    var expanded by remember { mutableStateOf(false) }
    // 焦点落进组里时自动摊开一次：否则用户正在看的计划藏在收起的分组里，找不到选中态。
    val focusInside = plans.any { it.id == runtime.planFocusId }
    LaunchedEffect(focusInside) { if (focusInside) expanded = true }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .clickable { expanded = !expanded }
                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已完成",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                " " + plans.size,
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (expanded) "▾" else "▸",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                plans.forEach { plan ->
                    PlanSidebarRow(
                        title = plan.title,
                        planColor = runtime.focusPlanColor(plan.id),
                        sub = if (plan.status == "abandoned") "已放弃" else "已完成",
                        selected = runtime.planFocusId == plan.id,
                        muted = plan.status == "abandoned",
                        onClick = { runtime.selectPlan(plan.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanSidebarRow(
    title: String,
    planColor: androidx.compose.ui.graphics.Color,
    sub: String,
    selected: Boolean,
    onClick: () -> Unit,
    muted: Boolean = false,
) {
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
        ListRowSelectionBar(selected)
        Spacer(Modifier.width(8.dp))
        PlanColorDot(planColor)
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (muted) 0.6f else 0.8f),
                )
            }
        }
    }
}

/**
 * 「计划节奏」报告：系统刚替用户推进了一步（结算旧周 / 补下周承诺 / 铺天 / 生成复盘）。
 *
 * 这是状态触发的主动汇报，不是模型说话：只陈述做了什么、还剩什么，用户点「知道了」就收起。
 * 下一次真的又有动作时才会再出现；没有动作时页面保持安静。
 */
@Composable
private fun PlanRhythmCard(runtime: AppRuntime) {
    val report = runtime.planRhythmReport ?: return
    val tokens = LocalTrellisTokens.current
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "计划节奏",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                ChromeTextLink("知道了", onClick = { runtime.dismissPlanRhythmReport() })
            }
            Text(
                report.note.ifBlank { "计划在轨道上。" },
                style = MaterialTheme.typography.bodyMedium,
            )
            val extras = buildList {
                if (report.reviewedWeeks.isNotEmpty()) {
                    // C-05：复盘周不再直接露 2026-W44，翻成「第 N 周（11.16 – 11.22）」，
                    // 和刻度条、周卡、复盘卡用同一套周号口径。
                    add(
                        "周复盘已生成：" +
                            report.reviewedWeeks.joinToString("、") { planWeekHumanLabel(it, runtime.planWeekCards) } +
                            "（可在对话里让管家讲一遍）",
                    )
                }
                if (report.poolRemaining > 0) add("待安排还剩 " + report.poolRemaining + " 个")
            }
            extras.forEach { line ->
                Text(
                    line,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 「AI 自动完成」：笔记整理后按知识点判断、或计时器跑满预估时长后自动勾掉的计划节点。
 *
 * 放在「当天安排」下面：这些勾是机器改的，得让人看得见、能撤销；
 * 撤销过的节点会进屏蔽名单，以后不再被自动完成（卡片右上角可一次性解除）。
 */
@Composable
private fun PlanAutoCompletionCard(runtime: AppRuntime) {
    val entries = runtime.planAutoCompletions
    if (entries.isEmpty() && runtime.planAutoCompletionBlockedCount == 0) return
    val tokens = LocalTrellisTokens.current
    var expanded by remember { mutableStateOf(false) }
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "AI 自动完成",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    " " + entries.size,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (runtime.planAutoCompletionBlockedCount > 0) {
                    ChromeTextLink(
                        label = "解除屏蔽（" + runtime.planAutoCompletionBlockedCount + "）",
                        onClick = { runtime.clearAutoCompletionBlocks() },
                    )
                }
            }
            if (entries.isEmpty()) {
                Text(
                    "笔记里讲到本周节点时，AI 整理完会自动勾上；节点的计时跑满预估时长也会自动勾上。现在没有记录。",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val shown = if (expanded) entries else entries.take(5)
                shown.forEach { entry -> AutoCompletionRow(runtime, entry) }
                if (entries.size > 5) {
                    ChromeTextLink(
                        label = if (expanded) "收起" else "展开全部 " + entries.size + " 条",
                        onClick = { expanded = !expanded },
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoCompletionRow(runtime: AppRuntime, entry: AutoCompletionEntry) {
    var showEvidence by remember(entry.id) { mutableStateOf(false) }
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✔", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(entry.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            ChromeTextLink("撤销", onClick = { runtime.undoAutoCompletion(entry.id) })
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (entry.kind == AutoCompletionKind.Time && entry.source == "activity") {
                Modifier.clickable { runtime.openActivityDay(entry.day) }
            } else {
                Modifier
            },
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.day.ifBlank { "未标注日期" },
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (entry.kind == AutoCompletionKind.Time) {
                        if (entry.source == "activity") {
                            // 屏幕使用来源：只写「学习 + 具体网页/窗口标签」，整行可点，点一下去活动页看归因详情；
                            // 分钟数不摆在这一行（展开的「证据」里还有）。
                            Text(
                                if (entry.sourceTitle.isNotBlank()) "学习 · " + entry.sourceTitle
                                else "来自屏幕使用",
                                style = tokens.type.control,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Text(
                                "来自计时 · 实际 " + entry.actualMinutes + " 分钟" +
                                    if (entry.plannedMinutes > 0) "（预估 " + entry.plannedMinutes + " 分钟）" else "",
                                style = tokens.type.control,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            "来自《" + entry.noteTitle.ifBlank { "未命名笔记" } + "》",
                            style = tokens.type.control,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { runtime.openAutoCompletionNote(entry.id) },
                        )
                    }
                }
                if (entry.chapter.isNotBlank()) {
                    Text(
                        entry.chapter,
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (entry.kind == AutoCompletionKind.Time && entry.source == "activity") {
                // 屏幕使用来源的「学习 · 网页标题」有详情可看：跳活动页、落在归因那一天。
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "详情",
                        style = tokens.type.control,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { runtime.openActivityDay(entry.day) },
                    )
                    if (entry.evidence.isNotBlank()) {
                        Text(
                            if (showEvidence) "收起证据" else "看证据",
                            style = tokens.type.control,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { showEvidence = !showEvidence },
                        )
                    }
                }
            } else if (entry.evidence.isNotBlank()) {
                Text(
                    if (showEvidence) "收起证据" else "看证据",
                    style = tokens.type.control,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { showEvidence = !showEvidence },
                )
            }
        }
        if (showEvidence && entry.evidence.isNotBlank()) {
            Text(
                "“" + entry.evidence + "”",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 「模拟时间」徽章。
 *
 * 开发者模式拨了日期后必须让人一眼看见，否则截图、演示、真实使用都会分不清
 * 页面上的「今天」到底是哪天。顺带把最常用的两个跳转按钮放在这里：
 * +1 天（看日切/逾期）、+1 周（看结算/结转/周日预铺）。
 */
@Composable
private fun PlanSimulatedBanner(runtime: AppRuntime) {
    val simulated = runtime.simulatedToday ?: return
    val tokens = LocalTrellisTokens.current
    PlanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    // C-16：调试横幅也走同一套单日写法，不再摆 `2026-11-24` 的 ISO 日期。
                    "模拟时间 · " + monthDayLabel(simulated.toString()),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "真实时间 " + monthDayLabel(java.time.LocalDate.now().toString()) +
                        "；计划相关的结算、补周、复盘、铺天都按模拟日期走。这只是调试工具，不要在上面决定真实计划。",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (runtime.devClockOnRealHome) {
                    Text(
                        "正在主数据目录（" + runtime.home.absolutePath + "）上模拟：拨日期会真的写计划数据，建议先备份。",
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            if (runtime.devClockAllowed) {
                ChromeButton(label = "+1 天", onClick = { runtime.jumpSimulatedDays(1) })
                Spacer(Modifier.width(6.dp))
                ChromeButton(label = "+1 周", onClick = { runtime.jumpSimulatedWeeks(1) })
                Spacer(Modifier.width(6.dp))
                ChromeTextLink("退出模拟", onClick = { runtime.applySimulatedToday(null) })
            }
        }
    }
}

/**
 * 计划页错误提示条：失败原因在页面上停住，不被 `refreshPlan` 的清理和弹窗的 scrim 吞掉。
 *
 * 计划页以前只有周条里那一行 `planMessage`：它 maxLines=1、每次刷新都清空，
 * 弹窗里的保存失败也被弹窗盖住——用户看到的就是「点了保存，什么也没发生」。
 */
@Composable
private fun PlanErrorBanner(message: String, onDismiss: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    PlanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                message,
                style = tokens.type.body,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            ChromeTextLink("知道了", onClick = onDismiss)
        }
    }
}

/**
 * 计划设置：只放「这个计划自己的属性」。
 *
 * 为什么不做成全局设置页的一项：每天投入是计划属性——同一台机器上「考研」和「读书」的节奏不一样，
 * 所以入口必须在计划页、只改当前选中的计划。
 */
@Composable
private fun PlanSettingsDialog(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    var confirmAbandon by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val planTitle = runtime.planTitle ?: ""
    val planAbandoned = runtime.planAll.firstOrNull { it.id == runtime.planFocusId }?.status == "abandoned"
    AlertDialog(
        onDismissRequest = { runtime.closePlanSettings() },
        title = { Text("计划设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "只改当前这个计划（" + planTitle + "）；换一个计划就是另一套。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("每天能投入多少分钟", style = MaterialTheme.typography.labelLarge)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // C-28：换宿主控件，别在弹窗里混一块 M3 OutlinedButton。
                    ChromeButton(
                        label = "−",
                        filled = false,
                        onClick = { runtime.bumpPlanDailyDraft(-5) },
                    )
                    Text(
                        runtime.planDailyDraft.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("分钟", style = MaterialTheme.typography.bodyMedium)
                    ChromeButton(
                        label = "+",
                        filled = false,
                        onClick = { runtime.bumpPlanDailyDraft(5) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30, 45, 60, 90, 120).forEach { minutes ->
                        // C-21：时长统一「约 N 分钟」，不再写 30′。
                        ChromeTextLink(minutes.toString() + " 分钟", onClick = { runtime.choosePlanDailyDraft(minutes) })
                    }
                }
                Text(
                    "时间只做参考：排程会尽量按这个数往一天里摊开，不会因为超出就不排；已经排好的天不会自动重排。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                runtime.planSettingsError?.let { error ->
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // C-28：危险操作收进独立的「危险区」分区：和上面「改数字」用分隔线断开，
                // 标题写明这是不可撤销的动作，不再混在正文里。
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = tokens.colors.rule)
                Text(
                    "危险区",
                    style = tokens.type.caption,
                    color = MaterialTheme.colorScheme.error,
                )
                if (planAbandoned) {
                    Text(
                        "删除这个计划",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        "计划已经放弃，可以把它从列表里删掉：删除后计划页与计划列表都不再出现它。" +
                            "底层的事件记录会保留用于追溯（数据文件不会立刻变小），所以删除是不可逆的界面操作。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ChromeButton(
                        label = "删除这个计划",
                        filled = false,
                        destructive = true,
                        onClick = { confirmDelete = true },
                    )
                } else {
                    Text(
                        "放弃这个计划",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        "放弃后计划会结束：排好的节点不再出现，也不会再自动排周。左栏会留一行灰色「已放弃」，之后还能回来看；" +
                            "不想留着的话，放弃后可以在同一个弹窗里把它删掉。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ChromeButton(
                        label = "放弃这个计划",
                        filled = false,
                        destructive = true,
                        onClick = { confirmAbandon = true },
                    )
                }
            }
        },
        confirmButton = {
            ChromeButton(label = "保存", onClick = { runtime.savePlanDailyMinutes() })
        },
        dismissButton = {
            ChromeTextLink("取消", onClick = { runtime.closePlanSettings() })
        },
    )
    if (confirmAbandon) {
        AlertDialog(
            onDismissRequest = { confirmAbandon = false },
            title = { Text("放弃「" + planTitle + "」？") },
            text = {
                Text(
                    "已经排好的节点不会消失，只是不再排在待办里、也不会再自动排周。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                ChromeButton(
                    label = "确认放弃",
                    destructive = true,
                    onClick = {
                        confirmAbandon = false
                        runtime.planFocusId?.let { runtime.abandonPlan(it) }
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("再想想", onClick = { confirmAbandon = false })
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("从列表里删除「" + planTitle + "」？") },
            text = {
                Text(
                    "删除后它不会出现在计划列表和计划页里，也不会再被任何自动流程排期。" +
                        "底层事件记录保留用于追溯；界面里没有「恢复」入口，要恢复得改数据。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                ChromeButton(
                    label = "确认删除",
                    destructive = true,
                    onClick = {
                        confirmDelete = false
                        runtime.planFocusId?.let { runtime.deleteAbandonedPlan(it) }
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("再想想", onClick = { confirmDelete = false })
            },
        )
    }
}

/**
 * 计划页页头：标题 + 当前计划名 + 计划级动作。
 *
 * C-11：这里原来并排四条同权重文本链（目标 / 计划文档 / 重排 / 计划设置），
 * 看不出「下一步该点哪个」。现在只留两条常显动作——「目标」是页面导航、计划页的主操作
 * 是「计划文档」（描边按钮，带文档图标）；低频的「重排」「计划设置」收进 `⋯` 菜单，
 * 用分隔线把「打开面板」和「改计划属性」分开。没有新增 Chrome 组件，复用现有
 * ChromeTextLink / ChromeButton / DropdownMenu。
 */
@Composable
private fun PlanHeader(runtime: AppRuntime, onOpenPlanDoc: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    val focusedAbandoned = runtime.planAll
        .firstOrNull { it.id == runtime.planFocusId }
        ?.status == "abandoned"
    var moreOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        runtime.planFocusId?.let {
            PlanColorDot(runtime.focusPlanColor(it))
            Spacer(Modifier.width(8.dp))
        }
        ChromePageHeader(
            // A-21：一级页保留「计划」标题；副标题就是当前计划名（原来标题下另起一行的 planTitle 已并入这里，
            // 不再重复一遍）。没有计划时副标题说明空态。
            title = "计划",
            // C-10：计划库打不开时不能再说「还没有计划」——那是把错误伪装成空态。
            subtitle = when {
                runtime.planDbError != null -> "计划库打不开"
                else -> (runtime.planTitle ?: "还没有计划") + if (focusedAbandoned) " · 已放弃" else ""
            },
            actions = {
                // C-08：「目标」是页面导航，不该依附「当前有计划」——计划全部结束/一份都没有时，
                // 目标页仍然要能进（里程碑、归档目标都还在）。
                val activeGoals = runtime.goals.count { it.status == "active" }
                ChromeTextLink(
                    if (activeGoals > 0) "目标 · $activeGoals" else "目标",
                    onClick = { runtime.openGoalScreen() },
                )
                if (runtime.planTitle != null) {
                    Spacer(Modifier.width(tokens.space.s))
                    // 主操作：唯一带边框的动作，和两条文字链区分开；▤ 是「文档」的旧式符号，不引入图标依赖。
                    // C-06：打开的是页内只读浮层，不再切到知识库页。
                    ChromeButton(
                        label = "▤ 计划文档",
                        filled = false,
                        onClick = onOpenPlanDoc,
                    )
                    Spacer(Modifier.width(tokens.space.s))
                    Box {
                        ChromeTextLink("⋯ 更多", onClick = { moreOpen = true })
                        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            // 重排是「打开/收起抽屉」的开关，计数放在菜单项里，页头不再挂数字。
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            runtime.planRearrangeOpen -> "⇄ 收起重排面板"
                                            runtime.planRearrangeCount > 0 -> "⇄ 重排 · " + runtime.planRearrangeCount
                                            else -> "⇄ 重排"
                                        },
                                    )
                                },
                                onClick = {
                                    moreOpen = false
                                    runtime.togglePlanRearrange()
                                },
                            )
                            HorizontalDivider(color = tokens.colors.rule)
                            // 计划设置改的是「这个计划自己的属性」，和上面的面板开关不是一类事。
                            DropdownMenuItem(
                                text = { Text("计划设置") },
                                onClick = {
                                    moreOpen = false
                                    runtime.openPlanSettings()
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

/**
 * C-10：计划库打不开时，页面此前和「一份计划都没有」长得一模一样（都是 PlanEmpty），
 * 还劝用户「去对话里安排」——用户会以为数据没了。错误态必须说清三件事：
 * 打不开、原因、怎么重试；并给诊断页入口（诊断页在设置/诊断二级页，不归本页改）。
 */
@Composable
private fun PlanEmpty(runtime: AppRuntime) {
    val dbError = runtime.planDbError
    if (dbError != null) {
        val tokens = LocalTrellisTokens.current
        PlanCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "计划库打不开",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    "不是「没有计划」：库文件在，但这次没打开成功，所以下面的内容读不出来。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    dbError,
                    style = tokens.type.caption,
                    fontFamily = AppFonts.mono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // planMessage 里通常也带一句「计划库打不开：…」；错误态已经把原因写清楚了，
                // 这里只在它说的是别的事（例如「先在计划页建一份计划」）时才补一行。
                runtime.planMessage
                    ?.takeIf { !it.startsWith("计划库打不开") }
                    ?.let { message ->
                        Text(
                            message,
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 重试走 refreshPlan：AppRuntime 内部会重新 learningPlan() 打开库并刷新错误态。
                    ChromeButton(label = "重试", filled = false, onClick = { runtime.refreshPlan() })
                    // 诊断页是设置页底部的二级页（AppScreen 渲染），这里只跳过去；返回会落到设置页。
                    ChromeTextLink("打开诊断页", onClick = { runtime.currentTab = TAB_DIAG })
                }
            }
        }
        return
    }
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("没有正在进行的计划", style = MaterialTheme.typography.titleMedium)
            Text(
                // B-14：全站统一叫「管家」（任务页空态已经是这个称呼）。
                runtime.planMessage ?: "在对话里说「我想学 xx，帮我排个计划」，管家会把周次和单元排好，然后这里就有内容了。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            // 空态必须有一个动作：原来只有两句说明，看完了也不知道下一步点哪。
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeButton(
                    label = "去对话里安排",
                    filled = false,
                    onClick = { runtime.currentTab = TAB_CHAT },
                )
                // C-08：一份计划都没有时「目标」仍然要能进（页头也有，这里给空态一个就地入口）。
                ChromeTextLink("看目标", onClick = { runtime.openGoalScreen() })
            }
        }
    }
}

/** C-12：页头顶条只在「有旧周欠复盘」或「今天是本周最后一天」时出现。 */
internal fun planReviewNeedsTopNudge(pendingWeek: String?, reviewableWeek: String?): Boolean =
    pendingWeek != null || reviewableWeek != null

/**
 * C-12：周复盘提醒条。
 *
 * 周复盘卡本身已经移到日卡之前（见 `WeekDetail`），但周日打开计划页时用户先看到的是
 * 周刻度/像素条；再给一条紧贴页头的提醒，保证「该总结了」在首屏可见。
 */
@Composable
private fun PlanReviewNudge(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val pendingWeek = runtime.planPendingReviewWeek
    val reviewableWeek = runtime.planReviewableWeek
    val scope = rememberCoroutineScope()
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("周复盘", style = tokens.type.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (pendingWeek != null) {
                    ChromeTextLink("生成复盘", onClick = { runtime.generatePlanReview() })
                } else if (reviewableWeek != null) {
                    ChromeTextLink(
                        "生成本周总结",
                        onClick = { scope.launch { runtime.generateWeekReview(reviewableWeek) } },
                    )
                }
            }
            Text(
                when {
                    // C-05：欠账周也写成「第 N 周（区间）」，不露 ISO 周号。
                    pendingWeek != null -> planWeekHumanLabel(pendingWeek, runtime.planWeekCards) + " 已经结束，复盘还没生成。"
                    reviewableWeek != null -> "今天是这周最后一天：不用等周一，可以先把这一周的总结做了。"
                    else -> ""
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * C-06：计划文档的页内只读浮层（替代原来跳知识库页）。
 *
 * 只读、不编辑：改文档仍然跟管家说。这里用 `runtime.planDocStore` 直接读文件，
 * 不碰 AppRuntime 的 `openPlanDocs`（那条路会切 `currentTab`，是这次要去掉的跳转）。
 * 计划文档的完整版仍在知识库「计划文档」分类里（那里有目录/全文）；这个浮层只解决
 * 「点一下就回来、不迷路」。
 */
@Composable
private fun PlanDocDialog(
    runtime: AppRuntime,
    planId: String,
    selectedWeek: String?,
    onSelectWeek: (String?) -> Unit,
    onClose: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    // 浮层可能在计划页打开前出现（测试/极端时序）：lateinit 未初始化时按「没有文档」处理。
    val store = runCatching { runtime.planDocStore }.getOrNull()
    val weeks = remember(planId) {
        store?.let { runCatching { it.weeks(planId) }.getOrDefault(emptyList()) } ?: emptyList()
    }
    val markdown = remember(planId, selectedWeek) {
        store?.let {
            runCatching {
                if (selectedWeek == null) it.read(planId) else it.readWeek(planId, selectedWeek)
            }.getOrNull()
        }
    }
    val planTitle = runtime.planAll.firstOrNull { it.id == planId }?.title
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                if (selectedWeek == null) "计划文档" else "计划文档 · " + planWeekHumanLabel(selectedWeek, runtime.planWeekCards),
            )
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (planTitle != null) {
                    Text(
                        planTitle,
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChromeTextLink(
                        label = "总览",
                        onClick = { onSelectWeek(null) },
                    )
                    weeks.forEach { week ->
                        ChromeTextLink(
                            // 周标签也用「第 N 周（区间）」口径，和页面其它地方一致。
                            label = planWeekHumanLabel(week, runtime.planWeekCards),
                            onClick = { onSelectWeek(week) },
                        )
                    }
                }
                HorizontalDivider(color = tokens.colors.rule)
                val body = markdown.orEmpty()
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (body.isBlank()) {
                        Text(
                            if (selectedWeek == null) "这份计划还没有计划文档。" else "这一周还没有计划文档。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "要写或改，直接跟管家说；文档是给「先想清楚再排」用的，不在这里编辑。",
                            style = tokens.type.meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        MarkdownText(body, showLinkUrl = false)
                    }
                }
            }
        },
        confirmButton = {
            ChromeButton(label = "关闭", onClick = onClose)
        },
    )
}

/**
 * 「待安排」详情：把整个集合平铺出来（带预计分钟），按章节分组。
 *
 * 这里不排程、不勾选：这些节点还没落到某一天，勾选得先等它被排进某周某天。
 */
@Composable
private fun PendingDetail(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "待安排 · " + runtime.planPendingNodes.size + " 个节点",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "还没排到某一天；排的时候按每天投入参考一下，不强制卡满",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val totalMinutes = runtime.planPendingNodes.sumOf { it.estimateMinutes }
            Text(
                buildString {
                    append("合计 ").append(totalMinutes).append(" 分钟")
                    val daily = runtime.planDailyMinutes
                    if (daily != null && daily > 0) {
                        append(" · 参考每天 ").append(daily).append(" 分钟，约 ")
                        append((totalMinutes + daily - 1) / daily).append(" 天")
                    } else {
                        append(" · 还没设每天投入参考值，排程会先问你一句")
                    }
                },
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            runtime.planPendingNodes.groupBy { it.chapter.ifBlank { "未分章" } }.forEach { (chapter, units) ->
                Text(
                    chapter,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                units.forEach { unit ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // C-13：原来是一个 16dp 空心方框——看着像复选框，其实点了没反应。
                        // 换成明确的项目符号（不可交互），免得用户反复点。
                        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                            Text("•", style = tokens.type.meta, color = tokens.colors.ink3)
                        }
                        Text(unit.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            PlanUnitBand.describe(unit.estimateMinutes) + " · " + unitKindLabel(unit.kind),
                            style = tokens.type.caption,
                            fontFamily = AppFonts.mono,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 下半：选中周里的七天，一天一张折叠卡（今天默认摊开）。 */
@Composable
private fun WeekDetail(runtime: AppRuntime, controller: PlanDragController) {
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (runtime.planScheduleMode == "queue") PlanWeekQueueCard(runtime)
            // C-12：复盘卡提到 7 张日卡**之前**——它原来在整周折叠卡的末尾，周日打开页面
            // 根本滚不到；现在先看结论（这周做得怎么样/要不要补），再看每天细节。
            PlanReviewSection(runtime)
            PlanDayAccordion(runtime, controller, onlyCompleted = runtime.planScheduleMode == "queue")
        }
    }
}

/**
 * queue 模式的本周节点：只列还没完成的，前 5 个常驻，其余展开。
 *
 * 勾掉之后节点从列表消失、落到当天的完成记录里（日折叠卡），不再有「排到某天」这一步。
 */
@Composable
private fun PlanWeekQueueCard(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val remaining = runtime.planQueueUnits.filter { it.state != "done" }
    val doneCount = runtime.planQueueUnits.size - remaining.size
    var expanded by remember(runtime.planSelectedWeek) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("本周节点", style = tokens.type.meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                if (runtime.planQueueUnits.isEmpty()) "" else "$doneCount/" + runtime.planQueueUnits.size + " 已完成",
                style = tokens.type.caption,
                fontFamily = AppFonts.mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (runtime.planQueueUnits.isEmpty()) {
            // C-22/C-30：同一张卡里只留一句空态 + 一个动作；称呼统一「管家」，不再写 AGENT。
            Text(
                "这一周还没有节点。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            ChromeButton(
                label = "去对话里让管家排",
                filled = false,
                onClick = { runtime.currentTab = TAB_CHAT },
            )
            return@Column
        }
        if (remaining.isEmpty()) {
            Text(
                "这一周的节点都完成了。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val visible = if (expanded) remaining else remaining.take(5)
        visible.forEach { unit ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ChromeCheckbox(checked = false, onCheckedChange = { runtime.completePlanUnit(unit.id) })
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(unit.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        buildString {
                            // chapter 是「阶段 · 主题」：队列卡只显示主题，阶段在右栏看。
                            if (unit.chapter.isNotBlank()) append(unit.chapter.substringAfter(" · ")).append(" · ")
                            append(PlanUnitBand.describe(unit.estimateMinutes))
                            append(" · ").append(unitKindLabel(unit.kind))
                        },
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (remaining.size > 5) {
            ChromeTextLink(
                if (expanded) "收起" else "还有 " + (remaining.size - 5) + " 个 · 展开",
                onClick = { expanded = !expanded },
            )
        }
    }
}

/**
 * 周复盘 / 本周总结。
 *
 * 结构完全按后端 `ReviewView` 的字段摆：narrative 是给人看的那段话，facts 是数字
 * （完成/逾期/投入），question 是要用户回答的问题，suggestion 是「要不要调整」的建议。
 *
 * C-03：这里原来是一条 if/else——有旧周欠账时渲染的是「旧账」分支，周日的
 * 「生成本周总结」按钮被吞掉。现在三块各自独立渲染：已生成的复盘、旧周欠账、
 * 本周总结；同一天既欠旧账、又是周日时，两个动作都能看到。
 *
 * C-16：欠账周不再直接露 `2026-W44`，写成「11.16 – 11.22 那一周」。
 */
@Composable
private fun PlanReviewSection(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val pendingWeek = runtime.planPendingReviewWeek
    val review = runtime.planReview
    val selectedWeek = runtime.planSelectedWeek
    val reviewableWeek = runtime.planReviewableWeek
    // 只对「选中的就是这一周」开放：在别的周上看复盘时不该冒出一个总结本周的按钮。
    val canGenerateThisWeek = reviewableWeek != null && reviewableWeek == selectedWeek && review == null
    if (pendingWeek == null && review == null && !canGenerateThisWeek) return
    val scope = rememberCoroutineScope()
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 块一：选中周已经生成的复盘。
            if (review != null) {
                // C-05：复盘卡标题带人话周号，不再只写「周复盘」让人对不上是哪一周。
                val reviewWeekLabel = selectedWeek?.takeIf { it.isNotBlank() }
                    ?.let { planWeekHumanLabel(it, runtime.planWeekCards) }
                ReviewBlockTitle(
                    if (reviewWeekLabel.isNullOrBlank()) "周复盘" else "周复盘 · " + reviewWeekLabel,
                    tokens,
                )
                Text(review.narrative, style = MaterialTheme.typography.bodyMedium)
                if (review.facts.isNotEmpty()) {
                    review.facts.forEach { fact ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                fact.label,
                                style = tokens.type.meta,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(fact.value, style = tokens.type.meta)
                        }
                    }
                }
                if (review.question.isNotBlank()) {
                    Text(
                        review.question,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                review.suggestion?.let { suggestion ->
                    Text(
                        "建议：" + suggestion.action +
                            (if (suggestion.cost.isBlank()) "" else "（代价：" + suggestion.cost + "）") +
                            (if (suggestion.expectedEffect.isBlank()) "" else "，预期：" + suggestion.expectedEffect),
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 块二：旧周欠账（独立渲染，不再和下面的本周总结抢同一个分支）。
            if (pendingWeek != null) {
                if (review != null) HorizontalDivider(color = tokens.colors.rule)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ReviewBlockTitle("待补复盘", tokens)
                    Spacer(Modifier.weight(1f))
                    ChromeTextLink("生成复盘", onClick = { runtime.generatePlanReview() })
                }
                Text(
                    // C-05：这里的周号同样走人话标签（第 N 周 + 日期区间）。
                    planWeekHumanLabel(pendingWeek, runtime.planWeekCards) + " 已经结束，复盘还没生成。点「生成复盘」补一份。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            // 块三：周日当天提前生成本周总结。
            if (canGenerateThisWeek) {
                // canGenerateThisWeek 已保证 review == null；只可能在旧账下面再画一条分隔线。
                if (pendingWeek != null) HorizontalDivider(color = tokens.colors.rule)
                ReviewBlockTitle("本周总结", tokens)
                Text(
                    "今天是这周最后一天：不用等周一，先把这一周的总结做了。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ChromeButton(
                    label = "生成本周总结",
                    filled = false,
                    onClick = {
                        selectedWeek?.let { week ->
                            scope.launch { runtime.generateWeekReview(week) }
                        }
                    },
                )
            }
        }
    }
}

/** 复盘卡里的小节标题：和卡内其它「小标」同一档。 */
@Composable
private fun ReviewBlockTitle(text: String, tokens: TrellisTokens) {
    Text(
        text,
        style = tokens.type.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 页内的卡片壳：跟首页同一套卡片样式（圆角/填充/描边/硬阴影都听 [LocalCardStyle]）。
 *
 * A-18：这里以前永远画 1dp 描边、也不画硬阴影（只在硬阴影模式缩进 4dp），
 * 所以「扁平无边框」和「贴纸」两种样式在计划卡上都不生效。现在按 `style.border` /
 * `style.hardShadow` 走，和宿主卡片（SlotArea.SlotCard）同一套画法。
 */
@Composable
private fun PlanCard(content: @Composable () -> Unit) {
    val style = LocalCardStyle.current
    val shape = RoundedCornerShape(style.radius)
    val container = if (style.filled) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 版心宽度由外层 LazyColumn 的 PrimaryPageContentMaxWidthDp 统一限，卡片不再叠加 widthIn（A-08）。
            // 不再画贴纸硬阴影：立体感只靠面与底的色阶差（用户定的）。
            ,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(container)
                .then(
                    if (style.border) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    } else {
                        Modifier
                    },
                )
                .padding(18.dp),
        ) {
            content()
        }
    }
}
