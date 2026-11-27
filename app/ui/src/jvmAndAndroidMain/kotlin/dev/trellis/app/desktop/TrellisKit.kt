package dev.trellis.app.desktop

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// 组件模板：两条轴决定一切
// ---------------------------------------------------------------------------

/**
 * 组件只有两种**填充**。
 *
 * - [Raised]（立体）：比所在背景亮。白/近白。用于「要强调、能点、是内容主体」的东西。
 * - [Flat]（非立体）：与背景同层级，靠色差（凹槽色/淡强调色）区分，绝不比背景亮。
 *   用于「托着别的组件」的容器、说明块、状态条。
 *
 * 这条来自用户的定调：整屏只有「背景」和「组件」，而组件自己也能当背景；
 * 立体与否只决定**填充**，不决定圆角。
 */
internal enum class SurfaceKind { Raised, Flat }

/**
 * 组件的**形状**，由内容形态决定，和上面那条轴完全独立。
 *
 * - [SingleLine]：内容只有一行、且不内嵌别的组件 → 两端半圆（胶囊）。
 *   半圆的实质是「半径 ≥ 高度一半」，单行元素高度固定，收成胶囊才不显方。
 * - [Block]：多行文字 / 内含子组件 → 卡片圆角（radius.card）。
 *   多行元素高度翻倍，再用半圆会被文字顶成椭圆。
 * - [Micro]：色点、进度条端、迷你标签 → radius.micro。
 * - [FollowsContent]：容器（凹槽、面板）自己不决定形状，跟着里面的东西走。
 */
internal enum class ContentShape { SingleLine, Block, Micro, FollowsContent }

/** 判定表的**唯一实现**：形状 → 圆角。所有组件都必须走这里，不许自己写 50% / 14dp。 */
internal fun trellisRadius(shape: ContentShape, radius: TokenRadius): Dp = when (shape) {
    ContentShape.SingleLine -> radius.pill
    ContentShape.Block -> radius.card
    ContentShape.Micro -> radius.micro
    // 容器默认按「卡片」兜底：真实调用点必须显式传内容形状。
    ContentShape.FollowsContent -> radius.card
}

/** 填充的**唯一实现**：立体/非立体 → 颜色。非立体的底色一定不比背景亮。 */
internal fun trellisFill(kind: SurfaceKind, colors: TokenColors): Color = when (kind) {
    SurfaceKind.Raised -> colors.surface
    SurfaceKind.Flat -> colors.sunken
}

/**
 * 组件模板：按两条轴画一块面。
 *
 * 页面里应该只出现这样一行：
 *   TrellisSurface(SurfaceKind.Raised, ContentShape.SingleLine) { Text("保存") }
 * ——填充和圆角都由这里决定，页面没有机会自己发挥。
 */
@Composable
internal fun TrellisSurface(
    kind: SurfaceKind,
    shape: ContentShape,
    modifier: Modifier = Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    content: @Composable () -> Unit,
) {
    val tokens = LocalTrellisTokens.current
    val radius = trellisRadius(shape, tokens.radius)
    val fill = trellisFill(kind, tokens.colors)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(fill)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
/**
 * 雾面组件库（v2：阴影切模块，不用线）。
 *
 * 规则来自用户 2026-11-24 的判断：曲线和细线在屏幕上都会像素化，所以**边界一律靠阴影**，
 * 而且明暗关系是相对的：
 *
 *  - **浅色 = 凸起**：比它的父层更亮，阴影往外投；
 *  - **深色 = 凹陷**：比父层更暗，阴影往自己里打（顶部压暗 + 底部微亮）；
 *  - **要着重表现的那块一定相对更浅**；
 *  - 深色主题反过来用浅色块做分割（暗底上再暗就没有层次了），此时阴影往外投。
 *
 * 于是同一套组件在深浅两套里都成立，只是「谁更亮」的方向不同。
 */

// ---------------------------------------------------------------------------
// 阴影工具
// ---------------------------------------------------------------------------

/**
 * 凸起：**不投影**。
 *
 * 用户定的规则：立体感只靠色阶（浅色=凸起、深色=凹陷），投影一律不要。
 * 原来这里画的是自绘多层投影；现在保留函数签名，方便调用点不散架，
 * 但直接返回 this —— 谁再想加阴影，得先过这条注释。
 */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun Modifier.trellisRaised(elevation: Dp, shape: Shape): Modifier = this

/**
 * 自绘投影。
 *
 * 为什么不用 Modifier.shadow：Compose 的阴影只按 elevation 算强度，**颜色 alpha 被忽略**
 * （实测把 alpha 从 0.18 调到 0.30，像素剖面一模一样），而且模糊半径被压得很窄——
 * 边缘只有一条 26px 的带子，眼睛读成「一条线」，正是要避免的。
 *
 * 这里的做法：把阴影切成 [layers] 个**互不重叠的环**，由外向内、半径递减、不透明度递增，
 * 叠出来的就是高斯衰减。每环单独绘制，所以总不透明度可精确控制（不会层叠变黑）。
 */
internal fun Modifier.trellisShadow(
    color: Color,
    blur: Dp,
    offsetY: Dp,
    shape: Shape,
    layers: Int = 12,
): Modifier = drawBehind {
    val blurPx = blur.toPx()
    if (blurPx <= 0.5f) return@drawBehind
    val base = shape.createOutline(size, layoutDirection, this)
    val radius = when (base) {
        is Outline.Rounded -> base.roundRect.topLeftCornerRadius
        else -> CornerRadius.Zero
    }
    val dy = offsetY.toPx()
    fun ring(grow: Float, innerGrow: Float): Path {
        val outer = Path().apply {
            addRoundRect(
                RoundRect(
                    left = -grow,
                    top = -grow + dy,
                    right = size.width + grow,
                    bottom = size.height + grow + dy,
                    topLeftCornerRadius = CornerRadius(radius.x + grow),
                    topRightCornerRadius = CornerRadius(radius.y + grow),
                    bottomRightCornerRadius = CornerRadius(radius.x + grow),
                    bottomLeftCornerRadius = CornerRadius(radius.y + grow),
                ),
            )
        }
        val inner = Path().apply {
            addRoundRect(
                RoundRect(
                    left = -innerGrow,
                    top = -innerGrow + dy,
                    right = size.width + innerGrow,
                    bottom = size.height + innerGrow + dy,
                    topLeftCornerRadius = CornerRadius(radius.x + innerGrow),
                    topRightCornerRadius = CornerRadius(radius.y + innerGrow),
                    bottomRightCornerRadius = CornerRadius(radius.x + innerGrow),
                    bottomLeftCornerRadius = CornerRadius(radius.y + innerGrow),
                ),
            )
        }
        return Path.combine(PathOperation.Difference, outer, inner)
    }
    for (i in layers downTo 1) {
        val t = i / layers.toFloat()
        val growOuter = blurPx * t
        val growInner = blurPx * ((i - 1) / layers.toFloat())
        // 越靠外越淡，(1-t)^2 让衰减接近高斯而不是线性
        val alpha = color.alpha * (1f - t) * (1f - t)
        if (alpha <= 0.002f) continue
        drawPath(ring(growOuter, growInner), color.copy(alpha = alpha))
    }
}

/**
 * 接触影（v3.1）：可点控件贴地的那一层。
 *
 * 只允许挂在按钮、动作片、chip、计时钮、复选框载体这类「能点的小东西」上。
 * 内容块（卡片、面板、右栏）**不许用**——块的边界仍旧靠色阶，这是 v3 的底线；
 * ShadowContractTest 会拦住误用。
 */
@Composable
internal fun Modifier.trellisContact(shape: Shape): Modifier {
    val t = LocalTrellisTokens.current
    return this
        .trellisShadow(
            color = t.colors.shadowContact,
            blur = t.shadow.contact.blur,
            offsetY = t.shadow.contact.offsetY,
            shape = shape,
            layers = t.shadow.contact.layers,
        )
        .trellisTopRim(shape, t.colors.shadowContactRim)
}

/**
 * 浮层影（v3.1）：对话框、菜单、Toast 专用。
 *
 * 双层：一层 32dp 的大气层 + 一层 6dp 的贴地影。内容块不许用。
 */
@Composable
internal fun Modifier.trellisOverlay(shape: Shape): Modifier {
    val t = LocalTrellisTokens.current
    return this
        .trellisShadow(
            color = t.colors.shadowOverlay,
            blur = t.shadow.overlay.blur,
            offsetY = t.shadow.overlay.offsetY,
            shape = shape,
            layers = t.shadow.overlay.layers,
        )
        .trellisShadow(
            color = t.colors.shadowOverlayNear,
            blur = t.shadow.overlayNear.blur,
            offsetY = t.shadow.overlayNear.offsetY,
            shape = shape,
            layers = t.shadow.overlayNear.layers,
        )
}

/** 顶部 2dp 软高光：替代硬内描边，让控件顶面有一点点「被光扫到」。 */
private fun Modifier.trellisTopRim(shape: Shape, color: Color): Modifier = drawWithContent {
    drawContent()
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply {
        when (outline) {
            is Outline.Rectangle -> addRect(outline.rect)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Generic -> addPath(outline.path)
        }
    }
    clipPath(path) {
        drawRect(
            brush = Brush.verticalGradient(listOf(color, Color.Transparent), 0f, 2.dp.toPx()),
            topLeft = Offset.Zero,
            size = Size(size.width, 2.dp.toPx()),
        )
    }
}

/**
 * 凹陷：顶部压暗 + 底部微亮的「槽感」，不画线。
 *
 * Compose 没有现成的 inset shadow，这里按形状裁出路径，在顶部画一层竖向渐变（深→透明），
 * 底部画一条更淡的反向渐变（亮），读起来就是一块被摁进去的槽。
 */
internal fun Modifier.trellisSunken(inner: Color, blur: Dp, shape: Shape): Modifier =
    drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path()
        when (outline) {
            is Outline.Rectangle -> path.addRect(outline.rect)
            is Outline.Rounded -> path.addRoundRect(outline.roundRect)
            is Outline.Generic -> path.addPath(outline.path)
        }
        clipPath(path) {
            // 上下对称：顶部压暗、底部同样压暗，等价于「从两侧同时往里收」。
            // 之前底部用的是白色高光，上重下轻，读起来像槽是斜的——这就是「不均衡」。
            val h = blur.toPx()
            drawRect(
                brush = Brush.verticalGradient(listOf(inner, Color.Transparent), 0f, h),
                topLeft = Offset.Zero,
                size = Size(size.width, h),
            )
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, inner), size.height - h, size.height),
                topLeft = Offset(0f, size.height - h),
                size = Size(size.width, h),
            )
        }
    }

// ---------------------------------------------------------------------------
// 1. 卡片分组
// ---------------------------------------------------------------------------

/**
 * 分组卡：一整块比页面底更亮的面 + 外投影，**没有描边**。
 *
 * 卡内的行也不再画分隔线——一行与一行之间靠内边距和内容本身区分；
 * 选中/悬停时给整行铺一层极淡的面，这是「面」的变化，不是「线」。
 */
@Composable
internal fun TrellisCardGroup(
    modifier: Modifier = Modifier,
    /**
     * v3.2：卡片外沿是否画 0.5dp 发丝线（`colors.edge`）。
     *
     * 默认关闭，按页面分批启用；计划页作为样片级样板先开。
     * 线只负责「把卡面从底上切出来」，不承担层级——层级仍旧靠色阶，控件才用接触影。
     */
    outlined: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalTrellisTokens.current
    val shape = RoundedCornerShape(t.radius.overlay + 2.dp)
    val base = modifier
        .fillMaxWidth()
        .trellisRaised(t.elevation.card, shape)
        .clip(shape)
        .background(t.colors.surface)
    Column(
        modifier = if (outlined) base.border(t.hairline, t.colors.edge, shape) else base,
        content = content,
    )
}

/**
 * 横向分割线（v3.2）：同层数据块 / 侧栏底栏之间，0.5dp。
 *
 * 不是卡片外框，也不是每一行都画；只在「一眼需要分组」的地方用。
 */
@Composable
internal fun TrellisDivider(modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val t = LocalTrellisTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .height(t.hairline)
            .background(if (color == Color.Unspecified) t.colors.rule else color),
    )
}

/** 纵向分割线：指标条这类并排数据格之间，0.5dp。 */
@Composable
internal fun TrellisVerticalDivider(modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val t = LocalTrellisTokens.current
    Box(
        modifier
            .fillMaxHeight()
            .width(t.hairline)
            .background(if (color == Color.Unspecified) t.colors.rule else color),
    )
}

/** 卡内行：图标气泡 + 标题（+ 说明）+ 右侧值 + chevron。没有分隔线。 */
@Composable
internal fun TrellisCardRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    icon: KitIcon? = null,
    iconTint: Color? = null,
    valueColor: Color? = null,
    showChevron: Boolean = false,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val t = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val tint = iconTint ?: t.colors.accent
    val shape = RoundedCornerShape(t.radius.card)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(t.rows.active + 12.dp)
            .padding(horizontal = t.space.s)
            .clip(shape)
            .background(
                when {
                    selected -> t.colors.accentSoft.copy(alpha = 0.35f)
                    hovered && onClick != null -> t.colors.hoverTint
                    else -> Color.Transparent
                },
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .chromeFocusRing(focused, t.radius.card)
            .padding(horizontal = t.space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            // 样张里的图标是**圆形**色块（不是方角），而且按组换色，所以这里只吃 iconTint。
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(t.radius.pill))
                    .background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon.vector(),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(t.space.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = t.type.control, color = t.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = t.type.meta, color = t.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            trailing(this)
        } else if (value != null) {
            Spacer(Modifier.width(t.space.s))
            Text(value, style = t.type.meta, color = valueColor ?: t.colors.ink3, maxLines = 1)
            if (showChevron) {
                Spacer(Modifier.width(t.space.xs))
                Text("›", style = t.type.meta, color = t.colors.ink3)
            }
        } else if (showChevron) {
            Spacer(Modifier.width(t.space.s))
            Text("›", style = t.type.meta, color = t.colors.ink3)
        }
    }
}

// ---------------------------------------------------------------------------
// 2. 滑动胶囊
// ---------------------------------------------------------------------------

/**
 * 分段选择器：**一块凹槽 + 一块凸起的胶囊**，没有描边。
 *
 * 深浅两套的差别全在「谁更亮、阴影往哪打」：
 *  - 浅色底：槽比底暗（凹陷），内阴影往槽里打；胶囊比槽亮（凸起），外阴影投在槽里；
 *  - 深色底：暗底上再暗就没有层次，所以槽比底亮（用浅色块做分割），阴影往外投；
 *    胶囊再比槽亮一档，阴影投回槽里。
 */
@Composable
internal fun TrellisSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalTrellisTokens.current
    val dark = t.colors.bg.luminance() < 0.5f
    val shape = RoundedCornerShape(t.radius.pill)
    // 槽与胶囊之间要留出可见的缝：样张里胶囊高度约是槽的 0.7，所以 38 的槽给 6 的内边距。
    val pad = 6.dp
    val trackFill = if (dark) t.colors.surface else t.colors.sunken
    // 深色下画面整体偏暗，胶囊要提得更明显才「凸得起来」；浅色下白胶囊 vs 灰槽已经够。
    val pillFill = if (dark) lerp(t.colors.surface, Color.White, 0.26f) else t.colors.surfaceRaised

    // 槽**不铺满整行**：按每段文字的实际宽度 + 内边距算，整条槽跟着收缩。
    // 铺满时每段都被拉得很宽，读起来像工具栏，而不是「在这几个里选一个」。
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val segmentWidths = options.map { label ->
        val textWidth = measurer.measure(label, style = t.type.control).size.width
        with(density) { (textWidth.toDp() + segmentPadding * 2).coerceAtLeast(minSegmentWidth) }
    }
    val trackWidth = segmentWidths.fold(0.dp) { acc, w -> acc + w }

    Row(
        modifier = modifier
            .height(38.dp)
            // 槽不带任何阴影：它只是一块比页面底色深（浅色）或浅（深色）的平块。
            // 层级由「槽 vs 底」「胶囊 vs 槽」的明暗差表达，再加胶囊自己那层投影就够。
            .clip(shape)
            .background(trackFill)
            .padding(pad),
    ) {
        Box(Modifier.width(trackWidth).fillMaxHeight()) {
            val offsetX by animateDpAsState(
                targetValue = segmentWidths.take(selectedIndex).fold(0.dp) { acc, w -> acc + w },
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f),
                label = "segmented",
            )
            // 胶囊：比槽更亮 + 阴影投进槽
            Box(
                Modifier
                    .offset(x = offsetX)
                    .width(segmentWidths.getOrElse(selectedIndex) { segmentWidths.first() })
                    .fillMaxHeight()
                    .trellisRaised(t.elevation.pill, shape)
                    .clip(shape)
                    .background(pillFill),
            )
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { index, label ->
                    Box(
                        modifier = Modifier
                            .width(segmentWidths[index])
                            .fillMaxHeight()
                            .clip(shape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = t.type.control,
                            color = if (index == selectedIndex) t.colors.ink else t.colors.ink3,
                            fontWeight = if (index == selectedIndex) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 分段文字左右各留的空白。 */
private val segmentPadding = 16.dp

/** 单段最小宽度：两个字（如「小」「日」）也不至于缩成一个点。 */
private val minSegmentWidth = 56.dp

// ---------------------------------------------------------------------------
// 3. 警告 / 提示模块
// ---------------------------------------------------------------------------

internal enum class TrellisNoticeLevel { Info, Warn, Danger }

/** 提示模块：带色块 + 柔和外投影，同样不画边框。 */
@Composable
internal fun TrellisNotice(
    level: TrellisNoticeLevel,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalTrellisTokens.current
    val dark = t.colors.bg.luminance() < 0.5f
    val tint = when (level) {
        TrellisNoticeLevel.Info -> t.colors.accent
        TrellisNoticeLevel.Warn -> t.colors.warn
        TrellisNoticeLevel.Danger -> t.colors.danger
    }
    val shape = RoundedCornerShape(t.radius.card)
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 扁平：警告已经脱离「浅色凸显内容」的体系，不参与高程——
            // 它靠色相本身被看见，压一层阴影反而像可以点开的卡片。
            .clip(shape)
            .background(tint.copy(alpha = if (dark) 0.16f else 0.13f))
            .padding(t.space.l),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(t.radius.pill))
                    .background(tint.copy(alpha = if (dark) 0.30f else 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (level == TrellisNoticeLevel.Info) "i" else "!",
                    style = t.type.meta,
                    color = if (dark) lerp(tint, Color.White, 0.18f) else tint,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(t.space.s))
            Text(
                title,
                style = t.type.control,
                color = if (dark) lerp(tint, Color.White, 0.18f) else tint,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(t.space.s))
        content()
    }
}

/** 提示块里的正文：块底带色，必须用正文墨色（ink2 在这个底上只有 4.15–4.30:1）。 */
@Composable
internal fun TrellisNoticeText(text: String) {
    val t = LocalTrellisTokens.current
    Text(text, style = t.type.meta, color = t.colors.ink)
}

// ---------------------------------------------------------------------------
// 4. 按钮
// ---------------------------------------------------------------------------

internal enum class TrellisButtonKind { Primary, Tonal, Solid, Ghost, Danger }

/**
 * 胶囊按钮：五种层级，全部无描边。
 *
 * 「实心」只给 Primary；Solid 是比底更亮的浅块 + 投影（凸起），Tonal 是淡强调底，
 * Ghost 只有文字。按下/悬停只改底色，不改尺寸。
 */
@Composable
internal fun TrellisButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: TrellisButtonKind = TrellisButtonKind.Solid,
    enabled: Boolean = true,
    height: Dp = 36.dp,
) {
    val t = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(t.radius.pill)
    val base = when (kind) {
        TrellisButtonKind.Primary -> t.colors.accent
        TrellisButtonKind.Tonal -> t.colors.accent.copy(alpha = 0.14f)
        TrellisButtonKind.Solid -> t.colors.surfaceRaised
        TrellisButtonKind.Ghost -> Color.Transparent
        TrellisButtonKind.Danger -> t.colors.danger
    }
    val contentColor = when (kind) {
        TrellisButtonKind.Primary -> t.colors.onAccent
        TrellisButtonKind.Tonal -> t.colors.accent
        TrellisButtonKind.Solid -> t.colors.ink
        TrellisButtonKind.Ghost -> t.colors.accent
        TrellisButtonKind.Danger -> Color.White
    }
    val fill = when {
        !enabled -> t.colors.sunken
        hovered -> blendTowards(base, contentColor, 0.06f)
        else -> base
    }
    Box(
        modifier = modifier
            .height(height)
            .then(
                if (kind == TrellisButtonKind.Solid || !enabled) {
                    Modifier.trellisRaised(t.elevation.card, shape)
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(fill)
            .then(if (focused) Modifier.trellisFocusRing(t.colors.accent, shape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .padding(horizontal = t.space.l),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = t.type.control,
            color = if (enabled) contentColor else t.colors.ink3,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 聚焦环：**唯一允许的「线」**，因为键盘焦点必须一眼看见（无障碍要求）。 */
internal fun Modifier.trellisFocusRing(color: Color, shape: Shape): Modifier =
    drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path()
        when (outline) {
            is Outline.Rectangle -> path.addRect(outline.rect)
            is Outline.Rounded -> path.addRoundRect(outline.roundRect)
            is Outline.Generic -> path.addPath(outline.path)
        }
        clipPath(path) {
            drawRect(color = color, topLeft = Offset.Zero, size = Size(size.width, 2.dp.toPx()))
            drawRect(
                color = color,
                topLeft = Offset(0f, size.height - 2.dp.toPx()),
                size = Size(size.width, 2.dp.toPx()),
            )
        }
    }

/** 把 fg 以 t 比例混进 base（悬停的轻微位移，不改变透明度语义）。 */
private fun blendTowards(base: Color, fg: Color, t: Float): Color = Color(
    red = base.red + (fg.red - base.red) * t,
    green = base.green + (fg.green - base.green) * t,
    blue = base.blue + (fg.blue - base.blue) * t,
    alpha = base.alpha,
)
