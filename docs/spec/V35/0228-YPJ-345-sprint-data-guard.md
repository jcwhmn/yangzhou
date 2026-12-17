# spec 0228 — YPJ-345 useSprintData 序号守卫被无条件 setSprint 覆盖(A77)

## ① 需求

来源:YPJ-338 写 `useSprintData` 单测时发现(台账 A77),票 YPJ-345(0.5h)。

- **现状**:`useSprintData.ts` 初始加载 `.then` 里

  ```ts
  if (sprintVer.current === ver) setSprint(s);
  setSprint(s);            // ← 无条件覆盖
  ```

  spec 0110 的版本号防乱序守卫(「初始加载的慢响应不得覆盖动作后的本地状态」)形同虚设:慢首响晚到仍会把 page 动作后的本地 `sprint` 覆盖回旧值(UI 回跳)。
- **目标**:删掉无条件的 `setSprint(s);`,守卫恢复唯一写入口。
- **非目标**:不改数据拉取结构;`items/statuses/groups/l1Key/typeName/wf` 的无条件落位不动(动作后重拉时这些字段随 ver bump 后的新请求更新,与本守卫无关)。

## ② 详细设计

改一处一行:`web/app/p/[key]/sprint/[id]/hooks/useSprintData.ts`——删 `if (sprintVer.current === ver) setSprint(s);` 后的无条件 `setSprint(s);`,守卫行保留为 sprint 的唯一写入点。否决备选:同时给 items 等加守卫——票面非目标,且动作路径会 bump ver 后重拉,加守卫反而需要动作路径自己 ver++ 的现行约定之外的新协议。

### 真值表(慢首响竞态)

| 时序 | sprintVer.current vs ver | sprint 状态 |
|---|---|---|
| 初始加载正常先到 | 相等 | setSprint(首响值) |
| 动作先落本地状态(ver bump),慢首响晚到 | 不等 | 守卫丢弃,本地新状态保留 |
| 动作先落本地状态,慢首响晚到(**修复前**) | — | 被无条件覆盖回旧值(UI 回跳,缺陷) |

### 测试(现有 7 例 → 8 例)

- 新增 1 例「旧响应晚到不覆盖新状态」:`getSprintMock` 首次返回未决 promise → renderHook → 模拟动作后本地状态(`setSprint(local)` + `sprintVer.current += 1`)→ resolve 旧值 → 断言 `sprint` 仍为 `local`(其余字段 items 照常落位)。修复前该例红、修复后绿。

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-345-1 sprint 详情页首屏加载完成前快速执行一个动作(如改属性/移动条目),UI 不回跳到旧 sprint 数据
- [x] M-345-2 `npx vitest run app/p/[key]/sprint/[id]/hooks/useSprintData.test.ts` 8 例绿(agent 实测)
