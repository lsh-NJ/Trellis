# 手机端（v1.1）：最新版功能的移动端适配

> 对应提交：把桌面版（`:app:desktop` 单模块）重构成「共享运行时 + 两套壳」，
> 手机界面照第一版 APK 的设计重写，功能对齐桌面最新版（知识网络、管家、AI 自动完成、计时器…）。
> 上一版的设计记录见本文件末尾「与第一版的差异」。

## 1. 一句话结构

**同一套运行时，两套界面；平台差异只有一圈 `expect/actual`。**

```
:kernel / :sdk-domain / :features / :ai / :plugin-* / :ui-kernel / :net
        ↑ 全部 jvm + android 双端编译（能共用的都共用）
:app:ui       运行时 + 桌面界面 + 手机界面（jvmAndAndroidMain）
  ├── :app:desktop   桌面壳：一个 window + 打包配置（Main.kt 也在 :app:ui 的 jvmMain）
  ├── :app:mobile    安卓壳：Activity + 清单 + 图标 + edge-to-edge + 通知注入
  └── :app:mobile-preview  预览器：把 PhoneApp 按 390×844 / 834×1112 渲染成 PNG
```

仓库根目录只有一个统一入口 `./build.sh`（桌面端也走它），移动端用 `./build.sh mobile …`。

## 2. 手机界面（`dev.trellis.app.mobile`）

五个底部页签，一次一件事；内容列限宽 560dp（平板上居中，不拉成一条长线）。

| 页 | 内容 |
|---|---|
| 今日 | 页头（日期/剩余/连续天数）、模拟时间徽章、插件卡片（`slot.home.*`）、快捷添加（带日期入口：默认今天，快捷日 + 整月日历弹层）、逾期/今天/之后/无日期/今天完成/更早完成、任务详情弹层（改标题、完成、开始计时、专注记录补记/修改——复用活动页 FocusRecordEditor、日期一行、总结、删除） |
| 计划 | 「学习计划 / 打卡」分段，支持独立打卡、横向卡池和树节点关联（[打卡设计](check-in.md)，未真机验证）。旧版学习计划支持周条（已排周 + 待安排）、逾期补做、计划节奏报告、七日历条、当日单元（完成/今天做/挪一天/跳过/排到指定的一天）、AI 自动完成账本（撤销/证据/解除屏蔽）、待安排列表、待办池、计划切换、每日投入设置 |
| 对话 | 会话列表（管家/未读标记）、过程折叠、执行清单、管家建议卡（采纳/调整/先这样）、撤销这一轮、选项、停止、未配置模型时的引导 |
| 知识 | 笔记 / 网络两个分段；笔记：搜索、新建、Markdown 阅读、编辑、保存并整理（概念 + 空位补全 + `[[标注]]`）、导出、删除；网络：结构树（可折叠）/ 总览画布（拖动缩放、点节点详情）/ AI 建议（确认/忽略）/ 诊断 |
| 我的 | 外观、主题包、每日投入、模型 API 导入、管家（早晚时间 + 通知）、笔记联动通知、活动数据源、时间调试（模拟今天 + 触发晨/晚总结）、插件/活动/诊断入口、关于 |

二级页：插件（状态/启停/能力授权/错误）、活动、诊断（后两者复用桌面单列页，套手机页头）。

### 设计基线（沿用第一版）

- 间距六档 `Gap.xs=4 / s=8 / m=12 / l=16 / xl=20 / xxl=28`；控件最小高度 `Touch=48dp`。
- 卡片 12dp 圆角、1dp 描边、无投影；按钮 10dp 圆角、48dp 高。
- 纸底 `#F6F3EB`、卡片 `#FDFBF5`、墨色 `#22221E`、松绿 `#3E6B56`；暗色一套对应值。
- 数字与小标用 IBM Plex Mono，大标题用 Barlow Condensed，正文系统字体。
- 复用组件在 `PhoneKit.kt`：`CardBox / SectionLabel / PhoneButton / PhoneField / BigStat / Pill / Segmented / ChipRow / SubPageBar / EmptyState / CheckCircle / InfoRow / DividerLine / SheetHeading`。**先在 PhoneKit 里找，找不到再新写。**

## 3. 平台差异（主要就这几处）

| 能力 | 桌面 | 安卓 |
|---|---|---|
| LLM 客户端 | `java.net.http` | `HttpURLConnection`；请求体/SSE 解析共用 `LlmProtocol` |
| 调研网关 | `:net` 的 `java.net.http` POST | `:net` 的 `HttpURLConnection` POST；解析共用 `DeepSeekWebResearch` |
| SQLite | `sqlite-jdbc` | SQLDroid；SQL 不使用 UPSERT / JSON1 等 Android 8/9 不支持的语法 |
| 页签状态 | `runtime.currentTab` 是唯一来源 | 底部页签与 `runtime.currentTab` 双向同步 |
| `HostPlatform.copyToClipboard` | AWT 剪贴板 | `ClipboardManager`（Context 由 `MainActivity` 注入） |
| `decodeImage` | Skia | `BitmapFactory` |
| `chooseExportFile` | 系统保存面板 | 应用 `exports/` 目录 |
| `captureScreen / clickScreen / pressKey / typeText` | AWT Robot 真做 | 返回「手机端不支持…（系统沙箱限制）」，不抛异常 |
| `resizePointerIcon` | 左右箭头 | 默认图标（手机没有 hover） |
| `AppFonts` | classpath `resources/fonts` | `res/font` + `Font(resId)` |
| `PlatformMarkdownEditor` | 可选 JavaFX WebView | 只有 Compose 编辑器 |
| 通知 `Notifier` | osascript / PowerShell / notify-send | `NotificationManager` + channel（`installAndroidNotifications` 注入） |
| `Notifier.platformFactory` | 不设，回落 `SystemNotifier` | 壳在 `onCreate` 里设成安卓实现 |

**AI 工具按平台裁剪**：手机上 `take_screenshot / click / press_key / type_text` 不进工具清单，
`describe_screen` 与 `open_tab` 保留 —— 前者只读界面，后者只是切页，都不需要安卓权限；
截屏/点击这类能力不存在，留在清单里只会让模型空跑一轮。

## 移动与桌面共用的实现

- 应用装配走同一个 `AppRuntime.createForLaunch`，默认使用树计划。手机的「我的 → 学习计划」可选择旧计划，下次启动生效，原数据仍留在各自的库中。待办、计划、笔记、对话、分类规则和专注计时继续写各自已有的领域存储。移动端按运行时选择旧计划或树计划，树计划页的结构、投入统计和计时来自桌面共用的计划实现。
- ActivityWatch 原始事件、归因和专注有效区间使用同一个 `activity.db`。两端在同一驱动入口打开数据库，桌面加载 SQLite JDBC，Android 加载 SQLDroid。活动页的「开始专注」直接打开移动计时面板，暂停、继续、结束和取消由共同运行时处理。
- 移动端弹窗设计见[三种浮层与交互样片](design/mobile-overlays.md)，[Compose 参考代码](design/MobileOverlaySurface.kt) 仅作为设计资料。
- 移动壳从 `AppTheme` 读取与桌面同源的主题配色、主题包、分层与组件令牌，正文保留手机字号。卡片用发丝线；按钮使用共享实现，模块内切换的设计规范见[无轨道滑动胶囊](design/mobile-forest.md#无轨道滑动胶囊)，色片默认高 30dp，分段和按钮留出 48dp 触控区。底部导航沿用桌面线性图标，树计划在窄屏通过选择面板切换。
- 待办详情的「补记 / 修改」复用活动页的 `FocusRecordEditor`：保存后写进同一份 `focus_session`（`task:<id>`），并更新待办的 `spentMinutes`；活动页按天展示同一条记录。活动页的「＋ 补记」目标选择仍只列计划 / 主题 / 行动，不列待办。
- 跨设备同步默认处理笔记和计划文档。在「我的 → 多端同步」勾选「同步打卡」并保存后，卡片说明、历史和关联 ID 也将同步，远端明文存储。结构化计划、待办和活动记录仍写入本机数据库。

## 4. 构建 / 预览 / 验收

统一入口是仓库根目录的 `./build.sh`（macOS / Linux / WSL / Git Bash）：

```bash
./build.sh mobile                   # 出 debug APK
./build.sh mobile install           # 连上手机后 adb 安装
./build.sh mobile release           # release APK（使用 keystore.properties 中的发布密钥签名）
./build.sh mobile preview           # 电脑上开 390×844 窗口，能真的点
./build.sh mobile preview --seed    # 先灌演示数据（空界面看不出排版问题）
./build.sh mobile --shots           # 不出窗，渲染 9 页 × 手机/平板 PNG 到 build/preview
./build.sh mobile --check           # 只编译安卓侧，不打包
```

Windows 原生 PowerShell/cmd 没有 bash 时，直接用 Gradle wrapper：
`.\gradlew.bat :app:mobile:assembleDebug`（预览 `.\gradlew.bat :app:mobile-preview:run`，
release `.\gradlew.bat :app:mobile:assembleRelease`），或在 Git Bash / WSL 里跑 `./build.sh mobile`。

`build.sh` 自动找 JDK 17 和 Android SDK（`ANDROID_HOME` / `ANDROID_SDK_ROOT` → 仓库根 `local.properties` 的 `sdk.dir` → `~/Library/Android/sdk`），并导出 `ANDROID_HOME` 给 Gradle 和 adb；`mobile install` 连多台设备时用 `ANDROID_SERIAL=<序列号>` 指定。

### Android 发布签名

release 构建读取仓库根目录的 `keystore.properties`（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）；密钥文件与 `keystore.properties` 都已被 `.gitignore` 排除，只留在本机，**不要提交**。没有配置时 debug 构建照常可用，release 不会偷偷退回 debug 签名、也不会签名。

首次发版前生成一把长期使用的密钥（有效期 10000 天，RSA 4096，PKCS12）：

```bash
keytool -genkeypair -v -keystore app/mobile/trellis-release.jks -storetype PKCS12 \
  -alias trellis -keyalg RSA -keysize 4096 -validity 10000
```

然后在根目录写 `keystore.properties`：

```properties
storeFile=app/mobile/trellis-release.jks
storePassword=<生成时设置的口令>
keyAlias=trellis
keyPassword=<同上>
```

验证密钥：

```bash
keytool -list -v -keystore app/mobile/trellis-release.jks -alias trellis
```

升级安装必须使用**同一把密钥**且 `versionCode` 递增（由根目录 `VERSION` 自动派生）。请把 `.jks` 文件和口令备份到安全的地方；丢失后已安装用户只能卸载重装。用 `./build.sh mobile release` 构建后，可用 Android SDK 的 `apksigner verify --print-certs <apk>` 核对证书指纹。

预览器环境变量：`TRELLIS_SEED=1`、`TRELLIS_SHOT_DIR=…`、`TRELLIS_PREVIEW_HOME=…`（默认
`build/preview-home`，**不碰 `~/.trellis`**）、`TRELLIS_APPEARANCE=dark`。

**验收顺序（缺一不算完成）**

1. `./gradlew :app:mobile:assembleDebug` 通过；
2. `./gradlew :app:ui:jvmTest` 通过（612 用例 / 66 suites，含 `SharedSourceCompatibilityTest`）；
3. `./build.sh mobile --shots` 出浅色与深色两轮图（各 18 张），逐张看：
   折行、裁切、点击区 <48dp、空态没文案、暗色下有没有「深底深字」；
4. 涉及真实数据的改动，`--seed` 后开窗手点一遍；
5. 交付写明：改了什么、验证结果、还剩什么。

## 5. 铁律（会被测试或架构断言打回）

1. **共享源集不许出现桌面专属 API**。`SharedSourceCompatibilityTest` 扫
   `app/ui/src/jvmAndAndroidMain` 与各模块的 `jvmAndAndroidMain`：禁 `java.net.http`、`java.awt`、
   `javax.swing`、`javafx`、`javax.imageio`、`javax.script`、`java.beans`、`java.rmi`、
   `javax.naming`、`java.lang.management`、`com.sun.`，以及 `Files.readString(` / `Files.writeString(`。
   需要平台实现就放进 `jvmMain` / `androidMain` 的 actual。
2. **内核不认识领域**：`verifyKernelPurity` 扫 `kernel` 源码，出现业务词就红。
3. **时间只有一个来源**：业务时间走注入的时钟（`ctx.clock` / `TrellisClock` / `LearningPlanStore.open(clock, zone)`）；
   手机界面里连「刚刚/几分钟前」也传 `runtime.clock.nowMs()`，否则模拟时间下文案自相矛盾。
4. **UI 只交数据**：第三方插件不能注入 Compose，只能吐 `UiNode`。
5. **失败必须隔离**：插件调用用 `guard { }`，禁止 `runCatching` 包住。
6. **中文源码/文档只用 read / edit / write 改**，别用 PowerShell 回写（UTF-8 读成 ANSI，中文全变问号）。
7. **应用运行时别编译**：`:app:desktop:run` 的 classpath 是 `build/classes/` 目录。
8. **动手前先划文件范围**：第一句就写清「这轮只动这几个文件」。
9. **提交只 add 具体文件**：不要 `git add -A`。

## 6. 手机端特有的坑（这次踩到的）

1. **`Modifier.fillMaxSize().widthIn(max=…)` 不会限宽**：`fillMaxSize` 先把约束顶满，
   `widthIn` 失效。顺序必须是 `widthIn(max).fillMaxWidth().fillMaxHeight()`。
2. **`ImageComposeScene` 只跑一帧**：`LaunchedEffect` 里的「首屏相机适配」可能根本没执行，
   画布停在 zoom=1、pan=0（内容贴左上角）。要在 `onSizeChanged` 里算。
3. **画布字号必须 px→sp**：布局用 px 估算节点宽度，绘制若直接写 `12.sp`，density=2/3 的设备上
   变成 24/36px，同一个框只放得下两个字 —— 所有节点名都成了「拥…」。
4. **`Modifier.onPointerEvent` 只有桌面有**：滚轮缩放要自己开 `awaitPointerEventScope` 循环，
   否则安卓编译直接过不去。
5. **`java.net.http` / `javax.imageio` 在安卓不存在**：`BilibiliClient`、`ActivityWatchClient`、
   LLM 客户端、截图、图片解码全部要走平台出口；`HttpLlmClient` 的安卓版按新协议重写了一份
   （桌面端零改动，代价是 300 行重复）。
6. **`Files.readString/writeString` 是 API 34**：minSdk 26 上要用 `readAllBytes` / `write`。
7. **`internal` 跨模块不可见**：手机界面放在 `:app:ui` 的 `jvmAndAndroidMain` 里，和
   `KnowledgeGraphStore` / `StewardSettings` / `planRhythmReport` 同模块，才能直接用它们。
   这是对第一版 `:app:mobile-ui` 独立模块的一处有意调整（第一版只用到 `AppRuntime` 的公开方法，
   新版的大量新特性是 internal，硬拆要么加一层很宽的 facade，要么把内部状态全公开）。
8. **SQLite 驱动**：桌面 `sqlite-jdbc`、安卓 `sqldroid`（`jdbc:sqldroid:`），运行时按
   `java.vm.vendor` 判断；驱动必须 `Class.forName` 显式注册（安卓没有 `META-INF/services` 自动发现）。
9. **通知**：安卓要 channel + `POST_NOTIFICATIONS`（API 33+）；没授权时系统静默丢弃，
   不能让管家仪式失败。

## 7. 已知缺口

1. **知识网络的画布在手机上只是总览**：默认「结构」树才是主要形态；大图（数百概念）在
   canvas 上仍需缩放操作，且窄屏下标签会按 `zoom >= 0.75` 才显示。
2. **Markdown 编辑器**：手机保留阅读与编辑两态，编辑正文复用共享的 Compose Markdown 编辑器和概念标注，编辑时自动保存。移动端的系统文件导入与桌面仍有差异。
3. **活动采集**：安卓上仍要靠局域网里的 ActivityWatch（设置 → 活动数据源），没有本机采集
   —— 那要 `UsageStatsManager` + `PACKAGE_USAGE_STATS` 引导授权 + 前台服务，是另一个量级的工程。
4. **自动化只到 JVM 层**：`PhoneScreenContractTest`（入口清单）、`PhoneRenderSmokeTest`
   （离屏渲染）、`PluginArchiveTest`（插件包校验）、`PhoneThemeContrastTest`（配色对比度）
   都在 `:app:ui:jvmTest` / `:app:mobile-preview:test` 里。**没有** instrumentation / Espresso / Maestro，
   `PhoneApp` 的导航、页签状态、表单校验仍靠预览器手点。
5. **真机验收没做过**：`adb install`、通知权限（API 33+ `POST_NOTIFICATIONS`）、点通知跳指定页签、
   SAF 选 zip 装插件、暗色模式，目前都只在预览器里验过。
6. **iOS 没有 target**：`HostPlatform` 已经是 expect/actual，扩 iOS 时按同一处补。
7. **release 签名用本地密钥**：根目录 `keystore.properties` 指向
   `app/mobile/trellis-release.jks`（两者都被 `.gitignore` 排除，只留在本机）。
   生成与配置步骤见 §4「Android 发布签名」；没有配置时 release 不会回退 debug 签名。
8. **Android 侧协议/SQL 仍缺真机回归**：LLM 请求体、调研 POST、活动库 `INSERT OR IGNORE + UPDATE`
   沿用 minSdk 26 兼容的 SQLite 语法并在 SDK 35 上通过构建，尚需 Android 真机回归；
   `HttpLlmClient` 协议目前由 `:ai:jvmTest` 的共享 `LlmProtocolTest` 间接覆盖。
9. **无障碍只做了一部分**：`contentDescription` 共 12 处（ChatPage / MePage / PhoneKit / PlanPage），
   `TodayPage`、`KnowledgePage`、`KnowledgeGraphPage`、`PluginsPage` 还没标；TalkBack 实测、
   大字号下 48dp 控件会不会撑破，都没验。

## 8. 与第一版（`mobile-debug.apk`）的差异

保留：五页签、单列、48dp、纸底墨色、卡片/按钮/分段控件那套视觉与 `PhoneKit` 的组件名。

新增（对齐桌面最新版）：

- 知识：从「整页嵌桌面知识库」改为**手机原生**的笔记列表/阅读/编辑 + 知识网络（结构树 + 总览画布 + AI 建议 + 诊断）；
- 计划：计划节奏报告、AI 自动完成账本（撤销/屏蔽）、待安排集合、按天排期、每日投入设置；
- 对话：管家会话与建议卡、一轮的撤销、未读小圆点、执行清单；
- 今日：模拟时间徽章；
- 我的：管家设置、笔记联动通知、活动数据源、时间调试（模拟今天 / 触发晨晚总结）；
- 计时器：模式（倒计时/正计时）、暂停/继续、结束并记入；待办默认正计时，运行中的「+5 分」按钮已删。
- 插件：能力授权（缺权限时一键补）；
- 通知：安卓 `NotificationManager`（第一版没有）。
