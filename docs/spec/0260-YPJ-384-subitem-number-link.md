# spec 0260 — YPJ-384 子条目行:编号直达关联已有 item + 新建继承父组籍

> 票:YPJ-384(3h,V35)。来源:YPJ-161 手测(ROL116 两级组项目)顺手发现的两处子条目体验洞;用户 2026-12-06 给出目标形态(见票面「目标形态」),本 spec 按票面默认值落设计。

## §0 影响面清单(development.md 前置硬门)

| 面 | 本票答案 |
|---|---|
| 入口 | 详情页「子条目」行(唯一入口,新增编号输入框)。e2e `gantt.spec.ts` 两处「加一个子条目…」填标题路径不变(占位符保留在标题框)。**无 REST 契约变更**→ 无需同步 `api.http`;CLI/批量/定时/webhook 不触。 |
| 数据面 | 写:①新建 → `item` 新行(`parent_object_id`)+ `item_group_member` 组籍(经 POST `sprintId`);②关联 → 既有 item 的 `parent_object_id` + `item_activity_log`(后端 `parent_changed` 留痕)。读:项目全量 item 列表(客户端命中,零新请求)。存量脏数据:无迁移。 |
| 视图 | 详情页子条目行(三控件)。看板:无变化;子条目已归入父所在 sprint 后按既有规则进该 sprint 视图/甘特。表格/搜索/通知:无变化。 |
| 可观测面 | 活动日志:关联走 PATCH → 后端既有 `parent_changed`(old=旧父编号,new=本条目编号);新建走 POST → 既有 `created`。组时间线:既有 `recordAdd`。通知/指标:不新增。 |
| 反向操作 | 关联后可被 API `PATCH {parentItemId}` 再次改挂(后端已支持);**解除父子关系 UI 不提供**(后端 PATCH 只接受非空 parentItemId,既有局限,本票不改)。删除子条目现状即删父下一条,无级联变化。 |

## ① 需求

### 现状

1. 详情页「子条目」只有「新建」:输入什么建什么;想把已有 item 聚到父下只能反复建新条目。
2. 新建子条目 `POST /items {title, parentItemId}` 不带组籍 → 父在 sprint、子落 backlog,不进同一看板。

### 目标形态(用户 2026-12-06 拍板)

子条目行 = 三个控件:左**编号**输入(当前项目前缀,如 `Rol116-`,用户只输 `1`)| 中**标题**输入(现行为)| 右**添加**。

- 编号命中已有 item → 标题回填中栏(只读),点添加即**关联**(挂为当前 item 的子条目),不新建;
- 编号未命中 → 按中栏标题**新建**,新 item 与当前 item **同组籍**(父在 sprint → 同 sprint;父在 backlog → 不带 sprintId);
- 两侧都空 / 编号非法 → 禁用;**绝不静默新建**。

### 状态×动作真值表(「添加」按 N=编号规范化结果 × T=标题)

| # | N | T | 行为 |
|---|---|---|---|
| A1 | 空 | 空 | 按钮禁用 |
| A2 | 空 | 有 | 新建(现状路径:父无子且父有自有时间线 → 先弹 spec 0139 策略弹窗;否则直接建)。请求体加 `sprintId`(父有组籍时) |
| A3 | 非法(格式不符) | 任意 | 按钮禁用 + helperText `格式:项目KEY-编号`;不发请求 |
| A4 | 合法未命中 | 任意 | 按钮可用;点击**拒绝**:inline 红字 `未找到该编号的 item:{N}`;**不发请求、不新建** |
| A5 | 命中 = 自身 | — | 按钮禁用(前端先挡);不发请求 |
| A6 | 命中 = 当前条目的祖先 | — | 按钮可用;点击 → 后端 409 `不能把 item 挂到自己的后代下`,横幅显错;**无副作用** |
| A7 | 命中,已是当前条目直接子 | — | 点击不发请求,inline 提示 `已在当前条目下`,清空两栏 |
| A8 | 命中,已挂别的父 | — | 点击弹确认窗「将从 `{旧父编号}` 下移到本条目下」;**确认** → 关联;**取消** → 无副作用 |
| A9 | 命中,无父 | — | 点击直接关联 |
| A10 | 编号命中后清空编号 | 保留回填标题 | 中栏恢复可编辑(标题保留,可改后新建) |

### 非目标

- 后端新端点/新字段、`api.http` 变更;
- 子条目多层级联展示、拖拽改挂父;
- 把「编号直达」扩到其他输入框(看板 quick-create、AppNav 跳转已有各自实现,不动);
- 关联后自动迁移组籍(命中 item 保持原 sprint/backlog 归属)。

## ② 详细设计(代码级)

### 文件与改法

1. **新增纯函数 `web/lib/subitemNumber.ts`**(可单测,范式同 `childDisposition.ts`)
   - `numberPrefix(projectKey: string): string` → `projectKey.toUpperCase()`(当前项目前缀,如 `ROL116`);
   - `parseNumberInput(raw: string, prefix: string): NumberInput`
     ```ts
     export type NumberInput =
       | { state: "empty" }
       | { state: "invalid" }
       | { state: "ok"; number: string };
     ```
     - trim + toUpperCase;空 → `empty`;
     - 含 `-` → 按 `^[A-Z0-9]+-\d+$` 校验(含别的项目前缀也合法,命中与否交给 match);
     - 不含 `-` 且 `^\d+$` → 补全 `${prefix}-${v}`;否则 `invalid`;
   - `matchNumber(items: { itemId: string; number: string; title: string; parentItemId?: string | null }[], number: string)` → 首个 `item.number.toUpperCase() === number` 的项,无则 `null`。

2. **`web/app/p/[key]/i/[itemId]/hooks/useSubitems.ts`**
   - 入参增 `sprintId: string | null`(页面传 `item?.sprintId ?? null`);
   - state 增:`newSubNumber`、`numberHint: string | null`(inline 提示),派生 `numberInput`(`parseNumberInput`)、`numberHit`(`matchNumber(allItems, ...)`,`numberInput.state === "ok"` 时);
   - `createSubitem(title)`:POST body 增 `sprintId: sprintId ?? undefined`(null 不传 = backlog 语义;`addSubitemWithPolicy` 的 `·原排期` 子条同样带);
   - 新增 `linkSubitem(target)`:PATCH `/api/items/${target.itemId}` `{ parentItemId: itemId }` → 清两栏 + `loadSubitems()` + `reloadItem()`;
   - 新增 `parentMoveTarget: Item | null` 与 `confirmParentMove()`(确认 = `linkSubitem(parentMoveTarget)` → 关窗);`oldParentNumber` 由 `allItems` 按 `target.parentItemId` 查;
   - 新增 `clearNumber()`(清编号 → 标题可编辑,保留标题);
   - `addSubitem` 前置路由(真值表 A1–A10):命中 → 自身/已是子 → 只设 inline 提示;已挂别父 → 开确认窗;其余 → `linkSubitem`。编号空 → 落回现状 `createSubitem`(含策略弹窗判定)。未命中/非法 → 只设 inline 提示,不请求。

3. **`web/app/p/[key]/i/[itemId]/components/SubitemsBlock.tsx`**
   - props 增:`newSubNumber`、`onSubNumberChange`、`onNumberClear`、`numberHint`、`numberHitTitle: string | null`(命中回填/只读)、`onAdd` 语义扩为路由后入口、`moveOpen`/`onMoveConfirm`/`onMoveCancel`/`moveFromNumber`;
   - 行:编号 `TextField`(width 140,placeholder=`${prefix}-`,`data-testid="sub-number"`)+ 标题 `TextField`(width 300,占位符**保持**`加一个子条目…`,`readOnly={!!numberHitTitle}`)+ `添加`;
   - 按钮 disabled = (编号空 && 标题空) || 编号非法 || 命中自身;
   - `numberHint` 渲染为行下 `Typography variant="caption"`(红);
   - 新增第二 `Dialog`:标题 `移动子条目`,正文 `将从 {moveFromNumber} 下移到本条目下`,按钮 取消 / 移动(`data-testid="sub-parent-move-confirm"`)。

4. **`web/app/p/[key]/i/[itemId]/page.tsx`**:`useSubitems` 增实参 `item?.sprintId ?? null`;`SubitemsBlock` 增透传新 props(接线,无逻辑)。

5. **`web/lib/texts.ts`**:`item` 段增 `subNumberHint: "编号(留空即新建)"`、`subNumberNotFound: "未找到该编号的 item:{number}"`、`subAlreadyChild: "已在当前条目下"`、`subMoveTitle: "移动子条目"`、`subMoveConfirm: "将从 {from} 下移到本条目下"`、`subMove: "移动"`(格式提示复用 `nav.jump_hint`,未找到复用现有文案时也保持单一来源:直接扩 `number_not_found` 的调用口径)。

### 页面示意(ASCII,贴合实况)

```
┌ 子条目 ─────────────────────────────────────────┐
│ ○ Rol116-7  甲                    [To Do]        │  ← 子条目行(现状)
│                                                  │
│ [ Rol116-    ] [ 加一个子条目…      ] [ 添加 ]   │  ← 新行:编号|标题|添加
│   未找到该编号的 item:ROL116-9                    │  ← inline 提示(命中/非法时)
└──────────────────────────────────────────────────┘
```

命中态(标题回填只读):

```
│ [ Rol116-7  ] [ 甲(只读)            ] [ 添加 ]   │
│   已匹配 Rol116-7(清空编号可改标题)              │
```

### 否决的备选

- 编号框预填 `Rol116-`:命中后用户要「清空改回新建」需删整段前缀,增加摩擦 → 占位符 + 自动补全;
- 前端预检祖先环(遍历 `allItems` 父链):后端 `ensureNoCycle` 已兜底且无副作用,前端重复一遍 = 双份规则 → 不做(只挡自身);
- 未命中时回落新建:票面明确禁止静默新建 → 拒绝;
- 编号命中后仍允许改标题:会让「改标题」静默无效(关联不改标题) → 只读。

## ③ 测试与手工验收

### 单测/组件测试(agent 编码阶段自证)

- `web/lib/subitemNumber.test.ts`(新):`1`→补前缀、`rol116-1`→大写、空格 trim、`ROL116-`/`ROL116-a`→invalid、空→empty、`ABC-1`→ok 但 match 不中;`matchNumber` 大小写不敏感命中/不命中。
- `SubitemsBlock.test.tsx` 扩(SU7+):三控件渲染 + 只读回填 + 禁用三规则 + inline 提示渲染 + 移动确认弹窗按钮回调。
- `useSubitems.test.ts` 扩:
  - 新建带 `sprintId`(有组籍)/不带(backlog,`sprintId: null`);
  - 命中关联**只发 PATCH**、不发 POST;
  - 合法未命中 → **零请求**,`setError` 不被调;
  - 已是当前子条目 → 零请求;
  - 已挂别父 → 先开确认窗(零请求),确认后才 PATCH;
  - 清编号 → 标题可编辑(状态回退)。

### e2e(只打 8082,本机不实跑)

`web/e2e/gantt.spec.ts` 增两例:①父在 sprint 加子 → 新子在父 sprint(列表/详情回显 `sprintName`);②编号直达关联:输父已存在的另一 item 编号 → 标题回填 → 添加 → 该 item 出现在子条目行且未新建(计数不变)。

### 手工验收(用户,dev 3001;用例落 `docs/testing/manual-cases/2026-12-08-YPJ-384.md`)

1. 输入 `1` → 回填「甲」→ 添加 → `Rol116-7` 子条目多一行,`Rol116-1` 的父变 7,`Rol116` 总数不减(未新建);
2. 输入不存在的编号 + 标题 → 提示未找到,库里无新条目;
3. 只填标题 → 新建,新条目与父同 sprint(父在 backlog → 同 backlog);
4. 编号输当前条目自身 → 按钮禁用;输祖先编号 → 横幅 409,无副作用;
5. 候选已挂别父 → 确认窗文案带旧父编号;取消 → 无变化;
6. 命中后清空编号 → 标题恢复可编辑;
7. 无组项目(S0)只填标题 → 新建落 backlog/看板,不回归。

## 开放决策(已按票面默认值定,用户可否)

- **非 editor(viewer/池成员)新建带 `sprintId` 会 403**——后端 create 守卫 `viewer/池成员建 item 仅看板去向`。与看板建项(已带 sprintId)同口径,本票不做角色分支;若要求池成员也能「同组籍建子」,需另立票改后端守卫。**请用户拍板认不认可。**
- 编号框占位符显示前缀、不预填;命中后标题只读;未命中 + 有字 → 拒绝不回落;已挂别父 → 确认弹窗;S0 不置 onBoard——均取票面默认。
- 关联不改候选 item 的组籍/sprint 归属(非目标)。

## As-built

- 未实现(按 spec 门:等用户过目 ①/②/③ 后再编码)。