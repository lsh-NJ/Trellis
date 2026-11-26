# 桌面 UI 重构方案：把「雾面玻璃」落进直写界面

版本 1.0 · 2026-11-24 · 配套规范 [mist-glass-desktop.md](mist-glass-desktop.md)

> 结论先行：**直写部分不需要重画**。项目里已经有一层令牌（[TrellisTokens](../app/ui/src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop/TrellisTokens.kt)），1043 处在用；真正的活是三件事——**补角色、换填、上浮组件**。插件侧走 MaterialTheme 投影，换填即跟随。

---

## 1. 现状（数字都是我数出来的）

### 1.1 体量

| 项 | 数值 |
|---|---|
| 直写 Compose 源码 | 约 40 个文件；七个主屏（任务/计划/知识库/对话/活动/设置 + 二级页） |
| 令牌使用点 | **1043 处**，分布在 38 个文件 |
| 插件渲染层 | `ui-kernel` 2094 行，其中 `DynamicSlotView` 有 **84 处**直接用 `MaterialTheme` |

### 1.2 令牌层已有的东西

`TrellisTokens(colors, type, space, radius, rows)`，经 `LocalTrellisTokens` 下发：

| 组 | 现有角色 |
|---|---|
| 颜色（19） | `bg / surface / sunken / ink / ink2 / ink3 / rule / ruleStrong / accent / onAccent / accentSoft / onAccentSoft / mark / onMark / dayDone / onDayDone / danger / warn / ok / info` |
| 字级（9） | caption 11/16 · meta 12/18 · control 13/20 · body 14/22 · title 16/24 · page 20/28 · stat 28/34 · read 16/28 · code 13/20 |
| 间距（7） | 4 / 8 / 12 / 16 / 24 / 32 / 48 |
| 半径（4） | control · card · overlay(12) · pill |
| 行高（4） | compact 32 · standard 40 · comfortable 48 · active |

而且已经有**三道闸门**（`TrellisTokensTest` 里的 `themeProblems / extraProblems / chromeProblems`）：主题包配色不达标就测试失败。这是现成的防回归设施。

### 1.3 但离规范还差这些

| 规范要求 | 现状 | 差在哪 |
|---|---|---|
| 底是**渐变**（明度差 ≤8%） | `colors.bg` 单色 | 缺 `bgTop / bgBottom` |
| **三级线**（edge / divider / line-strong） | 只有 `rule / ruleStrong` 两级 | 补 `edge`；语义要拆开 |
| **浮层面** surface-2 | 无独立角色 | 新增 `surfaceRaised` |
| **状态位移**（hover 5% / press 10%） | 无 | 新增 `state.hover / state.press` |
| 字级 18 / 26 | title 16、page 20 | 改值 |
| 行高 32 / 36 | compact 32、standard 40 | standard 改 36 |
| 半径 8 / 10 / 12 / 14 / 16 | 4 档且无阶梯命名 | 补阶梯 |
| 描边 0.5px | `hairlineFor()` 只调**颜色**，不调宽度 | 宽度改 0.5.dp |

### 1.4 设置页（样板）的密度

| 指标 | 数值 |
|---|---|
| `tokens.*` | 38 |
| `MaterialTheme.colorScheme` | 15 |
| `.dp` 字面量 | 96（多为布局宽高，不是视觉决定） |
| `RoundedCornerShape` | 7 |

**约七成已经走令牌。** 这就是为什么它能当样板：剩下的三成正好是"漏"的部分。

### 1.5 手机端不受影响

`app/mobile/` 自带 `PhoneTheme.kt`，**0 处**使用 `tokens.*`。令牌在 `jvmAndAndroidMain` 里编译共享，但手机视觉不动——**只要求编译通过**。

---

## 2. 直写部分到底难在哪

不是"没人用令牌"，而是三个漏：

1. **角色不够** → 界面只能自己编：浮层用什么面？聚焦环多粗？悬停叠多少？令牌里没有，作者就手写 `MaterialTheme.colorScheme.primary.copy(alpha = .5f)`。
2. **值不对** → 令牌里有，但是旧规范的值（page 20、standard 40、单色底）。
3. **零件重复** → 每个屏各写一遍行/按钮/输入，改一屏不会带动另一屏。

对应三招：**补角色 → 换填 → 上浮**。

---

## 3. 三招

### 3.1 下沉：补 + 换

令牌是**唯一**放视觉决定的地方。做法：在 `TrellisTokens` 上加角色，值来自规范附录 A。

新增/改动清单（只列变的）：

| 令牌 | 新值 | 用途 |
|---|---|---|
| `colors.bgTop / bgBottom` | `#EFF6FC / #DCE9F6`（暗 `#1F2A34 / #151E26`） | 页面底渐变 |
| `colors.surfaceRaised` | `#FFFFFF / #313C47` | 对话框、菜单、提示条 |
| `colors.edge` | 6% / 5% 墨 | 卡外沿（只锐化） |
| `colors.rule` → 语义改为 `divider` | 10% | 同色相接 |
| `colors.ruleStrong` | 18% | 结构边界 |
| `state.hover / state.press` | 5% / 10%（暗 6% / 12%） | 叠加层 |
| `type.title` | 16 → **18/25** | 卡片标题 |
| `type.page` | 20 → **26/33** | 页标题 |
| `rows.standard` | 40 → **36** | 列表行 |
| `radius` | 补 8 / 10 / 12 / 14 / 16 五档命名 | 容器层级 |
| `hairline` | 1.dp → **0.5.dp** | 发丝线 |

> `read`（16/28）**保留**：它是知识库长文专用档，规范 §7.2「内容/阅读」允许放大到 16–17。这是刻意的例外，不是遗留。

**与 ui-kernel 怎么共用同一份令牌**

插件渲染层不直接依赖 `TrellisTokens`（那是 app/ui 的内部类型）。共用靠两条既有通道：

1. **MaterialTheme 投影**：`AppTheme` 里的 `typographyFor(chrome)` 与 `colorScheme` 本来就由令牌生成，`DynamicSlotView` 里那 84 处 `MaterialTheme.typography/colorScheme` 自动跟随——**换填令牌 = 插件文字与颜色一起换**。
2. **三个 CompositionLocal**：`DynamicCardStyle`（圆角/描边/填充/硬阴影）、`ExtraColors`（数据与状态色）、`AppFontFamilies`（字族）。卡片外壳由宿主画，插件只决定内容。

所以插件侧在 P0 之后基本"免费"跟随，P4 只剩一件事：给卡片外壳接上三级线（现在它只有"有边/无边"两态，没有 `--edge` 的语义）。

### 3.2 上浮：组件

`Chrome.kt` 已有 25 个零件（`ChromeButton / ChromeCheckbox / ChromeTextField / ChromeSegmented / ChromeSecondaryHeader`…）。样板页要补的是**设置页专用、但全站复用**的六个：

| 组件 | 规范条款 | 备注 |
|---|---|---|
| `SectionCard` | §3.5 分组卡 | 区段标题 11/600 + 卡 + 行 |
| `SettingRow` | §3.3 列表行 | 标题 + 弹性 + 右侧控件槽 + 可选说明 |
| `TrellisSwitch` | §3.3 开关 | 40×24，Tab 可聚焦、空格切换 |
| `TrellisSegmented` | §3.3 分段 | ≤4 项，←/→ |
| `TrellisField` | §3.3 输入 | 32 高，聚焦 1.5px 强调边 |
| `DangerConfirm` | §3.3 / §4.8 | 宽 380，主按钮在右 |

这六个零件做完，其余五页的"行 + 开关 + 输入"就不该再各写一遍。

### 3.3 堵漏：把漏点固化掉

P0 先出一张**漏点清单**（脚本扫描，不靠眼看）：

| 扫描项 | 实测（desktop + kernel） | 目标 |
|---|---|---|
| `Color(0x…` 字面量 | **25**（10 + 15） | 只允许出现在 `ExtraColors` 与调色层 |
| `fontSize = …` | **21** | 0（一律读 `tokens.type.*`） |
| `RoundedCornerShape(…dp)` 内联 | **119**（110 + 9） | 只允许 `tokens.radius.*` |
| `.border(n.dp)` | **60**（55 + 5） | 一律 `tokens.hairline` |
| 行高字面量 | **1** | 行容器读 `rows.*` |
| **合计** | **227** | — |

实测已跑，明细见**附录 A**。结论：量级确实是三位数，但大头（圆角）里 65 处是微装饰，真正要人判断的约 60 处，其余机械替换。

---

## 4. 分批

| 批 | 内容 | 为什么这个顺序 | 粗估 |
|---|---|---|---|
| **P0** | 令牌补角色 + 换填 + 漏点扫描 + `skin` 开关 | 先让"唯一来源"正确，后面每屏才知道该长什么样 | 1–2 天 |
| **P1** | **设置页**样板 + 六个组件 | 你定的；零件长出来后其它页不再各写一遍 | 2–3 天 |
| **P2** | 外壳：`AppScreen` 导航壳 / 页头 / 状态栏 + `ListSidebar` | 外壳是七个屏共用的，先改一处全站对齐 | 1–2 天 |
| **P3** | 业务页逐页：知识库 → 计划 → 活动 → 对话 | 从"结构最规整"到"交互最重"，风险递增 | 每页 0.5–1.5 天 |
| **P4** | 插件侧收尾（`DynamicSlotView` 卡片外壳接三级线）+ 规则固化 | 插件跟随投影，收尾只需对齐卡片外壳 | 1 天 |

**P0 的开关**：`UiPrefs` 加 `skin: "classic" | "mist"`，默认 classic。这样 P0 合入后可以逐屏开，出问题一键回退，而不是七个屏同时变样。

---

## 5. 每批的验收（同一套，不许口头过关）

1. **编译 + 单测**：`./gradlew :app:ui:test :ui-kernel:test`
2. **令牌对表**：`TrellisTokensTest` 断言规范值（字号/行高/半径/行高）+ 对比度闸门（正文 ≥7、次级 ≥4.5、弱 ≥3、环 ≥3）
3. **漏点扫描**：字面量数量不得高于上批基线，且新增代码为 0
4. **截图对照**：用现有 `take_screenshot` 出图，对照规范 §7.4 清单逐条打勾
5. **回归冒烟**：七个入口各开一次（`TRELLIS_TAB` 可直落各页），不崩不白屏

---

## 6. 防回归

| 手段 | 具体 |
|---|---|
| **测试即规范** | 把规范附录 A 的数字写进 `TrellisTokensTest`；改令牌不改测试 = 测试红 |
| **静态禁令** | 新增 `UiLiteralScanTest`：扫 `app/ui/src`，`Color(0x` / `fontSize =` / 内联 `RoundedCornerShape` 超白名单即失败 |
| **开关** | `UiPrefs.skin` 可回退；P0 后默认仍 classic，逐屏开 |
| **截图基线** | 每批落 2× 截图到 `docs/design/refactor/`，下批比对 |
| **闸门复用** | 已有的 `themeProblems`/`extraProblems` 继续管第三方主题包，别绕过 |

---

## 7. 允许不套规范（例外清单）

这些地方**按自己的语义取色/排版**，规范只约束它们和界面的接缝：

| 区域 | 为什么例外 | 边界 |
|---|---|---|
| Markdown 渲染与编辑器 | 自绘文本投影、代码高亮、公式块；颜色是语法语义不是界面层级 | 外面那层卡/栏仍走令牌 |
| 知识网络 Canvas | 图形语言（节点/边/聚焦），密度与缩放自定 | 浮窗、面板走令牌 |
| 周像素拼图 | 数据可视化，颜色承载完成度语义 | 外框与周刻度走令牌 |
| 第三方主题包（L2） | 插件贡献配色，宿主只校验（`themeProblems`） | mist 是默认皮肤，不是唯一皮肤 |
| 插件卡片内部 | 插件只决定内容，宿主画外壳 | 外壳走令牌 |
| 图表 / 沉浸内容 | 规范 §1.4 已声明可偏离 | 偏离要写代价 |

---

## 8. 风险

| 风险 | 应对 |
|---|---|
| 令牌是全局的，改值七个屏同时变 | `skin` 开关 + 逐屏开；P0 只改值不删旧角色 |
| 行高 40 → 36 可能让既有布局夹字 | 用 `textFittingMinHeight` 已有的机制；逐屏截图确认 |
| 描边 0.5dp 在 1× 屏吸附成 1px | 规范已实测（附录 B.3）；不额外降级 |
| 主题包（Bento/Desk）与新令牌打架 | L2 覆盖优先；P4 给映射表 |
| 手机端共享源码 | 只要求编译通过；手机视觉不动（0 处用 tokens） |
| 七个屏都迁完之前，界面处于"半新半旧" | 这正是不一次性铺开的原因：每批都留一个可交付状态 |

---

## 9. 不做什么

- 不改页面信息架构（除了规范明确要求的分栏/页头/状态栏）
- **不动**业务逻辑、数据层、AI 层
- 不追求"一套皮肤走天下"：mist 是默认皮肤，主题包生态保留
- 不做批量正则替换：每条替换都要人看过

---

## 10. 下一步

P0 第一步是**出漏点清单**（脚本扫描 + 归类），不是改代码。清单出来后才能给 P0 一个准确的工作量，也才知道设置页那 96 处 dp 里有多少真需要动。

**待定**：`skin` 开关放在 `UiPrefs`（用户可见）还是启动参数（开发期）——见对话里的问题。

---

## 附录 A：漏点扫描结果（P0 基线）

扫描口径：`app/ui/.../desktop/` 与 `ui-kernel/` 下的 Kotlin 源；白名单文件（`Palette.kt / ThemePacks.kt / PhoneTheme.kt / MarkdownCodeHighlight.kt / PixelIcons.kt / UiPrefs.kt`）不计入——它们本来就该写颜色。

### A.1 总量

| 类别 | desktop | ui-kernel | 说明 |
|---|---:|---:|---|
| `Color(0x…)` | 10 | 15 | 候选色（如"颜色太亮就换深字"）混在业务代码里 |
| `fontSize = …sp` | 21 | 0 | 10 / 10.5 / 11.5 / 12.5 / 15.5 / 26 / 34 —— 全在档位之外 |
| `RoundedCornerShape(n.dp)` | 110 | 9 | **最大一块** |
| `.border(n.dp)` | 55 | 5 | 53 处写死 1.dp |
| 行高字面量 `.height(28..56.dp)` | 1 | 0 | 只有 1 处 |
| **真漏点合计** | **197** | **30** | 227 |
| 白名单里的同类（合法） | 38 | — | 不计入 |

参照：`tokens.*` 已用 800 处，`MaterialTheme.colorScheme` 470 处、`typography` 248 处（这些是投影，不算漏点）。

### A.2 数值直方图（决定令牌阶梯）

**圆角 110 处用了 12 种值**：4dp×39 · 6dp×21 · 8dp×13 · 2dp×12 · 3dp×9 · 1dp×5 · 12dp×4 · 10dp×3 · 14dp×1 · 5/7/999 各 1。

分两堆看：

- **微装饰（约 65 处）**：2–4dp，用在进度条端、色点、迷你标签。规范阶梯从 8 起，这些用 8 会变"胶囊"。→ 令牌补一档 `radius.micro = 4.dp`，或明列为装饰例外。
- **真容器（约 40 处）**：6/8/10/12/14dp，集中在 chip、卡、输入。→ 映射到规范阶梯 8/10/12/14。

**描边 55 处**：53 个 1.dp、2 个 1.5.dp。规范要 0.5px——**但 Compose 不是浏览器**：Skia 不做像素吸附，0.5dp 在 1× 屏会按 50% 覆盖抗锯齿，画出来是"半强度的 1px"而不是"实心 1px"。所以令牌里的发丝线要跟密度走：

```kotlin
val hairline = if (LocalDensity.current.density >= 2f) 0.5.dp else 1.dp
```

> 这条来自渲染原理推断，**P0 必须在应用里做一次截图像素取样确认**（规范附录 B.3 的方法直接搬过来）。

**字号 21 处**：除了 10 / 10.5 / 11.5 / 12.5 这些档外值，还有两个值得注意——

- `15.5.sp` ×2：**移动端正文规格漏进桌面**（ChatScreen 里 `bodyLarge.copy(fontSize = 15.5.sp)`）。
- `26.sp` ×1：有人已经撞到 `page`（20）不够用，手写了 26——正好是规范值。这是"令牌值不对"的现场证据。

### A.3 集中在哪里

| 文件 | 行数 | 漏点 | 密度（每千行） |
|---|---:|---:|---:|
| `PlanPanel.kt` | 699 | 18 | **25.8** |
| `KnowledgeGraphPanels.kt` | 557 | 11 | 19.7 |
| `FocusTimer.kt` | 464 | 9 | 19.4 |
| `MarkdownEditor.kt` | 606 | 11 | 18.2 |
| `KnowledgeGraphPopover.kt` | 457 | 8 | 17.5 |
| `ChatScreen.kt` | 3282 | **32（绝对量最大）** | 9.1 |
| `ActivityScreen.kt` | 1628 | 11 | — |
| `PlanPageParts.kt` | 1304 | 11 | — |

设置页（样板）不在前十里，印证了 §1.4 的"七成已走令牌"。

### A.4 对 P0 的影响

1. **工作量**：227 处，但按 A.2 归堆后，真正需要人判断"映射到哪一档"的约 40 处容器圆角 + 21 处字号；其余是机械替换。
2. **令牌要补的档**：`radius.micro`、半径 8/10/12/14 命名、密度感知的 `hairline`；字号不补 11.5 这类中间值，往 11/12 归。
3. **门槛基线**：本表数字就是"不得上升"的基准；P0 落地时把扫描脚本放进 `tools/ui-scan/`，由测试调用。
