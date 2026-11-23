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
 * 回收站（软删除）的文件层测试（评审 D-15）。
 *
 * 只测文件系统语义：删除把文件挪进 `knowledge/.trash/`、撤销挪回、7 天清理。
 * 界面上的 5 秒撤销条与 hover × 属于 UI，不在这一层钉。
 */
class KnowledgeTrashTest {

    private val zone: ZoneId = ZoneOffset.ofHours(8)
    private var nowMs: Long = Instant.parse("2026-11-20T02:00:00Z").toEpochMilli() // 10:00 +08:00

    private fun clock(): TrellisClock = object : TrellisClock {
        override val zone: ZoneId = this@KnowledgeTrashTest.zone
        override fun nowMs(): Long = nowMs
        override fun monotonicMs(): Long = nowMs
        override fun today(): LocalDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        override fun isoWeek(): String = isoWeekOf(today())
        override fun simulatedDate(): LocalDate? = null
    }

    private fun tempHome(): File {
        val dir = File.createTempFile("trellis-knowledge-trash-", "")
        dir.delete()
        dir.mkdirs()
        return dir
    }

    @Test
    fun deleteMovesNoteIntoTrashAndRestoreMovesItBack() {
        val store = KnowledgeStore(tempHome(), clock())
        val note = store.create("被删的")
        assertTrue(store.save(note.copy(body = "# 正文\n\n内容", updatedAt = nowMs)))

        val trashed = assertNotNull(store.trashNote(note.id))
        assertTrue(trashed.file.isFile, "删除后文件应该在回收站里")
        assertEquals(KNOWLEDGE_TRASH_DIR_NAME, trashed.file.parentFile.name)
        // 列表 / 读取 / 存在性都立刻看不到它。
        assertFalse(store.exists(note.id))
        assertNull(store.read(note.id))
        assertTrue(store.list().isEmpty())

        assertTrue(store.restoreFromTrash(trashed))
        assertFalse(trashed.file.exists(), "撤销后回收站里的副本应该没了")
        assertEquals("# 正文\n\n内容", assertNotNull(store.read(note.id)).body)
        assertEquals(listOf(note.id), store.list().map { it.id })
    }

    @Test
    fun trashedFileKeepsFullNoteContentAndDeleteTime() {
        val store = KnowledgeStore(tempHome(), clock())
        val note = store.create("回收站里的标题")
        assertTrue(store.save(note.copy(body = "正文不会丢", updatedAt = nowMs)))

        val trashed = assertNotNull(store.trashNote(note.id))
        assertEquals(nowMs, trashed.deletedAtMs, "删除时刻记在凭据里，也编码进文件名")
        assertTrue(trashed.file.name.startsWith(note.id + "@"), "实际文件名：" + trashed.file.name)
        val raw = trashed.file.readText(Charsets.UTF_8)
        assertTrue(raw.contains("title: 回收站里的标题"))
        assertTrue(raw.contains("正文不会丢"))
    }

    @Test
    fun cleanupRemovesEntriesOlderThanSevenDaysButKeepsRecentOnes() {
        val store = KnowledgeStore(tempHome(), clock())
        val old = store.create("旧删除")
        val oldTrashed = assertNotNull(store.trashNote(old.id))

        // 八天后再删一篇：旧的那条已经超过 7 天，新的还没到。
        nowMs += 8L * 24 * 60 * 60 * 1000
        val recent = store.create("刚删除")
        val recentTrashed = assertNotNull(store.trashNote(recent.id))

        assertEquals(1, store.cleanupTrash())
        assertFalse(oldTrashed.file.exists(), ">7 天的回收站条目应被清掉")
        assertTrue(recentTrashed.file.isFile, "7 天内的条目要保留")
        assertEquals(listOf(recent.id), store.trashEntries().map { it.noteId })
    }

    @Test
    fun listRefreshSweepsExpiredTrash() {
        val store = KnowledgeStore(tempHome(), clock())
        val note = store.create()
        val trashed = assertNotNull(store.trashNote(note.id))

        nowMs += 8L * 24 * 60 * 60 * 1000
        // 列表刷新（store.list）会自动扫一次，不用手动调 cleanupTrash。
        assertTrue(store.list().isEmpty())
        assertFalse(trashed.file.exists(), "列表刷新应清掉过期回收站")
    }

    @Test
    fun restoreRefusesWhenNotesFileReappeared() {
        val store = KnowledgeStore(tempHome(), clock())
        val note = store.create()
        val trashed = assertNotNull(store.trashNote(note.id))
        // 模拟同名笔记又出现了（外部恢复/同步）：撤销不能覆盖新文件。
        File(store.notesDir, note.id + noteFileExtension).writeText("新内容", Charsets.UTF_8)

        assertFalse(store.restoreFromTrash(trashed))
        assertTrue(trashed.file.isFile, "撤销失败时回收站副本必须留着")
        assertEquals("新内容", File(store.notesDir, note.id + noteFileExtension).readText(Charsets.UTF_8))
    }

    @Test
    fun invalidIdCannotBeTrashed() {
        val store = KnowledgeStore(tempHome(), clock())
        assertNull(store.trashNote("../x"))
        assertNull(store.trashNote("n_missing"))
        assertFalse(store.delete("../x"))
    }
}
