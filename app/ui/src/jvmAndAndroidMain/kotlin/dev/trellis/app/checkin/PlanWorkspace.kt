package dev.trellis.app.checkin

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.domain.checkin.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun RefreshCheckIns(app: AppRuntime) {
    val model = app.checkIns
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(model.visible, app.simulatedToday, focused) {
        if (model.visible || app.planTreeEnabled) {
            model.refresh()
            while (focused) {
                delay(1000)
                if (model.stamp.isNotEmpty() && model.stamp != app.clock.today().toString()) model.refresh()
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PlanWorkspace(app: AppRuntime, modifier: Modifier, plans: @Composable (Modifier) -> Unit) {
    val model = app.checkIns
    val scope = rememberCoroutineScope()
    var archive by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val state = rememberLazyGridState()
    RefreshCheckIns(app)
    fun edit(card: CheckInCard?, target: Panel) {
        selected = card?.id
        model.error = null
        panel = target
    }
    val all = if (archive) model.archived else model.active
    val cards = all.filter { it.settings.name.contains(search.trim(), true) }
    val detail = cards.firstOrNull { it.id == detailId }
    LaunchedEffect(detailId, detail == null) {
        if (detail == null) detailId = null
    }
    fun confirm(card: CheckInCard) {
        scope.launch { model.save(card, CheckInCommand.Confirm(card.today.date), card.today.date) }
    }
    @Composable fun tools() {
        TextButton({
            archive = !archive
            search = ""
            scope.launch { state.scrollToItem(0) }
        }, enabled = !sorting) { Text(if (archive) "‹ 返回进行中" else "已归档 · ${model.archived.size}") }
        if (!archive && all.size > 1 && search.isBlank()) {
            TextButton({ sorting = !sorting }) { Text(if (sorting) "完成排序" else "整理") }
        }
        if (!sorting) OutlinedTextField(search, { search = it }, Modifier.widthIn(max = 244.dp).fillMaxWidth(),
            singleLine = true, placeholder = { Text("搜索打卡") }, shape = RoundedCornerShape(14.dp))
    }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 840.dp
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.background(colors.surfaceVariant, RoundedCornerShape(12.dp)).padding(3.dp)) {
                        listOf("学习计划", "打卡").forEachIndexed { index, title ->
                            val active = model.visible == (index == 1)
                            Text(title, Modifier.clip(RoundedCornerShape(9.dp))
                                .then(if (active) Modifier.background(colors.primary) else Modifier)
                                .clickable { model.visible = index == 1 }.padding(horizontal = 17.dp, vertical = 8.dp),
                                color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (model.visible && model.stamp.isNotEmpty()) {
                        if (detail != null) {
                            TextButton({ detailId = null }) { Text("‹ 返回收藏墙") }
                        } else {
                            if (wide) tools()
                            Button({ edit(null, Panel.EDIT) }, enabled = !sorting) { Text("＋ 新建打卡") }
                        }
                    }
                }
                if (!wide && detail == null && model.visible && model.stamp.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { tools() }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
        if (!model.visible) {
            val body = Modifier.weight(1f).fillMaxWidth()
            if (app.planTreeEnabled) TreeCheckIns(model, body) { plans(Modifier.fillMaxSize()) }
            else plans(body)
            return@Column
        }
        if (panel == null) model.error?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(message, Modifier.weight(1f), color = colors.error)
                TextButton({ scope.launch { model.refresh() } }) { Text("重试") }
            }
        }
        if (model.stamp.isEmpty()) {
            if (model.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp)) {
            if (sorting) Text("拖动卡片调整顺序，松开后保存", color = colors.onSurfaceVariant)
            if (cards.isEmpty()) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    CheckInIcon("leaf", colors.primary, Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(when {
                        search.isNotBlank() -> "没有匹配的卡片"
                        archive -> "还没有归档的卡片"
                        else -> "想从今天开始坚持什么？"
                    }, style = MaterialTheme.typography.titleMedium)
                    if (search.isNotBlank()) TextButton({ search = "" }) { Text("清除搜索") }
                    else if (!archive) TextButton({ edit(null, Panel.EDIT) }) { Text("创建第一张卡片") }
                }
            } else SharedTransitionLayout(Modifier.fillMaxSize()) {
                // Keep the grid state outside the transition so returning never scrolls to the last extracted card.
                AnimatedContent(detail?.id, contentKey = { it != null }, transitionSpec = {
                    fadeIn(tween(240)) togetherWith fadeOut(tween(180))
                }, label = "收藏墙与卡池") { shownId ->
                    val visibility = this
                    @Composable fun shared(id: String) = Modifier.sharedElement(
                        rememberSharedContentState(id), visibility, boundsTransform = { _, _ -> tween(360) })
                    if (shownId != null) {
                        val current = cards.firstOrNull { it.id == shownId }
                        if (current != null) DesktopDetail(model, cards, current, shared(current.id),
                            onSelect = { if (detailId != null) detailId = it },
                            onConfirm = ::confirm, onExit = { detailId = null },
                            show = { edit(current, it) })
                    } else CheckInWall(cards, state, sorting,
                        onOpen = { detailId = it.id }, onConfirm = ::confirm,
                        onMove = { card, before ->
                            scope.launch { model.save(card, CheckInCommand.Move(before), card.today.date) }
                        }, shared = { shared(it) })
                }
            }
        }
    }
    panel?.let { current ->
        val card = (model.active + model.archived).firstOrNull { it.id == selected }
        CheckInPanel(model, card, current, onPanel = { panel = it }, onClose = { panel = null },
            onCreated = {
                archive = false
                search = ""
                scope.launch { state.scrollToItem(model.active.lastIndex.coerceAtLeast(0)) }
            })
    }
}

@Composable
internal fun CheckInWall(
    cards: List<CheckInCard>,
    state: LazyGridState,
    sorting: Boolean,
    onOpen: (CheckInCard) -> Unit,
    onConfirm: (CheckInCard) -> Unit,
    onMove: (CheckInCard, String?) -> Unit,
    shared: @Composable (String) -> Modifier = { Modifier },
) {
    var dragging by remember(sorting) { mutableStateOf<String?>(null) }
    var delta by remember(sorting) { mutableStateOf(Offset.Zero) }
    val move by rememberUpdatedState(onMove)
    LazyVerticalGrid(GridCells.Adaptive(310.dp), state = state, contentPadding = PaddingValues(10.dp, 8.dp, 10.dp, 30.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(cards, key = { _, card -> card.id }) { index, card ->
            val active = dragging == card.id
            val handle = if (!sorting) Modifier else Modifier.pointerInput(cards, index) {
                detectDragGestures(
                    onDragStart = { dragging = card.id; delta = Offset.Zero },
                    onDragCancel = { dragging = null },
                    onDragEnd = {
                        dragging = null
                        val items = state.layoutInfo.visibleItemsInfo
                        val origin = items.firstOrNull { it.key == card.id } ?: return@detectDragGestures
                        val x = origin.offset.x + origin.size.width / 2 + delta.x
                        val y = origin.offset.y + origin.size.height / 2 + delta.y
                        val dest = items.firstOrNull {
                            x >= it.offset.x && x < it.offset.x + it.size.width &&
                                y >= it.offset.y && y < it.offset.y + it.size.height
                        }?.index ?: return@detectDragGestures
                        if (dest != index) move(card, cards.getOrNull(if (dest > index) dest + 1 else dest)?.id)
                    },
                ) { change, amount -> change.consume(); delta += amount }
            }
            Box(Modifier.zIndex(if (active) 1f else 0f).then(handle).graphicsLayer {
                translationX = if (active) delta.x else 0f
                translationY = if (active) delta.y else 0f
                alpha = if (active) .85f else 1f
            }) {
                CheckInCardFace(card, { onOpen(card) }, { onConfirm(card) }, shared(card.id).fillMaxWidth(), interactive = !sorting)
            }
        }
    }
}
