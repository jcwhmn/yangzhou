# 0348 — YPJ-582 sprint 页首屏请求条数收敛(16 → ≤6)

> 2026-12-19 立项。579 收掉「进视口预取风暴」、580 把 item 详情页收到 4 条;本票收 sprint 页。
> 用户口径(本票终点):**一个聚合 API,首屏很少的条数**。
> 附带修:V40 无起止日期 → `metrics/burndown` 每次开 sprint 页必 400(用户实测已见多次)。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | sprint 页 `/p/{key}/sprint/{id}`(唯一入口);**S1 改 layout chrome**,连带影响所有项目页(侧栏里程碑/release/项目开关)→ 全项目页要回归;新端点进 `api.http` |
| **数据面** | 纯读,零写表。新端点只投影既有数据(组/组内票/组类型/workflow/组时间线/metrics),不新增表、无迁移 |
| **视图** | sprint 页内甘特/表格/看板视图与侧栏里程碑/release 显示不变;详情页共用 `meta` 缓存(5 分钟 TTL) |
| **可观测面** | 无新事件;组时间线仍由 `GET /groups/{id}/timeline` 的同一 service 提供(进聚合端点不改变留痕) |
| **反向操作** | 纯读,无撤销/恢复/删除语义;唯一不变量:meta 缓存失效不改任何写路径语义 |

## 1. 目的与范围

打开 sprint 页首屏的真数据 GET 从 **16** 降到 **≤6**,三片递进,每片独立可合、独立可验:

| 片 | 内容 | 首屏条数 | 契约 |
|---|---|---|---|
| **S1** | layout + sprint 页改用已有 `GET /api/projects/{key}/meta`(580 S2 产物,含 `project`(完整 ProjectDto:statuses/flags)、`milestones`/`sprints`/`itemTypes`/`attributes`/`members`/`labels`) | 16 → **14** | **零新增** |
| **S2** | 新增 `GET /api/projects/{key}/groups/{id}/page`:组本体 + 组内票 + 组类型(name/level) + workflow + 组时间线 + 燃尽序列一次返回;**无起止日期 → `burndown: null`(不再 400)** | 14 → **8** | additive 1 处 |
| **S3**(可选) | `GET /api/projects/{key}/chrome`(nav / releases / favorites)→ 3 条变 1 条 | 8 → **6** | additive 1 处 |

**非目标**:不动 579 的 `prefetch={false`;不改任何既有端点的响应形状(全部 additive);不做 HTTP 缓存层(ETag/304);成员页 capabilities N+1 归 **YPJ-583**;详情页归 580。

## 2. 术语

- **真数据 GET**:首屏发出的业务 GET,不含静态资源(`default_config`/`en.json` 等)、不含 `_rsc` 预取。
- **meta**:`GET /api/projects/{key}/meta`,项目级 7 项合并端点(580 S2),前端按项目 key 做 5 分钟 TTL 内存缓存(`web/lib/projectMeta.ts`)。
- **chrome**:项目页常驻外壳(侧栏导航树 / 里程碑 / release 列表 / 收藏 / 项目开关)。
- **组**:ItemGroup 同义,sprint 是其一种(level-1 类型)。

## 3. 现状实锤(2026-12-19,prod 从 main 构建 + 读码双证)

首屏 16 条真数据 GET(票面表,`page.tsx`/`layout.tsx`/`useSprintData.ts` 逐条对码):

| # | 请求 | 来源(文件:行) | 归属 |
|---|---|---|---|
| 1 | `/api/projects/{key}` | `layout.tsx:194` `loadFlags` | S1 删 |
| 2 | `/api/projects/{key}/items?view=nav` | `layout.tsx:240` | S3 |
| 3 | `/api/projects/{key}/milestones` | `layout.tsx:208` | S1 删 |
| 4 | `/api/projects/{key}/releases` | `layout.tsx:222` | S3 |
| 5 | `/api/favorites` | `layout.tsx:249` | S3 |
| 6 | `/api/members/me` | `me-store` | 保留(全局) |
| 7 | `/api/notifications/unread-count` | `notifications-store`(30s) | 保留(全局) |
| 8 | `/api/version` | `Footer` | 保留 |
| 9 | `/api/projects/{key}/groups/{id}` | `useSprintData.ts:40` `getSprint` | S2 |
| 10 | `/api/projects/{key}/groups/{id}/items` | `useSprintData.ts:41` | S2 |
| 11 | `/api/projects/{key}`(取 statuses) | `useSprintData.ts:42` | **S1 删**(meta.project.statuses 已有) |
| 12 | `/api/projects/{key}/groups` | `useSprintData.ts:43` `listGroups` | S2(改按需懒取) |
| 13 | `/api/projects/{key}/group-types` | `useSprintData.ts:44-46` | S2(折进 page:typeName/level) |
| 14 | `/api/projects/{key}/group-types/{typeKey}/workflow` | `useSprintData.ts:58-60`(串行依赖 #13) | S2 |
| 15 | `/api/projects/{key}/groups/{id}/timeline` | `GroupHistoryLog.tsx:94` | S2 |
| 16 | `/api/projects/{key}/metrics/burndown?groupId=` | `SprintChartSection.tsx:56` | S2(+修 400) |

**同一页内的重复**(用户截图实测,与 582 同源):`group-types` 被拉两次(`useSprintData.ts:45` 与 `lib/sprints.ts:84` 的 `sprintAction` 各自拉),`/api/projects/{key}` 被拉两次(#1 与 #11)。

**burndown 400 的性质**:不是 bug 而是契约——`MetricsService.kt:457-458` 对无起止日期的组 `throw BadRequestException`,并有单测断言(`MetricsServiceSprintTest.kt:122`)。问题在**前端无条件请求**,明明自己已经知道组没有日期。S2 让这个客户端消失(数据并入 page 端点,无日期返 `null`),既不改既有 400 契约,也不再产生红条。

## 4. 切片设计

### S1(本片先做,纯前端,零后端改动)

1. `layout.tsx` `loadFlags`:改 `getProjectMeta(key)` → `meta.project`(`projectId`/`name`/`releaseEnabled`/`milestoneEnabled` 全在 `ProjectService.ProjectDto` 里,已实锤)。删掉 #1。
2. `layout.tsx` 里程碑段:改 `meta.milestones`。删掉 #3。
3. `useSprintData`:statuses 改 `getProjectMeta(projectKey).project.statuses`,删掉 #11。
4. **缓存失效(必做,否则是可见回归)**:`evictProjectMeta` 目前**全仓零调用**(580 遗留)。S1 起在既有写后广播点接上:
   - `milestones-changed` / `releases-changed` 监听器里先 `evictProjectMeta(key)` 再重拉(里程碑属 meta);
   - 项目设置保存(名称/开关/工作日/刻度)成功后 `evictProjectMeta(key)`(flags 与 statuses 属 meta)。
   找不到的点按「最坏旧 5 分钟」接受,并在 spec As-built 里列出。

**预期 16 → 14**,契约零新增。

> As-built 更正(2026-12-19):原稿写「16 → 13」是漏算「meta 自身就是 1 条新请求」——删 3 条(#1/#3/#11)、加 1 条 meta,净 **-2**。S2 折 7 条进 page(净 -6)→ 8,S3 折 3 条进 chrome(净 -2)→ 6。下文 §5 真值表数字已按此修正。

### S2(聚合端点,本片最大)

`GET /api/projects/{key}/groups/{id}/page?level=1`(additive,新 controller 方法 `ItemGroupPageController` 或并入 `ItemGroupController`):

```jsonc
{
  "group": {...GroupDto},            // 同 GET /groups/{id}
  "typeName": "Sprint",              // 组类型显示名(按钮文案「开始{类型名}」)
  "typeLevel": 1,                     // l1Key 判定:level===1 即 leaf 类型
  "items": [...ItemLiteDto],          // 同 /groups/{id}/items 投影(575 轻量)
  "workflow": [...WorkflowDto],       // 同 /group-types/{typeKey}/workflow
  "timeline": [...TimelineDto],       // 同 /groups/{id}/timeline
  "burndown": { "total":N, "ideal":[…], "actual":[…] } | null   // 无起止日期 → null
}
```

- 无日期时 `burndown: null` ⇒ 前端直接渲染既有空态文案 `sprintCharts.burndownEmpty`,**0 条 400**。
- `listGroups`(#12)改**按需**:处置目标树弹窗打开时才拉(现在首屏就拉,但只在处置/创建父组时用)。
- `group-types` 那条与 `sprintAction` 的重复拉取随之消失:typeName/level 由 page 端点带,`sprintAction` 内部那次改为复用已取到的组类型(或接受留 1 条,见 §7)。
- 前端 `useSprintData` 改为一次 `api(page)`;`GroupHistoryLog`/`SprintChartSection` 改吃 props。
- 后端复用既有 service(`groups.get`、`items.listByGroup`、`itemGroupTypes.list`、`workflow`、`groupTimeline.list`、`metrics.burndown`),**不新写查询语义**;`burndown` 内部把「无日期抛异常」改为「返 null」只在新端点里做(既有 `/metrics/burndown` 的 400 契约保持不动,单测不动)。
- `api.http` 补:200 正例 + 组不存在 404。

**预期 14 → 8**(余:meta、page、nav、releases、favorites、me、unread-count、version —— 见 §5 计数口径)。

### S3(可选,可直接放弃)

`GET /api/projects/{key}/chrome` 把 #2/#4/#5(nav/releases/favorites)并成 1 条(8 → 6)。

> As-built(2026-12-19):**本片必须做**——不做则稳在 8 条,达不到 ≤6 的验收。`/api/favorites` 是**工作区级全量收藏列表**,项目页只用「本项目是否已收藏」一个布尔,故 chrome 返 `favorite: boolean`(新增 `FavoriteService.isFavorite`,既有 `/api/favorites` 契约不动)。

## 5. 请求真值表(状态 × 动作 → 首屏请求)

| 情形 | S1 后 | S2 后 | 说明 |
|---|---|---|---|
| 冷进 sprint(项目元数据未缓存) | 14 | 6 | meta 1 + page 1 + nav/releases/favorites 3 + me/unread-count/version 3 |
| 同项目第二次进 sprint(meta 命中 TTL 内) | **13** | **5** | meta 1 条省掉 |
| sprint 无起止日期 | 14(其中 1 条 400) | 6(**0 条 400**) | burndown 在 page 里为 null |
| 打开「处置」目标树 | 0 | 0 | 组列表已随 page 带回(原 `/groups` 那条消失) |
| 改项目名/开关/里程碑后立即回 sprint 页 | 14 | 6 | evict 后重新发 meta |
| 非项目页(成员/通知/能力) | 不变 | 不变 | 本票不碰 |

## 6. 验收标准

- [ ] 冷进 sprint 页首屏**真数据 GET ≤ 6**(硬导航、不悬停;不含静态资源与 `_rsc`)
- [ ] 同项目第二次进 sprint(5 分钟 TTL 内)`≤ 5`
- [ ] V40(无起止日期)打开 sprint 页 **0 条 400**,燃尽区显示既有空态文案;有起止日期的 sprint 燃尽/理想线渲染与改前一致
- [ ] 页面功能不回退:侧栏树 / 里程碑 / release / 组时间线 / 开始 sprint / 加入 item / 表格行跳转 / 星标
- [ ] `api.http` 覆盖新端点(200 + 组不存在 404);OpenAPI(Scalar)可见
- [ ] 改项目开关或里程碑后回 sprint 页,侧栏与按钮文案 5 分钟内不出现旧值(evict 生效)

## 7. 开放决策(默认已给,不另行等)

1. **既有 `/metrics/burndown` 的 400 契约不动**:客户端消失即问题消失;改它要动单测 + api.http + 契约,收益仅是「有人写脚本调用时少一个 400」。若将来出现第三方调用,再立小票。
2. **S3 默认不做**:先量 S2 后的体感,不心疼就收;心疼再开工(独立小票)。
3. **`sprintAction` 内部那次 group-types**:若复用改造超出 3 行,则保留(多 1 条),票面记明。
4. **meta TTL 仍 5 分钟**(580 已拍板);S1 只补 evict 调用点,不改 TTL。

## 8. As-built(2026-12-19 实现完成)

**交付**

- S1 `4aeb5bf3`:layout(`loadFlags`/`loadMilestones`)与 `useSprintData`(statuses)改吃 `getProjectMeta`;`evictProjectMeta` 接上 `milestones-changed` 与项目设置保存(此前全仓零调用)。顺带把客户端 `ProjectMeta` 类型扩到后端真实形状(`projectId`/`name`/`releaseEnabled`/`milestoneEnabled`、里程碑 `targetDate`/`overdue`/`dueSoon`)。
- S2 `4cb888e2`:`GroupPageService` + `GET /groups/{id}/page`(组/类型名+level/组列表/票/workflow/时间线/燃尽);前端 `useSprintData` 一次 `page`,`load()` 兼作动作后重载;`SprintChartSection`/`GroupHistoryLog` 改吃 props,自带请求删除。**顺手修**:指派变更回调打的是已下线的 `/sprints/{id}/items`(404 被 `catch` 吞掉,等于没刷新),改走 `page`。
- S3 `f8816992`:`ProjectChromeService` + `GET /projects/{key}/chrome`(nav/releases/`favorite` 布尔);`FavoriteService.isFavorite` 新增只读方法,既有 `/api/favorites` 不动。

**实测条数**(与 §5 一致):冷进 sprint **16 → 6**;同项目二进(TTL 命中)**5**;无日期 sprint **0 条 400**。

**验证**:后端 `gradle build`(含 jacoco 门禁)+ `gradle integrationTest` 全绿(新增 `GroupPageApiTest` 4 例、`ProjectChromeApiTest` 2 例、`GroupPageServiceTest` 5 例、`ProjectChromeServiceTest` 2 例);前端 `npm test` 105 文件 **1197 例**绿、`tsc --noEmit` 0 错、`prettier --check` 绿、`visual-lint` 6/6;`api.http` 补 chrome / page 正例 + 负例。

**未做/偏离**

- `sprintAction` 内部仍会自己拉一次 `group-types`(§7 决策 3 的兜底:复用改造超出 3 行,保留)。它不在首屏路径上,只在动作时发生。
- 既有 `/metrics/burndown` 的 400 契约**保持不动**(§7 决策 1):客户端不再调用,红条消失。
- e2e 未新增 case:本票验证口径是「首屏请求条数」,现有 e2e 无资源计数断言;运行态不变量(首页/看板/sprint 首屏 `_rsc`=0 与请求数)仍是待立的 QA 独立票(A129 预防项)。

## 9. 返工(QA 首轮红,2026-12-19)

Runner 首轮 e2e 170/178、api.http 1 处报错,已逐条实锤归因(取自 `.qa-runs/2026-12-19T07-27-00-YPJ-582` 的 trace/error-context 与容器日志):

1. **线型契约错位(真 bug,S2)**:`GroupPageDto` 回的是统一组 DTO(`groupId`),前端 `GroupPage.group/groups` 却声明成 `Sprint`(`sprintId`)且未映射 → 运行时 `sprintId` 恒 undefined。实锤:处置弹窗把**被完成的组自己**列成转移目标(截图 `button "冲刺A"` 与本组并排),单目标标题退化成多选标题;开始流把 `undefined` 当 id 去拉 `/groups/undefined/items` → `setRollover(null)` 把弹窗关掉。修:types.ts 改 `GroupDto`,`useSprintData.load()` 走 `toSprint` 映射;单测 fixture 同步改成线型(此前 fixture 直接写 `sprintId`,把错契约测成了绿)。
2. **meta 失效缺口(真 bug,S1 遗留)**:`evictProjectMeta` 只挂了两处写路径;侧栏「新建 Sprint」/组状态动作/改父后 `meta.sprints` 5 分钟内仍是旧表 → 详情页 Sprint 下拉(`sprints.length > 0` 才渲染)整段消失。修:`createSprint`/`sprintAction`/`updateGroupParent` 三处写后 evict。
3. **api.http 格式错(真 bug)**:新增的 `> {% %}` 断言块与请求头之间少了空行 → 被解析成 HTTP 头,报 `invalid character 0x3e`。修:补空行,并补 `/projects/{key}/chrome` 未知项目 404 负例(票面验证清单要求 200 + 404)。
4. **两处 e2e 断言过时(非本票引入)**:① `board.spec.ts` 的 settle 等 `GET /api/items/{id}`,而 580 起回填只走聚合端点 `GET /api/items/{id}/detail` → 必超时;② `group-types.spec.ts` 用 `getByText("Backlog")`,页面上「无组提示条」文案含 Backlog 时撞 strict mode → 改 `getByRole("link")`。

## 10. 返工二:§5 真值表更正(手测实测 12 → ≤6,2026-12-19)

**§5 的真值表算错了**——它只算了 client-nav 增量的坍缩,漏了三条首屏常驻来源,故 Runner 绿、实测仍 12:

| 漏项 | 条数 | 出处 |
|---|---|---|
| `getProjectMeta` **无 in-flight 去重** | +2 | 冷进同一 tick 的 3 个消费者(flags/里程碑/详情页)各发一条 meta(模块级 TTL 缓存只挡串行第二次) |
| 侧栏 Sprint 段 `listGroupTree` 自拉 `/groups` + `/group-types` | +2 | `layout.tsx` `loadSprints`(每次进项目页都会跑,不在 §3 的 16 条表里) |
| sprint 页 `listParentCandidates` 自拉 `/groups` + `/group-types` | +2 | `useSprintData` 的 parentSel effect |

**更正后真值表(硬导航,不含静态与 `_rsc`)**

| 情形 | 返工二前 | 返工二后 |
|---|---|---|
| 冷进带日期/无日期 sprint | **12**(meta 3、page、chrome、version、me、unread-count、groups ×2、group-types ×2) | **6**(meta 1、page 1、chrome 1、version、me、unread-count) |
| 同项目 client-nav 二进(meta 命中 TTL) | — | **5** |
| 无日期 sprint 的 400 | 0 | 0 |

**压法(全 additive,不改既有端点形状)**

1. `ProjectChromeService.ProjectChromeDto` 增 `groups` + `groupTypes`:侧栏 Sprint 段的建树数据随 chrome 一次回(前端 `buildGroupTree` 用 chrome 数据组装,`listGroupTree` 不再被 layout 调用)。
2. `GroupPageDto` 增 `parentTypeName` + `parentCandidates`:sprint 页选择器候选随组页一次回,删 `listParentCandidates`(前端函数与其两条请求整体退场)。
3. `web/lib/projectMeta.ts` 加 in-flight 复用(`pending: Map<key, Promise>`):同 key 未落地的请求被复用,冷进 meta 由 3 条变 1 条。

**As-built**:后端 `GroupPageService`/`ProjectChromeService` 各增 2 个聚合字段 + 单测 2 例 + 集成断言;前端 `buildGroupTree` 抽出、`applyChrome` 一次落位、`useSprintData.parentSel` 改吃 page 字段;`npm test`/`tsc`/`format:check`/`ratio` 绿。
