package dev.trellis.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Step 6：新计划模块的 Agent 工具。
 *
 * 只测工具契约（读树/写文档/建主题/行动/里程碑 + confirmed 闸门），不跑模型。
 */
class TreePlanToolsTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-tree-tools").toFile().apply { deleteOnExit() }

    private suspend fun TreePlanTools.tool(name: String, args: JsonObject = buildJsonObject { }): dev.trellis.ai.tool.ToolResult =
        all.first { it.name == name }.call(args)

    @Test
    fun readsWritesAndCreatesTreeNodes() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = requireNotNull(runtime.createTreePlan("操作系统", "理解调度"))
            val tools = TreePlanTools(runtime)

            val empty = tools.tool("read_tree_plan")
            assertFalse(empty.isError, empty.content)
            assertTrue(empty.content.contains("操作系统"), empty.content)

            val rejectedDoc = tools.tool(
                "write_tree_plan_doc",
                buildJsonObject { put("markdown", "# 目标\n\n- 一条") },
            )
            assertTrue(rejectedDoc.isError, "写文档必须先确认")
            assertTrue(rejectedDoc.content.contains("confirmed"), rejectedDoc.content)

            val saved = tools.tool(
                "write_tree_plan_doc",
                buildJsonObject {
                    put("markdown", "# 目标\n\n- 一条")
                    put("confirmed", true)
                },
            )
            assertFalse(saved.isError, saved.content)
            assertTrue(runtime.treePlanDoc?.contains("一条") == true)

            val theme = tools.tool(
                "create_tree_theme",
                buildJsonObject {
                    put("title", "进程与调度")
                    put("confirmed", true)
                },
            )
            assertFalse(theme.isError, theme.content)
            assertTrue(runtime.treePlanSnapshot?.themes?.single()?.title == "进程与调度")

            val action = tools.tool(
                "create_tree_action",
                buildJsonObject {
                    put("title", "读 CFS")
                    put("themeId", runtime.treePlanSnapshot!!.themes.single().id.value)
                    put("confirmed", true)
                },
            )
            assertFalse(action.isError, action.content)
            assertTrue(runtime.treePlanSnapshot?.actions?.single()?.title == "读 CFS")

            val milestone = tools.tool(
                "create_tree_milestone",
                buildJsonObject {
                    put("title", "能解释调度")
                    put("confirmed", true)
                },
            )
            assertFalse(milestone.isError, milestone.content)
            assertTrue(runtime.treePlanSnapshot?.milestones?.single()?.title == "能解释调度")

            val read = tools.tool("read_tree_plan")
            assertFalse(read.isError, read.content)
            assertTrue(read.content.contains("进程与调度"), read.content)
            assertTrue(read.content.contains("读 CFS"), read.content)
            assertTrue(read.content.contains("里程碑"), read.content)
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun rejectsWritesWithoutConfirmationAndEmptyTitle() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            requireNotNull(runtime.createTreePlan("拒绝"))
            val tools = TreePlanTools(runtime)
            val theme = tools.tool("create_tree_theme", buildJsonObject { put("title", "主题") })
            assertTrue(theme.isError, "未确认不能建主题")
            assertTrue(theme.content.contains("确认"), theme.content)

            val empty = tools.tool(
                "create_tree_action",
                buildJsonObject { put("title", ""); put("confirmed", true) },
            )
            assertTrue(empty.isError, "空标题要拒绝")

            val noPlan = tools.tool("read_tree_plan")
            assertFalse(noPlan.isError) // 当前计划仍存在
        } finally {
            runtime.shutdown()
        }
    }

    @Test
    fun deletesPlanThemeAndActionWithConfirmation() = runTest {
        val runtime = AppRuntime.create(tempHome(), planTreeEnabled = true)
        try {
            val planId = requireNotNull(runtime.createTreePlan("删除工具"))
            val themeId = requireNotNull(runtime.createTreeTheme(planId, null, "父主题"))
            val childId = requireNotNull(runtime.createTreeTheme(planId, themeId, "子主题"))
            val actionId = requireNotNull(runtime.createTreeAction(planId, childId, "行动"))
            val tools = TreePlanTools(runtime)

            val deniedAction = tools.tool(
                "delete_tree_action",
                buildJsonObject { put("actionId", actionId.value) },
            )
            assertTrue(deniedAction.isError, "未确认不能删行动")

            val action = tools.tool(
                "delete_tree_action",
                buildJsonObject { put("actionId", actionId.value); put("confirmed", true) },
            )
            assertFalse(action.isError, action.content)
            assertTrue(runtime.treePlanSnapshot?.actions.orEmpty().isEmpty())

            val noCascade = tools.tool(
                "delete_tree_theme",
                buildJsonObject { put("themeId", themeId.value); put("confirmed", true) },
            )
            assertTrue(noCascade.isError, "有子主题时未开 cascade 应拒绝")

            val theme = tools.tool(
                "delete_tree_theme",
                buildJsonObject {
                    put("themeId", themeId.value)
                    put("cascade", true)
                    put("confirmed", true)
                },
            )
            assertFalse(theme.isError, theme.content)
            assertTrue(runtime.treePlanSnapshot?.themes.orEmpty().isEmpty())

            val deniedPlan = tools.tool("delete_tree_plan")
            assertTrue(deniedPlan.isError, "未确认不能删计划")
            val plan = tools.tool(
                "delete_tree_plan",
                buildJsonObject { put("confirmed", true) },
            )
            assertFalse(plan.isError, plan.content)
            assertTrue(runtime.treePlanAll.isEmpty())
        } finally {
            runtime.shutdown()
        }
    }
}
