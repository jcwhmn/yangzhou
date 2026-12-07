# spec 0255 — YPJ-272(259c)工时展示与修正 UI:详情页自动段+人工段合并视图、争议段标记

> 状态:**已过目(2026-12-07,开放决策全按推荐值拍板)——待对应票开工后编码**。
> 票:YPJ-272(父 YPJ-259;上承 271/spec 0254 自动落账,事件出口见 0253)。
> 本切片只改详情页「工时」tab 与两个修正端点;自动落账算法不动。

## 〇、影响面清单(development.md 硬门)

| 面 | 回答 |
|---|---|
| 入口 | item 详情 → 工时 tab(唯一 UI 入口);新增 `PATCH /api/time-entries/{id}`(修正/确认)、`DELETE /api/time-entries/{id}`(删除)。无 CLI、无定时 |
| 数据面 | 读 `time_entry`(全部,含 271 的 `source/source_key`);写 `time_entry.minutes/note/source`;删除时写 `work_time_dismissal`(271 建的墓碑表) |
| 视图 | 仅工时 tab 改版;合计/甘特覆盖/工时报表/Excel 数值随修正·删除变化(既有口径不变) |
| 可观测面 | 无通知、无指标;PATCH/DELETE 走既有 AccessLog |
| 反向操作 | 修正可反复改;确认是**单向冻结**(自动→手动,无「退回自动」入口,引擎不会重算已冻结行);删除不可恢复(墓碑阻断引擎重建;**无恢复入口**,非目标) |

## 一、需求

### 背景

271 之后,工时 tab 会同时出现引擎自动落账的段(`source=auto`)与人手工记的段(`source=manual`)。现状 tab 只有平铺列表 + 计时/补录/建议,无法区分来源、无法修正错误段、看不出自动段与人手段重叠造成的重复合计。

### 范围

1. 行来源标识(`自动` / `手动`),保留成员、区间、分钟、备注;
2. 自动段与手动段**同一列表合并展示**(按起止倒序,不分组);
3. 争议标记:自动段与**同成员**手动段区间重叠 → 行上 `争议` 徽标 + 悬浮说明;
4. 修正:行内编辑「分钟 + 备注」并保存;自动段修正/确认后 `source='manual'`(永久冻结,引擎不再覆盖);
5. 确认:自动段一键冻结为手动(不改数值);
6. 删除:确认弹窗后删除;自动段删除同时写墓碑,引擎不再重建;
7. 后端两个端点 + DTO 已含 `source`(271);`api.http` 同步。

### 非目标

- 自动算法/切段规则(271);
- 改「从 GitHub 生成建议」草稿流程(保留,不改文案与按钮);
- 编辑**起止区间**(修正只改分钟与备注;区间错了 → 改分钟或删除;区间编辑留待真实需求另票);
- 改他人条目(仅条目所属成员可改/删;负责人/管理员越权编辑另票);
- 恢复已删除条目、退回自动来源;
- 实时推送/轮询刷新(打开 tab 时取一次;停在页面不自动变);
- 甘特/报表 UI 改版(数值口径随数据变)。

### 验收(票面 → 可验证化)

- [ ] 工时 tab 同时显示自动段与手动段,各自有来源徽标;
- [ ] 自动段与同成员手动段重叠时出现 `争议` 徽标与说明,不同成员重叠、手动×手动不标;
- [ ] 自动段可「确认」「修正」「删除」;手动段可「修正」「删除」;计时中行只能「停止」;
- [ ] 修正保存后列表与合计即时更新;自动段变为手动、引擎不再覆盖(271 契约);
- [ ] 删除前有确认弹窗;取消不删;确认后行消失、合计减少,引擎不再重建该段;
- [ ] 权限:非条目所属成员操作 → 404(同 `stop` 口径);运行中条目修正/删除 → 409;
- [ ] 回归:计时开停、补录、生成建议/落账、甘特与报表数值不回归(仅随修正/删除变化)。

## 二、详细设计

### 0. 现状实锤

- 组件:`web/app/p/[key]/i/[itemId]/components/TimeLogTab.tsx`(行渲染 + 补录 + 建议;时间 tab 序号 5,`page.tsx:827`);
- 状态/hook:`hooks/useItemTime.ts`(timeLog 仅在 `itemId` 变化时拉取;现有 start/stop/addManual/logSuggestion);
- DTO:`TimeEntryService.TimeEntryDto(timeEntryId,itemId,member,startedAt,endedAt,minutes,note)`(271 加 `source`);
- 端点:`TimeEntryController` 现有 POST create/stop、GET list/summary/report/suggestions;无 PATCH/DELETE;
- 文案:`web/lib/texts.ts` `t.time.*`(文案外置,前端不得硬编码中文);
- 删除先例:清单/依赖删除即时生效无弹窗;但工时是数据资产,本票**加确认弹窗**(防误删 → 数据丢失保护);
- 组件测试脚手架:`components/TimeLogTab.test.tsx`(`setup(over)` + `makeXxx` 风格)、`testUtils.ts`;hook 测试 `hooks/useItemTime.test.ts`。

### 1. 后端契约(api 切片 time)

**`PATCH /api/time-entries/{entryId}`** — 请求 `UpdateTimeEntryRequest`:

| 字段 | 规则 |
|---|---|
| `minutes: Int?` | 显式时长;>0;与 `startedAt/endedAt` 不改动(本票不开放区间编辑) |
| `note: String?` | 空串视同 null |
| `confirm: Boolean`(缺省 false) | 冻结语义;仅对 `source=auto` 生效(no-op 亦可) |

- 至少提供 `minutes` / `note` / `confirm` 之一 → 否则 400;
- 条目不存在/非本人 → 404(与 `stop` 同口径);`endedAt=null`(计时中)→ 409「计时中请先停止」;
- 写入:`minutes`(显式)、`note`;任一变化或 `confirm` → `source='manual'`(**保留 `source_key`**,作为引擎冻结锚);
- 返回更新后的 `TimeEntryDto`。

**`DELETE /api/time-entries/{entryId}`** — 204 No Content:

- 不存在/非本人 → 404;计时中 → 409;
- `source_key` 非空 → upsert `work_time_dismissal(itemObjectId, sourceKey, dismissedAt=now)`(唯一键,幂等);
- 硬删 time_entry 行(不做软删,避免全部工时查询加 filter——271 §二.4 同判)。

**DTO**:`source`(271 已加);本票不加其它字段(争议由前端纯函数判定,服务端零新增口径)。

**api.http**:新增 PATCH/删除两节示例 + `GET /items/{id}/time-entries` 示例补 `source`。

**否决的备选**:
- 服务端算 `disputed` 字段:判定是展示语义、需前后端同一套区间规则,放前端纯函数一处即可,少一次契约变更;
- 软删 time_entry:查询面扩散(报表/甘特/汇总/Excel 全要 filter),墓碑表已够;
- 改区间(起止)编辑器:需要 datetime-local 交互与二次校验,当前痛点(分钟纠错)不要求,自找范围;
- 删除 REVERSIBLE 回收站:无真实需求,且与「引擎重建」语义冲突。

### 2. 前端设计

**文件改动**
- `web/app/p/[key]/i/[itemId]/types.ts`:`TimeEntry` 加 `source: "manual" | "auto"`;
- `web/app/p/[key]/i/[itemId]/components/timeRows.ts`(新,纯函数 + `timeRows.test.ts`):`disputedIds(entries: TimeEntry[]): Set<string>`(见 §2.3);
- `components/TimeLogTab.tsx`:行徽标/动作/行内编辑/删除弹窗;props 增 `onUpdateEntry`,`onDeleteEntry`;
- `hooks/useItemTime.ts`:新增 `updateEntry(id, patch)`, `deleteEntry(id)`, `reloadTimeLog`;动作后同时刷新 timeLog 与 `reloadItem`(item 卡片工时合计);
- `page.tsx`:tab===5 处接新 props;
- `web/lib/texts.ts` `t.time` 新键(见 §2.4)。

**2.1 列表布局(ASCII,贴合实况:Stack 行 + Chip + 小按钮;倒序)**

```
工时  2h 45m                                        [开始计时]

[自动] 甲 · 12-07 10:00 → 11:30 · 1h 30m · 分支 feat/x · 3 commits
       [确认] [修正] [删除]
[手动] 甲 · 12-07 13:00 → 14:00 · 1h 00m · 评审
       [修正] [删除]
[自动] 甲 · 12-07 14:00 → 14:30 · 30m · 分支 feat/y · 1 commit  (争议)
       ⓘ 与同成员手动工时重叠,合计可能重复;请修正或确认其中一段
       [确认] [修正] [删除]
[手动] 甲 · 14:40 → 计时中 …                                     [停止]

补录  [分钟 ____] [备注 __________] [补录]

[从 GitHub 生成建议]              ← 既有,保留不动
```

行内编辑态(替换该行的展示区,其它行不动):

```
[自动] 甲 · 12-07 14:00 → 14:30
       [分钟 30] [备注 __________] [保存] [取消]
```

删除确认弹窗:

```
┌ 删除工时记录? ──────────────────────┐
│ 12-07 14:00 → 14:30 · 30m · 分支 …    │
│ 删除后不可恢复;自动段不会被引擎重建。 │
│                       [取消] [删除]  │
└──────────────────────────────────────┘
```

**2.2 状态 × 动作真值表**

行态:auto(未冻结)/ auto+争议 / manual(含已确认·已修正)/ running(计时中)。

| 行态 \ 动作 | 确认 | 修正 → 保存 | 修正 → 取消 | 删除 → 弹窗确认 | 删除 → 弹窗取消 | 停止计时 |
|---|---|---|---|---|---|---|
| auto(未冻结) | PATCH `{confirm:true}` → source=manual,徽标变手动,争议消失,合计不变 | 进入行内编辑(预填 minutes/note) | — | 打开发送 DELETE;行消失、合计减少、引擎不重建 | 关闭弹窗,无请求 | — |
| auto+争议 | 同上(该行变手动后不再参与争议判定) | 同 auto | — | 同上 | 同上 | — |
| manual | 不显示 | 同 auto;保存后仍 manual | — | 同 auto(无 source_key 时不写墓碑) | 同上 | — |
| running | 不显示 | 不显示(须先停止) | — | 不显示 | — | 既有 stop,刷新列表/合计 |

- 修正保存请求:`PATCH {minutes: Number(输入), note: 输入.trim() || null}`;`minutes` 空/非正 → 前端就地校验错误(不发请求),后端同样 400 兜底;
- 保存/删除/确认成功后:`reloadTimeLog()` + `reloadItem()`;失败 → 页面既有 `setError` 显示后端 message。

**2.3 争议判定(纯函数)**

```ts
// 区间 [startedAt, endedAt);排除 running(endedAt=null)
export function disputedIds(entries: TimeEntry[]): Set<string> {
  // 对每个 source="auto" 行 a:存在 source="manual" 行 m,同 member,且 [a.start,a.end) ∩ [m.start,m.end) > 0 → a.id
}
```

- 同 `member` 用 DTO 的显示名(workspace 内唯一,V6 约束);不比较成员 id(契约不加列);
- 手动×手动不标(人自己重复记是显式选择);不同成员不标(并行工作合法);
- running 行无 `endedAt`,不参与;
- 吸附边界:首尾相接(10:00–11:00 与 11:00–12:00)不算重叠。

**2.4 文案键(`t.time.*`,新增)**

`sourceAuto:"自动"` · `sourceManual:"手动"` · `disputed:"争议"` · `disputedTip:"与同成员手动工时重叠,合计可能重复;请修正或确认其中一段"` · `confirm:"确认"` · `edit:"修正"` · `delete:"删除"` · `save:"保存"` · `cancel:"取消"` · `minsInvalid:"分钟需为正整数"` · `deleteTitle:"删除工时记录?"` · `deleteBody:"删除后不可恢复;自动段不会被引擎重建。"`

**2.5 已知限量(As-built 如实记)**

- 自动段区间错误只能改分钟/删除,不能改起止(见非目标);
- 停在工时 tab 不自动刷新(无轮询);重新进入或操作后刷新;
- 同成员显示名唯一约束是 workspace 级;跨项目同名不在本页面出现(单项目详情页),无冲突。

### 3. 测试设计

**单元(前端)**
- `timeRows.test.ts`:auto×manual 同成员重叠 → 标;不同成员 → 不标;手动×手动 → 不标;首尾相接 → 不标;running → 不标;非 auto 行不标;
- `TimeLogTab.test.tsx`(既有 TL1–TL6 按新 props 升级):
  - 来源徽标:auto 显示 `自动`,manual 显示 `手动`;
  - 「确认」只在 auto 行;点击回调 `onUpdateEntry(id,{confirm:true})`;
  - 「修正」打开行内编辑并预填 minutes/note;保存回调参数;空/0 分钟就地报错不回调;取消回到展示态;
  - 「删除」打开发送弹窗;确认回调 `onDeleteEntry(id)`;取消零请求;
  - 争议徽标 + 说明文字出现条件(existing 两条重叠数据);
  - running 行:只有停止,无确认/修正/删除;
  - 合计/计时中/补录/建议区域不回归。
- `useItemTime.test.ts`:updateEntry → `api PATCH` 正确 body 且随后重拉 list;deleteEntry → `api DELETE` 且重拉;错误置 error。

**e2e(Playwright,`web/e2e/time.spec.ts`)**
- 手动主路径:创建 item → API 补录 60m → 详情 → 工时 tab:行 `手动`、合计 1h → 修正为 30 → 合计 30m → 删除 → 弹窗确认 → 行消失;
- 自动段 / 争议徽标:无 GitHub fixture,e2e 不造 → 由组件测试覆盖(如实记 As-built)。

**后端测试(271 已覆盖引擎;本片补端点)**
- 集成:`PATCH` 本人 manual 行改 minutes → 200 且 `source=manual`;auto 行改 → 200 且 `source=manual` + `source_key` 保留;空 body → 400;minutes=0 → 400;非本人 → 404;running → 409;
- `DELETE`:manual 行 → 204 行消失;auto 行(带 source_key)→ 204 + 墓碑行存在;再跑 271 `reconcileItem` → 不重建;running → 409;非本人 → 404;
- 幂等:同一 source_key 二次 DELETE → 404(行已无),墓碑仍一行。

**api.http**:PATCH/DELETE 两节 + GET 示例 `source`。

**门禁**:前端 `npm test` / `npx tsc --noEmit` / `npm run format:check` / `npm run ratio`(新增单测数需维持 ≥8:1)。

### 4. 交付面

- 手工用例档:开工即立 `docs/testing/manual-cases/<日期>-YPJ-272.md`(§三 为蓝本);
- `api.http` 同步(契约变更 MUST);
- 无迁移、无 `entities.puml` 变更(271 已含)。

## 三、手工测试用例(用户 build/debug;dev 3001)

前置:任意项目、任意 item;auto 段需 271 已落账(见 0254 §三)。

1. **合并视图**:同一 item 有自动段 + 手动补录 → 工时 tab 两类行都在,各自 `自动`/`手动` 徽标;
2. **争议**:制造自动段与同成员手动段区间重叠 → 自动行出现 `争议` 徽标与说明;
3. **不误标**:不同成员的段重叠、两条手动段重叠、首尾相接 → 均无争议徽标;
4. **确认**:点自动行「确认」→ 徽标变 `手动`,争议消失,合计不变;等一轮引擎重算 → 该行数值不被改;
5. **修正**:点「修正」→ 行内出现分钟/备注输入并预填 → 改分钟保存 → 行数值与合计即时更新,徽标变 `手动`;输入 0 或空 → 就地报错;
6. **修正取消**:打开编辑后点取消 → 无请求、行恢复展示、数值不变;
7. **删除**:点「删除」→ 弹窗;取消 → 行仍在;再删并确认 → 行消失、合计减少;等一轮引擎 → 自动段不被重建;
8. **计时回归**:开始计时节 → 停止 → 列表与合计刷新;计时中行无确认/修正/删除,只有停止;
9. **补录/建议回归**:补录仍可用;「从 GitHub 生成建议」→ 落账按钮行为不变;
10. **权限**:用另一成员登录同一项目 → 对非本人条目无操作入口(接口直调 PATCH/DELETE → 404);
11. **数值联动**:修正/删除后刷新详情,item 工时合计/甘特覆盖/工时报表同步变化(口径不变);
12. **文案**:全部中文,来源/争议/弹窗文案来自文案表(无硬编码)。

## 四、开放决策(编码前请拍板;不同意请指出项号)

| # | 决策 | 推荐 | 备选 |
|---|---|---|---|
| 1 | 修正范围 | **只改分钟 + 备注**(区间不可改) | 允许改起止区间(需 datetime 交互) |
| 2 | 确认语义 | **单向冻结为手动**(徽标变手动,无退回) | 保留「已确认」独立徽标(加列) |
| 3 | 删除 | **确认弹窗 + 硬删 + 墓碑抑制重建,不可恢复** | 软删可恢复(需恢复入口与新状态) |
| 4 | 争议口径 | **自动×同成员手动,区间半开重叠** | 任意成员重叠都标 / 服务端算 |
| 5 | 操作权限 | **仅条目所属成员**(同 stop) | 负责人/管理员可改他人 |
| 6 | 自动段区间错 | **只能改分钟/删除**(如实记限) | 本票扩区间编辑器 |
| 7 | e2e 范围 | **只覆盖手动修正主路径** | 造 GitHub fixture(成本高) |

## 五、As-built

(2026-12-07 编码完成后补;与 §二 差异如实记)

- **墓碑挖除口径**:实现为**区间重叠减除**(subtractIntervals),非 §一原文字面 source_key 精确匹配——未收口尾段端点每轮重算会漂,key 精确匹配会复活已删段;依据 handoff 口径「墓碑区间从重建中挖掉」。已向用户报告,无异议。spec 0254(v2 幂等节)同步语义。
- 争议判定/来源徽标/确认/行内修正/删除弹窗按 §二.2 落地;修正范围=分钟+备注,取消回展示态。
- e2e 只盖手动主路径(time.spec.ts):自动段/争议无 GitHub fixture 不造,由 timeRows.test.ts + TimeLogTab.test.tsx 覆盖(§三 如实记)。
- 手工用例档实际在 **prod 3000** 走查(非 §三 所写 dev 3001);已过:合并视图、计时/退回/停止回归、停止后明细即时刷新、并集无双计(auto 219m + manual 74m 首尾相接拼满区间);争议/删除墓碑条目待补验。
- 用例档 front matter(item/spec/date/tags)后补——manual-cases.mjs 解析需要。
- e2e 定位器债:A97(auth N7 弹窗偶发不开,flake 桶 2/3)、A98(time.spec 首版四连败,已修并记预防条款),均见问题处理记录。