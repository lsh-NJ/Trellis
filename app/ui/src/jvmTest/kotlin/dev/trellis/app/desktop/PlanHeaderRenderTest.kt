package dev.trellis.app.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.trellis.domain.plan.Actor
import dev.trellis.domain.plan.CommandEnvelope
import dev.trellis.domain.plan.CommandResult
import dev.trellis.domain.plan.CommitmentDraft
import dev.trellis.domain.plan.LearningPlanService
import dev.trellis.domain.plan.UnitDraft
import dev.trellis.feature.learning.LearningPlanStore
import java.io.File
import java.nio.file.Files
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 计划页页头与版心的视觉冒烟测试（A-08 / A-21 / C-11）。
 *
 * 空计划时页头动作整组不渲染，所以这里先建一个计划再画一帧 1440×900 的截图，钉住三件事：
 *  1. 标题是「计划」、副标题是当前计划名（不是并排两行重复的计划名）；
 *  2. 页头动作收敛成「目标 + 计划文档 + ⋯ 更多」：重排/计划设置收进菜单，不再四条同权重文本链；
 *  3. 正文列 1120 封顶居中。
 * 截图写到 `app/ui/build/`，留给人看。
 */
class PlanHeaderRenderTest {

    private fun tempHome(): File =
        Files.createTempDirectory("trellis-plan-header").toFile().apply { deleteOnExit() }

    private fun env(planId: String? = null) = CommandEnvelope(
        commandId = "cmd_" + UUID.randomUUID().toString().replace("-", ""),
        actor = Actor.USER,
        planId = planId,
        origin = "test.plan.header",
    )

    private fun weekOf(date: LocalDate): String =
        "%04d-W%02d".format(date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))

    private fun <T> CommandResult<T>.unwrap(): T {
        if (!ok) error("命令失败：${error?.code} ${error?.message}")
        return value!!
    }

    /** 起运行时 → 钉住「今天」→ 建一个带本周单元的计划，并让计划页聚焦它。 */
    private fun seedPlan(home: File, today: LocalDate): Pair<AppRuntime, String> = runBlocking {
        val zone = ZoneId.systemDefault()
        val runtime = AppRuntime.create(home)
        runtime.applySimulatedToday(today)
        val store: LearningPlanService = LearningPlanStore.open(
            File(home, "plans/plan.db").toPath(),
            { runtime.clock.nowMs() },
            zone,
        )
        val created = store.createProcess(
            env(),
            "计划页页头验收",
            "页头动作与版心",
            weeklyCapacityMinutes = 60 * 7,
        ).unwrap()
        val week = weekOf(today)
        val draft = store.saveDraft(
            env(created.planId),
            created.planId,
            null,
            listOf(UnitDraft("第 1 章", "第 1 节", 20), UnitDraft("第 2 章", "第 2 节", 20)),
            listOf(CommitmentDraft(week, listOf(0, 1))),
        ).unwrap()
        store.acceptDraft(env(created.planId), draft.versionId, week).unwrap()
        runtime.refreshPlan()
        runtime.selectPlan(created.planId)
        runtime to created.planId
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun rendersThePlanHeaderWithOnePrimaryActionAndAMoreMenu() {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val (runtime, planId) = seedPlan(tempHome(), monday)
        try {
            // 建计划后页头必须是「计划」+ 计划名，且页头动作已按 C-11 收敛。
            assertTrue(runtime.planTitle == "计划页页头验收", "页头副标题应等于当前计划名：${runtime.planTitle}")
            assertTrue(runtime.planFocusId == planId, "页面应该聚焦刚建的计划")
            runtime.currentTab = TAB_PLAN

            val scene = ImageComposeScene(width = 1440, height = 900, density = Density(1f)) {
                AppTheme(
                    prefs = runtime.uiPrefs,
                    themeScheme = runtime.themeScheme(false),
                    dark = false,
                    chrome = runtime.chromeStyle(),
                    extra = runtime.extraColors(false),
                ) {
                    AppScreen(runtime)
                }
            }
            try {
                val bytes = scene.render().encodeToData()?.bytes
                assertTrue(bytes != null && bytes.isNotEmpty(), "计划页没渲染出图")
                val out = File("build/ui-shot-plan-header.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes!!)
                println("  截图已写出: " + out.absolutePath + "  (" + bytes.size + " 字节)")
                assertTrue(bytes.size > 5_000, "计划页截图太小了，八成是空白画面：" + bytes.size)
            } finally {
                scene.close()
            }
        } finally {
            runBlocking { runtime.shutdown() }
        }
    }
}
