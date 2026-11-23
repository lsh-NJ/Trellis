# 移动端 / 桌面端后端一致性修复清单

> 依据：2026-11-20 对 `:app:ui` 共享运行时、`:ai`、`:net`、`:features:activity` 的静态审查。
> 目标：让同一业务动作在 Android 与桌面端产生同样的数据结果；平台确实做不到的能力单独列为“保留差异”，不再伪装成一致。
>
> 验收口径：
> 1. `./gradlew :ai:jvmTest :net:jvmTest :features:activity:jvmTest :app:ui:jvmTest` 通过；
> 2. 新增/更新的契约测试覆盖本次修复点；
> 3. 本机没有 Android SDK，Android 源集只做静态检查，不做真机断言（文档中单独标注）。

## 1. LLM 客户端协议对齐（最高优先级）

- [x] 抽出共享的 `LlmProtocol`：请求体拼装、SSE 分片解析、完整回复解析、`JsonNull` 处理只保留一份。
- [x] 桌面 `HttpLlmClient` 改为委托共享协议，保留现有 `requestBody` / `flattenText` 测试入口。
- [x] Android `HttpLlmClient` 改为委托共享协议。
- [x] Android 补上 `completeText`（非 JSON mode），不再落到接口默认的 `complete()`。
- [x] Android 请求体补上 `thinking` 字段，遵守 `LlmConfig.thinking`。
- [x] Android `max_tokens` 默认值从 2048 对齐到 8192。
- [x] 新增共享协议测试，钉住：`thinking` 开关、JSON mode 开关、图片数组、`JsonNull`、SSE reasoning/content。

验收：两端源码不再各自拼请求体；`ai:jvmTest` 覆盖协议字段；Android 专用实现只剩传输层。

## 2. 笔记整理后处理共用（桌面/手机同副作用）

- [x] 把“抽概念 + 补空位 + 同节合并 + 别名入库 + 图建议 + 计划节点自动完成 + 并发修改保护”抽成共享的 `organizeKnowledgeNote`。
- [x] 桌面 `KnowledgeScreen.organizeNote` 改为调用共享实现，只保留页面状态同步。
- [x] 手机 `KnowledgePage` 改为调用共享实现，删除重复的整理逻辑。
- [x] 整理期间正文被改过时，丢弃本轮结果并提示，不再用旧快照覆盖。
- [x] 模型调用不再用 `runCatching` 吞掉 `CancellationException`。

验收：同一篇笔记在桌面和手机整理后，概念、别名、图建议、计划自动完成结果一致。

## 3. 手机导航状态与运行时单源化

- [x] 手机底部页签切换时写 `runtime.currentTab`。
- [x] 增加 `runtime.currentTab -> PhoneTab/二级页` 的统一映射，覆盖 任务 / 计划 / 对话 / 知识库 / 活动 / 设置 / 插件 / 诊断。
- [x] 关闭活动 / 插件 / 诊断二级页时把 `runtime.currentTab` 复位到“我的”。
- [x] 手机 `ChatPage` 消费 `runtime.pendingChatPrompt`（管家建议“调整一下”、插件“改造”不再丢草稿）。
- [x] 手机任务页消费 `runtime.pendingDelete`，补上删除撤销入口。
- [x] 手机 AI 工具清单保留 `open_tab`（纯状态切换，不需要截屏权限），并更新手机 guidance。
- [x] 更新 `PhoneScreenContractTest`，把上述状态接线纳入契约。

验收：AI/插件 `openPage` 在手机上真的切页；`describe_screen` 报告当前页；用户在对话页时自主消息不再误标未读。

## 4. 手机任务截止时间改用当天 23:59:59

- [x] `PhoneFormat` 增加 `endOfDayMs`。
- [x] 手机任务详情里的“今天 / 明天 / 下周”统一用 `endOfDayMs`。
- [x] 增加测试：手机上排到“今天”的任务仍属于“今天”，不会立刻进“逾期”。

验收：手机与桌面写入同一天到期时得到同一个时间边界。

## 5. 活动库 SQLite 兼容（minSdk 26）

- [x] 去掉 `ActivityStore` 的 `ON CONFLICT ... DO UPDATE`（SQLite 3.24+），改成 `INSERT OR IGNORE` + `UPDATE`。
- [x] 保持现有语义：重复事件取更早 `ts_ms`、更长 `dur_ms`、非空 `url` 不被抹掉。
- [x] 为 bucket/event 的 upsert 语义补/保留测试，确保 Android 8/9 也能执行。

验收：`ActivityStoreTest` 通过；SQL 不再依赖 Android 8/9 不支持的语法。

## 6. 桌面任务分组改用注入时钟与统一逾期口径

- [x] `TaskBoard` 的 `now` / 今天边界改用 `runtime.clock`。
- [x] 逾期口径统一为 `dueAt < now`，与 `PlanSummary.overdue`、手机首页一致。
- [x] `TaskRow` 的逾期判断和 `dueLabel` 使用同一个 `nowMs` / `zone`。
- [x] 桌面“新任务”的自然日期解析与日期 chip 使用 `runtime.clock.today()`。

验收：模拟时间下桌面任务分组与手机/后端一致；今天 10:00 到期的任务不会同时出现在“今天”和红字逾期。

## 7. Android 调研网关补齐

- [x] `:net` 增加 `httpPostJson` 的 JVM / Android 实现（Android 走 `HttpURLConnection`）。
- [x] 把 `DeepSeekWebResearch` 从 `jvmMain` 移到共享源集，改用 `:net` 的 POST。
- [x] Android `createWebResearch` 返回真实网关，不再恒为 `null`。
- [x] 补 `:net` 的 POST 语义测试（状态码、正文、请求头、请求体）。

验收：手机上 `research_plan` 和资源聚合能拿到与桌面同样的网上资料；失败仍按“没有资料”降级。

## 8. 文档与回归

- [x] 更新 `docs/mobile.md` 的平台差异表：LLM / 调研 / SQLite / 导航不再是“只有排版不同”。
- [x] 更新本清单勾选状态。
- [x] 跑 JVM 测试；记录 Android 未验证项。

## 9. 保留差异（本轮不改，需产品决策）

- [x] 手机同步仍只支持 HTTP，不提供桌面文件夹传输 / 连接测试；原因是手机没有等价的同步文件面板，且账号地址当前固定。若要做“完整对齐”，需要先定 SAF 目录授权方案。**（已确认保留，不执行）**
- [x] Android 仍不注册脚本插件 loader（`ScriptLoader.platforms = JVM`）；手机插件页已明确提示，属于有意限制。**（已确认保留，不执行）**
- [x] 手机知识库仍不提供 Markdown 文件导入、WebView 编辑器、编辑器内“AI 补全”单行；这些是交互形态差异，不是后端数据逻辑。**（已确认保留，不执行）**
- [x] 手机仍没有本机活动采集，只连局域网 ActivityWatch；本机采集需要 UsageStats / 前台服务，另立项。**（已确认保留，不执行）**

> 这些“保留差异”不会再被描述成“两端完全一致”；如果以后要做，另开文档和验收清单。


## 10. 执行结果（2026-11-21）

- [x] `./gradlew :ai:jvmTest :net:jvmTest :features:activity:jvmTest :app:ui:jvmTest` 通过。
- [x] `./gradlew :app:mobile-preview:test` 通过（手机界面仍能离屏渲染）。
- [x] `./gradlew check` 尝试过，但在 `:ai:testDebugUnitTest` 因本机没有 Android SDK（`SDK location not found`）中断；这不是代码失败，Android 相关验收见下面未勾选项。
- [x] 新增测试：`LlmProtocolTest`、`PhoneFormatTest`、`PhoneNavigationTest`、`KnowledgeOrganizeTest`，并更新 `PhoneScreenContractTest`。
- [ ] Android 真机 / 模拟器验证：本机没有 Android SDK，未执行；Android 侧改动（LLM 传输、`httpPostJson`、导航状态相关界面）目前只做了静态检查。下次在有 SDK 的环境里至少跑：
  - `:app:mobile:assembleDebug`
  - 在 Android 8/9 模拟器上做一次活动同步（验证去 UPSERT 后的 SQL）
  - 在手机对话页让模型执行一次 `plan_week`（验证 `completeText` 不再走 JSON mode）
  - 点通知 / 插件 `openPage` / 管家“调整一下”（验证 currentTab 与 pendingChatPrompt）
