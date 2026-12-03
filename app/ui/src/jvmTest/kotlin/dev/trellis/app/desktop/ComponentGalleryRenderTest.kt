package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.imageio.ImageIO
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 组件样张（模板的可视版本）：两条轴 × 三档形状，一屏看完。
 *
 * 这张图就是给后续会话看的模板：照抄两种填充、三种形状，就不会跑偏。
 */
class ComponentGalleryRenderTest {

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersGallery() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-gallery").toFile().apply { deleteOnExit() }
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                val scene = ImageComposeScene(width = 1800, height = 1000, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        val tokens = LocalTrellisTokens.current
                        Column(
                            Modifier.fillMaxSize()
                                .background(tokens.colors.bg)
                                .padding(28.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            Text("组件模板 · 两条轴", style = tokens.type.title)
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Raised（立体：比背景亮）", style = tokens.type.meta, color = tokens.colors.ink3)
                                    TrellisSurface(SurfaceKind.Raised, ContentShape.SingleLine) {
                                        Text("单行 → 半圆", style = tokens.type.control)
                                    }
                                    TrellisSurface(SurfaceKind.Raised, ContentShape.Block) {
                                        Column {
                                            Text("Block（多行）→ 卡片圆角", style = tokens.type.control)
                                            Text("第二行文字，把高度撑开", style = tokens.type.meta, color = tokens.colors.ink3)
                                        }
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Flat（非立体：靠色差）", style = tokens.type.meta, color = tokens.colors.ink3)
                                    TrellisSurface(SurfaceKind.Flat, ContentShape.SingleLine) {
                                        Text("凹槽 + 单行", style = tokens.type.control)
                                    }
                                    TrellisSurface(SurfaceKind.Flat, ContentShape.Block) {
                                        Text("凹槽 + 多行（警告块用这一档）", style = tokens.type.control)
                                    }
                                }
                            }
                            Text("真实组件", style = tokens.type.meta, color = tokens.colors.ink3)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ChromeButton("主按钮", onClick = {})
                                ChromeButton("次按钮", onClick = {}, filled = false)
                                ChromeActionChip("动作片", onClick = {})
                                ChromeActionChip("停止", onClick = {}, danger = true)
                                ChromeChip("未选中", onClick = {})
                                ChromeChip("已选中", selected = true, onClick = {})
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ChromeTextField(
                                    value = "",
                                    onValueChange = {},
                                    placeholder = "单行输入框",
                                    modifier = Modifier.width(280.dp),
                                )
                                TrellisSegmented(
                                    options = listOf("笔记", "网络"),
                                    selectedIndex = 0,
                                    onSelect = {},
                                    modifier = Modifier.width(240.dp),
                                )
                            }
                            Text("发丝线（v3.2）", style = tokens.type.meta, color = tokens.colors.ink3)
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                TrellisCardGroup(modifier = Modifier.weight(1f), outlined = true) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        Text("outlined 卡片", style = tokens.type.control, color = tokens.colors.ink)
                                        TrellisVerticalDivider(Modifier.height(28.dp))
                                        Text("0.5dp edge", style = tokens.type.meta, color = tokens.colors.ink3)
                                        TrellisVerticalDivider(Modifier.height(28.dp))
                                        Text("rule 分隔", style = tokens.type.meta, color = tokens.colors.ink3)
                                    }
                                }
                            }
                            TrellisNotice(level = TrellisNoticeLevel.Warn, title = "警告块") {
                                TrellisNoticeText("非立体、扁平、多行 → 卡片圆角")
                            }
                        }
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 5_000, "样张没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-gallery.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun capsuleStretchesDuringTravelAndSettlesToOneSegment() {
        val selected = mutableStateOf(1)
        val prefs = UiPrefs(skin = SKIN_MIST)
        val scene = ImageComposeScene(width = 752, height = 144, density = Density(2f)) {
            AppTheme(prefs = prefs, themeScheme = schemeFor(prefs), dark = false,
                chrome = ChromeStyle(), extra = dev.trellis.ui.ExtraColors()) {
                Box(Modifier.fillMaxSize().background(LocalTrellisTokens.current.colors.surfaceBase).padding(10.dp)) {
                    TrellisSegmented(listOf("跟随系统", "简体中文", "English"), selected.value,
                        onSelect = { selected.value = it }, modifier = Modifier.width(356.dp))
                }
            }
        }
        try {
            fun render(ms: Long) = scene.render(ms * 1_000_000).encodeToData()!!.bytes
            val initial = render(0)
            val sampleY = 43
            val fill = ImageIO.read(initial.inputStream()).getRGB(376, sampleY)
            fun capsuleRun(bytes: ByteArray): IntRange {
                val row = ImageIO.read(bytes.inputStream())
                val filled = (0 until row.width).filter { row.getRGB(it, sampleY) == fill }
                return filled.first()..filled.last()
            }
            val start = capsuleRun(initial)
            selected.value = 2
            for (ms in 16L..128L step 16) scene.render(ms * 1_000_000)
            val stretched = capsuleRun(render(144))
            for (ms in 160L..512L step 16) scene.render(ms * 1_000_000)
            val end = capsuleRun(render(528))
            assertTrue(stretched.first > start.first && stretched.last > start.last, "起点 $start，移动 $stretched，终点 $end")
            assertTrue(stretched.count() > start.count() + 16, "前缘应比后缘更早抵达")
            assertTrue(end.first > stretched.first, "移动 $stretched，终点 $end")
            assertTrue(kotlin.math.abs(end.count() - start.count()) <= 2, "落位后恢复为单段宽度")
            selected.value = 0
            for (ms in 544L..656L step 16) scene.render(ms * 1_000_000)
            val returning = capsuleRun(render(672))
            for (ms in 688L..1040L step 16) scene.render(ms * 1_000_000)
            val settled = capsuleRun(render(1056))
            assertTrue(returning.first < end.first && returning.last < end.last, "起点 $end，移动 $returning，终点 $settled")
            assertTrue(returning.count() > end.count() + 16, "向左移动时也应先伸前缘")
            assertTrue(settled.first < start.first)
            assertTrue(kotlin.math.abs(settled.count() - start.count()) <= 2)
            File("build/ui-shot-sliding-capsule.png").writeBytes(initial)
        } finally {
            scene.close()
        }
    }

}
