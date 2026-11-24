package dev.trellis.app.desktop

import dev.trellis.ai.LlmConfig
import dev.trellis.ai.LlmConfigLoader
import dev.trellis.kernel.audit.Actor
import dev.trellis.kernel.audit.AuditEntry
import dev.trellis.kernel.audit.AuditOutcome
import dev.trellis.kernel.core.PluginId
import dev.trellis.kernel.diag.ErrorCode
import dev.trellis.kernel.diag.KernelError
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.Files
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * R2 设置/诊断（F-05/08/13/14/16/17/18/19）的纯逻辑测试。
 *
 * 这里不组合任何界面、不发任何网络：模型 API 的校验器全部用假函数注入。
 */
class R2SettingsFixesTest {

    private val home: File = Files.createTempDirectory("trellis-r2-settings").toFile().apply { deleteOnExit() }

    @AfterTest
    fun cleanUp() {
        home.deleteRecursively()
    }

    private val sampleConfig = LlmConfig(
        endpoint = "https://api.deepseek.com/v1/chat/completions",
        apiKey = "sk-1234567890abcd",
        model = "deepseek-chat",
    )

    // ---------------------------------------------------------------- F-05 索引

    @Test
    fun settingsItemOrderIsStableAndStartsWithHeaderAndIndex() {
        assertEquals("header", SETTINGS_ITEM_ORDER.first())
        assertEquals("index", SETTINGS_ITEM_ORDER[1], "F-05 的分组索引紧跟页头")
        assertEquals(
            SETTINGS_ITEM_ORDER.size,
            SETTINGS_ITEM_ORDER.distinct().size,
            "key 不能重复，否则滚动下标会指错",
        )
        assertTrue("notifications" in SETTINGS_ITEM_ORDER, "F-18 的通知分组要占一个稳定下标")
        assertTrue("advanced" in SETTINGS_ITEM_ORDER, "F-16 的高级/开发者分组要占一个稳定下标")
        assertFalse("knowledge-link" in SETTINGS_ITEM_ORDER, "旧的笔记联动区已并入通知")
    }

    @Test
    fun jumpTargetsExistAndAreInEmissionOrder() {
        assertEquals(
            listOf("账号", "同步", "插件", "外观", "学习", "高级"),
            SETTINGS_JUMP_TARGETS.map { it.first },
        )
        val indices = SETTINGS_JUMP_TARGETS.map { settingsSectionIndex(it.second) }
        for ((target, index) in SETTINGS_JUMP_TARGETS.zip(indices)) {
            assertTrue(target.second in SETTINGS_ITEM_ORDER, "跳转目标「" + target.first + "」没有对应区段")
            assertTrue(index > 0, "跳转目标「" + target.first + "」不能落回页头")
        }
        assertEquals(indices.sorted(), indices, "索引顺序必须和页面发射顺序一致")
        assertEquals(0, settingsSectionIndex("no-such-section"), "未知区段落回页头，不能滚错地方")
    }

    // ---------------------------------------------------------------- F-08 模型 API

    @Test
    fun aFailedProbeNeverWritesLlmJson() = runBlocking {
        val result = saveLlmConfigChecked(home, sampleConfig) { "连接超时：网络太慢" }
        assertFalse(result.ok)
        assertFalse(File(home, "llm.json").exists(), "校验没过时不能落盘")
        assertTrue(result.message.contains("没有写入"), result.message)
        assertTrue(result.message.contains("连接超时"), result.message)
    }

    @Test
    fun aThrowingProbeIsCaughtAndStillWritesNothing() = runBlocking {
        val result = saveLlmConfigChecked(home, sampleConfig) {
            throw ConnectException("Connection refused")
        }
        assertFalse(result.ok)
        assertFalse(File(home, "llm.json").exists())
        assertTrue(result.message.contains("连不上"), result.message)
    }

    @Test
    fun aPassingProbeWritesTheExistingLlmJsonFormat() = runBlocking {
        val result = saveLlmConfigChecked(home, sampleConfig) { null }
        assertTrue(result.ok, result.message)
        assertTrue(result.verified)
        val loaded = LlmConfigLoader.fromFile(home)
        assertEquals(sampleConfig.endpoint, loaded?.endpoint)
        assertEquals(sampleConfig.model, loaded?.model)
        assertEquals(sampleConfig.apiKey, loaded?.apiKey)
        // 状态摘要只能出现 key 尾号，不能把整段 key 写进界面。
        assertTrue(result.message.contains("…abcd"), result.message)
        assertFalse(result.message.contains(sampleConfig.apiKey), result.message)
    }

    @Test
    fun probeFailureMessagesCoverTheCommonOfflineCases() {
        assertTrue(llmProbeFailureMessage(SocketTimeoutException("Read timed out")).contains("超时"))
        assertTrue(llmProbeFailureMessage(UnknownHostException("api.example.invalid")).contains("找不到"))
        assertTrue(llmProbeFailureMessage(IOException("HTTP 401 Unauthorized")).contains("key"))
        assertTrue(llmProbeFailureMessage(IOException("server exploded")).contains("请求失败"))
    }

    @Test
    fun maskApiKeyOnlyLeaksTheTail() {
        assertEquals("…abcd", maskApiKey("sk-1234567890abcd"))
        assertEquals("…gh", maskApiKey("abcdefgh"))
        assertEquals("（空）", maskApiKey("   "))
        assertFalse(maskApiKey("sk-1234567890abcd").contains("1234567890"))
    }

    // ---------------------------------------------------------------- F-17 自动采纳上限

    @Test
    fun autoAdoptDailyLimitKeepsZeroMeaningUnlimitedAndClampsTheRest() {
        assertEquals(0, StewardSettings().autoAdoptDailyLimit, "默认值保持 0 = 不限")
        for (choice in AUTO_ADOPT_LIMIT_CHOICES) {
            assertEquals(choice, clampAutoAdoptDailyLimit(choice))
        }
        assertEquals(0, clampAutoAdoptDailyLimit(-5))
        assertEquals(10, clampAutoAdoptDailyLimit(99))
        assertEquals(0, StewardSettings(autoAdoptDailyLimit = -3).normalized().autoAdoptDailyLimit)
        assertEquals(10, StewardSettings(autoAdoptDailyLimit = 999).normalized().autoAdoptDailyLimit)
        assertEquals(3, StewardSettings(autoAdoptDailyLimit = 3).normalized().autoAdoptDailyLimit)
        assertEquals(AUTO_ADOPT_LIMIT_CHOICES.sorted(), AUTO_ADOPT_LIMIT_CHOICES)
    }

    // ---------------------------------------------------------------- F-18 通知合并

    @Test
    fun theMasterNotificationSwitchIsTheOrOfBothOriginalFields() {
        assertFalse(notificationMasterOn(autoCompletion = false, stewardDesktop = false))
        assertTrue(notificationMasterOn(autoCompletion = true, stewardDesktop = false))
        assertTrue(notificationMasterOn(autoCompletion = false, stewardDesktop = true))
        assertTrue(notificationMasterOn(autoCompletion = true, stewardDesktop = true))
        // 总开关只把两个原有字段一起置位，不引入第三个配置项。
        assertEquals(true to true, notificationAllSwitches(true))
        assertEquals(false to false, notificationAllSwitches(false))
    }

    // ---------------------------------------------------------------- F-13 快捷键禁用

    @Test
    fun shortcutsAreDisabledOnlyForTheWebViewEditor() {
        assertFalse(shortcutsEditable(MARKDOWN_EDITOR_WEBVIEW))
        assertTrue(shortcutsEditable(MARKDOWN_EDITOR_COMPOSE))
    }

    // ---------------------------------------------------------------- F-14 外观术语

    @Test
    fun appearanceTerminologyDoesNotReuseTheThreeWayFollow() {
        assertEquals("跟随系统明暗", appearanceChoiceLabel("auto"))
        assertEquals("浅色", appearanceChoiceLabel("light"))
        assertEquals("深色", appearanceChoiceLabel("dark"))
        assertTrue(BUILTIN_THEME_LABEL.contains("内置"))
        assertFalse(BUILTIN_THEME_LABEL.contains("跟随"), "主题组不能再出现第三个「跟随」")
    }

    // ---------------------------------------------------------------- F-16 时间调试确认

    @Test
    fun everyTimeDebugActionWarnsThatItWritesSettlements() {
        for (action in DevTimeAction.entries) {
            val text = devTimeConfirmText(action)
            assertTrue(text.contains("结算"), action.label + " 的确认文案必须写明会写结算")
            assertTrue(text.contains("真实数据"), action.label + " 的确认文案必须写明会写真实数据")
        }
        assertEquals(DevTimeAction.entries.size, DevTimeAction.entries.map { it.label }.distinct().size)
    }

    // ---------------------------------------------------------------- F-19 诊断导出

    private fun auditEntry(atMs: Long, action: String = "install") = AuditEntry(
        atMs = atMs,
        actor = Actor.USER,
        action = action,
        pluginId = PluginId("demo.plugin"),
        capability = null,
        detail = "装上了 demo",
        outcome = AuditOutcome.COMPLETED,
    )

    @Test
    fun actionCountLineSaysWhenTheListIsTruncated() {
        assertEquals("共 0 条", diagnosticsActionCountLine(0))
        assertEquals("共 3 条", diagnosticsActionCountLine(3))
        assertEquals("共 20 条", diagnosticsActionCountLine(DIAGNOSTICS_ACTION_LIMIT))
        assertEquals(
            "共 25 条 · 仅显示最近 " + DIAGNOSTICS_ACTION_LIMIT + " 条",
            diagnosticsActionCountLine(25),
        )
    }

    @Test
    fun diagnosticsPageTextCarriesTimesCountsAndTheAppLogPath() {
        val actions = (1..25).map { auditEntry(it * 1000L) }.asReversed()
        val errors = listOf(
            KernelError(
                code = ErrorCode.PLUGIN_LOAD_FAILED,
                pluginId = PluginId("broken.plugin"),
                detail = "插件入口抛了异常",
                atMs = 0L,
            ),
        )
        val report = buildDiagnosticsPageText(
            runtimeReport = "home：/tmp/trellis\napp.log：" + File(home, "app.log").absolutePath,
            actions = actions,
            errors = errors,
            generatedAtMs = 0L,
            zone = ZoneOffset.UTC,
        )
        assertTrue(report.contains("生成时间：1970-01-01 00:00:00"), report)
        assertTrue(report.contains("共 25 条 · 仅显示最近 20 条"), report)
        assertTrue(report.contains("01-01 00:00:01"), "审计记录要带时间")
        assertTrue(report.contains("另有 5 条更早的记录没有导出"), report)
        assertTrue(report.contains("[K015]"), "内核错误要带错误码")
        assertTrue(report.contains("01-01 00:00:00 [K015]"), "错误行要带发生时间")
        assertTrue(report.contains("app.log"), report)
        assertTrue(report.contains("broken.plugin"), report)
    }

    @Test
    fun diagnosticsFileNameIsTimestampedAndSafe() {
        assertEquals("trellis-diagnostics-19700101-000000.txt", diagnosticsFileNameUtc(0L))
        assertTrue(diagnosticsFileName(System.currentTimeMillis()).startsWith("trellis-diagnostics-"))
        assertTrue(diagnosticsFileName(System.currentTimeMillis()).endsWith(".txt"))
    }
}
