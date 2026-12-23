# spec 0266 — YPJ-406 甘特行与左列标题错位(旗标带只在右区占位)

> 票:YPJ-406。来源:2026-12-09 用户 dev 实测截图 `.screenshots/ScreenShot_2026-12-09_052218_860.png`(DEMO1107)。

## 影响面清单

| 面       | 回答                                                                    |
| -------- | ----------------------------------------------------------------------- |
| 入口     | 甘特页(`/p/{key}/gantt`),仅影响**纵向行对齐**;有里程碑/发布旗标带时出现 |
| 数据面   | 纯展示;零 API/零 schema/零迁移                                          |
| 视图     | 左列标题行与右区条/底色逐行对齐;无带时布局不变                          |
| 可观测面 | 无                                                                      |
| 反向操作 | 纯前端布局,回退即还原                                                   |

## ① 需求

### 现象(实锤,像素测量)

截图逐列采样(`.screenshots/ScreenShot_2026-12-09_052218_860.png`,1706×460):

- 左列行分隔线 y = 158 / 201 / 245 / 289 / 333 / 377 / 421,恒 **44px** 节奏
- 右区行分隔线 y = 158 / **221** / 265 / 309 / 353 / 397 / 441:首段 **63px**,其后 44px
- 差值 19–20px = 一层旗标带高(`LAYER_H = 20`)。右区行整体被下推,条不再落在自己那一行

### 根因

YPJ-221(spec 0158)的「里程碑/发布旗标带」放在右区**行区流布局**里(`MilestoneLines` 的 band,`height = 层数 × 20`),而左侧 `TitleColumn` 表头占位只复刻 `headerRows.length × 24 + 1`,没有对应带高 → 右区行相对左列下移「层数 × 20」。

无里程碑/发布的项目带不渲染(`markers.length === 0 → null`),两列恰好对齐,故自 2026-11-24(0158)潜伏至今未暴露。

### 范围 / 非目标

- **范围**:左列补同高空白占位;层数计算抽成单一真相源,两侧共用。
- **非目标**:旗标带视觉/分层算法/上限 3 层策略不动;`LAYER_H` 不改;行高 44 不改;不引入测量式对齐。

## ② 详细设计(代码级)

1. `web/app/p/[key]/gantt/components/MilestoneLines.tsx`
   - 抽两个纯函数(内部实现原样搬移,零语义变化):
     - `collectMarkers(ms, rel): Marker[]` —— 原两段 for 循环
     - `placeFlags(markers, xOf): Placed[]` —— 原贪心分层(layerRight/LAYER_MAX/CHAR_W 全不动)
   - 导出 `flagBandHeight(ms, rel, xOf): number` = `markers.length === 0 ? 0 : 独占层数 × LAYER_H`
     (`独占层数` = `max(layer)+1`,与组件内 `layerRight.length` 同口径)
   - `MilestoneLines` 组件改为调 `collectMarkers` + `placeFlags`,band `height` 仍由自身层数算(或直接用 `flagBandHeight`),**DOM 输出不变**

2. `web/app/p/[key]/gantt/page.tsx`
   - 组件体算一次 `const flagBandH = flagBandHeight(msOpts, relOpts, xOf)`(与右区同一函数、同一 `xOf`)
   - 传给 `TitleColumn` 新 prop `bandHeight={flagBandH}`

3. `web/app/p/[key]/gantt/components/TitleColumn.tsx`
   - `headerRows` 占位之后渲染 `bandHeight > 0 && <Box data-testid="gantt-title-band-spacer" sx={{ height: bandHeight }} />`
   - 右区同一位置就是 band,分量一致 → 行区起点重新对齐

### 否决的备选

- **把 band 改成绝对定位覆盖在首行上**:旗标与首行内容叠压,可读性更差;
- **用 `useLayoutEffect` 量右区 band 高度再回填左列**:引入渲染期测量/二次布局,44px 固定行高体系里没必要;
- **左列也渲染一份 band 内容(空标签)**:占位即够,渲染一份空 band 等于复制状态。

## ③ 手工测试用例(用户 build/debug)

1. 打开有里程碑/发布的项目甘特(DEMO1107):左列「编号+标题+预估」逐行与右区条/底色对齐(44px 节奏,首行不再矮/高)。
2. 折叠/展开父行:对齐仍成立。
3. 只有 0 层旗标的项目(无里程碑无发布):布局与现状完全一致(左列无空占位、无多出空白)。
4. 悬停条 → 详情卡;点击条 → 进详情;旗标点击 → 跳里程碑/发布页(行为不变)。

## As-built

2026-12-09 编码完成,按 ② 实现。

- `MilestoneLines.tsx`:marker 收集抽 `collectMarkers`,贪心分层抽 `placeFlags`(算法原样,零语义变化),新增导出 `flagBandHeight`(层数 × 20,无 marker = 0);组件自身改为调同一对函数 + `layersOf`,`layerRight.length` 换 `layerCount`(等值),DOM 输出不变。
- `page.tsx`:`flagBandH = flagBandHeight(msOpts, relOpts, xOf)`,与右区同函数同 `xOf`;传 `bandHeight` 给 `TitleColumn`。
- `TitleColumn.tsx`:表头占位后追加 `bandHeight > 0` 的同高空白占位(`data-testid="gantt-title-band-spacer"`)。
- 测试:ML9 覆盖 0/1/2/3 层(含上限 3 层第 4 个只出线不超高);TC1b 覆盖占位 0 不渲染、>0 出占位(不出像素断言,遵 spec 0223 口径)。
- 验证:`vitest` 全量 869 绿(组件 37 绿)、`tsc --noEmit` 无错、`prettier --check` 绿、`npm run ratio` 14.07 ≥ 8 PASS。
- 未做:未跑 e2e/未做像素级回归(手工验),未改 `LAYER_H`/分层上限。

### As-built 追记(2026-12-24,rebase 到 main 后适配)

分支基于 12-09 代码,合入前 rebase 到 main(8a3268):期间 YPJ-378(spec 0370)已落地「轴外 marker 整条不渲染」。适配两处,语义与 MilestoneLines 保持单一真相源:

- `flagBandHeight` 签名增加第 4 参 `range: [number, number]`,内部走与组件相同的 range 过滤——轴外 marker 不画旗也不占带(否则左列占位高于右区实际带,反向错位);page 传 `[+axis.start, axis.endT]`,与 GanttChart→MilestoneLines 同值。
- 单测编号 ML9 与 main 侧既有用例撞号,新用例改 **ML11**,并补「轴外 marker → 0」断言。

复验(2026-12-24,worktree 重装依赖):`tsc --noEmit` 0 错;`npm test` 1496 用例全绿(覆盖率门禁过);`format:check` 绿;`visual-lint` 绿;ratio 3217/214 = 15.03 ≥ 8 PASS。
