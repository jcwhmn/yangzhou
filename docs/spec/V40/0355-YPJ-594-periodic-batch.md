# spec 0355 — YPJ-594 定时任务与工作区视图批量化(standup / WorkTimeEngine / Feasibility)

> 来源:`docs/planning/2026-12-19-数据库读取审计.md` §1-#4/#5/#6、§6-P1。预估 16h → 按 3 个垂直切片交付,每切片单测绿 + 集成绿就地 commit。

## 1. 目的与范围

三处「批量外循环里套单条查询」改写为批量加载,输出形态与语义全部保持不变(纯读路径优化 + 一处重复查询合并)。

## 2. 切片划分(各自可独立合并、独立验证)

| 切片 | 改动面 | 关键等价点 |
|---|---|---|
| **S1 standup** | `StandupService.standup`:由「遍历全部项目 → 全项目 item 内存筛 assignee」改为 ①`items.findByAssigneeObjectIdAndDeletedAtIsNull(memberId)` 一次窄查询 ②`statuses.findAllByObjectIdIn(涉及 statusId)` 一次 ③阻塞判定只对本人 item: `dependencies.findByItemObjectIdIn(本人 itemId)` + 前置票 `items.findAllByObjectIdIn` + 前置 status 复用 ② | 三组集合(昨日完成/今日名下/阻塞中)成员、顺序与原实现一致;`done` 仍按项目遍历顺序(项目 key 升序?原为 `projects.findAll()` 顺序) |
| **S2 WorkTimeEngine** | `reconcileItem`:①`activityEvents` 两次查询合并为一次(commits / pr_merged 同源过滤)②`reconcileAll` 预载 `projects.findAll()` / `members.findAll()` / 按项目缓存 `statuses`,循环内不再单查 | 重算结果(段数/分钟/归属/note/sourceKey)逐字不变;一次重算 `activityEvents` 恰 1 次(mockk `verify(exactly = 1)`) |
| **S3 Feasibility** | `project(key)`:①`definitions` 一次 ②`requirementRepo.findByItemObjectIdIn(projectItems)` 一次(取代逐 item 查询)③`projects.findAll()` 一次取 key(取代逐 item `findAll().firstOrNull`)④`workspaceShortfall` 把 `domainMember()`(definitions + capabilities)提到循环外一次 | `ProjectResultDto` / `ShortfallDto` 数值与顺序不变;`requireMember` 每项目仍调用(可见性过滤不许丢) |

## 3. 分支真值表

| 场景 | 改前 | 改后 | 断言 |
|---|---|---|---|
| standup 本人跨 3 项目有票 | 3 × (全项目 items + statuses + blocked) | 1 次 assignee 查询 + 1 次 statuses + 依赖按本人 item | 三组内容/顺序一致 |
| standup 无票 | 每项目各查一次 | 0 依赖查询 | 三组空 |
| 阻塞:前置已 FINAL | 不阻塞 | 不阻塞 | 一致 |
| 阻塞:前置属别的项目 | 不参与(原按项目内 snapshot) | 同 | 一致 |
| WorkTime 有 branch + 无数 commit | 两次 activityEvents | 一次 | 段 = 单段,pra_merged 缺省 |
| WorkTime 已合并(pr_merged) | 同上 | 同上 | anchor 取早者不变 |
| Feasibility 项目 10 票 | 10 × 3 查询 | 4 查询 | signal/missing/totalDelta 一致 |
| workspace 3 项目 | 3 × (definitions+caps) | 1 次 | 每个项目 signal 一致 |

## 4. 不做

- 不改调度频率(573 已设 pool size 4);不做增量重算(按 `lastActivity` 筛,属长期项)。
- 不改 HTTP 契约与 DTO 字段。

## 5. 验收标准

- 单测:S1 三组等价 + 阻塞负例;S2 `activityEvents` 恰 1 次(verify exactly=1)+ 结果等价;S3 批量查询次数(verify)+ 数值等价。
- `gradle build`(ktlint + 覆盖率)+ `integrationTest` 绿。
- 票面清单:standup/feasibility api.http、工时重算手工、`web/e2e/dashboard.spec.ts`。

## 6. As-built

1. **S1 standup**:`DependencyService` 依赖剔除,改 `ItemDependencyRepository`;`blockedSnapshot` 的「前置已删/不存在 → 不阻塞」在本地实现中保留(首版写成 `?.let{} != FINAL` 会把已删前置当阻塞,单测实锤后修正)。顺序守衡:显式按「项目顺序 → 编号」排序(仓库窄查询无顺序保证)。
2. **S2 WorkTimeEngine**:`reconcileItem(itemId)` 保留公共签名(内部委派给带预载 map 的私有重载),`ItemFinalizeService` 与集成测试直接调单 item 路径不受影响;`reconcileAll` 预载 projects/members + 按项目缓存 statuses。
3. **S3 Feasibility**:`project(key)` 拆为 `projectOf(key, attrs, member)`;`workspaceShortfall` 循环外装配一次。首版 `project()` 内部重复装配属性名(definitions 查 2 次)被单测抓住,已修为传参。
4. 验证:`api:test` 全绿;`gradle build` 绿;`integrationTest` **619 / 0 fail**(12m19s)。