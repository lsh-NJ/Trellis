package dev.trellis.app.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.trellis.activity.ActivitySettings
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.app.desktop.DataWipe
import dev.trellis.app.desktop.HostPlatform
import dev.trellis.app.desktop.LlmSaveResult
import dev.trellis.app.desktop.ModelImportDialog
import dev.trellis.app.desktop.StewardRuntime
import dev.trellis.app.desktop.TRELLIS_APP_VERSION
import dev.trellis.app.desktop.WipeResult
import dev.trellis.app.desktop.WipeScope
import dev.trellis.app.desktop.TAB_CHAT
import dev.trellis.app.desktop.parseSimulatedDate
import java.io.File
import kotlinx.coroutines.launch

/**
 * 我的：手机上的设置页。
 *
 * 区块顺序和桌面设置页一条线：配置（模型 API / 账号 / 多端同步 / 插件）→ 外观 →
 * 学习 → 通知 → 管家 → 活动数据源 → 活动 / 诊断入口 → 高级 / 开发者 → 关于。
 * 桌面的「导航位置」「密度」这类只对桌面的偏好不出现；其余影响结果的开关一个不少。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MePage(runtime: AppRuntime, onOpen: (PhoneSubPage) -> Unit) {
    var importOpen by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<LlmSaveResult?>(null) }
    var activityOpen by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var syncOpen by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = Gap.l, end = Gap.l, top = Gap.s, bottom = Gap.xxl),
        verticalArrangement = Arrangement.spacedBy(Gap.m),
    ) {
        item(key = "header") { PageHead("我的", "配置、外观、学习与管家") }

        // 与桌面设置页同一套区段顺序：配置（模型 / 账号 / 同步 / 插件）最重要，置顶；
        // 外观、学习、通知、管家随后；工具入口与开发者项沉到页面底部。
        item(key = "config") {
            MeConfigCard(
                runtime = runtime,
                importResult = importResult,
                onImport = { importOpen = true },
                onAccount = { accountOpen = true },
                onSync = { syncOpen = true },
                onPlugins = { onOpen(PhoneSubPage.Plugins) },
            )
        }

        item(key = "appearance") { AppearanceCard(runtime) }

        item(key = "study") { StudyCard(runtime) }

        item(key = "notifications") { NotificationCard(runtime) }

        item(key = "steward") { StewardCard(runtime) }

        item(key = "activity-source") {
            ActivitySourceCard(runtime, refreshKey = activityOpen, onOpenSource = { activityOpen = true })
        }

        item(key = "entries") { MeEntriesCard(onOpen) }

        item(key = "advanced") { DebugModeCard(runtime) }

        if (runtime.devModeEnabled) item(key = "dev-time") { DevTimeCard(runtime) }

        if (runtime.devModeEnabled) item(key = "dev-data") { DevDataCard(runtime) }

        item(key = "about") { AboutCard(runtime) }
    }

    if (importOpen) {
        ModelImportDialog(runtime, onDismiss = { importOpen = false }) { importResult = it }
    }

    if (activityOpen) {
        ModalBottomSheet(
            onDismissRequest = { activityOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            ActivitySourceSheet(runtime) { activityOpen = false }
        }
    }

    if (accountOpen) {
        ModalBottomSheet(
            onDismissRequest = { accountOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            AccountSheet(runtime) { accountOpen = false }
        }
    }

    if (syncOpen) {
        ModalBottomSheet(
            onDismissRequest = { syncOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            SyncSheet(runtime) { syncOpen = false }
        }
    }
}

/**
 * 顶部「配置」卡：模型 API / 账号 / 多端同步 / 插件，分组和桌面设置页的「配置」一致。
 * 这里直接放最上面——连接模型、登录、同步和插件是进设置页最常处理的四件事。
 */
@Composable
private fun MeConfigCard(
    runtime: AppRuntime,
    importResult: LlmSaveResult?,
    onImport: () -> Unit,
    onAccount: () -> Unit,
    onSync: () -> Unit,
    onPlugins: () -> Unit,
) {
    val account = runtime.account
    val plugins = runtime.pluginInfos
    val broken = plugins.count { it.errors.isNotEmpty() }
    val pluginStatus = when {
        plugins.isEmpty() -> "还没装插件"
        broken > 0 -> plugins.size.toString() + " 个 · " + broken + " 个有错误"
        else -> plugins.size.toString() + " 个 · 都在跑"
    }
    CardBox {
        SectionLabel("配置")
        Spacer(Modifier.height(Gap.xs))
        ConfigRow(
            title = "模型 API",
            summary = if (runtime.llmConfigured()) "已配置 · 来源：" + runtime.llmSource() else "未配置",
            action = "导入",
            onClick = onImport,
        )
        DividerLine()
        ConfigRow(
            title = "账号",
            summary = account?.let { it.displayName + "（" + it.username + "）" } ?: "未登录",
            action = if (account == null) "登录" else "管理",
            onClick = onAccount,
        )
        DividerLine()
        ConfigRow(title = "多端同步", summary = syncStatusText(runtime), action = "配置", onClick = onSync)
        DividerLine()
        ConfigRow(title = "插件", summary = pluginStatus, action = "进入", onClick = onPlugins)
        importResult?.takeIf { it.ok }?.let { result ->
            Spacer(Modifier.height(Gap.s))
            Text(
                result.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (result.verified) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** 配置卡里的一行：名称 + 当前状态，右端是动作与 ›。整行可点。 */
@Composable
private fun ConfigRow(title: String, summary: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = Gap.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                summary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Gap.s))
        Text(action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(Gap.xs))
        Text(
            "›",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** 外观：主题包 → 深浅色 → 字号，和桌面设置页「外观」的先后一致。 */
@Composable
private fun AppearanceCard(runtime: AppRuntime) {
    CardBox {
        SectionLabel("外观")
        Spacer(Modifier.height(Gap.m))
        Text("主题包", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        val themes = remember(runtime.tick) { runtime.themeOptions() }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Gap.s),
        ) {
            themes.forEach { (key, label) ->
                val active = runtime.uiPrefs.theme == key ||
                    (key == "builtin" && runtime.uiPrefs.theme.isBlank())
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primary
                            else LocalCardColor.current,
                        )
                        .clickable { runtime.applyTheme(key) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        if (key == dev.trellis.app.desktop.DEFAULT_THEME && runtime.uiPrefs.palette == "default" &&
                            !LocalPhoneDark.current
                        ) "林间 C" else label.substringBefore("(").substringBefore("（").trim(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(Gap.m))
        Text("深浅色", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        val modes = listOf("auto" to "跟随系统", "light" to "浅色", "dark" to "深色")
        Segmented(
            items = modes.map { it.second },
            selected = modes.indexOfFirst { it.first == runtime.uiPrefs.appearance }.coerceAtLeast(0),
            onSelect = {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(appearance = modes[it].first))
            },
        )
        Spacer(Modifier.height(Gap.m))
        Text("字号", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        // 会在系统字号之上再乘一次（见 AppTheme），所以「标准」不等于「忽略系统设置」。
        // 区间取 UiPrefs.normalized() 允许的 0.85–1.25：摆一个按下去被夹回去的档位更糟。
        val scales = listOf(0.85f to "小", 1f to "标准", 1.15f to "大", 1.25f to "特大")
        Segmented(
            items = scales.map { it.second },
            selected = scales.indexOfFirst { kotlin.math.abs(it.first - runtime.uiPrefs.fontScale) < 0.01f }
                .coerceAtLeast(0),
            onSelect = {
                runtime.updateUiPrefs(runtime.uiPrefs.copy(fontScale = scales[it].first))
            },
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            "这四档在系统字号的基础上再放大或缩小。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

/** 学习：每天预计投入 + 学习计划（主题与行动 / 旧计划）。 */
@Composable
private fun StudyCard(runtime: AppRuntime) {
    CardBox {
        SectionLabel("学习")
        Spacer(Modifier.height(Gap.m))
        Text("每天预计投入", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    runtime.studyPrefs.dailyMinutes.toString() + " 分钟",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "×7 只是学习计划每周的参考投入，不硬性限制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PhoneButton("−15", { runtime.bumpDailyMinutes(-15) }, filled = false)
            Spacer(Modifier.width(Gap.s))
            PhoneButton("+15", { runtime.bumpDailyMinutes(15) })
        }
        Spacer(Modifier.height(Gap.m))
        DividerLine()
        Spacer(Modifier.height(Gap.m))
        Text("学习计划", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        val useLegacy = runtime.uiPrefs.useLegacyLearningPlans
        Segmented(listOf("主题与行动", "旧计划"), if (useLegacy) 1 else 0, {
            runtime.updateUiPrefs(runtime.uiPrefs.copy(useLegacyLearningPlans = it == 1))
        })
        Spacer(Modifier.height(Gap.s))
        Text(
            if (useLegacy == runtime.planTreeEnabled) "重新启动 Trellis 后切换。"
            else "原有计划保存在对应的计划库中。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 通知：笔记自动完成与管家主动消息两类开关，分组参照桌面设置页的「通知」。 */
@Composable
private fun NotificationCard(runtime: AppRuntime) {
    val auto = runtime.uiPrefs.notifyAutoCompletion
    val desktop = runtime.stewardSettings.notifyDesktop
    CardBox {
        SectionLabel("通知")
        Spacer(Modifier.height(Gap.m))
        Text("笔记自动完成", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Text(
            "笔记整理完若自动完成了计划节点，要不要弹系统通知。记录始终会出现在计划页「AI 自动完成」里。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.s))
        Segmented(
            items = listOf("通知已关", "通知已开"),
            selected = if (auto) 1 else 0,
            onSelect = { runtime.updateUiPrefs(runtime.uiPrefs.copy(notifyAutoCompletion = it == 1)) },
        )
        Spacer(Modifier.height(Gap.m))
        Text("管家主动消息", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Text(
            "应用在后台时才弹通知；前台只留对话页签上的小圆点。手机上系统通知受「通知权限」控制。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.s))
        Segmented(
            items = listOf("关", "开"),
            selected = if (desktop) 1 else 0,
            onSelect = { runtime.updateStewardSettings(runtime.stewardSettings.copy(notifyDesktop = it == 1)) },
        )
    }
}

/** 活动数据源：手机与桌面共用 ActivityWatch 的地址设置。 */
@Composable
private fun ActivitySourceCard(runtime: AppRuntime, refreshKey: Any?, onOpenSource: () -> Unit) {
    CardBox {
        SectionLabel("活动数据源")
        Spacer(Modifier.height(Gap.s))
        val settingsFile = remember(runtime) { File(runtime.home, "activity/settings.json") }
        val current = remember(runtime, refreshKey) {
            runCatching { ActivitySettings.load(settingsFile.toPath()) }.getOrNull()
        }
        Text(
            current?.baseUrl ?: "还没有活动库",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            "手机上的 localhost 是手机自己。填局域网里那台跑 ActivityWatch 的地址，例如 http://192.168.1.10:5600/api/0。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.s))
        PhoneButton("改数据源", onOpenSource, filled = false)
    }
}

/** 入口卡：活动页没有手机页签，从「我的」进；插件已搬去顶部配置卡。 */
@Composable
private fun MeEntriesCard(onOpen: (PhoneSubPage) -> Unit) {
    CardBox(padding = 0.dp) {
        EntryRow("活动", "采集与分类") { onOpen(PhoneSubPage.Activity) }
        DividerLine()
        EntryRow("诊断", "错误与日志") { onOpen(PhoneSubPage.Diagnostics) }
    }
}

/** 关于：版本、数据目录与内核，收在整页最后。 */
@Composable
private fun AboutCard(runtime: AppRuntime) {
    CardBox {
        SectionLabel("关于")
        Spacer(Modifier.height(Gap.s))
        InfoRow("版本", TRELLIS_APP_VERSION)
        DividerLine()
        InfoRow("数据目录", runtime.home.absolutePath)
        DividerLine()
        InfoRow("内核", "sdk 1.0.0 · " + (if (HostPlatform.isDesktop) "JVM" else "ANDROID"))
    }
}

/** 管家：早晚两次主动问候的时间、自动采纳与每周排周；通知开关在「通知」卡。 */
@Composable
private fun StewardCard(runtime: AppRuntime) {
    val settings = runtime.stewardSettings
    val status = buildString {
        append(if (settings.morningEnabled) "晨 " + settings.morningTime else "晨 关")
        append(" · ")
        append(if (settings.eveningEnabled) "晚 " + settings.eveningTime else "晚 关")
    }
    CardBox {
        SectionLabel("管家", action = "打开会话" to {
            runtime.ensureStewardSession()
            runtime.openChat(StewardRuntime.STEWARD_SESSION_ID)
            runtime.currentTab = TAB_CHAT
        })
        Spacer(Modifier.height(Gap.xs))
        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Gap.m))

        Text("晨间问候", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        ChipRow(
            items = listOf("07:30", "08:00", "08:30", "09:00", "10:00", "关"),
            selected = stewardChipIndex(settings.morningEnabled, settings.morningTime, listOf("07:30", "08:00", "08:30", "09:00", "10:00")),
            onSelect = { index ->
                if (index == 5) {
                    runtime.updateStewardSettings(settings.copy(morningEnabled = false))
                } else {
                    val time = listOf("07:30", "08:00", "08:30", "09:00", "10:00")[index]
                    runtime.updateStewardSettings(settings.copy(morningEnabled = true, morningTime = time))
                }
            },
        )

        Spacer(Modifier.height(Gap.m))
        Text("晚间收尾", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        val eveningTimes = listOf("21:30", "22:00", "22:30", "23:00")
        ChipRow(
            items = eveningTimes + "关",
            selected = stewardChipIndex(settings.eveningEnabled, settings.eveningTime, eveningTimes),
            onSelect = { index ->
                if (index == eveningTimes.size) {
                    runtime.updateStewardSettings(settings.copy(eveningEnabled = false))
                } else {
                    runtime.updateStewardSettings(settings.copy(eveningEnabled = true, eveningTime = eveningTimes[index]))
                }
            },
        )

        Spacer(Modifier.height(Gap.m))
        Text("自动采纳", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Segmented(
            items = listOf("关", "开"),
            selected = if (settings.autoAdopt) 1 else 0,
            onSelect = { runtime.updateStewardSettings(settings.copy(autoAdopt = it == 1)) },
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            if (!settings.autoAdopt) {
                "关闭：所有建议都要你点「一键采纳」。"
            } else if (settings.autoAdoptDailyLimit <= 0) {
                "只在应用不在前台时执行；不限条数，挪动逾期和补排欠账都会自动做。今天已自动采纳 " +
                    runtime.stewardAutoAdoptedToday + " 条。"
            } else {
                "只在应用不在前台时执行；每天最多 " + settings.autoAdoptDailyLimit +
                    " 条，今天已自动采纳 " + runtime.stewardAutoAdoptedToday + " 条。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每天上限", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            PhoneButton("−", {
                runtime.updateStewardSettings(
                    settings.copy(autoAdoptDailyLimit = (settings.autoAdoptDailyLimit - 1).coerceIn(0, 10)),
                )
            }, filled = false)
            Text(
                if (settings.autoAdoptDailyLimit <= 0) "不限" else settings.autoAdoptDailyLimit.toString() + " 条",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Gap.m),
            )
            PhoneButton("+", {
                runtime.updateStewardSettings(
                    settings.copy(autoAdoptDailyLimit = (settings.autoAdoptDailyLimit + 1).coerceIn(0, 10)),
                )
            }, filled = false)
        }
        Spacer(Modifier.height(Gap.xs))
        Text(
            "0 = 不限条数；范围 0–10。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(Gap.m))
        Text("每周自动排周计划", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Segmented(
            items = listOf("关", "开"),
            selected = if (settings.weeklyPlan) 1 else 0,
            onSelect = { runtime.updateStewardSettings(settings.copy(weeklyPlan = it == 1)) },
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            if (settings.weeklyPlan) {
                "周日 18:00 后、周一早上，在每条计划自己的会话里跑一次「排本周」；没有绑定会话就由管家代排。"
            } else {
                "关闭：不会自动排周计划；要用时在会话里说「排本周」，或点计划页的每周计划。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun stewardChipIndex(enabled: Boolean, time: String, options: List<String>): Int =
    if (!enabled) options.size else options.indexOf(time).let { if (it < 0) options.size else it }

/**
 * 调试模式开关（桌面在设置页，手机在「我的」）。
 *
 * 打开后才显示下面的「时间调试」卡；状态与桌面共用 `<home>/dev.json`。
 * 环境变量 `TRELLIS_DEV=1` 是启动级强制，界面上只显示状态、不给关掉的选项。
 */
@Composable
private fun DebugModeCard(runtime: AppRuntime) {
    var message by remember { mutableStateOf<String?>(null) }
    CardBox {
        SectionLabel(
            "高级 / 开发者",
            action = "说明" to {
                message = "开启后出现「时间调试」与「清除数据」。两者都会改真实数据：时间调试会按模拟日期真的结算/补周" +
                    "（主数据目录也会生效，卡片里会提示先备份），清除数据前会二次确认。"
            },
        )
        Spacer(Modifier.height(Gap.s))
        Text("调试模式", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(Gap.xs))
        Text(
            when {
                runtime.devModeForcedByEnv -> "已开（环境变量 TRELLIS_DEV=1）"
                runtime.devModeEnabled -> "已开"
                else -> "已关"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (runtime.devModeEnabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!runtime.devModeForcedByEnv) {
            Spacer(Modifier.height(Gap.m))
            Segmented(
                items = listOf("关", "开"),
                selected = if (runtime.devModeEnabled) 1 else 0,
                onSelect = { message = runtime.setDebugMode(it == 1) },
            )
        }
        message?.let {
            Spacer(Modifier.height(Gap.xs))
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 时间调试：把「应用内今天」往后拨，用来验证跨天、周结算、逾期与复盘。
 *
 * 门槛在 AppRuntime 里：主数据目录也能拨（2026-11-09 起），但会写真实数据和结算事件，
 * 所以卡片里必须红字提示先备份。界面只负责拨日期和说明后果。
 */
@Composable
private fun DevTimeCard(runtime: AppRuntime) {
    var draft by remember(runtime.simulatedToday) {
        mutableStateOf(runtime.simulatedToday?.toString() ?: runtime.clock.today().toString())
    }
    var note by remember { mutableStateOf<String?>(null) }

    CardBox {
        SectionLabel(
            "时间调试",
            action = "说明" to {
                note = "模拟日期会真的写 missed / 结算事件；主数据目录也能拨，但建议先备份"
            },
        )
        Spacer(Modifier.height(Gap.xs))
        Text(
            runtime.simulatedToday?.let { "模拟 " + it + "（真实 " + java.time.LocalDate.now() + "）" }
                ?: ("真实时间（" + runtime.clock.today() + "）"),
            style = MaterialTheme.typography.labelSmall,
            color = if (runtime.simulatedToday != null) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.m))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                PhoneField(value = draft, onValueChange = { draft = it }, placeholder = "YYYY-MM-DD")
            }
            Spacer(Modifier.width(Gap.s))
            PhoneButton("应用", {
                val date = parseSimulatedDate(draft)
                if (date == null) {
                    note = "日期要写成 2026-11-02 这种格式"
                } else {
                    note = null
                    runtime.applySimulatedToday(date)
                }
            }, filled = false)
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton("+1 天", { runtime.jumpSimulatedDays(1) }, filled = false)
            PhoneButton("+1 周", { runtime.jumpSimulatedWeeks(1) }, filled = false)
            if (runtime.simulatedToday != null) {
                PhoneButton("退出模拟", { runtime.applySimulatedToday(null) }, filled = false)
            }
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton("晨间总结", { runtime.debugStewardRitual(morning = true) }, filled = false)
            PhoneButton("晚间总结", { runtime.debugStewardRitual(morning = false) }, filled = false)
        }
        if (!runtime.devClockAllowed) {
            Spacer(Modifier.height(Gap.xs))
            Text(
                runtime.devClockRejectedReason ?: "模拟时间没启用：先关掉再打开调试模式试试",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (runtime.devClockAllowed && runtime.devClockOnRealHome) {
            Spacer(Modifier.height(Gap.xs))
            Text(
                "当前是主数据目录（" + runtime.home.absolutePath + "）：拨日期会真的写 missed / 结算事件，建议先备份",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(Gap.xs))
        Text(
            "提醒：模拟日期下活动页、计时器仍是真实数据；拨动后计划会立刻按新日期结算/补周",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        note?.let {
            Spacer(Modifier.height(Gap.xs))
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * 开发者 · 清除数据（桌面在设置页底部，手机在「我的」调试模式之后）。
 *
 * 删什么、留什么全在 [DataWipe] 里定；这里只负责二次确认、把「将删除」摊开，
 * 以及把 WipeResult 说清楚。「全部清空」必须手输「清除」两个字。
 */
@Composable
private fun DevDataCard(runtime: AppRuntime) {
    var pending by remember { mutableStateOf<WipeScope?>(null) }
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun wipe(target: WipeScope) {
        scope.launch {
            val result = runtime.clearData(target)
            note = wipeSummary(result)
            pending = null
            typed = ""
            // clearData 会把内存视图复位；再刷一次让上层页面立即读到空状态。
            runtime.refresh()
        }
    }

    CardBox {
        SectionLabel("清除数据（开发者）")
        Spacer(Modifier.height(Gap.xs))
        Text(
            note ?: ("只影响 " + runtime.home.absolutePath),
            style = MaterialTheme.typography.labelSmall,
            color = if (note != null) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.s))
        Text(
            "不可恢复。清完之后计划页会变成一个空库；建议先备份整个数据目录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Gap.m))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton("学习计划", { pending = WipeScope.Plans }, modifier = Modifier.weight(1f), filled = false)
            PhoneButton("会话", { pending = WipeScope.Chats }, modifier = Modifier.weight(1f), filled = false)
            PhoneButton("知识库", { pending = WipeScope.Knowledge }, modifier = Modifier.weight(1f), filled = false)
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton("活动记录", { pending = WipeScope.Activity }, modifier = Modifier.weight(1f), filled = false)
            PhoneButton("练习记录", { pending = WipeScope.Practice }, modifier = Modifier.weight(1f), filled = false)
            PhoneButton("全部清空", { pending = WipeScope.All }, modifier = Modifier.weight(1f), filled = false, danger = true)
        }
        Spacer(Modifier.height(Gap.xs))
        Text(
            "保留：llm.json、ui.json、study.json、markdown.json、dev.json、steward/settings.json、activity 下的分类与同步设置。" +
                "全部清空后建议重启应用。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val target = pending
        if (target != null) {
            Spacer(Modifier.height(Gap.m))
            Text(
                if (target == WipeScope.All) "将删除数据目录下除配置外的全部内容：计划、会话、知识库、活动记录、练习记录、插件。"
                else target.title + "会删除：",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(Gap.xs))
            Text(
                DataWipe.targets(runtime.home, target).joinToString("\n") { it.homeRelative(runtime.home) },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (target == WipeScope.All) {
                Spacer(Modifier.height(Gap.xs))
                Text(
                    "保留 " + DataWipe.preservedPaths(runtime.home, target).joinToString("、"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Gap.s))
                PhoneField(value = typed, onValueChange = { typed = it }, placeholder = "输入「清除」确认")
            }
            Spacer(Modifier.height(Gap.s))
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                PhoneButton(
                    "确认清除",
                    { wipe(target) },
                    modifier = Modifier.weight(1f),
                    enabled = target != WipeScope.All || typed.trim() == "清除",
                    danger = true,
                )
                PhoneButton("取消", { pending = null; typed = "" }, modifier = Modifier.weight(1f), filled = false)
            }
        }
    }
}

/** 清除结果说清楚：成功报条数，失败把文件名列出来（与桌面一致）。 */
private fun wipeSummary(result: WipeResult): String =
    if (result.ok) {
        "已删除 " + result.deleted.size + " 项"
    } else {
        "删了 " + result.deleted.size + " 项，失败 " + result.failed.size + " 项：" + result.failed.joinToString("、")
    }

/** 相对数据目录的路径；不在 home 下就退回文件名。 */
private fun File.homeRelative(home: File): String =
    runCatching { relativeTo(home).path }.getOrNull().orEmpty().ifBlank { name }

@Composable
private fun EntryRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Gap.l, vertical = Gap.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Gap.s))
        Text(
            "›",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** 活动数据源：手机上唯一能改的就是「那台机器在哪」。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivitySourceSheet(runtime: AppRuntime, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settingsFile = remember(runtime) { File(runtime.home, "activity/settings.json") }
    val current = remember(runtime) { runCatching { ActivitySettings.load(settingsFile.toPath()) }.getOrNull() }
    var baseUrl by remember { mutableStateOf(current?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf(current?.apiKey ?: "") }
    var message by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().padding(horizontal = Gap.xl).padding(bottom = Gap.xxl)) {
        SheetHeading(
            "活动数据源",
            "填局域网里 ActivityWatch 的地址；留空会回落 localhost —— 手机上的 localhost 是手机自己。",
        )
        Spacer(Modifier.height(Gap.l))
        PhoneField(baseUrl, { baseUrl = it }, placeholder = "http://192.168.1.10:5600/api/0")
        Spacer(Modifier.height(Gap.s))
        PhoneField(apiKey, { apiKey = it }, placeholder = "apiKey（AW 没开鉴权就留空）")
        Spacer(Modifier.height(Gap.l))
        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(Gap.s))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            PhoneButton("保存", {
                scope.launch {
                    message = runtime.saveActivitySource(baseUrl.trim(), apiKey.trim())
                }
            }, modifier = Modifier.weight(1f))
            PhoneButton("完成", { onDone() }, modifier = Modifier.weight(1f), filled = false)
        }
    }
}
