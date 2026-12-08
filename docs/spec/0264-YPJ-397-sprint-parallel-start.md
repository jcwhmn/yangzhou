# spec 0264 — YPJ-397 Sprint 开始:并行开启选项(closeActive:false)

> 票:YPJ-397(V35)。来源:2026-12-07 dev 实操——sprint13 进行中、sprint5 规划中,想把 5 开起来又不动 13;后端 0237 已支持 `{"closeActive": false}`(并行开启、不收尾不迁移),Web 的 RolloverDialog 只做了「收尾+迁移」一条路。
> 现状实锤:0237 之前(`b6bf9058^`)点开始只提示「已有进行中 sprint」,确认后**并存**;0237 改为显式决策制,后端保留并行分支,Web 未给入口。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 仅 sprint 详情页「开始」按钮(planned→active 且存在其他 active 同型组时弹出的 RolloverDialog);无 active 时直启路径不变。无 CLI/api.http 变化 |
| 数据面 | 零 schema/迁移;并行路径只把新组置 active,**不写旧组状态、不迁移任何成员行**(后端 0237 既有事务) |
| 视图 | 弹窗增「方式」选择:收尾并迁移(默认,现状三条去向)/ 并行开启;并行后旧组仍 active,侧栏/看板/甘特照旧;新组 active |
| 可观测面 | 复用后端既有留痕:新组状态史 source=action;并行不产生成员迁移史(无迁移) |
| 反向操作 | 并行后旧组仍可手动收尾/完成;新组可 backward 回 planned;无新增不可逆状态 |

## ① 需求

存在 **active 同型组**时点「开始」,弹窗提供两种方式:

1. **收尾并迁移**(默认,现状不变):旧组收尾为 completed,未完成 item 按去向处理(to-new / to-backlog / keep),上行 `{closeActive:true, carryOver}`;
2. **并行开启**:旧组保持 active、成员不动,新组直接 active,上行 `{closeActive:false}` 且**不带 carryOver**(后端 400 守卫)。

其余:

- 无 active 同型组 → 不弹窗、直发 start(现状);
- 默认方式 = **收尾并迁移**(与现状兼容、保留 0237「显式决策」精神;待用户拍板,若改默认并行只改一个初始 state);
- 文案全部外置 `web/lib/texts.ts`;
- 并行时隐藏旧组收尾说明与去向 radio,显示「旧 X 保持进行中,未完成 item 留在旧组」,确认按钮文案区别于收尾;
- 失败保留弹窗可重试(沿用现状);取消/成功照旧。

**非目标**:不改后端(0237 已支持);不改自动启动(ItemsAutoSprint)、重开(reopen)、完成接盘组等内部 `closeActive:false` 路径;不做「多旧组分别处理」策略(后端已按同策略逐个收尾,并行路径不涉及旧组);不动 ConfirmFlowDialog 的无 active 直启确认。

### 操作流程(状态×动作真值表)

| 侧栏/详情状态 × 动作 | 行为 |
|---|---|
| planned、无其他 active | 点「开始」→ 原有轻确认 → active;不出现 RolloverDialog |
| planned、有 1 个 active | 点「开始」→ RolloverDialog:方式默认「收尾并迁移」,去向默认移入新组 |
| 同上,选「并行开启」→ 确认 | 上行 `{closeActive:false}`;新组 active、旧组仍 active、成员零迁移、弹窗关闭 |
| 同上,保持「收尾并迁移」+ 去向 → 确认 | 上行 `{closeActive:true, carryOver}`;旧组 completed、成员按去向(现状) |
| 同上,打开弹窗后取消 | 无请求、无变更(现状) |
| 同上,计数未载 | 确认禁用(现状);并行方式同样等计数(简单一致) |
| 并行后再次点旧组开始? | 旧组已 active,无开始出边,按钮不存在(现状) |
| 服务端失败(guard/网络) | 报错条,弹窗保留可重试(现状) |

### 页面示意图(ASCII)

默认(收尾并迁移):

```
开始「Sprint 5」
检测到进行中的 Sprint:「Sprint 13」
未完成 item:3 个(已完成 2 个留历史段)
方式:
  (•) 收尾旧 Sprint 并迁移未完成 item      ← 默认
  ( ) 并行开启(旧 Sprint 保持进行中)
旧 Sprint 将收尾为「已完成」,未完成 item 去向:
  (•) 移入新 Sprint「Sprint 5」
  ( ) 回池 Backlog
  ( ) 留在旧 Sprint(仅收尾,成员不动)
                             [取消] [开始并收尾]
```

选择并行:

```
开始「Sprint 5」
检测到进行中的 Sprint:「Sprint 13」
方式:
  ( ) 收尾旧 Sprint 并迁移未完成 item
  (•) 并行开启(旧 Sprint 保持进行中)      ← 选中
旧 Sprint 保持进行中,未完成 item 留在旧组,不迁移。
                             [取消] [并行开始]
```

## ② 详细设计(代码级)

1. `web/lib/texts.ts`(sprintPage):新增
   - `rolloverModeTitle: "方式:"`
   - `rolloverModeRollover: "收尾旧{type}并迁移未完成 item"`
   - `rolloverModeParallel: "并行开启(旧{type}保持进行中)"`
   - `rolloverParallelNote: "旧{type}保持进行中,未完成 item 留在旧组,不迁移。"`
   - `rolloverParallelConfirm: "并行开始"`
2. `web/lib/sprints.ts`:新增纯函数
   ```ts
   export type RolloverMode = "rollover" | "parallel";
   export function rolloverStartBody(mode: RolloverMode, carryOver: CarryOver) {
     return mode === "parallel"
       ? { closeActive: false }
       : { closeActive: true, carryOver };
   }
   ```
   `CarryOver` 类型从 RolloverDialog 移入/复用到 lib(或 lib 定义、组件 import,单向依赖:`RolloverDialog` → `sprints.ts`)。
3. `RolloverDialog.tsx`:
   - 新增 `mode` state(默认 `"rollover"`),打开时与 carry 一起重置;
   - 方式 RadioGroup 置于计数字段之后;
   - `mode === "parallel"` 时:不渲染 `rolloverOldClose` 与去向 RadioGroup、渲染 `rolloverParallelNote`;确认按钮文案 = `rolloverParallelConfirm`;
   - `onConfirm` 签名改 `(mode: RolloverMode, carryOver: CarryOver)`(页面并行时忽略 carry)。
4. `page.tsx confirmRollover(mode, carryOver)`:改用 `rolloverStartBody(mode, carryOver)`;成功分支不变(重拉 sprint/items、关弹窗)。
5. 测试:
   - `RolloverDialog.test.tsx`:签名适配;新增「默认方式=收尾」「选并行后确认回调并行 + 隐藏去向」「并行时按钮文案=并行开始」「重新打开重置回默认方式」;现有 3 条去向断言保持。
   - `sprints.test.ts`:`rolloverStartBody` 两例(收尾带 carryOver;并行恒 `{closeActive:false}` 无视 carry)。
   - 页面级请求体用纯函数覆盖,不造 page 单测(仓规)。

**否决的备选**:

- 独立「并行开始」按钮(与「开始」并列):误触风险高,且 0237 的语义是「有并存才需决策」,放弹窗内二选一最贴合;
- 把后端默认改成 `closeActive:false`:违反 0237 显式决策契约,零票面授权;
- 并行时仍显示/可改去向 radio(灰置):并行下无迁移语义,显示只会误导。

## ③ 手工测试用例(供用户 build/debug)

落档 `docs/testing/manual-cases/2026-12-09-YPJ-397.md`:

1. 有 active sprint 时对 planned 点「开始」:弹窗出现两种方式,默认收尾并迁移。
2. 直接确认(收尾):旧 sprint completed、未完成 item 按默认移入新 sprint(与现状一致)。
3. 选「并行开启」→ 确认:新 sprint active、旧 sprint **仍 active**、旧组未完成 item 一个不少、`/groups` 看两 active。
4. 并行后 reload:两 sprint 都 active;侧栏/看板正常。
5. 无 active sprint 时点开始:不弹窗,直接 active。
6. 取消:无任何变更。

## As-built

- 实现(2026-12-09,分支 `feat/YPJ-397-sprint-parallel-start`):
  - `web/lib/texts.ts`:新增方式/并行说明/并行按钮 5 条文案。
  - `web/lib/sprints.ts`:导出 `CarryOver`/`RolloverMode`/`rolloverStartBody`(并行恒 `{closeActive:false}`,收尾带去向)。
  - `RolloverDialog.tsx`:方式 RadioGroup(默认收尾);并行态隐藏收尾说明与去向 radio、显示保持进行中说明、按钮「并行开始」;重开重置方式与去向。
  - `page.tsx confirmRollover(mode, carryOver)`:改用 `rolloverStartBody` 上行。
  - 后端零改动(0237 既有契约);`api.http` 已有 closeActive=false 自包含节,无需改。
- 默认方式 = **收尾并迁移**(用户拍板)。
- 测试:`RolloverDialog.test.tsx` 签名适配 + 新增并行态 2 例 + 重开重置方式断言;`sprints.test.ts` 新增 `rolloverStartBody` 2 例。
- 验证:web `npm test` 867 全绿 / `tsc` / `prettier --check` / ratio 14.06 PASS;后端未改不跑 gradle。
- 未做:e2e(页面级请求体由纯函数覆盖,视觉走手工用例)。