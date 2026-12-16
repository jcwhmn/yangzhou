# 0312 — YPJ-537:sprint 图表数值标签

> spec 先于实现(workflow §2 spec 门)。来源:用户 2026-12-19「在状态分布和成员负载 chart 上写上状态(数值)」。

## 1. 目的与范围

sprint 页两张图(状态分布 / 成员负载)目前只画条形长度,读者需估数。本票在条形末端显示计数,使图自洽可读。

范围:`web/app/p/[key]/sprint/[id]/components/ChartBy.tsx` 一处(两视图共用同一组件)。

不做:配色/排序/图例改造、点击钻取、后端改动。

## 2. 设计

- `BarChart` series 增 `barLabel="value"`(MUI x-charts v9 内置),横向布局即条形末端显示该行计数。
- 数据源不变:页内 items 现算 `Map<name, count>`。
- 标签溢出:MUI 对过窄条自动隐藏标签,接受为退化行为,不自绘。

## 3. 分支真值表

| 视图 | y 轴 | 条形数值 |
|---|---|---|
| byStatus | 状态名(按 workflow 顺序,未入 order 的追加在后) | 该状态 item 数 |
| byAssignee | 成员名(未指派落「未指派」) | 该成员 item 数 |
| items 为空 | 空图 | 无条 |

## 4. 影响面

仅 sprint 页图表区;零后端、零契约。用户已声明「不好就去掉」→ revert 即回原样。

## 5. 验收标准

- [ ] 两视图每条末端显示整数计数
- [ ] 计数与 SprintItemsTable 行数自洽
- [ ] 门禁:tsc / vitest --coverage / ratio / visual-lint / prettier / next build
- [ ] 单元测试断言 series barLabel 生效(以 props 断言,不测 MUI 渲染细节)

## 6. 开放决策

无。
