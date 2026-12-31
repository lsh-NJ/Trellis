# 组件模板 · 两条轴（UI 开发唯一入口）

> 这份文件是 UI 的**施工图**。做界面时不要凭感觉挑圆角和颜色，只填两个枚举。
> 移动端浅色主题另读[林间 C](../mobile-forest.md)，背景、卡面与语义配色按该规范，形状、玻璃材质与交互沿用本页。
> 视觉样张：[component-gallery.png](component-gallery.png)（由 `ComponentGalleryRenderTest` 生成，2× 像素）。

---

## 1. 只有两种填充

| 种类 | 规则 | 颜色 | 用在哪 |
| --- | --- | --- | --- |
| **Raised（立体）** | 有独立表面色阶 | 纯白 / 近白 / 按钮语义色 | 内容主体、可点的东西、要强调的地方 |
| **Flat（非立体）** | 与背景同层级，**绝不比背景亮** | 凹槽色 / 淡强调色 | 托盘（凹槽、面板）、说明块、状态条 |

内容块通常靠较亮的表面抬起层级。立体按钮还依靠接触影和曲面边缘高光，浅色卡片上的次按钮可用略深的中性底。

> v3.1（2026-11-27）：块的边界仍旧只靠色阶，**不加环境影**；但可点的小控件要挂一层「接触影」——见 §6。
>
> v3.2（2026-11-27）：恢复**发丝线**——卡片外沿 0.5dp `edge`、同层数据格之间 0.5dp `rule`；线是「切出来」不是「画出来」，不用来做层级，也不叠在每一行上——见 §7。

## 2. 只有三种形状

| 形状 | 判据 | 圆角 | 例 |
| --- | --- | --- | --- |
| **SingleLine** | 内容只有一行、且不内嵌别的组件 | 半圆（胶囊） | 按钮、动作片、chip、单行输入框、列表选中行 |
| **Block** | 多行文字 / 内含子组件 | 卡片圆角 14dp | 卡片、气泡、警告块、面板 |
| **Micro** | 微型装饰 | 4dp | 色点、进度条端、迷你标签 |
| **FollowsContent** | 容器不自决形状 | 跟随内容 | 桌面分段凹槽（内含胶囊 → 半圆）、面板（内含卡片 → 14dp） |

单行控件的两端以高度的一半为半径。单字或单图标按钮等宽等高，两端半圆合成正圆。多字符标签保留相同高度，左右留出文字内边距，形成胶囊。图标按钮使用可读的无障碍名称，例如「前一天」。

### 蒙版玻璃按钮

- **主次只由配色区分。** 主按钮用主题强调色，危险操作用危险色。立体次按钮用独立的中性色阶，与承载它的页面和卡面拉开明暗。浅色主题用轻微着色的底，深色主题用提亮的底。
- **按钮中心平整纯色。** 窄带反光只沿上沿和圆角两肩渐隐，接触影贴近下缘。
- **同一主题内共用材质参数。** 主按钮和次按钮使用同样的反光强度、边缘范围与接触影。单字符和多字符按钮也使用这套参数。
- 悬停、按下通过底色变化反馈，按钮保持尺寸和位置。键盘焦点沿按钮的完整轮廓绘制。
- 禁用时保留轮廓和低对比填充，接触影与边缘高光随禁用一起消失。次要文字操作可以使用文字按钮。
- 跨页面使用 `ChromeButton` 或 `TrellisButton`，由共享组件统一控制外形、材质与状态。移动端 `PhoneButton` 沿用共享材质。
- 活动页「开始专注」和「＋ 补记」是同组参考。前者用强调色，后者用中性色，两者的边缘反光和接触影一致。

### 手机弹窗与浮层

手机端确认框、短表单与菜单按[移动端弹窗规范](../mobile-overlays.md)选择位置、圆角和遮罩。普通 Block 的 14dp 圆角用于页面内内容。浮层内部沿用按钮和分段控件规范。

### 滑动胶囊

手机端使用 [无轨道滑动胶囊](../mobile-forest.md#无轨道滑动胶囊)，参考 [TracklessSegmented.kt](../TracklessSegmented.kt)。仅选中项有色片，默认高 30dp，触控区至少 48dp。以下凹槽规则仅适用于桌面端。

#### 桌面端

- 轨道是一整块低对比度的圆角凹槽，各选项等宽。选中项使用更亮的胶囊、短接触影和加重文字，胶囊与轨道间隔约 3dp。未选中的文字保持次要层级。
- 切换时移动同一枚胶囊。沿移动方向的前缘先伸向目标，后缘稍后跟上并收齐，约 300ms 落位。选项文字与命中区保持原位，焦点沿各段轮廓显示。
- 活动、知识库和设置共用 `TrellisSegmented`。容器可按内容收缩或铺满指定区域。组件输入保留单选语义。

## 3. 两条轴相互独立（最容易搞错的一点）

「立体」决定**填充**，「单行/多行」决定**形状**。两者不绑定：

- 桌面分段凹槽是 **Flat + 半圆**（非立体，却全圆角——因为它托着胶囊）；
- 警告块是 **Flat + 14dp**（非立体，大圆角——因为它是多行文本）；
- 主按钮是 **Raised + 半圆**；卡片是 **Raised + 14dp**。

所以「非立体 = 小圆角」不成立。

## 4. 代码只允许这样写

```kotlin
// 一块面：填充和圆角都由模板决定
TrellisSurface(SurfaceKind.Raised, ContentShape.SingleLine) { Text("保存") }

// 只需要形状时
val shape = RoundedCornerShape(trellisRadius(ContentShape.SingleLine, tokens.radius))

// 现成组件（内部都走模板）
ChromeButton("保存", onClick = {})            // 主操作胶囊
ChromeButton("←", onClick = {}, filled = false, accessibilityLabel = "返回") // 立体圆形
ChromeActionChip("展开", onClick = {})        // Raised + 半圆 + 白底载体
ChromeChip("选项", onClick = {})              // Flat 载体 / 选中 accentSoft
ChromeTextField(value, onValueChange)          // 单行半圆、多行 14dp
TrellisNotice(level, title) { ... }            // Flat + 14dp
TrellisSegmented(options, selectedIndex, onSelect)  // 凹槽 Flat 半圆 + 胶囊 Raised 半圆
```

## 5. 禁止清单

| 禁止 | 原因 | 替代 |
| --- | --- | --- |
| 手写 `RoundedCornerShape(percent = 50)` / `14.dp` | 每个页面各写一套，早晚不一致 | `trellisRadius(...)` |
| 手写 `border(0.5.dp/1.dp, …)` 或自己画分割线 | 每个页面各写一套，宽度/颜色早晚不一致 | 卡片用 `TrellisCardGroup(outlined = true)`；分隔用 `TrellisDivider` / `TrellisVerticalDivider`（§7） |
| 给内容块加投影 / 环境影 | 卡片靠色阶分家；环境影会让整屏发灰、卡片互相压住 | 只有控件挂接触影、浮层挂浮层影（§6） |
| 用库里的 `Modifier.shadow(...)` | Compose 的阴影只按 elevation 算，颜色 alpha 会被吃掉 | `trellisContact` / `trellisOverlay` |
| 功能控件用 `Color.Transparent` 当底 | 会和说明文字长得一样 | Flat 用 `sunken`，Raised 用 `surface` |
| 大块纯白铺满 | 白块会融进浅色页面 | 大块用淡主题色（`panelTop`→`panelBottom` 渐变） |
| 内容贴到容器边 | 文字压圆角 | 容器内边距 ≥ 20dp，列表 `contentPadding` 左右 24dp |

## 6. 影只有两档（v3.1 · 2026-11-27）

用户拍板：「B 就行，克制的立体感不错了」。内容块不加环境影；影只做两件事——把可点控件压在纸上、把浮层从纸上抬起来。

| 档位 | 名字 | 参数（浅色） | 用在哪 | 不许用在哪 |
| --- | --- | --- | --- | --- |
| **contact** | 接触影 | `0 1.5px 2.5px` · 墨 6% ＋ 白色曲面边缘高光，峰值 42% | 按钮、动作片、chip、计时钮、复选框载体 | 卡片、面板、侧栏、右栏 |
| **overlay** | 浮层影 | `0 12px 32px` 16% ＋ `0 2px 6px` 8% | 对话框、菜单、Toast、计时小窗 | 任何内容块 |

深色主题单独给值：接触影纯黑 35%、边缘高光峰值 14%；浮层影纯黑 55% ＋ 30%。**不许把浅色 alpha 直接搬过去**。

为什么用自绘环而不是 `Modifier.shadow`：Compose 只按 elevation 算强度，颜色 alpha 被忽略（实测 0.18→0.30 像素剖面不变），模糊半径也只有一条窄带。`TrellisKit.trellisShadow` 用 12 个不重叠的环叠出高斯衰减，alpha 可控；`trellisContact` / `trellisOverlay` 是唯一入口。

判定：控件离开卡片边缘 2dp 外就应该读不到影；如果整块卡都发灰，说明用错了档。

决策证据（B 档，2026-11-27）：[shadow-bench-prototype.png](shadow-bench-prototype.png)（A 现状 / B 接触影 / C 环境影 / D 浮层影 并排）；C 档已被否，内容块不加环境影。

## 7. 发丝线（v3.2 · 2026-11-27）

用户拍板：把样片的「分割线」加回来，并写进规范。线只做两件事——**把卡面从底上切出来**、**把并排的数据格分开**。

| 用途 | 唯一入口 | 宽度 | 颜色 | 用在哪 | 不许用在哪 |
| --- | --- | --- | --- | --- | --- |
| 卡片外沿 | `TrellisCardGroup(outlined = true)` | `tokens.hairline` | `colors.edge` | 内容卡（计划页作为样板先开） | 控件、按钮、chip、浮层 |
| 横向分隔 | `TrellisDivider()` | `tokens.hairline` | `colors.rule` | 侧栏底栏、同层数据块的上下分界 | 列表每一行之间、卡片头与正文之间（样片没有） |
| 纵向分隔 | `TrellisVerticalDivider()` | `tokens.hairline` | `colors.rule` | 指标条并排单元格 | 普通列表行、树行 |

宽度只有 `tokens.hairline`：2× 屏正好 1 物理像素（0.5dp），1× 屏回退 1dp——**不要自己写 0.5.dp**。
线不参与层级：卡片仍然靠「比底亮」分家，控件才用接触影；线色永远是 `edge` / `rule`，不要用 `ink` 或主题强调色画装饰线。

## 8. 谁在守着这些规则

`SurfaceContractTest`（`app/ui/src/jvmTest/.../SurfaceContractTest.kt`）：

1. 形状 → 圆角的映射正确，且半圆半径 ≥ 18dp、卡片圆角 > 控件圆角；
2. Raised 的亮度严格高于 Flat；
3. `Chrome.kt` / `TrellisKit.kt` 里**不允许**再出现自己写的 `percent = 50`。

改配色或圆角数值时，这三条会先失败——这是故意的。

`HairlineContractTest` 守着 §7：宽度只能来自 `tokens.hairline`，计划页必须用 `outlined` 卡片，页面里不许手写 0.5dp 分割线。

`ShadowContractTest` 守着 §6：接触影/浮层影的参数区间、内容块抬升为 0、Chrome 控件必须挂接触影、深色影必须是纯黑。

## 9. 新增一个组件时的检查表

- [ ] 它是 Raised 还是 Flat？（表面色阶和操作层级是否一致）
- [ ] 它是一行、多行，还是容器？
- [ ] 有没有用 `trellisRadius` / `trellisFill`，而不是手写数值？
- [ ] 线是不是只用了 `TrellisCardGroup(outlined)` / `TrellisDivider`？有没有手写 0.5dp 或每行都画线？
- [ ] 影是不是只用了 `trellisContact`（控件）或 `trellisOverlay`（浮层）？内容块有没有偷偷加环境影？
- [ ] 内边距够不够（文字离边界 ≥ 16dp）？
- [ ] 加进 `ComponentGalleryRenderTest` 的样张了吗？
