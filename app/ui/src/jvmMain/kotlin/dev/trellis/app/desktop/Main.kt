package dev.trellis.app.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.trellis.ui.LocalPluginImage
import dev.trellis.ui.LocalPluginCardStyle
import kotlinx.coroutines.launch

/**
 * 按屏幕大小自适应。
 *
 * 不是多余的谨慎：WSLg 的虚拟显示器只有 640x480，写死 980x780 的窗口会被裁掉一半。
 * 真实桌面上会取到更大的尺寸。
 */
@Composable
private fun initialWindowSize(): DpSize {
    val screen = remember {
        runCatching { java.awt.Toolkit.getDefaultToolkit().screenSize }
            .getOrElse { java.awt.Dimension(1280, 900) }
    }
    return DpSize(
        width = minOf(screen.width - 40, 980).coerceAtLeast(520).dp,
        height = minOf(screen.height - 60, 780).coerceAtLeast(420).dp,
    )
}

/** 持有运行时，好让窗口的关闭回调能拿到它。 */
private class RuntimeHolder {
    var runtime: AppRuntime? = null

    /**
     * 「关于」对话框是否打开（F-31：Trellis 菜单 → 关于）。
     *
     * 用 Compose 状态而不是普通 Boolean：菜单在窗口那一层（窗口作用域），
     * 对话框要画在主题里（App 那一层），菜单点一下得让 App 重组才能弹出来。
     */
    var aboutOpen by mutableStateOf(false)
}

/**
 * 应用版本。
 *
 * 和 `app/desktop/build.gradle.kts` 的 `packageVersion` 保持一致——真正的版本号在打包配置里，
 * 这里只是「关于」对话框显示用的一份副本；改版本时两处一起改。
 */
private const val TRELLIS_APP_VERSION = "1.0.0"

/** 当前是不是 macOS：决定「Cmd」用 Meta 还是 Ctrl，以及菜单是不是系统级菜单栏。 */
private fun isMacOs(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/**
 * 六页的菜单/快捷键映射（顺序 = AppScreen 里的 NAV_TABS：任务/计划/知识库/对话/活动/设置）。
 *
 * AppScreen 的 NAV_TABS 是 private，这里只能自己抄一份；`Cmd+1..6` 的语义由这份表钉住，
 * 两处要一起改。菜单项和窗口级快捷键都从这里取，避免「菜单能切、快捷键不能」。
 */
internal val NAV_SHORTCUTS: List<Triple<Key, String, Int>> = listOf(
    Triple(Key.One, "任务", TAB_TASKS),
    Triple(Key.Two, "计划", TAB_PLAN),
    Triple(Key.Three, "知识库", TAB_KNOWLEDGE),
    Triple(Key.Four, "对话", TAB_CHAT),
    Triple(Key.Five, "活动", TAB_ACTIVITY),
    Triple(Key.Six, "设置", TAB_SETTINGS),
)

/** 「Cmd / Ctrl」组合键在两种平台上的实际修饰键。 */
private fun isCommandPressed(event: androidx.compose.ui.input.key.KeyEvent, mac: Boolean): Boolean =
    if (mac) event.isMetaPressed else event.isCtrlPressed

/**
 * 给菜单和窗口快捷键共用的一组「这个键是哪个页面」查询。
 * 返回 null 表示不是切页快捷键，交给其它处理器。
 */
private fun tabForShortcut(key: Key): Int? =
    NAV_SHORTCUTS.firstOrNull { it.first == key }?.third

/**
 * F-31：macOS 原生应用菜单（Compose `MenuBar`）。
 *
 * 结构：Trellis（关于 / 偏好设置 Cmd+, / 退出 Cmd+Q）+ 视图（Cmd+1..6 切六页）。
 * macOS 上第一项菜单会进系统菜单栏；Windows/Linux 上它就是窗口菜单栏。
 *
 * 菜单动作与窗口级快捷键共用 [requestQuit] / [tabForShortcut]：同一个动作只写一份，
 * 不会出现「菜单能点、快捷键没反应」这种两套逻辑漂移。
 */
@Composable
private fun FrameWindowScope.AppMenuBar(holder: RuntimeHolder, requestQuit: () -> Unit) {
    val mac = remember { isMacOs() }
    MenuBar {
        Menu("Trellis") {
            Item("关于 Trellis", onClick = { holder.aboutOpen = true })
            Separator()
            Item(
                "偏好设置…",
                onClick = { holder.runtime?.currentTab = TAB_SETTINGS },
                shortcut = KeyShortcut(Key.Comma, meta = mac, ctrl = !mac),
            )
            Separator()
            Item(
                "退出 Trellis",
                onClick = requestQuit,
                shortcut = KeyShortcut(Key.Q, meta = mac, ctrl = !mac),
            )
        }
        Menu("视图") {
            for ((key, label, tab) in NAV_SHORTCUTS) {
                Item(
                    label,
                    onClick = { holder.runtime?.currentTab = tab },
                    shortcut = KeyShortcut(key, meta = mac, ctrl = !mac),
                )
            }
        }
    }
}

/** 数据根目录：和 AppRuntime 同一套解析（TRELLIS_HOME 优先），日志也落在同一个根下。 */
private fun trellisHomeDir(): java.io.File =
    System.getenv("TRELLIS_HOME")?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        ?: java.io.File(System.getProperty("user.home"), ".trellis")

/**
 * 闪退日志。
 *
 * 图形程序最难受的失败模式是「双击了，什么都没发生」
 * 因为出错时那个控制台窗口已经关了。所以先把异常落成文件，
 * 出问题时至少有个地方能看。
 */
private fun installCrashLog() {
    val logFile = java.io.File(trellisHomeDir(), "app.log")
    Thread.setDefaultUncaughtExceptionHandler { _, t ->
        runCatching {
            logFile.parentFile?.mkdirs()
            logFile.appendText(
                "\n[" + java.time.Instant.now() + "] 未捕获异常\n" + t.stackTraceToString() + "\n",
                Charsets.UTF_8,
            )
        }
    }
    runCatching {
        logFile.parentFile?.mkdirs()
        logFile.appendText("\n[" + java.time.Instant.now() + "] 启动\n", Charsets.UTF_8)
    }
}

fun main() {
    // F-31：未打包运行（gradle / IDE）时，macOS 菜单栏的应用名会取成主类名「MainKt」。
    // 这个 AWT 属性要在 AWT 初始化之前设；打包产物（.app）的名字仍由 build.gradle.kts
    // 的 packageName = "Trellis" 决定，两者不冲突。
    if (isMacOs()) {
        System.setProperty("apple.awt.application.name", "Trellis")
    }
    installCrashLog()
    // 只在 TRELLIS_DEV=1 时启动；卡死时自动把线程栈写进 app.log。
    UiWatchdog.startIfEnabled(trellisHomeDir())
    val holder = RuntimeHolder()

    application {
        val scope = rememberCoroutineScope()

        /**
         * 关窗 / 退出，走同一条路径。
         *
         * 关闭必须永远能关掉，哪怕关它的代码自己坏了：踩过的坑是 `gradlew run` 的
         * classpath 是 build/classes 目录，应用开着时又跑编译会重写它；旧进程里的 lambda
         * 类可能直到点关闭那一刻才第一次加载，于是抛 NoClassDefFoundError ——
         * 如果它发生在 exitApplication() 之前，窗口就再也关不掉了。所以这里兜住一切异常，
         * exitApplication() 无论如何都要执行。菜单里的「退出」和 Cmd+Q 也走这里（F-31）。
         */
        fun requestQuit() {
            runCatching { scope.launch { holder.runtime?.shutdown() } }
                .onFailure { println("[CT] 关闭时没能启动 shutdown：" + it) }
            exitApplication()
        }

        Window(
            onCloseRequest = { requestQuit() },
            // 窗口级快捷键：和菜单共用 [NAV_SHORTCUTS] / [tabForShortcut] 这一份表。
            // Cmd/Ctrl+1..6 切六页、Cmd+, 进设置、Cmd+Q 退出；Ctrl+Q 无条件保留成兜底
            // （老习惯、Windows 上也能退），不随平台变化。
            onPreviewKeyEvent = { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (event.isCtrlPressed && event.key == Key.Q) {
                    requestQuit()
                    true
                } else if (isCommandPressed(event, isMacOs())) {
                    val tab = tabForShortcut(event.key)
                    when {
                        tab != null -> {
                            holder.runtime?.currentTab = tab
                            true
                        }
                        event.key == Key.Comma -> {
                            holder.runtime?.currentTab = TAB_SETTINGS
                            true
                        }
                        event.key == Key.Q && isMacOs() -> {
                            requestQuit()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
            title = "Trellis",
            // 默认最大化。
            //
            // 不只是习惯问题：小窗口很容易被别的窗口盖住、或者落在屏幕边缘被忽略，
            // 然后用户会说「双击了没反应」。全屏铺开就没有这个歧义。
            state = rememberWindowState(
                placement = WindowPlacement.Maximized,
                size = initialWindowSize(),
            ),
        ) {
            // 主窗口重新获得焦点 = 用户可能刚回到椅子前：让管家看看晨/夜仪式是否该说话。
            // 监听器挂在 AWT 窗口上：焦点事件不经过 Compose 的 composition。
            DisposableEffect(window) {
                // 最小 880×600：再小下去左栏 + 两栏布局都放不下，页面会互相挤。
                window.minimumSize = java.awt.Dimension(880, 600)
                val listener = object : java.awt.event.WindowAdapter() {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                        holder.runtime?.onWindowFocused()
                    }

                    override fun windowLostFocus(e: java.awt.event.WindowEvent?) {
                        holder.runtime?.onWindowLostFocus()
                    }
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            // F-31：原生菜单栏（macOS 系统级；其它平台窗口菜单栏）。必须在 Window
            // 内容里调用（FrameWindowScope），动作与上面的快捷键共用同一套回调。
            AppMenuBar(holder, ::requestQuit)
            App(holder)
        }
    }
}

@Composable
private fun App(holder: RuntimeHolder) {
    var runtime by remember { mutableStateOf<AppRuntime?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val created = AppRuntime.create()
            holder.runtime = created
            runtime = created
        } catch (t: Throwable) {
            runCatching {
                java.io.File(System.getProperty("user.home"), ".trellis/app.log")
                    .appendText("\n[" + java.time.Instant.now() + "] 内核启动失败\n" + t.stackTraceToString(), Charsets.UTF_8)
            }
            println("[CT] AppRuntime 创建失败: " + t)
            failure = (t.message ?: t.toString()) + "\n" + t.stackTraceToString().take(1200)
        }
    }

    val current = runtime
    when {
        // 启动失败/加载中还没有偏好可读，用一套中性的浅色主题兜住（不能没有主题，
        // 否则 MaterialTheme 的默认值是空的，文字颜色会落到黑色）。
        failure != null -> MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                FailureView(failure!!)
            }
        }

        current == null -> MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                LoadingView()
            }
        }

        else -> {
            // 外观只有一个开关（auto/light/dark）：auto 才问系统，别的都明确指定。
            // 整页的底色和正文颜色由 AppTheme 里的根 Surface 统一刷，
            // 不能在窗口这一层先刷一遍浅色，否则就会「卡片跟随、页面不跟随」。
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = when (current.uiPrefs.appearance) {
                "light" -> false
                "dark" -> true
                else -> systemDark
            }
            val scheme = current.themeScheme(dark)
            AppTheme(
                current.uiPrefs,
                scheme,
                dark,
                chrome = current.chromeStyle(),
                extra = current.extraColors(dark),
            ) {
                CompositionLocalProvider(
                    LocalPluginImage provides { owner, ref -> current.pluginImage(owner, ref) },
                    // 逐插件的卡片样式：返回 null 的插件落回全局 LocalCardStyle。
                    LocalPluginCardStyle provides { owner -> current.pluginCardStyle(owner) },
                ) {
                    AppScreen(current)
                    if (current.timerVisible) TimerWindow(current)
                    // F-31：「Trellis → 关于」的弹窗。放在主题里画，AlertDialog 才有语义色。
                    if (holder.aboutOpen) AboutDialog(holder)
                }
            }
        }
    }
}

/** F-31：关于——版本与数据目录（用户报错时最常被问的两件事）。 */
@Composable
private fun AboutDialog(holder: RuntimeHolder) {
    AlertDialog(
        onDismissRequest = { holder.aboutOpen = false },
        title = { Text("Trellis") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("版本 " + TRELLIS_APP_VERSION)
                Text("数据目录：" + trellisHomeDir().absolutePath)
                Text("学习计划追踪；所有功能以插件形式挂在应用里。")
            }
        },
        confirmButton = {
            TextButton(onClick = { holder.aboutOpen = false }) { Text("好") }
        },
    )
}

@Composable
private fun LoadingView() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text("正在启动内核", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FailureView(message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("启动失败", style = MaterialTheme.typography.headlineSmall)
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
}


/**
 * 计时器小窗：独立窗口，不挡主窗口，永远置顶。
 *
 * Window 是另一套 composition，主题/字体不会从主窗口继承，所以这里把 AppTheme 再包一层；
 * 每秒走一格的驱动也挂在这里，窗口关掉就自然停。
 */
@Composable
private fun TimerWindow(runtime: AppRuntime) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val dark = when (runtime.uiPrefs.appearance) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    Window(
        onCloseRequest = { runtime.requestCloseTimer() },
        title = "计时 · " + runtime.timerTaskTitle,
        state = rememberWindowState(
            size = DpSize(380.dp, 400.dp),
            position = WindowPosition(Alignment.BottomEnd),
        ),
        alwaysOnTop = true,
        resizable = false,
    ) {
        AppTheme(
            runtime.uiPrefs,
            runtime.themeScheme(dark),
            dark,
            chrome = runtime.chromeStyle(),
            extra = runtime.extraColors(dark),
        ) {
            LaunchedEffect(runtime.timerRunning) {
                while (runtime.timerRunning) {
                    kotlinx.coroutines.delay(1_000)
                    runtime.timerTick(1)
                }
            }
            FocusTimerWindow(runtime)
        }
    }
}
