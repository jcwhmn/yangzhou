# 0314 — YPJ-539:sprint 时间线聚合 item 级开始工作/完成工作时刻

> spec 先于实现(workflow §2)。来源:用户 2026-12-19「每个 item 开始工作和完成工作的时间,在日志里能看到就可以了」。

## 1. 目的与范围

sprint 页「时间线」当前只聚合组级三源(组状态迁移 / 组级事件 / 成员进出),看不到票的工作时刻。本票增第四源:**item 级 started / completed 事件**。

范围:`ItemGroupService.getGroupTimeline()` 后端 + `GroupHistoryLog.tsx` 前端渲染分支。

不做:item 每条状态迁移全量入流(只取工作起点/完成两个时刻);按 item 折叠;新表/新端点。

## 2. 数据与口径

- 源:`item_status_history`(既有表),批量查询 `findByItemObjectIdInOrderByCreatedAtAscIdAsc`(既有方法,同文件 426 行已有同款用法)。
- 参与 item = 该组 member history 里出现过的 itemObjectId 集(现成,零新增查询)。
- START / FINAL 判定来自**项目 workflow 状态**(`statuses.findByProjectObjectIdOrderByPosition` → `statusType`),不硬编状态名,与 `LifecycleTimes`(spec 0171)同源。

## 3. 分支真值表(事件扫描,不套快照)

| 迁移行(from → to) | started | completed |
|---|---|---|
| START → 非 START 非 FINAL | ✓ (该行 createdAt) | — |
| 非 START 非 FINAL → FINAL | — | ✓ |
| START → FINAL(直跳) | ✓ | ✓(同一时刻,两行) |
| FINAL → 非 START(重开) | — | — |
| 任意 → START | — | — |

补充:起点的判据是 `from ∈ {START, FINAL}` 且 `to ∉ START` —— 重开(FINAL 出边)算新一轮起点,与 `LifecycleTimes` 注释口径一致。多轮完成各产一行,天然支持。

## 4. 契约

`GroupTimelineDto` **不增字段**;新增 `kind` 取值 `"item"`,`action ∈ {started, completed}`,`itemNumber`/`itemTitle`/`createdAt` 复用。**向后兼容的加值**,无 breaking。前端 `kind==="item"` 分支渲染 `KEY-N 标题 · 开始工作/完成工作`。

## 5. 影响面

- 时间线行数变多(每票每轮最多 2 行)——首屏 50 条可能被淹没,接受(分页可加载更多);实测过密另议折叠。
- 无 schema/迁移改动;组时间线既有三类行的语义与排序不变。

## 6. 验收标准

- [ ] 时间线出现 item 级「开始工作」「完成工作」行,时间与状态迁移行一致
- [ ] 直跳终态产两行(同刻)
- [ ] 重开后再完成,completed 各一行
- [ ] 迁回 START 不产 started(回退到待办不算开工)
- [ ] 后端单测覆盖上述 4 条分支;jacoco 分支覆盖不倒退
- [ ] 前端用例覆盖 `kind=item` 渲染分支
- [ ] 门禁:gradle build + integrationTest / tsc / vitest --coverage / ratio / visual-lint / prettier

## 7. 开放决策

无。若将来要「按 item 折叠成一行区间」或把每条状态迁移都入流,另票。
