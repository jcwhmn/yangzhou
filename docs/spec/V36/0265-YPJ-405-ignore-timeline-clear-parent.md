# spec 0265 — YPJ-405 子条目『忽略原时间线』可清空父排期(218×0150 H2 回填冲突)

> 票:YPJ-405(V36)。来源:2026-12-09 YPJ-377/384 收尾验证实锤。
> 根因:218 处置弹窗『忽略原时间线』发 `PATCH {startDate:"", dueDate:""}`;0150 H2 用 `start = newStart ?: current.startDate` 判定「start 有」,显式清空 start 时仍回落到存量 start → due 按预估回填 → 结果态 `start=null, due!=null` → 400「须先填开始日期」,子条目创建失败、父排期未清。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 详情页点子条目『添加』→ 218 处置弹窗『忽略原时间线』;只影响该 PATCH 请求的结果 |
| 数据面 | 只改 `items.start_date/due_date` 的这组 PATCH 结果;不动 schema;无级联(子条目创建在 PATCH 之后) |
| 视图 | 父排期成功清空(甘特计划条消失);子条目正常创建;其余日期互算场景不变 |
| 可观测面 | 沿用 `dates_changed` 活动;回填警告在此路径不再出现(本来也不该回填) |
| 反向操作 | 清空后再填日期/预估,仍走 0150 既有互算;无不可逆 |

## ① 需求

- 父 item 有预估、已铺算 start/due 时,『忽略原时间线』必须能清空父排期并创建子条目(200,start/due 均 null)。
- 既有语义不动:
  - 只清 due(不带 startDate)→ H2 仍按「结果态 start + 预估」回填 due + 警告;
  - 只清 start(带 due 或存量 due 非空)→ 仍 400(结果态 due-only 废除);
  - 同请求显式 start+due = 排期窗口双存,不动预估。

**范围/非目标**:不改前端(请求体本来就对);不改 H2 回填策略本身;不改 0150 其他分支;e2e 既有 384 绕行(父不带预估)保留,不强行改写。

## ② 详细设计(代码级)

1. `backend/api/src/main/kotlin/yangzhou/api/business/item/ItemService.kt`(update patch 日期块):
   - 在 `when` 前定义**结果态 start**:
     ```kotlin
     val startInResult = if (startDateText == null) current.startDate else newStart
     ```
     (`startDateText == null` = 未携带 → 保持存量;`""` = 显式清除 → null;值 = 新值)
   - H2 分支条件与铺算起点改用 `startInResult`:
     ```kotlin
     dueCleared && estHours != null && startInResult != null -> {
         due = calc.dueFrom(startInResult, estHours)
         warnings += W_DUE_CLEAR_BACKFILL
     }
     ```
   - 其余分支不动(最小外科手术;0163/0150 果随因行为不变)。
2. 测试(`backend/api/src/integrationTest/.../ItemDateApiTest.kt`,方法级 @Nested 按现状):
   - 新增:带预估 item 先铺 start/due → `PATCH {startDate:"", dueDate:""}` → 200,start/due 均 null,无「回填」警告;
   - 回归:既有「只清 due 回填」用例(step 4)保持绿;
   - 回归:只清 start → 400 保持。
3. 手工:e2e 384 的绕行注释可保留(不新增 e2e);手工按 218 路径验证(见 ③)。

**否决的备选**:
- B 案(前端『忽略』不清排期):父排期残留,甘特仍显示,与本意相反;
- 改 H2 为「无条件不回填」:推翻 0150 用户已拍板的 due-only 清除回填语义;
- 只在 400 处特判放行:`start=null & due!=null` 的非法状态会落库,破坏 SRS v4 §12.5。

## ③ 手工测试用例(用户 build/debug)

1. 建父 item,填预估(如 3d),拉入 sprint → 有 start/due。
2. 详情页点子条目『添加』→ 218 弹窗点『忽略原时间线』→ **不再红字 400**;父 start/due 清空;子条目创建成功。
3. 对照:只清 due(编辑父日期只清 due)仍回填 + 提示「回填」;只清 start 仍 400。

## As-built

2026-12-09 编码完成,按 ② 实现。

- `ItemService.kt` update 日期块:`resultStart`(结果态 start)定义上移到 `when` 前并复用,不再重复声明;H2 分支条件与 `calc.dueFrom` 起点改用 `resultStart`。其余分支、四校验、活动留痕未动(净 -6/+9 行)。
- `ItemDateApiTest.kt` 新增 `@Nested inner class update`:`should clear start and due together when estimate exists`(铺算后同请求清 start+due → 200、双 null、无回填警告);既有「只清 due 回填」「只清 start 400」「due-only 400」用例未改,全绿。
- 验证:`gradle build` 绿;全量 `gradle integrationTest` 绿(9m05s);bootRun(test profile,临时端口 8099)启动成功后即停。
- 未做:e2e(384 绕行保留)、前端无改(REST 契约未变,api.http 无需同步)。
- 2026-12-09 合并:PR #378 squash 进 main(`93492eee`),远端分支已删,本地分支保留;item 经 webhook 自动推 Done。用户合并前未做 UI 手测。
