# 0357 — YPJ-596 V40 性能验收:M1 复测 + EXPLAIN 取证,回填体检 §8

> 编号说明:`spec-next.mjs` 回 0357;0355/0356 已被 YPJ-594/599 占用,YPJ-598 的 0355 已在 main 上改号为 **0358**(`6c564c43`)。本票取 **0357**,无冲突。

## 0. 影响面清单

| # | 文件 | 改动 |
|---|---|---|
| 1 | `docs/planning/2026-12-18-性能体检.md` §8.2 / §8.5 | 回填复测数值 + 达标结论 |
| 2 | 票面 comment | 贴 curl p50/p95 与 `EXPLAIN` 片段 |
| — | 代码 | **零改动**(票面「不做」) |

## 1. 目的与范围

判定 V40 性能轮(586/587/588/589/590/591/592/594)是否达成用户 2026-12-18 确认的三条验收目标。

## 2. 验收目标(体检 §8.5 原文)

1. 「看板 → 点票 → 返回看板」首屏可交互 **p95 ≤ 1s**;
2. 该流程 Network 请求数 **≤ 6**;
3. `GET /api/projects/YPJ/board` p95 **≤ 300ms**。

## 3. 前置(硬门,缺一不可)

1. **prod(3000/8080)必须部署含本轮全部票的新构建** —— 旧构建量出的数一律作废(台账 A134)。需用户点头(prod 是 PM 真实数据,downtime)。
2. 记录构建身份:api/web 容器 `Created`、镜像 digest、部署的 commit(`git -C yangzhou-mt rev-parse HEAD`)。

## 4. 测量口径(与 8.2/8.5 同源,可比)

| 项 | 方法 |
|---|---|
| 接口 p50/p95 | 对 prod `localhost:8080` 带 yz prod token,每接口连打 **8 次**(排除首调预热)→ p50 与 p95 |
| 响应体大小 | `curl -o /dev/null -w '%{size_download}'` |
| 查询数 | 单次调用前后 `pg_stat_user_tables` 的 `seq_scan + idx_scan` 差值(等统计刷新后取) |
| 浏览器 M2 | 硬导航「看板 → 点票 → 返回看板」,DevTools Network 数真数据 GET 条数 + 首屏可交互耗时(manual test 条目,归人工/Runner) |
| EXPLAIN | 在 **test 8082**(库 `yangzhou_test`)对 Top 查询跑 `EXPLAIN (ANALYZE, BUFFERS)`;不在 prod 上跑分析型语句 |

## 5. 验收标准

票面唯一清单项通过 = 四项数值齐、带构建身份、结论明确(达标 / 差多少 / 下一步票)。

## 6. 本次不做

- 不改任何代码;发现缺口**另立票**。
- 不在 prod 上跑 `EXPLAIN ANALYZE`(会压 PM 真实数据)。
- 不动 prod 数据(只读测量)。