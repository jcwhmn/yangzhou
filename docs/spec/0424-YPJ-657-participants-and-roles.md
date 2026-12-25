# 0424 — 参与者与工作角色(一票多人、角色可配、票面可见)

> status: draft(待用户过目拍板) · item: YPJ-657(伞票 YPJ-655 / spec 0422 S1) · date: 2026-12-26 · 老大
> 父 spec:0422 §4.1/§4.2/§4.5/§6.1/§6.2/§6.6;决策来源:`docs/planning/2026-12-24-待拍板决策登记簿.md` §B
> 本票**只做 S1**(参与者表 + 工作角色词表 + 工作流物化 + 回填 + API + 票详情参与人区);提名(S2)、候选排序(S3)、过期兜底(S4)、工时三口径(S5)均不在本票。

## 0. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | ① 票详情右栏「参与人」区(GET/PUT);② 工作流自动写(进 ACTIVE、进 QA 列、GitHub 自动转 ACTIVE/祖先联动);③ 启动幂等回填(存量数据);④ 角色词表:既有 `GET/POST/PATCH /api/attributes` + 新 `GET /api/projects/{key}/roles`;⑤ 新 REST 端点同步 `backend/script/api.http` |
| 数据面 | **新表** `item_participant`(FK:item/member/attribute_definition,item/member `ON DELETE CASCADE`,role 无级联);`attribute_definition` CHECK 增 `role`;`item_activity` CHECK 增 `participant_added` / `participant_removed`;`item.assignee_object_id` 不动(owner 单一真相源,字段名不改,D18);无破坏性列变更。存量:启动回填 `source=derived`(幂等) |
| 视图 | 票详情右栏新增「参与人」区(角色 chip + 来源 + 编辑/移出);看板/甘特/表格/成员页/通知**不变**;匹配引擎输入不变(工作角色不进能力) |
| 可观测面 | `item_activity` 新增两个 kind(`participant_added` / `participant_removed`)——人工 PUT 增删留痕;工作流物化也留痕(actor=触发者或空)。**无通知**(S1 不引入通知事件);同步 `docs/architecture/events-item-activity.md` |
| 反向操作 | 软移出(`removed_at` 非空,不删行);移出后可重新添加(新行);回填不复活已软移出的行;删票级联删参与人行;删成员级联删行;删角色被引用时由既有 FK 拦为 409(`AttributeService.delete` 已 catch DataIntegrityViolation)——**与 0422 §6.8「角色删除保留行」不同,见 §9 待复核**;回退角色/移除参与者后 owner 不变 |

**架构破坏标注**:无。不触碰 ADR-0001(租户)/0002(同质树)/0003(角色不进匹配输入)/0004(工具链);新表按 0422 §4.2 落库,新增业务切片归位 ADR-0007。

## 1. 目的与范围

### 1.1 现状实锤

| 事实 | 出处 |
|---|---|
| item 只有单人 `assignee_object_id`(负责人)+ 单人 `reporter_object_id` | `backend/persistence/.../Entities.kt:367,369` |
| `attribute_definition` 现有 kinds = skill/label/category/custom,CHECK 约束写死在迁移里 | `V40__item_attribute.sql`(最后重写者);`AttributeService.validateKind` 同四值 |
| 属性词表 workspace 级,`POST/PATCH/DELETE /api/attributes` 仅 admin;`GET /api/attributes` 登录可读 | `AttributeController.kt` |
| 状态类型只有 START/ACTIVE/FINAL;默认 workflow 五列含 `QA`(position 3,statusType=ACTIVE) | `Entities.kt:329-342`;`ProjectService.defaultStatuses` |
| 手动状态迁移在 `ItemService.update`(空票离 START 自动认领 + `claimed` 留痕) | `ItemService.kt:738-900` |
| GitHub webhook 自动迁移在 `GithubSyncService.applyEvent`;祖先联动在 `ItemService.propagateActiveToAncestors` | 两处均直写 status + status_history |
| `item_activity` 只存 `actor_member_object_id`(UUID);`old_value/new_value` 是**显示名文本**,不存目标成员 UUID | `V9__item_activity.sql`;`ItemService.assign` |
| 票详情首屏聚合段 `include=comments,attachments,checklist,dependencies,time,release,subitems,nav` | `ItemDetailService.kt`;`web/app/.../page.tsx:127` |
| 右栏分段范式(只读 chips + 独立编辑态/保存/取消)先例 = `LabelsSection` | `web/app/.../components/LabelsSection.tsx` |
| 启动幂等迁移先例 = `PatPlaintextMigrator`(`@EventListener(ApplicationReadyEvent)`) | `backend/api/.../security/PatPlaintextMigrator.kt` |

### 1.2 范围

1. **工作角色词表**:`attribute_definition` 增 `kind=role`;默认 6 个角色(developer/frontend/backend/qa/reviewer/po),workspace 级、可增删改(复用既有属性管理 API,admin only)。
2. **参与者表 `item_participant`**:一票多人 × 角色;`source ∈ {manual, workflow, derived}`;软移出。
3. **写入时机(workflow)**:票首次进入 ACTIVE → 当前 assignee 记 `developer`;进入 `QA` 列 → 操作者记 `qa`(有 actor 才记)。
4. **回填**:存量数据从 assignee / `item_activity` / `time_entry` 推 `source=derived`,幂等可重跑。
5. **API**:`GET/PUT /api/items/{itemId}/participants`、`GET /api/projects/{key}/roles`(路径沿用现有一票内端点的 `/items/{itemId}` 风格 + 项目级 `/projects/{key}` 风格)。
6. **前端**:票详情右栏「参与人」区(角色 chip + 来源 + 编辑/移出)。

### 1.3 非目标

- 不做提名/通知/看板徽标(S2)、候选排序(S3)、过期扫描(S4)、工时(S5);S1 **不新增任何通知**。
- 不做成员页的角色配置 UI(词表经 `/api/attributes` 管理即可;成员×角色能力在后续票)。
- 不做项目启用角色子集(0422 §4.1 后半句,暂不做)。
- 不做表格/看板/甘特参与者列(D16 先只表格且 0421 暂停)。
- 不动 WIP/依赖闸/权限判断/匹配引擎;owner 仍唯一位于 `item.assignee_object_id`(D20 否)。
- 不自动跟随 assignee 变更(首次进 ACTIVE 之后改派不自动改参与者;换 owner 落位在 S2 accept 路径)。

## 2. 术语

| 术语 | 定义 |
|---|---|
| **owner / 负责人** | 唯一持票人;仍存 `item.assignee_object_id`,API 字段名不变(D18);UI 文案仍叫「负责人」 |
| **角色(role)** | **工作角色**词表项(`attribute_definition.kind='role'`),与权限角色 `MemberRole`(admin/lead/member)完全分离 |
| **参与者(participant)** | 票上的 `(member × role)` 关系;`source` 标来源;可软移出;不影响 WIP/通知路由/甘特泳道 |
| **role key** | 即 `attribute_definition.name`(如 `developer`);前端内置中文显示名映射,未命中回退显示 key 原文 |
| **derived / workflow / manual** | 回填派生 / 流程事件物化 / 人工通过 PUT 写入 |
| **首次进入 ACTIVE** | 该票 `item_status_history` 中此前没有任何以项目 ACTIVE 类状态为目标的行 |

## 3. 数据语义

### 3.1 角色词表

- 复用 `attribute_definition`,新增 `kind=role`(与 skill/label/category/custom 并列)。
- **key = `name`**(workspace 内唯一,已有 `uk_attribute_definition_workspace_name`);不新增列。默认 6 个:developer / frontend / backend / qa / reviewer / po;其余后加(负责人经既有 `POST /api/attributes` kind=role)。
- 补种(幂等):已有 workspace 由迁移 V117 补 6 条;新建 workspace 在 `AuthService.bootstrap` 创建后调 `AttributeService.ensureDefaultRoles(workspaceId)`;`GET /roles` 入口再兜底调用一次。
- 角色不参与匹配引擎(ADR-0003),`leveled/parent` 字段对 role 无意义但保持通用行为(不新增特别校验;若传 parent 仍只允许 category)。
- **显示名**:后端只出 `key`;前端 `web/lib/texts.ts` 新增 `roles` 映射(developer→开发、frontend→前端、backend→后端、qa→QA、reviewer→评审、po→产品),未命中显示 key 原文(可配角色自动可用)。

### 3.2 参与者 `item_participant`

```sql
CREATE TABLE item_participant (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    object_id            UUID NOT NULL,
    item_object_id       UUID NOT NULL,
    member_object_id     UUID NOT NULL,
    role_object_id       UUID NOT NULL,
    source               VARCHAR(16) NOT NULL,
    added_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    removed_at           TIMESTAMPTZ,
    created_by_object_id UUID,
    CONSTRAINT uk_item_participant_object_id UNIQUE (object_id),
    CONSTRAINT ck_item_participant_source CHECK (source IN ('manual','workflow','derived')),
    CONSTRAINT fk_item_participant_item   FOREIGN KEY (item_object_id) REFERENCES item(object_id) ON DELETE CASCADE,
    CONSTRAINT fk_item_participant_member FOREIGN KEY (member_object_id) REFERENCES member(object_id) ON DELETE CASCADE,
    CONSTRAINT fk_item_participant_role   FOREIGN KEY (role_object_id) REFERENCES attribute_definition(object_id)
);
CREATE UNIQUE INDEX uq_participant_active
    ON item_participant (item_object_id, member_object_id, role_object_id) WHERE removed_at IS NULL;
CREATE INDEX idx_item_participant_item ON item_participant (item_object_id);
```

- **不存 owner**;owner 仍在 `item.assignee_object_id`。
- 同人可多角色(不同 role 两行);同 `(item,member,role)` 同时只允许一行 active;软移出后重新添加 = 新行(旧行保留历史)。
- `created_by_object_id` 仅 manual 写入;workflow 为触发 actor(可空),derived 为 null。
- 外键键型按 V95/V115 惯例 = `object_id` UUID;实体 `ItemParticipant` 落在 `Entities.kt`,字段名同列名 camelCase。

### 3.3 不变量

| # | 不变量 | 断言 |
|---|---|---|
| I1 | owner 唯一 | `item.assignee_object_id` 单列,参与者写入永不修改它;PUT participants 不改 assignee |
| I2 | 不重复 | active 部分唯一索引;PUT 请求内重复 `(memberId,roleKey)` → 400 |
| I3 | 参与者不影响 | WIP 计数、通知路由、看板/甘特泳道、匹配引擎结果与引入前一致 |
| I4 | 软移出不删行 | GET 只返回 `removed_at IS NULL`;历史行留库 |
| I5 | 回填幂等 | 连跑两次行数/内容不变;已软移出的 `(item,member,role)` 不被复活 |

### 3.4 留痕(`item_activity`)

- 新增 kind:`participant_added` / `participant_removed`(全量重写 `ck_item_activity_kind`,40 → 42,惯例同 V95/V96/V98/V99)。
- `old_value`/`new_value` = `"<成员显示名>(<roleKey>)"`;actor = 当前操作人(workflow 自动路径可为 null)。
- 人工 PUT 仅对**实际变化**的行写 activity(幂等 PUT 零新行);workflow 物化命中新增行时写 `participant_added`,已有 active 行不重复写。
- 同步更新 `docs/architecture/events-item-activity.md`。

## 4. 需求细节与状态×动作真值表

### 4.1 工作流写入真值表

| 当前 | 动作/事件 | 目标/条件 | 写入 | source | actor |
|---|---|---|---|---|---|
| 任意非 ACTIVE | 状态迁移到 ACTIVE(手动 PATCH) | 该票**首次**进项目任一 ACTIVE 类状态 ∧ 当前 assignee 非空 | `(assignee, developer)` upsert | workflow | 操作人(留痕) |
| 任意非 ACTIVE | 状态迁移到 ACTIVE(GitHub 自动 / 祖先联动) | 同上 | 同上 | workflow | null(祖先联动保留触发的操作人若传入则记,无则空) |
| 任意 | 状态迁移到 `QA` 列(手动 PATCH) | 目标状态 `name == "QA"` ∧ actor 非空 | `(actor, qa)` upsert | workflow | 操作人 |
| 任意 | 状态迁移到 `QA` 列(GitHub 自动) | 同上但无 actor | 不写(0422「若有 actor」) | — | — |
| 已有 active 同三元组 | 任一上面条件再次满足 | — | 幂等跳过(不重复插、不改 source) | — | — |

- `QA` 列判定:目标 `status.name == "QA"`(与 `IN_REVIEW_STATUS_NAME` 同名匹配先例一致);自定义 workflow 无 QA 列 → 该行为 no-op。
- 写入入口收敛到新 `ParticipantService.materializeOnStatusChange(itemObjectId, oldStatus, newStatus, actorId)`;在 `ItemService.update` 状态分支、`GithubSyncService.applyEvent`、`ItemService.propagateActiveToAncestors` 三处调用(同事务)。
- 「首次」判定:查询 `item_status_history` 是否存在目标状态属于本项目 ACTIVE 类状态的历史行(在写本次 history 之前判)。
- 认领路径:空票离 START 入 ACTIVE 时先赋 assignee 再触发,故参与者 = 认领人 developer(验收主路径)。

### 4.2 人工 PUT 语义

`PUT /api/items/{itemId}/participants` 请求体 = **期望的 active 参与者全集**(`[{memberId, roleKey}]`):

| 请求项 vs 现存 active | 行为 |
|---|---|
| 三元组已 active | 保持原行不动(source 不变,不写 activity) |
| 三元组不存在 active(含曾软移出) | 新增行 `source=manual`、`added_at=now`、`created_by=操作人`;写 `participant_added` |
| 现存 active 不在请求中 | 置 `removed_at=now`(软移出);写 `participant_removed` |
| 请求为空数组 | 全部 active 软移出(不删行) |
| 请求内重复三元组 | 400(不落库) |
| `memberId` 不在项目成员池 / 不存在 | 400(成员不存在或不在项目) |
| `roleKey` 不存在于本 workspace 的 `kind=role` 词表 | 400(角色不存在) |
| item 不存在 / 不属于请求权限 | 404 / 403(沿用现有 item 读门) |

- 写门 = `projectGuard.requireMember(item.projectObjectId)`(与 `replaceLabels`/`assign` 等 item 级写端点一致);读门同。
- 响应 body = 与 GET 相同形状(操作后的 active 列表,按 `added_at asc, id asc`)。

### 4.3 端点契约

```http
GET /api/projects/{key}/roles                  # requireMember;本 workspace 的 kind=role 词表
GET /api/items/{itemId}/participants           # requireMember;active 列表
PUT /api/items/{itemId}/participants           # requireMember;全量替换 active 集合
```

```jsonc
// GET /api/projects/{key}/roles → 200
[{ "roleId": "uuid", "key": "developer" }, { "roleId": "uuid", "key": "qa" }]
// 顺序 = attribute_definition.id asc(默认 6 个按补种顺序在前,后加随 id)

// GET /api/items/{itemId}/participants / PUT 响应 → 200
[{ "participantId": "uuid", "memberId": "uuid", "memberName": "老二",
   "roleId": "uuid", "roleKey": "developer", "source": "workflow",
   "addedAt": "2026-12-27T09:00:00Z" }]

// PUT 请求
{ "participants": [ { "memberId": "uuid", "roleKey": "developer" }, { "memberId": "uuid2", "roleKey": "qa" } ] }
```

- 错误形状沿用 `GlobalExceptionHandler` 现有通用 code(BAD_REQUEST / NOT_FOUND / FORBIDDEN / CONFLICT),不新造 0422 §7 的具名错误码(见 §9)。
- `GET /api/items/{itemId}/detail?include=...` 新增段名 `participants`(形状同上,纯聚合);`DETAIL_INCLUDE` 前端加入它,避免额外请求。
- 同步 `backend/script/api.http`(AGENTS 硬约束)。

### 4.4 回填(derived)

存量数据启动时由 `ParticipantBackfill`(`ApplicationReadyEvent`,仿 `PatPlaintextMigrator`)幂等执行,角色固定 `developer`,全部 `source=derived`,三组来源取并集:

| 来源 | 解析规则 |
|---|---|
| `item.assignee_object_id IS NOT NULL` | 直接作为该票 developer |
| `item_activity.kind IN ('assigned','reassigned','claimed')` | `claimed` 的 actor 即新负责人(直接取 actor UUID);`assigned/reassigned` 的 `new_value` 是**显示名文本**,按同 workspace 内 `display_name` **唯一匹配**解析成 member UUID,无法唯一解析(重名/不存在)则跳过并 warn 计数 |
| `time_entry` 的记工人 | 该票每条 `time_entry.member_object_id` 作为 developer |
| `comment.author` | **不回填**(票面未列入;S1 无角色语义,留 S 后续) |

- 幂等实现:`ItemParticipantRepository` 上三条 `@Modifying @Query` 的 `INSERT ... SELECT ... WHERE NOT EXISTS`(判断 `(item,member,role)` **全量**行含软移出;绝不用 JdbcTemplate),`added_at = now()`;连跑两次零变化,且已软移出的三元组不复活。
- 单测/集成可直调 `ParticipantBackfillService.run()` 两次断言。
- 回填与手工冲突:先到先得;后续 manual PUT 按 §4.2 管理全集(可移出 derived 行)。

## 5. 详细设计(文件级)

### 5.1 迁移

- **`V117__item_participant_and_roles.sql`**(当前最大 V116,实现时以 `ls` 复核):
  1. `attribute_definition` 的 `ck_attribute_definition_kind` drop+add → skill/label/category/custom/**role**;
  2. 建 `item_participant` + 唯一部分索引 + item 索引(§3.2 SQL);
  3. 给既有 workspace `CROSS JOIN` 6 个默认角色名 `INSERT ... WHERE NOT EXISTS (同 workspace 同名)`(同名非 role 已占用时跳过,见 §9);
  4. `item_activity` 的 `ck_item_activity_kind` 全量重写(保留 V99 的 40 个 + `participant_added` / `participant_removed`)。
- 同步 `docs/architecture/entities.puml`(新实体 `item_participant` 字段,只画领域字段;不动 `domain.puml`,领域模型未变)。

### 5.2 后端

| 文件 | 改动 |
|---|---|
| `persistence/.../Entities.kt` | 新增 `@Table("item_participant") data class ItemParticipant(id, objectId, itemObjectId, memberObjectId, roleObjectId, source, addedAt, removedAt, createdByObjectId)` |
| `persistence/.../repository/Repositories.kt` | 新增 `ItemParticipantRepository`:`findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc`、`existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull`、`findByItemObjectIdAndRemovedAtIsNull`;回填 3 条 `@Modifying @Query`;`AttributeDefinitionRepository` 加 `findByWorkspaceObjectIdAndKind` / `findByWorkspaceObjectIdAndKindAndName`;`ItemStatusHistoryRepository` 加「该票是否存在目标状态 ∈ ACTIVE 类」查询 |
| `api/.../business/participant/ParticipantController.kt`(新) | `GET/PUT /items/{itemId}/participants`;类级 `@RequestMapping("/api")` 只扛前缀,资源段在方法级 |
| `api/.../business/participant/ParticipantService.kt`(新) | DTO `ParticipantDto`;`list(itemId)`、`replace(itemId, entries)`、`materializeOnStatusChange(...)`、`addWorkflowParticipant(...)`(内部 upsert);校验角色/成员;写 activity;注入 `ProjectGuard`、`ItemService`/repos、`ItemActivityLogger`、`MemberRepository`、`ProjectMemberRepository`、`AttributeService` |
| `api/.../business/participant/ParticipantBackfill.kt`(新) + `ParticipantBackfillService` | `@EventListener(ApplicationReadyEvent)` 调幂等回填;`run()` 可单测 |
| `api/.../business/attribute/AttributeService.kt` | `validateKind` 增 `role`;`ensureDefaultRoles(workspaceId)`(幂等补 6 条);`roles(projectKey)` 返回 `[{roleId,key}]`(调 ensure 兜底) |
| `api/.../business/attribute/AttributeController.kt` | 新增 `@GetMapping("/projects/{key}/roles")` + `projectGuard.requireMember(key)` |
| `api/.../business/auth/AuthService.kt` | bootstrap 建 workspace 后调 `ensureDefaultRoles` |
| `api/.../business/item/ItemService.kt` | 状态迁移分支成功后调 `participantService.materializeOnStatusChange`;`propagateActiveToAncestors` 同(注入 `ParticipantService`,注意避免循环依赖:后者不注入 ItemService) |
| `api/.../business/github/GithubSyncService.kt` | `applyEvent` 自动转状态后调 `materializeOnStatusChange`(actor=null) |
| `api/.../business/item/ItemDetailService.kt` | `known` 增 `"participants"`;`ItemDetailDto` 增 `participants`;注入 `ParticipantService`(注意依赖方向:ParticipantService 不依赖 ItemDetailService) |
| `api/.../integrationTest/.../AbstractApiTest.kt` | `cleanDatabase` 删表清单加 `item_participant`(放 `item` 之前、`member`/`attribute_definition` 之前) |
| `backend/script/api.http` | 追加三个端点请求 + 示例断言 |

### 5.3 前端

| 文件 | 改动 |
|---|---|
| `web/app/p/[key]/i/[itemId]/components/ParticipantsSection.tsx`(新) | 只读 chips + 编辑态(草稿行:成员下拉/角色下拉/移出)+ 保存/取消;调 PUT,成功后回调 `onLoad` 或回传新列表 |
| `web/app/p/[key]/i/[itemId]/components/ItemSidebar.tsx` | 报告人下方插入 `<ParticipantsSection>`,新增 props:`participants`、`roles`、`members`、`onSaveParticipants` |
| `web/app/p/[key]/i/[itemId]/page.tsx` | `DETAIL_INCLUDE` 加 `participants`;`load()` 的 `Promise.all` 增取 `/api/projects/${key}/roles`(失败降级 `[]`);新增 `saveParticipants`(PUT 后刷新 detail/列表)并把 props 传 `ItemSidebar` |
| `web/app/p/[key]/i/[itemId]/types.ts` | `ItemDetail` 增 `participants?: Participant[]`;新增 `Participant` / `RoleLite` 类型 |
| `web/lib/texts.ts` | `sidebar` 增参与人文案;新增 `roles` 映射(6 个内置 + 回退逻辑) |
| `web/lib/roleLabels.ts`(新,可选) | `roleLabel(key)` 纯函数(内置映射 + 回退 key),配单测 |

### 5.4 测试计划

- 后端单测:`ParticipantBackfillService` 幂等(或落集成);角色 key 校验/`RoleLabels`。
- 后端集成(Testcontainers,8082 惯例):
  - `ParticipantApiTest`:GET/PUT 增/移/重加/source 保持/重复 400/非成员 400/未知角色 400/非项目成员 403/owner 不变/activity 留痕/幂等 PUT 零新行;
  - `ParticipantWorkflowTest`:空票离 START 认领 → developer 出现;进 QA → actor 得 qa;GitHub 自动转 ACTIVE → developer;二次进出 ACTIVE 不重复写;自定义无 QA 列 no-op;
  - `RoleCatalogApiTest`:bootstrap 后默认 6 角色、GET /roles 成员门、新增 role 属性出现在列表、kind=role 创建允许;
  - `ParticipantBackfillTest`:三类来源 + 重名跳过 + 连跑两次不变 + 软移出不复活;
  - 既有受影响测试:`AttributesApiTest`(及断言 `/api/attributes` 全量的测试)需过滤 `kind != "role"` 或调整期望计数。
- 前端单测:`ParticipantsSection.test.tsx`(列表态/空态/进入编辑/增行/移除/保存 payload/失败留编辑态/取消/source 标记/重复校验),`ItemSidebar.test.tsx` 增 props 更新,`roleLabels.test.ts`。
- e2e(归 QA Runner,开发不跑):`web/e2e/item-participants.spec.ts` —— 开工 → 票面出现 developer 参与者;手动添加/移出参与者后刷新仍在/已移除。
- 手测档:开工时立 `docs/testing/manual-cases/2026-12-27-YPJ-657.md`(条目见 §7)。

## 6. 前端设计(操作流程 + 页面示意)

### 6.1 状态 × 动作 → 行为

| 当前状态 | 动作 | 行为 |
|---|---|---|
| 列表态(有数据) | 点「编辑」 | 进编辑态;草稿 = 当前 active 列表(含既有来源) |
| 列表态(空) | 点「编辑」 | 进编辑态;草稿 = [] |
| 列表态 | 点角色 chip / 来源 | 无跳转、无请求(纯展示,title/aria 带原文) |
| 编辑态 | 改某行成员或角色 | 仅改草稿;不发请求;同一 `(member,role)` 重复标红 |
| 编辑态 | 点「添加」 | 追加空行(选成员 + 角色),未选全不允许保存 |
| 编辑态 | 点某行「移出」 | 仅从草稿删除;保存后服务端软移出该行 |
| 编辑态 | 点「保存」 | 本地校验通过 → `PUT {participants:[{memberId,roleKey}...]}`;成功:退出编辑态并刷新列表;失败:留在编辑态显示错误文案 |
| 编辑态 | 点「取消」 | 丢弃草稿回列表态,不发请求 |
| 保存中 | 保存/取消/编辑 | 按钮 disabled |
| 任意 | 详情/角色加载失败 | 参与人区显示「加载失败」,不阻塞票详情其它区;角色列表空时编辑态角色下拉为空 |

### 6.2 页面示意图(右栏,详贴实况)

```text
┌─ 右栏 280px ───────────────────────────────┐
│ 状态     [ In Progress ▾ ]                 │
│ 负责人   [ 👤 老二 ]                        │
│ 报告人   [ 老大 ]                           │
│ ── 参与人            [编辑]                 │  ← 新段(报告人下方)
│ [老二 · 开发] [老三 · QA]                   │  ← chips: 角色中文名;source 小字/0
│   来源:工作流(推导出)                       │     derived 派生 / workflow 工作流 / manual 手动
│ ── 编辑态(点编辑后)                        │
│ [老二 ▾] [开发 ▾] [移出]                   │
│ [老三 ▾] [QA   ▾] [移出]                   │
│ [+ 添加]                     [保存][取消]  │
│ 开始日期 [ 2026-12-01 ] ...                 │
│ 优先级 / Sprint / Release / 类型 ...        │
│ 标签 / 关系 / 依赖 / 工时 ...               │
└────────────────────────────────────────────┘
```

- 文案外置:全部走 `t.sidebar.*` / `t.roles.*`;空列表提示「暂无参与人」。
- 不把 owner 自动塞进参与人区展示(owner 在「负责人」行);同人同时是负责人+developer 时两处都显示属预期(数据层只有一行 developer 参与者)。

## 7. 手工测试用例(供 QA / manual test)

1. 前提:项目成员 老二;新建票(To Do,未指派)。动作:老二把票从 To Do 拖到 In Progress(或改状态)。期望:右栏出现参与者「老二 · 开发」,来源=工作流;负责人=老二;活动流出现 participant_added。
2. 动作:老二再改状态到 QA。期望:参与者新增「老二 · QA」(同人两角色两 chip);来源=工作流。
3. 动作:在参与人区点编辑 → 添加老三为「评审」→ 保存 → 刷新页面。期望:老三 · 评审仍在,来源=手动;活动流新增 participant_added。
4. 动作:编辑移出老三 → 保存 → 刷新。期望:老三消失;活动流新增 participant_removed;库中行仍在(软移出)。
5. 动作:同一票重复保存相同参与者集合。期望:无新 activity、无重复 chip、source 不变。
6. 动作:成员页/权限仅 lead 可改?——本票所有项目成员均可改参与者;非项目成员调用接口应 403。
7. 动作:admin 在属性词表新增 `kind=role` 的角色 `handtester`;刷新票详情编辑态。期望:角色下拉出现 handtester(显示 key 原文);已有参与者不受影响。
8. 动作:看板/WIP/甘特检查有参与者的票。期望:WIP 计数、看板归属、甘特泳道与无参与者时一致。

## 8. 验收标准(与验证清单对应)

1. 迁移可重复部署(V117 应用一次成功);补种/回填连跑两次数据不变(集成测试)。
2. 回填幂等 + 已软移出不复活;无法唯一解析的活动名跳过并 warn。
3. 开工(离 START 入 ACTIVE/认领)后票面出现 developer 参与者;进 QA 列操作者记 qa。
4. owner 唯一且不在参与者写入中被修改;同 `(member,role)` 不重复(PUT 重复 400 + DB 唯一索引)。
5. 参与者不影响 WIP/通知/甘特(集成断言 + 手测第 8 条)。
6. e2e:开工 → 票面出现 developer 参与者;手动增删。
7. 既有全量 `/api/attributes` 断言测试已调整并通过;`gradle build` + `integrationTest` 绿;web `pnpm run format` + 单测绿。

验证清单候选(实现完落票面):`e2e:web/e2e/item-participants.spec.ts`、`api.http:participants 与 roles 端点`、`manual test:见 docs/testing/manual-cases/2026-12-27-YPJ-657.md`。

## 9. 开放决策 / 请人复核(已取与现有实现一致的读法,标注断言)

| # | 点 | 本 spec 取法 | 复核原因 |
|---|---|---|---|
| R1 ★ | 角色 key 用什么 | 复用 `attribute_definition.name`(不新增列);同 workspace 已有同名 skill/label 时补种**跳过**(warn) | 若存量词表已有 `developer` 等名,默认角色缺失;需确认可接受(或改为 admin 改名/加 key 列) |
| R2 ★ | 回填从 `item_activity.assigned/reassigned` 解析负责人 | activity 只存显示名 → 按 workspace 内 `display_name` 唯一匹配,解析不了跳过 | 同名显示名会漏;与 0422「从活动流推」的乐观措辞有出入 |
| R3 ★ | 角色删除语义 | 被参与者引用时 **409 禁删**(既有 FK + `AttributeService.delete` 行为) | 与 0422 §6.8「删除后参与者行保留并显示 role key 原文」不同;要保留需 role_key 快照列 |
| R4 ★ | 错误码 | 沿用 `GlobalExceptionHandler` 通用 code(BAD_REQUEST/CONFLICT/…) | 不新造 0422 §7 的 `ROLE_NOT_FOUND` 等具名 code |
| R5 | 角色显示名 | 后端只回 key,前端 `texts.roles` 映射中文 | 与 0422 §7 `role.label` 字段不同(少一字段);若 S2 要 `label` 可加 |
| R6 | 回填时机 | 启动 `ApplicationReadyEvent` 幂等执行(仿 `PatPlaintextMigrator`) | 若偏好一次性脚本需另立工具 |
| R7 | 无 actor 自动转 QA | 不记 qa(0422「若有 actor」) | GitHub 自动进 QA 列不产生参与者 |

已采用的父票决策:D13=C(显式表+工作流物化+人工可补正)、D14 角色集合按本票 6 个(developer/frontend/backend/qa/reviewer/po)、D18 API 字段名不改、D19 新 `kind=role`、D20 不支持一票多 owner。

## 10. 否决备选

- **角色单独建表**(`role`)而非复用 `attribute_definition`:否决——子票/父票已定 `kind=role`(D19),且复用既有 workspace 词表 API 免新管理面。
- **GET 时从活动/工时实时派生参与者**(D13 的 A):否决——展示不稳定、无法人工补正/移出。
- **把 owner 也存进 `item_participant`**:否决——双真相源破坏 owner 唯一(D20/D18)。
- **PUT 给同人换角色时删旧行**:否决——§4.5 要求保留历史;改为软移出+新行。
- **回填写 SQL 一次性迁移**:改为启动幂等(便于「连跑两次」测试与存量运维重跑);SQL 同样走 repository @Modifying,不碰 JdbcTemplate。

## 11. As-built

- **迁移**:`V117__item_participant_and_roles.sql`(kind 加 role、建 `item_participant` + 部分唯一索引、既有 workspace 补种 6 角色、`ck_item_activity_kind` 全量重写保留 V116 的 42 个 + participant_added/participant_removed = 44;首版漏 `ci_failed`/`auto_rescheduled` 被全量集成测试拦下后修正)。
- **后端**:`persistence` 新增 `ItemParticipant` 实体 + `ItemParticipantRepository`(含 3 条幂等回填 `@Modifying` SQL);`api/business/participant/` 新切片 `ParticipantService`(GET/PUT 全集替换 + `materializeOnStatusChange` 工作流物化)、`ParticipantController`、`ParticipantBackfillService`(ApplicationReadyEvent 启动回填,仿 `PatPlaintextMigrator`);`AttributeService` 支持 `kind=role` + `ensureDefaultRoles` + `roles(projectKey)`;`AttributeController` 新增 `GET /api/projects/{key}/roles`;`AuthService.bootstrap` 补种默认角色;`ItemService`/`GithubSyncService`/`propagateActiveToAncestors` 三处状态入口接物化(均在本次 history 落库前判定首次 ACTIVE);`ItemDetailService` include 增 `participants`;`AbstractApiTest.cleanDatabase` 加新表。
- **前端**:`ParticipantsSection.tsx`(只读 chip + 来源 + 编辑态 Dropdown 行/移出);`ItemSidebar` 报告人下接入;`page.tsx` `DETAIL_INCLUDE` 加 participants 并加载 `/roles`;`types.ts` 补 Participant/RoleLite/ItemDetail.participants 与 activityLabel 两个新 kind;`texts.ts` 加参与人文案与 `roleLabel()`(内置 6 角色映射,未命中回退 key)。
- **契约与文档**:`backend/script/api.http` 追加 roles/participants 端点断言;`docs/architecture/entities.puml` 加 `ItemParticipant`;`docs/architecture/events-item-activity.md` 加两个 kind 事件行;手测档 `docs/testing/manual-cases/2026-12-27-YPJ-657.md`;e2e `web/e2e/item-participants.spec.ts`(开工物化 + 手动增删,归 QA 跑)。
- **验证**:`gradle build` 绿(含 jacoco 覆盖率门禁);`gradle :api:integrationTest` 全量绿(12m15s,含新增 `ParticipantApiTest` 6 例;既有 `AttributesApiTest` 因 bootstrap 补种角色改为过滤 kind!=role);`gradle :api:bootRun`(test profile,随机端口)启动成功;web `npx tsc --noEmit` / `npm run format:check` / `npm test`(139 文件 1590 用例) / `node --test scripts/visual-lint.test.mjs` 全绿;`npm run ratio` 14.21≥8 PASS。
- **§9 决策落地**:R1 取 name 为 role key(补种遇同名词表跳过并 warn);R2 活动显示名按 workspace 内 `display_name` 唯一匹配,解析不了跳过(skip);R3 角色被引用由既有 FK 拦 409(未做 0422 §6.8 删除保留快照);R4 沿用 `GlobalExceptionHandler` 通用 code;R5 后端 `RoleDto` 只回 `{roleId,key}`,中文显示在前端 `t.roles`;R6 启动 `ApplicationReadyEvent` 幂等回填;R7 自动路径无 actor 不记 qa。
- **未做/缺口**:无反向探针(Jacoco 门禁沿用既有;未临时改阈值);e2e 未在开发阶段跑(归 QA Runner);仅手工测试后验收。
