# 打卡技术设计

> 2026-12-27 · 技术方案 v1 · P6 打卡同步已接入，移动端未真机验证
>
> 产品依据为[打卡功能设计 v1.1](check-in.md)。以下先列 P0 至 P6 实现情况，其余章节保留总体设计。第 1 节描述当前代码。工程取舍与边界默认值可在原型验证后调整。

**核心选择**　两端共用一个打卡服务。每次用户操作产生一条不可变事件，SQLite 本地持久化，按事件同步。服务从有效区间、历史周期和日期事实计算结果，界面只消费卡片快照。即使删掉计划节点，也能独立打开原卡片。

## P0 实现与验证

- [命令与查询](../sdk-domain/src/commonMain/kotlin/dev/trellis/domain/checkin/CheckInService.kt)和[服务入口](../features/check-in/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/checkin/SqliteCheckInService.kt)已落地。宿主后续为每个 home 持有一个实例，注入数据库路径、today、nowMs 和节点存在性检查。生命周期及模式变更必须携带卡片 version。requestId 使用 UUID。
- [事件重放](../features/check-in/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/checkin/CheckInReducer.kt)和[日历投影](../features/check-in/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/checkin/CheckInCalendar.kt)按卡重算，摘要按业务日期缓存。暂按同日重开次日生效、中断次日最早重启执行。可从 periodStart 判断是否待生效。
- [SQLite 存储](../features/check-in/src/jvmAndAndroidMain/kotlin/dev/trellis/feature/checkin/CheckInDatabase.kt)为 v1，未知版本拒绝打开。Android 的 SQLDroid 把 `PRAGMA` 开头一律当查询：写 `user_version` 必须用 `executeUpdate`（`execute` 不读游标就不生效）；v0 初始化用 `IF NOT EXISTS` / `INSERT OR IGNORE` 幂等补建，兼容「表已存在但版本还是 0」的旧库。高水位从持久化事件最大序号重建。单实例锁覆盖校验、事务与提交后的缓存更新。exportEvents / importEvents 支持离线交换和乱序重放，unresolvedEventIds 返回待核对的 ID。P6 桌面与手机共用可选同步域。
- [服务测试](../features/check-in/src/jvmTest/kotlin/dev/trellis/feature/checkin/CheckInServiceTest.kt)使用临时路径。已验证 SQLite 事务回滚、重新打开、跨日统计、两份库离线交换等。实际断电、Android 数据库运行和网络同步仍需后续验证。

~~~sh
./gradlew :features:check-in:jvmTest :features:plan-tree:jvmTest :kernel:verifyKernelPurity
# 已配置 Android SDK 时
./gradlew :features:check-in:assembleDebug
~~~

## P1 共享卡片原型

[组件目录](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin)包含正面 CheckInCardFace、管理背面 CheckInCardBack、横竖卡背 DecorativeBack、按压手势 CardPress 与主题色。正面直接读取 P0 的 91 个日期格和五档等级。按压时显示底边进度，短按打开，移动超出阈值取消。长按 600 ms 请求确认，Enter 打开，空格确认。宿主负责保存并传回新快照，卡面不预先增加天数。

预设 8 组配色和 32 个 [Phosphor Duotone](https://github.com/phosphor-icons/core) 图标。路径来自 @phosphor-icons/core 2.1.1 的 assets/duotone，随包附带 [MIT 许可](../app/ui/src/jvmAndAndroidMain/resources/licenses/Phosphor.txt)。未知键回退到薄荷绿和书本。

运行[组件测试](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInCardTest.kt)生成的 PNG 在 app/ui/build/check-in-*.png。测试使用临时数据库与 Compose 离屏场景。正式计划页、创建和管理入口、视图转场均在后续批次接入。

~~~sh
./gradlew :app:ui:jvmTest --tests '*CheckInCardTest*' --rerun
~~~

## P1.5 光影与实体卡池原型

运行下列命令打开独立 Compose 窗口。预览入口仅在 jvmTest 中，启动时用临时 SQLite 生成样例快照，操作只影响本次预览。关闭后不保留数据。

~~~sh
./gradlew :app:ui:previewCheckIn
~~~

- 工具栏数字表示池内张数，另有一张展示卡。切换 1、3、8 张，观察最后一张完整卡背。手机模式横向浏览、向上抽，桌面模式纵向浏览、向右抽。两者都支持单击抽出、长按确认及滚轮浏览。
- [完整装饰卡背](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CardSpine.kt)的顶部或左侧保留 58 dp 标题区，余下空间绘制双色图标水印、像素和字标。每张卡按相同尺寸绘制，后来的卡片自然遮住前一张。最后一张没有遮挡，滚动范围额外计入它的完整宽度或高度。
- [卡池](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInPool.kt)原型固定为 336 × 256 dp。拖动初期保持原绘制层级，出槽后翻转，旧卡回到原序列中。松手不足行程 22% 回弹。卡面采用两层阴影和约 1.25 dp 的半透明底边，按压时阴影和底边收缩。
- [测试](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInPoolTest.kt)用离屏场景验证。原型用于评审卡片、方向和手感，正式页面布局、大列表虚拟化、惯性吸附与业务接线留给后续阶段。

## P2 桌面收藏墙

- [PlanWorkspace](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/PlanWorkspace.kt) 在两套计划后端之外提供「学习计划 / 打卡」分段。收藏墙按窗口宽度分列，按名称搜索。长按确认今天，单击打开详情。清空搜索后可进入「整理」，拖到可见目标卡上松手保存顺序，整理时禁用打卡和详情手势。
- [CheckInPanel](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInPanel.kt) 暂用弹窗承载详情、编辑、规则、归档与重新开启。历史月历先选日期，再显式确认操作。持续模式可记录中断和重新开始。P3 复用这里的历史月历和管理入口。
- [CheckInRuntime](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInRuntime.kt) 首次访问时打开 `<home>/check-ins/check-in.db`。恢复窗口焦点、模拟日期变化及跨日时刷新。命令携带预期日期和已有卡片版本。退出或清空全部数据前关闭数据库。
- [CheckInWorkspaceTest](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInWorkspaceTest.kt) 使用隔离目录和固定日期。运行 `./gradlew :app:ui:jvmTest --tests '*CheckInWorkspaceTest*'` 验证表单、历史操作、跨日、重排及重启，在 `app/ui/build/check-in-*.png` 查看离屏截图。

## P3 桌面卡池

- 收藏墙与详情通过 Compose SharedTransitionLayout 按卡片 ID 匹配正面。LazyGridState 和搜索词保留在视图切换层之外。返回时恢复原浏览位置，当前卡在原视口以外时以淡入淡出过渡。
- [DesktopDetail](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/DesktopDetail.kt) 根据内容区尺寸排版。多卡时宽度达到 1060 dp 展开月历，低于 736 dp 或高度不足 396 dp 时收起侧边卡池。单卡直接展示，宽度达到 750 dp 可展开月历。折叠后通过「历史记录」弹窗完成同样的操作。
- [CheckInPool](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInPool.kt) 复用抽卡动画，只组合窗口附近的卡背与正在交换的卡片。左右键、前后按钮切换相邻卡，滚轮和上下拖动只浏览卡池。换卡后按 ID 重建月历选择，避免沿用上一张的日期操作。Esc 优先翻回正面，再返回收藏墙。
- 运行 CheckInWorkspaceTest 和 CheckInPoolTest，检查离屏截图 `app/ui/build/check-in-detail.png`、`check-in-detail-back.png`、`check-in-history.png`。独立预览任务仍保留，用于单独调试抽卡手感。

## P4 桌面计划树关联

- [TreePlanPage](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/TreePlanPage.kt) 的计划根、递归主题和行动三种行共用标题手势和「打卡」入口。桌面和手机树版都通过 TreeCheckIns 提供关联入口。旧计划页保留独立打卡。首次进入桌面树版计划页时加载卡片，按直接关联建立索引，不继承父节点的关联。
- [CheckInLinks](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInLinks.kt) 支持从节点搜索、关联、解除、直接确认或创建并关联。创建和初始关联使用同一条 Create 命令。从卡片管理进入「关联计划」后按树快照解析路径，删除或归档目标显示暂不可用，仍可解除。解绑不删除历史。
- [TreeCheckIns](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/TreeCheckIns.kt) 只拦截关联标题的长按。600 ms 后单卡直接请求确认，多卡浮层保留已签、休息和中断状态。使用工作区坐标统一绘制和命中，初始点与卡片错开，边缘停留可滚动。松手再次命中可确认项才提交，空白处、Esc、失焦或窗口尺寸改变均取消选择。
- [CheckInRuntime](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInRuntime.kt) 在创建关联、添加关联和带来源确认前重读计划快照，校验计划可用、节点类型和 ID。打卡服务校验日期、卡片版本和直接关联。两个数据库独立，计划变更与打卡提交不构成跨库事务。入口不修改完成状态、计时或里程碑。
- [CheckInLinkTest](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInLinkTest.kt) 使用临时目录中的树和打卡库，覆盖深层路径、同名节点、计划归档、失效引用、长按与滑选。截图见 `app/ui/build/check-in-tree-picker.png`、`check-in-tree-links.png`、`check-in-card-links.png`。

## P5 移动端打卡（未真机验证）

- [PhoneApp](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/mobile/PhoneApp.kt) 的「计划」页签通过 [PhonePlanWorkspace](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/PhonePlanWorkspace.kt) 提供「学习计划 / 打卡」分段。共用 CheckInRuntime、应用时钟、历史月历和编辑面板。手机当前卡 ID 只在本次运行保留，清空数据时复位。
- 展示区横滑或点箭头换卡，点击正面翻到管理背面。下方卡池左右滑动只浏览卡背，点击或上抽切换。共用 CheckInPool 的单一绘制层，按可视窗口裁掉远处卡背，使用手势速度估计松手后的滑行距离并吸附。上抽未达 22% 行程回弹。长按达标后继续消费手势直到抬手，避免同时触发换卡。
- 多卡时按可用宽高调整卡池比例，展示区剩余高度不足 462 dp 时保留单卡和箭头，纵向可滚动。单卡无空卡池。「全部」提供搜索、归档、上移和下移，返回可继续查看选中卡片。系统返回键先退出背面或列表。
- 计划根节点在「＋」菜单、主题及行动在「⋯」菜单提供关联入口。窄窗口的多卡浮层选择按压点上方或下方的较大空间，原地松手取消。
- [CheckInPhoneTest](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInPhoneTest.kt) 在临时数据目录渲染 PhoneApp，使用 390 × 844 和 834 × 1112 窗口。运行 `./gradlew :app:ui:jvmTest --tests '*CheckInPhoneTest*' :app:mobile:assembleDebug`，截图在 `app/ui/build/check-in-phone-*.png` 和 `app/ui/build/check-in-tablet-page.png`。JVM 离屏触控测试不覆盖 Android 系统输入法、物理设备触摸或 SQLDroid 运行时。

## P6 打卡同步

- [CheckInSyncDomain](../sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/CheckInSyncDomain.kt) 通过 [CheckInRuntime](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/checkin/CheckInRuntime.kt) 读写同一个 SQLite 服务。配置域为 `check-ins`，默认关闭。远端保存原始事件，包括卡片说明和历史，关闭开关不会清除远端副本。
- 每台设备只发布自己的索引。扫描所有设备索引取事件并集，同 ID 不同内容、意外删除和非法事件隔离到 `sync/conflicts/check-ins/`。异常索引停止该域。有效事件批量导入，校验失败时拆分定位，入库后刷新卡片。无法重放的事件保留并报告待核对数量。缺失的前置事件到达后重新计算。
- [CheckInSyncTest](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInSyncTest.kt) 使用临时目录和本机回环 HTTP 账号服务。覆盖并发同日确认、两端同时撤销、离线新增确认、失败重试、异常隔离与本地库恢复。没有使用生产账号或真实数据。
- [CheckInVolumeTest](../app/ui/src/jvmTest/kotlin/dev/trellis/app/checkin/CheckInVolumeTest.kt) 默认跑两张卡。执行 `TRELLIS_VOLUME=1 ./gradlew :app:ui:jvmTest --tests '*CheckInVolumeTest*' --rerun` 可运行百卡测试，耗时和堆内存池峰值之和见测试 XML 的 CHECKIN_VOLUME 行。内存传输不代表公网速度，各内存池峰值之和也不是同一时刻的进程占用。

本机 JVM 回归样本包含 100 张卡、36,500 次确认和 100 条创建事件。一次运行中，冷开库并生成卡片耗时 240 ms，内存传输拉取及重放 605 ms，单次追加 1 ms，再同步一条新增事件 185 ms。测试进程各堆池峰值之和为 330 MiB。这是单次观测，未测 Android 真机内存。

## 1. 现有入口与限制

| 现有代码 | 对实现的影响 |
|---|---|
| [TreePlan.kt](../sdk-domain/src/commonMain/kotlin/dev/trellis/domain/plan/tree/TreePlan.kt) | 使用 TreePlanId 和 PlanNodeRef(kind, id)，根节点 id 等于计划 id。关联不引用周计划 occurrence |
| [AppRuntime.kt](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/AppRuntime.kt) | createForLaunch 根据 TRELLIS_PLAN_TREE 和 useLegacyLearningPlans 选择后端。树库可能打开失败，不能把独立打卡服务的初始化放到树库成功分支内 |
| [AppScreen.kt](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/AppScreen.kt)、[PhoneApp.kt](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/mobile/PhoneApp.kt) | 两端分别进入 TreePlanScreen 或旧 PlanScreen / PlanPage。将「学习计划 / 打卡」分段放在分支外，旧版仅保留独立打卡，节点入口限定树版 |
| [TreePlanPage.kt](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/TreePlanPage.kt) | TreeRootRow、TreeThemeBranch、TreeActionRow 已处理点击和子控件。只给标题命中区增加关联手势，保留子控件优先级。现有里程碑相关代码不接入 |
| [TrellisSyncService.kt](../sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/TrellisSyncService.kt)、[SyncConfig.kt](../sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/SyncConfig.kt) | 默认装配 notes 和 plan-docs，按需增加 check-ins。同步计划文档不会复制计划树 SQLite。另一端可能只有关联 ID，无法解析节点 |
| [SyncEngine.kt](../sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/SyncEngine.kt) | 按 key 比对本地内容、远端 head 和 baseline。已同步 key 从本地消失会被视为删除。不能用整库或整卡 JSON 作为一个 key |

## 2. 模块与接口

在 [settings.gradle.kts](../settings.gradle.kts) 加入 `:features:check-in`，在 [app/ui/build.gradle.kts](../app/ui/build.gradle.kts) 接入。参照 [plan-tree 的源集与驱动配置](../features/plan-tree/build.gradle.kts)。不改 kernel 的领域词汇。

- `:sdk-domain` 的 `domain/checkin/` 放稳定 ID、命令、只读结果和 CheckInService 契约。日期在契约中统一为已校验的 ISO 字符串，时间戳为 UTC 毫秒。
- `:features:check-in` 的 `jvmAndAndroidMain` 放 CheckInReducer、CheckInCalendar、CheckInDatabase、SqliteCheckInService。用 java.time.LocalDate 做日历运算。桌面 sqlite-jdbc，Android SQLDroid。复用计划节点值类型，不依赖计划库连接。
- `:app:ui` 的 `jvmAndAndroidMain` 新增 CheckInRuntime、CheckInSyncDomain 和共享卡片组件，桌面与移动端分别持有导航、布局和手势状态。AppRuntime 负责装配、关闭、数据区切换和通知刷新。
- `:sync` 只增加可注入的域和配置项。由宿主把适配器传给 TrellisSyncService，保持同步模块独立于打卡业务。

### 2.1 命令与查询

| 操作 | 输入与约束 | 成功结果 |
|---|---|---|
| Create | 名称、模式、开始日、周期、图标键、颜色键、说明、初始关联。开始日 ≤ 今天。指定星期集合非空 | 原子创建卡片和首段，放到末尾 |
| Edit / ChangeMode | 编辑元数据。已有记录禁止换模式。持续区间本身算记录，确认记录即使撤销也保留审计事实 | 仅改允许的字段。无记录切换时原子初始化相应规则 |
| Schedule | 仅每日确认，保存操作日的次日为生效日 | 追加规则版本。当日再次修改覆盖同一生效日的前一版 |
| Confirm / Backfill | 目标日、来源、卡片 ID。确认仅今天，补签仅过去有效应签日。持续模式只允许对有效的今天主动确认 | 新增日期事实，重复返回 AlreadyConfirmed |
| Undo | 指定日期和用户当前看到的有效确认事件 ID 集合 | 撤回已知确认，保留原事件。持续模式只去掉主动确认标记 |
| Interrupt / Restart | 仅持续模式。中断日不计，重启创建新段 | 中断期间保持卡片可见，提供「重新开始」入口 |
| Archive / Reopen | 归档关闭有效段，重开创建新段 | 旧段统计保留，当前连续从新段起算 |
| Link / Unlink | 完整的计划 ID、节点类型、节点 ID | 仅更新关联。无效节点不可新建关联，已有悬空引用可手动解除 |
| Move | 指定卡片和插入锚点 beforeId，空表示末尾 | 更新全局顺序，过滤视图也按同一顺序展示 |

每个写请求携带 requestId，重试沿用同一值。提交时再次检查当前日期、段、关联和目标状态。过午夜时取消过期手势并提示重试。写入结果区分成功、已处理、规则拒绝、状态过期、存储失败。拒绝时不写事件。

查询提供按顺序的卡片摘要、单卡指定月份、按节点反查活跃卡片及归档列表。摘要包含名称、图标、连续、累计、最长、今日状态、当前段、近 13 周日期格。月历逐日返回应签、达成、补签、主动确认和可撤销的事件 ID。状态用枚举和标记表达，颜色由 UI 决定。

## 3. 本地存储与恢复

建议路径 `<home>/check-ins/check-in.db`。独立数据库使计划库不可用、归档或清理计划时仍能读取坚持记录。按[时间规范](time-conventions.md)注入业务时钟。第一版采用以下最小结构。

~~~sql
CREATE TABLE checkin_event (
    event_id TEXT PRIMARY KEY NOT NULL,
    card_id TEXT NOT NULL,
    logical_seq INTEGER NOT NULL,
    actor_id TEXT NOT NULL,
    kind TEXT NOT NULL,
    business_date TEXT NOT NULL,
    occurred_ms INTEGER NOT NULL,
    wire_json TEXT NOT NULL
);
CREATE INDEX checkin_by_card
    ON checkin_event(card_id, logical_seq, actor_id, event_id);
CREATE TABLE checkin_meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL);
~~~

- 事件 ID 使用全局唯一的请求 UUID。wire_json 保存带 schemaVersion 的完整 UTF-8 信封及载荷，包括索引字段、段 ID、目标日期或生效日等。索引列从信封派生。入站保留原字节对应的文本，避免重新序列化改变同步内容。相同 ID 不同内容报冲突。
- actor_id 是本安装实例标识。logical_seq 取本地已观察最大值加一，入站同步更新高水位。按 (logical_seq, actor_id, event_id) 稳定排序。顺序用于处理并发，业务日期只来自事件显式字段。跨端不以同步到达时间改写历史。
- 一个服务写队列串行处理本地和远端操作。事务内校验、插入事件、更新高水位，提交后发布不可变快照。取消或失败回滚。单事件承载创建及初始关联，避免半张卡。重复 requestId 核对原请求并返回原结果。
- 启动按版本迁移，使用 PRAGMA user_version，升级前备份，失败保留旧库并禁写。损坏、未知版本和无法打开都显示可恢复错误，禁止静默重建空库并同步。关闭或切换 home 前先停止订阅、等待写入并关闭连接。调试清理需显式覆盖打卡库及对应同步基线，区分本机清理和跨端删除。
- P0 暂不持久化统计副本。冷启动一次重放，按卡缓存段、规则、日期事实及节点反向索引。日常只重算被修改的卡片，移动卡片仅更新顺序。批量拉取后合并刷新。持续模式不逐日落库。

## 4. 从事件计算日期和统计

### 4.1 两层计算

1. **重放事实**。构造每张卡的生效段、按生效日排序的星期规则、确认集合、撤销引用、关联及顺序。每段有稳定 ID，采用左闭右开区间。持续中断以中断日为排除端点。归档建议以次日为排除端点，立即禁止新写入。同日重开建议从次日计，避免重复计算。若间隔至少一天，重开当天即生效。段内的周期变更不切断连续。
2. **按日期取值**。给定应用内今天，从起始日到今天遍历有效日期，跨段清零当前连续。每天只查该日有效的规则与事实。每日模式回填起始日只扩大可补签范围。持续模式起始日即为第一天。禁止按毫秒差除以 24 小时推算天数。

~~~text
累计 = 最长 = 连续 = 0
对每一段（按开始日顺序）：
    连续 = 0
    观察日 = 已归档段的归档日或今天（取较早者）
    对段内不晚于观察日的每一天 d：
        若为每日确认且 d 不是应签日：标为休息，跳过
        若为持续有效日，或 d 有未撤销的确认：
            连续 += 1，累计 += 1，最长 = max(最长, 连续)
            当月计数[d 所在月] += 1
            等级[d] = [1, 3, 7, 14, 30] 中不大于连续的阈值数量
        否则若 d 早于观察日：标为漏签，连续 = 0
        否则：标为待确认，保留连续
中断且尚未重启：当前连续 = 0
归档：保留归档时的段末值，后续日期不参与计算
~~~

对已结束段，最后一天的待确认状态不能随之后的日历推进改写归档展示。建议单独保存归档时的观察日，按该日重算封存段。有效段不重叠。重启未到生效日时显示「明日开始」，当前连续为 0。补签和撤销从整卡重算开始，最长可能降低，不能只增不减。

热力图从本周一向前 12 周，到本周日共 91 格。列为相距整周数，行为 ISO 星期减一。先算完整历史再裁显示窗口，避免首列颜色从浅色重启。未开始、未来、休息、漏签、未确认不占五档。累计值去重键为 (cardId, targetDate)。

### 4.2 固定时钟验收向量

| 输入 | 预期 |
|---|---|
| 周一、三、五应签，周一三已签 | 周五当天未签仍连续 2。周六为 0，累计 2。补周五变 3，撤销回 0，最长回 2 |
| 连签 30 天，撤销第 15 天 | 累计 29，最长 15，当前 15。补回后第 30 天恢复第五档 |
| 周二改每天为仅周五 | 周二仍应签，周三开始新规则。更改不能消除周二漏签 |
| 回填周一，今天周四 | 无确认的每日模式累计 0，持续模式累计 4。周四主动确认再撤销仍为 4 |
| 持续模式周四中断，周五重启 | 周四不计，周五连续 1，累计 4，最长 3 |
| 连续 100 天跨年，窗口只显示 13 周 | 跨年周首日仍为周一，第一格按此前历史取色，末格第五档 |

## 5. 多端同步与并发

### 5.1 传输路径

1. 在 SyncConfig 增加 `check-ins` 支持项，桌面设置与移动端账号同步页提供开关。建议现有配置保留原域集合，明确选择后才上传打卡内容。更新 AppRuntime.applySyncConfig 的空集合回退，防止保存其他设置时丢失这一域。未提供打卡服务时显式提示不可用。
2. 宿主实现 [SyncDomain](../sync/src/jvmAndAndroidMain/kotlin/dev/trellis/sync/SyncDomain.kt)。scanLocal 从一致读快照返回 eventId → 原始信封字节。不同设备确认同一天会产生两个独立 key，业务层只计一天。撤销、解绑、归档均追加事件，绝不物理删除旧 key。
3. applyRemote 校验 UUID、版本、大小、字段、key 与 eventId 一致，再幂等写入。事件可能早于创建或前置事件到达，保留并在依赖齐全后重放。未知版本、同 ID 异内容、意外墓碑隔离并提示，禁止把 JSON 当作笔记冲突直接覆盖。同步冲突面板需识别该域。
4. 在 AppRuntime.syncNow 结束后按实际入库的卡片集合刷新，即使本轮部分失败也刷新已提交数据。拉取时与本地写入共用服务队列，远端网络等待期间不占数据库锁。同步只交换事实，不同步展开卡、搜索、滚动位置或缓存。
5. 关联只同步稳定引用。本地没有对应计划时显示「关联计划暂不可用」，保留引用，允许继续打卡或手动解绑。计划数据恢复后按 ID 重新解析，禁止按同名节点猜测。**跨设备还原整棵计划树不在本次范围内。**

### 5.2 合并规则建议

| 并发情形 | 确定性处理 |
|---|---|
| 两端确认同一天 | 所有未撤销确认组成集合，非空算一次。任一正常确认存在时显示正常签到，只有补签时显示补签 |
| A 撤销，B 离线新增确认 | 撤销仅移除其明确引用的事件。未见过的 B 确认保留，合并后仍达成，刷新后可再次撤销 |
| 并发编辑 | 仅修改请求携带的字段。相同字段、同一生效日的周期或同一条关联按稳定事件顺序取最后有效值 |
| 并发归档、重开和中断 | 命令携带预期段 ID 和生命周期版本。同一前置状态只接受首个有效迁移，其余记录为待核对。按目标日判断离线确认是否属于该段，禁止自动复活已归档项 |
| 已换模式后收到旧模式离线记录 | 保存原事件，标记冲突，展示可核对的日期，不把旧确认转成持续区间。换模式与已有事实冲突时优先保护历史 |
| 同时排序 | 按稳定事件顺序重放 Move，自身作为锚点时忽略，否则先移除自身再插到目标前。锚点失效则放末尾。只在用户明确排序时写入 |

打卡域直接比较不可变事件集合，不使用文件域的删除推断与 baseline。本地缺失的记录从远端恢复。先写内容对象，再发布本设备索引。索引提交失败时，下轮仍会发现未发布事件。远端读写期间不持有本地数据库锁。当前每轮仍扫描全部事件，首次上传逐个写入内容对象，大批历史通过公网同步时可能较慢。

## 6. 页面、手势和动画

### 6.1 状态划分

- CheckInRuntime 对外提供只读 StateFlow，包含按 ID 索引的卡片、顺序、关联反查、今天、加载与错误。日历计算在后台执行。UI 更新以提交结果为准，受影响组件使用 cardId 作稳定 key。
- 页面本地保存当前视图、选中 ID、搜索、首个可见 ID 与偏移、正背面及操作中的指针。切换视图不改业务排序。有活跃卡时卡池始终展开一张，首次选第一张，当前项归档后优先选下一张，再选上一张。无结果时区分空库、搜索无匹配和加载失败。
- 共享 CheckInCardFace、CheckInCardBack、DecorativeBack、CheckInHeatmap 和 IconRegistry。抽取使用装饰卡背，翻面管理使用功能背面。图标键和色板键跨端一致，缺失时有默认图标。双色素材在收录前记录来源和许可证。
- 订阅应用日期变更，在恢复前台、跨日、时区或调试日期改变时重新查询。日期作为显式输入，不能在卡片重组时各取一次系统时间。

### 6.2 一次按压只归一个动作

| 状态 | 进入条件 | 退出与结果 |
|---|---|---|
| Pending | 按下，记录 cardId、目标日期、坐标与单调时间 | 短按松开触发点击。超出平台移动阈值先锁方向；超过长按阈值后不再执行点击 |
| Scrolling / Extracting | 手机横滚上抽，桌面纵滚右抽 | 滚动不换卡。抽取达标提交选中 ID，未达标回原位。整理模式单独处理排序 |
| Pressing | 仍在命中区，按压进度增长 | 起点决定倾斜方向，建议 600 ms、下沉 3 dp、最大 2–3°。取消、失焦或离开立即回弹 |
| Selecting | 节点长按达到阈值且关联多张 | 浮层用窗口坐标命中。初始位置不落在卡上。松手再次校验关联，仅提交有效目标。空白、Esc、失焦取消 |
| Committing | 卡面或单关联达到阈值，或多卡松手选中 | 同卡同日禁重复提交，成功更新，失败恢复，释放后不再派发点击 |

建议 Pending 时即可提供轻微下沉，约 150 ms 开始显示进度，介于短按和确认之间松手只取消。手势方向未锁定时保留父级滚动，子控件先消费。键盘和读屏提供明确的「确认今天」「抽取」「撤销」动作，减少动态效果时直接切换。已签卡再次长按不切换成撤销。

### 6.3 双端布局

**桌面 P2–P3**　收藏墙按可用宽度决定列数，保留七行方格。单击前保存滚动锚点，通过同一 cardId 的起止边界做缩放转场。详情左栏卡池、中间卡、右栏月历，空间不足先折叠月历。侧栏滚轮独立，点击或右拖切换。返回先恢复锚点，再还原偏移。卡片已移除时选最近可见邻项。

**移动 P5**　上方展示，下方横向堆叠卡背。抽取和归位在同一父层中按卡片 ID 绘制，避免重复和裁切。上移出槽、逆时针旋转 90° 并翻转 180°，临近侧边切换内容。旧卡回到原顺序。展示区左右切换与卡池滚动分离。窗口改变、手势取消、卡片被归档时清除临时层并恢复唯一选中项。

## 7. 开发顺序与验收

| 批次 | 交付范围 | 进入下一步前的证据 |
|---|---|---|
| P0 | 契约、SQLite、事件重放、日历、服务和临时目录测试 | 第 4 节全部向量通过。断电前后事务、幂等、重复乱序、跨年与夏令时测试。关闭重开同快照，失败不产生空库同步 |
| P1 | 共享卡面、双色图标、色板、热力图、按压反馈 | **实际运行视觉评审**。同数据对照样片，测长标题、深浅主题、缩放、误触、键盘和触屏。确认卡片比例后再批量铺开 |
| P2 | 计划分段、桌面收藏墙、新建、编辑、补签、撤销、归档和重启 | 独立使用闭环。0、1、30 张卡，重排和重启后顺序稳定 |
| P3 | 桌面卡池、月历、视图转场 | 从第三屏打开、切换、返回，位置恢复。窄窗口仍可管理 |
| P4 | 树节点入口、管理关联、单卡与多卡选择 | 根、深层主题、行动均可操作。滑出取消，删除节点不丢历史，勾选和计时回归通过 |
| P5 | 手机卡池、翻转、背面、紧凑布局与计划入口 | 390×844 与 834×1112 预览，验证抽取、滚动和取消。预览不能替代 Android 真机测试 |
| P6 | 同步域、错误恢复、性能与整体验收 | 两个隔离 home 经文件夹和 HTTP 分别验证。离线并发、失败重试、重复同步后结果一致，原同步域无回归 |

**测试入口（模块建成后）**　P0 运行 `./gradlew :features:check-in:jvmTest`，后续按范围运行 `./gradlew :app:ui:jvmTest :sync:jvmTest` 和 `./gradlew check`。编译前按仓库约定确认桌面开发实例已关闭。运行样例使用隔离的 TRELLIS_HOME，不读写真实用户数据。

**P0 首个可验收切片**　先用固定时钟实现「创建周一三五晨跑 → 确认周一、周三 → 周五漏签 → 周六补签 → 撤销 → 关闭重开」。同一事件集重复导入和乱序导入得到相同统计，再扩展持续区间与跨端场景。
