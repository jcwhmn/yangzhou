# Spec 0340 — YPJ-577 前端轮询降载 + 看板渲染收敛 + 图表懒加载

> item:YPJ-577 · V40 性能 · 分支 `feat/YPJ-577-frontend-poll-render` · 2026-12-18
> 来源:`docs/planning/2026-12-18-性能体检.md` §4.3 / §4.4 / §7(D8、D9)
> 状态:**spec 门,待用户过目**

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
|---|---|
| 入口 | 前端:**零新增/删除页面与端点**。改的是既有请求的**重试策略**(`lib/api.ts`)、三处 30s 轮询(`useBoardData` / `overview` / `notifications-store`)、看板组件 memo、图表页动态导入、`layout.tsx` 图标导入形态 |
| 数据面 | 零 migration、零后端改动、零写入 |
| 视图 | 看板/概览/通知/图表的**显示、交互、数据范围全部不变**。唯一可见差异:标签页隐藏期间的轮询不发包;回到前台补刷一次(用户看到的数据更及时,不是更旧) |
| 可观测面 | 无新增日志/指标 |
| 反向操作 | 纯前端,`git revert` 即整体回退;无持久化副作用 |

## 1. 需求

### 1.1 现状与问题(体检报告实证)

| # | 位置 | 现状 | 后果 |
|---|---|---|---|
| 1 | `web/lib/api.ts:10-35` `fetchWithRetry` | 502/504 一律退避重试 **2 次**(1s、2s) | 后端变慢 → 504 → 每客户端 ×3 请求;叠加 30s 轮询 × 多标签页 = 雪崩放大(D9) |
| 2 | `overview/page.tsx:115` | `setInterval(() => load(), 30000)`,不判可见性 | 后台标签页每 30s 全量拉 |
| 3 | `lib/notifications-store.ts:48` | `setInterval(refresh, 30000)`(全局常驻;已有 `focus` 监听) | 同上;`focus` 只在窗口聚焦触发,切标签不触发 |
| 4 | `useBoardData.ts:86` | 已判 `document.hidden`(YPJ-571 落地) | **仅此一处已修**,本票补另两处 + 统一回前台补刷 |
| 5 | `components/BoardCard.tsx` / `BoardColumn.tsx` | 无 `React.memo`(全仓 0 处) | 轮询 `setItems` 新数组 → 整板所有列/卡片重渲染(D8 旁的渲染债) |
| 6 | `flow/time/sprint` 页 | `@mui/x-charts` 静态 import | 图表包体压进对应路由首屏 chunk |
| 7 | `layout.tsx:44-59` | `@mui/icons-material` 桶导入 10 图标(全仓唯一处) | 依赖打包器 tree-shaking 失效风险 + dev 编译慢 |

### 1.2 目标(可测)

1. 后端过载时,轮询类请求的放大倍数从 **3× 降到 1×**(不重试);非轮询的一次性 GET/写操作保持 2 次重试不变(现有连接横幅语义保留)。
2. 标签页隐藏 1 分钟:**Network 零新增轮询请求**;切回前台:**三处各补刷一次**(不是等下一个 30s)。
3. 轮询拿到与上次**浅比较相等**的数据 → 不 `setState`,看板零重渲染。
4. 图表页首屏 JS 不含 `@mui/x-charts`(首屏先出表格/骨架,图表懒加载后再渲染)。
5. 图标改深层导入,**打包产物与渲染零变化**。

## 2. 设计

### 2.1 `fetchWithRetry`:区分「轮询」与「一次性」(D9)

```text
fetchWithRetry(path, init, { retries })  // retries 缺省 = RETRY_DELAYS_MS.length(2)
api<T>(path, init, opts?)                 // opts 透传 retries
轮询调用点显式传 { retries: 0 }
```

- **判据 = 调用点显式声明**,不猜 URL、不按 30s 定时器反射判定(轮询与手刷走同一个 `load()`,URL 判不出来)。
- 轮询失败仍然 `setDown()` 一次并在下一次 tick 自然重试(**30s 后**),不丢「后端不可达」横幅语义;区别只在**同一次请求内不再连打 3 发**。
- `changeMyPassword` 等既有直调 `fetchWithRetry` 的点不动(缺省 2 次)。

### 2.2 轮询可见性:三处统一到一个小工具(不造框架)

新 `web/lib/poll.ts`(≈30 行):

```text
pollWhileVisible(fn, intervalMs): () => void
  - 内部 setInterval(intervalMs) → 每次 tick 若 document.hidden 则跳过
  - visibilitychange → 从 hidden 变 visible 时立刻 fn() 一次
  - 返回 cleanup(清 timer + 移除监听)
```

三处替换:`useBoardData`(现有 hidden 判断改为用它)、`overview/page.tsx`、`notifications-store.ts`(保留既有 `focus` 监听不动,两者语义互补:focus = 窗口聚焦,visibility = 标签页可见)。

**为什么是独立小工具而不是 hook**:三处消费方生命周期不同(组件 effect / 模块级单例 store),hook 只能覆盖前者。

### 2.3 看板渲染收敛

- `BoardCard` / `BoardColumn` 包 `React.memo`(props 已是原始值 + 稳定回调;`BoardColumn` 若有内联数组/对象 prop,在调用方 `useMemo` 固化,不改语义)。
- `useBoardData` 的 `setItems`:**与上次浅比较(元素引用逐项 `===`)相等则跳过**。看板数据来自 `board.items` 每次新数组,元素对象必然新引用 → 浅比实际上**几乎总不等**。

  ⚠️ **这一条的收益要靠后端配合**:轮询拿到的 JSON 每次都反序列化成新对象,`===` 永不成立。故本票**落地的是「同引用直接短路」+ memo 两件**(防 `yz:project-changed` 与轮询同时/重复触发时的无谓 setState),**不承诺「数据没变就零重渲染」**——那需要 ETag/304 或后端版本号(报告 D12,不在本票范围)。设计上明确:本票不引入 deep-equal 比较(每次 500+ 卡片的深比较成本高于重渲染收益)。

- 因此 §1.2 第 3 条目标**修正为**:同引用短路(幂等 setState 不触渲染);卡片/列的 memo 让**父级重渲染时不因 props 未变而重渲染子卡片** —— 这是本票实际可得的收益,写进 As-built 明示。

### 2.4 图表懒加载

`flow/page.tsx`、`time/page.tsx`、`sprint/[id]/components/*Chart*`:`@mui/x-charts` 组件改 `next/dynamic(() => import(...), { ssr: false, loading: 骨架 })`。

- 约束:这些页面本身是 `"use client"`;`ssr:false` 在客户端组件内合法。
- 骨架 = 同高 `Skeleton`(避免布局跳动),不新造 loading 组件。
- **不用** `modularizeImports`/`compiler` 全局配置(报告 §4.4 提到但属 opt-in 实验项,本票不动 next 编译配置)。

### 2.5 图标深层导入

`layout.tsx` 10 个图标改 `@mui/icons-material/<Name>`,单行 import ×10。等价替换,零行为变化。

## 3. 设计落点

| # | 位置 | 改动 |
|---|---|---|
| 1 | `web/lib/api.ts` | `fetchWithRetry` 加 `retries` 选项;`api()` 透传 |
| 2 | `web/lib/poll.ts`(新) | `pollWhileVisible(fn, ms)` |
| 3 | `app/p/[key]/hooks/useBoardData.ts` | 轮询换 `pollWhileVisible` + `retries: 0` + 同引用短路 |
| 4 | `app/p/[key]/overview/page.tsx` | 换 `pollWhileVisible` + `retries: 0` |
| 5 | `lib/notifications-store.ts` | 换 `pollWhileVisible`(保留 focus) |
| 6 | `app/p/[key]/components/BoardCard.tsx`、`BoardColumn.tsx` | `React.memo` |
| 7 | `flow/page.tsx`、`time/page.tsx`、`sprint/[id]/components/*Chart*` | 图表 `next/dynamic` |
| 8 | `app/p/[key]/layout.tsx` | 图标深层导入 |

## 4. 验证

- **单测**(vitest,jsdom):
  - `lib/poll.test.ts`:`hidden` 时 tick 不调用;`visible` 切换立即调用一次;cleanup 清 timer + 监听。
  - `lib/api.test.ts`(若已有则扩):`retries:0` 时 502 只发 1 次;缺省仍 2 次重试。
  - `useBoardData.test.ts`:轮询 tick 在 `document.hidden=true` 时不发请求;同引用返回不触发 `setItems`。
  - `BoardCard.test.tsx` 既有用例保持绿(props 不变时不重渲染用 spy 断言一次即可)。
- **e2e**(归 QA):`web/e2e/board.spec.ts`、`web/e2e/flow.spec.ts`(图表懒加载后仍渲染)。
- **manual test**:切走标签页 1 分钟 → Network 无新增轮询;切回 → 三处各补刷一次。

## 5. 开放决策

| # | 决策 | 建议 |
|---|---|---|
| D1 | 轮询「不重试」是在 `api()` 上加 `retries` 选项,还是轮询点直接用裸 `fetch`? | 加 `retries` 选项(保留 401 清理/横幅/错误形状,裸 fetch 会复制这些逻辑) |
| D2 | 看板「数据没变就不 setState」要不要上 deep-equal / hash? | **不上**(500+ 卡片深比较成本 > 重渲染收益;真正的解法是 ETag/304 或后端版本号,归报告 D12 另票) |
| D3 | 图表懒加载要不要连带改 `next.config.mjs`(`modularizeImports`)? | 不改(实验项另票;本票只做显式 `next/dynamic`) |
| D4 | `notifications-store` 已有 `focus` 监听,是否合并进 `pollWhileVisible`? | 不合并(focus 与 visibility 语义不同,各自保留) |

## 6. 不做什么(明确范围外)

- 无 ETag/304/增量轮询(报告 D12)。
- 无 RSC 改造(§4.4 长期项)。
- 无后端任何改动。
- 无 next 编译配置改动。
## 7. As-built(2026-12-18 编码完成)

**D1–D4 用户全部同意**(2026-12-18)。落地与 §2 设计一致,偏差与取证如下。

| # | 落点 | 实际 |
|---|---|---|
| 1 | `lib/api.ts` | `api<T>(path, init, opts?: ApiOptions)` + `fetchWithRetry(..., retries = 2)`;`retries: 0` 时 502/504 只发 1 次即 `setDown` + `ApiError(0)` |
| 2 | `lib/poll.ts`(新) | `pollWhileVisible(fn, ms)`:tick 判 `document.hidden`;`visibilitychange` 仅在「隐藏过」时补刷一次(窗口内反复 focus 不重复打请求) |
| 3 | `useBoardData` | 轮询换 `pollWhileVisible(() => load(true))`;**`load(polling)` 的 `polling=true` 使三拉全走 `retries: 0`**(挂载/手刷/广播仍缺省重试);`setItems` 同引用短路 |
| 4 | `overview/page.tsx` | 同上:`load(polling)` 四个请求(project/items/group-types/sprint items)+ `listSprints` 全带 `opts` |
| 5 | `notifications-store.ts` | 定时器换 `pollWhileVisible`(`stopTimer` 存 cleanup);`unread-count` 恒 `retries: 0`(全局常驻,最贵的一处);`focus` 监听原样保留 |
| 6 | `BoardCard` | `memo(BoardCard)` + 一条渲染次数探针用例 |
| 7 | 图表 | `flow`(Bar/Line/Scatter/ChartsReferenceLine 四者全 dynamic)、`time`(Bar/Line)、`ChartBy`、`SprintChartSection`(Line);骨架 = 同高 `Skeleton` |
| 8 | `layout.tsx` | 11 个图标改深层导入(实际 11 个,spec 写 10 是估值) |

**偏差 1(范围收窄,如实记录)**:spec §2.3 原写 `BoardColumn` 也上 `memo`,**未做**。理由:`page.tsx` 给每列传的 `onDragOver/onDragLeave/onDrop/onToggleSort/onMoveArrow` 都是内联箭头函数、`list` 每次渲染新数组 —— 列级 `memo` 的浅比较永不成立,加了等于死代码。要让它生效须先把 page 的每列回调 `useCallback` + `list` `useMemo` 化(牵动看板拖拽主链),本票不做,\
留给后续渲染优化票。`BoardCard` 的 memo 不受此影响(它在列内,`it` 引用与 `load` 回调稳定,非排序模式下 `onUp/onDown` 为 `undefined`)。

**偏差 2(桩测试改造,3 处)**:`ChartBy.test.tsx` 的 `BarChart` 桩改用 `waitFor` 等异步动态导入;`sprints.test.ts`/`notifications-store.test.ts` 的 `toHaveBeenCalledWith` 参数形状随 `api()` 新签名调整为 `(url, {}, opts)`。均为桩适配,断言语义未放松。

**取证**:
- `npm test`:102 文件 / **1175 用例全绿**(新增 9 条:poll 5、api retries 2、useBoardData 隐藏后补刷+retries 1、BoardCard memo 1);
- `npx tsc --noEmit` 0 错;`npm run format:check` 绿;`node --test scripts/visual-lint.test.mjs` 绿;`npm run ratio` 2774/177 = 15.67 ≥ 8:PASS;
- 未做:非排序模式下卡片 memo 的实际省渲染**未在真实浏览器量化**(归 e2e/手测观感);`BoardColumn` memo 见偏差 1。
