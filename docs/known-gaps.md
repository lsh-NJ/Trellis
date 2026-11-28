# Trellis 缺口台账

> 唯一缺口清单 · 最后核实 2026-11-26 · 代码基线 `d8ff65a`
> 一条缺口写一件事：今天缺什么、怎么产生的、为什么还留着、证据在哪。

## 1. 文档说明

### 1.1 定位

- 这是仓库**唯一**的缺口清单。要判断「某个东西现在到底缺不缺」，只信这一份。
- 与其它文档的分工：
  - [roadmap.md](roadmap.md)：保留历史缺口、待办节奏与 `G-xx` 编号；**状态以本文为准**。
  - 各实现记录里的「已知缺口 / 已知限制」小节（plan-page、activity、mobile、agent-workflow-ui、multi-device-sync、plugin-hotplug-path 等）：保留当时语境，不再作为状态来源。
  - `pm-review-2026-11-22/`：一次性评审与清算证据，不是台账。
- 本文只收「今天仍然缺」的东西。修好的条目**直接删除**，不写「已修复」清单。

### 1.2 收录标准

收：

- 代码或产品里确实缺的能力、入口、行为、验收，且能给可复核证据；
- 明确「暂缓 / 故意不做」但影响能力面的，也收，原因写清。

不收：

- 已经实现的（修好即删）；
- 只是文档过时（去改那篇文档，不进台账）；
- 纯构想或需求草案（放 `docs/plan-*.md` 或设计稿）。

### 1.3 一条缺口怎么写

固定四项：

- **现状**：今天代码里的实际行为，包括「有命令没入口」「有字段没写入」这类半成品。
- **产生**：它出现的背景与时点（从设计稿、提交记录和代码结构重建，不是决策会议原话；有明确出处的会在证据里指到文档）。
- **保留·存在原因**：为什么今天还没修（成本、依赖、产品取舍、环境、暂缓）。
- **证据**：文件 + 符号，尽量不写死行号（行号会漂）。

可选「状态」：默认都仍存在；半成品标 **部分存在**。

### 1.4 编号、分类与路径缩写

- 编号 `分类字母-序号`，一经分配不再复用；与 roadmap 的 `G-xx` 保持对照。
- 分类：A 内核与插件平台 / B AI 与 Agent 工作流 / C 多端同步与账号 / D 移动端与跨端 / E 产品能力闭环 / F 工程质量与验收。
- 证据路径缩写：
  - `K` = `kernel/src/commonMain/kotlin/dev/trellis/kernel/`
  - `D` = `app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/`
  - `M` = `app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/mobile/`
  - `AI` = `ai/src/commonMain/kotlin/dev/trellis/ai/`
  - `L` = `features/learning-process/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/learning/`
  - `S` = `sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/`

### 1.5 核实口径与边界

- 2026-11-26 做的是**只读代码审计 + 文档对照**：没跑 Gradle，没跑真机。
- 「符号存在」不等于「行为可用」：入口缺失、字段没写入、状态不回写、只在代码里有命令，都按缺口计。
- 环境类缺口（Android SDK、真机、辅助访问）按当前开发机状态记录；换机器要重新判。
- 这份文件不排序、不估工时；优先级与排期看 roadmap 与当轮计划。

### 1.6 维护约定

- 每轮清算或大改后回写：修好的删、新出现的加。
- 提交说明里带编号；关闭条目不保留行，避免台账越写越长。
- 每个版本至少全量复核一次，更新顶部「最后核实」。

## 2. 缺口清单

### A. 内核与插件平台

#### A-1 审批的 actor 由插件自己声明，可谎报 USER

- **现状**：`ApprovalBroker` 的 `request` / `requestAsAgent` 由调用方选 actor，内核没有工具调用上下文去强制校验。审计会原样记下谎报，但拦不住。
- **产生**：内核先有「插件审批」，后才有统一工具调用层；`docs/kernel-design.md` §21.7 明说留到工具调用框架落地时再换。
- **保留·存在原因**：真修要把 actor 从 `ToolAgent` → 宿主工具 → `ApprovalGate` 全链路改成上下文传递，并改所有工具调用点；当前工具调用还没有统一上下文，只改审批层会破坏插件 API。
- **证据**：`K/approval/Approval.kt` 的 `ApprovalBroker` 注释；`docs/kernel-design.md` §21.7。

#### A-2 插件没有版本目录、没有回滚，覆盖安装不可逆

- **现状**：安装是「先 `disable` → `deleteRecursively` 旧目录 → 写新文件」。失败只清理刚写的新目录，旧版本已经没了。`KernelConfig.snapshotDir` 只有声明，全仓没有使用点。
- **产生**：早期插件目录按「一个 id 一个目录」覆盖式写入，优先保证简单与幂等；原子更新管线 + 快照回滚一直停在设计稿（roadmap 未完成路线）。
- **保留·存在原因**：要做版本目录、快照存储、回滚命令，并处理与授权记录、manifest 指纹的交互（授权刻意不随回滚，见 `GrantStore` 注释），工作量和风险都大于当前收益。
- **证据**：`D/KernelPluginInstaller.kt` 的 `install`；`K/api/Kernel.kt` 的 `KernelConfig.snapshotDir`；`docs/roadmap.md` 未完成路线。

#### A-3 供应链校验停在进程内指纹，`manifestHash` 未启用

- **现状**：`PluginManifest.manifestHash` 只有字段和注释，全仓没有读写；实际校验用 `ManifestLedger`，默认 `InMemoryManifestLedger`，重启即丢。
- **产生**：先搭了「安装时冻结指纹、启动校验」的机制骨架，哈希计算与持久化没接；设计文档按目标态写成「落库冻结」，比实现超前。
- **保留·存在原因**：插件来源目前只有本地目录与对话生成，没有分发渠道，供应链优先级低（与 A-9 绑定）。
- **证据**：`K/plugin/PluginManifest.kt`；`K/security/ManifestLedger.kt`；`K/api/Kernel.kt` 的 `manifestLedger` 默认值。

#### A-4 失败隔离只挡进程内异常，挡不住死循环 / OOM / 原生崩溃

- **现状**：有 `guard` + `withTimeout` + 崩溃计数/安全模式；但死循环、`Thread.sleep`、OOM、界面里插件画的 Composable 抛异常都拦不住。
- **产生**：插件与宿主同 JVM 进程——脚本 Rhino 同进程、内置插件同进程，这是插件模型的结构性选择。
- **保留·存在原因**：真隔离要进程外宿主或沙箱运行时（plugin-hotplug-path 的调研结论）；桌面改造成本高，移动端还有平台合规限制，明确不在当前路线。
- **证据**：`kernel/src/commonTest/kotlin/dev/trellis/kernel/api/HostilePluginTest.kt` 末尾「内核做不到的事」注释；`docs/plugin-hotplug-path.md` §1.2。

#### A-5 表达式没有列表 / 对象 / 日期，做不了「列出今天到期的三项」

- **现状**：`ExprValue` 只有 `Num` / `Text` / `Flag` / `Absent`；`+` 只做数值加法，字符串不拼接。
- **产生**：内核表达式只服务 DSL 插件的简单条件与模板，刻意收窄。
- **保留·存在原因**：明确的设计取舍——「每多一种类型，就得给每一种都定义运算规则，组合爆炸」；需要复杂逻辑时走脚本插件或 AI。
- **证据**：`K/expr/ExprValue.kt` 头注释；`K/expr/Expression.kt`。

#### A-6 规则引擎没有 `once`，同一事件每次触发都执行

- **现状**：`RuleDecl` 只有 `on` / `actions` / `condition`，没有每条规则的执行状态；防递归靠 `condition`（注释举例「复习：复习：…」）。
- **产生**：规则最初只有「事件 → 动作」最小闭环，没有持久化状态；`condition` 是后加的挡板。
- **保留·存在原因**：加 `once` 要内核持久化每条规则的执行标记，并定义插件重装/更新后的语义；现在用 `condition` 够用，未排期。
- **证据**：`K/rule/Rule.kt` 的 `RuleDecl`；`docs/roadmap.md` §2。

#### A-7 插件动作失败用户看不见

- **现状**：规则动作失败只 `recordInto` 诊断错误列表，界面不提示；只有诊断页 / `app.log` 能查到。
- **产生**：内核动作是宿主内部执行，早期定位是「插件异常进诊断」。
- **保留·存在原因**：要做先得定统一回执形态（卡片错误态 / 通知 / 状态条），并覆盖 DSL、脚本、内置三轨，未排期。
- **证据**：`K/api/Kernel.kt` 规则动作失败分支；`docs/roadmap.md` §2。

#### A-8 9 个挂载点只渲染 6 个，`slot.row.trailing` 故意不接

- **现状**：`Slots` 定义 9 个；`RENDERED_MOUNT_POINTS` 渲染 6 个。缺 `detail.aside`、`detail.tab`（没有通用详情页）与 `row.trailing`。
- **产生**：挂载点按屏幕位置逐个接；`row.trailing` 需要「这一行是哪条数据」的行上下文，而贡献点契约没有传行绑定数据，接上去插件不知道画哪一行。
- **保留·存在原因**：`row.trailing` 是明确不做（会做出错位卡片）；要做得先扩挂载点契约传行上下文，属于内核 API 变更。
- **证据**：`K/slot/Slot.kt` 的 `Slots.all`；`D/AppRuntime.kt` 的 `RENDERED_MOUNT_POINTS`；`docs/roadmap.md` §1 / §0。

#### A-9 没有插件市场 / 分发渠道（G-D2）

- **现状**：插件只能从本地文件或对话生成安装；没有远端源、搜索、签名分发。
- **产生**：三轨插件最早为「AI 现场写插件」设计，安装入口就是本地目录/对话生成。
- **保留·存在原因**：roadmap §3.7 明确暂缓。分发的前提是版本、签名、回滚（A-2、A-3），否则一个坏版本无法回收。
- **证据**：`D/PluginTools.kt`；`docs/roadmap.md` G-D2 / §3.7。

### B. AI 与 Agent 工作流

#### B-1 工具串行执行，工作流清单同时只能有一个 Running

- **现状**：`ToolAgent` 是单步单工具的串行循环；清单里同时只能有一个「进行中」。
- **产生**：先保证「一步一确认、失败可归因」的确定性；并行会引入步骤依赖、取消与部分成功的语义。
- **保留·存在原因**：并行工具需要重写循环调度、过程渲染与失败回滚策略，当前任务规模下没有收益。
- **证据**：`AI/tool/ToolAgent.kt` 主循环；`docs/agent-workflow-ui.md` §8。

#### B-2 没有暂停 / 继续，只能中止整轮

- **现状**：`stopChat()` 取消整轮（走 `CancelException`），没有可恢复的暂停态。
- **产生**：第一版只做「停止生成」的诉求。
- **保留·存在原因**：可恢复暂停要冻结模型上下文、工具状态与已执行副作用，并定义恢复时的重放规则；成本高，未排期。
- **证据**：`D/AppRuntime.kt` 的 `stopChat`；`docs/agent-workflow-ui.md` §8。

#### B-3 工作流清单不进入模型上下文，下一轮无法接着做

- **现状**：`managerState()` 只给日期、内核状态、插件、待审批；历史只保留 User/Assistant 文本，`plan` 行不进上下文。
- **产生**：清单最初是给人看的过程视图，不是给模型的计划状态机。
- **保留·存在原因**：要进上下文需要稳定的序列化与「清单 vs 对话」的优先级规则，否则模型会把旧清单当成新指令。
- **证据**：`D/AppRuntime.kt` 的 `managerState`；`docs/agent-workflow-ui.md` §8。

#### B-4 撤销是整轮粒度，不能只撤某一步

- **现状**：`undoRound` 按 `roundRecords` 整轮回滚，不能只撤某一步或某一次工具调用。
- **产生**：撤销先解决「这一轮 AI 改错了」的主诉，整轮最容易做对。
- **保留·存在原因**：单步撤销要给每个工具调用记 undo 句柄，并处理步骤间依赖；改动面覆盖所有写工具。
- **证据**：`D/AppRuntime.kt` 的 `undoRound` / `roundRecords`；`docs/agent-workflow-ui.md` §8。

#### B-5 Harness P2 未做：工具风险表与审批分级

- **现状**：全量工具直接执行；`remove_plugin` 等高风险动作没有额外审批层，只靠工具自身的 `confirmed` 参数。
- **产生**：2026-11-07 删掉意图分类后，先落地「全量工具 + 单一提示词」（P1/P3），审批分级是第二步。
- **保留·存在原因**：需要给每个工具定义风险等级、宿主审批 UI、以及「同一轮内已批准」的上下文；当前规模下先用 `confirmed` 兜住。
- **证据**：`AI/manager/ManagerRouter.kt`、`AI/manager/ManagerPrompt.kt`；`D/PluginTools.kt` 的 `remove_plugin`；`docs/agent-harness.md`。

### C. 多端同步与账号

#### C-1 记录域未接同步（concepts / graph.user / auto-completions / store）

- **现状**：`SyncConfig.SUPPORTED_DOMAINS` 只有 `notes` 与 `plan-docs`；这些 JSON 记录不同步。
- **产生**：第一版按「文件是真相、合并简单」选域，笔记与计划文档是纯文本文件；JSON 记录需要整文件 LWW + 冲突副本，合并策略不同。
- **保留·存在原因**：每个域的合并语义要单独定（整文件 LWW 会吞掉另一端的策展），排在 plan.db 之前。
- **证据**：`S/SyncConfig.kt`；`S/TrellisSyncService.kt`；`docs/multi-device-sync.md` §12.3。

#### C-2 追加日志域未接（memory.jsonl / attempts.jsonl）

- **现状**：这两个 append-only 文件不同步。
- **产生**：追加日志要「并集 + 去重 + 读取排序修复」，不是文件级覆盖能解决的。
- **保留·存在原因**：去重键与排序规则要定（尤其记忆条目的时间口径），未排期。
- **证据**：`docs/multi-device-sync.md` §12.3。

#### C-3 plan.db 未进同步，也没有单写租约

- **现状**：计划后端 SQLite 库不在同步域；多端同时写没有租约保护。
- **产生**：SQLite 二进制不能按文件 LWW 合并，需要逻辑快照（命令/事件导出）+ 单写租约。
- **保留·存在原因**：前置是 `PlanBackend` 收敛三个连接；租约还要服务端配合，属数据层大改（R4 结项列为后续第一优先级之一）。
- **证据**：`docs/multi-device-sync.md` §12.3；`pm-review-2026-11-22/08-R4-变更记录.md` §5。

#### C-4 WebDAV transport 未接

- **现状**：只支持 `folder` 与 `http`；没有 WebDAV（PROPFIND 等）。
- **产生**：HTTP 传输先满足自建服务端；WebDAV 是给 NAS/网盘的兼容路径。
- **保留·存在原因**：WebDAV 的目录/时间戳/移动语义要单独适配，安卓可能还要换 HTTP 客户端；未排期。
- **证据**：`S/SyncConfig.kt` 的 `SUPPORTED_TRANSPORTS`；`docs/multi-device-sync.md` §12.3。

#### C-5 没有写前检查（进计划页 / 写命令前先拉 head）

- **现状**：同步只由 60s 循环、回前台、手动「立即同步」触发；写操作前不先拉一次 head。
- **产生**：第一版同步是定时/手动拉推，不是「写入路径上的前置校验」。
- **保留·存在原因**：写前拉取会增加每次写操作的延迟与失败面，且需要与单写租约一起设计；单独做收益有限。
- **证据**：`D/AppRuntime.kt` 的同步触发点；`docs/multi-device-sync.md` §12.3。

#### C-6 没有多开锁（同一 home 两个实例会同时同步）

- **现状**：没有 `sync/.lock` 或单实例检测。
- **产生**：设计里有，代码未接。
- **保留·存在原因**：需要跨平台文件锁与异常退出后的陈旧锁清理；优先级低于 C-7。
- **证据**：`docs/multi-device-sync.md` §12.3。

#### C-7 冲突只能看见，不能在端内解决

- **现状**：设置页能列出 `conflicts.jsonl` 里的冲突与副本文件、能打开冲突目录；没有「保留本端 / 保留远端」动作。
- **产生**：第一版同步先保证「不丢数据」：冲突落副本 + 账本，解决交给人。
- **保留·存在原因**：端内解决要按域定义合并语义（文本、JSON、二进制），还要处理解决后再次冲突；R4 结项明确列为「数据层紧接着要做的事」。
- **证据**：`D/SyncConflictPanel.kt`；`pm-review-2026-11-22/08-R4-变更记录.md` §5。

#### C-8 用户系统 v1 没有失败锁定 / 找回密码 / 账号删除

- **现状**：服务端只有 register / login / me / logout；`UserStore` 里有内部 `resetPassword`，但没有端点也没有 UI。
- **产生**：v1 定位试用：邀请码 + 网关限流，不做完整账号生命周期。
- **保留·存在原因**：找回要邮件/短信通道与风控，账号删除要级联清理同步数据；超出当前本地优先范围，正式运营前补。
- **证据**：`sync-server` 的路由；`docs/multi-device-sync.md` §12.4；`docs/user-system.md`。

### D. 移动端与跨端

#### D-1 iOS 没有 target

- **现状**：只有桌面、`:app:mobile`、`:app:mobile-preview`；没有 iOS 工程。
- **产生**：`HostPlatform` 已做 expect/actual 预留，但 iOS 需要 Xcode 工程、可用的脚本运行时与商店合规。
- **保留·存在原因**：明确暂缓（roadmap §3.7「移动端正式落地」）；Rhino 在 iOS 上不可用，插件轨道要另选运行时。
- **证据**：`settings.gradle.kts`；`docs/mobile.md` §7。

#### D-2 本机没有 Android SDK，Android 构建与真机验收未做

- **现状**：开发机没有 SDK / `local.properties`；Android 目标能编译的部分靠 JVM 测试覆盖，真机没验。
- **产生**：开发以桌面为主，Android SDK 一直没装；代码按 minSdk 26 可用 API 写。
- **保留·存在原因**：环境问题；要补 SDK、模拟器/真机、签名配置（且 release 密钥不应入仓）。
- **证据**：`docs/roadmap.md` G-F1；`docs/mobile.md` §7。

#### D-3 手机端没有 instrumentation / E2E，靠预览器手点

- **现状**：只有 JVM 层的 `PhoneScreenContractTest` / `PhoneRenderSmokeTest` / `PhoneThemeContrastTest`；没有 `androidTest`、Espresso、Maestro。
- **产生**：先保证「页面能画、契约不漂」，UI 自动化设施没建。
- **保留·存在原因**：需要 Android 测试环境（与 D-2 同因），且真机手势/键盘行为无法在 JVM 覆盖。
- **证据**：`app/mobile` 无 `androidTest`；`docs/mobile.md` §7。

#### D-4 Android 活动采集仍要局域网 ActivityWatch

- **现状**：安卓上没有本机采集，要靠设置里的活动数据源连 AW。
- **产生**：本机采集要 `UsageStatsManager` + `PACKAGE_USAGE_STATS` 授权引导 + 前台服务。
- **保留·存在原因**：这是另一个量级的工程（权限、常驻、省电策略），明确不是当前阶段。
- **证据**：`docs/mobile.md` §7；`features/activity` 无 `UsageStatsManager`。

#### D-5 手机编辑器只是「阅读 + 编辑」两态，能力落后桌面

- **现状**：手机用 `PhoneField`，没有 `{{…}}` 折叠、gutter 标记、斜杠菜单、`[[` 补全。
- **产生**：手机端优先「能读能改」，桌面编辑器是投影式整篇编辑，直接搬不现实。
- **保留·存在原因**：要按手机输入法/窄屏重做一套交互，排期在桌面编辑器收敛之后。
- **证据**：`M/KnowledgePage.kt`；`docs/mobile.md` §7。

#### D-6 无障碍覆盖不足

- **现状**：全仓 `contentDescription` 只有 9 处（手机 ChatPage / PhoneKit；桌面 ChatScreen / PlanWeeklyPixel / TrellisKit）。Today / Plan / Knowledge / Graph / Settings / Plugins 页为 0。
- **产生**：无障碍不是验收项，只在少数图标按钮上随手加。
- **保留·存在原因**：描述不等于可用，要配合 TalkBack 真机实测一起补；单加字符串无法验证。
- **证据**：全仓 `contentDescription` 统计；`docs/mobile.md` §7（数字已过时）。

### E. 产品能力闭环

#### E-1 拆解缺结构：没有难度/时长校准，没有拆解模板（G-A3，部分存在）

- **现状**：计划单元只有章节 + 标题 + 分钟，分钟由模型拍，后端 `CHECK` 只保证 10–45；同类目标重复建计划没有模板复用。先修依赖已由 `plan_week` 的 `tutorPrerequisites` 补了一部分。
- **产生**：计划模型从「章节推进」起步，先把「能排到天」跑通。
- **保留·存在原因**：校准要接教材/课程结构做内容工程，不是纯代码；未排期。
- **证据**：`L/PlanDocStore.kt` 的体量档；`D/PlanWeekTools.kt`；`docs/roadmap.md` G-A3。

#### E-2 项目型计划未建模：没有部件/交付物/证据（G-A4）

- **现状**：goal/milestone 有了，但 unit 仍只有章节 + 标题 + 分钟。
- **产生**：先服务学习型计划（按周推进的章节）。
- **保留·存在原因**：需要新表/新命令表达「部件 → 交付 → 验收」，并改计划页与 AI 工具；依赖目标实体（已就绪）但成本高。
- **证据**：`L/PlanSchema.kt`；`docs/roadmap.md` G-A4。

#### E-3 计划文档单向：单元状态不回写文档（G-A5，部分存在）

- **现状**：`sync_plan_week` 只把文档周条目追加成单元；`plan_week` / 重排会回写周文档，但「待安排」池与文档没有通用联动。
- **产生**：文档先于后端落库，同步按「文档 → 库」单向设计。
- **保留·存在原因**：双向要定权威（文件是真相，库也是真相），否则 AI 改文档与用户拖拽会互相覆盖。
- **证据**：`docs/roadmap.md` G-A5；`D/PlanDocTools.kt`、`D/PlanEditTools.kt`。

#### E-4 按来源续排未做（G-A6）

- **现状**：`material/material_version/segment` 与 `plan_unit.material_segment_id` 只在 schema，没有写入来源；B 站课程「后半部分怎么补」仍靠全量导入。
- **产生**：先做整门课全量导入，素材分段只留了位置。
- **保留·存在原因**：需要抓取端产出 segment 元数据，跨抓取/计划/前端三块，未排期。
- **证据**：`L/PlanSchema.kt`；`docs/roadmap.md` G-A6。

#### E-5 没有「让 AI 安排」入口（G-A7）

- **现状**：复盘入口已有；「让 AI 安排」的按钮式入口没有（页头只有文档 / 重排 / 设置）。
- **产生**：先做周复盘（G-C4），节奏引擎的按钮形态留在讨论稿。
- **保留·存在原因**：依赖 `plan-rhythm-draft.md` §P2 尚未定稿的交互。
- **证据**：`D/PlanScreen.kt` 页头；`docs/roadmap.md` G-A7。

#### E-6 目标推断缺失（G-B4）

- **现状**：只有显式 `goalId` 才有方向；不会从对话/笔记推断目标，不确定时也不主动问。
- **产生**：目标实体按显式输入设计，推断会引入误判。
- **保留·存在原因**：需要产品规则（何时问、问什么、如何确认），`plan-rhythm-draft.md` 未定。
- **证据**：`docs/roadmap.md` G-B4。

#### E-7 题库覆盖与匹配质量不足（G-B5）

- **现状**：内置 505 题 / 5 学科（现代邮政英语 234、体育 203、毛概 41、数字电路 14、数据结构 13）；计算机网络 / Linux 等主计划科目 0 题；匹配是学科/课程/标签关键词级。
- **产生**：题库来自公开真题抓取，科目覆盖受上游限制；匹配没有教材知识点图谱。
- **保留·存在原因**：抓取/OCR 是内容工程；匹配升级要概念-题目映射（与 E-12 一起）。
- **证据**：`features/exams/src/jvmMain/resources/exam-seed/exercises.jsonl`；`features/exams/.../ExerciseBank.kt`；`tools/exams/README.md`。

#### E-8 练习闭环浅：一次一道、无错题本/连练/间隔重复（G-B6）

- **现状**：练习页只显示刚接受的那一道，明确没有上一题/下一题；无错题本、无复盘、无间隔重复。
- **产生**：先做「学完单元 → 提议一道」的最小闭环。
- **保留·存在原因**：错题本与复习调度需要新的存储与调度器，未排期。
- **证据**：`D/PracticeScreen.kt`；`docs/roadmap.md` G-B6。

#### E-9 练习记录缺归因（G-B1 仍缺）

- **现状**：`ExerciseAttempt` 没有 planId / unitId / 耗时；计划完成也没有 `done_kind` / session 证据。
- **产生**：attempt 先记题目本身需要的字段。
- **保留·存在原因**：归因要练习提议把 planId/unitId 传进来，跨模块改；当前正确性证据够用。
- **证据**：`features/exams/.../ExerciseAttempt.kt`；`docs/roadmap.md` G-B1。

#### E-10 掌握度浅：无概念级、无时间衰减、不与计划联动（G-B2 仍缺）

- **现状**：`summarizeMastery` 现算学科级次数/正确率/最近，没有概念级、衰减权重与计划完成度联动。
- **产生**：掌握度先做「现算不存冗余」的最小版。
- **保留·存在原因**：概念级要概念-题目映射，目前题库没有这个维度。
- **证据**：`features/exams/.../ExerciseAttempt.kt`；`docs/roadmap.md` G-B2。

#### E-11 推荐器浅：无概念邻接/目标路径/项目候选（G-B3 仍缺）

- **现状**：`recommendFor` 只按学科/课程/标签命中 + 错题优先；一次一道，无连练。
- **产生**：推荐先做「上次做错优先」的最小排序。
- **保留·存在原因**：概念邻接要知识图谱与题库打通，目标路径要计划数据，均未接。
- **证据**：`features/exams/.../ExerciseBank.kt`；`docs/roadmap.md` G-B3。

#### E-12 知识体系沉淀不足（G-B7 / G-E1）

- **现状**：整理是单篇分段，没有跨笔记主题合并/知识体系视图；网络只有分类树与关系建议。
- **产生**：抽取按笔记独立做，概念抽取结果不回写全局体系。
- **保留·存在原因**：跨笔记合并要全局概念对齐与冲突处理；计划接入 `unit_concept` 尚未建。
- **证据**：`D/KnowledgeExtraction.kt`；`docs/roadmap.md` G-B7 / G-E1。

#### E-13 没有后台无人值守（G-C2）

- **现状**：只有应用开着时的 60s ticker；没有独立定时器、托盘、开机自启。
- **产生**：主动消息只在应用打开/回到前台时发。
- **保留·存在原因**：roadmap §3.7 明确暂缓「无人值守自动调 LLM / 独立定时器 / 开机自启」。
- **证据**：`D/AppRuntime.kt` 的 `startStewardTicker`；`docs/roadmap.md` G-C2 / §3.7。

#### E-14 通知没有闭环（G-C3）

- **现状**：桌面通知 fire-and-forget（osascript / PowerShell Toast / notify-send），点击不能跳转或回复；只有未读红点。
- **产生**：通知先做「提醒到了」。
- **保留·存在原因**：点击跳转要三平台各自的通知回调与深链，跨平台成本高。
- **证据**：`D/Notifier.kt`；`docs/roadmap.md` G-C3。

#### E-15 AI 协商重排缺承诺层（G-C6，部分存在）

- **现状**：`update_plan` 的 `rearrange` + dryRun 已有；聊天里「这周先不排」的承诺层没有。
- **产生**：重排先做拖拽与 AI 工具两条路径。
- **保留·存在原因**：承诺层要给计划后端加「本周承诺暂停/缩减」的新语义，未定。
- **证据**：`D/PlanEditTools.kt`；`docs/roadmap.md` G-C6。

#### E-16 自动周复盘开关未做（G-C4 仍缺）

- **现状**：复盘能手动生成，内容是后端模板 / 节奏引擎产出；没有「自动周复盘」开关，也不是实时对话生成。
- **产生**：先做「欠复盘时给入口 + 生成」的最小版。
- **保留·存在原因**：自动开关要定触发时间、失败处理与是否打扰用户。
- **证据**：`D/StewardStore.kt` 无该设置；`D/AppRuntime.kt` 的 `generatePlanReview`；`docs/roadmap.md` G-C4。

#### E-17 自动完成没有「完成后总结/沉淀」闭环（G-C7，部分存在）

- **现状**：自动完成来源已扩到笔记、计时、屏幕使用；但没有完成后自动总结、沉淀笔记或复盘的闭环。
- **产生**：自动完成先解决「勾选」这一个动作。
- **保留·存在原因**：完成总结属于新的 AI 闭环，需要定触发与产物形态。
- **证据**：`D/AutoCompletionStore.kt`；`docs/roadmap.md` G-C7。

#### E-18 语义检索缺失（G-E2）

- **现状**：知识库搜索是关键词 / `contains`；记忆搜索是词法匹配；无 FTS、无向量。
- **产生**：条目量还没到需要索引的规模，先保持「文件是真相、每次现算」。
- **保留·存在原因**：明确暂缓——等条目上千再上 FTS/向量（roadmap §3.7）。
- **证据**：`D/KnowledgeStore.kt`；`docs/roadmap.md` G-E2 / §3.7。

#### E-19 从笔记出题 / 能力认证未做（G-E4）

- **现状**：没有「从笔记自动出题」，也没有「笔记成熟度 → 能力认证」。
- **产生**：练习与笔记两条线各自闭环，尚未打通。
- **保留·存在原因**：出题依赖题库与概念映射，认证还涉及评价标准；未排期。
- **证据**：`docs/roadmap.md` G-E4。

#### E-20 笔记没有图片/附件管理（G-E5）

- **现状**：笔记以 Markdown 文件为真相，正文没有图片/附件资产目录与管理入口。
- **产生**：先做纯文本 Markdown 与概念索引。
- **保留·存在原因**：附件要新的存储、引用语法、导出/同步策略；未排期。
- **证据**：`D/KnowledgeStore.kt`；`docs/roadmap.md` G-E5。

#### E-21 手动删掉的概念可能被 AI 再抽回来

- **现状**：`removed-concepts:` 墓碑会记录，但 `markConceptAnnotations` 不查墓碑；同一篇笔记内容再变化触发整理时，删掉的概念可能被重新标注、重新进概念库。
- **产生**：抽取管线先于墓碑机制；墓碑最初为「AI 建议去重」设计。
- **保留·存在原因**：要在候选落地前按墓碑过滤（改动不大），但只影响重复整理场景，一直排在 P2。
- **证据**：`D/KnowledgeNote.kt` 的 `syncConceptMembership` / `markConceptAnnotations`；`docs/knowledge-base-draft.md` 已知缺口段。

#### E-22 概念「定位」是选中片段不是高亮滚动；窄窗左栏会挤编辑区（部分存在）

- **现状**：定位做的是选中文本（Compose 选区 / WebView `setTextSelection`），不是高亮并滚动到目标；窗口很窄时左栏仍只支持手动收起。
- **产生**：定位先保证「能跳到正文正确位置」；窄窗先做了右栏自动收窄。
- **保留·存在原因**：高亮滚动要在 Compose 与 WebView 两套编辑器各实现一次；左栏自动收窄需要 SaveableStateHolder 一类的跨 tab 状态。
- **证据**：`D/MarkdownDocumentEditor.kt`、`D/MarkdownWebEditor.kt`；`D/KnowledgeScreen.kt`。

#### E-23 WebView 编辑器仍未完全对齐（G-E3，部分存在）

- **现状**：2026-11-15 起段落式 WebView 已是默认；但自定义键位、AI 补全浮窗等仍只在 Compose 退路上，代码高亮/表格/公式虽已补，退路还不能删。
- **产生**：WebView 是为「段距 < 1 行」引入的实验路线，能力按需补齐。
- **保留·存在原因**：两套编辑器并存，要把剩余能力逐项在 WebView 实现并回归后才能删 Compose 退路；移动端仍是 Compose，不能一起删。
- **证据**：`D/UiPrefs.kt` 的 `editorMode` 默认值；`D/MarkdownWebEditor.kt`；`docs/markdown-editor-review-2026-11-12.md`。

### F. 工程质量与验收

#### F-1 880×600 窄窗离屏用例未做

- **现状**：现有离屏渲染用例是 850×700；评审要求的 880×600 没补。
- **产生**：R0 清算时本机无法改窗口/无辅助访问，窄窗只做了代码推演。
- **保留·存在原因**：需要补离屏布局用例（不依赖真窗口），一直挂在 R1 之后。
- **证据**：`pm-review-2026-11-22/03-清算进度.md` 验收门槛。

#### F-2 五条关键路径没有点按 E2E

- **现状**：计时关窗、清空数据、撤销、采纳、练习五条路径只有组件级测试，没有真点按的 E2E。
- **产生**：评审环境没有辅助访问权限。
- **保留·存在原因**：要引入 UI 测试框架或辅助访问设施；单条路径改造成本高于收益。
- **证据**：`pm-review-2026-11-22/03-清算进度.md`；`08-R4-变更记录.md` §5。

#### F-3 真机验收清单没跑完

- **现状**：macOS 菜单、目录选择器、通知中心、提示音、WebView 命令桥、关窗确认、计时窗缩放、SelectionContainer 手势、手机端主题字族，均无真机记录。
- **产生**：评审与清算以代码审计 + 离屏截图为主。
- **保留·存在原因**：需要一台可交互的桌面临时过一遍，属发布前验收。
- **证据**：`pm-review-2026-11-22/08-R4-变更记录.md` §5。

#### F-4 旧真实会话文件没有手工回归

- **现状**：没有用历史 `chat/*.json` 跑过一轮迁移/渲染回归。
- **产生**：测试数据都是新建的。
- **保留·存在原因**：要拿真实数据副本跑，属发布前检查。
- **证据**：`pm-review-2026-11-22/03-清算进度.md` 验收门槛。

#### F-5 契约测试仍靠源码字符串断言

- **现状**：`PageFrameContractTest` 等仍用 `source.contains(snippet)` 钉写法，改注释/换行就可能误报或漏报。
- **产生**：R0–R4 快速收敛批量化时，用字符串断言最快。
- **保留·存在原因**：改成 bounds/像素/纯函数行为断言，要逐条重写，优先级低。
- **证据**：`app/ui/src/jvmTest/.../PageFrameContractTest.kt`；`08-R4-变更记录.md` §5。

#### F-6 没有截图回归，只有「能画出来」

- **现状**：近 20 个 `*RenderTest` 只产图、不比对基线；UI 回归靠人看。
- **产生**：渲染测试定位是「证明能画 + 留样张」。
- **保留·存在原因**：像素基线受字体/平台/密度影响，需要稳定的 CI 环境；当前没有。
- **证据**：`app/ui/src/jvmTest/.../UiRenderTest.kt`；`docs/roadmap.md` G-F2。

#### F-7 性能 / 规模没有压测（G-F3）

- **现状**：知识网络大图、题库上千、长会话、计划历史都没有 benchmark 或规模用例。
- **产生**：还没到真实规模痛点，先保证功能。
- **保留·存在原因**：压测需要固定数据与基线环境；未排期。
- **证据**：`docs/roadmap.md` G-F3。

#### F-8 备份 / 导出不统一（G-F4）

- **现状**：`plan.db.bak`、`auto-completions` 各自有备份；没有「一键导出全部数据」。
- **产生**：各域按自己的风险点加备份。
- **保留·存在原因**：一键导出要统一格式、脱敏（`llm.json`、账号）与恢复流程；未排期。
- **证据**：`docs/roadmap.md` G-F4。

#### F-9 可观测性只有本地日志（G-F5）

- **现状**：`app.log` + 诊断页/诊断工具够用；没有崩溃上报、性能埋点、遥测。
- **产生**：本地优先 + 隐私取向，刻意不做上报。
- **保留·存在原因**：要做得先定隐私边界与用户同意；roadmap 列为 P3。
- **证据**：`D/DiagnosticsTools.kt`；`docs/roadmap.md` G-F5。

#### F-10 活动页缺导出 / 规则试跑 / 批量编辑

- **现状**：没有 CSV 导出、没有分类/规则拖拽排序、没有「规则试跑」（输入 app/title/url 看命中）、分类规则页只能逐条编辑、不能批量导入/导出 JSON；同步状态只在页头一行字。
- **产生**：活动页先做「看数据 + 改规则」。
- **保留·存在原因**：属体验补全，排在核心闭环之后；未排期。
- **证据**：`docs/activity.md` §11；`D/ActivityScreen.kt`、`D/ActivityRules.kt`。

#### F-11 任务归因缺规则归因，且与计时口径未合并

- **现状**：只到 occurrence 粒度，只能逐段手动/AI 归因；没有「按 app/分类自动映射到任务」的规则归因；AI 归因要配好模型；归因时长与 FocusTimer 的实际计时没有合并成一个口径；没有批量接受/按周复盘。
- **产生**：归因先做「时间段打标签」的人工路径。
- **保留·存在原因**：规则归因要新的规则模型与冲突优先级；计时合并要定谁是权威。
- **证据**：`features/activity/.../ActivityAttribution.kt`；`docs/activity.md` §11。

#### F-12 `titleRedactions` 覆盖不全

- **现状**：AI 归因发窗口标题前会过一遍 `titleRedactions`；聚合、导出和以后别的 AI 暴露路径没有统一走。
- **产生**：脱敏最初只加在「标题会出本机」的那一条路径上。
- **保留·存在原因**：需要把脱敏提成统一出口；路径还少，没排期。
- **证据**：`docs/activity.md` §11；`features/activity` 的 `titleRedactions`。

#### F-13 知识网络遗留（G0/G1 后续）

- **现状**：画布内折叠箭头没有命中（只能双击分类折叠；工具条有展开/折叠全部）；没有「已忽略建议的恢复列表」UI；没有自动应用建议开关；关系证据没有 hover 高亮。
- **产生**：G0/G1 先做「树 + 浮窗 + 建议确认」主路径。
- **保留·存在原因**：都是交互细节，G2（别名合并 / 计划接入 / AI 工具）优先；自动应用开关还涉及误写风险。
- **证据**：`D/KnowledgeGraphCanvas.kt`、`D/KnowledgeGraphAi.kt`；`docs/roadmap.md` §0.4 / §0.7。
