# 0416 —— YPJ-212 FS 依赖自动联动重排:前置 due 变更带动后继平移

> 票:YPJ-212(V43 甘特图2)· 作者:老大 · 2026-12-27
> 依赖:YPJ-260 依赖连线(spec 0408,`item_dependency` 表已存在)、工作日历(`WorkdayCalculator` 已存在)、互算体系(YPJ-243 spec 0150 / YPJ-405,`ItemService.update` 日期段)。
> 真值表五问已由用户 2026-12-27 拍板(见 §2)。

## 1. 目的与范围

前置 item 的 `dueDate` 变更后,**FS 后继自动顺延**,级联沿依赖链传播。

- **做**:PATCH item 后置钩子(互算落定后的最终 due 变化才触发);差值平移;级联(BFS);活动留痕 + 站内通知;集成测试 + `api.http` 段。
- **不做**:循环检测(建依赖时已拦,`DependencyService.kt:83`,沿用);FF/SS/SF;甘特前端交互改动(0 交付面——纯后端);拖拽链路特殊处理(拖拽也是 PATCH,同语义)。
- 零 schema 变更(新活动类型 `auto_rescheduled` 为 VARCHAR 值,无迁移)。

## 2. 语义(用户 2026-12-27 拍板)

| # | 问题 | 拍板 |
|---|---|---|
| 1 | 联动范围 | **已排期的后继也重排**(不限于未排期占位) |
| 2 | 顺延量 | **差值平移**:Δ = 前置新 due − 旧 due;后继 start/due 各 +Δ(Δ 为负则前移) |
| 3 | 级联 | **连锁**:A→B→C,B 被平移后 Δ 继续传给 C |
| 4 | 循环依赖 | 建依赖时已拦截(`会产生依赖环`),联动层不再处理;防御性拓扑序仍做(脏数据自环/环跳过不报错) |
| 5 | 留痕 | **尽量留**:每个被平移 item 记活动 `auto_rescheduled`(old/new 日期区间)+ 站内通知其指派人(排除触发者本人) |

### 2.1 触发与计算细则

- **触发点**:`ItemService.update` 日期段末尾——互算(estimate↔due、due 反推 estimate、start 铺算)全部落定后,**最终 `due != 旧 due`** 才触发(estimate 引起的 due 重算同样触发)。同请求显式改 start+due(排期窗口)时,若 due 有变,同样联动。
- **平移对象**:后继的 `startDate`、`dueDate` **双有**才平移(只差值加到两字段;只有 due 无 start 的行同样平移 due——差值平移不依赖 start 存在,单字段有值即平移该字段)。
- **未排期后继**(start/due 双无):**跳过**——其落位已由借锚机制(YPJ-243 anchorDate)动态呈现,无值可移。
- **Δ 精度**:LocalDateTime 直接相减(分钟级差值原样平移);**不跨工作日历重排**(平移是钟表平移,与 211 时长口径、0150 铺算是三套独立语义,见开放决策 1)。
- **级联顺序**:Kahn 拓扑序(以本项目的依赖边为图,从触发 item 出发 BFS 即天然无环——建依赖已拦环;防御:已访问集防脏数据环死循环)。
- **不变量**:平移后仍满足 start ≤ due(同加 Δ 必保持);DB CHECK 兜底。
- **传播不回写触发者的 estimate**(0150 互算只在显式请求内生效;联动平移是日期整体平移,工时不变,无需互算)。

## 3. 数据语义

- **无新 REST 字段**。联动结果通过两处可见:
  1. 活动:`item_activity` 新类型 `auto_rescheduled`,old=`原 start ~ 原 due`,new=`新 start ~ 新 due`,actor=触发用户。
  2. 通知:指派人收到站内通知(复用 `NotificationService.notifyActor` 同型私有通道,新增 `notifyAutoRescheduled`,文案外置)。
- PATCH 响应 `warnings` 追加一条(仅当发生联动):`后继联动:已平移 N 项(K-321、K-322)` —— 给触发者即时反馈,文案外置。

## 4. 分支真值表(集成测试)

| # | 输入 | 期望 |
|---|---|---|
| 1 | A(due 12-18)→B(start 12-19, due 12-20);A due 改 12-19(Δ=+1d) | B → start 12-20, due 12-21;活动 + 通知 + warnings 各 1 |
| 2 | Δ 为负(A due 提前 2d) | B start/due 各 −2d |
| 3 | 级联 A→B→C:C 随 B 平移;C 的活动/通知也有 | 三项各留痕 |
| 4 | 后继无日期(占位) | 跳过,不报错,不留痕 |
| 5 | 后继只有 due 无 start | 仅 due 平移 |
| 6 | A due 改动但 B 与 A 无依赖 | B 不动 |
| 7 | estimate 改小导致 A due 自动重算(0150) | 同样触发 B 平移(Δ=重算差值) |
| 8 | due 清除(dueCleared) | 不触发(Δ 无定义) |
| 9 | 多前置 A1、A2 → B(B 取后继语义仍为被阻塞判断,不自动对齐) | **每次单前置变更各自触发**:A1 平移 Δ1 时 B 随 Δ1 移;A2 再变时 B 再移。不做「多前置取最晚」自动对齐(见开放决策 2) |
| 10 | 环脏数据(直插 DB 绕过拦截)A→B→A | BFS 已访问集防死循环,平移一轮即止,不报 500 |

## 5. 切片

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 后端联动核心 | `DependencyService` 或 `ItemService` 内新增纯函数 `shiftSuccessors(...)`(输入:触发 item、Δ、依赖边快照、日期读写闭包 → 平移清单);`ItemService.update` 日期段落定后调用;活动留痕 + 通知 + warnings;单测真值表 10/4/6/8/10 条 | `gradle test` |
| S2 集成 + api.http | 真值表 1/2/3/7/9 走 `ItemApiTest`(PATCH 链路断言 due/活动/通知);`api.http` 增 YPJ-212 段(建 A→B→C,改 A due,回读 B/C) | `GanttApiTest` 同型 integrationTest + api.http |
| S3 通知文案 | `NotificationService.notifyAutoRescheduled` + 文案外置(texts) | 单测 |

前端零改动(联动是后端语义;甘特刷新后自然呈现新日期)。

## 6. 开放决策(请人复核)

1. **平移不走工作日历**:差值平移 = 钟表平移(Δ 原样加),跨周末可能落到周六/周日。若要「顺延 N 个工作日」语义(用 `WorkdayCalculator` 铺算),请明示——那是另一套(推到前置新 due 次日铺算),与你拍板的「差值平移」不同,故默认钟表平移。
2. **多前置不自动对齐**:A1、A2 都→B 时,B 只随「本次变更的那一个前置」平移,不取两前置最晚 due 对齐(对齐会互相打架:A1 变→B 移,A2 变→B 又移)。若要「B.start 至少= max(前置 due)」的强制落位,请明示,另立语义。
3. **通知范围**:只通知被平移 item 的指派人;若还要通知项目 PM/触发者以外全体相关人,请明示。

## 7. 验收标准

- [ ] 真值表 1–10 绿(单测 + integrationTest)
- [ ] 联动发生后:活动流可见 `auto_rescheduled`、指派人收到通知、PATCH warnings 有提示
- [ ] 未排期/环脏数据不炸(无 500)
- [ ] `api.http` YPJ-212 段(Flyway 零改动)
- [ ] `gradle build` + `integrationTest` 绿;e2e 不适用(纯后端,manual = dev 3001 甘特拖 A 看 B 动)

## 8. 影响面

```
backend/api/.../business/dependency/RescheduleService.kt   (新)平移核心纯函数 + 传播
backend/api/.../business/item/ItemService.kt               update 日期段末尾挂钩
backend/api/.../business/notification/NotificationService.kt notifyAutoRescheduled
backend/api/src/integrationTest/.../ItemApiTest.kt          真值表集成断言
backend/script/api.http                                     YPJ-212 段
```
