package dev.trellis.app.desktop

import dev.trellis.sync.SyncConfig
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R3-E 设置/账号/同步/危险区的纯逻辑测试（F-09 / F-10 / F-15）。
 *
 * 这里不组合界面、不发网络：
 * - F-10 冲突账本解析：坏行/坏文件必须跳过，只读、不崩；
 * - F-09 同步错误文案：已知错误不再指路「去改地址」（地址是内置的、界面上改不了）；
 * - 冲突摘要/时间/大小这些展示纯函数。
 */
class R3SettingsTest {

    private val home: File = Files.createTempDirectory("trellis-r3-settings").toFile().apply { deleteOnExit() }
    private val zone = ZoneId.of("Asia/Shanghai")

    @AfterTest
    fun cleanUp() {
        home.deleteRecursively()
    }

    // ---------------------------------------------------------------- F-10 冲突账本

    private fun writeConflictLog(vararg lines: String) {
        val dir = File(home, "sync").apply { mkdirs() }
        File(dir, "conflicts.jsonl").writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)
    }

    private fun conflictLine(
        key: String,
        domain: String = SyncConfig.DOMAIN_NOTES,
        at: Long = 1_795_415_520_000L,
        remoteDeleted: Boolean = false,
        copyPath: String? = null,
        remoteSha: String = "0123456789abcdef",
    ): String = buildString {
        append("{\"at\":").append(at)
        append(",\"domain\":\"").append(domain).append('"')
        append(",\"key\":\"").append(key).append('"')
        append(",\"localDevice\":\"dev_TEST\"")
        append(",\"remoteHlc\":\"0001-0001-dev_REMOTE\"")
        append(",\"remoteSha\":\"").append(remoteSha).append('"')
        append(",\"remoteDeleted\":").append(remoteDeleted)
        if (copyPath != null) append(",\"copyPath\":\"").append(copyPath).append('"')
        append('}')
    }

    @Test
    fun conflictLedgerReadsNewestFirstAndSkipsBrokenLines() {
        File(File(home, "knowledge"), "notes").mkdirs()
        File(File(home, "knowledge"), "notes/old.md").writeText("old", Charsets.UTF_8)
        File(File(home, "knowledge"), "notes/new.md").writeText("new", Charsets.UTF_8)
        File(File(home, "sync"), "conflicts/notes").mkdirs()
        File(File(home, "sync"), "conflicts/notes/new.md.0001.conflict").writeText("remote", Charsets.UTF_8)
        writeConflictLog(
            conflictLine(key = "old.md", at = 1, copyPath = "conflicts/notes/old.md.0001.conflict"),
            "{这不是 JSON，写了一半的行",
            "\uFEFF" + conflictLine(
                key = "new.md",
                at = 2,
                copyPath = "conflicts/notes/new.md.0001.conflict",
            ),
        )

        val rows = readSyncConflicts(home)

        assertEquals(2, rows.size, "坏行要被跳过，不能整份账本丢掉")
        assertEquals("new.md", rows.first().key, "最新的冲突排最前（账本 append-only）")
        assertEquals("old.md", rows.last().key)
        val newest = rows.first()
        assertTrue(newest.localExists, "本机 old/new.md 都在")
        assertEquals(3L, newest.localSize)
        assertTrue(newest.copyExists)
        assertEquals(6L, newest.copySize)
        assertFalse(newest.remoteDeleted)
    }

    @Test
    fun conflictLedgerIsEmptyRatherThanBrokenWhenThereIsNothingToRead() {
        assertTrue(readSyncConflicts(home).isEmpty(), "没同步过/没冲突过是常态，不是错误")

        // 账本里全是坏行：也只得到空列表，不抛异常（设置页因此照常可打开）。
        writeConflictLog("", "  ", "{\"key\":\"\"}", "完全不认识的东西")
        assertTrue(readSyncConflicts(home).isEmpty())

        // 混进行尾/半行也只丢那一行。
        writeConflictLog(conflictLine(key = "ok.md"), "{\"at\":123,\"domain\":")
        assertEquals(1, readSyncConflicts(home).size)
    }

    @Test
    fun conflictRowKeepsMissingSidesVisible() {
        // 远端删除：没有副本；本机文件也已被删掉。
        writeConflictLog(conflictLine(key = "gone.md", remoteDeleted = true))
        val deleted = assertNotNull(readSyncConflicts(home).singleOrNull())
        assertFalse(deleted.localExists)
        assertEquals("本机：文件已不存在", conflictLocalSummary(deleted))
        assertTrue(conflictRemoteSummary(deleted).contains("已删除"), conflictRemoteSummary(deleted))
        assertNull(deleted.copyPath)
    }

    @Test
    fun conflictCopyAndLocalPathsNeverEscapeTheirRoots() {
        writeConflictLog(
            conflictLine(key = "../../../etc/passwd", copyPath = "../../../etc/passwd"),
        )
        val row = assertNotNull(readSyncConflicts(home).singleOrNull())
        assertFalse(row.localExists, "越界 key 不能读 home 之外的文件")
        assertFalse(row.copyExists, "越界 copyPath 不能读 sync 之外的文件")
    }

    @Test
    fun conflictSummariesShowBothSidesAndTheCopy() {
        File(File(home, "knowledge"), "plan-docs/p/_drafts").mkdirs()
        val doc = File(File(home, "knowledge"), "plan-docs/p/总览.md")
        doc.parentFile?.mkdirs()
        doc.writeText("本机内容", Charsets.UTF_8)
        File(File(home, "sync"), "conflicts/plan-docs").mkdirs()
        File(File(home, "sync"), "conflicts/plan-docs/总览.md.0002.conflict")
            .writeText("remote", Charsets.UTF_8)
        writeConflictLog(
            conflictLine(
                key = "p/总览.md",
                domain = SyncConfig.DOMAIN_PLAN_DOCS,
                copyPath = "conflicts/plan-docs/总览.md.0002.conflict",
            ),
        )
        val row = assertNotNull(readSyncConflicts(home).singleOrNull())
        assertTrue(row.localExists)
        assertTrue(conflictLocalSummary(row).contains("本机：文件在"), conflictLocalSummary(row))
        assertTrue(conflictRemoteSummary(row).contains("副本"), conflictRemoteSummary(row))
        assertEquals("01234567", conflictRemoteSummary(row).substringAfter("远端：").take(8))
        // 域短名用于列表前缀，认不出的域原样显示。
        assertEquals("计划文档", syncDomainLabel(SyncConfig.DOMAIN_PLAN_DOCS))
        assertEquals("自定义域", syncDomainLabel("自定义域"))
        assertEquals("笔记", syncDomainLabel(SyncConfig.DOMAIN_NOTES))
    }

    @Test
    fun conflictTimeNeverInventsATimestamp() {
        assertNull(formatConflictTime(null, zone))
        assertNull(formatConflictTime(0L, zone))
        assertTrue(Regex("""\d{2}-\d{2} \d{2}:\d{2}""").matches(formatConflictTime(1_795_415_520_000L, zone)!!))
    }

    @Test
    fun byteSizesAreShortEnoughForTheList() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("1023 B", formatByteSize(1023))
        assertEquals("1.0 KB", formatByteSize(1024))
        assertTrue(formatByteSize(1024L * 1024L * 3).endsWith("MB"))
    }

    // ---------------------------------------------------------------- F-09 同步错误文案

    @Test
    fun knownSyncErrorsNeverPointAtTheAddressUserCannotChange() {
        val samples = listOf(
            "HTTP 530: error code: 1033; notes: fetch failed",
            "HTTP 429: too many requests",
            "java.net.SocketTimeoutException: Read timed out",
            "java.net.UnknownHostException: sync.br3akm.top",
            "连接失败：Connection refused",
        )
        for (raw in samples) {
            val hint = assertNotNull(syncErrorHint(raw), raw)
            assertFalse(hint.nextStep.contains("地址"), "已知错误不该让用户去改地址：${hint.nextStep}")
            assertTrue(hint.nextStep.contains("重试") || hint.nextStep.contains("登录"), hint.nextStep)
        }
    }

    @Test
    fun accountAndSyncServerMismatchOffersTheRealFix() {
        val raw = "账号服务器与同步地址不一致：先登录这个地址，或改同步地址"
        assertTrue(isSyncAccountMismatch(raw))
        val hint = assertNotNull(syncErrorHint(raw))
        assertTrue(hint.headline.contains("对不上"), hint.headline)
        assertTrue(hint.nextStep.contains("重新开启同步"), hint.nextStep)
        assertFalse(hint.nextStep.contains("改同步地址"), hint.nextStep)
        assertNull(hint.rawDetail, "这是已知状态，不用把内部原文糊到界面上")
        assertFalse(isSyncAccountMismatch(null))
        assertFalse(isSyncAccountMismatch("HTTP 530: error code: 1033"))
    }

    @Test
    fun settingsNotesKeepSuccessNeutralAndFailureRed() {
        // 正常结果不染红（以前 SyncSection 把 note 一律当错误色）。
        assertFalse(settingsNoteIsError("已关闭同步"))
        assertFalse(settingsNoteIsError("已开启同步：https://sync.br3akm.top"))
        assertFalse(settingsNoteIsError("已退出登录"))
        // 失败/做不到的结果要红。
        assertTrue(settingsNoteIsError("同步配置没写成：磁盘只读"))
        assertTrue(settingsNoteIsError("已开启，但首轮失败：连接超时"))
        assertTrue(settingsNoteIsError("先登录账号"))
        assertTrue(settingsNoteIsError("打不开冲突文件夹；路径：/tmp/x"))
    }

    @Test
    fun loginExpiryStillPointsAtTheAccountSection() {
        val hint = assertNotNull(syncErrorHint("登录已过期，请在「账号」里重新登录"))
        assertTrue(hint.headline.contains("登录"))
        assertTrue(hint.nextStep.contains("重新登录"))
    }
}
