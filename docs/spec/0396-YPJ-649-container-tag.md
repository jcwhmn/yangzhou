# spec 0396 — YPJ-649 看板/列表:伞票视觉标记(区分真实工作票与父票)

> 用户 2026-12-23 拍板:**方案 B(纯前端,消费既有派生字段),否决 A(持久化 container 列 + 迁移 + 存量回填)**。

## 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | 看板卡片(BoardCard)、表格视图行(ItemsTable title 列);两处数据都来自 `GET /api/projects/{key}/items`,**响应已含 `container`**(spec 0276/YPJ-421 派生) |
| 数据面 | **零 schema、零后端**:不改表、不改 DTO、不加迁移;前端只在 `Item` 类型补可选字段读它 |
| 视图 | 看板卡片首行多一个「伞票」标记;表格标题列同标记;筛选项/排序/统计口径零变化(container 票仍照常出现在看板与表格) |
| 可观测面 | 无(纯表现层) |
| 反向操作 | 子票全删 → 后端派生 `container=false` → 标记自动消失(这正是选 B 的理由:标记随父子关系动态且始终正确);A 方案回填后需另立同步逻辑,反而会漂 |

**A 方案否决理由(备查)**:后端早已派生 `containerIds = itemRepo.findParentObjectIdsIn(...)`(单票与批量两处,ItemService:1809/1854),`ItemDto.container` 在列表响应里就有值。A 要新列 + 回填 + 子票增删时同步,收益为零、漂移风险非零。

## ① 需求

**范围**

1. `web/app/p/[key]/types.ts` 的 `Item` 补 `container?: boolean`(可选,旧响应缺省 undefined —— 同 `blockedBy` 先例)。
2. 看板卡片首行(编号后)渲染「伞票」标记;表格视图标题列同标记。
3. 文案外置 `texts.ts`(`board.containerChip` 标签 + tooltip 说明)。

**非目标**

- 不灰化整张卡片(验收原文「如 chip + 弱化色」按 chip 优先实现:卡片承载 assignee 色条/状态/日期等有效信息,整卡降对比度会伤可读性并触 a11y 对比度风险);如后续要更弱的视觉,另立票调 tokens。
- 不改父票在库中的任何标记语义(container 仍是**派生**概念,不落库)。
- 不影响「建票 `--container` 免填预估」逻辑(spec 0276 原样)。

## ② 详细设计

| 文件 | 改动 |
|---|---|
| `web/app/p/[key]/types.ts` | `Item` 加 `container?: boolean; // spec 0396(YPJ-649):后端派生,有未删子票的父票` |
| `web/app/p/[key]/components/BoardCard.tsx` | 首行 chips 区(`ItemCodeTrail` 之后)加：`it.container && <ContainerTag />`。用既有 `Tag` 同款 `variant="caption"` + `Tooltip` 渲染（**不引 Chip 组件**,避免撑高卡片破 spec 0307「三行固定」密度）；颜色用 `text.secondary` + 细描边感（`border: 1px solid divider`），与降级带标签同字号 |
| `web/app/p/[key]/table/components/ItemsTable.tsx` | title 列的 `Typography` 后同行加同一标记（`Stack direction="row"`），不影响列宽自适应 |
| `web/lib/texts.ts` | `board.containerChip: "伞票"`、`board.containerHint: "父票容器:下表有子票,自身不承担工作"` |

抽一个极小共享组件 `web/components/ContainerTag.tsx`(两处复用,避免复制样式;props 只有 `testId?`),不复用降级带 `Tag`(它是 BoardCard 内私有且语义不同)。

**为什么不用 Chip 组件**:`Chip` 最小高度 24px,会把卡片首行撑高,破坏 spec 0307 已定稿的三行固定密度;表格里也会抖动行高。

## ③ 测试(规矩见 frontend-testing skill)

- `web/components/ContainerTag.test.tsx`(新):渲染文案与 tooltip。
- `web/app/p/[key]/components/BoardCard.test.tsx`:①`container: true` → 卡片内出现「伞票」(testid `card-container-tag`)；②`container` 缺省/false → 不出现。沿用既有 `makeItem` 工厂覆盖字段。
- `web/app/p/[key]/table/components/ItemsTable.test.tsx`:①container 行出现标记；②普通行不出现。
- e2e 1 条(`web/e2e/board-container-tag.spec.ts`):API 建父票 + 子票 → 看板卡片出现「伞票」;无子票的票不出现。断言用 testid,不依赖文案。
- 跑 `npm test` / `tsc --noEmit` / `format:check` / `node --test scripts/visual-lint.test.mjs`。

## ④ 手工测试用例(QA / manual test)

1. 看板：找一张有子票的父票(如 YPJ-628/629 打钩前的状态)→ 卡片首行编号后出现「伞票」，悬停 tooltip 显示说明；无子票的票不显示。
2. 表格视图:同一批票，title 列出现/不出现同上。
3. 删掉某父票的最后一个子票 → 刷新后该票的「伞票」标记消失(派生随动)。

## ⑤ As-built(QA 第 1 轮打回后修,2026-12-24)

QA 记录 `2026-12-22T17-02-34-YPJ-649`:e2e 13 过 / 1 挂,失败项 `container-tag.spec.ts`「父票卡片标记 toHaveCount(1) 实得 0」。取证:失败快照里看板五列全 0——**票根本不在看板上**,不是标记没渲染。

- 根因(测试侧,产品无缺陷):API 建的票默认落 **Backlog**;spec 0099 方案 A 下根页看板只显示「不在 Backlog」的票(`项目未配置组——以下显示不在 Backlog 中的 item`)。用例漏了「拉入看板」。
- 修法:两票建好后各 `PUT /api/items/{id}/board-membership {onBoard:true}` 再进根页断言。
- 修法 2(用例环境):有组项目「拉入看板」需 active/planned sprint(否则 409);改用 `test.use({ s0: true })` —— 真 S0 项目拉入 = 置 `onBoard` 标记(0099 方案 A),两条断言不变。

**⚠️ 契约变更(实现阶段漏项,本次补上)**:`ItemCardDto`(spec 0359 §6-A 的 23 字段卡片白名单)此前**不含 `container`**,而看板卡片走的正是 `/api/projects/{key}/board` → 该字段到了前端恒为 undefined,「伞票」标记在**看板上永远不出现**(表格走 `/items` 全量 DTO,一直正常)。

- 补:`ItemCardDto` 增 `container`,白名单 23 → **24** 字段;`BoardReadPathApiTest`「字段集」用例的期望集同步 +1(该用例即是这笔契约变更的锁)。
- 影响面:`/api/projects/{key}/board` 响应每张卡片多一个布尔字段,前端 `types.ts` 早已声明可选;无破坏性,属响应增量。
- 顺带:设计里写的 e2e 文件名 `board-container-tag.spec.ts` 与实物 `container-tag.spec.ts` 不一致,以实物为准。
