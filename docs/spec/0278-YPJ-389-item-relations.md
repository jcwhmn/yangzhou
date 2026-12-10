# spec 0278 — YPJ-389 票间通用关联(relates to):数据模型 + API + 详情页区块

> 票:YPJ-389(V36,12-13,1 天)。设计拍板:2026-12-12 用户逐条确认(同项目 / 软删口径 / 不做 URL / 记日志)。
> 编号说明:0278 由 YPJ-389 先取(YPJ-424 实现 spec 顺延 0279)。

## ⓪ 影响面清单(五列,spec 前置硬门)

| 面 | 内容 |
|---|---|
| 入口 | 详情页「关联」区块(UI);REST API 三端点;api.http 补段;CLI 本票不做 |
| 数据面 | 新表 `item_relation`;双向 `on delete cascade`;存量无(新表) |
| 视图 | 仅详情页新区块;看板/甘特/搜索/通知/可行性零变化(正交性票面锁定) |
| 可观测面 | 活动日志 +2 kind:`relation_added`/`relation_removed`(V96 扩 CHECK);同步 events-item-activity.md |
| 反向操作 | 软删:边保留、UI 过滤、建边拒软删对端;物理删:级联删边;恢复:自然恢复显示(边从未删);重复建幂等 |

## ① 需求

### 范围
第三种票间关系**关联(relates to)**:纯阅览、与父子/依赖彻底正交——不进 blocked 判定、不进甘特、不影响可行性/看板/完成处置。单向建、双向显示、可删。

### 拍板口径(2026-12-12,逐条用户确认)
1. **仅同项目**(与依赖同规则,400 文案同款);跨项目列入后续,本票不做。
2. 自关联拒绝(CHECK 落库);**无序对(小 id,大 id)+kind 唯一** → 同对同 kind 幂等(返回既有,不报错);同对不同 kind 允许(kind 白名单本期仅 `relates_to`,为 duplicates/supersedes 留位不默认扩)。
3. **软删不动边**:UI 过滤软删邻居;**建边时拒软删对端**(400);**物理删级联删边**;恢复自然恢复显示。
4. **不做外部 URL**(externalRef 是 item 级外部引用字段,界线不动)。
5. API 只做 per-item 邻居展开;关系图页面另票(非目标)。
6. **记活动日志**(relation_added/removed,new=对方编号,同依赖 V92 口径)。

### 非目标
关系图页面;CLI 子命令;把关联并入 item_dependency(否决:阻塞判定处处要过滤,语义混表);FF/SS/SF 依赖类型。

## ② 设计(代码级)

### 数据面(backend/persistence)

- **V95__item_relation.sql**(编号按当时最大顺延):

```sql
create table item_relation (
    id            bigint generated always as identity primary key,
    object_id     uuid        not null,
    item_id       bigint      not null,
    related_item_id bigint   not null,
    kind          varchar(32) not null,
    created_at    timestamptz not null default now(),
    constraint uk_item_relation_object_id unique (object_id),
    constraint uk_item_relation_pair      unique (least(item_id, related_item_id), greatest(item_id, related_item_id), kind),
    constraint ck_item_relation_self      check (item_id <> related_item_id),
    constraint ck_item_relation_kind      check (kind in ('relates_to')),
    constraint fk_item_relation_item      foreign key (item_id) references item (id) on delete cascade,
    constraint fk_item_relation_related   foreign key (related_item_id) references item (id) on delete cascade
);
create index idx_item_relation_item   on item_relation (item_id);
create index idx_item_relation_related on item_relation (related_item_id);
```

- **V96__item_activity_relation.sql**:扩 `ck_item_activity_kind` 白名单 + `relation_added`,`relation_removed`(V78/V81/V83/V91/V92 惯例,只扩白名单不建表)。
- Entities.kt 加 `ItemRelation`(主构造直接声明 id/objectId/createdAt,deleted 关联项不落实体);Repositories.kt 加 `ItemRelationRepository`:`findByItemObjectId`(双向,join 过滤软删)/`findByPair`/`deleteByObjectId`,`@Query` 写法(禁 JDBC client)。

### API(yangzhou.api.business.relation 新切片,实体+DTO+service+controller 同包)

- `GET /api/items/{itemId}/relations` → 双向列表 `[{relationId, itemId(对端公共id), number, title, kind, createdAt}]`,软删邻居已滤;
- `POST /api/items/{itemId}/relations` body `{relatedItemId, kind?}`(kind 缺省 relates_to):校验同项目、对端存在且未软删、非自身;重复对幂等返回既有(200,不 409);
- `DELETE /api/items/{itemId}/relations/{relationId}`;
- 权限:`projectGuard.requireMember(item.projectObjectId)`(读)与依赖一致;service fail-fast 抛业务异常,GlobalExceptionHandler 统一映射;
- Controller 类级 `@RequestMapping("/api")`,资源段方法级;对外只暴露公共 ID。

### 活动日志

- 复用 logActivity:`relation_added`(new=对端编号)/`relation_removed`(old=对端编号);幂等命中不重复记;同步 `docs/architecture/events-item-activity.md`。

### 前端(web)

- 详情页**右栏新增「关联」小区块**(ItemSidebar,与 425 依赖摘要同区,列表在其下):
  - 列表:对端编号+标题,行尾删除按钮;
  - 录入:编号输入框,**复用 SubitemsBlock 的 numberHit 直达模式**(输编号→即时命中显标题→确认建边);同项目限制下编号即 `/{key}/i/{number}` 解析路径现成;
  - 未命中/软删/跨项目/自关联:行内提示复用 setError;
- 操作流程真值表:

| 状态 | 动作 | 结果 |
|---|---|---|
| 空列表 | 输合法编号+确认 | 建边,列表插入一行,活动日志 +1 |
| 任意 | 输自身编号 | 400 行内报错「不能关联自身」 |
| 任意 | 输软删编号 | 400 行内报错 |
| 任意 | 输跨项目编号 | 400 行内报错「仅限同项目」 |
| 任意 | 重复输已关联编号 | 幂等,列表不变,无新日志 |
| 有 N 行 | 点行尾删除 | 删边,行消失,活动日志 +1 |
| 对端被软删 | (无动作) | 该行从列表消失;对端恢复后重现 |

- ASCII 示意(右栏):

```
│ 状态 ▾            │
│ ⛔被阻塞           │  ← 既有(425 再加依赖摘要)
├──────────────────┤
│ 关联               │
│ [输入编号…        ]│
│ ✓ JCW-42 登录重构 ✕│
│ ✓ JCW-57 通知推送 ✕│
├──────────────────┤
│ sprint ▾  …       │
```

### api.http

`backend/script/api.http` 补「关联」段(每请求前 `###` 分隔行;建边/幂等重放/列表双向/删边/自关联 400/软删 400 各一发),本地跑 `node --test backend/script/api-http-lint.test.mjs`。

### 验证口径

- 后端:`gradle build` + `:api:integrationTest` 全量绿(新 DependencyApiTest 同款 `RelationApiTest`:建/幂等/双向列表/删/自关联/跨项目/软删对端/软删过滤/物理删级联)+ bootRun 启动;
- 前端:`npm test` / `npx tsc --noEmit` / `npm run format:check` / `npm run ratio`;组件测试覆盖真值表可单测行(幂等/报错/过滤);
- 手工用例 md(带 front matter)交用户 build/debug 阶段执行。

## ③ 手工测试用例(用户执行)

| # | 步骤 | 期望 |
|---|---|---|
| 1 | 详情页右栏输同项目另一票编号,确认 | 命中显标题;确认后列表出现该行 |
| 2 | 打开对方票详情 | 关联区块**双向显示**本票 |
| 3 | 重复输同一编号确认 | 列表不变,无重复行 |
| 4 | 输本票自身编号 | 行内报错,不建边 |
| 5 | 把对端票软删(回收站) | 本票关联列表该行消失;恢复后重现 |
| 6 | 点行尾 ✕ | 行消失;活动日志页签见 relation_added/removed |
| 7 | 看板/甘特/可行性对照 | 均无任何变化(正交性) |
