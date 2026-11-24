package dev.trellis.app.desktop

import dev.trellis.sync.SyncReport
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 同步错误的人话映射（R0 F-03）。
 *
 * 钉住三件事：
 * 1. 已知错误（401/403/5xx/超时/网络）只给「发生了什么 + 下一步」，不倾倒服务端正文；
 * 2. 未知错误保留原文，否则用户和我们都没法排查；
 * 3. 成功状态只有一行「上次同步 HH:mm · 拉取 x，推送 y」。
 */
class SyncMessagesTest {

    @Test
    fun blankErrorHasNoHint() {
        assertNull(syncErrorHint(null))
        assertNull(syncErrorHint(""))
        assertNull(syncErrorHint("   \n  "))
    }

    @Test
    fun status401TellsTheUserToLogInAgain() {
        val hint = assertNotNull(syncErrorHint("HTTP 401: unauthorized"))
        assertTrue(hint.headline.contains("登录"), "应有的说人话标题：${hint.headline}")
        assertTrue(hint.nextStep.contains("重新登录"), "应指到重新登录：${hint.nextStep}")
        assertNull(hint.rawDetail, "已知错误不该把服务端正文糊到界面上")
    }

    @Test
    fun plainLoginExpiredMessageIsAlsoTreatedAs401() {
        val hint = assertNotNull(syncErrorHint("登录已过期，请在「账号」里重新登录"))
        assertTrue(hint.headline.contains("登录"))
        assertTrue(hint.nextStep.contains("重新登录"))
    }

    @Test
    fun status403PointsAtPermissionOrGatewayToken() {
        val hint = assertNotNull(syncErrorHint("HTTP 403：Forbidden"))
        assertTrue(hint.headline.contains("拒绝"))
        assertTrue(hint.nextStep.contains("权限") || hint.nextStep.contains("口令"), hint.nextStep)
        assertNull(hint.rawDetail)
    }

    @Test
    fun serverErrorsUseHumanWordingAndKeepTheStatus() {
        for (code in listOf(500, 502, 503, 530)) {
            val hint = assertNotNull(
                syncErrorHint("注册设备失败：HTTP $code: error code: 1033; notes: fetch failed"),
                "HTTP $code 应该有映射",
            )
            assertTrue(hint.headline.contains("暂时不可用"), "HTTP $code 的头：${hint.headline}")
            assertTrue(hint.headline.contains(code.toString()), "标题里保留状态码便于排查")
            assertNull(hint.rawDetail, "5xx 不把网关正文糊出来")
        }
    }

    @Test
    fun fullWidthColonAndSummaryWrapperStillMapTo5xx() {
        val hint = assertNotNull(
            syncErrorHint("拉取 0，推送 0，冲突 0，错误：注册设备失败：HTTP 530：error code: 1033"),
        )
        assertTrue(hint.headline.contains("HTTP 530"), hint.headline)
    }

    @Test
    fun timeoutTalksAboutTimeoutNotProtocolJargon() {
        val hint = assertNotNull(syncErrorHint("java.net.SocketTimeoutException: Read timed out"))
        assertTrue(hint.headline.contains("超时"), hint.headline)
        assertTrue(hint.nextStep.contains("重试"), hint.nextStep)
        assertNull(hint.rawDetail)
    }

    @Test
    fun unknownHostAndRefusedConnectionsCollapseIntoNetworkHint() {
        val unknownHost = assertNotNull(syncErrorHint("java.net.UnknownHostException: sync.example.com"))
        assertTrue(unknownHost.headline.contains("连不上") || unknownHost.headline.contains("网络"), unknownHost.headline)

        val refused = assertNotNull(syncErrorHint("连接失败：Connection refused (Connection refused)"))
        assertTrue(refused.headline.contains("连不上"), refused.headline)
        assertTrue(refused.nextStep.contains("重试"), refused.nextStep)
        // F-09：同步服务器地址是内置的、界面上改不了，文案不能再让用户去改地址。
        assertFalse(refused.nextStep.contains("地址"), refused.nextStep)
        assertNull(refused.rawDetail)
    }

    @Test
    fun unknownErrorKeepsTheOriginalText() {
        val raw = "服务端返回了看不懂的内容：foo=bar"
        val hint = assertNotNull(syncErrorHint(raw))
        assertEquals("同步失败。", hint.headline)
        assertEquals(raw, hint.rawDetail, "未知错误必须保留原文")
        assertFalse(hint.rawDetail.isNullOrBlank())
    }

    @Test
    fun successLineIsExactlyOneShortLine() {
        val zone = ZoneId.of("Asia/Shanghai")
        val line = syncSuccessLine(
            SyncReport(pulled = 3, pushed = 1, conflicts = 0),
            lastSyncAtMs = 1795415520000L, // 2026-11-23 14:32 +08:00
            zone = zone,
        )
        assertTrue(Regex("""^上次同步 \d{2}:\d{2} · 拉取 3，推送 1$""").matches(line), line)
        assertEquals("上次同步 14:32 · 拉取 3，推送 1", line)
        assertFalse(line.contains("冲突"), "成功行不再念冲突数：$line")
    }

    @Test
    fun successLineWithoutTimestampDoesNotInventOne() {
        val line = syncSuccessLine(SyncReport(pulled = 0, pushed = 0), lastSyncAtMs = null, zone = ZoneId.of("UTC"))
        assertEquals("拉取 0，推送 0", line)
    }

    @Test
    fun clockFormatFollowsTheExistingHHmmConvention() {
        assertEquals("14:32", formatSyncClock(1795415520000L, ZoneId.of("Asia/Shanghai")))
    }
}
