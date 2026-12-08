# spec 0263 — YPJ-395 侧栏 Sprint 展示集合与排序(active 全显 + planned/completed 补位)

> 票:YPJ-395(V35)。来源:2026-12-07 用户观察侧栏 5 个 sprint 的选择与排序不对。
> 前置:spec 0249(YPJ-325)已立「active→planned→completed 限 5 + active 超限全显 + 路由行保底 + 全部折叠」框架;本票只改**排序键**与**completed 补位口径**,折叠/展开/路由保底机制不动。

## ⚠ 架构偏离(置顶,需用户知悉)

**`GET /api/projects/{key}/groups` 列表端点开始返回派生值 `completedAt`。** 这与 spec 0174(YPJ-269)「生命周期派生值零物化,仅 `GET /groups/{id}` 详情端点算,列表端点恒 null」的**明文口径相反**。原因:本票要求 completed 补位按「完成时间 desc」,而列表页此前拿不到完成时间。实现改为**批量派生**(一次查本批组的组状态史,不再逐组详情),字段形状不变(仍为可空 `completedAt`),仅从恒 null 变为可取值。**请用户复核此口径修订**;若不接受,备选是前端逐组详情 N 次请求(否决,见 ②)。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 仅项目侧栏 Sprint 段(平面区 + 组树叶 sprint 的过滤集合);`web/lib/sprints.ts` 的排序/选取纯函数。无 CLI 变化 |
| 数据面 | 零 schema/迁移;后端只读 `item_group_status_history`(新增按组集批量查询)与 `item_group_status` |
| 视图 | 侧栏 Sprint 段默认集合与顺序变化;展开「全部 sprint」的平面区顺序同步新排序(树模式仍按层级渲染,只换过滤集合);其他视图零变化 |
| 可观测面 | 无新增日志/事件;纯读派生 |
| 反向操作 | 纯展示,无状态写入;刷新/重进即按新规则重算;折叠展开仍可回到全量,历史 sprint 无不可达 |

## ① 需求

**显示集合**(总数上限 `SIDEBAR_SPRINT_LIMIT = 5`,具名常量沿用):

1. **active 全显**(不论数量,超过 5 也是全显,不下探 planned/completed);
2. 不足 5 时 **planned 补位**;
3. 仍不足时 **completed 补位**,只取最近完成的若干个(凑满 5);
4. active + planned + completed 总数不足 5 → 全量显示,无折叠行;
5. 当前路由所在 sprint 若不在默认集合,追加末尾(机制沿用 0249,不变);
6. 未入默认集合的 sprint 收进「全部 sprint (N)」(沿用 0249)。

**排序**:

- active:按 `createdAt` **正序**(先建的在前);
- planned:按 `createdAt` **正序**;
- completed:按 `completedAt` **逆序**(最近完成在前);
- 未知状态:排最后(保留现有 rank 兜底)。
- `createdAt`/`completedAt` 缺失:排在同状态末尾;completed 缺 `completedAt` 时用 `createdAt` 作近似完成时间参与逆序(存量组无史行,见 ② 数据边界)。

**范围/非目标**:

- 不改 sprint 页、不改后端列表顺序契约(返回仍按 `createdAt asc`,排序在前端做);
- 不补录存量组的完成史(见 ② 数据边界);
- 不做折叠态记忆、不改树模式层级渲染(0249 已定);
- 不动「全部 sprint」的计数/展开语义。

### 操作流程(状态×动作真值表)

| 侧栏状态 × 动作 | 行为 |
|---|---|
| active×2(created a1<a2)、planned×3、completed×2 | 默认:active a1,a2 → planned 前 3(created asc)→ 凑满 5;completed 不收 |
| active×6 | 全显 6 个 active(created asc),不下探;rest=其他 |
| active×0、planned×1、completed×6 | planned 1 → completed 最近 4(completedAt desc)→ 共 5 |
| active×1、planned×1、completed×0 | 全量 2 个,无折叠行 |
| completed 的 completedAt 有 2 个、其余 null | 有值者按完成时间 desc 在前,null 者按 createdAt desc 随后 |
| 路由 sprint ∉ 默认集合 | 追加末尾(正常字重,selected);「全部」N 不计它 |
| 路由 sprint ∈ 默认集合 | 只出现一次 |
| 点「全部 sprint」展开(平面区) | 全量按同一新排序渲染(active asc → planned asc → completed desc) |
| 组树模式 | 层级与开合不变;叶 sprint 仅按新 picked 集合过滤 |

### 页面示意图(ASCII)

平面区默认(active 1 + planned 2 + completed 2 中取 2):

```
Sprint A            ← active(加粗,createdAt 最早)
 Sprint B (规划中)
 Sprint C (规划中)
 Sprint V34 (已完成)   ← completedAt 最新
 Sprint V33 (已完成)
 ▸ 全部 sprint (12)
```

已完成补位按完成时间逆序;无 completedAt 的存量 sprint 排在之后(createdAt 近似):

```
 Sprint V33 (已完成)
 Sprint V34 (已完成)
 Sprint V32 (已完成)   ← 无史行,按创建时间近似
```

## ② 详细设计(代码级)

### 后端:`listGroups` 批量补 `completedAt`

1. `backend/persistence/.../repository/Repositories.kt`(`GroupStatusHistoryRepository`):
   新增 `findByGroupObjectIdInOrderByCreatedAtAscIdAsc(groupObjectIds: Collection<UUID>): List<GroupStatusHistory>`。
2. `ItemGroupService.listGroups`:
   - `filtered` 中无 completed 组 → 现路径零变化(不额外查询);
   - 有 completed 组 → 一次查这批组的史行并按 `groupObjectId` 分组;对涉及的每个类型取一次 `item_group_status` 的 FINAL 集合;
   - 逐个 `copy(completedAt = GroupLifecycleTimes.completedAt(hist, finalIds)?.toString())`;
   - 其余字段、返回顺序(`createdAt asc`)不变。
   - 测试:`ItemGroupApiTest` 现有详情断言旁补「列表端点 completedAt 与详情一致 / 新建组为 null / completed 组非 null」;单测覆盖无 completed 时零查询(可选)。
   - **数据边界(实锤,2026-12-09 prod)**:YPJ 20 组、18 completed,仅 V33/V34 有 `completedAt`(0175 状态史上线后完成);其余存量组无史行 → 派生为 null。本票不补录。

### 前端排序/选取

3. `web/lib/sprints.ts`:
   - 新增导出 `sortSidebarSprints<T extends { sprintId; status; createdAt?; completedAt? }>(all: T[]): T[]`:
     - rank = active 0 / planned 1 / completed 2 / 其他 9;
     - 同 rank:completed 用 `(completedAt ?? createdAt)` 逆序;其余用 `createdAt` 正序;时间缺失排末尾;相等保持稳定序。
   - `pickSidebarSprints` 改为先 `sortSidebarSprints(all)`,再沿用现规则(active > limit 全显 active,否则 `slice(0, limit)`,路由补位,restCount)。签名与返回形状不变。
4. `web/app/p/[key]/layout.tsx`:
   - 删除本地 `rank`/`sorted`(仅用于展开全量),改用 `sortSidebarSprints(showAll ? allLeaves : ...)`;**注意**:平面区展开态现有 `sorted` 基于 `sprints`(树模式恒为 orphans),保持原数据源不变,只换排序函数。
   - 默认区/树过滤继续只用 `picked`/`pickedIds`。
5. 单测 `web/lib/sprints.test.ts`:
   - 现有 8 例改造:fixture 增 `createdAt`/`completedAt`;断言由「输入顺序」改为新排序;
   - 新增:active/planned 按 createdAt asc(乱序输入);completed 按 completedAt desc;completedAt null 用 createdAt 近似且排后;未知状态垫底;active 超限全显;limit 显式传入。
   - 不新增 e2e(侧栏视觉属手工用例,0249 同口径避免抬 ratio 分母)。

**否决的备选**:

- 前端逐 completed sprint 拉 `GET /groups/{id}` 取 completedAt:N 次请求、展开前就要全拉,否决;
- 用 `endDate`/`createdAt` 替代完成时间排序:不符合票面口径,仅作为 null 兜底;
- 后端直接按新规则排序返回:会改所有列表消费方(dashboard/board)的顺序契约,超出本票范围;
- 给列表端点加 `withLifecycle` 参数:dashboard 每个项目一次调用会白付派生成本或需双路径,字段已存在,直接填值最小。

## ③ 手工测试用例(供用户 build/debug)

落档 `docs/testing/manual-cases/2026-12-09-YPJ-395.md`:

1. 选一个有 1 active + 多个 planned 的项目:侧栏默认 = active(加粗)在前,planned 按创建时间正序补到 5。
2. YPJ 项目(active V35 + planned 甘特图2 + 大量 completed):默认显 V35、甘特图2,再补最近完成的(V33/V34 在前,存量组随后)。
3. 点「全部 sprint」:平面区全量按 active asc → planned asc → completed desc 排列。
4. 打开一个未入选的 completed sprint:该行追加在末尾且高亮,「全部」计数不重复。
5. 组树项目:父组开合不变,叶 sprint 集合随新规则变化,历史叶经「全部」可达。
6. 回归:无 sprint 项目仍显「暂无」占位;新建 planned sprint 进补位或折叠区。

## As-built

- 实现(2026-12-09,分支 `feat/YPJ-395-sidebar-sprint-order`):
  - 后端:`GroupStatusHistoryRepository.findByGroupObjectIdInOrderByCreatedAtAscIdAsc`;`ItemGroupService.listGroups` 对 completed 组批量派生 `completedAt`(无 completed 组零额外查询);`api.http` 生命周期节更新口径并加组列表帧。
  - 前端:`web/lib/sprints.ts` 新增 `sortSidebarSprints`(active/planned createdAt asc,completed completedAt desc,`completedAt` 缺失按 createdAt 近似,未知状态垫底);`pickSidebarSprints` 复用该排序;`layout.tsx` 展开全量同步新排序,删除本地 rank 排序。
  - `SIDEBAR_SPRINT_LIMIT = 5` 保持单点导出常量(用户注:5 未必科学,可调;项目级配置需另票)。
- 测试:后端单测 `listGroupsDerivesCompletedAtForCompletedGroups`;集成 `ItemGroupApiTest` 生命周期用例补「列表 completedAt 与详情一致 + 非 completed 组 null」;前端 `sprints.test.ts` 新增 `sortSidebarSprints` 5 例 + pick 排序 2 例(864 全绿)。
- 验证:backend `gradle build` 绿(首跑因新增分支未覆盖 branches 0.84 < 0.85 红,补单测后转绿);全量 `gradle integrationTest` 绿(9m56s);`bootRun --spring.profiles.active=test --server.port=18082` 启动成功后即停;web `npm test` 864 / `tsc` / `prettier --check` / ratio 14.04 全绿;`node backend/script/api-http-lint.mjs` → 613 requests, all separated。
- 数据实锤(2026-12-09 prod 8080):YPJ 20 组 / 18 completed,列表 completedAt 全 null;详情仅 V33/V34 有完成时刻(0175 后完成),其余存量组无史行。
- 未做:e2e(按 0249 同口径不新增,侧栏视觉走手工用例);存量组完成史不补录。