# 0299 — YPJ-509:QA Runner attempted 集合从未记账——环境故障同进程无限重试

**状态:** 实现中(本仓 spec 与代码同票)
**日期:** 2026-12-15
**来源:** 2026-12-15 排查 YPJ-506 卡死实锤;票面含完整需求/验收(本 spec 记代码级改法与用例矩阵)
**性质:** `script/qa-runner/` 行为修复;零后端、零 schema、零契约变更

---

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | QA runner 进程(main.mjs)轮询循环;无其他调用方 |
| 数据面 | `state.mjs` 既有 state 文件不新增字段;attempted 为内存 Set(进程生命周期),重启即清空(跨进程仍可重试,票面钦定) |
| 视图 | 环境故障票面 comment/Slack 仍发**首轮一次**;重试消失后不再刷屏(修复目标即此) |
| 可观测面 | 无新事件;alertEnv 出口行为不变,仅追加内存记账 |
| 反向操作 | 无状态机出口改动(票面非目标);attempted 命中的票仅本进程跳过,重启即恢复 |

## 1. 需求(票面直引)

- alertEnv 类**环境故障出口**(抢锁超时/前端端口被占/切分支失败/pnpm install 失败/重建失败/健康探针超时/清库失败/抢锁冲突/git fetch 失败/e2e·api.http 抢锁冲突)把 itemId 记入 attempted。
- 正常出口(build-fault 打回、anomaly 打回、manual-test、create-pr)已由 `done()` 落 state,**不重复记**。
- pickNext 在 attempted 命中后不再返回该票(同进程语义);跨进程重启仍允许重试。

## 2. 代码级改法

1. `main.mjs`:`const attempted = new Set()` 从 `main()` 闭包**上移到模块顶层**——`alertEnv`(模块级函数)直接 `attempted.add(row.itemId)`;`pickNext(..., attempted)` 传的引用与 alertEnv 写入的是同一 Set(原 bug 根因 = 只有读没有写)。
2. 过滤行 `rows.find((r) => !alreadyDone(state, r) && !attempted.has(r.itemId))` 抽为 queue.mjs 纯函数 `pickRunnable(rows, state, attempted)`(仓内惯例:queue 纯函数 + queue.test.mjs;main.mjs 不可 import 测试——顶层自动执行)。
3. `queue.mjs`:export `pickRunnable(rows, state, attempted)` = `rows.find((r) => !alreadyDone(state, r) && !attempted.has(r.itemId)) ?? null`。
4. 否决备选:alertEnv 加参数逐调用点传 attempted(10 处调用全改,散而无谓);attempted 挂 runOne opts 再透传(链路长,同收益)。

## 3. 用例矩阵(`queue.test.mjs`,node:test)

| # | 动作 | 断言 |
|---|---|---|
| A1 | attempted 含该票 itemId | pickRunnable 返回 null(同进程不空转) |
| A2 | attempted 为空(跨进程重启) | 返回该票(重试语义保留) |
| A3 | 已 done(state 命中)且 attempted 空 | 返回 null(alreadyDone 优先,行为不变) |
| A4 | 首票 attempted、次票干净 | 返回次票(过滤不误伤队列) |

## 4. 手工测试用例

纯 runner 内部逻辑,4 个 node:test 单测即覆盖;真实环境故障复现(如 Flyway 校验失败)不可控,不落 manual-cases(例外:无 UI/环境依赖不可复现,PR 描述注明)。
