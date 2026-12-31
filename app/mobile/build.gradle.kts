import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.composeMultiplatform)
}

/** 版本号唯一来源：仓库根目录 VERSION。 */
val appVersion: String = rootProject.file("VERSION").readText(Charsets.UTF_8).trim()

/**
 * Android versionCode 由版本号自动派生：主 * 10000 + 次 * 100 + 修订。
 * 发版只改根目录 VERSION，不再单独维护 versionCode（1.1.0 → 10100）。
 */
fun androidVersionCode(version: String): Int {
    val parts = version.removePrefix("v").substringBefore('-').split('.')
        .map { it.toIntOrNull() ?: -1 }
    require(parts.size == 3 && parts.all { it >= 0 }) { "VERSION 必须是 主.次.修订 格式，当前为：$version" }
    return parts[0] * 10000 + parts[1] * 100 + parts[2]
}

/**
 * 发布签名的密钥参数：从根目录 keystore.properties 读取
 * （storeFile / storePassword / keyAlias / keyPassword）。
 *
 * 密钥文件和口令都在 .gitignore 里，不进仓库；没有配置时 debug 仍可构建，
 * 但 release 不会再偷偷退回 debug 签名。
 */
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val releaseStoreFile: File? = keystoreProps.getProperty("storeFile")
    ?.takeIf { it.isNotBlank() }
    ?.let { rootProject.file(it) }
val hasReleaseKey = releaseStoreFile != null && releaseStoreFile.isFile &&
    listOf("storePassword", "keyAlias", "keyPassword").all { !keystoreProps.getProperty(it).isNullOrBlank() }
if (keystoreProps.isNotEmpty() && !hasReleaseKey) {
    throw GradleException(
        "Android 发布签名配置不完整：检查根目录 keystore.properties " +
            "是否包含 storeFile/storePassword/keyAlias/keyPassword，且 storeFile 指向的密钥文件存在。",
    )
}

/**
 * 手机端应用（安卓壳）。
 *
 * 这里只剩「安卓特有的那一层」：Activity、清单、图标、edge-to-edge。
 * 界面与运行时都在 `:app:ui` 的 `jvmAndAndroidMain` 里，和桌面共用同一份源码。
 */
android {
    namespace = "dev.trellis.app.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.trellis.app"
        minSdk = 26
        targetSdk = 35
        versionCode = androidVersionCode(appVersion)
        versionName = appVersion
    }

    /**
     * 发布签名：密钥文件与口令只留在本机（keystore.properties 已被 git 忽略）。
     * 必须长期保存同一把密钥；换密钥后旧版本无法覆盖升级，只能卸载重装。
     */
    signingConfigs {
        create("release") {
            if (hasReleaseKey) {
                storeFile = checkNotNull(releaseStoreFile)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            /**
             * 不开混淆，这是权衡后的结论，不是省事。
             *
             * 内核、插件、声明式插件 DSL 全都靠**名字**找东西：脚本插件通过反射调宿主
             * API，`graph.user.json` / 清单 / 事件都按字符串键读写类名。混淆之后这些名字
             * 变成 a.b.c，已经装好的插件会成片失效 —— 而插件失效是不报错的，只是「点了没反应」。
             *
             * 体积代价可以接受（APK 约 13 MB，其中大头是 Compose 与 Rhino）。
             * 真要压缩，先给插件 API 面写完整的 keep 规则，再开 R8。
             */
            isMinifyEnabled = false
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
            // 没有发布密钥时不签名 release 包，避免把 debug 签名的包装成正式包。
        }
        debug {
            // debug 包也加上 applicationIdSuffix 之外的区分：这里不加后缀，
            // 保证 debug 与 release 共用同一个数据目录（filesDir 按 applicationId 分配），
            // 换包测试时笔记和计划不会各存一份。
            applicationIdSuffix = ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":app:ui"))

    implementation(libs.androidx.activity.compose)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.ui)
    implementation(libs.kotlinx.coroutines.core)

    debugImplementation(compose.uiTooling)
}
