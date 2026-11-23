package dev.trellis.app.desktop

import dev.trellis.kernel.core.ExtensionPointId
import dev.trellis.kernel.core.PluginId
import dev.trellis.ui.SlotCell
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * E-02（轮次差异/撤销）与 E-08（清单统计口径）的纯逻辑测试。
 *
 * E-02 的 bug 形状：以前 diff 是「该轮开始前的快照 vs 当下状态」实时求差，用户在第 3 轮
 * 之后自己换主题、拖布局，会被算进第 2 轮，撤销时一起回滚。现在轮结束时固化终态与
 * 「真正变化的键」，撤销只回滚这些键、且要求当前值仍等于终态。这里钉住：
 * 1. 差异只记该轮真正变化的键；
 * 2. 用户之后改的其它键不进这一轮的差异、撤销也不碰；
 * 3. 用户之后改了**该轮记录过的键**时，撤销必须判定为不安全；
 * 4. 撤销只写回记录过的键，起点的「没有这个键」也能恢复成没有。
 */
class ChatRoundUndoTest {

    private val pointA = ExtensionPointId("slot.tasks.main")
    private val pointB = ExtensionPointId("slot.plan.main")
    private val pluginA = PluginId("demo.a")
    private val pluginB = PluginId("demo.b")

    private fun snapshot(
        prefs: UiPrefs = UiPrefs(),
        layout: Map<ExtensionPointId, List<List<SlotCell>>> = emptyMap(),
        styles: Map<PluginId, PluginCardStyle> = emptyMap(),
        plugins: Set<String> = setOf(pluginA.value),
    ): HostSnapshot = HostSnapshot(
        cardLayout = layout,
        uiPrefs = prefs,
        pluginCardStyles = styles,
        pluginIds = plugins,
    )

    // ---------------------------------------------------------------- E-02：固化哪些键

    @Test
    fun diffOnlyRecordsKeysChangedInThisRound() {
        val before = snapshot()
        val after = snapshot(
            prefs = UiPrefs(radius = 8),
            layout = mapOf(pointA to listOf(listOf(SlotCell(pluginA, 2)))),
        )

        val changes = diffHostSnapshots(before, after)

        assertEquals(2, changes.size)
        assertIs<HostChange.UiPrefsChange>(changes[0])
        assertIs<HostChange.LayoutChange>(changes[1])
        assertTrue(changes[1].text.contains(pointA.value))
        // 同一轮里没变的键（这里是 pluginCardStyles / pluginIds）不进差异。
        assertFalse(changes.any { it is HostChange.StyleChange })
        assertFalse(changes.any { it is HostChange.PluginsChange })
        // 起点/终态完全相同 = 这一轮没动宿主状态。
        assertTrue(diffHostSnapshots(before, before).isEmpty())
    }

    @Test
    fun undoingARoundLeavesLaterUserEditsOnOtherKeysAlone() {
        val roundBefore = snapshot()
        // 这一轮只改了界面偏好（圆角）。
        val roundAfter = snapshot(prefs = UiPrefs(radius = 8))
        val frozen = diffHostSnapshots(roundBefore, roundAfter)
        assertEquals(1, frozen.size)

        // 轮结束之后用户自己又拖了另一处布局 —— 这不是这一轮的改动。
        val current = roundAfter.copy(
            cardLayout = mapOf(pointB to listOf(listOf(SlotCell(pluginB, 3)))),
        )
        // 记录过的键仍等于该轮终态：可以安全撤销。
        assertTrue(changesStillMatch(frozen, current))

        val target = undoHostChanges(frozen, current)
        // 记录过的键：回到轮开始前的样子。
        assertEquals(roundBefore.uiPrefs, target.uiPrefs)
        // 没记录的键：用户后来的布局原样保留。
        assertEquals(current.cardLayout, target.cardLayout)
    }

    @Test
    fun aLaterEditToARecordedKeyMakesUndoUnsafe() {
        val roundBefore = snapshot()
        val roundAfter = snapshot(prefs = UiPrefs(radius = 8))
        val frozen = diffHostSnapshots(roundBefore, roundAfter)

        // 用户在第 3 轮之后又自己把圆角改成 12：该轮记录过的键已不等于终态。
        val current = roundAfter.copy(uiPrefs = UiPrefs(radius = 12))
        assertFalse(changesStillMatch(frozen, current))

        // 撤销目标虽然算得出来，但宿主会先拒绝 —— 这里只钉「不安全」这个判定。
        // （拒绝时宿主返回「这一轮之后你又改过界面，不能安全撤销」。）
    }

    @Test
    fun undoRestoresKeysThatDidNotExistBefore() {
        val before = snapshot()
        val after = snapshot(
            layout = mapOf(pointA to listOf(listOf(SlotCell(pluginA, 1)))),
            styles = mapOf(pluginA to PluginCardStyle(card = "filled", radius = 6)),
        )
        val frozen = diffHostSnapshots(before, after)
        assertEquals(2, frozen.size)

        val target = undoHostChanges(frozen, after)
        // 轮开始前没有这个布局 / 样式：撤销后也不该凭空留下空条目。
        assertTrue(target.cardLayout.isEmpty())
        assertTrue(target.pluginCardStyles.isEmpty())
    }

    @Test
    fun pluginInstallAndRemovalAreShownButNotUndoable() {
        val before = snapshot(plugins = setOf(pluginA.value))
        val after = snapshot(plugins = setOf(pluginA.value, pluginB.value))

        val changes = diffHostSnapshots(before, after)

        assertEquals(1, changes.size)
        val change = changes.single()
        assertIs<HostChange.PluginsChange>(change)
        assertFalse(change.undoable)
        assertTrue(change.text.contains("不可撤销"))
        // 插件集合是内核的文件与数据：宿主撤销不能假装回滚它。
        val target = undoHostChanges(changes, after)
        assertEquals(after.pluginIds, target.pluginIds)
    }

    // ---------------------------------------------------------------- E-04：内部指令不是用户发言

    @Test
    fun autoSchedulePromptsAreRecognizedAsInternalInstructions() {
        assertTrue(isInternalTurnPrompt("【代排】计划「高等数学」（planId=pln_1）这一周开始了。"))
        assertTrue(isInternalTurnPrompt("  【周计划】计划「英语」这一周开始了。"))
        assertFalse(isInternalTurnPrompt("帮我排一下这周"))
        assertFalse(isInternalTurnPrompt(""))
    }

    // ---------------------------------------------------------------- E-08：清单统计口径

    @Test
    fun collapsedSummaryCountsDoneFailedAndSkippedSeparately() {
        val plan = listOf(
            PlanStep(text = "查资料", state = PlanStepState.Done),
            PlanStep(text = "写文档", state = PlanStepState.Failed),
            PlanStep(text = "建计划", state = PlanStepState.Skipped),
            PlanStep(text = "排周", state = PlanStepState.Pending),
        )

        val counts = planOutcomeCounts(plan)
        assertEquals(1, counts.done)
        assertEquals(1, counts.failed)
        assertEquals(1, counts.skipped)
        assertEquals(3, counts.settled)

        val summary = planOutcomeSummary(plan)
        // 不能把失败/跳过混进「已完成」。
        assertTrue(summary.contains("已完成 1 步"))
        assertTrue(summary.contains("失败 1 步"))
        assertTrue(summary.contains("跳过 1 步"))
    }

    @Test
    fun noDiffMeansNoUndoWordingAnywhere() {
        // E-08：没有 diff 时摘要/页脚都不该出现「可撤销」。
        assertNull(undoSummaryText(diffCount = 0, undoable = true))
        assertNull(undoSummaryText(diffCount = 0, undoable = false))
        // 有 diff 时才说，且按运行时判断说「可撤销 / 不能安全撤销」。
        assertEquals("可撤销", undoSummaryText(diffCount = 2, undoable = true))
        assertEquals("不能安全撤销", undoSummaryText(diffCount = 2, undoable = false))
    }
}
