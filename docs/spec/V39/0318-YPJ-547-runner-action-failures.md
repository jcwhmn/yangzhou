# 0318 — YPJ-547:Runner 动作失败不得静默 + 无限重跑止血

**状态:** 实现中
**日期:** 2026-12-17
**来源:** 2026-12-21 流程审计实证 YPJ-535:4 次 QA 运行里两次(17:03:52、17:16:31)已 e2e 177/177 + api.http 全绿、`run.log` 末行 `判定 create-pr`,**之后再无任何记录**;GitHub 上无 PR,票仍停在 QA → Runner 下一轮重新取出重跑。整段 QA 累计 ~50min。
**性质:** `script/qa-runner/` 可观测性 + 止血修复;零后端、零 schema、零契约变更

---

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | `main.mjs` 主循环的 `try/catch` 与 `runOne` 的 create-pr 出口 |
| 数据面 | `state.json` 新增可选顶层 `anomalies[itemId] = {step, count, at}`(旧 state 无此字段照常工作) |
| 视图 | 票面新增一种 comment:「动作失败:<步名>」+ 原文摘要;通知新增「动作失败」标题 |
| 可观测面 | `run.log` 必有 `动作失败:<步名> <原文>` 行;控制台同文案 |
| 反向操作 | 删 `state.json` 即清异常计数;单次异常即 `done(anomaly-<step>)`,不影响正常路径 |

## 1. 需求(票面直引)

1. `runOne` 内每个动作步(建 PR / 通知 / 状态迁移)失败 → 结构化处理:写 `run.log`(`动作失败:<步名> <原文>`)、票面 comment(失败项 + `gh` stderr 摘要)、`markDone(action='anomaly-<step>')`,**本轮不再重试**。
2. 外层 catch 同样落 `run.log` + 票面 comment + 通知用户(不再只 `console.error`)。
3. 连续异常阈值(同一 item 两次同类异常)→ 停手并回派 **In Progress** + 通知人,不继续循环。
4. `gh pr create` 失败原文必须进 `run.log`。

## 2. 代码级改法

1. `main.mjs`:新增模块级 `recordAnomaly(ctx, {step, detail})` —— 唯一异常出口:写 run.log → 票面 comment(`writeback.anomalyComment`)→ 通知 → `bumpAnomaly` 计数 → 达阈值即 `sendBack(In Progress)` → `done("anomaly-<step>")`(落 state,`alreadyDone` 保证同一 QA 入口不再重跑)。
2. `main.mjs`:create-pr 动作块(hasOpenPr / createPr / 回写 comment)**整体**包 try/catch → `recordAnomaly(step="create-pr")`;这是 535 实锤的洞口。
3. `main.mjs`:主循环 catch 改为 `recordAnomaly(step="run")` —— runOne 把 `log`/`relDir`/`done` 挂到 `row` 上供其复用(异常可能发生在 runDir 建立之前,故带兜底)。
4. `state.mjs`:新增 `bumpAnomaly(state, itemId, step)` —— 同 step 累加、换 step 归 1,返回计数;`ANOMALY_LIMIT = 2`(常量在 main.mjs)。
5. **否决备选**:只在 catch 里 `console.error` 加倍(仍是静默);把异常当环境故障走 `alertEnv`(环境故障有退避重试语义,动作失败重试无意义,反而放大了 535 的重跑);把阈值计数放内存(重启即丢,恰是 535 那种跨进程场景)。

**口径**:`anomaly-<step>` 与 `alert-env` 的区别 —— 前者是**代码/工具动作**失败(重试不会好,须人看),后者是**环境**故障(退避重试有意义)。

## 3. 用例矩阵(`state.test.mjs`,node:test)

| # | 动作 | 断言 |
|---|---|---|
| E1 | 同一 item 同 step 连续两次 | 计数 1 → 2 |
| E2 | 同 item 换 step | 计数归 1(不同步骤不算连续) |
| E3 | 不同 item 互不干扰 | 各自独立计数 |
| E4 | state 无 `anomalies` 字段(旧文件) | 从 1 起算,不抛 |

## 4. 手工测试用例

按票面验收 1 实跑(须能复现失败,**勿拿真票当靶子**):临时把 `--head` 改成不存在的分支名 → 一轮后 `run.log` / 票面 / 通知三处都有 `gh` 原文,票回 In Progress,控制台无第二轮同票。`node --test script/qa-runner/*.test.mjs` 覆盖计数逻辑。