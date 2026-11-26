package dev.trellis.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 「给组件加灵魂」的 Compose 实测样张。
 *
 * 同一组真实组件渲染三遍：
 *  A 现状（v3：只有色阶，没有任何影）；
 *  B 只加「接触影」——0 1px 2px、墨色 6%、顶部 1px 内高光；
 *  C 再加入「环境影」——0 6px 22px、墨色 5.5%，只给内容块。
 * 右下角单独放一档「浮层影」——0 12px 32px 16% + 0 2px 6px 8%。
 *
 * 样张不放生产代码，先给用户拍板；拍板后再收进 TrellisTokens / TrellisKit。
 */
class ShadowBenchRenderTest {

    private enum class ShadowMode { Flat, Contact, Ambient }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersShadowBench() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-shadow-bench").toFile().apply { deleteOnExit() }
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                val scene = ImageComposeScene(width = 2880, height = 2040, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        val tokens = LocalTrellisTokens.current
                        Column(
                            modifier = Modifier.fillMaxSize().padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "给组件加灵魂 · Compose 实测",
                                    style = tokens.type.page,
                                    color = tokens.colors.ink,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "同一组真实组件渲染三遍；所有尺寸取自现有 tokens，只有影是新加的。",
                                    style = tokens.type.meta,
                                    color = tokens.colors.ink3,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                BenchColumn("A · 现状（v3：只有色阶，没有任何影）", ShadowMode.Flat, Modifier.weight(1f))
                                BenchColumn("B · + 接触影（控件贴地）", ShadowMode.Contact, Modifier.weight(1f))
                                BenchColumn("C · + 接触影 + 环境影（块浮起）", ShadowMode.Ambient, Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                ComponentStrip(Modifier.weight(1f))
                                FloatingLayerDemo(Modifier.width(330.dp))
                            }
                            DetailStrip()
                            Text(
                                "接触影 0 1.5px 2.5px · 墨 10% ＋ 顶部 1px 内高光　｜　环境影 0 5px 18px · 墨 7%　｜　浮层影 0 12px 32px · 墨 16% ＋ 0 2px 6px · 墨 8%（样片实测：接触影 4–5%、环境影为 0；本样张把前两档临时加重到肉眼可辨）",
                                style = tokens.type.caption,
                                color = tokens.colors.ink3,
                            )
                        }
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 5_000, "样张没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-shadow-bench.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }

    // ---------------------------------------------------------------- 三列对比

    @androidx.compose.runtime.Composable
    private fun BenchColumn(label: String, mode: ShadowMode, modifier: Modifier = Modifier) {
        val t = LocalTrellisTokens.current
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            MiniPlanCard(mode)
            MiniControls(mode)
        }
    }

    @androidx.compose.runtime.Composable
    private fun MiniPlanCard(mode: ShadowMode) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.card)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (mode == ShadowMode.Ambient) Modifier.ambientShadow(t, shape) else Modifier)
                .clip(shape)
                .background(t.colors.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("TOPICS", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("主题", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                    Text("像文件夹一样组织；行动是待办", style = t.type.caption, color = t.colors.ink3)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("＋ 行动", false, mode)
                    SmallButton("＋ 主题", true, mode)
                }
            }
            Spacer(Modifier.height(6.dp))
            ThemeRow(mode, title = "图论", meta = "今天 50m · 最近 15:10 · 3 个子主题", total = "7h10m", depth = 0)
            ThemeRow(mode, title = "最短路", meta = "今天 50m · 行动 0 / 2", total = "3h50m", depth = 1, selected = true)
            Text(
                "行动 · 待办",
                style = t.type.caption,
                color = t.colors.ink3,
                modifier = Modifier.padding(start = 26.dp, top = 4.dp, bottom = 2.dp),
            )
            ActionRow(mode, title = "整理 Dijkstra 模板", total = "20m")
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("＋ 行动", false, mode)
                SmallButton("＋ 主题", true, mode)
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun ThemeRow(
        mode: ShadowMode,
        title: String,
        meta: String,
        total: String,
        depth: Int,
        selected: Boolean = false,
    ) {
        val t = LocalTrellisTokens.current
        val rowShape = RoundedCornerShape(t.radius.small)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(if (selected) t.colors.accentSoft.copy(alpha = 0.42f) else Color.Transparent)
                .padding(start = (6 + depth * 18).dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("▾", style = t.type.caption, color = t.colors.ink3, modifier = Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = t.type.control, color = if (selected) t.colors.accent else t.colors.ink, fontWeight = FontWeight.Medium)
                Text(meta, style = t.type.caption, color = t.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(total, style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
                Text("今天 50m", style = t.type.caption, color = t.colors.ink3)
            }
            Spacer(Modifier.width(6.dp))
            TimerButton(mode)
        }
    }

    @androidx.compose.runtime.Composable
    private fun ActionRow(mode: ShadowMode, title: String, total: String) {
        val t = LocalTrellisTokens.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 34.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BenchCheckbox(mode, checked = false)
            Spacer(Modifier.width(8.dp))
            Text(title, style = t.type.control, color = t.colors.ink, modifier = Modifier.weight(1f), maxLines = 1)
            Text(total, style = t.type.meta, color = t.colors.ink3)
            Spacer(Modifier.width(6.dp))
            TimerButton(mode)
        }
    }

    @androidx.compose.runtime.Composable
    private fun MiniControls(mode: ShadowMode) {
        val t = LocalTrellisTokens.current
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("开始计时", true, mode)
            SmallButton("结束并记入", false, mode)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(t.radius.pill))
                    .background(t.colors.sunken),
            )
            BenchCheckbox(mode, checked = true)
        }
    }

    @androidx.compose.runtime.Composable
    private fun SmallButton(label: String, primary: Boolean, mode: ShadowMode) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.pill)
        Box(
            modifier = Modifier
                .then(
                    if (mode != ShadowMode.Flat) Modifier.contactShadow(t, shape)
                    else Modifier,
                )
                .clip(shape)
                .background(if (primary) t.colors.accent else t.colors.surface)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = t.type.caption,
                color = if (primary) t.colors.onAccent else t.colors.ink,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    @androidx.compose.runtime.Composable
    private fun TimerButton(mode: ShadowMode) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.small)
        Box(
            modifier = Modifier
                .then(if (mode != ShadowMode.Flat) Modifier.contactShadow(t, shape) else Modifier)
                .size(26.dp)
                .clip(shape)
                .background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            TimerGlyph(13.dp, t.colors.accent)
        }
    }

    @androidx.compose.runtime.Composable
    private fun BenchCheckbox(mode: ShadowMode, checked: Boolean) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(5.dp)
        Box(
            modifier = Modifier
                .then(if (mode != ShadowMode.Flat) Modifier.contactShadow(t, shape) else Modifier)
                .size(18.dp)
                .clip(shape)
                .background(if (checked) t.colors.accent else t.colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) CheckMark(size = 11.dp, tint = t.colors.onAccent)
        }
    }

    // ---------------------------------------------------------------- 组件与浮层

    @androidx.compose.runtime.Composable
    private fun ComponentStrip(modifier: Modifier = Modifier) {
        val t = LocalTrellisTokens.current
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(t.radius.card))
                .background(t.colors.surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("真实组件 · 接触影开 / 关", style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("关", style = t.type.caption, color = t.colors.ink3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FlatChip("未选中")
                        FlatChip("已选中", selected = true)
                        FlatTimerButton()
                        FlatCheckbox()
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("开", style = t.type.caption, color = t.colors.ink3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ContactChip("未选中")
                        ContactChip("已选中", selected = true)
                        ContactTimerButton()
                        ContactCheckbox()
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ChromeButton("主按钮", onClick = {})
                ChromeButton("次按钮", onClick = {}, filled = false)
                ChromeActionChip("动作片", onClick = {})
                ChromeTextField(value = "", onValueChange = {}, placeholder = "输入框", modifier = Modifier.width(180.dp))
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun FlatChip(label: String, selected: Boolean = false) {
        val t = LocalTrellisTokens.current
        Box(
            Modifier
                .clip(RoundedCornerShape(t.radius.pill))
                .background(if (selected) t.colors.accentSoft else t.colors.sunken)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) { Text(label, style = t.type.caption, color = if (selected) t.colors.onAccentSoft else t.colors.ink2) }
    }

    @androidx.compose.runtime.Composable
    private fun ContactChip(label: String, selected: Boolean = false) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.pill)
        Box(
            Modifier
                .contactShadow(t, shape)
                .clip(shape)
                .background(if (selected) t.colors.accentSoft else t.colors.surface)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) { Text(label, style = t.type.caption, color = if (selected) t.colors.onAccentSoft else t.colors.ink2) }
    }

    @androidx.compose.runtime.Composable
    private fun FlatTimerButton() {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.small)
        Box(
            Modifier.size(26.dp).clip(shape).background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) { TimerGlyph(13.dp, t.colors.accent) }
    }

    @androidx.compose.runtime.Composable
    private fun ContactTimerButton() {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.small)
        Box(
            Modifier.contactShadow(t, shape).size(26.dp).clip(shape).background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) { TimerGlyph(13.dp, t.colors.accent) }
    }

    @androidx.compose.runtime.Composable
    private fun FlatCheckbox(checked: Boolean = false) {
        val t = LocalTrellisTokens.current
        Box(
            Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) { if (checked) CheckMark(size = 11.dp, tint = t.colors.accent) }
    }

    @androidx.compose.runtime.Composable
    private fun ContactCheckbox(checked: Boolean = false) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(5.dp)
        Box(
            Modifier.contactShadow(t, shape).size(18.dp).clip(shape).background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) { if (checked) CheckMark(size = 11.dp, tint = t.colors.accent) }
    }

    @androidx.compose.runtime.Composable
    private fun FloatingLayerDemo(modifier: Modifier = Modifier) {
        val t = LocalTrellisTokens.current
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("D · 浮层影（只给对话框/菜单）", style = t.type.meta, color = t.colors.ink2, fontWeight = FontWeight.Medium)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(t.radius.card))
                    .background(t.colors.sunken),
            ) {
                // 蒙层
                Box(Modifier.fillMaxSize().background(Color(0x331E2B36)))
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 260.dp)
                        .overlayShadow(t)
                        .clip(RoundedCornerShape(t.radius.overlay))
                        .background(t.colors.surfaceRaised)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("PLAN DOC", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
                    Text("编辑计划文档", style = t.type.title, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Agent 新增行动前会先读这份文档。",
                        style = t.type.caption,
                        color = t.colors.ink2,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton("取消", false, ShadowMode.Flat)
                        SmallButton("保存", true, ShadowMode.Contact)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 细节放大

    @androidx.compose.runtime.Composable
    private fun DetailStrip() {
        val t = LocalTrellisTokens.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(t.radius.card))
                .background(t.colors.surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "细节 · 2× 放大（放在凹槽底上看影）",
                style = t.type.meta,
                color = t.colors.ink2,
                fontWeight = FontWeight.Medium,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(t.radius.small))
                    .background(t.colors.sunken)
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(34.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                DetailItem("无影") { BigChip(contact = false) }
                DetailItem("接触影") { BigChip(contact = true) }
                DetailItem("无影") { BigTimer(contact = false) }
                DetailItem("接触影") { BigTimer(contact = true) }
                DetailItem("环境影") { BigMiniCard() }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun DetailItem(label: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val t = LocalTrellisTokens.current
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.height(52.dp), contentAlignment = Alignment.Center) { content() }
            Text(label, style = t.type.caption, color = t.colors.ink3)
        }
    }

    @androidx.compose.runtime.Composable
    private fun BigChip(contact: Boolean) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.pill)
        Box(
            Modifier
                .then(if (contact) Modifier.contactShadow(t, shape) else Modifier)
                .clip(shape)
                .background(t.colors.surface)
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) { Text("+30m", style = t.type.control, color = t.colors.ink2) }
    }

    @androidx.compose.runtime.Composable
    private fun BigTimer(contact: Boolean) {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.small)
        Box(
            Modifier
                .then(if (contact) Modifier.contactShadow(t, shape) else Modifier)
                .size(38.dp)
                .clip(shape)
                .background(t.colors.surface),
            contentAlignment = Alignment.Center,
        ) { TimerGlyph(18.dp, t.colors.accent) }
    }

    @androidx.compose.runtime.Composable
    private fun BigMiniCard() {
        val t = LocalTrellisTokens.current
        val shape = RoundedCornerShape(t.radius.card)
        Column(
            modifier = Modifier
                .ambientShadow(t, shape)
                .width(150.dp)
                .clip(shape)
                .background(t.colors.surface)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text("TOPICS", style = t.type.caption, color = t.colors.ink3, fontWeight = FontWeight.SemiBold)
            Text("主题", style = t.type.control, color = t.colors.ink, fontWeight = FontWeight.SemiBold)
            Text("7h10m · 今天 50m", style = t.type.caption, color = t.colors.ink3)
        }
    }

    // ---------------------------------------------------------------- 影的实现（原型，未进 tokens）

    private fun Modifier.contactShadow(t: TrellisTokens, shape: Shape, alpha: Float = 0.10f): Modifier =
        this.trellisShadow(
            color = t.colors.ink.copy(alpha = alpha),
            blur = 2.5.dp,
            offsetY = 1.5.dp,
            shape = shape,
            layers = 6,
        ).topRim(shape)

    private fun Modifier.ambientShadow(t: TrellisTokens, shape: Shape): Modifier =
        this.trellisShadow(
            color = t.colors.ink.copy(alpha = 0.07f),
            blur = 18.dp,
            offsetY = 5.dp,
            shape = shape,
            layers = 16,
        )

    private fun Modifier.overlayShadow(t: TrellisTokens): Modifier {
        val shape = RoundedCornerShape(t.radius.overlay)
        return this
            .trellisShadow(
                color = t.colors.ink.copy(alpha = 0.16f),
                blur = 32.dp,
                offsetY = 12.dp,
                shape = shape,
                layers = 18,
            )
            .trellisShadow(
                color = t.colors.ink.copy(alpha = 0.08f),
                blur = 6.dp,
                offsetY = 2.dp,
                shape = shape,
                layers = 6,
            )
    }

    /** 顶部 1px 内高光：模拟 CSS 的 inset 0 1px 1px rgba(255,255,255,.65)。 */
    private fun Modifier.topRim(shape: Shape): Modifier = drawWithContent {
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
                color = Color.White.copy(alpha = 0.55f),
                topLeft = Offset.Zero,
                size = Size(size.width, 1.dp.toPx()),
            )
        }
    }

    @androidx.compose.runtime.Composable
    private fun TimerGlyph(size: Dp, tint: Color) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val stroke = s * 0.11f
            drawCircle(
                color = tint,
                radius = s * 0.33f,
                center = Offset(s * 0.5f, s * 0.58f),
                style = Stroke(width = stroke),
            )
            drawLine(tint, Offset(s * 0.33f, s * 0.16f), Offset(s * 0.67f, s * 0.16f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(tint, Offset(s * 0.5f, s * 0.16f), Offset(s * 0.5f, s * 0.30f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(tint, Offset(s * 0.5f, s * 0.58f), Offset(s * 0.5f, s * 0.40f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}
