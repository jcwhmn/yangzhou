# 0376 — YPJ-637:侧栏回页即刷新(外部变更 / 多端改组的可见性缺口)

> 票:YPJ-637(V42 插队缓冲区,预估 1h)。2026-12-21 用户 prod 实发现。
> 方案 = 票面 **A(回页即刷新)**:票面 §方案 已标「建议 A,增量极小」,本 spec 按其落地。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `web/lib/refreshOnReturn.ts`(新) | 抽出 `refreshOnReturn(fn)`:`blur`/`hidden` 记「离开过」,回到可见且聚焦时**补一次**;同一次离开只补一次(反复 focus 不重复打请求);返回卸载函数 |
| `web/lib/refreshOnReturn.test.ts`(新) | 5 例:blur→focus 一次、hidden→visible 一次、反复 focus 不重复、未离开不触发、卸载后不触发 |
| `web/app/p/[key]/layout.tsx` | 新 `useEffect`:挂载时装 `refreshOnReturn(loadChrome)`,随 `key` 变化重装/清理 |
| `docs/agent/testing.md` 等 | 不动(纯前端行为,无口径变化) |

**为什么抽到 `lib/` 而不是在 layout 里内联**:`layout.tsx` 属页面/路由,按 frontend-testing「不硬造页面单测」的口径;抽成 `lib/` 纯函数才既有真单测(`lib/**` 走 ≥95/90 门禁),又不给 layout 造假用例。

## 1. 设计

```text
refreshOnReturn(fn)
  ∂ 装 blur / visibilitychange
  blur 或 hidden      -> left = true
  focus 或 visible    -> if left then { left = false; fn() }   # 只补一次
  卸载:摘两个监听
```

- **只认「离开过」**:光标在页内反复点鼠标、切换输入框产生的 focus 不触发请求(票面验收「未聚焦/后台标签不产生额外请求」)。
- 与既有 `pollWhileVisible`(spec 0340)同型去重思路:那个是「隐藏过才补刷」,这个是「离开过才补刷」;不引入定时器、不与 605 的轮询口径冲突(不在 `/board` 外新增周期请求)。
- `loadChrome()` 走既有单请求聚合(`/api/projects/{key}/chrome`),不加端点、不加参数。
- 范围只做 chrome(票面症状是 Sprint 段);里程碑/flag 段同 layout 但**本轮不动**(见开放决策 1)。

## 2. 现状实锤(票面已证,勿重复查)

- `chrome` 只在 layout 挂载 + 同 tab 的 `sprints-changed`/`releases-changed` 事件时重拉;`sprints-changed` 只由 UI 动作派发(`lib/sprints.ts` `sprintAction`)。
- 多 agent 绕开 UI 走 REST 激活 sprint → 浏览器无事件 → 侧栏停旧值;**数据没脏,整页刷新即恢复**。

## 3. 用例矩阵(前端单测)

| # | 动作 | 断言 |
|---|---|---|
| 1 | `blur` → `focus` | `fn` 恰好 1 次 |
| 2 | `visibilitychange` hidden → visible | `fn` 恰好 1 次 |
| 3 | `blur` 后连打 `focus`×3 | 仍 1 次(去重) |
| 4 | 仅 `focus`(没离开过) | 0 次 |
| 5 | 卸载后再 `blur/focus` | 0 次(监听已摘) |

## 4. 验收标准

1. `pnpm/npm test`(vitest 全量)绿;`npx tsc --noEmit` 0 错;`npm run format:check` 干净;`npm run ratio` 门禁绿(分母不变)。
2. `lib/**` 门禁不回退(新文件 5 例覆盖全分支)。
3. 行为验收(归 QA / 人):另一客户端经 API 改组 → 切回标签页 → 侧栏 1 次请求内更新;页内点鼠标不产生请求。

## 4.1 As-built(2026-12-21,老二)

- 落地面:`web/lib/refreshOnReturn.ts`(新, 43 行)+ `layout.tsx` 3 行挂载 + 测试 5 例;无新依赖、无新端点、无样式/组件改动。
- 去重实证:反向探针(未提交)删掉 `onFocus` 的 `if (!left) return` → 「同一次离开反复 focus 只补一次」「没离开过就不触发」**两例同红**;还原后 5/5 绿。
- 验证:`npx vitest run lib/refreshOnReturn.test.ts` 5/5;`npm test` 1225/1225(108 files);`npx tsc --noEmit` 0 错;`npm run format:check` 干净;`npm run ratio` 16.29 ≥ 8.0 PASS(先在该 worktree 跑了 `backend ./gradlew test`,分子 1675/1225);`node --test scripts/visual-lint.test.mjs` 0 fail。
- 新 worktree 需先 `pnpm install --frozen-lockfile`(25s),否则 vitest 报 `Cannot find package 'vitest'`。

## 5. 开放决策

1. `loadMilestones` / `loadFlags` 是否同样随回页刷新?**本轮不做**(票面症状只在 Sprint 段;扩到全部侧栏段会把「回页」变成三条请求,要单独拍板)。
2. 是否给侧栏加「数据可能过期」角标?**不做**(方案 B/C 已排除)。
3. 轮询口径(605 定「常规轮询只打 `/board`」)不变:本方案是**事件驱动的一次性补刷**,不是周期轮询。