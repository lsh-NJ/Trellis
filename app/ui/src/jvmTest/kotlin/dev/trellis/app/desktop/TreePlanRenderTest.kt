package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Step 3 计划页骨架的视觉冒烟：计划列表 + 概览 + 空主题卡。
 *
 * 截图写到 app/ui/build/ui-shot-plan-tree-*.png，2× 像素（1440×900 逻辑）。
 */
@OptIn(ExperimentalComposeUiApi::class)
class TreePlanRenderTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-plan-tree-render").toFile().apply { deleteOnExit() }

    private fun render(runtime: AppRuntime, fileName: String): ByteArray {
        val scene = ImageComposeScene(width = 2880, height = 1800, density = Density(2f)) {
            AppTheme(
                prefs = runtime.uiPrefs,
                themeScheme = runtime.themeScheme(false),
                dark = false,
                chrome = runtime.chromeStyle(),
                extra = runtime.extraColors(false),
            ) {
                AppScreen(runtime)
            }
        }
        try {
            val bytes = scene.render().encodeToData()?.bytes
            assertTrue(bytes != null && bytes.size > 5_000, "计划页骨架没渲染出图")
            val out = File(fileName)
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("  截图已写出: " + out.absolutePath + "  (" + bytes.size + " 字节)")
            return bytes
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersTreePlanSkeleton() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统", "把进程、内存和调度吃透"))
            val theme = runtime.treePlanService.createTheme(planId, null, "进程与调度")
            val child = runtime.treePlanService.createTheme(planId, theme.id, "调度策略")
            runtime.treePlanService.createAction(planId, child.id, "读 CFS 调度器")
            runtime.treePlanService.createAction(planId, theme.id, "整理进程状态笔记")
            val done = runtime.treePlanService.createAction(planId, null, "画一张进程状态图")
            runtime.treePlanService.setActionDone(done.id, true)
            val archivedId = requireNotNull(runtime.createTreePlan("已归档的旧计划"))
            runtime.setTreePlanArchived(archivedId, true)
            runtime.selectTreePlan(planId)
            runtime.currentTab = TAB_PLAN

            render(runtime, "build/ui-shot-plan-tree-skeleton.png")
            assertTrue(runtime.treePlanSnapshot?.summary?.themeCount == 2, "测试数据没进快照")
            assertTrue(runtime.treePlanAll.size == 2, "应有一个进行中 + 一个归档计划")
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rendersEmptyTreePlan() = runBlocking {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            runtime.currentTab = TAB_PLAN
            render(runtime, "build/ui-shot-plan-tree-empty.png")
            assertTrue(runtime.treePlanSnapshot == null, "空库不该有快照")
        } finally {
            runtime.shutdown()
        }
    }
}

