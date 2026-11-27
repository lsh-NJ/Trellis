package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 列表侧栏的共用宽度。
 *
 * 对话页的「会话」和知识库页的「笔记 / 概念」是同一类东西（左侧竖列表），
 * 所以宽度也共用一份：在任一页拖出来的宽度，切到另一页还是这个宽度。
 * 上下限定死在 220–360dp：再窄标题就只剩省略号，再宽正文会被挤成一条。
 */
internal object ListSidebarState {
    val minWidth: Dp = 220.dp
    val maxWidth: Dp = 360.dp
    val defaultWidth: Dp = 264.dp

    var width: Dp by mutableStateOf(defaultWidth)

    fun resize(delta: Dp) {
        width = (width + delta).coerceIn(minWidth, maxWidth)
    }
}

/**
 * 两个页面共用的左侧列表栏骨架：标题 + 数量 + 一个轻量动作，下面是调用方自己的搜索框/分组/列表。
 *
 * 布局上它贴左边界（导航栏右侧），右侧挨着拖拽条，中间不再套页面留白——
 * 这是「左侧贴导航栏」那条需求的实际落点。
 */
@Composable
internal fun ListSidebar(
    title: String,
    count: Int = 0,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actionEnabled: Boolean = true,
    kicker: String? = null,
    actionIcon: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = modifier
            .width(ListSidebarState.width)
            .fillMaxHeight()
            // 卡片内边距：上下左右都至少 16/12dp，标题和搜索框不再贴圆角。
            .padding(start = tokens.space.l, end = tokens.space.m, top = tokens.space.l, bottom = tokens.space.m),
    ) {
        // 表头与计划页同一套：kicker + 大标题 + 计数，动作收成右上角一个方形小按钮。
        // 不再有第二条「新建笔记」动作行——它会把搜索框往下顶 20dp，三页切起来高度不齐。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                if (kicker != null) {
                    Text(
                        kicker,
                        style = tokens.type.caption,
                        color = tokens.colors.ink3,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = tokens.type.title,
                        color = tokens.colors.ink,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (count > 0) {
                        Spacer(Modifier.width(tokens.space.s))
                        Text(
                            count.toString(),
                            style = tokens.type.meta,
                            color = tokens.colors.ink3,
                        )
                    }
                }
            }
            trailing?.invoke()
            if (onAction != null) {
                Spacer(Modifier.width(tokens.space.s))
                if (actionIcon != null) {
                    ListSidebarIconButton(actionIcon, enabled = actionEnabled, onClick = onAction)
                } else {
                    Text(
                        actionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (actionEnabled) MaterialTheme.colorScheme.primary else tokens.colors.ink3,
                        modifier = Modifier
                            .clip(ControlShape)
                            .clickable(enabled = actionEnabled, onClick = onAction)
                            .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                    )
                }
            }
        }
        Spacer(Modifier.height(tokens.space.s))
        content()
    }
}

@Composable
private fun ListSidebarIconButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.small)
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 28.dp, minHeight = 28.dp)
            .trellisContact(shape)
            .clip(shape)
            .background(tokens.colors.surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = tokens.type.meta, color = tokens.colors.ink2)
    }
}

/** 列表栏右侧的拖拽条：与目录侧栏的 OutlineSplitter 同一套手感。 */
@Composable
internal fun ListSidebarSplitter(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var active by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(8.dp)
            .fillMaxHeight()
            .pointerHoverIcon(HostPlatform.resizePointerIcon())
            .pointerInput(density) {
                detectDragGestures(
                    onDragStart = { active = true },
                    onDragEnd = { active = false },
                    onDragCancel = { active = false },
                ) { change, drag ->
                    change.consume()
                    ListSidebarState.resize(with(density) { drag.x.toDp() })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // 平时不画任何东西：8dp 命中区还在，鼠标移上去才浮出 2dp 强调条（拒绝一切线）。
        // 以前常驻 1dp 灰线，等于给每页画了一条谁也没要的分隔线。
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(
                    if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                ),
        )
    }
}

/**
 * 通栏工作台用的可拖拽分割线：9dp 拖拽带铺同色渐变，中间只画一条发丝线。
 *
 * 卡与卡之间不再留缝，分割线自己承担「看得见的分界 + 可拖拽热区」两件事；
 * 宽度限制由调用页的 [ListSidebarState]/`MarkdownSidebarState` 负责。
 */
@Composable
internal fun PaneDivider(onDrag: (Dp) -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalTrellisTokens.current
    val density = LocalDensity.current
    var active by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 12.dp)
            .width(9.dp)
            .background(Brush.verticalGradient(listOf(tokens.colors.panelTop, tokens.colors.panelBottom)))
            .pointerHoverIcon(HostPlatform.resizePointerIcon())
            .pointerInput(density) {
                detectDragGestures(
                    onDragStart = { active = true },
                    onDragEnd = { active = false },
                    onDragCancel = { active = false },
                ) { change, drag ->
                    change.consume()
                    onDrag(with(density) { drag.x.toDp() })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(tokens.hairline)
                .background(if (active) MaterialTheme.colorScheme.primary else tokens.colors.rule),
        )
    }
}

/**
 * 两种列表行共用的底：46dp 高、4dp 圆角、选中浅主色底、hover 淡底。
 * 选中态左侧的 2dp 主色竖条由 [ListRowSelectionBar] 画，行内布局各自保留。
 */
@Composable
internal fun Modifier.listRowSurface(selected: Boolean, hovered: Boolean): Modifier {
    val tokens = LocalTrellisTokens.current
    // 侧栏是「背景块」（淡主题色），行是它上面唯一可交互的东西：
    // 选中 = 纯白（跟背景块拉开一档），hover = 半透明白，未选中 = 透明。
    // 不再用主题淡色块 + 左侧竖条：那条竖条本身也是一条线。
    val background = when {
        selected -> tokens.colors.surface
        hovered -> tokens.colors.surface.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    return this
        // A-30：46dp 是行高下限，不锁死 —— 大字号下标题+副标题两行会超过 46dp，
        // 固定高度会把副标题裁掉；改 defaultMinSize 后行高只长不裁。
        .defaultMinSize(minHeight = 46.dp)
        .clip(RoundedCornerShape(tokens.radius.control))
        .background(background)
}

/**
 * 选中行的左侧竖条——**已停用**。
 *
 * 它本质上是画了一条 2dp 的线，和「拒绝一切线」冲突；选中的表达已经交给
 * 整行纯白背景（见 [listRowSurface]）。函数保留成空实现，调用点不用改。
 */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun ListRowSelectionBar(selected: Boolean) = Unit
