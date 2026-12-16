# 0315 — YPJ-528:QA Runner 环境故障指数退避重试(attempted Set → Map)

**状态:** 实现中
**日期:** 2026-12-17
**来源:** 2026-12-19 实录 YPJ-522 QA 环境故障(git fetch SSH reset)后被 `attempted` 集合一次拉黑,同进程永不重试;`verdict.mjs retryDelayMs`(1/3/9 分钟,spec 0299 §5 C/E)是死代码。
**性质:** `script/qa-runner/` 行为修复;零后端、零 schema、零契约变更

---

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | QA runner 进程(`main.mjs`)轮询循环;无其他调用方 |
| 数据面 | `state.mjs` state 文件零改动;`attempted` 仍是**内存**结构(进程生命周期),重启即清空(跨进程仍可无限重试,票面钦定) |
| 视图 | 环境故障票面 comment / 通知仍发**每轮一次**(退避重试会再发一次,共 ≤4 次),不再无限刷屏 |
| 可观测面 | 控制台环境故障行追加「第 N 次,约 M 分钟后重试 / 重试耗尽」;run.log 格式不变 |
| 反向操作 | 无状态机出口改动;命中退避的票仅本进程跳过,重启即恢复 |

## 1. 需求(票面直引)

- `attempted` 改 `Map<itemId, {attempts, nextAt}>`:环境故障按退避排下次重试时间,`pickRunnable` 跳过未到期票;3 次耗尽才永久拉黑。
- 重启清零语义不变(进程生命周期)。

## 2. 代码级改法

1. `queue.mjs`:新增 `isRunnable(row, state, attempted, now)` —— `alreadyDone` 优先(行为不变),其后按 `attempted` 记录判定:
   - 无记录 → 可跑;
   - `nextAt` 非空且 `<= now` → 到期待跑;
   - `nextAt` 为空(耗尽)→ 本进程永久跳过。
2. `queue.mjs`:`pickRunnable(rows, state, attempted, now = Date.now())` 改为 `rows.find(isRunnable)`(原 `attempted.has` 语义被吸收)。
3. `queue.mjs`:新增 `recordEnvFailure(attempted, itemId, now)` —— `attempts = 上次 + 1`;`retryDelayMs(attempts)` 取 1/3/9 分钟,返回 `null` 时代表**第 4 次失败** → `nextAt = null` 永久拉黑;返回记录供日志用。
4. `main.mjs`:`const attempted = new Set()` → `new Map()`;`alertEnv` 由 `attempted.add` 改为 `recordEnvFailure` 并在环境故障行追加「第 N 次 / 约 M 分钟后重试 / 重试耗尽」。
5. **否决备选**:`attempted` 保留 Set 另建 `nextAt` 表(两处状态同生共死却分家,易漂移);退避改轮询层固定延迟(与故障次数无关,不能指数)。

**口径(与 `verdict.test.mjs` OD7 既有断言一致)**:环境故障共 **3 次重试**(1 / 3 / 9 分钟),**第 4 次失败**才永久拉黑。即 `retryDelayMs(1..3)` 有值、`retryDelayMs(4) === null`。

## 3. 用例矩阵(`queue.test.mjs`,node:test)

| # | 动作 | 断言 |
|---|---|---|
| B1 | 第 1 次环境故障(now=T) | `nextAt = T+60s`;`isRunnable(now=T)` false,`now=T+60s` true |
| B2 | 连续第 2/3 次 | `nextAt` 间隔 3 分钟 / 9 分钟 |
| B3 | 第 4 次失败 | `nextAt === null`;任意未来时刻 `isRunnable` 均 false(永久拉黑) |
| B4 | 已有记录但已到期 + 其他环境故障无关票 | 到期票可跑,不误伤队列(原 A4 语义保留) |
| B5 | 跨进程重启(attempted 空 Map) | 立即重跑(原 A2 语义保留) |
| A1–A4 | 原 4 条 pickRunnable 用例 | 仅入参 Set → Map,断言不变 |

## 4. 手工测试用例

纯 runner 内部逻辑,`node --test script/qa-runner/`(31 + 新增)覆盖;真实环境故障(git fetch SSH reset / 端口被占)时间窗不可控,不落 manual-cases,PR 描述注明。可照做的粗验:占住 `e2eFrontPort` → 环境故障行带「第 1 次,约 1 分钟后重试」→ 1 分钟后同票再被拾起并再报一次。