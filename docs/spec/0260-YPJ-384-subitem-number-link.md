# spec 0260 — YPJ-384 子条目行:编号直达关联已有 item + 新建继承父组籍

> 票:YPJ-384(V35)。来源:YPJ-161 手测(ROL116 两级组项目)顺手发现的两处子条目体验洞。用户 2026-12-06 给目标形态;2026-12-08 补拍板两件事:①角色只剩 lead 与缺省 member,不做角色分支;②**新建子条目组籍由后端按父派生,请求里的 sprintId 一律忽略**。

## §0 影响面清单(development.md 前置硬门)

| 面 | 本票答案 |
|---|---|
| 入口 | 详情页「子条目」行(唯一 UI 入口,新增编号输入框)。**有后端行为变更但无新端点/新字段**:`POST /api/projects/{key}/items` 在**带 `parentItemId`** 时改为派生组籍、忽略请求 `sprintId`;`PATCH /api/items/{id}` 的 `parentItemId` 关联语义不变(已有环检测 + `parent_changed` 留痕)。→ 需同步 `backend/script/api.http`(create 带父 + 带 sprintId 的忽略语义正例/负例)。e2e `gantt.spec.ts` 的「加一个子条目…」占位符保留在标题框,两处旧用例不受影响。 |
| 数据面 | 写:①关联 → 既有 item 的 `parent_object_id` + `item_activity_log(parent_changed)`;②新建 → `item` 新行 + `item_group_member`(按父组籍派生,含 `recordAdd` + timed 组拉入排期)。读:项目全量 item 列表(客户端命中,零新请求)+ 成员/父组状态(后端内)。无 schema 变化、无迁移、无存量清理。 |
| 视图 | 详情页子条目行(三控件)。看板:member 建子不再被强推「最早 active 组/S0 看板」,改为镜像父;甘特:子随父组进入同一时间线(既有规则)。表格/搜索/通知:无变化。 |
| 可观测面 | `parent_changed`(关联,old=旧父编号 new=本条目)与 `created`(新建)沿用;组籍写入沿用 `item_member_history.recordAdd`;组时间线不新增事件源。 |
| 反向操作 | 关联后可被 API `PATCH {parentItemId}` 再次改挂;解除父子关系 UI 不提供(后端 PATCH 只接受非空 parentItemId,既有局限,本票不改)。父组已 completed → 建子 **409**(与 0261 不变量一致),这正是历史残留行的显式兜底;删除子条目现状即删一条,无级联变化。 |

## ① 需求

### 现状

1. 详情页「子条目」只有「新建」:输入什么建什么;想把已有 item 聚到父下只能反复建新条目。
2. 新建子条目不带组籍:父在 sprint → 子落 backlog;更糟的是 **member(非 lead)建子会走「直落看板」一步,被挂到项目里最早的 active 组**(无 active 则取最早 planned 并自动激活),与父所在组无关——父子被拆到两个 sprint。

### 目标形态

子条目行 = 三个控件:左**编号**输入(当前项目前缀占位,如 `Rol116-`,用户只输 `1`)| 中**标题**输入(现行为,占位符不变)| 右**添加**。

- 编号命中已有 item → 标题回填中栏(只读),点添加即**关联**(挂为当前 item 的子条目),不新建;
- 编号未命中 → 按中栏标题**新建**,组籍**恒随父**(父在 sprint → 同 sprint;父在 backlog → 不挂组);
- 两侧都空 / 编号非法 → 禁用;**绝不静默新建**;
- **角色无关**:lead 与 member 同一行为(不再有「去向强制」分支,也不需要前端判角色);
- 父的组籍为终态(completed/cancelled)→ 禁止加子:`409`,前端按同一信号禁用并给 caption。

### 命中 item 状态 × 关联行为(2026-12-08 用户要求补全,待复核)

状态列是项目自定义的(StatusRepository,无全局枚举),「To Do / In Progress / Done」仅为常见列名。**口径:命中 item 处于任何状态列都可关联,关联不改其状态、不改其组籍/sprint 归属**——父子关系与状态是正交维度,关联动作只写 `parent_object_id`。

| # | N 命中 item 的状态 | 行为 |
|---|---|---|
| S1 | 起始列(如 To Do) | 正常关联(A7–A9 流程),状态不变 |
| S2 | 进行列(如 In Progress) | 正常关联,状态不变;子条目行照常显示其状态徽标 |
| S3 | 终列(如 Done) | **可关联,不拦截**(默认口径);若用户拍板「终态 item 不许挂为子」,则此格改 inline 提示拒绝——**请复核此项** |
| S4 | 命中 item 所在组籍 ∈ 终态(completed/cancelled) | 可关联,item 保持原组籍不动(与 A8 换父同理,只动 parent 不动组);不加 409——0261 的 409 守卫只管「往终态组里**新建**成员」,不改挂既有成员 |
| S5 | N 未命中(任意状态维度不存在) | 走 A4:拒绝,不发请求、不新建 |

注:关联后的状态流转仍走既有看板/状态接口,本票不涉及。

### 命中 item 组籍 × 关联行为(2026-12-08 用户要求补全,待复核)

口径:**关联只改 parent,不改组籍**——组籍迁移是隐藏副作用,且与 0261 组完成门禁/处置语义纠缠;改挂已有 item 一律不碰组籍(与非目标条款一致)。父子允许不同组(现状既有语义,视图各自按自身组显示)。

| # | 命中 item 的组籍 | 行为 |
|---|---|---|
| G1 | backlog(无组籍) | 正常关联,留在 backlog |
| G2 | 另一 active/planned 组 | 正常关联,留原组;不迁移到父的组 |
| G3 | 与父同组 | 正常关联,零组籍变化 |
| G4 | 终态组(completed/cancelled) | 可关联,保持原组籍不动(= S4);0261 的 409 只管往终态组**新建**成员,不改挂既有成员 |

注:命中 item 想换组,走既有排期/看板操作,与本票无关。

### 状态×动作真值表(「添加」按 N=编号规范化结果 × T=标题)

| # | N | T | 行为 |
|---|---|---|---|
| A1 | 空 | 空 | 按钮禁用 |
| A2 | 空 | 有 | 新建(现状路径:父无子且父有自有时间线 → 先弹 spec 0139 策略弹窗;否则直接建)。组籍由后端按父派生 |
| A2注 | 非空 | 锁定 | **编号栏非空 → 标题栏立即只读变灰 + caption「编号优先:命中即关联;清空编号后按标题新建」**(拍板 C,2026-12-08)——编号与标题不共存可输入态,规则可见而非试错学习 |
| A3 | 非法(格式不符) | 任意 | 按钮禁用 + helperText `格式:项目KEY-编号`;不发请求 |
| A4 | 合法未命中 | 任意 | 点击**拒绝**:inline 红字 `未找到该编号的 item:{N}`;不发请求、不新建。注:此格按钮**保持 enable**——输入过程中不验证存在性(命中判定只用于回填标题,不用来禁用),存在性判定延迟到 click |
| A5 | 命中 = 自身 | — | 按钮禁用(前端先挡);不发请求 |
| A6 | 命中 = 当前条目的祖先 | — | 点击 → 后端 409 `不能把 item 挂到自己的后代下`,横幅显错;无副作用 |
| A7 | 命中,已是当前条目直接子 | — | 不发请求,inline 提示 `已在当前条目下`,清空两栏 |
| A8 | 命中,已挂别的父 | — | 弹确认窗「将从 `{旧父编号}` 下移到本条目下」;确认 → 关联;取消 → 无副作用 |
| A9 | 命中,无父 | — | 直接关联 |
| A10 | 编号命中后清空编号 | 保留回填标题 | 中栏恢复可编辑(标题保留,可改后新建) |
| A10注 | 非空 | 只读 | 只读条件从「命中」放宽为「编号栏非空」(拍板 C):命中回填命中标题,非命中保留已输标题但不可改 |
| A11 | 空 | 有,**父组籍 ∈ 终态** | 按钮禁用 + caption `父条目所在的组已完成,不能加子条目`;绕过前端直调 → 后端 409,不落库 |

### 非目标

- 新增端点/字段(只改 `POST /items` 在带父时的组籍派生与为它让路的守卫分支);
- 子条目多层级联展示、拖拽改挂父;
- 把「编号直达」扩到其他输入框(看板 quick-create、AppNav 跳转各有实现,不动);
- 关联时改候选 item 的组籍/sprint 归属(命中 item 保持原 sprint/backlog);
- 清理存量「completed 组 + 非终态成员」残留(交 0261/YPJ-403 的不变量与另票迁移)。

## ② 详细设计(代码级)

### 1. 新增纯函数 `web/lib/subitemNumber.ts`(可单测,范式同 `childDisposition.ts`)

- `numberPrefix(projectKey: string): string` → `projectKey.toUpperCase()`;
- `parseNumberInput(raw, prefix): NumberInput`
  ```ts
  export type NumberInput =
    | { state: "empty" }
    | { state: "invalid" }
    | { state: "ok"; number: string };
  ```
  trim + toUpperCase;空 → `empty`;含 `-` → 按 `^[A-Z0-9]+-\d+$` 校验(别的项目前缀也算合法,命中与否交 match);不含 `-` 且 `^\d+$` → 补全 `${prefix}-${v}`;其余 → `invalid`;
- `matchNumber(items, number)` → 首个 `item.number.toUpperCase() === number` 的项,否则 `null`。

### 2. 后端 `backend/api/src/main/kotlin/yangzhou/api/business/item/ItemService.kt`(`create`)

带 `parentItemId` 时:

- a) **丢弃请求 `sprintId`**:去掉「非 lead 带 sprintId → 403」对该分支的适用(组籍不再是调用方的归置动作);
- b) **组籍派生**:读父的 level-1 组籍(`memberships.findByItemObjectIdIn`);存在且组状态非终态 → `memberships.save(...) + memberHistory.recordAdd(...)`,timed 组照走 `applySprintPullSchedule`;无组籍 → 不挂(backlog);
- c) **父组终态 → `409`**「父条目在已完成组,不能加子条目」(读组状态,消息给出的组名便于定位);
- d) **跳过 `!editor` 直落看板那一步**(仅对带父的创建):否则会把子塞进最早 active 组或 S0 看板,正是要消灭的漂移;
- 无父创建:现状完全不变(403/直落看板/S0 置 onBoard 全部保留)。

判定与派生集中在 create 内一处小助手(如 `inheritParentGroup(...)`),保持 `logging/取号/状态解析` 既有顺序。

### 3. `web/app/p/[key]/i/[itemId]/hooks/useSubitems.ts`

- 入参增 `parentSprintStatus: string | null`(页面按 `sprints.find(s => s.sprintId === item?.sprintId)?.status` 传);
- state 增 `newSubNumber`、`numberHint`;派生 `numberInput`、`numberHit`;
- `createSubitem(title)`:POST body **不再传 sprintId**(仅 `title` + `parentItemId`);
- `linkSubitem(target)`:PATCH `/api/items/{target.itemId}` `{ parentItemId: itemId }` → 清两栏 + `loadSubitems()` + `reloadItem()`;
- 新增 `parentMoveTarget`/`confirmParentMove()`/`clearNumber()`;
- `addSubitem` 前置路由按真值表 A1–A11;`addSubitemWithPolicy` 的 `·原排期` 子条同样不传 sprintId(继承语义自动生效)。

### 4. `web/app/p/[key]/i/[itemId]/components/SubitemsBlock.tsx`

- 行:编号 `TextField`(width 140,placeholder=`${prefix}-`,`data-testid="sub-number"`)+ 标题 `TextField`(width 300,占位符**保持**`加一个子条目…`,`readOnly={!!numberHitTitle}`)+ `添加`;
- 按钮 disabled = (编号空 && 标题空) ‖ 编号非法 ‖ 命中自身 ‖ `parentGroupFinal`;
- `numberHint` 渲染 `Typography variant="caption"`;
- 第二 `Dialog`:标题 `移动子条目`,正文 `将从 {moveFromNumber} 下移到本条目下`,取消 / 移动(`data-testid="sub-parent-move-confirm"`)。

### 5. `web/app/p/[key]/i/[itemId]/page.tsx` + `web/lib/texts.ts`

- page 透传 `parentSprintStatus` 与新 props(接线,无逻辑);
- texts 增 `item.subNumberHint`、`subNumberNotFound: "未找到该编号的 item:{number}"`、`subAlreadyChild`、`subMoveTitle`、`subMoveConfirm`、`subMove`、`subParentGroupFinal`;格式提示复用 `nav.jump_hint`。

### 页面示意(ASCII,贴合实况)

```
┌ 子条目 ─────────────────────────────────────────┐
│ ○ Rol116-7  甲                    [To Do]        │  ← 子条目行(现状)
│                                                  │
│ [ Rol116-    ] [ 加一个子条目…      ] [ 添加 ]   │  ← 编号|标题|添加
│   未找到该编号的 item:ROL116-9                    │  ← inline 提示
└──────────────────────────────────────────────────┘
命中态:
│ [ Rol116-7  ] [ 甲(只读)            ] [ 添加 ]   │
│   已匹配 Rol116-7(清空编号可改标题)              │
父组已完成:
│ [ Rol116-   ] [ 加一个子条目…      ] [ 添加(禁) ]│
│   父条目所在的组已完成,不能加子条目              │
```

### 否决的备选

- 编号框预填 `Rol116-`:命中后要「清空改回新建」需删整段前缀,摩擦大 → 占位符 + 自动补全;
- 前端预检祖先环(遍历父链):后端 `ensureNoCycle` 已兜底且无副作用 → 只挡自身;
- 未命中回落新建:票面明确禁止静默新建 → 拒绝;
- 前端传 `sprintId`(父的):member 会 403、且留角色分支 → 改由后端派生,调用方不传;
- 子落 backlog 兜底「父在 completed 组」:父子分离且偷偷改语义 → 409。

## ③ 测试与手工验收

### 单测/组件测试(agent 编码阶段自证)

- `web/lib/subitemNumber.test.ts`(新):`1`→补前缀、`rol116-1`→大写、trim、`ROL116-`/`ROL116-a`→invalid、空→empty、`ABC-1`→ok 但 match 不中;match 大小写不敏感。
- `SubitemsBlock.test.tsx` 扩(SU7+):三控件、只读回填、禁用四规则(含父组终态)、inline 提示、移动确认弹窗回调。
- `useSubitems.test.ts` 扩:新建**不带** sprintId、命中只发 PATCH、未命中零请求、已是子零请求、换父先弹窗后 PATCH、父组终态不发请求(或交给按钮禁用)。
- 后端单测(`ItemServiceUnitTest`):带父创建 → 忽略请求 sprintId、组籍随父、父组终态 409、无父路径零变化(`!editor` 直落仍在)、父无组籍不挂组。
- 集成(`ItemApiTest` 或同族):带父 + sprintId 建 → 落在父组(响应 `sprintId` 一致);member 建子 → 200 且落父组(不再被拉进别的组);父组 completed → 409。

### e2e(只打 8082,本机不实跑)

`web/e2e/gantt.spec.ts` 增两例:①父在 sprint 加子 → 子在父 sprint;②编号直达关联 → 子条目行出现且条目总数不变。

### 手工验收(用户,dev 3001;用例落 `docs/testing/manual-cases/2026-12-08-YPJ-384.md`)

1. 输入 `1` → 回填「甲」→ 添加 → `Rol116-7` 子条目多一行,`Rol116-1` 的父变 7,总数不减(未新建);
2. 输入不存在编号 + 标题 → 提示未找到,库里无新条目;
3. 只填标题 → 新建,新条目与父同 sprint(父在 backlog → 同 backlog);**用 member 账号同一路径不得被拉进别的 sprint**;
4. 编号输自身 → 按钮禁用;输祖先 → 409 横幅,无副作用;
5. 候选已挂别父 → 确认窗带旧父编号;取消零变化;
6. 命中后清空编号 → 标题恢复可编辑;
7. 父在已完成组 → 添加禁用 + caption;直调 API → 409;
8. 无组项目(S0)、父无组籍:只填标题 → 新建不回归。

## 开放决策(已按票面/本轮拍板定)

- 角色不做分支(仅 lead 与缺省 member);`sprintId` 由后端派生,调用方一律不传。
- 编号框占位符显示前缀、不预填;命中后标题只读;未命中不回落;已挂别父弹确认;S0 不置 onBoard。
- 「父组终态 → 409」为 0261 不变量的显式兜底,不清理存量残留。
- 其余边缘(候选在别的 sprint)保持其原组籍,不迁移。

## As-built(2026-12-08)

- 后端(`98e20b33`):`ItemService.create` 带父时组籍按父派生(忽略请求 `sprintId`;viewer 403 不适用)、跳过 `!editor` 直落看板、父组终态 409(组 workflow FINAL 判定,`GroupWorkflowService` 注入);无父路径零变化。单测 4 例(ItemServiceUnitTest)+ 集成 3 例(ItemSubitemGroupApiTest:忽略 sprintId 落父组 / member 落父组不漂移 / completed 组 409);`api.http` 同步正例×2 + 负例×1。`gradle build` + 全量 `integrationTest` 绿。
- 前端(`2217a1f9`):`lib/subitemNumber.ts`(parseNumberInput/matchNumber/numberPrefix)+ `useSubitems` 扩(编号态/命中派生/linkSubitem/parentMoveTarget/parentGroupFinal)+ `SubitemsBlock` 三控件(命中回填只读、未命中红字、A8 换父确认弹窗、禁用四规则)。文案经 `texts` prop 外置(spec §5 兑现;`subNumberHint`/`subMoveConfirm` 为函数式模板)。单测 lib 8 + hook 新增 7 + 组件新增 5,全量 848 绿;`tsc`/`format:check`/ratio 13.88 绿;e2e 两例落 `gantt.spec.ts`(本机未实跑,nightly 兜底)。
- 手验待用户(dev 3001):spec §③ 手工 8 条。
- 追加拍板(2026-12-08 第二轮):①前缀维持虚占位(不动 item 直达框);②拍板 C——编号栏非空即锁标题 + caption「编号优先」;③编号/标题栏非空时显清除叉按钮;④修复 C 引入的提示吞没:numberHint 红字优先于常驻 caption(`1d91ad74`/本提交)。
- 追加修正(2026-12-08 第三轮):**预估门禁遵守 YPJ-255/spec 0159 约定「不挡、顺势录入」**——estimateRequired 项目子条目 POST 顺带缺省中档预估(resolveDefaultEstimate:defaultEstimateValue/unit → m 档 → 5day),非必填项目不附加;多级子项确认支持(同质树无层级限制,仅祖先环 409)。
- 追加拍板(2026-12-08 第三轮续):**祖先严格禁止升级为前端预检**——命中 item 在当前 item 父链上(allItems 客户端可算)→ 按钮禁用 + 红字 caption「不能把祖先条目挂为子条目」;后端 ensureNoCycle 409 仍为绕 UI 直调的最终兑底(A6 修订:原「只挡自身、祖先靠后端」作废)。兄弟互挂(3→2 下)仍合法。
- 追加修正(2026-12-08 第四轮,dev 实测):**父组终态禁用只作用于「新建」路径**——原实现把「关联已有 item」也一并禁掉,挡住终态组存量 item 被挂为子(G4 语义:关联只动 parent 不动组);现禁用规则按路径拆开(编号空 → 空标题‖终态;编号非空 → 非法‖自身‖祖先),终态 caption 仅编号空时显示。后端不变(create 带父 409 仍在;PATCH 关联不过组门)。