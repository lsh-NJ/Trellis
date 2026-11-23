package dev.trellis.app.mobile

import dev.trellis.app.desktop.TAB_ACTIVITY
import dev.trellis.app.desktop.TAB_CHAT
import dev.trellis.app.desktop.TAB_DIAG
import dev.trellis.app.desktop.TAB_GOALS
import dev.trellis.app.desktop.TAB_KNOWLEDGE
import dev.trellis.app.desktop.TAB_PLAN
import dev.trellis.app.desktop.TAB_PLUGINS
import dev.trellis.app.desktop.TAB_PRACTICE
import dev.trellis.app.desktop.TAB_SETTINGS
import dev.trellis.app.desktop.TAB_TASKS
import kotlin.test.Test
import kotlin.test.assertEquals

/** 手机页签与 runtime.currentTab 的映射必须一一对上，AI/插件才能真的切页。 */
class PhoneNavigationTest {

    @Test
    fun topLevelTabsRoundTrip() {
        PhoneTab.entries.forEach { tab ->
            assertEquals(tab, phoneTabFor(runtimeTabFor(tab)), tab.name)
        }
    }

    @Test
    fun subPagesMapToTheirRuntimeTabs() {
        assertEquals(TAB_PLUGINS, runtimeTabForSubPage(PhoneSubPage.Plugins))
        assertEquals(TAB_ACTIVITY, runtimeTabForSubPage(PhoneSubPage.Activity))
        assertEquals(TAB_DIAG, runtimeTabForSubPage(PhoneSubPage.Diagnostics))
        assertEquals(TAB_GOALS, runtimeTabForSubPage(PhoneSubPage.Goals))
        assertEquals(TAB_PRACTICE, runtimeTabForSubPage(PhoneSubPage.Practice))
        assertEquals(TAB_KNOWLEDGE, runtimeTabForSubPage(PhoneSubPage.PlanDoc))
    }

    @Test
    fun runtimeTabsWithoutASinglePhoneTabMapToMe() {
        assertEquals(null, phoneTabFor(TAB_PLUGINS))
        assertEquals(null, phoneTabFor(TAB_DIAG))
        assertEquals(null, phoneTabFor(TAB_ACTIVITY))
        assertEquals(TAB_SETTINGS, runtimeTabFor(PhoneTab.Me))
        assertEquals(TAB_CHAT, runtimeTabFor(PhoneTab.Chat))
        assertEquals(TAB_KNOWLEDGE, runtimeTabFor(PhoneTab.Knowledge))
        assertEquals(TAB_PLAN, runtimeTabFor(PhoneTab.Plan))
        assertEquals(TAB_TASKS, runtimeTabFor(PhoneTab.Today))
    }
}
