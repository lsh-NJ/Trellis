package dev.trellis.app.desktop

import dev.trellis.sync.SyncReport
import dev.trellis.sync.SyncProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncCornerProgressTest {

    @Test
    fun noChangeOrOnlyPushIsHandledConservatively() {
        assertNull(syncCornerLabel(SyncReport()))
        assertNull(syncCornerLabel(SyncReport(pulled = 0, pushed = 0, conflicts = 0)))
        assertEquals("已同步 2 项", syncCornerLabel(SyncReport(pushed = 2)))
        assertEquals("已同步 1 项", syncCornerLabel(SyncReport(pulled = 0, pushed = 1)))
    }

    @Test
    fun pulledUpdatesAreShownWithCount() {
        assertEquals("已更新 2 项", syncCornerLabel(SyncReport(pulled = 2)))
        assertEquals("已更新 3 项", syncCornerLabel(SyncReport(pulled = 2, conflicts = 1)))
        // 既有拉取又有本地上传：提示以“已更新”为准，数字是拉取 + 冲突数。
        assertEquals("已更新 1 项", syncCornerLabel(SyncReport(pulled = 1, pushed = 4)))
    }

    @Test
    fun errorsShowShortFailureHint() {
        assertEquals(
            "同步失败",
            syncCornerLabel(SyncReport(pulled = 1, errors = listOf("HTTP 530"))),
        )
    }

    @Test
    fun stagedProgressNamesTheCurrentDomainAndCountsSteps() {
        assertEquals("同步中…", syncProgressText(null))
        assertEquals("同步中 1/3 · 笔记", syncProgressText(SyncProgress(completed = 0, total = 3, domainId = "notes")))
        assertEquals("同步中 2/3", syncProgressText(SyncProgress(completed = 2, total = 3)))
        assertEquals("同步中 3/3 · 打卡", syncProgressText(SyncProgress(completed = 2, total = 3, domainId = "check-ins")))
        assertEquals("活动分类", syncProgressDomainLabel("activity-taxonomy"))
        assertEquals("custom", syncProgressDomainLabel("custom"))

        assertEquals(0f, syncProgressFraction(null))
        assertEquals(1f / 6f, syncProgressFraction(SyncProgress(0, 3, "notes")), 0.0001f)
        assertEquals(2f / 3f, syncProgressFraction(SyncProgress(2, 3)), 0.0001f)
        assertEquals(1f, syncProgressFraction(SyncProgress(3, 3)))
    }

    @Test
    fun automaticSyncOnlyHintsWhenRemoteUpdatesArrived() {
        assertNull(syncAutoCornerLabel(SyncReport()))
        assertNull(syncAutoCornerLabel(SyncReport(pushed = 3)))
        assertNull(syncAutoCornerLabel(SyncReport(errors = listOf("HTTP 530"))))
        assertEquals("已更新 2 项", syncAutoCornerLabel(SyncReport(pulled = 2)))
        assertEquals("已更新 3 项", syncAutoCornerLabel(SyncReport(pulled = 2, conflicts = 1, pushed = 1)))
    }
}
