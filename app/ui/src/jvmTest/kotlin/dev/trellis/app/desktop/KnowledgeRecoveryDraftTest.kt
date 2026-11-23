package dev.trellis.app.desktop

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 知识库失败缓冲收尾（R0.5 / 评审 D-02、D-03 残留）的纯逻辑测试。
 *
 * 覆盖两件事：
 * 1. P1：离开页面时写盘失败 → 恢复草稿落在 `notes/.recovery/`，内容含标题 + 正文 + 时间，
 *    且不会被当成正常笔记（不进列表 / 搜索 / 概念索引）；保存成功后按 noteId 清理。
 * 2. P2：一次写盘后的统一收尾策略——成功清失败态、失败记原因，同时成功才清理恢复草稿。
 *
 * 真正的「磁盘写不进去」用把 `.recovery` 先建成普通文件来模拟；不碰系统权限。
 */
class KnowledgeRecoveryDraftTest {

    private val zone: ZoneId = ZoneOffset.ofHours(8)
    private val nowMs: Long = Instant.parse("2026-11-23T06:00:00Z").toEpochMilli() // 14:00 +08:00

    private fun clock(): TrellisClock = object : TrellisClock {
        override val zone: ZoneId = this@KnowledgeRecoveryDraftTest.zone
        override fun nowMs(): Long = nowMs
        override fun monotonicMs(): Long = nowMs
        override fun today(): LocalDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        override fun isoWeek(): String = isoWeekOf(today())
        override fun simulatedDate(): LocalDate? = null
    }

    private fun tempDir(prefix: String): File {
        val dir = File.createTempFile(prefix, "")
        dir.delete()
        dir.mkdirs()
        return dir
    }

    private fun note(
        id: String = "n_20261123_140000_abcd",
        title: String = "恢复标题",
        body: String = "第一段\n\n第二段正文",
        at: Long = nowMs,
    ): KnowledgeNote = KnowledgeNote(
        id = id,
        title = title,
        body = body,
        createdAt = at,
        updatedAt = at,
    )

    // ---- P1：恢复草稿本身 ----

    @Test
    fun `恢复草稿写在 notes 下的 recovery 子目录且含标题正文时间`() {
        val notesDir = tempDir("trellis-recovery-")
        val draft = assertNotNull(
            writeKnowledgeRecoveryDraft(notesDir, note(body = "没来得及保存的正文"), zone),
        )

        assertEquals(knowledgeRecoveryDir(notesDir), draft.parentFile, "草稿应放在 notes/.recovery/")
        assertTrue(draft.isFile)
        val raw = draft.readText(Charsets.UTF_8)
        assertTrue(raw.contains("title: 恢复标题"), "文件里要有标题：$raw")
        assertTrue(raw.contains("没来得及保存的正文"), "文件里要有正文：$raw")
        assertTrue(raw.contains("updated: 2026-11-23T14:00:00+08:00"), "文件里要有失败时刻：$raw")
        assertTrue(
            draft.name.startsWith("n_20261123_140000_abcd-20261123_140000"),
            "文件名应带 noteId + 时间：${draft.name}",
        )
    }

    @Test
    fun `恢复草稿不进入笔记列表搜索与概念索引`() {
        val home = tempDir("trellis-recovery-store-")
        val store = KnowledgeStore(home, clock())
        val saved = store.create("正常笔记")
        assertTrue(store.save(saved.copy(body = "正常正文", concepts = listOf("向量检索"))))

        writeKnowledgeRecoveryDraft(
            store.notesDir,
            note(id = saved.id, title = "草稿标题", body = "草稿暗号正文 [[不该出现]]").copy(
                concepts = listOf("草稿概念"),
            ),
            zone,
        )

        // 列表里只有真正保存过的那篇。
        assertEquals(listOf(saved.id), store.list().map { it.id })
        // 搜索不会命中草稿目录里的内容。
        assertTrue(store.search("草稿暗号").notes.isEmpty(), "恢复草稿不该进搜索结果")
        // 概念索引不会读到草稿 frontmatter 里的概念。
        assertTrue(store.conceptIndex().none { it.name == "草稿概念" })
        // 正常笔记自己的概念还在（证明索引没被恢复草稿整体带偏）。
        assertTrue(store.conceptIndex().any { it.name == "向量检索" })
    }

    @Test
    fun `同一秒多次失败不会互相覆盖`() {
        val notesDir = tempDir("trellis-recovery-dup-")
        val first = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(body = "第一版"), zone))
        val second = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(body = "第二版"), zone))

        assertTrue(first.isFile && second.isFile)
        assertTrue(first != second, "同一秒的两份草稿要能同时留下，不能互相覆盖")
        assertEquals("第一版", parseNoteMarkdown("x", first.readText(Charsets.UTF_8), zone, nowMs).body)
        assertEquals("第二版", parseNoteMarkdown("x", second.readText(Charsets.UTF_8), zone, nowMs).body)
    }

    @Test
    fun `恢复目录写不进去时返回 null 不抛异常`() {
        val notesDir = tempDir("trellis-recovery-broken-")
        // 把 .recovery 先占成普通文件：mkdirs 失败，兜底只能返回 null。
        assertTrue(File(notesDir, KNOWLEDGE_RECOVERY_DIR_NAME).writeText("占位").let { true })

        assertNull(writeKnowledgeRecoveryDraft(notesDir, note(), zone))
        assertTrue(knowledgeRecoveryDrafts(notesDir, note().id).isEmpty())
    }

    // ---- P1：清理策略 ----

    @Test
    fun `保存成功后只清理同一篇笔记的旧草稿`() {
        val notesDir = tempDir("trellis-recovery-clean-")
        val mineA = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(body = "a1"), zone))
        val mineB = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(body = "a2"), zone))
        val other = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(id = "n_other", body = "b"), zone))

        assertEquals(2, knowledgeRecoveryDrafts(notesDir, "n_20261123_140000_abcd").size)
        assertEquals(2, cleanupKnowledgeRecoveryDrafts(notesDir, "n_20261123_140000_abcd"))

        assertFalse(mineA.exists())
        assertFalse(mineB.exists())
        assertTrue(other.isFile, "别篇笔记的恢复草稿不能顺手删掉")
        // 再清理一次没有可删的：幂等。
        assertEquals(0, cleanupKnowledgeRecoveryDrafts(notesDir, "n_20261123_140000_abcd"))
    }

    @Test
    fun `清理不会误删 id 前缀相同的其它笔记草稿`() {
        val notesDir = tempDir("trellis-recovery-prefix-")
        val base = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(id = "n_a", body = "base"), zone))
        val longer = assertNotNull(writeKnowledgeRecoveryDraft(notesDir, note(id = "n_a-extra", body = "longer"), zone))

        assertEquals(1, cleanupKnowledgeRecoveryDrafts(notesDir, "n_a"))
        assertFalse(base.exists())
        assertTrue(longer.isFile, "id 只是前缀相同，不是同一篇笔记")
    }

    @Test
    fun `能读回最新一份恢复草稿的标题与正文`() {
        val notesDir = tempDir("trellis-recovery-read-")
        val older = assertNotNull(
            writeKnowledgeRecoveryDraft(notesDir, note(title = "旧标题", body = "旧正文", at = nowMs), zone),
        )
        val newer = assertNotNull(
            writeKnowledgeRecoveryDraft(notesDir, note(title = "新标题", body = "最新正文", at = nowMs + 60_000), zone),
        )
        assertTrue(older.setLastModified(1_000L))
        assertTrue(newer.setLastModified(2_000L))

        val restored = assertNotNull(readLatestKnowledgeRecoveryDraft(notesDir, note().id, zone))
        assertEquals(newer, restored.file)
        assertEquals("新标题", restored.note.title)
        assertEquals("最新正文", restored.note.body)
    }

    @Test
    fun `没有恢复草稿时读回 null`() {
        assertNull(readLatestKnowledgeRecoveryDraft(tempDir("trellis-recovery-none-"), "n_x", zone))
    }

    // ---- P2：写盘成功 / 失败的统一收尾 ----

    @Test
    fun `写盘成功收口清失败态并清理这篇的旧草稿`() {
        val settlement = settleSaveOutcome(success = true, noteId = "n_1")
        assertTrue(settlement.clearFailure)
        assertEquals("n_1", settlement.recoveryCleanupNoteId)
        assertNull(settlement.failure)
    }

    @Test
    fun `写盘失败收口记录原因且不清理草稿`() {
        val failed = settleSaveOutcome(success = false, noteId = "n_1", failure = "保存失败：磁盘只读")
        assertFalse(failed.clearFailure)
        assertNull(failed.recoveryCleanupNoteId)
        assertEquals("保存失败：磁盘只读", failed.failure)

        // 没给具体原因也要有兜底文案，不能是空的成功态。
        val bare = settleSaveOutcome(success = false, noteId = null)
        assertFalse(bare.clearFailure)
        assertEquals("保存失败", bare.failure)
    }

    // ---- app.log ----

    @Test
    fun `恢复草稿会在 app log 留一行`() {
        val home = tempDir("trellis-recovery-log-")
        appendKnowledgeRecoveryLog(home, "知识库保存失败，已写恢复草稿：/x/notes/.recovery/n_a-1.md")

        val log = File(home, "app.log")
        assertTrue(log.isFile)
        val text = log.readText(Charsets.UTF_8)
        assertTrue(text.contains("知识库保存失败，已写恢复草稿"))
        assertTrue(text.trimEnd().endsWith(".md"), "一行一条，追加后仍是一行：$text")
    }

    @Test
    fun `app log 写不进去也不抛`() {
        // 拿一个普通文件当 home：无法在它下面建 app.log。
        val brokenHome = File.createTempFile("trellis-recovery-bad-home-", "")
        appendKnowledgeRecoveryLog(brokenHome, "不该把异常抛给调用方")
        brokenHome.delete()
    }
}
