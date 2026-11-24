package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * R1-E：设置页区段顺序（F-12）与插件安装结果文案（F-11）的纯逻辑钉子。
 *
 * 页面本身的排版/滚动要在真机上点，这里只钉「点哪滚哪」依赖的那张顺序表和
 * 「装完到底告诉用户什么」——两者都是改一行就可能悄悄坏掉的东西。
 */
class SettingsAndPluginsR1Test {

    /**
     * R2 更新：F-05 在页头后插入了分组索引项（`index`）；F-18 把「笔记联动」并成
     * 「通知」（`notifications`）；F-16 把调试区收进「高级 / 开发者」（`advanced`）。
     * 这里钉的是「产品决定的顺序 + 一个不能少」，R2 改 key 后同步更新。
     */
    private val requiredOrder = listOf(
        "model-api",
        "account",
        "sync",
        "plugins",
        "appearance",
        // R4 F-27：编辑器框架选择收进「高级 / 开发者」的兼容模式，不再占主列表一项。
        "daily-budget",
        "notifications",
        "shortcuts",
        "steward",
        "diagnostics",
        "advanced",
    )

    @Test
    fun settingsSectionsFollowTheRequiredOrder() {
        val actual = SETTINGS_ITEM_ORDER.filter { it in requiredOrder }
        assertEquals(requiredOrder, actual, "设置区段顺序必须与 F-12 一致，且区段一个不能少（R4 去掉了 editor）")
    }

    @Test
    fun pluginAndDiagnosticsAreNoLongerBuried() {
        // 以前插件/诊断分别在第 10/12 项；现在页头 chip 要能很快滚到。
        assertTrue(
            settingsSectionIndex("plugins") <= 5,
            "插件区应在前半页（实际下标 " + settingsSectionIndex("plugins") + "）",
        )
        assertTrue(
            settingsSectionIndex("diagnostics") < settingsSectionIndex("advanced"),
            "诊断要在高级/开发者之前",
        )
    }

    @Test
    fun headerIsFirstAndIndexesAreStable() {
        assertEquals("header", SETTINGS_ITEM_ORDER.first())
        // 同一个 key 多次查询必须得到同一个下标（按表查，不数 item 数量）。
        repeat(3) {
            assertEquals(SETTINGS_ITEM_ORDER.indexOf("diagnostics"), settingsSectionIndex("diagnostics"))
        }
        // 未知 key 落回页头，宁可不滚也不滚错地方。
        assertEquals(0, settingsSectionIndex("not-a-section"))
    }

    @Test
    fun menuShortcutsMapTheSixPagesInNavigationOrder() {
        // F-31：Cmd+1..6 的顺序 = AppScreen.NAV_TABS（任务/计划/知识库/对话/活动/设置）。
        assertEquals(
            listOf("任务", "计划", "知识库", "对话", "活动", "设置"),
            NAV_SHORTCUTS.map { it.second },
        )
        assertEquals(6, NAV_SHORTCUTS.map { it.third }.distinct().size, "六个快捷键必须切到六个不同页面")
        assertEquals(TAB_TASKS, NAV_SHORTCUTS.first().third, "Cmd+1 是任务页")
        assertEquals(TAB_SETTINGS, NAV_SHORTCUTS.last().third, "Cmd+6 是设置页")
    }

    @Test
    fun installSuccessAndFailureMessagesAreVisibleAndSpecific() {
        val ok = installResultMessage("kanban.zip", null)
        assertTrue(ok.first, "error 为 null 应算成功")
        assertTrue(ok.second.contains("kanban.zip"), "成功文案要带文件名，用户才知道装的是哪个")
        assertTrue(ok.second.contains("已安装"))

        val bad = installResultMessage("broken.zip", "压缩包里没有 manifest.json")
        assertFalse(bad.first, "有错误原因时必须是失败态")
        assertTrue(bad.second.startsWith("安装失败"), "失败要先说结果，再说原因")
        assertTrue(bad.second.contains("manifest.json"), "失败原因要原样保留，方便排查")
    }
}
