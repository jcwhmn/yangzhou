# 0247 — YPJ-161 父 item 完成处置流:未完成后代升为顶层(0110 模式平移 item 树)

> 来源:YPJ-161(2026-11-13 用户拍板「方案 A」;当时票面只留一行墙,2026-12-06 开工按实测场景补写票面与本节)。预估 3h。
>
> 2026-12-06 用户拍板(与 0110 组完成处置同构,但**处置方向不同**,见 §1.3):
> ① 不级联完成、不保留失真,而是**升为顶层 item 且状态不变**;
> ② 后端**严格**:父转终态时存在未完成子条目树而未确认 → 409 拒绝(前端据此弹窗);
> ③ GitHub 自动完成路径(PR merged)放行 + 活动留痕,不改子树。

## ★ 架构与契约变更(置顶,勿混在设计细节里)

- **对外 REST 契约新增字段**:`PATCH /api/items/{itemId}` 增可选 `promoteOpenChildren: Boolean = false`(缺省 = 现状行为 + 新校验)。同票改 `backend/script/api.http`。
- **语义新增**:「升为顶层」= 子条目 `parent_item_id` 置空,本次仅作为父完成处置的副作用;顺手给到通用 reparent 端点属**非目标**(避免扩大契约面)。
- **无 schema 变更**,只扩 `item_activity.kind` 白名单(V81,1 个新值)。域实体/引擎签名不变 → `domain.puml` 不动;表结构不变 → `entities.puml` 不动。

## 一、需求

### 1.1 现象与不变量

item 转终态(`statusType = FINAL`)只改自身;后代无人看管 → 「父 Done、子 To Do」失真。prod 实况 1 例:YPJ-217(甘特图第一期主票)Done,其子 YPJ-227/228 仍 To Do(存量账**不修复**,只堵新增)。

**不变量(本票唯一目标)**:经 API 完成路径进入 FINAL 的 item,其下**不存在非终态后代**。

### 1.2 行为(完成父 A 的那一刻)

| 后代形态 | 处置 |
|---|---|
| 直接子,整棵子树全终态 | 留在 A 下(历史事实,同 0106「Done 成员永不移动」) |
| 直接子,子树内含任一非终态项 | **该直接子连同整棵子树升为顶层**,状态/日期/指派/组籍一律不变 |
| 孙辈及更深 | 不单独处理——随其所在子树上移(不劈树) |
| A 自身有父 P | P 不动;A 仍是 P 的子(只动 A 的子树) |

- 覆盖一切 FINAL 目标(不限 Done):wontfix / expired 等同样适用。
- A 已是 FINAL 再 PATCH(改理由/换终态):**不再校验**(上一轮已处置),行为同今。
- 目标非 FINAL:字段无效,静默忽略。

### 1.3 与 0110(组完成处置)的对照

| | 0110 组 | 本票 item 树 |
|---|---|---|
| 去向 | 转入目标组 / 回 Backlog(逐行可选) | **统一升为顶层**(不可选,用户 12-06 拍板单一路径) |
| 未完成成员去向的合法兜底 | Backlog 天然收容(取消处置合法) | **无兜底** → 必须确认,否则 409(票面「强制如实安置」) |
| 事务 | 状态迁移 + 处置同事务 | 同 |
| 无处置需求的完成 | 无 body 直完成 | 缺省字段直完成(无阻塞子树时) |

### 1.4 范围 / 非目标

- 范围:后端校验+升顶层+留痕;web 详情页与看板两处终态迁移入口的确认弹窗;api.http;集成测试。
- **非目标**:级联完成;逐行选择去向;通用 detach/reparent 端点;reopen 回挂(子条目已升顶层,父 reopen 不恢复);存量失真数据修复;通知页弹窗(该页无 item 列表,409 文案兜底);给子条目发通知;甘特/看板/sprint/组语义任何改动。

### 1.5 验收标准

- [ ] 缺省 + 存在阻塞子树 → 409,状态与子树零改动
- [ ] `promoteOpenChildren: true` → 父 FINAL + 阻塞直接子 `parentItemId = null`(孙辈 parent 不变),同事务(任一失败全回滚)
- [ ] 全终态子树 / 无子条目 → 照常完成,不升任何条目
- [ ] 非 FINAL 目标带该字段 → 忽略,无副作用
- [ ] GitHub PR merged 自动完成父 → 放行,活动留痕中标出仍未完成的子条目编号
- [ ] 升顶层留痕:父一条(列编号)、每个被升子条目一条
- [ ] web 详情页 + 看板:终态迁移前弹窗列出将升顶层的直接子(含其随行子条目数),确认后成功、取消则不迁移
- [ ] `backend/script/api.http` 同步;本文补 As-built

## 二、详细设计

### 2.1 后端

| 位置 | 改法 |
|---|---|
| `item/ItemService.kt` `UpdateItemRequest` | 末尾加 `val promoteOpenChildren: Boolean = false` |
| `item/ItemController.kt` `update()` | 透传给 service(尾参,带默认值,既有调用点零改动) |
| `item/ItemService.update()` | 签名尾加 `promoteOpenChildren: Boolean = false`。在 `if (statusItemId != null)` 内、状态 save **之前**:`oldStatus?.statusType != FINAL && status.statusType == FINAL` 时求阻塞集 `blocking = blockingChildren(project, current)`;`blocking.isNotEmpty() && !promoteOpenChildren` → 抛 `ConflictException("父 item 下有未完成子条目:YPJ-2、YPJ-3;确认升为顶层后重试")`;有阻塞且已确认 → 状态 save 之后(既有顺序不变)`promoteToTopLevel(current, blocking, actorId)` |
| 同上私有 `blockingChildren(...)` | `items.findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(pid)` 一次取全量(与 `list()` 同口径),内存建 `parent→children`;直接子中「自身或其任一后代 `statusObjectId` 的 `statusType != FINAL`」者为阻塞(终态判据沿用 `statuses.findByProjectObjectIdOrderByPosition` 的 map,与 `finalIds` 同范式) |
| 同上私有 `promoteToTopLevel(...)` | 每个阻塞直接子:`items.save(copy(parentObjectId = null))` + `logActivity(child, "parent_promoted", "YPJ-A", "升为顶层(随父完成)")`;父一条 `logActivity(A, "children_promoted", null, "已升为顶层:YPJ-2、YPJ-3")`。**不写** `ItemStatusHistory`(状态未变),**不触发** `itemFinalize`(未进 FINAL),**不迁移组籍/看板序** |
| `V81__item_activity_parent_promoted.sql` | 照 V78 惯例只扩白名单:`drop constraint` + `add constraint ck_item_activity_kind` 加 `'parent_promoted', 'children_promoted'` |
| `github/GithubSyncService.applyEvent` | 目标 FINAL 且 `blockingChildren` 非空 → **照旧完成**,既有那条 `status_changed` 活动的 `newValue` 尾缀 `"(N 项未完成子条目仍开放:YPJ-2、YPJ-3)"`。不新增 kind、不阻断。判定逻辑抽成**纯函数**(`item/ChildSubtrees.kt` 顶层函数 `blockingChildren(items, isFinal: (UUID) -> Boolean, parentId)`),`ItemService` 与 `GithubSyncService` 各自调用——避免新服务依赖(注入 `ItemService` 有 Spring 环风险),纯函数可直接单测 |
| `backend/script/api.http` | 详情 PATCH 节补「有阻塞子树 → 409」与「promoteOpenChildren: true → 成功」两例 |

否决备选:
- **级联完成子树**(用户明确不要:状态语义被抹平,子条目可能根本没人做);
- **保留失真 + 只警告**(即 0110 组版「无 body 合法」):票面「强制如实安置」与用户 12-06 拍板都指向严格;
- **独立端点 `POST /items/{id}/actions/complete`**(像 0110 组 complete):item 的状态迁移入口本来就是 PATCH,再开一路会多一个入口 + 多一套状态迁移校验,不划算;
- **逐行 `DispositionLine`**(0110 契约照搬):用户拍板单一路径「升顶层」,逐行选择纯属多余;
- **把阻塞的每个非终态后代各自升顶层**:会把子树劈开(3.2 飞走、3 空壳留在 Done 父下),写不出稳定语义。

### 2.2 前端

**判据采用「本地预检 + 后端复验」**:blocking 集由 web 用全量 items + statuses 本地算(与后端同一条规则),后端 409 仍兜底(列表过期/第三方直调)。

| 位置 | 改法 |
|---|---|
| `web/lib/childDisposition.ts`(新) | 纯函数 `blockingChildren(items, statuses, itemId)`:返回 `{ item, openCount }[]`(直接子 + 其子树内非终态项数);`items`/`statuses` 用结构化最小类型(同 `closeReason.ts` 范式) |
| `web/components/ParentDispositionDialog.tsx`(新) | MUI Dialog,展示父标题、将升顶层的直接子行(编号/标题/状态/「及 N 个子条目随行」)、Done 子条目留下说明;按钮「取消」/「完成并升为顶层」;失败原地报错不关窗(同 CloseReasonDialog 范式) |
| `web/app/p/[key]/page.tsx` 看板 `moveTo` | 目标 FINAL 且 `blockingChildren(...)` 非空 → 先弹 `ParentDispositionDialog`;确认后:若 `shouldAsk(...)` 为真再走既有理由弹窗(把它带上 `promoteOpenChildren`),否则直接 PATCH `{statusItemId, promoteOpenChildren: true}`。409(本地算漏/竞态)按既有 error 展示并 `load()` |
| `web/app/p/[key]/i/[itemId]/page.tsx` 详情 `moveStatus` / `confirmClose` | 同结构。详情页需全量列表:让 `useSubitems` 额外返回 `allItems`(它本就 `GET /api/projects/{key}/items`,零新增请求) |
| `web/app/notifications/page.tsx` | 不改代码:409 文案原样冒出(非目标) |
| `web/lib/texts.ts` | 新增文案键(弹窗标题/说明/按钮/行文案/409 无关) |

**操作流程(状态 × 动作真值表)**

| 父 A 当前 | 目标状态 | 阻塞子树 | 前端动作 | 后端结果 |
|---|---|---|---|---|
| 任意非 FINAL | 非 FINAL | 有/无 | 直迁(不弹窗) | 迁移,忽略 `promoteOpenChildren` |
| 任意非 FINAL | FINAL | 无 | 理由弹窗(若项目要求)或直迁 | 迁移 |
| 任意非 FINAL(+项目要求理由) | FINAL | 有 | ①处置弹窗 → ②理由弹窗 → PATCH `promoteOpenChildren:true` | 迁移 + 升顶层 |
| 任意非 FINAL(项目不要求理由) | FINAL | 有 | ①处置弹窗 → PATCH `promoteOpenChildren:true` | 迁移 + 升顶层 |
| 任意非 FINAL | FINAL | 有 | 取消弹窗 | **不迁移**(零改动) |
| FINAL | FINAL | — | 理由弹窗(改理由)/直改 | 不校验子树 |
| 任意 | FINAL | 有 | 绕过前端直调 PATCH(无字段) | **409**,前端错误区显示文案 |

**页面示意(处置弹窗,详情页/看板共用)**

```
┌─ 完成「A 标题」 ─────────────────────┐
│ A 下还有 2 项未完成。完成后它们将:    │
│  · 升为顶层条目(状态保持不变)        │
│  · 各自的子条目随行保留               │
│                                       │
│  YPJ-2  In Progress   及 0 个子条目   │
│  YPJ-3  In Progress   及 2 个子条目   │
│                                       │
│ Done 的子条目(1 项)留在 A 下作为历史。│
├───────────────────────────────────────┤
│               [取消] [完成并升为顶层] │
└───────────────────────────────────────┘
```

### 2.3 测试设计

- 后端集成(`ItemApiTest` 单点节,新建 `ParentDispositionApiTest`):①缺省 409 + 树/状态零改动(查库);②确认 → 父 FINAL、阻塞直接子 parent=null、**孙辈 parent 不变**、Done 直接子仍在父下;③无子/全终态 → 正常完成;④非 FINAL 目标带字段 → 忽略;⑤回滚:同请求内后续步骤失败 → 子树不动(用非法 closeNote 之类既有校验点构造,或断言事务注解存在);⑥活动留痕两条 kind。
- 后端单测:阻塞判定纯逻辑(若抽成 `internal fun` 则加 `ItemServiceUnitTest` 用例:全终态/深层开放/删除态排除)。
- 前端:`childDisposition.test.ts`(4 例:无子/全终态/直接子开放/孙辈开放);`ParentDispositionDialog.test.tsx`(行渲染/随行计数/成功与失败两种回调)。
- 覆盖率门禁:api BRANCH 余量 33,本票新增分支须自带用例(门禁节见 `docs/agent/testing.md`)。

## 三、手工测试用例(用户 build/debug 阶段执行)

落档 `docs/testing/manual-cases/2026-12-06-YPJ-161.md`(api.http @ 8082 + web @ 3001 手工)。

| # | 步骤 | 期望 |
|---|---|---|
| M1 | 8082 造 A(+ 子 1 Done、子 2 In Progress、子 3 In Progress 且其下有 3.1 Done/3.2 To Do) | 数据就绪 |
| M2 | `PATCH /items/A {statusItemId: Done}` | 409,message 含 YPJ-2、YPJ-3;A 仍原状态,子 3 仍挂 A |
| M3 | 同上 + `promoteOpenChildren: true` | 200;A Done;2/3 parent=null;3.2 仍挂 3;1 仍挂 A |
| M4 | 活动日志(GET activity) | A:children_promoted 列 YPJ-2、YPJ-3;2/3 各一条 parent_promoted |
| M5 | web 详情页把 M1 结构改成 Done | 先弹处置弹窗(列出 2、3,3 标注及 2 个子条目);取消 → 状态不变 |
| M6 | 同上,确认 | A Done;刷新后子条目区块只剩 1;2/3 详情页无父前缀、状态未变 |
| M7 | 看板拖 A 到 Done 列 | 同 M5/M6 |
| M8 | 通知页对 A 的「推进」按钮(若存在此类通知) | 409 文案原样显示,不改数据 |
| M9 | 甘特图看 A | A 变叶行,恢复显示自有日期(§4.3 语义,非缺陷) |
## 四、As-built(2026-12-06,编码后)

与设计一致,差异仅两处,无架构偏离:

1. **判定函数所在文件**:设计 §2.1 说 `item/ChildSubtrees.kt`,实现时 ktlint(单类文件须同名)要求文件名 = 主类型,落为 `item/BlockingChild.kt`(`BlockingChild` + 顶层 `blockingChildren`)。
2. **弹窗失败语义**:设计 §2.2「失败原地报错不关窗」→ 实现为「确认即关窗,失败走页面错误条 + 重拉」;理由弹窗(CloseReasonDialog)维持原有不关窗语义。理由:处置弹窗没有输入项,重试成本低,复用弹窗内错误态反而要新增状态机。

取证:

- `gradle check --rerun-tasks` 绿(ktlint + 单测 + LINE/BRANCH 门禁);`gradle integrationTest` 全量 **390 tests / 0 failures / 0 errors**(82 类),首跑曾红 1 例 `AccessLogFilterTest`(与票无关的日志捕获偶发,已记台账 A93;单类复跑与全量复跑均绿)。
- web:`npm test` 62 文件 788 例全绿(含 coverage 阈值)、`npx tsc --noEmit` 0 错、`npm run format:check` 绿、`npm run ratio` 13.16 ≥ 8 PASS。
- 新增用例:后端集成 6(409 零改动/确认升顶层/全终态不误伤/非终态忽略/已终态不再校验/同事务回滚)、后端纯函数 6、前端 lib 5、组件 4。

未覆盖 / 待用户环境验收:

- `api.http` §22 与 web 手工用例(`docs/testing/manual-cases/2026-12-06-YPJ-161.md`)**未在本会话实跑**——无 8082/3001 运行环境确认,遵守「不猜环境」红线,留给用户 build/debug 阶段。
- **无 e2e**:详情页/看板属页面级,按 frontend-testing 口径归 e2e(可仿 `group-complete-disposition.spec.ts`);本票未加(e2e 需 8082 栈 + 固定浏览器),用户需要时另开或本票补。
- 存量失真数据(prod 1 例 YPJ-217 下 YPJ-227/228)按非目标不修复。
