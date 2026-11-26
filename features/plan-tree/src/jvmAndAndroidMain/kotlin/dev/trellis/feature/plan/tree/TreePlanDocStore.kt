package dev.trellis.feature.plan.tree

import dev.trellis.domain.plan.tree.TreePlanId
import java.io.File

/**
 * 计划文档的文件存储：一个计划一份 Markdown。
 *
 * 文件是真相，路径固定为 knowledge/plan-docs/<planId>/总览.md；
 * 新模块只负责读写，不解析成阶段/周（那是旧学习计划的事）。
 */
class TreePlanDocStore(private val home: File) {

    fun fileOf(planId: TreePlanId): File = File(home, "knowledge/plan-docs/" + safeId(planId) + "/总览.md")

    fun read(planId: TreePlanId): String? {
        val file = fileOf(planId)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()
    }

    fun exists(planId: TreePlanId): Boolean = fileOf(planId).isFile

    fun write(planId: TreePlanId, markdown: String) {
        val file = fileOf(planId)
        file.parentFile?.mkdirs()
        file.writeText(markdown)
    }

    fun delete(planId: TreePlanId) {
        val dir = fileOf(planId).parentFile ?: return
        if (dir.isDirectory) dir.deleteRecursively()
    }

    private fun safeId(planId: TreePlanId): String {
        val id = planId.value
        require(id.matches(Regex("[A-Za-z0-9_-]+"))) { "非法的计划 id" }
        return id
    }
}
