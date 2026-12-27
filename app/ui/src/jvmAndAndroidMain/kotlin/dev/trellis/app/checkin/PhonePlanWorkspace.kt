package dev.trellis.app.checkin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.app.desktop.TrellisSegmented
import dev.trellis.domain.checkin.CheckInCard
import dev.trellis.domain.checkin.CheckInCommand
import kotlinx.coroutines.launch

@Composable
internal fun PhonePlanWorkspace(
    app: AppRuntime,
    backHandler: (@Composable (Boolean, () -> Unit) -> Unit)?,
    plans: @Composable () -> Unit,
) {
    val model = app.checkIns
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf(false) }
    var archive by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    val current = model.active.firstOrNull { it.id == model.phoneCardId } ?: model.active.firstOrNull()
    var back by remember(current?.id) { mutableStateOf(false) }
    RefreshCheckIns(app)
    fun edit(card: CheckInCard?, next: Panel) {
        target = card?.id
        model.error = null
        panel = next
    }
    fun leaveLibrary() {
        archive = false
        library = false
        back = false
    }
    backHandler?.invoke(model.visible && panel == null && (library || back)) { leaveLibrary() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TrellisSegmented(listOf("学习计划", "打卡"), if (model.visible) 1 else 0,
                { model.visible = it == 1; leaveLibrary() }, minTargetHeight = 48.dp)
            Spacer(Modifier.weight(1f))
            if (model.visible) {
                TextButton({ if (library) leaveLibrary() else library = true }) {
                    Text(if (library) "卡池" else "全部")
                }
                IconButton({ edit(null, Panel.EDIT) }, enabled = model.stamp.isNotEmpty()) {
                    Text("＋", Modifier.semantics { contentDescription = "新建打卡" }, fontSize = 23.sp)
                }
            }
        }
        if (!model.visible) {
            if (app.planTreeEnabled) TreeCheckIns(model, Modifier.weight(1f).fillMaxWidth(), compact = true, content = plans)
            else plans()
            return@Column
        }
        if (panel == null) model.error?.let { message ->
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton({ scope.launch { model.refresh() } }) { Text("重试") }
            }
        }
        when {
            model.stamp.isEmpty() -> if (model.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            library -> PhoneCardList(model, archive, { archive = it }) { card ->
                if (card.archived) edit(card, Panel.DETAIL)
                else { model.phoneCardId = card.id; leaveLibrary() }
            }
            current == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                CheckInIcon("leaf", MaterialTheme.colorScheme.primary, Modifier.size(52.dp))
                Text("想从今天开始坚持什么？", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.titleMedium)
                Button({ edit(null, Panel.EDIT) }) { Text("创建第一张卡片") }
                TextButton({ library = true; archive = true }) { Text("查看归档 · ${model.archived.size}") }
            }
            else -> PhoneDeck(model, current, back, { back = it }, { edit(current, it) })
        }
    }
    panel?.let { next ->
        val card = (model.active + model.archived).firstOrNull { it.id == target }
        CheckInPanel(model, card, next, { panel = it }, { panel = null }, {
            model.phoneCardId = model.active.lastOrNull()?.id
            leaveLibrary()
        })
    }
}

@Composable
private fun PhoneDeck(
    model: CheckInRuntime,
    current: CheckInCard,
    back: Boolean,
    flip: (Boolean) -> Unit,
    show: (Panel) -> Unit,
) {
    val cards = model.active
    val scope = rememberCoroutineScope()
    val index = cards.indexOfFirst { it.id == current.id }
    var request by remember(current.id) { mutableStateOf<String?>(null) }
    fun confirm(card: CheckInCard) {
        scope.launch { model.save(card, CheckInCommand.Confirm(card.today.date), card.today.date) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxWidth to maxHeight
        val compact = maxHeight < 462.dp
        fun move(delta: Int) {
            if (request != null) return
            val id = cards.getOrNull(index + delta)?.id ?: return
            flip(false)
            if (compact) model.phoneCardId = id else request = id
        }
        val swipe by rememberUpdatedState<(Int) -> Unit> { move(it) }
        @Composable fun face(card: CheckInCard) {
            val rotation by animateFloatAsState(if (back) 180f else 0f, tween(340))
            Box(Modifier.size(cardWidth, cardHeight).pointerInput(card.id) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onDragEnd = {
                        if (distance < -42.dp.toPx()) swipe(1)
                        if (distance > 42.dp.toPx()) swipe(-1)
                    },
                ) { change, amount -> distance += amount; change.consume() }
            }.graphicsLayer {
                cameraDistance = 18f * density
                rotationY = if (rotation > 90f) rotation - 180f else rotation
            }) {
                if (rotation > 90f) CheckInCardBack(card, { flip(false) }, { show(Panel.HISTORY) },
                    { show(Panel.DETAIL) }, Modifier.fillMaxSize())
                else CheckInCardFace(card, { flip(true) }, { confirm(card) }, Modifier.fillMaxSize())
            }
        }
        Column(Modifier.fillMaxSize().then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ move(-1) }, enabled = index > 0 && request == null) {
                    Text("‹", Modifier.semantics { contentDescription = "上一张" }, fontSize = 25.sp)
                }
                Text("${index + 1} / ${cards.size}", fontWeight = FontWeight.Medium)
                IconButton({ move(1) }, enabled = index < cards.lastIndex && request == null) {
                    Text("›", Modifier.semantics { contentDescription = "下一张" }, fontSize = 25.sp)
                }
                Spacer(Modifier.weight(1f))
                TextButton({ flip(!back) }) { Text(if (back) "正面" else "翻面") }
                TextButton({ show(Panel.HISTORY) }) { Text("历史") }
            }
            val base = LocalDensity.current
            val scale = minOf((viewport.first - 28.dp) / cardWidth, 1.36f,
                if (compact || cards.size == 1) 1.36f else ((viewport.second - 48.dp) / 656.dp).coerceAtLeast(.94f))
            val density = Density(base.density * scale, base.fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                if (compact || cards.size == 1) {
                    LaunchedEffect(Unit) { request = null }
                    Spacer(Modifier.height(16.dp))
                    key(current.id) { face(current) }
                } else {
                    key(viewport) {
                        CheckInPool(cards, true, ::confirm, Modifier.fillMaxWidth().heightIn(max = 658.dp).fillMaxHeight(),
                            initialId = current.id, request = request,
                            onSettled = { id ->
                                request = null
                                if (id != current.id) {
                                    flip(false)
                                    model.phoneCardId = id
                                }
                            }, stageContent = { face(it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneCardList(
    model: CheckInRuntime,
    archive: Boolean,
    setArchive: (Boolean) -> Unit,
    open: (CheckInCard) -> Unit,
) {
    var search by remember(archive) { mutableStateOf("") }
    val cards = if (archive) model.archived else model.active
    val matches = cards.filter { it.settings.name.contains(search.trim(), true) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (archive) "已归档" else "全部打卡", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton({ setArchive(!archive) }) { Text(if (archive) "返回进行中" else "已归档 · ${model.archived.size}") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("搜索打卡") }, shape = RoundedCornerShape(16.dp))
        if (matches.isEmpty()) Text(if (search.isNotBlank()) "没有匹配的卡片" else "这里还没有卡片")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 84.dp)) {
            items(matches, key = { it.id }) { card ->
                val colors = cardPalette(card.settings.color)
                Row(Modifier.fillMaxWidth().background(colors.spine, RoundedCornerShape(14.dp))
                    .clickable { open(card) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CheckInIcon(card.settings.icon, colors.accent, Modifier.size(26.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(card.settings.name, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("连续 ${card.streak} 天 · " + if (card.canConfirm()) "待确认" else card.statusLabel(), color = colors.muted, fontSize = 12.sp)
                    }
                    if (!archive && search.isBlank() && cards.size > 1) {
                        val index = cards.indexOf(card)
                        fun move(before: String?) {
                            scope.launch { model.save(card, CheckInCommand.Move(before), card.today.date) }
                        }
                        IconButton({ move(cards[index - 1].id) }, enabled = index > 0 && !model.saving) {
                            Text("↑", Modifier.semantics { contentDescription = "上移" })
                        }
                        IconButton({ move(cards.getOrNull(index + 2)?.id) }, enabled = index < cards.lastIndex && !model.saving) {
                            Text("↓", Modifier.semantics { contentDescription = "下移" })
                        }
                    }
                }
            }
        }
    }
}
