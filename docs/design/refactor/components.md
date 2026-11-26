# 组件模板 · 两条轴（UI 开发唯一入口）

> 这份文件是 UI 的**施工图**。做界面时不要凭感觉挑圆角和颜色，只填两个枚举。
> 视觉样张：[component-gallery.png](component-gallery.png)（由 `ComponentGalleryRenderTest` 生成，2× 像素）。

---

## 1. 只有两种填充

| 种类 | 规则 | 颜色 | 用在哪 |
| --- | --- | --- | --- |
| **Raised（立体）** | 比所在背景**亮** | 纯白 / 近白 | 内容主体、可点的东西、要强调的地方 |
| **Flat（非立体）** | 与背景同层级，**绝不比背景亮** | 凹槽色 / 淡强调色 | 托盘（凹槽、面板）、说明块、状态条 |

判别只有一句话：**它比身后的背景亮吗？** 亮就是 Raised，不亮就是 Flat。

## 2. 只有三种形状

| 形状 | 判据 | 圆角 | 例 |
| --- | --- | --- | --- |
| **SingleLine** | 内容只有一行、且不内嵌别的组件 | 半圆（胶囊） | 按钮、动作片、chip、单行输入框、列表选中行 |
| **Block** | 多行文字 / 内含子组件 | 卡片圆角 14dp | 卡片、气泡、警告块、面板 |
| **Micro** | 微型装饰 | 4dp | 色点、进度条端、迷你标签 |
| **FollowsContent** | 容器不自决形状 | 跟随内容 | 分段凹槽（内含胶囊 → 半圆）、面板（内含卡片 → 14dp） |

为什么半圆只给单行：半圆的本质是「半径 ≥ 高度一半」。单行高度固定（26–28dp），半径自然收到胶囊；
多行高度翻倍，同一个视觉半径会把直角撑成椭圆——所以多行只能走固定的 14dp。

## 3. 两条轴相互独立（最容易搞错的一点）

「立体」决定**填充**，「单行/多行」决定**形状**。两者不绑定：

- 分段凹槽是 **Flat + 半圆**（非立体，却全圆角——因为它托着胶囊）；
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
ChromeButton("保存", onClick = {})            // Raised + 半圆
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
| 任何 `border(...)`（键盘焦点环除外） | 曲线/细线在屏幕上会像素化 | 用色差；凹槽用 `sunken` |
| 任何投影 / `shadow(...)` | 本体系没有阴影 | 亮 = 凸起，暗 = 凹陷 |
| 功能控件用 `Color.Transparent` 当底 | 会和说明文字长得一样 | Flat 用 `sunken`，Raised 用 `surface` |
| 大块纯白铺满 | 白块会融进浅色页面 | 大块用淡主题色（`panelTop`→`panelBottom` 渐变） |
| 内容贴到容器边 | 文字压圆角 | 容器内边距 ≥ 20dp，列表 `contentPadding` 左右 24dp |

## 6. 谁在守着这些规则

`SurfaceContractTest`（`app/ui/src/jvmTest/.../SurfaceContractTest.kt`）：

1. 形状 → 圆角的映射正确，且半圆半径 ≥ 18dp、卡片圆角 > 控件圆角；
2. Raised 的亮度严格高于 Flat；
3. `Chrome.kt` / `TrellisKit.kt` 里**不允许**再出现自己写的 `percent = 50`。

改配色或圆角数值时，这三条会先失败——这是故意的。

## 7. 新增一个组件时的检查表

- [ ] 它是 Raised 还是 Flat？（比背景亮吗）
- [ ] 它是一行、多行，还是容器？
- [ ] 有没有用 `trellisRadius` / `trellisFill`，而不是手写数值？
- [ ] 有没有画出任何线（除焦点环）？有没有投影？
- [ ] 内边距够不够（文字离边界 ≥ 16dp）？
- [ ] 加进 `ComponentGalleryRenderTest` 的样张了吗？
