# AGENTS.md — Trellis 工程地图（给大模型/新同学的入口）

> 这份文件只做一件事：**让你在 10 分钟内知道这个项目是什么、代码在哪、改一件事该动哪个文件。**
> 细节不在这一份里——每个主题都有对应文档，见文末索引。
> 最后更新：2026-11-08。若与代码冲突，以代码为准，并顺手把这份文件改对。

---

## 0. 一句话

**Trellis 是一个「插件化」的学习计划追踪桌面应用**：内核零业务概念，所有功能（任务、统计、界面卡片）都是插件；
三种插件轨道并存（内置 Kotlin / JSON 声明式 / JS 脚本）；一个 **AI 插件管理员**常驻对话页，替用户创建、修改、编排插件与界面。

- 真实运行形态：**桌面端（Compose Multiplatform, JVM）**，`:app:desktop`。
- Android 壳在 `:app:mobile`（共享运行时 + 手机界面，见 `docs/mobile.md`）；本机没有 Android SDK，日常仍以桌面开发为主，手机改动必须显式标注“未真机验证”。
- 移动端合规、跨平台热插拔的完整调研见 `docs/plugin-hotplug-path.md`。

---

## 1. 30 秒上手

仓库根目录只有一个统一入口 `./build.sh`（macOS / Linux / WSL / Git Bash；自动定位 JDK 17 和 Android SDK）：

```bash
./build.sh desktop --run           # 跑桌面应用
./build.sh desktop --check         # 只编译，验证环境
./build.sh desktop --test          # 全模块测试 + 架构断言 verifyKernelPurity
./build.sh gradle test             # 全模块测试（kernel / plan-core / dsl / script / ai / desktop）
./build.sh gradle :app:desktop:run # 等价直接调 gradlew
./build.sh mobile                  # 出 debug APK
./build.sh --help                  # 全部子命令
```

> 本机（Windows）JDK 17 在 `%USERPROFILE%\.jdks\jdk17`。`build.sh` 是 bash 脚本：Windows 原生 PowerShell/cmd
> 没有 bash 时先设 `JAVA_HOME` 再用 `.\gradlew.bat <task>`（如 `.\gradlew.bat :app:desktop:run`），
> 或进 Git Bash / WSL 跑 `./build.sh desktop --run`；双击 `.sh` 会交给编辑器打开，不是脚本坏了。

> **跑应用前先确认没有旧实例在跑**：`Get-Process java | Stop-Process -Force`。
> **应用开着的时候别编译**：`:app:desktop:run` 的 classpath 是 `build/classes/` 目录，编译会原地重写；
> 已启动的进程用到旧 lambda 时会抛 `NoClassDefFoundError`，窗口关不掉（详见 README 的「铁律」段）。

调试/演示用环境变量：

| 变量 | 作用 |
| --- | --- |
| `TRELLIS_HOME` | 数据根目录，默认 `~/.trellis`；做演示/截图时指到临时目录，别动真实数据 |
| `TRELLIS_TAB` | 启动落在哪一页：`tasks`（默认）/ `plan` / `knowledge`（也可写 `kb`）/ `chat` / `activity` / `plugins` / `diag` |
| `TRELLIS_LLM_KEY` / `TRELLIS_LLM_MODEL` / `TRELLIS_LLM_ENDPOINT` / `TRELLIS_LLM_THINKING` | 覆盖 LLM 配置（也可写 `~/.trellis/llm.json`）；`THINKING` 为 `true/false`，不设时 DeepSeek 地址默认开思考 |
| `TRELLIS_DEV` | `=1` 强制开启调试模式（演示脚本/截图/CI 用）。平时用设置页最底部「调试模式」开关（手机在「我的」页；落盘 `<home>/dev.json`）；打开后出现「时间调试」「清除数据」（见 `docs/time-conventions.md` §7） |
| `TRELLIS_TODAY` | `YYYY-MM-DD`，启动即把「应用内今天」拨到该日期（计划周滚动/结算/复盘按它走）；只在 `TRELLIS_HOME` 指向非默认目录时生效 |
| `TRELLIS_DEV_ALLOW_REAL_HOME` | 旧开关（`=1` 允许在默认数据目录玩模拟时间）；2026-11-09 起打开「调试模式」本身就允许主数据目录拨日期，不再需要它，只为旧脚本保留 |
| `TRELLIS_EDITOR` | 知识库正文用哪个编辑器：默认（2026-11-15 起）是 WebView + Tiptap（`MarkdownWebEditor.kt`）；`=compose` 切回 Compose 单文本（`MarkdownDocumentEditor.kt`，功能最全的退路，等 WebView 补齐后删） |
| `TRELLIS_DIST_DIR` | 打包输出目录覆盖（`createDistributable` 不覆盖正在运行的 `.app`） |

> 历史会话留下的 `.dev/` 临时脚本已于 2026-10-29 清理，仓库里没有 `.dev/` 目录；也别再从别处捡回这类脚本当入口。
>
> **多个会话可能同时在改这个仓库**：开工第一句先写清「这轮只动哪几个文件」再动手（见 §10）。靠分支解决不了这个问题——它隔离提交历史，不隔离磁盘上的文件。

---

## 2. 模块地图（模块 → 源码根 → 职责 → 入口文件）

| 模块 | 源码根 | 职责 | 先看这些文件 |
| --- | --- | --- | --- |
| `:kernel` | `kernel/src/commonMain/kotlin/dev/trellis/kernel/` | 插件内核：生命周期、扩展点、能力/审批、存储、规则、表达式、UI 节点词汇。**不认识任何业务概念** | `api/Kernel.kt`（单文件门面，59KB，先看类头注释）<br>`plugin/PluginManifest.kt`、`plugin/Plugin.kt`<br>`extension/ExtensionPoint.kt`、`extension/ExtensionRegistry.kt`、`extension/ServiceRegistry.kt`（`KernelPoints`）<br>`slot/Slot.kt`（9 个挂载点）、`slot/UiNode.kt`（界面词汇表）<br>`spi/PluginLoader.kt`、`spi/BuiltinLoader.kt` |
| `:sdk-domain` | `sdk-domain/src/commonMain/kotlin/dev/trellis/domain/` | 领域契约：`Plan`/`Task`/`PlanSummary`/`PlanService`/`TaskQuery` | `Model.kt`、`PlanService.kt`、`PlanPoints.kt` |
| `:features:plan-core` | `features/plan-core/src/commonMain/kotlin/dev/trellis/feature/plan/` | `PlanService` 的内置实现（required 插件 `core.plan`），数据存 `ctx.kv` | `PlanCorePlugin.kt`（manifest + 注册）<br>`KvPlanService.kt`（增删改查 / summary / 事件）<br>`PlanActions.kt`（给 AI 的 6 个动作）<br>`PlanSummaryDataProvider.kt`（`summary.*` 数据字段） |
| `:plugin-dsl` | `plugin-dsl/src/commonMain/kotlin/dev/trellis/dsl/` | 轨道 A：把目录里的 JSON（`manifest.json` + `main.dsl.json`）变成真插件 | `DslLoader.kt`、`DslSchema.kt`、`PluginFileSystem.kt` |
| `:plugin-script` | `plugin-script/src/main/kotlin/dev/trellis/script/` | 轨道 B：ES5 脚本插件（Rhino 沙箱），可带状态、按钮、输入框 | `ScriptLoader.kt`、`ScriptPlugin.kt`、`ScriptSandbox.kt`（`trellis.register` API）、`NodeBuilder.kt`（脚本对象 → `UiNode`） |
| `:ui-kernel` | `ui-kernel/src/commonMain/kotlin/dev/trellis/ui/` | Compose 渲染层：把插件贡献画成卡片/挂载点；**只渲染数据，不执行第三方 Compose** | `SlotArea.kt`（挂载点容器 + 12 栏布局 + 卡片外壳）<br>`DynamicSlotView.kt`（`UiNode` 全词汇渲染，36KB，改渲染先看它）<br>`CardStyle.kt` / `ExtraColors.kt` / `Fonts.kt`（宿主样式注入）<br>`ComposeSlot.kt`（内置插件的 Composable 贡献） |
| `:ai` | `ai/src/commonMain/kotlin/dev/trellis/ai/` | AI 层：提示词、工具循环、会话无关的纯逻辑（**唯一的 AI 入口是对话页的管理员**；不再有一次性生成管线；2026-11-07 删掉意图分类器，模型每轮拿全量工具自己决定聊还是干） | `manager/ManagerRouter.kt`（全量工具 + 一份静态前缀）、`manager/ManagerAgent.kt`（先流式聊天，发现工具调用再切工具循环）、`manager/ManagerPrompt.kt`（静态前缀 + `<task:work>` 通用工作流）<br>`steward/StewardPrompt.kt`（管家晨/夜仪式人格）、`steward/ProactivePrompt.kt`（自主检查轮的人格/边界：只读工具 + 只建议，2026-11-08）、`steward/MorningRearrangePrompt.kt`（早间重排轮：只读 read_plan + ask_choices，2026-11-09）<br>`PromptBuilder.kt`（创建插件用的系统提示词）<br>`tool/ToolAgent.kt`、`tool/AgentTool.kt`<br>`tool/DeepSeekMarkup.kt`（DSML 方言解析）<br>`PluginInstaller.kt`（安装器接口，`KernelPluginInstaller` 实现）<br>`LlmClient.kt`；JVM 实现 `ai/src/jvmMain/kotlin/dev/trellis/ai/HttpLlmClient.kt` |
| `:features:learning-process` | `features/learning-process/src/jvmMain/kotlin/dev/trellis/feature/learning/` | **学习计划后端**（事件溯源 + SQLite）：计划版本、承诺、occurrence、结算结转、复盘。契约在 `sdk-domain/.../plan/`，与任务型 `PlanService` 是两套，勿混用 | `SqliteLearningPlanService.kt`（命令外壳/撤销/幂等/事务）<br>`PlanCommands.kt`（命令，含拖拽重排的 `placeUnit`、空壳计划的 `createShell`、阶段/资源/放弃、`deletePlan`（已放弃计划的软删除；目标下无其它未删计划时级联软删目标，否则只解绑）；`plan_unit.kind` = study/practice/review；`moveOccurrence` 跨周会挂到目标周承诺；`materializeWeek` 不回填 `moved_from` 在别周的单元）<br>`PlanQueries.kt`（日/周/地图/复盘/待办视图；`stages()`、`unitProgress()`、`reviewableWeek`）<br>`PlanRhythm.kt`（结算 + 复盘 + JSONL 导出）<br>`PlanSchema.kt`（内嵌 DDL：goal/goal_milestone/plan_stage/unit_resource）、`PlanDatabase.kt`<br>`LearningPlanStore.kt`（对外唯一入口）<br>测试 `src/jvmTest/.../LearningPlanServiceTest.kt` |
| `:features:activity` | `features/activity/src/jvmAndAndroidMain/kotlin/dev/trellis/activity/` | 活动采集整理：AW 原始事件（窗口/AFK/浏览器标签页）入库 → 分层分类（大类-小类、颜色、正则优先级、可匹配 URL）→ 日汇总 → 任务归因（时间区间打 occurrence 标签，手动/AI 提议）。桌面端由导航第五项「活动」页承载（`TRELLIS_TAB=activity`） | `ActivityTaxonomy.kt`（分类树/规则/默认分类）、`ActivityAggregator.kt`（片段与汇总）、`ActivitySync.kt`、`ActivityStore.kt`、`ActivityTaxonomyStore.kt`、`ActivityAttribution.kt`（归因模型/优先级/区间运算）；页面 `app/ui/.../ActivityScreen.kt`；说明 `docs/activity.md` |
| `:features:exams` | `features/exams/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/exams/` | 练习题库（2026-11-07）：数据模型 `Exercise`/`ExerciseBank`、内置种子（`src/jvmMain/resources/exam-seed/exercises.jsonl`，505 题/5 学科）与外部题库文件加载；桌面端**没有常驻练习页**：学完一个单元后菜单由管家在会话里提议一道题，用户接受后才进会话页二级页 | `Exercise.kt`（题目/选项/题型/答案归一化）、`ExerciseBank.kt`（筛选、搜索、随机组卷、统计；`suggestFor` 按计划名/章节/标签匹配学科与课程，`recommendFor` 带作答历史——上次做错优先、没做过次之）、`ExerciseAttempt.kt`（作答记录：`ExerciseAttempt` + `ExerciseAttemptStore` 落 `<home>/exams/attempts.jsonl`；`summarizeMastery`/`masteryOf` 现算学科正确率）、`ExamSeed.kt`（种子加载）、`ExerciseFileStore.kt`（外部 JSONL 合并加载）；二级页 `app/ui/.../PracticeScreen.kt`；抓取/OCR/种子管线见 `tools/exams/README.md` |
| `:app:desktop` | `app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/`（2026-11-05 KMP 拆分：界面源码在 `:app:ui`，本模块只剩桌面打包壳） | 桌面应用：装配内核、界面、AI 工具、本地存储、会话 | `Main.kt`（窗口/主题/快捷键）<br>`AppRuntime.kt`（73KB，**装配与状态中心**；含自动完成账本状态与 `autoCompletePlanNodes`/`undoAutoCompletion`/`openKnowledgeReveal`）<br>`AppScreen.kt`（外壳与六页容器；对话/知识库/计划是 flush 页=列表贴导航栏+正文贴右边界，其余页 1120dp 居中）<br>`ChatScreen.kt`（会话页 UI：对话列 760dp 居中、用户气泡 62% 宽、主动消息与普通回合同一渲染、管家建议卡渐变+框内滚动；决策选项卡 `AskCard`（`ask_choices` 的问题 + 编号选项，排在结论之后、属于这一轮回复；不落盘，答完即消失；输入框上方只留一行未答提醒））、`ChatStore.kt`（会话落盘）、`ListSidebar.kt`（对话/知识库/计划共用列表侧栏：贴边、可拖宽 220–360dp、行样式统一）<br>`PluginTools.kt`（AI 插件工具）、`LayoutTools.kt`（布局工具）、`UiStyleTools.kt`（样式/主题工具）、`ScreenTools.kt`（截图/点击/打字）<br>`ThemePacks.kt`（主题校验与应用）、`Palette.kt`（参数化配色）、`LayoutStore.kt`、`UiPrefs.kt`、`StudyPrefs.kt`（`study.json`：每天预计投入、加时偏好）、`SettingsScreen.kt`（设置页）<br>`PlanUiPlugin.kt`（**任务页自身也是插件**）<br>`PlanScreen.kt`（计划页：页头/周刻度/每周像素拼图/每天折叠/资源展开/周总结/放弃入口/拖拽重排接线；2026-11-08 晚改成 flush 页——左栏贴导航栏、可拖宽，正文列自己限宽 1120dp 居中；左栏有「已完成」分组放完成态计划，用户仍可打开/操作）、`PlanPageParts.kt`（计划页零件：周刻度条 `PlanWeekTicker`、日折叠 `PlanDayAccordion` + 像素进度、右侧阶段进度栏 `PlanStageRail`（顶部阶段条已删，避免与右栏重复）、节点资源 `PlanResourceList`）、`PlanPixelPacking.kt`（周像素拼图纯布局：9dp 单元、最多三行、1/2/3 格任务、三格可选 L/竖/横；按顺序找最小宽度的连通解）、`PlanWeeklyPixel.kt`（周像素条数据映射 + 联合轮廓圆角渲染：同一任务内部无缝，L 的凸角与凹角统一 2dp 圆角；计划页优先两行、无解回退紧凑三行）、`PlanRearrange.kt`（拖拽控制器 + 重排侧栏 + ghost）、`PlanRearranger.kt`（早间重排纯算法 `buildRearrangePlan`：逾期/欠账排最前、今天原有整块后移、装不下顺延下周）、`PlanDocPage.kt`（知识库里的只读「计划文档」区：计划/总览/各周，不可编辑）、`PlanSessionStore.kt`（`<home>/plans/sessions.json`：计划 ↔ 周计划会话的绑定）、`WeeklyPlan.kt`（`shouldRunWeeklyPlan`：周日 18:00 后 / 周一、同一周只跑一次）、`PlanLink.kt`（笔记 ↔ 计划联动：本周未完成节点候选、联动提示词、判定解析与语义校验（模型按语义判断，证据不要求逐字））、`AutoCompletionStore.kt`（`<home>/plans/auto-completions.json` 账本：自动完成记录 + 撤销 + 屏蔽名单，`.bak`/`.bad-*` 容错）、`StewardRuntime.kt`（管家：晨/夜仪式编排 + 合并规则 + 记忆写入 + 通知 + forceRun() 调试触发）、`StewardStore.kt`（`<home>/steward/`：settings/checkpoints/memory/digests + 旧 plan-check 迁移）、`StewardProposal.kt`（模板化建议 + 采纳用变更模型）、`AutonomyTrigger.kt`（自主检查触发判定：完成动作前后阶段快照对比 → `StageDone`/`PlanDone`，单节点不触发；`isPlanComplete(stages, poolEmpty, unitProgress)` 是「完成态」的唯一定义（有阶段看阶段 done/total，无阶段看所有单元完成度）——不改 status、不自动 `endPlan`）、`AutonomyTools.kt`（自主轮只读工具集：`read_learning_overview`/`read_knowledge_overview`/`search_web`/`search_exercises`/`recommend_exercises`/`propose_practice`/`rest`）、`Notifier.kt`（跨平台桌面通知：osascript / PowerShell Toast / notify-send，失败静默）、`MemoryTools.kt`（跨会话记忆工具：`remember_memory` / `recall_memory` + `<how_to_remember>` 提示词块；目标/偏好跨会话注入）<br>`PlanDocTools.kt`（计划文档 AI 工具：`read_plan_doc` / `write_plan_doc` / `sync_plan_week`）、`PracticeScreen.kt`（会话页二级练习页：只显示刚接受的那一道题；客观题揭示即判分、知识点题答完自评「记住了/没记住」；卡下显示该科掌握度）、`PracticeProposal.kt`（练习提议模型 + `PracticeProposalState`）<br>`GoalScreen.kt`（目标/项目二级页：进行中/已归档、验收、里程碑勾选、关联计划跳转、新建目标/加里程碑对话框）、`GoalTools.kt`（目标/项目 AI 工具：`list_goals`/`create_goal`/`add_milestone`/`complete_milestone`/`link_plan_to_goal`/`archive_goal`，写操作要 confirmed）<br>`PlanTools.kt`（AI 建计划工具：`create_learning_plan`）、`ResearchTools.kt`（AI 调研工具 `research_plan`：先走 DeepSeek 官方 Search/Fetch（`WebResearch.kt`）抓资料 → LLM 出**阶段表** → 建空壳计划 + 大纲文档 + 目标/里程碑 + 每日时长建议；**建完默认就把本周排到天**（2026-11-09 起 `scheduleFirstWeek` 默认 true，显式 false 才留空壳；至少一周内容），`dailyMinutes` 显式传了才写进节奏（不传只给建议值、建议值不写进节奏），回执只报事实。搜索失败只降级成「没有资料」，不会挡住建计划）、`PlanWeekTools.kt`（`plan_week`：读大纲与上周完成 → 排某一周 → `appendUnits`+`placeUnit` 铺到天 → 写周文档；**不限于本周**——`week` 可指任意 ISO 周、`weeks=1..6` 连排几周、`planId` 指定计划，默认排计划页当前选中的那份（`selectedPlanId = { planFocusId }`，不再取最早创建的 activePlanId）；已排过的周默认直接拒绝，模型传 `replan=true` 才重排）、`PlanPanel.kt`（右侧常驻执行清单）、`PlanCategoryStore.kt`（计划分类）<br>`WorkflowTools.kt`（`set_plan`/`step_done`/`ask_choices`）<br>`BilibiliClient.kt`/`BilibiliTools.kt`（B 站课程检索与分集）、`TaskTools.kt`（`add_tasks`）<br>`PluginUsageStore.kt`（插件页「上次用」）、`FileAuditLedger.kt`（`audit.log` 生命周期审计）<br>`MarkdownText.kt`（对话/知识库共用的 Markdown 渲染：分块解析、概念分两档（`[[…]]` 标注才加下划线，普通出现只染色）、`[[概念]]`/`[[原文 => 概念名]]` 显式语法、AI 内容绿引号、公式块、标题字号阶梯、中文伪粗体（同色阴影）、行内代码圆角芯片（自绘 RoundRect，反引号不跨行）、链接可只显示 label；代码块/引用在编辑器里整块渲染，围栏与前缀只在光标进块时露出）<br>`KnowledgeScreen.kt`（知识库页：笔记/概念双 tab、抽取/点亮/搜索；AI 整理和保存已脱钩：只有点页头「AI 整理」才调模型（2026-11-16），保存始终自动；**笔记页没有预览态**，编辑预览一体化，页头只剩目录/导出/菜单；正文普通出现只给「本文概念」染色，概念库里其它概念不染色；新概念过准入：至少 2 字、纯 ASCII 至少 3 字母、纯符号/单字母/两字母缩写不收；整理完顺带判断能否自动完成本周计划节点，见 PlanLink.kt）、`KnowledgeStore.kt`（`<home>/knowledge/notes/<id>.md` 读写 + 概念索引/详情/搜索，每次从文件现算；详情分「标注过的笔记」和「其他提到」两组，搜索里标注过命中概念的笔记排最前）、`KnowledgeNote.kt`（frontmatter 解析/格式化、概念名规范、`{{…}}`/`:::ai`/`。。。` 槽位的纯函数、`[[原文 => 概念名]]` 标注的解析/解析成规范名/同步归属、`synchronizeConceptMembership` 把标注重算成 `concepts:` 缓存并维护 `removed-concepts:` 墓碑、`markConceptAnnotations` 把 AI 候选按 mention 包成标注、`isAcceptableConceptName`/`conceptIdentityKey` 做概念准入与「忽略空白/大小写」的身份键、`highlightNamesForNote` 决定正文只高亮本文概念及其别名、`bodyForAiComparison` 判断正文有没有真变——忽略概念标记/AI 补全/`:::ai` 块、`normalizeSyntaxSymbols` 把语法位置的全角符号归一半角（2026-11-16：中英文输入法一致；围栏代码/`:::ai` 块/行内代码不动））、`ConceptMatch.kt`（概念词边界匹配）、`KnowledgePanels.kt`（笔记/概念/详情/搜索面板；本篇概念含「已删除」折叠区，可恢复）、`ConceptMetaStore.kt`（`<home>/knowledge/concepts.json` 定义 + 别名：别名参与匹配/高亮/检索，AI 只合并不覆盖；读写按身份键合并空白变体、跳过不达标名字）、`KnowledgeExtraction.kt`（抽取提示词 + JSON 解析；输出 `name/mention/aliases/definition`，mention 必须逐字出现在正文、找不到就丢弃，数量不设上限；长笔记按标题结构切段（2026-11-19）：表格行不送模型；整节放得下就整节、太大退到下一级标题、再按行切；超过 8 段转「段落模式」（每个自然段一次调用、重放完整标题链、宿主盖 sectionPath 保证跨段前缀一致，最多 1000 段），逐段调用后合并（`mergeExtractionResults`），分段时还会把各段候选放在一起统一分析一遍（`buildConceptConsolidationMessages`/`applyConsolidatedCandidates`，只整理不新增、mention 用原文原词）；提示词带准入门槛——不抽标题行/章节名、单字母或两字母缩写、纯符号、泛词，别名也不收「集合/段」这类通用词）、`MarkdownExport.kt`（导出当前笔记为独立 Markdown：文件名清理 + 系统保存面板 + UTF-8 落盘）、`MarkdownImport.kt`（导入外部 Markdown：认 `.md/.markdown/.txt`、标题去重加「 (2)」、走 `HostPlatform.chooseImportFiles()` 系统多选面板）、`MarkdownEditor.kt`（编辑器入口 + 菜单浮层/焦点 helper；没有 preview 参数）、`MarkdownDocumentEditor.kt`（整篇单字段编辑器：一个 `BasicTextField` + `VisualTransformation` 投影，光标/选区/跨行拖选/全选都交给平台；Enter 分段、Shift+Enter 软换行、列表自动续号、点正文末尾下方另起一段；左侧 34dp gutter 画光标段落的标记（¶/H1–H6/•/☰/▍/{ }/▦/∑/AI）；`{{…}}` 折叠花括号并画左上/右下绿引号；代码块整块圆角卡片 + 右上角语言标签 + `MarkdownCodeHighlight.kt` 的语法高亮（GitHub 固定配色）；斜杠菜单、`[[` 概念补全菜单与快捷键；失焦经 `onEditingFinished` 通知页面。笔记页只有这一个编辑面，不再有预览态）、`MarkdownDocumentEdit.kt`（编辑投影纯逻辑：`scanDocumentLines` 扫行、`projectDocument(body, selection, conceptNames)` 出可见文本/样式/`OffsetMapping`（标注里的 `=> 概念名` 只在编辑时露出）、`groupDocumentParagraphs`/`paragraphMarker` 段落分组与 gutter 标记、`aiInlineSpans` 折叠 `{{…}}` 并插入左上/右下引号、`breakParagraphAt`/`splitListLineAt` 回车语义、`newParagraphAtEnd` 末尾另起段、`conceptCompletionAt`/`applyConceptCompletion` 的 `[[` 补全含 `=>` 映射项、`codeBlocks`/`quoteBlocks`（整块渲染用：光标块外时连围栏/前缀一起折叠）、`codeHighlights`（可见坐标的语法着色区间）、围栏 info string 与语言识别）、`MarkdownCodeHighlight.kt`（代码块语法高亮：按围栏语言逐行轻量分词，token 分 keyword/string/comment/number/meta，支持跨行注释与三引号，GitHub 固定配色深浅两套，认不出就不着色）、`MarkdownEdit.kt`（文本变换的纯函数）、`MarkdownCommands.kt`（斜杠命令表 + 快捷键表 + 平台化按键/菜单清单）、`MarkdownOutline.kt`（标题树/折叠/拖宽）<br>`MarkdownWebEditor.kt`（**实验**：WebView + Tiptap 编辑器，`TRELLIS_EDITOR=webview` 才启用。段间距靠 CSS `margin`；字体对齐 Compose `bodyLarge`（`-apple-system` 16px/1.5），主题用 CSS 变量 + `window.setTheme`；`[[` 补全走 `window.setConcepts`（点选或 Enter/Tab 键盘认领插入 concept mark）、`/` 斜杠菜单；gutter 用 ProseMirror **node decoration** 给光标块挂 `gutter-current` + `data-marker`、CSS `::before` 画到左边距；失焦靠 AWT 全局鼠标监听；页面级快捷键 `Cmd/Ctrl+S/N//` 由 JS capture keydown → 桥 `onShortcut` 转给 Compose（JavaFX WebView 的 Cmd 组合键 `event.key` 为空串，要 `keyCode` 兜底）；AI 定位跳转用 `reveal`/`revealToken` → `window.revealRange(start,end)`；页面资源在 `app/ui/src/jvmMain/resources/editor/`，JavaFX 依赖在 `app/ui/build.gradle.kts`，按 os/arch 选 classifier） |
| `:user` | `user/src/commonMain/kotlin/dev/trellis/user/` | 账号系统：用户/密码哈希（PBKDF2）/会话 token/本地账号缓存/账号 HTTP 客户端 | `UserModel.kt`、`PasswordHasher.kt`、`UserStore.kt`、`AccountStore.kt`、`HttpUserClient.kt`；说明 `docs/user-system.md` |
| `:sync` | `sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/` | 多端同步内核：HLC、head/blob 协议、传输抽象（本地文件夹 / HTTP）、本地 baseline/冲突账本、文件域与同步引擎 | `SyncEngine.kt`（pull/merge/push）、`Hlc.kt`、`FolderTransport.kt`、`HttpSyncTransport.kt`、`SyncStore.kt`、`FileTreeDomain.kt`、`TrellisSyncService.kt`；方案见 `docs/multi-device-sync.md` |
| `:sync-server` | `sync-server/src/main/kotlin/dev/trellis/sync/server/` | 同步服务端（JVM，JDK HttpServer）：对象 API + 账号 API（注册/登录/me/logout），对象按账号写到 `users/<userId>/` | `Main.kt`；账号见 `docs/user-system.md`；部署见 `docs/multi-device-sync.md` §12.5 |
| `:demo` | `demo/src/main/kotlin/dev/trellis/demo/Main.kt` | 控制台演示（无界面，跑 `.\gradlew.bat :demo:run`） | `Main.kt` |

其它目录：

| 路径 | 是什么 |
| --- | --- |
| `docs/` | 设计与调研文档（入口见 `docs/README.md`） |
| `examples/plugins/` | 三个可直接丢进 `plugins/` 的示例插件（bento 主题 / 看板 / 复杂看板） |
| `trellis-review/`（工作区根，不在仓库里） | 外部 UI 评审稿与交互稿（`修改建议.md`、`配色指导.md`、`会话设计.md`、`*.html`） |
| `.dev/` | 历史临时脚本，忽略 |

---

## 3. 按问题找文件（直接查这张表）

| 我想改… | 去这里 |
| --- | --- |
| 插件清单字段、依赖、能力声明 | `kernel/src/commonMain/kotlin/dev/trellis/kernel/plugin/PluginManifest.kt` |
| 插件启动/停止/启用/停用/卸载 | `kernel/.../api/Kernel.kt`（`PluginController` + `Kernel.install/disable/enable/remove`） |
| 插件加载器注册（新增一种插件轨道） | `kernel/.../spi/PluginLoader.kt`；装配处 `app/desktop/.../AppRuntime.kt` 的 `create()`（`BuiltinLoader`/`DslLoader`/`ScriptLoader`） |
| 扩展点、贡献、排序、UI 挂载点 | `kernel/.../extension/ExtensionPoint.kt`、`ExtensionRegistry.kt`；挂载点清单 `kernel/.../slot/Slot.kt` |
| 跨插件服务（`ctx.services`） | `kernel/.../extension/ServiceRegistry.kt`（`KernelPoints.Service`）；示例实现 `features/plan-core/.../PlanCorePlugin.kt` |
| 数据提供者（`{{ summary.x }}` 能引用哪些字段） | `kernel/.../extension/DataProvider.kt`；实例 `features/plan-core/.../PlanSummaryDataProvider.kt` |
| 规则/事件/动作（声明式插件的行为） | `kernel/.../rule/Rule.kt`、`kernel/.../event/KernelEvent.kt`、`kernel/.../action/KernelAction.kt` |
| 表达式（`==`/`>`/条件、字符串函数） | `kernel/.../expr/Expression.kt`、`ExpressionParser.kt` |
| UI 节点词汇表（能画什么） | `kernel/.../slot/UiNode.kt`（`Text`/`Grid`/`Stat`/`Table`/`Bars`/`Sparkline`/`Ring`/`Heat`/`Stepper`/`DotMatrix`/`Icon`/`Image`…） |
| UI 节点怎么渲染、样式怎么定 | `ui-kernel/.../DynamicSlotView.kt` |
| 卡片外壳（边框/填充/硬阴影/圆角） | `ui-kernel/.../SlotArea.kt` + `ui-kernel/.../CardStyle.kt`；全局默认来自 `app/desktop/.../AppTheme.kt` |
| 12 栏布局、跨列、按行排列 | `app/desktop/.../LayoutStore.kt`（`layout.json` 读写）+ `ui-kernel/.../SlotArea.kt`（`SlotCell`/weight）+ `AppRuntime.arrangeCards` |
| 界面偏好（配色/密度/导航/字号/卡片） | `app/desktop/.../UiPrefs.kt`（`ui.json`）+ `AppTheme.kt` |
| 主题包（插件贡献一套配色） | `kernel/.../theme/ThemeContribution.kt` + `app/desktop/.../ThemePacks.kt`（校验/派生）+ `ScriptSandbox` 的 `trellis.theme{...}` |
| 参数化配色算法（WCAG 对比度保证） | `app/desktop/.../Palette.kt` |
| 插件资产（图片/图标路径校验） | `app/desktop/.../PluginAssets.kt` + `ui-kernel/.../DynamicSlotView.kt` 的 `LocalPluginImage` |
| AI 的「人设 + 守则」系统提示词 | `ai/.../manager/ManagerPrompt.kt`（`buildBase` / `stateBlock` / `taskModule`） |
| 创建插件用的详细提示词（JSON/DSL/脚本格式） | `ai/.../PromptBuilder.kt` |
| 模型怎么决定这一轮聊还是动手（原关键词意图分类器已删） | `ai/.../manager/ManagerPrompt.kt`（静态前缀里的 `<task:work>` 工作流）、`ai/.../manager/ManagerAgent.kt`（流式优先、按工具调用切循环）；**不要再加关键词分类**，判断权归模型 |
| 工具循环（多步、重复检测、无步数上限） | `ai/.../tool/ToolAgent.kt` |
| 给 AI 的工具：装/读/停/删插件 | `app/desktop/.../PluginTools.kt` |
| 给 AI 的工具：排版/看卡片 | `app/desktop/.../LayoutTools.kt` |
| 给 AI 的工具：颜色/密度/主题/单卡样式 | `app/desktop/.../UiStyleTools.kt` |
| 给 AI 的工具：截图/描述界面/点击/打字/按键 | `app/desktop/.../ScreenTools.kt` |
| 网络调研（DeepSeek 官方 Search/Fetch，用于 `research_plan`） | `app/ui/.../WebResearch.kt` + `DeepSeekWebResearch.kt`（共享实现 `ResearchGateway`：`/v1/tools/search` 搜 3 组 query、`/v1/tools/fetch` 读前 2 篇正文；桌面走 `java.net.http`、Android 走 `HttpURLConnection`，都经 `:net` 的 `httpPostJson`；失败降级为空；`AppRuntime.sendChat` 用 `llm.json` 的 key 构造，测试用假网关） |
| 给 AI 的工具：搜 B 站学习资源、拿分集目录、把分集建成待办 | `app/desktop/.../BilibiliTools.kt`；HTTP/WBI 签名在 `BilibiliClient.kt`（只读元数据，不下载不播放） |
| 模型 API 的「一键导入」（设置页一行 + 对话框） | `app/desktop/.../LlmImportDialog.kt`；解析与落盘 `ai/.../LlmImport.kt`、`ai/.../LlmConfigLoader.kt`（`save`/`fromFile`/`source`）；配置在 `<home>/llm.json`，**导入后立即生效**（客户端每次发消息按配置新建） |
| 给 AI 的工具：读/维护学习计划（排下周、勾节点、顺延、复盘） | `app/desktop/.../PlanAdminTools.kt`（6 只，写操作要 confirmed）；系统周节奏在 `features/learning-process/.../PlanAdvance.kt` |
| 给 AI 的工具：目标/项目（建目标、里程碑、把计划挂到目标、归档） | `app/ui/.../GoalTools.kt`（6 只；写操作要 confirmed）；目标页 `GoalScreen.kt` |
| 给 AI 的工具：自己查错（计划库/活动库为什么打不开、缺哪个 JDK 模块、最近日志） | `app/desktop/.../DiagnosticsTools.kt`（`get_diagnostics`，只读）；错误细节由 `AppRuntime.planDbError` 提供 |
| 打包产物缺 JDK 模块（计划库打不开 `java/sql/DriverManager`、聊天报 `java/net/http/HttpClient`、段落式编辑器白屏且整页点不动报 `NoClassDefFoundError: jdk/swing/interop/SwingInterOpUtils`） | `app/desktop/build.gradle.kts` 的 `nativeDistributions.modules(...)`：`java.sql`、`java.net.http`、`jdk.unsupported.desktop`、`jdk.unsupported`、`jdk.jsobject`、`jdk.xml.dom` 必须手写（JavaFX 用反射/JNI 调 `jdk.swing.interop`、`sun.misc.Unsafe`、`netscape.javascript.JSObject`，jlink 推断不出；缺了分别表现为白板+整页点不动 / 白板 / `executeScript` SIGSEGV）；验证 `Trellis.app/.../runtime/.../release` 的 `MODULES=`；不覆盖运行中 bundle 可加 `TRELLIS_DIST_DIR=…`；`MarkdownWebRuntime` 启动前会探这个模块、缺了就回退 Compose（`MarkdownWebRuntimeModuleTest` 钉住配置） |
| 会话记录读写 | `app/desktop/.../ChatStore.kt`（`<home>/chat/<id>.json`） |
| 会话页 UI（气泡/过程折叠/三动作/输入条/列宽收窄居中） | `app/desktop/.../ChatScreen.kt`；`blocksOf` 把主动消息也归成回合（`Round.user` 可空），渲染与普通会话一致；过程行「它说完了」已删；**过程区 2026-11-08 改版**：不再有「过程」那一行——回合头整行就是折叠把手（状态字后面紧跟 ▴/▾ 折角、有过程时鼠标变手型，**默认折叠**、不带计数：运行中也不自动铺开，点折角才展开并保持到再点），展开后每条过程只占一行——思考写「思考」（流式生成中「思考中」）、工具只写工具名、判断/结果只有标签，**不做预览摘要**；点开某一行才给正文/参数/结果，直接排在同一块里（不套内层滚动框）；宿主纠正模型的返工（输出格式不对被要求重说、想调不存在的工具）不进过程列表，只在工具详情的「宿主提示」里；整块限高 `processPanelMaxHeight(视口)`（55%，钳 220–560dp）内滚；同一时刻整个对话只展开一条（`openStepId` 提到 `ChatConversation`）；运行中/失败不再强制展开（失败原因交给失败块）。「思考」行来自模型的 reasoning_content（DeepSeek 流式 delta，没有就不显示）——工具循环每轮一次、聊天流结束后补一行；模型要用户拍板时调 `ask_choices`（必带 question），问题和编号选项作为这一轮回复排在结论之后（不替模型自动弹；只活一轮、不落盘，输入框上方只留一行「还有一问没答」的跳转提醒）。**「待办还是计划」不再问用户**：AGENT 自行判断——一次性任务 → `add_tasks`，长期/按周推进 → `create_learning_plan`；计划来源不限 B 站（B 站用 `bvid` 全量导入 / 用户大纲手写 / 先 `write_plan_doc` 写计划文档再 `sync_plan_week` 排周） |
| 会话消息 Markdown 解析与渲染 | `app/desktop/.../MarkdownText.kt` |
| 知识网络（知识库的「网络」tab：分类树 + 聚焦浮窗、概念归属、分类 CRUD；v1.3 起**概念 tab 已并入网络**，概念浏览/详情都走网络） | `app/desktop/.../KnowledgeGraphScreen.kt`（视图：现算图→布局→画布、相机 fit、布局缓存、分类写回、定位回调；`pendingCenterKey` 把概念跳转/根节点点击居中）→ `KnowledgeGraphBuild.kt`（笔记 + `concepts.json` + 两个 graph json → `KnowledgeGraph`，含派生关系边/诊断/统计）→ `KnowledgeGraphLayout.kt`（森林式 tidy tree：根分类各一棵树、未分类最后；折叠/确定性/warm 只复用 rootOrder）→ `KnowledgeGraphCanvas.kt`（宿主 Canvas：分类=空心虚节点、概念=实节点、只画父子连线；点击动效/缩放平移；分类节点可拖动到任意节点上建立父子链接——拖空白仍是平移；只读不回写，拖出来的归属写进 graph.user.json）→ `KnowledgeGraphPopover.kt`（聚焦小浮窗：所属路径/定义/来源可定位/直接关联/移动到分类；分类可改名/新建子分类/新建上级分类/移动到分类/删除）→ `KnowledgeGraphPanels.kt`（网络视图左栏与笔记页同一套 `ListSidebar` 骨架：标题+概念数、可收起 36dp、`ChromeTextField` 搜索、「笔记 / 网络」两个 tab 在左栏内；下方「显示未分类」开关 + 一行统计 + AI 按钮 / 「查看 AI 建议」/「一键采纳」+ 分类树根节点列表（点击定位该树）；无右栏；AI 建议面板浮在画布右侧；页头是右对齐 `EditorChip` 工具条）；DTO/几何/哈希在 `KnowledgeGraphModel.kt`，`graph.user.json`/`graph.cache.json` 读写与 `.bak`/`.bad-*` 在 `KnowledgeGraphStore.kt`，分类 CRUD/校验修复/墓碑是 `KnowledgeGraphTaxonomy.kt` 的纯函数，页内状态在 `KnowledgeGraphViewState.kt`；**G1 AI 建议**在 `KnowledgeGraphAi.kt`（`organizeNote` 便车写 `noteSuggestions`、全图分批 `runGlobalCategorySuggestions`、确认/忽略/反向/一键采纳、墓碑与缓存清理；只生成建议，确认后才写 user.json），提示词在 `KnowledgeExtraction.kt` 的 categories/relations 段（笔记页点「AI 整理」会把标题结构一起送进提示词，AI 可用大标题给父分类拟名，见设计 §1.7/附录 E.6）；只改 `KnowledgeScreen.kt`（两 tab 分支 + 概念跳网络 + 定位 + 整理后写缓存）与 `KnowledgeStore.kt`（暴露 `home`）；设计见 `docs/knowledge-graph-design.md`（v1.2/v1.3 已落地；G1 AI 归类/关系建议已接，见附录 E.4/E.8；分类深度不预制、交给 AI 决定，纯逻辑只有 32 层安全上限）；测试 `KnowledgeGraph{Store,Taxonomy,Build,Layout,Ai}Test` + 两个离屏渲染测试 |
| 知识库页 / Markdown 编辑器 / 概念抽取与点亮 / AI 补全空位（笔记列表、编辑/预览、自动保存、概念详情追溯、搜索、行尾 `。。。` 即槽位、编辑器里「AI 补全」只补光标行、`{{…}}` 绿引号） | `app/desktop/.../KnowledgeScreen.kt`（页面 + 点页头「AI 整理」才抽取/补全（保存已脱钩，不再在焦点离开时触发）；单槽补全 `fillSingleSlot`（上下文=本段+前后各 2 段+直系标题链，空标签退回全文）；左栏与对话页共用 `ListSidebar.kt`）→ `KnowledgePanels.kt`（面板）→ `MarkdownEditor.kt`（编辑器入口 / 页头「目录」「导出」「菜单」/ 菜单浮层与焦点 helper；**没有编辑·预览切换**）→ `MarkdownDocumentEditor.kt`（整篇单字段编辑器：一个 `BasicTextField` + VisualTransformation；光标处行内标记展开、其它位置显示样式；Enter 分段 / Shift+Enter 软换行 / 列表续号；斜杠菜单、`[[` 补全、快捷键、失焦回调；输入 `。。。` 后光标下一行浮出补全小浮窗「AI 补全 Tab」（`aiFillPromptLine` + `aiFillSuggestionText`，点它或按 Tab 接受，优先级高于斜杠/概念补全；不再有输入框下方的提示条）；代码/表格/公式/AI 块只显示样式化源码，笔记页不设预览态）→ `MarkdownDocumentEdit.kt`（扫描行 + 投影 + 光标映射的纯函数；`breakParagraphAt`/`splitListLineAt`）→ `MarkdownEdit.kt`（纯函数编辑操作）→（实验）`MarkdownWebEditor.kt`（`TRELLIS_EDITOR=webview` 时改用 WebView+Tiptap：CSS margin 段间距、JS 桥回推正文、gutter node decoration、页面级快捷键 `Cmd+S/N//` 与 `reveal` 定位都走 JS 桥）→ `MarkdownText.kt`（渲染：`[[…]]` 标注才加下划线、普通出现的本文概念只染色；AI 内容绿色大引号 + 公式块 + 标题字号阶梯 + 中文伪粗体（阴影跟随文字色）+ 行内代码圆角芯片；链接只显示 label，光标进入才展开地址）；格式入口不在界面上摆按钮：`MarkdownCommands.kt` 是斜杠命令与快捷键的唯一清单，目录树在 `MarkdownOutline.kt`；笔记读写在 `KnowledgeStore.kt`（含 `conceptIndex/conceptDetail/search`），frontmatter 格式与 `。。。`/`{{…}}`/`:::ai`/`[[…]]` 标注纯函数在 `KnowledgeNote.kt`（标注是「本文概念」的唯一来源，frontmatter 的 `concepts` 只是派生缓存、删掉的进 `removed-concepts` 墓碑），概念匹配在 `ConceptMatch.kt`；概念定义与别名在 `ConceptMetaStore.kt`（`<home>/knowledge/concepts.json`）、抽取/补全提示词与解析在 `KnowledgeExtraction.kt`；`[[` 自动补全（名字/别名 + `=>` 映射项）在 `MarkdownDocumentEdit.kt`/`MarkdownDocumentEditor.kt`；数据在 `<home>/knowledge/notes/<id>.md`；导出入口在页头「导出」chip（`MarkdownExport.kt` + `KnowledgeNote.exportNoteMarkdown`）；导入入口在左栏「导入…」chip（`MarkdownImport.kt` + `KnowledgeStore.importNotes`，系统多选面板，手机端暂不支持）；约定见 `docs/knowledge-base-draft.md` §11（AI 标记）/ §12（编辑器交互） |
| 任务数据模型与查询 | `sdk-domain/.../Model.kt`、`PlanService.kt`；实现 `features/plan-core/.../KvPlanService.kt` |
| 学习计划后端（版本/承诺/occurrence/结算/复盘/阶段/资源/放弃） | `sdk-domain/.../plan/Contract.kt` → `features/learning-process/.../SqliteLearningPlanService.kt`、`PlanCommands.kt`、`PlanQueries.kt`、`PlanRhythm.kt`；阶段 `plan_stage`（`stages`/`setStages`）、节点资源 `unit_resource`（`setUnitResources`）、放弃 `abandonPlan`（`plans()` 映射 `status="abandoned"`）、删除已放弃计划 `deletePlan`（软删除：`process.deleted_at`，读侧过滤；唯一计划时级联软删 `goal.deleted_at`，否则 `plan.goal_unlinked` 解绑）、周日回顾 `reviewableWeek`；语义见 `docs/plan-backend.md` |
| 活动分类规则（大类/小类/颜色/优先级/正则，可匹配标签页 URL） | `features/activity/.../ActivityTaxonomy.kt`（模型/默认分类/`classifier`）；`taxonomy.json` 读写 `ActivityTaxonomyStore.kt`；程序内编辑在活动页「分类规则」（`app/desktop/.../ActivityRules.kt`）；语义见 `docs/activity.md` |
| 活动原始数据（AW 同步 / 落库 / schema 迁移） | `features/activity/.../ActivitySync.kt`、`ActivityWatchClient.kt`、`ActivityStore.kt`、`ActivitySettings.kt` |
| 日活动汇总与按分类时长 | `features/activity/.../ActivityAggregator.kt`（AFK 扣除、碎片合并、标签页 URL 贴片、层级累计） |
| 活动任务归因（片段 → 计划 occurrence / 与任务无关；手动 / AI 提议） | `features/activity/.../ActivityAttribution.kt`（模型/`Attributions` 优先级与区间运算）、`ActivityStore.kt`（v3 `activity_attribution`）、`ActivityAggregator.kt`（`taskTimes` / `unattributedSegments`）；桌面端 `ActivityTaskView.kt` + `AppRuntime`（`activityTaskReport` / `activityAddAttribution` / `activityProposeAttributions`）；语义 `docs/activity.md` §8 |
| 活动页 UI（导航第五项「活动」：日视图 / 范围总览 / 分类规则页 / 任务时间 / 片段详情 / 一键归类 / 归到任务） | `app/ui/.../ActivityScreen.kt` + `ActivityRules.kt` + `ActivityTaskView.kt`；引擎与查询在 `AppRuntime`（`ensureActivityEngine` / `syncActivity` / `activityDay` / `activityRange` / `saveActivityTaxonomy` / `activityTaskReport`）；计划页徽标 `PlanScreen.kt` + `activityOccurrenceMinutes`；说明 `docs/activity.md` §7、§8 |
| 任务页 UI（任务行/分组/新任务输入/撤销） | `app/desktop/.../AppScreen.kt` + `PlanUiPlugin.kt`（它们已是插件卡片） |
| 管家会话（晨/夜仪式、记忆、建议卡、桌面通知、自动采纳） | `app/desktop/.../StewardRuntime.kt`（编排 + 合并规则 + 通知）→ `StewardStore.kt`（`<home>/steward/` 落盘）→ `StewardProposal.kt`（模板生成 + `autoAdoptAllowed`/`isAutoAdoptable` 白名单）→ `ai/.../steward/StewardPrompt.kt`（人格/模板/事实块）→ `Notifier.kt`；接线在 `AppRuntime`（`onWindowFocused`/60s ticker、`sendChat` 按 `SessionKind` 换人格、`adoptStewardProposal`、`autoAdoptStewardProposalIfAllowed`（仅失焦；2026-11-07 晚起默认开、不限条数/类型、可跨周）、`maybeRunWeeklyPlanWeek`（周日 18:00 后 / 周一自动跑「排本周」，在有绑定的计划会话里跑，没有就管家代跑）、`debugStewardRitual` 调试触发）、`ChatScreen`（置顶行 + 主动消息同一渲染管线 + 建议卡）、`SettingsScreen`（StewardSection，含自动采纳开关）；约定见 `docs/steward.md` §5.1 |
| 早间智能重排（打开应用时若有逾期，管家先算一版「补最前、原有整块后移」并给卡，用户点选后才写） | `app/desktop/.../PlanRearranger.kt`（纯算法 `buildRearrangePlan`）→ `PlanEditTools`（`read_plan` 的 `rearrangeExtraMinutes` 预览 + `update_plan` 的 `rearrange` op：`moveOccurrence`/`placeUnit`，重写周文档与总文档 `## 进度`）→ `ai/.../steward/MorningRearrangePrompt.kt`（只读轮人格）→ `AppRuntime.maybeRunMorningRearrange()`（晨间仪式后、`lastRearrangeDay` 当天去重、隐藏轮、未读/通知；点选后的确认轮临时按可写人格跑）；约定见 `docs/steward.md` §5.4 |
| 管家自主检查（完成阶段/计划后静默跑一轮、只读 + 只提议、未读、失焦通知、rest 静默） | `app/desktop/.../AutonomyTrigger.kt`（`detectAutonomyEvent(before, after, poolEmpty)`：`StageView` 快照对比出 `StageDone`/`PlanDone`；只对「用户勾节点」（`origin="ui.plan"`/`ui.tasks.node`）触发，单节点完成不打扰；完成后计划进「已完成」分组、AGENT 只读、拓展只给「新开计划」建议）→ `AutonomyTools.kt`（本轮只读工具集 `read_learning_overview`/`read_knowledge_overview`/`search_web`/`search_exercises`/`recommend_exercises`/`propose_practice`/`rest`；写工具不给）→ `ai/.../steward/ProactivePrompt.kt`（自主轮人格/边界）；接线在 `AppRuntime`（完成后前后取 `stages` 对比、隐藏轮、未读标记、失焦通知）；约定见 `docs/steward.md` §5.3 |
| 练习提议与练习二级页（学完单元 → 管家在会话里提议 → 接受后二级页只显示这一道） | 触发 `AppRuntime.completePlanOccurrence` → `maybeProposePractice`（`ExamSeed` 内置种子 + `ExerciseFileStore` 读 `<home>/exams/*.jsonl`，`ExerciseBank.recommendFor` 带历史——错题/没做过优先；提议摘要会带上该科掌握度）；提议卡 `ChatScreen.PracticeProposalCard`（`ChatLine.practiceProposal` / `practiceState` 落盘）；二级页 `PracticeScreen.kt` + `AppRuntime` 的 `TAB_PRACTICE`/`acceptPracticeProposal`/`dismissPracticeProposal`/`closePractice`；作答落 `<home>/exams/attempts.jsonl`（客观题自动判分、知识点题自评），掌握度 `practiceMastery` 现算；同一计划+单元只提一次（`StewardStore.hasNote` 按 `planId`+`unitId` 去重） |
| 计划文档（由面到点：先写文档、只细化到每周，再同步成计划单元） | `app/ui/.../PlanDocDialog.kt`（计划页「计划文档」入口）→ `PlanDocTools.kt`（AI 工具）→ `features/learning-process/.../PlanDocStore.kt`（`plan_doc` 表读写解析；旧 `plans/docs` 只做导入）→ 后端 `LearningPlanService.appendUnits`（INSERT-only，新 `cmdAppendUnits`）；周条目同步进待安排池，之后拖拽/placeUnit 排到具体天；建计划成功后 `AppRuntime.ensurePlanDoc` 若无文档会自动生成初版（目标与验收 + 各承诺周单元 + 待安排） |
| 跨会话记忆（目标/偏好优先） | `app/ui/.../MemoryTools.kt`（`remember_memory`/`recall_memory` + 记忆块注入）→ `StewardStore.kt`（`<home>/steward/memory.jsonl`，Goal/Preference/entities）；`AppRuntime.memoryBlock` 每轮拼进 guidance，管家与普通会话共用 |
| 笔记 → 计划节点自动完成（AI 自动完成列表、撤销、屏蔽） | 判定与提示词在 `app/desktop/.../PlanLink.kt`（本周 `status=planned` 节点候选、`coverage=full` + `confidence≥0.8` + 证据写判断依据（原文摘录或语义概括均可，2026-11-09 晚起不再要求逐字） + 每条笔记最多 3 个 + blocked 跳过）；账本与屏蔽在 `AutoCompletionStore.kt`（`<home>/plans/auto-completions.json`）；接线在 `KnowledgeScreen.organizeNote`（整理完顺带判一次）→ `AppRuntime.autoCompletePlanNodes`（`Actor.SYSTEM`、`origin="knowledge.auto-complete"`、成功后 `planMessage`）→ `PlanScreen` 的 `PlanAutoCompletionCard`（撤销走 `undoAutoCompletion`，会改回 planned 并写 blocked；点「来自笔记」跳回正文证据）；桌面通知开关在 `UiPrefs.notifyAutoCompletion`（设置页「笔记联动」，默认关）；约定见 `docs/plan-page.md` §13。2026-11-09 起还有**计时来源**：累计实际计时 ≥ max(预估, 5 分钟) → `AppRuntime.autoCompleteNodeFromTimer`（`origin="timer.auto-complete"`，`Actor.SYSTEM`），账本 `kind="time"` 带 `actualMinutes/plannedMinutes`、`noteId` 为空，卡片行显示「来自计时 · 实际 N 分钟（预估 M 分钟）」且不可点；来源事实 `LearningPlanService.actualMinutesByOccurrence`（SQLite 实现 `PlanQueries.actualMinutesByOccurrenceOf`，只算已结束 session）；2026-11-09 晚起**屏幕使用来源**也已接：`AppRuntime.reconcileTimeAutoCompletions`（`origin="activity.auto-complete"`；来源优先级 计时器 > 屏幕使用，屏幕使用事实取 `activityOccurrenceMinutes`）在 `refreshPlan()` / `syncActivity()` / `activityAddAttribution()` 成功后触发，卡片行只显示「学习 · 具体网页/窗口标签」、**不写分钟数**（2026-11-09 晚用户定的），行上「详情」跳活动页并落在归因那天（`AppRuntime.openActivityDay` → `pendingActivityDay`，`ActivityScreen` 首次组合时消费）、「看证据」展开时长依据；窗口标题取该节点归因片段里停留最久的（`AppRuntime.activityOccurrenceTitles`，记进账本 `sourceTitle`），没有标题时回退「来自屏幕使用」；归因本身变聪明（URL/域名信号 + 规则记忆）是后续独立改动。约定见 `docs/plan-page.md` §13 / §23 / §25 |
| 目标/项目实体（goal/goal_milestone 表、里程碑、计划挂目标、目标二级页） | `features/learning-process/.../PlanSchema.kt`（`goal`/`goal_milestone` DDL）+ `PlanDatabase.kt`（`process.goal_id` 迁移）+ `PlanCommands.kt`（`cmdCreateGoal` 等 7 条）+ `PlanQueries.kt`（`buildGoals`/`buildGoal`）+ `SqliteLearningPlanService.kt`；契约 `sdk-domain/.../plan/Views.kt`（`GoalView`/`MilestoneView`）、`Contract.kt`（`GoalRef`/`MilestoneRef`）、`LearningPlanService.kt`；UI `app/ui/.../GoalScreen.kt` + `AppRuntime.goals/refreshGoals/openGoalScreen/TAB_GOALS` + `PlanScreen` 头部「目标 · N」；工具 `app/ui/.../GoalTools.kt`、`PlanTools`/`ResearchTools` 的 `goalId`；语义见 `docs/plan-backend.md` §9 |
| 计划页 UI（周刻度 / 周像素拼图 / 每天折叠+像素进度 / 右侧阶段进度 / 节点资源展开 / 拖拽重排 / 周总结 / 放弃计划 / 左侧「已完成」分组） | `app/desktop/.../PlanScreen.kt` + `PlanRearrange.kt` + `AppRuntime.refreshPlan`（数据全来自 `LearningPlanService` 的 view model；逾期投影是 `AppRuntime.planOverdue` = 后端 `overdue(planId, today)`；拖拽落点判定在 `PlanDragController`，放下走 `AppRuntime.planDragOccurrenceToDay` / `planPlaceUnitToDay`；跨周加欠账排入走后端 `placeUnit`；当天列表按 `plan_unit.sort_order` 排；周复盘卡读 `AppRuntime.planReview` = 后端 `review(planId, week)`，欠哪周由 `PlanStateView.pendingReviewWeek` 指出，「生成复盘」走 `AppRuntime.generatePlanReview`） |
| 计时器小窗（倒计时 / 正计时 / 结束记入） | `app/desktop/.../FocusTimer.kt`（模型 + 窗口）、`AppRuntime` 的 `timer*` 状态与 `openTimer/stopTimerAndLog`、`Main.kt` 的第二 `Window`；说明见 `docs/focus-timer.md` |
| 自然语言日期（「周三前」「3天后」） | `app/desktop/.../NaturalDates.kt` |
| 插件页 / 诊断页 UI（两页都不在导航里：从设置页进去） | `app/desktop/.../PluginsScreen.kt`、`DiagnosticsScreen.kt` |
| 设置页 UI（主题与导航 / 每日预计投入 / 插件设置分组 / 开发者「清除数据」） | `app/desktop/.../SettingsScreen.kt`（2026-11-03 清理过版式：单列「区段标题 + 发丝线」，与知识库/网络页同一套 `GraphSectionLabel` 与 `EditorChip`；删掉 Material 卡片和解释性长文案，只留状态与安全提示；2026-11-09 外观七组各自用一个「浅凹陷底 + 发丝边框」的组卡圈起来，组名加粗、用次级墨色，选项改成横向胶囊（`FlowRow` 自动换行），与竖排的管家/笔记联动行区分开）+ `UiPrefs.kt`（`ui.json`，主题与导航选择器走 `applyTheme` / `updateUiPrefs`）+ `StudyPrefs.kt`（`study.json`；管家段含自动采纳开关）；挂载点 `slot.settings.section` 原先挂在插件页底部，2026-10-28 移到这一页；同一天诊断页也撤出导航，改成这一页底部的「诊断」卡片，点进去，诊断页头部是「← 诊断」（返回箭头在标题左侧，二级页统一走 `Chrome.kt` 的 `ChromeSecondaryHeader`）；插件页也一样撤出导航，改成这一页的「插件」卡片（显示插件数与错误数），插件页头部同样是「← 插件」，导航最终是 任务 / 计划 / 知识库 / 对话 / 活动 / 设置 六条（活动页 2026-10-29 加入，知识库 2026-10-30 加入，排第三）；「调试模式」打开后（设置页最底部开关，落盘 `<home>/dev.json`；或 `TRELLIS_DEV=1` 强制）另有「时间调试」与「清除数据」两张卡：清除走 `app/desktop/.../DataWipe.kt`（按范围删 `<home>` 里的数据文件，模型/界面/学习/管家/活动/调试配置一律保留，全部清空要手输「清除」） |
| 存储后端（KV → JSON 文件） | `kernel/.../storage/*`；JVM 实现 `app/desktop/.../FileStorageBackend.kt` |
| 账号 / 登录 / 多用户隔离 | `:user`（`UserStore` / `PasswordHasher` / `HttpUserClient` / `AccountStore`）+ `:sync-server` 的 `/v1/auth/*` + 设置页「账号」；说明 `docs/user-system.md` |
| 服务端对接契约（手机/VPS/NAS 实现同步服务端） | `docs/server-integration-contract.md`（端点/头部/目录/验收）+ `docs/api/trellis-sync-v1.openapi.yaml`；参考实现 `:sync-server` / `:user` |
| 多端同步 / 换机搬家 | `:sync`（`SyncEngine` / `FolderTransport` / `HttpSyncTransport` / `FileTreeDomain` / `KeyedFilesDomain`）+ `TrellisSyncService` + `:sync-server`；业务域在 `app/ui/.../AppSyncDomains.kt`（计划树记录、已结束专注记录/分类/归因、概念库、知识网络、共享偏好、管家记忆、作答记录），笔记/计划文档内置；设置页「多端同步」；方案/部署 `docs/multi-device-sync.md`（§12.6 为当前范围）；旧 plan.db/WebDAV/原始屏幕活动未接 |
| 时间源 / 新增任何「今天、本周、跨周、时长、超时」逻辑 / 调试时间推移 | 先读 `docs/time-conventions.md`（规范）；时钟实现在 `app/desktop/.../TrellisClock.kt`（`TrellisClock` / `DebugTrellisClock` / `createTrellisClock`），内核时钟 `kernel/.../time/KernelClock.kt`；计划后端注入 `LearningPlanStore.open(clock, zone)`；**P0 计划链路已接**（`AppRuntime`/`PlanTools`/`PlanAdminTools`），P1/P2 存量见规范 §9；调试用设置页「调试模式」开关（或 `TRELLIS_DEV=1`；打开后是设置页「时间调试」卡片）或 `TRELLIS_TODAY=YYYY-MM-DD`（只限非默认数据目录）；**禁止直接 `System.currentTimeMillis()` / `LocalDate.now()` 取业务时间** |
| 权限/审批 | `kernel/.../capability/*`、`kernel/.../approval/*`；桌面弹窗 `app/desktop/.../AskDialogs.kt` |
| 诊断错误码 K001… | `kernel/.../diag/KernelError.kt` |
| 插件自检（装之前跑一遍） | `app/desktop/.../PluginSelfTest.kt`、`ScriptSelfTest.kt` |
| 主题/配色/样式是否合法的测试 | `app/desktop/src/test/.../ThemePacksTest.kt`、`PaletteTest.kt`、`UiPrefsTest.kt` |
| 提示词钉住的测试 | `ai/src/commonTest/kotlin/dev/trellis/ai/PromptCatalogTest.kt`、`PromptLeakageTest.kt`、`manager/ManagerPromptTest.kt`、`steward/StewardPromptTest.kt`、`steward/ProactivePromptTest.kt` |
| 插件内核契约测试 | `kernel/src/commonTest/kotlin/dev/trellis/kernel/api/*` |

---

## 4. 数据与配置（默认根 `~/.trellis`，可用 `TRELLIS_HOME` 覆盖）

| 路径 | 内容 |
| --- | --- |
| `store.json` | KV 存储：`plan:*`、`task:*` 以及各插件的 `m:` 命名空间 |
| `sync/` | 本机同步元数据：`config.json`（开关/传输方式/远端地址/启用域）、`device.json`、`state.json`（baseline）、`conflicts.jsonl` + `conflicts/`、`sync.log`；**不参与同步** |
| `account.json` | 本机账号缓存：服务器地址、网关 token、用户 id/用户名/显示名、**会话 token**、过期时间；**不含密码/passwordHash**；不参与同步 |
| `plugins/<pluginId>/` | 第三方插件目录（`manifest.json` + `main.dsl.json` 或 `main.js` + 资产） |
| `plugins/.trash/` | 卸载后的回收站（7 天后可彻底清） |
| `ui.json` | 界面偏好 `UiPrefs`（主题 key、配色、密度、导航、字号、卡片样式） |
| `dev.json` | 调试模式开关 `DevPrefs`（`{"debugMode":true}`，默认关）；打开后设置页出现「时间调试」「清除数据」。环境变量 `TRELLIS_DEV=1` 仍可强制开启 |
| `steward/settings.json` | 管家偏好：晨间/晚间时间（默认 08:30 / 22:30）、是否启用、桌面通知开关、自动采纳 `autoAdopt`（2026-11-07 晚起默认开）与每日上限 `autoAdoptDailyLimit`（默认 0 = 不限条数；0–10，其余值为上限）、每周自动排周计划 `weeklyPlan`（默认开） |
| `steward/checkpoints.json` | 管家仪式幂等标记：`lastMorningDay` / `lastEveningDay` / `lastRearrangeDay`（应用内日期）；自动采纳计数 `autoAdoptDay` / `autoAdoptCount`（换天归零） |
| `steward/memory.jsonl` | 跨会话记忆（append-only）：`at`/`day`/`kind`/`text`/`quote`/`topics`/`entities`；kind = Morning/Evening/UserReply/Adopted/Rejected/Note/Goal/Preference；目标/偏好由模型调 `remember_memory` 写入、每轮注入提示词 |
| `steward/digests/<YYYY-MM-DD>.md` | 每日摘要（晨/夜仪式时写），第二天引用「昨晚」 |
| `study.json` | 学习节奏偏好 `StudyPrefs`：每天预计投入的分钟数（15–240，默认 60）；建学习计划时 ×7 写进 `process.weekly_capacity_minutes`；`catchUpMinutes`（0–120）是用户上次答复的「今天能多投入多少」，计划检查推荐加时默认带上 |
| `layout.json` | 每个挂载点的行/跨栏布局 |
| `plugin-style.json` | 单插件卡片样式覆盖 |
| `chat/<id>.json` | 会话记录（每轮结束后落盘）；含管家主动消息（晨/夜、自主检查轮）与 `ChatSession.unread` 未读标记（打开会话即清） |
| `llm.json` | LLM endpoint / apiKey / model |
| `app.log` | 运行日志（关窗卡死、插件异常都看这里） |
| `diag/screenshots/` | `take_screenshot` 存的截图 |
| `knowledge/notes/<id>.md` | 知识库笔记（Markdown 正文 + frontmatter `title/created/updated/concepts`；文件是真相，没有索引库，概念索引每次从文件现算） |
| `knowledge/concepts.json` | 知识库概念定义（`{"concepts":[{"name","definition"}]}`，用户可改；AI 只填空定义不覆盖） |
| `knowledge/graph.user.json` | 知识网络用户策展（v2）：分类树 `categories`、概念归属 `assignments`、手动关系 `relations`、墓碑 `removed`、`mergedInto`；**权威数据**，写前 `.bak`、坏文件改 `.bad-<ms>` 留档；删了只是回到「全未分类」，笔记不受影响 |
| `knowledge/graph.cache.json` | 知识网络 AI 建议缓存（v2）：`noteSuggestions`/`globalCategories`/`globalRelations` + 布局缓存 `layout`；**可删**，删掉只丢 AI 建议与根块顺序；建议不是事实，确认后写 `graph.user.json` |
| `plans/plan.db` | 学习计划后端（SQLite）：计划版本、承诺、occurrence、事件；备份在 `plans/plan.db.bak-*` |
| `knowledge/plan-docs/` | 计划文档（Markdown，**文件是真相**，2026-11-17 起从 `plan_doc` 表搬出来）：`<planId>/总览.md` + `<planId>/<YYYY-Www>.md`，计划流程的草稿在 `_drafts/<draftId>.md`（计划建好后 `adoptDraft` 落成总览并删除）；旧 `plan_doc` 表与 `plans/docs/` 只做一次性导入（只补缺失、不覆盖）。知识库左栏「计划文档」分类与计划页都能打开（只读、带目录），要改让 AGENT 改 |
| `plans/docs/`（旧） | 旧版计划文档文件（总文档 + 周文档）。只做一次性导入来源，保留不删 |
| `plans/sessions.json` | 计划 ↔ 周计划会话的绑定（`{"bindings":{"pln_x":"chat_y"}}`）：建计划时记下当时会话；每周自动排周计划优先在这里跑，没绑定就管家代跑 |
| `plans/categories.json` | 计划分类（左侧列表分组） |
| `activity/activity.db` | 活动原始事件 + 任务归因（SQLite；AW 的窗口/AFK/浏览器标签页事件，schema v2 带 url，v3 带 `activity_attribution`） |
| `exams/*.jsonl` | 外部题库文件（每行一个 `Exercise` JSON）：启动时与内置种子合并（同 id 只留首条），来源见 `tools/exams/README.md` |
| `exams/attempts.jsonl` | 练习作答记录（append-only）：`at`/`exerciseId`/`subject`/`course`/`kind`/`correct`/`selfReported`；客观题揭示答案自动判分、知识点题自评；掌握度与推荐都从它现算 |
| `activity/taxonomy.json` | 活动分类树（大类/小类/颜色/正则规则/优先级；读坏会改名成 `.bad-*` 留档） |
| `audit.log` | 生命周期审计（JSONL，装/启用/停用/删/彻底删，保留 500 条；诊断页「最近操作」读它） |
| `plugin-usage.json` | 插件页「上次用 N 分钟前」的依据 |

> 文件都可能带 UTF-8 BOM（PowerShell 写的）。读配置的地方统一做了去 BOM；**你自己写 JSON 时别加 BOM**。

---

## 5. 插件三轨、生命周期与边界

| 轨道 | 目录形态 | 运行方式 | 能做什么 |
| --- | --- | --- | --- |
| 内置 `builtin` | 编译进 jar | Kotlin `Plugin` 实现，可贡献 Compose 卡片 | 全部能力（宿主信任它） |
| 声明式 `dsl` | `manifest.json` + `main.dsl.json` | `DslLoader`：JSON → `TemplateSlot`/`TextSlot`/规则 | 静态卡片 + 事件规则；不能写逻辑 |
| 脚本 `script` | `manifest.json` + `main.js` | `ScriptLoader`：Rhino 沙箱，ES5 | 有状态卡片（按钮/输入）、`trellis.register` 渲染 `UiNode`、可贡献主题 |

共同规则（内核强制）：

- `manifest.json` 必填 `id/version/name/loader/sdkRange`（`loader` 省略默认 `dsl`）；
- `contributes` 声明贡献点，注册时内核校验；**脚本的 contributes 由工具从脚本推导后写入**；
- `capabilities` 默认拒绝；危险动作走审批 `ctx.approvals.request(...)`；
- 插件间只通过 `ctx.services` 接口通信，不许互 import；
- 卸载 = 停插件 → 注销贡献 → 目录进回收站；**UI 层只接受数据**，不接受第三方 Composable。

未完成的路线（见 `docs/known-gaps.md`）：原子更新管线 + 快照回滚、数据绑定刷新、插件市场、iOS 落地、`slot.row.trailing` 因缺少行上下文故意不接。

---

## 6. AI 层（这是最近改得最多的部分）

### 6.1 生产路径

```
ChatScreen ──> AppRuntime.sendChat()
                 ├─ router    = ManagerRouter(catalog, allTools, guidance)  ← 全量工具 + 一份静态前缀
                 ├─ prompt    = router.prompt.messages(state, request, history)
                 └─ ManagerAgent.respond(prompt, request, onDelta, onLog)
                        ├─ 先 llm.stream(...) 聊天（剥 DSML/协议壳 + Markdown）
                        └─ 流里出现工具调用 → ToolAgent.run(...)（DSML 方言 + JSON 双解；无步数上限）
                                  └─ beforeFinishing：本轮碰过插件工具、又声称「装好了/改好了」才核对
```

**2026-11-07 起（用户定的）**：**没有意图分类器**——每轮拿全量工具，模型自己决定聊天 / 动手 / 先问一句；不再有「按意图裁工具、按意图拼提示词、判错就干不了活」。
分层提示词顺序：静态 system（规则 + 工具守则 + 全量工具目录 + 管理员守则 + `<task:work>` 通用工作流）→ 动态 `<current_state>` → 会话检查点（更早对话折叠后的摘要，没有就不插）→ 历史（按 token 预算留近期原文）→ 用户这句话。
> 设计背景、A/B 与迁移记录见 `docs/agent-harness.md`；`Intent.kt` / `TOOL_INTENTS` / 关键词分类器的删除记录也在那里。

**自主检查轮（2026-11-08，第二条独立入口）**：用户勾掉计划节点后，`AppRuntime` 对完成前后的 `stages` 做快照对比（`AutonomyTrigger.detectAutonomyEvent(before, after, poolEmpty)`）：只有**跨过一个阶段**（`StageDone`）或**整份计划完成**（`PlanDone`）才触发，单节点不打扰；只在用户动作（`origin="ui.plan"`/`ui.tasks.node`）后判定，笔记自动勾选/系统结算不触发。触发后在管家会话里跑一轮**隐藏轮**：工具集换成 `AutonomyTools`（只读 + `propose_practice`/`ask_choices`/`rest`，写工具本轮不给），人格由 `ProactivePrompt.systemPrompt()` 拼在 `StewardPrompt` 之后；用户不在对话页就标未读、失焦且真有建议才发桌面通知、`rest` 则什么都不说。用户点选后由**下一轮普通会话**执行写操作（`confirmed=true`），自主轮自己不改计划。计划完成后自主轮只给「新开一份计划」的建议：已完成计划对 AGENT 只读（不追加/不排周/不改节奏），用户侧不冻结、仍可打开操作。

**早间智能重排（2026-11-09）**：早上第一次打开应用、`runStewardCheck()` 跑完晨间仪式和自动排周后，`AppRuntime.maybeRunMorningRearrange()` 若有逾期且配了模型，就在管家会话跑一轮隐藏轮：工具只有 `read_plan` + `ask_choices`，人格由 `MorningRearrangePrompt` 覆盖；模型用 `read_plan` 的 `rearrangeExtraMinutes`（0/15/30/45）读几次重排预览，`ask_choices` 给方案。用户点选后的下一轮（`awaitingMorningConfirmation`）临时按管理员人格跑、允许 `update_plan` 的 `rearrange`：`PlanRearranger` 把逾期/欠账排最前、今天原有整块后移、装不下顺延到下周，逐条 `moveOccurrence`/`placeUnit`，并重写受影响周周文档与总文档 `## 进度`。当天用 `StewardCheckpoints.lastRearrangeDay` + 内存标记去重；用户不在对话页标未读、失焦发通知。

### 6.2 工具清单（改工具就改这几个文件）

- `PluginTools`：`list_plugins`、`list_events`、`list_actions`、`read_plugin`、`disable_plugin`、`remove_plugin`、`try_plugin`、`deploy`
- `LayoutTools`：`list_cards`、`arrange_cards`
- `UiStyleTools`：`list_ui_options`、`set_ui`、`set_plugin_card`、`list_themes`、`set_theme`
- `ScreenTools`：`describe_screen`、`take_screenshot`、`open_tab`、`click`、`type_text`、`press_key`
- `WorkflowTools`：`set_plan`（2–12 步）、`step_done`、`ask_choices`（必带 question + 2–5 个选项，问题与选项排进当轮回复，调完即停）
- `PlanWorkflow`（**新建计划唯一入口**）：`plan_workflow` 一个工具，四段 —— **确定目标**（目标空泛（「我想学编程」「想准备就业」）时先停在 `goal` 段：由模型自由问动机/基础/每天投入/可验收结果/时限，就业类先问意向岗位、答不出用 `search_web` 查市场给 2–3 个方向；问清后 `action=brief` 交 4–6 行摘要，宿主摆确认卡；`start` 带 `brief` 表示目标已说清、跳过这段）→ 调研结果 → 总计划文档（草稿）→ 周文档 → 计划节点（`kind` 一律 study，不生成复习/实践）。每段结束落 `job.state=awaiting_user`，宿主 `offerChoices` 摆「开始下一步 / 我要改一下 / 先不建」，只有用户点了才发一次性凭据、`advance` 才放行（`confirmed` 参数已删）。管理员只看见这一个工具，调研/写文档/写节点是流程内部宿主代码 + 独立 LLM 调用；`job`/`job_step`（kind=`plan_flow`）跨轮可续；右栏清单由 `PlanWorkflowChecklist` 从 job 状态推导（模型侧 `set_plan`/`step_done` 碰不到它）。周文档条目只标**体量档**（小/中/大 = 15/30/45 分钟，`PlanUnitBand`），周级「投入参考」由宿主按每天投入算——不再让模型按周预算均摊出十条一样的「约 42 分钟」；条目只装知识点，不许写「范围划分 / 盘点 / 排序 / 时间分配」这类元内容。写总计划 / 周文档走**关思考**的客户端（`structuredLlm`，思考会吃光输出预算导致 JSON 截断），输出不可用时重试一次（`structuredCall`）。阶段必须落在截止周内（`stagesWithinHorizon`，按本周到截止的可用周数校验，不符重试），`deadline` 是「这件事要完成的时间」而不是更远的考试日期；`revise` 可带 `deadline` 改期。总计划文档校验不过时回执写明具体原因（哪个主题体量超了 / 解析不出阶段），并把原因带进重试提示词；要求 >5 天的内容拆成相邻主题。流程停在等待确认时再次提交 `brief` 会被拒（提示用 `advance`）。
- `PlanWeekTools`：`plan_week`（读计划文档 + 上周完成 → 排某一周 → `appendUnits` + `placeUnit` 铺到天 → 写周文档；每周自动跑或用户说「排本周」时调用）。**不限本周**：`week` 可指任意 ISO 周、`weeks=1..6` 连排几周、`planId` 指定计划；不传 planId 时排计划页选中的计划（周自动轮提示词里显式带 planId）。**排布口径（2026-11-08 用户定的）**：时间只做参考、不是硬上限——条目**全部**追加、全部铺天，不再因超出参考分钟数拒排或丢进待安排池；`assignDays` 先按每天参考值往后摊，整周都到参考值后回环挑**当前分钟数最少**的那天（不堆周日）；与本周已有条目去重（含互相包含）；**默认一周只排一次**：该周已铺过天时直接退回（不调模型、不追加单元、不改文档）；模型传 `replan=true` 时才继续，去重后把新条目按参考值摊开；**已完成计划直接拒绝**（提示「计划已完成，拓展请新开一份」）（内部复用；2026-11-17 起 queue 模式的计划只 append+enqueue、不铺天，本周队列已有节点时 replan 直接拒绝，避免重复建节点）
- `PlanDocTools`：`read_plan_doc`、`write_plan_doc`（`confirmed` 才覆盖）、`sync_plan_week`（把文档里该周条目追加进待安排池，确认式）；**已完成计划只读**：`write_plan_doc`/`sync_plan_week` 拒绝，`read_plan_doc` 照常
- `MemoryTools`：`remember_memory`、`recall_memory`（跨会话目标/偏好/事件；`<how_to_remember>` 提示词块）
- `PlanAdminTools`：`get_learning_plan`、`plan_next_week`、`complete_plan_node`、`move_plan_node`、`review_last_week`、`set_plan_pace`（写操作要 `confirmed=true`；系统节奏 `advanceRhythm` 不经过模型）；**已完成计划只读**：`plan_next_week`/`complete_plan_node`/`move_plan_node`/`set_plan_pace` 拒绝，`get_learning_plan`/`review_last_week` 照常
- `PlanEditTools`（**计划域的读/改入口**）：`read_plan` + `update_plan`；新建计划另有 `create_plan` 四步流程（2026-11-15）；`update_plan` 用 op 数组（insert plan/stages/units、update plan/stages/units、schedule_week、write_doc），match/set 四段式，`confirmed=true` 才写、`dryRun` 只校验；旧计划工具（`PlanTools`/`ResearchTools`/`PlanWeekTools`/`PlanDocTools`/`PlanAdminTools`）保留类，由 `PlanEditTools.legacy` 内部复用、不再单独注册。总文档 `## 阶段` 与 `plan_stage` 同源（`PlanDocStore` 解析 `### 阶段 …` 与旧 bullet 两种格式，带资源），写阶段（insert/update stages）与 `schedule_week` 后都会把阶段资源挂到节点：按标题匹配的每节点最多 3 条；对不上任何节点的整份资源（一整本书/整个专栏）挂到该阶段覆盖的每个节点（`setUnitResources(source=plan_doc)`；共用 `PlanStageResources.attachStageResourcesToWeek` 与整份计划的 `attachStageResourcesToPlan`）；guidance 第 5 条是**资源优先（项目聚合资源）**：每个阶段/节点尽量带资源、课内学习每阶段≥1 条、实践类给参考资料、优先整门课/分集视频再教材/官方文档、找不到留空说明、不编造链接（见 `docs/plan-page.md` §24）；`rearrange` op（2026-11-09）：`extraMinutes`/`fromDay`，`dryRun` 出「从哪天 → 哪天」预览，`confirmed` 才逐条 `moveOccurrence`/`placeUnit` 并重写周文档与总文档 `## 进度`（`PlanRearranger` 纯算法；早间重排轮专用）
- `BilibiliTools`：`search_bilibili`、`list_bilibili_parts`（WBI 签名在 `BilibiliClient.kt`，只读元数据；时长 `约 N 分钟` 直接当节点预估）
- `TaskTools`：`add_tasks`（2–12 条，把分集/章节变成用户能勾的待办）
- `DiagnosticsTools`：`get_diagnostics`（计划库/活动库状态与错误、JDK 模块自检、app.log 最近日志、LLM 是否配置；**工具报环境类错误时先查它**，别让用户自己修）。静态守则里有 `<when_a_tool_fails>` 钉住这条纪律。
- `AutonomyTools`（**自主检查轮专用**，不并入普通会话）：`read_learning_overview`、`read_knowledge_overview`、`search_web`、`search_exercises`、`recommend_exercises`、`propose_practice`、`rest`（只读 + 只提议；建计划/排周/改节点/改节奏/建目标/写计划文档等写工具本轮不给，用户点选后下一轮普通轮才写）

### 6.3 会话

- 存储：`ChatStore` → `<home>/chat/<id>.json`；标题取第一句用户话；启动接回最近一段；会话有 `kind`（`Manager` / `Steward`），管家置顶；`ChatLine.proposal` / `proposalState` 落盘给建议卡；
- 上下文：只把正式发言回灌（过程行不传回模型）；
- 流式阶段过滤协议壳（`{"tool"`/`{"done"`/```json 等不显示），结束时 `ManagerAgent.unwrapReply` 剥壳再显示。

---

## 7. 铁律（会被测试或架构断言打回来）

1. **内核不认识领域**：`verifyKernelPurity` 扫描 `kernel` 源码，出现 `TaskStore` 之类就红。
2. **失败必须隔离**：插件崩溃、manifest 写坏都不能影响其它插件。
3. **禁止 `runCatching` 包插件调用**：用 `guard { }`（区分超时与取消）。
4. **时间只有一个来源**：业务时间走注入的时钟（内核/插件 `ctx.clock`，app 层 `TrellisClock`，计划后端 `LearningPlanStore.open(clock, zone)`）；生产代码禁止直接 `LocalDate.now()` / `Instant.now()` / `System.currentTimeMillis()` 取业务时间；时长/超时用 `monotonicMs()`。细则（含调试跳日期、测试要求、迁移批次）见 `docs/time-conventions.md`。
5. **风险由能力决定**，不由调用方声明；`Actor.AGENT` 升一级。
6. **隔离做进类型**：接口里不出现 `namespace` 参数。
7. **给 AI 的报错必须能指导修改**（列出全部可用值）。
8. **UI 只交数据**：第三方不能注入 Compose；宿主词汇表封闭（`UiNode`）。
9. **提示词与解码器必须匹配**：提示词宣传的能力，对应 loader/工具真的支持（踩过两次：`script` 字段被丢、`notice` 节点没实现）。
10. **宿主自己的界面也是插件**：任务页 header/board 由 `PlanUiPlugin` 贡献，AI 才排得动、改得了样式。
11. **中文源码/文档只用 read/edit/write 工具改**，别用 PowerShell 回写（会把 UTF-8 读成 ANSI 写回，中文全变问号）。
12. **应用运行时别编译**（见 §1 警告）；改代码 → 关窗口 → 编译 → 再跑。
13. **动手前先划文件范围**：开工第一句写清「这轮只动哪几个文件」，只改列出来的；多会话并行时这是第一步（见 §10）。同时改同一个文件不会有冲突提示，后落盘的直接盖掉先落盘的。
14. **提交前先核对清单**：`git diff --stat` 逐条确认都是自己这轮改的，只 `git add` 具体文件；**不要 `git add -A`、不要 `git commit -a`**（工作区里随时有别人的半成品，`-A` 一定把它带走，见 §10.2）。
15. **先方案、后动手**：**扩展功能、修复问题之前，先给出设计与解决方案，得到用户明确肯定后再推进。**方案至少写清：要改哪些文件、怎么改、代价/取舍、怎么验证。用户没有明确说「可以/就这样做」之前不要改代码；即便是用户已经提出的需求，也先复述理解 + 给出方案，等确认；只有纯文案、注释级别的改动可以直接做。

---

## 8. 文档索引

先看 `docs/README.md`（每篇文档讲什么、谁是权威、按什么顺序读）。最常用的三篇：

- `docs/kernel-design.md` — 内核设计（85KB，机制与不变量的权威来源）
- `docs/agent-manager.md` — AI 管理员与工具链（分层提示词、工具、界面即插件）
- `docs/known-gaps.md` — 唯一缺口台账（改东西前先看有没有人已经记过这个坑；某个东西到底缺不缺以此为准）

管家相关看 `docs/steward.md`（晨/夜仪式、记忆与建议卡、自动采纳、每周自动排周计划；§5.3 阶段/计划完成后的自主检查）。

演示/参赛用的材料单独放在仓库根 `pitch/`（路演稿与 PPT 规范）与 `demo/exams/`（演示题库，
拷到 `$TRELLIS_HOME/exams/` 后练习提议才能在 AI 计划上命中）；录屏流程见 `docs/demo-script.md`。

---

## 9. 常见任务配方

**加一个挂载点**：`kernel/.../slot/Slot.kt` 定义 → `AppRuntime.RENDERED_MOUNT_POINTS` 加入 → `AppScreen.kt` 对应位置 `SlotArea(...)` → `CapabilitySurfaceTest` 会钉住数量。

**加一个 `UiNode` 节点**：`kernel/.../slot/UiNode.kt` 加 data class → `plugin-script/.../NodeBuilder.kt` 解析 → `ui-kernel/.../DynamicSlotView.kt` 渲染 → `AppRuntime.toPreview()` 摊平 → `PromptBuilder` 词汇表加一行 → `ScriptSandboxTest` 加用例。

**加一个给 AI 的工具**：新建 `*Tools.kt` 实现 `AgentTool`（`name/description/parameters/call`）→ 在 `AppRuntime.sendChat` 里并入 `allTools` 和 `guidance` → 提示词相应 `<task>` 模块补一句。

**改任务数据字段/动作**：`sdk-domain/.../Model.kt` → `features/plan-core/.../KvPlanService.kt` → `PlanSummaryDataProvider.kt`（决定 AI 能否在卡片里引用）→ `PlanActions.kt`（决定 AI 能否改）→ `PlanCoreTest` + `CapabilitySurfaceTest`。

**加一条主题校验规则**：`app/desktop/.../ThemePacks.kt`（token 词表/对比度/派生）→ `ThemePacksTest` → 若是脚本主题，还要同步 `ScriptSandbox` 的 `trellis.theme` 解析。

**跑一次界面截图**：启动应用（`TRELLIS_HOME` 指到演示目录）→ 用 DPI-aware 的 `PrintWindow` 截图（`Add-Type -AssemblyName System.Drawing` → `Bitmap` + `Graphics.GetHdc` + `PrintWindow(hwnd, hdc, 2)`；窗口最小化时先 `ShowWindow(h, 3)`）。

---

## 10. 多会话协作（同一台机器常有多个会话在改这个仓库）

**先划范围，再动手。** 开工第一句就写清「这轮只改这几个文件」，列到具体路径；要越界先说明。这不是流程洁癖：两个会话同时改同一个文件，后落盘的那份会把先落盘的整个盖掉，**不报错、不冲突提示**——等发现时往往已经隔了好几轮。

为什么不能靠分支：分支隔离的是提交历史，**不是磁盘上的文件**。多个会话共用一个工作目录，A 会话 `git checkout` 换分支，B 会话正在编辑的文件会被原地换掉。真并行只能靠 `git worktree`（一个目录一个分支），代价见 §10.4。

### 10.1 开工前

1. **划范围**：写一句「这轮我改这几个文件」，只改列出来的。
2. **看别人干到哪了**：`git status --short` 有未提交改动 = 另一个会话正干到一半，别碰那些文件。
3. **认领大文件**：`AppRuntime.kt`（2000 行，装配与状态中心）、`ChatScreen.kt`、`AppScreen.kt`、`DynamicSlotView.kt` 是最容易被覆盖的四个，同一时刻只让一个会话改其中一个。
   「认领」的动作很轻：在开工说明里写出文件名（如「这轮我改 `AppRuntime.kt` + `SettingsScreen.kt`」），别人看到这句就不碰；没写出名字的文件默认不是你的。
4. **编译前确认没人在跑应用**：`Get-Process java`（见 §1 那条「应用开着别编译」）。

### 10.2 收尾

- **提交前先核对清单**：`git diff --stat` 一条条看，每条都得是自己这轮改的。裹进别人的改动不会报错、不会冲突，但历史会变成「他做的事挂在他的提交消息下」——2026-10-28 就真发生过：一条「计划页加计划设置」的提交里 13 个文件有 8 个是另一个会话的节点改动（`OpenNode.kt`、`PlanNodes.kt`、`PlanNodesTest.kt`、`PlanQueries.kt`、`SqliteLearningPlanService.kt`、`LearningPlanService.kt` 等），事后只能靠读 diff 才能还原归属。
- **只 add 具体文件**，别 `git add -A`、别 `git commit -a`。工作区里随时可能有别人的半成品（尤其 `.kotlin/` 这类构建副产物），`-A` 一律带走：

  ```powershell
  wsl.exe -e bash -lc "cd /mnt/c/Users/breakM/Desktop/work/Trellis && git add path/to/A.kt path/to/B.kt && git status --short"
  ```

- **一个能编译的完整步子提交一次**，别攒一整天。未提交的改动是并行会话最大的风险来源。
- 提交信息写「改了什么 + 为什么」，仓库历史一直是这个风格。
- 合回 `main` 前先 `git rebase main`，冲突在分支里解决，别带到 `main`。

### 10.3 git 只在 WSL 里

这台机器 Windows 侧**没有** `git.exe`（`where.exe git` 是空的），只有 WSL Ubuntu 里的 2.53.0：

```powershell
wsl.exe -e bash -lc "cd /mnt/c/Users/breakM/Desktop/work/Trellis && git status --short"
wsl.exe -e bash -lc "cd /mnt/c/Users/breakM/Desktop/work/Trellis && git add -A && git commit -m '...'"
```

别用 PowerShell 读 `.git/logs/HEAD` 或 `.git/COMMIT_EDITMSG`：那是 UTF-8，PowerShell 默认按 GBK 解，中文提交信息会变成「璁╂ā鍨嬭嚜宸」。要读就走 `wsl git log`。

> 装 Git for Windows（`winget install --id Git.Git`）能让 IDE 的 git 面板和 hook 正常工作；不装也能干活，就是每次多套一层 `wsl.exe`。

### 10.4 真并行时才开 worktree

```powershell
wsl.exe -e bash -lc "cd /mnt/c/Users/breakM/Desktop/work/Trellis && git worktree add ../Trellis-aw -b feat/activity-watch"

# 新目录里开发。必须换 home：两个实例默认都读写 ~/.trellis，会抢同一份
# store.json / plugins/ / chat/*.json / audit.log，互相看到对方装的插件。
$env:TRELLIS_HOME = "C:\Users\breakM\Desktop\work\.trellis-aw"

# 合回 main 后拆掉
wsl.exe -e bash -lc "cd /mnt/c/Users/breakM/Desktop/work/Trellis && git merge feat/activity-watch && git worktree remove ../Trellis-aw"
```

代价：两份 `build/`（各编译一遍）、两个 Gradle daemon 抢内存（`gradle.properties` 只有 `-Xmx2048m`）、合并冲突自己解。40 个提交、4MB 的仓库用不着天天开 worktree。

### 10.5 分工怎么划

按**目录**划比按功能划稳：目录不重叠，文件就不会撞。现成的天然边界：

| 边界 | 里面是什么 | 谁常动 |
| --- | --- | --- |
| `kernel/` | 扩展点、能力、审批、存储接口、错误码 | 改机制才动，平时别碰 |
| `sdk-domain/` + `features/` | 领域契约与适配器（计划、学习进程、活动采集） | 动数据模型和 SQL 的人 |
| `app/desktop/` 的界面外壳 | `AppScreen.kt`、`SettingsScreen.kt`、`PluginsScreen.kt`、`Chrome.kt`、`PixelIcons.kt` | 动导航/页面结构的人 |
| `app/desktop/AppRuntime.kt` | **装配与状态中心，谁都可能碰** | 动之前必须在开工说明里点名，别人看到就等 |
| `ai/` | 提示词、工具、管理员流程 | 动 agent 行为的人 |
| `docs/`、`AGENTS.md`、`README.md` | 文档 | 跟随代码一起提交，别留到最后补 |

两条硬规矩：

1. **同一个文件同一轮只让一个人动**。两个人都要改，就轮流：A 改完提交、B 再动，中间不并行。
2. **跨边界的功能拆不开就别拆**。「计时器接计划节点」要同时动 `app/desktop` 和 `features/learning-process`，这种一次只交给一个会话，别按层拆给两个人——按层拆的结果就是两边都改到 `AppRuntime.kt` 和 `PlanQueries.kt`，最后谁也说不清哪个 hunk 是谁的。
