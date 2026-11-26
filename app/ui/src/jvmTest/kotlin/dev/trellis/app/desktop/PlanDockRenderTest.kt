package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** 执行清单的折叠形态：右栏收起后的常驻条（PlanDock）+ 栏内折叠摘要。 */
class PlanDockRenderTest {

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersCollapsedForms() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-plandock").toFile().apply { deleteOnExit() }
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                val done = ChatLine(
                    id = 7,
                    role = ChatRole.Assistant,
                    text = "",
                    plan = listOf(
                        PlanStep("读出这周的节点与欠账", PlanStepState.Done, "read_plan", impact = "无"),
                        PlanStep("把逾期节点挪到周三", PlanStepState.Done, "update_plan", impact = "本周 2 个节点"),
                        PlanStep("重写本周周文档", PlanStepState.Done, "write_plan_doc", impact = "周文档"),
                    ),
                )
                val running = ChatLine(
                    id = 8,
                    role = ChatRole.Assistant,
                    text = "",
                    plan = listOf(
                        PlanStep("读出这周的节点与欠账", PlanStepState.Done, "read_plan"),
                        PlanStep("重写本周周文档", PlanStepState.Running, "write_plan_doc", impact = "本周周文档"),
                        PlanStep("通知你结果", PlanStepState.Pending),
                    ),
                )
                val scene = ImageComposeScene(width = 1200, height = 420, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        Column(
                            Modifier.fillMaxSize()
                                .background(LocalTrellisTokens.current.colors.bg)
                                .padding(16.dp),
                        ) {
                            PlanDock(
                                line = running,
                                running = true,
                                onOpen = {},
                                onStop = {},
                                caption = "第 2 轮 · 计划「雾面玻璃」",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            PlanDock(
                                line = done,
                                running = false,
                                onOpen = {},
                                onStop = {},
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 2_000, "常驻条没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-plan-dock.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }
}
