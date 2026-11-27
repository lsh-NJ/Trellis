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
    count: Int,
    actionLabel: String,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actionEnabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(
        modifier = modifier
            .width(ListSidebarState.width)
            .fillMaxHeight()
            // A-27：侧栏内边距走阶梯（14/10 → 12/8），与页面 16 的外留白区分开。
            .padding(start = tokens.space.m, end = tokens.space.s),
    ) {
        // 表头拆两行：第一行「标题 + 计数 + 尾部动作（收起等）」，第二行放轻量动作。
        // 以前 5 个控件挤一行，220dp 最小宽度下「标题 / 新建 / 导入 / 收起」互相压（评审 D-22）。
        // 标题不再用等宽字体：中文会回退系统字体，和数字混排时字宽/字重不一致（评审 A-11）。
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(tokens.space.s))
            Text(
                count.toString(),
                style = LocalTrellisTokens.current.type.meta,
                color = LocalTrellisTokens.current.colors.ink3,
            )
            Spacer(Modifier.weight(1f))
            if (trailing != null) {
                trailing()
            }
        }
        if (onAction != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (actionEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        LocalTrellisTokens.current.colors.ink3
                    },
                    modifier = Modifier
                        .clip(ControlShape)
                        .clickable(enabled = actionEnabled, onClick = onAction)
                        // A-27：8/6 → 8/4（4 的倍数阶梯）。
                        .padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                )
            }
        } else {
            // 没有轻量动作的页面（网络 / 计划文档）也占同高一行：
            // 否则搜索框和 tab 会比「笔记 / 对话」页高约 20dp，切页时视觉跳动。
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = tokens.space.s, vertical = tokens.space.xs),
                )
            }
        }
        content()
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
