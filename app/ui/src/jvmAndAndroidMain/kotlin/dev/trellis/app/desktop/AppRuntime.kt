package dev.trellis.app.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import dev.trellis.app.checkin.CheckInRuntime
import dev.trellis.ai.CapabilityCatalog
import dev.trellis.ai.LlmConfig
import dev.trellis.ai.LlmImport
import dev.trellis.ai.HttpLlmClient
import dev.trellis.ai.LlmClient
import dev.trellis.ai.LlmConfigLoader
import dev.trellis.ai.LlmMessage
import dev.trellis.ai.LlmRole
import dev.trellis.ai.manager.ManagerAgent
import dev.trellis.ai.tool.AgentTool
import dev.trellis.ai.tool.ToolResult
import dev.trellis.ai.tool.DeepSeekMarkup
import dev.trellis.ai.manager.ManagerPrompt
import dev.trellis.ai.manager.ManagerRouter
import dev.trellis.ai.memory.ContextBudget
import dev.trellis.ai.memory.checkpointMessages
import dev.trellis.ai.memory.needsCompaction
import dev.trellis.ai.memory.normalizeCheckpoint
import dev.trellis.ai.memory.planWindow
import dev.trellis.ai.memory.tailWithin
import dev.trellis.ai.steward.MorningRearrangePrompt
import dev.trellis.ai.steward.ProactivePrompt
import dev.trellis.ai.steward.StewardPrompt
import dev.trellis.ai.steward.StewardRitual
import dev.trellis.ai.tool.ToolAgent
import dev.trellis.ai.tool.ToolTrace
import dev.trellis.domain.Plan
import dev.trellis.domain.PlanService
import dev.trellis.domain.PlanSummary
import dev.trellis.domain.Task
import dev.trellis.domain.TaskId
import dev.trellis.domain.TaskStatus
import dev.trellis.domain.plan.Actor
import dev.trellis.domain.plan.CommandEnvelope
import dev.trellis.domain.plan.GoalView
import dev.trellis.domain.plan.DayOccurrence
import dev.trellis.domain.plan.DayView
import dev.trellis.domain.plan.LearningPlanService
import dev.trellis.domain.plan.LearningPlanInfo
import dev.trellis.domain.plan.OverdueView
import dev.trellis.domain.plan.PoolUnit
import dev.trellis.domain.plan.ReviewView
import dev.trellis.domain.plan.RhythmResult
import dev.trellis.domain.plan.StageView
import dev.trellis.domain.plan.UnitDraft
import dev.trellis.domain.plan.UnitProgress
import dev.trellis.domain.plan.WeekDay
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreeActionId
import dev.trellis.domain.plan.tree.TreeMilestoneId
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreeThemeId
import dev.trellis.domain.plan.tree.TreePlanService
import dev.trellis.domain.plan.tree.TreePlanSnapshot
import dev.trellis.domain.plan.tree.TreePlanSummary
import dev.trellis.domain.plan.tree.TreeWorkLog
import dev.trellis.domain.plan.tree.TreeWorkLogId
import dev.trellis.domain.plan.tree.TreeWorkSource
import dev.trellis.feature.learning.LearningPlanStore
import dev.trellis.feature.plan.tree.TreePlanDocStore
import dev.trellis.feature.plan.tree.openSqliteTreePlanService
import dev.trellis.feature.learning.PlanDocStore
import dev.trellis.feature.learning.PlanWorkflowStore
import dev.trellis.feature.exams.ExamSeed
import dev.trellis.feature.exams.Exercise
import dev.trellis.feature.exams.ExerciseAttempt
import dev.trellis.feature.exams.ExerciseAttemptStore
import dev.trellis.feature.exams.ExerciseBank
import dev.trellis.feature.exams.ExerciseFileStore
import dev.trellis.feature.exams.SubjectMastery
import dev.trellis.feature.exams.masteryOf
import dev.trellis.feature.exams.summarizeMastery
import dev.trellis.sync.HttpSyncTransport
import dev.trellis.sync.SyncConfig
import dev.trellis.sync.SyncConfigStore
import dev.trellis.sync.SyncProgress
import dev.trellis.sync.SyncReport
import dev.trellis.sync.SyncStore
import dev.trellis.sync.TrellisSyncService
import dev.trellis.user.AccountStore
import dev.trellis.user.HttpUserClient
import dev.trellis.user.LocalAccount
import dev.trellis.user.LoginSession
import dev.trellis.user.UserApiException
import dev.trellis.user.UserPublic
import dev.trellis.activity.ActivityAggregator
import dev.trellis.activity.ActivityClassifier
import dev.trellis.activity.ActivitySettings
import dev.trellis.activity.ActivityStore
import dev.trellis.activity.FocusInterval
import dev.trellis.activity.MIN_FOCUS_MS
import dev.trellis.activity.MIN_FOCUS_SECONDS
import dev.trellis.activity.FocusSession
import dev.trellis.activity.FocusSessionStore
import dev.trellis.activity.FocusTimerCheckpoint
import dev.trellis.activity.ActivitySync
import dev.trellis.activity.ActivityTaxonomy
import dev.trellis.activity.ActivityTaxonomyStore
import dev.trellis.activity.ActivityWatchClient
import dev.trellis.activity.AppSlice
import dev.trellis.activity.Attribution
import dev.trellis.activity.AttributionSource
import dev.trellis.activity.AttributionStatus
import dev.trellis.activity.Attributions
import dev.trellis.activity.ClassificationExplanation
import dev.trellis.activity.DaySummary
import dev.trellis.activity.NO_TASK_REF
import dev.trellis.activity.RangeSummary
import dev.trellis.activity.Segment
import dev.trellis.activity.TaskTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import dev.trellis.dsl.DslLoader
import dev.trellis.script.ScriptLoader
import dev.trellis.dsl.JvmPluginFileSystem
import dev.trellis.feature.plan.PlanCorePlugin
import dev.trellis.kernel.api.ActionOutcome
import dev.trellis.kernel.api.Kernel
import dev.trellis.kernel.slot.SlotAction
import dev.trellis.kernel.api.KernelConfig
import dev.trellis.kernel.api.PluginInfo
import dev.trellis.kernel.core.ExtensionPointId
import dev.trellis.kernel.slot.Slots
import dev.trellis.kernel.slot.DynamicSlot
import dev.trellis.kernel.slot.UiNode
import dev.trellis.kernel.slot.TemplateSlot
import dev.trellis.kernel.slot.TextSlot
import dev.trellis.ui.currentDataContext
import dev.trellis.ui.DynamicCardStyle
import dev.trellis.ui.ExtraColors
import dev.trellis.ui.SlotCell
import dev.trellis.kernel.plugin.Plugin
import dev.trellis.kernel.plugin.PluginManifest
import dev.trellis.kernel.approval.ActionRequest
import dev.trellis.kernel.approval.DefaultApprovalGate
import dev.trellis.kernel.core.CapabilityId
import dev.trellis.kernel.core.PluginId
import dev.trellis.kernel.core.SemVer
import dev.trellis.kernel.audit.AuditEntry
import dev.trellis.kernel.diag.KernelError
import dev.trellis.kernel.extension.Contribution
import dev.trellis.kernel.extension.KernelPoints
import dev.trellis.kernel.theme.ThemeContribution
import dev.trellis.kernel.extension.ServiceBinding
import dev.trellis.kernel.spi.BuiltinLoader
import dev.trellis.kernel.spi.Platform
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 界面上**真的**渲染了的挂载点。
 *
 * 必须和 AppScreen / PluginsScreen 里那几处 SlotArea 调用保持同步。多写一个，
 * 模型就会往空气里挂卡片：装成功了，用户却在界面上找不到，
 * 只能反复开关插件玩「找不同」。
 *
 * 首页三处 + 全局浮层 + 报表 + 设置页分组。
 * 详情页还没做，所以 `slot.detail.aside` / `slot.detail.tab` 仍然不在里面。
 * `slot.row.trailing` 也不在里面：行尾卡片需要「这一行是哪条任务」的上下文，
 * 而现在的模板求值只有全局数据源，接上去的结果是每条任务下面挂一张一模一样的卡片。
 * 等 DataContext 能带行上下文再接，不拿假能力充数。
 */
/** 页签序号。AppScreen 用它们切页，agent 用它们回答「现在在哪一页」。 */
internal const val TAB_TASKS = 0

/** 计划页：上面按周排，下面看选中周里选中那一天的安排。 */
internal const val TAB_PLAN = 1

internal const val TAB_CHAT = 2
internal const val TAB_PLUGINS = 3
internal const val TAB_DIAG = 4

/** 设置页：宿主自己认的设置项都在这一页，插件也能在这里挂卡片。 */
internal const val TAB_SETTINGS = 5

/**
 * 活动页：ActivityWatch 原始数据分类后的日视图与范围总览。
 *
 * 序号放 6 而不是插进中间：前进/后退/持久化都可能按数字记页，改老页面的编号会把
 * 「上次停在设置」变成「停在别的页」。导航顺序由 AppScreen 的 NAV_TABS 决定，跟数字无关。
 */
internal const val TAB_ACTIVITY = 6

/**
 * 知识库页：本地 Markdown 笔记（`<home>/knowledge/notes/` 下每个 `.md` 一篇）。
 *
 * 序号同样往后放而不是插进中间，理由见 [TAB_ACTIVITY]。
 */
internal const val TAB_KNOWLEDGE = 7

/**
 * 练习二级页：不常驻导航，只在用户接受了一条练习提议后从会话页打开，只显示那一道题。
 *
 * 序号同样往后放而不是插进中间，理由见 [TAB_ACTIVITY]。
 */
internal const val TAB_PRACTICE = 8

/**
 * 目标 / 项目二级页：从计划页标题旁的「目标」进来。
 *
 * 序号同样往后放而不是插进中间，理由见 [TAB_ACTIVITY]。
 */
internal const val TAB_GOALS = 9

/** 练习提议去重用的 topic；同一单元提过一次就不再提。 */
private const val PRACTICE_PROPOSAL_TOPIC = "练习提议"

/** 判断「用户这句话是不是同意继续」的一次小调用最多等这么久；超时当没说。 */
private const val PLAN_CONFIRM_TIMEOUT_MS = 10_000L

/** 这一次运行里已经提议过的练习；重开程序后从空开始（同一单元另有记忆里的去重）。 */
private val proposedPracticeExerciseIds = mutableSetOf<String>()

internal val RENDERED_MOUNT_POINTS: Set<ExtensionPointId> = setOf(
    Slots.HomeHeader.id,
    Slots.HomeSection.id,
    Slots.EmptyState.id,
    Slots.AppOverlay.id,
    Slots.ReportChart.id,
    Slots.SettingsSection.id,
)

/** 一次截图：[text] 是给人看的话（存到哪、多大），[dataUrl] 是给模型看的图片。 */
/**
 * 首页右栏的完成情况；由 [AppRuntime.refreshPlan] 从后端周视图算好。
 *
 * [done]/[total] 是「本周」，[allDone]/[allTotal] 是「所有未结束计划的全部节点」。
 * 任务页列的是跨计划的所有节点，进度只算某一份或跟着计划页选中的周走都是 bug。
 */
data class WeekProgress(
    val label: String,
    val done: Int,
    val total: Int,
    val allDone: Int,
    val allTotal: Int,
    val plannedMinutes: Int,
) {
    val remaining: Int get() = (total - done).coerceAtLeast(0)
    val allRemaining: Int get() = (allTotal - allDone).coerceAtLeast(0)
    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total
    val allProgress: Float get() = if (allTotal == 0) 0f else allDone.toFloat() / allTotal
}

data class ScreenCapture(
    val text: String,
    val dataUrl: String?,
)

/**
 * 把脚本卡片摊平成预览卡能显示的两段文字。
 *
 * 脚本卡片是一棵节点树，预览卡只有标题和正文两个位置：第一段文字当标题，
 * 其余拼成正文。摊不开（整棵树没有文字）也要给一句占位，不能让预览误报
 * 「没有往界面上放任何卡片」。
 */
internal fun UiNode.toPreview(): Pair<String, String> {
    val texts = mutableListOf<String>()
    fun walk(node: UiNode) {
        when (node) {
            is UiNode.Column -> node.children.forEach { walk(it) }
            is UiNode.Row -> node.children.forEach { walk(it) }
            is UiNode.Section -> {
                if (node.title.isNotBlank()) texts += node.title
                node.children.forEach { walk(it) }
            }
            is UiNode.Grid -> node.children.forEach { walk(it) }
            is UiNode.Cell -> walk(node.child)
            is UiNode.Text -> texts += node.text
            is UiNode.Stat -> texts += node.label + " " + node.value
            is UiNode.Badge -> texts += node.text
            is UiNode.Bars -> {
                if (node.label.isNotBlank()) texts += node.label
                node.items.forEach { texts += it.label + " " + it.value }
            }
            is UiNode.Sparkline -> if (node.label.isNotBlank()) texts += node.label
            is UiNode.Columns -> {
                if (node.label.isNotBlank()) texts += node.label
                texts += node.values.joinToString(",")
            }
            is UiNode.Area -> {
                if (node.label.isNotBlank()) texts += node.label
                texts += node.values.joinToString(",")
            }
            is UiNode.DotMatrix -> {
                if (node.label.isNotBlank()) texts += node.label
                texts += node.value
            }
            is UiNode.Ring -> texts += node.label.ifBlank { "进度" } + " " + node.value
            is UiNode.Progress -> if (node.label.isNotBlank()) texts += node.label
            is UiNode.Table -> {
                if (node.caption.isNotBlank()) texts += node.caption
                if (node.headers.isNotEmpty()) texts += node.headers.joinToString(" ")
                node.rows.forEach { texts += it.joinToString(" ") }
            }
            is UiNode.Icon -> texts += node.glyph
            is UiNode.Image -> texts += node.alt.ifBlank { node.ref }
            is UiNode.Button -> texts += node.label
            is UiNode.Input -> texts += node.hint.ifBlank { node.submitLabel }
            is UiNode.Stepper -> texts += node.label.ifBlank { "计数" } + " " + node.value + node.unit
            is UiNode.ListRow -> texts += node.title + (node.trailing?.let { "（" + it + "）" } ?: "")
            is UiNode.Switch -> texts += node.label + (if (node.checked) " 开" else " 关")
            is UiNode.Chip -> texts += node.label
            is UiNode.HeatStrip -> texts += node.labels.joinToString(" ").ifBlank { node.values.size.toString() + " 格" }
            is UiNode.Notice -> texts += node.text
            is UiNode.Spacer -> Unit
            UiNode.Divider -> Unit
        }
    }
    walk(this)
    val visible = texts.filter { it.isNotBlank() }
    val title = visible.firstOrNull() ?: "（一张脚本卡片）"
    return title to visible.drop(1).joinToString(" · ")
}

/**
 * 应用运行时：内核 + 领域服务 + 界面状态。
 *
 * 构造分两步（先建空壳、启动内核、再挂上去），因为**内核在启动过程中就会调用授权对话框**，
 * 那时候运行时对象必须已经存在  否则第一轮授权无处可问，
 * 插件会被「没有可用的授权界面」默认拒绝掉。
 */
class AppRuntime private constructor() {

    lateinit var kernel: Kernel
        private set

    lateinit var planService: PlanService
        private set

    lateinit var storeFile: File
        private set

    lateinit var pluginsDir: File
        private set

    internal val checkIns = CheckInRuntime(this)

    lateinit var home: File
        private set

    /**
     * 应用唯一时间源（规范见 `docs/time-conventions.md`）。
     *
     * 业务时间（今天 / 本周 / 事件时间戳）只能从这里取；计时器/超时仍走单调时间。
     * 默认是真实时钟；开发者模式下可以拨「应用内今天」（见 [applySimulatedToday]）。
     */
    lateinit var clock: DebugTrellisClock
        private set

    /** 当前模拟日期；null = 真实时间。界面用它显示「模拟时间」徽章。 */
    var simulatedToday by mutableStateOf<LocalDate?>(null)
        private set

    /**
     * 开发者模式：设置页（手机是「我的」）的「调试模式」开关或 `TRELLIS_DEV=1` 任一开启。
     *
     * 打开后设置页才出现「时间调试」「清除数据」；开关本身落盘在 `<home>/dev.json`。
     */
    internal var devModeEnabled by mutableStateOf(false)
        private set

    /** 是否由环境变量 `TRELLIS_DEV=1` 强制开启：界面开关关不掉它，设置页据此提示。 */
    internal var devModeForcedByEnv: Boolean = false
        private set

    /** 调试模式的落盘状态；见 [setDebugMode]。 */
    internal var devPrefs: DevPrefs = DevPrefs()
        private set

    private lateinit var devPrefsStore: DevPrefsStore

    /** 当前数据目录是否允许改模拟时间（默认目录不允许，防止模拟日期污染真实数据）。 */
    internal var devClockAllowed: Boolean = false
        private set

    /** 请求了模拟但被拒绝的原因；给日志和设置页显示。 */
    internal var devClockRejectedReason: String? = null
        private set

    /** 调试模式正作用在主数据目录（`~/.trellis`）：界面据此提示拨日期会真的写数据。 */
    internal var devClockOnRealHome: Boolean = false
        private set

    private lateinit var devClockStore: DevClockStore

    /**
     * 是否正在用模拟时间。计划页/对话页顶部要显示徽章——不允许静默生效。
     */
    /** 录演示时可以设 TRELLIS_HIDE_SIM_BANNER=1 把「模拟时间」提示条藏掉，避免画面里出现调试控件。 */
    val isSimulatingTime: Boolean
        get() = simulatedToday != null && System.getenv("TRELLIS_HIDE_SIM_BANNER")?.trim() != "1"

    /**
     * 设置页「调试模式」开关：落盘 `<home>/dev.json`，并立刻决定调试区显示不显示。
     *
     * 环境变量 `TRELLIS_DEV=1` 是启动级覆盖（演示脚本/截图/CI 不想依赖用户目录状态时用），
     * 开关关不掉它；不带环境变量启动时，这里记下的值就是默认值。
     *
     * 关掉开关时如果正在模拟时间，一并退出模拟——否则下次启动会留下一个
     * 界面上再也关不掉的模拟日期（`dev-clock.json` 还在，但「时间调试」卡不见了）。
     */
    fun setDebugMode(enabled: Boolean): String {
        val prefs = devPrefs.copy(debugMode = enabled)
        devPrefs = prefs
        if (::devPrefsStore.isInitialized) devPrefsStore.save(prefs)
        devModeEnabled = enabled || devModeForcedByEnv
        // 调试模式就是「我知道会写真实数据」的明确授权：打开后连主数据目录也允许拨日期；
        // 关掉时主数据目录重新上锁，演示目录（非默认 home）照旧不受影响。
        if (enabled) {
            devClockAllowed = true
            devClockRejectedReason = null
        } else if (!devModeEnabled) {
            // 先退出模拟、再把主数据目录重新上锁：applySimulatedToday(null) 要过
            // devClockAllowed 这一关，顺序反了会关掉开关却还停在模拟日期上。
            if (simulatedToday != null) applySimulatedToday(null)
            devClockAllowed = !devClockOnRealHome
        }
        appendAppLog(if (devModeEnabled) "调试模式：开" else "调试模式：关")
        tick += 1
        return when {
            enabled && devModeForcedByEnv -> "调试模式已开（环境变量 TRELLIS_DEV=1 也在强制开启）"
            enabled -> "调试模式已开：设置页出现「时间调试」和「清除数据」"
            devModeForcedByEnv -> "已记下关闭，但环境变量 TRELLIS_DEV=1 正在强制开启；去掉它再启动才会关"
            else -> "调试模式已关"
        }
    }

    /**
     * 开发者模式：把「应用内今天」拨到指定日期；传 null 回真实时间。
     *
     * 真的会写计划数据（结算旧周、补承诺、生成复盘）：主数据目录也能拨（2026-11-09 起
     * 调试模式本身就是明确授权），界面会提示先备份；演示目录一直允许。
     */
    fun applySimulatedToday(date: LocalDate?) {
        if (!devClockAllowed) {
            planMessage = devClockRejectedReason ?: "当前数据目录不允许模拟时间（换 TRELLIS_HOME 再试）"
            return
        }
        clock.setSimulatedDate(date)
        simulatedToday = date
        devClockStore.save(date)
        appendAppLog(if (date != null) "调试：模拟时间 → $date" else "调试：退出模拟时间（回真实时间）")
        // 拨完时间要立刻让计划自己走一遍：结算/补承诺/铺天/复盘都在 refreshPlan 里触发。
        refreshPlan()
        tick++
    }

    fun jumpSimulatedDays(days: Long) {
        val base = simulatedToday ?: clock.today()
        applySimulatedToday(base.plusDays(days))
    }

    fun jumpSimulatedWeeks(weeks: Long) {
        val base = simulatedToday ?: clock.today()
        applySimulatedToday(base.plusWeeks(weeks))
    }

    /**
     * 调试用：清除数据（开发者模式）。
     *
     * 具体删什么见 [DataWipe]：配置（模型 key / 界面偏好 / 学习偏好 / 管家设置 / 活动设置 / 调试模式开关）一律保留。
     * 先关掉会写文件的句柄再删，删完把内存里的视图状态复位；计划库下一次刷新会惰性重建一个空库。
     */
    internal suspend fun clearData(scope: WipeScope): WipeResult {
        if (chatBusy) {
            return WipeResult(
                deleted = emptyList(),
                failed = listOf("正在对话/整理中，等这一轮结束再清"),
            )
        }
        if (scope == WipeScope.All) {
            // 「全部清空」会连 account.json 和 sync/ 一起删：先把定时同步停掉、内存里的账号清掉。
            // 只 cancel 不够——SyncEngine 的取消点很少，跑到一半的那轮会在删完文件后把
            // state.json（baseline）写回来，甚至把远端笔记重新拉回空目录。所以这里等它真的退出。
            val running = syncJob
            syncJob = null
            syncService = null
            syncRunning = false
            syncConfig = SyncConfig()
            syncReport = null
            syncError = null
            account = null
            if (running != null) {
                running.cancel()
                withTimeoutOrNull(5_000) { running.join() }
            }
            syncMutex.withLock {
                checkIns.close()
            }
        }
        if (scope == WipeScope.Plans || scope == WipeScope.All) {
            runCatching { learningPlanService?.close() }
            learningPlanService = null
            learningPlanId = null
            planDocBrowseId = null
            planAll = emptyList()
            planWeekCards = emptyList()
            planFocusId = null
            planOverdue = null
            planDayView = null
            planReview = null
            planPendingReviewWeek = null
            planSettingsOpen = false
            planMessage = null
        }
        if (scope == WipeScope.Activity || scope == WipeScope.All) {
            runCatching { activityStore?.close() }
            activityStore = null
            focusStore?.close()
            focusStore = null
            activeFocus = null
            timerRecoveryMessage = null
            focusRevision++
            activitySync = null
            activityAggregator = null
            activityMessage = null
            activitySyncedAtMs = null
        }
        val result = DataWipe.wipe(home, scope)
        if (scope == WipeScope.Plans || scope == WipeScope.All) planColorCatalog.reload()
        when (scope) {
            WipeScope.Plans -> {
                refreshPlan()
                refreshGoals()
            }
            WipeScope.Chats -> {
                loadChatSessions()
                if (currentChatId == null || chatSessions.none { it.id == currentChatId }) newChat()
            }
            WipeScope.Knowledge -> Unit // 知识库每次从文件现算，切回去就是空的
            WipeScope.Activity -> Unit // 下次进活动页会重新打开空库
            WipeScope.Practice -> reloadExamBank()
            WipeScope.All -> {
                loadChatSessions()
                newChat()
                reloadExamBank()
                refreshPlan()
                refreshGoals()
                tick++
            }
        }
        appendAppLog(
            "调试：清除数据（" + scope.title + "）删除 " + result.deleted.size + " 项" +
                if (result.failed.isEmpty()) "" else "，失败 " + result.failed.size + " 项：" + result.failed.joinToString("、"),
        )
        return result
    }

    /**
     * 测试用：把模型换成假的。
     *
     * 生产的默认实现是 [HttpLlmClient]。留这个口子是为了能端到端测整条链路
     * （假模型 -> 真校验 -> 真装进内核 -> 界面上真的多一张卡片），
     * 而不用发一次网络请求、也不用一个真 key。
     */
    internal var llmOverride: LlmClient? = null

    /** 有没有配模型 key。没配时界面给配置指引，而不是让它失败。 */
    fun llmConfigured(): Boolean = LlmConfigLoader.load(home) != null

    fun llmSetupHint(): String = LlmConfigLoader.setupHint(home)

    /** 现在生效的模型配置（环境变量优先）；没配返回 null。 */
    fun llmConfig(): LlmConfig? = LlmConfigLoader.load(home)

    /** 这份配置从哪来：环境变量 / llm.json / 未配置。 */
    fun llmSource(): String = LlmConfigLoader.source(home)

    /**
     * 一次性小调用用的客户端（知识库抽概念这类后台整理）。
     *
     * 没配模型返回 null：调用方直接跳过，不要弹错误——「没配 key」不是错误，
     * 只是这个增强功能暂时不生效（用户仍可手动标概念）。
     */
    internal fun llmClientOrNull(): LlmClient? {
        val config = LlmConfigLoader.load(home) ?: return null
        return llmOverride ?: HttpLlmClient(config)
    }

    /** 一次导入的结果：失败时 message 是能照着改的一句话。 */
    data class LlmImportOutcome(val ok: Boolean, val message: String)

    /**
     * 「一键导入」：把用户粘的东西解析成 [LlmConfig]，写进 `llm.json`。
     *
     * 客户端是每次发消息才按配置新建的（见 [ask]），所以这里写完就生效，不用重启。
     * 唯一会「导入成功但不生效」的情况是环境变量覆盖了文件 —— 那句话必须说出来。
     */
    fun importLlmConfig(raw: String, endpoint: String, model: String): LlmImportOutcome {
        // 「只粘一个 key」是最常见的用法：界面上那两个框留空就该走默认值。
        // 以前直接把空串传下去，于是 normalizeEndpoint("") 返回 null，
        // 用户看到的是「地址要以 http:// 或 https:// 开头，现在拿到的是「」。」——
        // 明明他什么都没填，却被要求去填地址。
        val result = LlmImport.parse(
            raw,
            endpoint.ifBlank { LlmConfigLoader.DEFAULT_ENDPOINT },
            model.ifBlank { LlmConfigLoader.DEFAULT_MODEL },
        )
        val config = result.config
            ?: return LlmImportOutcome(false, result.error ?: "这段没法识别成一份配置。")
        LlmConfigLoader.save(home, config)
        tick += 1
        val host = config.endpoint.substringAfter("://").substringBefore('/')
        val tail = if (llmSource() == "环境变量") {
            "。但当前生效的是环境变量 " + LlmConfigLoader.ENV_KEY + "，改文件不会覆盖它。"
        } else {
            "，下一句就能用。"
        }
        return LlmImportOutcome(true, "已导入 " + config.model + " @ " + host + tail)
    }

    // ---- 删除撤销 ----

    /** 刚被删掉、还能撤销的那条任务。 */
    data class PendingDelete(val task: Task, val deadlineMs: Long)

    var pendingDelete by mutableStateOf<PendingDelete?>(null)
        private set

    private var undoJob: Job? = null

    private val undoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 撤回窗口：5 秒，够看清「删错了」，又不至于让界面一直挂着一个条。 */
    private val undoWindowMs = 5_000L

    // ---- 计时器小窗 ----

    /** 计时窗口开着没有。关窗会收掉节点计时还开着的 session，但不会往待办任务里写东西。 */
    var timerVisible by mutableStateOf(false)
        private set

    var timerTaskId by mutableStateOf<TaskId?>(null)
        private set

    var timerTaskTitle by mutableStateOf("")
        private set

    var timerMode by mutableStateOf(FocusMode.Countdown)
        private set

    /** 还没开始时选的番茄钟长度（分钟）。 */
    var timerMinutes by mutableStateOf(25)
        private set

    /** 倒计时的总秒数；正计时恒为 0。 */
    var timerTotalSeconds by mutableStateOf(0)
        private set

    var timerElapsedSeconds by mutableStateOf(0)
        private set

    var timerRunning by mutableStateOf(false)
        private set

    internal var focusElapsedRealtimeMs: () -> Long? = HostPlatform::focusElapsedRealtimeMs
    internal var focusBootCount: () -> Int? = HostPlatform::focusBootCount
    private var timerSampleMs: Long? = null
    private val timerSettlement = Mutex()
    internal val timerMeetsMinimum: Boolean get() = timerElapsedSeconds >= MIN_FOCUS_SECONDS
    internal val endTimerLabel: String
        get() = if (timerMeetsMinimum) "结束并记入" else "结束不记入"

    internal val timerPendingCredit: Boolean get() = activeFocus?.timer?.pendingNote != null
    internal var timerCreditInProgress by mutableStateOf(false)
        private set
    internal var timerRecoveryMessage by mutableStateOf<String?>(null)
        private set
    private var timerElapsedAtResumeSeconds = 0

    var timerFinished by mutableStateOf(false)
        private set

    /**
     * 计时器现在计的是学习计划的哪个节点；计待办任务时是 null。
     *
     * 节点不是 [Task]，落不了 [logTime]，所以走计划侧的 session（`source = "timer"`）。
     */
    internal var timerNodeTarget by mutableStateOf<TimerNodeTarget?>(null)
        private set

    /** 新计划模块的计时目标；和旧 [timerNodeTarget] 互斥。 */
    internal var treeTimerTarget by mutableStateOf<TreeTimerTarget?>(null)
        private set

    /** 节点计时开着的那段 session；正式点「开始」才创建，收掉就置空。 */
    internal var timerSessionId by mutableStateOf<String?>(null)
        private set

    /**
     * 关窗前的确认态。
     *
     * 计时器最常见的退出方式就是关窗；以前一关就静默丢掉这次投入。
     * 有已计时时长时先把窗口留在原地，让用户选「记入 / 丢弃 / 继续」。
     */
    var timerClosePromptVisible by mutableStateOf(false)
        private set

    /**
     * 打开关窗确认之前计时器是不是在跑。
     *
     * [requestCloseTimer] 必须先把计时暂停（否则弹窗期间秒表还在走），但用户点
     * 「继续计时」时得恢复到他原来的状态——之前在跑就接着跑，本来就暂停着就保持暂停。
     * 以前这里没记，cancel 之后界面停在暂停态，用户以为「继续计时」没生效。
     */
    private var timerRunningBeforeClosePrompt = false

    /** 现在计的是计划节点（不是待办任务）：小窗据此把「直接记 25 分钟」藏起来。 */
    val timerOnPlanNode: Boolean
        get() = timerNodeTarget != null || treeTimerTarget != null

    /** 已经开过表（或跑过）——这时不再允许切换模式/改分钟数，免得把进行中的计时改乱。 */
    val timerStarted: Boolean
        get() = timerElapsedSeconds > 0 || timerRunning || timerFinished || activeFocus?.timer != null

    internal fun focusNotificationState(): FocusNotificationState? {
        val session = activeFocus ?: return null
        val countdown = timerMode == FocusMode.Countdown
        val seconds = if (countdown) (timerTotalSeconds - timerElapsedSeconds).coerceAtLeast(0)
            else timerElapsedSeconds
        val display = when {
            timerPendingCredit -> FocusNotificationDisplay.PendingCredit
            timerFinished -> FocusNotificationDisplay.Finished
            timerRunning -> {
                val sample = timerSampleMs ?: return null
                val offset = if (countdown) seconds else -seconds
                FocusNotificationDisplay.Running(sample + offset * 1_000L, countdown)
            }
            else -> FocusNotificationDisplay.Paused(seconds)
        }
        return FocusNotificationState(session.id, timerTaskTitle.ifBlank { "专注计时" }, display)
    }

    internal fun revealFocusTimer(sessionId: String): Boolean {
        if (activeFocus?.id != sessionId) return false
        refreshTimerFromClock(notify = false)
        timerVisible = true
        return true
    }

    /**
     * B-09 运行时兜底：已经有开始的计时时，这次「开计时」只把窗口亮出来。
     *
     * 第一波已经在任务页把按钮禁掉了，但入口不止一个（任务行 ⏱、计划节点、插件动作），
     * 直接调运行时仍会进来。以前进来就先 `endNodeSession()` 再清零秒表，上一段已经计的
     * 时间会静默丢——计划节点还可能因此结束掉上一段 session。现在只亮窗 + 记一句原因，
     * 什么都不重置；想换目标得先「结束并记入」或「关闭」上一段。
     */
    private fun keepExistingTimer(): Boolean {
        val attached = timerNodeTarget != null || treeTimerTarget != null || timerTaskId != null
        if (activeFocus == null && timerOpenVerdict(timerVisible, timerStarted, attached) != TimerOpenVerdict.KeepExisting) return false
        timerVisible = true
        val title = timerTaskTitle.ifBlank { "上一段计时" }
        planMessage = "计时窗还在计「" + title + "」：先结束并记入，或关掉它，再开新的（这段计时没有被重置）。"
        appendAppLog("B-09 计时入口被运行时拦住：已有计时「" + title + "」未结束")
        return true
    }

    private val planColorCatalog by lazy { PlanColorCatalog(File(home, "plans/colors.json")) }

    internal fun focusPlanColor(planId: String?): androidx.compose.ui.graphics.Color =
        planColorCatalog.colorOf(planId, planAll.filter { it.status != "ended" && it.status != "abandoned" }.map { it.id } +
            treePlanAll.filterNot { it.plan.isArchived }.map { it.plan.id.value })

    private fun newFocusStore() = FocusSessionStore(
        File(home, "activity/activity.db"), File(home, "plans/plan.db"),
    )

    private var focusStore: FocusSessionStore? = null
    private fun focusStore(): FocusSessionStore = synchronized(this) {
        focusStore ?: newFocusStore().also { focusStore = it }
    }
    internal var activeFocus by mutableStateOf<FocusSession?>(null)
        private set
    internal var focusRevision by mutableStateOf(0)
        private set
    internal var focusMessage by mutableStateOf<String?>(null)
        private set

    private val focusRecordMutex = Mutex()

    internal suspend fun focusSessions(first: LocalDate, last: LocalDate): List<FocusSession> {
        val from = first.atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val to = last.plusDays(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        var changed = false
        val records = withContext(Dispatchers.IO) {
            focusRecordMutex.withLock {
                val store = focusStore()
                for (pending in store.pendingChanges()) {
                    try {
                        applyFocusRecordChange(store, pending)
                        changed = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        focusMessage = "专注记录等待同步到投入：" + describeFailure(failure)
                    }
                }
                val sessions = store.sessions(from, to).toMutableList()
                val plans = treePlanServiceOrNull() ?: return@withLock sessions
                val linked = store.linkedWorkLogIds()
                sessions.forEachIndexed { index, record ->
                    if (record.taskRef.startsWith("tree:") && record.workLogId == null) {
                        val log = plans.workLog(TreeWorkLogId(focusWorkLogId(record.id))) ?: return@forEachIndexed
                        sessions[index] = record.copy(workLogId = log.id.value, note = record.note.ifBlank { log.note })
                    }
                }
                val snapshots = mutableMapOf<TreePlanId, TreePlanSnapshot?>()
                for (log in plans.workLogsOverlapping(from, to)) {
                    if (log.id.value in linked) continue
                    val oldMatches = sessions.indices.filter { log.matchesUnlinkedFocus(sessions[it]) }
                    if (oldMatches.size == 1) {
                        val index = oldMatches.single()
                        val record = sessions[index].copy(workLogId = log.id.value, note = log.note)
                        store.save(record)
                        sessions[index] = record
                    } else {
                        val snapshot = snapshots.getOrPut(log.planId) { plans.snapshot(log.planId) } ?: continue
                        sessions += log.asFocusRecord(snapshot)
                    }
                }
                sessions.map { record ->
                    val planId = record.planId?.takeIf { record.taskRef.startsWith("tree:") }
                        ?.let(::TreePlanId) ?: return@map record
                    val snapshot = snapshots.getOrPut(planId) { plans.snapshot(planId) } ?: return@map record
                    val node = record.treeFocusNode() ?: PlanNodeRef(PlanNodeKind.PLAN, planId.value)
                    val target = snapshot.manualFocusTarget(node, allowArchived = true) ?: return@map record
                    record.copy(title = target.title, subtitle = target.subtitle)
                }
            }
        }
        if (changed) {
            refreshTreePlans()
            refresh()
        }
        return records
    }

    internal fun selectedPlanFocusRecordTarget(): FocusRecordTarget? {
        if (!planTreeEnabled) return null
        val snapshot = treePlanSnapshot ?: return null
        val plan = snapshot.plan
        if (plan.isArchived || plan.id != treePlanFocusId) return null
        val node = treePlanSelection?.takeIf { it.first == plan.id }?.second
        return node?.let(snapshot::manualFocusTarget)
            ?: snapshot.manualFocusTarget(PlanNodeRef(PlanNodeKind.PLAN, plan.id.value))
    }

    internal suspend fun focusRecordTrees(): List<FocusRecordBranch> = withContext(Dispatchers.IO) {
        val service = treePlanServiceOrNull() ?: return@withContext emptyList()
        treePlanAll.mapNotNull { service.snapshot(it.plan.id)?.manualFocusTree() }
    }

    internal suspend fun addManualFocusRecord(
        id: String,
        target: FocusRecordTarget,
        intervals: List<FocusInterval>,
        note: String,
    ) {
        require(intervals.lastOrNull()?.toMs?.let { it <= clock.nowMs() } == true) {
            "请填写有效的结束时间，且不能晚于现在。"
        }
        val currentTarget = withContext(Dispatchers.IO) {
            treePlanServiceOrNull()?.snapshot(target.planId)?.manualFocusTarget(target.node)
        }
        requireNotNull(currentTarget) { "所选计划节点已不可用，请重新选择。" }
        changeFocusRecord(FocusSession(
            id = id,
            taskRef = treeFocusRef(currentTarget.planId.value, currentTarget.node),
            title = currentTarget.title,
            subtitle = currentTarget.subtitle,
            planId = currentTarget.planId.value,
            intervals = intervals,
            lastSeenMs = checkNotNull(intervals.last().toMs),
            status = "closed",
            note = note,
            workLogId = focusWorkLogId(id),
        ))
    }

    /**
     * 从待办详情的「补记」：复用专注记录的起止时间与备注校验，但关联的是任务而不是计划节点。
     *
     * 记录仍写进活动账本（focus_session），活动页按 task_ref 当作待办专注记录展示；
     * 记入后通过 creditedFocusSessions 更新待办的 spentMinutes，之后在同一个修改界面改时长
     * 或删除时，由 [changeFocusRecord] 的 setFocusTime 逻辑覆盖 / 退回。
     */
    internal suspend fun addManualTaskFocusRecord(
        task: Task,
        id: String,
        intervals: List<FocusInterval>,
        note: String,
    ) {
        require(intervals.isNotEmpty() && intervals.all { it.toMs != null }) { "请填写有效的起止时间。" }
        require(intervals.last().toMs!! <= clock.nowMs()) { "请填写有效的结束时间，且不能晚于现在。" }
        val current = planService.task(task.id) ?: throw IllegalArgumentException("原待办已不存在")
        changeFocusRecord(FocusSession(
            id = id,
            taskRef = "task:" + current.id.value,
            title = current.title,
            subtitle = "待办",
            planId = null,
            intervals = intervals,
            lastSeenMs = checkNotNull(intervals.last().toMs),
            status = "closed",
            note = note,
            creditTask = true,
        ))
    }

    internal suspend fun changeFocusRecord(record: FocusSession, delete: Boolean = false, target: FocusRecordTarget? = null) {
        require(record.id != activeFocus?.id && record.status != "open") { "请先结束这段专注" }
        require(record.intervals.isNotEmpty() && record.intervals.all { interval -> interval.toMs?.let { it > interval.fromMs } == true } &&
            record.intervals.zipWithNext().all { (left, right) -> checkNotNull(left.toMs) <= right.fromMs }) {
            "请填写有效且互不重叠的起止时间"
        }
        require(delete || record.focusDurationMs() >= MIN_FOCUS_MS) { "专注时长合计须满 1 分钟，请调整起止时间。" }
        withContext(Dispatchers.IO) {
            focusRecordMutex.withLock {
                val store = focusStore()
                val taskId = record.taskRef.takeIf { it.startsWith("task:") }?.removePrefix("task:")?.let(::TaskId)
                val creditTask = record.creditTask ||
                    (taskId != null && planService.task(taskId)?.creditedFocusSessions?.containsKey(record.id) == true)
                val pending = if (target != null && !delete) {
                    val current = treePlanServiceOrNull()?.snapshot(target.planId)?.manualFocusTarget(target.node)
                    requireNotNull(current) { "所选计划节点已不可用，请重新选择。" }
                    record.copy(
                        planId = current.planId.value,
                        taskRef = treeFocusRef(current.planId.value, current.node),
                        title = current.title,
                        subtitle = current.subtitle,
                        workLogId = record.workLogId ?: focusWorkLogId(record.id),
                        status = "reassigning",
                        creditTask = creditTask,
                    )
                } else record.copy(status = if (delete) "deleting" else "saving", creditTask = creditTask)
                store.save(pending)
                applyFocusRecordChange(store, pending)
            }
        }
        focusMessage = null
        focusRevision++
        refreshTreePlans()
        refresh()
    }

    private suspend fun applyFocusRecordChange(store: FocusSessionStore, record: FocusSession) {
        val deleting = record.status == "deleting"
        val reassigning = record.status == "reassigning"
        val planId = record.planId
        val linkedLogId = record.workLogId
        if (planId != null && linkedLogId != null && record.taskRef.startsWith("tree:")) {
            val plans = checkNotNull(treePlanServiceOrNull()) { "计划库暂不可用" }
            val logId = TreeWorkLogId(linkedLogId)
            if (deleting) {
                plans.removeFocusWorkLog(logId)
            } else {
                plans.reviseFocusWorkLog(TreeWorkLog(
                    logId, TreePlanId(planId), record.treeFocusNode(), record.focusMinutes(),
                    checkNotNull(record.intervals.last().toMs), TreeWorkSource.MANUAL, record.note,
                ), reassign = reassigning)
            }
        }
        if (reassigning && record.creditTask) {
            // The session ID is also the durable credit key. Retrying a reassignment
            // removes any remaining task credit even after a process interruption.
            planService.tasks().filter { record.id in it.creditedFocusSessions }.forEach { task ->
                planService.setFocusTime(task.id, 0, record.id)
            }
        }
        if (record.creditTask && record.taskRef.startsWith("task:")) {
            val taskId = TaskId(record.taskRef.removePrefix("task:"))
            planService.setFocusTime(taskId, if (deleting) 0 else record.focusMinutes(), record.id)
        }
        if (deleting) store.discard(record.id) else store.save(record.copy(status = "closed", creditTask = record.creditTask && !reassigning))
    }

    private fun persistFocus(session: FocusSession): Boolean =
        runCatching { focusStore().save(session) }
            .onSuccess { focusMessage = null }
            .onFailure { focusMessage = "专注记录写入失败：" + describeFailure(it) }
            .isSuccess

    private fun checkpointFocus(
        session: FocusSession,
        pendingNote: String? = session.timer?.pendingNote,
    ): Boolean {
        val saved = if (session.timer != null || focusElapsedRealtimeMs() != null) {
            session.copy(timer = FocusTimerCheckpoint(
                timerTotalSeconds, timerMinutes, timerElapsedSeconds, timerElapsedAtResumeSeconds,
                timerSampleMs.takeIf { timerRunning }, focusBootCount(), timerFinished, pendingNote,
            ))
        } else session
        activeFocus = saved
        return persistFocus(saved)
    }

    private fun focusEndAt(): Long {
        val now = clock.nowMs()
        val last = activeFocus?.intervals?.lastOrNull() ?: return now
        val countedEnd = last.fromMs + (timerElapsedSeconds - timerElapsedAtResumeSeconds).coerceAtLeast(0) * 1_000L
        val sample = timerSampleMs ?: return maxOf(now, countedEnd)
        val elapsedMs = focusElapsedRealtimeMs()?.let { (it - sample).coerceIn(0, 999) } ?: 0
        return countedEnd + elapsedMs
    }

    private fun updateFocusClock(running: Boolean, now: Long = clock.nowMs()) {
        val session = activeFocus ?: return
        val last = session.intervals.last()
        val intervals = when {
            (last.toMs == null) == running -> session.intervals
            running -> session.intervals + FocusInterval(now.coerceAtLeast(last.toMs ?: now))
            else -> session.intervals.dropLast(1) + last.copy(toMs = now.coerceAtLeast(last.fromMs))
        }
        if (intervals != session.intervals || session.timer != null) {
            checkpointFocus(session.copy(intervals = intervals, lastSeenMs = now))
        }
    }

    internal fun restoreFocusTimer() {
        val now = focusElapsedRealtimeMs() ?: return
        if (activeFocus != null) return
        val session = runCatching { focusStore().takeOpenTimer() }
            .onFailure { focusMessage = "专注计时恢复失败：" + describeFailure(it) }
            .getOrNull() ?: return
        val saved = checkNotNull(session.timer)
        val ref = session.taskRef
        val planId = session.planId
        when {
            ref.startsWith("task:") -> timerTaskId = TaskId(ref.removePrefix("task:"))
            ref.startsWith("tree:") && planId != null -> {
                val target = ref.removePrefix("tree:$planId/")
                val node = PlanNodeKind.entries.firstOrNull { target.startsWith(it.name.lowercase() + ":") }
                    ?.let { PlanNodeRef(it, target.substringAfter(':')) }
                treeTimerTarget = TreeTimerTarget(TreePlanId(planId), node, session.title)
            }
            ref.startsWith("occurrence:") && planId != null -> {
                timerNodeTarget = TimerNodeTarget(planId, ref.removePrefix("occurrence:"), session.title)
                timerSessionId = session.id.takeUnless { it.startsWith("unlinked_") }
            }
        }
        activeFocus = session
        timerTaskTitle = session.title
        timerMode = if (saved.totalSeconds > 0) FocusMode.Countdown else FocusMode.Stopwatch
        timerMinutes = saved.selectedMinutes
        timerTotalSeconds = saved.totalSeconds
        timerElapsedSeconds = saved.elapsedSeconds
        timerElapsedAtResumeSeconds = saved.elapsedAtResumeSeconds
        timerFinished = saved.finished
        timerVisible = true

        val sample = saved.sampleMs ?: return
        if (saved.bootCount != null && saved.bootCount == focusBootCount() && sample <= now) {
            timerSampleMs = sample
            timerRunning = true
            refreshTimerFromClock(notify = false)
            return
        }

        val start = session.intervals.last().fromMs
        val deadline = start + (saved.totalSeconds - saved.elapsedAtResumeSeconds) * 1_000L
        if (timerMode == FocusMode.Countdown && clock.nowMs() >= deadline) {
            timerElapsedSeconds = timerTotalSeconds
            timerFinished = true
            updateFocusClock(false, deadline)
        } else {
            val confirmedEnd = start + (timerElapsedSeconds - timerElapsedAtResumeSeconds).coerceAtLeast(0) * 1_000L
            timerRecoveryMessage = "设备时钟已重新启动或无法校验，已暂停在上次确认的时长。"
            updateFocusClock(false, confirmedEnd)
        }
    }

    private fun startFocusRecord() {
        if (activeFocus != null) {
            updateFocusClock(true)
            return
        }
        val old = timerNodeTarget
        val tree = treeTimerTarget
        val task = timerTaskId
        val planId = old?.planId ?: tree?.planId?.value
        val ref = when {
            old != null -> "occurrence:${old.occurrenceId}"
            tree != null -> "tree:${tree.planId.value}/" + (tree.node?.let { "${it.kind.name.lowercase()}:${it.id}" } ?: "")
            task != null -> "task:${task.value}"
            focusElapsedRealtimeMs() != null -> "focus:"
            else -> return
        }
        val subtitle = when {
            old != null -> todoPlanNodes.flatMap { it.nodes }.firstOrNull { it.occurrenceId == old.occurrenceId }
                ?.let { listOf(it.planTitle, it.chapter).filter(String::isNotBlank).joinToString(" › ") }
                ?: planAll.firstOrNull { it.id == old.planId }?.title.orEmpty()
            tree != null -> {
                val snapshot = treePlanSnapshot?.takeIf { it.plan.id == tree.planId }
                val title = treePlanAll.firstOrNull { it.plan.id == tree.planId }?.plan?.title.orEmpty()
                if (snapshot != null && tree.node != null) {
                    treeNodePath(tree.node, snapshot).removeSuffix(" / " + tree.title).replace(" / ", " › ")
                } else title
            }
            task != null -> "待办"
            else -> ""
        }
        val now = clock.nowMs()
        val id = timerSessionId ?: if (old != null) "unlinked_" + java.util.UUID.randomUUID()
            else java.util.UUID.randomUUID().toString()
        val session = FocusSession(id, ref, timerTaskTitle,
            subtitle, planId, listOf(FocusInterval(now)), now)
        checkpointFocus(session)
    }

    private fun finishFocusRecord(commit: Boolean, note: String = "") {
        val session = activeFocus ?: return
        val last = session.intervals.last()
        val now = last.toMs ?: focusEndAt()
        val intervals = if (last.toMs == null) {
            session.intervals.dropLast(1) + last.copy(toMs = now.coerceAtLeast(last.fromMs))
        } else session.intervals
        if (commit && timerMeetsMinimum) {
            persistFocus(session.copy(
                intervals = intervals, lastSeenMs = now, status = "closed", timer = null, note = note,
            ))
        } else {
            runCatching { focusStore().discard(session.id) }
                .onSuccess { focusMessage = null }
                .onFailure { focusMessage = "专注记录删除失败：" + describeFailure(it) }
        }
        activeFocus = null
        focusRevision++
    }

    internal suspend fun focusTargets(): List<FocusTarget> = buildList {
        tasks.filterNot { it.isDone }.forEach { task -> add(FocusTarget(task.title, "待办") { openTimer(task) }) }
        todoPlanNodes.flatMap { it.nodes }.forEach { node ->
            add(FocusTarget(node.title, node.planTitle) { openNodeTimer(node) })
        }
        val service = treePlanServiceOrNull() ?: return@buildList
        for (summary in treePlanAll.filterNot { it.plan.isArchived }) {
            val snapshot = service.snapshot(summary.plan.id) ?: continue
            snapshot.actions.filterNot { it.done }.forEach { action ->
                add(FocusTarget(action.title, snapshot.plan.title) {
                    openTreeActionTimer(snapshot.plan.id, PlanNodeRef(dev.trellis.domain.plan.tree.PlanNodeKind.ACTION, action.id.value), action.title)
                })
            }
        }
    }

    /** 从任务行点 ⏱ 进来：和树计划一样默认正计时，等人点「开始」。 */
    fun openTimer(task: Task) {
        if (keepExistingTimer()) return
        endNodeSession()
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        timerNodeTarget = null
        treeTimerTarget = null
        timerTaskId = task.id
        timerTaskTitle = task.title
        timerVisible = true
        timerMode = FocusMode.Stopwatch
        timerMinutes = 25
        timerTotalSeconds = 0
        timerElapsedSeconds = 0
        timerRunning = false
        timerFinished = false
    }

    /** 真正关掉计时窗；调用前应确认过这次投入的去向（见 [requestCloseTimer]）。 */
    fun closeTimer() {
        if (timerPendingCredit || timerCreditInProgress) return
        finishFocusRecord(commit = timerNodeTarget != null)
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        endNodeSession()
        timerNodeTarget = null
        treeTimerTarget = null
        timerVisible = false
        timerRunning = false
        timerRecoveryMessage = null
    }

    /** 用户点关闭（窗口 × 或「关闭」按钮）：已经计过一段就先确认，别把投入静默丢掉。 */
    fun requestCloseTimer() {
        // 确认卡片已经开着：不要再重置「打开前是否在跑」的标记。
        if (timerClosePromptVisible || timerPendingCredit) return
        refreshTimerFromClock()
        if (timerElapsedSeconds > 0) {
            timerRunningBeforeClosePrompt = timerRunning
            timerRunning = false
            updateFocusClock(false, focusEndAt())
            timerClosePromptVisible = true
        } else {
            closeTimer()
        }
    }

    /** 关窗确认：继续计时 —— 恢复到打开确认前的运行态（之前在跑就接着跑）。 */
    fun cancelTimerClose() {
        timerClosePromptVisible = false
        val resume = timerRunningBeforeClosePrompt && !timerFinished
        timerRunningBeforeClosePrompt = false
        if (resume) {
            markTimerResumed()
            timerRunning = true
            updateFocusClock(true)
        }
    }

    /** 关窗确认：先记入再关。 */
    suspend fun confirmCloseTimerAndLog() {
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        stopTimerAndLog()
    }

    /**
     * 关窗确认：丢弃这次计时并关闭。
     *
     * **计划节点没有「丢弃」这条路**：节点计时记的是 session，而计划侧只认「已结束的
     * session 的起止时间」——一旦结束就一定计入实际投入，可能再触发「计时到点自动完成」。
     * 后端也没有「标记丢弃/删除 session」的命令（契约只有 startSession/endSession）。
     * 所以计划节点只允许「记入并关闭 / 继续计时」，这里用防御性判断挡住误调用：
     * 不结束 session、也不关窗，把选择还给用户。
     */
    fun confirmCloseTimerDiscard() {
        if (timerNodeTarget != null) {
            planMessage = "计划节点的计时不能丢弃：结束这段计时就会计入实际投入。请选择「记入并关闭」或「继续计时」。"
            return
        }
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        closeTimer()
    }

    fun chooseTimerMode(mode: FocusMode) {
        if (timerStarted) return
        timerMode = mode
    }

    fun bumpTimerMinutes(delta: Int) {
        timerMinutes = clampTimerMinutes(timerMinutes + delta)
    }

    fun chooseTimerMinutes(minutes: Int) {
        timerMinutes = clampTimerMinutes(minutes)
    }

    /** 计划页内联计时：开计时但不弹独立计时窗（秒表由壳的 ticker 推）。 */
    internal fun hideTimerWindow() {
        timerVisible = false
    }

    fun startTimer() {
        if (timerPendingCredit) return
        timerRecoveryMessage = null
        // B-09：已经有一段「有主的」计时在跑（或暂停、到点没记入）时不再清零重来。
        // 正常入口（窗口里的「开始」/「再来一轮」）不会踩到这里：前者 timerStarted=false，
        // 后者 finished=true 走 restartTimer 的显式重置分支。
        val attached = timerNodeTarget != null || treeTimerTarget != null || timerTaskId != null
        if ((timerVisible || activeFocus?.timer != null) && timerStarted && !timerFinished && attached) {
            timerVisible = true
            return
        }
        timerTotalSeconds = if (timerMode == FocusMode.Countdown) timerMinutes * 60 else 0
        timerElapsedSeconds = 0
        timerFinished = false
        markTimerResumed()
        timerRunning = true
        if (treeTimerTarget == null) startNodeSession()
        startFocusRecord()
    }

    /** 「再来一轮」：同一任务、同样的长度，重新开始。 */
    fun restartTimer() {
        startTimer()
    }

    fun toggleTimerPause() {
        if (timerPendingCredit) return
        timerRecoveryMessage = null
        refreshTimerFromClock()
        if (timerFinished) return
        if (timerElapsedSeconds >= timerTotalSeconds && timerMode == FocusMode.Countdown && timerTotalSeconds > 0) return
        timerRunning = !timerRunning
        if (timerRunning) markTimerResumed()
        updateFocusClock(timerRunning, if (timerRunning) clock.nowMs() else focusEndAt())
    }

    /** 倒计时加时：总时长变长，接着跑；C-24 起加时也夹在 180 分钟上限内。 */
    fun extendTimer(minutes: Int) {
        if (timerMode != FocusMode.Countdown || timerPendingCredit) return
        refreshTimerFromClock()
        val totalSeconds = extendedTimerSeconds(timerTotalSeconds, minutes)
        if (totalSeconds <= timerElapsedSeconds) return
        timerTotalSeconds = totalSeconds
        timerFinished = false
        if (!timerRunning) markTimerResumed()
        timerRunning = true
        updateFocusClock(true)
    }

    private fun markTimerResumed() {
        timerSampleMs = focusElapsedRealtimeMs()
        timerElapsedAtResumeSeconds = timerElapsedSeconds
    }

    /** Android 的刷新回调可以晚到，实际经过的时间由含休眠的单调时钟计算。 */
    private fun refreshTimerFromClock(notify: Boolean = true) {
        if (!timerRunning) return
        val sample = timerSampleMs ?: return
        val now = focusElapsedRealtimeMs() ?: return
        val elapsedMs = (now - sample).coerceAtLeast(0)
        val seconds = (elapsedMs / 1_000).coerceAtMost((Int.MAX_VALUE - timerElapsedSeconds).toLong()).toInt()
        if (seconds == 0) return
        timerSampleMs = sample + seconds * 1_000L
        // 到点后才恢复执行时，专注账本仍以这一段的计划截止时刻为终点。
        val finishAtMs = activeFocus?.intervals?.last()?.fromMs?.plus(
            (timerTotalSeconds - timerElapsedAtResumeSeconds) * 1_000L,
        )
        timerTick(seconds, finishAtMs, notify)
    }

    fun timerTick() {
        if (timerSampleMs == null) timerTick(1) else refreshTimerFromClock()
    }

    fun timerTick(seconds: Int) = timerTick(seconds, null)

    private fun timerTick(seconds: Int, finishAtMs: Long?, notify: Boolean = true) {
        if (!timerRunning) return
        val step = advanceTimer(timerElapsedSeconds, seconds, timerTotalSeconds, timerMode)
        timerElapsedSeconds = step.elapsedSeconds
        val now = clock.nowMs()
        if (!step.finished) activeFocus?.let { session ->
            val savedSample = session.timer?.sampleMs
            val sample = timerSampleMs
            val checkpointDue = if (savedSample != null && sample != null) sample - savedSample >= 30_000
                else now - session.lastSeenMs >= 30_000
            if (checkpointDue) {
                val updated = session.copy(lastSeenMs = if (session.timer == null) now else focusEndAt())
                checkpointFocus(updated)
            }
        }
        if (step.finished) {
            timerFinished = true
            timerRunning = false
            updateFocusClock(false, finishAtMs ?: focusEndAt())
            if (!notify) return
            // C-25：到点提醒。提示音每次都响（前台也能提醒），系统通知只在不在前台时发，
            // 避免用户正看着窗口还被通知中心打扰（审查 P2）。两者失败都静默。
            val (title, body) = timerFinishedNotice(timerTaskTitle, timerOnPlanNode)
            HostPlatform.beep()
            if (!windowFocused) {
                notifyWithTarget(
                    title, body, if (timerOnPlanNode) NotifyTarget.Plan else NotifyTarget.Chat,
                    focusSessionId = activeFocus?.id,
                )
            }
        }
    }

    /** 不跑计时、直接把固定分钟数记到这条任务上（老的「记 25 分钟」挪进了窗口）。 */
    suspend fun logManualMinutes(minutes: Int) {
        if (timerPendingCredit || timerCreditInProgress) return
        val task = timerTaskId?.let { id -> tasks.firstOrNull { it.id == id } }
        if (task != null) logTime(task, minutes)
        closeTimer()
    }

    /**
     * 结束并记入。
     *
     * 待办任务满一分钟后向上取整；计划节点没有分钟字段，落的是 session ——
     * 计划侧要的是「这段时间在做什么」，分钟由 session 的起止自己算。
     * 计划节点记完后再看一眼累计计时：够预估时长就自动勾上（[autoCompleteNodeFromTimer]）。
     */
    suspend fun stopTimerAndLog(note: String = "计时") {
        if (timerCreditInProgress || (!timerVisible && treeTimerTarget == null && timerNodeTarget == null && activeFocus == null)) return
        refreshTimerFromClock(notify = false)
        if (!timerMeetsMinimum) {
            // 升级前可能已经为短计时写入了待结算标记。
            if (timerPendingCredit) finishFocusRecord(commit = false)
            closeTimer()
            return
        }
        if (activeFocus?.timer != null) {
            if (!timerSettlement.tryLock()) return
            timerCreditInProgress = true
            try {
                settlePersistedTimer(note)
            } finally {
                timerCreditInProgress = false
                if (activeFocus == null) closeTimer()
                timerSettlement.unlock()
            }
            return
        }
        val minutes = minutesToLog(timerElapsedSeconds)
        timerRunning = false
        val session = activeFocus
        val endedAt = session?.intervals?.lastOrNull()?.toMs ?: focusEndAt()
        finishFocusRecord(commit = true, note = note)
        val treeTarget = treeTimerTarget
        if (treeTarget != null) {
            val service = treePlanServiceOrNull()
            if (service != null && minutes > 0) {
                try {
                    service.addWorkLog(
                        planId = treeTarget.planId,
                        node = treeTarget.node,
                        minutes = minutes,
                        source = TreeWorkSource.TIMER,
                        note = note,
                        focusSessionId = session?.id,
                        loggedAtMs = endedAt,
                    )
                    treePlanMessage = "记了 " + minutes + " 分钟：" + treeTarget.title
                    refreshTreePlans(treeTarget.planId)
                } catch (e: Exception) {
                    treePlanMessage = "这段计时没能记进计划：" + (e.message ?: "未知原因")
                }
            }
            closeTimer()
            return
        }
        val node = timerNodeTarget
        if (node != null) {
            endNodeSession()
            val autoCompleted = autoCompleteNodeFromTimer(node)
            if (minutes > 0) {
                planMessage = if (autoCompleted) {
                    "记了 $minutes 分钟：" + node.title + "（计时到点，已自动勾上，可在「AI 自动完成」里撤销）"
                } else {
                    "记了 $minutes 分钟：" + node.title
                }
            }
        } else {
            val task = timerTaskId?.let { id -> tasks.firstOrNull { it.id == id } }
            if (task != null && minutes > 0) {
                if (session == null) logTime(task, minutes) else {
                    planService.logFocusTime(task.id, minutes, session.id)
                    refresh()
                }
            }
        }
        closeTimer()
    }

    /** 先持久化结算意图，再写入目标账本。重复执行始终使用同一个会话 ID。 */
    private suspend fun settlePersistedTimer(note: String) {
        val session = activeFocus ?: return
        val pendingNote = session.timer?.pendingNote ?: note
        val last = session.intervals.last()
        val intervals = if (last.toMs == null) {
            session.intervals.dropLast(1) + last.copy(toMs = focusEndAt().coerceAtLeast(last.fromMs))
        } else session.intervals
        val end = checkNotNull(intervals.last().toMs)
        timerRunning = false
        if (!checkpointFocus(session.copy(intervals = intervals, lastSeenMs = end), pendingNote)) return

        val minutes = minutesToLog(timerElapsedSeconds)
        val tree = treeTimerTarget
        val task = timerTaskId
        val legacy = timerNodeTarget
        try {
            when {
                tree != null && minutes > 0 -> {
                    val service = checkNotNull(treePlanServiceOrNull()) { "计划库暂不可用" }
                    service.addWorkLog(
                        tree.planId, tree.node, minutes, TreeWorkSource.TIMER, pendingNote,
                        focusSessionId = session.id, loggedAtMs = end,
                    )
                }
                task != null && minutes > 0 ->
                    checkNotNull(planService.logFocusTime(task, minutes, session.id)) { "原待办已不存在" }
                legacy != null -> {
                    val service = checkNotNull(learningPlan()) { "旧计划库暂不可用" }
                    val id = checkNotNull(timerSessionId) { "找不到原计划计时" }
                    val result = service.endSession(
                        uiCommand(legacy.planId).copy(commandId = "focus_end_" + session.id),
                        id,
                        timerElapsedSeconds,
                    )
                    check(result.ok) { result.error?.message ?: "原计划计时未能记入" }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            focusMessage = "专注仍待记入：" + describeFailure(failure)
            return
        }

        if (!persistFocus(session.copy(intervals = intervals, status = "closed", lastSeenMs = end, timer = null, note = pendingNote))) return
        activeFocus = null
        focusRevision++
        if (legacy != null) {
            timerSessionId = null
            autoCompleteNodeFromTimer(legacy)
        }
        if (tree != null && minutes > 0) {
            treePlanMessage = "记了 " + minutes + " 分钟：" + tree.title
            refreshTreePlans(tree.planId)
        } else if (task != null) {
            refresh()
        }
    }

    /**
     * 计时结束后的自动完成：这个节点的累计实际计时达到预估时长（且至少 5 分钟）就自动勾上。
     *
     * 只看计时器来源；活动归因要等归类信号升级后再接（用户定的顺序）。
     * 判定用的是「这个节点全部已结束 session 的累计分钟」，所以分两次计时凑满也算。
     * 屏蔽过/已经自动完成过的节点直接跳过；写库失败只提示、不反向影响计时记账。
     */
    private fun autoCompleteNodeFromTimer(node: TimerNodeTarget): Boolean {
        val service = learningPlan() ?: return false
        val ledger = readAutoCompletionLedger()
        if (ledger.isBlocked(node.occurrenceId)) return false
        if (ledger.activeCompletionFor(node.occurrenceId) != null) return false
        val candidate = runCatching {
            val week = service.planState(node.planId).week
            planLinkCandidates(service.week(node.planId, week))
                .firstOrNull { it.occurrenceId == node.occurrenceId }
        }.getOrNull() ?: return false
        val actual = runCatching { service.actualMinutesByOccurrence(node.planId, clock.today().toString()) }
            .getOrDefault(emptyMap())[node.occurrenceId] ?: 0
        val completion = timeLinkCompletion(candidate, actual) ?: return false
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.SYSTEM,
            planId = node.planId,
            origin = "timer.auto-complete",
        )
        val result = runCatching { service.completeOccurrence(command, node.occurrenceId) }
            .getOrElse { error ->
                reportPlanProblem("计时到点了，但这笔自动完成没记上：" + (error.message ?: "未知原因"))
                return false
            }
        if (!result.ok) {
            reportPlanProblem(result.error?.message ?: "计时到点了，但这笔自动完成没记上。")
            return false
        }
        val entry = AutoCompletionEntry(
            id = nextAutoCompletionEntryId(ledger),
            planId = node.planId,
            occurrenceId = node.occurrenceId,
            title = candidate.title,
            chapter = candidate.chapter,
            day = candidate.day,
            noteId = "",
            noteTitle = "",
            evidence = completion.evidence,
            confidence = completion.confidence,
            at = clock.nowMs(),
            kind = AutoCompletionKind.Time,
            actualMinutes = actual,
            plannedMinutes = candidate.minutes,
            source = "timer",
        )
        saveAutoCompletionLedger(ledger.withCompletion(entry))
        refreshPlan()
        tick++
        if (uiPrefs.notifyAutoCompletion) {
            notifyWithTarget(
                "Trellis · 计划自动完成",
                "「" + candidate.title + "」计时到点（" + actual + " 分钟），已自动勾上",
                NotifyTarget.Plan,
            )
        }
        return true
    }

    /**
     * 计时 / 屏幕使用事实 → 计划节点自动完成。
     *
     * 数据来源有两种，优先级「计时器 > 屏幕使用」：
     * - `actualMinutesByOccurrence`：这个节点全部已结束 session 的累计计时（[autoCompleteNodeFromTimer] 用的就是它）；
     * - `activityOccurrenceMinutes`：屏幕使用按 `occurrence:` 归因到该节点的毫秒数（活动页「归到任务」/ AI 归因的结果）。
     * 同一节点两边都有时只按计时算，避免「计时 20 分钟 + 屏幕使用 20 分钟」被当成 40 分钟。
     *
     * 阈值与笔记来源共用 [timeLinkCompletion]（max(预估, 5) 分钟），账本也与计时来源共用
     * （`kind = Time`、`source` 记来源），所以计划页的「AI 自动完成」可撤销，撤销过进屏蔽名单。
     *
     * 每刷新一次计划页就对一次账（活动库是本地文件，外部改库后切回计划页也能补勾）；
     * 用 [timeFactLock] 串行、[timeReconciling] 挡住「本函数内部 refreshPlan → 再次进入」的递归。
     */
    private var timeReconciling = false
    private val timeFactLock = Mutex()
    private val timeFactScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 计划页刷新后调一次：已经有一次对账在跑就不排队（它结束时会把状态刷新好）。 */
    private fun scheduleTimeReconcile() {
        if (timeReconciling) return
        timeFactScope.launch {
            // 后台对账失败不该冒泡成崩溃：计划页只是少一次自动勾选。
            runCatching { reconcileTimeAutoCompletions() }
        }
    }

    internal suspend fun reconcileTimeAutoCompletions(day: LocalDate = clock.today()) {
        if (planTreeEnabled) return
        timeFactLock.withLock {
            timeReconciling = true
            try {
                val service = learningPlan() ?: return
                val planId = learningPlanId ?: return
                val candidates = runCatching { planLinkWeekCandidates() }.getOrDefault(emptyList())
                if (candidates.isEmpty()) return
                val timerMap = runCatching {
                    service.actualMinutesByOccurrence(planId, day.toString())
                }.getOrDefault(emptyMap())
                val activityMap = runCatching { activityOccurrenceMinutes(day) }
                    .getOrDefault(emptyMap())
                    .mapValues { (_, ms) -> (ms / 60_000L).toInt() }
                // 屏幕使用来源额外记下「学的是什么」：卡片上写「学习 · 具体网页标签」，
                // 只有分钟数的话复盘时分不清是刷视频还是读文档。计时来源不需要。
                val activityTitles = runCatching { activityOccurrenceTitles(day) }.getOrDefault(emptyMap())
                var ledger = readAutoCompletionLedger()
                val done = ArrayList<Pair<AutoCompletionEntry, String>>()
                var problem: String? = null
                for (candidate in candidates) {
                    if (ledger.isBlocked(candidate.occurrenceId)) continue
                    if (ledger.activeCompletionFor(candidate.occurrenceId) != null) continue
                    val timerMinutes = timerMap[candidate.occurrenceId]?.takeIf { it > 0 }
                    val source = if (timerMinutes != null) "timer" else "activity"
                    val actual = timerMinutes ?: activityMap[candidate.occurrenceId] ?: continue
                    val completion = timeLinkCompletion(candidate, actual) ?: continue
                    val command = CommandEnvelope(
                        commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                        actor = Actor.SYSTEM,
                        planId = planId,
                        origin = if (source == "timer") "timer.auto-complete" else "activity.auto-complete",
                    )
                    val result = runCatching { service.completeOccurrence(command, candidate.occurrenceId) }
                        .getOrElse { error ->
                            problem = error.message ?: "未知原因"
                            null
                        } ?: continue
                    if (!result.ok) {
                        problem = result.error?.message ?: problem
                        continue
                    }
                    // 计时来源沿用 timeLinkCompletion 的原文；屏幕使用来源把证据换成「屏幕使用」，
                    // 否则演示/复盘时会误以为节点是靠计时跑满的。
                    val planned = candidate.minutes.coerceAtLeast(0)
                    val shown = if (source == "activity") {
                        completion.copy(
                            evidence = if (planned > 0) {
                                "计划 $planned 分钟，屏幕使用 $actual 分钟（" + (actual * 100 / planned) + "%）"
                            } else {
                                "屏幕使用 $actual 分钟（节点没有预估时长）"
                            },
                            reason = if (planned > 0) "屏幕使用达到预估时长" else "屏幕使用达到最低时长",
                        )
                    } else {
                        completion
                    }
                    val entry = AutoCompletionEntry(
                        id = nextAutoCompletionEntryId(ledger),
                        planId = planId,
                        occurrenceId = candidate.occurrenceId,
                        title = candidate.title,
                        chapter = candidate.chapter,
                        day = candidate.day,
                        noteId = "",
                        noteTitle = "",
                        evidence = shown.evidence,
                        confidence = shown.confidence,
                        at = clock.nowMs(),
                        kind = AutoCompletionKind.Time,
                        actualMinutes = actual,
                        plannedMinutes = candidate.minutes,
                        source = source,
                        sourceTitle = if (source == "activity") activityTitles[candidate.occurrenceId].orEmpty() else "",
                    )
                    ledger = ledger.withCompletion(entry)
                    done += entry to source
                }
                if (done.isEmpty()) {
                    // 什么都没做也把失败原因留在页面上（计时来源有同样的习惯）。
                    problem?.let { planMessage = "计时/屏幕使用对账没记上：" + it }
                    return
                }
                val titles = done.joinToString("、") { (entry, _) -> "「" + entry.title + "」" }
                val completionMessage = if (done.size == 1) {
                    val (entry, source) = done.first()
                    if (source == "activity") {
                        "「" + entry.title + "」屏幕使用 " + entry.actualMinutes + " 分钟" +
                            (if (entry.sourceTitle.isNotBlank()) "（学习《" + entry.sourceTitle + "》" else "（") +
                            "预估 " + entry.plannedMinutes + " 分钟），已自动勾上，可在「AI 自动完成」里撤销"
                    } else {
                        "「" + entry.title + "」计时到点（实际 " + entry.actualMinutes + " 分钟），已自动勾上，可在「AI 自动完成」里撤销"
                    }
                } else {
                    titles + "已自动勾上，可在「AI 自动完成」里撤销"
                }
                refreshPlan()
                // 账本条目发布后，界面应能同时读到该批次的来源说明。
                planMessage = completionMessage
                saveAutoCompletionLedger(ledger)
                tick++
                if (uiPrefs.notifyAutoCompletion) {
                    notifyWithTarget(
                        "Trellis · 计划自动完成",
                        titles + "（屏幕使用/计时到点），已自动勾上",
                        NotifyTarget.Plan,
                    )
                }
            } finally {
                timeReconciling = false
            }
        }
    }

    /** 从待办板的计划节点点 ⏱ 进来：和任务共用同一个小窗，只是落账走 session。 */
    internal fun openNodeTimer(node: PlanNodeRow) {
        openOccurrenceTimer(node.planId, node.occurrenceId ?: return, node.title)
    }

    /**
     * 按「某一次排期」开计时。
     *
     * 手机的计划页只有 [DayOccurrence]（日历条/单元弹层拿到的都是它），
     * 没有完整的 [PlanNodeRow]。以前只能从任务详情开计时，计划单元本身没有入口 ——
     * 明明「在这道题上花多久」比「在这个任务上花多久」更值得记。
     */
    internal fun openOccurrenceTimer(planId: String, occurrenceId: String, title: String) {
        // B-09：上一段计时没结束就不换目标，也不重置秒表。
        if (keepExistingTimer()) return
        endNodeSession()
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        treeTimerTarget = null
        timerNodeTarget = TimerNodeTarget(planId, occurrenceId, title)
        timerTaskId = null
        timerTaskTitle = title
        timerVisible = true
        timerMode = FocusMode.Countdown
        timerMinutes = 25
        timerTotalSeconds = 0
        timerElapsedSeconds = 0
        timerRunning = false
        timerFinished = false
    }


    /**
     * 从新计划页的行动行开计时。
     *
     * 新模块没有 occurrence/session：计时结束直接写一条 TreeWorkLog，因此开始/暂停/结束
     * 都不碰旧计划库。目标节点为空表示记到整份计划。
     */
    internal fun openTreeActionTimer(planId: TreePlanId, node: PlanNodeRef?, title: String): Boolean {
        if (keepExistingTimer()) return false
        endNodeSession()
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        timerNodeTarget = null
        treeTimerTarget = TreeTimerTarget(planId, node, title)
        timerTaskId = null
        timerTaskTitle = title
        timerVisible = true
        timerMode = FocusMode.Stopwatch
        timerMinutes = 25
        timerTotalSeconds = 0
        timerElapsedSeconds = 0
        timerRunning = false
        timerFinished = false
        return true
    }

    /**
     * 宿主动作 `startFocusTimer` 用：从一张插件卡片开一个**不属于任何任务/计划节点**的
     * 通用计时。
     *
     * 计时小窗的字段是 `private set`（只有这里能改），所以给动作留这一个入口：先把小窗
     * 摆成「等人点开始」的状态，动作随后调 [startTimer] 真正跑起来。顺带 `endNodeSession`
     * 收掉上一次节点计时——否则这一段会被记到上一个计划节点头上。
     */
    internal fun prepareTimer(label: String, minutes: Int) {
        // B-09：动作入口同样不许静默结束上一段计时。
        if (keepExistingTimer()) return
        endNodeSession()
        timerClosePromptVisible = false
        timerRunningBeforeClosePrompt = false
        timerNodeTarget = null
        treeTimerTarget = null
        timerTaskId = null
        timerTaskTitle = label
        timerVisible = true
        timerMode = FocusMode.Countdown
        chooseTimerMinutes(minutes)
        timerTotalSeconds = 0
        timerElapsedSeconds = 0
        timerRunning = false
        timerFinished = false
    }

    /**
     * 把节点计时的 session 开起来。
     *
     * 失败只提示、不拦住计时：记不上账是账本的问题，不该让秒表停下来。
     */
    private fun startNodeSession() {
        val target = timerNodeTarget ?: return
        if (timerSessionId != null) return
        val service = learningPlan() ?: return
        val result = runCatching { service.startSession(uiCommand(target.planId), target.occurrenceId, "timer") }
            .getOrElse {
                planMessage = "这段计时没能记进计划：" + (it.message ?: "未知原因")
                return
            }
        val ref = result.value
        if (!result.ok || ref == null) {
            planMessage = result.error?.message ?: "这段计时没能记进计划。"
            return
        }
        timerSessionId = ref.sessionId
    }

    /**
     * 收掉节点计时的 session（没开过就什么都不做）。
     *
     * session 记的是墙上的时间段，不是计时器数出来的秒数 —— 中间暂停过两者会差一点，
     * 但计划侧要的是「这段时间在用」，差这点不影响判断。
     */
    private fun endNodeSession() {
        val sessionId = timerSessionId ?: return
        timerSessionId = null
        val planId = timerNodeTarget?.planId
        val service = learningPlan() ?: return
        val duration = if (!timerMeetsMinimum) 0 else null
        runCatching { service.endSession(uiCommand(planId), sessionId, duration) }
            .onFailure { planMessage = "这段计时没记上：" + (it.message ?: "未知原因") }
    }

    // ---- 对话式管理员 ----

    /** 对话页的全部内容：用户发言、管理员回答、以及它干活的过程。 */
    val chat = mutableStateListOf<ChatLine>()

    /**
     * 任务输入框的焦点请求器。
     *
     * 任务区现在是插件贡献的卡片（`dev.planui`），但宿主按 Ctrl+K 也得能聚焦到
     * 同一个输入框 —— 焦点不能因为「界面是谁画的」而分裂成两份状态。
     */
    val taskFocus = FocusRequester()

    /** 正在跑一轮（流式回答或工具循环）；界面据此禁用输入。 */
    var chatBusy by mutableStateOf(false)
        private set

    /**
     * E-25：点过「调整一下」的建议行 id 集合。
     *
     * 建议卡以前点完「调整一下」仍然保持 Open、三个动作都能再点一遍，用户不知道
     * 那句话到底有没有带进输入框。这里记下「已经带进输入框、等用户补完再发」的行，
     * 卡片据此显示「调整中」，不再给重复按钮。只活在本次进程里：重启后回到 Open
     * 可再点一次，不会把建议永久锁死。
     */
    internal var adjustingProposalLineIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** 建议已被采纳/放弃时清掉「调整中」标记（卡片已经进入结果态）。 */
    private fun clearAdjustingProposal(lineId: Long) {
        if (lineId in adjustingProposalLineIds) {
            adjustingProposalLineIds = adjustingProposalLineIds - lineId
        }
    }

    /**
     * 当前在哪一页。
     *
     * 被提到这里来，不是为了别的：agent 要能回答「我现在看到的是什么」。
     * 页签状态留在 Compose 里，它对屏幕就永远是瞎的 —— `describe_screen` 只能猜。
     */
    var currentTab by mutableStateOf(initialTab())

    /** 知识库上次打开的笔记 id；切页回来接着看同一篇（只记在内存，不进配置）。 */
    var knowledgeNoteId by mutableStateOf<String?>(null)

    /** 别的页请求「打开某篇笔记并选中一段」；知识库页消费后清空。 */
    internal var pendingKnowledgeReveal by mutableStateOf<KnowledgeRevealTarget?>(null)

    /** 打开某篇笔记并选中一段（start/end 传 -1 表示只打开）。 */
    fun openKnowledgeReveal(noteId: String, start: Int, end: Int) {
        pendingKnowledgeReveal = KnowledgeRevealTarget(noteId, start, end)
        currentTab = TAB_KNOWLEDGE
    }

    /**
     * 「AI 自动完成」列表里点来源笔记：打开它并选中当时的证据片段。
     *
     * 计时来源的记录没有笔记（noteId 为空），没有可跳的地方，直接不动。
     */
    fun openAutoCompletionNote(entryId: String) {
        val entry = readAutoCompletionLedger().entries.firstOrNull { it.id == entryId } ?: return
        if (entry.noteId.isBlank()) return
        val note = runCatching { knowledgeStore.read(entry.noteId) }.getOrNull()
        // 证据可能是模型的语义概括、不逐字出现在正文里：找不到（-1）就只打开笔记不定位。
        val start = note?.body?.indexOf(entry.evidence)?.takeIf { it >= 0 } ?: -1
        val end = if (start >= 0) start + entry.evidence.length else -1
        openKnowledgeReveal(entry.noteId, start, end)
    }

    // ---- 练习：学完一个单元后提议，接受后进二级页只做这一道 ----

    /**
     * 题库：打包的种子 JSONL + `<home>/exams/` 里的用户题库，按 id 去重合并。
     *
     * 题库没有浏览页；它只为两件事存在：①匹配「这一单元学完练哪道题」，
     * ②用户接受提议后按 id 取题渲染。
     */
    internal var examBank: ExerciseBank = ExerciseBank(emptyList())
        private set

    /** 题库加载问题（种子缺失 / 坏行）；不阻断其它功能，写进日志供排查。 */
    internal var examLoadNotes: List<String> = emptyList()
        private set

    /** 当前练习页展示的那一道题；只可能是用户刚接受的那道，null = 没在练习。 */
    internal var practiceExercise by mutableStateOf<Exercise?>(null)
        private set

    /** 练习页已勾选的选项标签（判断题也是 A/B）。 */
    internal var practiceSelected by mutableStateOf<Set<String>>(emptySet())
        private set

    internal var practiceAnswerVisible by mutableStateOf(false)
        private set

    /** 作答记录文件（`<home>/exams/attempts.jsonl`）；题库加载后初始化。 */
    private var attemptStore: ExerciseAttemptStore? = null

    /** 当前这道题是否已记录作答（一次练习只记一条，重复点「看答案」不重复记账）。 */
    private var practiceRecorded by mutableStateOf(false)

    /** 历史作答（`<home>/exams/attempts.jsonl`）；掌握度与推荐都从这里现算。 */
    internal var practiceAttempts by mutableStateOf(emptyList<ExerciseAttempt>())
        private set

    internal val practiceActive: Boolean get() = practiceExercise != null

    /** 当前这道题是否已经记过作答（决定知识点题的自评按钮还显不显示）。 */
    internal val practiceAnswered: Boolean get() = practiceRecorded

    /** 当前这道题所属学科的掌握度小计；没做过就是 null。 */
    internal val practiceMastery: SubjectMastery?
        get() = practiceExercise?.let { masteryOf(practiceAttempts, it.subject) }

    internal fun togglePracticeOption(label: String) {
        if (practiceAnswerVisible) return
        practiceSelected = if (label in practiceSelected) practiceSelected - label else practiceSelected + label
    }

    internal fun revealPracticeAnswer() {
        if (practiceAnswerVisible) return
        practiceAnswerVisible = true
        // 客观题在揭示答案时自动判分；知识点/简答没有可核对的标签，留给用户自评。
        val exercise = practiceExercise ?: return
        if (exercise.kind.isObjective) {
            val expected = exercise.normalizedAnswerLabels().map { it.uppercase() }.toSet()
            val chosen = practiceSelected.map { it.uppercase() }.toSet()
            recordPracticeAttempt(correct = expected.isNotEmpty() && chosen == expected, selfReported = false)
        }
    }

    /**
     * 知识点/简答题的「记住了 / 没记住」自评。
     *
     * 这类题没有可自动核对的标准答案，用自评也能给出可演示的掌握度；记录里
     * 用 `selfReported = true` 标出来，统计口径上不会被当成客观判分。
     */
    internal fun ratePracticeAnswer(remembered: Boolean) {
        val exercise = practiceExercise ?: return
        if (exercise.kind.isObjective) return
        recordPracticeAttempt(correct = remembered, selfReported = true)
    }

    /** 记一条作答（一次练习最多一条）；写盘失败只记日志，不影响做题。 */
    private fun recordPracticeAttempt(correct: Boolean, selfReported: Boolean) {
        if (practiceRecorded) return
        val exercise = practiceExercise ?: return
        practiceRecorded = true
        val attempt = ExerciseAttempt(
            at = clock.nowMs(),
            exerciseId = exercise.id,
            subject = exercise.subject,
            course = exercise.course,
            kind = exercise.kind,
            correct = correct,
            selfReported = selfReported,
        )
        runCatching { attemptStore?.append(attempt) }
            .onFailure { appendAppLog("练习记录没写进去：" + (it.message ?: it.javaClass.simpleName)) }
        practiceAttempts = practiceAttempts + attempt
    }

    /** 关闭练习页：回会话页；已接受的卡片上还有「继续练习」，会按 exerciseId 重新取题。 */
    internal fun closePractice() {
        practiceExercise = null
        practiceSelected = emptySet()
        practiceAnswerVisible = false
        practiceRecorded = false
        currentTab = TAB_CHAT
    }

    /**
     * 按 exerciseId 取题；取不到就热重载一次题库再取。
     *
     * E-05：接受后关闭练习页、过一会儿再点「继续练习」时，题库可能还没加载完，
     * 或者用户放的题库文件刚换过。先重载一次是最便宜的「重建取题能力」。
     */
    private fun resolvePracticeExercise(exerciseId: String): Exercise? {
        if (exerciseId.isBlank()) return null
        examBank.get(exerciseId)?.let { return it }
        reloadExamBank()
        return examBank.get(exerciseId)
    }

    /** 打开练习二级页，只显示这一道题；调用方保证 [exercise] 非空。 */
    private fun openPracticeExercise(exercise: Exercise) {
        practiceExercise = exercise
        practiceSelected = emptySet()
        practiceAnswerVisible = false
        practiceRecorded = false
        currentTab = TAB_PRACTICE
    }

    /**
     * 接受一条练习提议：把卡片标成已接受、落盘，并打开练习二级页只显示这一道题。
     *
     * E-05：取题失败时**不标已接受**（以前是标了接受却打不开页面，重启后卡片还写着
     * 「已接受」，等于骗用户）—— 回滚成 Open 并追加一条可见回执，让用户能再试。
     */
    internal fun acceptPracticeProposal(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val proposal = chat[index].practiceProposal ?: return
        val exercise = resolvePracticeExercise(proposal.exerciseId)
        if (exercise == null) {
            // 取不到题：卡片保持可再试，并给一条看得见的错误回执。
            if (chat[index].practiceState != PracticeProposalState.Open) {
                chat[index] = chat[index].copy(practiceState = PracticeProposalState.Open)
            }
            addChatLine(
                ChatRole.Receipt,
                "练习提议没开始：题库里找不到「" + proposal.subject + "」的这道题，" +
                    "可能题库被换掉或还没加载。重新加载题库后再点「开始练习」。",
            )
            persistChat()
            appendAppLog("练习提议：题库里找不到 " + proposal.exerciseId + "（未标已接受）")
            return
        }
        chat[index] = chat[index].copy(practiceState = PracticeProposalState.Accepted)
        persistChat()
        openPracticeExercise(exercise)
    }

    /**
     * 已接受练习的「继续练习」：按提案里的 exerciseId 重新取题打开练习页。
     *
     * 以前接受后一关练习页就再也进不去 —— 卡片只剩一行「已接受」，没有任何入口。
     * 取题失败同样给可见回执（不改卡片状态：这道题确实接受过，只是题库暂时取不到）。
     */
    internal fun continuePractice(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = chat[index]
        val proposal = line.practiceProposal ?: return
        if (line.practiceState != PracticeProposalState.Accepted) return
        val exercise = resolvePracticeExercise(proposal.exerciseId)
        if (exercise == null) {
            addChatLine(
                ChatRole.Receipt,
                "练习没能继续：题库里已经找不到这道题了（可能题库文件被换掉）。" +
                    "重新加载题库后再点「继续练习」。",
            )
            persistChat()
            appendAppLog("练习继续：题库里找不到 " + proposal.exerciseId)
            return
        }
        openPracticeExercise(exercise)
    }

    /** 「先不练」：卡片记成已跳过，并把这条提议记进记忆，同一单元不再反复提。 */
    internal fun dismissPracticeProposal(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val proposal = chat[index].practiceProposal ?: return
        chat[index] = chat[index].copy(practiceState = PracticeProposalState.Dismissed)
        persistChat()
        stewardStore.appendMemory(
            StewardMemoryEvent(
                at = clock.nowMs(),
                day = clock.today().toString(),
                kind = StewardMemoryKind.Note,
                text = "这次先不练：" + proposal.subject,
                topics = listOf(PRACTICE_PROPOSAL_TOPIC),
                entities = listOf(proposal.planId, proposal.exerciseId),
            ),
        )
    }

    /**
     * 学完一个单元后看看题库里有没有匹配的练习；有就在管家会话里主动提一条。
     *
     * 只对「路线单元」触发（待办勾掉不算）；同一单元只提一次（memory 里记一条 Note，
     * 按 planId + unitId 去重）。匹配/去重都是本地的，不调模型。
     */
    private fun maybeProposePractice(planId: String, occurrence: DayOccurrence) {
        val unitId = occurrence.unitId ?: return
        if (examBank.isEmpty || chatBusy) return
        val planTitle = runCatching { learningPlan()?.planState(planId)?.title }.getOrNull().orEmpty()
        if (stewardStore.hasNote(PRACTICE_PROPOSAL_TOPIC, listOf(planId, unitId))) return
        val alreadyProposed = runCatching {
            chatStore.read(StewardRuntime.STEWARD_SESSION_ID)?.lines.orEmpty()
                .mapNotNull { line -> line.practiceProposal?.takeIf { it.planId == planId }?.exerciseId }
                .toSet()
        }.getOrDefault(emptySet()) + proposedPracticeExerciseIds
        val exercise = examBank.recommendFor(
            text = listOf(planTitle, occurrence.title, occurrence.chapter).joinToString(" "),
            attempts = practiceAttempts,
            limit = 5,
            excludeIds = alreadyProposed,
        ).firstOrNull()
        if (exercise == null) {
            // 别静默：现场出现过「完成 24 条、一次练习提议都没弹」，事后只能靠日志判断是
            // 题库没匹配上、还是都被去重了。
            appendAppLog(
                "练习提议：题库里没有匹配（计划=" + planTitle + "，单元=" + occurrence.title +
                    "，章节=" + occurrence.chapter + "，已提议 " + alreadyProposed.size + " 条）",
            )
            return
        }
        proposedPracticeExerciseIds += exercise.id
        val proposal = PracticeProposal(
            id = "practice-" + clock.nowMs(),
            planId = planId,
            planTitle = planTitle.ifBlank { "这个计划" },
            subject = exercise.subjectLabel,
            exerciseId = exercise.id,
            title = "练一道题？",
            detail = buildString {
                append("题库里有匹配「" + exercise.subject + "」的练习，只显示这一道；做完就回会话。")
                masteryOf(practiceAttempts, exercise.subject)?.let {
                    append("你在这科" + it.label() + "。")
                }
            },
        )
        // E-35：正文只留引子。以前这句把卡里的标题/说明整段又重复了一遍
        //（「题库里有匹配…现在练一道吗？」），同一件事在屏幕上出现两次。
        val text = "学完「" + occurrence.title + "」了。"
        if (appendStewardLine(StewardRuntime.STEWARD_SESSION_ID, text, practice = proposal)) {
            stewardStore.appendMemory(
                StewardMemoryEvent(
                    at = clock.nowMs(),
                    day = clock.today().toString(),
                    kind = StewardMemoryKind.Note,
                    text = "练习提议：" + exercise.subject + "｜" + exercise.id,
                    topics = listOf(PRACTICE_PROPOSAL_TOPIC),
                    entities = listOf(planId, unitId),
                ),
            )
        }
    }

    /**
     * 重新加载题库：种子资源 + `<home>/exams/` 下的 `.jsonl`。
     *
     * 种子资源只在桌面打包里（jvmMain resources），安卓上读不到就记一条问题、退化成空题库；
     * 用户自己放的题库走 [ExerciseFileStore]，坏行逐条记下来、不阻断其它文件。
     */
    internal fun reloadExamBank() {
        val notes = mutableListOf<String>()
        val banks = mutableListOf<ExerciseBank>()
        runCatching { ExamSeed.load() }
            .onSuccess { banks += it }
            .onFailure { notes += "种子题库没加载：" + (it.message ?: it.javaClass.simpleName) }
        runCatching { ExerciseFileStore.loadDirectory(File(home, "exams").toPath()) }
            .onSuccess { result ->
                banks += result.bank
                result.issues.take(5).forEach { notes += it.describe() }
                if (result.issues.size > 5) notes += "还有 " + (result.issues.size - 5) + " 条导入问题没列出"
            }
            .onFailure { notes += "用户题库没加载：" + (it.message ?: it.javaClass.simpleName) }
        val merged = LinkedHashMap<String, Exercise>()
        banks.forEach { bank -> bank.exercises.forEach { merged.putIfAbsent(it.id, it) } }
        examBank = ExerciseBank(merged.values.toList())
        examLoadNotes = notes
        notes.forEach { appendAppLog("题库：" + it) }
        runCatching {
            val store = ExerciseAttemptStore(File(home, "exams/attempts.jsonl").toPath())
            attemptStore = store
            practiceAttempts = store.load()
        }.onFailure {
            appendAppLog("练习记录没读出来：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    private var nextChatLineId = 1L

    /**
     * 本轮工作清单在 [chat] 里的行 id；没有清单时为 null。
     *
     * 只记一个：「一轮一个清单」是刻意的限制 —— 同时跑两张清单，界面没法回答
     * 「现在卡在哪一步」，用户也读不过来。中途要改计划就覆盖它。
     */
    private var activePlanId: Long? = null

    /** 会话列表（按最近说话排序）；左边栏用。 */
    val chatSessions = mutableStateListOf<ChatSession>()

    /** 当前会话 id；null = 这一段还没落盘（发第一句后才有 id）。 */
    var currentChatId by mutableStateOf<String?>(null)
        private set

    private lateinit var chatStore: ChatStore

    /** 会话列表里有没有没看过的主动消息：导航「对话」和对应会话行据此显示红点。 */
    val hasUnreadChat: Boolean get() = chatSessions.any { it.unread }

    /** 管家的落盘：设置、checkpoint、记忆、摘要（`<home>/steward/`）。 */
    internal lateinit var stewardStore: StewardStore
        private set

    /** 管家仪式引擎：决定该不该说话、组织事实、润色、落盘。 */
    internal lateinit var stewardRuntime: StewardRuntime
        private set

    /** 每分钟 tick：应用一直开着时晚间仪式也能到点说话（关着就没办法）。 */
    private var stewardJob: Job? = null

    /** 主窗口有没有焦点：失焦时才弹系统通知，前台只用未读红点。 */
    @Volatile
    private var windowFocused = true

    /** 窗口是否聚焦（只读给 UI：E-12 判断「用户真的在看」时要用）。 */
    val windowFocusedNow: Boolean get() = windowFocused

    /** 系统通知实现；测试里换成 [Notifier.silent]。 */
    internal var notifier: Notifier = Notifier.silent

    /**
     * 发一条通知，能在点开时落到 [target]。
     *
     * 桌面那三条命令行没有回调，忽略目标；安卓走 `PendingIntent`。
     * 通知失败一律吞掉 —— 该说的话已经落进会话/计划里了，通知只是提醒。
     */
    internal fun notifyWithTarget(title: String, body: String, target: NotifyTarget, focusSessionId: String? = null) {
        runCatching {
            val current = notifier
            if (current is TargetedNotifier) {
                current.notify(title, body, target, focusSessionId)
            } else {
                current.notify(title, body)
            }
        }
    }

    /** 管家设置（界面可改；落盘在 [StewardStore]）。 */
    internal var stewardSettings by mutableStateOf(StewardSettings())
        private set

    /** 今天已经自动采纳了几条管家建议（设置页显示用；换天归零）。 */
    internal val stewardAutoAdoptedToday: Int
        get() {
            if (!::stewardStore.isInitialized) return 0
            val checkpoints = runCatching { stewardStore.checkpoints() }.getOrNull() ?: return 0
            return if (checkpoints.autoAdoptDay == clock.today().toString()) checkpoints.autoAdoptCount else 0
        }

    internal fun updateStewardSettings(settings: StewardSettings) {
        if (!::stewardStore.isInitialized) return
        stewardStore.saveSettings(settings)
        stewardSettings = stewardStore.settings()
        tick += 1
    }

    /** 知识库笔记：文件是真相，以后加的索引只是从这些文件重建的投影。 */
    internal lateinit var knowledgeStore: KnowledgeStore

    /**
     * 发给模型的历史（只有正式对话，不含过程）。
     *
     * 按 token 预算留近期原文，不是固定条数；涨过预算就由 [compactHistoryIfNeeded]
     * 把最老的一段折进 [chatCheckpoint]（L1→L2），原文仍留在聊天记录里。
     */
    private val chatHistory = mutableListOf<LlmMessage>()

    /**
     * 当前会话的检查点（更早对话折叠后的摘要）。
     *
     * 和 [chatHistory] 同进退：换会话时一起清、开历史会话时一起读、
     * 每折叠一次就更新一次，并随 [persistChat] 落进 ChatSession.checkpoint。
     */
    private var chatCheckpoint: String = ""

    /**
     * 跑对话的 scope 挂在 runtime 上，**不能挂在聊天页上**。
     *
     * 挂在页面上的后果已经踩过一次：agent 调 `open_tab` 切页 → 聊天页离开组合 →
     * `rememberCoroutineScope` 被取消 → 正跑的一轮被掐死，界面上留下
     * 「模型没回上来：The coroutine scope left the composition」。
     * 管理员的活属于程序（它还要能自己切页、截图），不属于某一页。
     */
    private val chatScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 演示/截图用：启动后过两秒把一句话发出去，走的是完整流程。 */
    internal fun launchDemoSend(line: String) {
        chatScope.launch {
            kotlinx.coroutines.delay(2500)
            sendChat(line)
        }
    }

    private var chatJob: Job? = null

    // ---------------------------------------------------------------- 多端同步
    //
    // 同步是可选能力：<home>/sync/config.json 不存在或 enabled=false 时完全不启动，
    // 演示/临时 TRELLIS_HOME 不会误传数据。协议、冲突策略见 docs/multi-device-sync.md。
    // 这一版只同步知识库笔记与计划文档（文件域）；plan.db 快照与日志/记录域在后面接。

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private var syncJob: Job? = null
    private var syncService: TrellisSyncService? = null

    /** 当前同步配置；设置页展示，配置对话框写回。 */
    var syncConfig by mutableStateOf(SyncConfig())
        private set

    /** 最近一次同步结果；没同步过为 null。 */
    var syncReport by mutableStateOf<SyncReport?>(null)
        private set

    /** 同步错误（给人看的一句话）；成功时清空。 */
    var syncError by mutableStateOf<String?>(null)
        private set

    var syncRunning by mutableStateOf(false)
        private set

    /** 本轮同步进行到哪个数据域；同步结束后清空。角落进度条读它显示阶段。 */
    internal var syncProgress by mutableStateOf<SyncProgress?>(null)
        private set

    /** 最近一次同步是否由用户手动触发（结束不清空，角落提示据此区分手动卡片/自动细条）。 */
    internal var syncManual by mutableStateOf(false)
        private set

    /** 多端同步拉到远端改动时自增，供活动/知识库页等刷新数据。 */
    internal var syncRevision by mutableStateOf(0)
        private set

    // ---------------------------------------------------------------- 账号
    //
    // 本地只缓存 UserPublic + 会话 token（<home>/account.json），不存密码；服务端才是
    // 用户库的权威。HTTP 同步必须带登录后的 Bearer token，服务端据此把数据分到
    // <root>/users/<userId>/ 下。

    private lateinit var accountStore: AccountStore

    var account by mutableStateOf<LocalAccount?>(null)
        private set

    /**
     * 重新读 <home>/sync/config.json 并重启定时同步。
     *
     * 配置无效（未开启 / 目录为空）时只停掉任务，不报错——这是默认状态。
     * 启动/保存配置/关掉开关都走这里，保证「配置是唯一的开关」。
     */
    fun restartSync() {
        syncJob?.cancel()
        syncJob = null
        syncService = null
        syncConfig = SyncConfigStore.load(home)
        syncReport = null
        syncError = null
        if (!syncConfig.isValid()) {
            syncRunning = false
            return
        }
        val currentAccount = account
        if (syncConfig.transport == SyncConfig.TRANSPORT_HTTP) {
            if (currentAccount == null) {
                syncRunning = false
                return
            }
            if (currentAccount.expiresAt > 0 && currentAccount.expiresAt <= System.currentTimeMillis()) {
                syncError = "登录已过期，请在「账号」里重新登录"
                return
            }
            if (currentAccount.serverUrl.trimEnd('/') != syncConfig.baseUrl.trimEnd('/')) {
                syncError = "账号服务器与同步地址不一致：先登录这个地址，或改同步地址"
                return
            }
        }
        val service = runCatching {
            TrellisSyncService(
                home = home,
                config = syncConfig,
                platform = if (HostPlatform.isDesktop) "desktop" else "android",
                bearerToken = currentAccount?.token,
                checkIns = checkIns.syncDomain,
                extraDomains = buildAppSyncDomains(home, syncConfig.domains),
            )
        }.getOrElse { error ->
            syncError = "同步没启动：${error.message ?: error::class.simpleName}"
            return
        }
        syncService = service
        syncJob = syncScope.launch {
            while (true) {
                // 自动同步只在应用处于焦点（前台且拥有窗口焦点）时进行；
                // 失焦期间跳过，回到焦点时 onWindowFocused() 会立即补一次。
                if (windowFocused) syncNow()
                delay(60_000)
            }
        }
    }

    /** 立即同步一次；没配置/正在同步时直接返回。 */
    suspend fun syncNow(manual: Boolean = false): SyncReport? = syncMutex.withLock {
        val service = syncService ?: return@withLock null
        syncManual = manual
        syncRunning = true
        syncProgress = null
        try {
            val report = service.sync { progress -> syncProgress = progress }
            syncReport = report
            syncError = if (report.ok) null else report.summary()
            if (report.pulled > 0 || report.conflicts > 0) {
                refreshAfterSync()
                syncRevision++
            }
            if (report.pulled + report.pushed + report.conflicts > 0) tick++
            report
        } catch (t: Throwable) {
            syncError = "同步失败：" + (t.message ?: t::class.simpleName)
            appendAppLog("同步失败：${t.message ?: t::class.simpleName}")
            null
        } finally {
            syncRunning = false
            syncProgress = null
        }
    }

    /**
     * 手动兜底：忘掉本机同步账本后立刻同步一次。
     *
     * 本地内容全部重新当作待上传；和远端不同的对象先把远端版本保留为冲突副本，
     * 再以本地版本为准推送，不会静默丢掉另一台设备的改动。
     */
    suspend fun resetSyncBaselinesAndResync(): String {
        if (syncService == null) return syncError ?: "同步还没开启"
        runCatching { SyncStore(home).resetBaselines() }
            .onFailure { return "重置同步记录失败：${it.message ?: it::class.simpleName}" }
        val report = syncNow(manual = true) ?: return syncError ?: "同步没启动"
        return if (report.ok) "已重置并重新同步：${report.summary()}" else "重置后同步失败：${report.summary()}"
    }

    /** 同步拉到远端改动后，把各业务模块的内存视图重新读一遍。 */
    private suspend fun refreshAfterSync() {
        if (planTreeEnabled) runCatching { refreshTreePlans() }
        runCatching { refresh() }
        if (::studyPrefsStore.isInitialized) {
            runCatching { studyPrefsStore.load() }.getOrNull()?.let { studyPrefs = it }
        }
        if (::stewardStore.isInitialized) {
            runCatching { stewardStore.settings() }.getOrNull()?.let { stewardSettings = it }
        }
        if (attemptStore != null) {
            runCatching { attemptStore?.load() }.getOrNull()?.let { practiceAttempts = it }
        }
        runCatching { planColorCatalog.reload() }
        val taxonomyStore = activityTaxonomyStore
        val store = activityStore
        val settings = activitySettingsCache
        if (taxonomyStore != null && store != null && settings != null) {
            runCatching { taxonomyStore.load() }.getOrNull()?.let { taxonomy ->
                activityTaxonomy = taxonomy
                activityAggregator = ActivityAggregator(store, settings, taxonomy)
            }
        }
    }

    /**
     * 保存同步配置并立即重启任务。返回给人看的一句话（设置页展示）。
     *
     * 远端是「本地/挂载目录」（FolderTransport）；WebDAV/自建服务接上后这里只增加字段，
     * 不改变调用方。
     */
    fun applySyncConfig(
        enabled: Boolean,
        transport: String = SyncConfig.TRANSPORT_FOLDER,
        remotePath: String = "",
        baseUrl: String = "",
        token: String = "",
        includeCheckIns: Boolean = SyncConfig.DOMAIN_CHECK_INS in syncConfig.domains,
        includePlans: Boolean = SyncConfig.DOMAIN_PLANS in syncConfig.domains,
        includeActivity: Boolean = SyncConfig.DOMAIN_ACTIVITY in syncConfig.domains,
        includeConcepts: Boolean = SyncConfig.DOMAIN_CONCEPTS in syncConfig.domains,
        includePrefs: Boolean = SyncConfig.DOMAIN_PREFS in syncConfig.domains,
        includePractice: Boolean = SyncConfig.DOMAIN_PRACTICE in syncConfig.domains,
    ): String {
        val domains = buildSet {
            add(SyncConfig.DOMAIN_NOTES)
            add(SyncConfig.DOMAIN_PLAN_DOCS)
            if (includePlans) add(SyncConfig.DOMAIN_PLANS)
            if (includeActivity) add(SyncConfig.DOMAIN_ACTIVITY)
            if (includeConcepts) add(SyncConfig.DOMAIN_CONCEPTS)
            if (includePrefs) add(SyncConfig.DOMAIN_PREFS)
            if (includePractice) add(SyncConfig.DOMAIN_PRACTICE)
            if (includeCheckIns) add(SyncConfig.DOMAIN_CHECK_INS)
        }
        val config = SyncConfig(
            domains = domains,
            enabled = enabled,
            transport = transport,
            remotePath = remotePath.trim(),
            baseUrl = baseUrl.trim(),
            token = token.trim(),
        )
        if (enabled && !config.isValid()) {
            return if (transport == SyncConfig.TRANSPORT_HTTP) "HTTP 地址不能为空" else "同步目录不能为空"
        }
        runCatching { SyncConfigStore.save(home, config) }
            .onFailure { return "同步配置没写成：${it.message ?: it::class.simpleName}" }
        restartSync()
        val target = if (config.transport == SyncConfig.TRANSPORT_HTTP) config.baseUrl else config.remotePath
        return if (config.isValid()) "已开启同步：$target" else "已关闭同步"
    }

    // ---------------------------------------------------------------- 账号操作

    /**
     * 用当前登录账号一键开启 HTTP 同步：地址和网关口令都从本地账号缓存里取，
     * 不需要用户再去「多端同步」里手填一遍。保存后立刻跑一轮并返回结果。
     */
    suspend fun enableSyncWithAccount(): String {
        val acc = account ?: return "先登录账号"
        val current = syncConfig
        val config = current.copy(
            enabled = true,
            transport = SyncConfig.TRANSPORT_HTTP,
            baseUrl = acc.serverUrl.trim().trimEnd('/'),
            token = acc.gatewayToken.ifBlank { current.token },
            domains = current.domains.ifEmpty { SyncConfig.DEFAULT_DOMAINS },
        )
        if (!config.isValid()) return "账号里没有服务器地址，先重新登录"
        runCatching { SyncConfigStore.save(home, config) }
            .onFailure { return "同步配置没写成：${it.message ?: it::class.simpleName}" }
        restartSync()
        val report = syncNow(manual = true)
        return when {
            report != null -> "已开启同步：${report.summary()}"
            syncError != null -> "已开启，但首轮失败：$syncError"
            else -> "已开启同步，稍后自动跑"
        }
    }

    /** 连通性诊断：账号是否有效、远端有没有 head、设备注册数，帮用户判断 0 是正常还是地址/协议不对。 */
    suspend fun probeSyncConnection(): String {
        val acc = account ?: return "未登录账号"
        val config = syncConfig
        if (config.transport != SyncConfig.TRANSPORT_HTTP || config.baseUrl.isBlank()) {
            return "还没配置 HTTP 同步；先点「用此账号开启同步」"
        }
        return try {
            val client = HttpUserClient(config.baseUrl, config.token)
            val me = client.me(acc.token)
            val transport = HttpSyncTransport(
                baseUrl = config.baseUrl,
                token = config.token,
                bearerToken = acc.token,
            )
            val heads = transport.list("heads/")
            val notes = transport.list("heads/notes/")
            val devices = transport.list("devices/")
            val localNotes = File(File(home, "knowledge"), "notes")
                .walkTopDown().count { it.isFile && it.extension == "md" }
            val localDocs = File(File(home, "knowledge"), "plan-docs")
                .walkTopDown().count { it.isFile && it.extension == "md" }
            "连接正常：${me.username}（${me.id}）；本地 notes=$localNotes，plan-docs=$localDocs；" +
                "远端 heads=${heads.size}，notes heads=${notes.size}，devices=${devices.size}"
        } catch (t: Throwable) {
            "连接失败：${t.message ?: t::class.simpleName}"
        }
    }

    private fun deviceLabel(): String = if (HostPlatform.isDesktop) "desktop" else "android"

    /** 登录账号；成功后会缓存本地账号并重启同步。返回给人看的一句话。 */
    suspend fun loginAccount(
        serverUrl: String,
        gatewayToken: String,
        username: String,
        password: String,
    ): String {
        val url = serverUrl.trim().trimEnd('/')
        if (url.isBlank()) return "服务器地址不能为空"
        if (username.isBlank() || password.isBlank()) return "用户名和密码都要填"
        return try {
            val session = HttpUserClient(url, gatewayToken.trim()).login(
                username = username.trim(),
                password = password,
                deviceName = deviceLabel(),
            )
            acceptAccount(url, gatewayToken.trim(), session)
            "已登录：${session.user.displayName}"
        } catch (e: UserApiException) {
            e.message
        } catch (t: Throwable) {
            "登录失败：${t.message ?: t::class.simpleName}"
        }
    }

    /** 注册账号；第一个用户由服务端设为管理员，之后通常需要邀请码。 */
    suspend fun registerAccount(
        serverUrl: String,
        gatewayToken: String,
        username: String,
        password: String,
        displayName: String,
        inviteCode: String,
    ): String {
        val url = serverUrl.trim().trimEnd('/')
        if (url.isBlank()) return "服务器地址不能为空"
        return try {
            val session = HttpUserClient(url, gatewayToken.trim()).register(
                username = username.trim(),
                password = password,
                displayName = displayName.trim(),
                inviteCode = inviteCode.trim(),
                deviceName = deviceLabel(),
            )
            acceptAccount(url, gatewayToken.trim(), session)
            "已注册并登录：${session.user.displayName}"
        } catch (e: UserApiException) {
            e.message
        } catch (t: Throwable) {
            "注册失败：${t.message ?: t::class.simpleName}"
        }
    }

    suspend fun logoutAccount(): String {
        val current = account ?: return "现在没有登录"
        runCatching { HttpUserClient(current.serverUrl, current.gatewayToken).logout(current.token) }
        accountStore.clear()
        account = null
        restartSync()
        return "已退出登录"
    }

    /** 启动时用本地 token 校验一次；401 自动清掉本地账号，避免一直拿失效 token 去同步。 */
    private suspend fun refreshAccountSession() {
        val current = account ?: return
        if (current.expiresAt > 0 && current.expiresAt <= System.currentTimeMillis()) {
            accountStore.clear()
            account = null
            restartSync()
            return
        }
        runCatching { HttpUserClient(current.serverUrl, current.gatewayToken).me(current.token) }
            .onSuccess { user ->
                val updated = current.copy(
                    username = user.username,
                    displayName = user.displayName,
                    role = user.role,
                    savedAt = System.currentTimeMillis(),
                )
                runCatching { accountStore.save(updated) }
                account = updated
            }
            .onFailure { error ->
                if (error is UserApiException && error.status == 401) {
                    accountStore.clear()
                    account = null
                    restartSync()
                }
            }
    }

    private fun acceptAccount(serverUrl: String, gatewayToken: String, session: LoginSession) {
        val local = LocalAccount(
            serverUrl = serverUrl,
            gatewayToken = gatewayToken,
            userId = session.user.id,
            username = session.user.username,
            displayName = session.user.displayName,
            role = session.user.role,
            token = session.token,
            expiresAt = session.expiresAt,
            savedAt = System.currentTimeMillis(),
        )
        accountStore.save(local)
        account = local
        restartSync()
    }

    /**
     * 一次排队中的「完成事件」自主检查。
     *
     * 完成节点后立刻判定；真正开跑要等这一轮收尾（chatBusy 落回 false），
     * 否则流式回答和工具循环会互相踩。排队只保留最近一次：连着勾完两个阶段时，
     * 用户想看的是「现在」的完整现状，不是逐条补播。
     */
    private var pendingAutonomy: PendingAutonomy? = null
    /** 早间重排的内存去重（checkpoints 会被其它写入盖掉，不能只靠它）。 */
    private var lastMorningRearrangeDay: String? = null
    /** 早间重排建议已发出，等用户下一条消息确认；确认轮临时给写权限。 */
    private var awaitingMorningConfirmation: Boolean = false

    /** 正在跑的自主检查属于哪个计划；普通对话轮为 null。 */
    private var autonomyPlanId: String? = null
    private var autonomyPlanTitle: String = ""
    private var autonomyRested: Boolean = false

    /** 从界面发起一轮对话：job 挂在 runtime 上，切页不会把它掐断。 */
    fun ask(request: String) {
        if (chatBusy) return
        lastRoundWasRetry = false
        chatJob = chatScope.launch {
            // 有流程在等确认时先判一句「这是不是同意」：多花一次是/否小调用，换自然语言的确定性。
            confirmPlanAdvanceIfNeeded(request)
            sendChat(request)
        }
    }

    /** 用户主动喊停。停掉的那一轮会留一行「已停止」，不会假装跑完了。 */
    fun stopChat() {
        chatJob?.cancel()
    }

    /** 复制结论到系统剪贴板；返回有没有东西可复制。
     *
     * 剪贴板能力在 [HostPlatform] 里（桌面 AWT / 手机 ClipboardManager），
     * 那个 expect 契约没有返回值、也不在本轮改动范围里，所以这里只能做到：
     * - 空内容不假装复制成功，返回 false 让界面照实说；
     * - 非空内容调用后返回 true（平台层面写入失败无法感知，见 E-31 的「UI 兜底」说明）。
     */
    fun copyToClipboard(text: String): Boolean {
        if (text.isBlank()) return false
        HostPlatform.copyToClipboard(text)
        return true
    }

    /**
     * 流式回显时该给人看哪一段。
     *
     * 工具循环里模型的原始输出是协议 JSON（`{"tool":…}` / `{"done":…}` / 围栏里的
     * json 块），那不是「它说了什么」，是「它在想什么」。协议一出现就截断回显，
     * 等这一轮结束由 ManagerAgent 剥壳后的答复覆盖——用户不该盯着 500 行 JSON。
     */
    private fun visibleReply(raw: String): String {
        val markers = listOf("{\"tool\"", "{\"done\"", "{\"cannotDo\"", "```json", "```")
        var cut = -1
        for (marker in markers) {
            val index = raw.indexOf(marker)
            if (index >= 0 && (cut < 0 || index < cut)) cut = index
        }
        // 模型有时走它自己那套标记语言调工具（见 DeepSeekMarkup）：整块都别显示。
        val markup = DeepSeekMarkup.indexOf(raw)
        if (markup >= 0 && (cut < 0 || markup < cut)) cut = markup
        return if (cut < 0) raw else raw.substring(0, cut).trimEnd()
    }

    /**
     * 带进对话页的草稿。
     *
     * 插件页点「让 AI 改」时先把这句话放这儿再切页 —— 用户落地就能顺着说完，
     * 不用自己回忆插件 id。对话页取走即清空。
     */
    var pendingChatPrompt by mutableStateOf<String?>(null)
        private set

    /**
     * 这一轮里模型要求用户拍板的一次提问：问题 + 选项。
     *
     * 只在**模型主动要问**时出现（它调 `ask_choices`），不是运行时替它猜下一步。
     * 以前这里是运行时按「查过资源但没落待办」自动塞三个按钮，看着聪明，其实越界：
     * 要不要动待办是用户的选择，不是运行时的推断。
     *
     * 问答卡渲染在这一轮回复里（见 `ChatScreen.AskCard`），只活一轮、不落盘：
     * 答完就清空，会话记录里不留问卷。
     */
    var chatAsk by mutableStateOf<ChatAsk?>(null)
        private set

    /**
     * 最近一轮是不是「重试」出来的（E-07 审查 P1）。
     *
     * 重试轮用 `echoUser = false` 跑，落盘后没有新的 User 行；如果 UI 只按「轮里有用户行」
     * 判断能不能再重试，重试再失败一次就永远没有重试按钮了。所以由运行时记住这个身份。
     */
    var lastRoundWasRetry by mutableStateOf(false)
        private set

    /**
     * 当前提问卡挂在哪个 [ChatLine] 上（E-24：问题和选项随该行落盘）。
     *
     * 点选项时只知道文本，不知道是哪一行；有了这个锚点才能把那一行标成
     * [AskState.Answered]，重启后不会又把答过的卡弹出来。null = 当前没有可答的卡。
     */
    private var chatAskLineId: Long? = null

    /**
     * 后台轮（自主检查 / 早间重排）临时使用的会话缓冲（E-19）。
     *
     * 以前后台轮为了「能跑一轮」直接调用 [openChat]：用户正在看别的会话时，
     * 界面会被切到管家会话，而且切过去就不回来了。现在后台轮**只往目标会话追加存储行**：
     * 这一轮读写的是 [backgroundLines]（内存里的目标会话副本），
     * `currentChatId` / `currentTab` / 可见的 [chat] 一概不动；结束时把新行追加进存储。
     */
    private var backgroundSessionId: String? = null
    private var backgroundLines: MutableList<ChatLine>? = null
    private var backgroundBaseSize: Int = 0
    /** 后台轮自己摆的提问卡：不能塞进可见的 [chatAsk]，那是用户当前会话的状态。 */
    private var backgroundAsk: ChatAsk? = null

    /** 这一轮的写入目标：普通轮是可见的 [chat]；后台轮是目标会话的副本。 */
    private val turnChat: MutableList<ChatLine>
        get() = backgroundLines ?: chat

    private val turnIsBackground: Boolean get() = backgroundLines != null

    /**
     * 上一轮是不是用 `ask_choices` 停下来问过用户。
     *
     * 插件流程要求「先给设计、用户点头后再实装」；deploy 新插件时靠这个值判断
     * 用户到底有没有被问过（见 PluginTools 的 designConfirmedByUser）。
     */
    private var askedChoicesLastRound: Boolean = false

    /** 模型提了个问题：问题和 2–5 个选项一起挂到这一轮的回复下面，等用户点。 */
    fun offerChoices(question: String, options: List<String>) {
        val clean = options.map { it.trim() }.filter { it.isNotEmpty() }.take(6)
        if (clean.isEmpty()) return
        val ask = ChatAsk(
            question = question.trim().ifBlank { "选一个" },
            options = clean.map { ChatChoice(it, it) },
        )
        // E-19：后台轮摆的卡属于它写入的那段会话，不能污染用户当前会话的 [chatAsk]。
        if (turnIsBackground) backgroundAsk = ask else chatAsk = ask
        askedChoicesLastRound = true
    }

    /** 点了某个选项：问题卡收起，把选项里的原话当成用户发的，接着跑下一轮。 */
    fun applyChoice(choice: ChatChoice) {
        // 这一轮还在跑（工具循环没结束）时先别接：`ask()` 有 chatBusy 门闩会直接返回，
        // 提问卡却已经清空 —— 等于把这一问白丢了。卡本身也要等收尾后才显示可点。
        if (chatBusy) return
        // 计划工作流的「开始下一步」是宿主摆的按钮：点它就记下一次性凭据，
        // 工具只有拿到凭据才允许推进（模型自己调的 advance 过不去）。
        markPlanAdvanceConsent(choice.text)
        // E-24：把这一行标成「已回答」并把原话记下，重启后不再把它当未答的卡。
        answerOpenAsk(choice.text)
        chatAsk = null
        chatAskLineId = null
        ask(choice.text)
    }

    /** 当前会话里最后一张未答的卡标成已答（E-24）；写入在下一轮落盘时一并完成。 */
    private fun answerOpenAsk(answerText: String) {
        // 优先按锚点找（R2 审查 P1）：管家会话里可能同时存在两张 Open 卡，
        // 「答哪一行」必须和用户看到的卡一致，不能永远标最后一张。
        val index = pickOpenAskIndex(chat, chatAskLineId)
        if (index < 0) return
        chat[index] = chat[index].copy(askState = AskState.Answered, askAnswer = answerText)
        // 立刻落盘：这一轮如果中途被杀，「已答」状态不能丢（否则重启又弹出答过的卡）。
        persistChat()
    }

    /**
     * 用户没答这一问、直接去说别的了（E-24）：旧卡标成过期。
     *
     * 只对**当前会话**做：别的会话里未答的卡留在盘上，切回去还能答。
     * 不这样做的话，重启后一张早已被跳过的问题会重新变成「还有一问没答」。
     */
    private fun expireOpenAsk() {
        val index = pickOpenAskIndex(chat, chatAskLineId)
        if (index >= 0) {
            chat[index] = chat[index].copy(askState = AskState.Expired)
            // 和「已回答」同理：用户已经去说别的了，过期状态不该因为中途退出而回滚。
            persistChat()
        }
        chatAsk = null
        chatAskLineId = null
    }

    /** 从别的页面把一句话带进对话：切页 + 预填草稿。 */
    fun askInChat(text: String) {
        pendingChatPrompt = text
        currentTab = TAB_CHAT
    }

    /** 对话页取走草稿后清空，免得下次进对话页又被填一遍。 */
    fun takePendingChatPrompt() {
        pendingChatPrompt = null
    }

    /** 开一段新对话：清空当前视图，但不删旧记录（旧的那段已经在盘上了）。 */
    fun newChat() {
        if (chatBusy) return
        currentChatId = null
        chat.clear()
        chatHistory.clear()
        chatCheckpoint = ""
        // 提问属于上一轮对话：换会话后还留着，点一下会当成新会话的提问发出去。
        chatAsk = null
        chatAskLineId = null
        // 行 id 是**整个进程**单调递增的：会话之间、重启前后都不能撞，
        // 否则界面按 id 做 key、按 id 找行（采纳建议）都会指错行。
    }

    /** 打开一段历史会话；也把最近 20 条正式发言接回模型上下文。 */
    fun openChat(id: String) {
        if (chatBusy) return
        val session = chatStore.read(id) ?: return
        currentChatId = session.id
        chat.clear()
        chat += session.lines
        chatAsk = null
        chatAskLineId = null
        // E-24：这张卡没答过、后面也没有新的用户发言 → 还原成「还有一问没答」。
        // 答过的/过期的不会回到这里（状态已经在落盘的那一行上），所以重启后不会又弹出来。
        val pendingAsk = session.lines.lastOrNull { it.ask != null && it.askState == AskState.Open }
        if (pendingAsk != null &&
            session.lines.none { line -> line.id > pendingAsk.id && line.role == ChatRole.User }
        ) {
            chatAsk = pendingAsk.ask
            chatAskLineId = pendingAsk.id
        }
        // 历史会话里的流程清单可能停在旧状态（流程被取消、计划被删）：打开时对齐一次。
        reconcileWorkflowChecklists()
        // 只升不降：从任意一段历史会话切过来，新行都不能复用别的会话已有的 id。
        nextChatLineId = maxOf(nextChatLineId, (session.lines.maxOfOrNull { it.id } ?: 0L) + 1)
        chatHistory.clear()
        chatCheckpoint = session.checkpoint
        chatHistory += historyFromSession(session)
        // 打开即已读：用户人就在这段里，红点不该还留着。
        markChatRead(session.id)
    }

    /**
     * 会话里该喂回模型的正式发言（L1→L2 分层的原文层）。
     *
     * 只按 token 预算取尾部（不是固定 20 条）：短会话多带几轮，长会话别把窗口撑爆。
     * 截断点落在轮边界上，最后一轮永远保留；更早的事实已经在 checkpoint 里。
     * 打开历史会话（[openChat]）与后台轮（[runBackgroundTurn]）共用这一份口径。
     */
    private fun historyFromSession(session: ChatSession): List<LlmMessage> {
        val restored = session.lines
            .filter { it.role == ChatRole.User || it.role == ChatRole.Assistant }
            // E-04：旧会话里可能留着自动回合的内部指令 User 行（【代排】/【周计划】）。
            // 它可读、也留在记录里，但**不该再喂回模型**——那会让模型以为用户说过这句。
            .filterNot { it.role == ChatRole.User && isInternalTurnPrompt(it.text) }
            .map { line ->
                LlmMessage(
                    if (line.role == ChatRole.User) LlmRole.User else LlmRole.Assistant,
                    line.text,
                )
            }
        return tailWithin(restored, ContextBudget.HISTORY_TOKENS)
    }

    fun deleteChat(id: String) {
        if (chatBusy) return
        chatStore.delete(id)
        // 旁挂的自定义名跟着会话一起清，避免 id 复用后冒出旧名字。
        runCatching { ChatTitleStore(home).set(id, null) }
        loadChatSessions()
        if (currentChatId == id) newChat()
    }

    private fun loadChatSessions() {
        if (!::chatStore.isInitialized) return
        chatSessions.clear()
        chatSessions += chatStore.list()
        // 启动时把计数器顶到所有会话的最大 id 之上（以前只按当前会话算，
        // 重启后给管家追加消息会撞上历史行 id）。
        val maxLineId = chatSessions.maxOfOrNull { session ->
            session.lines.maxOfOrNull { it.id } ?: 0L
        } ?: 0L
        nextChatLineId = maxOf(nextChatLineId, maxLineId + 1)
    }

    /** 打开/正在看这段会话：清掉未读并落盘（只改这一段，不重排列表）。 */
    /** 用户此刻真的在看这段会话（对话页 + 该会话 + 窗口聚焦）：UI 用它决定要不要清未读。 */
    fun isChatVisible(sessionId: String): Boolean = isViewingChat(sessionId)

    fun markChatRead(id: String) {
        val index = chatSessions.indexOfFirst { it.id == id }
        if (index < 0 || !chatSessions[index].unread) return
        val session = chatSessions[index].copy(unread = false)
        chatSessions[index] = session
        chatStore.save(session)
    }

    /**
     * 主窗口重新获得焦点：管家检查一次「晨间 / 晚间仪式」是否该说话了。
     *
     * 触发是**状态事件**不是一次性定时器：应用启动、从别的窗口切回来都会走这里；
     * 是否真的发由管家的 checkpoints 决定（同一个应用内日期最多一次）。
     * 这一点继承自被删掉的「计划检查」：主动消息只在用户回到应用时出现，
     * 不装独立闹钟、不自动扣模型。
     */
    fun onWindowFocused() {
        windowFocused = true
        refreshTimerFromClock()
        triggerStewardCheck()
        // 回到前台顺手拉一次多端同步；同步服务没配置时为 null，直接跳过。
        syncService?.let { syncScope.launch { syncNow() } }
    }

    fun onWindowLostFocus() {
        windowFocused = false
        // 用户刚离开：如果挂着一份「只挪动」的建议，这是自动采纳最合适的时机。
        if (::stewardRuntime.isInitialized && ::chatStore.isInitialized) {
            chatScope.launch {
                runCatching { autoAdoptStewardProposalIfAllowed() }
                    .onFailure { appendAppLog("自动采纳失败：$it") }
            }
        }
    }

    /** 回到应用时检查一次：该发就发，不该发由 checkpoint 决定。 */
    private fun triggerStewardCheck() {
        if (!::stewardRuntime.isInitialized) return
        chatScope.launch { runStewardCheck() }
    }

    /** 每分钟 tick：应用一直开着的时候，晚间仪式不用等用户切窗口。 */
    private fun startStewardTicker() {
        if (stewardJob?.isActive == true) return
        stewardJob = chatScope.launch {
            while (true) {
                delay(60_000)
                runStewardCheck()
            }
        }
    }

    /**
     * 计划 ↔ 会话绑定：建计划时如果人在某个普通会话里，就把这个会话记成它的「周计划会话」。
     *
     * 管家会话不绑定 —— 管家是代跑的人，不能既是执行者又是计划的长期上下文。
     */
    internal fun bindPlanSession(planId: String) {
        if (planId.isBlank()) return
        val sessionId = currentChatId ?: return
        val kind = chatSessions.firstOrNull { it.id == sessionId }?.kind ?: SessionKind.Manager
        if (kind == SessionKind.Steward) return
        runCatching { planSessionStore.bind(planId, sessionId) }
            .onFailure { appendAppLog("计划会话绑定失败：$it") }
    }

    /**
     * 在指定会话里跑一轮「排本周」：工具、提示词与普通对话完全一样，只是没有用户敲的那一句。
     *
     * 返回这一轮有没有成功；失败不抛（ticker 里调它，抛出去只会把管家循环带停）。
     */
    private suspend fun runWeeklyPlanRound(
        sessionId: String,
        planId: String,
        planTitle: String,
        asSteward: Boolean,
    ): Boolean {
        if (chatBusy) return false
        val config = LlmConfigLoader.load(home) ?: return false
        val llm = llmOverride ?: HttpLlmClient(config)
        val researchGateway: ResearchGateway? =
            if (llmOverride == null && config.apiKey.isNotBlank()) {
                webResearchLog = { message -> appendAppLog(message) }
                createWebResearch(config)
            } else {
                null
            }
        selectPlan(planId)
        val rig = buildChatRig(llm, researchGateway)
        // 把 planId 写进提示词：宿主不能替模型记住「这一轮排的是哪份计划」，
        // 而 plan_week 不传 planId 时会落到计划页选中项上（这里刚 selectPlan(planId)），
        // 显式写出来更稳——否则旧计划（已完成、status 仍是 active）可能被排到。
        val request = if (asSteward) {
            "【代排】计划「$planTitle」（planId=$planId）这一周开始了。请用 plan_week(planId=\"$planId\") 排本周：先读计划文档和上周完成情况，" +
                "排完用一句话说明本周重点。"
        } else {
            "【周计划】计划「$planTitle」（planId=$planId）这一周开始了。请用 plan_week(planId=\"$planId\") 排本周：先读计划文档和上周完成情况，" +
                "排完用一句话说明本周重点。"
        }
        val router = if (asSteward) {
            val base = buildString {
                append(StewardPrompt.systemPrompt())
                append("\n\n")
                append(ToolAgent.catalogueOf(rig.allTools))
                if (rig.promptGuidance.isNotBlank()) {
                    append("\n\n")
                    append(rig.promptGuidance)
                }
            }
            ManagerRouter(prompt = ManagerPrompt(base = base), tools = rig.allTools)
        } else {
            ManagerRouter(rig.catalog, rig.allTools, rig.promptGuidance)
        }
        rig.pluginTools.beginRound()
        val agent = ManagerAgent(
            llm = llm,
            router = router,
            maxSteps = null,
            beforeFinishing = { message -> rig.pluginTools.reviewAfterRound(message) },
        )
        val result = runCatching {
            agent.respond(
                state = managerState(),
                request = request,
                history = emptyList(),
                onDelta = {},
                onLog = {},
            )
        }.getOrElse { error ->
            appendAppLog("周计划回合失败（$planTitle）：$error")
            return false
        }
        val now = clock.nowMs()
        // E-04：这一轮没有用户在场，`request` 是宿主写给模型的内部指令（【代排】/【周计划】…）。
        // 它**不能**作为 User 行落进会话：会被渲染成用户气泡、抢走会话标题、还会让历史里
        // 多出一段「用户说过的话」。只追加管家/助手的输出与界标，和主动消息一样可读。
        // 旧会话里已经存在的这类 User 行保持原样（读得出来，不迁移、不删）。
        appendSessionLines(
            sessionId,
            listOf(
                ChatLine(
                    id = nextChatLineId++,
                    role = ChatRole.Assistant,
                    // E-20：失败时也把模型/工具给的说明留在会话里 —— 失败块从这里取真原因；
                    // 完全没有输出才给一句可行动的话，别把「没有输出」当成「排好了」。
                    text = result.text.ifBlank {
                        if (result.ok) "（这一轮没有输出）"
                        else "（本周没排成：模型没有产出说明；可以稍后到计划页手动排，或在对话里让它重试）"
                    },
                    atMs = now,
                ),
                ChatLine(
                    id = nextChatLineId++,
                    role = ChatRole.Status,
                    // E-20：「本周没排成」用 Failed 界标，界面渲染失败色 + 失败块，
                    // 不再像以前那样跟着 Ok 一起显示「完成」。
                    text = if (result.ok) "—— 本周已排" else "—— 本周没排成",
                    atMs = now,
                    turnState = if (result.ok) TurnState.Ok else TurnState.Failed,
                ),
            ),
        )
        if (result.ok) refresh()
        return result.ok
    }

    /**
     * 用户此刻是不是真在看这段会话（E-19/E-12）。
     *
     * 「在对话页」不够：`currentChatId` 可能还停在管家会话，但人早在计划页了；
     * 窗口失焦也不该算看着 —— 后台轮的消息应该留未读，回来才发现。
     */
    private fun isViewingChat(sessionId: String): Boolean =
        currentTab == TAB_CHAT && currentChatId == sessionId && windowFocused

    /** 把某段会话标未读（只改这一段，避免整页重排）。 */
    private fun markChatUnread(sessionId: String) {
        val index = chatSessions.indexOfFirst { it.id == sessionId }
        if (index < 0 || chatSessions[index].unread) return
        val session = chatSessions[index].copy(unread = true)
        chatSessions[index] = session
        chatStore.save(session)
    }

    /** 往某个会话追几行；那个会话正开着就顺手刷新界面。 */
    private fun appendSessionLines(sessionId: String, lines: List<ChatLine>, markUnread: Boolean = true) {
        if (lines.isEmpty()) return
        if (currentChatId == sessionId) {
            chat.addAll(lines)
            persistChat()
            // 会话开着但人不在对话页/窗口没焦点：仍然算没看过，回来要给红点。
            if (markUnread && !isViewingChat(sessionId)) markChatUnread(sessionId)
            return
        }
        val stored = runCatching { chatStore.read(sessionId) }.getOrNull() ?: return
        runCatching {
            chatStore.save(
                stored.copy(
                    lines = stored.lines + lines,
                    updatedAt = clock.nowMs(),
                    unread = stored.unread || markUnread,
                ),
            )
            loadChatSessions()
        }.onFailure { appendAppLog("写周计划会话失败：$it") }
    }

    /**
     * 该跑「每周自动排周计划」的时候跑一次。
     *
     * 触发点是管家 ticker（60s）与窗口回到前台（都会走 [runStewardCheck]）。规则见
     * [shouldRunWeeklyPlan]：默认开、同一周只跑一次、周日 18:00 后或周一。
     * 每条计划优先进它自己的会话；没绑定/会话没了就由管家代跑并注明「代排」。
     */
    internal suspend fun maybeRunWeeklyPlanWeek() {
        if (planTreeEnabled) return
        if (!::planSessionStore.isInitialized || !::stewardStore.isInitialized || !::clock.isInitialized) return
        if (chatBusy) return
        val settings = stewardSettings
        val today = clock.today()
        val zoned = java.time.Instant.ofEpochMilli(clock.nowMs()).atZone(clock.zone)
        val checkpoints = stewardStore.checkpoints()
        if (!shouldRunWeeklyPlan(settings.weeklyPlan, today, zoned.hour, checkpoints.weeklyPlanWeek)) return
        val service = learningPlan() ?: return
        val plans = runCatching { service.plans() }.getOrElse { return }
        // 已完成的计划不再自动排周：拓展只能是新开一份计划，不往学完的计划里塞新周。
        plans.filter { it.status != "ended" && !planIsComplete(service, it.id) }.forEach { plan ->
            val bound = runCatching { planSessionStore.sessionFor(plan.id) }.getOrNull()
            val usable = bound != null && chatSessions.any { it.id == bound }
            if (usable) {
                runWeeklyPlanRound(bound!!, plan.id, plan.title, asSteward = false)
            } else if (::stewardRuntime.isInitialized) {
                runWeeklyPlanRound(StewardRuntime.STEWARD_SESSION_ID, plan.id, plan.title, asSteward = true)
            }
        }
        // 后台排完这一周，计划页要立刻看到：以前用户回到计划页还是旧的条目数，
        // 得退出重进（或等下一次刷新）才出现，现场测试当成「没排」。
        refreshPlan()
        tick++
        runCatching { stewardStore.saveCheckpoints(checkpoints.copy(weeklyPlanWeek = isoWeekOf(today))) }
            .onFailure { appendAppLog("记录周计划日期失败：$it") }
    }

    private suspend fun runStewardCheck() {
        runCatching { stewardRuntime.check() }
            .onSuccess { result ->
                if (result != StewardRunResult.Nothing) appendAppLog("管家：$result")
                // 仪式可能刚追加了一条建议；应用不在前台时顺手看看能不能自动采纳。
                if (result != StewardRunResult.Nothing && result != StewardRunResult.Busy) {
                    runCatching { autoAdoptStewardProposalIfAllowed() }
                        .onFailure { appendAppLog("自动采纳失败：$it") }
                }
                // 周日 18:00 后 / 周一：给每条计划排本周（在它自己的会话里，没绑定就管家代跑）。
                runCatching { maybeRunWeeklyPlanWeek() }
                    .onFailure { appendAppLog("自动排周计划失败：$it") }
                // 每天早上第一次打开应用：有逾期就让管家先重新算一遍今天的安排。
                runCatching { maybeRunMorningRearrange() }
                    .onFailure { appendAppLog("早间自动重排失败：$it") }
            }
            .onFailure { appendAppLog("管家仪式失败：$it") }
    }

    /**
     * 开发者调试：立刻触发一次晨间 / 晚间仪式，不看时间、不管今天发过没有。
     *
     * 只在 `TRELLIS_DEV=1` 的设置页「时间调试」卡片里出现。强制触发不写 checkpoints
     * （同一天可以反复点），但消息、记忆、摘要、建议卡和系统通知都走真实链路；
     * 发完自动切到管家会话，省得再去侧栏找。
     */
    internal fun debugStewardRitual(morning: Boolean) {
        if (!::stewardRuntime.isInitialized) return
        chatScope.launch {
            val ritual = if (morning) StewardRitual.Morning else StewardRitual.Evening
            val result = runCatching { stewardRuntime.forceRun(ritual) }
                .onFailure { appendAppLog("管家调试失败：$it") }
                .getOrNull() ?: StewardRunResult.Nothing
            appendAppLog("管家调试：$ritual → $result")
            if (result != StewardRunResult.Nothing && result != StewardRunResult.Busy) {
                ensureStewardSession()
                openChat(StewardRuntime.STEWARD_SESSION_ID)
                currentTab = TAB_CHAT
            }
        }
    }

    /**
     * 把管家的主动消息写进那段常驻会话。
     *
     * 会话正忙（用户在对话里、模型正在回）时返回 false：这次不消耗 checkpoint，
     * 一分钟后再试 —— 不能在用户说话说到一半时往上面插一条系统发言。
     */
    private fun appendStewardLine(
        sessionId: String,
        text: String,
        proposal: StewardProposal? = null,
        practice: PracticeProposal? = null,
    ): Boolean {
        if (chatBusy) return false
        val now = clock.nowMs()
        val existing = chatStore.read(sessionId) ?: ChatSession(
            id = sessionId,
            title = StewardRuntime.STEWARD_TITLE,
            createdAt = now,
            updatedAt = now,
            lines = emptyList(),
            kind = SessionKind.Steward,
        )
        val line = ChatLine(
            nextChatLineId++,
            ChatRole.Assistant,
            text,
            now,
            proposal = proposal,
            practiceProposal = practice,
        )
        // E-12：只有「真在看这段会话」（对话页 + 这段会话 + 窗口有焦点）才算已读。
        // 以前只比 currentChatId —— 人在计划页时管家消息会被当成已读、也不弹通知。
        val viewing = isViewingChat(sessionId)
        chatStore.save(
            existing.copy(
                title = StewardRuntime.STEWARD_TITLE,
                updatedAt = now,
                lines = existing.lines + line,
                kind = SessionKind.Steward,
                unread = !viewing,
            ),
        )
        if (currentChatId == sessionId) chat += line
        loadChatSessions()
        return true
    }

    /**
     * 执行一条建议里的指定改动：逐条走计划后端命令，成功失败分别记录（不整批回滚）。
     *
     * 建议是模板生成的、改动是明确的，直接调命令比再跑一轮模型便宜也更可预测。
     * [onlyIndexes] 非空时只执行这些下标（E-22 的「重试失败项」）。
     */
    private fun executeChanges(
        service: LearningPlanService,
        planId: String,
        changes: List<StewardChange>,
        onlyIndexes: List<Int>? = null,
    ): ProposalAdoptionResult {
        val picked = if (onlyIndexes == null) {
            changes.withIndex().toList()
        } else {
            onlyIndexes.mapNotNull { index -> changes.getOrNull(index)?.let { IndexedValue(index, it) } }
        }
        var moved = 0
        var placed = 0
        val failures = mutableListOf<String>()
        val failedIndexes = mutableListOf<Int>()
        val undoTokens = mutableListOf<String>()
        picked.forEach { (index, change) ->
            val result = when (change) {
                is StewardChange.Move -> service.moveOccurrence(
                    planAdjustCommand(planId),
                    change.occurrenceId,
                    change.day,
                    "管家建议",
                )
                is StewardChange.Place -> service.placeUnit(
                    planAdjustCommand(planId),
                    planId,
                    isoWeekOf(java.time.LocalDate.parse(change.day)),
                    change.unitId,
                    change.day,
                )
            }
            if (result.ok) {
                if (change is StewardChange.Move) moved++ else placed++
                // 后端给了撤销 token 就留着：E-22 的「撤销」靠它逐条回退。
                result.undo?.token?.takeIf { it.isNotBlank() }?.let { undoTokens += it }
            } else {
                failedIndexes += index
                // 原因用后端的人话错误（不贴异常/堆栈）；没有就照实说这一条没成。
                failures += change.title + "：" + (result.error?.message ?: "没有说明原因")
            }
        }
        return ProposalAdoptionResult(
            planId = planId,
            moved = moved,
            placed = placed,
            failures = failures,
            failedIndexes = failedIndexes,
            undoTokens = undoTokens,
        )
    }

    /** E-22：执行整条建议（供手动采纳与自动采纳共用）。 */
    private fun executeProposal(
        service: LearningPlanService,
        planId: String,
        proposal: StewardProposal,
    ): ProposalAdoptionResult = executeChanges(service, planId, proposal.changes)

    /**
     * 采纳一条管家建议：逐条走计划后端已有命令。
     *
     * 不让模型来执行：建议是模板生成的、改动是明确的，直接调命令比再跑一轮模型
     * 便宜也更可预测；失败条数照实说，成功的不会因为旁边失败而回滚。
     */
    internal suspend fun adoptStewardProposal(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = chat[index]
        val proposal = line.proposal ?: return
        if (line.proposalState != ProposalState.Open) return
        val service = learningPlan() ?: return
        val planId = planFocusId ?: service.activePlanId() ?: return
        val stats = executeProposal(service, planId, proposal)
        // E-03：以前只写一条从不渲染的 Status 行，卡片上只剩「已采纳」，
        // 「挪了几条、几条没成」永远看不到。现在写成可见的系统回执行
        // （ChatRole.Receipt，界面渲染成低调一条 + 「去计划页看」）。
        //
        // 一条都没动成时不标「已采纳」也不记账：卡片还该让用户再点一次。
        if (stats.succeeded == 0) {
            val failure = stats.summary("管家建议没执行成功：")
            addChatLine(ChatRole.Receipt, failure + "可以再试一次。", receiptPlanLink = true)
            persistChat()
            appendAppLog(failure)
            return
        }
        // E-22：把结构化结果一起记在这条建议行上 —— 部分失败时卡片能分「成功 N 条 / 失败 M 条」，
        // 并给出「重试失败项 / 撤销这次采纳」；不再只有一个 Adopted 布尔态。
        chat[index] = line.copy(proposalState = ProposalState.Adopted, proposalAdoption = stats)
        clearAdjustingProposal(lineId)
        val summary = stats.summary("已采纳管家建议：")
        addChatLine(ChatRole.Receipt, summary, receiptPlanLink = true)
        refreshPlan()
        runCatching { stewardRuntime.rememberProposalDecision(clock.today(), adopted = true, summary = summary) }
        persistChat()
        appendAppLog(summary)
    }

    /** E-22：只重试上次没成功的那几条（部分失败后卡片上的「重试失败项」）。 */
    internal suspend fun retryFailedProposalAdoption(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = chat[index]
        val proposal = line.proposal ?: return
        val previous = line.proposalAdoption ?: return
        val retryIndexes = previous.failedIndexes
        if (retryIndexes.isEmpty()) return
        val service = learningPlan() ?: return
        // 优先用采纳时记下的计划：用户可能已经切到别的计划，planFocusId 会指向错的（审查 P2）。
        val planId = previous.planId ?: planFocusId ?: service.activePlanId() ?: return
        val result = executeChanges(service, planId, proposal.changes, onlyIndexes = retryIndexes)
        // 合并：旧的成功数 + 这次的成功；失败只看这次重试剩下的；撤销 token 累加。
        val merged = ProposalAdoptionResult(
            planId = result.planId ?: previous.planId,
            moved = previous.moved + result.moved,
            placed = previous.placed + result.placed,
            failures = result.failures,
            failedIndexes = result.failedIndexes,
            undoTokens = previous.undoTokens + result.undoTokens,
        )
        chat[index] = line.copy(proposalAdoption = merged)
        val summary = if (merged.complete) {
            "重试管家建议：上次没成的 " + retryIndexes.size + " 条这次都补上了。"
        } else {
            merged.summary("重试管家建议：")
        }
        addChatLine(ChatRole.Receipt, summary, receiptPlanLink = true)
        refreshPlan()
        persistChat()
        appendAppLog(summary)
    }

    /** E-22：撤销这次采纳已经成功的那几条（按后端逐个 undo token 回退）。 */
    internal suspend fun undoProposalAdoption(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = chat[index]
        val adoption = line.proposalAdoption ?: return
        if (adoption.undoTokens.isEmpty()) {
            addChatLine(ChatRole.Receipt, "这条建议没有可撤销的记录（可能已经撤销过，或撤销窗口已过）。", receiptPlanLink = true)
            persistChat()
            return
        }
        val service = learningPlan() ?: return
        val planId = adoption.planId ?: planFocusId ?: service.activePlanId() ?: return
        var undone = 0
        var failed = 0
        val remaining = mutableListOf<String>()
        adoption.undoTokens.forEach { token ->
            val result = service.undoLast(planAdjustCommand(planId), token)
            if (result.ok) undone++ else {
                failed++
                remaining += result.error?.message ?: "撤销窗口可能已经过了"
            }
        }
        val summary = when {
            failed == 0 -> "已撤销这次采纳的 " + undone + " 处改动。"
            undone == 0 -> "这次采纳没能撤销：" + remaining.first()
            else -> "撤销了 " + undone + " 处，还有 " + failed + " 处撤不回来（" + remaining.first() + "）。"
        }
        chat[index] = if (failed == 0) {
            // 全部撤回来了：建议回到「未采纳」，用户可以重新点采纳（可能换了计划状态）。
            line.copy(proposalState = ProposalState.Open, proposalAdoption = null)
        } else {
            line.copy(proposalAdoption = adoption.copy(undoTokens = emptyList()))
        }
        addChatLine(ChatRole.Receipt, summary, receiptPlanLink = true)
        refreshPlan()
        persistChat()
        appendAppLog(summary)
    }

    /**
     * 自动采纳：应用不在前台 + 开关打开（可选每日上限）时，自动执行管家建议。
     *
     * 用户把重排权限放开后，挪动逾期和补排欠账都会自动做（`autoAdoptDailyLimit = 0` 不限条数）。
     *
     * 不碰界面态：只改落盘的管家会话（建议行标 Adopted + 追加一条状态行）、写记忆、
     * 刷新计划页。用户回来翻管家会话就能看到「它替你挪了什么」。
     */
    internal suspend fun autoAdoptStewardProposalIfAllowed(): String? {
        if (!::stewardStore.isInitialized || !::chatStore.isInitialized) return null
        val today = clock.today()
        val checkpoints = runCatching { stewardStore.checkpoints() }.getOrNull() ?: return null
        val adoptedToday = if (checkpoints.autoAdoptDay == today.toString()) checkpoints.autoAdoptCount else 0
        if (!autoAdoptAllowed(stewardSettings, windowFocused, adoptedToday)) return null
        val session = runCatching { chatStore.read(StewardRuntime.STEWARD_SESSION_ID) }.getOrNull() ?: return null
        val line = session.lines.lastOrNull { it.proposal != null && it.proposalState == ProposalState.Open }
            ?: return null
        val proposal = line.proposal ?: return null
        if (!proposal.isAutoAdoptable()) return null
        val service = learningPlan() ?: return null
        val planId = planFocusId ?: service.activePlanId() ?: return null
        val stats = executeProposal(service, planId, proposal)
        if (stats.succeeded == 0) {
            // 一条都没动成：别把建议标成「已采纳」，用户回来还该看到它。
            appendAppLog("自动采纳失败：" + stats.summary(""))
            return null
        }
        val summary = stats.summary("自动采纳管家建议：")
        val stamp = clock.nowMs()
        val statusText = summary + "（应用不在前台，已自动重排）"
        // 和手动采纳走同一条可见路径：系统回执行，用户回来翻管家会话就能看到动了什么。
        // E-22：自动采纳也记结构化结果，部分失败时卡片同样能分条说、能重试。
        val updatedLines = session.lines.map { item ->
            if (item.id == line.id) {
                item.copy(proposalState = ProposalState.Adopted, proposalAdoption = stats)
            } else {
                item
            }
        } + ChatLine(
            id = nextChatLineId++,
            role = ChatRole.Receipt,
            text = statusText,
            atMs = stamp,
            // 自动采纳动的是计划，回执才该给「去计划页看」；练习失败等回执没有这个入口。
            receiptPlanLink = true,
        )
        // E-12：自动采纳算后台写入 —— 用户没真在看这段会话时留未读红点。
        val sessionUnread = session.unread || !isViewingChat(session.id)
        runCatching { chatStore.save(session.copy(lines = updatedLines, updatedAt = stamp, unread = sessionUnread)) }
        if (currentChatId == StewardRuntime.STEWARD_SESSION_ID) {
            chat.clear()
            chat.addAll(updatedLines)
        }
        loadChatSessions()
        stewardStore.saveCheckpoints(
            checkpoints.copy(autoAdoptDay = today.toString(), autoAdoptCount = adoptedToday + 1),
        )
        runCatching { stewardRuntime.rememberProposalDecision(today, adopted = true, summary = summary) }
        refreshPlan()
        appendAppLog(summary)
        return summary
    }

    /** 界面按钮点「一键采纳」：采纳要在协程里跑（落盘 + 刷新计划）。 */
    internal fun launchAdoptStewardProposal(lineId: Long) {
        chatScope.launch { adoptStewardProposal(lineId) }
    }

    /** E-22：卡片上的「重试失败项」/「撤销这次采纳」也走协程（会写计划库并落盘）。 */
    internal fun launchRetryProposalAdoption(lineId: Long) {
        chatScope.launch { retryFailedProposalAdoption(lineId) }
    }

    internal fun launchUndoProposalAdoption(lineId: Long) {
        chatScope.launch { undoProposalAdoption(lineId) }
    }

    /** 「先这样」：计划不动，只记下这次没采纳 —— 下次别老推同一条。 */
    internal fun dismissStewardProposal(lineId: Long) {
        val index = chat.indexOfFirst { it.id == lineId }
        if (index < 0) return
        val line = chat[index]
        val proposal = line.proposal ?: return
        if (line.proposalState != ProposalState.Open) return
        chat[index] = line.copy(proposalState = ProposalState.Dismissed)
        clearAdjustingProposal(lineId)
        runCatching {
            stewardRuntime.rememberProposalDecision(clock.today(), adopted = false, summary = proposal.title)
        }
        persistChat()
    }

    /**
     * 「调整一下」：把协商的话带进输入框，用户补完后半句再发。
     *
     * E-25：以前草稿只有一句「这条建议我想调整一下：」，没有建议标题，发出去模型也
     * 不知道在说哪张卡（尤其会话里前后有好几条建议时）。现在把建议标题一起带上，
     * 并把这张卡标成「调整中」—— 不再允许重复点「调整一下 / 一键采纳」。
     */
    internal fun negotiateStewardProposal(lineId: Long) {
        val line = chat.firstOrNull { it.id == lineId } ?: return
        val proposal = line.proposal ?: return
        if (line.proposalState != ProposalState.Open) return
        if (lineId in adjustingProposalLineIds) return
        adjustingProposalLineIds = adjustingProposalLineIds + lineId
        askInChat("我想调整这条建议：「" + proposal.title + "」——")
    }

    /** 确保「管家」那段常驻会话存在：可以删，但下次启动会再建一个空壳。 */
    internal fun ensureStewardSession() {
        if (!::chatStore.isInitialized) return
        if (chatStore.read(StewardRuntime.STEWARD_SESSION_ID) != null) return
        val now = clock.nowMs()
        chatStore.save(
            ChatSession(
                id = StewardRuntime.STEWARD_SESSION_ID,
                title = StewardRuntime.STEWARD_TITLE,
                createdAt = now,
                updatedAt = now,
                lines = emptyList(),
                kind = SessionKind.Steward,
            ),
        )
        loadChatSessions()
    }

    /** 管家的端口实现：计划事实、会话写入、模型润色、系统通知。 */
    private fun stewardPorts(): StewardPorts = object : StewardPorts {
        override suspend fun planFacts(today: LocalDate): StewardPlanFacts? {
            val service = learningPlan() ?: return null
            val planId = planFocusId ?: service.activePlanId() ?: return null
            val overdue = service.overdue(planId, today.toString())
            val day = service.today(planId, today.toString())
            return StewardPlanFacts(
                planTitle = planTitle,
                plannedToday = day.occurrences.size,
                doneToday = day.completed.size,
                todayMinutes = day.occurrences.sumOf { it.minutes },
                overdueThisWeek = overdue.thisWeek.groupingBy { it.day }.eachCount(),
                backlogCount = overdue.backlog.size,
                remainingMinutesInWeek = overdue.remainingMinutes,
            )
        }

        override suspend fun appendProactive(sessionId: String, text: String, proposal: StewardProposal?): Boolean =
            appendStewardLine(sessionId, text, proposal)

        override suspend fun proposal(today: LocalDate): StewardProposal? {
            val service = learningPlan() ?: return null
            val planId = planFocusId ?: service.activePlanId() ?: return null
            val overdue = service.overdue(planId, today.toString())
            val weekEnd = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY))
            return StewardProposals.build(
                today = today,
                weekEnd = weekEnd,
                overdue = overdue.thisWeek.map { StewardOverdueItem(it.occurrenceId, it.title, it.day) },
                backlog = overdue.backlog.map { StewardBacklogItem(it.unitId, it.title) },
                id = "prop-" + clock.nowMs(),
            )
        }

        override suspend fun polish(messages: List<LlmMessage>): String? {
            val config = LlmConfigLoader.load(home) ?: return null
            return runCatching {
                withTimeoutOrNull(8_000) {
                    (llmOverride ?: HttpLlmClient(config)).complete(messages)
                }
            }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
        }

        override fun notify(title: String, body: String) {
            // 管家招呼落在会话里，点通知就该落在会话上。
            notifyWithTarget(title, body, NotifyTarget.Chat)
        }

        override fun appFocused(): Boolean = windowFocused
    }

    /**
     * 把当前这一段落盘。
     *
     * 每轮结束（含停止、出错）都存：用户宁可看到半截记录，也不愿意「刚才那几句没了」。
     * 标题取第一句用户发言 —— 事后找会话时，人认的是「我当时问的那句话」。
     */
    private fun persistChat() {
        if (!::chatStore.isInitialized || chat.isEmpty()) return
        val now = clock.nowMs()
        val id = currentChatId ?: ("chat-" + now)
        currentChatId = id
        val existing = chatStore.read(id)
        // 管家会话是常驻线程：标题固定，不跟着用户回的那句话改。
        // E-04：自动回合（【代排】/【周计划】）以后不再写 User 行；旧会话里若还留着这类行，
        // 也不让它变成标题 —— 标题应该是人真正说过的话。
        val title = existing?.title?.takeIf { it.isNotBlank() && it != "新对话" }
            ?: chat.firstOrNull { it.role == ChatRole.User && !isInternalTurnPrompt(it.text) }
                ?.text?.trim()?.take(24)?.takeIf { it.isNotBlank() } ?: "新对话"
        chatStore.save(
            ChatSession(
                id = id,
                title = title,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                lines = chat.toList(),
                kind = existing?.kind ?: SessionKind.Manager,
                checkpoint = chatCheckpoint,
            ),
        )
        loadChatSessions()
    }

    // ---- 一轮的撤销与差异 ----
    //
    // E-02 的教训：以前「看差异/撤销」都是拿**该轮开始前的快照**和**当下的宿主状态**实时求差。
    // 用户在接下来几轮里自己换了主题、拖了布局，就会被算进旧那一轮；点撤销会把用户后来的
    // 改动一起回滚。现在改成：
    //   · 轮开始只记起点快照；
    //   · 轮结束时（runTurn 的 finally）把终态快照与该轮**真正变化的键**固化下来；
    //   · 「看差异」只读固化结果，「撤销」只回滚这些键、且要求当前值仍等于该轮终态。
    // 固化的键存在内存里（重启即失效），不需要落盘。

    private data class RoundRecord(
        val before: HostSnapshot,
        val after: HostSnapshot,
        val changes: List<HostChange>,
    )

    /** 还没结束的轮：只有起点快照；结束后换成 [RoundRecord]。 */
    private val roundStarts = mutableMapOf<Long, HostSnapshot>()
    private val roundRecords = mutableMapOf<Long, RoundRecord>()
    private val roundOrder = mutableListOf<Long>()
    private val undoneRounds = mutableSetOf<Long>()
    /** 撤销记录只留最近 12 轮：被挤掉的轮次记在这里，界面才能把「淘汰」和「重启」分开说。 */
    private val evictedRounds = mutableSetOf<Long>()

    /**
     * 这一轮现在能不能安全撤销：有固化记录、没撤过、记录里有可撤销的键，
     * 并且这些键的当前值仍等于该轮终态。
     *
     * 界面用它决定要不要显示「撤销」；不能安全撤销时不再把按钮画成「可撤销」。
     */
    fun hasRoundActions(key: Long): Boolean {
        if (key in undoneRounds) return false
        val record = roundRecords[key] ?: return false
        val undoable = record.changes.filter { it.undoable }
        return undoable.isNotEmpty() && changesStillMatch(undoable, snapshotHost())
    }

    fun roundIsUndone(key: Long): Boolean = key in undoneRounds

    /**
     * 不能撤销时给界面一句人话（能撤销/无需提示返回 null）。
     *
     * 和 [hasRoundActions] 分开：按钮显不显示看前者，解释了「为什么不能」看这里。
     */
    internal fun roundUndoHint(key: Long): String? {
        if (key in undoneRounds) return null
        val record = roundRecords[key] ?: return roundUndoMissingHint(key in evictedRounds)
        val undoable = record.changes.filter { it.undoable }
        if (undoable.isEmpty()) {
            return if (record.changes.isEmpty()) null else "这一轮只动了插件，界面改动不在撤销范围里"
        }
        if (!changesStillMatch(undoable, snapshotHost())) {
            return "这一轮之后你又改过界面，不能安全撤销"
        }
        return null
    }

    private fun snapshotHost(): HostSnapshot = HostSnapshot(
        cardLayout = cardLayout.toMap(),
        uiPrefs = uiPrefs,
        pluginCardStyles = pluginCardStyles.toMap(),
        pluginIds = kernel.plugins().map { it.manifest.id.value }.toSet(),
    )

    /** 一轮开始：只记起点快照，差异等这一轮结束再固化。 */
    private fun rememberRound(key: Long) {
        roundStarts[key] = snapshotHost()
        roundRecords.remove(key)
        undoneRounds.remove(key)
        evictedRounds.remove(key)
        roundOrder.remove(key)
        roundOrder += key
        while (roundOrder.size > 12) {
            val dropped = roundOrder.removeAt(0)
            roundStarts.remove(dropped)
            roundRecords.remove(dropped)
            undoneRounds.remove(dropped)
            // 记下来：这一轮不是「重启丢了」，而是被 12 轮窗口挤掉了 —— 提示要分开说。
            evictedRounds += dropped
        }
    }

    /**
     * 一轮结束：固化终态快照与该轮真正变化的键。
     *
     * 同一轮里改了又改回去的键，起点/终态相同，不算改动 —— 这正是「只记该轮实际变化的键」。
     */
    private fun finalizeRound(key: Long) {
        val before = roundStarts.remove(key) ?: return
        val after = snapshotHost()
        roundRecords[key] = RoundRecord(
            before = before,
            after = after,
            changes = diffHostSnapshots(before, after),
        )
    }

    /**
     * 这一轮到底动了什么。
     *
     * 轮已结束就返回**固化结果**（之后用户再怎么改界面也不会污染它）；
     * 轮还在跑时临时对比起点和当前，只作过程展示用。
     */
    fun diffForRound(key: Long): List<String> {
        roundRecords[key]?.let { record -> return record.changes.map { it.text } }
        val before = roundStarts[key] ?: return emptyList()
        return diffHostSnapshots(before, snapshotHost()).map { it.text }
    }

    /**
     * 撤销这一轮对宿主状态的改动；插件装删只说明、不假装回滚。
     *
     * 只回滚该轮记录过的键，且要求这些键的当前值仍等于该轮终态 —— 否则说明用户之后
     * 又自己改过界面，撤销会把他的改动一起带走，这时宁可拒绝也不动手。
     */
    fun undoRound(key: Long): String {
        val record = roundRecords[key] ?: return roundUndoMissingHint(key in evictedRounds)
        if (key in undoneRounds) return "这一轮已经撤销过了"
        val undoable = record.changes.filter { it.undoable }
        if (undoable.isEmpty()) return "这一轮没有可撤销的界面改动（只动过插件）"
        if (!changesStillMatch(undoable, snapshotHost())) {
            return "这一轮之后你又改过界面，不能安全撤销"
        }
        val target = undoHostChanges(record.changes, snapshotHost())
        // 只写回记录过的键；没记录的键（用户后来的改动）原样保留。
        cardLayout = target.cardLayout
        layoutStore.save(cardLayout)
        uiPrefs = target.uiPrefs
        uiPrefsStore.save(uiPrefs)
        pluginCardStyles = target.pluginCardStyles
        pluginStyleStore.save(pluginCardStyles)
        undoneRounds += key
        tick += 1
        val pluginChanged = record.changes.any { it is HostChange.PluginsChange }
        return if (pluginChanged) {
            "已撤销界面与偏好的改动；插件的安装/删除不在这条撤销里，需要手动处理"
        } else {
            "已撤销这一轮对界面与偏好的改动"
        }
    }

    /**
     * 往对话流里追加一行。
     *
     * [turnState] 只对 [ChatRole.Status] 有意义：**谁写的谁记状态**，界面读枚举，
     * 不再事后从中文句子里猜「这一轮失败没有」。
     */
    private fun addChatLine(
        role: ChatRole,
        text: String = "",
        turnState: TurnState = TurnState.None,
        receiptPlanLink: Boolean = false,
    ): ChatLine {
        val line = ChatLine(
            id = nextChatLineId++,
            role = role,
            text = text,
            atMs = System.currentTimeMillis(),
            turnState = turnState,
            receiptPlanLink = receiptPlanLink,
        )
        // E-19：后台轮写的是目标会话的副本，不碰用户正在看的 [chat]。
        turnChat += line
        return line
    }

    /**
     * 后台轮结束：把这一轮新增的行追加进目标会话的存储（E-19）。
     *
     * 只追加，不写回整段：后台轮读的是开始时的副本，若这段时间里用户/管家
     * 又往同一段会话写了东西，整段覆盖会把那些行吞掉。未读由 [appendSessionLines]
     * 按「用户是否真在看」决定。
     */
    private fun persistBackgroundTurn() {
        val sessionId = backgroundSessionId ?: return
        val lines = backgroundLines ?: return
        if (lines.size <= backgroundBaseSize) return
        val appended = lines.subList(backgroundBaseSize, lines.size).toList()
        // 记下已写到哪：runTurn 的 finally 与本方法各调一次也不会重复追加。
        backgroundBaseSize = lines.size
        appendSessionLines(sessionId, appended, markUnread = !isViewingChat(sessionId))
    }

    /**
     * 在指定会话里跑一轮**后台轮**（E-19）：自主检查 / 早间重排用。
     *
     * 和 [openChat] 的区别是**不切会话**：用户可能正看着另一段对话，
     * 后台轮不该把界面抢走、更不该把 `currentChatId` 留在管家会话上。
     * 这里临时把会话上下文（行、模型历史、检查点）换成目标会话的副本，
     * 跑完把新增行追加进存储，再把用户原来的上下文原样恢复。
     *
     * 复习：[runTurn] 的 `hidden=true` 本来就不写用户气泡、不写「本轮完成」界标。
     */
    private suspend fun runBackgroundTurn(
        sessionId: String,
        request: String,
        autonomy: Boolean,
        morningRearrange: Boolean = false,
    ): TurnOutcome {
        if (!::chatStore.isInitialized || chatBusy) return TurnOutcome(false, "")
        ensureStewardSession()
        val existing = runCatching { chatStore.read(sessionId) }.getOrNull()
            ?: return TurnOutcome(false, "")
        // 备份用户当前的会话上下文：这一轮结束后一个字段都不能变。
        val savedHistory = chatHistory.toList()
        val savedCheckpoint = chatCheckpoint
        val savedAskedFlag = askedChoicesLastRound
        val savedAsk = chatAsk
        val savedAskLineId = chatAskLineId
        backgroundSessionId = sessionId
        backgroundLines = existing.lines.toMutableList()
        backgroundBaseSize = existing.lines.size
        backgroundAsk = null
        chatAsk = null
        chatHistory.clear()
        chatHistory += historyFromSession(existing)
        chatCheckpoint = existing.checkpoint
        try {
            return runTurn(request, hidden = true, autonomy = autonomy, morningRearrange = morningRearrange)
        } finally {
            // 后台轮自己摆出的卡（E-24）：先记下来，行已经落盘。
            val producedAsk = backgroundAsk
            val producedAskLineId = backgroundLines?.lastOrNull { it.ask != null }?.id
            persistBackgroundTurn()
            backgroundSessionId = null
            backgroundLines = null
            backgroundBaseSize = 0
            backgroundAsk = null
            chatHistory.clear()
            chatHistory += savedHistory
            chatCheckpoint = savedCheckpoint
            askedChoicesLastRound = savedAskedFlag
            // 用户此刻若正看着这段会话，后台轮摆的卡应当当场可答（和普通轮一致）；
            // 不在看就别动当前会话的提问状态 —— 用户切回来时 openChat 会从落盘行还原。
            if (savedAsk == null && producedAsk != null && isViewingChat(sessionId)) {
                chatAsk = producedAsk
                chatAskLineId = producedAskLineId
            } else {
                chatAsk = savedAsk
                chatAskLineId = savedAskLineId
            }
            loadChatSessions()
        }
    }

    /**
     * agent 交来一份计划：开清单，插在「用户那句话」下面。
     *
     * 为什么插在那儿而不是追加到末尾：清单要回答的是「你打算怎么干」，
     * 它得在应答之前出现；追加到流末尾会变成「干完了才说计划」。
     * 本轮已经有清单时按新步骤覆盖，已打勾的步骤按内容保留勾选状态。
     */
    fun beginPlan(steps: List<String>): String {
        require(steps.isNotEmpty())
        val previous = activePlanId?.let { id -> chat.firstOrNull { it.id == id }?.plan }.orEmpty()
        val now = System.currentTimeMillis()
        val plan = restartablePlan(
            plan = steps.map { item -> PlanStep(item) },
            previous = previous,
            now = now,
        )
        return writePlan(plan, now)
    }

    /** 清单里一行的「计划内容」：标题、会改动什么、能不能撤销、依赖哪几步。 */
    data class PlanStepSpec(
        val title: String,
        val impact: String = "",
        val undoable: Boolean = false,
        val dependsOn: List<Int> = emptyList(),
    )

    /** 和 [beginPlan] 一样，但允许模型给每步带上「会改动什么 / 依赖哪一步」。 */
    /** 和 [beginPlan] 一样，但允许模型给每步带上「会改动什么 / 依赖哪一步」。 */
    fun beginPlanSpecs(specs: List<PlanStepSpec>): String {
        require(specs.isNotEmpty())
        val previous = activePlanId?.let { id -> chat.firstOrNull { it.id == id }?.plan }.orEmpty()
        val now = System.currentTimeMillis()
        val plan = restartablePlan(
            plan = specs.map { spec ->
                PlanStep(
                    text = spec.title,
                    impact = spec.impact,
                    undoable = spec.undoable,
                    dependsOn = spec.dependsOn.filter { it >= 0 }.distinct(),
                )
            },
            previous = previous,
            now = now,
        )
        return writePlan(plan, now)
    }

    /**
     * 重新摆清单时把已完成的步骤按内容认回来（连耗时一起），
     * 然后把第一个待办亮成「进行中」—— 清单刚摆好，第一步就是它此刻要干的事。
     */
    private fun restartablePlan(
        plan: List<PlanStep>,
        previous: List<PlanStep>,
        now: Long,
    ): List<PlanStep> {
        val doneByText = previous.filter { it.state == PlanStepState.Done }.associateBy { it.text }
        val kept = plan.map { step ->
            val done = doneByText[step.text]
            if (done != null) done else step
        }
        val firstPending = kept.indexOfFirst { it.state == PlanStepState.Pending }
        if (firstPending < 0) return kept
        return kept.mapIndexed { index, step ->
            if (index == firstPending) {
                step.copy(state = PlanStepState.Running, startedMs = now)
            } else {
                step
            }
        }
    }

    /** 把清单写进本轮那一行（没有就新插一条，紧跟用户那句话）。 */
    private fun writePlan(plan: List<PlanStep>, now: Long): String {
        val existing = activePlanId?.let { id -> chat.indexOfFirst { it.id == id } } ?: -1
        if (existing >= 0 && activePlanId != null) {
            chat[existing] = chat[existing].copy(plan = plan, planFinishedMs = 0L)
        } else {
            val line = ChatLine(
                id = nextChatLineId++,
                role = ChatRole.Plan,
                text = "",
                atMs = now,
                plan = plan,
                planStartedMs = now,
            )
            val userAt = chat.indexOfLast { it.role == ChatRole.User }
            val insertAt = if (userAt >= 0) userAt + 1 else chat.size
            chat.add(insertAt, line)
            activePlanId = line.id
        }
        persistChat()
        return "记下了 " + plan.size + " 步：第一步「" + plan.first().text + "」"
    }

    /** 把清单第 [index] 步标成完成/失败。越界返回一句人话，不抛异常。 */
    fun finishPlanStep(index: Int, ok: Boolean, note: String = ""): String {
        val id = activePlanId ?: return "这一轮还没有清单，先调 set_plan"
        val at = chat.indexOfFirst { it.id == id }
        if (at < 0) return "清单已经不在了（可能开了一轮新对话）"
        val line = chat[at]
        // 流程清单不接受模型勾选：它的状态来自 job_step，模型一勾就会把真状态盖掉。
        if (line.workflowJobId.isNotBlank()) {
            return "这段清单由计划流程自己维护，不能用 step_done 勾；等用户点「" +
                PlanWorkflow.ADVANCE_LABEL + "」或调 plan_workflow。"
        }
        val plan = line.plan
        if (index !in plan.indices) {
            return "清单里没有第 " + (index + 1) + " 步（共 " + plan.size + " 步，index 从 0 开始）"
        }
        val step = plan[index]
        if (step.state == PlanStepState.Done || step.state == PlanStepState.Failed || step.state == PlanStepState.Skipped) {
            return "第 " + (index + 1) + " 步已经记过了"
        }
        val now = System.currentTimeMillis()
        val updated = plan.toMutableList()
        updated[index] = step.copy(
            state = if (ok) PlanStepState.Done else PlanStepState.Failed,
            note = note,
            ms = if (step.startedMs > 0L) now - step.startedMs else 0L,
        )
        // 失败会连坐：依赖它的待办步骤根本不会跑，直接标跳过，别让人一直等。
        // 跳过也要继续往下传：B 依赖 A、C 依赖 B，A 失败时 B、C 都得标掉。
        var changed = true
        while (changed) {
            changed = false
            val blocked = updated.withIndex()
                .filter { it.value.state == PlanStepState.Failed || it.value.state == PlanStepState.Skipped }
                .map { it.index }
                .toSet()
            for (i in updated.indices) {
                val candidate = updated[i]
                if (candidate.state == PlanStepState.Pending &&
                    candidate.dependsOn.any { it in blocked }
                ) {
                    updated[i] = candidate.copy(state = PlanStepState.Skipped)
                    changed = true
                }
            }
        }
        // 勾掉当前步后，把下一步亮起来：界面不用再猜「现在进行到哪儿」。
        val nextPending = updated.indexOfFirst { it.state == PlanStepState.Pending }
        if (nextPending >= 0) {
            updated[nextPending] = updated[nextPending].copy(
                state = PlanStepState.Running,
                startedMs = now,
            )
        }
        val settled = updated.count {
            it.state == PlanStepState.Done || it.state == PlanStepState.Failed || it.state == PlanStepState.Skipped
        }
        val finishedMs = if (settled == updated.size) now else 0L
        chat[at] = line.copy(plan = updated, planFinishedMs = finishedMs)
        persistChat()
        return (if (ok) "第 " + (index + 1) + " 步完成" else "第 " + (index + 1) + " 步没做成") +
            "（" + settled + "/" + updated.size + "）"
    }

    /**
     * 计划工作流每段的状态同步到右侧清单（宿主负责，不靠模型想起来调 step_done）。
     *
     * 用户定的规则是「清单必须显示等待确认」：这一段跑完、等用户点头时，
     * 清单上这一行要停在 [PlanStepState.Awaiting]，而不是悄悄变成「已完成」。
     */
    private fun planWorkflowChecklist(jobId: String) {
        val store = if (::planWorkflowStore.isInitialized) planWorkflowStore else return
        val job = runCatching { store.load(jobId) }.getOrNull()
        if (job == null) {
            // 流程记录没了（库被换过/清理过）：把清单收尾成「已失效」，别让它永远挂着等待确认。
            val at = chat.indexOfFirst { it.workflowJobId == jobId }
            if (at >= 0) {
                val now = System.currentTimeMillis()
                chat[at] = chat[at].copy(
                    plan = chat[at].plan.map { step ->
                        step.copy(state = PlanStepState.Skipped, note = "流程已失效")
                    },
                    planFinishedMs = now,
                )
                persistChat()
            }
            return
        }
        // 流程已经不在等确认（跑完了 / 被取消）：推进凭据作废，补摆逻辑也别再拿旧卡片出来。
        if (job.state != "awaiting_user" && planAdvanceGate?.first == jobId) {
            planAdvanceGate = null
            planAdvanceConsented = null
        }
        val steps = job.steps
        if (steps.isEmpty()) return
        val now = System.currentTimeMillis()
        // 清单状态**完全由 job_step 推导**（映射见 workflowChecklistSteps），
        // 不看 activePlanId、不靠模型调 step_done：跨轮、跨重启、换会话都不会和流程真状态脱节。
        val plan = workflowChecklistSteps(
            jobState = job.state,
            phases = steps.map { step -> WorkflowPhaseSnapshot(step.step, step.state, step.error) },
        ).map { step ->
            PlanStep(
                text = step.text,
                state = step.state,
                note = step.note,
                impact = step.impact,
                startedMs = if (step.state == PlanStepState.Running || step.state == PlanStepState.Awaiting) now else 0L,
            )
        }
        val settled = workflowChecklistSettled(job.state)
        val existing = chat.indexOfFirst { it.workflowJobId == jobId }
        if (existing >= 0) {
            chat[existing] = chat[existing].copy(
                plan = plan,
                planFinishedMs = if (settled) now else 0L,
            )
        } else {
            val line = ChatLine(
                id = nextChatLineId++,
                role = ChatRole.Plan,
                text = "",
                atMs = now,
                plan = plan,
                planStartedMs = now,
                planFinishedMs = if (settled) now else 0L,
                workflowJobId = jobId,
            )
            val userAt = chat.indexOfLast { it.role == ChatRole.User }
            chat.add(if (userAt >= 0) userAt + 1 else chat.size, line)
        }
        persistChat()
    }

    /** 直接改清单上某一步的状态；越界/已完成的不动。 */
    private fun markPlanStepState(index: Int, state: PlanStepState) {
        val id = activePlanId ?: return
        val at = chat.indexOfFirst { it.id == id }
        if (at < 0) return
        val line = chat[at]
        // 流程清单由 planWorkflowChecklist 从 job_step 同步，模型侧的状态写不许碰它。
        if (line.workflowJobId.isNotBlank()) return
        if (index !in line.plan.indices) return
        val step = line.plan[index]
        if (step.state == PlanStepState.Done || step.state == PlanStepState.Failed || step.state == PlanStepState.Skipped) return
        val now = System.currentTimeMillis()
        val updated = line.plan.toMutableList()
        updated[index] = step.copy(
            state = state,
            startedMs = if (step.startedMs > 0L) step.startedMs else now,
        )
        chat[at] = line.copy(plan = updated, planFinishedMs = 0L)
        persistChat()
    }

    /**
     * 计划流程是否已经失效：它绑的计划被删了、或草稿没了。
     *
     * 失效流程不能继续，也不能挡住新的 start —— 用户删掉计划后流程还「开着」，
     * 下次建计划会被「已经有一段流程在进行中」挡死（2026-11-17 真实事故）。
     */
    private fun planFlowStale(job: PlanWorkflowStore.Job): Boolean {
        val root = runCatching { Json.parseToJsonElement(job.payload) as? JsonObject }.getOrNull() ?: return false
        val planId = root["planId"]?.jsonPrimitive?.contentOrNull
        if (!planId.isNullOrBlank()) {
            val svc = runCatching { learningPlan() }.getOrNull() ?: return false
            // 软删的计划还在库里（planState 仍能读到），要用列表判断它还在不在、还活不活。
            return runCatching {
                svc.plans().firstOrNull { it.id == planId }?.status != "active"
            }.getOrDefault(false)
        }
        val draftId = root["draftId"]?.jsonPrimitive?.contentOrNull
        if (draftId.isNullOrBlank()) return false
        if (!::planDocStore.isInitialized) return false
        return runCatching { planDocStore.readDraft(draftId) }.getOrNull() == null
    }

    /** 把失效的流程取消并收尾清单；每轮建 rig 前跑一次，用户删了计划也不会卡住。 */
    private fun cancelStalePlanFlows() {
        if (!::planWorkflowStore.isInitialized) return
        val open = runCatching { planWorkflowStore.openJobs("plan_flow") }.getOrDefault(emptyList())
        open.filter { planFlowStale(it) }.forEach { job ->
            runCatching { planWorkflowStore.setJobState(job.id, "cancelled") }
            planWorkflowChecklist(job.id)
            appendAppLog("计划流程已失效，自动取消：" + job.id)
        }
    }

    /** 按当前会话里的流程清单行，把清单和 job 真实状态对齐（打开旧会话时用）。 */
    private fun reconcileWorkflowChecklists() {
        chat.mapNotNull { line -> line.workflowJobId.takeIf { it.isNotBlank() } }
            .distinct()
            .forEach { jobId -> planWorkflowChecklist(jobId) }
    }

    /** 计划被放弃/删除后，取消绑在它上面的未结流程（清单也随之收尾）。 */
    private fun cancelPlanFlowsFor(planId: String) {
        if (!::planWorkflowStore.isInitialized) return
        // 取消之前先记下这些流程的草稿：计划被删/放弃后，草稿只是这段流程的输入，一起收掉。
        val drafts = runCatching { planWorkflowStore.openJobs("plan_flow") }
            .getOrDefault(emptyList())
            .filter { job -> jobPayloadField(job.payload, "planId") == planId }
            .mapNotNull { job -> jobPayloadField(job.payload, "draftId") }
            .distinct()
        val cancelled = runCatching { planWorkflowStore.cancelOpenForPlan(planId) }.getOrDefault(0)
        if (cancelled > 0) {
            if (::planDocStore.isInitialized) drafts.forEach { planDocStore.deleteDraft(it) }
            reconcileWorkflowChecklists()
            appendAppLog("计划 " + planId + " 被删除/放弃，已取消 " + cancelled + " 段未结计划流程")
        }
    }

    /**
     * 启动时清一次计划文档孤儿。
     *
     * 两类：计划库里已经没有的计划文档目录（计划被软删/库里换过），以及没有未结流程
     * 认领的草稿（流程取消后留的「总计划（草稿）」）。只动文档文件，不碰计划库。
     */
    private fun pruneOrphanPlanDocs() {
        if (planTreeEnabled) return
        if (!::planDocStore.isInitialized || !::planWorkflowStore.isInitialized) return
        val service = runCatching { learningPlan() }.getOrNull() ?: return
        val known = runCatching { service.plans().map { it.id }.toSet() }.getOrNull() ?: return
        val openDraftIds = runCatching { planWorkflowStore.openJobs("plan_flow") }
            .getOrDefault(emptyList())
            .mapNotNull { job -> jobPayloadField(job.payload, "draftId") }
            .toSet()
        val removed = runCatching { planDocStore.pruneOrphans(known, openDraftIds) }.getOrDefault(0)
        if (removed > 0) appendAppLog("清理计划文档孤儿：" + removed + " 个文件")
    }

    /** 从 job payload 里取一个字符串字段（只用于流程/文档清理）。 */
    private fun jobPayloadField(payload: String, key: String): String? =
        runCatching {
            (Json.parseToJsonElement(payload) as? JsonObject)?.get(key)?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 计划工作流三段的显示名（用于提示词里的「当前段」）。 */
    private fun workflowPhaseLabel(phase: String): String = when (phase) {
        "goal" -> "确定目标"
        "master" -> "调研结果 → 总计划文档"
        "week" -> "总计划文档 → 周文档"
        "units" -> "周文档 → 计划节点"
        else -> "进行中"
    }

    /**
     * 有新工具开始执行时把清单里第一个待办亮成「进行中」，并记下工具名和开始时间。
     *
     * 工具名从过程行「第 N 步：tool_name」里取 —— 宿主本来就知道，不用让模型再报一次。
     */
    private fun markPlanRunning(tool: String = "") {
        val id = activePlanId ?: return
        val at = chat.indexOfFirst { it.id == id }
        if (at < 0) return
        if (chat[at].workflowJobId.isNotBlank()) return
        val plan = chat[at].plan
        if (plan.any { it.state == PlanStepState.Running }) return
        val nextPending = plan.indexOfFirst { it.state == PlanStepState.Pending }
        if (nextPending < 0) return
        val now = System.currentTimeMillis()
        val updated = plan.toMutableList()
        updated[nextPending] = updated[nextPending].copy(
            state = PlanStepState.Running,
            tool = tool.ifBlank { updated[nextPending].tool },
            startedMs = now,
        )
        chat[at] = chat[at].copy(plan = updated)
    }

    /** 当前会话最后一份清单（含刚结束的那份），给右栏与输入框上方的常驻条用。 */
    fun latestPlanLine(): ChatLine? =
        // 计划流程的清单优先：它是「正在进行的流程」，比模型零散的行动清单更该占着右栏。
        chat.lastOrNull { it.workflowJobId.isNotBlank() && it.plan.isNotEmpty() }
            ?: chat.lastOrNull { it.role == ChatRole.Plan && it.plan.isNotEmpty() }

    /**
     * 一轮结束时收尾清单。
     *
     * 真实事故：模型在工具循环里建计划，清单上第 2 步却一直停在「正在执行」，
     * 右侧写着「本轮没有改动」—— 用户看到的是一个永远推进不了的任务。这里把结论同步给清单：
     * - 成功：还没打勾的当前步按完成收尾（它确实做完了，只是没来得及调 step_done）；
     * - 失败/停止：当前步标失败，并记下完成时间（界面据此收起/换文案）。
     */
    private fun settlePlanAfterRound(ok: Boolean) {
        val id = activePlanId ?: return
        val at = chat.indexOfFirst { it.id == id }
        if (at < 0) return
        val line = chat[at]
        // 流程清单的收尾由 planWorkflowChecklist 按 job 终态写，这里不管。
        if (line.workflowJobId.isNotBlank()) return
        if (line.plan.isEmpty() || line.planFinishedMs != 0L) return
        // 计划工作流停在「等待确认」时不算收尾：清单要一直挂着这一步，等用户点。
        if (line.plan.any { it.state == PlanStepState.Awaiting }) return
        val running = line.plan.indexOfFirst { it.state == PlanStepState.Running }
        val now = System.currentTimeMillis()
        val plan = line.plan.mapIndexed { index, step ->
            when {
                index == running -> step.copy(
                    state = if (ok) PlanStepState.Done else PlanStepState.Failed,
                    note = if (ok) "本轮结束" else "这一轮没走完",
                    ms = if (step.startedMs > 0) now - step.startedMs else 0L,
                )
                // 本轮没走到的步骤也要收尾：一直挂在「待执行」会让清单永远停在 2/4，
                // 用户看不出这一轮到底结束了没有。跳过不是失败，文案写清「本轮没执行到」。
                step.state == PlanStepState.Pending -> step.copy(
                    state = PlanStepState.Skipped,
                    note = "本轮没执行到",
                    ms = 0L,
                )
                else -> step
            }
        }
        chat[at] = line.copy(plan = plan, planFinishedMs = now)
    }

    /**
     * 当前状态块：给管理员看「这台机器上现在是什么样」。
     *
     * 它不进静态前缀 —— 装一个插件就变一次。放在静态规则之后、对话历史之前，
     * 前缀缓存命中不受影响，模型看到的又永远是最新事实。
     */
    private suspend fun managerState(): String = buildString {
        // 今天/本周必须在这里：否则模型为了把「还有两个月考试」换算成 deadline，
        // 会去 describe_screen / get_diagnostics 里翻日期（2026-11-17 的实际浪费）。
        appendLine("今天：" + clock.today() + "，本周：" + clock.isoWeek())
        appendLine("内核：" + kernel.currentState)
        val live = kernel.liveCatalog()
        appendLine("已装插件：" + live.size + " 个")
        if (live.isEmpty()) appendLine("- （一个都没装）")
        live.forEach { manifest ->
            appendLine(
                "- " + manifest.id.value + "　" + manifest.name + "：" +
                    manifest.description.take(60),
            )
        }
        if (disabledPlugins.isNotEmpty()) {
            appendLine("已停用：" + disabledPlugins.joinToString("、") { it.value })
        }
        appendLine("待审批：" + if (pendingApproval == null) "无" else "有 1 个")
    }

    // ---- 眼睛和手 ----

    /**
     * 文字版的「截图」。
     *
     * 为什么先做文字版：模型拿到 PNG 也未必看得懂（很多配置是纯文本模型），
     * 而「当前页有什么、每张卡写着什么、哪个挂载点是空的」恰好是调试插件时
     * 唯一需要的信息。像素截图是给人的；这一份是给模型的。
     */
    suspend fun describeScreen(): String = buildString {
        appendLine("当前页：" + tabName(currentTab))
        when (currentTab) {
            TAB_TASKS -> {
                appendLine(
                    "数据：待办 " + (summary.total - summary.done) + "，已完成 " + summary.done +
                        "，逾期 " + summary.overdue + "，连续 " + summary.streakDays +
                        " 天，完成率 " + summary.completionRate + "%",
                )
                appendLine(pointBlock("首页头部", Slots.HomeHeader.id))
                appendLine(pointBlock("首页区块", Slots.HomeSection.id))
                appendLine(pointBlock("首页图表", Slots.ReportChart.id))
                if (tasks.isEmpty()) appendLine(pointBlock("空状态", Slots.EmptyState.id))
                appendLine(
                    "任务列表：" + if (tasks.isEmpty()) {
                        "（空）"
                    } else {
                        tasks.take(10).joinToString("；") {
                            it.title + if (it.isDone) "（已完成）" else ""
                        }
                    },
                )
            }

            TAB_CHAT -> {
                appendLine("对话记录 " + chat.size + " 行")
                chat.lastOrNull()?.let { appendLine("最后一行：" + it.text.take(100)) }
            }

            TAB_PLAN -> {
                appendLine(
                    "计划：" + (planTitle ?: "还没有计划") +
                        if (planWeekCards.isEmpty()) "" else "，共 " + planWeekCards.size + " 周",
                )
                planWeekCards.forEach { card ->
                    appendLine(
                        "- " + card.label + " " + card.chapter + "（" + card.unitCount + " 个单元，" +
                            card.rangeLabel + "）" + if (card.week == planSelectedWeek) " ← 选中" else "",
                    )
                }
                planDayView?.let {
                    appendLine("选中那天：" + it.weekdayLabel + "，" + it.headline)
                    it.occurrences.forEach { o -> appendLine("- " + o.title + "（" + o.minutes + " 分钟，" + o.chapter + "）") }
                    it.completed.forEach { o -> appendLine("- 已完成 " + o.title) }
                }
            }

            TAB_KNOWLEDGE -> {
                val noteList = if (this@AppRuntime::knowledgeStore.isInitialized) knowledgeStore.list() else emptyList()
                appendLine("知识库：" + noteList.size + " 篇笔记")
                noteList.take(8).forEach { note ->
                    appendLine("- " + displayTitle(note.title) + "（" + note.chars + " 字符）")
                }
            }

            TAB_ACTIVITY -> {
                val summary = activityDay(System.currentTimeMillis())
                if (summary == null) {
                    appendLine("活动：暂时读不到（" + (activityMessage ?: "库还没打开") + "）")
                } else {
                    appendLine(
                        "活动（今天）：观察 " + summary.observedMs / 60_000 + " 分钟，AFK " +
                            summary.afkMs / 60_000 + " 分钟，活跃 " + summary.activeMs / 60_000 +
                            " 分钟，时间轴 " + summary.segmentCount + " 段",
                    )
                    summary.categories.take(8).forEach { slice ->
                        appendLine("- " + slice.path + "：" + slice.totalMs / 60_000 + " 分钟")
                    }
                    if (summary.isEmpty) appendLine("（今天还没有采集到任何活动）")
                }
                activityProblems().take(3).forEach { appendLine("分类规则问题：" + it) }
            }

            TAB_PLUGINS -> {
                appendLine(
                    "插件 " + pluginInfos.size + " 个" +
                        if (disabledPlugins.isEmpty()) "" else "，其中停用 " + disabledPlugins.size + " 个",
                )
                pluginInfos.take(12).forEach { appendLine("- " + it.manifest.id.value) }
                appendLine(pointBlock("设置页分组", Slots.SettingsSection.id))
            }

            else -> {
                appendLine("内核错误 " + kernelErrors.size + " 条")
                kernelErrors.take(5).forEach { appendLine("- " + it) }
            }
        }
        appendLine()
        appendLine(pointBlock("全局浮层", Slots.AppOverlay.id))
        if (pendingApproval != null) appendLine("有一个待审批请求挂在界面上，等用户点允许或拒绝。")
    }

    /** 某个挂载点上现在有什么。空的时候也明说，这比什么都不说有用。 */
    private suspend fun pointBlock(label: String, point: ExtensionPointId): String {
        val items = mutableListOf<String>()
        kernel.plugins().forEach { info ->
            kernel.extensions.contributionsOf(info.manifest.id).forEach { contribution ->
                if (contribution.pointId != point) return@forEach
                val preview = when (val value = contribution.value) {
                    is TemplateSlot -> value.title to value.body
                    is TextSlot -> value.title to value.body
                    is DynamicSlot -> runCatching {
                        value.build(currentDataContext()).toPreview()
                    }.getOrElse { "（这张卡片画不出来）" to (it.message ?: "") }
                    else -> null
                } ?: return@forEach
                val body = if (preview.second.isBlank()) "" else "：" + preview.second.take(120)
                items += "- [" + contribution.owner.value + "] " + preview.first.take(60) + body
            }
        }
        return if (items.isEmpty()) label + "：（空）" else label + "：\n" + items.joinToString("\n")
    }

    private fun tabName(tab: Int): String = when (tab) {
        TAB_TASKS -> "任务"
        TAB_PLAN -> "计划"
        TAB_CHAT -> "对话"
        TAB_ACTIVITY -> "活动"
        TAB_KNOWLEDGE -> "知识库"
        TAB_PRACTICE -> "练习"
        TAB_GOALS -> "目标"
        TAB_PLUGINS -> "插件"
        TAB_SETTINGS -> "设置"
        else -> "诊断"
    }

    /**
     * 切页。
     *
     * 模型看不见屏幕，用鼠标点页签基本是瞎点；但「切到插件页再看看」是它真需要的动作 ——
     * 插件卡片、设置分组、诊断错误都在各自的页上。给一个语义动作，比让它猜坐标可靠。
     */
    fun openTab(tab: String): String {
        val target = when (tab.trim().lowercase()) {
            "任务", "tasks", "task" -> TAB_TASKS
            "计划", "plan", "plans" -> TAB_PLAN
            "对话", "chat" -> TAB_CHAT
            "活动", "activity", "activities" -> TAB_ACTIVITY
            "知识库", "知识", "knowledge", "kb" -> TAB_KNOWLEDGE
            "插件", "plugins", "plugin" -> TAB_PLUGINS
            "诊断", "diag", "diagnostics" -> TAB_DIAG
            "设置", "settings", "setting" -> TAB_SETTINGS
            else -> return "没有这一页：" + tab + "。只有 任务 / 计划 / 对话 / 活动 / 知识库 / 插件 / 诊断 / 设置。"
        }
        currentTab = target
        return "切到了「" + tabName(target) + "」页。"
    }

    /**
     * 从计划页「AI 自动完成」卡片的「学习 · 网页标题」跳到活动页看归因详情。
     *
     * 活动页的日期是页面内状态，这里只留一个「下次进活动页落在哪天」的待办，
     * 由 `ActivityScreen` 初次组合时消费并清空；不传日期（或解析失败）就照旧落在今天。
     */
    internal var pendingActivityDay: LocalDate? = null

    fun openActivityDay(day: String): String {
        val parsed = runCatching { LocalDate.parse(day) }.getOrNull()
            ?: return "日期没看懂：" + day + "；活动页会停在今天。"
        pendingActivityDay = parsed
        currentTab = TAB_ACTIVITY
        return "切到了「活动」页，日期 " + parsed + "。"
    }

    /**
     * 敲一个键。
     *
     * 输入框要回车提交、弹窗要 Esc 关，这些用剪贴板替代不了。
     * 只放行五个键：放开全键盘等于给了一只手，而这里只需要「提交」和「关掉」。
     */
    fun pressKey(key: String): String = HostPlatform.pressKey(key)

    /** 最近一次截图覆盖的区域；click 的坐标以它为准。 */
    private var lastCapture: CaptureRect? = null

    /**
     * 把当前界面截下来：存一份 PNG 给人看，同时缩一张给模型看。
     *
     * 实现搬到了 [HostPlatform]：桌面用 AWT Robot 截应用窗口，手机没有这个能力
     * （系统沙箱不允许截别的应用），那边会返回一句明确的说明。
     */
    fun captureScreen(): ScreenCapture {
        val capture = HostPlatform.captureScreen(home)
        lastCapture = capture.rect
        return ScreenCapture(capture.text, capture.dataUrl)
    }

    /** 把界面截下来存成 PNG，返回路径；给不看图的地方用。 */
    fun takeScreenshot(): String = captureScreen().text

    /**
     * 按最近一张截图的坐标点一下。
     *
     * 坐标越界一律拒绝：宁可让它重新截图，也不要让鼠标在用户桌面上乱跑。
     * 手机端这个动作不存在（[HostPlatform.clickScreen] 会说明原因）。
     */
    fun clickScreen(x: Int, y: Int): String {
        val rect = lastCapture ?: return "先 take_screenshot 一张，再按那张截图的坐标点。"
        return HostPlatform.clickScreen(rect, x, y)
    }

    /** 往当前焦点里打一段字（桌面走剪贴板 + Ctrl+V，手机不支持）。 */
    fun typeText(text: String): String = HostPlatform.typeText(text)

    /**
     * 跨会话记忆块：每次对话开始前拼进 guidance 的尾巴，普通会话和管家会话共用。
     *
     * 内容来自 [stewardStore] 的 append-only 记忆日志：用户说过的长期目标 / 长期偏好 /
     * 近期决定。目标这类东西最需要跨会话记住 —— 用户上周说「想考软考」，这周开新会话时
     * 模型不该再问一遍「你想学什么」。
     *
     * 没有任何可注入的记忆时返回空串（调用方不要追加空块）；顺序固定
     * goal → preference → recent（见 [renderCrossSessionMemory]）。这段是提示词里
     * **唯一**会随记忆变化的部分，所以放在整段 guidance 的最后：前面的静态守则
     * 逐字节稳定，模型前缀缓存只从这一块开始失效。
     */
    internal fun memoryBlock(maxChars: Int = 600): String {
        if (!::stewardStore.isInitialized || !::clock.isInitialized) return ""
        return renderCrossSessionMemory(stewardStore, clock.today().toString(), maxChars)
    }

    /**
     * 一次等待开跑的自主检查：从哪个计划的哪个完成事件来、带着什么证据。
     *
     * 证据是完成瞬间抓的：刷新之后阶段视图/待安排池都可能变，事后补不出来。
     */
    private data class PendingAutonomy(
        val planId: String,
        val planTitle: String,
        val unitTitle: String,
        val event: AutonomyEvent,
        val evidence: List<String>,
    )

    /** 一轮跑完的结果：自主检查据此决定要不要标未读、发系统通知。 */
    private data class TurnOutcome(
        val ok: Boolean,
        val text: String,
        val rested: Boolean = false,
        /** 这一轮摆出的提问卡（`ask_choices`）；没有就是 null。后台轮靠它判断「建议已挂出」。 */
        val asked: ChatAsk? = null,
    )

    /** 一轮对话要用的全套工具与提示词；普通会话和「计划会话里的周计划」共用。 */

    private class ChatRig(
        val catalog: CapabilityCatalog,
        val pluginTools: PluginTools,
        val allTools: List<AgentTool>,
        val promptGuidance: String,
    )

    private fun buildChatRig(
        llm: LlmClient,
        researchGateway: ResearchGateway?,
        autonomy: Boolean = false,
        morningRearrange: Boolean = false,
    ): ChatRig {
            val catalog = CapabilityCatalog.of(kernel.extensions, RENDERED_MOUNT_POINTS)
            val installer = KernelPluginInstaller(pluginsDir, kernel)
            val selfTest = PluginSelfTest()
            val tools = PluginTools(kernel, installer, selfTest, pluginsDir, catalog)
            // 手和眼睛：模型看不见屏幕、也点不动按钮，插件调试就只能靠猜。
            val screenTools = ScreenTools(this)
            // 布局也是一只手：没有它，「把三张卡片横着排」只能被拒绝。
            val layoutTools = LayoutTools(this)
            val styleTools = UiStyleTools(this)
            // 让用户看见「它打算怎么干」：清单比过程日志早一步。
            val workflowTools = WorkflowTools(this)
            // 外面世界的一只手：查学习资源。只读 B 站元数据，不下载不播放。
            val bilibiliTools = BilibiliTools()
            // 待办也是一只手：分集要变成用户能勾的任务，而不是一段回答里的文字。
            val taskTools = TaskTools(this)
            // 计划页是三只手之外的第四个去处：`set_plan` 只是这一轮的动作清单，
            // 真正的周/单元要 createProcess → saveDraft → acceptDraft 才写得进去。
            // 计划的「维护」是另一套手：读现状、排下周、勾节点、顺延、复盘、改每天投入。
            // 没有它，AI 只能建计划，用户还是得自己去计划页点。
            val planAdminTools = PlanAdminTools(
                { learningPlan() },
                { refreshPlan() },
                dbError = { planDbError },
                clock = clock,
            )
            // 眼睛之外再给一只「看内部状态」的手：工具报错时自己查日志/模块/库状态，
            // 而不是让用户去看一眼错误提示（用户修不好 java/sql/DriverManager 这种问题）。
            val planDocTools = PlanDocTools(
                service = { runCatching { learningPlan() }.getOrNull() },
                docStore = { if (::planDocStore.isInitialized) planDocStore else null },
                clock = clock,
                onChanged = { refreshPlan() },
            )
            // 「只有目标、没有现成材料」时的第一只手：先调研出路径和两周安排，再落计划。
            // create_learning_plan 负责「已有材料」（bvid / 手写大纲），两者不要同时用。
            val researchTools = ResearchTools(
                service = { runCatching { learningPlan() }.getOrNull() },
                planDocStore = { if (::planDocStore.isInitialized) planDocStore else null },
                planDbError = { planDbError },
                weeklyCapacity = { studyPrefs.weeklyMinutes },
                clock = clock,
                llm = llm,
                research = researchGateway,
                onChanged = { created ->
                    refreshPlan(focus = created)
                    bindPlanSession(created)
                },
            )
            // 每周的局部计划：读大纲与上周完成，排这一周的具体条目并铺到天。
            val planWeekTools = PlanWeekTools(
                service = { runCatching { learningPlan() }.getOrNull() },
                planDocStore = { if (::planDocStore.isInitialized) planDocStore else null },
                weeklyCapacity = { studyPrefs.weeklyMinutes },
                clock = clock,
                llm = llm,
                onChanged = { refreshPlan() },
                // 周自动排周轮次会先 selectPlan(planId)，AGENT 随后调 plan_week 时按选中计划排；
                // 不传 planId 也落到用户正看着的那份计划上，而不是最早创建的那份。
                selectedPlanId = { planFocusId },
            )
            val diagnosticsTools = DiagnosticsTools { diagnosticsReport() }
            // 计划域收成一读一写两个入口：旧的建/排/读/写工具仍作为内部实现被 op 调用，
            // 但不再单独注册给模型 —— 模型只需要知道「读计划」和「改计划」两件事。
            // create_learning_plan 已下线（bvid 旧路径）：新建计划统一走 plan_workflow。
            val legacyPlanTools = (planAdminTools.all + planDocTools.all +
                researchTools.all + planWeekTools.all).associateBy { it.name }
            val planEditTools = PlanEditTools(
                service = { runCatching { learningPlan() }.getOrNull() },
                docStore = { if (::planDocStore.isInitialized) planDocStore else null },
                clock = clock,
                selectedPlanId = { planFocusId },
                legacy = legacyPlanTools,
                onChanged = { refreshPlan() },
                dbError = { planDbError },
            )
            // 计划工作流：调研+资源+总计划 → 计划本体+周文档 → 本周节点。
            // 这是从管理员手里剥出来的一条固定流水线：每段结束都停下来等用户确认，
            // 推进权在宿主（job/job_step 落库），模型只负责每段的内容和把结果讲清楚。
            val planWorkflow = PlanWorkflow(
                service = { runCatching { learningPlan() }.getOrNull() },
                workflow = { if (::planWorkflowStore.isInitialized) planWorkflowStore else null },
                docStore = { if (::planDocStore.isInitialized) planDocStore else null },
                clock = clock,
                llm = llm,
                // 写文档的调用关掉思考：思考会吃掉输出预算，JSON 容易被截断。
                structuredLlm = {
                    if (llmOverride != null) null
                    else LlmConfigLoader.load(home)?.let { config -> HttpLlmClient(config.copy(thinking = false)) }
                },
                gateway = { researchGateway },
                onChanged = { refreshPlan() },
                dbError = { planDbError },
                onChecklist = { jobId -> planWorkflowChecklist(jobId) },
                onDocLink = { id, label, week ->
                    turnDocLinkId = id
                    turnDocLinkLabel = label
                    turnDocLinkWeek = week.orEmpty()
                },
                // 段间确认由宿主摆选项：用户点了「开始下一步」，才把一次性凭据交给工具。
                onAskConfirm = { jobId, phase, question, options ->
                    planAdvanceGate = jobId to phase
                    planAdvanceQuestion = question
                    planAdvanceOptions = options
                    offerChoices(question, options)
                },
                consumeConsent = { jobId, phase -> consumePlanAdvanceConsent(jobId, phase) },
                onLog = { line -> appendAppLog(line) },
            )
            // 跨会话记忆也是手：用户说出长期目标/偏好时写进管家日志，要回忆过去时再检索。
            // 和管家仪式共用同一份 append-only 记忆 —— 目标不该只有晨/夜仪式才有机会落盘。
            val memoryTools = MemoryTools(stewardStore, clock)
            val goalTools = GoalTools(this)
            // 完成事件触发的「自主检查」轮专用手：只读现状、查资料、推一张练习卡。
            // 会改计划/任务的工具这一轮一个都不装 —— 建议之后由用户点选项，下一轮普通轮再执行。
            val autonomyTools = AutonomyTools(
                learningOverview = { autonomyLearningOverview() },
                knowledgeOverview = { keyword -> autonomyKnowledgeOverview(keyword) },
                searchWeb = { query, limit -> autonomySearchWeb(query, limit) },
                searchExercises = { keyword, subject, limit -> autonomySearchExercises(keyword, subject, limit) },
                recommendExercises = { text, limit -> autonomyRecommendExercises(text, limit) },
                proposePractice = { exerciseId, title, detail -> autonomyProposePractice(exerciseId, title, detail) },
                rest = { autonomyRested = true },
            )
            // 手机上「看」和「切页」可以，「动手」不行：截屏/点击/按键/打字在安卓沙箱里
            // 没有对应能力，留在清单里只会让模型挑一个注定失败的动作，然后空跑一轮。
            // open_tab 只是改宿主页签，不需要任何安卓权限，必须保留 —— 否则 AI 连
            // “切到计划页看看”都做不到。
            val mobile = !HostPlatform.isDesktop
            val screenToolList = if (mobile) {
                screenTools.all.filter { it.name == "describe_screen" || it.name == "open_tab" }
            } else {
                screenTools.all
            }
            val screenGuidance = if (mobile) {
                "<how_to_see>\n手机上只能看和切页：describe_screen、open_tab 可用；截屏/点击/按键/打字在这台设备上不存在，" +
                    "不要调用，也不要承诺「我帮你点了」。需要用户动手时，把动作写成一句话让他自己做。\n</how_to_see>"
            } else {
                screenTools.guidance
            }
            val treePlanTools = if (planTreeEnabled) TreePlanTools(this) else null
            val allTools = tools.all + screenToolList + layoutTools.all + styleTools.all +
                workflowTools.all + bilibiliTools.all + taskTools.all +
                (if (treePlanTools != null) treePlanTools.all else planEditTools.all + planWorkflow.all) +
                diagnosticsTools.all + memoryTools.all +
                (if (treePlanTools != null) emptyList() else goalTools.all)
            val memorySection = memoryBlock()
            // 常驻扩容说明：普通会话和普通管家对话都能主动读现状/提建议；
            // 真正写计划仍然要用户拍板，见 ProactivePrompt 的边界。
            val expandGuidance = ProactivePrompt.guidance
            if (morningRearrange) {
                // 早间重排轮：只读当前计划（含重排预览）+ ask_choices，程序层不装写工具。
                val morningTools = allTools.filter { it.name == "read_plan" || it.name == "ask_choices" }
                val promptGuidance = buildString {
                    append(MorningRearrangePrompt.guidance)
                    if (memorySection.isNotBlank()) {
                        append("\n\n")
                        append(memorySection)
                    }
                }
                return ChatRig(catalog, tools, morningTools, promptGuidance)
            }
            if (autonomy) {
                // 自主检查轮只读：白名单之外的工具（建计划/排周/勾节点/挪节点/改节奏/写文档…）
                // 一律不进这一轮，程序层保证「只建议、不直接改」，不靠提示词自觉。
                val readOnlyNames = setOf(
                    "read_plan",
                    "list_goals",
                    "recall_memory",
                    "ask_choices",
                )
                val readOnly = allTools.filter { it.name in readOnlyNames }
                val promptGuidance = buildString {
                    append(autonomyTools.guidance)
                    append("\n\n")
                    append(expandGuidance)
                    if (memorySection.isNotBlank()) {
                        append("\n\n")
                        append(memorySection)
                    }
                }
                return ChatRig(catalog, tools, readOnly + autonomyTools.all, promptGuidance)
            }
            val guidance = tools.guidance + "\n\n" + screenGuidance +
                "\n\n" + layoutTools.guidance + "\n\n" + styleTools.guidance +
                "\n\n" + workflowTools.guidance + "\n\n" + bilibiliTools.guidance +
                "\n\n" + taskTools.guidance +
                "\n\n" + (treePlanTools?.guidance ?: planEditTools.guidance) +
                "\n\n" + diagnosticsTools.guidance + "\n\n" + memoryTools.guidance +
                (if (treePlanTools != null) "" else "\n\n" + goalTools.guidance) +
                "\n\n" + expandGuidance
            // 跨会话记忆块只随记忆内容变化，接在 guidance 最末尾：两条路径（普通 / 管家）
            // 都用同一份 promptGuidance，静态前缀逐字节稳定，前缀缓存只从记忆块开始失效。
            val promptGuidance = if (memorySection.isBlank()) guidance else guidance + "\n\n" + memorySection
            // 新计划模块不接旧「计划工作流 / 周排 / 阶段 / 复盘」分段门禁，工具表已经换成 TreePlanTools。
            if (planTreeEnabled) return ChatRig(catalog, tools, allTools, promptGuidance)
            // 计划工作流转接：有一段流程正等用户确认时，这一轮只给它这段流程该用的手。
            // 不靠提示词自觉 —— 能改计划的其他工具这一轮一个都不装，模型想绕也绕不过去。
            // 先把失效流程（计划被删、草稿没了）取消掉，别让它们卡住新的 start。
            cancelStalePlanFlows()
            val openFlow = if (::planWorkflowStore.isInitialized) {
                runCatching { planWorkflowStore.latestOpen("plan_flow") }.getOrNull()
            } else {
                null
            }
            // 「确定目标」段：流程开着、目标还没定。这一轮让模型自由问，不写文档；
            // 工具只给提问 / 查资料 / 读现状，不给建计划或写节点的手。
            if (openFlow != null && openFlow.state == "running" &&
                openFlow.steps.firstOrNull()?.let { it.step == "goal" && it.state == "running" } == true
            ) {
                val goalGuidance = buildString {
                    appendLine("<plan_goal_mode>")
                    appendLine("用户的目标太空，现在停在计划流程的「确定目标」段（jobId=" + openFlow.id + "）。")
                    appendLine("这一段由你自由问：先问为什么想学 / 想解决什么、现在什么基础、做过什么；")
                    appendLine("再问每天大概能投入多久、想达成什么能自己检验的结果、什么时候要完成。")
                    appendLine("就业 / 转行类目标先问有没有意向岗位；答不出来就用 search_web 查一下市场，")
                    appendLine("给 2–3 个方向 + 各自的要求和差距，让用户挑一个，不要替他决定。")
                    appendLine("一次问一到两个问题（可以给 2–5 个选项让用户挑，也可以直接问）；不要自己编造他的情况。")
                    appendLine("问清后调 plan_workflow(action=brief, goal=…一句具体目标, brief=…4–6 行摘要) 提交，")
                    appendLine("宿主会摆确认卡；用户点了确认之后才开始调研和写文档。")
                    appendLine("这一轮不要写计划文档、不要建计划、不要调 advance。")
                    appendLine("</plan_goal_mode>")
                }
                val goalTools = allTools.filter {
                    it.name == "plan_workflow" || it.name == "ask_choices" ||
                        it.name == "read_plan" || it.name == "recall_memory"
                } + autonomyTools.all.filter { it.name == "search_web" }
                return ChatRig(catalog, tools, goalTools, goalGuidance)
            }
            if (openFlow != null && openFlow.state == "awaiting_user") {
                val current = openFlow.steps.firstOrNull { it.state == "running" }?.step.orEmpty()
                val modeGuidance = buildString {
                    appendLine("<plan_workflow_mode>")
                    appendLine("用户已经进入一段计划流程，这一段正停在「等待确认」。")
                    appendLine("当前段：" + workflowPhaseLabel(current) + "（jobId=" + openFlow.id + "）。")
                    if (current == "goal") {
                        appendLine("当前是「确定目标」的确认：把目标摘要讲清楚；用户认可之后才调 advance，进入调研和总计划。")
                    }
                    appendLine("这一轮只做三件事：把上一段的产出讲清楚、按用户意见调 plan_workflow(action=revise, feedback=…)、")
                    appendLine("用户点了「" + PlanWorkflow.ADVANCE_LABEL + "」，或在对话里明确回「继续 / 好 / 开始下一步」，")
                    appendLine("之后再调 action=advance。凭据由宿主记和校验（宿主也会重新摆出选项卡），你不能自己决定往下走。")
                    appendLine("要改已有的计划/文档内容用 update_plan；不要另开一段计划流程。")
                    appendLine("</plan_workflow_mode>")
                }
                val flowTools = allTools.filter {
                    it.name == "plan_workflow" || it.name == "ask_choices" ||
                        it.name == "read_plan" || it.name == "update_plan"
                }
                return ChatRig(catalog, tools, flowTools, modeGuidance)
            }
            return ChatRig(catalog, tools, allTools, promptGuidance)
    }

    /**
     * 和管理员说一句话。
     *
     * 它是**插件的主人**，也是唯一入口：造新的、停旧的、改坏的、调布局都走这里。
     * 它先自己判断这轮该聊天还是该动手，动手时过程逐行吐到对话里，判断和干活
     * 用的是同一份上下文。
     *
     * 没有可空返回：对话页永远有反馈（没 key 时把配置指引当一行过程贴出来）。
     */
    suspend fun sendChat(request: String) {
        runTurn(request, hidden = false, autonomy = false)
    }

    /**
     * E-07：失败块里的「重试」——把**上一句用户发言**原样再跑一轮。
     *
     * 不再复制一个一模一样的用户气泡：屏幕上的对话已经是「用户说 → 这一轮没做成」，
     * 重试只是重跑那一轮，不该让人以为用户又说了第二遍。实现上空转 user 行
     * （[runTurn] 的 echoUser=false），别的流式/工具/收尾逻辑完全一致。
     */
    fun retryLastRound() {
        if (chatBusy) return
        val lastUser = chat.lastOrNull { it.role == ChatRole.User } ?: return
        if (lastUser.text.isBlank()) return
        lastRoundWasRetry = true
        chatJob = chatScope.launch {
            confirmPlanAdvanceIfNeeded(lastUser.text)
            runTurn(lastUser.text, hidden = false, autonomy = false, echoUser = false)
        }
    }

    /**
     * 用户这句话是不是明确说「直接做、别问」。
     *
     * 插件流程默认要先给设计再实装；用户自己说不用问，就不该再拿确认卡挡他一次。
     */
    private fun userSaidJustDoIt(text: String): Boolean =
        listOf("直接做", "直接装", "直接开始", "别问了", "不用问", "不用确认", "不用给我看")
            .any { it in text }

    /**
     * 一轮对话 / 一次自主检查的唯一实现。
     *
     * 两条路径共用流式、工具循环、过程行与收尾逻辑，只在三处分叉：
     * - [hidden]：不写用户那句话（自主检查表现为管家自己开口），也不写「本轮完成」状态行；
     * - [autonomy]：提示词换成「只读 + 只建议」的覆盖层，工具集只留只读工具 + 提议工具；
     * - 收尾时若排着下一件完成事件，接着开跑。
     */
    private suspend fun runTurn(
        request: String,
        hidden: Boolean,
        autonomy: Boolean,
        morningRearrange: Boolean = false,
        /** E-07：重试时不再写一条重复的用户气泡（见 [retryLastRound]）。 */
        echoUser: Boolean = true,
    ): TurnOutcome {
        val text = request.trim()
        if (text.isEmpty() || chatBusy) return TurnOutcome(false, "")

        val config = LlmConfigLoader.load(home)
        if (config == null) {
            // 界面在发送前就会拦住并给引导卡；这里是防御路径（演示脚本等直接调用）。
            // 别再往过程区贴等宽教程，给一句人话和落点。
            if (!hidden) {
                addChatLine(
                    ChatRole.Step,
                    "还没配置模型：到「设置 → 模型 API」导入一份配置就能开始。",
                )
            }
            return TurnOutcome(false, "")
        }

        val llm = llmOverride ?: HttpLlmClient(config)
        // 网络调研只在真跑模型时接（测试通过 llmOverride 注入假模型，不能顺手联网）。
        val researchGateway: ResearchGateway? =
            if (llmOverride == null && config.apiKey.isNotBlank()) {
                webResearchLog = { message -> appendAppLog(message) }
                createWebResearch(config)
            } else {
                null
            }
        chatBusy = true
        activePlanId = null
        // E-24：用户没答当前这一问就去说别的了 → 旧卡标成过期，别在新一轮里继续当「待答」。
        // 后台轮碰的是目标会话的副本，用户当前会话的卡原样留着（见 runBackgroundTurn 的备份/恢复）。
        if (turnIsBackground) {
            backgroundAsk = null
        } else {
            expireOpenAsk()
        }
        turnDocLinkId = null
        turnDocLinkLabel = null
        turnDocLinkWeek = ""
        var roundKey: Long? = null
        if (!hidden) {
            // E-07：重试轮沿用上一次的回合锚点（不新建用户行、不重复气泡），
            // 差异/撤销仍挂回用户真正说过的那一轮；普通轮照旧先写用户那句话。
            if (echoUser) {
                val userLine = addChatLine(ChatRole.User, text)
                rememberRound(userLine.id)
                roundKey = userLine.id
            } else {
                roundKey = chat.lastOrNull { it.role == ChatRole.User }?.id
                // 重试轮沿用同一个锚点，但起点快照要重新记：否则 finalizeRound 找不到起点，
                // 差异/撤销会显示上一次尝试的旧记录（R3 审查 P1-2）。
                roundKey?.let { rememberRound(it) }
            }
        }
        val answer = addChatLine(ChatRole.Assistant, "")
        // 原始流和「给人看的文本」分开存：工具协议是给程序读的 JSON，
        // 边流边糊进聊天气泡的话，用户看到的全是 {"tool": ...}。
        var answerText = ""
        var displayText = ""

        fun renderAnswer() {
            // E-19：写入目标是 turnChat —— 后台轮写副本，普通轮就是可见的 chat。
            val index = turnChat.indexOfFirst { it.id == answer.id }
            if (index >= 0) turnChat[index] = answer.copy(text = displayText)
        }

        // 新插件必须先给设计、等用户确认：上一轮靠 ask_choices 停过，用户刚答过这一问。
        // 用户自己说「直接做 / 别问了」时也放行 —— 那是用户明确表示不用等。
        val designConfirmed = askedChoicesLastRound || userSaidJustDoIt(text)
        askedChoicesLastRound = false
        try {
            val rig = buildChatRig(llm, researchGateway, autonomy, morningRearrange)


            // 一份提示词 + 全量工具：不再按意图裁工具、也不再换任务模块。
            // 模型自己决定这一轮是聊天还是动手（2026-11-07 删掉意图分类器）。
            // 管家会话只换人格：同一套工具、同一个审批闸门，
            // 静态前缀换成管家自己的（克制、只基于事实、一次只给一条建议）。
            // E-19：后台轮的目标会话就是管家会话，不能靠 currentChatId 判断（它不被切走）。
            val stewardSession = turnIsBackground || currentChatId
                ?.let { id -> chatSessions.firstOrNull { it.id == id }?.kind } == SessionKind.Steward
            // 早间重排建议后的第一条用户消息 = 用户确认；这一轮临时按「可写的计划执行者」跑。
            val confirmedRearrange = !hidden && stewardSession && awaitingMorningConfirmation
            if (confirmedRearrange) awaitingMorningConfirmation = false
            if (stewardSession && !hidden && ::stewardRuntime.isInitialized) {
                // 用户回管家的话原样记一条：下次仪式能读到「上次他怎么说」，
                // 不用再靠模型从上下文里猜。自主检查不是用户发言，不记。
                runCatching { stewardRuntime.rememberUserReply(clock.today(), text) }
            }
            val router = if (stewardSession && !confirmedRearrange) {
                val base = buildString {
                    append(StewardPrompt.systemPrompt())
                    append("\n\n")
                    // 自主检查轮叠加「只读 + 只建议」的覆盖层：和普通管家对话共用同一段会话，
                    // 但这一轮的边界不一样，不能让模型把「晨间总结」的人格直接拿来用。
                    if (morningRearrange) {
                        append(MorningRearrangePrompt.systemPrompt())
                        append("\n\n")
                    } else if (autonomy) {
                        append(ProactivePrompt.systemPrompt())
                        append("\n\n")
                    }
                    append(ToolAgent.catalogueOf(rig.allTools))
                    if (rig.promptGuidance.isNotBlank()) {
                        append("\n\n")
                        append(rig.promptGuidance)
                    }
                }
                ManagerRouter(
                    prompt = ManagerPrompt(base = base),
                    tools = rig.allTools,
                )
            } else {
                val effectiveGuidance = if (confirmedRearrange) {
                    rig.promptGuidance + "\n\n" +
                        "用户已点选你上一条早间重排建议；本轮可以用 update_plan。" +
                        "先用 read_plan 读最新预览，再用 rearrange 落库，完成后简述哪些项挪到了哪天。"
                } else {
                    rig.promptGuidance
                }
                ManagerRouter(rig.catalog, rig.allTools, effectiveGuidance)
            }
            // 插件工具自己记账：这一轮碰过插件工具、又只看了看没动手，才在收尾时拦。
            // 不再按意图判断（意图分类器已删），也不再无条件要求「必须试过、装上了」。
            rig.pluginTools.beginRound(designConfirmed)
            // 「第 N 步：tool_name」这条过程行对应的工具详情，会在 onTrace 里挂上去。
            var lastStepToolLineId: Long? = null
            // 正在长的「思考：」行；同一跳的 reasoning 增量都并进这一条，别一段一行。
            var thinkingLineId: Long? = null

            fun appendThinking(piece: String) {
                if (piece.isEmpty()) return
                val id = thinkingLineId
                val at = id?.let { lineId -> turnChat.indexOfFirst { it.id == lineId } } ?: -1
                if (at < 0) {
                    thinkingLineId = addChatLine(ChatRole.Step, "思考：" + piece).id
                    return
                }
                // 思考可能很长，但过程行只需要交代「它在想什么」；封顶避免真的刷爆聊天记录。
                val merged = turnChat[at].text + piece
                turnChat[at] = turnChat[at].copy(
                    text = if (merged.length > 4000) merged.take(4000) + "…" else merged,
                )
            }
            val agent = ManagerAgent(
                llm = llm,
                router = router,
                // 不设步数额度：查五个插件、逐个试跑本来就是十几步的事。
                maxSteps = null,
                beforeFinishing = { message -> rig.pluginTools.reviewAfterRound(message) },
            )

            val result = agent.respond(
                state = managerState(),
                request = text,
                history = chatHistory.toList(),
                checkpoint = chatCheckpoint,
                onDelta = { delta ->
                    answerText += delta
                    displayText = visibleReply(answerText)
                    renderAnswer()
                },
                onLog = { line ->
                    // 结果行已经并进工具行的详情里（见下面的 onTrace），过程行不再单独占一行。
                    val mergedIntoPrevious = line.startsWith("　→") &&
                        lastStepToolLineId != null
                    if (!mergedIntoPrevious) {
                        val added = addChatLine(ChatRole.Step, line)
                        if (Regex("^第 \\d+ 步：[a-z_]+$").matches(line)) lastStepToolLineId = added.id
                    }
                    // 过程行是「第 N 步：tool_name」；新的一步开始，清单上就该亮起来，
                    // 顺手把工具名记进去 —— 展开区要写「这一步在做什么」。
                    // 同时把思考行断开：下一步的思考属于下一步，不能续在上一跳后面。
                    if (line.startsWith("第 ")) {
                        thinkingLineId = null
                        markPlanRunning(Regex("：([a-z_]+)").find(line)?.groupValues?.get(1).orEmpty())
                    }
                },
                onThinking = { text ->
                    // 没有增量回调时的整段兜底（假模型/默认 stream 实现会走这里）。
                    // 模型自己的 reasoning_content（DeepSeek 思考）：进过程行，和工具循环里的「思考」同一套渲染。
                    thinkingLineId = null
                    addChatLine(ChatRole.Step, "思考：" + text.take(1200))
                },
                onThinkingDelta = { piece -> appendThinking(piece) },
                onTrace = { trace ->
                    when (trace) {
                        is ToolTrace.Thinking -> {
                            // 整段思考（没有增量回调时的默认实现）：单独占一行，并断开增量行。
                            thinkingLineId = null
                            addChatLine(ChatRole.Step, "思考：" + trace.text.take(1200))
                        }
                        is ToolTrace.CallStarted -> {
                            // 工具刚跑起来：先把行占住、亮出参数和「运行中」，
                            // 别让 research_plan 那种十几秒的工具在界面上一直没动静。
                            thinkingLineId = null
                            val detail = ChatToolTrace(
                                tool = trace.tool,
                                description = trace.description,
                                arguments = trace.arguments,
                                result = "",
                                isError = false,
                                running = true,
                                notes = trace.notes,
                            )
                            val index = lastStepToolLineId
                                ?.let { id -> turnChat.indexOfFirst { it.id == id } }
                                ?: -1
                            if (index >= 0) {
                                turnChat[index] = turnChat[index].copy(tool = detail)
                            } else {
                                val added = addChatLine(
                                    ChatRole.Step,
                                    "第 " + trace.step + " 步：" + trace.tool,
                                )
                                val at = turnChat.indexOfFirst { it.id == added.id }
                                if (at >= 0) turnChat[at] = turnChat[at].copy(tool = detail)
                                lastStepToolLineId = added.id
                            }
                        }
                        is ToolTrace.Call -> {
                            thinkingLineId = null
                            val detail = ChatToolTrace(
                                tool = trace.tool,
                                description = trace.description,
                                arguments = trace.arguments,
                                result = trace.result,
                                isError = trace.isError,
                                running = false,
                                notes = trace.notes,
                            )
                            val index = lastStepToolLineId?.let { id -> turnChat.indexOfFirst { it.id == id } } ?: -1
                            if (index >= 0) {
                                turnChat[index] = turnChat[index].copy(tool = detail)
                            } else {
                                addChatLine(ChatRole.Step, "第 " + trace.step + " 步：" + trace.tool).also { added ->
                                    val at = turnChat.indexOfFirst { it.id == added.id }
                                    if (at >= 0) turnChat[at] = turnChat[at].copy(tool = detail)
                                    lastStepToolLineId = added.id
                                }
                            }
                        }
                    }
                },
            )

            if (result.text.isNotBlank()) {
                answerText = result.text
                displayText = result.text
            }
            renderAnswer()
            // 计划工作流这一轮产出的文档链接：贴在回复下面，点了直接跳知识库。
            val docId = turnDocLinkId
            if (!docId.isNullOrBlank()) {
                val at = turnChat.indexOfFirst { it.id == answer.id }
                if (at >= 0) {
                    turnChat[at] = turnChat[at].copy(
                        docLinkId = docId,
                        docLinkLabel = turnDocLinkLabel?.takeIf { it.isNotBlank() } ?: "计划文档",
                        docLinkWeek = turnDocLinkWeek,
                    )
                }
                turnDocLinkId = null
                turnDocLinkLabel = null
                turnDocLinkWeek = ""
            }

            // 清单不能一直挂在「进行中」：这一轮结束（成功/没做成）都要收尾。
            settlePlanAfterRound(result.ok)

            // E-24：这一轮摆出的提问卡跟着答复那一行落盘（回答状态也记在这行上）。
            // 后台轮用 backgroundAsk（不能污染用户当前会话的 chatAsk）；普通轮同时保留
            // chatAsk 供「↑ 还有一问没答」与选项点击用，锚点 chatAskLineId 用于答完标记。
            val askedNow = if (turnIsBackground) backgroundAsk else chatAsk
            if (askedNow != null) {
                val at = turnChat.indexOfFirst { it.id == answer.id }
                if (at >= 0) {
                    turnChat[at] = turnChat[at].copy(ask = askedNow, askState = AskState.Open)
                }
                if (!turnIsBackground) chatAskLineId = answer.id
            }

            // 不再有「意图歧义」这种停顿：模型想先问清楚时会自己调 ask_choices
            // （它落到 offerChoices），运行时不再替它猜、也不再留一个意图给下一轮。

            if (!hidden) {
                if (result.ok) {
                    addChatLine(ChatRole.Status, "—— 本轮完成", TurnState.Ok)
                } else {
                    addChatLine(ChatRole.Status, "—— 本轮没做成，原因见上", TurnState.Failed)
                }
            }

            // 自主检查的「用户那句话」是系统替管家写的，不能让下一轮普通对话把它当成
            // 用户真的说过的话——它带着「这一轮只读」的边界，混进历史会让模型误判工具集。
            // 只把管家自己说出口的那句接回上下文。
            if (hidden) {
                if (displayText.isNotBlank()) {
                    chatHistory += LlmMessage(LlmRole.Assistant, displayText)
                }
            } else {
                chatHistory += LlmMessage(LlmRole.User, text)
                chatHistory += LlmMessage(LlmRole.Assistant, displayText)
            }
            // 历史涨过预算就把最老的一段折进检查点（L1→L2）。只做普通轮：
            // 隐藏轮（管家自动检查）没有用户在场，不值得为它多花一次模型调用。
            if (!hidden) compactHistoryIfNeeded(llm)

            // 每一轮都重取一次界面数据：工具可能动了插件、计划、样式中的任何一样，
            // 现在没有意图可以告诉我们「这轮动没动」，重取一遍最稳（开销很小）。
            if (result.ok) refresh()

            // 注意：这里**不再**替模型推断「下一步该问用户什么」。
            // 要问就让模型自己调 ask_choices（它会落到 offerChoices），运行时不猜。
            // 自主检查调了 rest / 没说话：不留一个空气泡在会话里。
            // E-24：只挂了提问卡、没有正文的轮不能把这一行删掉（卡就挂在它上面）。
            if (hidden && displayText.isBlank() && askedNow == null) {
                turnChat.removeAll { it.id == answer.id }
            }
            return TurnOutcome(result.ok, displayText, autonomyRested, askedNow)
        } catch (cancel: CancellationException) {
            // 用户点了「停止」、或程序正在退出：半截回答留在原地，补一行说明就收。
            // 不重抛 —— 重抛会让 job 以取消收场，界面反而看不出「这一轮到底停没停」。
            settlePlanAfterRound(ok = false)
            // 用户主动停止 ≠ 失败：状态标 Cancelled，界面渲染成中性的「已停止」，
            // 不弹红色失败块、不追问「为什么」。
            if (!hidden) addChatLine(ChatRole.Status, "—— 已停止", TurnState.Cancelled)
            return TurnOutcome(false, displayText)
        } catch (t: Throwable) {
            // E-07：异常不直接当正文。先翻成一句人话（网络/key/超时/服务端…），
            // 认不出的才保留第一行原始信息（不贴栈）；失败块再给「重试」。
            val reason = chatErrorText(t)
            if (displayText.isEmpty()) {
                displayText = "出错了：" + reason
                renderAnswer()
            } else if (!hidden) {
                addChatLine(ChatRole.Step, "出错了：" + reason)
            }
            if (hidden) appendAppLog("管家自主检查出错：" + (t.message ?: t::class.simpleName))
            settlePlanAfterRound(ok = false)
            if (!hidden) addChatLine(ChatRole.Status, "—— 本轮出错，停在上面那行", TurnState.Failed)
            return TurnOutcome(false, displayText)
        } finally {
            // E-02：这一轮的终态与差异在这里固化；之后用户再改界面，也不会被算进这一轮。
            roundKey?.let { finalizeRound(it) }
            // 进程被杀/网络断时工具可能停在 running；收尾时统一落成「没有返回结果」，
            // 否则下次打开聊天会看到永远转圈的一行。
            turnChat.indices.forEach { i ->
                val trace = turnChat[i].tool ?: return@forEach
                if (trace.running) {
                    turnChat[i] = turnChat[i].copy(
                        tool = trace.copy(
                            running = false,
                            result = trace.result.ifBlank { "（本轮结束前没有返回结果）" },
                        ),
                    )
                }
            }
            // E-19：后台轮只把新增行追加进目标会话，不写用户当前会话；普通轮照旧整段落盘。
            if (turnIsBackground) persistBackgroundTurn() else persistChat()
            chatBusy = false
            // 计划推进凭据只对这一轮有效：用户点了继续但模型没推进，下轮要重新确认。
            planAdvanceConsented = null
            // 流程还在等确认但卡片没挂回这一轮（卡片只活在最后一轮）：补摆，别让人找不到入口。
            if (!hidden) runCatching { reofferPlanAdvanceIfWaiting() }
            // 完成事件可能在这一轮跑的期间又攒下一件：现在这一轮收尾了，接着开自主检查。
            if (pendingAutonomy != null) launchAutonomyTurn()
        }
    }

    /**
     * 历史超预算时，把最老的一段折进会话检查点。
     *
     * 顺序是「先摘要、后丢原文」：摘要调用失败就原样保留，下一轮再试 ——
     * 宁可多花一次调用，也不要为了省 token 把用户刚说过的话悄悄扔掉。
     * 摘要走 completeText（不开 JSON mode），模型直接给一段人话。
     */
    private suspend fun compactHistoryIfNeeded(llm: LlmClient) {
        if (!needsCompaction(chatHistory, ContextBudget.HISTORY_TOKENS)) return
        val plan = planWindow(chatHistory, ContextBudget.KEEP_TOKENS, ContextBudget.MIN_TURNS)
        if (!plan.changed) return
        // 用户点「停止」时压缩调用也会被取消：必须原样抛出去，
        // 不能被当成「摘要失败」吞掉，否则这一轮停不下来。
        val summary = try {
            llm.completeText(checkpointMessages(chatCheckpoint, plan.folded))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            appendAppLog("会话压缩失败，原文保留：" + (error.message ?: error::class.simpleName))
            return
        }
        val checkpoint = normalizeCheckpoint(summary)
        if (checkpoint.isBlank()) {
            appendAppLog("会话压缩返回空摘要，原文保留")
            return
        }
        chatCheckpoint = checkpoint
        chatHistory.clear()
        chatHistory += plan.kept
        appendAppLog("会话压缩：折叠 " + plan.folded.size + " 条，保留 " + plan.kept.size + " 条")
    }

    // ---- 完成事件触发的自主检查 ----

    /** 完成事件后先入队；真正开跑要等当前这一轮收尾（见 [runTurn] 的 finally）。 */
    private fun queueAutonomy(
        planId: String,
        planTitle: String,
        before: List<StageView>,
        after: List<StageView>,
        poolEmpty: Boolean,
        unitProgress: UnitProgress,
        unitTitle: String,
    ) {
        val event = detectAutonomyEvent(before, after, poolEmpty, unitProgress) ?: return
        pendingAutonomy = PendingAutonomy(
            planId = planId,
            planTitle = planTitle,
            unitTitle = unitTitle,
            event = event,
            evidence = autonomyEvidence(event, unitTitle),
        )
        launchAutonomyTurn()
    }

    private fun launchAutonomyTurn() {
        if (chatBusy) return
        val pending = pendingAutonomy ?: return
        val config = LlmConfigLoader.load(home)
        if (llmOverride == null && (config == null || config.apiKey.isBlank())) {
            pendingAutonomy = null
            appendAppLog("管家自主检查：没有配置模型，跳过（" + pending.planTitle + "）")
            return
        }
        pendingAutonomy = null
        chatScope.launch {
            try {
                runAutonomyTurn(pending)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                appendAppLog("管家自主检查失败：" + (error.message ?: error::class.simpleName))
            }
        }
    }

    private suspend fun runAutonomyTurn(pending: PendingAutonomy) {
        autonomyPlanId = pending.planId
        autonomyPlanTitle = pending.planTitle
        autonomyRested = false
        try {
            // E-19：后台轮不再 openChat 抢走用户正看着的会话 ——
            // 只往管家会话追加存储行，提示靠未读红点/系统通知。
            ensureStewardSession()
            val outcome = runBackgroundTurn(
                StewardRuntime.STEWARD_SESSION_ID,
                autonomyBrief(pending),
                autonomy = true,
            )
            if (!outcome.ok) {
                // 正有别的轮在跑时 runBackgroundTurn 会直接返回 false（E-19 门闩）：
                // 事件不能就这样丢掉，放回待办让下一个 tick 重试（R2 审查 P2）。
                if (chatBusy) {
                    pendingAutonomy = pending
                    appendAppLog("管家自主检查：上一轮还没结束，稍后重试（" + pending.planTitle + "）")
                } else {
                    appendAppLog("管家自主检查没跑成：" + pending.planTitle)
                }
                return
            }
            // 只挂了一张提问卡、没有正文也算「有话要说」（E-24：卡会落盘）。
            if (outcome.rested || (outcome.text.isBlank() && outcome.asked == null)) return
            // 用户没真在看这段会话（不在对话页/窗口失焦/看的是别的会话）：留未读红点。
            if (!isViewingChat(StewardRuntime.STEWARD_SESSION_ID)) {
                markChatUnread(StewardRuntime.STEWARD_SESSION_ID)
            }
            if (!windowFocused) {
                notifyWithTarget(
                    "管家",
                    outcome.text.take(80).ifBlank { "管家给你留了一个选择，打开对话看看。" },
                    NotifyTarget.Chat,
                )
            }
        } finally {
            autonomyPlanId = null
            autonomyPlanTitle = ""
            autonomyRested = false
        }
    }

    // ---- 早间自动重排 ----

    /**
     * 每天早上第一次打开应用（或第一个 ticker）时，若有逾期，让管家算一遍今天怎么补。
     *
     * 只做「提建议」：真正的重排要用户点选项后的普通轮才写。同一天只跑一次。
     */
    private suspend fun maybeRunMorningRearrange() {
        if (planTreeEnabled) return
        if (!::stewardStore.isInitialized || !::clock.isInitialized) return
        if (chatBusy) return
        val service = learningPlan() ?: return
        val today = clock.today()
        if (lastMorningRearrangeDay == today.toString()) return
        val checkpoints = stewardStore.checkpoints()
        if (checkpoints.lastRearrangeDay == today.toString()) {
            lastMorningRearrangeDay = today.toString()
            return
        }
        val planId = planFocusId ?: runCatching { service.activePlanId() }.getOrNull() ?: return
        val state = runCatching { service.planState(planId) }.getOrNull() ?: return
        if (planIsComplete(service, planId)) return
        val overdue = runCatching { service.overdue(planId, today.toString()) }.getOrNull() ?: return
        val overdueCount = overdue.thisWeek.size + overdue.backlog.size
        if (overdueCount == 0) return
        val config = LlmConfigLoader.load(home)
        if (llmOverride == null && (config == null || config.apiKey.isBlank())) {
            appendAppLog("早间自动重排：没有配置模型，跳过")
            return
        }
        // 先记日期再启动：同一天失败也不反复刷模型（ticker 每 60s 一次）。
        lastMorningRearrangeDay = today.toString()
        appendAppLog("早间重排：plan=$planId overdue=$overdueCount")
        runCatching { stewardStore.saveCheckpoints(checkpoints.copy(lastRearrangeDay = today.toString())) }
            .onFailure { appendAppLog("记录早间重排日期失败：$it") }
        chatScope.launch {
            try {
                runMorningRearrangeTurn(planId, state.title, overdue)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                appendAppLog("早间自动重排失败：" + (error.message ?: error::class.simpleName))
            }
        }
    }

    private suspend fun runMorningRearrangeTurn(
        planId: String,
        planTitle: String,
        overdue: OverdueView,
    ) {
        ensureStewardSession()
        // E-19：不再 openChat 把用户正在看的会话切走；只往管家会话追加存储行。
        val outcome = runBackgroundTurn(
            StewardRuntime.STEWARD_SESSION_ID,
            morningRearrangeBrief(planId, planTitle, overdue),
            autonomy = false,
            morningRearrange = true,
        )
        if (!outcome.ok) return
        // 这一轮可能只挂出 ask_choices、没有正文——也算「建议已发出」（E-24：卡会落盘）。
        val offeredChoices = outcome.asked != null
        if (offeredChoices) awaitingMorningConfirmation = true
        if (outcome.text.isBlank() && !offeredChoices) return
        val notice = outcome.text.ifBlank { "早间重排建议已挂出，打开对话选一下。" }
        if (!isViewingChat(StewardRuntime.STEWARD_SESSION_ID)) {
            markChatUnread(StewardRuntime.STEWARD_SESSION_ID)
        }
        if (!windowFocused) notifyWithTarget("管家", notice.take(80), NotifyTarget.Chat)
    }

    private fun morningRearrangeBrief(planId: String, planTitle: String, overdue: OverdueView): String = buildString {
        append("（早间自动重排，不是用户发来的对话；用户刚打开应用）\n")
        append("今天是 ").append(overdue.today).append("，当前计划：").append(planTitle).append("。\n")
        append("逾期：本周 ").append(overdue.thisWeek.size).append(" 项、更早欠账 ")
            .append(overdue.backlog.size).append(" 项；每天参考 ").append(overdue.dailyMinutes).append(" 分钟。\n")
        overviewNote(planId)?.let { append(it).append("\n") }
        append("先用 read_plan（include 带 summary、week、overdue）看现状，再用 rearrangeExtraMinutes ")
        append("（0 / 15 / 30 / 45）读重排预览；挑一个方案，说清今天多投多少、补的内容排到哪天、")
        append("原来的哪些任务会被整体后移、有几项顺延到下周，然后用 ask_choices 给 2–3 个选项。\n")
        append("本轮只读，不要声称已经排好；用户点选项后的下一轮才会真的改。")
        append("如果没有逾期或不需要移动，直接结束，不要发消息。")
    }

    /** 计划概况的几句话，给早间 brief 补足上下文。 */
    private fun overviewNote(planId: String): String? {
        val service = runCatching { learningPlan() }.getOrNull() ?: return null
        val stages = runCatching { service.stages(planId) }.getOrDefault(emptyList())
        if (stages.isEmpty()) return "这份计划还没有阶段，按整份计划处理。"
        // 阶段与周解绑后按主题进度找当前阶段：第一个没完成的；老计划（没有主题）看 done/total。
        val current = stages.firstOrNull { !it.complete } ?: stages.lastOrNull()
        return current?.let {
            val detail = if (it.topics.isNotEmpty()) {
                "完成 " + it.done + "/" + it.total + "，主题 " + it.topics.count { topic -> topic.complete } +
                    "/" + it.topics.size
            } else {
                "完成 " + it.done + "/" + it.total
            }
            "当前阶段：" + it.name + "（" + detail + "）。"
        }
    }

    /** 自主检查的「用户请求」：只交代发生了什么，判断留给模型。 */
    private fun autonomyBrief(pending: PendingAutonomy): String = buildString {
        append("（自主检查触发，不是用户发来的对话；用户现在没有在跟你说话）\n")
        append("用户刚完成了「").append(pending.unitTitle.ifBlank { "一个单元" }).append("」，")
        append("当前计划：").append(pending.planTitle).append("。\n")
        when (pending.event.kind) {
            AutonomyEventKind.StageDone -> {
                append("事件：阶段「").append(pending.event.stage?.name ?: "这一阶段").append("」已经完成。\n")
            }
            AutonomyEventKind.PlanDone -> append(
                "事件：整份计划已经完成。这份计划保持完成状态，不再往里面追加单元、不再排周、不再改节奏；" +
                    "如果用户要继续，只能是新开一份计划（create_learning_plan / research_plan，可挂到同一目标）。\n",
            )
        }
        if (pending.evidence.isNotEmpty()) {
            append("完成瞬间的数据：\n")
            pending.evidence.forEach { append("- ").append(it).append("\n") }
        }
        append("\n先读现状，再自己判断这一轮值不值得开口、说什么。")
        append("本轮工具集只有只读工具、ask_choices、propose_practice 和 rest；")
        append("任何计划/任务的修改都只能写成建议 + 选项，用户点了选项后的下一轮普通对话才会真的执行。")
        append("如果是通识课且有匹配练习，可以挑一道推练习卡；")
        append("如果计划已完成，读记忆目标、学习数据和知识网络，调研下一步，给「下一步方案 + 2–3 个选项」；")
        append("方案必须是新计划的方案——旧计划已完成，不要建议在原计划上继续加；")
        append("如果只是阶段完成、后面还有安排，就看下一阶段要不要调整，只有确实值得说才开口；")
        append("如果没有值得说的事，直接调用 rest，不要为了说话而说话。")
    }

    private fun autonomyEvidence(event: AutonomyEvent, unitTitle: String): List<String> = buildList {
        if (unitTitle.isNotBlank()) add("刚完成的单元：" + unitTitle)
        event.stage?.let { stage ->
            add(
                "阶段：" + stage.name + "（第 " + stage.weekStart + "–" + stage.weekEnd +
                    " 周，" + stage.done + "/" + stage.total + "）",
            )
            if (stage.focus.isNotBlank()) add("阶段重点：" + stage.focus)
        }
        if (event.planDone) add("整份计划的所有阶段都已完成，待安排池为空。")
    }

    /** 自主检查读学习现状：计划、阶段、待安排池、每天投入、练习掌握度。 */
    private fun autonomyLearningOverview(): String {
        val service = runCatching { learningPlan() }.getOrNull()
            ?: return "学习计划库还没打开，暂时读不到学习数据。"
        val plans = runCatching { service.plans() }.getOrDefault(emptyList())
        if (plans.isEmpty()) return "还没有学习计划。"
        val activeId = runCatching { service.activePlanId() }.getOrNull()
        return buildString {
            append("学习现状（共 ").append(plans.size).append(" 份计划）：")
            for (plan in plans) {
                append("\n\n计划：").append(plan.title)
                append("（").append(plan.status)
                append(if (plan.id == activeId) "，当前活跃" else "")
                append("）")
                val state = runCatching { service.planState(plan.id) }.getOrNull()
                val daily = state?.dailyMinutes
                if (daily != null && daily > 0) append("；每天约 ").append(daily).append(" 分钟")
                val pool = runCatching { service.pool(plan.id) }.getOrDefault(emptyList())
                append("；待安排 ").append(pool.size).append(" 条")
                val stages = runCatching { service.stages(plan.id) }.getOrDefault(emptyList())
                if (stages.isEmpty()) {
                    append("\n- 还没有阶段划分")
                } else {
                    for (stage in stages) {
                        append("\n- 阶段「").append(stage.name).append("」")
                        append(" ").append(stage.weekStart).append("–").append(stage.weekEnd)
                        append("：").append(stage.done).append("/").append(stage.total)
                        if (stage.total > 0 && stage.done >= stage.total) append("（已完成）")
                        if (stage.focus.isNotBlank()) append("；重点：").append(stage.focus)
                    }
                }
            }
            val mastery = summarizeMastery(practiceAttempts, limit = 6)
            if (mastery.isNotEmpty()) {
                append("\n\n练习掌握度：")
                mastery.forEach { m ->
                    append("\n- ").append(m.subject).append("：").append(m.correct).append("/").append(m.attempts)
                }
            }
        }
    }

    /**
     * 自主检查读知识网络。
     *
     * 口径由用户定：笔记/概念默认表示「已经了解、基本掌握」，这里是能力证据与已覆盖范围，
     * 不是待学清单；推荐应当向上、向外（项目、进阶、整合、输出），而不是重复已记下来的内容。
     */
    private fun autonomyKnowledgeOverview(keyword: String): String {
        if (!::knowledgeStore.isInitialized) return "知识库还没打开。"
        val notes = runCatching { knowledgeStore.allNotes() }.getOrDefault(emptyList())
        if (notes.isEmpty()) return "知识库还没有笔记。"
        val concepts = runCatching { ConceptMetaStore(home).load() }.getOrDefault(emptyMap())
        val graphStore = runCatching { KnowledgeGraphStore(home, clock) }.getOrNull()
        val user = runCatching { graphStore?.loadUser() }.getOrNull() ?: GraphUserData.Empty
        val cache = runCatching { graphStore?.loadCache() }.getOrNull() ?: GraphAiCache.Empty
        val graph = runCatching { buildKnowledgeGraph(notes, concepts, user, cache) }.getOrNull()
        val index = runCatching { knowledgeStore.conceptIndex(notes) }.getOrDefault(emptyList())
        return buildString {
            append("知识网络（这些默认表示用户已经了解、基本掌握，用它们当能力证据）：")
            append("\n笔记 ").append(notes.size).append(" 篇，概念 ").append(index.size).append(" 个")
            graph?.let {
                val stats = it.stats
                append("；分类 ").append(stats.categoryCount)
                    .append(" 个（根分类 ").append(stats.rootCategoryCount).append("）")
                    .append("；已归类概念 ").append(stats.classifiedCount)
                    .append("，未归类 ").append(stats.unclassifiedCount)
                    .append("；关系边 ").append(stats.relationEdgeCount)
            }
            val recent = notes.sortedByDescending { it.updatedAt }.take(6)
            if (recent.isNotEmpty()) {
                append("\n最近笔记：")
                recent.forEach { note ->
                    append("\n- ").append(note.title)
                    if (note.concepts.isNotEmpty()) append("（").append(note.concepts.joinToString("、").take(80)).append("）")
                }
            }
            val top = index.sortedByDescending { it.mentionCount }.take(8)
            if (top.isNotEmpty()) {
                append("\n高频概念：")
                top.forEach { concept ->
                    append("\n- ").append(concept.name).append("（提及 ").append(concept.mentionCount).append(" 次）")
                }
            }
            val key = keyword.trim()
            if (key.isNotEmpty()) {
                val matchedNotes = notes.filter {
                    it.title.contains(key, ignoreCase = true) || it.body.contains(key, ignoreCase = true)
                }.take(5)
                val matchedConcepts = index.filter { it.name.contains(key, ignoreCase = true) }.take(5)
                append("\n关键词「").append(key).append("」匹配：笔记 ").append(matchedNotes.size).append(" 篇")
                matchedNotes.forEach { append("\n- 笔记：").append(it.title) }
                if (matchedConcepts.isNotEmpty()) {
                    append("\n- 概念：").append(matchedConcepts.joinToString("、") { it.name })
                }
            }
        }
    }

    /** 自主检查联网查资料：复用调研网关，只读，不建计划。 */
    private suspend fun autonomySearchWeb(query: String, limit: Int): String {
        val q = query.trim()
        if (q.isEmpty()) return "search_web 需要 query（要搜什么）。"
        val config = LlmConfigLoader.load(home) ?: return "没有配置模型，无法联网搜索。"
        if (llmOverride == null && config.apiKey.isBlank()) return "没有配置 API key，无法联网搜索。"
        val gateway = createWebResearch(config) ?: return "联网搜索不可用（当前环境没有可用的网络/接口）。"
        val sources = runCatching { gateway.gather(q) }.getOrNull() ?: return "没有搜到可用资料。"
        return buildString {
            append("搜索「").append(q).append("」的结果（外部资料，只作参考，不要整段照搬）：")
            sources.hits.take(limit).forEach { hit ->
                append("\n- ").append(hit.title)
                if (hit.url.isNotBlank()) append("｜").append(hit.url)
                if (hit.summary.isNotBlank()) append("\n  ").append(hit.summary.take(220))
            }
            sources.pages.take(2).forEach { page ->
                append("\n\n正文摘录（").append(page.url).append("）：\n").append(page.markdown.take(1200))
            }
        }
    }

    /** 自主检查在题库里搜题：只返回 id/科目/题干，让模型自己挑。 */
    private fun autonomySearchExercises(keyword: String, subject: String, limit: Int): String {
        if (examBank.isEmpty) return "题库为空：把题库文件放到 <home>/exams/ 后再试。"
        val key = keyword.trim()
        val subj = subject.trim()
        val hits = examBank.search(key)
            .filter { subj.isBlank() || it.subject.contains(subj, ignoreCase = true) }
            .take(limit)
        if (hits.isEmpty()) {
            val what = listOf(key, subj).filter { it.isNotBlank() }.joinToString(" ")
            return "题库里没有匹配「" + what + "」的题。"
        }
        return buildString {
            append("题库匹配 ").append(hits.size).append(" 道：")
            hits.forEach { exercise ->
                append("\n- ").append(exercise.id).append("｜").append(exercise.subject)
                    .append("｜").append(exercise.course).append("｜").append(exercise.stem.take(80))
            }
        }
    }

    /** 自主检查按学习内容推荐题：错题优先、没做过次之。 */
    private fun autonomyRecommendExercises(text: String, limit: Int): String {
        if (examBank.isEmpty) return "题库为空：把题库文件放到 <home>/exams/ 后再试。"
        val query = text.trim()
        if (query.isEmpty()) return "recommend_exercises 需要 text（计划/阶段/单元名）。"
        val picks = examBank.recommendFor(text = query, attempts = practiceAttempts, limit = limit)
        if (picks.isEmpty()) return "题库里没有匹配「" + query + "」的题。"
        return buildString {
            append("按「").append(query).append("」推荐 ").append(picks.size).append(" 道：")
            picks.forEach { exercise ->
                append("\n- ").append(exercise.id).append("｜").append(exercise.subject)
                    .append("｜").append(exercise.course).append("｜").append(exercise.stem.take(120))
                masteryOf(practiceAttempts, exercise.subject)?.let { m ->
                    append("（该科 ").append(m.correct).append("/").append(m.attempts).append("）")
                }
            }
        }
    }

    /**
     * 自主检查推一张练习卡：轮内直写当前会话，不走 [appendStewardLine]。
     *
     * 那一层有 `chatBusy` 门闩，本来就是为了挡住「轮外往会话里插话」；这一轮自己正在跑，
     * 走它必然失败。卡本身只是一次提议：用户接受才进练习页，不改计划、不记完成。
     */
    private fun autonomyProposePractice(exerciseId: String, title: String, detail: String): String {
        val exercise = examBank.get(exerciseId.trim())
            ?: return "题库里没有 id 为「" + exerciseId + "」的题；先用 search_exercises / recommend_exercises 查真实 id。"
        if (proposedPracticeExerciseIds.contains(exercise.id)) return "这道题已经提过了，换一道或直接收尾。"
        val alreadyInChat = chat.any {
            it.practiceProposal?.exerciseId == exercise.id && it.practiceState == PracticeProposalState.Open
        }
        if (alreadyInChat) return "会话里已经有一张这道题的练习卡了。"
        val now = clock.nowMs()
        val proposal = PracticeProposal(
            id = "practice-" + now + "-" + exercise.id,
            planId = autonomyPlanId ?: learningPlanId.orEmpty(),
            planTitle = autonomyPlanTitle.ifBlank { "这个计划" },
            subject = exercise.subjectLabel,
            exerciseId = exercise.id,
            title = title.trim().ifBlank { "这一阶段学完了，练一道题？" },
            detail = detail.trim().ifBlank { exercise.stem.take(100) },
        )
        chat += ChatLine(
            nextChatLineId++,
            ChatRole.Assistant,
            // E-35：标题由卡片自己渲染，这一行不再重复一遍标题。
            "",
            now,
            practiceProposal = proposal,
        )
        proposedPracticeExerciseIds += exercise.id
        return "已把练习卡放进当前管家会话（用户接受后才进练习页）。"
    }

    var tasks by mutableStateOf<List<Task>>(emptyList())
        private set

    var summary by mutableStateOf(PlanSummary())
        private set

    var goal by mutableStateOf<Plan?>(null)
        private set

    var pluginInfos by mutableStateOf<List<PluginInfo>>(emptyList())
        private set

    /**
     * 每次刷新加一。模板卡片拿它当「该重新求值了吗」的信号。
     *
     * 这是**轮询方案的一部分**，不是最终形态：真实产品里应该由领域层发变更通知，
     * 渲染层订阅。但先让它动起来  一个每秒更新一次的假信号，
     * 比一个永远不会更新的真架构更早暴露问题。
     */
    var tick by mutableStateOf(0)
        private set

    /** 被停用的插件。它们不加载，但随时能启用回来。 */
    var disabledPlugins by mutableStateOf<Set<PluginId>>(emptySet())
        private set

    /**
     * 卡片布局：每个挂载点一组行，行里按插件排。
     *
     * 宿主原来只会一张张往下叠 —— 「把三个插件横着排」这种请求，插件再强也做不到，
     * 因为布局不在它手里。现在布局是一份用户（或 agent）可以改的数据，见 [LayoutStore]。
     */
    var cardLayout: Map<ExtensionPointId, List<List<SlotCell>>> by mutableStateOf(emptyMap())
        private set

    private lateinit var layoutStore: LayoutStore

    /**
     * 界面偏好：配色、密度、卡片外观、圆角、字号。
     *
     * 宿主原来把样式写死在 MaterialTheme 默认值里 —— 用户说「优化一下界面」，
     * agent 只能回答「做不到」。现在样式是一份可改的数据，见 [UiPrefs]；
     * agent 的改法在 [UiStyleTools]，翻译成主题在 [AppTheme]。
     */
    var uiPrefs: UiPrefs by mutableStateOf(UiPrefs())
        private set

    private lateinit var uiPrefsStore: UiPrefsStore

    /**
     * Markdown 快捷键的用户覆盖（commandId → 平台无关 label；空串 = 解绑）。
     *
     * 只存「与默认不同」的项，落盘在 `<home>/markdown.json`（见 [MarkdownKeyStore]）。
     * 编辑器与页头「菜单」都从这里取生效键位（[markdownBindings]），不再直接读全局默认表。
     */
    var markdownKeys: Map<String, String> by mutableStateOf(emptyMap())
        private set

    private lateinit var markdownKeyStore: MarkdownKeyStore

    /** 生效键位 = 17 条默认 + 用户覆盖；设置页也用它算「当前键帽」。 */
    internal val markdownBindings: List<MarkdownBinding>
        get() = effectiveMarkdownBindings(markdownKeys)

    /**
     * 学习节奏偏好：用户对自己「一天能投多少」的估计。
     *
     * 和 [uiPrefs] 分开存（`study.json`）：那个决定界面长什么样，这个决定计划怎么排。
     */
    var studyPrefs: StudyPrefs by mutableStateOf(StudyPrefs())
        private set

    private lateinit var studyPrefsStore: StudyPrefsStore

    /**
     * 插件「上次用」的记录：插件 id → 毫秒时间戳。
     *
     * 只记用户真做过的动作（应用主题、启用插件），不记推断 —— 见 [PluginUsageStore]。
     * 用 mutableStateMap 而不是普通 Map：插件页悬停时要立刻看到新时间，不能等重启。
     */
    internal val pluginUsage = mutableStateMapOf<String, Long>()

    private lateinit var pluginUsageStore: PluginUsageStore

    /** 记一次「用过了」。没有 store 时（测试/预览）只更新内存。 */
    internal fun notePluginUsed(id: String) {
        if (id.isBlank()) return
        val now = System.currentTimeMillis()
        pluginUsage[id] = now
        if (::pluginUsageStore.isInitialized) pluginUsageStore.save(pluginUsage)
        tick += 1
    }

    internal fun lastUsedAt(id: String): Long? = pluginUsage[id]

    /** 这个插件有没有提供主题（决定插件页要不要显示「应用主题」相关提示）。 */
    fun pluginProvidesTheme(id: String): Boolean =
        themeOptions().any { it.first.startsWith(id + "/") }

    /** 当前主题是不是这个插件提供的。 */
    fun themeIsActiveFrom(id: String): Boolean =
        id.isNotBlank() && uiPrefs.theme.startsWith(id + "/")

    /**
     * 单个插件的卡片样式覆盖：用户说「心情打卡换成填充底，别的别动」时走这里。
     *
     * 没点名的插件不出现在这个 map 里，渲染时回到 [uiPrefs] 的全局卡片样式 ——
     * 跟布局一样：偏好只影响被点名的那一张，不做连带修改。
     */
    var pluginCardStyles: Map<PluginId, PluginCardStyle> by mutableStateOf(emptyMap())
        private set

    private lateinit var pluginStyleStore: PluginStyleStore

    /** 渲染时按 owner 查覆盖；没设过返回 null，让 SlotCard 落回全局样式。 */
    fun pluginCardStyle(owner: PluginId?): DynamicCardStyle? {
        val style = owner?.let { pluginCardStyles[it] } ?: return null
        val radius = (style.radius ?: uiPrefs.radius).coerceIn(0, 24)
        return when (style.card) {
            "flat" -> DynamicCardStyle(border = false, radius = radius.dp)
            "filled" -> DynamicCardStyle(border = false, filled = true, radius = radius.dp)
            "bento" -> DynamicCardStyle(border = true, radius = radius.coerceAtMost(4).dp, hardShadow = true)
            else -> DynamicCardStyle(border = true, radius = radius.dp)
        }
    }

    /** 给 agent 的 hand：把某个插件的卡片换成 bordered / flat / filled，可带圆角。 */
    fun setPluginCardStyle(pluginId: String, card: String? = null, radius: Int? = null): String {
        val id = PluginId(pluginId.trim())
        val known = pluginInfos.firstOrNull { it.manifest.id == id }
        if (known == null) {
            val names = pluginInfos.joinToString("、") { it.manifest.id.value }
            return "没有这个插件：" + pluginId + if (names.isBlank()) "" else "。现在装着的是：" + names
        }
        if (card != null && card !in PLUGIN_CARDS) {
            return "卡片样式只认 " + PLUGIN_CARDS.joinToString(" / ") + "，不认「" + card + "」"
        }
        val old = pluginCardStyles[id] ?: PluginCardStyle()
        val next = PluginCardStyle(
            card = card ?: old.card,
            radius = if (radius == null) old.radius else radius,
        ).normalized()
        pluginCardStyles = pluginCardStyles + (id to next)
        if (::pluginStyleStore.isInitialized) pluginStyleStore.save(pluginCardStyles)
        tick += 1
        return "把 " + id.value + "（" + known.manifest.name + "）的卡片改成 " + next.card +
            (next.radius?.let { "，圆角 " + it + "dp" } ?: "，圆角跟随全局")
    }

    /**
     * 插件贡献出来的主题包（L2）。key 用 "<插件id>/<主题id>"：
     * 插件 id 全仓唯一，主题 id 只在插件内唯一，拼起来就不会撞。
     *
     * 为什么主题要跟着插件走：主题的来历、许可、版本、卸载清理全都由插件体系兜着，
     * 宿主不用再发明一套「主题市场」。插件停用/删除，它的主题自然一起消失。
     */
    fun themeOptions(): List<Pair<String, String>> {
        val contributions = runCatching {
            kernel.extensions.contributionsAt(KernelPoints.Theme)
        }.getOrElse { return emptyList() }
        val themes = contributions.mapNotNull { contribution ->
            val theme = contribution.value as? ThemeContribution ?: return@mapNotNull null
            Triple(contribution.owner.value + "/" + theme.id, theme.name, contribution.owner.value)
        }
        return themes.map { (key, name, owner) ->
            // 界面上只显示主题名：插件 ID 是身份证号，不是给人读的
            //（评审 S6：「Bento（dev.bento.shift）」把实现细节漏到了设置页）。
            // 只有两个插件给同名主题时才拿 owner 消歧——否则用户根本分不清。
            val duplicated = themes.count { it.second == name } > 1
            key to if (duplicated) name + "（" + owner + "）" else name
        }
    }

    fun themeContribution(key: String): ThemeContribution? {
        val trimmed = key.trim()
        if (!trimmed.contains("/")) return null
        val owner = trimmed.substringBefore("/")
        val themeId = trimmed.substringAfter("/")
        if (owner.isBlank() || themeId.isBlank()) return null
        val contributions = runCatching {
            kernel.extensions.contributionsAt(KernelPoints.Theme)
        }.getOrElse { return null }
        return contributions.firstOrNull {
            it.owner.value == owner && (it.value as? ThemeContribution)?.id == themeId
        }?.value as? ThemeContribution
    }

    /** 当前主题的配色；没选主题（builtin）返回 null，由 AppTheme 落回配色方案。 */
    fun themeScheme(dark: Boolean): ColorScheme? {
        val key = uiPrefs.theme
        if (key.isBlank() || key == "builtin") return null
        val theme = themeContribution(key) ?: return null
        val scheme = themeSchemeOf(theme) ?: return null
        return if (dark) scheme.dark else scheme.light
    }

    /** 当前主题带的外壳参数（圆角/字族/缩放）；没有主题就是默认值。 */
    internal fun chromeStyle(): ChromeStyle = chromeOf(themeContribution(uiPrefs.theme))

    /** 数据/状态色：主题给了 extra 就用，没给就从配色方案推一组默认。 */
    internal fun extraColors(dark: Boolean): ExtraColors {
        val theme = themeContribution(uiPrefs.theme)
        val scheme = themeScheme(dark) ?: if (dark) darkSchemeFor(uiPrefs) else schemeFor(uiPrefs)
        return extraColorsOf(theme, dark, scheme)
    }

    /** 选主题：builtin 回配色方案；其它必须来自当前装着的插件、且校验通过。 */
    fun applyTheme(key: String): String {
        val trimmed = key.trim()
        if (trimmed.isBlank() || trimmed == "builtin") {
            return updateUiPrefs(uiPrefs.copy(theme = "builtin"))
        }
        val theme = themeContribution(trimmed)
        if (theme == null) {
            val options = themeOptions()
            val names = if (options.isEmpty()) {
                "。现在没有任何插件主题，只能用 builtin"
            } else {
                "。现在能选的是：" + options.joinToString("、") { it.second + "（" + it.first + "）" }
            }
            return "没有这个主题：" + trimmed + names
        }
        val problems = themeProblems(theme.light, theme.dark) + chromeProblems(theme) +
            extraProblems(theme.extra, theme.light)
        if (problems.isNotEmpty()) {
            return "主题「" + theme.name + "」不能用：" + problems.joinToString("；")
        }
        // 换到插件主题 = 这个插件被用了一次；插件页悬停显示的「上次用」就写在这里
        notePluginUsed(trimmed.substringBefore("/"))
        return updateUiPrefs(uiPrefs.copy(theme = trimmed))
    }

    /**
     * 插件卡片里的图片。
     *
     * 只认插件自己目录里的文件（边界见 [pluginAssetFile]），按「路径 + 修改时间」缓存：
     * 插件更新后换了图，缓存键也跟着变，不会拿旧图糊在新卡片上。
     * 解析不出来返回 null，界面降级成 alt 文字，不显示破图。
     */
    fun pluginImage(owner: PluginId?, ref: String): ImageBitmap? {
        if (owner == null) return null
        val file = pluginAssetFile(pluginsDir, owner, ref) ?: return null
        val key = file.absolutePath + "@" + file.lastModified()
        if (imageCache.containsKey(key)) return imageCache[key]
        val bytes = runCatching { file.readBytes() }.getOrNull()
        val bitmap = bytes
            ?.takeIf { looksLikeImage(it) }
            ?.let { raw -> HostPlatform.decodeImage(raw) }
        imageCache[key] = bitmap
        return bitmap
    }

    private val imageCache = mutableMapOf<String, ImageBitmap?>()

    /**
     * 回收站：已经删除、还在 7 天后悔期里的插件。
     *
     * 它和被停用的插件**必须分开显示**：停用是「暂时不用」，删除是「我不要了」。
     * 混在一张表里，用户会以为删除没生效（因为插件还在列表里）。
     */
    var recycleBin by mutableStateOf<List<RecycleEntry>>(emptyList())
        private set

    /** 见过的 manifest 缓存  插件被停用后就不在 plugins() 里了，但界面上还想显示它的名字。 */
    private val manifestCache = mutableMapOf<PluginId, PluginManifest>()

    /** 待用户回答的审批询问。非空时界面弹出确认框。 */
    var pendingApproval by mutableStateOf<ActionRequest?>(null)
        private set

    private var approvalAnswer: CompletableDeferred<Boolean>? = null

    val kernelErrors: List<KernelError> get() = kernel.errors

    /** 审计日志（最近的在后）。诊断页的「最近操作」就是它。 */
    val auditEntries: List<AuditEntry> get() = if (::kernel.isInitialized) kernel.audit.entries() else emptyList()

    fun answerApproval(allow: Boolean) {
        pendingApproval = null
        approvalAnswer?.complete(allow)
        approvalAnswer = null
    }

    /** 某个插件贡献了什么（卡片、服务）。点开详情才需要。 */
    fun contributionsOf(id: PluginId): List<Contribution> = kernel.extensions.contributionsOf(id)

    fun servicesOf(id: PluginId): List<ServiceBinding> = kernel.extensions.servicesOf(id)

    fun openPluginsFolder() {
        HostPlatform.openFolder(pluginsDir)
    }

    // ---------------------------------------------------------------- 学习计划（计划页）

    /**
     * 计划页的数据都在 `<trellis home>/plans/plan.db` 里，由 `:features:learning-process` 的实现负责。
     *
     * 界面这边**只**拿 view model：周卡片用 [MapView]，选中周用 [WeekView]，选中日再用 [DayView]。
     * 数字（还差几件、多少分钟）都由后端算好；页面里不做四则运算，也不自己拼文案。
     */
    private var learningPlanService: LearningPlanService? = null
    private var learningPlanId: String? = null

    internal var planWeekCards by mutableStateOf<List<PlanWeekCard>>(emptyList())
        private set

    /** 计划页左栏：所有计划（含归档），按「全部计划 → 每个计划」摆。 */
    var planAll by mutableStateOf<List<LearningPlanInfo>>(emptyList())
        private set

    /** 这一页正在看哪个计划；null = 跟 activePlanId 走。 */
    var planFocusId by mutableStateOf<String?>(null)
        private set

    // ---------------- 新「主题+行动」计划模块 ----------------

    /** 只有 dev flag 打开时才初始化；旧计划页在过渡期仍默认可用。 */
    internal lateinit var treePlanService: TreePlanService

    var planTreeEnabled by mutableStateOf(false)
        private set

    /** 新模块左栏：含归档计划；页面自己分组。 */
    var treePlanAll by mutableStateOf<List<TreePlanSummary>>(emptyList())
        private set

    var treePlanFocusId by mutableStateOf<TreePlanId?>(null)
        private set

    internal var treePlanSelection by mutableStateOf<Pair<TreePlanId, PlanNodeRef>?>(null)

    var treePlanSnapshot by mutableStateOf<TreePlanSnapshot?>(null)
        private set

    /** 新模块自己的页头提示，不和旧 planMessage 混用。 */
    var treePlanMessage by mutableStateOf<String?>(null)

    internal lateinit var treePlanDocStore: TreePlanDocStore

    /** 当前计划的 Markdown 文档；null = 没写过。 */
    var treePlanDoc by mutableStateOf<String?>(null)
        private set

    /** 计划的大类（显示用标签）：planId → 大类名。 */
    internal var planCategories by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private val planCategoryStore: PlanCategoryStore by lazy { PlanCategoryStore(home) }

    /** 笔记 → 计划联动的账本：机器自动完成的节点 + 用户屏蔽的节点。 */
    private val autoCompletionStore: AutoCompletionStore by lazy { AutoCompletionStore(home, clock) }
    private var autoCompletionLedger: AutoCompletionLedger? = null

    /** 计划页「AI 自动完成」列表里的记录（只含还生效的，按完成时间倒序）。 */
    internal var planAutoCompletions by mutableStateOf<List<AutoCompletionEntry>>(emptyList())
        private set

    /** 被撤销/屏蔽、以后不再自动完成的节点数。 */
    internal var planAutoCompletionBlockedCount by mutableStateOf(0)
        private set

    /** 还没被任何一周收进去的单元（节点池）：计划页上灰色的「待安排」。 */
    var planPool by mutableStateOf<List<PoolUnit>>(emptyList())
        private set

    /**
     * 「待安排」集合：池里的单元 + 还没铺到天的周里的单元。
     *
     * 周卡片只给「已排到天」的周用；没排的周不再各占一张卡，全都收进这一个集合，
     * 免得出现「卡片写待安排、里面又列着内容」这种自相矛盾的画面。
     */
    internal var planPendingNodes by mutableStateOf<List<PoolUnit>>(emptyList())
        private set

    /** 计划页右下：现在看的是「待安排」集合（true），还是某一周（false）。 */
    var planPendingSelected by mutableStateOf(false)
        private set

    /** 这个计划的「每天投入多少分钟」；没设就是 null（排程按 60 分钟兜底）。 */
    var planDailyMinutes by mutableStateOf<Int?>(null)
        private set

    /**
     * 逾期投影：本周已经过期还没做的节点（按路线顺序）+ 更早周欠下的单元。
     *
     * 只读，由 `overdue` 查询现算；计划页「待处理」卡片靠它渲染，不在这里做推荐。
     */
    var planOverdue by mutableStateOf<OverdueView?>(null)
        private set

    /**
     * 拖拽重排的侧栏是否展开。
     *
     * 两种打开方式：点标题旁的「重排」按钮；或者直接拖起某天里的一个节点（拖起来就把侧栏摊开，
     * 让用户能同时看到「还有哪些欠账」）。拖拽本身的状态在 `PlanRearrange.kt` 里。
     */
    var planRearrangeOpen by mutableStateOf(false)
        private set

    /**
     * 重排侧栏最近一次操作的提示（成功/失败）。
     *
     * 单独一个字段而不是复用 [planMessage]：这条提示要在 `refreshPlan()` 之后还看得见，
     * 而 planMessage 每次刷新都会清掉。开合侧栏时清空。
     */
    var planRearrangeHint by mutableStateOf<String?>(null)
        private set

    /** [planRearrangeHint] 是不是错误（UI 用它决定颜色）。 */
    var planRearrangeHintIsError by mutableStateOf(false)
        private set

    /**
     * 侧栏里可拖的节点数：本周逾期 + 更早欠账 + 待安排池（C-29）。
     *
     * 以前只算前两类，抽屉里明明还有「待安排」一段，按钮上却是「⇄ 重排 · 3」。
     * 现在三段同源（和 [PlanRearrangeDrawer] 里实际列出来的行一致）。
     */
    val planRearrangeCount: Int
        get() = planRearrangeTotalCount(
            thisWeek = planOverdue?.thisWeek?.size ?: 0,
            backlog = planOverdue?.backlog?.size ?: 0,
            pool = planPool.size,
        )

    /**
     * 计划设置弹窗是否打开。
     *
     * 这是「计划自己的属性」，不是全局设置：同一台机器上不同计划可以是不一样的每天投入，
     * 所以入口只放在计划页、只改当前这个计划。
     */
    var planSettingsOpen by mutableStateOf(false)
        private set

    /** 弹窗里正在编辑的每天投入（分钟）；打开时用当前值填。 */
    var planDailyDraft by mutableStateOf(60)
        private set

    /**
     * 计划设置弹窗里的错误文案（保存失败时显示在弹窗内部）。
     *
     * 为什么不用 [planMessage]：它是页面级的、渲染在周条一行小字里，弹窗打开时被 scrim
     * 盖住看不见；而且 [refreshPlan] 末尾会清空它——失败提示会闪一下就消失。
     */
    var planSettingsError by mutableStateOf<String?>(null)
        private set

    /**
     * 待办板上的「学习计划节点」：所有没结束的计划各一组。
     *
     * 和 [planPool] 的区别：那个只看当前聚焦的计划、只给计划页用；这个跨全部计划，
     * 是首页待办要摊出来的东西。
     *
     * 只摊今天到期和之前逾期的节点：还没排期的在计划页的「待安排」里，不占待办。
     */
    internal var todoPlanNodes by mutableStateOf<List<PlanNodeGroup>>(emptyList())
        private set

    /**
     * 今天已经在计划里勾掉的节点。
     *
     * 任务页勾完节点后，`todoPlanNodes` 会立刻把它摘掉——行凭空消失，用户不知道勾成功没有。
     * 所以任务页还留一张「今日完成」的小清单，勾完从待办挪到这里，而不是原地蒸发。
     */
    var todayDonePlanNodes by mutableStateOf<List<TodayDoneNode>>(emptyList())
        private set

    /**
     * 本周进度：本周排到天里的节点数、已经做完几件、估时合计。
     *
     * 首页右栏只需要这三个数，但「本周」和后端算的当前周必须是同一周——所以由
     * [refreshPlan] 统一从 `week(planId, state.week)` 取，而不是页面自己拿 planDays 猜。
     */
    var planWeekProgress by mutableStateOf<WeekProgress?>(null)
        private set

    /** 顶部标题：库里的计划名；没有计划时为 null。 */
    var planTitle by mutableStateOf<String?>(null)
        private set

    var planDays by mutableStateOf<List<WeekDay>>(emptyList())
        private set

    /** 当前选中周的队列（queue 模式）：节点不排到天，列表里做完一个就从这里消失。 */
    var planQueueUnits by mutableStateOf<List<dev.trellis.domain.plan.CommitmentUnitView>>(emptyList())
        private set

    /** day = 铺到天；queue = 周队列。 */
    var planScheduleMode by mutableStateOf("day")
        private set

    var planSelectedWeek by mutableStateOf<String?>(null)
    /** 上一次刷新时「今天」所在的 ISO 周：用来判断是否自然跨周（含调试 +1 周）。 */
    private var lastPlanTodayWeek: String? = null
        private set

    var planSelectedDay by mutableStateOf<String?>(null)
        private set

    var planDayView by mutableStateOf<DayView?>(null)
        private set

    /** 库打不开 / 读失败时的一句话；成功时清空。 */
    var planMessage by mutableStateOf<String?>(null)
        private set

    /**
     * 计划页的错误提示条：**不会**被 `refreshPlan()` 清掉，只有用户点关闭或下一次成功动作才消失。
     *
     * 为什么另建一个：[planMessage] 渲染在周条里的一行小字上，而且每次刷新末尾都清空；
     * 任何「先写错误再刷新」的路径都会让提示闪一下就没了（弹窗里的错误还会被 scrim 挡住）。
     */
    var planNotice by mutableStateOf<String?>(null)
        private set

    fun dismissPlanNotice() {
        planNotice = null
    }

    private fun reportPlanProblem(text: String) {
        planNotice = text
        planMessage = text
    }

    // ---------------------------------------------------------------- 计划文档
    // 「想法」层：先在文档里写目标、按周条目、待安排，再确认落进计划库。
    // 2026-11-15 起文档存在计划库同一张 SQLite 的 plan_doc 表（旧的 plans/docs 只做一次性导入），
    // 文档和节点是同一份真相；知识库里的计划文档页只读渲染。

    internal lateinit var planDocStore: PlanDocStore
    /** 建计划工作流的状态（job/job_step），跟计划库同一个 SQLite。 */
    internal lateinit var planWorkflowStore: PlanWorkflowStore
    internal lateinit var planSessionStore: PlanSessionStore

    /** 知识库里「计划文档」二级页当前打开的计划；非空时知识库页整页显示它。 */
    var planDocBrowseId by mutableStateOf<String?>(null)
        private set

    /**
     * 这一轮计划工作流要挂到回复上的文档链接（工具回调填，收尾时贴到这一轮的回复行）。
     *
     * 为什么不放工具结果里让模型转述：链接是界面元素，模型转述十有八九写坏 markdown；
     * 由宿主直接挂到这一轮，点一下就是真的跳转。
     */
    private var turnDocLinkId: String? = null
    private var turnDocLinkLabel: String? = null
    private var turnDocLinkWeek: String = ""

    /**
     * 计划工作流停在哪一段等确认（jobId to phase）。
     *
     * 只有 [consumePlanAdvanceConsent] 会读它 —— 用户点了「开始下一步」才把凭据交给工具，
     * 模型自己调 advance 是过不去的（见 PlanWorkflow.advance）。
     */
    private var planAdvanceGate: Pair<String, String>? = null
    private var planAdvanceConsented: Pair<String, String>? = null
    /** 段间确认卡的文案：流程还在等确认时补摆卡片，得用和第一次一样的问题/选项。 */
    private var planAdvanceQuestion: String = ""
    private var planAdvanceOptions: List<String> = emptyList()

    /** 用户点了继续：记下一次性凭据，等工具来领。 */
    private fun markPlanAdvanceConsent(choiceText: String) {
        if (choiceText.trim() == PlanWorkflow.ADVANCE_LABEL) {
            planAdvanceConsented = currentPlanAdvanceGate()
        }
    }

    /**
     * 有流程在等确认时，判断这句话是不是「同意继续」。
     *
     * 自然语言千变万化，白名单既脆又容易误判；这里多花一次「是/否」小调用换确定性：
     * 按钮原话直接放行（和点卡片同一个一次性凭据），「我要改一下 / 先不建」直接跳过，
     * 其余交给 [PlanWorkflow.confirmVerdictMessages]。凭据仍由工具来领，模型自己说「继续」不算。
     */
    private suspend fun confirmPlanAdvanceIfNeeded(text: String) {
        val gate = currentPlanAdvanceGate() ?: return
        val trimmed = text.trim()
        when {
            trimmed == PlanWorkflow.ADVANCE_LABEL -> planAdvanceConsented = gate
            trimmed == "我要改一下" || trimmed == "先不建" -> return
            planAdvanceReplyConfirmed(text) -> planAdvanceConsented = gate
        }
    }

    /** 判一句话是不是同意继续：一次是/否调用；没配模型、超时、解析失败都当 false。 */
    private suspend fun planAdvanceReplyConfirmed(text: String): Boolean {
        val config = LlmConfigLoader.load(home) ?: return false
        // 判一句是/否不值得开思考：关掉思考，输出就只剩那个 JSON。
        val llm = llmOverride ?: HttpLlmClient(config.copy(thinking = false))
        val question = planAdvanceQuestion.ifBlank { "这一段还没做完，要现在开始吗？" }
        val messages = PlanWorkflow.confirmVerdictMessages(question, planAdvanceOptions, text)
        val raw = withTimeoutOrNull(PLAN_CONFIRM_TIMEOUT_MS) {
            runCatching { llm.completeText(messages) }.getOrNull()
        } ?: return false
        return PlanWorkflow.parseConfirmVerdict(raw)
    }

    /**
     * 现在等确认的是哪一段。
     *
     * 优先用内存里摆卡时记下的；没有（换过会话 / 卡片丢了 / 重开应用）就从 job 表里现查 ——
     * 推进权本来就在 job 状态里，不该因为卡片没了就找不回入口。
     */
    private fun currentPlanAdvanceGate(): Pair<String, String>? {
        planAdvanceGate?.let { return it }
        val store = if (::planWorkflowStore.isInitialized) planWorkflowStore else return null
        val job = runCatching { store.latestOpen("plan_flow") }.getOrNull() ?: return null
        if (job.state != "awaiting_user") return null
        val phase = job.steps.firstOrNull { it.state == "running" }?.step ?: return null
        return job.id to phase
    }

    /**
     * 这一轮收尾时如果流程还在等确认、又没有卡片挂着，就把卡片补回来。
     *
     * 提问卡只渲染在「最后一轮」那条回复下面、而且不落盘：用户随口说句话、切一次会话，
     * 卡片就再也找不到了 —— 之前只能放弃重来。补摆用的是宿主记下的问题和固定选项。
     */
    private fun reofferPlanAdvanceIfWaiting() {
        if (chatBusy || chatAsk != null) return
        val gate = currentPlanAdvanceGate() ?: return
        planAdvanceGate = gate
        val question = planAdvanceQuestion.ifBlank { "这一段还没做完，要现在开始吗？" }
        val options = planAdvanceOptions.ifEmpty {
            listOf(PlanWorkflow.ADVANCE_LABEL, "我要改一下", "先不建")
        }
        offerChoices(question, options)
        // E-24 之后提问卡渲染在「行」上；宿主在轮外补摆的卡也必须挂到行，
        // 否则界面只剩底部「还有一问没答」，屏幕上没有卡可点（R2 审查 P1）。
        attachAskToLatestAssistantLine()
    }

    /** 把当前 [chatAsk] 挂到最后一条助手行并落盘（宿主在轮外补摆卡时用）。 */
    private fun attachAskToLatestAssistantLine() {
        val ask = chatAsk ?: return
        if (turnIsBackground) return
        val index = chat.indexOfLast { it.role == ChatRole.Assistant }
        if (index < 0) return
        val line = chat[index]
        chat[index] = line.copy(ask = ask, askState = AskState.Open, askAnswer = "")
        chatAskLineId = line.id
        persistChat()
    }

    /** 工具来领凭据：只放行一次，领完就清掉。 */
    private fun consumePlanAdvanceConsent(jobId: String, phase: String): Boolean {
        val ok = planAdvanceConsented == (jobId to phase)
        if (ok) {
            planAdvanceConsented = null
            planAdvanceGate = null
        }
        return ok
    }

    /**
     * 计划库打不开的**具体原因**（比 [planMessage] 短、给工具/诊断用）。
     *
     * 工具报的是它，AI 才能看到 `NoClassDefFoundError: java/sql/DriverManager` 这种细节，
     * 而不是只对用户说「打不开，你去修」。
     */
    internal var planDbError by mutableStateOf<String?>(null)
        private set

    /**
     * 最近一次节奏推进（当前聚焦的那个计划）：结算/补承诺/铺天各做了什么。
     *
     * 系统自动跑的，不经过模型；页面用它显示「上周完成 X/Y · 本周已排 N 个」这类报告，
     * 也可以在什么都没发生时保持安静（note 为空就当没有）。
     */
    internal var planRhythmReport by mutableStateOf<RhythmResult?>(null)
        private set

    /** 这次节奏推进里有没有值得说一声的动作；什么都没有就不打扰（保持页面安静）。 */
    internal val planRhythmHasNews: Boolean
        get() = planRhythmReport?.let { report ->
            report.settledWeeks.isNotEmpty() || report.reviewedWeeks.isNotEmpty() ||
                report.appendedWeeks.isNotEmpty() || report.scheduledWeeks.isNotEmpty() ||
                report.missed > 0 || report.carried > 0
        } == true

    fun dismissPlanRhythmReport() {
        planRhythmReport = null
    }

    /**
     * 当前选中周的复盘（后端 `review(planId, week)`）。
     *
     * 没生成过时后端返回 `state = "not_ready"`；这里只保留 ready 的，页面据此决定
     * 是显示复盘卡还是「生成复盘」按钮。
     */
    internal var planReview by mutableStateOf<ReviewView?>(null)
        private set

    /** 已经结束但还没生成复盘的那一周（`planState.pendingReviewWeek`）；null = 不欠复盘。 */
    internal var planPendingReviewWeek by mutableStateOf<String?>(null)
        private set

    /**
     * 计划阶段（后端 `stages(planId)`）：阶段条与右侧阶段进度栏的数据来源。
     *
     * 阶段是「整份计划按大纲切成的几段」，不是周：`weekStart..weekEnd` 是 ISO 周号区间，
     * 进度 `done/total` 由后端按承诺单元现算。读失败时退化成空表（页面隐藏阶段条），
     * 不把整页拖进错误态。
     */
    internal var planStages by mutableStateOf<List<StageView>>(emptyList())
        private set

    /**
     * 已经学完的计划：有阶段时阶段全完成，没有阶段时所有单元都做完；两种情况都要求待安排池为空
     * （与自主检查的 [AutonomyEventKind.PlanDone] 同一口径）。
     *
     * 计划页据此把它们收进「已完成」分组；用户仍可打开、继续操作，只读约束只针对 AGENT。
     */
    internal var completedPlanIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /**
     * 「今天可以把这一周总结先做了」的那一周（后端 `planState.reviewableWeek`）。
     *
     * 只在今天是本周最后一天、且本周还没复盘时给值；null = 现在不是总结的时机。
     * 页面据此在周复盘卡里显示「生成本周总结」。
     */
    internal var planReviewableWeek by mutableStateOf<String?>(null)
        private set

    private fun learningPlan(): LearningPlanService? {
        learningPlanService?.let { return it }
        val file = File(home, "plans/plan.db")
        return runCatching {
            // clock/zone 必须和页面、AI 工具同源：否则会出现「页面显示 W46、后端按 W44 结算」。
            LearningPlanStore.open(
                file.toPath(),
                clock = { clock.nowMs() },
                zone = clock.zone,
            )
        }
            .onFailure { error ->
                planDbError = describeFailure(error)
                planMessage = "计划库打不开：$planDbError"
                appendAppLog("计划库打开失败：" + error.stackTraceToString())
            }
            .getOrNull()
            ?.also {
                learningPlanService = it
                planDbError = null
                // 成功也留一行：诊断时能确认「库到底有没有打开过」，不然只能靠猜。
                appendAppLog("计划库已打开：" + file.absolutePath)
            }
    }

    /**
     * 把异常翻译成「人和模型都能看懂、能拿来判断下一步」的一句话。
     *
     * 不能只留 `java/sql/DriverManager` 这种类名：用户不知道那是什么，
     * AI 也得靠它判断到底是打包缺模块、文件坏了还是权限问题。
     */
    private fun describeFailure(error: Throwable): String = buildString {
        append(error::class.simpleName ?: "错误")
        error.message?.takeIf { it.isNotBlank() }?.let { append("：").append(it) }
        val text = (error::class.simpleName ?: "") + (error.message ?: "")
        if (error is LinkageError || text.contains("java/sql") || text.contains("DriverManager")) {
            append("（运行环境缺少 JDK 模块，最常见的是打包时漏了 java.sql；")
            append("开发模式用 ./gradlew :app:desktop:run 不受影响，打包版需要重新打包）")
        }
    }

    /** 追加到 `<home>/app.log`；日志本身失败不能影响主流程。 */
    private fun appendAppLog(line: String) {
        runCatching {
            File(home, "app.log").appendText(
                "[" + java.time.Instant.now() + "] " + line + "\n",
                Charsets.UTF_8,
            )
        }
    }

    // ---------------------------------------------------------------- 目标 / 项目（G-A1）

    /** 目标/项目（含归档；界面自己按 status 分组）。 */
    internal var goals by mutableStateOf<List<GoalView>>(emptyList())
        private set

    /** 目标页的一次性提示（失败原因 / 完成反馈）。 */
    internal var goalMessage by mutableStateOf<String?>(null)

    internal fun clearGoalMessage() {
        goalMessage = null
    }

    /** 重新读目标列表；计划页头部与目标页都靠它。 */
    internal fun refreshGoals() {
        val service = learningPlan() ?: run {
            goals = emptyList()
            return
        }
        runCatching { service.goals(includeArchived = true) }
            .onSuccess { goals = it }
            .onFailure {
                appendAppLog("目标读取失败：$it")
                goalMessage = "目标读不出来：$it"
            }
    }

    internal fun openGoalScreen() {
        clearGoalMessage()
        refreshGoals()
        currentTab = TAB_GOALS
    }

    internal fun closeGoalScreen() {
        currentTab = TAB_PLAN
    }

    private fun goalCommand(): CommandEnvelope = CommandEnvelope(
        commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
        actor = Actor.USER,
        planId = null,
        origin = "ui.goals",
    )

    internal fun createGoal(title: String, kind: String, intent: String, success: String, deadline: String?): String? {
        val service = learningPlan() ?: return null
        val result = service.createGoal(goalCommand(), title.trim(), kind, intent.trim(), success.trim(), deadline)
        if (!result.ok) {
            goalMessage = result.error?.message ?: "目标没建成。"
            return null
        }
        refreshGoals()
        goalMessage = "目标建好了：" + title.trim()
        return result.value?.goalId
    }

    internal fun setGoalStatus(goalId: String, status: String) {
        val service = learningPlan() ?: return
        val result = service.updateGoal(goalCommand(), goalId, status = status)
        goalMessage = if (result.ok) {
            "已" + if (status == "archived") "归档" else "恢复"
        } else {
            result.error?.message ?: "没改成。"
        }
        refreshGoals()
    }

    internal fun addGoalMilestone(goalId: String, title: String, deadline: String?) {
        val service = learningPlan() ?: return
        val result = service.addMilestone(goalCommand(), goalId, title.trim(), deadline)
        goalMessage = if (result.ok) "加了一条里程碑：$title" else (result.error?.message ?: "没加上。")
        refreshGoals()
    }

    internal fun completeGoalMilestone(milestoneId: String) {
        val service = learningPlan() ?: return
        val result = service.completeMilestone(goalCommand(), milestoneId)
        if (!result.ok) goalMessage = result.error?.message ?: "没勾上。"
        refreshGoals()
    }

    internal fun uncompleteGoalMilestone(milestoneId: String) {
        val service = learningPlan() ?: return
        val result = service.uncompleteMilestone(goalCommand(), milestoneId)
        if (!result.ok) goalMessage = result.error?.message ?: "没改回来。"
        refreshGoals()
    }

    internal fun removeGoalMilestone(milestoneId: String) {
        val service = learningPlan() ?: return
        val result = service.removeMilestone(goalCommand(), milestoneId)
        goalMessage = if (result.ok) "删掉了这条里程碑。" else (result.error?.message ?: "没删成。")
        refreshGoals()
    }

    /** 把计划挂到目标上；`goalId = null` 是解绑。 */
    internal fun linkPlanToGoal(planId: String, goalId: String?) {
        val service = learningPlan() ?: return
        val result = service.linkPlanToGoal(
            CommandEnvelope(
                commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                actor = Actor.USER,
                planId = planId,
                origin = "ui.goals",
            ),
            planId,
            goalId,
        )
        goalMessage = if (result.ok) {
            if (goalId == null) "计划解绑了。" else "计划挂到目标上了。"
        } else {
            result.error?.message ?: "没挂上。"
        }
        refreshGoals()
        refreshPlan()
    }

    /**
     * 给 AI 的诊断报告（`get_diagnostics` 工具读它）。
     *
     * 为什么这不是「给用户看的错误页」而是给模型看的：用户修不好 `java/sql/DriverManager`
     * 这种问题，AI 必须能自己看到「计划库为什么打不开 / 运行时缺哪个模块 / 最近日志」，
     * 再决定是重试、绕开，还是给出一个用户真能执行的修复动作。
     */
    internal fun diagnosticsReport(): String = buildString {
        appendLine("【Trellis 诊断】")
        appendLine("home：" + home.absolutePath)
        appendLine("Java：" + System.getProperty("java.version") + "（" + System.getProperty("java.vendor") + "）")
        appendLine("OS：" + System.getProperty("os.name") + " " + System.getProperty("os.version"))

        val planDb = File(home, "plans/plan.db")
        append("计划库：" + planDb.absolutePath + "（")
        append(if (planDb.isFile) "存在，" + planDb.length() + " 字节" else "不存在")
        appendLine("）")
        // 调一次 learningPlan()：没打开过会在这里重试，顺便刷新 planDbError。
        val planService = learningPlan()
        appendLine(
            "计划库状态：" + if (planService != null) "可打开" else "打不开" +
                (planDbError?.let { " —— $it" } ?: ""),
        )
        planDbError?.let { appendLine("计划库错误：" + it) }

        // JDBC / 网络 / 图像这些是「打包版最容易漏」的模块，逐个点名，别让模型猜。
        //
        // 手机上的检查项不一样：`java.net.http` 与 `javax.imageio` 在安卓上**本来就不存在**，
        // 它们的能力由 `HttpURLConnection` / `BitmapFactory` 顶替（见 HostPlatform）。
        // 照着桌面那份清单报「缺失 ← 就是它」，只会让模型去修一个不该修的东西。
        if (HostPlatform.isDesktop) {
            appendLine("JDK 模块自检：")
            listOf(
                "java.sql.DriverManager" to "java.sql（计划库/活动库的 SQLite 驱动）",
                "java.net.http.HttpClient" to "java.net.http（LLM / B 站请求）",
                "javax.imageio.ImageIO" to "java.desktop（截图）",
                "javax.net.ssl.SSLContext" to "java.base / java.net（HTTPS）",
            ).forEach { (className, label) ->
                // 用系统类加载器：这些类是 JDK 平台模块里的，不能挂在 StringBuilder 的类加载器上判断。
                val available = runCatching { Class.forName(className, false, ClassLoader.getSystemClassLoader()) }
                appendLine("  - " + label + "：" + if (available.isSuccess) "可用" else "缺失 ← 就是它")
            }
        } else {
            appendLine("平台自检：安卓 · 网络走 HttpURLConnection · 数据库走 SQLDroid · 截屏/点击/按键不支持（系统沙箱）")
        }

        appendLine("LLM 配置：" + if (LlmConfigLoader.load(home) != null) "已配置" else "未配置（对话不会调模型）")

        val activityDb = File(home, "activity/activity.db")
        appendLine("活动库：" + activityDb.absolutePath + "（" + if (activityDb.isFile) "存在" else "还没建" + "）")

        val logFile = File(home, "app.log")
        if (logFile.isFile) {
            val tail = runCatching {
                logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.takeLast(20)
            }.getOrDefault(emptyList())
            appendLine("app.log 最近 " + tail.size + " 行：")
            tail.forEach { appendLine("  | " + it.take(300)) }
        } else {
            appendLine("app.log：还没有（没有错误发生过）")
        }
    }.trimEnd()

    /**
     * 待办板要的节点：所有计划各算一遍。
     *
     * 计划页只关心聚焦的那一个计划，待办板要跨全部，所以单独查一遍。只问今天到期和之前
     * 逾期的那些（`openNodes` 自己按 `day <= 今天` 筛），还没排期的不进待办。
     * 单个计划读失败只让那一组缺失，不影响别的计划。
     */
    private fun collectTodoPlanNodes(service: LearningPlanService): List<PlanNodeGroup> = runCatching {
        val today = clock.today().toString()
        planNodeGroups(
            plans = planAll,
            today = today,
            openNodesOf = { id -> runCatching { service.openNodes(id, today) }.getOrDefault(emptyList()) },
        )
    }.getOrDefault(emptyList())

    /** 各计划「今天已完成的节点」：任务页勾完要能看见结果，不能勾完就消失。 */
    private fun collectTodayDonePlanNodes(service: LearningPlanService): List<TodayDoneNode> = runCatching {
        val today = clock.today().toString()
        planAll.filter { it.status != "ended" }.flatMap { plan ->
            runCatching { service.today(plan.id, today) }.getOrNull()
                // `occurrences` 只装 status=planned 的；做完的在 `completed` 里（含「安排在今天、
                // 之前就勾掉」的那些）。这里要的是「今天完成的」，所以读 completed。
                ?.completed
                ?.map { occurrence ->
                    TodayDoneNode(
                        planId = plan.id,
                        planTitle = plan.title,
                        occurrenceId = occurrence.id,
                        title = occurrence.title,
                        // completed 只带标题不带分钟；分钟数交给计划页看，这里不硬凑。
                        minutes = 0,
                    )
                }
                ?: emptyList()
        }
    }.getOrDefault(emptyList())

    /** 计划是否已经学完（有阶段：阶段全完成；无阶段：所有单元都做完；两种情况都要待安排池为空）；读失败按未完成处理。 */
    private fun planIsComplete(service: LearningPlanService, planId: String): Boolean {
        val stages = runCatching { service.stages(planId) }.getOrDefault(emptyList())
        val poolEmpty = runCatching { service.pool(planId) }.getOrDefault(emptyList()).isEmpty()
        // 没有阶段的计划（三天速通这类）没有阶段 done/total 可看，退回「所有单元都做过」。
        val unitProgress = if (stages.isEmpty()) {
            runCatching { service.unitProgress(planId) }.getOrDefault(UnitProgress())
        } else {
            UnitProgress()
        }
        return isPlanComplete(stages, poolEmpty, unitProgress)
    }

    /**
     * 进计划页、切周切天、写完一条之后都走这里：一次取齐整页要显示的 view model。
     *
     * @param focus 新建计划后要切过去的 planId（`PlanTools`/`ResearchTools` 落库后回调传入）。
     *   不传就沿用当前聚焦的计划 —— 用户手动切计划时走 [selectPlan]。
     */
    fun refreshPlan(focus: String? = null) {
        // 新计划模块下旧计划页/旧计划库不再刷新，避免后台节奏写旧数据。
        if (planTreeEnabled) return
        val service = learningPlan() ?: return
        if (focus != null) planFocusId = focus
        refreshGoals()
        runCatching {
            planAll = service.plans()
            // 完成态每次刷新现算：计划页的「已完成」分组、每周自动排周都要用；
            // 计划完成后 status 仍是 active，不能拿 status 当完成态。
            completedPlanIds = planAll.filter { planIsComplete(service, it.id) }.map { it.id }.toSet()
            // 先让计划自己往前滚（结算旧周 / 补下周承诺 / 铺天），再取待办与页面数据：
            // 否则今天新铺出来的节点要等下一次刷新才出现在待办板上。
            val rhythmReports = advancePlanRhythm(service, completedPlanIds)
            todoPlanNodes = collectTodoPlanNodes(service)
            todayDonePlanNodes = collectTodayDonePlanNodes(service)
            planCategories = planCategoryStore.load()
            val today = clock.today().toString()
            // 放弃过的计划只保留在左栏里，不再当默认焦点：先落最后一个活跃计划，
            // 没有活跃计划（全都放弃/结束了）才退回列表第一项。
            val planId = planFocusId?.takeIf { id -> planAll.any { it.id == id } }
                ?: service.activePlanId()
                ?: planAll.firstOrNull { it.status != "abandoned" }?.id
                ?: planAll.firstOrNull()?.id
            planFocusId = planId
            learningPlanId = planId
            if (planId == null) {
                planTitle = null
                planWeekCards = emptyList()
                planDays = emptyList()
                planQueueUnits = emptyList()
                planScheduleMode = "day"
                planDayView = null
                planPool = emptyList()
                planRhythmReport = null
                planOverdue = null
                planReview = null
                planPendingReviewWeek = null
                planStages = emptyList()
                planReviewableWeek = null
                planMessage = null
                return
            }
            planRhythmReport = rhythmReports[planId]
            val state = service.planState(planId)
            planPendingReviewWeek = state.pendingReviewWeek
            planReviewableWeek = state.reviewableWeek
            planDailyMinutes = state.dailyMinutes
            // 自然跨周（含 dev 的 +1 周）时页面跟着到新的一周：
            // 用户自己点过别的周就不动，只有还停在上一次的「今天这周」才跟随。
            val todayWeek = isoWeekOf(clock.today())
            val previousTodayWeek = lastPlanTodayWeek
            if (previousTodayWeek != null && previousTodayWeek != todayWeek) {
                val selected = planSelectedWeek
                if (selected == null || selected == previousTodayWeek) planSelectedWeek = todayWeek
            }
            lastPlanTodayWeek = todayWeek
            // 阶段是页面上的「计划形状」，读失败只丢阶段条，不把整页拖进错误态。
            planStages = runCatching { service.stages(planId) }.getOrElse { emptyList() }
            planOverdue = runCatching { service.overdue(planId, today) }.getOrNull()

            val map = service.map(planId)
            planTitle = map.planTitle.ifBlank { state.title }
            // 全部节点（跨计划）的完成情况：在下面按周取视图时顺带累加，不为进度多查一遍库。
            var allDone = 0
            var allTotal = 0
            fun countWeek(view: dev.trellis.domain.plan.WeekView) {
                view.days.forEach { weekDay ->
                    weekDay.items.forEach { item ->
                        allTotal += 1
                        if (item.status == "done") allDone += 1
                    }
                }
            }
            planWeekCards = map.weeks.mapIndexed { index, week ->
                val view = service.week(planId, week.week)
                countWeek(view)
                val units = view.commitment.units
                // 卡片第二行要「这一周在讲什么」：单元里出现最多的章节名，比承诺标签更具体。
                val chapter = units.groupingBy { it.chapter }.eachCount().maxByOrNull { it.value }?.key
                    ?: view.commitment.label
                PlanWeekCard(
                    week = week.week,
                    // 只给「第几周」，不把 2026-W44 这种 ISO 周号摆到台面上；具体日期在卡片底部。
                    label = "第 " + (index + 1) + " 周",
                    state = week.state,
                    scheduled = view.scheduled,
                    chapter = chapter,
                    units = units.map { it.title },
                    rangeLabel = view.rangeLabel,
                    unitCount = units.size,
                )
            }
            planPool = service.pool(planId)
            // 只把「还没被任何一周承诺收走」的单元摊进待安排：
            // 有承诺、只是还没铺到天的周现在是正常的「第 N 周」卡片，不再算进待安排，
            // 否则同一批单元会在灰卡和周卡里各出现一次。
            planPendingNodes = planPool
            if (planPendingSelected && planPendingNodes.isEmpty()) planPendingSelected = false
            // 选中的周可以是任何一张周卡：未来周还没铺天也能点开看它承诺了哪几个单元。
            val selectableWeeks = planWeekCards.map { it.week }
            val week = planSelectedWeek?.takeIf { w -> selectableWeeks.contains(w) }
                ?: state.week.takeIf { w -> selectableWeeks.contains(w) }
                ?: selectableWeeks.firstOrNull()
            planSelectedWeek = week
            if (week != null) {
                val weekView = service.week(planId, week)
                val days = weekView.days
                planScheduleMode = state.scheduleMode
                planQueueUnits = if (state.scheduleMode == "queue") weekView.commitment.units else emptyList()
                planDays = days
                val day = planSelectedDay?.takeIf { d -> days.any { it.day == d } }
                    ?: days.firstOrNull { it.today }?.day
                    ?: days.firstOrNull { it.items.isNotEmpty() }?.day
                    ?: days.firstOrNull()?.day
                planSelectedDay = day
                planDayView = day?.let { service.today(planId, it) }
                planReview = runCatching { service.review(planId, week) }.getOrNull()
                    ?.takeIf { review -> review.state == "ready" }
            } else {
                // 选中的计划还没有任何一周（空壳：research_plan 刚建完、还没排周）：
                // 周/天状态必须全部清空，否则页面会沿用上一份计划的天数据——
                // 表现成「头部写 0 周、周一却还挂着 6 件」，点开又说「这一天还没有排内容」。
                planDays = emptyList()
                planQueueUnits = emptyList()
                planSelectedWeek = null
                planSelectedDay = null
                planDayView = null
                planReview = null
            }
            // 首页右栏的完成情况：大数字对「所有未结束计划」，本周数字对后端「当前周」。
            planWeekProgress = runCatching {
                planAll.filter { it.status != "ended" && it.id != planId }.forEach { other ->
                    runCatching {
                        service.map(other.id).weeks.forEach { week -> countWeek(service.week(other.id, week.week)) }
                    }
                }
                val currentView = service.week(planId, state.week)
                val items = currentView.days.flatMap { it.items }
                val units = currentView.commitment.units
                val index = map.weeks.indexOfFirst { it.week == state.week }
                val queueMode = state.scheduleMode == "queue"
                WeekProgress(
                    label = if (index >= 0) "第 " + (index + 1) + " 周" else "本周",
                    done = if (queueMode) units.count { it.state == "done" } else items.count { it.status == "done" },
                    total = if (queueMode) units.size else items.size,
                    allDone = allDone,
                    allTotal = allTotal,
                    plannedMinutes = if (queueMode) {
                        units.filter { it.state == "done" }.sumOf { it.estimateMinutes }
                    } else {
                        items.filter { it.status == "done" }.sumOf { it.minutes }
                    },
                )
            }.getOrNull()
            planMessage = null
        }.onFailure { planMessage = "计划读不出来：" + (it.message ?: "未知原因") }
        // 屏幕使用/计时事实可能已经够让某个节点完成：刷新完再对一次账。
        // 演示口径：外部改了 activity.db 或计划库后切回计划页，也能自动补勾（不依赖归因那一刻的调用栈）。
        // [scheduleTimeReconcile] 用 [timeReconciling] 挡住「对账里 refreshPlan」的递归。
        scheduleTimeReconcile()
    }

    /**
     * 计划自己的节奏：对每个未结束的计划跑一次 `advanceRhythm`。
     *
     * 一次包含：结算已经结束的周、从「待安排」池里给本周/下周补承诺、生成周复盘、把周铺到天。
     * 这是系统自己的节奏（origin = scheduler），不经过模型；命令幂等，没有实际动作时后端不写库。
     * 单个计划失败只丢那一份节奏，不打断页面；下一次刷新还会再试。
     *
     * @return planId → 这次的推进结果（失败的为 null），页面挑当前聚焦的那个显示。
     */
    private fun advancePlanRhythm(
        service: LearningPlanService,
        completed: Set<String> = emptySet(),
    ): Map<String, RhythmResult> {
        val reports = mutableMapOf<String, RhythmResult>()
        // 已完成的计划不再跑节奏（结算/补承诺/复盘都是给「还在推进」的计划准备的）：
        // 学完的计划只需要被读，不需要宿主继续替它调度。
        planAll.filter { it.status != "ended" && it.id !in completed }.forEach { info ->
            val command = CommandEnvelope(
                commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                actor = Actor.SYSTEM,
                planId = info.id,
                origin = "scheduler",
            )
            runCatching { service.advanceRhythm(command, info.id) }
                .getOrNull()?.value?.let { reports[info.id] = it }
        }
        return reports
    }

    /** "2026-W44" → 那一周的周一。 */
    private fun isoWeekMonday(week: String): java.time.LocalDate? = runCatching {
        val year = week.substringBefore("-").toInt()
        val number = week.substringAfter("-W").toInt()
        java.time.LocalDate.of(year, 1, 4)
            .with(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR, number.toLong())
            .with(java.time.DayOfWeek.MONDAY)
    }.getOrNull()

    /** 今天所在的 ISO 周，比如 "2026-W44"（走注入时钟，开发者模式拨日期后跟着变）。 */
    private fun currentIsoWeek(): String = clock.isoWeek()

    // ---------------- 新「主题+行动」计划模块：运行时入口 ----------------

    private fun treePlanServiceOrNull(): TreePlanService? =
        if (planTreeEnabled && this::treePlanService.isInitialized) treePlanService else null

    /**
     * 取计划列表 + 当前计划快照。Step 2 只接计划级状态；主题/行动/里程碑的页面操作在后续步骤接。
     *
     * @param focus 新建/切换后要聚焦的计划；不传沿用当前焦点。
     */
    suspend fun refreshTreePlans(focus: TreePlanId? = null) {
        val service = treePlanServiceOrNull() ?: return
        if (focus != null) treePlanFocusId = focus
        runCatching {
            treePlanAll = service.plans(includeArchived = true)
            val current = treePlanFocusId?.takeIf { id -> treePlanAll.any { it.plan.id == id } }
                ?: treePlanAll.firstOrNull { !it.plan.isArchived }?.plan?.id
                ?: treePlanAll.firstOrNull()?.plan?.id
            if (treePlanSelection?.first != current) treePlanSelection = null
            treePlanFocusId = current
            treePlanSnapshot = current?.let { service.snapshot(it) }
            treePlanDoc = current?.let { treePlanDocStore.read(it) }
        }.onFailure {
            treePlanMessage = "计划库打不开：" + (it.message ?: "未知错误")
        }
    }

    suspend fun createTreeTheme(
        planId: TreePlanId,
        parentThemeId: TreeThemeId?,
        title: String,
    ): TreeThemeId? {
        val service = treePlanServiceOrNull() ?: return null
        return try {
            val theme = service.createTheme(planId, parentThemeId, title)
            treePlanMessage = "已新建主题「" + theme.title + "」"
            refreshTreePlans(planId)
            theme.id
        } catch (e: Exception) {
            treePlanMessage = "新建主题失败：" + (e.message ?: "未知错误")
            null
        }
    }

    suspend fun createTreeAction(
        planId: TreePlanId,
        themeId: TreeThemeId?,
        title: String,
    ): TreeActionId? {
        val service = treePlanServiceOrNull() ?: return null
        return try {
            val action = service.createAction(planId, themeId, title)
            treePlanMessage = "已新建行动「" + action.title + "」"
            refreshTreePlans(planId)
            action.id
        } catch (e: Exception) {
            treePlanMessage = "新建行动失败：" + (e.message ?: "未知错误")
            null
        }
    }

    internal suspend fun updateTreeNode(planId: TreePlanId, ref: PlanNodeRef, parent: TreeThemeId?, title: String): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            val snapshot = requireNotNull(service.snapshot(planId))
            when (ref.kind) {
                PlanNodeKind.THEME -> {
                    require(snapshot.themes.any { it.id.value == ref.id })
                    service.updateTheme(TreeThemeId(ref.id), parent, title)
                }
                PlanNodeKind.ACTION -> {
                    require(snapshot.actions.any { it.id.value == ref.id })
                    service.updateAction(TreeActionId(ref.id), parent, title)
                }
                PlanNodeKind.PLAN -> return false
            }
            refreshTreePlans(planId)
            focusRevision++
            treePlanMessage = "已修改「" + title.trim() + "」"
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            treePlanMessage = "修改失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun setTreeActionDone(actionId: TreeActionId, done: Boolean): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            service.setActionDone(actionId, done)
            refreshTreePlans(treePlanFocusId)
            true
        } catch (e: Exception) {
            treePlanMessage = "更新行动失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun saveTreePlanDoc(markdown: String, planIdArg: TreePlanId? = null): Boolean {
        val planId = planIdArg ?: treePlanFocusId ?: return false
        if (!this::treePlanDocStore.isInitialized) return false
        return try {
            treePlanDocStore.write(planId, markdown)
            if (planId == treePlanFocusId) treePlanDoc = markdown
            treePlanMessage = "计划文档已保存"
            true
        } catch (e: Exception) {
            treePlanMessage = "保存计划文档失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun createTreeMilestone(planId: TreePlanId, title: String): TreeMilestoneId? {
        val service = treePlanServiceOrNull() ?: return null
        return try {
            val milestone = service.createMilestone(planId, null, title)
            treePlanMessage = "已添加里程碑「" + milestone.title + "」"
            refreshTreePlans(planId)
            milestone.id
        } catch (e: Exception) {
            treePlanMessage = "添加里程碑失败：" + (e.message ?: "未知错误")
            null
        }
    }

    suspend fun setTreeMilestoneDone(milestoneId: TreeMilestoneId, done: Boolean): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            service.setMilestoneDone(milestoneId, done)
            refreshTreePlans(treePlanFocusId)
            true
        } catch (e: Exception) {
            treePlanMessage = "更新里程碑失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun selectTreePlan(planId: TreePlanId?) {
        treePlanMessage = null
        treePlanFocusId = planId
        refreshTreePlans()
    }

    suspend fun createTreePlan(title: String, goal: String = ""): TreePlanId? {
        val service = treePlanServiceOrNull() ?: return null
        return try {
            val plan = service.createPlan(title, goal)
            treePlanMessage = "已新建计划「" + plan.title + "」"
            refreshTreePlans(plan.id)
            plan.id
        } catch (e: Exception) {
            treePlanMessage = "新建计划失败：" + (e.message ?: "未知错误")
            null
        }
    }

    suspend fun updateTreePlan(planId: TreePlanId, title: String, goal: String): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            service.updatePlan(planId, title, goal)
            treePlanMessage = "计划已更新"
            refreshTreePlans(planId)
            true
        } catch (e: Exception) {
            treePlanMessage = "更新计划失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun setTreePlanArchived(planId: TreePlanId, archived: Boolean): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            service.setPlanArchived(planId, archived)
            treePlanMessage = if (archived) "计划已归档" else "计划已恢复"
            refreshTreePlans(planId)
            true
        } catch (e: Exception) {
            treePlanMessage = "归档操作失败：" + (e.message ?: "未知错误")
            false
        }
    }

    suspend fun deleteTreePlan(planId: TreePlanId): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        if (treeTimerTarget?.planId == planId) {
            treePlanMessage = "这份计划正在计时，先结束或取消计时再删除。"
            return false
        }
        return try {
            service.deletePlan(planId)
            if (this::treePlanDocStore.isInitialized) runCatching { treePlanDocStore.delete(planId) }
            treePlanMessage = "计划已删除"
            if (treePlanFocusId == planId) treePlanFocusId = null
            refreshTreePlans()
            true
        } catch (e: Exception) {
            treePlanMessage = "删除计划失败：" + (e.message ?: "未知错误")
            false
        }
    }

    /** 删除主题；cascade=true 时连同其下所有子主题和行动一起删除。 */
    suspend fun deleteTreeTheme(
        themeId: TreeThemeId,
        cascade: Boolean = false,
        planId: TreePlanId? = null,
    ): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            val snapshot = (planId ?: treePlanFocusId)?.let { service.snapshot(it) }
            val themeIds = mutableSetOf(themeId.value)
            if (snapshot != null) {
                val queue = ArrayDeque<String>()
                queue.add(themeId.value)
                while (queue.isNotEmpty()) {
                    val id = queue.removeFirst()
                    snapshot.themes.filter { it.parentId?.value == id }.forEach {
                        themeIds += it.id.value
                        queue.add(it.id.value)
                    }
                }
            }
            val actionIds = snapshot?.actions
                ?.filter { it.themeId?.value in themeIds }
                ?.map { it.id.value }
                ?.toSet()
                .orEmpty()
            val timer = treeTimerTarget
            val timerOnNode = timer?.node?.let { ref ->
                (ref.kind == PlanNodeKind.THEME && ref.id in themeIds) ||
                    (ref.kind == PlanNodeKind.ACTION && ref.id in actionIds)
            } == true
            if (timerOnNode) {
                treePlanMessage = "这个主题下还有子项正在计时，先结束或取消计时再删除。"
                return false
            }
            val title = snapshot?.themes?.firstOrNull { it.id == themeId }?.title
            service.deleteTheme(themeId, cascade)
            val selected = treePlanSelection?.second
            if (selected != null && (
                    (selected.kind == PlanNodeKind.THEME && selected.id in themeIds) ||
                        (selected.kind == PlanNodeKind.ACTION && selected.id in actionIds)
                    )
            ) {
                treePlanSelection = null
            }
            refreshTreePlans(treePlanFocusId)
            treePlanMessage = if (title != null) "已删除主题「" + title + "」" else "主题已删除"
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            treePlanMessage = "删除主题失败：" + (e.message ?: "未知错误")
            false
        }
    }

    /** 删除行动；指向它的里程碑与工作记录保留，但解除关联。 */
    suspend fun deleteTreeAction(actionId: TreeActionId, planId: TreePlanId? = null): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            val snapshot = (planId ?: treePlanFocusId)?.let { service.snapshot(it) }
            val timer = treeTimerTarget
            if (timer?.node?.kind == PlanNodeKind.ACTION && timer.node.id == actionId.value) {
                treePlanMessage = "这个行动正在计时，先结束或取消计时再删除。"
                return false
            }
            val title = snapshot?.actions?.firstOrNull { it.id == actionId }?.title
            service.deleteAction(actionId)
            val selected = treePlanSelection?.second
            if (selected?.kind == PlanNodeKind.ACTION && selected.id == actionId.value) {
                treePlanSelection = null
            }
            refreshTreePlans(treePlanFocusId)
            treePlanMessage = if (title != null) "已删除行动「" + title + "」" else "行动已删除"
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            treePlanMessage = "删除行动失败：" + (e.message ?: "未知错误")
            false
        }
    }

    /**
     * 先给新模块一个「手动补记」入口；FocusTimer 的 target 迁移在节点行做出来之后接（Step 4/5）。
     * 只记录投入，不勾行动。
     */
    suspend fun addTreePlanWorkLog(
        planId: TreePlanId,
        node: PlanNodeRef?,
        minutes: Int,
        source: TreeWorkSource = TreeWorkSource.MANUAL,
        note: String = "",
    ): Boolean {
        val service = treePlanServiceOrNull() ?: return false
        return try {
            service.addWorkLog(planId, node, minutes, source, note)
            treePlanMessage = "已记录 " + minutes + " 分钟"
            refreshTreePlans(planId)
            true
        } catch (e: Exception) {
            treePlanMessage = "记录时间失败：" + (e.message ?: "未知错误")
            false
        }
    }

    fun clearTreePlanMessage() {
        treePlanMessage = null
    }

    fun selectPlan(planId: String?) {
        planFocusId = planId
        planSelectedWeek = null
        planSelectedDay = null
        planPendingSelected = false
        refreshPlan()
    }
    /** 点待办板里的计划节点：切到计划页，并把这个计划选中。 */
    internal fun openPlanNode(planId: String) {
        selectPlan(planId)
        currentTab = TAB_PLAN
    }

    fun selectPlanWeek(week: String) {
        planSelectedWeek = week
        planSelectedDay = null
        planPendingSelected = false
        refreshPlan()
    }

    /** 点「待安排」那张卡：下面显示整个待安排集合，而不是某一周。 */
    fun selectPlanPending() {
        planPendingSelected = true
        refreshPlan()
    }

    // ---------------- 计划设置（当前计划自己的属性） ----------------

    fun openPlanSettings() {
        if (planTitle == null) return
        planDailyDraft = planDailyMinutes ?: 60
        planSettingsError = null
        planSettingsOpen = true
    }

    fun closePlanSettings() {
        planSettingsOpen = false
        planSettingsError = null
    }

    fun bumpPlanDailyDraft(delta: Int) {
        planDailyDraft = (planDailyDraft + delta).coerceIn(15, 240)
    }

    fun choosePlanDailyDraft(minutes: Int) {
        planDailyDraft = minutes.coerceIn(15, 240)
    }

    /** 保存「每天投入」：写到当前计划的 process 上，然后重取整页。 */
    fun savePlanDailyMinutes() {
        val service = learningPlan() ?: return
        val planId = learningPlanId
        if (planId == null) {
            planSettingsError = "还没有选中的计划。"
            return
        }
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.USER,
            planId = planId,
            origin = "ui.plan.settings",
        )
        val result = runCatching { service.setPlanDailyMinutes(command, planId, planDailyDraft) }
            .getOrElse {
                // 失败就停在弹窗里：不能把异常吞掉再显示「已改成」。
                planSettingsError = "没存上：" + (it.message ?: "未知原因")
                return
            }
        if (!result.ok) {
            planSettingsError = result.error?.message ?: "这次没存成。"
            return
        }
        planSettingsError = null
        planSettingsOpen = false
        planMessage = "每天投入已改成 " + planDailyDraft + " 分钟。"
        refreshPlan()
    }

    // ---------------------------------------------------------------- 计划文档

    /** 知识库里「计划文档」二级页当前要翻到哪一周；空 = 总文档。 */
    var planDocBrowseWeek by mutableStateOf("")
        private set

    /** 计划页只做跳转：打开知识库并定位到这份计划的文档（草稿 id 也能直接打开；week 非空翻到那一周）。 */
    internal fun openPlanDocs(planId: String? = null, week: String? = null) {
        // 草稿不是计划：计划本体还没建时也会有草稿，不能拿 learningPlan() 的 id 校验把它挡掉。
        // 判据与知识库页一致：前缀 `draft_`，或 store 里确实有这份草稿。
        val draftStore = if (::planDocStore.isInitialized) planDocStore else null
        if (planId != null && (planId.startsWith(PLAN_DOC_DRAFT_PREFIX) || draftStore?.readDraft(planId) != null)) {
            planDocBrowseId = planId
            planDocBrowseWeek = week.orEmpty()
            currentTab = TAB_KNOWLEDGE
            return
        }
        val service = learningPlan()
        val target = planId ?: planFocusId ?: service?.activePlanId()
        if (service == null || target == null) {
            planMessage = "先在「计划」页建一份计划，计划文档会跟着计划走。"
            return
        }
        planDocBrowseId = target
        planDocBrowseWeek = week.orEmpty()
        currentTab = TAB_KNOWLEDGE
    }

    internal fun closePlanDocs() {
        planDocBrowseId = null
        planDocBrowseWeek = ""
    }

    /**
     * 计划建好之后，若还没有计划文档，就按计划库现状生成一份初版。
     *
     * 只在文档不存在时写：已有文档（AI 调研写的、用户手改过的）一律不覆盖。
     */
    private suspend fun ensurePlanDoc(planId: String) {
        if (!::planDocStore.isInitialized) return
        val store = planDocStore
        if (runCatching { store.load(planId) }.getOrNull() != null) return
        val service = learningPlan() ?: return
        val state = runCatching { service.planState(planId) }.getOrNull() ?: return
        val weeks = runCatching { service.map(planId) }.getOrNull()?.weeks.orEmpty()
        val pool = runCatching { service.pool(planId) }.getOrNull().orEmpty()
        val markdown = buildString {
            appendLine("# 目标与验收")
            appendLine("- 目标：" + state.title)
            appendLine("- 验收：按全局周表逐周完成，计划页勾掉即算做完。")
            weeks.forEach { week ->
                appendLine("## " + week.week)
                val detail = runCatching { service.week(planId, week.week) }.getOrNull()
                if (detail != null) {
                    detail.commitment.units.forEach { unit ->
                        appendLine("- " + unit.title + "（约 " + unit.estimateMinutes + " 分钟）")
                    }
                } else {
                    week.units.forEach { unit -> appendLine("- " + unit.title) }
                }
            }
            if (pool.isNotEmpty()) {
                appendLine("## 待安排")
                pool.forEach { unit ->
                    appendLine("- " + unit.title + "（约 " + unit.estimateMinutes + " 分钟）")
                }
            }
        }
        runCatching { store.save(planId, markdown) }
            .onFailure { appendAppLog("计划文档自动生成失败：" + it.message) }
    }

    /** queue 模式：勾掉周队列里的一个节点，系统把它记到当天（不预先排期）。 */
    fun completePlanUnit(unitId: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val result = runCatching { service.completeUnit(uiCommand(planId), planId, unitId) }
            .getOrElse {
                planMessage = "这次没记上：" + (it.message ?: "未知原因")
                return
            }
        if (!result.ok) {
            reportPlanProblem(result.error?.message ?: "这次没记上。")
            return
        }
        planMessage = "已记到今天。"
        refreshPlan()
    }

    fun selectPlanDay(day: String) {
        planSelectedDay = day
        refreshPlan()
    }

    /** 勾掉一条。写完重取整页，界面不自己改数字。 */
    fun completePlanOccurrence(occurrenceId: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        // 提议要用完成前那一条的标题/章节/unitId；刷新之后从视图里就找不到了。
        val occurrence = planDayView?.occurrences?.firstOrNull { it.id == occurrenceId }
        // 自主检查也看「完成前/后」的阶段快照：单节点完成不打扰，阶段/计划完成才说话。
        val beforeStages = runCatching { service.stages(planId) }.getOrDefault(emptyList())
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.USER,
            planId = planId,
            origin = "ui.plan",
        )
        val result = runCatching { service.completeOccurrence(command, occurrenceId) }
            .getOrElse {
                planMessage = "这次没记上：" + (it.message ?: "未知原因")
                null
            }
        if (result != null && !result.ok) reportPlanProblem(result.error?.message ?: "这次没挪成。")
        if (result != null && result.ok) {
            val afterStages = runCatching { service.stages(planId) }.getOrDefault(emptyList())
            val poolEmpty = runCatching { service.pool(planId).isEmpty() }.getOrDefault(false)
            // 没有阶段的计划没有阶段 done/total 可看，用「所有单元是否都做过」判完成。
            val afterUnitProgress = if (afterStages.isEmpty()) {
                runCatching { service.unitProgress(planId) }.getOrDefault(UnitProgress())
            } else {
                UnitProgress()
            }
            val planTitle = runCatching { service.planState(planId)?.title }.getOrNull().orEmpty()
            // 阶段/计划完成时，练习该不该推由自主检查轮判断（用户确认过的边界：
            // 「通识课完成阶段后才由 AGENT 决定推不推」）；单节点完成或没配模型时，
            // 仍走原来的模板兜底，行为不变。
            val modelReady = llmOverride != null || LlmConfigLoader.load(home)?.apiKey?.isNotBlank() == true
            val event = detectAutonomyEvent(beforeStages, afterStages, poolEmpty, afterUnitProgress)
            if ((event == null || !modelReady) && occurrence != null) {
                maybeProposePractice(planId, occurrence)
            }
            if (event != null) {
                queueAutonomy(
                    planId = planId,
                    planTitle = planTitle.ifBlank { "这个计划" },
                    before = beforeStages,
                    after = afterStages,
                    poolEmpty = poolEmpty,
                    unitProgress = afterUnitProgress,
                    unitTitle = occurrence?.title.orEmpty(),
                )
            }
        }
        refreshPlan()
        tick++
    }

    /**
     * 待办板上勾掉一个计划节点：等于在计划页把这一天的 occurrence 勾完（决策 2）。
     *
     * 待办板是跨计划的，所以信封里的 planId 用节点自己那一个，不能拿当前聚焦的计划凑——
     * 否则「勾了别的计划的节点」会静默失败或者记到错的计划里。
     */
    internal fun completeTodoPlanNode(node: PlanNodeRow) {
        val service = learningPlan() ?: return
        // 完成前先记阶段快照：判定「刚完成一个阶段/整份计划」只能靠前后对比。
        val beforeStages = runCatching { service.stages(node.planId) }.getOrDefault(emptyList())
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.USER,
            planId = node.planId,
            origin = "ui.tasks.node",
        )
        val result = runCatching { service.completeOccurrence(command, node.occurrenceId) }
            .getOrElse {
                planMessage = "这次没记上：" + (it.message ?: "未知原因")
                null
            }
        if (result != null && !result.ok) planMessage = result.error?.message
        if (result != null && result.ok) {
            val afterStages = runCatching { service.stages(node.planId) }.getOrDefault(emptyList())
            val poolEmpty = runCatching { service.pool(node.planId).isEmpty() }.getOrDefault(false)
            val afterUnitProgress = if (afterStages.isEmpty()) {
                runCatching { service.unitProgress(node.planId) }.getOrDefault(UnitProgress())
            } else {
                UnitProgress()
            }
            queueAutonomy(
                planId = node.planId,
                planTitle = node.planTitle.ifBlank { "这个计划" },
                before = beforeStages,
                after = afterStages,
                poolEmpty = poolEmpty,
                unitProgress = afterUnitProgress,
                unitTitle = node.title,
            )
        }
        refreshPlan()
        tick++
    }

    /** 把勾错的改回「没做」。只允许 done → planned。 */
    fun uncompletePlanOccurrence(occurrenceId: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.USER,
            planId = planId,
            origin = "ui.plan",
        )
        val result = runCatching { service.uncompleteOccurrence(command, occurrenceId) }
            .getOrElse {
                planMessage = "这次没改回来：" + (it.message ?: "未知原因")
                null
            }
        if (result != null && !result.ok) {
            planMessage = result.error?.message
        } else {
            // 队列模式取消完成会把日期绑定一起取消（回到队列），宿主在 warnings 里说明。
            result?.warnings?.firstOrNull()?.let { planMessage = it }
        }
        // 用户手动改回「没做」的节点，以后不要再被笔记自动勾上。
        blockAutoCompletion(occurrenceId)
        refreshPlan()
        tick++
    }

    // ---------------- 笔记 → 计划联动：AI 按笔记自动完成 ----------------

    /**
     * 笔记整理完后调用：把模型判断变成真正的自动完成，并记账。
     *
     * 只会动「本周还没完成、且没被撤销过」的节点；一条笔记最多 3 个。
     * 写库失败不回滚已经成功的几条——账本里记着的才算数。
     */
    internal fun autoCompletePlanNodes(noteId: String, noteTitle: String, completions: List<PlanLinkCompletion>) {
        if (completions.isEmpty()) return
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val ledger = readAutoCompletionLedger()
        val candidates = planLinkWeekCandidates().associateBy { it.occurrenceId }
        val accepted = completions
            .filter { completion ->
                completion.occurrenceId in candidates &&
                    !ledger.isBlocked(completion.occurrenceId) &&
                    ledger.activeCompletionFor(completion.occurrenceId) == null
            }
            .take(PLAN_LINK_MAX_AUTO_COMPLETIONS)
        if (accepted.isEmpty()) return
        var next = ledger
        val done = ArrayList<AutoCompletionEntry>()
        var problem: String? = null
        for (completion in accepted) {
            val candidate = candidates[completion.occurrenceId] ?: continue
            val command = CommandEnvelope(
                commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                actor = Actor.SYSTEM,
                planId = planId,
                origin = "knowledge.auto-complete",
            )
            val result = runCatching { service.completeOccurrence(command, completion.occurrenceId) }
                .getOrElse { error ->
                    problem = error.message ?: "未知原因"
                    null
                } ?: continue
            if (!result.ok) {
                problem = result.error?.message ?: problem
                continue
            }
            val entry = AutoCompletionEntry(
                id = nextAutoCompletionEntryId(next),
                planId = planId,
                occurrenceId = completion.occurrenceId,
                title = candidate.title,
                chapter = candidate.chapter,
                day = candidate.day,
                noteId = noteId,
                noteTitle = noteTitle,
                evidence = completion.evidence,
                confidence = completion.confidence,
                at = clock.nowMs(),
            )
            next = next.withCompletion(entry)
            done += entry
        }
        if (done.isNotEmpty()) saveAutoCompletionLedger(next)
        refreshPlan()
        tick++
        if (done.isNotEmpty() && uiPrefs.notifyAutoCompletion) {
            notifyWithTarget(
                "Trellis · 计划自动完成",
                "《" + noteTitle.ifBlank { "笔记" } + "》自动完成了 " + done.size + " 个节点：" +
                    done.take(3).joinToString("、") { it.title },
                // 通知说的是「计划节点被勾掉了」，点开当然要落到计划页（能撤销的那一屏）。
                NotifyTarget.Plan,
            )
        }
        planMessage = if (done.isNotEmpty()) {
            "AI 根据《" + noteTitle.ifBlank { "笔记" } + "》自动完成了 " + done.size +
                " 个节点，可在下方「AI 自动完成」里撤销"
        } else {
            problem?.let { "AI 想完成计划节点，但没记上：" + it }
        }
    }

    /** 撤销一笔 AI 自动完成：改回「没做」，并把这个节点拉进屏蔽名单。 */
    fun undoAutoCompletion(entryId: String) {
        val ledger = readAutoCompletionLedger()
        val entry = ledger.entries.firstOrNull { it.id == entryId } ?: return
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val command = CommandEnvelope(
            commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
            actor = Actor.USER,
            planId = planId,
            origin = "ui.auto-completion",
        )
        val result = runCatching { service.uncompleteOccurrence(command, entry.occurrenceId) }
            .getOrElse { error ->
                // 失败必须停在这里：不能一边改账本一边报「已撤销」。
                reportPlanProblem("这次没改回来：" + (error.message ?: "未知原因"))
                return
            }
        if (!result.ok) {
            reportPlanProblem(result.error?.message ?: "这次没改回来。")
            return
        }
        saveAutoCompletionLedger(ledger.withUndone(entryId, clock.nowMs()).withBlocked(entry.occurrenceId))
        refreshPlan()
        tick++
        planMessage = "已撤销「" + entry.title + "」的自动完成；这个节点以后不会再自动勾上"
    }

    /** 解除全部「不再自动完成」的屏蔽（想重新信任 AI 时用）。 */
    fun clearAutoCompletionBlocks() {
        val ledger = readAutoCompletionLedger()
        if (ledger.blocked.isEmpty()) return
        saveAutoCompletionLedger(ledger.copy(blocked = emptySet()))
        planMessage = "已解除全部「不再自动完成」的屏蔽"
    }

    /** 进计划页/笔记整理后刷新列表。 */
    fun refreshAutoCompletions() {
        publishAutoCompletions(readAutoCompletionLedger())
    }

    /** 本周还没完成、可以参与联动的计划节点（按周视图里 status=planned 的排期算）。 */
    internal fun planLinkWeekCandidates(): List<PlanLinkCandidate> {
        val service = learningPlan() ?: return emptyList()
        val planId = learningPlanId ?: return emptyList()
        val week = runCatching { service.planState(planId).week }.getOrNull() ?: return emptyList()
        val view = runCatching { service.week(planId, week) }.getOrNull() ?: return emptyList()
        val weekEnd = view.days.mapNotNull { it.day.takeIf { day -> day.isNotBlank() } }.maxOrNull()
        val chapters = weekEnd?.let { end ->
            runCatching { service.openNodes(planId, end) }
                .getOrDefault(emptyList())
                .associate { it.occurrenceId to it.chapter }
        }.orEmpty()
        return planLinkCandidates(view, chapters)
    }

    /** 已被用户屏蔽的节点（判定前先排除，省得白占 3 个名额）。 */
    internal fun autoCompletionBlocked(): Set<String> = readAutoCompletionLedger().blocked

    private fun readAutoCompletionLedger(): AutoCompletionLedger {
        autoCompletionLedger?.let { return it }
        val loaded = autoCompletionStore.load()
        autoCompletionLedger = loaded
        publishAutoCompletions(loaded)
        return loaded
    }

    private fun saveAutoCompletionLedger(ledger: AutoCompletionLedger) {
        autoCompletionLedger = ledger
        autoCompletionStore.save(ledger)
        publishAutoCompletions(ledger)
    }

    private fun publishAutoCompletions(ledger: AutoCompletionLedger) {
        planAutoCompletions = ledger.entries
            .filter { it.status == AutoCompletionStatus.Auto }
            .sortedByDescending { it.at }
        planAutoCompletionBlockedCount = ledger.blocked.size
    }

    private fun blockAutoCompletion(occurrenceId: String) {
        if (occurrenceId.isBlank()) return
        val ledger = readAutoCompletionLedger()
        if (ledger.isBlocked(occurrenceId)) return
        saveAutoCompletionLedger(ledger.withBlocked(occurrenceId))
    }

    private fun nextAutoCompletionEntryId(ledger: AutoCompletionLedger): String {
        val store = autoCompletionStore
        var id = store.newEntryId()
        var guard = 0
        while (ledger.entries.any { it.id == id } && guard < 20) {
            id = store.newEntryId()
            guard++
        }
        return id
    }

    // ---------------- 逾期项的三种手动处理（计划页「待处理」卡片） ----------------

    /**
     * 逾期项：挪到今天补做。
     *
     * 不检查今天还剩多少分钟——这是用户明确点的「今天做掉」，容量由人判断；
     * 真做不完时还能再顺延或跳过。
     */
    fun planDoToday(occurrenceId: String) {
        planMoveOccurrence(occurrenceId, clock.today().toString(), "今天补做")
    }

    /** 逾期项：往后顺延一天；已经到周日就提示等周结算，不硬塞到下周。 */
    fun planDeferOneDay(occurrenceId: String) {
        val overdue = planOverdue
        val weekEnd = overdue?.let { isoWeekMonday(it.week) }?.plusDays(6)
        val today = clock.today()
        val sourceDay = overdue?.thisWeek?.firstOrNull { it.occurrenceId == occurrenceId }?.day
            ?.let { day -> runCatching { LocalDate.parse(day) }.getOrNull() }
        val target = maxOf(today.plusDays(1), sourceDay?.plusDays(1) ?: today.plusDays(1))
        if (weekEnd == null || target > weekEnd) {
            planMessage = "这周已经排到周日了，顺延不过去；可以先做掉，或者等周结算把它放进欠账池。"
            return
        }
        planMoveOccurrence(occurrenceId, target.toString(), "顺延一天")
    }

    /** 逾期项：今天先跳过。只标这一天不做，不释放本周承诺；周结算时会按事实处理。 */
    fun planSkipToday(occurrenceId: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val result = runCatching {
            service.skipOccurrence(planAdjustCommand(planId), occurrenceId, "今天先跳过")
        }.getOrElse {
            planMessage = "这次没跳过：" + (it.message ?: "未知原因")
            null
        }
        if (result != null && !result.ok) reportPlanProblem(result.error?.message ?: "这次没跳过。")
        refreshPlan()
        tick++
    }

    // ---------------- 拖拽重排（侧栏 → 日期） ----------------

    fun togglePlanRearrange() {
        planRearrangeOpen = !planRearrangeOpen
        planRearrangeHint = null
    }

    fun openPlanRearrange() {
        planRearrangeOpen = true
    }

    fun closePlanRearrange() {
        planRearrangeOpen = false
        planRearrangeHint = null
    }

    private fun planRearrangeReport(text: String, isError: Boolean) {
        planRearrangeHint = text
        planRearrangeHintIsError = isError
    }

    /** 重排后的目标日：过去的日期不给放，返回 null 并给一句人话。 */
    private fun planRearrangeTarget(day: String): String? {
        val today = clock.today()
        val target = runCatching { LocalDate.parse(day) }.getOrNull()
        if (target == null) {
            reportPlanProblem("日期看不懂：$day")
            return null
        }
        if (target < today) {
            reportPlanProblem("过去的日期不能重排；从今天开始往后放。")
            return null
        }
        return day
    }

    /** 拖一条「已排到某天」的节点到另一天（同周内）。 */
    fun planDragOccurrenceToDay(occurrenceId: String, day: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val target = planRearrangeTarget(day) ?: return
        val targetWeek = isoWeekOf(LocalDate.parse(target))
        val currentWeek = planSelectedWeek
        if (currentWeek != null && currentWeek != targetWeek) {
            planRearrangeReport("一次只在同一周里挪；要跨周先把节点放到待安排池。", isError = true)
            return
        }
        val result = runCatching {
            service.moveOccurrence(planAdjustCommand(planId), occurrenceId, target, "拖拽重排")
        }.getOrNull()
        refreshPlan()
        tick++
        if (result?.ok == true) {
            planRearrangeReport("已挪到 " + target.takeLast(5) + "。", isError = false)
        } else {
            planRearrangeReport(result?.error?.message ?: "这次没挪成。", isError = true)
        }
    }

    /** 拖一条「待安排池」里的欠账节点到某天：后端会把单元追加进目标周承诺再铺天。 */
    fun planPlaceUnitToDay(unitId: String, day: String) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val target = planRearrangeTarget(day) ?: return
        val week = isoWeekOf(LocalDate.parse(target))
        val result = runCatching {
            service.placeUnit(planAdjustCommand(planId), planId, week, unitId, target)
        }.getOrNull()
        refreshPlan()
        tick++
        if (result?.ok == true) {
            planRearrangeReport("已放到 " + target.takeLast(5) + "。", isError = false)
        } else {
            planRearrangeReport(result?.error?.message ?: "这次没放上。", isError = true)
        }
    }

    /**
     * 今天能多补多少：先记下用户答复的加时，再把本周逾期的项全部补进今天。
     *
     * 时间只做参考（2026-11-08 用户定的：每天投入 × 7 只对 AGENT 起参考作用，不硬性限制）：
     * 不做容量过滤，逾期项不会因为「今天装不下」被留在原地。加时与每天投入只在回执里
     * 给一个参考值，具体补多少由用户自己看着办，不合适就在计划页拖到别的天。
     */
    fun planCatchUpToday(extraMinutes: Int) {
        val service = learningPlan() ?: return
        val planId = learningPlanId ?: return
        val overdue = planOverdue ?: return
        val clean = extraMinutes.coerceIn(0, MAX_CATCH_UP_MINUTES)
        // 偏好先落盘：下次管家问「今天能多投入多少」时，默认值就是它。
        val prefs = studyPrefs.copy(catchUpMinutes = clean).normalized()
        studyPrefs = prefs
        if (::studyPrefsStore.isInitialized) studyPrefsStore.save(prefs)
        val today = clock.today().toString()
        var moved = 0
        var movedMinutes = 0
        overdue.thisWeek.forEach { item ->
            val result = runCatching {
                service.moveOccurrence(planAdjustCommand(planId), item.occurrenceId, today, "今天补做")
            }.getOrNull()
            if (result?.ok == true) {
                moved++
                movedMinutes += item.minutes
            }
        }
        val reference = (planDailyMinutes ?: overdue.dailyMinutes ?: DEFAULT_DAILY_MINUTES) + clean
        planMessage = when {
            overdue.thisWeek.isEmpty() -> "这周没有逾期的项。"
            moved == 0 -> "这次没能把逾期项挪到今天，检查一下计划库；加时先记下了（" + clean + " 分钟）。"
            else -> "今天补了 " + moved + " 项（约 " + movedMinutes + " 分钟；参考每天 " + reference +
                " 分钟，时间只做参考），觉得多可以在计划页拖到别的天。"
        }
        refreshPlan()
        tick++
    }

    /**
     * 生成周复盘（计划页「生成复盘」按钮）。
     *
     * 优先补「已经结束但还没复盘」的那一周（后端 `pendingReviewWeek` 给出具体周号）；
     * 没有欠账时就给当前选中的周生成一份。
     */
    fun generatePlanReview() {
        val service = learningPlan() ?: return
        val planId = planFocusId ?: service.activePlanId() ?: return
        val week = planPendingReviewWeek ?: planSelectedWeek ?: return
        val result = runCatching {
            service.generateReview(planAdjustCommand(planId), planId, week, clock.today().toString())
        }.getOrNull()
        if (result?.ok == true) {
            refreshPlan()
            planMessage = "复盘已生成：$week"
            tick += 1
        } else {
            planMessage = result?.error?.message ?: "复盘没生成，稍后再试。"
        }
    }

    /**
     * 只刷新阶段条（AI 写完大纲/阶段后，计划页想立刻看到新的阶段划分时用）。
     *
     * 失败不打断整页：阶段是「计划形状」的附加信息，读不出来就退化成空表、隐藏阶段条。
     */
    internal fun refreshPlanStages() {
        val service = learningPlan() ?: return
        val planId = planFocusId ?: return
        planStages = runCatching { service.stages(planId) }.getOrElse { emptyList() }
    }

    /**
     * 周日提前生成「本周」总结（计划页「生成本周总结」按钮）。
     *
     * 和 [generatePlanReview] 走同一条命令；区别是不要求这一周已经结束——
     * 后端 `reviewableWeek` 只在「今天是本周最后一天且还没复盘」时给值，
     * 其余时间点这个按钮后端会拒绝，错误原样显示在页面上。
     *
     * 用 `suspend` 是为了和页面里的 `rememberCoroutineScope().launch { ... }` 对齐；
     * 后端命令本身是同步 SQLite 写入，这里不额外切线程。
     */
    suspend fun generateWeekReview(week: String) {
        val service = learningPlan() ?: return
        val planId = planFocusId ?: service.activePlanId() ?: return
        val result = runCatching {
            service.generateReview(planAdjustCommand(planId), planId, week, clock.today().toString())
        }.getOrNull()
        if (result?.ok == true) {
            refreshPlan()
            planMessage = "本周总结已生成：$week"
            tick += 1
        } else {
            planMessage = result?.error?.message ?: "总结没生成，稍后再试。"
        }
    }

    /**
     * 放弃计划（计划设置里的危险操作）。
     *
     * 后端把计划与 process 都置成 ended，另写 `abandoned_at`（事件 `plan.abandoned`），
     * 所以左栏还能列出它、但不会再被排期；放弃后把焦点切走，避免停在「已结束」的页面上。
     * 「放弃」不等于「删除」：历史 occurrence 与复盘都还在。
     */
    fun abandonPlan(planId: String) {
        val service = learningPlan() ?: return
        val result = runCatching {
            service.abandonPlan(planAdjustCommand(planId), planId)
        }.getOrNull()
        if (result?.ok != true) {
            reportPlanProblem(result?.error?.message ?: "放弃没成功，稍后再试。")
            return
        }
        planSettingsOpen = false
        if (planFocusId == planId) {
            planFocusId = null
            planSelectedWeek = null
            planSelectedDay = null
            planPendingSelected = false
        }
        // 流程绑着这份计划的话，放弃后它也不能再续了。
        cancelPlanFlowsFor(planId)
        refreshPlan()
        planMessage = "已放弃这个计划；在左栏点它可以回来看，但它不会再排期。"
        tick += 1
    }

    /**
     * 从计划列表里删除一个「已放弃」的计划。
     *
     * 业务上是软删除：`process.deleted_at` 写时间戳，读侧（`plans()` / `activePlanId()`）
     * 过滤掉它，界面里等价于删掉了。底层事件溯源里的数据行保留（触发器禁止物理删），
     * 以后要恢复只需清掉这个时间戳，所以文案不要承诺「磁盘上的数据已清空」。
     *
     * 只有 abandoned 的计划能删：进行中/正常结束的计划误删代价太大，先放弃再删。
     */
    fun deleteAbandonedPlan(planId: String) {
        val service = learningPlan() ?: return
        val result = runCatching {
            service.deletePlan(planAdjustCommand(planId), planId)
        }.getOrNull()
        if (result?.ok != true) {
            reportPlanProblem(result?.error?.message ?: "删除没成功，稍后再试。")
            return
        }
        planSettingsOpen = false
        if (planFocusId == planId) {
            planFocusId = null
            planSelectedWeek = null
            planSelectedDay = null
            planPendingSelected = false
        }
        // 删掉计划后，绑在它上面的未结流程必须一起取消，否则下次 start 会被它挡住。
        cancelPlanFlowsFor(planId)
        // 计划文档（总览 + 各周）跟着删：软删之后这份计划不会再出现在列表里，文档留着就是孤儿。
        if (::planDocStore.isInitialized) {
            runCatching { planDocStore.deletePlanDocs(planId) }
        }
        refreshPlan()
        // 删计划可能连带软删目标（或解绑），目标页的状态要跟着更新。
        refreshGoals()
        planMessage = "已从计划列表里删除这个计划。"
        tick += 1
    }

    private fun planMoveOccurrence(occurrenceId: String, toDay: String, reason: String): Boolean {
        val service = learningPlan() ?: return false
        val planId = learningPlanId ?: return false
        val result = runCatching {
            service.moveOccurrence(planAdjustCommand(planId), occurrenceId, toDay, reason)
        }.getOrElse {
            planMessage = "没挪成：" + (it.message ?: "未知原因")
            null
        }
        if (result != null && !result.ok) planMessage = result.error?.message
        refreshPlan()
        tick++
        return result?.ok == true
    }

    private fun planAdjustCommand(planId: String): CommandEnvelope = CommandEnvelope(
        commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
        actor = Actor.USER,
        planId = planId,
        origin = "ui.plan.adjust",
    )

    /** 计划页 UI 发起的命令（计时器开始/结束）：origin 只进审计。 */
    private fun uiCommand(planId: String?): CommandEnvelope = CommandEnvelope(
        commandId = "cmd_" + java.util.UUID.randomUUID().toString().replace("-", ""),
        actor = Actor.USER,
        planId = planId,
        origin = "ui.plan",
    )

    suspend fun refresh() {
        goal = planService.plans().firstOrNull()
        tasks = planService.tasks()
        val now = clock.nowMs()
        summary = planService.summary(now, endOfTodayMs(now, clock.zone))
        pluginInfos = kernel.plugins()
        // 从**已安装目录**（不是运行列表）填缓存  停用的插件也要能显示名字
        for (manifest in kernel.catalog()) manifestCache[manifest.id] = manifest
        disabledPlugins = kernel.disabledPlugins()
        recycleBin = kernel.pendingPurges()
            .map { (id, deadline) -> RecycleEntry(id, nameOf(id), deadline) }
            .sortedBy { it.deadlineMs }
        tick++
    }

    /**
     * 新建一条任务。
     *
     * [dueAt] 是截止时刻（毫秒）；界面上的「今天 / 明天 / 选日期」都换算成
     * 那一天的 23:59:59 再传进来。`null` 表示不设截止时间。
     */
    suspend fun addTask(title: String, dueAt: Long? = null) {
        if (title.isBlank()) return
        planService.addTask(title.trim(), planId = goal?.id, dueAt = dueAt)
        refresh()
    }

    suspend fun toggle(task: Task) {
        planService.setStatus(task.id, if (task.isDone) TaskStatus.TODO else TaskStatus.DONE)
        refresh()
    }

    /**
     * 删除一条任务，但给 5 秒撤回窗口。
     *
     * 为什么不一上来就弹确认框：删除是高频动作，确认框会让每次删除多一次决策；
     * 「先删、给撤回」在桌面端更顺手（删错了按撤销，撤销条自己会消失）。
     */
    suspend fun delete(task: Task) {
        planService.deleteTask(task.id)
        refresh()
        pendingDelete = PendingDelete(task, System.currentTimeMillis() + undoWindowMs)
        undoJob?.cancel()
        undoJob = undoScope.launch {
            delay(undoWindowMs)
            if (pendingDelete?.task?.id == task.id) {
                pendingDelete = null
            }
        }
    }

    /** 把刚删掉的任务原样放回来（标题/截止/状态/投入/总结都还原）。 */
    suspend fun undoDelete() {
        val pending = pendingDelete ?: return
        pendingDelete = null
        undoJob?.cancel()
        val old = pending.task
        val restored = planService.addTask(
            old.title,
            planId = old.planId,
            dueAt = old.dueAt,
            estimateMinutes = old.estimateMinutes,
        )
        planService.save(
            restored.copy(
                status = old.status,
                spentMinutes = old.spentMinutes,
                note = old.note,
                completedAt = old.completedAt,
            ),
        )
        refresh()
    }

    /**
     * 卡片上的按钮被按下去时走这里。
     *
     * 界面只负责转发。授权、审批、执行、留痕全在内核 performAction 里 ——
     * 如果界面自己判断「这个插件能不能干」，那按钮就成了绕过审批门的后门。
     */
    suspend fun performSlotAction(owner: PluginId?, action: SlotAction): ActionOutcome =
        kernel.performAction(owner ?: PluginId("unknown"), action.call)

    suspend fun logTime(task: Task, minutes: Int) {
        planService.logTime(task.id, minutes)
        refresh()
    }

    /** 停用：不加载，但文件和数全都留着，随时能启用回来。 */
    suspend fun disablePlugin(id: String) {
        kernel.disable(PluginId(id))
        refresh()
    }

    suspend fun enablePlugin(id: String) {
        kernel.enable(PluginId(id))
        // 启用本身也是一次「用过」：用户刚把它请回来，插件页应当立刻看到今天的时间
        notePluginUsed(id)
        refresh()
    }

    /** 删除：停用 + 数据进入 7 天回收窗口。 */
    suspend fun removePlugin(id: String) {
        kernel.remove(PluginId(id))
        refresh()
    }

    /**
     * 彻底删除：立刻清掉回收站里的一个插件，不等 7 天。
     *
     * 不可撤销。所以按钮在界面上要点两下，而且只在回收站里出现
     * 已经在「已停用」里的插件不该长这个按钮，那会把一个能一键回来的状态变成不可逆。
     */
    suspend fun purgePlugin(raw: String) {
        kernel.purgeNow(PluginId(raw))
        refresh()
    }

    /** 停用的插件不在 plugins() 里，名字只能靠缓存。 */
    fun nameOf(id: PluginId): String = manifestCache[id]?.name?.ifBlank { id.value } ?: id.value

    fun isBuiltin(id: PluginId): Boolean = manifestCache[id]?.builtin ?: false

    suspend fun shutdown() {
        if (activeFocus?.timer == null) updateFocusClock(false)
        focusStore?.close()
        chatScope.cancel()
        undoScope.cancel()
        syncJob?.cancel()
        syncScope.cancel()
        syncService = null
        syncMutex.withLock { checkIns.close() }
        if (this::treePlanService.isInitialized) runCatching { treePlanService.close() }
        if (this::kernel.isInitialized) kernel.shutdown()
    }

    /** 这个插件声明了哪些能力、已经拿到哪些。 */
    fun capabilitiesOf(id: PluginId): Pair<Set<CapabilityId>, Set<CapabilityId>> {
        val info = kernel.plugins().firstOrNull { it.manifest.id == id }
        val declared = info?.manifest?.capabilities ?: emptySet()
        return declared to kernel.grants.grantedTo(id)
    }

    /**
     * 授予权限，然后**重载这个插件**。
     *
     * 为什么必须重载：能力是在 `init()` 时算好交给插件的
     * （`ctx.capabilities` 是一个固定集合）。不重启它，插件不会知道自己刚拿到了新权限。
     */
    suspend fun grantAndReload(id: PluginId, capabilities: Set<CapabilityId>) {
        kernel.grants.grant(id, capabilities)
        kernel.uninstall(id)
        kernel.install(id)
        refresh()
    }

    /**
     * 从 zip 装一个插件。返回 null 表示成功，否则是给人看的失败原因。
     *
     * 手机上没有「把文件放进目录再重启」这条路 —— 用户手里只有一个压缩包，
     * 所以安装必须由应用自己完成。桌面端同样受益：AI 生成的插件也是这个入口。
     */
    suspend fun installPluginArchive(file: File): String? {
        val files = runCatching { readPluginArchive(file) }.getOrElse {
            return "读不了这个压缩包：" + (it.message ?: "文件可能损坏")
        }
        if (files.isEmpty()) return "压缩包里没有插件文件（需要 manifest.json 与入口脚本）"
        if ("manifest.json" !in files) return "压缩包里没有 manifest.json（也许它多套了一层目录）"
        val error = KernelPluginInstaller(pluginsDir, kernel).install(files)
        refresh()
        return error
    }

    /**
     * 卸载第三方插件。
     *
     * 数据不立即销毁：内核把它放进回收站（[recycleBin]），过一阵才真正清理。
     * 手机上这是「不想要了」的唯一出口 —— 没有文件管理器可以让你删目录。
     */
    suspend fun uninstallPlugin(id: String): String {
        val pluginId = PluginId(id)
        val info = pluginInfos.firstOrNull { it.manifest.id == pluginId } ?: return "没有这个插件：$id"
        if (info.manifest.builtin) return "内置插件不能卸载，把开关关掉就行"
        val failure = runCatching { kernel.uninstall(pluginId) }.exceptionOrNull()
        if (failure != null) return "卸载失败：" + (failure.message ?: "未知错误")
        // 目录也要删：只从内核摘掉的话，下次启动扫描目录又会把它装回来。
        runCatching { File(pluginsDir, id).deleteRecursively() }
        refresh()
        return "已卸载「" + info.manifest.name + "」，数据在回收站里"
    }

    private fun wireApprovalDialog() {
        val gate = kernel.approvals as? DefaultApprovalGate
        if (gate == null) {
            // 这一条要是发生，所有需要人工批准的操作都会被内核按安全默认值拒绝，
            // 界面上却什么都不会出现。所以必须留痕，不然只能靠猜。
            appLog("审批界面没接上：kernel.approvals 不是 DefaultApprovalGate")
            return
        }
        gate.setManualHandler { request ->
            appLog(
                "请求确认：" + request.action + " / 插件 " + request.pluginId.value +
                    " / " + request.actor + " / " + request.capability.value,
            )
            val answer = CompletableDeferred<Boolean>()
            approvalAnswer = answer
            pendingApproval = request
            val approved = answer.await()
            appLog((if (approved) "已允许：" else "已拒绝：") + request.action)
            approved
        }
    }

    /** 审批这件事必须能在磁盘上复盘：界面上「什么都没发生」是最难查的故障。 */
    private fun appLog(line: String) {
        runCatching {
            File(home, "app.log").appendText(
                "[" + java.time.Instant.now() + "] " + line + "\n",
                Charsets.UTF_8,
            )
        }
    }

    /** 某个挂载点当前的排版：外层是行，内层是同一行的格子（插件 + 栏数）。空 = 全部纵向。 */
    fun layoutFor(point: ExtensionPointId): List<List<SlotCell>> = cardLayout[point].orEmpty()

    /**
     * 给某个挂载点排版。
     *
     * 只认**已经装好、并且真的往这个点交过卡片**的插件。写错一个 id 就整份拒绝，
     * 不静默排一半 —— 静默的那一半在界面上看不出问题，只会让人以为布局坏了。
     */
    fun arrangeCards(point: String, rows: List<List<SlotCell>>): String {
        val pointId = ExtensionPointId(point)
        val extensionPoint = Slots.byId(pointId)
        if (pointId !in RENDERED_MOUNT_POINTS || extensionPoint == null) {
            return "这个挂载点现在没上屏：" + point +
                "。能排的是：" + RENDERED_MOUNT_POINTS.joinToString("、") { it.value }
        }
        val available = kernel.extensions.contributionsAt(extensionPoint).map { it.owner }.toSet()
        val cleaned = rows.map { row -> row.filter { it.pluginId.value.isNotBlank() } }
            .filter { it.isNotEmpty() }
        val unknown = cleaned.flatten().map { it.pluginId }.filter { it !in available }.distinct()
        if (unknown.isNotEmpty()) {
            return "这些插件没往 " + point + " 交卡片，排不了：" +
                unknown.joinToString("、") { it.value } +
                "。这个点上现在有卡片的插件是：" +
                available.joinToString("、") { it.value }.ifEmpty { "（空的）" }
        }
        val layout = if (cleaned.isEmpty()) emptyList() else cleaned
        cardLayout = if (layout.isEmpty()) cardLayout - pointId else cardLayout + (pointId to layout)
        if (::layoutStore.isInitialized) layoutStore.save(cardLayout)
        tick += 1
        return if (layout.isEmpty()) {
            "清空了 " + point + " 的排版，恢复成一张张往下叠。"
        } else {
            "排好了 " + point + "：" + layout.joinToString("；") { row ->
                row.joinToString(" | ") { cell ->
                    if (cell.span <= 1) cell.pluginId.value else cell.pluginId.value + ":" + cell.span
                }
            }
        }
    }

    /**
     * 改界面偏好。
     *
     * 非法值不拒绝整份，而是按 [UiPrefs.normalized] 收进合法区间，再把实际生效的值回给
     * 调用方 —— agent 改错一个字段也不会把界面改成不可用，而且它立刻知道真实结果。
     */
    fun updateUiPrefs(next: UiPrefs): String {
        val clean = next.normalized()
        uiPrefs = clean
        if (::uiPrefsStore.isInitialized) uiPrefsStore.save(clean)
        tick += 1
        return "界面偏好已更新：" + clean.describe()
    }

    /**
     * 切换知识库正文编辑器形态（评审意见一：段落式显示）。
     *
     * 默认 `webview`（段落式，2026-11-15 起）；`compose` 是整篇单文本框的退路
     * （Tiptap，段距由 CSS margin 控制）。写进 `ui.json`，下次启动照旧。
     */
    fun updateEditorMode(mode: String): String {
        updateUiPrefs(uiPrefs.copy(editorMode = mode))
        return "笔记编辑器已切换：" + editorModeLabel(uiPrefs.editorMode)
    }

    /**
     * 改一条 Markdown 快捷键。
     *
     * 校验口径：
     * - 命令必须存在；
     * - 非空 label 必须带 Ctrl/Cmd 或 Alt（只按 Shift 的键不能当命令键位）；
     * - 不能和**其它命令当前生效的键位**重复——按下去执行谁没有答案，所以当场拒绝并报占用者；
     * - [label] 传空串 = 解绑（这条命令暂时没有快捷键）。
     *
     * 改回默认值时顺手删掉覆盖项，配置文件只留真正改过的项。
     */
    fun updateMarkdownBinding(commandId: String, label: String): String {
        val command = markdownCommand(commandId) ?: return "未知的编辑器命令：" + commandId
        val raw = label.trim()
        if (raw.isEmpty()) {
            return commitMarkdownKeys(markdownKeys + (commandId to ""), "已解绑「" + command.label + "」")
        }
        val normalized = normalizeMarkdownShortcut(raw)
            ?: return "键位不合法：" + label + "（至少带 Ctrl/Cmd 或 Alt；只支持字母、数字和少量符号）"
        if (normalized in markdownReservedShortcuts) {
            return "「" + platformShortcutLabel(normalized) + "」是页面/窗口快捷键，不能绑给命令"
        }
        val owner = effectiveMarkdownBindings(markdownKeys)
            .firstOrNull { it.commandId != commandId && it.label == normalized }
        if (owner != null) {
            val ownerLabel = markdownCommand(owner.commandId)?.label ?: owner.commandId
            return "这个键位已被「" + ownerLabel + "」占用，先改掉它"
        }
        val defaultLabel = defaultMarkdownBindings.firstOrNull { it.commandId == commandId }?.label
        val next = if (normalized == defaultLabel) {
            markdownKeys - commandId
        } else {
            markdownKeys + (commandId to normalized)
        }
        return commitMarkdownKeys(next, "「" + command.label + "」改为 " + platformShortcutLabel(normalized))
    }

    /** 一条命令恢复默认键位。 */
    fun resetMarkdownBinding(commandId: String): String {
        val command = markdownCommand(commandId) ?: return "未知的编辑器命令：" + commandId
        return commitMarkdownKeys(markdownKeys - commandId, "「" + command.label + "」已恢复默认键位")
    }

    /** 全部恢复默认键位。 */
    fun resetMarkdownBindings(): String = commitMarkdownKeys(emptyMap(), "已恢复全部默认键位")

    /**
     * 写入覆盖前先验算：**存进去的配置必须和算出来的生效键位一致**。
     *
     * 不验算会出现「设置页显示改好了、按下去还是旧键」：改键是「先看当前生效表、再写覆盖」，
     * 把一条键位让给别的命令之后，后续操作可能让某个覆盖在重算时被冲突规则静默丢掉。
     * 所以这里逐条检查 17 个命令：
     * - 有非空覆盖 → 生效表里必须是这条键位；
     * - 覆盖为空串（解绑）→ 生效表里不能有这条命令；
     * - 没有覆盖 → 生效表里必须还是默认键位。
     * 任何一条对不上就拒绝并说清是哪条命令/被谁占着，绝不产生「看着成功、其实没生效」的状态。
     */
    private fun commitMarkdownKeys(next: Map<String, String>, message: String): String {
        val resolved = effectiveMarkdownBindings(next).associateBy { it.commandId }
        for (row in defaultMarkdownBindings) {
            val raw = next[row.commandId]?.trim()
            val expectedLabel = when {
                raw == null -> row.label
                raw.isEmpty() -> null
                // 非法 label 在读取/写入时都会回退默认，这里按默认算，避免把坏配置当成「解绑」。
                else -> normalizeMarkdownShortcut(raw) ?: row.label
            }
            val actualLabel = resolved[row.commandId]?.label
            if (actualLabel == expectedLabel) continue
            val commandLabel = markdownCommand(row.commandId)?.label ?: row.commandId
            val owner = expectedLabel?.let { wanted ->
                effectiveMarkdownBindings(next).firstOrNull { it.commandId != row.commandId && it.label == wanted }
            }
            val ownerLabel = owner?.let { markdownCommand(it.commandId)?.label ?: it.commandId }
            return when {
                ownerLabel != null ->
                    "这条改动会让「" + commandLabel + "」的键位被「" + ownerLabel + "」占掉，先改掉「" + ownerLabel + "」"

                expectedLabel == null ->
                    "「" + commandLabel + "」的默认键位被别的命令占着，先改掉那条命令再解绑"

                else -> "「" + commandLabel + "」的键位会和别的命令冲突，先改掉占用的那条"
            }
        }
        markdownKeys = next
        if (::markdownKeyStore.isInitialized) markdownKeyStore.save(next)
        tick += 1
        return message
    }

    /**
     * 改「每天预计投入」。
     *
     * 越界的值不拒绝，按 [StudyPrefs.normalized] 收进合法区间 —— 设置页的加减按钮
     * 和以后的 agent 工具都走这里，夹取逻辑只留一处。
     */
    fun setDailyMinutes(minutes: Int): String {
        val clean = studyPrefs.copy(dailyMinutes = minutes).normalized()
        studyPrefs = clean
        if (::studyPrefsStore.isInitialized) studyPrefsStore.save(clean)
        return "每天预计投入改成了 " + clean.describe() + "。"
    }

    /** 设置页那对加减按钮：一次 15 分钟。 */
    fun bumpDailyMinutes(step: Int) {
        setDailyMinutes(studyPrefs.dailyMinutes + step)
    }

    /** 这个点上有哪些卡片，给 list_cards 用：插件 id -> 卡片标题。 */
    fun cardsOn(point: ExtensionPointId): List<Pair<PluginId, String>> {
        val extensionPoint = Slots.byId(point) ?: return emptyList()
        return kernel.extensions.contributionsAt(extensionPoint).map { contribution ->
            contribution.owner to when (val value = contribution.value) {
                is TemplateSlot -> value.title.ifBlank { "（卡片）" }
                is TextSlot -> value.title.ifBlank { "（卡片）" }
                else -> "（脚本卡片）"
            }
        }
    }

    // ---------------------------------------------------------------- 活动（ActivityWatch）

    /**
     * 活动页的数据来自 ActivityWatch，但 AW 只当采集器：不读也不写它的 `category_sets`。
     *
     * 三份本地数据各管一件事：
     * - `activity.db`：从 AW 拉来的原始事件（丢了能重新采集）；
     * - `taxonomy.json`：用户手写的分类规则（丢了就没了，所以独立存、原子写）；
     * - `settings.json`：轮询间隔、排除进程、浏览器名单。
     *
     * 页面第一次打开才开库（同计划页）：不进活动页的人不为 SQLite 付启动时间。
     */
    private var activityStore: ActivityStore? = null
    private var activitySync: ActivitySync? = null
    private var activityAggregator: ActivityAggregator? = null
    private var activitySettingsCache: ActivitySettings? = null

    /** 分类树与它的存储；「分类规则」页读写这一份。 */
    private var activityTaxonomy: ActivityTaxonomy? = null
    private var activityTaxonomyStore: ActivityTaxonomyStore? = null

    private val activityLock = Mutex()

    /** AI 归因把未归因片段切成的小块：一块 20 分钟；短于 2 分钟的块不送（判断价值太低）。 */
    private val ATTRIBUTION_BLOCK_MS = 20 * 60_000L

    private val ATTRIBUTION_MIN_BLOCK_MS = 2 * 60_000L

    /** 活动页最近一次失败的一句话；成功时清空。 */
    internal var activityMessage by mutableStateOf<String?>(null)
        private set

    /** 最近一次同步成功的时间（毫秒）；没跑过为 null。 */
    internal var activitySyncedAtMs by mutableStateOf<Long?>(null)
        private set

    /** 轮询间隔，来自 settings.json（默认 60 秒）。 */
    internal val activitySyncIntervalMs: Long
        get() = (activitySettingsCache?.syncIntervalSeconds ?: 60) * 1000L

    private fun activityDir(): File = File(home, "activity").apply { mkdirs() }

    /**
     * 打开活动库并装配同步器/整理器；已经开过就直接复用。
     *
     * 失败只记一句话，不抛异常 —— 和插件崩溃隔离同一条原则：活动采集坏了，
     * 任务页、计划页、对话页都必须照常能用。
     */
    internal suspend fun ensureActivityEngine(): ActivityAggregator? {
        activityAggregator?.let { return it }
        return activityLock.withLock {
            activityAggregator ?: withContext(Dispatchers.IO) {
                runCatching {
                    val dir = activityDir()
                    val settingsFile = File(dir, "settings.json")
                    val settings = ActivitySettings.load(settingsFile.toPath())
                    if (!settingsFile.exists()) ActivitySettings.save(settingsFile.toPath(), settings)

                    val taxonomyFile = ActivityTaxonomyStore.defaultFile(home.toPath())
                    val taxonomyStore = ActivityTaxonomyStore(taxonomyFile)
                    val taxonomy = taxonomyStore.load()
                    // 第一次运行就把出厂规则落盘：用户想改分类时至少有文件可改，而不是面对「不存在」。
                    if (!taxonomyFile.toFile().exists()) taxonomyStore.save(taxonomy)

                    val store = ActivityStore.open(File(dir, "activity.db").toPath())
                    activityStore = store
                    activitySync = ActivitySync(
                        source = ActivityWatchClient(baseUrl = settings.baseUrl, apiKey = settings.apiKey),
                        store = store,
                        settings = { settings },
                    )
                    activitySettingsCache = settings
                    activityTaxonomyStore = taxonomyStore
                    activityTaxonomy = taxonomy
                    activityAggregator = ActivityAggregator(store, settings, taxonomy)
                    activityAggregator
                }.getOrElse { error ->
                    activityMessage = "活动库打不开：" + (error.message ?: "未知原因")
                    null
                }
            }
        }
    }

    /**
     * 改活动数据源（手机上的刚需）。
     *
     * 桌面默认 `http://localhost:5600/api/0`；手机的 localhost 是手机自己，
     * 所以必须让用户能填局域网那台机器的地址。改完**当场重建引擎**，
     * 否则用户会以为没生效，只能靠重启。
     */
    internal suspend fun saveActivitySource(baseUrl: String, apiKey: String): String {
        val dir = activityDir()
        val file = File(dir, "settings.json")
        val current = runCatching { ActivitySettings.load(file.toPath()) }.getOrElse { ActivitySettings() }
        val next = current.copy(
            baseUrl = baseUrl.ifBlank { ActivityWatchClient.DEFAULT_BASE_URL },
            apiKey = apiKey,
        )
        val saved = runCatching { ActivitySettings.save(file.toPath(), next) }
        if (saved.isFailure) {
            return "保存失败：" + (saved.exceptionOrNull()?.message ?: "写不进 " + file.absolutePath)
        }
        // 丢掉缓存的引擎/同步器，下一次 ensure 会用新地址重建。
        activityAggregator = null
        activitySync = null
        activitySettingsCache = null
        val engine = ensureActivityEngine()
        return if (engine != null) "已保存数据源：" + next.baseUrl else (activityMessage ?: "数据源已保存，但活动库打不开")
    }

    private suspend fun <T> activityIo(block: suspend () -> T): T =
        activityLock.withLock { withContext(Dispatchers.IO) { block() } }

    /**
     * 跑一轮同步，返回一句给界面看的话。
     *
     * AW 没开不算错误：`ActivitySync` 把网络错误收进 `SyncReport.error`，这里把它变成人话，
     * 用户开 AW/修配置后下一轮自己恢复。
     */
    internal suspend fun syncActivity(): String {
        ensureActivityEngine() ?: return activityMessage ?: "活动库打不开"
        val sync = activitySync ?: return "活动库打不开"
        val report = runCatching { activityIo { sync.syncOnce() } }
            .getOrElse { error ->
                val text = "活动同步失败：" + (error.message ?: "未知原因")
                activityMessage = text
                return text
            }
        return when {
            report.skipped -> {
                activityMessage = null
                "活动采集在 settings.json 里关掉了（enabled=false）"
            }

            report.error != null -> {
                val text = "活动同步失败：" + report.error
                activityMessage = text
                text
            }

            else -> {
                activityMessage = null
                activitySyncedAtMs = report.nowMs
                // 新同步进来的屏幕使用可能已经够让本周某个节点自动完成：同步成功后对一次账。
                runCatching { reconcileTimeAutoCompletions() }
                "已同步 " + report.buckets + " 个 bucket、" + report.rows + " 条事件"
            }
        }
    }

    /** 某一天的汇总；库没打开 / 读失败时返回 null（错误在 [activityMessage]）。 */
    internal suspend fun activityDay(dayMs: Long): DaySummary? {
        val aggregator = ensureActivityEngine() ?: return null
        return runCatching { activityIo { aggregator.daySummary(dayMs) } }
            .getOrElse { error ->
                activityMessage = "活动数据读取失败：" + (error.message ?: "未知原因")
                null
            }
    }

    /** 某一天的清洗后时间轴（时间轴 / 详情用）。 */
    internal suspend fun activitySegments(dayMs: Long): List<Segment> {
        val aggregator = ensureActivityEngine() ?: return emptyList()
        return runCatching { activityIo { aggregator.segments(dayMs) } }
            .getOrElse { error ->
                activityMessage = "活动数据读取失败：" + (error.message ?: "未知原因")
                emptyList()
            }
    }

    /** 一段日期范围的汇总（含首尾两天）。 */
    internal suspend fun activityRange(firstDayMs: Long, lastDayMs: Long): RangeSummary? {
        val aggregator = ensureActivityEngine() ?: return null
        return runCatching { activityIo { aggregator.rangeSummary(firstDayMs, lastDayMs) } }
            .getOrElse { error ->
                activityMessage = "活动数据读取失败：" + (error.message ?: "未知原因")
                null
            }
    }

    /** 应用排行；[categoryId] 非空时只看该分类及其所有后代。 */
    internal suspend fun activityAppRanking(dayMs: Long, categoryId: String? = null): List<AppSlice> {
        val aggregator = ensureActivityEngine() ?: return emptyList()
        return runCatching { activityIo { aggregator.appRanking(dayMs, categoryId) } }
            .getOrElse { error ->
                activityMessage = "活动数据读取失败：" + (error.message ?: "未知原因")
                emptyList()
            }
    }

    /** 「为什么归到这个分类」：详情浮层里的规则调试。 */
    internal suspend fun activityExplain(app: String?, title: String?, url: String?): ClassificationExplanation? {
        val aggregator = ensureActivityEngine() ?: return null
        return runCatching { aggregator.explain(app, title, url) }.getOrNull()
    }

    /** 分类规则里编译不过的正则（有问题时活动页要提示，而不是静默把时间算成未分类）。 */
    internal fun activityProblems(): List<String> = activityAggregator?.classifierProblems ?: emptyList()

    /** 当前分类树（「分类规则」页渲染用）；引擎没开时先开。 */
    internal suspend fun activityTaxonomySnapshot(): ActivityTaxonomy? {
        ensureActivityEngine() ?: return null
        return activityTaxonomy
    }

    /**
     * 保存分类树：先校验，再落盘，最后换掉整理器里的分类器 —— 不用关库，下一次取数就用新规则。
     *
     * 返回空列表表示保存成功；非空是给界面逐条显示的问题（校验错误 + 编译不过的正则）。
     * 保存失败时旧的 [activityTaxonomy] 不动，页面仍能继续用。
     */
    internal suspend fun saveActivityTaxonomy(next: ActivityTaxonomy): List<String> {
        ensureActivityEngine() ?: return listOf(activityMessage ?: "活动库打不开")
        val problems = (next.validate() + ActivityClassifier(next).problems).distinct()
        if (problems.isNotEmpty()) return problems
        val taxonomyStore = activityTaxonomyStore ?: return listOf("活动库打不开")
        val failure = runCatching {
            activityIo {
                taxonomyStore.save(next)
                activityTaxonomy = next
                val store = activityStore
                val settings = activitySettingsCache
                if (store != null && settings != null) {
                    activityAggregator = ActivityAggregator(store, settings, next)
                }
            }
        }.exceptionOrNull()
        if (failure != null) return listOf("分类规则保存失败：" + (failure.message ?: "未知原因"))
        activityMessage = null
        return emptyList()
    }

    // ---------------------------------------------------------------- 活动 ↔ 任务归因

    /**
     * 归因的 `taskRef` 约定：学习计划的 occurrence（含 `todo_id` 的待办型 occurrence）。
     *
     * 这里只拼字符串，activity 模块不认识它；哪天换成别的锚点（任务型 PlanService、笔记），
     * 只改这一个函数与 UI 的候选列表，数据层不用动。
     */
    internal fun occurrenceTaskRef(occurrenceId: String): String = "occurrence:$occurrenceId"

    private fun activityDate(dayMs: Long): LocalDate =
        Instant.ofEpochMilli(dayMs).atZone(ZoneId.systemDefault()).toLocalDate()

    /** 某天（按 settings.dayStartHour 切）的全部归因，含 AI 待确认与已否掉的。 */
    internal suspend fun activityAttributions(dayMs: Long): List<Attribution> {
        ensureActivityEngine() ?: return emptyList()
        val settings = activitySettingsCache ?: return emptyList()
        val store = activityStore ?: return emptyList()
        return runCatching {
            activityIo { store.attributionsInRange(settings.dayStartMs(dayMs), settings.dayEndMs(dayMs)) }
        }.getOrElse { error ->
            activityMessage = "归因读取失败：" + (error.message ?: "未知原因")
            emptyList()
        }
    }

    /**
     * 写一条归因（手动标记 / 忽略区间 / 将来规则都走这里）。
     *
     * 返回空列表表示成功；非空是给界面显示的一句话。区间会被限制在当天之内吗？
     * 不会 —— 归因是独立的时间事实，允许跨天；这里是通用写入，不做业务裁剪。
     */
    internal suspend fun activityAddAttribution(
        fromMs: Long,
        toMs: Long,
        taskRef: String,
        source: String = AttributionSource.MANUAL,
        confidence: Double = 1.0,
        reason: String? = null,
    ): List<String> {
        if (toMs <= fromMs) return listOf("时间区间为空，没法归因")
        ensureActivityEngine() ?: return listOf(activityMessage ?: "活动库打不开")
        val store = activityStore ?: return listOf("活动库打不开")
        val failure = runCatching {
            activityIo {
                store.insertAttribution(
                    Attribution(
                        fromMs = fromMs,
                        toMs = toMs,
                        taskRef = taskRef,
                        source = source,
                        confidence = confidence,
                        reason = reason,
                    ),
                )
            }
        }.exceptionOrNull()
        if (failure != null) return listOf("归因保存失败：" + (failure.message ?: "未知原因"))
        activityMessage = null
        // 刚归因的这段屏幕使用可能已经够让某个计划节点自动完成：当场对一次账。
        // 失败不影响归因本身（归因已经写进去了），只是少一次自动勾选。
        runCatching { reconcileTimeAutoCompletions(activityDate(fromMs)) }
        return emptyList()
    }

    /** 标记一段「与任何任务无关」：不参与任务时长，之后 AI 也不再分析这段。 */
    internal suspend fun activityIgnoreRange(fromMs: Long, toMs: Long): List<String> = activityAddAttribution(
        fromMs = fromMs,
        toMs = toMs,
        taskRef = NO_TASK_REF,
        reason = "用户标记为与任务无关",
    )

    internal suspend fun activityDeleteAttribution(id: Long): Boolean {
        ensureActivityEngine() ?: return false
        val store = activityStore ?: return false
        return runCatching { activityIo { store.deleteAttribution(id) } }.getOrDefault(false)
    }

    internal suspend fun activitySetAttributionStatus(id: Long, status: String): Boolean {
        ensureActivityEngine() ?: return false
        val store = activityStore ?: return false
        return runCatching { activityIo { store.updateAttributionStatus(id, status) } }.getOrDefault(false)
    }

    /** 某天按任务归因的总时长（只算 applied、不含 `#none`）。 */
    internal suspend fun activityTaskTimes(dayMs: Long): List<TaskTime> {
        val aggregator = ensureActivityEngine() ?: return emptyList()
        return runCatching { activityIo { aggregator.taskTimes(dayMs) } }.getOrDefault(emptyList())
    }

    /** 某段范围的按任务归因总时长（任务时间视图「本周」用）。 */
    internal suspend fun activityTaskTimes(firstDayMs: Long, lastDayMs: Long): List<TaskTime> {
        val aggregator = ensureActivityEngine() ?: return emptyList()
        return runCatching { activityIo { aggregator.taskTimes(firstDayMs, lastDayMs) } }.getOrDefault(emptyList())
    }

    /** 计划页徽标用：某天 occurrenceId → 已归因毫秒（只取 `occurrence:` 前缀的 taskRef）。 */
    internal suspend fun activityOccurrenceMinutes(day: LocalDate): Map<String, Long> {
        val dayMs = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return activityTaskTimes(dayMs)
            .mapNotNull { time ->
                val id = time.taskRef.removePrefix("occurrence:")
                if (id != time.taskRef && id.isNotEmpty()) id to time.durationMs else null
            }
            .toMap()
    }

    /**
     * 屏幕使用来源的「学的是什么」：某天 occurrenceId → 归因片段里停留最久的窗口/标签标题。
     *
     * 只用于计划页「AI 自动完成」卡片上写清来源（例如「学习 · CPU 是如何执行程序的？ - 小林coding」），
     * 不参与是否完成的判定；活动库里没有可用标题时返回空串，卡片回退成「来自屏幕使用」。
     */
    internal suspend fun activityOccurrenceTitles(day: LocalDate): Map<String, String> {
        val dayMs = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val byOccurrence = LinkedHashMap<String, MutableMap<String, Long>>()
        activitySegments(dayMs).forEach { segment ->
            val ref = segment.taskRef ?: return@forEach
            val id = ref.removePrefix("occurrence:")
            if (id == ref || id.isEmpty()) return@forEach
            val title = segment.title?.trim().orEmpty().ifBlank { segment.app?.trim().orEmpty() }
            if (title.isBlank()) return@forEach
            val titles = byOccurrence.getOrPut(id) { LinkedHashMap() }
            titles[title] = (titles[title] ?: 0L) + segment.durationMs
        }
        return byOccurrence.mapValues { (_, titles) ->
            titles.maxByOrNull { it.value }?.key.orEmpty()
        }
    }

    /**
     * 选中那一周的实际投入：把窗口活动按 `occurrence:` 归因到周内节点上求和。
     *
     * 取「选中周」而不是写死本周：卡片上说的数字必须和左边周卡/天条指着的是同一周，
     * 否则用户会看到「本周 12/14」配着别的周的时长。
     */
    internal suspend fun planWeekAttributedMinutes(): Long {
        val days = planDays
        if (days.isEmpty() || planSelectedWeek == null) return 0L
        val ids = days.flatMap { day -> day.items.map { it.occurrenceId } }.toSet()
        if (ids.isEmpty()) return 0L
        var total = 0L
        for (day in days) {
            val parsed = runCatching { LocalDate.parse(day.day) }.getOrNull() ?: continue
            val attributed = runCatching { activityOccurrenceMinutes(parsed) }.getOrDefault(emptyMap())
            total += attributed.filterKeys { it in ids }.values.sum()
        }
        return total
    }

    /** 任务时间视图：计划里当天的任务 + 已归因时长 + 未归因片段 + AI 待确认建议。 */
    internal suspend fun activityTaskReport(dayMs: Long): ActivityTaskReport {
        val aggregator = ensureActivityEngine() ?: return ActivityTaskReport(dayMs, emptyList(), emptyList(), emptyList(), null, false)
        val times = runCatching { activityIo { aggregator.taskTimes(dayMs) } }.getOrDefault(emptyList())
            .associate { it.taskRef to it.durationMs }
        val rows = ArrayList<ActivityTaskRow>()

        val service = learningPlan()
        val planId = planFocusId ?: service?.activePlanId()
        val day = if (service != null && planId != null) {
            runCatching { service.today(planId, activityDate(dayMs).toString()) }.getOrNull()
        } else {
            null
        }
        val doneIds = day?.completed?.map { it.id }?.toSet().orEmpty()
        day?.occurrences?.forEach { occurrence ->
            val ref = occurrenceTaskRef(occurrence.id)
            rows += ActivityTaskRow(
                taskRef = ref,
                title = occurrence.title,
                detail = listOfNotNull(
                    occurrence.chapter?.takeIf { it.isNotBlank() },
                    "预计 " + occurrence.minutes + " 分钟",
                ).joinToString(" · "),
                plannedMinutes = occurrence.minutes,
                attributedMs = times[ref] ?: 0L,
                done = occurrence.id in doneIds,
            )
        }

        // 有归因、但这天的计划里找不到对应 occurrence（任务被移走/延期/删了）：也列出来，不能丢时长。
        val known = rows.map { it.taskRef }.toSet()
        times.entries
            .filter { it.key !in known }
            .sortedByDescending { it.value }
            .forEach { (ref, ms) ->
                rows += ActivityTaskRow(
                    taskRef = ref,
                    title = "计划外的任务",
                    detail = ref,
                    plannedMinutes = null,
                    attributedMs = ms,
                    done = false,
                    unknown = true,
                )
            }

        val proposals = activityAttributions(dayMs).filter { it.status == AttributionStatus.PROPOSED }
        val unattributed = runCatching { activityIo { aggregator.unattributedSegments(dayMs) } }
            .getOrDefault(emptyList())
        return ActivityTaskReport(
            dayMs = dayMs,
            rows = rows,
            unattributed = unattributed,
            proposals = proposals,
            planTitle = planTitle.takeIf { day != null },
            hasPlan = day != null,
        )
    }

    /**
     * 让 AI 把未归因的片段对到当天的任务上，结果写成 `proposed` 等用户确认。
     *
     * 只分析 [Attributions.uncovered]（没被手动/规则/AI 判断过的空档）——
     * 用户明确要求「不能绑定的活动不要反复分析」，所以判断过的区间直接跳过。
     * 隐私：只发进程名 + 窗口标题（过 titleRedactions），URL 一律不发。
     */
    internal suspend fun activityProposeAttributions(dayMs: Long): String {
        val aggregator = ensureActivityEngine() ?: return activityMessage ?: "活动库打不开"
        val settings = activitySettingsCache ?: return "活动库打不开"
        if (!settings.attributionAiEnabled) {
            return "AI 归因在 activity/settings.json 里关掉了（attributionAiEnabled=false）"
        }
        val store = activityStore ?: return "活动库打不开"
        val fromMs = settings.dayStartMs(dayMs)
        val toMs = settings.dayEndMs(dayMs)
        val existing = runCatching { activityIo { store.attributionsInRange(fromMs, toMs) } }
            .getOrElse { return "归因读取失败：" + (it.message ?: "未知原因") }
        val gaps = Attributions.uncovered(fromMs, toMs, existing)
        if (gaps.isEmpty()) return "这一天的时间都已经判断过，没有需要再分析的片段"

        val segments = runCatching { activityIo { aggregator.segments(dayMs) } }
            .getOrElse { return "活动数据读取失败：" + (it.message ?: "未知原因") }
        val blocks = attributionBlocks(segments, gaps)
        if (blocks.isEmpty()) return "没有足够长的未归因片段（至少 2 分钟）"

        val candidates = attributionCandidates(dayMs)
        if (candidates.isEmpty()) return "这一天的计划里没有可对照的任务，先排好计划再让 AI 归因"

        val llm = llmClientOrNull() ?: return "还没配置模型（llm.json），AI 归因暂时用不了"
        val messages = attributionPrompt(settings, activityDate(dayMs), candidates, blocks.take(80))
        val raw = runCatching {
            withTimeoutOrNull(90_000) { llm.complete(messages) }
        }.getOrNull() ?: return "AI 归因超时或请求失败，稍后再试"
        val assignments = parseAttributionReply(raw)
        if (assignments.isEmpty()) return "AI 没有给出可用的归因（回复片段：" + raw.take(120) + "）"

        val byBlock = blocks.associateBy { it.id }
        val candidateRefs = candidates.map { it.ref }.toSet()
        val inserted = ArrayList<Attribution>()
        for (assignment in assignments) {
            val block = byBlock[assignment.block] ?: continue
            val ref = assignment.task.trim().let { if (it.startsWith("occurrence:")) it else occurrenceTaskRef(it) }
            if (ref !in candidateRefs) continue
            // 同一任务在同一段已经被建议/确认过就不再重复写。
            val duplicate = existing.any {
                it.taskRef == ref && Attributions.overlapMs(it, block.fromMs, block.toMs) * 2 >= block.durationMs
            }
            if (duplicate) continue
            inserted += Attribution(
                fromMs = block.fromMs,
                toMs = block.toMs,
                taskRef = ref,
                source = AttributionSource.AI,
                confidence = assignment.confidence,
                status = AttributionStatus.PROPOSED,
                reason = ("AI 建议（" + (block.app ?: "未知进程") + "）").take(120),
            )
        }
        if (inserted.isEmpty()) return "AI 的建议都对不上现有任务，已丢弃（可检查模型配置）"
        val failure = runCatching {
            activityIo { inserted.forEach { store.insertAttribution(it) } }
        }.exceptionOrNull()
        if (failure != null) return "AI 建议保存失败：" + (failure.message ?: "未知原因")
        return "AI 给出 " + inserted.size + " 条建议，请在上面确认或忽略"
    }

    private data class AttributionBlock(
        val id: Int,
        val fromMs: Long,
        val toMs: Long,
        val app: String?,
        val title: String?,
        val categoryPath: String,
    ) {
        val durationMs: Long get() = toMs - fromMs
    }

    /** 把未归因片段切成 ≤20 分钟的块：太长的一段模型很难判断「整段都在做同一件事」。 */
    private fun attributionBlocks(segments: List<Segment>, gaps: List<LongRange>): List<AttributionBlock> {
        val out = ArrayList<AttributionBlock>()
        var id = 0
        for (gap in gaps) {
            for (segment in segments) {
                val start = maxOf(segment.fromMs, gap.first)
                val end = minOf(segment.toMs, gap.last + 1)
                if (end <= start) continue
                var cursor = start
                while (cursor < end) {
                    val blockEnd = minOf(cursor + ATTRIBUTION_BLOCK_MS, end)
                    if (blockEnd - cursor >= ATTRIBUTION_MIN_BLOCK_MS) {
                        out += AttributionBlock(
                            id = id++,
                            fromMs = cursor,
                            toMs = blockEnd,
                            app = segment.app,
                            title = segment.title,
                            categoryPath = segment.categoryPath,
                        )
                    }
                    cursor = blockEnd
                }
            }
        }
        return out
    }

    private data class TaskCandidate(val ref: String, val title: String, val chapter: String?, val minutes: Int)

    private suspend fun attributionCandidates(dayMs: Long): List<TaskCandidate> {
        val service = learningPlan() ?: return emptyList()
        val planId = planFocusId ?: service.activePlanId() ?: return emptyList()
        val day = runCatching { service.today(planId, activityDate(dayMs).toString()) }.getOrNull()
            ?: return emptyList()
        return day.occurrences.map {
            TaskCandidate(occurrenceTaskRef(it.id), it.title, it.chapter, it.minutes)
        }
    }

    private fun attributionPrompt(
        settings: ActivitySettings,
        date: LocalDate,
        candidates: List<TaskCandidate>,
        blocks: List<AttributionBlock>,
    ): List<LlmMessage> {
        val system = """
            你是 Trellis 的学习时间归因助手：把用户电脑上的活动片段对到当天的学习任务上。

            输出规则（严格遵守）：
            1. 只输出一个 JSON 数组，不要任何解释、不要 markdown 代码块。
            2. 数组元素形如 {"block": 3, "task": "occurrence:xxx", "confidence": 0.8}；
               block 是片段编号，task 必须来自给定任务清单的 ref，confidence 是 0 到 1 的数。
            3. 只有确实可能是在做该任务时才输出；拿不准就省略这个片段（宁缺毋滥）。
            4. 看视频、游戏、闲聊、系统设置等与任务无关的片段不要输出；它们会被用户手动标成无关。
            5. 一段片段最多对到一个任务。
        """.trimIndent()
        val taskLines = candidates.joinToString("\n") { candidate ->
            val extra = listOfNotNull(
                candidate.chapter?.takeIf { it.isNotBlank() },
                "预计 " + candidate.minutes + " 分钟",
            ).joinToString("，")
            "- " + candidate.ref + " | " + candidate.title + if (extra.isBlank()) "" else "（$extra）"
        }
        val blockLines = blocks.joinToString("\n") { block ->
            val app = block.app ?: "（未知进程）"
            val title = if (settings.attributionAiSendTitles) redactTitle(block.title, settings) else null
            val parts = listOfNotNull(
                "#" + block.id,
                clockLabel(block.fromMs) + "-" + clockLabel(block.toMs),
                app,
                title?.takeIf { it.isNotBlank() },
                block.categoryPath,
            )
            parts.joinToString(" | ")
        }
        val user = """
            日期：$date

            当天的任务：
            $taskLines

            未归因的电脑活动片段（每段 ≤20 分钟）：
            $blockLines
        """.trimIndent()
        return listOf(LlmMessage(LlmRole.System, system), LlmMessage(LlmRole.User, user))
    }

    private fun redactTitle(title: String?, settings: ActivitySettings): String? {
        val source = title ?: return null
        var out = source
        for (pattern in settings.titleRedactions) {
            val regex = try {
                Regex(pattern, RegexOption.IGNORE_CASE)
            } catch (_: Exception) {
                null
            }
            if (regex != null) out = regex.replace(out, "***")
        }
        return out
    }

    private fun clockLabel(ms: Long): String {
        val time = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
        return String.format("%02d:%02d", time.hour, time.minute)
    }

    private data class AiAssignment(val block: Int, val task: String, val confidence: Double)

    private fun parseAttributionReply(raw: String): List<AiAssignment> {
        val text = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val array = runCatching { json.parseToJsonElement(text.substring(start, end + 1)).jsonArray }
            .getOrNull() ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val block = obj["block"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val task = obj["task"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val confidence = obj["confidence"]?.jsonPrimitive?.doubleOrNull ?: 0.5
            AiAssignment(block, task, confidence.coerceIn(0.0, 1.0))
        }
    }

    companion object {

        private fun defaultHome(): File =
            System.getenv("TRELLIS_HOME")?.takeIf { it.isNotBlank() }?.let { File(it) }
                ?: File(System.getProperty("user.home"), ".trellis")

        /** 桌面与 Android 的正式启动入口，测试可直接用 [create] 指定计划后端。 */
        suspend fun createForLaunch(home: File = defaultHome()): AppRuntime {
            val tree = when (System.getenv("TRELLIS_PLAN_TREE")?.trim()) {
                "0" -> false
                "1" -> true
                else -> !UiPrefsStore(home).load().useLegacyLearningPlans
            }
            return create(home, planTreeEnabled = tree)
        }

        /** [home] 可注入，测试就不必污染真实的家目录。 */
        suspend fun create(
            home: File = defaultHome(),
            /**
             * 只给测试用：往内置插件里再塞几个。
             *
             * 产品里不该有「只为演示而存在」的插件——之前那个「危险操作」占着首页一格、
             * 又没有任何真实用途，已经移到这里之外的测试夹具里了。
             */
            extraBuiltins: List<Plugin> = emptyList(),
            /** 供测试和预览注入计划后端，正式入口见 [createForLaunch]。 */
            planTreeEnabled: Boolean = System.getenv("TRELLIS_PLAN_TREE")?.trim() == "1",
        ): AppRuntime {
            val runtime = AppRuntime()
            // 时间源先定：内核、计划后端、AI 工具都从同一个钟取时间（规范见 docs/time-conventions.md）。
            // 调试模式开关也先读：它决定要不要恢复上次拨的模拟日期（见 createTrellisClock）。
            runtime.devPrefsStore = DevPrefsStore(home)
            runtime.devPrefs = runtime.devPrefsStore.load()
            val clockSetup = createTrellisClock(home, debugMode = runtime.devPrefs.debugMode)
            runtime.clock = clockSetup.clock
            runtime.devModeEnabled = clockSetup.devMode
            runtime.devModeForcedByEnv = clockSetup.devModeFromEnv
            runtime.devClockAllowed = clockSetup.allowed
            runtime.devClockRejectedReason = clockSetup.rejectedReason
            runtime.devClockOnRealHome = clockSetup.realDataHome
            runtime.devClockStore = DevClockStore(home)
            val storeFile = File(home, "store.json")
            val pluginsDir = File(home, "plugins").apply { mkdirs() }

            val kernel = Kernel.boot(
                KernelConfig(
                    sdkVersion = SemVer.parse("1.0.0"),
                    platform = if (HostPlatform.isDesktop) Platform.JVM else Platform.ANDROID,
                    pluginsDir = pluginsDir.absolutePath,
                    loaders = listOf(
                        BuiltinLoader(
                            listOf(
                                PlanCorePlugin(),
                                PlanUiPlugin(runtime),
                                // 知识库的宿主动作（打开/新建笔记），给脚本/DSL 插件按钮用。
                                KnowledgeNotePlugin(runtime),
                                // 通用宿主动作（切页 / 写笔记 / 发通知 / 开计时器），供插件自由组合。
                                HostPlugin(runtime),
                                // 默认主题包也是插件：可在插件页停用，停用后回落默认配色。
                                BentoThemePlugin(),
                                // 第二个内置主题（「书桌」）。两套并列是 2026-11-06 评审的
                                // 决策 1：先看截图再定谁当默认，不猜。
                                DeskThemePlugin(),
                            ) + extraBuiltins,
                        ),
                        DslLoader(JvmPluginFileSystem()),
                        ScriptLoader(JvmPluginFileSystem()),
                    ),
                    storage = FileStorageBackend(storeFile),
                    // 「删除」要真的动文件：移进 <plugins>/.trash，7 天后连数据一起清。
                    pluginFiles = JvmPluginFileStore(pluginsDir),
                    // 审计落盘：装/启用/停用/删除/彻底删除都留一行证据，重启后还能查。
                    auditLedger = FileAuditLedger(File(home, "audit.log")),
                    // 刻意**不**在这里挂授权对话框：
                    // 内核启动时会调用它，而那时界面还没起来  弹不出框也答不了，
                    // 唯一的结果就是死锁（这个坑真踩到了）。
                    // 授权改成「插件详情页里点一下」，见 grantAndReload()。
                ),
            )
            val plan = kernel.extensions.service(PlanService::class)
                ?: error("core.plan 没有发布 PlanService")

            runtime.kernel = kernel
            runtime.planService = plan
            runtime.storeFile = storeFile
            runtime.pluginsDir = pluginsDir
            runtime.home = home
            // 新计划模块的 SQLite 与旧 plan.db 隔离；只有 dev flag 打开时才建/读。
            runtime.planTreeEnabled = planTreeEnabled
            if (planTreeEnabled) {
                runCatching {
                    runtime.treePlanService = openSqliteTreePlanService(
                        File(home, "plans/plan-tree.db").toPath(),
                    ) { runtime.clock.nowMs() }
                    runtime.treePlanDocStore = TreePlanDocStore(home)
                }.onFailure {
                    runtime.planTreeEnabled = false
                    runtime.treePlanMessage = "新计划库打不开：" + (it.message ?: "未知错误")
                }
            }
            // 模拟时间必须让人看见：启动日志 + 页面徽章，不允许静默生效。
            runtime.simulatedToday = clockSetup.clock.simulatedDate()
            if (runtime.simulatedToday != null) {
                runtime.appendAppLog(
                    "模拟时间：" + runtime.simulatedToday + "（真实 " + LocalDate.now() + "）" +
                        "；数据目录 " + home.absolutePath,
                )
            }
            clockSetup.rejectedReason?.let { runtime.appendAppLog("调试时钟未启用：$it") }
            runtime.layoutStore = LayoutStore(home)
            runtime.cardLayout = runtime.layoutStore.load()
            runtime.uiPrefsStore = UiPrefsStore(home)
            runtime.uiPrefs = runtime.uiPrefsStore.load()
            runtime.markdownKeyStore = MarkdownKeyStore(home)
            runtime.markdownKeys = runtime.markdownKeyStore.load()
            runtime.studyPrefsStore = StudyPrefsStore(home)
            runtime.studyPrefs = runtime.studyPrefsStore.load()
            runtime.pluginUsageStore = PluginUsageStore(home)
            runtime.pluginUsage.putAll(runtime.pluginUsageStore.load())
            // 启动时正在用的插件主题算「正在用」：插件页悬停那句「正在使用 · 刚刚」
            // 描述的就是这一刻，不该显示上次切主题的时间。
            runtime.uiPrefs.theme.substringBefore("/").takeIf { runtime.uiPrefs.theme.contains("/") }?.let {
                runtime.pluginUsage[it] = System.currentTimeMillis()
                runtime.pluginUsageStore.save(runtime.pluginUsage)
            }
            runtime.pluginStyleStore = PluginStyleStore(home)
            runtime.pluginCardStyles = runtime.pluginStyleStore.load()
            runtime.planDocStore = PlanDocStore(home)
            runtime.planWorkflowStore = PlanWorkflowStore(home)
            // 启动时清一次计划文档孤儿（软删计划的文档、没人认领的草稿）：
            // 草稿是流程第一段的中间产物，流程取消后文件没人删，知识库左栏会一直挂着它。
            runCatching { runtime.pruneOrphanPlanDocs() }
            runtime.chatStore = ChatStore(home) { line -> runtime.appendAppLog(line) }
            runtime.planSessionStore = PlanSessionStore(home)
            runtime.knowledgeStore = KnowledgeStore(home, runtime.clock)
            runtime.stewardStore = StewardStore(home)
            // 用户明确说过旧的「计划检查」可以直接删；迁移顺手清掉残留文件。
            runtime.stewardStore.migrateLegacyPlanCheck()
            runtime.stewardSettings = runtime.stewardStore.settings()
            runtime.notifier = Notifier.create()
            runtime.stewardRuntime = StewardRuntime(
                store = runtime.stewardStore,
                ports = runtime.stewardPorts(),
                clock = { runtime.clock.nowMs() },
                zone = runtime.clock.zone,
            )
            runtime.ensureStewardSession()
            runtime.loadChatSessions()
            // 聊天器的默认行为就是「接着上次说」：启动时把最近一段接回去，
            // 而不是每次都从空白开始、让人以为记录丢了。管家那段常驻在列表最上面，
            // 但不抢默认视图 —— 打开应用先看普通会话。
            runtime.chatSessions.firstOrNull { it.kind == SessionKind.Manager }
                ?.let { runtime.openChat(it.id) }
            runtime.onWindowFocused()
            runtime.startStewardTicker()
            runtime.reloadExamBank()
            runtime.wireApprovalDialog()

            if (!runtime.planTreeEnabled && plan.plans().isEmpty()) plan.createPlan("我的第一个计划")
            runtime.refresh()
            // 待办板上的计划节点是启动时就要有的：不点计划页也得看得见。
            if (!runtime.planTreeEnabled) runtime.refreshPlan()
            if (runtime.planTreeEnabled) runtime.refreshTreePlans()
            runtime.restoreFocusTimer()
            // 账号：本地缓存先读出来（离线也能显示），后台用 token 校验一次。
            runtime.accountStore = AccountStore(home)
            runtime.account = runtime.accountStore.load()?.let { saved ->
                // 账号缓存里可能还留着旧的临时隧道地址：登录态迁移到内置的固定服务器。
                val fixed = saved.copy(
                    serverUrl = SyncConfig.DEFAULT_BASE_URL,
                    gatewayToken = SyncConfig.DEFAULT_TOKEN,
                )
                if (fixed != saved) runCatching { runtime.accountStore.save(fixed) }
                fixed
            }
            // 多端同步：配置存在才启动；后台拉一次，然后每 60 秒一次。
            runtime.restartSync()
            runtime.syncScope.launch { runtime.refreshAccountSession() }

            // 截图/联调用：TRELLIS_DEMO_CHOICES="这次先改哪块？|对话页|计划页|先都不改" 模拟「模型调了
            // ask_choices」：第一段是问题，其余是选项。真实路径是模型调工具，这里只是省得每次都等模型。
            System.getenv("TRELLIS_DEMO_CHOICES")?.takeIf { it.isNotBlank() }?.let { raw ->
                val parts = raw.split("|").map { it.trim() }
                runtime.offerChoices(parts.first(), parts.drop(1))
            }
            // 演示「歧义先问」：TRELLIS_DEMO_SEND="帮我弄一下" 启动后自动发这句，
            // 走的是完整流程（意图 → 歧义 → 反问 + 按钮），不是摆假数据。
            System.getenv("TRELLIS_DEMO_SEND")?.takeIf { it.isNotBlank() }?.let { line ->
                runtime.launchDemoSend(line)
            }
            return runtime
        }
    }
}

/**
 * 启动时落在哪一页。默认任务页；`TRELLIS_TAB=plan|chat|knowledge|plugins|diag|settings` 可用于演示/截图，
 * 省得每次手动点导航（也省得用鼠标自动化去点 —— 那个把窗口点最小化过）。
 */
private fun initialTab(): Int = when (System.getenv("TRELLIS_TAB")?.trim()?.lowercase()) {
    "plan" -> TAB_PLAN
    "chat" -> TAB_CHAT
    "activity" -> TAB_ACTIVITY
    "knowledge", "kb" -> TAB_KNOWLEDGE
    "plugins" -> TAB_PLUGINS
    "diag" -> TAB_DIAG
    "settings" -> TAB_SETTINGS
    else -> TAB_TASKS
}

/**
 * 「今天」的边界由**界面层**给出，领域层不该猜时区  这是 PlanService.summary 的约定。
 * 用注入时钟的 zone（开发者模式拨日期后，边界也跟着模拟日期走）。
 */
private fun endOfTodayMs(nowMs: Long, zone: ZoneId): Long {
    return Instant.ofEpochMilli(nowMs)
        .atZone(zone)
        .toLocalDate()
        .plusDays(1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
}

/** 回收站里的一项：删掉的插件，以及它什么时候会被真正清掉。 */
data class RecycleEntry(val id: PluginId, val name: String, val deadlineMs: Long) {

    /** 还剩几天。向上取整  剩 3 小时也该说「还有 1 天」，说 0 天像过期了。 */
    fun daysLeft(nowMs: Long): Int =
        ((deadlineMs - nowMs + 86_399_999L) / 86_400_000L).toInt().coerceAtLeast(0)
}

/**
 * 宿主替模型写的「内部指令」文本（自动排周计划回合）。
 *
 * E-04：这些不是用户说的话，不该进 User 行、也不该被当成会话标题。
 * 只用于标题选择与调试判断；旧会话里已经存在的行照常可读。
 */
/**
 * 该标记哪张提问卡：锚点行优先，找不到再退回最后一张 Open（旧数据/无锚点）。
 *
 * 锚点只看「仍是 Open 且确实带卡」的行；用户已经答过/过期的行不会被误标。
 */
internal fun pickOpenAskIndex(chat: List<ChatLine>, anchorLineId: Long?): Int {
    if (anchorLineId != null) {
        val anchored = chat.indexOfFirst {
            it.id == anchorLineId && it.ask != null && it.askState == AskState.Open
        }
        if (anchored >= 0) return anchored
    }
    return chat.indexOfLast { it.ask != null && it.askState == AskState.Open }
}

internal fun isInternalTurnPrompt(text: String): Boolean {
    val trimmed = text.trimStart()
    return trimmed.startsWith("【代排】") || trimmed.startsWith("【周计划】")
}

// ---- 一轮差异/撤销的纯逻辑（E-02）----
//
/**
 * 找不到某一轮的撤销记录时，给界面一句准确的话。
 *
 * 两种原因完全不同：撤回记录只在内存、重启就没了；也可能它已经排到第 13 轮之后，
 * 被「只保留最近 12 轮」的窗口挤掉了。以前统说「重启后」，用户会以为程序刚重启过。
 * 纯函数，单测直接钉住两种措辞。
 */
internal fun roundUndoMissingHint(evicted: Boolean): String =
    if (evicted) "只保留最近 12 轮，这一轮已经超出撤销窗口" else "重启后旧轮次不可撤销"

// 放在类外是为了能单测：轮开始/结束只是取快照的时机问题，真正「差在哪、能不能安全撤销、
// 撤销时改哪些键」都是纯数据变换。宿主状态只快照自己管的四样：布局、界面偏好、
// 逐插件卡片样式、插件 id 集合；插件的装/删不在宿主撤销范围里（那是内核的文件与数据）。

/**
 * 某一时刻宿主的可变状态。
 *
 * 只快照「宿主自己管的东西」：布局、界面偏好、逐插件卡片样式。
 * 插件的装/删不在这里 —— 那是内核的文件与数据，完整撤销要走内核快照能力；
 * 这里只把它列进差异并明说「不可撤销」，不假装能退。
 */
internal data class HostSnapshot(
    val cardLayout: Map<ExtensionPointId, List<List<SlotCell>>>,
    val uiPrefs: UiPrefs,
    val pluginCardStyles: Map<PluginId, PluginCardStyle>,
    val pluginIds: Set<String>,
)

/** 一轮里真正变化的一个「键」；撤销只回滚这里记下的键。 */
internal sealed interface HostChange {
    /** 展示用的一行说明。**固化时生成**，之后不随宿主状态变化。 */
    val text: String

    /** 插件装/删走内核，不在宿主撤销范围里。 */
    val undoable: Boolean get() = true

    data class UiPrefsChange(
        val before: UiPrefs,
        val after: UiPrefs,
        override val text: String,
    ) : HostChange

    data class LayoutChange(
        val point: ExtensionPointId,
        val before: List<List<SlotCell>>?,
        val after: List<List<SlotCell>>?,
        override val text: String,
    ) : HostChange

    data class StyleChange(
        val plugin: PluginId,
        val before: PluginCardStyle?,
        val after: PluginCardStyle?,
        override val text: String,
    ) : HostChange

    data class PluginsChange(
        val added: Set<String>,
        val removed: Set<String>,
        override val text: String,
    ) : HostChange {
        override val undoable: Boolean get() = false
    }
}

/** 布局的一行说明：「空」也说得清楚，别让用户以为没这条。 */
internal fun hostLayoutText(rows: List<List<SlotCell>>?): String =
    rows?.joinToString(" | ") { row -> row.joinToString(" ") { it.pluginId.value + ":" + it.span } }
        ?: "（无）"

/** 单插件卡片样式的一行说明；没设过就是「跟随全局」。 */
internal fun hostStyleText(style: PluginCardStyle?): String =
    style?.let { it.card + " · 圆角 " + it.radius } ?: "跟随全局"

/**
 * 求两份快照之间的差异，**只记录真正变化的键**。
 *
 * 同一轮里改了又改回去的值在起点/终态里相同，自然不会出现在结果里。
 */
internal fun diffHostSnapshots(before: HostSnapshot, after: HostSnapshot): List<HostChange> {
    val changes = mutableListOf<HostChange>()
    if (before.uiPrefs != after.uiPrefs) {
        changes += HostChange.UiPrefsChange(
            before = before.uiPrefs,
            after = after.uiPrefs,
            text = "界面偏好：" + before.uiPrefs.describe() + " → " + after.uiPrefs.describe(),
        )
    }
    for (point in before.cardLayout.keys + after.cardLayout.keys) {
        val a = before.cardLayout[point]
        val b = after.cardLayout[point]
        if (a != b) {
            changes += HostChange.LayoutChange(
                point = point,
                before = a,
                after = b,
                text = "布局 " + point.value + "：" + hostLayoutText(a) + " → " + hostLayoutText(b),
            )
        }
    }
    for (id in before.pluginCardStyles.keys + after.pluginCardStyles.keys) {
        val a = before.pluginCardStyles[id]
        val b = after.pluginCardStyles[id]
        if (a != b) {
            changes += HostChange.StyleChange(
                plugin = id,
                before = a,
                after = b,
                text = "卡片样式 " + id.value + "：" + hostStyleText(a) + " → " + hostStyleText(b),
            )
        }
    }
    val added = after.pluginIds - before.pluginIds
    val removed = before.pluginIds - after.pluginIds
    if (added.isNotEmpty() || removed.isNotEmpty()) {
        val text = buildString {
            if (added.isNotEmpty()) append("装了插件：" + added.joinToString("、") + "（不可撤销）")
            if (removed.isNotEmpty()) {
                if (isNotEmpty()) append("；")
                append("移除了插件：" + removed.joinToString("、") + "（不可撤销）")
            }
        }
        changes += HostChange.PluginsChange(added = added, removed = removed, text = text)
    }
    return changes
}

/**
 * 这些改动现在还能不能安全撤销。
 *
 * 只看记录过的键：当前值必须仍等于该轮终态。用户之后改的是**别的**键时不挡撤销 ——
 * 撤销本来也不会碰那些键。
 */
internal fun changesStillMatch(changes: List<HostChange>, current: HostSnapshot): Boolean =
    changes.all { change ->
        when (change) {
            is HostChange.UiPrefsChange -> current.uiPrefs == change.after
            is HostChange.LayoutChange -> current.cardLayout[change.point] == change.after
            is HostChange.StyleChange -> current.pluginCardStyles[change.plugin] == change.after
            is HostChange.PluginsChange -> true
        }
    }

/**
 * 把这一轮记录过的键写回终态之前的值，其余键原样保留。
 *
 * 返回的是**新的快照**，不改入参；宿主拿着它去写回自己的状态。插件装/删不回滚。
 */
internal fun undoHostChanges(changes: List<HostChange>, current: HostSnapshot): HostSnapshot {
    var prefs = current.uiPrefs
    val layout = current.cardLayout.toMutableMap()
    val styles = current.pluginCardStyles.toMutableMap()
    for (change in changes) {
        when (change) {
            is HostChange.UiPrefsChange -> prefs = change.before
            is HostChange.LayoutChange ->
                if (change.before == null) layout.remove(change.point) else layout[change.point] = change.before
            is HostChange.StyleChange ->
                if (change.before == null) styles.remove(change.plugin) else styles[change.plugin] = change.before
            is HostChange.PluginsChange -> Unit
        }
    }
    return current.copy(uiPrefs = prefs, cardLayout = layout, pluginCardStyles = styles)
}

/**
 * C-29：「重排」按钮上的数字 = 抽屉里真正能拖的三段之和。
 *
 * 以前运行时只加本周逾期 + 更早欠账，漏了「待安排」那一段：抽屉里明明还列着
 * 可以拖进某天的单元，按钮上却不计数。抽成纯函数，UI 与测试共用同一口径。
 */
internal fun planRearrangeTotalCount(thisWeek: Int, backlog: Int, pool: Int): Int =
    thisWeek.coerceAtLeast(0) + backlog.coerceAtLeast(0) + pool.coerceAtLeast(0)
