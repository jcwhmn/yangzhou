# 0313 — YPJ-538:sprint header 显示 item 总数与完成数

> spec 先于实现(workflow §2)。来源:用户 2026-12-19「最好还有在什么地方可以看到 sprint 的总数」。

## 1. 目的与范围

sprint 页 header 只显示名称/状态/起止/可行性信号,没有规模信息。补一处计数,使「这个 sprint 有多少票、完成多少」一眼可见。

范围:`web/app/p/[key]/sprint/[id]/components/SprintHeader.tsx` + `web/lib/texts.ts` 文案。

不做:sprint 列表页计数、容量占用率、后端聚合字段、按状态细分。

## 2. 设计

- 数据源 = 页内 `items`(sprint 成员集,与 items 表格同源),零新增请求。
- 完成判定 = `wf`(TypeWorkflow[])中 `statusType === "FINAL"` 的状态名集合,count items 中命中者。
- 渲染位置:状态 Chip 之后的 caption 行,与起止日期并列。
- 空态:`items == null`(未载)或 `items.length === 0` 不渲染 —— 避免闪烁 0。
- 文案外置:`t.sprintPage.itemCount = "{total} 个 item · {done} 完成"`,用占位替换(同 `rolloverCounts` 惯例)。

## 3. 分支真值表

| items | FINAL 票数 | header 显示 |
|---|---|---|
| null(未载) | — | 不显示 |
| [] | — | 不显示 |
| N>0 | M | `N 个 item · M 完成` |

## 4. 影响面

仅 sprint 页 header;零后端、零契约。存量 sprint 页(含 completed)同样生效。

## 5. 验收标准

- [ ] header 显示 `N 个 item · M 完成`,N 与 items 表行数一致
- [ ] M = statusType 为 FINAL 的票数
- [ ] items 未载/为空时不渲染
- [ ] 门禁:tsc / vitest --coverage / ratio / visual-lint / prettier / next build

## 6. 开放决策

无。若「完成」口径将来要按 sprint 收尾语义(移出票不计)重定义,另票。
