import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// 只用 Compose 的 application 配置，**不要**再叠加 Gradle 的 `application` 插件
// 两个插件都会注册一个叫 `run` 的任务，直接冲突（"Cannot add task 'run'"）。
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.kotlinCompose)
}

/**
 * 桌面壳：只剩「开一个窗口」与打包配置。
 *
 * 界面与运行时全都在 `:app:ui` 里（和手机共用同一份）。之所以还留着这个模块：
 * 打包（jpackage / dmg / AppImage）和 `gradlew :app:desktop:run` 是这个仓库一贯的入口，
 * 换掉它会让文档、脚本和肌肉记忆一起失效。
 *
 * `mainClass` 指向的 `MainKt` 在 `:app:ui` 的 jvm 产物里 —— Compose Desktop 的
 * `run` / `createDistributable` 用的是 runtimeClasspath，依赖里的入口类一样能起来。
 */
dependencies {
    implementation(project(":app:ui"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
}

/**
 * 把运行时 classpath 收集到一个目录里，好让 jpackage 直接打包。
 *
 * 为什么要绕过 Compose 的 `createDistributable`：它在 Windows 上会去 GitHub 下 WiX，
 * 而 GitHub 在这台机器上不通。但 jlink 出来的运行时其实已经建好了，
 * 直接调 jpackage 就能出 exe。
 */
val stageForJpackage by tasks.registering(Copy::class) {
    from(configurations.runtimeClasspath)
    from(tasks.named("jar"))
    into(layout.buildDirectory.dir("jpackage-input"))
}

compose.desktop {
    application {
        mainClass = "dev.trellis.app.desktop.MainKt"

        // WSLg 之类没有硬件 OpenGL 的环境要切软件渲染。
        // 真实 Windows / macOS / Linux 桌面上不设置这个变量，让 Skiko 自己挑（通常是 D3D / Metal / GL）。
        val renderApi = System.getenv("SKIKO_RENDER_API")
        if (!renderApi.isNullOrBlank()) {
            jvmArgs += "-Dskiko.renderApi=" + renderApi
        }

        nativeDistributions {
            // AppImage = 一个自带 JVM 的目录 + 一个 exe，双击即用，不需要机器上装 Java。
            // macOS 上 Compose 1.7.x 只接受 Dmg / Pkg（配置阶段就拒绝 AppImage），
            // 所以按当前系统选格式；产物仍然是 jpackage 的 app-image（.app 目录）。
            val osName = System.getProperty("os.name").lowercase()
            if (osName.contains("mac")) {
                targetFormats(TargetFormat.Dmg)
            } else {
                targetFormats(TargetFormat.AppImage)
            }
            packageName = "Trellis"
            // 唯一来源：仓库根目录 VERSION；不要在这里再写死版本号。
            packageVersion = rootProject.file("VERSION").readText(Charsets.UTF_8).trim()
            description = "计划设定与追踪"
            vendor = "Trellis"

            // 应用图标：和安卓那枚同一套设计（松绿渐变 + 纸纹底 + 摊开的书）。
            // jpackage 不认跨平台的图标格式 —— Linux 要 PNG、Windows 要 ICO、macOS 要 ICNS，
            // 所以在 `icons/` 里各放一份，按当前系统挑。三份都由 1024 的 PNG 导出。
            when {
                osName.contains("mac") -> macOS { iconFile.set(project.file("icons/trellis.icns")) }
                osName.contains("win") -> windows { iconFile.set(project.file("icons/trellis.ico")) }
                else -> linux { iconFile.set(project.file("icons/trellis.png")) }
            }

            // jlink 默认只打包「它推断需要」的模块：java.net.http 和 java.sql 都不在里面。
            // 不加的后果：编得过、测得过，但打出来的 app 一点「排计划 / 打开计划页」就
            // NoClassDefFoundError: java/sql/DriverManager（SQLite 事件库用），
            // 或者一点「生成 / 聊天」就 NoClassDefFoundError: java/net/http/HttpClient。
            // 教训：**JDBC 驱动是通过 java.sql 的接口加载的，jdeps 推断不出来，必须手写在这里。**
            // 同上教训：jlink 也推断不出 JFXPanel 的依赖。
            // JavaFX 用反射调 jdk.swing.interop.SwingInterOpUtils，缺 jdk.unsupported.desktop 时
            // 段落式编辑器（WebView）会变成一块白板、并且每次 FX pulse 都抛
            // NoClassDefFoundError: jdk/swing/interop/SwingInterOpUtils，整页鼠标/点击跟着失灵。
            // jdk.jsobject / jdk.xml.dom：javafx.web 的 module-info 里写了 requires，但 JavaFX 是当
            // classpath jar 用的，jlink 不会跟着拉；缺了以后 executeScript 在 WebKit 里解 JSObject 时
            // 直接 SIGSEGV（不是可捕获异常）。
            modules(
                "java.net.http",
                "java.sql",
                "jdk.unsupported.desktop",
                "jdk.jsobject",
                "jdk.xml.dom",
                // JavaFX WebView 的软件绘制路径用 sun.misc.Unsafe（jdk.unsupported），
                // 缺了以后页面能加载但一 paint 就 ClassNotFoundException，编辑器是白板。
                "jdk.unsupported",
            )

            // 想在应用正开着的时候单独打一份、不覆盖正在运行的 bundle，可以指定输出目录：
            //   TRELLIS_DIST_DIR=/tmp/trellis-dist ./gradlew :app:desktop:createDistributable
            System.getenv("TRELLIS_DIST_DIR")?.takeIf { it.isNotBlank() }?.let { dir ->
                outputBaseDir.set(file(dir))
            }
        }
    }
}
