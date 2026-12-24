# 0413 — YPJ-227 甘特范围扩展:指派给我 / 未完结 / 已阻塞(blocked 子图)

> 状态:设计稿 + 实现同步(语义判读 D1–D4 待用户复核)。关联:YPJ-227(父 YPJ-217);基础 spec 0141(范围过滤)。
> 语义含糊判例:三条新范围无既有实现可依,取「复用现有谓词、最简加法」读法并在 §一 写清断言,**请人复核**。

## ⚠ 契约变更显要标注

`GET /api/projects/{key}/gantt` 的 `scope` 枚举**加法**(新增 `assigned` / `open` / `blocked`);旧值 `board/group/milestone/release/all` 语义零变化。未知 scope 的 400 文案更新为新列表。**零 schema / 零写路径 / 零 DTO 字段变更**。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 甘特页范围下拉(新增 3 项,无二级选择器);`GET /api/projects/{key}/gantt?scope=assigned\|open\|blocked`;api.http |
| 数据面 | 纯读:只读 `item.assignee_object_id` / item 状态(`status_object_id`→statusType) / `item_dependency`;无写、无迁移、无存量数据变更 |
| 视图 | **仅甘特**:行集合过滤(keep 仍 = 命中 ∪ 祖先链);看板 / 列表 / sprint / backlog / 详情 / 搜索 / 通知零变化 |
| 可观测面 | 无新活动日志 / 组时间线 / 通知 / 指标事件(纯读查询) |
| 反向操作 | 无持久化状态;撤销=切回其它 scope。改派 / 迁状态 / 删依赖后每次请求实时重算,无缓存不一致 |

## 一、需求

沿用 spec 0141 范围语义(命中集 + 祖先链,后代不跟随,树序 / 行字段 / 包络 / 排序 / 轴 / 依赖箭头全不变)。新增三种无 `scopeIds` 的 scope:

| scope | 下拉标签 | 集合定义 | 断言 |
|---|---|---|---|
| `assigned` | 指派给我 | `item.assigneeObjectId == 当前登录成员 objectId` | 含已完成(FINAL)票;他人/无主票不在;命中项的祖先链补齐 |
| `open` | 未完结 | `statusById[item.statusObjectId]?.statusType != FINAL` | **全项目**非终态票(不看板组籍);FINAL 票排除;`status` 缺失按未完结 |
| `blocked` | 已阻塞 | 命中 = 现有 blocked 判定(`blockedSnapshot.blockedIds`:存在未终态前置);再沿 `dependsOn` 传递上溯全部前置 → 依赖子图 | 含已终态上游前置(子图完整);无 blocked 票 → 空 rows;祖先链仍补齐 |

### 语义取舍(待用户复核)

- **D1 「未完结」「已阻塞」不叠加看板范围**:以全项目为集合源,与 `all` 同源口径;想看板请选 `board`。
- **D2 blocked 子图 = 被阻塞票 + 其上溯全依赖闭包(含已终态前置)**:为保依赖箭头/子图完整性,不做终态过滤。
- **D3 「指派给我」不排除 FINAL**:直读 assignee;已完成票由既有「已完成」折叠组处理。
- **D4 blocked 的 blocked 谓词直接复用 `DependencyService.blockedSnapshot`**,不另写第二份判定;软删前置已被既有谓词跳过。

### 非目标

- 不改范围下拉的 group/milestone/release 二级选择器;
- 不做组合过滤(如「指派给我 ∩ 未完结」)、不做新端点、不改树形/包络/轴/依赖箭头算法;
- 不改已完成折叠组与排序规则。

## 二、详细设计(代码级)

### backend

1. `ProjectService.gantt()`:把 `statusById` 与 `depRows = itemDependencies.findByItemObjectIdIn(all ids)` 提到 `resolveScope` 之前;`resolveScope` 增参(`statusById`, `depRows`),返回命中 UUID 集。`dependencyService.snapshot(...)` 继续复用 `depRows`;`dependencies` 改为直接过滤同一份 `depRows`(两端都在 `matched`),去掉原二次查询(等价)。
2. `resolveScope` 增三分支:
   - `assigned` → `all.filter { it.assigneeObjectId == members.current().objectId }.mapNotNull { it.objectId }.toSet()`;
   - `open` → `all.filter { statusById[it.statusObjectId]?.statusType != StatusType.FINAL }.mapNotNull { it.objectId }.toSet()`;
   - `blocked` → `blockedIds = dependencyService.blockedSnapshot(project.key, all, statusById, depRows).blockedIds`;以 `itemObjectId -> dependsOnItemObjectId` 邻接表从 `blockedIds` BFS 上溯(只走两端仍在 `all` 的边),返回起点 ∪ 可达前置。
   - 未知 scope 400 文案:`scope 只能是 board/group/milestone/release/assigned/open/blocked/all`。
3. 否决备选:在 `dependencyService` 新加 `blockedSubgraphIds()` 方法——多一层转发且仍要传 items/statuses,不如在 `resolveScope` 就地组合现有纯函数/谓词。
4. `GanttApiTest` 增一例(自建项目 `EXT`):A 无主(To Do)、M 指派给我;D 指派给我且迁 Done;B 依赖 A、C 依赖 B(阻塞链)。
   - `scope=assigned` → 只剩 M、D(+祖先);`scope=open` → A/M/B/C(+祖先),D 不在;`scope=blocked` → A/B/C(上溯闭包含 A)+祖先,D/M 不在;未知 scope 400 不变。
5. `backend/script/api.http` 末尾新增自含段 `YPJ-227(spec 0413)`:自建项目 `S227{{run}}` + 同型数据,断言三种 scope 的 rows 标题集合。

### web

6. `web/app/p/[key]/gantt/page.tsx` 范围 `Select` 增 3 个 `MenuItem`:`assigned`=指派给我、`open`=未完结、`blocked`=已阻塞(当前顺序:看板/分组/里程碑/发布/指派给我/未完结/已阻塞/全部);`changeScope` 既有逻辑(清 scopeIds + 落盘 `gantt.view.scope`)直接复用。
7. `useGanttData`:零改动——`scope !== "board"` 即写 `scope` 查询参;「未选完不发请求」守卫仅针对 group/milestone/release,新 scope 无 scopeIds 照常请求。
8. 操作流程(状态×动作真值表):

| 当前范围 | 动作 | 下一状态 | 请求 | 备注 |
|---|---|---|---|---|
| 任意 | 下拉选「指派给我」 | scope=assigned, scopeIds=[] | `?scope=assigned` | 无二级选择器 |
| 任意 | 下拉选「未完结」 | scope=open, scopeIds=[] | `?scope=open` | 无二级选择器 |
| 任意 | 下拉选「已阻塞」 | scope=blocked, scopeIds=[] | `?scope=blocked` | 无二级选择器 |
| assigned/open/blocked | 刷新或切页返回 | 同左(sessionStorage 恢复) | 同左 | 旧值缺省仍 board |
| 任意新范围 | 切回「看板」 | scope=board | 无 scope 参数 | 既有行为 |

页面示意(工具栏局部,新选项在下拉内):

```
┌ 项目名 · 甘特 ────────────────────────────── [范围 ▾ 指派给我] [−][+][fit][今日][◀][▶] ┐
│  范围下拉展开:                             │ 左:行标题列 │ 右:时间轴条区          │
│   ✓ 看板                                   │ 父汇总条    │ ████                    │
│     分组 / 里程碑 / 发布                   │ 子条        │      ███                │
│     指派给我                              │ 未排期(N)   │ (折叠)                  │
│     未完结                                │ 已完成(N)   │ (默认展开)              │
│     已阻塞                                │             │                         │
│     全部                                  │             │                         │
└──────────────────────────────────────────────────────────────────────────────────┘
```

9. `web/e2e/gantt.spec.ts` 增一例(范围扩展):近期日期可见数据——M 指派给我、O 无主、D 指派给我且 Done、C 依赖 M(M 未终态→blocked);依次 pickScope「指派给我」「未完结」「已阻塞」断言可见/隐藏与阻塞上溯可见。

### SRS

10. `docs/requirement/甘特图 SRS.md` §10.5 增补 3 种范围定义与取舍 D1–D4。

## 三、手工测试用例

见 `docs/testing/manual-cases/2026-12-24-YPJ-227.md`(C1–C4),条目进票面验证清单。

## 四、As-built

- **backend**:`ProjectService.gantt` 预取 `statusById` + `depRows` 再进 `resolveScope`;`resolveScope` 落地 `assigned`/`open`/`blocked`(blocked 启动集复用 `dependencyService.blockedSnapshot`,邻接表只走两端在 `all` 的边并 BFS 上溯,闭包去重);`dependencies` 直接复用同一份 `depRows`(去掉二次查询,语义等价)。`GanttApiTest` 新增 1 例(`EXT`:assigned/open/blocked/all 行集 + blocked 两条边,10 例全绿);`ProjectServiceUnitTest.Gantt` 新增 1 例(三范围分支 + 菱形闭包/脏前置过滤);`api.http` 末尾新增自含段 `S227{{run}}`。
- **web**:`gantt/page.tsx` 下拉加三项(指派给我/未完结/已阻塞),`changeScope`/`gantt.view` 持久化沿用零改动;`useGanttData` 零改动;`useGanttData.test.ts` 新增 1 例(三新 scope 无 ids 不早退直发请求);`gantt.spec.ts` 新增 1 例(三范围可见/隐藏/上溯)。
- **SRS**:§10.5 增补三种范围定义与集合源口径。
- **验证**:backend `./gradlew build` 绿(`:api:jacocoTestCoverageVerification` 恢复通过)+ `:api:integrationTest` GanttApiTest/ExcelExportApiTest/LifecycleTimeApiTest 绿;web `pnpm test` 1520 绿、`tsc --noEmit` 0、`visual-lint.test.mjs` 6/6、`manual-cases.test.mjs` 8/8。e2e / api.http 归 QA Runner,未本地跑。
- **待用户复核**:D1–D4 语义取舍(见 §一);如复核要改,只需动 `resolveScope` 三支与前端标签,无数据面影响。
