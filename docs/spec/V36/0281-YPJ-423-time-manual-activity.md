# Spec 0281 — YPJ-423 工时手动动作(补录/开始/停止计时)进活动流留痕

> 2026-12-12 立稿。来源:YPJ-423 票面(2026-12-11 用户拍板翻案 I2 部分:系统计算/自动路径不记维持,**用户手动动作必须留痕**)。

## 0. 影响面清单(影响面硬门,五列)

| 面 | 回答 |
|---|---|
| 入口 | 仅既有 REST:`POST /items/{itemId}/time-entries`(三分支:minutes 补录 / 起止补录 / 开计时)、`POST /time-entries/{entryId}/stop`。无新端点、无参数变更 → api.http 零改动 |
| 数据面 | 只写 `item_activity`(新增 5 行 kind);`time_entry` 零 schema 改动;V96 仅改 `ck_item_activity_kind` 约束(32→37),不动存量行 |
| 视图 | 详情页活动页签:每类动作多一行,`activityLabel` 中文标签 + old→new 渲染;其余视图零变化(活动行不进看板/甘特/汇总) |
| 可观测面 | 本票即可观测面变更;同步 `docs/architecture/events-item-activity.md`(§矩阵第 6 行、I2 决策行改写) |
| 反向操作 | 删除工时/编辑工时是否留痕 = **开放决策**(下 §④),本票先不做;活动行无删除入口,无级联问题 |

> 拍板(2026-12-12,用户):**原则上所有用户能做的操作全部要留痕**(部门审计可追溯)→ D1/D2/D3 全部留痕,D1–D3 关闭。

## ① 需求

- 工时全部用户可达动作进 item 活动流,actor 必填(UI 优先判据:UI 有的操作才算功能):
  1. **补录 minutes**(create,minutes 非空)→ kind `time_logged`,new = 「N 分钟」(+备注有则缀注);
  2. **起止补录**(create,startedAt/endedAt 成对;UI 无入口,API-only/工时建议落账)→ kind `time_logged`,new = 「start ~ end」ISO 文本;
  3. **开始计时**(create,均空)→ kind `time_started`,new = startedAt;
  4. **停止计时**(stop,**含开新计时自动停旧**——自动停由用户的「开新」动作触发,属用户行为链)→ kind `time_stopped`,old = startedAt,new = endedAt;
  5. **编辑工时**(update:minutes/note/confirm,UI 行内编辑)→ kind `time_edited`,old = 原 minutes,new = 新 minutes(备注变化缀注);
  6. **删除工时**(delete,UI 删除按钮)→ kind `time_deleted`,old = 「start ~ end · N 分钟」。
- **系统路径不写**:WorkTimeScheduler/引擎派生区间重算(有 `source_key` 的 auto 段重建)、GitHub 自动路径,零改动(不经过 TimeEntryService 的写入口)。
- 白名单扩值 V96:`time_logged` / `time_started` / `time_stopped` / `time_edited` / `time_deleted`(32→37,复制 V95 全量再追加,纪律 §流程 6)。
- 前端 `activityLabel` 加三条中文标签;old/new 渲染走 ActivityTab 既有 old→new 通用形态,零组件改动。
- 台账 `docs/architecture/events-item-activity.md`:§矩阵第 6 行改「手动动作进(YPJ-423),系统计算仍不进」;§I2 决策行同步改写。
- **非目标**:FF/工时统计口径变更;update/delete 留痕(开放决策);旧活动行回填。

## ② 详细设计(代码级)

后端(纯后端票,前端只加标签):

1. `backend/persistence/src/main/resources/db/migration/V96__item_activity_time_manual.sql` — drop/add `ck_item_activity_kind`,kind 全量 32 + 3 新。
2. `TimeEntryService.kt` — 注入 `ItemActivityLogger`;六处写活动行(actor = `memberService.current()`):
   - create 三分支各自 log;stop 在 save 后 log;update/delete 各 log;
   - old/new 文本直接放 ISO/分钟数,不做本地化(与 dates_changed 惯例一致);
   - 计时开新自动停旧:forEach 停旧处逐条补 `time_stopped`(new = Instant.now()),再记 `time_started`——同一事务内两行,审计链完整;
   - update 无变化(非 confirm 且 minutes/note 未变)不记;confirm 冻结无值变化也不记(值没变,留痕无意义);delete 记被删区间。
   - 自己停自己:stop 入口已保证 entry.memberObjectId == actor,无需额外判断。
3. `web/app/p/[key]/i/[itemId]/types.ts` — `activityLabel` 追加:`time_logged: "工时补录"`、`time_started: "开始计时"`、`time_stopped: "停止计时"`。

否决的备选:合一 kind `time_changed`+payload JSON——需改 ActivityTab 渲染,且丢失按 kind 过滤粒度,弃;开始/停止共用 `time_logged`——动作语义混同,复盘可读性差,弃;自动停旧不记——审计对不上账,用户否决,弃。

## ③ 手工测试用例(落 `docs/testing/manual-cases/2026-12-12-YPJ-423.md`)

1. In Progress 票上点「开始计时」→ 活动页签出现「开始计时」行(actor = 本人)。
2. 点「停止计时」→ 出现「停止计时」行,old→new = 开始→结束时刻。
3. 补录 30 分钟 → 「工时补录」行,new = 30 分钟。
4. 起止补录 → 「工时补录」行,new = 起止 ISO。
5. 编辑一条工时的分钟数 → 「工时修改」行,old→new = 原→新分钟。
6. 删除一条工时 → 「工时删除」行,old = 被删区间。
7. 有计时中再开另一票计时 → 旧计时自动停:出现「停止计时」(旧条)+「开始计时」(新条)两行。
8. 引擎自动派生(如有 GitHub 自动段重算)→ 活动页签**无**新行。
9. 打开另一成员视角:同样能看到 actor 名(只读验证)。

## ④ 开放决策清单

- D1 编辑工时留痕:**✅ 已拍板留**(2026-12-12,原则:用户可达操作全留痕)。
- D2 删除工时留痕:**✅ 已拍板留**。
- D3 自动停旧补 `time_stopped`:**✅ 已拍板补**(属用户「开新」动作链,审计对账需要)。
- 无未决项。

## ⑤ As-built

(完工后回填)
