package dev.trellis.app.desktop

import dev.trellis.app.checkin.PlanWorkspace
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.trellis.domain.Task
import dev.trellis.kernel.slot.Slots
import dev.trellis.ui.LocalExtraColors
import dev.trellis.ui.SlotArea
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AppScreen(runtime: AppRuntime) {
    // A-28：全局浮层（AppOverlay）固定贴在窗口底部 12dp，会盖住页面最后一行。
    // 这里量一次它的真实高度，把这段高度作为内容列底部 inset；没有插件往浮层挂东西时
    // 不渲染浮层、inset 为 0（零占位）。
    var overlayHeightPx by remember { mutableStateOf(0) }
    // 读 tick 是为了插件后来才挂上浮层时也能重算（AppScreen 本身不订阅扩展点）。
    val overlayActive = remember(runtime.tick) {
        runtime.kernel.extensions.contributionsAt(Slots.AppOverlay).isNotEmpty()
    }
    val overlayInset = if (overlayActive) {
        with(LocalDensity.current) { overlayHeightPx.toDp() }
    } else {
        0.dp
    }
    val scope = rememberCoroutineScope()

    // 每秒刷一次。
    //
    // 不是最终形态：真实产品里应该由数据变更通知驱动（领域层发 Flow，界面订阅）。
    // 先轮询是因为插件也能改数据（比如卡片上的按钮），而「变更通知」
    // 是领域层要新增的一项能力，不在这一轮范围内。
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            runtime.refresh()
        }
    }

    // 计划页的内联计时不弹独立计时窗，因此秒表要由壳来推：只在「计划计时且窗口没开」时走。
    LaunchedEffect(runtime.timerRunning, runtime.treeTimerTarget, runtime.timerVisible) {
        while (runtime.timerRunning && runtime.treeTimerTarget != null && !runtime.timerVisible) {
            delay(1_000)
            runtime.timerTick()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 左栏贴着窗口边，内容列限宽 1120 居中：
        // 宽屏上把内容拉满（2500px）时，KPI 之间会空出 500px——那不是留白，是没填满。
        val navLeft = runtime.uiPrefs.nav == "left"
        // 对话 / 知识库 / 计划都是「列表 + 正文」的横向结构：列表贴导航栏、正文贴右边界。
        // 其它页维持 1120dp 居中——把表单/卡片拉满宽屏反而更难读。
        // 计划页 2026-11-08 晚起也走 flush：左栏跟对话/知识库同一条线，正文自己限宽（见 PlanScreen）。
        val flushPage = runtime.currentTab == TAB_CHAT ||
            runtime.currentTab == TAB_KNOWLEDGE ||
            runtime.currentTab == TAB_PLAN
        // 导航栏「顶天立地」：整行不留上下边距，导航自己吃满窗口高度；
        // 上下 16dp 的呼吸改由正文列承担（以前是整行 pad，导航跟着被削掉一截）。
        Row(Modifier.fillMaxSize()) {
            if (navLeft) {
                NavRail(runtime)
            }
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 审批条长在最上面：它是「规则要动手了」的唯一信号。
                // 藏进弹窗或者标签页里，用户就会以为什么都没发生。
                // 宽度策略和页面一致（flush 页通栏、其它页 1120 居中），不跟着导航条改。
                Column(
                    modifier = if (flushPage) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier
                            .widthIn(max = PrimaryPageContentMaxWidthDp.dp)
                            .fillMaxWidth()
                            .padding(horizontal = shellContentHorizontalPadding(flushPage = false))
                    },
                ) {
                    AskDialogs(runtime)
                }
                // A-12：导航条属于**壳**，不属于「页面版心」。以前它被放在 1120 限宽列里，
                // flush 页又走整宽，于是切页时标签栏宽度跟着页面变、左右跳。
                // 现在固定在壳顶部、自己限同一档 1120 居中：所有页面共用同一份宽度与 token，
                // 导航放哪边仍然由 uiPrefs.nav 决定（左栏形态不渲染顶栏）。
                if (!navLeft) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.widthIn(max = PrimaryPageContentMaxWidthDp.dp).fillMaxWidth()) {
                            TabBar(runtime)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (flushPage) {
                    // flush 页的页头只占自身高度，把剩下整屏留给正文区；
                    // 非 flush 页仍由这层列撑满（TabContent 在里面按 weight 分）。
                    // A-28（R3 审查回归）：flush 页也要给底部浮层让位。
                    // 拆分 flush/普通两个分支时一度漏掉这条，插件浮层会盖住输入条/最后一行。
                    TabContent(
                        runtime,
                        Modifier.weight(1f).fillMaxWidth().padding(bottom = overlayInset),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .widthIn(max = PrimaryPageContentMaxWidthDp.dp)
                            .fillMaxWidth()
                            .padding(horizontal = shellContentHorizontalPadding(flushPage = false))
                            // A-28：给底部浮层让位（无浮层时是 0dp），最后一行不会被盖住。
                            .padding(bottom = overlayInset)
                            .weight(1f),
                    ) {
                        TabContent(runtime, Modifier.weight(1f))
                    }
                }
            }
        }

        // 全局浮层：插件可以往这里挂东西（倒计时、提示条），浮在所有页面之上。
        // A-28：没有贡献时整块不渲染；有贡献时量高度回填给上面的内容列。
        if (overlayActive) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { overlayHeightPx = it.height }
                    .padding(12.dp),
            ) {
                SlotArea(
                    runtime.kernel.extensions,
                    Slots.AppOverlay,
                    refreshKey = runtime.tick,
                    onAction = { owner, action -> runtime.performSlotAction(owner, action) },
                    layout = runtime.layoutFor(Slots.AppOverlay.id),
                )
            }
        }

        // 自动同步：贴屏幕上沿的细进度条 + 极小字，只在慢过阈值或拉到更新时出现。
        AutoSyncEdgeProgress(
            runtime,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 2.dp),
        )

        // 手动同步：角落阶段卡片，同步中/刚拉到远端更新时短暂出现，不占布局、不拦点击。
        SyncCornerProgress(
            runtime,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
        )
    }
}

/** 小圆角硬边小牌：倒计时、状态、delta 都用它。 */
@Composable
private fun Pill(text: String, background: Color, foreground: Color) {
    // A-19：圆角不再写字面量，走 token（默认主题 4dp，主题包可覆盖）。
    val tokens = LocalTrellisTokens.current
    Box(
        modifier = Modifier.clip(RoundedCornerShape(tokens.radius.control))
            .background(background)
            // A-27：小牌内边距走阶梯（10/6 → 12/4）。
            .padding(horizontal = LocalTrellisTokens.current.space.m, vertical = LocalTrellisTokens.current.space.xs),
    ) {
        Text(text, style = tokens.type.meta, color = foreground)
    }
}

/**
 * 导航配色的唯一来源（A-15）：顶栏和左栏两种形态、六个导航项都从这里取，
 * 不再各写一套 `Color(0xFF…)`。
 *
 * 以前 navTone=dark 写死 #211D29（紫底）/#EDE7F6（淡紫字），换个主题（Bento 纸感米白、
 * 书桌冷灰）切过去还是同一块紫，和主题包完全无关；accent 又直接拿 primaryContainer，
 * 和页内强调底撞在一起。现在只从 ColorScheme 派生：
 *  - dark   → inverseSurface / inverseOnSurface（配色方案里「和页面反相」的一对，
 *             带主题自己的色相，且这对的对比度由 M3 主题保证）；
 *  - accent → primaryContainer / onPrimaryContainer，选中项再压 primary / onPrimary；
 *  - default→ surface / onSurface。
 * 选中项的底/字也一起收进来，避免「底色跟主题走、选中态还写死」的半跟随状态。
 */
internal data class NavColors(
    val container: Color,
    val content: Color,
    val selectedContainer: Color,
    val selectedContent: Color,
)

/** 纯函数版（可单测）：把一套 ColorScheme + navTone 翻译成导航的四只角色色。 */
internal fun navColorRoles(scheme: ColorScheme, navTone: String): NavColors = when (navTone) {
    "dark" -> NavColors(
        container = scheme.inverseSurface,
        content = scheme.inverseOnSurface,
        selectedContainer = scheme.primaryContainer,
        selectedContent = scheme.onPrimaryContainer,
    )
    "accent" -> NavColors(
        container = scheme.primaryContainer,
        content = scheme.onPrimaryContainer,
        selectedContainer = scheme.primary,
        selectedContent = scheme.onPrimary,
    )
    else -> NavColors(
        container = scheme.surface,
        content = scheme.onSurface,
        selectedContainer = scheme.primaryContainer,
        selectedContent = scheme.onPrimaryContainer,
    )
}

@Composable
private fun navColors(runtime: AppRuntime): NavColors {
    val roles = navColorRoles(MaterialTheme.colorScheme, runtime.uiPrefs.navTone)
    // 雾面皮肤下导航是**背景块**，不是功能组件：用背景块的色，不用纯白。
    return if (runtime.uiPrefs.skin == SKIN_MIST) {
        roles.copy(container = LocalTrellisTokens.current.colors.surfaceBase)
    } else {
        roles
    }
}

/** 导航里的六页，顺序就是标签栏/左栏的顺序。 */
private val NAV_TABS = listOf(TAB_TASKS, TAB_PLAN, TAB_KNOWLEDGE, TAB_CHAT, TAB_ACTIVITY, TAB_SETTINGS)

/** 导航标签：顶栏与左栏共用一份，免得同一条页在两种形态里叫两个名字。 */
internal fun navLabel(tab: Int): String = when (tab) {
    TAB_TASKS -> "任务"
    TAB_PLAN -> "计划"
    TAB_KNOWLEDGE -> "知识库"
    TAB_CHAT -> "对话"
    TAB_ACTIVITY -> "活动"
    else -> "设置"
}

/**
 * A-32：导航忙碌指示——一个独立脉冲点，**标签文字保持不变**。
 *
 * 以前忙碌时把标签改成「对话 ···」，文字宽度一变整条导航就左右跳（左栏还会换行），
 * 而「···」既不是进度也不是可点状态。现在忙碌只在标签/图标旁加一个呼吸点，
 * 文案永远稳定，脉冲只负责说「正在忙」。
 */
@Composable
private fun NavBusyDot(active: Boolean = true, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    val transition = rememberInfiniteTransition(label = "navBusy")
    val pulse by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "navBusyAlpha",
    )
    // 不忙碌时也占同样的 6dp（只是透明）：忙碌开关不能把标签挤动 1dp。
    Box(
        modifier = modifier
            .size(6.dp)
            .alpha(if (active) pulse else 0f)
            .clip(CircleShape)
            .background(tokens.colors.accent),
    )
}

/**
 * 导航图标：线性图标（和设置页同一套语言）。
 *
 * 像素方块（[ChromeIcon]）留给品牌块和内容区的「编辑感」；导航是全局骨架，
 * 用统一粗细的线性图标才不会在选中色块里变成一坨噪点。
 */
private fun navIconVector(tab: Int): ImageVector = when (tab) {
    TAB_TASKS -> NavTasksIcon
    TAB_PLAN -> NavPlanIcon
    TAB_KNOWLEDGE -> NavKnowledgeIcon
    TAB_CHAT -> NavChatIcon
    TAB_ACTIVITY -> NavActivityIcon
    else -> KitIcon.Settings.vector()
}

/** 未读会话数：顶栏与左栏的徽标都读这一个口径。 */
private fun unreadSessions(runtime: AppRuntime): Int = runtime.chatSessions.count { it.unread }

/**
 * 当前该点亮第几个导航项。
 *
 * 插件页和诊断页都不在导航里（它们从设置页进去），所以不能直接拿 `currentTab`
 * 当索引：停在那里的把「设置」点亮 —— 用户是从那里来的，回去也是那一条路。
 * A-13：顶栏 Tab 的 `selected` 也用它（以前只把 TabRow 指示器移过去，文字仍按
 * `currentTab == TAB_X` 判断，于是二级页里指示器在「对话/计划」、字却是灰的）。
 */
internal fun navIndexOf(tab: Int): Int {
    val index = NAV_TABS.indexOf(tab)
    if (index >= 0) return index
    // 练习二级页从会话页进去：回去也是回会话，点亮「对话」。
    if (tab == TAB_PRACTICE) return NAV_TABS.indexOf(TAB_CHAT)
    if (tab == TAB_GOALS) return NAV_TABS.indexOf(TAB_PLAN)
    return NAV_TABS.indexOf(TAB_SETTINGS)
}

/**
 * 未读徽标的红点下限（A-14）。
 *
 * 原来只有一个 6dp 红点，深色导航下对底 2.73:1，顶栏形态则完全没有；这里把它
 * 抽成唯一实现：只有一条未读时画 ≥[UnreadBadgeMinSize] 的圆点，多条时画带数字的胶囊
 * （数字本身就是「几条」的信息），红点外再补一圈描边把形状边界兜住。
 */
internal val UnreadBadgeMinSize: Dp = 8.dp

/**
 * 未读徽标：左栏与顶栏两种形态共用。
 *
 * @param count 未读会话数（>0 才渲染）
 * @param container 当前导航底色 —— 红点对深色导航只有 2.73:1，用它与错误色对比不够时
 *        改画一圈 onError 描边（随 ColorScheme 走，不写死白圈），保证形状边界可辨。
 */
@Composable
private fun UnreadBadge(count: Int, container: Color, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val tokens = LocalTrellisTokens.current
    val scheme = MaterialTheme.colorScheme
    // 对比够就不描边：以前拿 container 当 ring，浅色主题下白圈会把 8dp 红点吃掉一半（R3 审查 P2）。
    val ring: Color? = if (contrastRatio(scheme.error, container) >= 3.0) null else scheme.onError
    val showCount = count > 1
    val label = if (count > 9) "9+" else count.toString()
    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = if (showCount) 20.dp else UnreadBadgeMinSize,
                minHeight = if (showCount) 18.dp else UnreadBadgeMinSize,
            )
            .clip(CircleShape)
            .background(scheme.error)
            .then(if (ring != null) Modifier.border(1.5.dp, ring, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (showCount) {
            Text(
                text = label,
                style = tokens.type.caption,
                color = scheme.onError,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = tokens.space.xs),
            )
        }
    }
}

/**
 * 品牌块（A-16）：左栏与顶栏共用的 Logo 按钮。
 *
 * 原来左栏那个 40dp 色块对底只有 1.22:1（几乎看不出边界），而且点了没反应、hover 也无反馈。
 * 现在：描边读 ruleStrong（≥3:1）把边界做出来，hover 换成动作色边框，点击回任务首页
 * （品牌块最自然的落点；「关于」页还没有，等 F-30 的「关于」入口落地后再挂二级路由）。
 */
@Composable
private fun BrandMark(runtime: AppRuntime, size: Dp) {
    val tokens = LocalTrellisTokens.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(tokens.radius.control)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            // 不描边：悬停直接把底色提亮一档（浅色=凸起）。
            .background(if (hovered) tokens.colors.accentSoft else scheme.primaryContainer)
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = "回到任务首页",
            ) { runtime.currentTab = TAB_TASKS },
        contentAlignment = Alignment.Center,
    ) {
        ChromeIconGlyph(
            ChromeIcon.Logo,
            scheme.onPrimaryContainer,
            Modifier.size(size * 0.55f),
        )
    }
}

/** 顶栏式导航。 */
@Composable
private fun TabBar(runtime: AppRuntime) {
    val nav = navColors(runtime)
    val tokens = LocalTrellisTokens.current
    val unread = unreadSessions(runtime)
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.card))
            .background(nav.container)
            .padding(horizontal = tokens.space.m, vertical = tokens.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A-16：顶栏以前没有品牌；现在和左栏共用同一个「首页」入口。
        BrandMark(runtime, size = 32.dp)
        Spacer(Modifier.width(tokens.space.s))
        TabRow(
            selectedTabIndex = navIndexOf(runtime.currentTab),
            // 底色由外层 Row 统一画（两种形态共用 nav token），TabRow 只负责指示器和标签。
            modifier = Modifier.weight(1f),
            containerColor = Color.Transparent,
            contentColor = nav.content,
        ) {
            NAV_TABS.forEachIndexed { index, tab ->
                Tab(
                    // A-13：selected 也走 navIndexOf —— 二级页停在「对话/计划」时，
                    // 指示器和文字必须指同一个导航项。
                    selected = navIndexOf(runtime.currentTab) == index,
                    onClick = { runtime.currentTab = tab },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // A-32：标签文字恒定（忙碌不再拼「···」），忙碌用独立脉冲点表达。
                            Text(navLabel(tab))
                            if (tab == TAB_CHAT) {
                                // 位置常驻（空闲时透明），忙碌开关不会让标签左右跳。
                                Spacer(Modifier.width(tokens.space.xs))
                                NavBusyDot(active = runtime.chatBusy)
                            }
                            // A-14：顶栏模式也要有未读徽标（以前只有左栏有）。
                            if (tab == TAB_CHAT && unread > 0) {
                                Spacer(Modifier.width(tokens.space.xs))
                                UnreadBadge(count = unread, container = nav.container)
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * 左栏式导航。
 *
 * 不复用 M3 的 NavigationRail：它自带胶囊选中态、56dp 图标位和固定内边距，
 * 换主题也只能换颜色 —— 而「Bento」这类风格要的是方角小项、等宽小标、88dp 窄栏。
 * 这里用 Column 自己画，颜色统一从 [navColors] 派生，所以换主题/暗色自动跟随。
 */
@Composable
private fun NavRail(runtime: AppRuntime) {
    val nav = navColors(runtime)
    val tokens = LocalTrellisTokens.current
    val dark = tokens.colors.bg.luminance() < 0.5f
    // 平面玻璃：主体**不渐变**（整面渐一变就成曲面了），只在边缘做切面。
    val edgeLight = Color.White.copy(alpha = if (dark) 0.10f else 0.75f)
    val edgeShade = Color.Black.copy(alpha = if (dark) 0.35f else 0.06f)
    Column(
        modifier = Modifier.fillMaxHeight().width(88.dp)
            .background(nav.container)
            .drawBehind {
                val edge = 2.dp.toPx()
                // 右缘切面：内侧一条 2dp 亮边，像玻璃被切了一刀。
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, edgeLight),
                        startX = size.width - edge,
                        endX = size.width,
                    ),
                    topLeft = Offset(size.width - edge, 0f),
                    size = Size(edge, size.height),
                )
                // 不再往右投影：导航与内容的分界只靠「面 vs 底」的明暗差，
                // 再加 2dp 切边；投影一律不要（用户定的）。
            }
            // A-27：导航留白走 TokenSpace（14/6/10 → 12/8/12），不再用奇数散值。
            .padding(vertical = tokens.space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(tokens.space.s),
    ) {
        // A-16：品牌块可点（回任务首页）、hover 有反馈、描边 ≥3:1，不再是死色块。
        BrandMark(runtime, size = 40.dp)
        Spacer(Modifier.height(tokens.space.s))
        NAV_TABS.forEach { tab -> NavRailItem(runtime, nav, tab) }
    }
}

@Composable
private fun NavRailItem(runtime: AppRuntime, nav: NavColors, tab: Int) {
    val tokens = LocalTrellisTokens.current
    val dark = tokens.colors.bg.luminance() < 0.5f
    // 插件页、诊断页不在导航里：停在那里时点亮「设置」，因为用户是从设置进来的。
    val selected = navIndexOf(runtime.currentTab) == navIndexOf(tab)
    // 选中态改走「通用组件模板」：accent-weak 底 + 强调色文字/图标，
    // 不再用实心 accent 底 + 自绘上下高光（那套是 v1 的立体块，v3 已全站去掉）。
    // 底色的透明度按设计规范：浅色 13%、深色 16%（再低就看不见选中行）。
    val accent = tokens.colors.accent
    // navTone 允许导航自身是深底（inverseSurface）：那种底上直接用 accent 字会糊，
    // 按底色明度把它提亮一档；其余情况就是规范里的 accent 本身。
    val selectedInk = if (nav.container.luminance() < 0.5f) lerp(accent, Color.White, 0.35f) else accent
    val container = if (selected) selectedInk.copy(alpha = if (dark) 0.16f else 0.13f) else Color.Transparent
    val content = if (selected) selectedInk else nav.content
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.space.m)
            // 形状按组件模板的内容轴：图标 + 标签是两块内容，走 Block（卡片圆角），
            // 不再写死 control 档。
            .clip(RoundedCornerShape(trellisRadius(ContentShape.Block, tokens.radius)))
            .background(container)
            .clickable { runtime.currentTab = tab }
            .padding(vertical = tokens.space.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            // 线性图标（通用模板），不再用像素方块。
            Icon(
                imageVector = navIconVector(tab),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
            // 只有「对话」有未读徽标：管家的晨/夜仪式把话留在了那段会话里（A-14 统一组件）。
            if (tab == TAB_CHAT) {
                UnreadBadge(
                    count = unreadSessions(runtime),
                    container = nav.container,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            // A-32：忙碌是图标角上的独立脉冲点（叠在图标上，不占布局），
            // 标签文字永远不变、导航项高度也不变，切忙碌态不会让整栏跳一下。
            if (tab == TAB_CHAT && runtime.chatBusy) {
                NavBusyDot(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(top = tokens.space.xs),
                )
            }
        }
        Text(
            // A-32：标签文字恒定，忙碌不再拼「···」。
            navLabel(tab),
            style = tokens.type.meta,
            color = content,
        )
    }
}

@Composable
private fun TabContent(runtime: AppRuntime, modifier: Modifier) {
    when (runtime.currentTab) {
        TAB_TASKS -> TasksTab(runtime, modifier)
        TAB_PLAN -> PlanWorkspace(runtime, modifier) { content ->
            if (runtime.planTreeEnabled) TreePlanScreen(runtime, content) else PlanScreen(runtime, content)
        }
        TAB_KNOWLEDGE -> KnowledgeScreen(runtime, modifier)
        TAB_PRACTICE -> PracticeScreen(runtime, modifier)
        TAB_GOALS -> GoalScreen(runtime, modifier)
        TAB_CHAT -> ChatScreen(runtime, modifier)
        TAB_ACTIVITY -> ActivityScreen(runtime, modifier)
        TAB_PLUGINS -> PluginsScreen(runtime, modifier)
        TAB_SETTINGS -> SettingsScreen(runtime, modifier)
        else -> DiagnosticsScreen(runtime, modifier)
    }
}

@Composable
private fun TasksTab(runtime: AppRuntime, modifier: Modifier) {
    HomeOverviewProvider(runtime) { TasksTabContent(runtime, modifier) }
}

@Composable
private fun TasksTabContent(runtime: AppRuntime, modifier: Modifier) {
    // 输入框的焦点请求器放在 runtime 上：任务卡现在是插件贡献的，
    // 宿主这边按 Ctrl+K 也得能聚焦到同一个输入框。
    val taskFocus = runtime.taskFocus
    val keyModifier = modifier.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.K) {
            runCatching { taskFocus.requestFocus() }
            true
        } else {
            false
        }
    }
    // A-21（任务页）：一级页统一页头，任务页此前连一行标题都没有，和设置/计划页不像同一套框架。
    // 页头只报真实统计，两栏/单栏都固定在滚动容器之外——它不会跟着内容滚走。
    @Suppress("UNUSED_VARIABLE") val tick = runtime.tick
    val openTasks = runtime.tasks.count { !it.isDone }
    val planNodes = runtime.todoPlanNodes.sumOf { it.nodes.size }
    Column(keyModifier.fillMaxSize()) {
        ChromePageHeader(title = "任务", subtitle = taskPageSubtitle(openTasks, planNodes).ifBlank { monthDayLabel(runtime.clock.today().toString()) })
        Spacer(Modifier.height(16.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // A-22：门槛只留一个来源（TrellisBreakpoints.twoColumn = 900dp）。
            // 原来这里读 760 的分栏、下一行又用 900 判断右栏宽度，和注释三者互相矛盾。
            val twoColumn = maxWidth >= TrellisBreakpoints.twoColumn.dp
            if (!twoColumn) {
                // 窄窗口使用与手机相同的顺序：紧凑盘点、待办、学习总览。
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TaskHeaderSlot(runtime)
                    TaskBoardSlot(runtime)
                    HomeLearningOverview(runtime)
                    ReportChartSlot(runtime)
                    // B-16：清单/盘点都是「今天」，一屏常常只用到上半部分；
                    // 补一层真数据（下周预告）把下半屏填上，不塞无意义占位。
                    if (!runtime.planTreeEnabled) NextWeekPreviewCard(runtime)
                }
            } else {
                // 两栏共用**一层**滚动：原来左右两列各挂一根 verticalScroll，滚轮要看指针
                // 落在哪一列（A-22）。合并后整页只有一根滚动轴，右栏也不再单独出现滚动条。
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val hasPending = openTasks > 0 || planNodes > 0
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            TaskBoardSlot(runtime)
                            if (!hasPending) HomeLearningOverview(runtime)
                        }
                        // 右栏固定 340dp：刚过分栏门槛时别把左边清单挤成 300 多 dp。
                        Column(Modifier.width(340.dp)) {
                            TaskHeaderSlot(runtime)
                            Spacer(Modifier.height(16.dp))
                            if (hasPending) HomeLearningOverview(runtime)
                            if (!runtime.planTreeEnabled && runtime.planWeekProgress != null) WeekProgressCard(runtime)
                            Spacer(Modifier.height(16.dp))
                            ReportChartSlot(runtime)
                            // B-16：右栏信息下移/补齐——本周之后接「下周预告」，
                            // 让右栏在宽屏上撑起下半屏，而不是一屏只用上半 40%。
                            Spacer(Modifier.height(16.dp))
                            if (!runtime.planTreeEnabled) NextWeekPreviewCard(runtime)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 任务页页头副标题：只报真实统计（未完成条数 / 学习计划待办节点数）。
 *
 * 抽成纯函数是为了能被 jvmTest 钉住 —— A-21 要的不是一句好看的装饰文案，
 * 而是能和页内数字对上的上下文；写成拼接后，谁能写错、谁能测得到。
 */
internal fun taskPageSubtitle(openTasks: Int, planNodes: Int): String = buildList {
    if (openTasks > 0) add("$openTasks 条未完成")
    if (planNodes > 0) add("学习计划 $planNodes 个节点")
}.joinToString(" · ")

/** 今日盘点（插件贡献到 HomeHeader 的卡）。 */
@Composable
private fun TaskHeaderSlot(runtime: AppRuntime) {
    SlotArea(
        runtime.kernel.extensions,
        Slots.HomeHeader,
        refreshKey = runtime.tick,
        onAction = { owner, action -> runtime.performSlotAction(owner, action) },
        layout = runtime.layoutFor(Slots.HomeHeader.id),
    )
}

/** 任务区（待办清单，插件贡献到 HomeSection 的卡）。 */
@Composable
private fun TaskBoardSlot(runtime: AppRuntime) {
    SlotArea(
        runtime.kernel.extensions,
        Slots.HomeSection,
        refreshKey = runtime.tick,
        onAction = { owner, action -> runtime.performSlotAction(owner, action) },
        layout = runtime.layoutFor(Slots.HomeSection.id),
    )
}

/** 报表挂载点：没有插件贡献就整张卡不出现（空卡片比没有更难看）。 */
@Composable
private fun ReportChartSlot(runtime: AppRuntime) {
    if (runtime.kernel.extensions.contributionsAt(Slots.ReportChart).isEmpty()) return
    BentoCard(title = "近七天") {
        SlotArea(
            runtime.kernel.extensions,
            Slots.ReportChart,
            refreshKey = runtime.tick,
            onAction = { owner, action -> runtime.performSlotAction(owner, action) },
            layout = runtime.layoutFor(Slots.ReportChart.id),
        )
    }
}

/**
 * 右栏「本周计划」：本周排了几件、做完几件、预估多少分钟，再给一个计时入口。
 *
 * B-03：这里原来同时出现「全部节点 0/7」「本周 0/7」「全部还剩 7 件」三种说法，
 * 同一张卡里三个数字范围不明。现在只留**一个**数字（本周计划节点完成 X/Y）和一个明确范围
 * （本周的日期区间）；跨全部计划的总量不再重复播报——需要看全部就去计划页。
 *
 * 数字来自 `runtime.planWeekProgress`（后端算的当前周，不是页面选中的周）。
 * 没有计划时不留空卡：直接给「去对话里安排」这一个动作。
 */
@Composable
private fun WeekProgressCard(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val progress = runtime.planWeekProgress
    // 实际投入来自活动归因，异步取；取不到（没开活动采集/没授权）就不显示这一行，
    // 不拿 0 分钟冒充「没学」。
    var attributedMinutes by remember(runtime.planSelectedWeek, runtime.planDays) {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(runtime.planSelectedWeek, runtime.planDays) {
        attributedMinutes = runCatching { runtime.planWeekAttributedMinutes() }.getOrNull()
    }
    BentoCard(title = "本周计划") {
        if (progress == null) {
            Text(
                "还没有学习计划。在对话里说「我想学 xx」，管家会把周次和单元排好。",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
            Spacer(Modifier.height(tokens.space.m))
            ChromeButton(
                label = "去对话里安排",
                filled = false,
                onClick = { runtime.currentTab = TAB_CHAT },
            )
            return@BentoCard
        }
        // B-03：范围写在数字右边；这是这张卡唯一的一组完成数。
        val todayWeek = isoWeekOf(runtime.clock.today())
        val weekRange = runtime.planWeekCards.firstOrNull { it.week == todayWeek }?.rangeLabel
            ?.ifBlank { null }
            ?: isoWeekRangeLabel(todayWeek)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                progress.done.toString() + "/" + progress.total,
                style = tokens.type.stat,
                color = tokens.colors.ink,
            )
            if (progress.total > 0 && progress.done == progress.total) {
                Spacer(Modifier.width(tokens.space.s))
                CheckMark(size = 26.dp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "本周 · " + weekRange,
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
        }
        Spacer(Modifier.height(tokens.space.s))
        // 进度条：底是 sunken，条是 accent；0 时不画条（fillMaxWidth(0) 不合法）。
        Box(
            Modifier.fillMaxWidth().height(6.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(tokens.colors.sunken),
        ) {
            if (progress.progress > 0f) {
                Box(
                    Modifier.fillMaxWidth(progress.progress).fillMaxHeight()
                        .clip(RoundedCornerShape(percent = 50))
                        .background(tokens.colors.accent),
                )
            }
        }
        if (progress.plannedMinutes > 0) {
            Spacer(Modifier.height(tokens.space.s))
            Text(
                "已完成预估 " + progress.plannedMinutes + " 分钟",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
        }
        val invested = attributedMinutes
        if (invested != null && invested > 0) {
            Text(
                "本周实际投入 " + invested + " 分钟（窗口活动归因）",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
        }
        Spacer(Modifier.height(tokens.space.m))
        val nextNode = runtime.todoPlanNodes.firstOrNull()?.nodes?.firstOrNull()
        // B-09：计时窗开着就禁用（跑着会重置上一段，弹「记入/丢弃」确认时也一样）。
        val timerButton = timerButtonUi(runtime.timerRunning || runtime.timerVisible)
        when {
            nextNode != null -> {
                ChromeButton(
                    label = timerButton.label,
                    // B-09：计时中禁用。再点一次会结束上一节点并重置本次计时，属于「看起来无害、
                    // 实际丢进度」的动作；运行时的行为改动归第二波，这里先把入口挡住并说明。
                    enabled = timerButton.enabled,
                    onClick = { runtime.openNodeTimer(nextNode) },
                )
                timerButton.hint?.let { hint ->
                    Spacer(Modifier.height(tokens.space.xs))
                    Text(hint, style = tokens.type.meta, color = tokens.colors.ink3)
                }
            }
            progress.total == 0 -> Text("这一周还没排节点。", style = tokens.type.meta, color = tokens.colors.ink3)
            else -> Text("没排到具体日期的节点在计划页的待安排里。", style = tokens.type.meta, color = tokens.colors.ink3)
        }
    }
}

/**
 * B-09：右栏「开始计时」按钮的界面状态（纯函数，可单测）。
 *
 * 计时进行中时按钮必须禁用：再点一次会走 `openNodeTimer`，结束上一节点并重置计时。
 * 禁用之外还要说明原因，否则用户只看到灰按钮，不知道去哪结束当前计时。
 */
internal data class TimerButtonUi(val label: String, val enabled: Boolean, val hint: String?)

internal fun timerButtonUi(timerOpen: Boolean): TimerButtonUi = if (timerOpen) {
    TimerButtonUi(
        label = "计时中…",
        enabled = false,
        hint = "计时进行中：先在小窗结束或记入本次计时，再开始下一个节点。",
    )
} else {
    TimerButtonUi(label = "开始计时", enabled = true, hint = null)
}

/**
 * B-16：任务页「下周预告」的选周逻辑（纯函数，可单测）。
 *
 * 只取「ISO 周号晚于本周、且不是占位刻度」的第一周。周号格式固定 `yyyy-Www`，
 * 零填充后字符串序即时间序，跨年也不会选错。
 */
internal fun nextWeekPreview(cards: List<PlanWeekCard>, todayWeek: String): PlanWeekCard? =
    cards.asSequence()
        .filter { !it.placeholder && it.week > todayWeek }
        .minByOrNull { it.week }

/**
 * 下周预告卡（B-16 的第二信息层）。
 *
 * 任务页的清单/盘点都是「今天」，在宽屏上整页只占上半屏。这里用计划页已有的周数据
 * 补一条真实的「下周」，不是硬塞的装饰：没有计划时整卡不渲染。
 */
@Composable
private fun NextWeekPreviewCard(runtime: AppRuntime) {
    val tokens = LocalTrellisTokens.current
    val cards = runtime.planWeekCards
    // 没有计划就不出现这张卡：空卡比没有更难看，也不该拿「无内容」区填版面。
    if (cards.isEmpty()) return
    val todayWeek = isoWeekOf(runtime.clock.today())
    val preview = nextWeekPreview(cards, todayWeek)
    BentoCard(title = "下周预告") {
        if (preview == null) {
            Text("下周还没排内容。", style = tokens.type.meta, color = tokens.colors.ink3)
            Spacer(Modifier.height(tokens.space.s))
            ChromeButton(
                label = "去计划页安排",
                filled = false,
                onClick = { runtime.currentTab = TAB_PLAN },
            )
            return@BentoCard
        }
        Text(
            preview.label + " · " + preview.rangeLabel,
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
        Spacer(Modifier.height(tokens.space.xs))
        Text(
            preview.chapter,
            style = tokens.type.body,
            color = tokens.colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(tokens.space.xs))
        Text(
            preview.unitCount.toString() + " 个单元 · 到计划页看细节",
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
    }
}

/** 首页的标题与正文布局；表面交给共享卡片组件。 */
@Composable
internal fun BentoCard(
    title: String,
    /** 旧样片在标题上方有一行等宽大写英文小标；2026-11-06 批 2 起默认不画。 */
    kicker: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
    /** false：外面已经有一层宿主卡片（插件卡槽），这里只画内容，别再套一层壳。 */
    framed: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val body: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (kicker != null) {
                    Text(
                        kicker,
                        style = LocalTrellisTokens.current.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            trailing()
        }
        // A-27：卡片内标题与正文间距 14 → 12（只有 4 的倍数与 12/16 两档）。
        Spacer(Modifier.height(if (dev.trellis.app.mobile.LocalForest.current) 4.dp else LocalTrellisTokens.current.space.m))
        content()
    }
    if (framed) {
        TrellisCardGroup(modifier = modifier, outlined = true, styleOverride = LocalHomeCardStyle.current) {
            Column(Modifier.then(if (dev.trellis.app.mobile.LocalForest.current) Modifier.padding(horizontal = 16.dp, vertical = 10.dp) else Modifier.padding(18.dp)), content = body)
        }
    } else {
        Column(modifier.fillMaxWidth(), content = body)
    }
}

/**
 * B-13：任务页空态给出的示例（点一下填进输入框，不直接创建）。
 *
 * 写成常量而不是散在界面里，是为了能被测试钉住「空态确实给了可点的示例」，
 * 也方便以后统一改文案。
 */
internal val TaskEmptyStateExamples: List<String> = listOf(
    "今天读完 30 页并做笔记",
    "明天整理本周错题",
    "周五前写完实验报告",
)

/** B-12：快捷键提示只在输入框聚焦时出现，不再常驻占一行。 */
internal const val TaskInputShortcutHint: String = "ENTER 添加 · ESC 清空"

/** 任务区：一块 bento 卡片里放清单 + 输入框，空列表时让插件说一句话。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskBoard(runtime: AppRuntime, taskFocus: FocusRequester, framed: Boolean = true) {
    val scope = rememberCoroutineScope()
    val tokens = LocalTrellisTokens.current
    val tasks = runtime.tasks
    // B-13：输入框的草稿提到这一层，空态的示例按钮才能「点一下把示例填进输入框」，
    // 而不是直接替用户建任务（建不建由用户按 ENTER 决定）。
    var draft by remember { mutableStateOf("") }
    BentoCard(
        title = "待办",
        framed = framed,
        trailing = {
            if (tasks.any { !it.isDone }) Text(
                tasks.count { !it.isDone }.toString() + " 条未完成",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        AddTaskRow(runtime, taskFocus, draft = draft, onDraftChange = { draft = it })
        if (tasks.isEmpty() && runtime.treePlanAll.isEmpty()) {
            Spacer(Modifier.height(tokens.space.s))
            // B-13：空态不再只有一句「在下面加一条试试」。给 3 个可点示例，
            // 点一下填进下方输入框（附带自然语言日期，交给已有时序解析），用户可以直接改。
            Text("还没有待办。点一条示例，或直接在上方添加。", style = tokens.type.body)
            Spacer(Modifier.height(tokens.space.m))
            // 示例文案长度不一，窄窗单列时要能换行，不能把三条挤成一条。
            FlowRow(horizontalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                TaskEmptyStateExamples.forEach { example ->
                    ChromeChip(
                        label = example,
                        onClick = {
                            draft = example
                            runCatching { taskFocus.requestFocus() }
                        },
                    )
                }
            }
            Spacer(Modifier.height(tokens.space.m))
            SlotArea(
                runtime.kernel.extensions,
                Slots.EmptyState,
                refreshKey = runtime.tick,
                onAction = { owner, action -> runtime.performSlotAction(owner, action) },
                layout = runtime.layoutFor(Slots.EmptyState.id),
            )
        } else if (tasks.isNotEmpty()) {
            Spacer(Modifier.height(tokens.space.s))
            // 业务时间走注入时钟：模拟时间下要和手机、计划后端看到同一个“现在”。
            val now = runtime.clock.nowMs()
            val zone = runtime.clock.zone
            val endOfToday = runtime.clock.today().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            // dueAt 是跨模块的 public 属性，Kotlin 不给智能转换；先读成本地值再比。
            fun due(task: Task): Long? = task.dueAt
            // 逾期口径与 PlanSummary.overdue / 手机首页一致：dueAt < now。
            // 以前按“今天 00:00”切分，会把今天 10:00 到期的任务留在“今天”组，
            // 同一行却又因为 dueAt < now 标红——分组和行状态自相矛盾。
            val groups = listOf(
                "逾期" to tasks.filter { !it.isDone && due(it)?.let { d -> d < now } == true },
                "今天" to tasks.filter {
                    !it.isDone && due(it)?.let { d -> d >= now && d < endOfToday } == true
                },
                "以后" to tasks.filter { !it.isDone && due(it)?.let { d -> d >= endOfToday } == true },
                "没有日期" to tasks.filter { !it.isDone && due(it) == null },
            )

            // 历史完成默认折叠，优先露出尚未处理的任务。
            var doneOpen by remember { mutableStateOf(false) }
            val done = tasks.filter { it.isDone }

            var firstGroup = true
            groups.forEach { (label, groupTasks) ->
                if (groupTasks.isEmpty()) return@forEach
                if (!firstGroup) Spacer(Modifier.height(tokens.space.s))
                firstGroup = false
                // B-11：分组标题（control 字级）与计数（meta 字级 + 凹陷小胶囊）分档，
                // 不再同一样式只靠颜色区分层级。
                GroupLabel(label, groupTasks.size)
                groupTasks.forEach { task ->
                    TaskRow(
                        task = task,
                        nowMs = now,
                        zone = zone,
                        onToggle = { scope.launch { runtime.toggle(it) } },
                        onTimer = { runtime.openTimer(it) },
                        onDelete = { scope.launch { runtime.delete(it) } },
                    )
                }
            }

            if (done.isNotEmpty()) {
                if (!firstGroup) Spacer(Modifier.height(tokens.space.s))
                // 「已完成」也走标题/计数分档；展开/收起改用独立折角，不再把状态拼进标题。
                GroupLabel(
                    text = "已完成",
                    count = done.size,
                    expanded = doneOpen,
                    onClick = { doneOpen = !doneOpen },
                )
                if (doneOpen) {
                    done.forEach { task ->
                            TaskRow(
                            task = task,
                            nowMs = now,
                            zone = zone,
                            onToggle = { scope.launch { runtime.toggle(it) } },
                            onTimer = { runtime.openTimer(it) },
                            onDelete = { scope.launch { runtime.delete(it) } },
                        )
                    }
                }
            }
        }

        TaskBoardPlanNodes(runtime)
        TaskBoardTodayDone(runtime)

        // 删除撤销：删完给 5 秒，条子自己会消失；不弹确认框。
        runtime.pendingDelete?.let { pending ->
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ControlShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已删除「" + pending.task.title + "」",
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.weight(1f))
                ChromeTextLink("撤销", onClick = { scope.launch { runtime.undoDelete() } })
            }
        }
    }
}

/** 待办板上摊开的学习计划节点：每个没结束的计划一组，组头点进去就是计划页。 */
@Composable
private fun TaskBoardPlanNodes(runtime: AppRuntime) {
    val groups = runtime.todoPlanNodes
    if (groups.isEmpty()) return
    val tokens = LocalTrellisTokens.current

    GroupLabel("学习计划", groups.sumOf { it.nodes.size })
    groups.forEach { group ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // A-19：整行可点的圆角走 token。
                .clip(RoundedCornerShape(tokens.radius.control))
                .clickable { runtime.openPlanNode(group.planId) }
                // A-17：整行可点，命中区不能只有文字那一行（约 26dp）。
                .defaultMinSize(minHeight = MinHitTarget)
                // A-27：组头内边距走阶梯（6/2 → 8/4）。
                .padding(top = tokens.space.s, bottom = tokens.space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                group.planTitle,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                group.nodes.size.toString() + " 个节点 · 约 " + group.minutes + " 分钟",
                style = tokens.type.meta,
                // A-05：次级文字不再 copy(alpha=0.8)（0.8 在浅色只有 4.87:1），走 ink3 角色。
                color = tokens.colors.ink3,
            )
        }
        group.nodes.forEach { node ->
            PlanNodeRowView(
                node = node,
                onComplete = { runtime.completeTodoPlanNode(node) },
                onTimer = { runtime.openNodeTimer(node) },
                onClick = { runtime.openPlanNode(group.planId) },
            )
        }
        if (group.hidden > 0) {
            // B-07：原来看起来像动作、其实是死文字。改成可点文字链，落到这份计划的计划页。
            ChromeTextLink(
                label = "还有 " + group.hidden + " 个节点，去计划页看",
                modifier = Modifier.padding(start = tokens.space.m, bottom = tokens.space.xs),
                onClick = { runtime.openPlanNode(group.planId) },
            )
        }
    }
}

/**
 * 「今日完成」：今天在计划里勾掉的节点。
 *
 * 勾完就从待办里摘掉是对的（它不再是待办），但不能让它凭空消失——否则用户不知道自己
 * 刚才那一下成没成。做完的节点挪到这张小清单里，给对勾、给标题，点一下回计划页看当天。
 */
@Composable
private fun TaskBoardTodayDone(runtime: AppRuntime) {
    val done = runtime.todayDonePlanNodes
    if (done.isEmpty()) return
    val tokens = LocalTrellisTokens.current

    GroupLabel("今日完成", done.size)
    done.forEach { node ->
        Row(
            modifier = Modifier.fillMaxWidth()
                // A-19：行圆角走 token。
                .clip(RoundedCornerShape(tokens.radius.control))
                .clickable {
                    // B-08：原来只切到计划页，不定位那天；现在落在这份计划 + 今天这一天。
                    runtime.openPlanNode(node.planId)
                    runtime.selectPlanDay(runtime.clock.today().toString())
                }
                // A-17：整行可点，hit 区补到 ≥40dp。
                .defaultMinSize(minHeight = MinHitTarget)
                // A-27：6/4 → 8/4。
                .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                CheckMark(size = 16.dp)
            }
            Spacer(Modifier.width(tokens.space.s))
            Column(Modifier.weight(1f)) {
                Text(
                    node.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    node.planTitle + if (node.minutes > 0) " · " + approxMinutesLabel(node.minutes) else "",
                    style = tokens.type.meta,
                    // A-05：次级文字走 ink3 角色，不用 alpha。
                    color = tokens.colors.ink3,
                )
            }
        }
    }
}

/**
 * 一条节点：勾选框 + 标题 + 章与预估 + 行尾「日期 · ⏱」。
 *
 * 2026-11-06 批 3 起节点也能直接勾（决策 2）：勾掉 = 在计划页把这一天的 occurrence 勾完，
 * 走的是同一个后端命令，所以两处数字永远一致。⏱ 和任务行一样常显：
 * 能进待办的都是排到过具体某天的节点，session 只能挂在 occurrence 上。
 */
@Composable
private fun PlanNodeRowView(
    node: PlanNodeRow,
    onComplete: () -> Unit,
    onTimer: () -> Unit,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // A-19：行圆角走 token。
            .clip(RoundedCornerShape(tokens.radius.control))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChromeCheckbox(checked = false, onCheckedChange = onComplete)
        Spacer(Modifier.width(tokens.space.s))
        Column(Modifier.weight(1f)) {
            Text(
                text = node.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            // B-06：副标题写明来源（学习计划）+ 章节 + 统一时长写法，和任务行一眼分开。
            Text(
                planNodeRowMeta(node.chapter, node.minutes),
                style = tokens.type.meta,
                // A-05：次级文字用 ink3 角色，不用 alpha。
                color = tokens.colors.ink3,
            )
        }
        Text(
            // B-06：到期标签与分组同口径（今天 / 逾期 N 天），不再一处「今天」一处「逾期」。
            planNodeDueLabel(node.daysLate),
            style = tokens.type.meta,
            color = if (node.today) {
                tokens.colors.ink3
            } else {
                // A-05：逾期是「文字」，原来 error.copy(alpha=0.8) 只有 4.09:1（浅色）/4.69（暗色）；
                // 走 danger 文本角色是 5.83:1 / 6.59:1。
                tokens.colors.danger
            },
        )
        Spacer(Modifier.width(2.dp))
        // A-06 / A-17：行尾图标常显 ink2、命中区 40dp（IconAction 内部统一）。
        IconAction("⏱", "对这个节点开计时器") { onTimer() }
    }
}

/**
 * 分组小标：标签字 + 条数（B-11）。
 *
 * 以前「没有日期 2」「学习计划 3」都是同一个 labelMedium 样式，标题和计数只靠明度区分，
 * 层级读不出来。现在分两档：
 *  - 分组名：`type.control`（13/20/500）+ ink 墨色，是这一组的标题；
 *  - 计数：`type.meta`（12/18/tnum）+ ink3，装在一个凹陷小胶囊里，明确是「数量」不是标题；
 *  - 可折叠的分组额外给 ▸/▾ 折角，状态不再拼进标题文字。
 */
@Composable
private fun GroupLabel(
    text: String,
    count: Int?,
    onClick: (() -> Unit)? = null,
    expanded: Boolean? = null,
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = tokens.space.s, bottom = tokens.space.xs)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = tokens.type.control,
            color = tokens.colors.ink,
        )
        if (count != null) {
            Spacer(Modifier.width(tokens.space.s))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(tokens.colors.sunken)
                    .padding(horizontal = tokens.space.s, vertical = 1.dp),
            ) {
                Text(
                    count.toString() + " 项",
                    style = tokens.type.meta,
                    // A-05：计数是文字，走 ink3（≥4.5），不用 alpha。
                    color = tokens.colors.ink3,
                )
            }
        }
        if (expanded != null) {
            Spacer(Modifier.width(tokens.space.xs))
            Text(
                if (expanded) "▾" else "▸",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
        }
    }
}

/**
 * B-01/B-02/B-03：任务页「今日盘点」的合并口径。
 *
 * 原来四个 KPI 只算任务的原始记录（`PlanSummary`）：待办/今天到期/逾期/累计投入都是**全量任务**，
 * 而同页摊开的「学习计划节点」一个都不进数；完成率是历史完成率、连续天数是全历史连续，
 * 和卡名「今日盘点」对不上。
 *
 * 现在的口径（用户能理解的范围）：
 *  - 今天要做 = 今天到期的任务 + 今天排到的计划节点；
 *  - 逾期     = 已过截止的任务 + 逾期的计划节点；
 *  - 今天完成 = 今天勾掉的任务 + 今天勾掉的计划节点；
 *  - 任务计时 = 任务累计计时（明确写「任务」，计划节点的实际投入在右栏「本周计划」里看）。
 *
 * 计划节点只按待办板上真正摊开的行数算（`PlanNodeGroup.nodes`）：没摊开的节点在
 * 「还有 N 个」里，点进去是计划页，不把看不见的数字算进「今天要做」。
 */
internal data class TodayBoardCounts(
    val taskDueToday: Int,
    val planDueToday: Int,
    val taskOverdue: Int,
    val planOverdue: Int,
    val taskDoneToday: Int,
    val planDoneToday: Int,
    val taskMinutes: Int,
) {
    val dueToday: Int get() = taskDueToday + planDueToday
    val overdue: Int get() = taskOverdue + planOverdue
    val doneToday: Int get() = taskDoneToday + planDoneToday

    /** 今天涉及的件数：还没做（今天要做 + 逾期）+ 已经做完。 */
    val todayScope: Int get() = dueToday + overdue + doneToday
}

/** B-01：把「任务 + 计划节点」按同一天合并成一组数。 */
internal fun todayBoardCounts(
    tasks: List<Task>,
    planGroups: List<PlanNodeGroup>,
    planDoneToday: Int,
    nowMs: Long,
    dayStartMs: Long,
    dayEndMs: Long,
): TodayBoardCounts {
    val planNodes = planGroups.flatMap { it.nodes }
    return TodayBoardCounts(
        taskDueToday = tasks.count { task ->
            !task.isDone && task.dueAt?.let { due -> due >= nowMs && due < dayEndMs } == true
        },
        planDueToday = planNodes.count { it.daysLate <= 0 },
        taskOverdue = tasks.count { task ->
            !task.isDone && task.dueAt?.let { due -> due < nowMs } == true
        },
        planOverdue = planNodes.count { it.daysLate > 0 },
        taskDoneToday = tasks.count { task ->
            task.isDone &&
                task.completedAt?.let { at -> at >= dayStartMs && at < dayEndMs } == true
        },
        planDoneToday = planDoneToday,
        taskMinutes = tasks.sumOf { it.spentMinutes },
    )
}

/** B-02：今日完成率；今天一件都没有时返回 null（界面显示「—」，不硬凑 100%）。 */
internal fun todayCompletionPercent(counts: TodayBoardCounts): Int? {
    if (counts.todayScope == 0) return null
    return (counts.doneToday * 100 + counts.todayScope / 2) / counts.todayScope
}

/**
 * B-02：本周连续天数（从今天往回数，最远数到本周一）。
 *
 * 任务用 `completedAt` 还原「哪一天有完成」；计划节点只有「今天完成」这一份信息
 * （后端没给每个节点的完成日），所以今天有节点完成也算今天有记录。
 * 今天还没完成时返回 0——「连续」按「到今天为止」算，不拿上周的存量凑。
 */
internal fun weekStreakDays(
    tasks: List<Task>,
    planDoneToday: Boolean,
    today: java.time.LocalDate,
    zone: java.time.ZoneId,
): Int {
    val doneDays = tasks.mapNotNull { task ->
        if (task.isDone) task.completedAt else null
    }.map { at ->
        java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    }.toMutableSet()
    if (planDoneToday) doneDays += today
    val monday = today.with(java.time.DayOfWeek.MONDAY)
    var day = today
    var streak = 0
    while (!day.isBefore(monday) && day in doneDays) {
        streak++
        day = day.minusDays(1)
    }
    return streak
}

/** 紧凑盘点：专注数据取活动账本，待办仅显示有数据的指标。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Header(runtime: AppRuntime, framed: Boolean = true) {
    val tokens = LocalTrellisTokens.current
    val extra = LocalExtraColors.current
    val zone = runtime.clock.zone
    @Suppress("UNUSED_VARIABLE") val tick = runtime.tick
    val today = runtime.clock.today()
    val counts = todayBoardCounts(
        tasks = runtime.tasks,
        planGroups = runtime.todoPlanNodes,
        planDoneToday = runtime.todayDonePlanNodes.size,
        nowMs = runtime.clock.nowMs(),
        dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli(),
        dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    )
    val data = LocalHomeOverview.current
    val focus = data.focus
    val cells = buildList {
        focus?.todayMs?.takeIf { it > 0 }?.let {
            add(FocusMetric("今日专注时长", focusDuration(it), tokens.colors.accent))
        }
        focus?.weekMs?.takeIf { it > 0 }?.let {
            add(FocusMetric("本周专注时长", focusDuration(it), MaterialTheme.colorScheme.onSurface))
        }
    }
    BentoCard(title = "今日盘点", framed = framed, trailing = {
        HomeCardAction("活动", onClick = { runtime.openActivityDay(today.toString()) })
    }) {
        if (cells.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stack = if (dev.trellis.app.mobile.LocalForest.current && cells.size > 1) {
                    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                    val width = (maxWidth - tokens.space.s * 2 - tokens.hairline) / 2
                    val available = with(LocalDensity.current) { width.toPx() }
                    cells.any { cell ->
                        measurer.measure(cell.value.replace("′", "m"), tokens.type.stat, maxLines = 1).size.width > available
                    }
                } else maxWidth < 240.dp || LocalDensity.current.fontScale >= 1.4f
                if (stack) {
                    Column(verticalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                        cells.forEach { FocusMetricCell(it, Modifier.fillMaxWidth()) }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.space.s)) {
                        cells.forEachIndexed { index, cell ->
                            if (index > 0) TrellisVerticalDivider(Modifier.height(42.dp))
                            FocusMetricCell(cell, Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            Text(
                when {
                    data.readFailed -> "暂时无法读取专注记录"
                    focus == null -> "正在读取专注记录…"
                    else -> "本周还没有专注记录"
                },
                style = tokens.type.meta, color = tokens.colors.ink3,
            )
        }
        if (counts.todayScope > 0) {
            Spacer(Modifier.height(tokens.space.s))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(tokens.space.m), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (counts.dueToday > 0) Text("今日要做 ${counts.dueToday}", style = tokens.type.meta)
                if (counts.overdue > 0) Text("逾期 ${counts.overdue}", style = tokens.type.meta, color = extra.danger)
                if (counts.doneToday > 0) Text("今日完成 ${counts.doneToday}", style = tokens.type.meta)
            }
        }
    }
}

@Composable
private fun FocusMetricCell(cell: FocusMetric, modifier: Modifier) {
    val forest = dev.trellis.app.mobile.LocalForest.current
    Column(modifier) {
        Text(
            cell.label,
            style = LocalTrellisTokens.current.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (forest) cell.value.replace("′", "m") else cell.value,
            style = LocalTrellisTokens.current.type.stat,
            color = if (forest) MaterialTheme.colorScheme.onSurface else cell.color,
        )
    }
}

private data class FocusMetric(
    val label: String,
    val value: String,
    val color: Color,
)

@Composable
private fun TaskRow(
    task: Task,
    nowMs: Long,
    zone: java.time.ZoneId,
    onToggle: (Task) -> Unit,
    onTimer: (Task) -> Unit,
    onDelete: (Task) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tokens = LocalTrellisTokens.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val extra = LocalExtraColors.current
    val dueAt = task.dueAt
    val due = dueLabel(dueAt, done = task.isDone, nowMs = nowMs, zone = zone)
    val overdue = !task.isDone && dueAt != null && dueAt < nowMs

    Row(
        modifier = Modifier.fillMaxWidth().hoverable(interaction)
            // B-15：完成态不再整行铺 primaryContainer 30% 淡底（和逾期红并存时对比度不足，
            // 读起来像禁用）。对勾 + 删除线 + 次级墨色已经足够区分，行底保持透明。
            // A-19：行圆角走 token。
            .clip(RoundedCornerShape(tokens.radius.control))
            .padding(vertical = tokens.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 做完的行换成堆出来的对勾：完成应该像被奖励，不像被禁用（方框里打勾仍是「未完成的框」）。
        if (task.isDone) {
            Box(
                modifier = Modifier.size(40.dp).clickable { onToggle(task) },
                contentAlignment = Alignment.Center,
            ) {
                CheckMark(size = 18.dp)
            }
        } else {
            ChromeCheckbox(checked = false, onCheckedChange = { onToggle(task) })
        }
        Spacer(Modifier.width(tokens.space.s))

        Column(Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                color = if (task.isDone) muted else MaterialTheme.colorScheme.onSurface,
            )
            if (task.spentMinutes > 0) {
                Text(
                    "已投入 " + task.spentMinutes + " 分钟",
                    style = tokens.type.meta,
                    // A-05：次级文字走 ink3 角色。
                    color = tokens.colors.ink3,
                )
            }
        }

        // 行尾和计划节点对齐：先日期、再 ⏱。⏱ 常显（悬停才加深）——同一种动作不该在两张卡里两种脾气。
        // 逾期三重编码：红点（形状/位置）+ 红字，不只靠颜色。
        if (due != null) {
            if (overdue) {
                Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(extra.danger))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                due,
                style = tokens.type.meta,
                // A-05：日期是元信息，走 ink3；逾期用 danger 文本角色（不用 error+alpha）。
                color = if (overdue) tokens.colors.danger else tokens.colors.ink3,
            )
            Spacer(Modifier.width(4.dp))
        }
        if (!task.isDone) {
            // A-06：⏱ 常显 ink2（对表面 8.32:1），不再用 45% 透明压到 2.19:1；
            // 悬停反馈改成浅底（IconAction 内部），字形对比度不再随指针变化。
            IconAction("⏱", "开计时器") { onTimer(task) }
        }
        // A-24：删除键固定占位、只在行内淡入（alpha 0→1），不再用 `if (hovered)` 插入 ——
        // 以前鼠标一进整行，删除键突然插进来，日期和 ⏱ 会被向左顶 28dp，行尾左右跳。
        // 它常驻在语义树里，键盘 Tab 到它时同样淡入，所以键盘也可达。
        IconAction(
            glyph = "⌫",
            label = "删除",
            tint = extra.danger,
            idleAlpha = if (hovered) 1f else 0f,
        ) { onDelete(task) }
    }
}

/**
 * 行内小图标动作（⏱ / ⌫）。
 *
 * A-17：命中区统一到 [MinHitTarget]（40dp）——原来是 28dp，任务行里最难点的地方；
 * A-06：不再用「透明度」表达可点/不可点，图标常显 ink2；悬停/聚焦时给一块浅底。
 * 【删除键】把 [idleAlpha] 传 0 来「占位但不显示」：位置永远留着（行尾不跳），
 * 指针进入行内或键盘聚焦时淡入到 1。
 */
@Composable
private fun IconAction(
    glyph: String,
    label: String,
    tint: Color? = null,
    /** 闲置时的不透明度。默认 1（常显）；删除键传 0，让出位置但淡出。 */
    idleAlpha: Float = 1f,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    // 只动透明度、不动尺寸：这是 A-24「行尾元素不左右跳」的关键。
    val iconAlpha by animateFloatAsState(
        targetValue = if (hovered || focused) 1f else idleAlpha,
        label = "iconActionAlpha",
    )
    Box(
        modifier = Modifier
            .size(MinHitTarget)
            .alpha(iconAlpha)
            .clip(RoundedCornerShape(tokens.radius.control))
            .background(if (hovered || focused) tokens.colors.sunken else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = null,
                // 删除键闲置时 alpha=0：不可见也不该可点，否则鼠标扫过去的瞬间会误删任务。
                enabled = iconAlpha > 0.01f,
                onClick = onClick,
                onClickLabel = label,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            style = MaterialTheme.typography.bodyMedium,
            // 文本色用角色（ink2），不用 alpha —— 对比度不随交互态变化。
            color = tint ?: tokens.colors.ink2,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTaskRow(
    runtime: AppRuntime,
    focus: FocusRequester,
    draft: String,
    onDraftChange: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tokens = LocalTrellisTokens.current
    var dueDate by remember { mutableStateOf<LocalDate?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // B-12：快捷键提示不再常驻一行；只有输入框拿到焦点时才出现。
    var inputFocused by remember { mutableStateOf(false) }
    // 模拟时间下“今天/明天”要跟着应用内日期走，不能用真实墙钟。
    val today = runtime.clock.today()
    val tomorrow = today.plusDays(1)
    // 输入里带了日期（今天/周三/3 天后/9月30日）就先认出来：
    // 认出来的日期变成 chip，标题里那几个字被剪掉；手动选的日期优先。
    val parsed = remember(draft) { parseNaturalDate(draft, today) }
    // 输入框不抢启动焦点：一启动就 focus 会把 LazyColumn 滚到页面底部，
    // 每次打开应用都像「首页没了」。Ctrl+K 或点输入框才聚焦。

    fun submit() {
        if (draft.isBlank()) return
        val date = dueDate ?: parsed.date
        val title = parsed.title.ifBlank { draft }
        onDraftChange("")
        dueDate = null
        scope.launch { runtime.addTask(title, date?.let { endOfDayMs(it, runtime.clock.zone) }) }
        runCatching { focus.requestFocus() }
    }

    Column(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
        // 常驻 label（占位符不能兼当字段名，一输入就消失）；
        // 只有「这句输入里认出了日期」时才补一条反馈，快捷键提示见输入框聚焦时。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "新任务",
                style = tokens.type.control,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (dueDate == null && parsed.date != null) {
                Text(
                    "写到的日期：" + shortDateLabel(parsed.date, today),
                    style = tokens.type.meta,
                    // A-05：提示文字走 ink3 角色，不再 copy(alpha=0.8)。
                    color = tokens.colors.ink3,
                )
            }
        }
        Spacer(Modifier.height(tokens.space.xs))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChromeTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus)
                    .onFocusChanged { inputFocused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Enter -> { submit(); true }
                            Key.Escape -> { onDraftChange(""); dueDate = null; true }
                            else -> false
                        }
                    },
                placeholder = "比如：周三前把方案发出去",
            )

            Spacer(Modifier.width(8.dp))

            // 日期只有一个入口：一个 chip + 菜单。三个并排按钮会被读成「提交」。
            Box {
                ChromeButton(
                    label = (dueDate ?: parsed.date)?.let { shortDateLabel(it, today) } ?: "日期",
                    filled = dueDate != null || parsed.date != null,
                    onClick = { menuOpen = true },
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("今天") },
                        onClick = { dueDate = today; menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("明天") },
                        onClick = { dueDate = tomorrow; menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("选一个日期…") },
                        onClick = { menuOpen = false; pickerOpen = true },
                    )
                    if (dueDate != null) {
                        DropdownMenuItem(
                            text = { Text("清除日期") },
                            onClick = { dueDate = null; menuOpen = false },
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            // 一屏只留一个实心主按钮；空输入时禁用而不是报错（禁用样式见 ChromeButton 的 B-10）。
            // A-30：不再用 Modifier.height(ControlHeight) 锁死高度——大字号下按钮自己会长。
            ChromeButton(
                label = "添加",
                enabled = draft.isNotBlank(),
                onClick = { submit() },
            )
        }
        // B-12：快捷键提示只在聚焦时出现，不占用常态版面。
        if (inputFocused) {
            Spacer(Modifier.height(tokens.space.xs))
            Text(
                TaskInputShortcutHint,
                style = tokens.type.meta,
                fontFamily = AppFonts.mono,
                color = tokens.colors.ink3,
            )
        }
    }

    if (pickerOpen) {
        // A-23：选择器与保存必须用同一个时区。M3 DatePicker 的 selectedDateMillis 是
        // 「UTC 零点」语义，以前一处按系统时区换算、一处按业务时钟 zone 落盘，跨时区
        // （或模拟时间）时会差一天 —— 选 11 月 22 日，存成 11 月 21 日。
        // 选择器这层统一按 UTC 解释（见 [datePickerMillis]/[datePickerDate]），
        // 落盘仍由 business zone 决定，两处都取 runtime.clock.zone 的业务日期。
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = datePickerMillis(dueDate ?: today),
        )
        DatePickerDialog(
            onDismissRequest = { pickerOpen = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        dueDate = datePickerDate(millis)
                    }
                    pickerOpen = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickerOpen = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/**
 * A-23：业务日期 ↔ M3 DatePicker 的毫秒值。
 *
 * M3 的 `DatePickerState.selectedDateMillis` 文档约定是「所选日期的 UTC 零点」，
 * 所以这里**必须**用 UTC 换算，不能用系统时区、也不能用业务 zone（业务 zone 只参与
 * 「保存到哪一刻」）。以前两处都用 `ZoneId.systemDefault()`：系统时区不是 UTC 时，
 * 选择器里显示的日子和点选的日子会差一天；而保存又走 `runtime.clock.zone`，
 * 于是「选的日子」和「存的日子」可能再差一次。
 *
 * 抽成两个纯函数是为了能单测（跑在非 UTC 的测试机上也能钉住）。
 */
internal fun datePickerMillis(date: LocalDate): Long =
    date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun datePickerDate(millis: Long): LocalDate =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()

/** chip 上的短日期：今天/明天说人话，其余用「5月14日」。 */
private fun shortDateLabel(date: LocalDate, today: LocalDate): String {
    return when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> dateLabel(date)
    }
}


/**
 * 壳给页面内容的水平内边距（A-03）。
 *
 * flush 页（对话 / 知识库 / 计划）要「左栏贴导航栏、正文贴右边界」，壳不能再套 20dp，
 * 留白由页面自己用 [FlushPageContentPadding]；普通页仍由壳统一 1120 居中 + 20dp。
 * 抽成纯函数是为了让「壳不偷偷加一层」这件事可被测试钉住，而不是只靠注释说。
 */
internal fun shellContentHorizontalPadding(flushPage: Boolean) =
    if (flushPage) 0.dp else 20.dp

/** flush 页自己的内容留白（页头/正文共用，与壳的普通页同一档）。 */
internal val FlushPageContentPadding = 20.dp
