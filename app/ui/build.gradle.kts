plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.kotlinSerialization)
}

// 版本号唯一来源是仓库根目录的 VERSION；桌面打包、Android versionName/versionCode
// 和两端“关于”里显示的版本都从它派生（这里是生成共享 Kotlin 常量的那一步）。
val appVersionFile = rootProject.file("VERSION")
val generatedVersionDir = layout.buildDirectory.dir("generated/trellisVersion/kotlin")
val generateTrellisVersion by tasks.registering {
    inputs.file(appVersionFile)
    outputs.dir(generatedVersionDir)
    doLast {
        val version = appVersionFile.readText(Charsets.UTF_8).trim()
        check(Regex("""\d+\.\d+\.\d+""").matches(version)) {
            "根目录 VERSION 必须是 主.次.修订 格式，当前为：$version"
        }
        val file = generatedVersionDir.get().file("dev/trellis/app/desktop/TrellisVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package dev.trellis.app.desktop\n\n" +
                "/** 由仓库根目录 VERSION 生成；不要手改。 */\n" +
                "internal const val TRELLIS_APP_VERSION: String = \"$version\"\n",
            Charsets.UTF_8,
        )
    }
}

/**
 * 桌面与手机**共用的那一整套界面与运行时**。
 *
 * 这里是 80 多个文件：今日、计划、复盘、聊天、知识库、知识网络、活动、插件、诊断、设置，
 * 加上 `AppRuntime` 那套装配（内核、计划后端、AI、会话、主题、管家）。
 *
 * 为什么不是「手机再写一套」：两套界面意味着每个功能要改两次，而且必然漂移 ——
 * 手机端会永远缺一个版本。所以这份代码编两次：一次给 jvm（桌面），
 * 一次给 android（手机）。真正平台相关的只剩很小的一圈，见 `HostPlatform`。
 *
 * 平台差异只有这几处，都集中在 `HostPlatform` / `AppFonts` / `PlatformMarkdownEditor`：
 * 剪贴板、截屏/点击/按键（AI 的「看屏幕」工具）、导出文件的保存位置、字体加载、WebView 编辑器。
 */
kotlin {
    jvm()
    androidTarget()

    sourceSets {
        val jvmAndAndroidMain by creating {
            dependsOn(commonMain.get())
            kotlin.srcDir(generateTrellisVersion)
        }
        jvmMain.get().dependsOn(jvmAndAndroidMain)
        androidMain.get().dependsOn(jvmAndAndroidMain)

        commonMain.dependencies {
            api(project(":kernel"))
            api(project(":sdk-domain"))
            api(project(":ui-kernel"))
            api(project(":features:plan-core"))
            api(project(":features:plan-tree"))
            implementation(project(":features:check-in"))
            api(project(":features:learning-process"))
            api(project(":features:activity"))
            api(project(":features:exams"))
            // B 站工具与活动采集要发 GET；java.net.http 只有桌面有，所以走平台出口。
            implementation(project(":net"))
            // 多端同步内核（HLC / head / blob / 文件域）；桌面与 Android 共用。
            implementation(project(":sync"))
            // 账号系统：用户模型/会话/本地账号缓存/账号 HTTP 客户端。
            implementation(project(":user"))
            api(project(":ai"))
            api(project(":plugin-dsl"))
            api(project(":plugin-script"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            // 桌面端 Dispatchers.Main 由 swing 变体提供；安卓由 coroutines-android 提供。
            implementation(libs.kotlinx.coroutines.swing)

            // 笔记编辑器的 WebView 路线（TRELLIS_EDITOR=webview 时启用）：
            // Compose 没有 CSS 引擎、段间距只能在 1x/2x 两档里选，所以用 JavaFX WebView 跑
            // Tiptap（浏览器内核 + CSS margin），段间距才能精确到 1.25–1.5 倍行距。
            // JavaFX 的 jar 全在 Maven 上，不需要运行时下载；macOS/Linux/Windows 各带一份 natives。
            val javafxVersion = "21.0.4"
            val javafxClassifier = run {
                val os = System.getProperty("os.name").lowercase()
                val arch = System.getProperty("os.arch").lowercase()
                when {
                    os.contains("mac") && arch.contains("aarch64") -> "mac-aarch64"
                    os.contains("mac") -> "mac"
                    os.contains("win") -> "win"
                    else -> "linux"
                }
            }
            listOf("base", "graphics", "controls", "web", "media", "swing").forEach { module ->
                implementation("org.openjfx:javafx-$module:$javafxVersion")
                implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxClassifier")
            }
        }
        // 测试跟着代码走：这 60 多个用例直接调 AppRuntime 的 internal 方法
        // （dueLabel、endOfDayMs…），留在 :app:desktop 里就跨模块看不见了。
        jvmTest.dependencies {
            implementation(project(":sync-server"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)

            // H1 回归 harness（WebEditorHarnessTest）要在 jvmTest 里真的 new WebView，
            // 把当前 editor.js 跑在 JavaFX WebView 里。依赖与 jvmMain 同款：
            // 同样 6 个模块 + 按 os/arch 选 natives classifier（复制那段逻辑，不动 jvmMain）。
            val javafxVersion = "21.0.4"
            val javafxClassifier = run {
                val os = System.getProperty("os.name").lowercase()
                val arch = System.getProperty("os.arch").lowercase()
                when {
                    os.contains("mac") && arch.contains("aarch64") -> "mac-aarch64"
                    os.contains("mac") -> "mac"
                    os.contains("win") -> "win"
                    else -> "linux"
                }
            }
            listOf("base", "graphics", "controls", "web", "media", "swing").forEach { module ->
                implementation("org.openjfx:javafx-$module:$javafxVersion")
                implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxClassifier")
            }
        }
        androidMain.dependencies {
            implementation(libs.kotlinx.coroutines.android)
        }
    }
}

android {
    namespace = "dev.trellis.app.shared"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Isolated interactive review. The fixture and entry point live only in jvmTest.
tasks.register<JavaExec>("previewCheckIn") {
    group = "application"
    dependsOn("jvmTestClasses")
    classpath = tasks.named<Test>("jvmTest").get().classpath
    mainClass.set("dev.trellis.app.checkin.CheckInPreviewKt")
}
