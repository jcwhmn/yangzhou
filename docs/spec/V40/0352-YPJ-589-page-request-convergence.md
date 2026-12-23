# 0352 — YPJ-589 前端三收敛:meta in-flight 去重 / 轮询按 itemId 复用 / 582 第三轮并线

> 编号说明:`node script/spec-next.mjs` 当前回 **0351**,但 0351 已被在飞的 586、587 两条分支各占一份(未合 main,脚本扫不到);本票取 **0352** 避免第三次撞号。

## 0. 影响面清单

| # | 文件 | 改动 | 来源 |
|---|---|---|---|
| 1 | `web/lib/projectMeta.ts`(+ `.test.ts`) | `pending` in-flight 表 | 582 第三轮 stash |
| 2 | `web/app/p/[key]/hooks/useBoardData.ts`(+ `.test.ts`) | `sameRefs` 委托给按 itemId 的内容复用 | 本票新做 |
| 3 | `web/lib/sprints.ts`(+ `.test.ts`) | 抽 `buildGroupTree`、删 `listParentCandidates` | stash |
| 4 | `web/app/p/[key]/layout.tsx` | `applyTree`/`applyChrome` 一次落位,删 `loadSprints` | stash |
| 5 | `web/app/p/[key]/sprint/[id]/hooks/useSprintData.ts`(+ `.test.ts`) | `parentSel` 吃 page 字段 | stash |
| 6 | `web/app/p/[key]/sprint/[id]/types.ts` · `page.tsx` | `GroupPage` 增 2 字段;删 import | stash |
| 7 | `backend/.../itemgroup/GroupPageService.kt` | `parentTypeName`/`parentCandidates` | stash |
| 8 | `backend/.../project/ProjectChromeService.kt` | `groups`/`groupTypes` | stash |
| 9 | 同名 `*ServiceTest.kt` / `GroupPageApiTest` / `ProjectChromeApiTest` | 单测 2 例 + 集成断言 | stash |
| 10 | `backend/script/api.http` | chrome 注释补 2 字段 | stash |
| 11 | `docs/spec/0348-...md` | §5/§10 真值表按实测更正 | 本票 |

## 1. 目的与范围

把「冷进 sprint 页 12 条数据 GET」压到 **≤6**,并让看板 30s 轮询在数据未变时**不产生新引用**(`BoardCard` memo 重新生效)。

范围 = 票面三项:① `getProjectMeta` in-flight 去重;② `useBoardData` 轮询按 `itemId` 内容复用;③ 合并 582 第三轮(`chrome` 带 `groups/groupTypes`、`/groups/{id}/page` 带 `parentTypeName/parentCandidates`)。

## 2. 术语

- **in-flight 去重**:同 key 的请求未落地时,后续调用复用同一个 Promise(TTL 缓存只挡串行第二次,挡不住同 tick)。
- **内容复用**:轮询响应是全新反序列化对象;同 `itemId` 且内容(数组字段按值)相等时,沿用上一轮对象引用,使 `React.memo` 生效。
- **chrome**:项目页常驻外壳聚合端点 `GET /api/projects/{key}/chrome`(582 S3)。
- **第三轮**:582 的三条收敛里,只留在 `yangzhou-wt` `stash@{0}`、未进 PR 的那部分。

## 3. 现状实锤

1. `projectMeta.ts` 只在 `cache.set` 落定后写缓存 → `layout.tsx` 的 `loadFlags()`/`loadMilestones()` 与详情页同 tick 各发 1 条 `/meta`,冷进实测 **3 条**(spec 0348 §10 实测)。
2. `useBoardData.ts:11` `sameRefs` 比**元素引用**;`api()` 每次 `res.json()` 都是新对象 → 恒 false → 每次轮询整板新引用,`BoardCard` memo 失效。
3. 侧栏 Sprint 段 `listGroupTree` 自拉 `/groups` + `/group-types`(+2);sprint 页 `listParentCandidates` 自拉同样两条(+2)。两者数据 chrome / 组页本来就有。

## 4. 切片设计

### A(in-flight 去重)

```ts
const pending = new Map<string, Promise<ProjectMeta>>();
// pending 命中且非 fresh → 直接返回;发起后 finally 删表项
```

### B(轮询按 itemId 复用)

`sameRefs` 保留为快路径;新增 `sameItem(a, b)`(同 `itemId` + 逐字段比较,数组字段用值比较)与 `reuseItems(prev, next)`:

- 元素序与 `itemId` 全同且内容全等 → 返回 `prev`(状态零变化,不触发渲染);
- 否则返回 `next.map(未变项 → 旧对象)`:仅真变化的那几张票换引用。
- 顺序/长度变化保留 `next` 的顺序与长度(不沿用旧数组,避免顺序陈旧)。

### C(582 第三轮并线)

从 `stash@{0}` 取回,以 **main 现状(含 585 `parenSel` refetch 修复)** 为准解冲突:

- `ProjectChromeDto` + `groups`/`groupTypes`(additive),`layout.tsx` 侧栏建树改吃 chrome,`listGroupTree` 不再被 layout 调用;
- `GroupPageDto` + `parentTypeName`/`parentCandidates`(additive),删前端 `listParentCandidates` 及其两条请求;
- `0348` §5 真值表按实测更正(冷进 12 → 6)。

## 5. 真值表(数据 GET 条数,硬导航,不含静态与 `_rsc`)

> **实测已回填(2026-12-19 22:2x)。** 构建身份:dev 3001/8081 = 本分支 `05efa132`(`app-infra.ps1 build/up dev` 重建,web+api 同批),库 `yangzhou_dev`(本次启动应用 V109+V110)。口径:`fetch/xhr` 中 `GET /api/...` 真数据请求,不含静态与 `_rsc`(与票面 manual test 记录同源)。

| 情形 | 本票前 | 推演 | **实测** |
|---|---|---|---|
| 冷进带起止日期的 sprint 页 | 12 | 6 | **6**(meta 1、page 1、chrome 1、version、me、unread-count) |
| 冷进无日期 sprint 页 | 14(含 1 条 400) | 6(0 条 400) | **6 / 0 条 4xx** |
| 同项目 client-nav 二进 | — | ≤5 | **1**(仅 `groups/…/page`;meta/chrome 命中 TTL) |
| 跨项目冷进(DEMO1107 Sprint 6) | — | — | **6** |
| 看板 30s 轮询,数据未变 | 每次整板新引用 | `items` 引用不变 | 单测断言(§6-2);浏览器未单独计数 |

## 6. 验收标准

1. `projectMeta` 单测:同 tick 两调用只发 1 条;`fresh: true` 仍强制新发。
2. `useBoardData` 单测:同一响应两次轮询 → `items` 引用不变;内容变化 → 仅该项换引用、顺序变化不进旧数组。
3. 后端:`GroupPageServiceTest` / `ProjectChromeServiceTest` 各 2 例;`GroupPageApiTest` / `ProjectChromeApiTest` 集成断言(字段存在、候选透传、无上层类型为空)。
4. `npm test` / `npx tsc --noEmit` / `npm run format:check` / `npm run ratio` 绿;`gradle build` + `integrationTest` 绿。
5. e2e:`board.spec.ts` / `sprint.spec.ts` / `group-tree-sidebar.spec.ts`(归 QA)。
6. 手测:硬导航 Data GET 计数 ≤6(二进 ≤5),侧栏树与父候选选择器显示正常。

## 7. 本次不做

- ETag / 304 增量(593)。
- `BoardColumn` memo(需先稳定 page 回调,票面已记为后续)。
- 修 `listGroupTree` 里已经串行的两条(它已不再被 layout 调用,`sprint/[id]` 也不调用;保留函数供测试/兼容)。

## 8. 开放决策(默认已给,不另行等)

1. `sameItem` 的数组字段用 `JSON.stringify` 值比较(板规模下可接受),不引入深比较库。**标:** 若后端数组顺序不稳定(如 `blockedBy` 未排序)会误判「变化」→ 只多一次渲染,不丢数据。
2. 582 第三轮 stash 是否并线:排期 §4 已定「是」。

## 9. As-built(2026-12-19)

- `projectMeta`:模块级 `pending: Map<key, Promise>`,`fresh:true` 绕过复用,`finally` 清理;单测「同 tick 两次调用只发 1 条」。
- `useBoardData`:`reuseItems(prev, next)` —— 元素序 + `itemId` + 逐字段(数组按值)全等时返回 `prev`;否则按 `itemId` 复用未变项(顺序/长度变化保留新数组)。单测 4 例(引用不变 / 单票变化 / 可选字段出现即变化 / 顺序变化复用对象)。
- 582 第三轮:`stash@{0}` 取回时与 585 的 `parenSel` effect 冲突 —— 该 effect 整体退场(候选改吃 page 字段),`useSprintData.test.ts` 的 585 用例改写为「重载不再自拉 `/group-types` `/groups`」。
- **e2e 口径缺口**(2026-12-19 记):清单 3 条 `e2e:` 行,但 qa-runner `checklist.mjs` 的 `plan.e2e` 是**单值**(后行覆盖前行)→ Runner 实际只跑 `group-tree-sidebar.spec.ts`(17/17 通过),`board.spec.ts` 与 `sprint.spec.ts` **未跑**。后续同类清单要么写单条 `e2e:all`,要么 qa-runner 改多值。
- 解冲突后补充验证:`npm test` 1202 例 / `tsc` / `format:check` / `ratio 8.23`;后端 `gradle build` + `integrationTest` 全绿;rebase 到 `b1e5bd40`(586/587 合并后)重跑 `gradle build` 与相关前端 4 个测试文件,绿。
