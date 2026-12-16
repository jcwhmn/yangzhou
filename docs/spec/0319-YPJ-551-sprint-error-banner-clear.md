# Spec 0319 — YPJ-551 sprint 页报错横幅不随成功清除

> 补录说明:实现(commit `0b00f0cf`)先于本 spec 落地,spec 由 user 手测通过后补写(2026-12-17,老二线)。
> 原实现注释误写 `spec 0351`(该号不存在),本次一并改为 `0319`。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | sprint 详情页(`web/app/p/[key]/sprint/[id]/page.tsx`)的全部动作入口 + `useSprintData` 重载 effect |
| 数据面 | 无(纯前端 `error` state 生命周期,不碰接口/库) |
| 视图 | 报错横幅(`<Alert severity="error">`)的可见时机:成功路径后立即消失 |
| 可观测面 | 用户看到「上一步失败」残留的窗口消失;无新日志/指标 |
| 反向操作 | 纯 UI state 改动,revert commit 即回退,无数据后果 |

## 1. 需求

**问题(用户实测 2026-12-17)**:sprint 详情页 `<start>` 先因 409「数据约束冲突」失败 → 横幅显示该错误 → 重试成功、sprint 已「进行中」,**横幅仍在**,须退出页面重进才消失。

**根因**:`error` state 只在各动作的 `catch` 里 `setError(...)` 写入,**任何成功路径都不清空**;唯一清空点是页面卸载重挂。

- **范围内**:所有会写 `error` 的动作入口 + 数据重载成功后清空。
- **非目标**:改 Snackbar 自动消失、给横幅加关闭按钮、改横幅样式/位置(交互变更另议);后端错误文案。
- **不做兜底假设**:不依赖「重载页面」清错,一次动作即得到正确状态。

## 2. 详细设计

### 2.1 统一约定

每个动作入口**先 `setError("")`,再 `try`**;失败由 `catch` 覆写本次真实消息 —— 保证「横幅反映最近一次动作结果」,而非第一次失败。

```text
on(动作)
  setError("")           # 清上一次
  try  → 后端 → 成功(横幅保持空)
  catch → setError(本次消息)(显示最新一条)
```

### 2.2 覆盖点(实况 = 8 处页面入口 + 1 处 hook)

| 位置 | 函数 |
|---|---|
| page.tsx:92 | `changeStatus`(含 `switch`/`start`/`complete`/`backward` 的出边分派;`startSprint` 走它) |
| page.tsx:113 | `reparent`(改挂父 epic) |
| page.tsx:171 | `confirmRollover`(开跑滚存确认) |
| page.tsx:264 | `confirmDisposition`(完成后的成员处置) |
| page.tsx:327 | `doBacklogAll`(全部回 Backlog) |
| page.tsx:404 | `doBackward`(active→planned 退回) |
| page.tsx:422 | `doGeneric`(自定义工作流出边) |
| page.tsx:475 | `applyMembership`(成员增删 + 预估录入) |
| useSprintData.ts:38 | 重载 effect 入口(拉取成功后横幅归零;失败仍由该 hook 的 catch 覆写) |

### 2.3 状态×动作真值表(横幅)

| 当前横幅 | 动作结果 | 结果横幅 |
|---|---|---|
| 空 | 成功 | 空(不变) |
| 有(旧错) | 成功 | **空**(本票核心修复) |
| 有(旧错) | 失败 B | B(只显示最新一条,不叠加) |
| 空 | 失败 A | A |
| 有(旧错) | 重载成功 | 空 |

### 2.4 备选与否决

- **改 Snackbar(自动消失)**:交互语义变化(用户可能正好错过错误),另议 —— 否决。
- **在 `useEffect` 监听到 `sprint` 变化时清错**:间接、依赖渲染时序,且会被「拉取成功但内容未变」的场景漏掉 —— 否决。
- **给横幅加关闭按钮**:新增交互面,不解决根因 —— 否决。

## 3. 手工测试用例

见 `docs/testing/manual-cases/2026-12-17-YPJ-551.md`(T1 失败→成功清横幅;T2 连续失败只留最新),已由 user 手测通过。

## 4. As-built(2026-12-17)

- 代码:8 处页面入口 + `useSprintData` 重载 effect 前置 `setError("")`;`useSprintData.test.ts` 增 1 例(重载成功即清空)。
- 门禁(commit `0b00f0cf` 时本地):vitest 1137 绿 / ratio 15.14 / visual-lint / prettier / `tsc --noEmit` / `next build` 全绿。
- QA Runner:`manual test` 2 项转人工 → user 手测「通过」(2026-12-16 21:38 票面 comment)。
- 本 spec 补录 + 注释 `0351→0319` 为第二个 commit(纯文档/纯注释,行为零变化)。