# Spec 0281 — YPJ-423 工时手动动作(补录/开始/停止计时)进活动流留痕

> 2026-12-12 立稿。来源:YPJ-423 票面(2026-12-11 用户拍板翻案 I2 部分:系统计算/自动路径不记维持,**用户手动动作必须留痕**)。

## 0. 影响面清单(影响面硬门,五列)

| 面 | 回答 |
|---|---|
| 入口 | 仅既有 REST:`POST /items/{itemId}/time-entries`(三分支:minutes 补录 / 起止补录 / 开计时)、`POST /time-entries/{entryId}/stop`。无新端点、无参数变更 → api.http 零改动 |
| 数据面 | 只写 `item_activity`(新增 3 行 kind);`time_entry` 零 schema 改动;V96 仅改 `ck_item_activity_kind` 约束(32→35),不动存量行 |
| 视图 | 详情页活动页签:每类动作多一行,`activityLabel` 中文标签 + old→new 渲染;其余视图零变化(活动行不进看板/甘特/汇总) |
| 可观测面 | 本票即可观测面变更;同步 `docs/architecture/events-item-activity.md`(§矩阵第 6 行、I2 决策行改写) |
| 反向操作 | 删除工时/编辑工时是否留痕 = **开放决策**(下 §④),本票先不做;活动行无删除入口,无级联问题 |

## ① 需求

- 工时三类用户手动动作进 item 活动流,actor 必填:
  1. **补录 minutes**(create,minutes 非空)→ kind `time_logged`,new = 「N 分钟」(+备注有则缀注);
  2. **起止补录**(create,startedAt/endedAt 成对)→ kind `time_logged`,new = 「start ~ end」ISO 文本;
  3. **开始计时**(create,均空)→ kind `time_started`,new = startedAt;
  4. **停止计时**(stop)→ kind `time_stopped`,old = startedAt,new = endedAt。
- **系统路径不写**:WorkTimeScheduler/引擎派生区间(有 `source_key` 的 auto 段)、GitHub 自动路径,零改动(它们不走 create/stop 的手动入口)。
- 白名单扩值 V96:`time_logged` / `time_started` / `time_stopped`(32→35,复制 V95 全量再追加,纪律 §流程 6)。
- 前端 `activityLabel` 加三条中文标签;old/new 渲染走 ActivityTab 既有 old→new 通用形态,零组件改动。
- 台账 `docs/architecture/events-item-activity.md`:§矩阵第 6 行改「手动动作进(YPJ-423),系统计算仍不进」;§I2 决策行同步改写。
- **非目标**:FF/工时统计口径变更;update/delete 留痕(开放决策);旧活动行回填。

## ② 详细设计(代码级)

后端(纯后端票,前端只加标签):

1. `backend/persistence/src/main/resources/db/migration/V96__item_activity_time_manual.sql` — drop/add `ck_item_activity_kind`,kind 全量 32 + 3 新。
2. `TimeEntryService.kt` — 注入 `ItemActivityLogger`;四处写活动行(actor = `memberService.current()`):
   - create 三分支各自 log;stop 在 save 后 log;
   - old/new 文本直接放 ISO/分钟数,不做本地化(与 dates_changed 惯例一致);
   - 计时开新自动停旧:只记 `time_started` 一行,**不给被停的旧计时补 `time_stopped`**(旧条目 endedAt 由系统填,属系统路径——保持与 I2 精神一致)。
3. `web/app/p/[key]/i/[itemId]/types.ts` — `activityLabel` 追加:`time_logged: "工时补录"`、`time_started: "开始计时"`、`time_stopped: "停止计时"`。

否决的备选:合一 kind `time_changed`+payload JSON——需改 ActivityTab 渲染,且丢失按 kind 过滤粒度,弃;三分支复用一个 `time_logged`——开始/停止是两种动作语义,复盘可读性差,弃。

## ③ 手工测试用例(落 `docs/testing/manual-cases/2026-12-12-YPJ-423.md`)

1. In Progress 票上点「开始计时」→ 活动页签出现「开始计时」行(actor = 本人)。
2. 点「停止计时」→ 出现「停止计时」行,old→new = 开始→结束时刻。
3. 补录 30 分钟 → 「工时补录」行,new = 30 分钟。
4. 起止补录 → 「工时补录」行,new = 起止 ISO。
5. 引擎自动派生(如有 GitHub 自动段重算)→ 活动页签**无**新行。
6. 打开另一成员视角:同样能看到 actor 名(只读验证)。

## ④ 开放决策清单(给用户拍板,默认不实现)

- **D1 编辑工时(update:改 minutes/备注/confirm)是否留痕?** 建议:留(kind `time_logged` 复用或新增 `time_edited`)——否则「补了 30 又改成 60」无痕。默认:本票不做。
- **D2 删除工时是否留痕?** 建议:留 `time_deleted`(old = 被删区间)。默认:本票不做。
- **D3 开新计时自动停旧,被停的旧计时是否补一行?** 本票设计:不补(系统路径);如你想要完整链路可改。

## ⑤ As-built

(完工后回填)
