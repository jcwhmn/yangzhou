# Spec 0341 — YPJ-488 item 详情活动日志加刷新按钮

> item:YPJ-488 · V40 性能 · 通知 · Log · 分支 `feat/YPJ-488-activity-refresh` · 2026-12-18
> 来源:2026-12-15 用户「活动日志那里能不能加一个刷新按钮」
> 号:0341(脚本返回值 0339 不可信——0339/0340 在别票分支,本 checkout 看不见)

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
|---|---|
| 入口 | item 详情页「活动」页签。零新增/删除端点,零契约改动 |
| 数据面 | 零 migration、零写入。刷新复用页面既有 `load()`(全页 re-fetch,活动列表随之更新) |
| 视图 | 活动页签标题行右侧多一个刷新 IconButton(与看板头 `BoardHeader` 同范式)。**行为变化一处**:活动为空时页签不再空白,改为渲染「暂无活动」空态 + 可用刷新按钮(票面明写「空时仍可用」) |
| 可观测面 | 无新增日志/指标 |
| 反向操作 | 纯前端,revert 即回退 |

## 1. 需求

1. 活动页签标题「活动日志」右侧加刷新 IconButton(图标 `Refresh`、`aria-label` 取 i18n `t.board.refresh`「刷新」,复用既有范式)。
2. 点击 → 调 `page.tsx` 的 `load()`(整页 re-fetch);活动列表就地更新,并回第一页(既有 `useEffect([activity])` 已负责重置分页)。
3. 刷新中按钮禁用(用页面既有 `saving` 之外的局部态?见 §2)。
4. 失败走页面既有 `setError` 通道(不新造提示)。
5. 活动列表为空时按钮仍可用,点后仍显示空态、不报错。

## 2. 设计

- `ActivityTab` 加两个 prop:`onRefresh: () => void`、`refreshing?: boolean`。
  标题行改 `<Stack direction="row" alignItems="center">` + `Typography variant="h6"` + `IconButton`(用 `justifyContent: space-between` 或 Typography `flex: 1`,与 `BoardHeader` 一致取后者)。
- 空态:`activity.length === 0` 时标题下渲染 `Typography variant="caption" color="text.secondary"`「暂无活动」。
- **渲染条件改动**:`page.tsx` 由 `tab === 1 && activity.length > 0 && <ActivityTab/>` 改为 `tab === 1 && <ActivityTab/>`(否则空态无从展示)。
- 局部刷新态:`page.tsx` 已有 `load()` 与 `setError`;为「刷新中禁用」新增一个 `refreshing` 布尔即可(不把全页 `saving` 传给活动页签——`saving` 语义是「保存回填期锁字段」,混用会让活动刷新锁住基础字段编辑)。

  ⚠️ 更省的替代:不给 `refreshing`,刷新按钮不做禁用(点击幂等,`load()` 有并发保护?)。**否**——`load()` 无请求序号保护(与看板不同),连点会并发写同一批 state,票面明确要求「刷新中禁用按钮」,故加 `refreshing`。

- 文案:「活动日志」标题与「暂无活动」为既存中文硬写在组件内(未外置)——本票**不**顺手外置(存量风格,外置属独立清理票);新增的按钮 aria-label 走既有 `t.board.refresh`,不新增 key。

## 3. 设计落点

| # | 位置 | 改动 |
|---|---|---|
| 1 | `i/[itemId]/components/ActivityTab.tsx` | 标题行 + 刷新按钮 + 空态;新 prop `onRefresh`/`refreshing` |
| 2 | `i/[itemId]/page.tsx` | 传 `onRefresh={() => void reloadActivity()}` 与 `refreshing`;渲染条件去掉 `activity.length > 0` |

## 4. 验证

- 单测(`ActivityTab.test.tsx`,新增):点击刷新调 `onRefresh` 一次;`refreshing` 时按钮 disabled;空 activity 渲染「暂无活动」且按钮仍可点。
- e2e(归 QA):`web/e2e/item-activity.spec.ts`(本次新建)——旁路 PATCH 改标题 → 点页头刷新 → 新活动出现。
- manual test:开一张票 → CLI 改状态 → 点刷新,新活动出现在列表顶部(无 F5);空活动票点刷新仍显示空态不报错。

## 5. 不做什么

- 不做局部活动端点(`GET /items/{id}/activity` 单独拉)——页面 `load()` 已一并拉,单点刷新整页数据代价可接受且与「保存后 re-fetch」一致。
- 不顺手把中文硬写外置到 `texts.ts`。
- 不加自动刷新/轮询。
## 6. As-built(2026-12-18 编码完成)

与 §2 设计一致,两处如实记录:

1. **未加 Tooltip**:初版给 IconButton 套 `Tooltip title={t.board.refresh}` + `<span>` 包装,结果 DOM 出现两个 `aria-label="刷新"`(`Tooltip` 的 title 会设到包装节点上),`getByLabelText("刷新")` 命中歧义。按 `BoardHeader` 既有范式去掉 Tooltip,只用 `aria-label`(屏幕阅读器与测试都有名称)。
2. **两处既有测试文件补 `onRefresh`**:`ActivityTab.test.tsx` 与 `DetailSmall.test.tsx` 的既有用例渲染 `ActivityTab` 时必须显式传新 prop(必填),用 `() => {}` 占位;断言语义未动。

新增用例 3 条(AR1 点击调一次 / AR2 refreshing 禁用且不触发 / AR3 空态仍可点)。

**取证**:`npm test` 101 文件 / **1169 用例全绿**;`npx tsc --noEmit` 0 错;`npm run format:check` 绿;`node --test scripts/visual-lint.test.mjs` 6/6 绿;`npm run ratio` 2768/177 = 15.64 ≥ 8:PASS。

**未做**:活动空态的「暂无活动」与标题仍为中文硬写(存量风格,外置属独立清理票,见 §5)。

## 7. 修订(2026-12-19,用户手测反馈)

初版把刷新按钮放在「活动日志」标题行 —— 用户手测**看不到**:详情页默认页签是「评论」,按钮只在活动页签内。用户原话「我们需要在 item detail 页面增加一个刷新按钮」。

**改为:按钮下沉到页头 `ItemHeader` 右侧(`ml:auto`),与页签无关、常驻可见。** `ActivityTab` 回到无刷新按钮形态(保留「暂无活动」空态,那仍满足票面「空列表时不报错」);`page.tsx` 把 `onRefresh`/`refreshing` 传给 `ItemHeader`。

用例随之迁移:`AR1/AR2`(点击调一次 / refreshing 禁用)改测 `ItemHeader`,`AR3`(空活动显示空态)留 `ActivityTab`。原 §3 落点表第 1–2 行的按钮位置以本节为准。
