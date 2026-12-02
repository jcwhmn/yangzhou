# Spec 0218 — YPJ-356 前端单测:甘特数据球 + 视口交互 hook

> 票:YPJ-356(task,0.5d,V33,父 YPJ-350 / 祖父 YPJ-318)。来源:spec 0205 §测试策略;承接 0217。
> 拆分来由:YPJ-350 实测 713 行 / ~85 例,超一个会话 → 降级为伞票,拆 YPJ-356(本票)+ YPJ-357(`useTimelineScale`)。
> **零生产代码改动**。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

| 模块 | 行数 | 导出 | 覆盖 |
|---|---|---|---|
| `gantt/hooks/useGanttData.ts` | 136 | `useGanttData(key, scope, scopeIds)` → `{rows, wd, pullDefault, groupOpts, msOpts, relOpts, groupStartOf, tiers}` | 零 |
| `gantt/hooks/useGanttInteraction.ts` | 131 | `useGanttInteraction(opts)` → `{containerW, titleW, splitting, onSplitMouseDown, persistTitleW, saveView}` | 零 |

两个 hook 决定「甘特图画哪些行、缺省预估填多少、切范围时旧响应会不会覆盖新状态」与「标题列拖到多宽、滚动位置存不存得住」。错了不报错,只表现成「切了范围还是旧数据」「标题列每次打开都变宽」「保存的视口丢了」。

### 目标

1. 补 **30–38 例**,覆盖上面两份契约的全部分支(见 §② 矩阵)。
2. 两文件进 `coverage.include`;行覆盖 ≥95%(目标 100%)。
3. `npm test` / `tsc --noEmit` / `npm run format:check` 绿。

### 非目标(逐条理由)

- **不动生产代码**:两 hook 无高价值可抽纯逻辑(`clampTitleW` 依赖 `containerW` state、`groupStartOf` 依赖 `rowById` memo),抽取改变生产结构而收益仅测试便利 → 不抽。
- **不测 `activeTierMap`/`hmToMin`**:已由 0215 覆盖,本票只作输入/期望值引用。
- **不测存储跨页/跨会话恢复的端到端行为**:只断言「写进 localStorage/sessionStorage 的值」,真实刷新恢复归 e2e。
- **不测 MUI 渲染/拖拽手感/样式**:`gantt` 组件归 YPJ-353。

## ② 详细设计

### 票面与实码差异(小,无需人拍板)

| 票面 | 实码 |
|---|---|
| `useGanttData.ts` 137 行 | 136 行(差 1 行) |
| 票面提「ResizeObserver/rAF 打桩」 | 两 hook 均**不用** `ResizeObserver`/`rAF`:测宽走 `el.clientWidth` + `window resize`(`useTimelineScale` 里也无 rAF)。打桩需求落到「`clientWidth` 用 `defineProperty` 造值」 |

### 改动文件

| 文件 | 动作 |
|---|---|
| `web/app/p/[key]/gantt/hooks/useGanttData.test.ts` | 新增(约 19 例) |
| `web/app/p/[key]/gantt/hooks/useGanttInteraction.test.ts` | 新增(约 17 例) |
| `web/vitest.config.mts` | `coverage.include` +2 项 |

夹具沿用 0215 的 `gantt/fixtures.ts`(`ganttRow(p)`);不新建夹具文件。`api` 按 URL 分发 mock(0213 范式)。

### 用例矩阵

**A. `useGanttData`(数据球)**

| # | 断言点 |
|---|---|
| A1 | `scope="board"`、ids 空 → 甘特 URL **无查询串**;`/api/projects/YPJ` 同步拉 |
| A2 | 成功落位:`rows` = 响应 rows、`pullDefault`、`wd`、`tiers` 一次到位;`rows` 初值 `null` |
| A3 | `scope="group"` + 空 ids → `rows=[]` 且**不发**甘特请求(早退) |
| A4 | `scope="milestone"` + 2 ids → 早退(非单选);`scope="release"` + 1 id → 正常发 |
| A5 | 查询串:`scope="group"` + `["a","b"]` → `?scope=group&scopeIds=a%2Cb`(URLSearchParams 逗号编码) |
| A6 | `scope="board"` + 2 ids → 只有 `scopeIds`、**无** `scope` 参数 |
| A7 | `pullDefault` 三级:项目 `defaultEstimate*` 优先;为 null → 刻度 `m` 档值/单位;`m` 缺 → `5` / `"day"`;`defaultStartOffsetMinutes` null → `0` |
| A8 | `wd` = `[hmToMin(start), hmToMin(end), workMode==="work"]`(`09:00/18:00/work` → `[540,1080,true]`;`workMode` 其他值 → `false`) |
| A9 | `tiers`:只取 `statusType==="ACTIVE"`,映射按 position 升序、`count` = ACTIVE 数;无 ACTIVE → `count 0` |
| A10 | 甘特请求失败 → 静默兜底 `rows=[]`(不抛、不渲染错误) |
| A11 | **序号守卫**:older 请求（先发)晚于 newer 返回 → 丢弃;`rows` 取 newer |
| A12 | 二级选项三请求各落位(`groups`/`milestones`/`releases`);其中一个失败 → 其余照常落位、失败静默 |
| A13 | `groupStartOf`:父有 `startDate` → 父值;父无 → 上溯祖父;全链无 → `null` |
| A14 | `groupStartOf`:父不在 rows(链断)→ `null`;本行无 `parentItemId` → `null` |
| A15 | `scope/scopeIds` 变化 → 甘特重拉(依赖数组生效);选项三请求**不**重拉(只依赖 key) |

**B. `useGanttInteraction`(视口交互)**

| # | 断言点 |
|---|---|
| B1 | `titleW` 初值:localStorage 无值 → `280`;`"300"` → 300;`"100"`(低于 `TITLE_W_MIN`)→ 280;`"abc"`(NaN)→ 280 |
| B2 | `typeof window === "undefined"` → `TITLE_W_DEFAULT`(SSR 兜底) |
| B3 | `persistTitleW(300)` → 夹取后写入 state + `localStorage`(`TITLE_W_LS`) |
| B4 | 夹取上下界:`50` → `120`;`containerW=800` 时 `500` → `400`(`containerW/2`);`containerW=0`(未测宽)→ 上界退化为 `120` |
| B5 | 测宽 effect:`scrollRef.current.clientWidth` → `containerW`;`window resize` 后重测 |
| B6 | `scrollRef.current === null` → 不抛、`containerW` 保持 0 |
| B7 | 拖拽:`mousedown` → `splitting=true` + 注册 `mousemove`/`mouseup`;`mousemove` 位移 → `titleW` 跟随;`mouseup` → `splitting=false` + 落盘 + 移除监听(此后 `mousemove` 不再改 `titleW`) |
| B8 | 拖拽夹界:越过下限 → 真值 `>= TITLE_W_MIN`;越过 `containerW/2` → 真值 `<= containerW/2` |
| B9 | `saveView` → `sessionStorage["gantt.view"]` = `{zoom, center, scroll: scrollLeft, scope, scopeIds}` |
| B10 | `saveView` 在挂载时被调一次;`scrollRef.current === null` 时不写 sessionStorage、不抛 |
| B11 | 存档恢复:`savedView.scroll` → 挂载后 `el.scrollLeft`;`rows` 变化后**不**再次拍回(restoredRef 只一次) |
| B12 | 滚动 → `scroll` 监听写 sessionStorage;卸载/依赖变化移除监听 |

### 手工测试用例(供用户 build/debug 阶段执行)

无 UI/行为变更,免真值表(development.md 例外条款)。

1. `cd web && npm test` → 新增两文件全绿,总例数在 400 基础上增加 30–38。
2. 单跑:`npx vitest run "app/p/[key]/gantt/hooks/useGantt"`(命中两文件)。
3. `npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
4. 反向探针:改错三条断言(序号守卫方向、`pullDefault` 三级优先级、`titleW` 夹取上界)→ 对应红;还原即绿。

## 验收标准(票面)

- [ ] 30–38 例全绿(renderHook + 假定时器);`tsc`/`format` 绿;进入 coverage include
- [ ] 反向探针绿点
- [ ] 零生产代码改动

## As-built

(完工时补)