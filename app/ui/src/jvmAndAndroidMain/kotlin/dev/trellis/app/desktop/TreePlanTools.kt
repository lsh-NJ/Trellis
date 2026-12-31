package dev.trellis.app.desktop

import dev.trellis.ai.tool.AgentTool
import dev.trellis.ai.tool.ToolResult
import dev.trellis.domain.plan.tree.TreeAction
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreeTheme
import dev.trellis.domain.plan.tree.TreeThemeId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * 新「主题 + 行动」计划模块的 Agent 工具。
 *
 * 和旧计划工具互斥：planTreeEnabled 时只注册这一套，旧周排/阶段/复盘工具不再出现。
 * 写操作沿用宿主习惯：不带 confirmed=true 一律拒绝，先让模型问用户。
 */
class TreePlanTools(private val runtime: AppRuntime) {

    val guidance: String = listOf(
        "<how_to_tree_plan>",
        "1. 当前计划模块是「计划 → 主题（可嵌套）→ 行动（叶子）」。计划没有完成状态、不设目标日期；",
        "   行动是可勾选的待办，行动完成不改变主题或计划；里程碑只是更粗的勾选标记。",
        "2. 计划文档是 Agent 建主题/行动的依据。动手前先 read_tree_plan 读现有树和文档；",
        "   文档用 write_tree_plan_doc 写，覆盖前必须让用户确认。",
        "3. 新建主题/行动/里程碑用 create_tree_theme / create_tree_action / create_tree_milestone；",
        "   写操作必须带 confirmed=true，且先问用户「要建吗」或用户已明确要求。",
        "4. 删除主题/行动用 delete_tree_theme / delete_tree_action，删除整份计划用 delete_tree_plan；",
        "   删除不可恢复，必须先问用户确认并带 confirmed=true；主题里有子主题或行动时要说明会级联删除。",
        "5. 不要调用旧的周排/阶段/复盘工具（plan_week / create_learning_plan / sync_plan_week / update_plan 等）。",
        "   不要承诺「计划完成」；用户想收尾时说归档，不自动完成。",
        "6. 主题像文件夹，可以嵌套；行动是叶子。创建行动时 themeId 为空表示挂在计划根。",
        "</how_to_tree_plan>",
    ).joinToString("\n")

    val all: List<AgentTool> = listOf(
        ReadTreePlan(),
        WriteTreePlanDoc(),
        CreateTreeTheme(),
        CreateTreeAction(),
        CreateTreeMilestone(),
        DeleteTreePlan(),
        DeleteTreeTheme(),
        DeleteTreeAction(),
    )

    private fun confirmed(arguments: JsonObject): Boolean =
        arguments["confirmed"]?.jsonPrimitive?.booleanOrNull == true ||
            arguments["confirmed"]?.jsonPrimitive?.contentOrNull == "true"

    private fun titleOf(arguments: JsonObject): String? =
        arguments["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun idOf(arguments: JsonObject, name: String): String? =
        arguments[name]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun flagOf(arguments: JsonObject, name: String): Boolean =
        arguments[name]?.jsonPrimitive?.booleanOrNull == true ||
            arguments[name]?.jsonPrimitive?.contentOrNull == "true"

    private fun resolvePlan(arguments: JsonObject): TreePlanId? {
        val raw = arguments["planId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val explicit = TreePlanId(raw)
            return explicit.takeIf { id -> runtime.treePlanAll.any { it.plan.id == id } }
        }
        return runtime.treePlanFocusId?.takeIf { id -> runtime.treePlanAll.any { it.plan.id == id } }
            ?: runtime.treePlanAll.firstOrNull { !it.plan.isArchived }?.plan?.id
    }

    private fun activePlanError(): ToolResult = ToolResult(
        "现在没有可用的计划。先在计划页新建一份计划，或告诉我要在哪个计划下操作。",
        isError = true,
    )

    private inner class ReadTreePlan : AgentTool {
        override val name: String = "read_tree_plan"
        override val description: String =
            "读当前（或指定）计划的主题树、行动完成情况、里程碑、工作记录和计划文档。动手前先读。"
        override val parameters: String = "planId（可选，不传=当前计划）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val snapshot = runtime.treePlanService.snapshot(planId)
                ?: return ToolResult("计划不存在：" + planId.value, isError = true)
            val doc = runCatching { runtime.treePlanDocStore.read(planId) }.getOrNull()
            return ToolResult(renderSnapshot(snapshot, doc))
        }
    }

    private inner class WriteTreePlanDoc : AgentTool {
        override val name: String = "write_tree_plan_doc"
        override val description: String =
            "写/覆盖计划的 Markdown 文档（Agent 建主题和行动的依据）。覆盖已有文档必须先问用户并带 confirmed=true。"
        override val parameters: String =
            "markdown（必须，整份文档）；planId（可选）；confirmed（写操作必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult(
                    "还没得到用户确认，没有写计划文档。先让用户看要写的内容；确认后带 confirmed=true 再调。",
                    isError = true,
                )
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val markdown = arguments["markdown"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (markdown.isEmpty()) return ToolResult("markdown 为空，没写。", isError = true)
            val ok = runtime.saveTreePlanDoc(markdown, planId)
            return if (ok) {
                ToolResult("已保存计划文档（" + markdown.length + " 字）。下一步可以按文档建主题/行动。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "保存计划文档失败。", isError = true)
            }
        }
    }

    private inner class CreateTreeTheme : AgentTool {
        override val name: String = "create_tree_theme"
        override val description: String =
            "在计划下新建主题（文件夹，可嵌套）。写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String =
            "title（必须）；planId（可选）；parentThemeId（可选，不传=计划根）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有新建主题。先问用户要建在哪、叫什么。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val title = titleOf(arguments) ?: return ToolResult("title 不能为空。", isError = true)
            val parentRaw = arguments["parentThemeId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val parent = parentRaw.takeIf { it.isNotEmpty() }?.let { TreeThemeId(it) }
            val id = runtime.createTreeTheme(planId, parent, title)
            return if (id != null) {
                ToolResult("已新建主题「" + title + "」。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "新建主题失败。", isError = true)
            }
        }
    }

    private inner class CreateTreeAction : AgentTool {
        override val name: String = "create_tree_action"
        override val description: String =
            "在计划根或某个主题下新建行动（可勾选待办）。写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String =
            "title（必须）；planId（可选）；themeId（可选，不传=计划根）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有新建行动。先问用户要建在哪、叫什么。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val title = titleOf(arguments) ?: return ToolResult("title 不能为空。", isError = true)
            val themeRaw = arguments["themeId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val themeId = themeRaw.takeIf { it.isNotEmpty() }?.let { TreeThemeId(it) }
            val id = runtime.createTreeAction(planId, themeId, title)
            return if (id != null) {
                ToolResult("已新建行动「" + title + "」。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "新建行动失败。", isError = true)
            }
        }
    }

    private inner class CreateTreeMilestone : AgentTool {
        override val name: String = "create_tree_milestone"
        override val description: String =
            "给计划加一个里程碑（勾选标记，不设日期、不驱动计划完成）。写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String =
            "title（必须）；planId（可选）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有加里程碑。先问用户要标记什么。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val title = titleOf(arguments) ?: return ToolResult("title 不能为空。", isError = true)
            val id = runtime.createTreeMilestone(planId, title)
            return if (id != null) {
                ToolResult("已添加里程碑「" + title + "」。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "添加里程碑失败。", isError = true)
            }
        }
    }

    private inner class DeleteTreePlan : AgentTool {
        override val name: String = "delete_tree_plan"
        override val description: String =
            "删除整份计划，连同其全部主题、行动、里程碑、工作记录和计划文档。不可恢复；写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String = "planId（可选，不传=当前计划）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有删除计划。先说明会删掉全部主题、行动和记录，确认后带 confirmed=true 再调。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val title = runtime.treePlanAll.firstOrNull { it.plan.id == planId }?.plan?.title
            val ok = runtime.deleteTreePlan(planId)
            return if (ok) {
                ToolResult("已删除计划" + (title?.let { "「" + it + "」" } ?: "") + "。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "删除计划失败。", isError = true)
            }
        }
    }

    private inner class DeleteTreeTheme : AgentTool {
        override val name: String = "delete_tree_theme"
        override val description: String =
            "删除一个主题；cascade=true 时连同其下所有子主题和行动一起删除。不可恢复；写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String =
            "themeId（必须）；planId（可选）；cascade（可选，默认 false；主题里有内容时必须 true 才能整棵删除）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有删除主题。先说明会删掉什么（含子主题/行动），确认后带 confirmed=true 再调。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val raw = idOf(arguments, "themeId") ?: return ToolResult("themeId 不能为空。", isError = true)
            val snapshot = runtime.treePlanService.snapshot(planId)
                ?: return ToolResult("计划不存在：" + planId.value, isError = true)
            val theme = snapshot.themes.firstOrNull { it.id.value == raw }
                ?: return ToolResult("这个计划里没有该主题：" + raw, isError = true)
            val ok = runtime.deleteTreeTheme(
                theme.id,
                cascade = flagOf(arguments, "cascade"),
                planId = planId,
            )
            return if (ok) {
                ToolResult("已删除主题「" + theme.title + "」。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "删除主题失败。", isError = true)
            }
        }
    }

    private inner class DeleteTreeAction : AgentTool {
        override val name: String = "delete_tree_action"
        override val description: String =
            "删除一个行动（待办）。不可恢复；指向它的里程碑和工作记录会保留但解除关联。写操作必须先得到用户同意并带 confirmed=true。"
        override val parameters: String = "actionId（必须）；planId（可选）；confirmed（必须 true）。"

        override suspend fun call(arguments: JsonObject): ToolResult {
            if (!confirmed(arguments)) {
                return ToolResult("还没得到用户确认，没有删除行动。先问用户确认，确认后带 confirmed=true 再调。", isError = true)
            }
            val planId = resolvePlan(arguments) ?: return activePlanError()
            val raw = idOf(arguments, "actionId") ?: return ToolResult("actionId 不能为空。", isError = true)
            val snapshot = runtime.treePlanService.snapshot(planId)
                ?: return ToolResult("计划不存在：" + planId.value, isError = true)
            val action = snapshot.actions.firstOrNull { it.id.value == raw }
                ?: return ToolResult("这个计划里没有该行动：" + raw, isError = true)
            val ok = runtime.deleteTreeAction(action.id, planId = planId)
            return if (ok) {
                ToolResult("已删除行动「" + action.title + "」。")
            } else {
                ToolResult(runtime.treePlanMessage ?: "删除行动失败。", isError = true)
            }
        }
    }

    private fun renderSnapshot(snapshot: TreePlanSnapshot, doc: String?): String {
        val themesByParent = snapshot.themes.groupBy { it.parentId }
        val actionsByParent = snapshot.actions.groupBy { it.themeId }
        val out = StringBuilder()
        out.appendLine("计划：" + snapshot.plan.title + "（" + snapshot.plan.id.value + "）")
        if (snapshot.plan.goal.isNotBlank()) out.appendLine("目标：" + snapshot.plan.goal)
        out.appendLine("状态：" + if (snapshot.plan.isArchived) "已归档（只读）" else "进行中")
        out.appendLine("统计：主题 " + snapshot.summary.themeCount + "，行动 " +
            snapshot.summary.doneActionCount + "/" + snapshot.summary.actionCount +
            "，里程碑 " + snapshot.summary.doneMilestoneCount + "/" + snapshot.summary.milestoneCount +
            "，投入 " + snapshot.summary.loggedMinutes + " 分钟")
        val rhythm = computeTreePlanStats(snapshot, runtime.clock.today(), runtime.clock.zone)
        out.appendLine(
            "节奏：连续 " + rhythm.currentStreak + " 天，累计 " + rhythm.presenceDays.size +
                " 天，最长连续 " + rhythm.longestStreak + " 天" +
                if (rhythm.todayPresent) "，今天已投入" else "，今天还没有投入记录",
        )
        out.appendLine("主题与行动：")
        renderTreeBranch(out, null, 0, themesByParent, actionsByParent)
        if (snapshot.themes.isEmpty() && snapshot.actions.isEmpty()) out.appendLine("- （空）")
        if (snapshot.milestones.isNotEmpty()) {
            out.appendLine("里程碑：")
            snapshot.milestones.forEach { milestone ->
                out.appendLine("- [" + if (milestone.done) "x" else " " + "] " + milestone.title)
            }
        }
        if (snapshot.workLogs.isNotEmpty()) {
            out.appendLine("最近工作记录：")
            snapshot.workLogs.take(5).forEach { log ->
                out.appendLine("- " + log.minutes + " 分钟 · " + (log.note.ifBlank { log.source.name }))
            }
        }
        out.appendLine("计划文档：")
        if (doc.isNullOrBlank()) {
            out.appendLine("（还没有文档；先用 write_tree_plan_doc 写目标、验收和想学的范围）")
        } else {
            out.appendLine(doc.take(4000))
            if (doc.length > 4000) out.appendLine("\n…（文档更长，已截断）")
        }
        return out.toString()
    }

    private fun renderTreeBranch(
        out: StringBuilder,
        parent: TreeThemeId?,
        depth: Int,
        themesByParent: Map<TreeThemeId?, List<TreeTheme>>,
        actionsByParent: Map<TreeThemeId?, List<TreeAction>>,
    ) {
        val indent = "  ".repeat(depth)
        themesByParent[parent].orEmpty().forEach { theme ->
            val (done, total) = treeStats(theme.id, themesByParent, actionsByParent)
            out.appendLine(indent + "- 主题：" + theme.title + "（" + done + "/" + total + " 行动）")
            renderTreeBranch(out, theme.id, depth + 1, themesByParent, actionsByParent)
        }
        actionsByParent[parent].orEmpty().forEach { action ->
            out.appendLine(indent + "- 行动：" + action.title + if (action.done) "（已完成）" else "")
        }
    }

    private fun treeStats(
        id: TreeThemeId,
        themesByParent: Map<TreeThemeId?, List<TreeTheme>>,
        actionsByParent: Map<TreeThemeId?, List<TreeAction>>,
    ): Pair<Int, Int> {
        var done = actionsByParent[id].orEmpty().count { it.done }
        var total = actionsByParent[id].orEmpty().size
        themesByParent[id].orEmpty().forEach { child ->
            val (childDone, childTotal) = treeStats(child.id, themesByParent, actionsByParent)
            done += childDone
            total += childTotal
        }
        return done to total
    }
}
