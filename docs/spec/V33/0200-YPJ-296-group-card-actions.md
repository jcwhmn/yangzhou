# spec 0200 — YPJ-296 组卡片暴露 backward/reopen/cancel 等组动作按钮

> 来源:dogfood(2026-11-28 深夜,YPJ-166 迁 V34 时发现组动作无入口,立票)。本 spec = 票面三件套,过目后编码。

## ① 需求

### 现状(勘察实锤,2026-12-01)

组动作唯一 UI 表面 = **组详情页 header**(`web/app/p/[key]/sprint/[id]/components/SprintHeader.tsx` + `page.tsx`)。按钮按当前状态出边渲染(spec 0097/0114/0108),但有三处缺口:

1. **backward 出边被硬编码排除**(`tr.function !== "backward"`)→ active→planned 退回无入口——正是 sprint 内置模板实查出边(`active: [complete→completed, backward→planned]`,spec 0097 §S3)。
2. **未知 fn 是僵尸按钮**:自定义工作流的 cancel/forward 等出边会渲染成英文函数名按钮(`actionLabel` 落到 fn 原名),但 `actionClick` 无对应分支 → **点击静默无响应**。
3. **workflow 数据的 label/icon 字段未被读取**:后端 `GroupTransitionDto(function, target, label?, icon?)` 已返回(spec 0115),`GroupTypesPanel`/`WorkflowEditor` 已支持配置,但 sprint 详情页本地类型 `TypeWorkflow.transitions` 只声明 `{function, target}`,按钮文案硬编码三则(start/complete/reopen)。

API 侧零缺口:`POST /api/projects/{key}/groups/{groupId}/actions/{fn}` 全 fn 通(0097 P1 意图校验+数据驱动放行),V72 动作史由同一端点落库。

### 目标

1. 组详情页按当前状态出边**动态渲染全部动作按钮**(backward 不再排除,僵尸按钮消除)。
2. 按钮文案**优先取 workflow 数据 label/icon**,缺省回退现有硬编码文案(内置 sprint 模板未配 label/icon → 现状文案与 e2e 锚不变)。
3. backward / cancel 走**确认制**(与 reopen 同型:低显著按钮 + 确认弹窗双闸);未知 fn 按目标态 `statusType` 路由到既有语义流。
4. 危险动作(→FINAL 带 dispositions)**保持既有处置流**,不另造确认。

### 验收(票面原文)

- [ ] planned 组可见「开始」;active 组可见「完成/退回计划」;completed 组可见「重开」
- [ ] 动作后状态与动作史(V72)一致

### 非目标

- 侧栏组行、看板 banner「开始 sprint」下拉、overview 页**不加**动作入口(本票只动组详情页)
- 非 L1 组详情页不渲染动作按钮(`typeKey === l1Key` gate 现状不动)
- 后端零改动;WorkflowEditor / GroupTypesPanel 零改动
- 「组卡片」不新建卡片组件——现状组详情页 header 即票面所指「组卡片 UI」(全树唯一渲染 start/complete 的表面,已 rg 实锤;无 Card 组件)

## ② 详细设计(代码级)

### 状态×动作真值表(组详情页 header;L1 组;`disabled = items 未载` 全局不变)

| 组当前状态 | 出边(fn→target) | 按钮文案 | 显著性 | 点击行为 | 确认弹窗 | 动作调用 |
|---|---|---|---|---|---|---|
| planned | start→ACTIVE | `[tr.icon][tr.label]` 缺省「▶ 开始 {类型}」 | contained/primary | doStart | start 确认(并发 active 提示,现状) | `actions/start` |
| active | complete→FINAL | 同上缺省「✓ 完成 {类型}」 | contained/primary | 处置流 | DispositionDialog(未完成>0)/完成确认(现状) | `actions/{边fn}` |
| active | backward→planned | 同上缺省「← 退回计划」(**新**) | outlined/inherit | confirmFlow=`"backward"`(**新**) | backward 确认文案(**新**) | `actions/backward` |
| completed | reopen→ACTIVE | 同上缺省「↺ 重开组」 | outlined/inherit | confirmFlow=`"reopen"`(现状) | reopen 确认文案(现状) | `actions/reopen` |
| 任意 | 未知 fn→ACTIVE | `[tr.icon][tr.label]` 缺省 wfFnLabel | outlined/inherit | 开始流(**带边 fn**) | start 确认 | `actions/{边fn}` |
| 任意 | 未知 fn→FINAL | 同上 | outlined/inherit | 处置流(**带边 fn**) | DispositionDialog | `actions/{边fn}` |
| 任意 | 未知 fn→其它(planned/cancelled 等) | 同上 | outlined/inherit | confirmFlow=`"generic"`(**新**) | generic 确认(目标态名内插,**新**) | `actions/{边fn}` |

switch→active/completed/planned 的既有路由(spec 0108/0114)被上表未知 fn 行**覆盖吸收**(原分支删,行为等价升级:按 statusType 而非 status 名路由,且带边 fn)。

### 关键修正:动作 fn 一律取边自身,不走解析器

现状 `finalFnOf()`/`startFnOf()` 按「START/FINAL 状态的第一条出边」解析 fn——自定义工作流**多终态**(completed+cancelled 两条 FINAL 边)时会选错边。本次起:

- 按钮点击携带**该边自己的 fn**,处置/开始流完成后按此 fn 发动作;
- `confirmDisposition`/`doBacklogAll`/`completeEmpty` 参数化 `fn`(缺省仍 `finalFnOf()`,**存量调用路径不变**);doStart 同理(缺省 `startFnOf()`)。

### 文件清单(全前端,6 文件,零后端)

1. `web/app/p/[key]/sprint/[id]/types.ts` — `TypeWorkflow.transitions` +`label?: string | null; icon?: string | null`(对齐后端 GroupTransitionDto)
2. `web/app/p/[key]/sprint/[id]/components/SprintHeader.tsx` — ①删 `tr.function !== "backward"` 过滤 ②`actionLabel(tr)` 改收整边:有 `tr.label` 则 `[icon?] label`(icon=tr.icon ?? wfFnIcon(fn)),无则回退现有文案链(start/complete/reopen 硬文案→target 三态文案→wfFnLabel 兜底)③显著性规则:`fn ∈ {reopen, cancel}` 或 `target === "planned"` → outlined/inherit(_backward 的 target=planned 已被覆盖_),其余 contained/primary
3. `web/app/p/[key]/sprint/[id]/page.tsx` — ①`actionClick`:补 `fn === "backward"` → confirmFlow("backward");未知 fn 按**目标态 statusType** 路由(ACTIVE→开始流 / FINAL→处置流 / 其它→generic 确认),边 fn 透传 ②completeSprint/doBacklogAll/confirmDisposition/doStart 参数化 fn(见上)③`confirmFlowConfirm` 补 backward/generic 分支
4. `web/app/p/[key]/sprint/[id]/components/ConfirmFlowDialog.tsx` — confirmFlow 联合类型 +`"backward" | "generic"`;generic 携 `{ fn, targetName, label? }`(title=确认{label},body=将迁移到「{目标态名}」)
5. `web/lib/texts.ts` — sprintPage 增:`backwardBtn`「← 退回计划」/ `backwardConfirm`「退回将回到规划中;成员与历史不变,可重新开始。仍要退回?」/ `genericConfirm`(目标态名内插)
6. `web/e2e/group-complete-disposition.spec.ts` — 追加 backward 用例:API 造 active 组 → 点「退回计划」→ 确认 → 断言状态 chip=「规划中」+ 按钮区只剩「开始 Sprint」(锚风格沿用本文件既有 `getByRole("button", { name: /…/ })`)

### 否决的备选

- **侧栏组行/看板 banner 加动作按钮** — 导航行塞按钮破坏导航语义;票面「组卡片」指向组详情页(唯一既有表面),弃。
- **「更多动作」下拉收纳低频动作** — 单状态出边 ≤3 条,平铺已够,下拉是投机抽象,弃。
- **后端为 cancel 加专用端点/确认字段** — 0097 P1 意图校验+数据驱动放行已覆盖,前端确认制足够,弃。
- **非 L1 组详情页也渲染按钮** — gate 现状如此(0114 决策),本票不动,弃。

### 页面示意(ASCII,贴合实况;header 右侧按钮区 `ml: auto`)

```text
┌─ 组详情页 /p/YPJ/sprint/{id} ────────────────────────────────────────────────┐
│                                                                              │
│  V33 修补与基建  [●进行中]  2026-11-25 ~ 2026-12-08  [所属 Sprint ▼]         │
│                                              ┌───────────────┬─────────────┐│
│                                              │ ✓ 完成 Sprint │ ← 退回计划   ││ ← 新增
│                                              │   (contained) │  (outlined) ││
│                                              └───────────────┴─────────────┘│
│  ── planned 态:仅 [▶ 开始 Sprint](contained);completed 态:仅 [↺ 重开组](outlined) ──
│                                                                              │
│  (自定义工作流配了 label/icon 的边,按钮显示配置文案,如「↩ 打回重做」)          │
└──────────────────────────────────────────────────────────────────────────────┘
```

### 自证与停等边界

- agent 自证:tsc + `npm run format` + e2e 用例书写(不跑,8082 归用户);零后端改动 → 无 gradle 项
- 完成后停,等用户 build/debug + 手测 → PR

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-296,环境 dev 3001)

- [ ] **M-296-1 active 组退回计划(新)**:V33 详情页可见「✓ 完成 Sprint」+「← 退回计划」→ 点退回 → 确认弹窗(退回文案)→ 确认 → 状态 chip 变「规划中」,按钮区只剩「▶ 开始 Sprint」;侧栏状态同步;组历史段(V72)新增 backward 迁移记录
- [ ] **M-296-2 退回后看板收窄(回归)**:退回后的组其成员从看板消失;重新「开始」后回看板
- [ ] **M-296-3 completed 组重开(回归)**:V34 详情页「↺ 重开组」→ 确认 → active,历史段记录 reopen
- [ ] **M-296-4 label/icon 取数(新)**:WorkflowEditor 给某类型某边配 label/icon(如「↩ 打回」)→ 该状态详情页按钮显示配置文案而非默认文案
- [ ] **M-296-5 危险动作处置流保持(回归)**:active 组含未完成 item,点「完成」→ 处置弹窗照旧(转入组/回 Backlog),确认后状态+处置一次落库

## ⑦ As-built(#302,2026-12-01 合并,main `fb0db6bc`)

- **交付形状与 spec 零偏差**:出边全量渲染(backward 不再排除)/ 文案优先 `tr.icon+tr.label`(缺省回退既有链)/ backward·cancel·generic 确认制 / 未知 fn 按目标态 statusType 路由一律按边自身 fn 发 / 处置流参数化 fn(`Disp.fn`)/ 显著性规则 fn∈{reopen,cancel}∨target=planned→outlined。
- **落码文件 = ②清单 6 文件**:types.ts · SprintHeader.tsx · page.tsx · ConfirmFlowDialog.tsx · texts.ts · e2e/group-complete-disposition.spec.ts(退回用例追加)。
- **e2e 一处上线修正**:成员可见断言锚 `getByText` → `getByRole("link")`——组时间线日志行含同文案致 strict violation(`3229af7`),非行为偏差。
- **switch→planned 边的文案变化(真值表已声明的覆盖吸收)**:原走 reopen 确认文案,现走 generic 通用确认(「将把本组迁移到『planned』」);动作不变(按边 fn 发)。
- 手测:M-296-1~5 用户 2026-12-01 手工测试通过;3 个增强发现(处置去向留痕/来源标注/重开拉回)不属本票,拆 **YPJ-328**(父票,子票 329/330/331)。
