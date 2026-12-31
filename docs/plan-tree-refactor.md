# 计划模块重构：主题 + 行动

> 状态：**Step 7 · 桌面切换已完成（移动端/活动归因待后续）**（2026-11-26）
> 目标：把现有「学习计划（阶段 / 周 / occurrence / 复盘）」替换为「计划 → 主题 → 行动」模块。
> 产品参考：`docs/design/plan-module-mvp.html`（只看信息架构；视觉走现行 UI 规范）。

## 1. 已确认决策

- **替换**：新模块替换现有计划页，不长期并存。
- **旧计划数据直接丢弃**：不做迁移；旧 `plans/plan.db` 不再作为新计划的数据源，切换后可删除/由数据清除处理。
- **笔记自动完成先留下缺口**：本轮不实现「笔记 ←→ 行动」自动勾选；以后做笔记系统时再贯通。旧自动完成代码在新模块下停用，不阻塞本重构。
- **旧 UI 预演**：已移到独立分支 `wip/plan-mist-preview`，不属于本次重构。
- 现有其他页面、插件、手机壳的视觉规范不回退。

## 2. 目标模型

~~~
计划
├─ 主题（文件夹，可嵌套，不设完成状态）
│  ├─ 主题…
│  └─ 行动（叶子，可勾完成；完成不影响计划/主题）
├─ 里程碑（勾选标记，代替阶段）
├─ 工作记录（只记录时间投入）
└─ 计划文档（Agent 创建行动的固定依据）

计划：id, title, goal(可选), created_at, archived_at
不设：完成状态、目标时间、阶段、周、occurrence、复盘
~~~

规则：

- 新建计划只要求名称；目标可空。
- 行动是待办，可完成；计划永不出现「完成」，只能归档。
- 里程碑不设日期、不绑定计划完成；全部完成也不改变计划状态。
- 父级选择用文件树（面包屑 + 进入子文件夹），不是扁平下拉。
- 工作记录按 总 / 本周 / 今天 汇总；计时只记录，不自动勾行动。
- 计划文档可空；Agent 建议必须能指回「依据计划文档」。

## 3. 技术基线（暂定，Step 1 再定稿）

- 契约：`sdk-domain/src/commonMain/kotlin/dev/trellis/domain/plan/tree/`（`TreePlanService`），不复用 `LearningPlanService` 的周/occurrence 类型。
- 实现：新 feature 模块 `:features:plan-tree`，SQLite；新库 `plans/plan-tree.db`，与旧 `plans/plan.db` 隔离。
- Step 1 已落地：`TreePlan`/`TreeTheme`/`TreeAction`/`TreeMilestone`/`TreeWorkLog`、`SqliteTreePlanService`、9 组 jvmTest。
- 表：
  - `plan(id, title, goal, created_at, archived_at)`
  - `plan_theme(id, plan_id, parent_id, title, sort_order)`
  - `plan_action(id, plan_id, theme_id, title, done, created_at, done_at, sort_order)`
  - `plan_milestone(id, plan_id, node_id, title, done, created_at, done_at, sort_order)`
  - `plan_work_log(id, plan_id, node_id, minutes, logged_at, source, note)`
- 计划文档：复用文件式 `knowledge/plan-docs/<planId>/…` 的 home，但由新模块自己的 store 读写。
- UI：新 `PlanTreeScreen`，沿用当前 flush 页壳、`ListSidebar`、`TrellisKit` 组件和页面版心；旧 `PlanScreen` / `PlanPageParts` / `PlanRearrange` / `PlanWeeklyPixel` 在新模块验收后移除。
- 开关：开发期用 `TRELLIS_PLAN_TREE=1`（或等价 dev flag）让新页面可见；默认仍旧页，切换后默认新页。

## 4. 旧模块依赖盘点

| 依赖 | 现状 | 新模块处理 | 风险 |
|---|---|---|---|
| 计划页 / 周刻度 / 日折叠 / 阶段栏 | `PlanScreen`、`PlanPageParts`、`PlanRearrange`、`PlanWeeklyPixel` | 新页面替换；旧文件验收后删除 | 大文件、交互多，需要分步 |
| 学习计划后端 | `features:learning-process`、`plans/plan.db` | 不再读写；切换后视为废弃 | 旧工具/活动/目标仍在引用 |
| 计时器 | `FocusTimer`，按 occurrence 记入 | 改为按 action/主题/计划根记 work log；先记录不自动完成 | 需要新的 target 类型 |
| 活动归因 | `ActivityAttribution` 按 occurrence / 计划节点 | 新 action 类型重接（Step 7）；未接完前先隐藏入口，但目标是保留，不作为永久缺口 | 活动页/运行时方法需要换 target 类型 |
| 笔记自动完成 | `PlanLink` / `AutoCompletionStore` | **明确不做**，新模块下停用 | 旧代码保留但不可达 |
| 目标 / 里程碑 | `GoalScreen` 通过 goal 关联 learning plan | 目标页保留，但不再关联旧计划；新计划目标为纯文本 | 需要去掉「目标 · N」和挂计划入口 |
| Agent 工具 | `PlanTools` / `PlanAdminTools` / `PlanEditTools` / `PlanWeekTools` / `ResearchTools` / `PlanDocTools` / `Steward` | 旧周排/阶段/复盘工具停用；新模块先提供 读树、读/写计划文档、建主题/行动/里程碑（确认后） | 提示词与工具白名单需同步 |
| 手机端 | `app/mobile/PlanPage.kt` 直接使用 `planAll` / `planFocusId` / occurrence | 桌面切换后手机 Plan 页需换成新树页（可先只读+勾行动），否则先隐藏入口 | 必须保证编译与不崩 |
| 数据清除 / 设置页 | 仍把 `plans/plan.db` 当学习计划库 | 换成 `plans/plan-tree.db` 标签；旧库单独作为遗留数据 | 用户可见文案 |
| 自动化 / 管家 | 周排、复盘、早间重排、自主检查都基于旧模型 | 新模块第一版全部关闭旧计划流程 | 需要防后台任务写旧库 |

## 5. 分步实施

### Step 0 · 决策与依赖盘点（本文档）
- 冻结「替换 / 丢弃旧数据 / 自动完成不做」。
- 盘点依赖，确定开关与模块边界。
- 产出：本文档；不改业务代码。

### Step 1 · 新模块契约与存储
- 新增 `PlanTreeService`、视图、命令/查询、SQLite schema、迁移/建库、测试。
- CRUD：计划、主题树、行动、里程碑、工作记录、归档、只读态。
- 覆盖：嵌套主题、循环防护、行动完成不改变主题/计划、归档只读、时间汇总。
- 不接 UI。

### Step 2 · AppRuntime 接入（已完成）
- 新 service 注入 runtime；计划列表、当前计划、创建/归档/恢复/删除/刷新。
- 加 `TRELLIS_PLAN_TREE=1` / `create(planTreeEnabled=…)` 开关；旧页保持默认可用。
- 手动补记 work log 已接；FocusTimer 的目标类型迁移放到节点行做出来之后（Step 4/5），避免没有节点 UI 时先写死一套临时 target。
- 产出：`TreePlanRuntimeTest`（4 组，Step 4 增加节点 CRUD/勾选）+ 编译。

### Step 3 · 新计划页骨架（已完成）
- 新 `TreePlanScreen`：计划列表、页头（名称/目标/归档/恢复）、新建计划、空态、概览和空主题卡。
- `TRELLIS_PLAN_TREE=1` 时 `TAB_PLAN` 走新页；关闭时仍走旧 `PlanScreen`。
- 计划文档入口因文档存储尚未接，放到 Step 5 和文档一起做。
- 截图：[plan-tree-skeleton.png](design/refactor/plan-tree-skeleton.png)、[plan-tree-empty.png](design/refactor/plan-tree-empty.png)。

### Step 4 · 主题 / 行动树（已完成）
- 计划根 → 主题（可嵌套）→ 行动（叶子）；主题可展开/收起，行动可勾选/取消。
- 主题行显示 `done/total` 行动数；行动完成不改计划/主题状态。
- 新建主题/行动：文件树式父级选择（计划根 / 面包屑 / 进入子主题 / 返回上一级）。
- 运行时新增 `createTreeTheme` / `createTreeAction` / `setTreeActionDone`。
- 截图：[plan-tree-nodes.png](design/refactor/plan-tree-nodes.png)。

### Step 5 · 里程碑 / 文档 / 工作记录（已完成）
- 计划文档：`TreePlanDocStore` 写 `knowledge/plan-docs/<planId>/总览.md`；卡片预览 + Markdown 编辑器，运行时 `saveTreePlanDoc`。
- 里程碑：新增/勾选/取消；不改变计划状态；运行时 `createTreeMilestone` / `setTreeMilestoneDone`。
- 工作记录：补记分钟数 + 备注，列表显示最近记录；运行时 `addTreePlanWorkLog`。
- 计时：新计划节点用 `TreeTimerTarget` 接 FocusTimer，结束时写 `TreeWorkSource.TIMER` 工作记录；不自动勾行动，不碰旧 occurrence/session。
- 截图：[plan-tree-details.png](design/refactor/plan-tree-details.png)。

### Step 6 · Agent 与新模块（已完成）
- 新增 `TreePlanTools`：`read_tree_plan`、`write_tree_plan_doc`、`create_tree_theme`、`create_tree_action`、`create_tree_milestone`。
- 写操作一律 `confirmed=true` 闸门；读树输出计划/主题/行动/里程碑/工作记录/计划文档。
- `planTreeEnabled` 时：旧 `planEditTools` / `planWorkflow` / `goalTools` 不再注册，旧计划流程分段门禁直接绕过；关闭时旧工具表原样保留。
- 直接工具测试：读空计划 → 写文档确认闸门 → 建主题/行动/里程碑 → 读回验证。

### Step 7 · 切换与缺口处理（两端已切换；树计划活动归因待后续）
- `Main.kt` 默认 `planTreeEnabled=true`；`TRELLIS_PLAN_TREE=0` 可临时回退旧页（旧页只作开发回退）。
- 新模块启动不再刷新旧计划，也不再跑旧节奏/自动完成；`maybeRunWeeklyPlanWeek`、`maybeRunMorningRearrange`、`time auto-complete`、旧计划文档孤儿清理都做了 `planTreeEnabled` 守卫。
- 活动页在树模式下隐藏旧「任务时间」视图和「归到任务」入口；活动 → 新 action 的归因链路仍待接。
- 两端共用 `AppRuntime.createForLaunch`，默认树计划。移动端以单列显示共享计划页，并提供切换计划面板。旧计划可在「我的 → 学习计划」启用，下次启动读取原库。
- 旧 `plans/plan.db` 不迁移、不主动删除；新模块只读/写 `plans/plan-tree.db`。

### Step 8 · 清理
- 删除旧 PlanScreen / PlanPageParts / PlanRearrange / PlanWeeklyPixel、旧周排工具/提示词/测试。
- 数据清除/设置标签、文档、截图更新。
- 全量测试：`:app:ui:jvmTest`、`:ui-kernel:jvmTest`、`:features:plan-tree:jvmTest`。

## 6. 明确缺口（不阻塞本轮核心）

1. 笔记自动完成（用户明确留到笔记系统推进时）。
2. 旧计划数据（直接丢弃，不迁移）。
3. 目标 ↔ 计划关联（新计划目标先按文本处理；目标页不挂旧计划，后续如需要再接）。
4. 手机端完整新计划体验（先保证编译及只读/勾选，可后续补）。

> 活动归因不列为永久缺口：Step 7 先隐藏旧入口，避免写旧 occurrence；后续按新 action 目标重接。
> 手机端 Plan 页仍是旧页，需后续单独切换。

## 7. 验收基线

- 每一步都要求：单独编译、相关测试、2× 截图、可回退。
- 新模块不与旧 `LearningPlanService` 类型混用。
- 新页面在开关打开时完整可用；关闭时旧页面行为不变。
- 默认切换后，旧计划流程不能后台写数据。
- 最终 `:app:ui:jvmTest` 全绿，计划页截图进入 `docs/design/refactor/`。


## 8. 计划页 UI 重做（v2，2026-11-27 起）

用户判断：Step 5 的计划页与样片 `docs/design/plan-module-mvp.html` 差距大（观感 + 功能），要求按样片重做；Step 7 的桌面切换在功能上仍有效，但页面视觉按本节重来。

### 8.1 已定视觉决定

- **影只恢复「接触影」**（B 档）：可点控件挂 `0 1.5px 2.5px · 墨 6% + 曲面边缘反光`；内容块**不加环境影**，卡片继续靠色阶分家；浮层保留 `0 12px 32px · 16% + 0 2px 6px · 8%`。规范见 `docs/design/refactor/components.md` §6，契约见 `ShadowContractTest`。
- 写入 token：`TokenShadow` / `ShadowSpec`，入口 `Modifier.trellisContact(shape)` / `trellisOverlay(shape)`。
- 决策样张：`design/refactor/shadow-bench-prototype.png`（A 现状 / B 接触影 / C 环境影 / D 浮层影）；C 档已被否。
- 0.5px 发丝线本轮未恢复，沿用 v3「去线」。
- 配色暂用当前雾面皮肤；样片的蓝色不在本轮范围内。

### 8.2 重做顺序

1. **Phase 1 骨架**：左列表 + 主列 + 右栏；标题全部进卡；概览改指标条；主题/行动合并主卡。
2. **Phase 2 计时闭环**：计划根/主题/行动都能计时（空计划直接计根）；行内计时钮 + 右栏计时卡；+15/30/45/60 补记；结束写 `TreeWorkLog`，不自动勾行动。
3. **Phase 3 树与左栏**：行内时间/子主题/完成比；搜索、进行中/已归档分组、归档横幅；空态。
4. **Phase 4 右栏与浮层**：里程碑、文档摘要 + 全文浮层、Agent 建议、父级选择器。
5. **Phase 5 打磨**：hover/press/focus、键盘、1440/1280/1100 三档、深浅色、2× 截图、全量测试。
6. **Phase 6 手机**：桌面定稿后用同一套树/计时组件平移。

每阶段结束：2× 截图对比 + 相关测试全绿，再进下一阶段。


### 8.3 进度

- **Phase 1（骨架）已完成（2026-11-27）**：
  - 左计划列表（ListSidebarState.width）/ 主列 / 右辅助栏 324dp；< 1200dp 自动收掉右栏。
  - 标题全部进卡（kicker + title），删除卡外 ChromeSectionHeader。
  - 概览改 4 格指标条（总投入 / 本周 / 今天 / 行动）；主题与行动合并成一张主卡；最近投入独立一张；右栏计时 / 里程碑 / 文档 / Agent 四卡。
  - 计划根、主题、行动三种计时目标都已接；计划页内联计时不弹独立计时窗，秒表由 AppScreen 的 ticker 推。
  - 行动勾选、里程碑勾选、归档/恢复、新建主题/行动/里程碑、补记、+15/30/45/60 快速补记都可操作。
  - 雾面皮肤 2× 截图：design/refactor/plan-tree-skeleton.png、plan-tree-details.png、plan-tree-empty.png。
- 已知缺口：Phase 5 再处理行距/树缩进/页头字样的细节对齐；手机端仍未切换。

### 8.4 Phase 2 · 计时闭环（已完成）

- 右栏计时卡：开始 / 暂停 / 继续 / 结束并记入 / 取消；暂停期间秒表不累计（有运行时测试钉住）。
- 计时中：右栏显示「计时中 · 目标路径 · 01:30」，树上对应行高亮、计时钮换成强调底，计划根/主题/行动都支持。
- 备注：计时结束的备注会写进工作记录；补记备注会写进补记记录。
- 结束回执：页头横幅 4 秒自动收起（成功/失败都有）。
- 测试：新增 pauseDoesNotCountAndStopKeepsNote；TreePlanRenderTest 增加计时中场景截图 plan-tree-timer.png。

### 8.5 Phase 3 · 树与左栏密度（已完成）

- 主题/行动行距收紧，根节点「N 个子主题」只数顶层，不再把嵌套主题算进去。
- 行动分组提示补「可勾完成；不影响计划」；最近投入的每一行可点击回到对应节点。
- 左栏搜索加清除按钮；计划行的时间/完成比/归档态保持一致。
- 派生统计抽成 TreePlanStats.kt 纯函数，新增 TreePlanStatsTest（节点冒泡、今天/本周分桶、最近时间、递归完成比）。

### 8.6 Phase 4 · 右栏与浮层（已完成）

- 里程碑行显示绑定节点路径；勾选/未勾选/不绑定主题三种状态文案分开。
- Agent 建议会找第一个「没有行动、也没有子主题」的叶子主题，按钮直接把新建行动对话框的父级设到该主题（TreePlanNodeDialog 支持 initialThemeId）。
- 计划文档/里程碑/新建节点的浮层仍走 M3 AlertDialog，内容与返回语义不变。

### 8.7 Phase 5 · 响应式 / 深色 / 细节（已完成）

- 宽窗阈值改为 1180dp；窄窗自动收右栏，并把计时卡提到主列顶部，保证计时入口不消失。
- 深色渲染通过：右栏卡、树行、计时卡、标签在深色底上都能读（plan-tree-dark.png）。
- 窄窗 1100dp 渲染通过（plan-tree-narrow.png）。
- 回归：全量 :app:ui:jvmTest 绿；TreePlanRuntimeTest / TreePlanStatsTest / TreePlanRenderTest 覆盖计时、统计、三种视口。

### 8.8 v3.2 · 发丝线（2026-11-27，用户拍板「分割线也加一下」）

- 规范：components.md §7；mist-glass-desktop.md v3.2 补丁；契约 HairlineContractTest。
- 入口：TrellisCardGroup(outlined = true)（外沿 colors.edge）、TrellisDivider / TrellisVerticalDivider（分隔 colors.rule），宽度只取 tokens.hairline。
- 计划页：所有内容卡开启 outlined；指标条 4 格之间加纵向分隔；左栏底栏加横向分隔。
- 样张：component-gallery.png 增补「发丝线（v3.2）」段；plan-tree-*.png 已重渲染。

- 补充：计划页左栏改成与对话/知识库一致的「抬起的卡」底（panelTop→panelBottom 竖向渐变、12dp 外缝、卡片圆角），底栏统计文案删除。

### 8.9 三页侧栏统一 + 笔记工具栏收进编辑卡（2026-11-27）

- ListSidebar 表头改成计划页同款：kicker + 大标题 + 计数 + 右上角方形动作；删掉第二条「新建笔记」动作行，搜索框和「笔记 / 网络」分段在计划、笔记、网络三页同一高度。
- 计划页侧栏也改用 ListSidebar（不再自己写一套表头）；对话、笔记、网络、计划文档共用同一外壳。
- 笔记编辑卡右上角新增工具栏把手：默认三横线，悬停展开、点击固定；「格式」面板一并从页头移进卡内。

### 8.10 节奏 / 坚持（2026-11-29）

**结论：打卡不是手动按钮，而是「那天有专注记录」的结果；不存计数器。**

- 在场 = 有工作记录的那一天：计时结束自动记入，或手动补记。行动勾选不算专注，不给那天补点。
- 不做手动打卡：
  - 零成本的「点一下就算坚持」会把连续变成签到游戏，和「时间只负责记录投入」的模块基调冲突。
  - 线下学习没开计时，走「补记」（必须填分钟数），仍然是一条诚实的投入记录。
- 因为只读工作记录，计划库不需要新表；连续 / 坚持 / 最长连续 / 本周全部由 TreePlanStats 从日志现算。补记、删记录、调试拨日期、归档之后数字自动一致。
- 口径：
  - 连续：今天有记录就从今天数；今天还没有、但昨天有，从昨天数（当天没结束，不提前把连续打断）；今天和昨天都没有 = 0。
  - 坚持：历史有记录的天数；最长连续：历史最长连续段（和「坚持」总数不是同一量纲，标签必须写全）。
  - 归档计划：连续严格停在归档日，历史与统计保留。
- UI：右栏 RHYTHM 卡纯展示（连续大数 + 坚持/最长连续 + 4 周点阵 + 今天是否已投入），没有打卡按钮；计时入口就是上方 FOCUS TIMER。
  - 今天还没投入时提示「一次计时或补记就能接上」，不弹窗、不提醒。
  - 窄窗（收掉右栏）时卡放到指标条下面，改成统计 / 点阵 / 提示横排。
- 扩展位：
  - 工作记录本来就带节点，主题/行动可以有自己的连续（「每日听力」），不用改数据。
  - 节奏规则（每周 N 天 / 休息日）、跨计划「今天投入了几份计划」、管家读取节奏调整建议，都从同一份日志集合推导。
- 文件：派生 app/ui/.../TreePlanStats.kt；页面 app/ui/.../TreePlanPage.kt（TreeRhythmCard）；数据仍是 features/plan-tree 的 plan_work_log，无新表。
- 测试：TreePlanStatsTest.presenceComesFromWorkLogsOnly / streakKeepsYesterdayGraceAndResetsAfterGap；截图 design/refactor/plan-rhythm.png、plan-rhythm-done.png。

### 8.11 删除计划 / 主题 / 行动（2026-12-30）

- 页面入口：计划页头新增「删除计划」；主题/行动选中后出现「删除」（桌面），手机端在节点 `⋯` 菜单里也有「删除」。所有删除都走二次确认并说明影响范围。
- 删除主题：叶子主题直接删；主题里有子主题或行动时，确认流程按整棵级联删除（`cascade=true`），确认框写明子主题与行动数量。
- 删除行动/主题后，指向它们的里程碑与工作记录保留但解除关联；删除计划连同主题、行动、里程碑、工作记录和计划文档一起清掉。
- 计时保护：正在计时的计划、主题（含子项）或行动拒绝删除，提示先结束或取消计时；删除当前选中的节点会一并清掉选中引用。
- 运行时：新增 `AppRuntime.deleteTreeTheme` / `deleteTreeAction`，`deleteTreePlan` 补计时保护。
- AI 工具：新增 `delete_tree_plan` / `delete_tree_theme` / `delete_tree_action`，沿用写操作 `confirmed=true` 闸门。
- 测试：TreePlanRuntimeTest 增补叶子/级联/计时保护，TreePlanRenderTest 覆盖手机菜单删除确认，TreePlanToolsTest 覆盖删除工具与确认闸门。
