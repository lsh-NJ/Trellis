package dev.trellis.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 分段控件：一组互斥视图/筛选的切换（活动页「日视图 / 范围总览 / …」用）。
 *
 * 和 [ChromeChip] 的区别是语义：chip 是「可多选的标签」，分段是「单选、且当前选中项
 * 必须一眼看出来」——所以选中段不是浅色药丸，而是实心底 + 强调文字，整组共用一条描边。
 */
@Composable
internal fun ChromeSegmented(
    segments: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    Row(
        modifier = modifier
            .clip(shape)
            .border(1.dp, tokens.colors.rule, shape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        segments.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interaction = remember(label) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(
                        when {
                            selected -> tokens.colors.accent
                            hovered -> tokens.colors.sunken
                            else -> Color.Transparent
                        },
                    )
                    .hoverable(interaction)
                    // A-31：分段是「单选」，用 selectable（role=Tab、selected 态进语义树），
                    // 不再用无语义的 clickable；键盘空格/回车能切换，读屏能报「已选中」。
                    .selectable(
                        selected = selected,
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .semantics { stateDescription = if (selected) "已选中" else "未选中" }
                    // A-17：分段也是单选命中区，原来 compact 密度下只有 28dp；统一到 ≥40dp。
                    .defaultMinSize(minHeight = tokens.rows.active.coerceAtLeast(MinHitTarget))
                    .padding(horizontal = tokens.space.l, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = tokens.type.control,
                    color = if (selected) tokens.colors.onAccent else tokens.colors.ink2,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 宿主自己的外壳组件。
 *
 * 为什么不用 M3 的 Button / TextField：它们把高度、圆角、内边距、悬停态都写死了，
 * 主题只能换颜色；而「Bento」这类风格要的是方角、细边、等宽小标、以及和卡片同一套圆角。
 * 这些组件只取 MaterialTheme 的语义色（由主题包控制），几何量用下面这组固定规则：
 *
 * - 控件高度 44dp（桌面端可点区底线），圆角 6dp，描边 1dp；
 * - 描边色：浅色主题 #8E897C（对纸底 3.4:1，刚好过非文本对比度），暗色主题取 onSurfaceVariant；
 * - 页面内元素零投影，阴影只留给浮层（日历、菜单）。
 *
 * 迁移策略：新代码一律用 Chrome*；老代码遇到一个换一个，不再往 M3 默认外观上加补丁。
 */

/** 控件统一高度：低于 44 的点击目标在触摸屏上会漏点。 */
internal val ControlHeight: Dp = 44.dp

/**
 * 交互元素的命中区下限（40dp，A-17）。
 *
 * 视觉尺寸可以更小（选择片视觉 28dp、文字按钮只有一行字），但**可点区域**不能低于
 * 40dp：评审实测 28/32/40/44 四档并存，最小的那几档正好是任务行尾图标和选择片。
 * 组件做法是「视觉元素居中 + 上下补命中垫片」，补出来的高度只影响可点范围，
 * 不改字形也不改描边。
 */
internal val MinHitTarget: Dp = 40.dp

/** 控件统一圆角：和卡片区分开一档，又不至于变成胶囊。 */
internal val ControlShape =
    androidx.compose.foundation.shape.RoundedCornerShape(CONTROL_RADIUS_DP.dp)

/**
 * 控件圆角的默认值（4dp），和 [ChromeStyle.controlRadius] 的默认值一致。
 *
 * 为什么这里仍是常量而不是从 [LocalTrellisTokens] 取：`ControlShape` 被 12 个文件
 * 34 处引用，改成 `@Composable fun controlShape()` 会让这一轮铺到整个界面。
 * 批 2 统一组件时一起迁；在这之前以「默认主题的圆角」为准，主题包自己的
 * `controlRadius` 只在读取 tokens 的地方生效（如 [AppTheme] 的 M3 Shapes）。
 */
private const val CONTROL_RADIUS_DP = 4

/** 控件边界色：比卡片边线深，但比正文浅——「能点」和「只是分隔」要能看出来。 */
@Composable
private fun controlBorder(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.4f
    return if (dark) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    } else {
        Color(0xFF8E897C)
    }
}

/**
 * B-10：按钮的配色（纯函数，可单测）。
 *
 * 以前禁用只是把文字压到 0.4 alpha，底还是满色主色 —— 看起来像「能点但颜色怪」，
 * 用户点下去没反应才知道是禁用的。现在禁用态整块降为中性：
 *  - 实心按钮：`surfaceVariant` 凹底 + 发丝线描边；
 *  - 文字：`ink3` 角色（≥4.5:1，不用 alpha 压暗，A-05 的规则同样适用于禁用态）。
 * 危险按钮在禁用时也不再是红色（不可执行的动作不该继续报警）。
 */
internal data class ButtonPaint(val background: Color, val text: Color)

internal fun chromeButtonPaint(
    enabled: Boolean,
    filled: Boolean,
    destructive: Boolean,
    pressed: Boolean,
    hovered: Boolean,
    scheme: androidx.compose.material3.ColorScheme,
    tokens: TokenColors,
): ButtonPaint {
    if (!enabled) {
        return ButtonPaint(
            background = if (filled) scheme.surfaceVariant else Color.Transparent,
            text = tokens.ink3,
        )
    }
    val accent = if (destructive) scheme.error else scheme.primary
    val background = when {
        filled && pressed -> accent.copy(alpha = 0.82f)
        filled && hovered -> accent.copy(alpha = 0.92f)
        !filled && pressed -> accent.copy(alpha = 0.12f)
        !filled && hovered -> accent.copy(alpha = 0.06f)
        filled -> accent
        // 去掉描边后，无填充按钮靠一层很淡的强调底保持「这是可点的」。
        else -> accent.copy(alpha = 0.07f)
    }
    val text = when {
        destructive && filled -> scheme.onError
        destructive -> accent
        filled -> scheme.onPrimary
        else -> accent
    }
    return ButtonPaint(background = background, text = text)
}

@Composable
internal fun ChromeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true,
    mono: Boolean = false,
    /** 破坏性操作（彻底删除、清空）：底色用 error，别再和「取消」长得一模一样。 */
    destructive: Boolean = false,
) {
    // 自己处理交互态：`clickable` 的涟漪在方角细边的语言里太软，
    // 而且鼠标产品更需要「悬停就变色、按下再压一档」这种即时反馈。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val tokens = LocalTrellisTokens.current
    val paint = chromeButtonPaint(
        enabled = enabled,
        filled = filled,
        destructive = destructive,
        pressed = pressed,
        hovered = hovered,
        scheme = MaterialTheme.colorScheme,
        tokens = tokens.colors,
    )
    // C16 + 单行规则：按钮都是单行文字，所以两端是**半圆**（胶囊形），
    // 和 chip、动作片、滑动胶囊同一套；不再各处写死 4dp。
    // 同时去掉 1dp 描边：无填充的按钮改用淡强调底表达「可点」，靠明暗而不是线。
    val shape = RoundedCornerShape(trellisRadius(ContentShape.SingleLine, tokens.radius))
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = ControlHeight)
            .trellisContact(shape)
            .clip(shape)
            .background(paint.background)
            .chromeFocusRing(focused)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = tokens.space.l, vertical = tokens.space.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = paint.text,
            fontFamily = if (mono) AppFonts.mono else null,
        )
    }
}

/**
 * 对勾：完成状态的艺术化提示。
 *
 * 评审 §4.3 说完成态只有「面变浅 + 删除线」，读起来像禁用而不是做完。这里沿「短臂下探 →
 * 长臂上甩」两段线直接画一笔对勾（圆头圆角），颜色取主题的荧光笔色（mark）——它是唯一
 * 「奖赏」语义的颜色。16/24/32dp 用同一套比例，缩到任务行里也是清清楚楚一个勾。
 */
@Composable
internal fun CheckMark(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = LocalTrellisTokens.current.colors.mark,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = this.size.minDimension * 0.17f
        drawLine(
            color = tint,
            start = Offset(w * 0.10f, h * 0.52f),
            end = Offset(w * 0.38f, h * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.84f),
            end = Offset(w * 0.92f, h * 0.16f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * 勾选框：任务行和计划节点行共用同一个。
 *
 * 视觉框 20dp、命中区 44dp —— 勾选是行里最常点的动作，不能只有 20px。
 * 换主题只换语义色（accentSoft/accent/onAccentSoft），形状和命中区不变。
 */
@Composable
internal fun ChromeCheckbox(
    checked: Boolean,
    onCheckedChange: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = LocalTrellisTokens.current
    val shape = RoundedCornerShape(tokens.radius.control)
    val hit = tokens.rows.active.coerceAtLeast(MinHitTarget)
    // A-30：方框原来写死 20dp，主题 1.2 × 系统字号 1.15 时 ✓（meta 行高≈24.8dp）会被裁掉。
    // 现在方框边长取「20dp 与 ✓ 行高的较大者」，字号再大也只长不裁。
    val visualSide = textFittingMinHeight(
        style = tokens.type.meta,
        fontScale = LocalDensity.current.fontScale,
        floor = 20.dp,
    )
    Box(
        modifier = modifier
            .size(hit)
            // A-31：勾选框是「开关」，用 toggleable（role=Checkbox、checked 态进语义树）；
            // 空格/回车可以切换，读屏会报「已勾选/未勾选」。以前是无 role 的 clickable。
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onCheckedChange() },
            )
            .semantics { stateDescription = if (checked) "已勾选" else "未勾选" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                // 只给下限，不锁死高度：大字号下跟随文字行高。
                .defaultMinSize(minWidth = visualSide, minHeight = visualSide)
                .clip(shape)
                .background(if (checked) tokens.colors.accentSoft else tokens.colors.surface)
                .border(1.dp, if (checked) tokens.colors.accent else tokens.colors.ink3, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Text("✓", style = tokens.type.meta, color = tokens.colors.onAccentSoft, maxLines = 1)
            }
        }
    }
}
/**
 * 单行输入框。
 *
 * 用 [BasicTextField] 而不是 M3 OutlinedTextField：后者最小高度写死 56dp，
 * 44dp 的控件根本压不下去，而这里的高度是全局规则的一部分。
 */
@Composable
internal fun ChromeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    singleLine: Boolean = true,
) {
    // 聚焦时描边换成主色：BasicTextField 默认没有焦点提示，
    // 多开几个窗口之后，用户会不知道键盘现在打在哪个框里。
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // 输入框是「立体 + 单行」的组合：单行半圆、多行走卡片圆角，由模板判定。
    val fieldShape = RoundedCornerShape(
        trellisRadius(if (singleLine) ContentShape.SingleLine else ContentShape.Block, tokens.radius),
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .defaultMinSize(minHeight = ControlHeight)
            .clip(fieldShape)
            // 输入框是**功能组件**：在主题底色上给纯白，靠明暗读成「一块抬起来的东西」。
            // 平时不描边；聚焦时才加一圈强调描边——键盘焦点必须一眼看见。
            .background(tokens.colors.surface)
            .then(
                if (focused) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, fieldShape) else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        enabled = enabled,
        singleLine = singleLine,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyMedium.merge(
            TextStyle(color = MaterialTheme.colorScheme.onSurface),
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        // A-05：占位符是「文字」，不用 alpha 压暗，走 ink3 角色（对表面 ≥4.5:1）。
                        color = tokens.colors.ink3,
                    )
                }
                inner()
            }
        },
    )
}

/**
 * 二级页的头部：一条返回箭头贴在标题左边，副标题在标题下面。
 *
 * 之前是「标题 → 副标题 → 一行小小的『← 返回设置』」，返回按钮在正文流里、字号和说明文字一样大，
 * 看着像脚注而不是出口；现在统一成标题左侧的方形按钮（44dp 命中区，箭头跟标题同档字级）。
 * 右侧留 [trailing]，给「打开插件目录」这类页级动作。
 *
 * A-25：箭头原来是 headlineMedium（28sp），比标题（titleLarge 22sp）还大 —— 一个返回符号
 * 成了页面上最重的元素。现在标题统一用 `tokens.type.page`（一级/二级页同一档），
 * 箭头取它的 0.9 倍（约 18sp），永远小于标题。
 */
@Composable
internal fun ChromeSecondaryHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(ControlShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "←",
                style = tokens.type.page.copy(fontSize = tokens.type.page.fontSize * 0.9f),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(tokens.space.s))
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.page, color = tokens.colors.ink)
            if (subtitle != null) {
                Spacer(Modifier.height(tokens.space.xs))
                Text(
                    subtitle,
                    style = tokens.type.meta,
                    color = tokens.colors.ink3,
                )
            }
        }
        trailing()
    }
}

/**
 * 键盘焦点环：2dp 主色描边，画在控件内侧，不改变布局。
 *
 * 评审 §4.4 第 7 条：桌面端此前只有鼠标悬停态，Tab 走到哪个按钮上看不出来。
 * 描边选内侧是因为外扩会把相邻元素挤动一像素级；2dp 在 44dp 控件上已经足够辨认。
 */
@Composable
internal fun Modifier.chromeFocusRing(visible: Boolean, corner: Dp = CONTROL_RADIUS_DP.dp): Modifier {
    val color = MaterialTheme.colorScheme.primary
    if (!visible) return this
    return this.drawWithContent {
        drawContent()
        val stroke = 2.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius((corner.toPx() - stroke / 2f).coerceAtLeast(0f)),
            style = Stroke(width = stroke),
        )
    }
}

/**
 * 文字按钮：没有底框、没有涟漪，悬停才加下划线。
 *
 * 用来替 M3 [androidx.compose.material3.TextButton]：后者带 48dp 最小高度和大写字母间距，
 * 在一行元操作里比正文还高。这里承 40dp 命中区、焦点环和禁用态。
 */
@Composable
internal fun ChromeTextLink(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 破坏性动作（删除、弃用）：文字用 error，和普通链接区分开。 */
    danger: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            // A-17：文字按钮原来只承 32dp（compact 密度下的 rows.active）命中区，
            // 统一垫到 40dp；视觉仍然只有一行字，不改变行高观感。
            .defaultMinSize(minHeight = tokens.rows.active.coerceAtLeast(MinHitTarget))
            .clip(RoundedCornerShape(tokens.radius.control))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .chromeFocusRing(focused, tokens.radius.control)
            .padding(horizontal = tokens.space.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = tokens.type.control,
            color = when {
                !enabled -> tokens.colors.ink3
                danger -> tokens.colors.danger
                else -> tokens.colors.accent
            },
            textDecoration = if (hovered && enabled) TextDecoration.Underline else null,
        )
    }
}

/**
 * 动作片：**带载体的**小按钮（展开 / 停止生成 / 撤销 / 看差异 / 关闭）。
 *
 * 和 [ChromeTextLink] 的区别只在载体：文字链接是「一段可点的字」，动作片是「一块东西」。
 * 用户明确要求功能按钮必须有自己的组件载体——尤其它们站在执行清单这种淡主题色的背景块上，
 * 光靠字会被读成说明文字。填充用纯白（功能组件那一档），悬停叠强调淡色，圆角走 control。
 */
@Composable
internal fun ChromeActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 破坏性/停止类动作：文字用 danger，载体保持白。 */
    danger: Boolean = false,
    /** 图标型动作（如 ×）：不收水平内边距，做成近似方形。 */
    compact: Boolean = false,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    // 单行组件统一「两端半圆」：具体数值来自模板，不在组件里写死。
    val shape = RoundedCornerShape(trellisRadius(ContentShape.SingleLine, tokens.radius))
    // 视觉 28dp、命中区 ≥40dp（和 ChromeChip 同一套做法）：按钮不该在 44dp 的条目里显得笨重。
    val hit = tokens.rows.active.coerceAtLeast(MinHitTarget)
    val pad = ((hit - 26.dp) * 0.5f).coerceAtLeast(0.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = hit)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .chromeFocusRing(focused, tokens.radius.control)
            .padding(vertical = pad),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 26.dp)
                .trellisContact(shape)
                .clip(shape)
                .background(
                    when {
                        !enabled -> tokens.colors.sunken
                        pressed -> tokens.colors.accentSoft
                        hovered -> tokens.colors.accentSoft.copy(alpha = 0.7f)
                        else -> tokens.colors.surface
                    },
                )
                .padding(
                    horizontal = if (compact) 6.dp else 10.dp,
                    vertical = 2.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = tokens.type.meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                color = when {
                    !enabled -> tokens.colors.ink3
                    danger -> tokens.colors.danger
                    else -> tokens.colors.ink
                },
            )
        }
    }
}

/**
 * 选择片：单选/多选项、过滤器。选中用强调色浅底，未选中只留描边。
 *
 * 之前全应用有 10 种手写 chip（Pill / Tag / FilterChip / 自绘方框…），高度 22–32dp 不等。
 * 这一个是它们的目标形态：胶囊形、28dp **视觉**高度、文字用 control 字级。
 *
 * A-17：视觉高度仍是 28dp（不重排版式），但可点区域用上下命中垫片补到 ≥40dp ——
 * 评审里「chip 看着有 28、实际只有 28」是同一屏里最难点的控件之一。
 */
@Composable
internal fun ChromeChip(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(trellisRadius(ContentShape.SingleLine, tokens.radius))
    // 未选中的 chip 也是功能控件，必须有载体：用扁平档的凹槽色，
    // 不能用 Transparent——否则它和旁边的说明文字长得一样。
    val background = when {
        selected -> tokens.colors.accentSoft
        !enabled -> tokens.colors.sunken.copy(alpha = 0.5f)
        hovered -> tokens.colors.sunken.copy(alpha = 0.75f)
        else -> tokens.colors.sunken
    }
    // 视觉 28dp 居中，上下各补 (命中区-28)/2 的透明垫片。
    // A-30：28dp 是**下限**不是固定高度 —— 主题 1.2 × 系统字号 1.15 时文字行高已经超过 28dp，
    // 固定高度会把标签上下裁掉；改成「最小高度 + 上下内边距」，字号再大 chip 跟着长高。
    val hit = tokens.rows.active.coerceAtLeast(MinHitTarget)
    val pad = ((hit - 28.dp) * 0.5f).coerceAtLeast(0.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = hit)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .chromeFocusRing(focused, tokens.radius.pill)
            .padding(vertical = pad)
            .defaultMinSize(minHeight = 28.dp)
            .trellisContact(shape)
            .clip(shape)
            .background(background)
            // 不再画 1dp 边：选中态本身就是浅强调底，边界靠底色差表达（拒绝一切线）。
            .padding(horizontal = tokens.space.m, vertical = tokens.space.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = tokens.type.control,
            color = when {
                // 禁用/其余文字都不压 alpha（A-05 的规则同样适用于状态文字）。
                !enabled -> tokens.colors.ink3
                selected -> tokens.colors.onAccentSoft
                else -> tokens.colors.ink2
            },
            maxLines = 1,
        )
    }
}

/**
 * 列表行：设置项、选项组的统一行。
 *
 * 行高走 `tokens.rows.active`（密度三档 32/40/48），选中态是「浅强调底 + 行首竖条 + ✓」。
 * 评审里「当前贴行尾」「7dp 方块单选」两个问题都由这一行收敛：勾选标记紧跟在标签后面，
 * 不再横跨半个窗口。
 */
@Composable
internal fun ChromeListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalTrellisTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radius.control)
    val background = when {
        // 选中只是「这一行有底」，不是一整条色带：桌面上这一行可能 1000pt 宽，
        // 满强度 accentSoft 会把设置页切成一段段绿条。
        selected -> tokens.colors.accentSoft.copy(alpha = 0.3f)
        hovered && enabled && onClick != null -> tokens.colors.sunken.copy(alpha = 0.6f)
        else -> Color.Transparent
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
        horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
    ) {
        if (selected) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(tokens.rows.active / 2)
                    .background(tokens.colors.accent, RoundedCornerShape(2.dp)),
            )
        }
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                    // fill=false：✓ 紧跟文字，而不是被放到行尾 1000pt 外。
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (selected) {
                    Spacer(Modifier.width(tokens.space.s))
                    Text("✓", style = tokens.type.control, color = tokens.colors.accent)
                }
            }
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

/** 区段标题：设置页/详情页里「主题、深浅色、宽度」这类分组名，右侧可挂状态。 */
@Composable
internal fun ChromeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = modifier.fillMaxWidth().padding(top = tokens.space.l, bottom = tokens.space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = tokens.type.meta,
            color = tokens.colors.ink3,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** 页头：页面标题 + 可选副标题 + 右侧动作。计划页此前没有页标题，就是缺这一个。 */
@Composable
internal fun ChromePageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val tokens = LocalTrellisTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.page, color = tokens.colors.ink)
            if (subtitle != null) {
                Text(subtitle, style = tokens.type.meta, color = tokens.colors.ink3)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(tokens.space.s),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
