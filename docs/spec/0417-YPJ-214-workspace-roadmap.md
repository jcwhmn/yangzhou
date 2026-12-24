# 0417 —— YPJ-214 多项目 roadmap:工作区级跨项目时间线

> 票:YPJ-214(V43 甘特图2)· 作者:老大 · 2026-12-24
> 依赖:甘特 SRS v4(§9 视口/§10.5 范围过滤)、`GET /api/projects/{key}/gantt`(spec 0140/0153/0413)、`useTimelineScale`(spec 0140)。

## 1. 影响面清单

| 面 | 变更 | 风险/兼容 | 验证 |
|---|---|---|---|
| REST API | **零变更**(复用 `GET /api/projects` + 每项目 `GET /api/projects/{key}/gantt?scope=` ) | 无契约变化 | 既有 `GanttApiTest` 不动 |
| 后端 | **零改动** | 无 | — |
| 前端新页 | `web/app/roadmap/page.tsx` + `utils/laneEnvelope.ts` + 文案 `web/lib/texts.ts` | 新路由,不碰 `/p/{key}/gantt` | vitest + tsc + e2e |
| 前端入口 | `web/components/AppNav.tsx` 加「路线图」导航;工作区首页 `web/app/page.tsx` 标题区加入口链接 | 仅追加链接,不改既有导航项 | e2e 导航可见 |
| 测试 | `laneEnvelope` 单测 + `web/e2e/roadmap.spec.ts` + 手测档 | 新增 e2e 会抬高分母(ratio 门禁) | `npm test` / `npm run ratio` |

## 2. 需求

### 2.1 范围(用户 2026-12-24 拍板)

1. **入口**:工作区级 `/roadmap`,AppNav 与工作区首页 `/` 均可进入;只读页面。
2. **泳道**:每项目一条泳道(项目级汇总条),点击泳道跳 `/p/{key}/gantt`;只列未归档项目(`archived=false`),保持 `/api/projects` 返回顺序。
3. **范围过滤**:复用甘特 §10.5 中无二级选择器的四种范围:`all`(全部,默认)/ `assigned`(指派给我)/ `open`(未完结)/ `blocked`(已阻塞);对全部项目生效,请求时透传 `scope` 给现有 gantt 接口。
4. **接口**:前端对未归档项目并行调用现有 `GET /api/projects/{key}/gantt?scope=...`;**不新增 REST 契约**。
5. **视口**:复用甘特 S2 视口(连续缩放、fit、今日、Ctrl+滚轮缩放);V1 统一 24h 墙钟轴,不按项目工作制折叠。

### 2.2 非目标

- 泳道内展开 item 行 / 树形渲染;点击泳道直接跳到该项目甘特页替代。
- 需要二级选择器的范围(看板/分组/里程碑/发布);跨项目依赖连线;拖拽编辑;导出;里程碑/发布标记;基线/关键路径对照。
- 视口/范围状态持久化(会话态;仅复用 `useTimelineScale` 自带 ppd localStorage 记忆)。
- 按项目工作制折叠周末(单轴多项目工作制不可统一,V1 墙钟轴;需另立票)。

## 3. 数据语义

### 3.1 数据流

```
/api/projects (过滤 archived) ──▶ 项目列表(保持返回序)
   └─ 每项目并行 GET /api/projects/{key}/gantt?scope=<scope> ──▶ rows
        └─ laneEnvelope(rows) ──▶ { start, due } | null
```

- `scope` 缺省 `all`;切换范围触发新一轮加载,响应序号守卫丢弃过期响应。
- 单项目失败:`rows=[]` + 该泳道显示「加载失败」,不影响其他泳道;项目列表失败:页面级「加载失败」。
- 该范围内无命中的项目仍渲染泳道,无条时显示「无排期条目」。

### 3.2 泳道包络 `laneEnvelope(rows)`

纯函数,返回 `{ start: string, due: string } | null`:

- 每行取全部非空日期字段 `[startDate, dueDate, anchorDate, actualStart, actualEnd]` 参与比较。
- 全局 `start` = 全部行全部日期字段中最早者(按 `parseLocal` 时间戳);`due` = 全部行全部日期字段中最晚者。
- 全行无任何日期 → `null`(不画条)。
- 保留胜出字段原字符串形式(渲染走既有 `xOf` / `xEndOf`,date-only due 含当天由 `xEndOf` 处理)。
- 只使用 gantt 接口返回的可见行(已按范围过滤 + 祖先链完整);父行自有日期参与(与 SRS §4.3/§7.2 一致)。

### 3.3 页面结构(ASCII,贴合实况)

```
┌ 顶栏:主页 · 路线图(active) · 我的能力 · 站会 · 回收站 ... ⭐ 收藏 [编号跳转] 🔔 账号 ┐
┌ 工作区路线图 ─────────────────────────────────────────[范围: 全部 ▾] ─────────────┐
│ ┌ 时间轴工具: [−] [+] [Fit] [今日] ──────────────────────────────────────────────┐ │
│ │ 项目(240px)             │ 2026-12 │ W53 │ 01/02/03... │ ← TimelineHeader       │
│ │ ───────────────────────  │──────────────────────────────────────────────────    │
│ │ YPJ  馒头编程    12 项  │      ▓▓▓▓▓▓▓▓▓▓▓▓  (摘要条)                          │
│ │ CHE  扬州演示     3 项  │          ▓▓▓▓▓                                    │
│ │ ···                     │  │今日线│                                             │
│ └─────────────────────────┴──────────────────────────────────────────────────    │
└ 空态:暂无项目 / 无排期条目(泳道仍在,不画条)                                       ┘
```

### 3.4 操作流程(状态×动作真值表)

| 状态 × 动作 | 页面行为 |
|---|---|
| 初次进入 `/roadmap` | 拉 `/api/projects`,过滤 archived → 并行拉各项目 gantt(scope=all) → 渲染泳道与包络条;loading 期间显示「加载中…」 |
| 切换范围下拉(如 all→assigned) | 立即用新 scope 重拉全部项目;旧响应晚到被序号守卫丢弃;泳道集合不变,包络/空态更新 |
| 无日期项目/过滤后无行 | 泳道仍在、标题列有 key/name/项数,时间区显示「无排期条目」,不画条 |
| 点击某泳道(整行/标题) | 跳 `/p/{key}/gantt` |
| 缩放 +/− / Fit / 今日 | 复用 `useTimelineScale`:focus 锚点缩放、Fit=容器宽/数据跨度、今日居中不重置缩放 |
| Ctrl+滚轮 | 以鼠标为锚缩放;普通横向滚动不缩放 |
| 单项目请求失败 | 该泳道显示「加载失败」+ 无条;其余泳道正常 |
| 项目列表为空 | 页面显示「暂无项目」空态 |
| 极窄/极宽屏 | 时间区横向滚动;标题列固定宽 240,不压缩 |

## 4. 分支真值表 / 测试矩阵

### 4.1 单测 `laneEnvelope`(vitest)

| # | 输入 rows | 期望 |
|---|---|---|
| 1 | 两行分别 `09-01~09-10`、`09-11~09-12` | start=`09-01`,due=`09-12` |
| 2 | 空 rows | null |
| 3 | 行只有 start `09-05` | start=due=`09-05` |
| 4 | 行只有 due `09-07` | start=due=`09-07` |
| 5 | 行无显式 start 但有 anchorDate `09-03` | start 取 anchorDate |
| 6 | 行有 actualStart/actualEnd 超出计划区间 | 包络覆盖 actual 范围 |
| 7 | 混合(有日期行 + 无日期行) | 无日期行忽略,不影响包络 |
| 8 | 时间精度(`T08:30`)跨行 min/max | 按时间戳比较 |

### 4.2 e2e `web/e2e/roadmap.spec.ts`

| # | 场景 | 断言 |
|---|---|---|
| R1 | 建 2 个带日期项目 → 进 `/roadmap` | 两项目 key 均可见;各自包络条可见;项数文案正确 |
| R2 | 点第一个泳道 | URL 变为 `/p/<key>/gantt`(回到该项目甘特页) |
| R3 | 某项目仅含 FINAL item → 范围切「未完结」 | 该项目泳道仍在但无包络条(显示无排期条目);切回「全部」条恢复 |
| R4 | 顶栏导航 | AppNav 可见「路线图」链接并可从首页点入 `/roadmap` |

### 4.3 手工测试档

`docs/testing/manual-cases/2026-12-24-YPJ-214.md`(M1–M4:多项目泳道与点击跳转、范围过滤联动、视口缩放/今日/Fit、空态与失败态)。

## 5. 详细设计

### 5.1 文件修改计划

- **新增** `web/app/roadmap/utils/laneEnvelope.ts`:纯函数 + 候选字段枚举;同目录 `laneEnvelope.test.ts`。
- **新增** `web/app/roadmap/page.tsx`:数据加载(projects + 并行 gantt + 序号守卫)、范围选择、视口(`useTimelineScale`)、渲染标题列/刻度/网格/今日线/泳道条/空态。标题/文案从 `t.roadmap` 取。
- **改** `web/lib/texts.ts`:新增 `roadmap` 段(`title/scope/loading/empty/emptyLane/error/fit/today/zoomIn/zoomOut/nav` 等)。
- **改** `web/components/AppNav.tsx`:导航数组加 `{ href: "/roadmap", label: t.roadmap.nav }`。
- **改** `web/app/page.tsx`:标题区加「路线图」入口链接。
- **新增** `web/e2e/roadmap.spec.ts`;`docs/testing/manual-cases/2026-12-24-YPJ-214.md`。

复用说明:

- `useTimelineScale`(从 `app/p/[key]/gantt/hooks/useTimelineScale` 相对 import):传入合成 lane 行(`startDate/dueDate` = 包络,其余字段占位)、`wd=null`、`groupStartOf/borrowAnchorOf/summaryOf` 返回 null、`saveView` noop、`projectKey="roadmap"`;调用方持有 `zoom/center/scrollRef/containerW`。`TimelineHeader`/`GridLines`/`TodayLine` 直接复用。
- 尺寸测量:scrollRef 容器 `ResizeObserver` 取 `clientWidth`(容器变化时 fit 重算)。
- 行高固定 44px,标题列宽 240px(常量),与逐行对齐一致。

否决的备选:

- **后端新增聚合 `/api/roadmap`**:V1 项目数少,复用现有接口零契约变更;后需再评估性能(否决:新增契约/测试面大)。
- **前端按项目复用完整 GanttChart 树**:需在多项目树间做行虚拟化,13h 不够且回归面大(否决:V1 每项目汇总条足够回答跨项目时间线)。

## 6. 开放决策(请人复核)

1. **轴口径**:多项目工作制可能不同,单轴无法混用,统一 24h 墙钟轴;若需按项目折叠周末请另立语义(建议 V1 墙钟)。
2. **里程碑/发布标记**:V1 不上图,只画项目包络条;需要再另票。
3. **zoom/center 持久化**:V1 会话态;不写 `gantt.view`(避免与项目键混淆)。

## 7. 验收标准

- [ ] `/roadmap` 列出全部未归档项目泳道,每条泳道显示范围过滤后的项目包络条;无日期/无命中项目显示无排期条目
- [ ] 点击泳道跳 `/p/{key}/gantt`
- [ ] 范围切换(全部/指派给我/未完结/已阻塞)重算各项目包络;旧响应不覆盖新状态
- [ ] 视口复用甘特 S2:缩放 ±、Fit、今日、Ctrl+滚轮、今日线/刻度/网格显示正常
- [ ] AppNav + 首页入口可达 `/roadmap`
- [ ] `laneEnvelope` 单测全绿;`npm test` / `npx tsc --noEmit` / `format:check` / `visual-lint` / `ratio` 绿;e2e 归 QA
- [x] 零 REST/后端/schema 改动

## 8. As-built(2026-12-24)

- 实现与设计一致:`laneEnvelope` 对每行全部非空日期字段(start/due/anchor/actual)取全局 min/max;泳道行整行可点跳 `/p/{key}/gantt`,标题列同样可点。
- 视口复用 `useTimelineScale`(墙钟轴):zoom/center 会话态,`saveView` noop;hook 自带 ppd 记忆落 `yz-gantt-ppd:roadmap`。
- 新增 8 条 `laneEnvelope` 单测;`npm test` 1568 全绿、`tsc` 0、`prettier --check` 绿、`visual-lint` 6/6 绿。
- `npm run ratio` 在全新 worktree 因无后端单测 XML 报 6.73(分子缺后端,XML 为 0),非本票代码红;需 CI/含后端单测环境复核。
