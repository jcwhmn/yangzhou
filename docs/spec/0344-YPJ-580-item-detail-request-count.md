# 0344 — YPJ-580 item 详情页请求条数收敛(20+ → 3~4)

> 2026-12-19 立项。前序:571/572/573/574/575/577 只做了「每条更快」,**条数从没动过**。
> 触发:用户实测「点进 item 详情还是 10 多个 http call」;同根源的看板问题见 YPJ-579(`?_rsc` 预取风暴)。
> 本票最终目标(用户 2026-12-19 明确):**一个聚合 API,首屏很少的条数**。

## 1. 目的与范围

把打开一张票的 HTTP 条数从 **20+** 降到 **3~4**,分三片递进,每片独立可合、独立可验:

| 片 | 内容 | 首屏条数 | 契约 |
|---|---|---|---|
| **S1** | 分页懒取(清单)+ `?parentId=` 取子条目(不再拉全项目票) | 19(+N) → **18** | 一处 additive |
| **S2** | `GET /api/projects/{key}/meta`(项目级 7 项合并)+ 前端按 key TTL 缓存 | 18 → **12** | 一处 additive |
| **S3** | `GET /api/items/{id}/detail?include=…` 票级首屏聚合(含 nav、依赖、工时) | 12 → **3~4** | 一处 additive(大) |

**非范围**:不改各端点既有响应形状(全部 additive);不做 HTTP 缓存层(ETag/304 见报告 D12);不动写路径。

## 2. 术语

- **项目级**:与具体票无关、同一项目所有票页共用(project/statuses 元数据、attributes、sprints、milestones、item-types、members、labels)。
- **票级**:随票变化(item 本体、feasibility、activity、comments、attachments、release-membership、checklist、dependencies、time-entries、children、nav)。
- **首屏条数**:进一张票(默认「评论」页签)时浏览器发出的 GET 数(不含静态资源与 `_rsc` 预取)。

## 3. 现状实锤(2026-12-19 读码)

`app/p/[key]/i/[itemId]/page.tsx` 的 `load()` 一发 **10** 条:
`/api/items/{id}` · `/api/projects/{key}` · `/api/attributes` · `/api/items/{id}/feasibility` · `/api/items/{id}/activity` · `groups?type=sprint` · `/api/projects/{key}/milestones` · `…/item-types` · `…/members` · `…/labels`

8 个 hook 在 mount 就发,与页签无关:

| hook | 请求 | 备注 |
|---|---|---|
| useItemComments | `comments` | 默认页签,常驻 ✓ |
| useItemAttachments | `attachments` | 正文区常驻 ✓ |
| useItemRelease | `release-membership` + `releases` | 右栏常驻 ✓ |
| useItemTime | `time-entries` | 只在「工时」页签用 ✗ |
| useItemChecklist | `checklist` | 只在「依赖+清单」页签用 ✗ |
| useItemDependencies | `dependencies` | 同上 ✗ |
| useSubitems | `GET /api/projects/{key}/items` | **拉全项目票**只为算子条目 ✗ |
| useItemNav | `/board` → `/backlog` → 逐 sprint `groups/{id}/items` | 为 prev/next 拉整板,最多 1+N 条 ✗ |

**叠加**:20 条起步,票不在看板列时 nav 再 +1~N。574 的 Caffeine 只覆盖 5 个 lookup(member/project/status/group-type),`milestones`/`members`/`item-types`/`labels` 每次仍落库。

## 4. 切片设计

### S1(本票先做)

1. `useItemChecklist` 加 `enabled` 参数(缺省 true,兼容既有测试),页面按 `tab` 传入 → 首切「依赖+清单」页签才发 1 条。
   **依赖与工时不能懒取**(2026-12-19 复核):右栏 `ItemSidebar` 常驻显示 `depCount`/`depBlockedCount`/`totalMinutes`,懒取会让首屏侧栏空着 —— 可见回归。这两项交 **S3 聚合**一并带(那时首屏 0 条额外请求,比懒取更好)。
2. `GET /api/projects/{key}/items?parentId=<uuid>`:有该参数 = 只返该父的子条目(仍走 `requireMember` 读门);缺省行为不变。`useSubitems` 改用它 → 同一请求数但载荷从「全项目票」降到「子条目」。
3. ~~`GET /api/items/{id}/nav`~~ **S1 不做**(2026-12-19 复核):nav 对「在板上的票」本来就只有 1 条请求(重的是载荷不是条数),做端点省不到一条,却要复刻板列序/backlog/组内三种排序 = 新增一处语义分叉风险。改由 **S3 聚合**直接带 nav(`include=nav`),那时排序逻辑与聚合同处一处。

### S2

`GET /api/projects/{key}/meta` → `{project:{statuses,estimateScales,…}, attributes, sprints, milestones, itemTypes, members, labels}`。前端 `load()` 里 7 个并行调用换成 1 个;再按 `key` 加 5 分钟 TTL 内存缓存(切票命中 → 0 条)。**失效语义**:写路径(成员/类型/标签/里程碑/属性)本地 evict 即可(单标签页;多标签靠 TTL)。

**As-built(2026-12-19,`ProjectController.meta()` + `ProjectMetaService`)**:

- 后端纯聚合:`ProjectMetaService` 逐段调既有 service(`projects.get` / `attributes.list` / `listGroups(level=1)` / `milestones.list` / `itemTypes.list` / `members.list` / `items.projectLabels`),**不裁剪不重排**;集成测逐段与各自端点 JSON 比对。
- `sprints` 段返回 level-1 组原样(同 `GET /groups?level=1`),前端复用 `lib/sprints` 的 `toSprint`(为此导出),不另写一套映射(避免语义分叉)。
- 前端缓存 `lib/projectMeta.ts`:模块级 `Map<key, {at,data}>`,TTL 5 分钟,`fresh` 可绕过;请求失败不写缓存。
- **取舍(请人复核)**:①原 `listSprints` 的「失败 1s 后重试一次」保留在调用侧,其余四段原有的 `.catch(() => [])` 优雅降级**被聚合收编** —— `/meta` 整体失败会让首屏报错(与 `api<Item>` 同通道),不再「部分空白但页面可用」;②`evictProjectMeta` 已导出但**未接线**到设置页写路径,验收允许 TTL 内旧值(接线属独立小票)。

### S3

`GET /api/items/{id}/detail?include=comments,attachments,checklist,dependencies,time,release,subitems,nav`:
缺省 `include` 为空 = 只返票本体(向后兼容)。

**As-built(2026-12-19,`ItemDetailService` + `ItemController.detail()`)**

- **`subitems` 段不是「直接子」**:返回项目全量票的 **6 字段投影**(`itemId/number/title/parentItemId/status/overdue`)。原因:编号直达(YPJ-384)要命中项目任一票、完成前子树处置(spec 0247 的 `blockingChildren`)要算孙级子孙——只给直接子会让两处静默失效(实测)。载荷实测(YPJ 562 张):全量 `ItemDto` 1.06MB / 294KB gzip,投影 ~90KB / 12KB gzip,因此**不**退回拉全量 ItemDto。客户端用它筛直接子、算编号命中与阻塞子树。
- **`nav` 段只给桶**:返回 `{source: board|backlog|group|none, items, groupId}`,prev/next 与排序仍在客户端算(spec 0168 的看板 assignee 过滤是客户端 localStorage 状态,服务端算会分叉);`useItemNav` 因此删掉「board → backlog → 逐个组」的 1+N 请求链。
- **前端接线 = 三态 `initial`**(`hooks/prefetch.ts` 的 `PREFETCH_WAIT`):`undefined` = 自己拉(旧语义,既有单测不受影响)/ `PREFETCH_WAIT` = 聚合未到先别发 / 值 = 就地种入。页面 `load()` 把 `/api/items/{id}` + 8 个 hook 的请求换成 1 条聚合。
- **首屏条数**:聚合 1 + `/projects/{key}/meta` 1 + `feasibility` 1 + `activity` 1 = **4**(S2 的 12 → 4)。
- **背离(显要)**:①评论/工时**不分页**(两个既有端点本来不分页),与本节原写的「带前 50 + hasMore」不同;②未知 include 用 **message** 点名(全局错误形状无 `fields` 字段);③`subitems` 段形状与同名端点**不同形**(见上条理由)。

## 5. 分页与失效真值表(S3)

| 场景 | 行为 |
|---|---|
| 首屏 comments/工时 | **不分页**:聚合带既有端点全量(两处既有端点本来不分页) |
| 新增评论/工时 | 仍走原有 POST,返回后页面调 `load()` 重拉聚合(请求数不增;不再本地拼整页) |
| 节点切票(URL 变) | 聚合响应带 `forItem`,页面只在 `forItem === itemId` 时喂给各 hook,避免串票 |
| 别处改了票(别的 agent/CLI) | 点页头刷新(YPJ-488)→ 重新拉聚合端点 |
| 请求 `include` 含未知项 | 400,message 点名未知项(全局错误形状无 `fields`) |

## 6. 验收标准

- [ ] S1:进一张票首屏 GET ≤ **18**;切到「依赖+清单」只多发 **1** 条(清单);子条目区正确(取到自己的子、不串别人的)
- [ ] S1:prev/next 与改前一致(板内/backlog/组内三种来源各测一次;边界 Snackbar 仍工作)
- [ ] S2:首屏 ≤ **12**;同项目切第二张票,项目级请求 **0** 条;改成员/类型后不出现过期数据(TTL 内可接受)
- [ ] S3:首屏 ≤ **4**;评论/工时列表与所有页签内容与改前一致(内容不漏、不漏 loading);`api.http` 覆盖新端点;OpenAPI 可见
- [ ] 每片:`npm test` 全绿 + tsc 0 错 + format/ratio 绿;后端改动 `gradle build` + `integrationTest` 绿

## 7. 开放决策(默认已给,不另行等)

1. nav(prev/next)何时收:**随 S3 聚合**,不单独做端点(理由见 §4 S1-3)。
2. S2 缓存 TTL:暂定 **5 分钟**,仅内存(不落盘);若出现过期困扰再改 SWR 式 revalidate。
3. S3 的 `include` 形态:选**逗号列表字符串**(与 `view=nav` 同风格),不引入 JSON body 查询。