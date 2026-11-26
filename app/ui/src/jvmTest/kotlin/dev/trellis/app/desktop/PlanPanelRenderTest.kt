package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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

/** 执行清单样张：待执行 / 进行中 / 完成 / 失败四种状态同屏。 */
class PlanPanelRenderTest {

    private fun step(text: String, state: PlanStepState, tool: String = "", impact: String = "") =
        PlanStep(text = text, state = state, tool = tool, impact = impact, undoable = true)

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersPlanSidebar() {
        runBlocking {
            val home = Files.createTempDirectory("trellis-planpanel").toFile().apply { deleteOnExit() }
            val runtime = AppRuntime.create(home)
            try {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(skin = SKIN_MIST))
                val line = ChatLine(
                    id = 1,
                    role = ChatRole.Assistant,
                    text = "",
                    plan = listOf(
                        step("读出这周的节点与欠账", PlanStepState.Done, "read_plan"),
                        step("把逾期节点挪到周三", PlanStepState.Done, "update_plan"),
                        step("重写本周周文档", PlanStepState.Running, "write_plan_doc", "本周周文档 · 进度小节"),
                        step("通知你结果", PlanStepState.Pending),
                    ),
                )
                val scene = ImageComposeScene(width = 700, height = 1000, density = Density(2f)) {
                    AppTheme(
                        prefs = runtime.uiPrefs,
                        themeScheme = runtime.themeScheme(false),
                        dark = false,
                        chrome = runtime.chromeStyle(),
                        extra = runtime.extraColors(false),
                    ) {
                        Box(
                            Modifier.fillMaxSize()
                                .background(LocalTrellisTokens.current.colors.bg)
                                .padding(24.dp),
                        ) {
                            PlanSidebar(
                                line = line,
                                running = true,
                                diffCount = 2,
                                undoable = true,
                                caption = "第 2 轮 · 计划「雾面玻璃桌面适配」",
                                onClose = {},
                                onUndo = {},
                                onDiff = {},
                                onStop = {},
                            )
                        }
                    }
                }
                val bytes = try {
                    scene.render().encodeToData()?.bytes
                } finally {
                    scene.close()
                }
                assertTrue(bytes != null && bytes.size > 3_000, "执行清单没渲染出图：" + bytes?.size)
                val out = File("build/ui-shot-plan-panel.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图: " + out.absolutePath)
            } finally {
                runtime.shutdown()
            }
        }
    }
}
