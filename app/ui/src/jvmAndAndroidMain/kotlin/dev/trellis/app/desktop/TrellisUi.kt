package dev.trellis.app.desktop

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 雾面规范里的公共零件（P1）。
 *
 * 为什么单开一个文件：这些零件的取值来自 docs/mist-glass-desktop.md §3.3，
 * 而设置页只是第一个用户。放进 Chrome.kt 会和「主题壳」的历史包袱混在一起，
 * 也很难让后面的知识库/计划页直接复用。
 *
 * 和 [ChromeListRow] / [ChromeSectionHeader] 的关系是**替换而不是并列**：
 * 新页面用这里的，老调用点逐步迁过来；两套不要在同一屏混用（行高与线的重量会不一致）。
 */

/**
 * 区段：标题行（右侧可带当前值/动作）＋ 发丝线 ＋ 内容（规范 §3.5「分组卡」的桌面形态）。
 *
 * 线宽读 [TrellisTokens.hairline]：2× 屏 0.5dp 正好 1 物理像素，1× 屏退回 1dp。
 * 颜色读 [TokenColors.rule]（同色相接的分隔线），不是卡面外沿的 edge。
 */
@Composable
internal fun TrellisSection(
    title: String,
    status: String? = null,
    /** 自定义状态槽：需要悬停展开/多行省略这类行为时用，优先于 [status]。 */
    statusContent: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    Column(Modifier.fillMaxWidth()) {
        ChromeSectionHeader(title) {
            if (statusContent != null) {
                statusContent()
            } else if (status != null) {
                Text(
                    text = status,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 420.dp),
                )
            }
            if (action != null) {
                Spacer(Modifier.width(tokens.space.xs))
                action()
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(tokens.hairline)
                .background(tokens.colors.rule),
        )
        Spacer(Modifier.height(2.dp))
        content()
    }
}

/**
 * 行：标题 + 可选说明 + 右侧控件槽，整行可点（规范 §3.3「列表行」）。
 *
 * 行高读 [TrellisTokens.rows]（32/36/40，随密度与皮肤变），选中态是「浅强调底」，
 * 悬停读 [TokenColors.hoverTint]（5%/6% 叠加）——**不改尺寸**，避免指针下的目标跑掉。
 */
@Composable
internal fun TrellisRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radius.control)
    val background = when {
        selected -> tokens.colors.accentSoft.copy(alpha = 0.30f)
        hovered && enabled && onClick != null -> tokens.colors.hoverTint
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = tokens.rows.active)
            .clip(shape)
            .background(background)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .chromeFocusRing(focused, tokens.radius.control)
            .padding(horizontal = tokens.space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(tokens.space.s),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = tokens.type.control,
                color = when {
                    !enabled -> tokens.colors.ink3
                    selected -> tokens.colors.onAccentSoft
                    else -> tokens.colors.ink
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke(this)
    }
}

/**
 * 开关：即时生效的二元（规范 §3.3）。
 *
 * 轨道 40×24、拇指 20，滑块位移 160ms（规范 §2.8 的「展开 180–240」取偏快的一端）。
 * 键盘：Tab 能聚焦、空格切换；聚焦环 2dp 强调色（规范 §3.1 的聚焦态）。
 */
@Composable
internal fun TrellisSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val trackWidth = 40.dp
    val trackHeight = 24.dp
    val thumb = 20.dp
    val pad = 2.dp
    val shape = RoundedCornerShape(tokens.radius.pill)
    val offset by animateDpAsState(
        targetValue = if (checked) trackWidth - thumb - pad * 2 else 0.dp,
        animationSpec = tween(durationMillis = if (checked) 160 else 140),
    )
    val trackColor = when {
        !enabled -> tokens.colors.sunken
        checked -> tokens.colors.accent
        hovered -> tokens.colors.ruleStrong
        else -> tokens.colors.sunken
    }
    Box(
        modifier = modifier
            .width(trackWidth)
            .height(trackHeight)
            .clip(shape)
            .background(trackColor)
            .then(
                if (focused) {
                    Modifier.border(2.dp, tokens.colors.accent, shape)
                } else {
                    Modifier.border(tokens.hairline, tokens.colors.ruleStrong, shape)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onCheckedChange(!checked) }
            .focusable(enabled)
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp &&
                    (event.key == Key.Spacebar || event.key == Key.Enter)
                ) {
                    onCheckedChange(!checked)
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(horizontal = pad)
                .offset(x = offset)
                .size(thumb)
                .clip(RoundedCornerShape(tokens.radius.pill))
                .background(if (enabled) androidx.compose.ui.graphics.Color.White else tokens.colors.ruleStrong),
        )
    }
}
