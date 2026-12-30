package dev.trellis.app.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.app.desktop.LocalTrellisTokens
import dev.trellis.app.desktop.capsuleEdgeMotion

// 移动端规范样例，放入 :app:ui 的 mobile 包后即可在 PhoneTheme 内使用。
// 复用现有的 Touch、Forest、LocalForest、LocalTrellisTokens 和 capsuleEdgeMotion。
// 始终在同一个组合位置调用，让日、周、范围共用一个动画状态。
/** 手机无轨道单选组。按加粗字宽固定各段，切换时只有下层色片移动。 */
@Composable
internal fun TracklessSegmented(items: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    val colors = LocalTrellisTokens.current.colors
    val forest = LocalForest.current
    val fill = if (forest) Color(0xCCBCE8D4) else colors.accentSoft
    val activeInk = if (forest) Forest.onSecondary else colors.accent
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = LocalTrellisTokens.current.type.control.copy(
        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
    )
    val sizes = items.map { measurer.measure(it, style, maxLines = 1).size }
    val widths = sizes.map { with(density) { maxOf(Touch, it.width.toDp() + 30.dp) } }
    val edges = widths.runningFold(0.dp) { sum, width -> sum + width }
    val pillHeight = with(density) { maxOf(30.dp, sizes.maxOf { it.height }.toDp() + 8.dp) }
    val index = selected.coerceIn(items.indices)
    val scroll = rememberScrollState()
    LaunchedEffect(index, edges, scroll.viewportSize) {
        val viewport = scroll.viewportSize
        if (viewport > 0) with(density) {
            val start = edges[index].roundToPx()
            val end = edges[index + 1].roundToPx()
            when {
                start < scroll.value -> scroll.animateScrollTo(start)
                end > scroll.value + viewport -> scroll.animateScrollTo(maxOf(0, end - viewport))
            }
        }
    }
    Box(modifier.horizontalScroll(scroll).selectableGroup(), contentAlignment = Alignment.CenterStart) {
        val motion = updateTransition(index, label = "手机滑动胶囊")
        val left by motion.animateDp(
            transitionSpec = { capsuleEdgeMotion(leading = targetState < initialState) },
            label = "起始边缘",
        ) { edges[it] }
        val right by motion.animateDp(
            transitionSpec = { capsuleEdgeMotion(leading = targetState > initialState) },
            label = "结束边缘",
        ) { edges[it + 1] }
        Box(Modifier.offset(x = left).width((right - left).coerceAtLeast(0.dp))
            .height(pillHeight).background(fill, CircleShape))
        Row {
            items.forEachIndexed { i, text ->
                val interaction = remember(text, i) { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                val pressed by interaction.collectIsPressedAsState()
                val active = i == index
                val ink by animateColorAsState(if (active) activeInk else colors.ink2, label = "选项文字")
                Box(
                    Modifier.width(widths[i]).height(maxOf(Touch, pillHeight))
                        .selectable(active, interactionSource = interaction, indication = null,
                            role = Role.Tab, onClick = { onSelect(i) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(pillHeight)
                            .then(if (focused) Modifier.border(1.dp, activeInk, CircleShape) else Modifier)
                            .background(if (pressed) colors.pressTint else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text, color = ink, style = if (active) style else style.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1)
                    }
                }
            }
        }
    }
}
