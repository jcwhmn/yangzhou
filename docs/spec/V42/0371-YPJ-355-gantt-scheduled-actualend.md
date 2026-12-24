# 0371 — YPJ-355:甘特 scheduled 谓词补 actualEnd(两分组互补)

> 票:YPJ-355(V42 插队缓冲区,预估 0.5h)。来源台账 **A78**(YPJ-347 写甘特纯派生单测时发现)。

## 0. 影响面

| 位置 | 改动 |
|---|---|
| `gantt/hooks/useEnvelope.ts` | `scheduled` 谓词补 `|| r.actualEnd`(与 `unscheduled` 的 `!r.actualEnd` 互补) |
| `gantt/hooks/useEnvelope.test.ts` | 新增「仅 actualEnd 行」→ 在 scheduled、不在 unscheduled |
| `spec/V33/0215` §As-built | 分支覆盖率数字按实测更新 |

## 1. 现状与口径

- 现行 `scheduled = startDate || dueDate || hasKid || anchorDate || actualStart || groupStartOf`,**漏 actualEnd**。
- `unscheduled` 已按 SRS v4 §5.4(评审 P0-2)排除 `actualEnd`(直建 FINAL 的完成点须在主面板渲染)。
- 两谓词不互补 → 只带完成点(仅 actualEnd)的行两分组皆落空,主管面不渲染该行。
- 可达性:后端当前不可达(台账 A169:直建 FINAL 时 actualStart=actualEnd),属**防御性缺口**,不新增语义、不动 `summaryOf` 包络。

## 2. 用例

| # | 用例 | 断言 |
|---|---|---|
| 1 | 行只有 actualEnd(无 start/due/anchor/actualStart/子/group 锚) | `scheduled` 含该行;`unscheduled` 不含 |
| 2 | 既有 unscheduled 用例 | 不回归(仍不含 actualEnd 行) |

## 3. 验收

1. `cd web && pnpm test` 全绿;`tsc --noEmit` 0 锁;`pnpm run format` 干净;`pnpm run ratio` ≥ 8.0。
2. 0215 §As-built 覆盖率数字已按实测更新。
3. 不动 SRS/包络计算(`summaryOf` 完成点分支已有测试)。