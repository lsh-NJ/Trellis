<!-- deep-ptc:project-cards v1 next=R6,F1,Q1,T2 -->
# Project cards

> Maintained by Deep PTC in DeepSeek Harness: edit in a Deep PTC conversation, view 特点卡片 / Project cards.
> User-approved settings guide this project. Features and requirements are records that can be checked and corrected.

## Completed tasks / 已完成任务
<!-- card id=tasks kind=tasks rev=1 updated=2026-11-24T05:31:53.854Z -->

- **T1** [done] 把移动端《雾面玻璃 UI 设计规范》迁移成桌面端同样可用的规范：保留不变量与语义，重算桌面尺度。 — 桌面版雾面玻璃规范（632 行）+ 令牌 CSS + 测量台/壳/状态板样张与 6 张实测截图；对比度 24 项全过、发丝线像素实测通过 (11/24)


## 设计规范文档约定
<!-- card id=c1 kind=setting category=conventions rev=1 updated=2026-11-24T05:32:22.309Z -->

- **R1** 设计规范正文放 docs/（文件名语义化，如 mist-glass-desktop.md），并在 docs/README.md 的文档地图里登记。
- **R2** 样张与取证放 docs/design/：HTML 样张 + 同尺寸 PNG 截图（2× 像素密度）；颜色/字号/圆角等令牌抽成单一 CSS 文件，供所有样张共用。
- **R3** 规范正文保持产品无关：具体产品只作附录取样，并标注为「证据，非规范」。
- **R4** 规范里的关键数值必须标来历（实测 / 推导 / 区间）；实测项要给出可复现命令与运行环境（浏览器版本、字体、像素密度）。
- **R5** 数值改动必须回到测量台重跑验证，并把与上一版的差异记进「差异清单」附录；不能只改正文数字。
