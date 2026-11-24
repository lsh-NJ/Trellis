package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 知识库保存安全（评审 D-02/D-03）的纯函数测试。
 *
 * 这三条 P0 都在 `KnowledgeScreen.kt`：保存失败要有可见错误、Ctrl/Cmd+S 不许覆盖失败提示、
 * 失败后切换/新建/切 tab 必须先让用户选「重试 / 放弃」。判定逻辑抽成了纯函数，
 * 这里在无 UI 环境把边界钉住；真正的写盘失败用断权限 / 只读目录手工复现。
 */
class KnowledgeSavePolicyTest {

    // ---- D-02：Ctrl/Cmd+S 只有成功才写「已保存」 ----

    @Test
    fun `写盘成功才提示已保存`() {
        assertEquals("已保存", saveShortcutMessage(SaveOutcome.Saved(savedAtMs = 123L)))
    }

    @Test
    fun `缓冲与文件一致也算保存成功`() {
        // 没改过任何字时按 Ctrl+S，本来就没有要写的东西；提示「已保存」不撒谎。
        assertEquals("已保存", saveShortcutMessage(SaveOutcome.Unchanged))
    }

    @Test
    fun `保存失败不覆盖上一帧的错误提示`() {
        // 关键回归：旧实现无条件 message = "已保存"，会把「保存失败」盖掉（D-02）。
        assertNull(saveShortcutMessage(SaveOutcome.Failed("保存失败：写不进 /x/notes")))
    }

    @Test
    fun `没有选中笔记时不提示已保存`() {
        assertNull(saveShortcutMessage(SaveOutcome.NothingToSave))
    }

    // ---- D-03：失败后切换必须被拦下 ----

    @Test
    fun `没有失败状态时允许切换`() {
        assertFalse(requiresSaveResolution(null))
        assertFalse(requiresSaveResolution(""))
        assertFalse(requiresSaveResolution("   "))
    }

    @Test
    fun `有未落盘的缓冲时必须先解决保存失败`() {
        assertTrue(requiresSaveResolution("保存失败：写不进 /x/notes"))
    }

    // ---- 状态条：失败态压过「编辑中 / 已保存」 ----

    @Test
    fun `没有选中笔记显示占位状态`() {
        val status = knowledgeSaveStatus(
            loaded = false,
            dirty = false,
            failure = null,
            savedLabel = null,
            extracting = false,
        )
        assertEquals("还没有选中笔记", status.text)
        assertFalse(status.isError)
    }

    @Test
    fun `失败态用错误色且不被已保存盖掉`() {
        val status = knowledgeSaveStatus(
            loaded = true,
            dirty = false,
            failure = "保存失败：写不进 /x/notes",
            savedLabel = "已保存 · 12:00",
            extracting = false,
        )
        assertEquals("保存失败：写不进 /x/notes", status.text)
        assertTrue(status.isError)
    }

    @Test
    fun `未落盘时状态条显示未保存`() {
        // 评审 D-24：dirty 时要明说「未保存」，不能只写「编辑中（自动保存）」，
        // 否则用户以为文件里已经是新内容。
        val status = knowledgeSaveStatus(
            loaded = true,
            dirty = true,
            failure = null,
            savedLabel = "已保存 · 12:00",
            extracting = false,
        )
        assertEquals("未保存 · 自动保存中…", status.text)
        assertTrue(status.text.contains("未保存"))
        assertFalse(status.isError)
    }

    @Test
    fun `已保存状态带时间标签`() {
        val status = knowledgeSaveStatus(
            loaded = true,
            dirty = false,
            failure = null,
            savedLabel = "已保存 · 12:00",
            extracting = false,
        )
        assertEquals("已保存 · 12:00", status.text)
        assertFalse(status.isError)
    }

    @Test
    fun `AI 整理中追加在状态后面`() {
        val idle = knowledgeSaveStatus(
            loaded = true,
            dirty = false,
            failure = null,
            savedLabel = null,
            extracting = true,
        )
        assertEquals("AI 整理中…", idle.text)

        val failed = knowledgeSaveStatus(
            loaded = true,
            dirty = true,
            failure = "保存失败：磁盘只读",
            savedLabel = null,
            extracting = true,
        )
        assertEquals("保存失败：磁盘只读 · AI 整理中…", failed.text)
        assertTrue(failed.isError)
    }

    @Test
    fun `没有任何状态时状态条为空`() {
        val status = knowledgeSaveStatus(
            loaded = true,
            dirty = false,
            failure = null,
            savedLabel = null,
            extracting = false,
        )
        assertEquals("", status.text)
        assertFalse(status.isError)
    }
}
