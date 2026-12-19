# 0350 — YPJ-585 sprint 页动作后重拉「上一层组候选」(每次 reload 多 2 条)

> 2026-12-19 立项(用户手测 YPJ-582 现场拍板)。582(spec 0348)把 sprint 页首屏收到聚合端点后,`useSprintData` 里上一层组候选 effect 的依赖写成 `sprint` **对象身份**,`load()` 每次 `setSprint` 都产出新对象 → 每次 reload 重拉一次候选,多 2 条真数据 GET。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | sprint 页 `/p/{key}/sprint/{id}` 及其动作编排(`page.tsx` 各处 `load()`);无其它页面引 `useSprintData` |
| **数据面** | 纯读,零写表、无迁移;不新增端点、不改任何响应形状 |
| **视图** | 上一层组选择器显示不变(候选按类型 key 取,与组对象实例无关) |
| **可观测面** | 无新事件;动作后仍广播 `sprints-changed`(侧栏即时刷新,YPJ-74 需求) |
| **反向操作** | 无撤销语义;唯一不变量:重载不再因对象身份变化触发候选重拉 |

## 1. 目的与范围

一次 sprint 动作(尤其关 sprint:入口门禁预检一次 + 动作后一次 `load()`)只应产生**一次**候选拉取,即整个动作期间 `/group-types` 与 `/groups` 各 1 条(来自 `sprints-changed` 广播的侧栏刷新)。

**非目标**:
- `sprints-changed` 广播后 `layout.loadSprints` 重拉组树(`listGroupTree` = `group-types` + `groups`)—— 它刷新的是侧栏**组树状态**,与 S3 的 `chrome.nav`(导航链接)不是同一份数据;砍掉会让侧栏状态变旧,2 条/动作的收益小于回归风险,留作已知噪音。
- 关 sprint 的双 `load()`:入口预检是 spec 0261(YPJ-403)的 409 门禁要求;动作后重载是设计(`page` 同时带回票与时间线)。两者保留。
- `meta` 并发三次(冷首屏 `getProjectMeta` 无 in-flight 去重)属 580 遗留,另票。

## 2. 术语

- **上一层组候选**(parentSel):组类型 L 的 L+1 类型组列表(`listParentCandidates`),供处置/开始弹窗选父层组;无 L+1 类型 → `null`(平面/顶层,不渲染选择器)。
- **对象身份依赖**:React `useEffect` 依赖数组里放对象/数组引用时,每次新建实例都算变化。

## 3. 现状实锤(2026-12-19,582 分支读码 + dev(DEMO1107)抓包)

| 事实 | 出处(582 分支) |
|---|---|
| effect 依赖是整个 `sprint` 对象 | `web/app/p/[key]/sprint/[id]/hooks/useSprintData.ts:76-82` |
| `load()` 每次 `setSprint(toSprint(p.group))` = 新对象 | 同文件 `:52` |
| `listParentCandidates` 必发 `GET /group-types`,有 L+1 类型再发 `GET /groups` | `web/lib/sprints.ts:257-284` |
| 关 sprint 走处置路径时 `load()` 两次(门禁预检 + 动作后) | `page.tsx:237`、`:345` |
| 动作后广播 `sprints-changed` | `web/lib/sprints.ts:347` |

抓包(dev,关 Sprint 3-2 一次 + 看 Sprint 6 一次):3 个 `page` / 9 个 `group-types` / 7 个 `groups`。其中重复的 `group-types`×2、`groups`×2 随每次 reload 翻倍,即本票范围。

## 4. 修法

候选只依赖组类型 key:

1. `const parentTypeKey = sprint?.typeKey ?? null;`
2. effect 依赖改 `[projectKey, parentTypeKey]`,guard 用同一取值。

行为不变:`load()` 仍刷新组本体/成员/时间线/燃尽,只是不再因对象身份重拉类型与全组列表。

## 5. 验证用例矩阵

| 动作 | 断言 | 层 |
|---|---|---|
| 首屏加载 → `await load()` 两次(模拟动作前后) | `listParentCandidates` 只调 1 次(修复前 3 次,反向可红) | hook 单测 |
| 候选成功 / 失败 | `parentSel` 落候选 / 落 `null`(既有用例保持绿) | hook 单测 |
| 关 sprint 处置全流程 | 处置、侧栏刷新不变(既有断言) | e2e |

## 6. 开放决策

- 无。若将来砍掉 `sprints-changed` 的组树重拉,需先给侧栏状态另一种更新路径(如事件带 groupId+status 就地 patch),属独立票。
