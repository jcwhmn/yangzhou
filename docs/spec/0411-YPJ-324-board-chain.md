# spec 0411 — YPJ-324 甘特「按看板顺序串联」开关(虚拟依赖链,仅绘制)

> 状态:**草案待用户过目 + 拍板 D1–D5**(品味型两可设计,不代选)。

## 1. 目的与范围

看板页里人用上下移调 item 执行顺序;转甘特时希望"第 n+1 个接着第 n 个画"。本票加一个视图开关:开启后按**看板序**生成一条**仅绘制用的虚拟依赖链**,不写任何数据(不建 item 依赖边),关掉即恢复。

**做**:开关 UI + 持久化;看板序排序;虚拟锚计算;把虚拟锚注入甘特行的派生 anchorDate(一处派生,下游全生效);甘特 SRS 增补条目;单测 + e2e。
**不做**:写依赖边/改 item_relation;拖拽联动(YPJ-212 FS 自动重排);关键路径/基线(另票);看板页改动;后端排序逻辑改动(只加两个字段)。

**为什么不能直接写依赖边**:看板序是**执行优先级**,不是依赖。直译成 dependsOn 会让每次调序意外改排期,并污染依赖图(关键路径、blocked 判定全被牵连)。故虚拟链只在渲染层存在。

## 2. 术语

- **看板序(Board Order)**:看板可见行的显示序 = (列序 `status.position` 升序, 列内 `board_item_order.position` 升序, 未排过的沉底按 `number`)。现有看板 `/board` 口径即此(ItemService.boardOrdered)。
- **计划结束(Plan End)**:一行的计划层时间终点 = `dueDate`(有)→ 否则 `startDate + Estimate 铺算`(工作制,复用 `dueFromJs`)→ 否则 `startDate` → 否则 null。
- **虚拟锚(Virtual Anchor)**:链上前一行的计划结束,作为当前行的 `anchorDate`(仅绘制)。

## 3. 看板序真值表(纯函数 `boardChainOrder(rows)`)

| 情形 | 排序键 |
|---|---|
| 有 statusPosition 有 boardOrder | (statusPosition, boardOrder) |
| 有 statusPosition 无 boardOrder(未排过) | (statusPosition, ∞, number) —— 列内沉底 |
| statusPosition 缺失(容错) | 视为 0 |

**跨列**:同一状态列内的票排在一起,列间按状态位置(与看板从左到右读序一致)。`boardOrder` 是列内稀疏值,跨列不可比 → 必须带列序复合。

## 4. 虚拟链算法(纯函数 `virtualAnchors(rows)`)

```
prevEnd = null
for row in boardChainOrder(rows):
  if prevEnd != null: anchors[row.itemId] = prevEnd
  end = planEndOf(row)                       # due ?? start+estimate ?? start
  if end != null: prevEnd = end              # 无结束的行不推进链(D3)
```

- 链是**线性**的:只看上一行,不做传递闭包(与 FS 锚"多前置取最晚"不同,这里天然单前置)。
- 计算在工作制窗口下铺算(dueFromJs + 项目 wd),与条长同口径。

## 5. 注入点(单点派生,不改老逻辑)

`page.tsx` 里 rows 出来之后、进 `useEnvelope` 之前:

```ts
const rowsShown = chainOn
  ? (rows ?? []).map((r) => ({ ...r, anchorDate: virtualAnchors(rows)[r.itemId] ?? r.anchorDate }))
  : rows;
```

下游(unscheduled/scheduled 判定、条落位、汇总条、fit 轴)全部沿用既有 `anchorDate` 语义,**零改动**。渲染规则本身不变:`锚 = startDate ?? 依赖锚`(SRS §6.2),所以显式 start 永远压过虚拟锚——这正是想要的(有明确开工日的票不该被顺序拽走)。

## 6. 后端契约变更(加法,向后兼容)

`GanttRowDto` 增两个可空字段:

| 字段 | 类型 | 来源 |
|---|---|---|
| `statusPosition` | Int | `status.position`(列序) |
| `boardOrder` | Int? | `board_item_order.position`(列内序;null = 未排过) |

一次批量查询 `boardOrders.findByItemObjectIdIn(...)`,与既有 batch 同模式。**无写路径、无新端点**。api.http 的 gantt 段追加示例响应(改契约必同步手测脚本)。

> ⚠️ 这是**对外 REST 契约的字面变化**(只加可选字段)。若倾向零后端改动,备选方案:前端 `/api/projects/{key}/board` 再拉一次自己拼 — 但会多一次请求且要维护两套口径,**不推荐**。

## 7. UI

- 甘特工具栏、范围选择器右侧:一个 `Switch`(label「按看板顺序串联」),`data-testid="gantt-board-chain"`。
- 持久化:随 `gantt.view` sessionStorage(新增 `chain: boolean`),与 scope/zoom 同生命周期。
- 开启态视觉:开关开 → 无额外图例(虚拟链没有连线,只有落位变化)。**不做虚拟连线绘制**(票面只要求"串联"即顺序接手,画箭头是 YPJ-260 依赖连线的事)。

## 8. 测试矩阵

| # | 层 | 动作 → 断言 |
|---|---|---|
| TC1 | 单测 | boardChainOrder:跨列按 statusPosition、列内按 boardOrder、未排过沉底按 number |
| TC2 | 单测 | planEndOf:due 优先 / 无 due 用 start+estimate 铺算 / 全无 null |
| TC3 | 单测 | virtualAnchors:链线性推进;无结束的行锚沿用上一个(不推进) |
| TC4 | 单测 | 注入后:显式 start 仍压过虚拟锚(SRS §6.2 未被破坏) |
| E1 | e2e | 开启开关 → 第二张无日期票出现在主面板且落在第一张末尾;关掉 → 回未排期组 |
| E2 | e2e | 开关状态刷新后保持(sessionStorage) |
| E3 | e2e | 全程无 PATCH/无依赖边写入(拦截请求断言零写) |
| M1 | manual | 有显式依赖的项目开启后:显式依赖行不被虚拟锚拉走(按 D1 结论验证) |

## 9. 开放决策(动工前请拍板)

- **D1 与显式依赖并存**(票面授权"spec 时定",但这是语义选择,请你定):
  - **甲(建议)** 虚拟锚只补 `anchorDate` 为 null 的行 —— 显式依赖优先,零行为回退风险。
  - 乙 虚拟锚覆盖显式依赖 —— 开关即"以看板序为准"。
  - 丙 取较晚者(max) —— 两者都当约束,FS 语义最正,但条可能大幅右移、与预期不符。
- **D2 串联是否跨父树**:建议**跨**(看板列内序天然跨树)。备选:仅同父内串联(视觉更整齐,但"按看板顺序"名不副实)。
- **D3 链上遇到无结束的票**:建议**跳过并沿用上一个有结束的锚**(链不断)。备选:断开(后面全部无锚)。
- **D4 未排期副作用**:虚拟锚会让原本"无任何时间"的票从折叠组进入主面板(因为它有了可画的位置)。建议**接受**(否则看不到串联效果);需你确认这符合预期。
- **D5 是否画虚拟连线**(虚线箭头示意顺序):建议**不画**(箭头留给 YPJ-260)。

## 10. 验收标准

- [ ] 开关入口存在、开/关即时生效、刷新保持
- [ ] 串联按 §3/§4 真值表,显式 start/显式依赖(按 D1)不被破坏
- [ ] 全程零写入:无 PATCH、无依赖边新增(请求级断言)
- [ ] 甘特 SRS 增补条目(§6.2 锚来源 + 新开关小节)
- [ ] 单测 TC1–TC4、e2e E1–E3 全绿;tsc / format / visual-lint / ratio 绿
## As-built(2026-12-24 编码完成)

按拍板:全部照 §9 建议 → **D1 甲**(虚拟锚只补 `anchorDate` 为 null 的行)、**D2 跨父树**、**D3 跳过无结束行沿用上一个锚**、**D4 接受未排期副作用**、**D5 不画虚拟连线**。

**落点**:

- `web/.../gantt/utils/boardChain.ts`(新):`boardChainOrder`(列序 → 列内序 → 编号)、`planEndOf`(due → start+Estimate 铺算 → start → null)、`virtualAnchors`(线性链)、`withChainAnchors`(只补 null)。
- `types.ts`:`GanttRow` 增 `statusPosition: number` + `boardOrder: number | null`;`fixtures.ts` / `components/testUtils.ts` 同步(`mockXxx(over)` 惯例)。
- `page.tsx`:`rowsShown = useMemo(() => chain ? withChainAnchors(rows, wd) : rows)` → 喂 `useGanttInteraction` / `useEnvelope` / `useTimelineScale`;关链时**返回原数组引用**(零开销、零对象重建)。
- 开关:`FormControlLabel + Switch`,`data-testid="gantt-board-chain"`,label「按看板顺序串联」;持久化直接读写 `gantt.view.chain`(不动 `useGanttInteraction.saveView` 签名)。
- 后端:`GanttRowDto` 增 `statusPosition`(状态 position,缺省 0)/`boardOrder`(`board_item_order.position`,null=未排过);`ProjectService` 注入 `BoardItemOrderRepository`,在 gantt 里**一次批量查询**(`findByItemObjectIdIn(keep)`,空集短路防空 IN);零写路径。
- SRS:§5.1 补「依赖锚来源 + 虚拟链锚」段;§10.7 工具栏补开关条目。
- api.http:`GET /gantt?scope=all` 追加断言(行含 `statusPosition` 数字、`boardOrder` 为 number|null)。

**实现期决定**:

1. `boardOrder` 是**列内稀疏值**,跨列不可比 → 排序必须带列序复合(spec §3 已写;单测 TC1 锁死"跨列按 statusPosition")。
2. 虚拟锚 = 前一行的**计划结束字符串**(`yyyy-MM-ddTHH:mm`),与后端 `anchorDate` 同格式(`LocalDateTime.toString()`),前端 `parseLocal` 直接兼容。
3. 无计划结束的行**不推进链**(D3):下一个仍接上一个有效结束,而不是断链。

**验证(开发侧)**:`boardChain` 单测 5 条(TC1–TC4b)绿;前端 `npm test` **1501 绿**;`tsc` 0;`visual-lint` 6/6;后端 `:api:compileKotlin/compileTestKotlin` 绿、`:api:test project.*` 绿、`:api:integrationTest *Gantt*/*Board*` 绿。
**e2e 未本地跑**:用例在 `web/e2e/gantt-chain.spec.ts`(E1/E2),需 QA 重建 8082 栈(后端新增 `statusPosition`/`boardOrder` 字段,旧镜像没有)。
