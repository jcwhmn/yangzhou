# spec 0253 — YPJ-270(259a)可观测活动事件采集:commit / PR → 领域事件出口

> 状态:**草案——待用户过目**(过目后编码,2026-12-07 立)。
> 票:YPJ-270(父 YPJ-259;下游切片:271 落账引擎 / 272 展示与修正 UI)。
> 本文件是 259 家族第一切片,只做「采集」,不落工时账。

## 〇、影响面清单(development.md 硬门)

| 面 | 回答 |
|---|---|
| 入口 | push webhook(主,实时);GitHub 轮询同步(PR 状态变更);item 详情读 commits(工时建议/日志)与 FINAL 快照(commit 兜底)。**无新 REST 端点、无 CLI、无 UI** |
| 数据面 | 新表 `work_activity_event`(append-only);读 `item_git_ref` / `item_commit_snapshot` / `item_status_history`;FK `item(id) on delete cascade`;新表空,无存量脏数据、无回填 |
| 视图 | 零变化(看板/sprint/甘特/表格/详情/通知/搜索均不读本表) |
| 可观测面 | 复用 SLF4J warn(采集失败);事件行本身即审计;**不加通知/指标**(271 之前无消费方) |
| 反向操作 | 删 item 级联清事件;重开/重挂/改指派不动既有事件;重复观测靠幂等键去重;不提供事件编辑/删除端点 |

## 一、需求

### 背景(实锤)

259 要求「可观测活动 → 工时段自动落账」。三类活动源现状差:

| 源 | 现状 | 缺什么 |
|---|---|---|
| 状态迁移 | 已 canonical:`item_status_history`(V31 / spec 0032;手动 `ItemService.kt:607`,GitHub `GithubSyncService.kt:235`) | 不缺,不重复采集 |
| PR opened/merged/closed | 只存 `item_git_ref.state` 当前值,无历史 | 状态变更事件 |
| 分支 commit | 只在读时 / FINAL 快照落 `item_commit_snapshot`(可变、整 ref 覆盖、无 sha 级幂等行) | append-only 的 sha 级事件 |

### 范围(本票做)

1. 新表 `work_activity_event`(append-only,幂等键全局唯一)作为 commit / PR 的**领域事件出口**;
2. 三处采集钩子:
   - **push webhook(主)**:载荷自带 `commits[]`,不额外调 GitHub API;
   - **syncRepo(PR)**:PR state 变更/新关联行,和既有状态管道同一观测点;
   - **读时 / FINAL 快照(commit 兜底)**:复用已有 fetch,无 webhook/PAT 时也不白跑;
3. 状态迁移**不落本表**:`item_status_history` 即该源的出口,271 合并两流读取(见 §二.5)。

### 非目标

- 事件 → 工时映射 / 落账(271);展示、修正、争议段标记(272);
- 事件读取 REST/CLI 端点(无消费方);
- commit 主动轮询(每 ref 每轮一次 GitHub API,成本高;webhook 已实时,读时兜底);
- 通知、指标、事件重放/清理;
- 改造既有「工时建议」草稿路径(行为零变化)。

### 验收(票面 → 可验证化)

- [ ] 分支推送新 commit 后,**无需人工操作**,事件行出现(`kind=commit`,归属 item 正确,`occurred_at` = commit 时间);
- [ ] 幂等:重复 webhook 投递 / 重复轮询 / 重复读到同一 commit,**不产生重复行**;
- [ ] PR 生命周期(open → merged;open → closed)各留一行,重复轮询零新增;
- [ ] 无 webhook / 无 PAT / 未挂仓库时,业务照常(状态迁移、详情页、建议不 500),仅少采集(日志 warn);
- [ ] 事件行含 271 所需全部键:item、kind、occurred_at、actor 原始值、幂等键、来源细节;
- [ ] 删 item 事件级联清空;既有工时建议/日志行为不回归。

## 二、详细设计

### 0. 现状实锤(设计依据)

- webhook 只取 `repository.full_name`,只识别 `push` / `pull_request`;push 载荷的 `ref` 与 `commits[]` **当前丢弃**(`GithubWebhookController.kt` receive);
- 无 PAT 时 webhook 直接 202 早退(不触外网、不落 ref);
- PR 状态变化点:`GithubSyncService.syncRepo` 既有行 `row.state != pr.state` 更新处;新关联行在 `newTargets` 循环 `gitRefs.save(...)` 处;
- commit 观测点:`GithubCommitService.commitsForItem`(读,已带读时缓存)与 `snapshotForItem`(FINAL 钩子);两者都走 `fetchRefCommits`;
- repo 无事件框架(@EventListener 零使用,spec 0125 已否决事件总线);无 jsonb 实体先例(spec 0125 同款裁决:payload 用 text 存 JSON);
- `item_git_ref` 唯一键 `(repo, kind, ref)` → 一个 ref 至多归属一个 item;push 事件归属即此解析。

### 1. 持久层(`V85__work_activity_event.sql`;下一个迁移号已核 84)

```sql
-- YPJ-270(spec 0253,259a):可观测活动事件出口(append-only;幂等键唯一)
create table work_activity_event (
    id           bigint generated always as identity primary key,
    object_id    uuid         not null,
    item_id      bigint       not null,
    kind         varchar(20)  not null,   -- commit | pr_opened | pr_merged | pr_closed
    source       varchar(16)  not null,   -- webhook | sync | read | finalize
    occurred_at  timestamptz  not null,   -- 事件发生时刻(commit 时间 / PR 观测时刻)
    actor_login  varchar(100),            -- 原始 GitHub login 或 author name;成员映射留给 271
    dedupe_key   varchar(300) not null,
    payload      text,                    -- JSON:sha/message/ref/url/pr 号等来源细节
    created_at   timestamptz  not null default now(),
    constraint uk_work_activity_event_object_id unique (object_id),
    constraint uk_work_activity_event_dedupe    unique (dedupe_key),
    constraint fk_work_activity_event_item      foreign key (item_id) references item (id) on delete cascade,
    constraint ck_work_activity_event_kind      check (kind in ('commit', 'pr_opened', 'pr_merged', 'pr_closed')),
    constraint ck_work_activity_event_source    check (source in ('webhook', 'sync', 'read', 'finalize'))
);

create index idx_work_activity_event_item on work_activity_event (item_id, occurred_at);
```

- 实体 `WorkActivityEvent`(不可变 data class + `@Id/@Table`,沿用 `ItemActivity` 形态:`createdAt` 由服务显式传 Clock 时刻,append-only 无 `updatedAt`/审计人列——系统动作);
- `WorkActivityEventRepository : CrudRepository<WorkActivityEvent, Long>`:`findByDedupeKey(dedupeKey)`、`findByItemObjectIdOrderByOccurredAt(itemObjectId)`;
- `AbstractApiTest.cleanDatabase` 第二段(FK delete 序)在 `item_activity` 前插入 `work_activity_event`;
- `docs/architecture/entities.puml` 同步(改 schema MUST):加表与 note,`hide empty members`。

### 2. 事件模型(值域与幂等键)

| kind | occurred_at | dedupe_key | source | actor_login | payload |
|---|---|---|---|---|---|
| `commit` | commit 时间(payload/API 的 ISO date;解析失败跳过 + debug 日志) | `commit:<repo>:<sha>:<itemObjectId>` | `webhook` / `read` / `finalize` | commit `author.username` ?? `author.name`(API 路为 `login` ?? `name`) | `{sha, ref, message, url}` |
| `pr_opened` / `pr_merged` / `pr_closed` | **观测时刻**(轮询/webhook 触发同步的秒级时刻,**不是** GitHub 真事件时刻;271 只当近似锚) | `pr:<repo>:#<number>:<state>:<itemObjectId>` | `webhook`(webhook 触发的同步 `syncRepo(source="webhook")`)/ `sync`(轮询) | PR `authorLogin` | `{number, state, headRef, url, title?}` |

- 键带 `itemObjectId`:同一 commit/PR 若跨 item 关联,按 item 各留一行,信息不丢;跨 item 去重口径留给 271(259 票面「跨 item 归属」);
- 重开 PR 再次 open 的极端情形会被同键去重(**已知限**:同一 `(repo, PR, state)` 每个 item 只记一次),271 不依赖重复 open 事件;
- `payload` 只做来源细节,不参与唯一性;271 需要新列时再迁(先例:spec 0125 text→jsonb 零损)。

### 3. 采集点(代码级)

**a) push webhook(主路径)**

- `GithubWebhookController.receive`:push 事件从原始 body 解析 `ref`(`refs/heads/x` → `x`;非 heads 前缀忽略) 与 `commits[]`(`id`/`timestamp`/`message`/`url`/`author.username`/`author.name`);
- 解析落成**纯函数** `PushPayload.parse(rawBody, mapper): PushedBranch?`(github 切片内,可单测;解析失败返回 null,不抛);
- 后台任务顺序:先 `syncRepo`(确保新分支的 `item_git_ref` 已建),再 `syncService.recordPushedCommits(repo, ref, commits, source = "webhook")`;每个 webhook 只记一次(不随挂载项目数重复);
- payload 的 `commits[]` GitHub 侧上限 20 条,超出部分不补拉(已知限,注释 `shortcut:`)。

**b) syncRepo(PR 事件)**

- `syncRepo` 增参 `source: String = "sync"`(webhook 调用传 `"webhook"`,轮询默认);
- 既有行 state 变更处(`gitRefs.save(row.copy(...))` 之后)与新关联行(`gitRefs.save(...)` 之后)各调 `recordPrEvent(itemObjectId, repo, pr, source)`;kind 由 state 映射(open→pr_opened / merged→pr_merged / closed→pr_closed);
- 只调 `gitRefs.save` 的**真实变更**处,轮询无变化不写事件(幂等双保险:变更点 + 唯一键)。

**c) commit 读时 / FINAL 兜底**

- `GithubCommitService.commitsForItem` / `snapshotForItem`:`fetchRefCommits` 返回非空后,逐 commit 调 `recordCommitEvent(itemObjectId, ref, commit, source)`(source = `read` / `finalize`);失败 warn 不妨碍返回;
- 已在 webhook 记过的同 sha 靠唯一键去重,不重复。

**d) 状态迁移(不写本表)**

- `item_status_history` 即出口;271 以 `occurred_at = created_at`、`from/to status`、`actor_member_id`、`source` 读取。本切片对 `ItemService` / `GithubSyncService.applyEvent` 的状态路径**零改动**。

### 4. 幂等与失败隔离

- `WorkActivityEventService.record(...)`:`findByDedupeKey` 命中即跳过;未命中 `save`;捕获唯一键冲突(单实例下仅并发理论可能)后 debug 忽略;
- 所有调用点 `runCatching` + warn:采集失败**绝不阻塞**状态迁移、同步、读接口(与 spec 0125 快照 best-effort 同款);
- 采集在调用方事务内同步执行(单实例,量小);失败被吞,最坏少一行事件,271 的落账按事件存在性幂等,不会错账。

### 5. 否决的备选

- **状态迁移也复制进新表(统一流)**:同一事实双写,两处其一失败即漂移;`item_status_history` 已是 append-only canonical 流(actor/source/时间/from-to 全有),复制只换来「单表查询」,不值。若 271 之后确需统一流,再迁。
- **Spring 事件 / 事件总线**:仓内零先例,单消费者同步调用 = 投机抽象(与 spec 0125/0129 同款裁决)。
- **只从 `item_commit_snapshot` 推导(不建表)**:快照是可变的整 ref 覆盖,无 sha 级幂等行;271 无法可靠去重,分页截断后还会漂移。
- **commit 主动轮询**:每 item 每分支每轮一次 GitHub API;webhook + 读时兜底已覆盖主要路径。
- **新 REST 端点读事件**:无消费方,契约膨胀;验证走集成测试与查库。
- **jsonb payload**:仓内无 jsonb 实体先例,引 Converter 属投机基建(0125 同判)。

### 6. 测试设计

**单元(src/test)**:
- `PushPayload.parse`:正常 push / 非 heads ref / 缺 commits / 坏时间戳(跳过坏条、保留好条);
- `WorkActivityEventService.record`:同 dedupe 跳过(不 save);repo 抛异常不外泄;
- dedupe key 构造函数:commit / pr 两型(collision 边界:同 sha 不同 item 不撞)。

**集成(src/integrationTest,extends AbstractApiTest)**:
- `GithubSyncApiTest` 扩展:PR open → merged → closed 各留一行、重复轮询零新增、`source` 正确(webhook 参)/ actor_login = PR author;
- commit 采集(新类 `WorkActivityEventApiTest` 或复用 `GithubCommitsApiTest` 的 FakeCommitGateway):读 commits 后事件行存在(source=read),再读零新增;FINAL 快照(source=finalize);
- `recordPushedCommits`:直接调服务(绕过异步 executor),断言归属/时间/幂等;重复调用零增;
- 无 PAT:读数值/状态迁移照常,不 500;
- item 删除 → 事件级联清空(查 repository 为空)。

**说明**:webhook 端点的异步 executor 不在集成里等时(易 flaky),解析逻辑由纯函数单测覆盖,服务记录由直调覆盖。

### 7. 交付面

- `backend/script/api.http`:**不动**(无新端点,契约零变化);
- 前端:**不动**;
- 手工测试用例:`docs/testing/manual-cases/2026-12-07-YPJ-270.md`(开工即立);
- 台账/架构文档:新表进 `entities.puml`;事件流说明并入本 spec,不另立常驻台账(271 落地时再补 `docs/architecture/` 事件流文档)。

## 三、手工测试用例(用户 build/debug 阶段执行;dev 实例 3001/8081)

前置:dev 项目挂 GitHub 仓库 + workspace PAT + webhook secret(与现状同);查库用你的 DB 客户端连 `localhost:5432/yangzhou_dev`(postgres/postgres)。

1. **push 实时采集**:在含 `KEY-N` 的分支上推一个新 commit → 等一次同步(webhook 秒级,兜底 ≤5min)→ 查 `work_activity_event`:一行 `kind=commit`、`item_id` 对应该票、`occurred_at` = commit 时间、`source=webhook`、`actor_login` = GitHub 登录名;
2. **幂等**:对同一分支 force-push 同一 commit(或手动重投 webhook)→ 该 sha 事件行数不变;
3. **PR 生命周期**:开 PR(分支含 KEY-N)→ 一行 `pr_opened`;等一轮轮询 → 不新增;merge → 一行 `pr_merged`;另开一个 PR 直接关(未 merge)→ 一行 `pr_closed`;
4. **读时兜底**:`delete from work_activity_event where kind='commit';` → item 详情 → 工时 tab「生成建议」(触发 get commits)→ 事件行回来,`source=read`;
5. **FINAL 兜底**:同上清 commit 事件 → 把 item 标 Done → 事件行回来,`source=finalize`;
6. **状态迁移不落本表**:手动拖动/改状态 → `select count(*) from work_activity_event where kind='status_changed';` = 0,同时 `item_status_history` 新增一行(证明出口复用);
7. **无 PAT 边界**:临时清 workspace PAT → 打开详情工时 tab(建议应报既有「未配置 PAT」错误,行为不变)、手动改状态成功无 500;
8. **级联**:删除一个带事件的测试 item → 其事件行全消失;
9. **回归**:既有「工时建议」段数/文案不变;GitHub 同步状态迁移行为不变。

## 四、开放决策(编码前请拍板)

1. **状态迁移不进新表**(§二.5 方案 A;271 合并 `item_status_history` + 本表两流)— 推荐采纳;若你更想要单一事件流,改方案 B 只需加 `status_changed` 值域 + 两处钩子,但同一事实双写有漂移风险。
2. **PR 事件 `occurred_at` = 观测时刻**(不是 GitHub 真 opened/merged 时刻;webhook 触发时滞后秒级,轮询最多 5 分钟)— 271 只当近似锚,可接受?
3. **commit 事件只存原始 `actor_login`**,成员映射(workspace `github_username`)留给 271 — 可接受?

## 五、As-built

(编码完成后补)