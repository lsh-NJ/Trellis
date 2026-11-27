package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import dev.trellis.ui.LocalExtraColors
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.web.WebView
import java.awt.AWTEvent
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import java.net.URI
import javax.swing.JPanel
import javax.swing.SwingUtilities
import netscape.javascript.JSObject

/**
 * WebView 版编辑器（设置页「编辑器 → 段落式」或 `TRELLIS_EDITOR=webview` 时启用，默认仍用 [MarkdownDocumentEditor]）。
 *
 * 为什么需要它：Compose 的整篇单文本框里，行高由 `textStyle.lineHeight` 统一决定，
 * 段落之间的空行只能整行占——段间距只能在 1 倍 / 2 倍里选。marktext 这类编辑器之所以
 * 能做到 1.25–1.5 倍，是因为正文是浏览器里的块级 DOM，段间距就是 CSS `margin`。
 *
 * 这一版只做到「能用 + 默认不启用」：
 *  - 页面 = `resources/editor/index.html` + Tiptap bundle（源码在 `tools/web-editor/`，`pnpm run build` 产出；见该目录 README）；
 *  - 正文改动通过 JS 桥 `trellisEditorBridge.onUpdate(markdown)` 回推，失焦回调 `onBlur`；
 *  - Compose 侧只负责铺一块 `SwingPanel`，不改页面的其它逻辑（自动保存、AI 整理都照旧）。
 *
 * 还没有对齐的能力（P2 做）：`[[概念]]` 补全、gutter 段落标记、斜杠菜单、快捷键、
 * 主题色随 Compose 主题走、AI 定位跳转。
 */
@Composable
internal fun MarkdownWebEditor(
    noteId: String,
    body: String,
    onBodyChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    conceptNames: List<String> = emptyList(),
    reveal: TextRange? = null,
    revealToken: Int = 0,
    onPageShortcut: ((String) -> Unit)? = null,
    onEditingFinished: (() -> Unit)? = null,
    bindings: List<MarkdownBinding> = defaultMarkdownBindings,
    menuOpen: Boolean = false,
    onMenuClosed: () -> Unit = {},
) {
    // 只建一个宿主：切笔记时用 setMarkdown 换内容，重建 WebView 会留下空白/重复的面板。
    val host = remember { MarkdownWebHost() }
    val latestChange by rememberUpdatedState(onBodyChange)
    val latestFinished by rememberUpdatedState(onEditingFinished)
    val latestShortcut by rememberUpdatedState(onPageShortcut)
    val latestMenuClosed by rememberUpdatedState(onMenuClosed)
    // 页头「格式」面板 → 页面里的 Tiptap（评审 D-07/D-13）：页面末尾把编辑器实例挂到了
    // `window.__trellisEditor`，所以宿主可以直接 executeScript 调命令 API，不用改 Web 资源；
    // 撤销/重做也交给 Tiptap 自带历史，不在 Compose 侧另造一套。
    val formatBridge = LocalMarkdownFormatBridge.current
    SideEffect {
        formatBridge?.supportsFormatting = true
        formatBridge?.disabledCommandIds = markdownWebviewUnsupportedCommandIds
        // Tiptap 的 history 一直可用（空历史时 undo/redo 是安全 no-op），按钮不必按栈状态灰。
        formatBridge?.canUndo = true
        formatBridge?.canRedo = true
    }
    // 面板点命令：翻译成一段 Tiptap 命令 JS 交给页面执行，然后把键盘焦点还给 WebView。
    LaunchedEffect(formatBridge?.pendingCommand) {
        val command = formatBridge?.pendingCommand ?: return@LaunchedEffect
        formatBridge.pendingCommand = null
        val script = markdownWebviewCommandScript(command.id) ?: return@LaunchedEffect
        host.runScript(script)
        host.focusEditor()
    }
    LaunchedEffect(formatBridge?.pendingHistory) {
        val action = formatBridge?.pendingHistory ?: return@LaunchedEffect
        formatBridge.pendingHistory = null
        when (action) {
            MarkdownHistoryAction.Undo -> host.runScript("e.chain().focus().undo().run()")
            MarkdownHistoryAction.Redo -> host.runScript("e.chain().focus().redo().run()")
        }
        host.focusEditor()
    }
    val scheme = MaterialTheme.colorScheme
    val conceptGreen = LocalExtraColors.current.accentText
    // WebView 是嵌在笔记卡里的一块面：底色取卡片渐变中值，不用页面底，避免深色下像卡里挖了个洞。
    val surface = LocalTrellisTokens.current.colors.surfaceBase
    val theme = remember(surface, scheme.onBackground, scheme.onSurfaceVariant, conceptGreen) {
        WebTheme(
            background = surface.toCss(),
            onBackground = scheme.onBackground.toCss(),
            onSurfaceVariant = scheme.onSurfaceVariant.toCss(),
            accent = conceptGreen.toCss(),
            accentSoft = conceptGreen.copy(alpha = 0.62f).toCss(),
            codeBackground = Color(0x2E9E9E9E).toCss(),
            border = scheme.onSurfaceVariant.copy(alpha = 0.32f).toCss(),
        )
    }
    LaunchedEffect(theme) { host.setTheme(theme) }
    // `[[` 补全用的概念名（来自本文已有标注 + 概念库），变化时重灌一次。
    LaunchedEffect(conceptNames) { host.setConcepts(conceptNames) }
    // AI 补全 / 搜索命中 / 概念反查的定位跳转（Compose 侧传的是 Markdown 原文偏移）。
    LaunchedEffect(revealToken) { reveal?.let { host.reveal(it.min, it.max) } }
    // WebView 自己发上来的正文；记下来避免把它再刷回 WebView（否则每次击键都会 setContent）。
    // 初值必须是「还没灌过」而不是当前 body：首次组合时 body 就已经是打开的笔记，
    // 若把 applied 初始化成 body，下面的 LaunchedEffect 会判定「一样」而不下发，
    // 页面就永远停在空文档（表现为编辑器一片空白，只剩 gutter 的 ¶）。
    var applied by remember { mutableStateOf("") }

    SideEffect {
        host.onMarkdownChanged = { markdown ->
            if (markdown != applied) {
                applied = markdown
                latestChange(markdown)
            }
        }
        host.onEditingFinished = { latestFinished?.invoke() }
        host.onShortcut = { latestShortcut?.invoke(it) }
        host.onMenuClosed = { latestMenuClosed() }
        // 笔记里的链接：永远用系统默认浏览器打开，不用 WebView 自己导航（见 openExternalLink）。
        host.onLinkClick = { url -> openExternalLink(url) }
    }

    LaunchedEffect(noteId, body) {
        if (body != applied) {
            applied = body
            host.setMarkdown(body)
        }
    }
    // 「菜单」在页面里画（Compose 的浮层会被重量级 JFXPanel 盖住）：打开时把清单推给页面，
    // 关闭由页面内的遮罩/Esc 触发，通过桥回调把状态同步回 Compose。
    // 清单按当前编辑器生成：WebView 里用户自定义键位不生效，只列 Tiptap/桥接真正认的键（评审 D-05）。
    LaunchedEffect(menuOpen) {
        if (menuOpen) host.showShortcutMenu(markdownWebviewMenuJson()) else host.hideShortcutMenu()
    }
    DisposableEffect(host) { onDispose { host.dispose() } }

    // 评审 D-06：`。。。` AI 补全只有单文本编辑器实现，段落式这里明确标灰并给切换入口，
    // 不假装支持。只在正文里真的出现槽位标记时提示，平时不占一行。
    val showAiFillNotice = webviewNeedsAiFillNotice(body)
    val switchToCompose = formatBridge?.onSwitchToCompose

    // WebView 自己内部滚动：页面（KnowledgeScreen）在段落式模式下会把这里的 modifier 设成
    // weight(1f)，所以直接吃满剩余高度；再给一个最小高度兜底（例如权限/布局异常时）。
    Column(modifier.fillMaxWidth().heightIn(min = 320.dp)) {
        if (showAiFillNotice) {
            AiFillUnavailableNotice(
                onSwitchToCompose = switchToCompose,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
        }
        // 互操作洞的过渡底色：SwingPanel 是 heavyweight 洞，Compose 不再重绘。
        Box(Modifier.weight(1f).fillMaxWidth().background(surface)) {
            // background 必须显式给：SwingPanel 默认把自己的组件刷成白色。
            SwingPanel(
                background = surface,
                factory = { host.panel },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * 段落式编辑器里的「`。。。` AI 补全不可用」提示条（评审 D-06）。
 *
 * 左边灰掉的「AI 补全」chip 表示这条能力在当前编辑器里没有；右边的「切到单文本」
 * 是诚实出口（页面没接回调时只留说明）。
 */
@Composable
private fun AiFillUnavailableNotice(
    onSwitchToCompose: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 明确标灰：能力和按钮都在，但禁用 + 一句说明，不做「点了没反应」。
        EditorChip(label = "AI 补全", active = false, enabled = false, onClick = {})
        Spacer(Modifier.width(8.dp))
        Text(
            "行尾的 。。。 是 AI 补全槽位；段落式编辑器暂不支持，只能切到单文本后补。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (onSwitchToCompose != null) {
            Spacer(Modifier.width(8.dp))
            EditorChip(label = "切到单文本", active = false, onClick = onSwitchToCompose)
        }
    }
}

/**
 * JavaFX WebView 的宿主：一个 JPanel 里放 JFXPanel，负责页面加载、Markdown 灌入、
 * JS → Kotlin 的回调。所有 JavaFX 操作都切到 FX 线程，所有 Compose 回调都切回 Swing 线程。
 */
private class MarkdownWebHost {
    val panel = JPanel(BorderLayout())

    var onMarkdownChanged: ((String) -> Unit)? = null
    var onEditingFinished: (() -> Unit)? = null
    var onShortcut: ((String) -> Unit)? = null
    var onMenuClosed: (() -> Unit)? = null
    var onLinkClick: ((String) -> Unit)? = null

    private val fxPanel = JFXPanel()
    private var webView: WebView? = null
    private var bridgeInstalled = false
    private var bridge: MarkdownEditorBridge? = null
    private var pendingTheme: WebTheme? = null
    private var pendingConcepts: List<String>? = null
    private var pendingMarkdown: String? = null
    private var pendingReveal: Pair<Int, Int>? = null
    private var pendingMenu: String? = null
    private var pendingScript: String? = null

    /** 上一次鼠标按下时，指针是不是落在 WebView 里（用来判断「点到编辑器外面了」）。 */
    private var pointerWasInside = false

    /**
     * Compose 的点击不会让 WebView 的 DOM 失焦（两套焦点系统互不知道），所以「点别处 = 写完了」
     * 只能在 AWT 层听鼠标：按下点不在 JFXPanel 里，就当编辑器失焦，通知页面跑 AI 整理。
     */
    private val globalClickWatcher = AWTEventListener { event ->
        val mouse = event as? MouseEvent ?: return@AWTEventListener
        if (mouse.id != MouseEvent.MOUSE_PRESSED) return@AWTEventListener
        val source = mouse.component ?: return@AWTEventListener
        val inside = source === fxPanel || SwingUtilities.isDescendingFrom(source, fxPanel)
        if (inside) {
            pointerWasInside = true
            // 键盘事件走的是 AWT 焦点链：只在 JavaFX 场景里落光标不够，Compose 的画布
            // 还占着 AWT 焦点，页面能点、能滚动，但一个键都打不进去（打包版实测）。
            if (!fxPanel.isFocusOwner) fxPanel.requestFocusInWindow()
        } else if (pointerWasInside) {
            pointerWasInside = false
            SwingUtilities.invokeLater { onEditingFinished?.invoke() }
        }
    }.also { Toolkit.getDefaultToolkit().addAWTEventListener(it, AWTEvent.MOUSE_EVENT_MASK) }

    init {
        Platform.setImplicitExit(false)
        panel.add(fxPanel, BorderLayout.CENTER)
        Platform.runLater {
            val view = WebView()
            webView = view
            fxPanel.scene = Scene(view)
            view.engine.loadWorker.stateProperty().addListener { _, _, state ->
                if (state == Worker.State.SUCCEEDED) {
                    // 不要在这个回调里直接 executeScript：WebKit 还在派发 load 事件，
                    // 重入它的 JS 绑定（JSObject / get_method_id）会踩到已释放的引用，
                    // 实测在 jpackage 出来的运行时里直接 SIGSEGV（gradle run 只是没撞上）。
                    // 推到下一个 FX pulse 再装桥，顺便用 runLater 天然去重。
                    Platform.runLater { installBridgeOnce() }
                }
            }
            view.engine.loadContent(editorPage())
        }
    }

    fun setMarkdown(markdown: String) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingMarkdown = markdown
                return@runLater
            }
            runCatching { webView?.engine?.executeScript("window.setMarkdown(${jsString(markdown)})") }
        }
    }

    fun setTheme(theme: WebTheme) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingTheme = theme
                return@runLater
            }
            webView?.engine?.executeScript("window.setTheme(${theme.toJsObject()})")
        }
    }

    /** 打开页面里的「菜单」浮层（快捷键清单）；json 是 markdownWebviewMenuJson() 的产物。 */
    fun showShortcutMenu(json: String) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingMenu = json
                return@runLater
            }
            runCatching { webView?.engine?.executeScript("window.showShortcutMenu($json)") }
        }
    }

    fun hideShortcutMenu() {
        pendingMenu = null
        Platform.runLater {
            if (!bridgeInstalled) return@runLater
            runCatching { webView?.engine?.executeScript("window.hideShortcutMenu()") }
        }
    }

    /**
     * 在页面里跑一段「格式命令」JS（评审 D-07）：脚本体只用 `e`（= window.__trellisEditor），
     * 由这里统一包一层存在性检查，页面还没就绪/实例缺失时安全返回 false。
     */
    fun runScript(script: String) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingScript = script
                return@runLater
            }
            runCatching {
                webView?.engine?.executeScript(
                    "(function(){var e=window.__trellisEditor;if(!e)return false;" + script + ";return true;})()",
                )
            }
        }
    }

    /**
     * 把键盘焦点交回 WebView（面板点击后焦点在 Compose 上）：
     * 页面里调 `window.focusEditor()` 落光标，AWT 层再把焦点给 JFXPanel，
     * 否则命令执行完接着打字会一个键都进不去。
     */
    fun focusEditor() {
        Platform.runLater {
            runCatching { webView?.engine?.executeScript("window.focusEditor&&window.focusEditor()") }
            SwingUtilities.invokeLater { fxPanel.requestFocusInWindow() }
        }
    }

    fun setConcepts(names: List<String>) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingConcepts = names
                return@runLater
            }
            webView?.engine?.executeScript("window.setConcepts(${jsStringArray(names)})")
        }
    }

    fun reveal(start: Int, end: Int) {
        Platform.runLater {
            if (!bridgeInstalled) {
                pendingReveal = start to end
                return@runLater
            }
            runCatching { webView?.engine?.executeScript("window.revealRange($start, $end)") }
        }
    }

    fun dispose() {
        runCatching { Toolkit.getDefaultToolkit().removeAWTEventListener(globalClickWatcher) }
        Platform.runLater {
            webView?.engine?.load(null)
            webView = null
            bridgeInstalled = false
        }
    }

    /** 只装一次：加载完成可能被多个状态回调/重试触发。 */
    private fun installBridgeOnce() {
        if (bridgeInstalled) return
        installBridge()
    }

    private fun installBridge() {
        val window = webView?.engine?.executeScript("window") as? JSObject ?: return
        val jxb = MarkdownEditorBridge().also { b ->
            b.markdownListener = { markdown -> SwingUtilities.invokeLater { onMarkdownChanged?.invoke(markdown) } }
            b.blurListener = { SwingUtilities.invokeLater { onEditingFinished?.invoke() } }
            b.shortcutListener = { name -> SwingUtilities.invokeLater { onShortcut?.invoke(name) } }
            b.menuClosedListener = { SwingUtilities.invokeLater { onMenuClosed?.invoke() } }
            b.linkListener = { url -> SwingUtilities.invokeLater { onLinkClick?.invoke(url) } }
        }
        bridge = jxb
        window.setMember("trellisEditorBridge", jxb)
        bridgeInstalled = true
        pendingTheme?.let { theme ->
            pendingTheme = null
            webView?.engine?.executeScript("window.setTheme(${theme.toJsObject()})")
        }
        pendingConcepts?.let { names ->
            pendingConcepts = null
            webView?.engine?.executeScript("window.setConcepts(${jsStringArray(names)})")
        }
        pendingMarkdown?.let { markdown ->
            pendingMarkdown = null
            runCatching { webView?.engine?.executeScript("window.setMarkdown(${jsString(markdown)})") }
        }
        pendingReveal?.let { (start, end) ->
            pendingReveal = null
            runCatching { webView?.engine?.executeScript("window.revealRange($start, $end)") }
        }
        pendingMenu?.let { json ->
            pendingMenu = null
            runCatching { webView?.engine?.executeScript("window.showShortcutMenu($json)") }
        }
        pendingScript?.let { script ->
            pendingScript = null
            runCatching {
                webView?.engine?.executeScript(
                    "(function(){var e=window.__trellisEditor;if(!e)return false;" + script + ";return true;})()",
                )
            }
        }
    }

}

/**
 * JS 侧通过 `window.trellisEditorBridge.onUpdate(...)/onBlur()` 调到这里（FX 线程）。
 *
 * 必须是 **public 的方法**、并且宿主里要一直握着这个对象：JavaFX 的 JS 桥走反射，
 * 私有类/被 GC 掉的临时对象都会让 JS 侧调用静默失败。
 */
internal class MarkdownEditorBridge {
    var markdownListener: ((String) -> Unit)? = null
    var blurListener: (() -> Unit)? = null
    var shortcutListener: ((String) -> Unit)? = null
    var menuClosedListener: (() -> Unit)? = null
    var linkListener: ((String) -> Unit)? = null

    fun onUpdate(markdown: String) {
        markdownListener?.invoke(markdown)
    }

    fun onBlur() {
        blurListener?.invoke()
    }

    fun onFocus() = Unit

    fun onShortcut(name: String) {
        shortcutListener?.invoke(name)
    }

    /** 页面里的「菜单」被关掉（点遮罩 / Esc）。 */
    fun onMenuClosed() {
        menuClosedListener?.invoke()
    }

    /** 笔记里的链接被点击：交给宿主的默认浏览器打开。 */
    fun onLinkClick(url: String) {
        linkListener?.invoke(url)
    }
}

/**
 * 用系统默认浏览器打开笔记里的链接。
 *
 * 只放行 http / https / mailto：笔记可能来自外部导入，`file:`、`javascript:`、`data:`
 * 这类协议一律不交给系统（安全边界），失败也只写一行日志、不弹窗打扰。
 * browse 是系统调用，可能卡住，所以丢到后台线程，不占 FX / Swing 线程。
 */
internal fun openExternalLink(raw: String) {
    val uri = externalLinkUri(raw) ?: return
    if (!Desktop.isDesktopSupported()) return
    val desktop = Desktop.getDesktop()
    if (!desktop.isSupported(Desktop.Action.BROWSE)) return
    Thread({
        runCatching { desktop.browse(uri) }
            .onFailure { println("Trellis: 打开链接失败（" + uri.scheme + "）：" + it.message) }
    }, "trellis-open-link").apply {
        isDaemon = true
        start()
    }
}

/** 解析出可以交给系统浏览器的链接；协议不在白名单里/解析不了就返回 null。 */
internal fun externalLinkUri(raw: String): URI? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val uri = runCatching { URI(text) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme !in OPENABLE_LINK_SCHEMES) return null
    return uri
}

/** 允许交给系统浏览器的协议：只放行 web 与邮件。 */
internal val OPENABLE_LINK_SCHEMES: Set<String> = setOf("http", "https", "mailto")

/** 把 index.html 和打包好的 editor.js 拼成一页，直接 loadContent（不走临时文件）。 */

private fun editorPage(): String {
    val html = readResource("/editor/index.html")
    val script = readResource("/editor/editor.js")
    // KaTeX 的样式（连字体 base64 一起）由 tools/web-editor/scripts/embed-katex.mjs 生成：
    // loadContent 没有 base URL，外链 CSS/字体都加载不到，只能整段内联。
    val katex = runCatching { readResource("/editor/katex.css") }.getOrNull()
    val withStyle = if (katex.isNullOrBlank()) html else html.replace("</head>", "<style>$katex</style></head>")
    return withStyle.replace("</body>", "<script>$script</script></body>")
}

private fun readResource(path: String): String =
    MarkdownWebHost::class.java.getResourceAsStream(path)
        ?.bufferedReader(Charsets.UTF_8)
        ?.use { it.readText() }
        ?: error("缺少编辑器资源：$path")

/** 生成一段可安全塞进 `executeScript("window.setMarkdown(...)")` 的 JS 字符串字面量。 */
private fun jsString(value: String): String = buildString(value.length + 16) {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\u2028' -> append("\\u2028")
            '\u2029' -> append("\\u2029")
            else -> append(ch)
        }
    }
    append('"')
}

/** 把字符串列表转成 JS 数组字面量（给 `window.setConcepts([...])` 用）。 */
private fun jsStringArray(values: List<String>): String =
    values.joinToString(prefix = "[", postfix = "]", separator = ",") { jsString(it) }

/** 从 Compose 主题带进 WebView 的颜色（CSS 变量）。 */
private data class WebTheme(
    val background: String,
    val onBackground: String,
    val onSurfaceVariant: String,
    val accent: String,
    val accentSoft: String,
    val codeBackground: String,
    val border: String,
) {
    fun toJsObject(): String = buildString {
        append('{')
        append("background:").append(jsString(background)).append(',')
        append("onBackground:").append(jsString(onBackground)).append(',')
        append("onSurfaceVariant:").append(jsString(onSurfaceVariant)).append(',')
        append("accent:").append(jsString(accent)).append(',')
        append("accentSoft:").append(jsString(accentSoft)).append(',')
        append("codeBackground:").append(jsString(codeBackground)).append(',')
        append("border:").append(jsString(border))
        append('}')
    }
}

/** Compose 颜色转 CSS：不透明给 #rrggbb，半透明给 rgba(...)。 */
private fun Color.toCss(): String {
    val argb = toArgb()
    val a = (argb ushr 24) and 0xFF
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    return if (a >= 0xFF) {
        "#%02x%02x%02x".format(r, g, b)
    } else {
        "rgba($r, $g, $b, ${"%.3f".format(a / 255f)})"
    }
}
