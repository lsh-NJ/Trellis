package dev.trellis.app.mobile

import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import dev.trellis.app.desktop.capsuleEdgeMotion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.app.desktop.AutoSyncEdgeProgress
import dev.trellis.app.desktop.SyncCornerProgress
import dev.trellis.app.desktop.FocusMode
import dev.trellis.app.desktop.LocalTrellisTokens
import dev.trellis.app.desktop.NavChatIcon
import dev.trellis.app.desktop.NavKnowledgeIcon
import dev.trellis.app.desktop.NavPlanIcon
import dev.trellis.app.desktop.NavTasksIcon
import dev.trellis.app.desktop.TreePlanScreen
import dev.trellis.app.checkin.PhonePlanWorkspace
import dev.trellis.app.desktop.GoalScreen
import dev.trellis.app.desktop.PlanDocPage
import dev.trellis.app.desktop.PracticeScreen
import dev.trellis.app.desktop.TAB_ACTIVITY
import dev.trellis.app.desktop.TAB_CHAT
import dev.trellis.app.desktop.TAB_DIAG
import dev.trellis.app.desktop.TAB_GOALS
import dev.trellis.app.desktop.TAB_KNOWLEDGE
import dev.trellis.app.desktop.TAB_PLAN
import dev.trellis.app.desktop.TAB_PLUGINS
import dev.trellis.app.desktop.TAB_PRACTICE
import dev.trellis.app.desktop.TAB_SETTINGS
import dev.trellis.app.desktop.TAB_TASKS
import dev.trellis.kernel.audit.Actor
import dev.trellis.kernel.capability.Capabilities
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay

/** 五个页签，顺序就是一天的用法：看今天 → 排计划 → 问 AI → 记笔记 → 改设置。 */
enum class PhoneTab(val label: String) {
    Today("今日"),
    Plan("计划"),
    Chat("对话"),
    Knowledge("知识"),
    Me("我的"),
}

/**
 * 二级页。知识网络是「知识」页里的一个分段，不算二级页。
 *
 * 前三个从「我的」手点进来；后三个是**运行时驱动的**（目标/练习/计划文档）：
 * 入口在桌面别处（计划页「目标 · N」「计划文档」、对话页的练习提议卡），
 * 手机靠下面的导航 LaunchedEffect 把 currentTab / planDocBrowseId 翻译成 sub。
 */
enum class PhoneSubPage { Plugins, Activity, Diagnostics, Goals, Practice, PlanDoc }

/** 手机页签 -> 运行时页签。 */
internal fun runtimeTabFor(tab: PhoneTab): Int = when (tab) {
    PhoneTab.Today -> TAB_TASKS
    PhoneTab.Plan -> TAB_PLAN
    PhoneTab.Chat -> TAB_CHAT
    PhoneTab.Knowledge -> TAB_KNOWLEDGE
    PhoneTab.Me -> TAB_SETTINGS
}

/** 运行时页签 -> 手机页签；二级页（目标/练习/活动等）不在这里处理。 */
internal fun phoneTabFor(runtimeTab: Int): PhoneTab? = when (runtimeTab) {
    TAB_TASKS -> PhoneTab.Today
    TAB_PLAN -> PhoneTab.Plan
    TAB_CHAT -> PhoneTab.Chat
    TAB_KNOWLEDGE -> PhoneTab.Knowledge
    TAB_SETTINGS -> PhoneTab.Me
    else -> null
}

/** 运行时页签 -> 手机二级页。 */
internal fun runtimeTabForSubPage(page: PhoneSubPage): Int = when (page) {
    PhoneSubPage.Plugins -> TAB_PLUGINS
    PhoneSubPage.Activity -> TAB_ACTIVITY
    PhoneSubPage.Diagnostics -> TAB_DIAG
    PhoneSubPage.Goals -> TAB_GOALS
    PhoneSubPage.Practice -> TAB_PRACTICE
    PhoneSubPage.PlanDoc -> TAB_KNOWLEDGE
}

/**
 * 首次组合时 runtime.currentTab 应该是什么。
 *
 * 产品路径 startSubPage 为 null；预览器可能直接停在某个二级页，不能让它被
 * “默认任务页”覆盖。
 */
private fun initialRuntimeTab(startTab: Int, startSubPage: PhoneSubPage?): Int {
    if (startSubPage != null) return runtimeTabForSubPage(startSubPage)
    val safe = startTab.coerceIn(0, PhoneTab.entries.size - 1)
    return runtimeTabFor(PhoneTab.entries[safe])
}

/**
 * 手机端根界面。
 *
 * 和桌面版的关系：**同一套运行时，完全不同的排版**。
 * 桌面是一屏铺开 12 栏（一次看很多），手机是一次一件事（底部五个页签 + 单列）。
 * 这里不做「把桌面界面缩到 390dp」，而是按手指的尺寸重新组织信息。
 *
 * [backHandler] 是给安卓壳用的：返回键的逻辑属于宿主（桌面没有这个键），
 * 但「现在能不能回退」只有界面自己知道，所以由壳注入一个包装器，而不是把
 * `androidx.activity` 引进共享源码。
 */
@Composable
fun PhoneApp(
    runtime: AppRuntime,
    startTab: Int = 0,
    backHandler: (@Composable (enabled: Boolean, onBack: () -> Unit) -> Unit)? = null,
    /** 只给预览器用：知识页默认停在「笔记」还是「网络」，网络页默认「结构」还是「总览」。 */
    startKnowledgeTab: Int = 0,
    startGraphMode: Int = 0,
    /** 只给预览器用：进来就打开某一篇笔记。 */
    startNoteId: String? = null,
    /**
     * 通知点开时该落到哪个页签（序号见 [PhoneTab]）。
     *
     * 和 [startTab] 的区别：那是首次组合的初值，这是**任何时刻**都可能来的指令 ——
     * 应用在后台时点了通知，Activity 走 onNewIntent，界面早就组合过了。
     * [openTabToken] 每次点击自增，用来表达「又点了同一条」。
     */
    openTab: Int? = null,
    openTabToken: Int = 0,
    /**
     * 「从文件安装插件」的选文件动作。
     *
     * 共享层没有文件选择器：桌面是 `JFileChooser`，安卓是 SAF，都是壳的事。
     * 传 null（预览器、没有宿主的场景）时这个按钮就不出现 —— 不摆一个点了没反应的入口。
     */
    onPickPluginArchive: ((onPicked: (java.io.File) -> Unit) -> Unit)? = null,
    /** 只给预览器用：进来就停在某个二级页（插件 / 活动 / 诊断）。 */
    startSubPage: PhoneSubPage? = null,
    openFocusSessionId: String? = null,
    openFocusToken: Int = 0,
) {
    PhoneTheme(runtime) {
        var tab by remember { mutableIntStateOf(startTab.coerceIn(0, PhoneTab.entries.size - 1)) }
        var sub by remember { mutableStateOf(startSubPage) }
        var runtimeTabSynced by remember { mutableStateOf(false) }
        var openFocusSheet by remember { mutableStateOf(false) }

        LaunchedEffect(runtime, openFocusSessionId, openFocusToken) {
            if (openFocusSessionId != null && runtime.revealFocusTimer(openFocusSessionId)) {
                openFocusSheet = true
            }
        }

        // 二级页的「返回」有两层：桌面二级页自己的返回键只复位运行时
        // （closeGoalScreen / closePractice / closePlanDocs），不会碰手机本地的 sub。
        // 从底部页签或系统返回离开时要反过来：先替它们把运行时复位，再收 sub；
        // 否则下面的导航 LaunchedEffect 看到 currentTab 还停在 TAB_GOALS / TAB_PRACTICE，
        // 下一帧又把人拽回那一页 —— 表现是「点返回没反应」。
        fun closeSubPage() {
            when (sub) {
                PhoneSubPage.Goals -> runtime.closeGoalScreen()
                PhoneSubPage.Practice -> runtime.closePractice()
                PhoneSubPage.PlanDoc -> {
                    runtime.closePlanDocs()
                    runtime.currentTab = TAB_KNOWLEDGE
                }
                PhoneSubPage.Activity -> runtime.currentTab =
                    if (tab == PhoneTab.Plan.ordinal) TAB_PLAN else TAB_SETTINGS
                PhoneSubPage.Plugins,
                PhoneSubPage.Diagnostics,
                -> runtime.currentTab = TAB_SETTINGS
                null -> Unit
            }
            sub = null
        }

        /** 切到某个运行时页签，并顺手收掉不相关的二级页。 */
        fun switchToRuntimeTab(target: Int) {
            if (sub != null) closeSubPage()
            runtime.currentTab = target
        }

        // 初始化运行时状态：手机页签是本地状态，但 AI、插件动作、未读判断都读
        // runtime.currentTab，所以两者必须从第一帧就对齐。
        LaunchedEffect(Unit) {
            runtime.currentTab = initialRuntimeTab(startTab, startSubPage)
            runtimeTabSynced = true
        }

        // 通知点开：落到对应页签，同时更新运行时。用 token 而不是拿 tab 本身做 key ——
        // 「点同一条通知两次」也要重新跳一次，否则第二次什么都不会发生。
        LaunchedEffect(openTabToken) {
            if (openTabToken > 0 && openTab != null) {
                closeSubPage()
                val next = openTab.coerceIn(0, PhoneTab.entries.size - 1)
                tab = next
                runtime.currentTab = runtimeTabFor(PhoneTab.entries[next])
            }
        }

        // 跨页跳转统一在这里消费。
        //
        // 桌面和手机共用 runtime.currentTab：AI 的 open_tab、插件的 openPage、
        // 管家“打开会话”、计划页“目标/计划文档”都只改运行时，由这里翻译成
        // 手机页签或二级页。反过来，底部页签切换也会写回 runtime.currentTab。
        //
        // pendingActivityDay 是普通 var，不是 Compose 状态，不会触发重组；这里跟 tick
        // 一起轮询（根组合每秒 refresh 一次 tick），最多晚一秒切页，代价只有一次空判。
        LaunchedEffect(
            runtime.pendingKnowledgeReveal,
            runtime.currentTab,
            runtime.pendingActivityDay,
            runtime.planDocBrowseId,
            runtime.tick,
            runtimeTabSynced,
        ) {
            if (!runtimeTabSynced) return@LaunchedEffect
            val target = runtime.currentTab
            val planDocOpen = runtime.planDocBrowseId != null
            when {
                // 「去知识里看」：计划页点「打开来源笔记」写 pendingKnowledgeReveal。
                // 先收掉可能占着整页的二级页，再把运行时钉回知识页。
                runtime.pendingKnowledgeReveal != null -> {
                    switchToRuntimeTab(TAB_KNOWLEDGE)
                    tab = PhoneTab.Knowledge.ordinal
                    sub = null
                }
                // 计划文档：桌面是在知识库里让出整页，手机落到「知识」页签 + 二级页。
                planDocOpen -> {
                    if (sub != PhoneSubPage.PlanDoc && sub != null) closeSubPage()
                    runtime.currentTab = TAB_KNOWLEDGE
                    tab = PhoneTab.Knowledge.ordinal
                    sub = PhoneSubPage.PlanDoc
                }
                // 练习：对话页接受提议后运行时把 currentTab 拨到 TAB_PRACTICE。
                target == TAB_PRACTICE -> {
                    if (sub != PhoneSubPage.Practice && sub != null) closeSubPage()
                    runtime.currentTab = TAB_PRACTICE
                    tab = PhoneTab.Chat.ordinal
                    sub = PhoneSubPage.Practice
                }
                // 目标：计划页「目标 · N」或 AI 工具把 currentTab 拨到 TAB_GOALS。
                target == TAB_GOALS -> {
                    if (sub != PhoneSubPage.Goals && sub != null) closeSubPage()
                    runtime.currentTab = TAB_GOALS
                    tab = PhoneTab.Plan.ordinal
                    sub = PhoneSubPage.Goals
                }
                // 活动：openActivityDay 写 pendingActivityDay；普通 open_tab("活动") 只写 currentTab。
                target == TAB_ACTIVITY || runtime.pendingActivityDay != null -> {
                    if (sub != PhoneSubPage.Activity) {
                        val fromPlan = runtime.pendingActivityDay != null && tab == PhoneTab.Plan.ordinal
                        if (sub != null) closeSubPage()
                        if (!fromPlan) tab = PhoneTab.Me.ordinal
                        sub = PhoneSubPage.Activity
                    }
                    runtime.currentTab = TAB_ACTIVITY
                }
                target == TAB_PLUGINS -> {
                    if (sub != PhoneSubPage.Plugins && sub != null) closeSubPage()
                    runtime.currentTab = TAB_PLUGINS
                    tab = PhoneTab.Me.ordinal
                    sub = PhoneSubPage.Plugins
                }
                target == TAB_DIAG -> {
                    if (sub != PhoneSubPage.Diagnostics && sub != null) closeSubPage()
                    runtime.currentTab = TAB_DIAG
                    tab = PhoneTab.Me.ordinal
                    sub = PhoneSubPage.Diagnostics
                }
                else -> {
                    val targetTab = phoneTabFor(target) ?: PhoneTab.Me
                    if (sub != null) closeSubPage()
                    // closeSubPage 可能把 currentTab 复位到别的页签；这里以 target 为准。
                    runtime.currentTab = target
                    tab = targetTab.ordinal
                    sub = null
                }
            }
        }

        // 数据每秒刷新一次：插件也能改数据，而「变更通知」这件事领域层还没做。
        LaunchedEffect(Unit) {
            while (true) {
                delay(1_000)
                runtime.refresh()
            }
        }

        // 每秒刷新悬浮条。Android 的实际时长由运行时从单调时钟读取。
        LaunchedEffect(runtime.timerRunning) {
            while (runtime.timerRunning) {
                delay(1_000)
                runtime.timerTick()
            }
        }


        if (backHandler != null) {
            backHandler(sub != null || tab != PhoneTab.Today.ordinal) {
                if (sub != null) {
                    closeSubPage()
                } else {
                    tab = PhoneTab.Today.ordinal
                    runtime.currentTab = TAB_TASKS
                }
            }
        }

        val forest = LocalForest.current
        BoxWithConstraints(Modifier.fillMaxSize().then(if (forest) Modifier.forestBackdrop().imePadding() else Modifier)) {
            // 页面内容限宽：平板上拉到 1000dp 也不该让一行字横穿整屏。
            val contentMax = 560.dp

            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    PhoneBottomBar(
                        current = tab,
                        hasUnreadChat = runtime.hasUnreadChat,
                        onSelect = { next ->
                            closeSubPage()
                            tab = next
                            runtime.currentTab = runtimeTabFor(PhoneTab.entries[next])
                        },
                    )
                },
            ) { inner ->
                Box(Modifier.fillMaxSize().padding(inner)) {
                    Column(
                        // 顺序有讲究：先 widthIn 再 fillMaxWidth，否则 fillMaxSize 会把
                        // 约束顶到全屏，限宽在平板上完全失效（第一版截图上就是这样）。
                        Modifier
                            .widthIn(max = contentMax)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .align(Alignment.TopCenter),
                    ) {
                        // 审批条：和桌面 AppScreen 顶部那条同一个职责 —— 规则要动手时
                        // 它是唯一出口。放在页签内容之前、不进页面的 LazyColumn，
                        // 所以切页签、进二级页都还在原地，且不占位（没有待审批直接返回）。
                        ApprovalCard(runtime)

                        val current = sub
                        if (current != null) {
                            // 二级页拿剩余高度（审批条出现时不会被顶出屏幕）。
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                SubPageHost(
                                    runtime = runtime,
                                    page = current,
                                    onBack = { closeSubPage() },
                                    onPickPluginArchive = onPickPluginArchive,
                                )
                            }
                        } else {
                            when (PhoneTab.entries[tab]) {
                                PhoneTab.Today -> TodayPage(runtime)
                                PhoneTab.Plan -> PhonePlanWorkspace(runtime, backHandler) {
                                    if (runtime.planTreeEnabled) TreePlanScreen(runtime, compactLayout = true)
                                    else PlanPage(runtime)
                                }
                                PhoneTab.Chat -> ChatPage(runtime)
                                PhoneTab.Knowledge -> KnowledgePage(runtime, startTab = startKnowledgeTab, startGraphMode = startGraphMode, startNoteId = startNoteId)
                                PhoneTab.Me -> MePage(
                                    runtime,
                                    onOpen = { page ->
                                        sub = page
                                        runtime.currentTab = runtimeTabForSubPage(page)
                                    },
                                )
                            }
                        }
                    }

                    // 计时器：手机上不另外开窗（那是桌面的做法），做成底部悬浮条。
                    AnimatedVisibility(
                        visible = runtime.timerVisible,
                        enter = slideInVertically { it },
                        exit = slideOutVertically { it },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        TimerBar(runtime, openFocusSheet) { openFocusSheet = false }
                    }

                    // 自动同步：贴内容上沿的细进度条 + 极小字，保持无感。
                    AutoSyncEdgeProgress(
                        runtime,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 2.dp),
                    )

                    // 手动同步：贴着右上角的阶段卡片，只在手动同步中或刚拉到远端更新时短暂出现。
                    SyncCornerProgress(
                        runtime,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SubPageHost(
    runtime: AppRuntime,
    page: PhoneSubPage,
    onBack: () -> Unit,
    onPickPluginArchive: (((java.io.File) -> Unit) -> Unit)?,
) {
    when (page) {
        PhoneSubPage.Plugins -> PluginsPage(
            runtime = runtime,
            onPickArchive = onPickPluginArchive,
            onBack = onBack,
        )
        PhoneSubPage.Activity -> ReusedDesktopPage {
            dev.trellis.app.desktop.ActivityScreen(runtime, onBack = onBack)
        }
        PhoneSubPage.Diagnostics -> WrappedPage("诊断", onBack) {
            dev.trellis.app.desktop.DiagnosticsScreen(runtime)
        }
        // 目标 / 练习 / 计划文档直接复用桌面二级页：
        // 它们都自带 ChromeSecondaryHeader（标题 + 返回箭号，返回键已经接好运行时），
        // 再包一层 WrappedPage 会叠出两个页头，所以这里只交给页面自己。
        // 三页本来就是单列滚动（练习内容再限宽 760dp），手机宽度直接适用。
        //
        // 但桌面页假设外面已经给了页边距（桌面由 AppScreen 的 flush 布局提供），
        // 直接铺到 390dp 上时正文会贴左边缘、标题贴着状态栏。这里补一层手机边距；
        // 页头在边距内，和正文对齐。
        PhoneSubPage.Goals -> ReusedDesktopPage { GoalScreen(runtime) }
        PhoneSubPage.Practice -> ReusedDesktopPage { PracticeScreen(runtime) }
        PhoneSubPage.PlanDoc -> {
            val planId = runtime.planDocBrowseId
            if (planId == null) {
                // 运行时已经把计划文档关掉了：这一帧先空着，导航 LaunchedEffect
                // 下一帧会把 sub 收掉。不要在这里直接渲染会拿 null 的页面。
                LaunchedEffect(Unit) { onBack() }
            } else {
                ReusedDesktopPage { PlanDocPage(runtime, planId, onClose = onBack) }
            }
        }
    }
}

/**
 * 复用页面（活动、诊断）。
 *
 * 这两页是「一列数据 + 几个筛选」，桌面版本来就是单列，直接整页嵌进来不会走形 ——
 * 所以先不重写（重写就是复制一份取数逻辑，那才是真正的隐患）。
 */
/** 复用桌面二级页时的手机边距：桌面由外层提供，手机得自己补。 */
@Composable
private fun ReusedDesktopPage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal = Gap.l, vertical = Gap.s)) {
        content()
    }
}

@Composable
private fun WrappedPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = Gap.l)) { SubPageBar(title, onBack) }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

@Composable
private fun PhoneBottomBar(current: Int, hasUnreadChat: Boolean, onSelect: (Int) -> Unit) {
    val tokens = LocalTrellisTokens.current
    val forest = LocalForest.current
    val panel = if (forest) Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)
        .widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Forest.navigation)
        else Modifier.fillMaxWidth().background(tokens.colors.surfaceBase)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(panel, horizontalAlignment = Alignment.CenterHorizontally) {
            if (!forest) Box(Modifier.fillMaxWidth().height(tokens.hairline).background(tokens.colors.rule))
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = Gap.s, vertical = Gap.xs)) {
                if (forest) BoxWithConstraints(Modifier.matchParentSize()) {
                    val step = (maxWidth + Gap.xs) / PhoneTab.entries.size
                    val motion = updateTransition(current, label = "底栏")
                    val start by motion.animateDp(
                        transitionSpec = { capsuleEdgeMotion(leading = targetState < initialState) },
                        label = "起点",
                    ) { step * it }
                    val end by motion.animateDp(
                        transitionSpec = { capsuleEdgeMotion(leading = targetState > initialState) },
                        label = "终点",
                    ) { step * (it + 1) }
                    Box(Modifier.offset(x = start).width((end - start - Gap.xs).coerceAtLeast(0.dp))
                        .fillMaxHeight().background(Forest.selected, CircleShape))
                }
                Row(
                    Modifier.fillMaxWidth().selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Gap.xs),
                ) {
                    PhoneTab.entries.forEachIndexed { index, item ->
                        val selected = index == current
                        val color = if (selected) tokens.colors.accent else tokens.colors.ink2
                        val icon = when (item) {
                            PhoneTab.Today -> NavTasksIcon
                            PhoneTab.Plan -> NavPlanIcon
                            PhoneTab.Chat -> NavChatIcon
                            PhoneTab.Knowledge -> NavKnowledgeIcon
                            PhoneTab.Me -> Icons.Outlined.Settings
                        }
                        Column(
                            Modifier.weight(1f).clip(CircleShape)
                                .background(if (selected && !forest) tokens.colors.accentSoft else Color.Transparent)
                                .selectable(selected, role = Role.Tab, onClick = { onSelect(index) })
                                .padding(vertical = Gap.s),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box {
                                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                                if (item == PhoneTab.Chat && hasUnreadChat) {
                                    Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(tokens.colors.danger, CircleShape))
                                }
                            }
                            Text(item.label, style = tokens.type.meta, color = color, maxLines = 1,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}

/** 计时器悬浮条：点开是小弹层，能停、能加时。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerBar(runtime: AppRuntime, openFromNotification: Boolean, onNotificationOpened: () -> Unit) {
    var open by remember(runtime.timerTaskTitle) { mutableStateOf(!runtime.timerStarted) }
    LaunchedEffect(openFromNotification) {
        if (openFromNotification) {
            open = true
            onNotificationOpened()
        }
    }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val label = when {
        runtime.timerPendingCredit -> "待记入"
        !runtime.timerStarted -> "待开始"
        runtime.timerFinished -> "时间到"
        runtime.timerMode == FocusMode.Stopwatch -> clockText(runtime.timerElapsedSeconds)
        else -> clockText((runtime.timerTotalSeconds - runtime.timerElapsedSeconds).coerceAtLeast(0))
    }

    Row(
        Modifier
            .padding(bottom = Gap.m)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable { open = true }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimary,
        )
        Spacer(Modifier.width(Gap.s))
        Text(
            runtime.timerTaskTitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
            maxLines = 1,
        )
        if (runtime.timerRunning && !runtime.timerFinished) {
            Spacer(Modifier.width(Gap.s))
            Text(
                "▶",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
            )
        }
    }

    if (open) {
        ModalBottomSheet(
            onDismissRequest = {
                if (runtime.timerClosePromptVisible) runtime.cancelTimerClose()
                open = false
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Gap.xl).padding(bottom = Gap.xxl)) {
                SheetHeading(
                    when {
                        runtime.timerClosePromptVisible -> "结束本次专注？"
                        !runtime.timerStarted -> "开始专注"
                        runtime.timerFinished -> "这一轮结束了"
                        runtime.timerRunning -> "正在计时"
                        else -> "计时已暂停"
                    },
                    runtime.timerTaskTitle,
                )
                Spacer(Modifier.height(Gap.l))
                runtime.timerRecoveryMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Gap.s))
                }
                runtime.focusMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(Gap.s))
                }
                if (runtime.timerPendingCredit) {
                    Text("已专注 " + clockText(runtime.timerElapsedSeconds), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Gap.s))
                    PhoneButton(
                        if (runtime.timerCreditInProgress) "正在记入…" else "重新记入",
                        { scope.launch { runtime.stopTimerAndLog(); if (!runtime.timerVisible) open = false } },
                        enabled = !runtime.timerCreditInProgress,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (runtime.timerClosePromptVisible) {
                    PhoneButton(runtime.endTimerLabel, {
                        scope.launch { runtime.confirmCloseTimerAndLog(); if (!runtime.timerVisible) open = false }
                    }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Gap.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        PhoneButton("继续计时", runtime::cancelTimerClose, filled = false, modifier = Modifier.weight(1f))
                        if (runtime.timerMeetsMinimum && runtime.timerNodeTarget == null) {
                            PhoneButton("丢弃本次", { runtime.confirmCloseTimerDiscard(); open = false },
                                filled = false, danger = true, modifier = Modifier.weight(1f))
                        }
                    }
                } else if (!runtime.timerStarted) {
                    // 无轨道胶囊组按内容收宽；计时模式在弹层里居中。
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Segmented(listOf("倒计时", "正计时"), if (runtime.timerMode == FocusMode.Countdown) 0 else 1, {
                            runtime.chooseTimerMode(if (it == 0) FocusMode.Countdown else FocusMode.Stopwatch)
                        })
                    }
                    if (runtime.timerMode == FocusMode.Countdown) {
                        Spacer(Modifier.height(Gap.s))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            PhoneButton("−", { runtime.bumpTimerMinutes(-5) }, filled = false, accessibilityLabel = "减少五分钟")
                            Text("${runtime.timerMinutes} 分钟", style = MaterialTheme.typography.titleMedium)
                            PhoneButton("＋", { runtime.bumpTimerMinutes(5) }, filled = false, accessibilityLabel = "增加五分钟")
                        }
                    }
                    Spacer(Modifier.height(Gap.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        PhoneButton("开始", { runtime.startTimer(); open = false }, modifier = Modifier.weight(1f))
                        PhoneButton("取消", { runtime.requestCloseTimer(); open = false }, filled = false)
                    }
                } else {
                    Text("已专注 " + clockText(runtime.timerElapsedSeconds), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(Gap.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        PhoneButton(
                            if (runtime.timerFinished) "再来一轮" else if (runtime.timerRunning) "暂停" else "继续",
                            { if (runtime.timerFinished) runtime.restartTimer() else runtime.toggleTimerPause() },
                            modifier = Modifier.weight(1f),
                            filled = false,
                        )
                    }
                    Spacer(Modifier.height(Gap.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        PhoneButton(runtime.endTimerLabel, {
                            scope.launch { runtime.stopTimerAndLog(); if (!runtime.timerVisible) open = false }
                        }, modifier = Modifier.weight(1f))
                        PhoneButton("关闭", { runtime.requestCloseTimer(); if (!runtime.timerVisible) open = false },
                            modifier = Modifier.weight(1f), filled = false)
                    }
                }
            }
        }
    }
}

/**
 * 移动端审批卡。
 *
 * 为什么不直接用桌面的 `AskDialogs`：它依赖 LocalTrellisTokens 与桌面 Chrome 组件，
 * 手机没有那套主题注入；而且桌面那条长在窗口最上方、可以整窗铺开，手机上页签内容
 * 是单列滚动的，必须按手机版式自己写一张。
 *
 * 数据只有一份：`runtime.pendingApproval`。回答后 runtime 会把它清空，卡片自己消失，
 * 所以不设「正在提交」之类的本地中间态 —— 那个状态只会和真相不一致。
 */
@Composable
private fun ApprovalCard(runtime: AppRuntime) {
    val request = runtime.pendingApproval ?: return
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Gap.l, vertical = Gap.s)
            .clip(shape)
            .background(MaterialTheme.colorScheme.errorContainer)
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f), shape)
            .padding(Gap.l),
    ) {
        Text(
            "需要你确认",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.height(Gap.s))
        Text(
            request.summary,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.height(Gap.s))
        Text(
            "发起者 " + approvalActorLabel(request.actor) +
                " · 插件 " + request.pluginId.value +
                " · 能力 " + Capabilities.describe(request.capability) +
                " · 动作 " + request.action,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            "规则是后台触发的，它正卡在这里等你点头；不理它，它就一直不动。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
        )
        Spacer(Modifier.height(Gap.m))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton(
                "拒绝",
                { runtime.answerApproval(false) },
                modifier = Modifier.weight(1f),
                filled = false,
            )
            PhoneButton(
                "允许",
                { runtime.answerApproval(true) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 审批卡上的「是谁要动手」：和桌面 AskDialogs 的 actorLabel 同口径。 */
private fun approvalActorLabel(actor: Actor): String = when (actor) {
    Actor.USER -> "你"
    Actor.AGENT -> "智能体"
    Actor.SYSTEM -> "系统"
}
