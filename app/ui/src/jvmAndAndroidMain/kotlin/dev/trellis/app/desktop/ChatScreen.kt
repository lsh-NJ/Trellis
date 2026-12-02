package dev.trellis.app.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import dev.trellis.ai.tool.DeepSeekMarkup
import dev.trellis.ui.LocalExtraColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 和插件管理员对话。
 *
 * 这一页之前的问题是「两个人抢同一块地」：agent 的执行轨迹（判断 / 第 N 步 / 工具返回）
 * 和它的答复同字号、同颜色、同左边距，读者得读完才知道哪句是结论。
 *
 * 现在的信息分五层：
 * - L1 你的输入：右侧青柠气泡；
 * - L2 结论：15.5px / 行高 1.78 / 最宽 34em，全页唯一需要完整读的文本；
 * - L3 过程：默认折叠，只留回合头一行；回合头整行就是把手（点一下展开/收起），状态字后面一个 ▾/▴ 折角说明能开；
 *   运行中也不自动铺开，用户点过折角才展开并一直保持到再点；
 *   展开后每条过程只占一行（思考 / 判断 / 结果 / 工具名），不做预览摘要，点开某一行的正文才出现；
 * - L4 过程窗口：整块最多半屏多一点、超出在块内滚，同一时刻只展开一条（手风琴）；
 *   宿主纠正模型的返工记录（格式不对等）不在列表里占行，收进工具详情；
 * - L5 元信息：时间 · 步数 · 耗时，以及「撤销 / 看差异 / 复制」。
 *
 * 提问（`ask_choices`）排在结论之后、属于这一轮的回复（`AskCard`）：先给上下文，再让用户选；
 * 它只活一轮、不落盘，输入框上方只留一行「还有一问没答」的跳转提醒。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChatScreen(runtime: AppRuntime, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }

    // A-02：最小 880×600 时，会话列表（264）+ 右栏（296）两条侧栏一起把正文挤到 200dp 级。
    // 断点从 1024 提到 1100：窄窗里**默认两条侧栏都收起**，正文先保住可读宽度；
    // 左侧留一根 32dp 细条作手动展开入口（用户点了就展开，那时让位是他自己的选择）。
    val containerWidthDp = currentWindowWidth().value
    val compactLayout = containerWidthDp < TrellisBreakpoints.medium

    // 右栏默认开：等待时用户的眼睛在对话线程上，清单得和线程同屏、且不随滚动跑掉。
    // 关掉不是让清单消失，而是换成输入框上方那条常驻摘要（见 PlanDock）。
    // 窄窗默认收着（和 A-02 的默认策略一致），换会话时也按当前宽度重新取默认值。
    // E-32：历史会话一打开就把旧清单铺开，会让人以为那是「现在正在跑的事」——
    // 只有**最近一轮还没结束**且清单就属于这一轮时才默认展开；其余默认收起，点摘要条再开。
    var planOpen by rememberSaveable(runtime.currentChatId) {
        mutableStateOf(!compactLayout && planSidebarOpensByDefault(runtime.chat, runtime.latestPlanLine()))
    }
    var diffOpen by remember(runtime.currentChatId) { mutableStateOf(false) }
    var planNote by remember(runtime.currentChatId) { mutableStateOf<String?>(null) }

    var sidebarOpen by rememberSaveable { mutableStateOf(!compactLayout) }

    // E-23：输入框有没有焦点。数字键 1–6 直选提问选项只在**没有焦点**时生效，
    // 否则用户想打「1」时会被当成点选项（抢输入）。
    var inputFocused by remember { mutableStateOf(false) }

    // E-21：会话自定义名。改名不写回 ChatSession.title（每轮结束都会被首句重写），
    // 单独落 `<home>/chat/titles.json`；这里只在内存里镜像一份，供列表和页头共用。
    val titleStore = remember(runtime.home) { ChatTitleStore(runtime.home) }
    var customTitles by remember(runtime.home) { mutableStateOf(titleStore.load()) }
    val renameChat: (String, String?) -> Unit = { id, name ->
        titleStore.set(id, name)
        customTitles = titleStore.load()
    }

    // 上次真正应用过默认策略的断点（-1 = 还没应用过；0 = 宽；1 = 窄）。
    // 不能把 `LaunchedEffect(compactLayout)` 直接当「宽度变了」用：界面每次重新进入
    // 组合（切页再回来、窗口重建）它都会再跑一遍，把用户手动展开的侧栏又按默认值收回去。
    // 只有宽度真的跨过断点时才重置一次；同一断点内用户手动开/收后，不再抢回去。
    var appliedBreakpoint by rememberSaveable { mutableStateOf(-1) }

    LaunchedEffect(compactLayout) {
        if (!shouldApplyBreakpoint(compactLayout, appliedBreakpoint)) return@LaunchedEffect
        appliedBreakpoint = breakpointCode(compactLayout)
        sidebarOpen = !compactLayout
        if (compactLayout) planOpen = false
    }

    val planLine = runtime.latestPlanLine()
    val roundKey = remember(runtime.chat.size, planLine?.id) { planRoundKeyOf(runtime.chat, planLine) }
    val planDiff = remember(runtime.chatSessions.size, runtime.chatBusy, roundKey, runtime.cardLayout, runtime.uiPrefs) {
        roundKey?.let { runtime.diffForRound(it) }.orEmpty()
    }
    // E-02：能不能撤销是运行时按「该轮记录的键 + 当前值是否仍等于终态」算的；
    // 不能安全撤销时右栏页脚也不该写成「可撤销」。
    val roundCanUndo = remember(
        runtime.chatSessions.size,
        runtime.chatBusy,
        roundKey,
        runtime.cardLayout,
        runtime.uiPrefs,
        runtime.pluginCardStyles,
    ) { roundKey?.let { runtime.hasRoundActions(it) } == true }
    // P2：撤销成功后右栏也不能继续写「改动不能安全撤销」——它只是不能再撤第二次。
    val roundUndone = remember(runtime.chatSessions.size, roundKey, runtime.cardLayout, runtime.uiPrefs) {
        roundKey?.let { runtime.roundIsUndone(it) } == true
    }

    // 新一轮清单出现时把右栏打开一次；用户手动关掉后不再抢回去。
    // 窄窗不抢：那里右栏默认收着，清单改走输入框上方的常驻摘要（PlanDock）。
    // E-32：只有「最近一轮还没结束」的清单才自动展开；翻历史时旧清单别自己铺满右栏。
    LaunchedEffect(planLine?.id) {
        val fresh = planLine?.plan?.any {
            it.state == PlanStepState.Running || it.state == PlanStepState.Pending
        } == true
        if (fresh && !compactLayout && planLineIsLatestRound(runtime.chat, planLine)) planOpen = true
    }

    val narrowChat = containerWidthDp < 1024f
    var planPanelWidth by remember { mutableStateOf(if (narrowChat) 220.dp else 296.dp) }
    // 对话区不再单留左右缝：与左栏、右栏同属一条工作台，只由分割线分界。

    // 右栏是否占位决定对话区要不要留右边距（不留时正文直接贴到窗口右边界）。
    val planSidebarVisible = planOpen && planLine != null && planLine.plan.isNotEmpty()
    // E-32：右栏标题补上「属于哪一轮 / 哪份计划」，历史清单不再冒充当前进度。
    val planCaption = planPanelCaption(runtime.chat, planLine, runtime.planTitle)
    Row(
        modifier = modifier.onPreviewKeyEvent { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                event.isCtrlPressed && event.key == Key.K -> {
                    focus.requestFocus()
                    true
                }
                event.key == Key.Escape -> {
                    runtime.stopChat()
                    true
                }
                // E-23：输入框没有焦点时，数字键 1–6 直接选中当前提问卡的对应项。
                // 有焦点时一律让给输入（用户可能就是在打数字），绝不抢。
                !inputFocused && !runtime.chatBusy -> {
                    val index = digitChoiceIndex(event.key)
                    val choice = index?.let { runtime.chatAsk?.options?.getOrNull(it) }
                    if (choice != null) {
                        runtime.applyChoice(choice)
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        },
    ) {
        // 会话列表与知识库页的笔记/概念列表共用 ListSidebar（样式、宽度、拖拽都一致）。
        if (sidebarOpen) {
            ChatSessionList(
                runtime = runtime,
                customTitles = customTitles,
                onCollapse = if (compactLayout) ({ sidebarOpen = false }) else null,
            )
            PaneDivider(onDrag = { delta -> ListSidebarState.resize(delta) })
        } else {
            // 收起来不等于没有：留一根细条，点一下就把列表带回来。
            ChatSidebarRail(
                count = runtime.chatSessions.size,
                unread = runtime.chatSessions.any { it.unread },
                onOpen = { sidebarOpen = true },
            )
        }
        ChatConversation(
            runtime = runtime,
            focus = focus,
            planLine = if (planOpen) null else planLine,
            onOpenPlan = { planOpen = true },
            note = planNote,
            customTitles = customTitles,
            onRenameChat = renameChat,
            onInputFocusChanged = { inputFocused = it },
            // 对话区同样是一块抬起的卡：与左栏、知识库同一套 12dp 外缝与圆角。
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 0.dp, end = if (planSidebarVisible) 0.dp else 28.dp, top = 12.dp, bottom = 12.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            LocalTrellisTokens.current.colors.panelTop,
                            LocalTrellisTokens.current.colors.panelBottom,
                        ),
                    ),
                ),
        )
        if (planSidebarVisible) {
            PaneDivider(
                onDrag = { delta ->
                    // 拖拽条在右栏左侧：往左拖（delta < 0）才是加宽右栏。
                    planPanelWidth = (planPanelWidth - delta).coerceIn(220.dp, 420.dp)
                },
            )
            PlanSidebar(
                line = planLine,
                running = runtime.chatBusy,
                diffCount = planDiff.size,
                undoable = roundCanUndo,
                undone = roundUndone,
                caption = planCaption,
                onClose = { planOpen = false },
                onUndo = {
                    if (roundKey != null) planNote = runtime.undoRound(roundKey)
                },
                onDiff = { diffOpen = true },
                onStop = { runtime.stopChat() },
                modifier = Modifier.padding(end = 28.dp),
                width = planPanelWidth,
            )
        }
    }

    if (diffOpen) {
        val dialogDiffScroll = rememberScrollState()
        AlertDialog(
            onDismissRequest = { diffOpen = false },
            title = { Text("这一轮改了什么") },
            text = {
                if (planDiff.isEmpty()) {
                    Text("没有改动。")
                } else {
                    // E-30：改动多时弹窗内也要能滚，并给一条 hover 滚动条。
                    ScrollArea(Modifier.fillMaxWidth(), scrollState = dialogDiffScroll) {
                        Text(
                            planDiff.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(dialogDiffScroll),
                        )
                    }
                }
            },
            confirmButton = {
                ChromeTextLink("关闭", onClick = { diffOpen = false })
            },
        )
    }
}

// ---------------------------------------------------------------- 会话列表

@Composable
private fun ChatSessionList(
    runtime: AppRuntime,
    customTitles: Map<String, String>,
    onCollapse: (() -> Unit)? = null,
) {
    val tokens = LocalTrellisTokens.current
    var pendingDelete by remember { mutableStateOf<ChatSession?>(null) }
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // 与知识库页左栏同一套骨架（ListSidebar）；搜索也是两边都有。
    // 管家那段常驻会话置顶：它随时可能有主动消息，不该被普通会话挤下去。
    // E-21：搜索用显示名（改过名的会话要能搜到新名字，而不是只认首句）。
    val filtered = runtime.chatSessions
        .filter {
            query.isBlank() ||
                chatDisplayTitle(it, customTitles[it.id]).contains(query.trim(), ignoreCase = true)
        }

    ListSidebar(
        // 与知识库同一套外壳：12dp 外缝 + 同圆角，左栏是一块抬起的卡。
        modifier = Modifier
            .padding(start = 28.dp, top = 12.dp, bottom = 12.dp)
            .clip(
                RoundedCornerShape(
                    topStart = tokens.radius.card,
                    topEnd = 0.dp,
                    bottomEnd = 0.dp,
                    bottomStart = tokens.radius.card,
                ),
            )
            .background(Brush.verticalGradient(listOf(tokens.colors.panelTop, tokens.colors.panelBottom))),
        kicker = "CHATS",
        title = "会话",
        count = filtered.size,
        actionIcon = "＋",
        onAction = { runtime.newChat() },
        actionEnabled = !runtime.chatBusy,
        // 窄窗里列表是用户手动展开的：给一个明确的收起入口，别只靠再点细条。
        trailing = onCollapse?.let { collapse ->
            {
                Text(
                    "‹",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = collapse)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        },
    ) {
        ChromeTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索会话",
            modifier = Modifier.fillMaxWidth(),
        )
        // E-14：生成中列表行与新对话按钮会被静默禁用 —— 这里明确说一句为什么，
        // 免得用户反复点没反应；同时「新对话」按钮本身已是禁用视觉（ListSidebar）。
        if (runtime.chatBusy) {
            Spacer(Modifier.height(6.dp))
            Text(
                "正在生成：暂不能切换会话或新建（可先点「停止生成」）",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Text(
                if (query.isBlank()) "还没有对话 —— 在下面输入一句话开始" else "没有匹配的会话",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }

        val steward = filtered.firstOrNull { it.kind == SessionKind.Steward }
        val grouped = filtered.filter { it.kind != SessionKind.Steward }.groupBy { session ->
            when (chatTimeLabel(session.updatedAt)) {
                "昨天" -> "昨天"
                else -> if (isToday(session.updatedAt)) "今天" else "更早"
            }
        }
        // E-30：会话列表是用户会滚的地方，挂一条 hover 才出现的桌面滚动条。
        ScrollArea(Modifier.fillMaxSize().chatEdgeFade(), listState = listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
            if (steward != null) {
                item(key = "steward-row") {
                    SessionRow(
                        session = steward,
                        displayTitle = chatDisplayTitle(steward, customTitles[steward.id]),
                        selected = steward.id == runtime.currentChatId,
                        onOpen = { runtime.openChat(steward.id) },
                        onDelete = { pendingDelete = steward },
                        enabled = !runtime.chatBusy,
                        disabledHint = if (runtime.chatBusy) "生成中，稍后可切换" else null,
                    )
                }
                item(key = "steward-divider") {
                    Text(
                        "普通会话",
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    )
                }
            }
            for (title in listOf("今天", "昨天", "更早")) {
                val sessions = grouped[title] ?: continue
                item(key = "group-" + title) {
                    Text(
                        title,
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                }
                items(sessions, key = { it.id }) { session ->
                    SessionRow(
                        session = session,
                        displayTitle = chatDisplayTitle(session, customTitles[session.id]),
                        selected = session.id == runtime.currentChatId,
                        onOpen = { runtime.openChat(session.id) },
                        onDelete = { pendingDelete = session },
                        enabled = !runtime.chatBusy,
                        disabledHint = if (runtime.chatBusy) "生成中，稍后可切换" else null,
                    )
                }
            }
            }
        }
    }

    val victim = pendingDelete
    if (victim != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这段对话？") },
            text = {
                Text("「" + chatDisplayTitle(victim, customTitles[victim.id]) + "」的记录会从磁盘删掉，不能恢复。")
            },
            confirmButton = {
                ChromeButton(
                    label = "删除",
                    onClick = {
                        runtime.deleteChat(victim.id)
                        pendingDelete = null
                    },
                    destructive = true,
                )
            },
            dismissButton = {
                ChromeTextLink("取消", onClick = { pendingDelete = null })
            },
        )
    }
}

/**
 * 会话列表收起后的细条入口（A-02）。
 *
 * 窄窗里列表默认收着，正文先保住宽度；这根 32dp 的条是「列表还在、点一下就回来」的提示，
 * 不是装饰。有未读时右上角点一个小圆点 —— 收起来也不该把「有新消息」藏掉。
 */
@Composable
private fun ChatSidebarRail(count: Int, unread: Boolean, onOpen: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .width(32.dp)
            .fillMaxHeight()
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onOpen)
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            ChromeIconGlyph(
                ChromeIcon.Chat,
                MaterialTheme.colorScheme.onSurfaceVariant,
                Modifier.size(16.dp),
            )
            if (unread) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            count.toString(),
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun SessionRow(
    session: ChatSession,
    displayTitle: String,
    selected: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
    /** E-14：生成中禁用的原因；hover 时顶替副标题显示，别让用户对着灰行猜。 */
    disabledHint: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    val tokens = LocalTrellisTokens.current
    // E-14：禁用态要看得出来（以前只是点了没反应）；hover 时把原因直接写在行上当 tooltip。
    val dim = if (enabled) 1f else 0.55f
    val showHint = !enabled && hovered && disabledHint != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            // E-14：禁用时也要收 hover —— 否则「为什么不能点」的提示永远出不来。
            .hoverable(interaction)
            .listRowSurface(selected, hovered)
            .clickable(enabled = enabled, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListRowSelectionBar(selected)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(dim),
            )
            // E-27：时间 + 回合/条数；同名会话靠这一行区分，字色抬到 ink3 保证看得见。
            // E-14：禁用 + hover 时这一行换成「为什么不能点」，这就是行内 tooltip。
            Text(
                if (showHint) disabledHint.orEmpty() else chatSessionMetaLine(session),
                style = tokens.type.meta,
                color = tokens.colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(if (showHint) 1f else dim),
            )
        }
        // 主动消息没看的会话行标一个点（与导航「对话」的红点同源）。
        if (session.unread) {
            Box(
                Modifier.size(6.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape),
            )
            Spacer(Modifier.width(6.dp))
        }
        Box {
            if (hovered || menuOpen) {
                Box(
                    modifier = Modifier
                        .height(24.dp)
                        .width(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(enabled = enabled) { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("⋯", style = MaterialTheme.typography.labelLarge)
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("删除对话", style = MaterialTheme.typography.bodySmall) },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                )
            }
        }
        Spacer(Modifier.width(4.dp))
    }
}

// ---------------------------------------------------------------- 对话线程

/**
 * E-13：列表是否「贴底」（跟着最新内容看）。
 *
 * 判据不是「最后一项可见」就够了 —— 用户可能只露出最后一条的顶部，
 * 还没看到这条的结尾。要求最后一项已经完整露出（容差 64px，滚动惯性用）。
 * 列表为空/还没布局时按贴底处理（首次进入应该看到最新）。
 *
 * 纯函数（只读 layoutInfo），单测用假数据很难造，至少把公式钉在这里，
 * 两处调用（自动滚动、未答提醒）共用一份口径。
 */
internal fun chatListNearBottom(state: LazyListState, slopPx: Int = 64): Boolean {
    val info = state.layoutInfo
    if (info.totalItemsCount == 0) return true
    val last = info.visibleItemsInfo.lastOrNull() ?: return true
    return isNearBottom(
        lastIndex = last.index,
        totalCount = info.totalItemsCount,
        lastEndOffset = last.offset + last.size,
        viewportEndOffset = info.viewportEndOffset,
        slopPx = slopPx,
    )
}

/**
 * E-13 的纯数学部分：最后一项已经完整露出（并留 [slopPx] 容差）才算贴底。
 *
 * 抽出来是为了能直接单测 —— [LazyListState] 的 layoutInfo 只有在组合里才有值。
 */
internal fun isNearBottom(
    lastIndex: Int,
    totalCount: Int,
    lastEndOffset: Int,
    viewportEndOffset: Int,
    slopPx: Int = 64,
): Boolean {
    if (totalCount <= 0) return true
    if (lastIndex < totalCount - 1) return false
    return lastEndOffset <= viewportEndOffset + slopPx
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ChatConversation(
    runtime: AppRuntime,
    focus: FocusRequester,
    planLine: ChatLine?,
    onOpenPlan: () -> Unit,
    note: String?,
    customTitles: Map<String, String>,
    onRenameChat: (String, String?) -> Unit,
    onInputFocusChanged: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    // E-33：草稿按会话保存（内存即可）：切走到别的会话再回来，输入框里的话还在。
    // key 用会话 id；还没落盘的新对话用固定 key，发第一句后会换到新 id（草稿随即清空）。
    val draftKey = runtime.currentChatId ?: NEW_CHAT_DRAFT_KEY
    val drafts = remember { mutableStateMapOf<String, String>() }
    var input by remember(draftKey) { mutableStateOf(drafts[draftKey].orEmpty()) }
    // E-33：↑/↓ 召回发送历史（每个会话各自 ≥10 条；null = 没在翻历史）。
    val promptHistories = remember { mutableStateMapOf<String, List<String>>() }
    var historyIndex by remember(draftKey) { mutableStateOf<Int?>(null) }
    var draftBeforeBrowse by remember(draftKey) { mutableStateOf("") }
    var localNote by remember(runtime.currentChatId) { mutableStateOf<String?>(null) }
    // 过程行的「手风琴」：整个对话里同一时刻只展开一条详情。
    // 状态提到这里而不是每轮各存一份 —— 上一轮展开着的，点下一轮的过程行时要自己收回去。
    var openStepId by remember(runtime.currentChatId) { mutableStateOf<Long?>(null) }
    // E-21：页头点名字/「重命名」进入改名对话框；null = 没开。
    var renameTarget by remember(runtime.currentChatId) { mutableStateOf<ChatSession?>(null) }
    val tokens = LocalTrellisTokens.current

    // E-24：提问卡随行落盘，答完/过期会改那一行的状态，必须让 blocks 跟着重算；
    // chatAsk 变化（还原/答完/过期）是一个够用的重算信号。
    val blocks = remember(runtime.chat.size, runtime.chat.lastOrNull()?.text?.length, runtime.chatAsk) {
        blocksOf(runtime.chat)
    }
    // E-26：按天插日期分隔行（今天/昨天/MM-dd），跨天历史不再全像今天。
    val timeline = remember(blocks) { chatTimeline(blocks) }
    // E-12（R3 审查 P1-3）：切回对话页看到这段会话时清未读。
    // 以前只有 openChat() 清未读，用户从导航直接切回对话页会留下一颗永不消的红点。
    LaunchedEffect(runtime.currentChatId, runtime.currentTab, runtime.windowFocusedNow) {
        val id = runtime.currentChatId ?: return@LaunchedEffect
        if (runtime.isChatVisible(id)) runtime.markChatRead(id)
    }
    // 管家会话里的主动消息没有用户那一句，但渲染与会话完全一致（回合头换成「管家」）。
    val currentSession = runtime.currentChatId?.let { id ->
        runtime.chatSessions.firstOrNull { it.id == id }
    }
    val stewardSession = currentSession?.kind == SessionKind.Steward
    val scope = rememberCoroutineScope()

    // E-13：自动滚动只在「用户原本贴底」时发生。
    // 以前每个 token 都 animateScrollToItem 到底：用户往上翻历史时会被硬拽回来。
    // 现在用单独的 followNewest 表示「跟读」：
    // - 只有**用户动作**（上滚、滚动条、点「回到最新」、自己发消息）会改它；
    // - 程序自己的滚动不改它 —— 否则动画滚到一半被判成「不在底部」，effect 被取消，
    //   内容再长一点就永久停止跟读（R3 审查 P1-4 的自取消回路）。
    // 用 instant scrollToItem 而不是 animate：既避免动画中途的中间态，也让跟读更跟手。
    val nearBottom by remember(runtime.currentChatId) {
        derivedStateOf { chatListNearBottom(listState) }
    }
    var followNewest by remember(runtime.currentChatId) { mutableStateOf(true) }
    LaunchedEffect(runtime.chat.size, runtime.chat.lastOrNull()?.text?.length, timeline.size) {
        if (timeline.isNotEmpty() && followNewest) listState.scrollToItem(timeline.lastIndex)
    }

    // 从插件页带过来的草稿：落地就把那句话填进输入框并聚焦，用户补完后半句即可。
    LaunchedEffect(runtime.pendingChatPrompt) {
        val draft = runtime.pendingChatPrompt ?: return@LaunchedEffect
        input = draft
        // E-33：外部带进来的草稿也要进这一段的草稿槽，切走再回来还在。
        drafts[draftKey] = draft
        historyIndex = null
        runtime.takePendingChatPrompt()
        runCatching { focus.requestFocus() }
    }

    /** E-33：写输入框时同步进当前会话的草稿槽。 */
    fun updateInput(value: String) {
        input = value
        drafts[draftKey] = value
    }

    /**
     * E-33：翻发送历史（↑ 往前 / ↓ 往回）。
     *
     * 一开始只在输入框为空时进入历史（非空时 ↑ 留给光标），进入之后 ↑/↓ 直接翻；
     * 翻回最新一条再 ↓ 就恢复「进历史前打了一半的草稿」。每个会话各自一份，至少 20 条。
     */
    fun browseHistory(up: Boolean) {
        val history = promptHistories[draftKey].orEmpty()
        if (history.isEmpty()) return
        if (up) {
            val index = when (val current = historyIndex) {
                null -> {
                    if (input.isNotBlank()) return
                    draftBeforeBrowse = input
                    history.lastIndex
                }
                else -> (current - 1).coerceAtLeast(0)
            }
            historyIndex = index
            updateInput(history[index])
        } else {
            val current = historyIndex ?: return
            if (current >= history.lastIndex) {
                historyIndex = null
                updateInput(draftBeforeBrowse)
            } else {
                historyIndex = current + 1
                updateInput(history[current + 1])
            }
        }
    }

    /** E-33：发出去的句子进历史栈（连续重复只留一条，最多 20 条，够 ↑/↓ 翻 ≥10 条）。 */
    fun rememberPrompt(text: String) {
        val history = promptHistories[draftKey].orEmpty()
        if (history.lastOrNull() != text) {
            promptHistories[draftKey] = (history + text).takeLast(PROMPT_HISTORY_LIMIT)
        }
        historyIndex = null
    }

    Box(modifier) {
        BoxWithConstraints(
            modifier = Modifier.widthIn(max = MaxConversationWidth).fillMaxHeight().align(Alignment.TopCenter),
        ) {
            // 用户消息按列宽的比例收窄，agent 消息占满整列（见下面的条宽计算）。
            val userBubbleMax = maxWidth * 0.62f
            // 过程区滑动窗口的高度上限：长过程只在自己的块里滚，不把整页顶穿。
            val processPanelMax = processPanelMaxHeight(maxHeight)
            Column(Modifier.fillMaxSize()) {
            if (runtime.chat.isEmpty()) {
                // E-33：示例句也写进当前会话的草稿槽（切走再回来还在）。
                EmptyConversation(onPick = { example -> updateInput(example) }, modifier = Modifier.weight(1f))
            } else {
                // E-13：包裹一层 Box，好在「用户离开底部」时浮出「回到最新」按钮。
                // 滚轮/触控板向上滚是用户动作，直接停掉跟读（拖拽/滚动条另有入口）。
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Scroll) {
                                        val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                        if (dy > 0f) followNewest = false
                                    }
                                }
                            }
                        },
                ) {
                    // E-30：对话区是主要滚动区，挂 hover 才出现的桌面滚动条。
                    ScrollArea(Modifier.fillMaxSize(), listState = listState) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        // 正文不能贴到卡片边界上（C19）：左右各留 24dp 呼吸位，
                        // 首行再往下压一点，标题不会顶在卡片的圆角上。
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // E-26：块之间按天插一条日期分隔行（今天/昨天/MM-dd）。
                        // 键里带上序号：历史会话文件里可能有重复的行 id（旧版本重启后计数器重置），
                        // 只按 id 做 key 会在 LazyColumn 里撞键崩溃。
                        itemsIndexed(
                            timeline,
                            key = { index, item ->
                                when (item) {
                                    is ChatTimelineItem.Day -> "d-" + index + "-" + item.key
                                    is ChatTimelineItem.Entry -> blockKey(index, item.block)
                                }
                            },
                        ) { _, item ->
                            when (item) {
                                is ChatTimelineItem.Day -> DayDivider(item.label)
                                is ChatTimelineItem.Entry -> when (val block = item.block) {
                                    is ChatBlock.User -> UserBubble(block.line, userBubbleMax)
                                    is ChatBlock.Receipt -> ReceiptRow(
                                        line = block.line,
                                        onOpenPlan = { runtime.currentTab = TAB_PLAN },
                                    )
                                    is ChatBlock.Round -> RoundView(
                                        runtime = runtime,
                                        round = block,
                                        isLast = block === blocks.lastOrNull(),
                                        stewardSession = stewardSession,
                                        userBubbleMax = userBubbleMax,
                                        processPanelMax = processPanelMax,
                                        openStepId = openStepId,
                                        onToggleStep = { id ->
                                            openStepId = if (openStepId == id) null else id
                                        },
                                        // E-24：提问卡跟着这一轮的行落盘，读行上的状态决定还能不能答。
                                        onPickChoice = { runtime.applyChoice(it) },
                                        onOpenPlan = onOpenPlan,
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(4.dp)) }
                    }
                    }
                    // E-13：离开底部才出现；点一下回到底部并恢复「跟读」。
                    if (!nearBottom && timeline.isNotEmpty()) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp),
                        ) {
                            ChromeButton(
                                label = "回到最新",
                                onClick = {
                                    followNewest = true
                                    scope.launch { listState.scrollToItem(timeline.lastIndex) }
                                },
                            )
                        }
                    }
                }
            }

            // 右栏关掉时清单换成贴输入框的常驻条：常驻，不是消失。
            if (planLine != null && planLine.plan.isNotEmpty()) {
                PlanDock(
                    line = planLine,
                    running = runtime.chatBusy,
                    onOpen = onOpenPlan,
                    onStop = { runtime.stopChat() },
                    // E-32：常驻条也标出属于哪一轮/哪份计划。
                    caption = planPanelCaption(runtime.chat, planLine, runtime.planTitle),
                )
            }

            // 提问卡本体在这一轮的回复里（结论之后）；这里只留一行提醒：
            // E-18：卡片在视口里就不重复提醒（否则同一件事屏幕上出现两次）。
            // 用「是否贴底」判断卡片是否可见：贴底时最后一块（含卡）就在眼前；
            // 用户上翻离开底部、或卡片被滚到视口外时才给这行「去看」入口。
            runtime.chatAsk?.takeIf { !runtime.chatBusy && !nearBottom }?.let { ask ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            followNewest = true
                            scope.launch { listState.scrollToItem(timeline.lastIndex) }
                        }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "↑ 还有一问没答：" + ask.question,
                        style = tokens.type.meta,
                        color = tokens.colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("去看", style = tokens.type.meta, color = tokens.colors.accent)
                }
            }

            val shownNote = localNote ?: note
            shownNote?.let { message ->
                Text(
                    message,
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // E-11：没配模型时不再整条移除输入条 —— 保留输入框，上面加一张引导卡
            // （一句人话 + 「去设置导入模型」；等宽 JSON 教程折叠进「技术细节」）。
            // 用户可以先写下来，配好再发；发送时也在原处提示，不把字清掉。
            val configured = runtime.llmConfigured()

            if (!configured) {
                LlmSetupCard(
                    hint = runtime.llmSetupHint(),
                    onOpenSettings = { runtime.currentTab = TAB_SETTINGS },
                )
                Spacer(Modifier.height(8.dp))
            }

            InputBar(
                runtime = runtime,
                focus = focus,
                configured = configured,
                input = input,
                onInput = { value -> updateInput(value) },
                onFocusChanged = onInputFocusChanged,
                onSend = {
                    val text = input.trim()
                    if (text.isEmpty()) return@InputBar
                    if (!configured) {
                        localNote = "还没配置模型：先点上面「去设置导入模型」，配好再发这句"
                    } else if (runtime.chatBusy) {
                        localNote = "还在跑，等这一轮结束再发"
                    } else {
                        updateInput("")
                        rememberPrompt(text)
                        localNote = null
                        // 自己发消息 = 想看新回合：重新跟读（R3 审查 P1-4 提到的旧行为）。
                        followNewest = true
                        runtime.ask(text)
                    }
                },
                onHistoryUp = { browseHistory(up = true) },
                onHistoryDown = { browseHistory(up = false) },
            )
            // 输入条不贴卡片下边界：和上方内容留同一档呼吸。
            Spacer(Modifier.height(16.dp))
            }
        }
    }

    // E-21：改名对话框。留空 = 恢复「第一句发言」默认标题。
    val target = renameTarget
    if (target != null) {
        var draft by remember(target.id) {
            mutableStateOf(chatDisplayTitle(target, customTitles[target.id]))
        }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名会话") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChromeTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = "会话名",
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text(
                        "留空恢复默认：用这段对话的第一句发言当标题。",
                        style = tokens.type.meta,
                        color = tokens.colors.ink3,
                    )
                }
            },
            confirmButton = {
                ChromeButton(
                    label = "保存",
                    onClick = {
                        onRenameChat(target.id, draft)
                        renameTarget = null
                    },
                )
            },
            dismissButton = {
                ChromeTextLink("取消", onClick = { renameTarget = null })
            },
        )
    }
}

// ---------------------------------------------------------------- 空态与气泡

private val EMPTY_EXAMPLES = listOf(
    // F-33：三条示例都要落在「学习主线」上（排计划 / 补欠账 / 整理笔记），
    // 不再给「做张卡」「看插件」这类偏工具维护的句子 —— 首启看到的第一屏要说明
    // 这个应用是拿来学东西的，不是拿来调界面的。
    "我想学计算机网络，帮我排个计划",
    "这周欠了几天，帮我重排一下",
    "看看今天该学什么",
)

/**
 * 对话列页头（E-21）：左边位置标记「对话」，右边当前会话名。
 *
 * 以前对话列没有标题：切到别的会话后界面上没有任何地方写着「现在在哪一段」，
 * 同名会话（标题都取第一句用户发言）在左栏也只能靠时间猜。
 * 名字点一下就能改，旁边再给一个明确的「重命名」链接，避免用户不知道名字可点；
 * 刚开新对话、还没落盘时显示「新对话」，不提供改名。
 */
@Composable
private fun ConversationHeader(name: String, onRename: (() -> Unit)?) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("对话", style = tokens.type.meta, color = tokens.colors.ink3)
            Spacer(Modifier.width(10.dp))
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(
                        if (onRename != null) {
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onRename)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        } else {
                            Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        },
                    ),
            )
            Spacer(Modifier.weight(1f))
            if (onRename != null) {
                ChromeTextLink(label = "重命名", onClick = onRename)
            }
        }
    }
}

/**
 * 这一轮的提问卡：问题在上、编号选项在下，点了就等于回它一句。
 *
 * 只有模型主动要问（`ask_choices`）时才会出现。以前它只是输入框上方一排没有题干的选项，
 * 用户不知道自己点的是哪个问题的答案；现在问题和选项一起排在回复里（结论之后），
 * 成了这一轮对话的一部分（E-24 起随这一行落盘：切会话/重启都能还原，答完标记）。
 *
 * 做成编号列表而不是一行一个箭头：选项经常是一整句话（「把第二章拆成两周」），
 * 每项占满一行才能读完整；序号让用户可以用键盘/口头直接指代，也比箭头更像「做决定」的界面。
 * E-23：序号同时是**键盘提示**——输入框没有焦点时按 1–6 直接选中；选项多时给出滚动提示。
 * 没有「不用」：不选就停在这一问上，用户随时可以不理它去说别的。
 */
@Composable
private fun AskCard(
    ask: ChatAsk,
    onPick: (ChatChoice) -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(10.dp)
    val optionsScroll = rememberScrollState()
    val shortcutHint = askShortcutHint(ask.options.size)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            // 不描边：卡片比对话底亮一档，边界靠明暗（拒绝一切线）。
            .background(tokens.colors.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("问题", style = tokens.type.meta, color = tokens.colors.ink3)
                Spacer(Modifier.weight(1f))
                // E-23：编号不只是装饰 —— 告诉用户键盘能直接选。
                if (shortcutHint != null) {
                    Text(shortcutHint, style = tokens.type.meta, color = tokens.colors.ink3)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                ask.question,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // 最多 6 条、每条一整句话：限高 + 滚动，别把结论和输入条挤出窗口。
        // E-30：选项卡是限高滚动区，挂 hover 滚动条（否则用户不知道下面还有选项）。
        ScrollArea(Modifier.fillMaxWidth(), scrollState = optionsScroll) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 264.dp)
                    .verticalScroll(optionsScroll),
            ) {
                ask.options.forEachIndexed { index, choice ->
                    ChoiceOptionRow(index = index, choice = choice, tokens = tokens, onClick = { onPick(choice) })
                }
            }
        }
        // E-23：选项超出限高时给一句可见的滚动提示（滚动条只在 hover 时露出来）。
        if (optionsScroll.maxValue > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                ChatCopy.scrollOptions,
                style = tokens.type.meta,
                color = tokens.colors.ink3,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** E-23：数字键直选提示；选项超过 6 个（不会发生，`offerChoices` 截到 6）时返回 null。 */
internal fun askShortcutHint(optionCount: Int): String? =
    if (optionCount in 1..6) "数字键 1–" + optionCount + " 直选" else null

/** E-24：历史里那一问的回答状态，用一行低调说明（不重复整张卡）。 */
@Composable
private fun AskNote(text: String) {
    val tokens = LocalTrellisTokens.current
    Text(
        text,
        style = tokens.type.meta,
        color = tokens.colors.ink3,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 编号选项的一行：序号 + 整行可选中的文字；hover 时整行染一层浅强调色。 */
@Composable
private fun ChoiceOptionRow(
    index: Int,
    choice: ChatChoice,
    tokens: TrellisTokens,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val background by animateColorAsState(
        if (hovered) tokens.colors.accentSoft.copy(alpha = 0.8f) else Color.Transparent,
        label = "choice-hover",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .background(background)
            .alpha(if (pressed) 0.72f else 1f)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            "${index + 1}.",
            style = tokens.type.control,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = tokens.colors.accent,
            modifier = Modifier.width(28.dp),
        )
        Text(
            choice.label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EmptyConversation(onPick: (String) -> Unit, modifier: Modifier) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "还没有对话",
            style = tokens.type.meta,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text("先说你要什么，再让它动手", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "它也可以被问「现在装了什么」，或者被要求改布局、改样式。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        for (example in EMPTY_EXAMPLES) {
            Row(
                modifier = Modifier
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(tokens.radius.control))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .clickable { onPick(example) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(example, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun UserBubble(line: ChatLine, maxWidth: Dp = 560.dp) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    // 对话区是二级背景，用户气泡是**纯白**的重点组件——层级靠明暗，不靠描边。
                    // 圆角也统一成卡片那一档（原来 10/10/3/10 四个角各写各的）。
                    .clip(RoundedCornerShape(tokens.radius.card))
                    .background(tokens.colors.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    "你 · " + clockLabel(line.atMs),
                    style = tokens.type.meta,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
                Text(line.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
        MessageCopyButton(line.text, alignEnd = true)
    }
}

/**
 * 系统回执行（E-03）：采纳/自动采纳之后「刚才动了什么」。
 *
 * 以前这类结果只写进一条 ChatRole.Status，而 Status 行只在失败时被渲染 ——
 * 于是卡片上永远只剩「已采纳」，「挪了几条、几条没成」谁也看不到。
 * 现在回执单独成行：前面一个破折号（和宿主记的原文「—— …」对齐），
 * 后面是事实摘要，成功失败都照实说。**计划类**回执末尾给「去计划页看」入口
 * （见 [ChatLine.receiptPlanLink]）；练习失败之类的回执跟计划页无关，不挂链接。
 */
@Composable
private fun ReceiptRow(line: ChatLine, onOpenPlan: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "——",
            style = tokens.type.meta,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            line.text.removePrefix("—— ").removePrefix("——"),
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false),
        )
        // 只有计划类回执才给跳转：练习失败之类的回执跟计划页无关，硬挂链接会把人带错地方。
        if (line.receiptPlanLink) {
            Spacer(Modifier.width(10.dp))
            ChromeTextLink(label = "去计划页看", onClick = onOpenPlan)
        }
    }
}

/**
 * E-09：线程入口上那句状态（单一真源）。
 *
 * 以前只看「所有步骤都收尾了」就写「已完成」：一步失败、一步跳过也算收尾，
 * 于是失败的计划在线程入口写「已完成」。这里按真实步骤状态分四档：
 * 有失败 → 有失败步骤；有人在等确认 → 等待确认；全部收尾 → 已完成；其余进行中。
 */
internal fun planThreadStatusText(plan: List<PlanStep>): String {
    val failed = plan.any { it.state == PlanStepState.Failed }
    if (failed) return "执行计划 · 有失败步骤"
    if (plan.any { it.state == PlanStepState.Awaiting }) return "执行计划 · 等待确认"
    val settled = plan.count {
        it.state == PlanStepState.Done || it.state == PlanStepState.Failed || it.state == PlanStepState.Skipped
    }
    return if (settled == plan.size) "执行计划 · 已完成" else "执行计划 · 进行中"
}

/**
 * 线程里的清单入口：一行、可点，点开右栏。
 *
 * 不在这里重复渲染整张清单——活清单在右栏，用户滚到哪儿都看得见；
 * 线程里每轮都摊开一张，翻历史时会占掉大半屏，还得跟右栏重复。
 */
@Composable
private fun PlanThreadLink(line: ChatLine, running: Boolean, onOpen: () -> Unit) {
    val plan = line.plan
    val settled = plan.count {
        it.state == PlanStepState.Done || it.state == PlanStepState.Failed || it.state == PlanStepState.Skipped
    }
    val failed = plan.any { it.state == PlanStepState.Failed }
    val awaiting = plan.any { it.state == PlanStepState.Awaiting }
    val active = plan.firstOrNull { it.state == PlanStepState.Running }?.text
        ?: plan.firstOrNull { it.state == PlanStepState.Awaiting }?.text
    val scheme = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    val tokens = LocalTrellisTokens.current
    val tone = when {
        failed -> scheme.error
        settled == plan.size -> extra.accentText
        awaiting -> extra.warning
        running -> RunningAmber
        else -> scheme.onSurfaceVariant
    }

    // 单行状态条：它是功能入口，所以要有自己的载体——白色胶囊。
    Row(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(tokens.colors.surface)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // E-09：状态词按真实状态渲染 —— 有失败步骤就不能写「已完成」。
            planThreadStatusText(plan),
            style = tokens.type.meta,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.6.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "$settled/${plan.size}",
            style = tokens.type.meta,
            fontFamily = FontFamily.Monospace,
            color = tone,
        )
        if (settled < plan.size && active != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                active,
                style = tokens.type.meta,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text("›", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun RoundView(
    runtime: AppRuntime,
    round: ChatBlock.Round,
    isLast: Boolean,
    stewardSession: Boolean,
    userBubbleMax: Dp,
    processPanelMax: Dp,
    openStepId: Long?,
    onToggleStep: (Long) -> Unit,
    onPickChoice: (ChatChoice) -> Unit = {},
    onOpenPlan: () -> Unit = {},
) {
    val key = round.keyId
    val steps = round.steps
    val running = isLast && runtime.chatBusy
    // E-01：成败读宿主在写这行时记下的枚举（TurnState），不再对中文句子做 contains 匹配。
    // 用户点「停止生成」= Cancelled：不是失败，不弹红色失败块、也不追问「为什么」。
    val cancelled = round.status?.turnState == TurnState.Cancelled
    val failed = round.status?.turnState == TurnState.Failed
    // E-09：清单里有人在等用户点头（PlanStepState.Awaiting）时，回合头不能写「完成」。
    val awaiting = round.plan?.plan?.any { it.state == PlanStepState.Awaiting } == true
    // E-16：管家的主动消息没有用户发言、没有步骤、也没有回合界标 —— 它不是「一轮执行」，
    // 不该在头上写「完成」、尾上写「0 步」。这种回合只渲染发言/建议卡。
    val proactiveMessage = round.user == null && round.status == null &&
        round.plan == null && steps.isEmpty()
    val undone = runtime.roundIsUndone(key)
    val diff = remember(
        runtime.chatSessions.size,
        round.status?.id,
        runtime.chatBusy,
        runtime.cardLayout,
        runtime.uiPrefs,
        runtime.pluginCardStyles,
    ) { runtime.diffForRound(key) }
    // E-02：撤销按钮只在「这一轮记录的键当前仍等于该轮终态」时出现；
    // 用户之后自己改过界面时，宁可不显示按钮，也不把他的改动一起回滚。
    val canUndo = runtime.hasRoundActions(key)
    val undoHint = if (canUndo) null else runtime.roundUndoHint(key)

    // 整组的开合：**默认折叠**，只留回合头一行（运行中也不自动铺开，点折角才展开）。
    // 失败的原因由下面的 FailureBlock 说清楚，过程行不该替它抢版面。
    var processOpen by remember(key) { mutableStateOf(false) }
    var diffOpen by remember(key) { mutableStateOf(false) }
    var note by remember(key) { mutableStateOf<String?>(null) }
    // 只有最后一轮常驻「撤销 / 看差异 / 复制」；旧轮次鼠标移上去才露出来，
    // 免得整页对话每轮尾巴上都挂三行链接。
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()

    val tokens = LocalTrellisTokens.current
    val dotColor = when {
        running -> RunningAmber
        failed -> MaterialTheme.colorScheme.error
        // 已停止是中性事实：弱化正常色，不借红色表达「出事了」。
        cancelled -> LocalExtraColors.current.data.copy(alpha = 0.55f)
        // 等待用户确认：用提醒色，和「完成了」区分开（真实状态，不是文案猜的）。
        awaiting -> LocalExtraColors.current.warning
        else -> LocalExtraColors.current.data
    }

    Column(Modifier.alpha(if (undone) 0.55f else 1f).hoverable(hoverSource)) {
        round.user?.let { user ->
            UserBubble(user, userBubbleMax)
            Spacer(Modifier.height(10.dp))
        }

        // 线程里只留一行入口：活的清单在右栏，这里不重复渲染（结束后折叠成摘要）。
        round.plan?.let { planLine ->
            if (planLine.plan.isNotEmpty()) {
                PlanThreadLink(planLine, running = running, onOpen = onOpenPlan)
                Spacer(Modifier.height(10.dp))
            }
        }

        // 清单没结清但这一轮已经不在跑：只能是被打断/崩溃恢复，说「完成」是撒谎。
        val planUnfinished = round.plan?.plan?.any {
            it.state == PlanStepState.Running || it.state == PlanStepState.Pending
        } == true

        // 回合头：谁在说 + 状态 + 过程摘要；有过程时整行就是过程的收起/展开把手（状态后面的折角）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .then(
                    if (steps.isNotEmpty()) {
                        Modifier
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { processOpen = !processOpen }
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(6.dp).height(6.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(6.dp))
            Text(
                if (stewardSession) "管家" else "Trellis",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
            // E-16：主动消息不写回合状态摘要（没有「完成 / 0 步」这种假执行信息）。
            if (!proactiveMessage) {
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        running -> "运行中"
                        cancelled -> "已停止"
                        // E-09：等用户拍板时写「等待确认」，不写「完成」。
                        // 必须排在「中断」前面：流程停在确认时，后面几段还是 Pending，
                        // 不能因此把它误判成「被打断」。
                        awaiting -> "等待确认"
                        planUnfinished -> "中断"
                        failed -> "没做成"
                        else -> "完成"
                    },
                    style = tokens.type.meta,
                    fontFamily = FontFamily.Monospace,
                    color = dotColor,
                )
            }
            // E-17：折叠态就给最小摘要「N 步 · M 个失败」；有失败时整段用 danger 色，
            // 不展开也能看出这一轮是过程里砸了，还是只是话说完了。
            // E-15：回合头不再重复耗时 —— 时间/步数/耗时只在回合尾部那一行出现一次。
            if (steps.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    processFoldSummary(steps),
                    style = tokens.type.meta,
                    fontFamily = FontFamily.Monospace,
                    color = if (processFailureCount(steps) > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        LocalTrellisTokens.current.colors.ink3
                    },
                )
            }
            // 折角紧跟状态字：它就是这一行的折叠把手，放行尾会远到看不见。
            // 收着时是「▾」，点一下整组铺开变「▴」。
            if (steps.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    if (processOpen) "▴" else "▾",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
            Spacer(Modifier.weight(1f))
            if (running) {
                CircularProgressIndicator(Modifier.height(11.dp).width(11.dp), strokeWidth = 1.6.dp)
                Spacer(Modifier.width(8.dp))
                ChromeTextLink(ChatCopy.stop, onClick = { runtime.stopChat() })
            }
        }

        if (steps.isNotEmpty() && processOpen) {
            Spacer(Modifier.height(4.dp))
            ProcessRows(
                steps = steps,
                running = running,
                openStepId = openStepId,
                maxHeight = processPanelMax,
                onToggle = onToggleStep,
                // E-28：工具详情里的参数/结果可以一键复制（长内容另有展开/收起）。
                onCopy = { runtime.copyToClipboard(it) },
            )
        }

        Spacer(Modifier.height(8.dp))
        val conclusion = round.reply?.text.orEmpty()
        // E-31：正文渲染前剥一次协议壳；复制用**同一份**剥壳文本（以前复制的是原始壳）。
        val shownConclusion = remember(conclusion) { copyTextOf(conclusion) }
        if (conclusion.isBlank() && running) {
            Text(
                "…",
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 27.6.sp),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            // agent 的答复天然是 Markdown（小标题/清单/代码块）：按块渲染，
            // 不再把 ** 和 - 原样丢给用户看。
            //
            // 历史里可能还留着旧版本存下的协议壳（修复前模型吐的 DSML 方言被原样
            // 当正文存进了盘），这里再剥一遍：存下来的文本改不了，但可以不给人看。
            MarkdownText(
                shownConclusion,
                modifier = Modifier.fillMaxWidth(),
                bodyStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 27.6.sp),
            )
        }

        if (shownConclusion.isNotBlank()) {
            MessageCopyButton(shownConclusion)
        }

        // 计划文档链接：计划工作流每段结束都会带回一个文档 id，点一下直接跳知识库对应文件。
        // 不塞进正文 markdown：链接要能点，正文渲染只负责「好看」，点击交给宿主。
        val docLinkId = round.reply?.docLinkId.orEmpty()
        if (docLinkId.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            ChromeTextLink(
                round.reply?.docLinkLabel?.takeIf { it.isNotBlank() } ?: "打开计划文档",
                onClick = { runtime.openPlanDocs(docLinkId, round.reply?.docLinkWeek?.takeIf { it.isNotBlank() }) },
            )
        }

        // E-24：提问卡跟着这一轮的行（`ChatLine.ask` + `askState`）渲染：
        // - 只有「最后一轮 + 未答 + 收尾后」才是可点的当前提问；
        // - 答过的行在历史里留一句「已回答：…」，不会重启后又弹一张已答的卡；
        // - 没答就翻篇的显示「已跳过」。
        round.reply?.ask?.let { ask ->
            val askState = round.reply.askState
            Spacer(Modifier.height(10.dp))
            when {
                askState == AskState.Answered -> AskNote(ChatCopy.answered(round.reply.askAnswer))
                askState == AskState.Expired -> AskNote(ChatCopy.askExpired)
                // Open 但已经不是最后一轮：错过的那一问只作历史记录，不给点。
                !isLast -> AskNote(ChatCopy.askPast)
                // 这一轮还在跑（工具循环/流式）：先别显示可点的卡，点下去会被 ask() 门闩挡掉。
                running -> Unit
                else -> AskCard(ask = ask, onPick = onPickChoice)
            }
        }

        round.reply?.proposal?.let { proposal ->
            Spacer(Modifier.height(10.dp))
            StewardProposalCard(runtime, round.reply, proposal)
        }

        round.reply?.practiceProposal?.let { practice ->
            Spacer(Modifier.height(10.dp))
            PracticeProposalCard(runtime, round.reply, practice)
        }

        val meta = metaLabel(round)
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                meta,
                style = tokens.type.meta,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }

        if (failed) {
            Spacer(Modifier.height(8.dp))
            FailureBlock(
                round = round,
                diff = diff,
                undone = undone,
                // E-06：失败块直接给真原因；「查看过程」把默认折叠的过程展开到失败那一步。
                onShowProcess = if (steps.isNotEmpty()) {
                    {
                        processOpen = true
                        roundFailureStepLine(round)?.let { error ->
                            if (openStepId != error.id) onToggleStep(error.id)
                        }
                    }
                } else {
                    null
                },
                // E-07：失败后给「重试」。只对最近一轮开：旧轮次重试会重跑用户最后那句话，语义不对。
                // E-07：重试轮本身没有新的 User 行（echoUser=false），所以不能只按 user != null 判；
                // 否则「重试再失败」后两个失败块都不给重试，用户被卡死（R3 审查 P1-2）。
                onRetry = if (isLast && (round.user != null || runtime.lastRoundWasRetry)) {
                    ({ runtime.retryLastRound() })
                } else {
                    null
                },
            )
        }

        if (undone) {
            Spacer(Modifier.height(6.dp))
            Text(
                "已撤销这次改动",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (!running && (isLast || hovered || diffOpen)) {
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 不能安全撤销时不画「撤销」按钮 —— 用户之后自己改过界面，回滚会把它一起带走。
                if (canUndo) {
                    ChromeTextLink(
                        label = "撤销这次改动",
                        onClick = { note = runtime.undoRound(key) },
                    )
                }
                ChromeTextLink(
                    label = "看差异",
                    onClick = { diffOpen = !diffOpen },
                    enabled = diff.isNotEmpty(),
                )
                ChromeTextLink(
                    label = "复制",
                    onClick = {
                        // E-31：复制的是剥壳后的正文（和屏幕上显示的是同一份），
                        // 并照实回报结果 —— 空内容不能假装「已复制」。
                        note = if (runtime.copyToClipboard(shownConclusion)) {
                            ChatCopy.copied
                        } else {
                            ChatCopy.nothingToCopy
                        }
                    },
                )
                if (!canUndo && undoHint != null) {
                    Text(
                        undoHint,
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }

        note?.let {
            Text(
                it,
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (diffOpen) {
            Spacer(Modifier.height(6.dp))
            val diffScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("这一轮改了什么", style = tokens.type.meta)
                if (diff.isEmpty()) {
                    Text(
                        "没有改动宿主状态（没有改布局、偏好或卡片样式）。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    // E-30：差异面板也是用户会滚的限高区，挂 hover 滚动条。
                    ScrollArea(Modifier.fillMaxWidth(), scrollState = diffScroll) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(diffScroll),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (line in diff) {
                                Text(
                                    line,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 过程行折叠成一行时的样子：只有标签，正文点开才看。
 *
 * 折叠态不做预览摘要（用户定过：「不做摘要，工具只显示使用工具名称即可」）：
 * 思考就写「思考」，工具只写工具名，判断/结果只有标签。
 */
internal data class ProcessRowView(
    /** 折叠行上的字：思考 / 判断 / 结果 / 工具名 / 原文。 */
    val label: String,
    /** 点开后显示的正文；null 表示这条没有可展开的内容。 */
    val detail: String?,
)

/** 思考行的标签；该行还在流式生成时显示「思考中」。 */
internal const val ThinkingLabel = "思考"
private const val ThinkingActiveLabel = "思考中"

/**
 * 把一条过程文本压成折叠行（纯函数，单测在 ProcessTraceFormatTest）。
 *
 * - 「思考：…」→「思考」，正文进 detail；「判断：…」→「判断」；「　→ …」→「结果」；
 * - 「第 N 步：tool_name」→ 只写工具名（参数/结果在 ChatLine.tool 里，点开看详情）；
 * - 其它（进度行、出错原因）→ 原文当标签。
 *
 * 旧会话存过「它说完了」的收尾行：成功的那条返回 null（不显示），
 * 「…，但 X」保留补做原因。
 *
 * 宿主纠正模型的内部返工（「格式不对…让它重说」「想调不存在的工具」）也不显示：
 * 新会话把这类记录收进工具详情（`ChatToolTrace.notes`），旧会话已经落成独立行，
 * 这里一并滤掉，免得老对话一翻又是一屏看不懂的话。
 */
internal fun processRowView(text: String): ProcessRowView? {
    val raw = text.trim()
    if (raw.isEmpty()) return null
    if (raw.contains("格式不对（") && raw.contains("重说")) return null
    if (raw.contains("调不存在的工具")) return null
    if (raw.contains("它说完了")) {
        val but = "它说完了，但 "
        if (!raw.contains(but)) return null
        return ProcessRowView("还要补", raw.substringAfter(but).trim().ifBlank { null })
    }
    val tool = Regex("^第 \\d+ 步：(.+)$").find(raw)?.groupValues?.get(1)?.trim()
    if (!tool.isNullOrEmpty()) return ProcessRowView(tool, null)
    fun row(label: String, body: String): ProcessRowView =
        ProcessRowView(label, body.trim().ifBlank { null })
    return when {
        raw.startsWith("思考：") -> row(ThinkingLabel, raw.removePrefix("思考："))
        raw.startsWith("判断：") -> row("判断", raw.removePrefix("判断："))
        raw.startsWith("→") -> row("结果", raw.removePrefix("→"))
        else -> ProcessRowView(raw, raw)
    }
}

/**
 * 过程折叠头的失败条数（E-17）：工具报错，或宿主的「出错了：…」文本行。
 * 只算真的会显示出来的失败，不把「跳过」「还要补」误算成失败。
 */
internal fun processFailureCount(steps: List<ChatLine>): Int = steps.count { line ->
    line.tool?.isError == true ||
        (line.tool == null && line.text.trim().startsWith("出错了"))
}

/**
 * 这一轮真正渲染成过程行的条数：旧会话里「它说完了」这类成功收尾行不显示，
 * 不能算进步数，否则折叠头/元信息的步数和展开后的行数对不上（E-15 / E-17 同一口径）。
 */
internal fun visibleProcessStepCount(steps: List<ChatLine>): Int =
    steps.count { line -> line.tool != null || processRowView(line.text) != null }

/**
 * 过程折叠头的最小摘要（E-17）：「N 步 · M 个失败」。
 */
internal fun processFoldSummary(steps: List<ChatLine>): String {
    // 没有失败时不要写「0 个失败」——那是把「一切正常」写成了统计项。
    val count = visibleProcessStepCount(steps)
    val failed = processFailureCount(steps)
    return if (failed > 0) "$count 步 · $failed 个失败" else "$count 步"
}

/**
 * 过程区滑动窗口的高度上限。
 *
 * 取视口的一半多一点，钳在 220–560dp：太矮看不清展开的思考，
 * 太高等于没限高（一屏都被过程占满）。纯函数，单测直接钉死。
 */
internal fun processPanelMaxHeight(viewport: Dp): Dp =
    (viewport * 0.55f).coerceIn(220.dp, 560.dp)

/**
 * 整组折叠的把手不再是单独一行「过程」：
 * 回合头（「● 管家 完成 45.3s」）整行可点，行尾一个 ▾/▴ 折角说明能收。
 * 用户之前找不到「过程」那一行的入口 —— 折角挂在一直在的回合头上，扫一眼就能发现。
 */

/** 展开后的正文样式：等宽小字，和折叠行的字号同一档。 */
@Composable
private fun processDetailStyle() = MaterialTheme.typography.bodySmall.copy(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 19.sp,
)

/**
 * 过程行本体：每条只占一行（折叠态），整块最多 [maxHeight] 高、超出就自己滚。
 *
 * 展开的正文直接排在这个窗口里，不再套内层小滚动框（用户定过：不做翻页预览）；
 * 同一时刻只有一条展开 —— openStepId 由对话页持有，跨轮也只有一个。
 */
@Composable
internal fun ProcessRows(
    steps: List<ChatLine>,
    running: Boolean,
    openStepId: Long?,
    maxHeight: Dp,
    onToggle: (Long) -> Unit,
    /** E-28：工具详情里「复制参数 / 复制结果」的实现（返回是否真的复制了）。 */
    onCopy: ((String) -> Boolean)? = null,
) {
    val tokens = LocalTrellisTokens.current
    val scroll = rememberScrollState()
    var revealBottom by remember { mutableStateOf(false) }
    // 运行中：新行冒出来、思考还在长，窗口自己跟到底，别让人手动追。
    LaunchedEffect(steps.size, steps.lastOrNull()?.text?.length, scroll.maxValue) {
        if (running && scroll.maxValue > 0) scroll.animateScrollTo(scroll.maxValue)
    }
    // 点开靠下的那几条时，详情会落在窗口外：等布局把它算进可滚范围，再滚到底。
    LaunchedEffect(revealBottom) {
        if (!revealBottom) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue)
        revealBottom = false
    }
    // E-30：过程区是限高滚动区，挂 hover 才出现的桌面滚动条。
    ScrollArea(Modifier.fillMaxWidth(), scrollState = scroll) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 过程区不铺底：一行一行贴在对话的背景上，
                // 「块」的感觉只由行首的图标圆片提供（用户要的是图标带底，不是整块带底）。
                .heightIn(max = maxHeight)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for ((index, line) in steps.withIndex()) {
                val open = openStepId == line.id
                // 靠窗口底部的行展开后详情会落到看不见的地方：先记一笔，布局完再滚到底。
                val toggle = {
                    if (!open && index >= steps.lastIndex - 2) revealBottom = true
                    onToggle(line.id)
                }
                val trace = line.tool
                val view = if (trace == null) processRowView(line.text) else null
                when {
                    trace != null -> ToolStepRow(trace = trace, open = open, onClick = toggle, onCopy = onCopy)
                    view != null -> ProcessTextRow(
                        view = view,
                        open = open,
                        active = running && index == steps.lastIndex,
                        onClick = toggle,
                    )
                }
            }
        }
    }
}

/** 思考/判断/结果/进度行的折叠态：一行标签，点开才给正文。 */
@Composable
private fun ProcessTextRow(
    view: ProcessRowView,
    open: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val detail = view.detail
    val thinking = view.label == ThinkingLabel
    val label = if (active && thinking) ThinkingActiveLabel else view.label
    val error = view.label.startsWith("出错了")
    // 折叠态在「思考」后面带一句最新的思考（最后一行非空文本）：
    // 展开才看整段，但折起来也得知道它刚才在想什么。
    val latest = remember(detail) { detail?.lines()?.lastOrNull { it.isNotBlank() }?.trim() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .then(if (detail != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 思考的图标坐在一个浅色圆片里（只给图标背景，不给整行背景）。
            if (thinking) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(tokens.colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ProcessThinkingIcon,
                        contentDescription = null,
                        tint = LocalExtraColors.current.accentText,
                        modifier = Modifier.size(12.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                // 原来的 caption 只有 11sp，13 行的过程区读起来很吃力，提到 control 档。
                style = tokens.type.control,
                color = if (error) MaterialTheme.colorScheme.error
                else tokens.colors.ink2.copy(alpha = if (active) 1f else 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!open && thinking && !latest.isNullOrBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(
                    latest,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (detail != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    if (open) "▴" else "▾",
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            }
        }
        if (open && detail != null) {
            Text(
                detail,
                style = processDetailStyle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, top = 2.dp, bottom = 4.dp),
            )
        }
    }
}

/**
 * 工具调用折叠成一行：只写工具名（机器语法本身），点开才给参数与结果。
 *
 * 不再把人话标签和参数预览摆在折叠行上 —— 用户要的是「一眼扫过去看到调了什么」，
 * 一句一句解释留给详情。
 */
@Composable
private fun ToolStepRow(
    trace: ChatToolTrace,
    open: Boolean,
    onClick: () -> Unit,
    onCopy: ((String) -> Boolean)? = null,
) {
    val tokens = LocalTrellisTokens.current
    val iconColor = when {
        trace.isError -> MaterialTheme.colorScheme.error
        trace.running -> LocalExtraColors.current.data
        else -> tokens.colors.ink3
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 工具图标同样坐在浅色圆片里；错误/运行中用文字颜色区分，不改圆片。
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(tokens.colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ProcessToolIcon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(12.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                trace.tool,
                // 与思考行同档：caption 太小，工具名又是要扫读的。
                style = tokens.type.control,
                fontFamily = FontFamily.Monospace,
                color = if (trace.isError) MaterialTheme.colorScheme.error else tokens.colors.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    trace.running -> "运行中"
                    open -> "▴"
                    else -> "▾"
                },
                style = tokens.type.meta,
                color = if (trace.running) LocalExtraColors.current.data else tokens.colors.ink3,
            )
        }
        if (open) ToolStepDetail(trace, onCopy)
    }
}

/**
 * E-28：工具详情里长文本（参数/结果）多长才值得折叠。
 *
 * 一行摘要 + 展开是用户要的；但十几行 JSON 直接铺开会把整个过程窗口撑满，
 * 所以超过 6 行或 400 字先收起来，给「展开全文」。
 */
internal const val TOOL_DETAIL_PREVIEW_LINES = 6

internal fun toolDetailIsLong(text: String): Boolean =
    text.length > 400 || text.count { it == '\n' } >= TOOL_DETAIL_PREVIEW_LINES

/** 工具详情：一句人话 + 参数 + 结果，直接排在过程窗口里（不套内层滚动框）。 */
@Composable
private fun ToolStepDetail(trace: ChatToolTrace, onCopy: ((String) -> Boolean)? = null) {
    val tokens = LocalTrellisTokens.current
    val args = remember(trace.arguments) { prettyArguments(trace.arguments) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 13.dp, top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            toolActionLabel(trace.tool),
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        // 系统纠正模型的记录（格式不对 / 调了不存在的工具）：模型和宿主之间的返工，
        // 不在过程列表里占行，只在这里露出来 —— 要查的人点开看得到，其他人不被它打断。
        // E-28：标题从黑话「宿主提示」改成用户能懂的「系统提示」。
        if (trace.notes.isNotEmpty()) {
            Text(
                "系统提示",
                style = tokens.type.meta,
                color = tokens.colors.ink3,
            )
            trace.notes.forEach { note ->
                Text(
                    note,
                    style = processDetailStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (args.isNotBlank() && args != "{}") {
            ToolDetailTextBlock(label = "参数", text = args, onCopy = onCopy)
        }
        ToolDetailTextBlock(
            label = "结果",
            text = when {
                trace.running -> "（还在跑…）"
                else -> trace.result.trim().ifBlank { "（没有输出）" }
            },
            onCopy = onCopy,
        )
    }
}

/**
 * E-28：工具详情里的一块长文本 —— 标题行带「复制 / 展开全文」，正文默认最多
 * [TOOL_DETAIL_PREVIEW_LINES] 行。复制结果照实回报（空内容不会假装「已复制」）。
 */
@Composable
private fun ToolDetailTextBlock(
    label: String,
    text: String,
    onCopy: ((String) -> Boolean)?,
) {
    val tokens = LocalTrellisTokens.current
    val long = remember(text) { toolDetailIsLong(text) }
    var expanded by remember(text) { mutableStateOf(false) }
    var note by remember(text) { mutableStateOf<String?>(null) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
        Spacer(Modifier.weight(1f))
        if (long) {
            ChromeTextLink(
                label = if (expanded) "收起" else "展开全文",
                onClick = { expanded = !expanded },
            )
            Spacer(Modifier.width(8.dp))
        }
        if (onCopy != null) {
            ChromeTextLink(
                label = "复制",
                onClick = { note = if (onCopy(text)) ChatCopy.copied else ChatCopy.nothingToCopy },
            )
        }
    }
    Text(
        text,
        style = processDetailStyle(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (!long || expanded) Int.MAX_VALUE else TOOL_DETAIL_PREVIEW_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
    note?.let {
        Text(
            it,
            style = tokens.type.meta,
            color = tokens.colors.ink3,
        )
    }
}

/** 缩进用的 Json 实例只建一次（每次展开都 new 一个，Kotlin 会警告）。 */
private val prettyJson = Json { prettyPrint = true }

/** 参数详情：能解析成 JSON 就缩进排开，解析不了原样给。 */
internal fun prettyArguments(raw: String): String = runCatching {
    prettyJson.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(raw))
}.getOrDefault(raw.trim())

/**
 * E-06：状态界标不是原因。
 *
 * 「本轮没做成，原因见上」「本周没排成，详见过程」「本轮出错，停在上面那行」这类句子
 * 说的是**这一轮怎么了**，不是**为什么**。失败块以前把它们当原因抄给用户，
 * 于是「为什么」一栏等于什么都没说。这里统一认出来并跳过。
 */
internal fun isStatusLandmarkText(raw: String): Boolean {
    val text = raw.trim().removePrefix("——").trim()
    if (text == "本轮完成" || text == "已停止") return true
    val prefix = listOf("本轮没做成", "本轮出错", "本周没排成").firstOrNull { text.startsWith(it) }
        ?: return false
    val rest = text.removePrefix(prefix).trim()
    // 界标后面只是「原因见上 / 详见过程 / 停在上面那行」这类指向 —— 不是原因；
    // 若后面跟的是具体内容（「本周没排成：计划文档缺失」），那是真原因，不能当界标吞掉。
    return rest.isEmpty() ||
        rest.startsWith("，原因见上") ||
        rest.startsWith("，详见过程") ||
        rest.startsWith("，停在上面那行")
}

/** E-06：失败块要展开到的那一行（真报错的工具/「出错了：…」文本行）。 */
internal fun roundFailureStepLine(round: ChatBlock.Round): ChatLine? = round.steps.lastOrNull {
    it.tool?.isError == true || it.text.trim().startsWith("出错了")
}

/** E-06：「卡在哪一步」的显示文本；没有过程行时照实说。 */
internal fun roundFailureStepText(round: ChatBlock.Round): String {
    val errorLine = roundFailureStepLine(round)
    val fromError = errorLine?.let { step ->
        step.tool?.tool?.takeIf { it.isNotBlank() }
            ?: step.text.trim().removePrefix("出错了：").takeIf { it.isNotBlank() }
    }
    return fromError
        ?: round.steps.lastOrNull()?.text?.trim()?.takeIf { it.isNotBlank() }
        ?: "（没有留下过程）"
}

/**
 * E-06：失败块里的「为什么」——真原因优先，界标一律不当原因。
 *
 * 顺序：异常正文（「出错了：…」）→ 「出错了」过程行 → 非界标的状态说明 →
 * 模型自己的解释 → 失败工具的结果（截断）→ 兜底一句人话。
 * 这样 E-20「本周没排成」也能把模型/工具说的具体原因带给用户，而不是复读界标。
 */
internal fun roundFailureReason(round: ChatBlock.Round): String {
    val errorLine = roundFailureStepLine(round)
    // 工具行只写「第 N 步：tool」，不是原因；只有宿主的「出错了：…」文本行才取正文。
    val stepError = errorLine?.text?.trim()
        ?.takeIf { it.startsWith("出错了") }
        ?.removePrefix("出错了：")?.trim()
        ?.takeIf { it.isNotBlank() }
    val replyText = round.reply?.text?.trim().orEmpty()
    val replyError = replyText.removePrefix("出错了：").trim()
        .takeIf { replyText.startsWith("出错了") && it.isNotBlank() }
    val statusReason = round.status?.text?.trim()?.removePrefix("——")?.trim()
        ?.takeIf { it.isNotBlank() && !isStatusLandmarkText(it) }
    val replyReason = replyText
        .takeIf { it.isNotBlank() && !it.startsWith("出错了") && !isStatusLandmarkText(it) }
    val toolResult = errorLine?.tool?.result?.trim()
        ?.takeIf { it.isNotBlank() && it.length <= 200 && !it.startsWith("{") }
    return listOfNotNull(stepError, replyError, statusReason, replyReason, toolResult)
        .firstOrNull { it.isNotBlank() } ?: "过程里没有留下具体原因"
}

@Composable
private fun FailureBlock(
    round: ChatBlock.Round,
    diff: List<String>,
    undone: Boolean = false,
    onShowProcess: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
) {
    // 只在真的失败时渲染（由 status.turnState == Failed 决定）。
    // E-06：原因取真异常/工具错误，不拿「本轮没做成」这类界标当原因；
    // 「查看过程」把默认折叠的过程展开并定位到失败那一步。
    val lastStep = roundFailureStepText(round)
    val reason = roundFailureReason(round)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            "这一轮没做成",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text("卡在哪一步：" + lastStep, style = MaterialTheme.typography.bodySmall)
        Text("为什么：" + reason, style = MaterialTheme.typography.bodySmall)
        Text(
            "数据动没动：" + when {
                diff.isEmpty() -> "没有改动宿主数据"
                // E-31：和右栏/摘要统一说「改动 N 处」，不再一处「改动」一处「改动了」。
                undone -> ChatCopy.dataChanges(diff.size) + "，已经撤销回去了"
                else -> ChatCopy.dataChanges(diff.size) + "，可以点「撤销这次改动」退回去"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (onShowProcess != null || onRetry != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onShowProcess != null) {
                    ChromeTextLink(label = "查看过程", onClick = onShowProcess)
                }
                if (onRetry != null) {
                    // E-07：错误给「重试」——不要求用户重新打一遍同一句话。
                    Spacer(Modifier.width(10.dp))
                    ChromeTextLink(label = "重试", onClick = onRetry)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 首启引导

/**
 * 未配置模型时的引导卡（E-11 / F-02 首启）。
 *
 * 以前这里是一段等宽字体的教程（设环境变量 / 手写 `~/.trellis/llm.json`），
 * 输入条整条 `return` 掉 —— 用户被告知「怎么配」，却连一句话都发不出去。
 * 现在：一句人话 + 一个「去设置导入模型」按钮，具体 JSON/环境变量折进「技术细节」，
 * 输入框保留在下面。
 */
@Composable
private fun LlmSetupCard(hint: String, onOpenSettings: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    var detailsOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(tokens.radius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            // 它是「提示块」不是卡片：用凹槽色沉下去，和上面白色的对话卡拉开一层。
            .background(tokens.colors.sunken)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "先接上模型，再开始对话",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            "对话、排计划、整理笔记都由你自己的模型来跑。在设置里导入一次，之后一直有效；key 只存在这台机器上。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 不用实心大绿：这张卡本身已经是白面，按钮只要够醒目就行。
            ChromeButton(label = "去设置导入模型", onClick = onOpenSettings, filled = false)
            Spacer(Modifier.width(10.dp))
            ChromeTextLink(
                label = if (detailsOpen) "收起技术细节" else "技术细节",
                onClick = { detailsOpen = !detailsOpen },
            )
        }
        if (detailsOpen) {
            Text(
                hint,
                style = tokens.type.meta.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------- 输入条

@Composable
private fun InputBar(
    runtime: AppRuntime,
    focus: FocusRequester,
    /** E-11：没配模型时输入条保留，但发送键进入明确的禁用态（引导卡负责告诉用户去哪配）。 */
    configured: Boolean,
    input: String,
    onInput: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onSend: () -> Unit,
    onHistoryUp: () -> Unit,
    onHistoryDown: () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            ChromeTextField(
                value = input,
                onValueChange = onInput,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(max = 160.dp)
                    .focusRequester(focus)
                    // E-23：记录输入框焦点，数字键直选只在没有焦点时生效。
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            // Shift+Enter 自己插换行，不依赖 BasicTextField 的默认行为：
                            // 桌面端 Enter 会先被输入法/焦点遍历吃掉，默认插入并不可靠。
                            event.key == Key.Enter && event.isShiftPressed -> {
                                onInput(input + "\n")
                                true
                            }
                            event.key == Key.Enter -> {
                                onSend()
                                true
                            }
                            // E-33：↑/↓ 翻发送历史（进入历史后 ↓ 可回到最新，再 ↓ 恢复草稿）。
                            event.key == Key.DirectionUp -> {
                                onHistoryUp()
                                true
                            }
                            event.key == Key.DirectionDown -> {
                                onHistoryDown()
                                true
                            }
                            else -> false
                        }
                    },
                placeholder = "说一句你想让它做什么",
                enabled = true,
                singleLine = false,
            )
            Spacer(Modifier.width(8.dp))
            // E-11：未配置模型时保留输入框但发送键明确禁用（文案说明下一步），
            // 不再让用户打完一句才发现发不出去；忙碌时同样给禁用态。
            ChromeButton(
                label = when {
                    !configured -> "先接模型"
                    runtime.chatBusy -> "在想…"
                    else -> "发送"
                },
                enabled = input.isNotBlank() && configured && !runtime.chatBusy,
                onClick = onSend,
            )
        }
    }
}

// ---------------------------------------------------------------- 数据

internal sealed interface ChatBlock {
    data class User(val line: ChatLine) : ChatBlock

    /**
     * 一条系统回执（E-03）：宿主在用户点了动作之后记的一笔，单独成行、低调渲染。
     *
     * 不并进上一轮：回执不属于模型那次回答，塞进去会把那一轮的「完成/没做成」界标顶掉。
     */
    data class Receipt(val line: ChatLine) : ChatBlock

    /**
     * 一轮对话。[user] 可空：管家的主动消息没有用户那一句开头，
     * 但它同样是一轮——回合头、过程折叠、正文、建议卡、元信息都照常渲染。
     */
    data class Round(
        val user: ChatLine?,
        val plan: ChatLine?,
        val steps: List<ChatLine>,
        val reply: ChatLine?,
        val status: ChatLine?,
    ) : ChatBlock {
        /** 列表 key / 撤销/差异用的稳定锚点。 */
        val keyId: Long
            get() = user?.id ?: reply?.id ?: plan?.id ?: steps.firstOrNull()?.id ?: status?.id ?: 0L

        /** 耗时从这一轮的第一行算起。 */
        val startedAtMs: Long
            get() = user?.atMs ?: plan?.atMs ?: steps.firstOrNull()?.atMs ?: reply?.atMs ?: status?.atMs ?: 0L
    }
}

/** 清单属于哪一轮：从清单行往上找最近的一条用户消息，它才是这一轮的起点。 */
private fun planRoundKeyOf(lines: List<ChatLine>, planLine: ChatLine?): Long? {
    if (planLine == null) return null
    val index = lines.indexOfFirst { it.id == planLine.id }
    val head = if (index >= 0) lines.subList(0, index) else lines
    return head.lastOrNull { it.role == ChatRole.User }?.id
}
/** 断点在 sidebar 状态里的编码：0 = 宽，1 = 窄；-1 = 还没应用过。 */
internal fun breakpointCode(compact: Boolean): Int = if (compact) 1 else 0

/**
 * 宽度**真正跨断点**时才应用一次默认布局；同一断点内重新进入组合不重置。
 *
 * 以前直接 `LaunchedEffect(compactLayout)` 里重置：每次重新进入组合（切页再回来、
 * 窗口重建）都会把用户手动展开的侧栏按默认值收回去。
 */
internal fun shouldApplyBreakpoint(compact: Boolean, appliedBreakpoint: Int): Boolean =
    appliedBreakpoint != breakpointCode(compact)

internal fun blocksOf(lines: List<ChatLine>): List<ChatBlock> {
    val out = mutableListOf<ChatBlock>()
    var user: ChatLine? = null
    var plan: ChatLine? = null
    var steps = mutableListOf<ChatLine>()
    var reply: ChatLine? = null
    var status: ChatLine? = null

    fun opened(): Boolean =
        user != null || plan != null || steps.isNotEmpty() || reply != null || status != null

    fun flush() {
        if (!opened()) return
        out += ChatBlock.Round(user, plan, steps.toList(), reply, status)
        user = null
        plan = null
        steps = mutableListOf()
        reply = null
        status = null
    }

    for (line in lines) {
        when (line.role) {
            ChatRole.User -> {
                flush()
                user = line
            }
            // 没有用户那一句时（管家主动消息），每一步都可能开新的一轮：
            // 上一轮已经有答复、又来了新的发言，说明是下一条主动消息。
            ChatRole.Plan -> {
                if (user == null && reply != null) flush()
                plan = line
            }
            ChatRole.Step -> {
                if (user == null && reply != null) flush()
                steps += line
            }
            ChatRole.Assistant -> {
                // 没有用户那一句的自动回合（E-04：周计划/【代排】）：上一条正常回合已经有
                // 界标了、又来了新的发言，说明这是下一轮的开头。必须先把上一轮收尾，
                // 否则这里会把上一轮的 reply 顶掉，上一轮回答整条不渲染。
                if (reply != null && status != null) flush()
                if (user == null && reply != null) flush()
                reply = line
            }
            ChatRole.Status -> {
                // 界标是一条回合的终点：先把它收进这一轮再落块。
                // 自动回合没有 User 行开头，唯一的回合边界就是上一条界标；
                // 不在这里 flush，下一条 Assistant 到达时就会覆盖上一轮的 reply。
                status = line
                flush()
            }
            // 系统回执单独成块：先把正在攒的那一轮收尾，回执自己排一行。
            ChatRole.Receipt -> {
                flush()
                out += ChatBlock.Receipt(line)
            }
        }
    }
    flush()
    return out
}
private fun clockLabel(ms: Long): String {
    if (ms <= 0L) return ""
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))
}

private fun isToday(ms: Long): Boolean {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return date == java.time.LocalDate.now(zone)
}

/** 这一轮从第一行到最后一行界标的耗时（毫秒）；算不出来返回 0。 */
private fun roundDurationMs(round: ChatBlock.Round): Long {
    val start = round.startedAtMs
    val end = (round.status ?: round.reply)?.atMs ?: return 0L
    if (start <= 0L || end <= start) return 0L
    return end - start
}

/**
 * 左栏会话行的副标题（E-27）：时间 + 回合/条数，同名会话靠这一行区分。
 *
 * 时间已有时显示时间；`chatTimeLabel` 对 0 值返回空串，这时不要留下孤零零的「· 」。
 */
internal fun chatSessionMetaLine(session: ChatSession, now: Long = System.currentTimeMillis()): String {
    val parts = buildList {
        val time = chatTimeLabel(session.updatedAt, now)
        if (time.isNotBlank()) add(time)
        add(chatSessionCountLabel(session))
    }
    return parts.joinToString(" · ")
}

/**
 * 会话量词口径（E-27）。
 *
 * 以前一律按「用户发言数」叫「N 轮」：管家会话没有用户那一句，于是永远显示「0 轮」，
 * 明明有内容却像空会话。现在：
 * - 有用户发言的会话按**回合数**算（用 [blocksOf] 的分组，自动回合也算一回合）；
 * - 管家/主动消息会话没有用户发言，按**消息条数**说「N 条」，不再出现没有意义的 0 轮。
 */
internal fun chatSessionCountLabel(session: ChatSession): String {
    val hasUserTurn = session.lines.any { it.role == ChatRole.User }
    if (!hasUserTurn) {
        val messages = session.lines.count { it.role == ChatRole.User || it.role == ChatRole.Assistant }
        return messages.toString() + " 条"
    }
    val rounds = blocksOf(session.lines).count { it is ChatBlock.Round }
    return rounds.toString() + " 回合"
}

/**
 * E-22：采纳结果的一行标题。
 *
 * - 有明细且全部成功 → 「已采纳 · 挪了 2 件、补排了 1 个」；
 * - 有明细且有失败 → 「部分失败：成功 1 条 · 失败 2 条」（不再说「已采纳」）；
 * - 旧会话没有明细 → 照实说「已采纳（旧记录，没有明细）」，不编数字。
 */
internal fun proposalAdoptionHeadline(adoption: ProposalAdoptionResult?): String {
    if (adoption == null) return "已采纳（旧记录，没有明细）"
    return when {
        adoption.complete -> "已采纳 · " + when {
            adoption.moved > 0 && adoption.placed > 0 -> "挪了 " + adoption.moved + " 件、补排了 " + adoption.placed + " 个"
            adoption.moved > 0 -> "挪了 " + adoption.moved + " 件"
            adoption.placed > 0 -> "补排了 " + adoption.placed + " 个"
            else -> "没有需要展开的改动"
        }
        adoption.succeeded > 0 -> "部分失败：成功 " + adoption.succeeded + " 条 · 失败 " + adoption.failed + " 条"
        else -> "没有改动成功：失败 " + adoption.failed + " 条"
    }
}

/**
 * 管家建议卡：一条模板化改动 + 逐条建议 + 三个动作。
 *
 * 采纳是直接执行（走计划后端命令），不是再让模型跑一轮；「调整一下」把话带进输入框；
 * 「先这样」只记账不动计划 —— 三选一，不猜用户想不想。
 *
 * 视觉上用紫罗兰渐变底板把「这是建议、不是对话结论」区分出来；建议多时框内滚动，
 * 标题和按钮固定，采纳永远点得到。
 */
@Composable
private fun StewardProposalCard(
    runtime: AppRuntime,
    line: ChatLine,
    proposal: StewardProposal,
) {
    val decided = line.proposalState != ProposalState.Open
    // E-25：点过「调整一下」之后这张卡进入「调整中」——不再挂三个可点动作，
    // 免得用户重复点、以为没生效（草稿已经带到输入框了）。
    val adjusting = !decided && line.id in runtime.adjustingProposalLineIds
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 圆角跟卡片 token 走（批 5）：12dp 是批 1 之前写死的，比插件卡还圆。
            .clip(RoundedCornerShape(tokens.radius.card))
            .background(
                Brush.verticalGradient(
                    listOf(StewardViolet.copy(alpha = 0.16f), StewardViolet.copy(alpha = 0f)),
                ),
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "管家建议",
            style = tokens.type.meta,
            color = StewardViolet,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(StewardViolet.copy(alpha = 0.14f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            proposal.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        if (proposal.detail.isNotBlank()) {
            Text(
                proposal.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 计划/待办建议逐条一张小底板；超过限高就框内滑，标题与按钮不跟着滚。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            proposal.changes.forEach { change ->
                val verb = if (change is StewardChange.Move) "挪到" else "排到"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StewardViolet.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(StewardViolet.copy(alpha = 0.6f)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(change.title, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "$verb ${change.day.takeLast(5)}",
                            style = tokens.type.meta.copy(fontFamily = FontFamily.Monospace),
                            color = StewardViolet,
                        )
                    }
                }
            }
        }
        if (decided) {
            // E-22：部分失败不能再写笼统的「已采纳」——按结构化结果分「全部成功 / 部分失败」，
            // 失败项逐条给原因，并给「重试失败项 / 撤销这次采纳」两个动作。
            val adoption = line.proposalAdoption
            val danger = MaterialTheme.colorScheme.error
            if (line.proposalState == ProposalState.Adopted) {
                Text(
                    proposalAdoptionHeadline(adoption),
                    style = tokens.type.meta,
                    color = if (adoption != null && !adoption.complete) danger
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (adoption != null && adoption.failures.isNotEmpty()) {
                    adoption.failures.take(3).forEach { failure ->
                        Text(
                            "· " + failure,
                            style = tokens.type.meta,
                            color = danger,
                        )
                    }
                    if (adoption.failures.size > 3) {
                        Text(
                            "还有 " + (adoption.failures.size - 3) + " 条没成（见系统回执/日志）",
                            style = tokens.type.meta,
                            color = danger,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (adoption != null && !adoption.complete) {
                        ChromeTextLink(
                            label = "重试失败项",
                            onClick = { runtime.launchRetryProposalAdoption(line.id) },
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    if (adoption != null && adoption.succeeded > 0 && adoption.undoTokens.isNotEmpty()) {
                        ChromeTextLink(
                            label = "撤销这次采纳",
                            onClick = { runtime.launchUndoProposalAdoption(line.id) },
                        )
                    }
                }
            } else {
                Text(
                    "这次先不动",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (adjusting) {
            // E-25：草稿已经带进输入框（含建议标题），这里只说状态、不再给可点动作。
            Text(
                "调整中：已经把这条建议的标题带进输入框，补完后半句再发。",
                style = tokens.type.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChromeButton(label = "一键采纳", onClick = { runtime.launchAdoptStewardProposal(line.id) })
                ChromeTextLink("调整一下", onClick = { runtime.negotiateStewardProposal(line.id) })
                ChromeTextLink("先这样", onClick = { runtime.dismissStewardProposal(line.id) })
            }
        }
    }
}

/**
 * 练习提议卡：学完一个单元后，AI 从题库里挑的一道题。
 *
 * 和管家建议卡分开画：这张只有「开始练习 / 先不练」两个动作，接受后走二级页
 * 只显示这一道题，不在会话里展开题面（会话是聊天记录，不是做题界面）。
 */
@Composable
private fun PracticeProposalCard(
    runtime: AppRuntime,
    line: ChatLine,
    proposal: PracticeProposal,
) {
    val decided = line.practiceState != PracticeProposalState.Open
    val tokens = LocalTrellisTokens.current
    val accent = tokens.colors.accent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radius.card))
            .background(tokens.colors.accentSoft)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "练习建议",
            style = tokens.type.meta,
            color = tokens.colors.onAccentSoft,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            proposal.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        if (proposal.detail.isNotBlank()) {
            Text(
                proposal.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            proposal.planTitle + " · " + proposal.subject,
            style = tokens.type.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (decided) {
            if (line.practiceState == PracticeProposalState.Accepted) {
                // E-05：接受后关掉练习页，这里必须还有入口 —— 按 exerciseId 重新取题。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChromeTextLink("继续练习", onClick = { runtime.continuePractice(line.id) })
                    Text(
                        "已接受，练习页里只有这一道",
                        style = tokens.type.meta,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    "这次先不练",
                    style = tokens.type.meta,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChromeButton(label = "开始练习", onClick = { runtime.acceptPracticeProposal(line.id) })
                Spacer(Modifier.width(6.dp))
                ChromeTextLink("先不练", onClick = { runtime.dismissPracticeProposal(line.id) })
            }
        }
    }
}

/**
 * 过程行里的动作名：模型看到的是工具名（`create_learning_plan`），用户看到的该是人话。
 * 没登记的工具原样露出——宁可难看，也不要瞎编一个意思。
 */
internal fun toolActionLabel(raw: String): String {
    val name = raw.substringBefore('(').trim()
    val arg = raw.substringAfter('(', "").substringBefore(')').trim()
    val label = when (name) {
        "create_learning_plan" -> "建了学习计划"
        "get_learning_plan" -> "查了学习计划"
        "plan_next_week" -> "排了下一周"
        "complete_plan_node" -> "勾了计划节点"
        "move_plan_node" -> "挪了计划节点"
        "review_last_week" -> "看了上周复盘"
        "set_plan_pace" -> "调了学习节奏"
        "add_tasks" -> "加了待办"
        "research_plan" -> "调研并建了计划"
        "plan_week" -> "排了这一周"
        "read_plan_doc" -> "读了计划文档"
        "write_plan_doc" -> "写了计划文档"
        "sync_plan_week" -> "同步了一周"
        "list_goals" -> "看了目标"
        "create_goal" -> "建了目标"
        "add_milestone" -> "加了里程碑"
        "complete_milestone" -> "勾了里程碑"
        "link_plan_to_goal" -> "把计划和目标连起来"
        "archive_goal" -> "归档了目标"
        "remember_memory" -> "记了一条记忆"
        "recall_memory" -> "翻了我的记忆"
        "search_bilibili" -> "搜了 B 站课程"
        "list_bilibili_parts" -> "看了课程分集"
        "set_plan" -> "列了步骤"
        "step_done" -> "记了一步"
        "ask_choices" -> "问了你要选哪个"
        "try_plugin" -> "试装了插件"
        "deploy" -> "装了插件"
        "read_plugin" -> "读了插件代码"
        "list_plugins" -> "看了插件列表"
        "list_events", "list_actions" -> "查了插件能力"
        "disable_plugin" -> "停了插件"
        "remove_plugin" -> "删了插件"
        "list_cards" -> "看了卡片"
        "arrange_cards" -> "重排了卡片"
        "list_ui_options" -> "查了样式选项"
        "set_ui" -> "改了界面样式"
        "set_plugin_card" -> "调了单卡样式"
        "list_themes" -> "看了主题"
        "set_theme" -> "换了主题"
        "describe_screen" -> "看了界面结构"
        "take_screenshot" -> "截了屏"
        "open_tab" -> "切了页面"
        "click" -> "点了界面"
        "type_text" -> "填了输入框"
        "press_key" -> "按了快捷键"
        "get_diagnostics" -> "查了运行环境"
        else -> return raw
    }
    // 参数只在很短的时候带上：过程行是给人扫一眼的，不是日志。
    return if (arg.isNotEmpty() && arg.length <= 18) label + "（" + arg + "）" else label
}

/**
 * 一轮的元信息（E-15）：**一屏只留这一处**时间/步数/耗时。
 *
 * 以前同一组数字会在三处各写一遍、格式还各不相同（回合头 `7.5s`、尾部
 * `00:24:16 · 4 步 · 7.5s`、右栏 `耗时 7.5s`），读者得自己判断哪个是权威。
 * 现在统一压到回合尾部这一行：`HH:mm · N 步 · X.Xs`；失败/停止的语义色仍在
 * 回合头的状态字上表达，不在这里重复。纯函数，单测直接钉死格式。
 */
internal fun roundMetaLabel(endAtMs: Long, steps: Int, durationMs: Long): String {
    if (endAtMs <= 0L) return ""
    val time = Instant.ofEpochMilli(endAtMs).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))
    return buildString {
        append(time)
        // E-16：没有步骤就不写「0 步」（主动消息不是「执行了 0 步的回合」）。
        if (steps > 0) {
            append(" · ")
            append(steps)
            append(" 步")
        }
        val duration = formatChatDuration(durationMs)
        if (duration.isNotEmpty()) {
            append(" · ")
            append(duration)
        }
    }
}

/** 对话耗时的唯一格式：一位小数的秒（E-15）；0/负数不写。 */
internal fun formatChatDuration(ms: Long): String =
    if (ms <= 0L) "" else String.format("%.1fs", ms / 1000.0)

private fun metaLabel(round: ChatBlock.Round): String {
    val end = (round.status ?: round.reply)?.atMs ?: return ""
    return roundMetaLabel(
        endAtMs = end,
        steps = visibleProcessStepCount(round.steps),
        durationMs = roundDurationMs(round),
    )
}

// ---------------------------------------------------------------- 桌面滚动条（E-30）

/** 滚动条可点/可拖的热区宽度；视觉上的滑块比它窄，贴在右边缘。 */
private val ScrollbarHitWidth = 12.dp
private val ScrollbarThumbWidth = 4.dp

/**
 * 给一个滚动区挂 hover 才出现的桌面滚动条（E-30）。
 *
 * 项目里没有现成的滚动条组件：Compose Multiplatform 的 `VerticalScrollbar` 只在桌面
 * artifact 里，而这个文件还要编 Android 共享源码。所以这里自绘一条，只服务
 * **用户真会滚的地方**（会话列表、对话区、过程限高区、选项卡、差异面板）。
 *
 * 用法：把原来的滚动容器放进 [content]，把同一个 state 传进来。
 * 滚动条默认透明，鼠标进入这块区域才出现；可点击/拖动跳转。
 */
@Composable
private fun ScrollArea(
    modifier: Modifier = Modifier,
    scrollState: ScrollState? = null,
    listState: LazyListState? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var heightPx by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()

    Box(modifier.onSizeChanged { heightPx = it.height.toFloat() }.hoverable(interaction)) {
        content()
        if (scrollState != null) {
            if (scrollState.maxValue > 0 && heightPx > 0f) {
                val sizeFraction = (heightPx / (heightPx + scrollState.maxValue)).coerceIn(0.08f, 1f)
                ScrollbarThumb(
                    // 滑块顶 = 进度 × 可移动距离；直接用 value/total 会偏半个滑块（对抗审查 P1）。
                    startFraction = (scrollState.value.toFloat() / scrollState.maxValue) * (1f - sizeFraction),
                    sizeFraction = sizeFraction,
                    visible = hovered,
                    onSeek = { progress ->
                        scope.launch { scrollState.scrollTo((progress * scrollState.maxValue).roundToInt()) }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        } else if (listState != null) {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo.size
            if (total > visible && visible > 0) {
                val sizeFraction = (visible.toFloat() / total).coerceIn(0.08f, 1f)
                val maxIndex = (total - visible).coerceAtLeast(1)
                ScrollbarThumb(
                    startFraction = (listState.firstVisibleItemIndex.toFloat() / maxIndex)
                        .coerceIn(0f, 1f) * (1f - sizeFraction),
                    sizeFraction = sizeFraction,
                    visible = hovered,
                    onSeek = { progress ->
                        scope.launch { listState.scrollToItem((progress * maxIndex).toInt().coerceIn(0, total - 1)) }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

/**
 * 滚动条本体（E-30）。
 *
 * 只有**滑块自己**吃指针：整条 12dp 轨道都挂手势会盖住行尾的「⋯」和行点击（对抗审查 P1）。
 * 轨道是透明的占位，鼠标悬停在滚动区任意位置时整块出现；拖滑块/点滑块跳转。
 *
 * [startFraction] 是滑块顶在轨道上的比例，[sizeFraction] 是滑块占轨道的比例。
 */
@Composable
private fun ScrollbarThumb(
    startFraction: Float,
    sizeFraction: Float,
    visible: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val currentOnSeek by rememberUpdatedState(onSeek)
    val density = LocalDensity.current
    val shown = visible || hovered

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(ScrollbarHitWidth),
    ) {
        val trackHeight = maxHeight
        val thumbHeight = (trackHeight * sizeFraction).coerceAtLeast(24.dp)
        val thumbOffset = (trackHeight - thumbHeight) * startFraction.coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = thumbOffset)
                .width(ScrollbarThumbWidth)
                .height(thumbHeight)
                .hoverable(interaction)
                .then(
                    if (shown) {
                        Modifier
                            .pointerInput(sizeFraction, trackHeight) {
                                detectTapGestures { local ->
                                    val absY = with(density) { (thumbOffset + local.y.toDp()).toPx() }
                                    seekScrollbar(absY, with(density) { trackHeight.toPx() }, sizeFraction, currentOnSeek)
                                }
                            }
                            .pointerInput(sizeFraction, trackHeight) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    val absY = with(density) { (thumbOffset + change.position.y.toDp()).toPx() }
                                    seekScrollbar(absY, with(density) { trackHeight.toPx() }, sizeFraction, currentOnSeek)
                                }
                            }
                    } else {
                        Modifier
                    },
                )
                .background(
                    color = tokens.colors.ink3.copy(alpha = if (hovered) 0.75f else 0.45f),
                    shape = RoundedCornerShape(ScrollbarThumbWidth / 2),
                ),
        )
    }
}

/** 指针绝对 y → 滚动进度（按滑块中心对齐，和 [ScrollbarThumb] 的摆放公式互逆）。 */
internal fun seekScrollbar(yPx: Float, trackPx: Float, sizeFraction: Float, onSeek: (Float) -> Unit) {
    if (trackPx <= 0f || sizeFraction >= 0.999f) return
    val center = (yPx / trackPx).coerceIn(0f, 1f)
    val progress = ((center - sizeFraction / 2f) / (1f - sizeFraction)).coerceIn(0f, 1f)
    onSeek(progress)
}

private val RunningAmber = androidx.compose.ui.graphics.Color(0xFF8F5C12)

/** 对话列的最大宽度：窗口再宽也只到这里；左右留白因此对称。 */
private val MaxConversationWidth = 760.dp

/** 管家卡的专属强调色（不进入全局主题）：紫罗兰，和 Bento 的强调色区分开。 */
private val StewardViolet = Color(0xFF8B6CE0)

// ---------------------------------------------------------------- 文案表（E-31）

/**
 * 对话域的统一文案（E-31）。
 *
 * 同一个动作以前有三种叫法（「停止生成 / 中止并停止本轮 / 停止」）、复制提示永远说
 * 「已复制」、数据改动一处写「改动」一处写「改动了」。这里收成一份表：
 * 界面各处只引用这里，改文案只改一处，也能被测试钉住。
 */
internal object ChatCopy {
    /** 停止当前这一轮的唯一叫法（Esc 快捷键提示也用它）。 */
    const val stop = "停止生成"

    /** 复制成功的提示；失败/空内容要有另一句，不能总说「已复制」。 */
    const val copied = "已复制"
    const val nothingToCopy = "没有可复制的内容"

    /** E-24：提问卡答过/翻篇后的历史说明。 */
    const val askExpired = "这一问没答就翻篇了"
    const val askPast = "上一轮的提问已翻篇，不能再选"

    /** E-23：选项多到一屏放不下时的滚动提示。 */
    const val scrollOptions = "选项不止一屏：可滚动查看，或直接按数字键"

    /** 「已回答」行：把用户挑的原话带上，历史里能对上点的是哪一项。 */
    fun answered(answer: String): String =
        if (answer.isBlank()) "已回答" else "已回答：" + answer

    /** 数据改动条数的统一说法（和右栏/摘要同一口径）。 */
    fun dataChanges(count: Int): String = "改动 " + count + " 处"
}

/** E-33：还没落盘的新对话用这个草稿 key（发第一句后会换成真实会话 id）。 */
internal const val NEW_CHAT_DRAFT_KEY = "__new__"

/** E-33：每个会话保留的发送历史条数；要求 ≥10，给到 20 条够翻。 */
internal const val PROMPT_HISTORY_LIMIT = 20

// ---------------------------------------------------------------- 日期分隔（E-26）

/**
 * 对话时间线上的一项：要么是一天的分隔行，要么是原本的对话块（E-26）。
 *
 * 以前线程里没有任何日期信息：昨天、上一周的对话和刚说的混在一起，看起来都像今天。
 */
internal sealed interface ChatTimelineItem {
    /** 一天的开始（[key] 用 ISO 日期做去重/列表 key，[label] 是给人看的「今天/昨天/MM-dd」）。 */
    data class Day(val key: String, val label: String) : ChatTimelineItem

    data class Entry(val block: ChatBlock) : ChatTimelineItem
}

/** 一个对话块从哪一刻开始（用来决定它落在哪一天）。 */
internal fun chatBlockAtMs(block: ChatBlock): Long = when (block) {
    is ChatBlock.User -> block.line.atMs
    is ChatBlock.Receipt -> block.line.atMs
    is ChatBlock.Round -> block.startedAtMs
}

/** 日期分隔行的文案：今天 / 昨天 / 本年 MM-dd / 跨年 yyyy-MM-dd。 */
internal fun chatDayLabel(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (ms <= 0L) return ""
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        day == today -> "今天"
        day == today.minusDays(1) -> "昨天"
        day.year == today.year -> day.format(DateTimeFormatter.ofPattern("MM-dd"))
        else -> day.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }
}

/**
 * 把对话块排成带日期分隔条的时间线（E-26，纯函数，单测钉住）。
 *
 * 时间戳为 0 的旧行不插分隔（不知道是哪天，别瞎猜）；一旦遇到有时间的块就重新对齐。
 */
internal fun chatTimeline(
    blocks: List<ChatBlock>,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<ChatTimelineItem> {
    val out = mutableListOf<ChatTimelineItem>()
    var lastDayKey: String? = null
    for (block in blocks) {
        val ms = chatBlockAtMs(block)
        if (ms > 0L) {
            val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val key = day.toString()
            if (key != lastDayKey) {
                out += ChatTimelineItem.Day(key, chatDayLabel(ms, now, zone))
                lastDayKey = key
            }
        }
        out += ChatTimelineItem.Entry(block)
    }
    return out
}

/** 一天的分隔行：两侧发丝线、中间一天的名字（安静但一眼能扫到）。 */
@Composable
private fun DayDivider(label: String) {
    if (label.isBlank()) return
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 日期靠「居中一行小字 + 上下留白」表达，不再用两条横线夹住。
        Text(
            label,
            style = tokens.type.meta,
            color = tokens.colors.ink3,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}

/** 对话块在 LazyColumn 里的 key（带序号：旧文件可能有重复的行 id）。 */
private fun blockKey(index: Int, block: ChatBlock): String = when (block) {
    is ChatBlock.User -> "u-" + index + "-" + block.line.id
    is ChatBlock.Receipt -> "s-" + index + "-" + block.line.id
    is ChatBlock.Round -> "r-" + index + "-" + block.keyId
}

// ---------------------------------------------------------------- 数字键直选（E-23）

/** 数字键 1–6 → 选项下标 0–5（E-23）；不是这六个键返回 null，交还给输入/别的快捷键。 */
internal fun digitChoiceIndex(key: Key): Int? = when (key) {
    Key.One -> 0
    Key.Two -> 1
    Key.Three -> 2
    Key.Four -> 3
    Key.Five -> 4
    Key.Six -> 5
    else -> null
}

// ---------------------------------------------------------------- 右栏标题（E-32）

/** 这一份清单属于第几轮（按它前面的用户发言数）；认不出来给「最近一轮」。 */
internal fun planRoundLabel(lines: List<ChatLine>, planLine: ChatLine?): String {
    val id = planLine?.id ?: return ""
    val index = lines.indexOfFirst { it.id == id }
    val head = if (index >= 0) lines.subList(0, index) else lines
    val rounds = head.count { it.role == ChatRole.User }
    return if (rounds > 0) "第 " + rounds + " 轮" else "最近一轮"
}

/** 清单是否属于**最近一轮**（它出现在最后一个用户发言之后；管家主动轮没有用户行时也算）。 */
internal fun planLineIsLatestRound(lines: List<ChatLine>, planLine: ChatLine?): Boolean {
    val id = planLine?.id ?: return false
    val index = lines.indexOfFirst { it.id == id }
    if (index < 0) return false
    val lastUser = lines.indexOfLast { it.role == ChatRole.User }
    return lastUser < 0 || index > lastUser
}

/**
 * E-32：右栏是否该默认展开。
 *
 * 只有「最近一轮 + 清单还没结束」才默认展开；历史会话里的旧清单默认收起，
 * 免得一打开就铺开一份早就跑完的清单，让人以为那是现在正在进行的事。
 */
internal fun planSidebarOpensByDefault(lines: List<ChatLine>, planLine: ChatLine?): Boolean {
    if (planLine == null || planLine.plan.isEmpty()) return false
    if (!planLineIsLatestRound(lines, planLine)) return false
    return planLine.plan.any {
        it.state == PlanStepState.Running ||
            it.state == PlanStepState.Pending ||
            it.state == PlanStepState.Awaiting
    }
}

/**
 * E-32：右栏标题下的一句话：「第 2 轮 · 计划「计算机网络」」/「第 1 轮 · 历史清单」。
 *
 * 计划名只有在这份清单确实属于最近一轮时才敢写（`planTitle` 是当前聚焦计划的标题，
 * 贴到历史清单上会张冠李戴）。
 */
internal fun planPanelCaption(
    lines: List<ChatLine>,
    planLine: ChatLine?,
    planTitle: String?,
): String {
    if (planLine == null) return ""
    val round = planRoundLabel(lines, planLine)
    val latest = planLineIsLatestRound(lines, planLine)
    val title = planTitle?.trim().orEmpty()
    val parts = buildList {
        if (round.isNotBlank()) add(round)
        if (latest && title.isNotEmpty()) add("计划「" + title + "」")
        if (!latest) add("历史清单")
    }
    return parts.joinToString(" · ")
}

/**
 * E-31：复制与渲染共用同一份剥壳文本。
 *
 * 正文渲染早就 `DeepSeekMarkup.strip` 过了，复制以前却拿原始 `conclusion`
 * （旧会话里可能还留着模型吐的协议壳）。这里收成一个函数，两处一起用。
 */
internal fun copyTextOf(text: String): String = DeepSeekMarkup.strip(text).trim()


/** 对话滚动的上下边缘渐隐：不硬裁切，内容到卡片边界自然消失。 */
private fun Modifier.chatEdgeFade(fade: Dp = 28.dp): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val f = fade.toPx()
            if (size.height <= f * 2f) return@drawWithContent
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Black,
                        (f / size.height) to Color.Transparent,
                        (1f - f / size.height) to Color.Transparent,
                        1f to Color.Black,
                    ),
                ),
                blendMode = BlendMode.DstOut,
            )
        }

/** 每条消息下方的复制按钮：自绘「两张纸」图标，不引第三方图标。 */
@Composable
private fun MessageCopyButton(text: String, alignEnd: Boolean = false) {
    val tokens = LocalTrellisTokens.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_200)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(tokens.radius.pill))
                .clickable {
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(12.dp)) {
                val w = size.width
                val h = size.height
                val stroke = 1.15.dp.toPx()
                val corner = CornerRadius(2.dp.toPx())
                val tint = tokens.colors.ink3
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.06f, h * 0.22f),
                    size = Size(w * 0.64f, h * 0.64f),
                    cornerRadius = corner,
                    style = Stroke(stroke),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.3f, h * 0.06f),
                    size = Size(w * 0.64f, h * 0.64f),
                    cornerRadius = corner,
                    style = Stroke(stroke),
                )
            }
            if (copied) {
                Spacer(Modifier.width(4.dp))
                Text("已复制", style = tokens.type.caption, color = tokens.colors.accent)
            }
        }
    }
}
