package dev.trellis.app.desktop

import dev.trellis.ai.LlmConfig
import dev.trellis.ai.LlmConfigLoader
import dev.trellis.ai.LlmImport
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R4-D 设置/账号/隐私/插件/LLM 的纯逻辑测试（F-20~F-29、F-34、A-27）。
 *
 * 不组合界面、不发网络、不开系统面板：所有判定都抽在纯函数里，这里钉住它们的口径。
 * 真机上才能验证的东西（目录选择器真的弹出、长名悬停展开效果）在交付报告里注明。
 */
class R4SettingsTest {

    private val home: File = Files.createTempDirectory("trellis-r4-settings").toFile().apply { deleteOnExit() }

    @AfterTest
    fun cleanUp() {
        home.deleteRecursively()
    }

    // ---------------------------------------------------------------- F-21 占位符

    @Test
    fun folderPlaceholderSpeaksTheUsersPlatform() {
        assertTrue(syncFolderPlaceholder("Mac OS X", desktop = true).contains("/Users/"))
        assertTrue(syncFolderPlaceholder("Windows 11", desktop = true).contains("C:\\Users\\"))
        assertTrue(syncFolderPlaceholder("Linux", desktop = true).contains("/home/"))
        // 手机没有目录选择器：直接说手输，不再给一个它做不到的例子。
        val mobile = syncFolderPlaceholder("Linux", desktop = false)
        assertTrue(mobile.contains("手输") || mobile.contains("暂不支持"), mobile)
        assertFalse(mobile.contains("/home/"), "手机不该再看见桌面路径示例")
    }

    // ---------------------------------------------------------------- F-22 隐私事实

    @Test
    fun syncPrivacyNoteTellsWhereDataGoesInBothTransports() {
        val http = syncPrivacyNote(isHttp = true, baseUrl = "https://sync.example.com", remotePath = "")
        // 事实四件套：传什么、去哪、是否加密、关掉后远端怎么办。
        assertTrue(http.contains("知识库笔记与计划文档"), http)
        assertTrue(http.contains("https://sync.example.com"), "要说清服务器地址")
        assertTrue(http.contains("HTTPS"), "要说明传输加密")
        assertTrue(http.contains("账号隔离") || http.contains("账号自己的目录"), "要说明账号之间如何隔离")
        assertTrue(http.contains("关闭同步不会删除"), "关掉同步不等于删远端，这句必须写")
        assertFalse(http.contains("安全可靠"), "不写营销形容词")

        val folder = syncPrivacyNote(isHttp = false, baseUrl = "", remotePath = "/Volumes/sync")
        assertTrue(folder.contains("/Volumes/sync"), "文件夹模式要说清写到哪个目录")
        assertTrue(folder.contains("明文"), "文件夹模式是明文文件，必须说明")
        assertTrue(folder.contains("关闭同步不会删除"), folder)

        // 还没填目录也要能显示（不能出现空引号）。
        assertTrue(syncPrivacyNote(false, "", "").contains("所选目录"))
    }

    // ---------------------------------------------------------------- F-23 本地 endpoint

    @Test
    fun localEndpointDetectionCoversTheAgreedHosts() {
        val local = listOf(
            "http://localhost:11434/v1/chat/completions",
            "http://127.0.0.1:11434/v1",
            "http://[::1]:11434/v1/chat/completions",
            "http://0.0.0.0:8000/v1",
            "http://LOCALHOST/v1",
            "http://localhost",
            // 审查 P2：带 userinfo / query / 尾点 / 裸 IPv6 的写法也要认出来。
            "http://user:pass@localhost:8080/v1",
            "http://localhost?x=1",
            "http://localhost./v1",
        )
        for (endpoint in local) {
            assertTrue(LlmImport.isLocalEndpoint(endpoint), "应判为本地：$endpoint")
        }
        val remote = listOf(
            "https://api.deepseek.com/v1/chat/completions",
            "https://api.openai.com/v1/chat/completions",
            "http://notlocalhost.example.com/v1",
            "http://192.168.1.20:11434/v1",
            "",
        )
        for (endpoint in remote) {
            assertFalse(LlmImport.isLocalEndpoint(endpoint), "不该判为本地：$endpoint")
        }
    }

    @Test
    fun localModelCanBeImportedWithoutAKey() {
        // 只贴本地地址（没有 key）也算合法配置。
        val byAddress = LlmImport.parse(
            "http://localhost:11434/v1/chat/completions",
            "http://localhost:11434/v1/chat/completions",
            "qwen2.5:7b",
        )
        val config = assertNotNull(byAddress.config, byAddress.error)
        assertEquals("http://localhost:11434/v1/chat/completions", config.endpoint)
        assertEquals("", config.apiKey)
        assertEquals("qwen2.5:7b", config.model)

        // 空输入 + 本地预设（界面「选 Ollama 直接点保存」）也要能过。
        val empty = LlmImport.parse("", "http://127.0.0.1:11434/v1", "qwen2.5:7b")
        assertNotNull(empty.config, empty.error)

        // JSON 里没写 apiKey、但地址是本地的，同样接受。
        val json = LlmImport.parse(
            """{"endpoint":"http://localhost:11434/v1","model":"qwen2.5:7b"}""",
            "https://api.deepseek.com/v1/chat/completions",
            "deepseek-chat",
        )
        assertNotNull(json.config, json.error)

        // 远端服务缺 key 仍然是错——这一条不能因为 F-23 被放宽。
        val remoteNoKey = LlmImport.parse("https://api.deepseek.com/v1", "https://api.deepseek.com/v1/chat/completions", "deepseek-chat")
        assertNull(remoteNoKey.config)
        assertNotNull(remoteNoKey.error)
        assertTrue(remoteNoKey.error!!.contains("key"), remoteNoKey.error!!)
    }

    @Test
    fun localConfigWithoutKeyCountsAsConfigured() {
        // F-23 的关键一步：校验允许空 key 之后，load() 也必须认它是「已配置」，
        // 否则设置页会一边保存成功、一边显示未配置。
        LlmConfigLoader.save(home, LlmConfig("http://localhost:11434/v1/chat/completions", "", "qwen2.5:7b"))
        val loaded = assertNotNull(LlmConfigLoader.load(home), "本地服务空 key 应算已配置")
        assertEquals("", loaded.apiKey)
        assertEquals("http://localhost:11434/v1/chat/completions", loaded.endpoint)
        assertNotNull(LlmConfigLoader.fromFile(home))

        // 非本地空 key：仍然当作「没配置」（保持旧行为）。
        LlmConfigLoader.save(home, LlmConfig("https://api.deepseek.com/v1/chat/completions", "", "deepseek-chat"))
        assertNull(LlmConfigLoader.load(home), "远端服务空 key 仍应是未配置")
        assertNull(LlmConfigLoader.fromFile(home))

        // 有 key 的远端配置行为不变。
        LlmConfigLoader.save(home, LlmConfig("https://api.deepseek.com/v1/chat/completions", "sk-1234567890", "deepseek-chat"))
        val normal = assertNotNull(LlmConfigLoader.load(home))
        assertEquals("sk-1234567890", normal.apiKey)
    }

    // ---------------------------------------------------------------- F-20 账号弹窗

    @Test
    fun onlyRealSuccessClosesTheAccountDialog() {
        assertTrue(accountDialogSucceeded("已登录：break"))
        assertTrue(accountDialogSucceeded("已注册并登录：break"))
        // 失败文案不能被当成成功：以前用 startsWith("已") 会误关窗。
        assertFalse(accountDialogSucceeded("已过期：请重新登录"))
        assertFalse(accountDialogSucceeded("用户名或密码不对"))
        assertFalse(accountDialogSucceeded(null))
        assertFalse(accountDialogSucceeded(""))
    }

    // ---------------------------------------------------------------- F-24 清空结果

    @Test
    fun wipeTargetsAreShownAsHumanNamesNotRawPaths() {
        assertEquals("学习计划库（含备份）", wipeTargetLabel("plans/plan.db"))
        assertEquals("学习计划库（含备份）", wipeTargetLabel("plans/plan.db.bak-20261123"))
        assertEquals("会话记录", wipeTargetLabel("chat"))
        assertEquals("知识库笔记", wipeTargetLabel("knowledge/notes"))
        assertEquals("练习作答记录", wipeTargetLabel("exams/attempts.jsonl"))
        // 未知目标也不能整条路径上屏，只留文件名。
        assertEquals("weird.bin", wipeTargetLabel("some/internal/dir/weird.bin"))

        // plan.db 与它的多个备份只算一类（确认框不会列出 6 行一样的话）。
        val plans = File(home, "plans").apply { mkdirs() }
        val targets = listOf(
            File(plans, "plan.db"),
            File(plans, "plan.db.bak-1"),
            File(plans, "plan.db.bak-2"),
            File(home, "chat"),
        )
        assertEquals(listOf("学习计划库（含备份）", "会话记录"), wipeTargetLabels(home, targets))
    }

    @Test
    fun wipeResultSeparatesDeletedCountFromFailureReasons() {
        val ok = WipeResult(deleted = listOf("chat", "chat/a.json"), failed = emptyList())
        assertEquals("已删除 2 项", wipeResultHeadline(ok))

        // 失败原因（例如「正在对话/整理中」）只能出现在「没删掉」一块，不能混进文件列表。
        val partial = WipeResult(deleted = listOf("chat"), failed = listOf("正在对话/整理中，等这一轮结束再清"))
        val headline = wipeResultHeadline(partial)
        assertEquals("已删除 1 项；另有 1 项没删掉", headline)
        assertFalse(headline.contains("正在对话"), "失败原因不能挤进摘要行")

        val allFailed = WipeResult(deleted = emptyList(), failed = listOf("正在对话/整理中，等这一轮结束再清"))
        assertEquals("什么也没删掉（1 项没删成）", wipeResultHeadline(allFailed))
    }

    // ---------------------------------------------------------------- F-29 状态行

    @Test
    fun accountStatusIsShortenedButBodyKeepsTheFullName() {
        assertEquals("break · 管理员", accountSectionStatus("break", admin = true))
        assertEquals("break · 用户", accountSectionStatus("break", admin = false))
        val longName = "一个非常非常长的显示名字超过了页头能放下的宽度"
        val short = accountSectionStatus(longName, admin = false)
        assertTrue(short.length < longName.length, "长显示名必须截断，否则页头会被省略号吃掉")
        assertTrue(short.contains("…"), short)
        assertTrue(short.endsWith("· 用户"), short)
        // 空显示名也有兜底，不能出现「 · 用户」。
        assertEquals("（无显示名） · 用户", accountSectionStatus("  ", admin = false))
    }

    @Test
    fun llmSummarySaysLocalServiceInsteadOfEmptyKey() {
        val local = llmConfigSummary(LlmConfig("http://localhost:11434/v1/chat/completions", "", "qwen2.5:7b"))
        assertTrue(local.contains("本地服务，无需 key"), local)
        assertFalse(local.contains("（空）"), "本地服务不该显示成「key （空）」像是配置缺了一块")

        val remote = llmConfigSummary(
            LlmConfig("https://api.deepseek.com/v1/chat/completions", "sk-1234567890abcd", "deepseek-chat"),
        )
        assertTrue(remote.contains("key …abcd"), remote)
    }

    // ---------------------------------------------------------------- F-34 管家时间

    @Test
    fun stewardTimeAcceptsAnyValidHhMm() {
        assertEquals("08:15", parseStewardTimeInput("08:15"))
        assertEquals("08:15", parseStewardTimeInput(" 8:15 "))
        assertEquals("00:00", parseStewardTimeInput("0:00"))
        assertEquals("23:59", parseStewardTimeInput("23:59"))
        // 非法输入不落盘（界面就地标红），底层 StewardStore.normalizeStewardTime 仍会兜底。
        assertNull(parseStewardTimeInput("24:00"))
        assertNull(parseStewardTimeInput("08:60"))
        assertNull(parseStewardTimeInput("815"))
        assertNull(parseStewardTimeInput("08:15:00"))
        assertNull(parseStewardTimeInput(""))
    }

    // ---------------------------------------------------------------- F-27 分组索引

    @Test
    fun editorIsNoLongerASectionButJumpTargetsStillWork() {
        // F-27 把编辑器框架选择收进「高级 / 开发者」，主列表少了一项。
        assertFalse("editor" in SETTINGS_ITEM_ORDER, "编辑器不该再占主列表一项")
        assertTrue("advanced" in SETTINGS_ITEM_ORDER)
        // 跳转索引的六个落点仍然存在且顺序不变（两套下标都由同一张表查出来）。
        assertEquals(
            listOf("账号", "同步", "插件", "外观", "学习", "高级"),
            SETTINGS_JUMP_TARGETS.map { it.first },
        )
        val indices = SETTINGS_JUMP_TARGETS.map { settingsSectionIndex(it.second) }
        assertEquals(indices.sorted(), indices, "跳转索引顺序必须和页面发射顺序一致")
        assertEquals(0, settingsSectionIndex("editor"), "已移除的 key 落回页头，不能滚到别的区段")
    }
}
