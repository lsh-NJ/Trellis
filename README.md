# Trellis

**产品定位**　计划组织关注的方向，行动承载具体的执行，专注记录投入，打卡记录坚持，里程碑沉淀成果。

插件化的学习计划设定与追踪应用。内核零业务概念，功能全是插件；三种插件轨道并存（内置 Kotlin / JSON 声明式 / ES5 脚本）；AI 作为「插件管理员」常驻对话页。

- **工程入口（模块 → 源码路径 → 改什么去哪）**：[AGENTS.md](AGENTS.md)
- **文档索引（每篇文档讲什么、按什么顺序读）**：[docs/README.md](docs/README.md)
- **内核设计**：[docs/kernel-design.md](docs/kernel-design.md)
- **跨平台 + 热插拔调研结论**：[docs/plugin-hotplug-path.md](docs/plugin-hotplug-path.md)

## 现在能做什么

| 能力 | 状态 | 代码位置 |
|---|---|---|
| 模块化内核：插件生命周期、扩展点、能力审批、命名空间存储 | 完成 | `:kernel` |
| 三轨插件：内置 Kotlin / JSON DSL / ES5 脚本（Rhino 沙箱） | 完成 | `:kernel` `:plugin-dsl` `:plugin-script` |
| 任务领域与 `PlanService`（统计、事件、6 个动作） | 完成 | `:sdk-domain` `:features:plan-core` |
| 学习计划后端（事件溯源 + SQLite）：版本/承诺/occurrence、结算结转、复盘 | 后端完成，计划页已接 | `:features:learning-process` |
| UI 渲染层：9 个挂载点、12 栏布局、`UiNode` 词汇表（图表/表格/点阵等） | 完成 | `:ui-kernel` |
| AI 插件管理员：分层提示词、意图路由、多步工具、截图/点击 | 完成 | `:ai` `:app:desktop` |
| 会话系统：落盘恢复、Markdown、过程折叠、撤销 | 完成 | `:app:desktop` |
| 主题包（插件贡献配色、宿主校验对比度）+ 参数化配色 | 完成 | `:app:desktop` `:kernel` |
| 设置页：主题与导航（主题选择器 / 导航位置）、每日预计投入（×7 进学习计划的每周容量）、插件设置分组、插件页与诊断页的入口 | 完成 | `:app:desktop` |
| 手机端：五页签原生界面 + 知识网络 + 管家 + AI 自动完成 + 通知 | 完成（debug APK 可装） | `:app:ui` 的 `jvmAndAndroidMain`、`:app:mobile`，见 `docs/mobile.md` |
| 原子更新管线 + 快照回滚 / 数据绑定刷新 / 插件市场 | 未做 | 见 `docs/known-gaps.md` |

## 模块

| 模块 | 职责 |
|---|---|
| `:kernel` | 纯 Kotlin 内核，零平台依赖，不认识任何业务概念 |
| `:sdk-domain` | 领域契约：Plan / Task / PlanSummary / PlanService / 排程扩展点 |
| `:features:plan-core` | `PlanService` 的实现（required 内置插件），数据存在 `ctx.kv` |
| `:features:learning-process` | 学习计划后端：事件溯源 + SQLite，事务型命令与视图（契约在 `:sdk-domain` 的 `dev.trellis.domain.plan`） |
| `:plugin-dsl` | 轨道 A：把目录里的 JSON 变成真正跑起来的插件 |
| `:plugin-script` | 轨道 B：ES5 脚本插件（Rhino 沙箱），可带状态、按钮、输入框 |
| `:ui-kernel` | Compose 渲染层：把插件贡献画到界面上 |
| `:ai` | AI 层：提示词、管理器、工具循环、模型客户端 |
| `:net` | 最小的 HTTP GET 出口：桌面 `java.net.http`、安卓 `HttpURLConnection` |
| `:app:ui` | 共享运行时 + 两套界面：装配、AI 工具、会话、主题、桌面页、手机页（jvm + android 编同一份） |
| `:app:desktop` | 桌面壳：一个窗口 + 打包配置 |
| `:app:mobile` | 安卓壳：Activity、清单、图标、edge-to-edge、通知注入 |
| `:app:mobile-preview` | 手机界面预览器：390×844 / 834×1112 出图或开窗 |
| `:demo` | 控制台演示，跑 `.\gradlew.bat :demo:run` |

依赖方向：`:features:plan-core -> :sdk-domain -> :kernel`，而**内核绝不依赖领域**（`verifyKernelPurity` 守着）。
每个模块的源码根与关键入口文件见 [AGENTS.md](AGENTS.md) §2。

## 构建与测试

需要 JDK 17。Gradle 用 wrapper（已指向国内镜像）。仓库根目录只有一个统一入口 `./build.sh`
（macOS / Linux / WSL / Git Bash 都能用），自动定位 JDK 17 和 Android SDK：

```bash
./build.sh desktop --test           # 全模块测试 + 架构断言 verifyKernelPurity
./build.sh desktop --check          # 只编译桌面端
./build.sh gradle :demo:run         # 控制台演示（Gradle 任务用 gradle 子命令原样转发）
./build.sh gradle verifyKernelPurity   # 只跑「内核不认识领域」断言
```

Windows 原生 PowerShell/cmd 没有 bash 时，先设 `JAVA_HOME` 再直接用 `.\gradlew.bat <task>`。

> 国内网络如果卡在 Maven Central 的 TLS 握手（日志里是
> `Remote host terminated the handshake`），不用手动改：`settings.gradle.kts`
> 已把阿里云 public 镜像排在官方源前面。仍然失败就挂代理或重试。

## 写一个声明式插件

```
plugins/
  ai.review/
    manifest.json      身份、依赖、权限
    main.dsl.json      内容
```

`manifest.json`：

```json
{
  "id": "ai.review",
  "version": "1.0.0",
  "name": "艾宾浩斯复习",
  "capabilities": ["read_data", "notify"]
}
```

`main.dsl.json`：

```json
{
  "slots": [
    { "point": "slot.home.header", "id": "due", "order": 100,
      "title": "待复习", "body": "今天有 12 张卡片到期" }
  ]
}
```

`contributes` **不用手写**  内核从 `main.dsl.json` 推导，所以清单与内容不可能漂移。

## 权限模型

能力**默认拒绝**：没在 `manifest.json` 的 `capabilities` 里声明，就永远拿不到。

插件用两个动词表达自己的意图：

```kotlin
ctx.capabilities.has(Notify)      // 拿不到返回 false  优雅降级
ctx.capabilities.require(Notify)  // 拿不到抛异常  声明硬依赖
```

危险动作走审批门：

```kotlin
val outcome = ctx.approvals.request(DeleteData, "data.delete", "删除 3 条今日记录")
when (outcome) {
    is ApprovalOutcome.Approved -> doIt()
    is ApprovalOutcome.Denied   -> return
}
```

风险由**能力的危险等级**决定，不由调用方声明；`Actor.AGENT` 发起的动作再升一级。
没有可用的确认界面时，危险动作**默认被拒绝**。

## 存储

插件的数据抽屉是 `ctx.kv`，它已经绑死了本插件的命名空间  **接口里没有命名空间参数，
所以「读别人的数据」在类型层面就写不出来**，而不是靠字符串前缀。

```kotlin
ctx.kv.put("draft", "...")
ctx.kv.get("draft")
ctx.kv.keys("note:")
```

卸载时数据**默认保留**（重装可恢复），过了 7 天由 `purgeExpiredData()` 回收；
想立刻清除就 `uninstall(id, purgeData = true)`。

## 领域层

第三方插件**不直接读存储**，只通过 `PlanService` 读写：

```kotlin
val plan = ctx.services.require(PlanService::class)
val due = plan.tasks(TaskQuery(dueBefore = tomorrow))
val summary = plan.summary(now, dayEnd)
```

所以将来把底层的 KV 换成 SQLite，所有调用方一行都不用改。

## 跑手机端

手机界面和桌面**共用同一份运行时**，只是排版自己一套（五页签、单列、48dp 控件）。

统一入口 `./build.sh`（macOS / Linux / WSL / Git Bash）：

```bash
./build.sh mobile                 # 出 debug APK，打印路径
./build.sh mobile install         # 连上手机后 adb 安装
./build.sh mobile release         # release APK（演示密钥签名）
./build.sh mobile preview         # 电脑上开 390×844 窗口，能真的点
./build.sh mobile preview --seed  # 先灌演示数据（空界面看不出排版问题）
./build.sh mobile --shots         # 不开窗，页面 × 手机/平板 渲染 PNG 到 build/preview
```

Windows 原生 PowerShell/cmd 没有 bash 时，直接用 Gradle wrapper：`.\gradlew.bat :app:mobile:assembleDebug`
（预览用 `.\gradlew.bat :app:mobile-preview:run`），或在 Git Bash / WSL 里跑 `./build.sh mobile`。
脚本自动找 JDK 17 和 Android SDK（`ANDROID_HOME` → `local.properties` 的 `sdk.dir` → `~/Library/Android/sdk`）。

产物：`app/mobile/build/outputs/apk/debug/mobile-debug.apk`（约 13 MB，debug 未签名发布）。
设计规范、平台差异、踩过的坑都在 [docs/mobile.md](docs/mobile.md)。

## 跑桌面应用

统一入口是**仓库根目录**的 `./build.sh`（和 `gradlew`、`README.md` 同级）。
`desktop` 子命令覆盖桌面端的构建、运行、测试，`gradle` 子命令可转发任意 Gradle 任务：

| 你在哪 | 命令 | 说明 |
|---|---|---|
| macOS / Linux / WSL / Git Bash | `./build.sh desktop --run` | 编译并启动桌面应用（自动找 JDK 17；Linux 下自动补 WSLg 显示/软件渲染环境） |
| 任意 shell | `./gradlew :app:desktop:run`（Windows 用 `.\gradlew.bat :app:desktop:run`） | 已经配好 `JAVA_HOME` 时最直接 |

**Windows 原生 PowerShell/cmd 没有 bash**：`build.sh` 是 bash 脚本，不能在 cmd/PowerShell 里直接敲（双击 `.sh` 会交给编辑器打开，不是脚本坏了）。用 `.\gradlew.bat <task>`，或者进 Git Bash / WSL 后跑 `./build.sh desktop --run`：

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\jdk17"; $env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:desktop:run
```

macOS / Linux / WSL / Git Bash 下的 `desktop` 用法：

```bash
./build.sh desktop                  # 默认：macOS 打包 .app + .dmg
./build.sh desktop --launch         # 构建 .app 后直接启动它
./build.sh desktop --run            # 编译并启动桌面应用（gradlew run）
./build.sh desktop --check          # 只编译桌面端
./build.sh desktop --test           # 全量测试 + 架构断言 verifyKernelPurity
```

macOS 打包产物：`app/desktop/build/compose/binaries/main/app/Trellis.app` 和同级的
`dmg/Trellis-1.0.0.dmg`，打印 `安装 : open "<...>.dmg"` / `启动 : open "<...>.app"`。
脚本自动找 JDK 17（`JAVA_HOME` → `~/.jdks/jdk17` → `~/.dev/tools/jdk-*` → 仓库内 `.toolchain/jdk-17*` →
Homebrew → `/usr/libexec/java_home` → `/usr/lib/jvm/*17*`），找不到会提示
`brew install --cask temurin@17`。WSL 下若启用 WSLg，脚本会补齐 `DISPLAY`/`WAYLAND_DISPLAY`/`XDG_RUNTIME_DIR`
并把 `SKIKO_RENDER_API` 设成 `SOFTWARE_FAST`。

数据落在 `~/.trellis/store.json`，插件目录是 `~/.trellis/plugins/` ——
往里面丢插件（`manifest.json` + `main.dsl.json`，或脚本插件的 `manifest.json` + `main.js`），重启应用就能看到新卡片。
