# spec 0290 — YPJ-470 item 报告人(reporter):独立于创建人的业务字段

## ① 需求(范围 / 非目标 / 影响面)

**问题**:item 只有 `createdByObjectId`(Spring `@CreatedBy` 审计列,不可改、不进 DTO、前端不可见)。
它是**事实**(谁按了创建按钮),不是**业务**(谁提的需求/问题)。PM 代客户录票时,
`createdBy = PM` → 通知管线(`NotificationService.baseRecipients`)把状态变更通知发给 PM 而不是客户。

**产出**:
- `item.reporter_object_id UUID`(FK `member.object_id`)+ 存量回填
- `ItemDto.reporter` / `reporterColor`;创建可选、事后可改(专用端点,镜像 assignee)
- 通知收件人 `reporter ?? createdBy`
- 前端:建票对话框「报告人」选择器(默认自己)+ 详情侧栏可改 popover

**非目标**:
- 不改 `createdByObjectId`(审计语义不动,仍由 Spring 审计写入)
- 不做「报告人」在列表/看板/甘特列(可用性与性能另票)
- 不做 backlog 行内快建 / 子票快建的报告人选择(默认 = 当前用户,见 §开放决策 3)
- 不做虚拟成员的 reporter 指派(与 assignee 同口径,`projectMembers.assertAssignable` 拒)

**影响面**:

| 层 | 文件 | 改动 |
|---|---|---|
| 迁移 | `V98__item_reporter.sql` | 加列 + FK + 索引 + 回填 + 活动 kind 白名单 `reported` |
| persistence | `Entities.kt` `Item` | `reporterObjectId: UUID?` |
| api | `ItemService` | create 写 reporter / 新 `setReporter` / DTO 两字段 |
| api | `ItemController` | `PUT /api/items/{itemId}/reporter` |
| api | `NotificationService.baseRecipients` | `reporter ?? createdBy` |
| api | `script/api.http` | 新端点手测段(MUST) |
| web | `components/ReporterPopover.tsx`(新) | 详情侧栏改人 |
| web | `app/p/[key]/i/[itemId]/components/ItemSidebar.tsx` | 挂 popover |
| web | `app/p/[key]/page.tsx`(新建对话框) | 报告人选择器,默认自己 |
| docs | `docs/architecture/entities.puml` | Item 加 reporter + 关系线 |

**架构破坏标注**:无。新增列与端点均为既有模式(assignee 的同构复制),不偏离 ADR-0001/0002/0003/0004。

## ② 详细设计

### 数据语义

| 字段 | 值域 | 说明 |
|---|---|---|
| `reporter_object_id` | `member.object_id` 或 NULL | 报告人 = 业务上提出该 item 的人 |
| NULL 语义 | 「未记录」 | 仅历史行可能出现(见回填),新建恒非空 |

**回填 = `created_by_object_id`**(票面拍板),因此 NULL 只出现在 `created_by` 也是 NULL 的历史行
(系统/迁移写入的行)。**不做 DEFAULT / 不做 NOT NULL**:若强制非空,回填遇到 `created_by = NULL`
的行会失败;而 `reporter ?? createdBy` 的兜底口径本身就允许 NULL(票面 ③ 的 `??` 已暗示)。

> **请人复核**:票面需求草案写「建议非空」,与 ③ 的 `reporter ?? createdBy` 兜底口径有张力。
> 本 spec 取「列可空 + 新建恒写入」,两面都满足;若要求 DB 级 NOT NULL,需先确认存量无 `created_by` 空行。

### 迁移(`V98__item_reporter.sql`)

```sql
-- spec 0290(YPJ-470):item 报告人——业务字段(谁提的需求),独立于 created_by 审计列。
-- 回填 = created_by(票面拍板);新建恒写入当前用户。
alter table item add column reporter_object_id uuid;
alter table item
    add constraint fk_item_reporter foreign key (reporter_object_id) references member (object_id) on delete set null;
create index idx_item_reporter on item (reporter_object_id);

update item set reporter_object_id = created_by_object_id where reporter_object_id is null;

-- 活动白名单扩 1 kind(37 → 38):reported(同 V95/V96 惯例 drop+add)
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'parent_attached', 'parent_detached',
                    'deleted', 'restored', 'type_changed', 'priority_changed',
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed',
                    'milestone_changed', 'release_changed',
                    'relation_added', 'relation_removed',
                    'time_logged', 'time_started', 'time_stopped',
                    'time_edited', 'time_deleted', 'reported'));
```

FK 用 `on delete set null`(同 `fk_item_assignee`,V5);账号不可删,此约束仅兜底。

### API

**建票**:`CreateItemRequest.reporterItemId: UUID? = null` → null = 当前用户。
非项目可指派成员 → 404/409(复用 `projectMembers.assertAssignable`)。

**改人**(镜像 assignee,专用端点让 popover 与 CLI 都简单):

```text
PUT /api/items/{itemId}/reporter  {"reporterItemId": "<uuid>" }
→ 200 ItemDto;项目内成员可作业(requireMember,同 assignee 行 10 口径);
  成员不存在 404;非项目/虚拟成员 409;留痕 item_activity kind="reported" old→new
```

NULL 请求体字段(`reporterItemId = null`)→ 400「报告人不能为空」:报告人不可清空(清空无业务意义)。

**DTO**:`ItemDto.reporter: String?` + `reporterColor: String?`(与 `assignee`/`assigneeColor` 同形态,
`memberMap` 一次解析)。停用成员不回 `reporterDisabled`(assignee 的 disabled chip 不复用,非目标)。

### 通知

```diff
 private fun baseRecipients(item: Item): Set<UUID> {
     val ids = mutableSetOf<UUID>()
     item.assigneeObjectId?.let { members.findByObjectId(it)?.objectId?.let(ids::add) }
-    item.createdByObjectId?.let(ids::add)
+    (item.reporterObjectId ?: item.createdByObjectId)?.let(ids::add)
     comments.findByItemObjectId(item.objectId!!).forEach { ids.add(it.authorMemberObjectId) }
     return ids
 }
```

**语义**:报告人存在时**不再**给创建人发(票面 ③:真正关心的人收通知)。actor 自减法(§82 行)不变,
即代录人若同时是 actor 也不会收到。

### 前端

- `ReporterPopover.tsx`:复制 `AssignPopover` 结构(成员下拉 + 提交 `PUT .../reporter` + `onChanged`)。
  不抽象公用组件:两者请求体/文案/空态不同,现抽会多一层参数壳(surgical)。
- 详情侧栏:负责人 chip 下方一行「报告人:<name>」,走 popover;`reporter == null` 显示「未记录」灰 chip。
- 建票对话框(board 页 `新建`):「报告人」下拉,默认当前用户(me-store),提交带 `reporterItemId`。

### 测试矩阵

| 动作 | 断言 |
|---|---|
| POST 不带 reporterItemId | 201;DTO `reporter` = 当前用户显示名,`reporterColor` 非空 |
| POST 带他人 reporterItemId | 201;DTO reporter = 他人 |
| POST reporter = 非成员/虚拟 | 409/404 |
| PUT /reporter 改人 | 200;DTO 回读新人;item_activity 有 reported 行 |
| PUT /reporter 传 null | 400 |
| PUT /reporter 非成员作业(viewer/池) | 403 |
| 迁移回填 | 手工:迁移后 `reporter = created_by`(test 库实测) |
| 通知收件人 | reporter ≠ creator 时,状态变更只发 reporter;reporter = null 时发 creator |
| DTO | `ItemDtoTest` 补两字段默认值 |

**验收 = 主路径**:建票选他人 → 详情看得到 → 改成第三人 → 第三人收到状态变更通知。

## ③ 手工测试用例(api.http 段 + 手工)

1. 登录 → 建票 `{"title":"x","reporterItemId":"<memberId2>"}` → 响应 reporter = member2 名
2. `PUT /api/items/{id}/reporter {"reporterItemId":"<memberId1>"}` → 回读 member1 名
3. `PUT .../reporter {}` → 400
4. 前端:看板「新建」默认报告人 = 自己;选他人建票 → 详情显示他人;popover 改成第三人 → chip 即更新
5. 代录场景:PM 建票 reporter=客户 → PM 本人改状态 → 查库 `notification` 行 recipient = 客户

## 开放决策清单(2026-12-13 用户拍板,全部按 spec 建议定稿)

1. **列可空**:定稿。理由:删号是既有功能,`fk_item_assignee` 房规「人走了,事还在」用 `on delete set null`;NOT NULL 会让删号撞约束(改 restrict 则「当过报告人」变成删号障碍)。业务不变量由 API 守(新建恒写入当前用户)。
2. **专用端点** `PUT /items/{id}/reporter`:定稿。PATCH 三态在 Kotlin/Jackson 下 `reporterItemId: UUID?` 无法区分「省略」与「显式 null」,要支持得引入 `JsonNullable` 包装;而清空报告人无业务意义。
3. **建票入口只做看板「新建」对话框**:定稿。backlog 行内快建、子票快建默认自己。
4. **活动 kind = `reported`**:定稿。

## 验收清单(对应票面)

- [ ] 建票时可选报告人,默认当前用户
- [ ] 详情面板可改报告人(项目内成员)
- [ ] 存量票迁移后 reporter = 原创建人,无数据丢失
- [ ] 代录场景:reporter=他人 → 状态变更通知发给 reporter 而非代录人
- [ ] 集成测试:创建/DTO 回读/改人/通知收件人
- [ ] 迁移后在 entities.puml 同步 domain 图
## As-built(2026-12-13,实现完成)

- 迁移 `V98__item_reporter.sql`(列/FK `on delete set null`/索引/回填/活动 kind 白名单 `reported`)
- `ItemService`:create `reporterItemId` 缺省=当前用户;`setReporter`(项目内成员可作业);`ItemDto.reporter/reporterColor`
- `ItemController`:`PUT /api/items/{itemId}/reporter`
- `NotificationService.baseRecipients`:`item.reporterObjectId ?: item.createdByObjectId`
- 测试:`ItemReporterApiTest` 8 条(缺省/指定他人/池外 409/改人+活动留痕/传空 400/池外 409/通知收件人切换/历史空行不阻断);
  `ItemServiceUnitTest.Reporter` 6 条;`NotificationServiceUnitTest` 2 条(报告人替换创建人 / 空回落 createdBy);
  `ReporterPopover.test.tsx` 3 条;`BoardHeader.test.tsx` BH3
- `backend/script/api.http` §8 增「报告人」段(建票指定 / 改人 200 / 传空 400 / 池外 409)
- `docs/architecture/entities.puml` Item→Member reporter 关系
- **口径更正**:票面写「虚拟成员除外」,实现按「同 assignee 口径」= 池成员即可(虚拟成员若在池内也可指派);DTO 无 `virtual` 分支,UI 不额外过滤
- **DTO 回读色值**:`reporterColor` 与 `assigneeColor` 同源(member.color),未设色即 null,**不保证非空**
