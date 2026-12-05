# 0247 — YPJ-161 父 item 完成处置流:未完成后代升为顶层(0110 模式平移 item 树)

> 来源:YPJ-161(2026-11-13 用户拍板「方案 A」;票面原为一行墙,2026-12-06 开工时按实测场景补写)。
>
> **2026-12-06 重写(用户手测 ROL116 后要求「完整考虑整个业务逻辑」)**:补齐语义定义、数据面、视图影响、可观测面(为什么 sprint 页没有日志)、边界与交互矩阵、开放决策;实现与 As-built 不动,证据补 ROL116 实测。
>
> 拍板原文(12-06):①不级联完成、不保留失真,**升为顶层且状态不变**;②后端**严格** 409;③GitHub 自动完成路径放行 + 留痕。

## ★ 架构与契约变更(置顶)

- **对外 REST 契约新增字段**:`PATCH /api/items/{itemId}` 增可选 `promoteOpenChildren: Boolean = false`(缺省 = 现状行为 + 新校验)。已同步 `backend/script/api.http` §22。
- **语义新增**:"升为顶层" = `item.parent_item_id → NULL`;**不引入通用 detach/reparent 端点**(那属独立契约面)。
- **无 schema 字段变更**,只扩 `item_activity.kind` 白名单(V81: `parent_promoted` / `children_promoted`)。域实体/引擎签名不变 → `domain.puml` 不动;表结构不变 → `entities.puml` 不动。

## 一、语义定义(先把词钉死)

| 词 | 定义 | 实现锚点 |
|---|---|---|
| **顶层 item** | 树根:无父条目(`parent_object_id IS NULL`)。层级由"有父/无父"表达,没有独立的"层"字段 | ADR-0002 同质树;全项目 76 条 item 本就是第 1 层 |
| **升为顶层** | 只把该条的父指针置 NULL。**不是**挂到其它 item 下——本流程不存在任何"改挂到 X"的代码路径;要挂到某条下只能显式 `PATCH {parentItemId: X}` | `promoteChildrenToTopLevel` |
| **子树** | 该条 + 其全部后代。升顶层时**只动被提升节点自身**的父指针,后代父指针保持 → 子树整体上移,不劈树 | 同上 |
| **阻塞子树** | 直接子中「自身或其任一后代非终态」者(全终态的子树留在父下作历史) | `blockingChildren`(纯函数,前后端同规则) |
| **非终态** | `statusObjectId` 对应状态 `statusType != FINAL`(含 START/ACTIVE,不限列名) | `StatusType` |
| **处置** | 用户确认「完成并升为顶层」一次性提交,与父的状态迁移**同一事务** | `ItemService.update` `@Transactional` |

### 1.1 不变量

1. 经 API 完成路径进入 FINAL 的 item,其下**不存在非终态后代**。
2. 终态子条目**永不移动**(留原父下作历史,同 0106「Done 成员永不移动」)。
3. 升顶层不改任何**非层级**属性:状态、指派、起止、预估、依赖、清单、标签、工时、活动历史、**组籍**。
4. 原子性:状态迁移与升顶层同事务,任一失败整体回滚(spec 已实测)。

## 二、行为真值表

### 2.1 后端(一次 `PATCH /api/items/{id}`)

| 父 A 当前 | 目标状态 | 阻塞子树 | `promoteOpenChildren` | 结果 |
|---|---|---|---|---|
| 任意非 FINAL | 非 FINAL | 有/无 | 任意 | 只迁移状态;**字段忽略** |
| 任意非 FINAL | FINAL | 无 | 缺省/false | 正常迁移(不产生任何提升、不写提升日志) |
| 任意非 FINAL | FINAL | 有 | 缺省/false | **409**,零改动(状态、子树、日志全不动) |
| 任意非 FINAL | FINAL | 有 | true | 迁移 + 阻塞直接子 `parent=null`(同事务)+ 两条活动留痕 |
| FINAL | 另一 FINAL / 只改理由 | — | 任意 | **不校验子树**(上一轮已处置);日志照旧 |
| 任意非 FINAL | FINAL | 有 | true 但 `promoteOpenChildren` 与实际无阻塞 | 正常迁移(`true` 幂等,不报错) |

- 409 message:`父 item 下有未完成子条目:ROL116-8、ROL116-10;确认升为顶层后重试`(前缀 = 项目 key)。
- 目标非 FINAL 时 `promoteOpenChildren` 静默忽略(不 400)——与 `closeReason` 的严格校验不同:该字段是"确认开关"而非数据。

### 2.2 入口矩阵

| 入口 | 前端弹窗 | 后端兜底 | 备注 |
|---|---|---|---|
| 看板列间移动(拖/并入 Done 列) | 处置弹窗 → (项目要求理由时)理由弹窗 | 409 | 本次实现 |
| 详情页状态下拉 | 同上 | 409 | 本次实现 |
| 通知页「推进」 | 无(无 item 列表数据) | 409 → 页面错误条显文案 | 非目标 |
| CLI / api.http 直调 | 无 | 409 | `promoteOpenChildren` 显式传 |
| GitHub webhook(PR merged 自动转 Done) | 无 UI | **放行**;活动行尾缀「〔N 项未完成子条目仍开放:…〕」 | 用户 12-06 拍板(webhook 无法反悔) |

### 2.3 重挂父(D5,2026-12-06 拍板:允许 + 必须留痕)

| 动作 | 目标 | 结果 |
|---|---|---|
| `PATCH /items/{id} {parentItemId: X}` | 父未完成 | 挂上 + `parent_changed`(old=原父编号/null,new=新父编号) |
| 同上 | **父已完成** | **允许**(编辑动作,不硬拦)+ 同一行 `parent_changed`;因此可造出「Done 父 + 非终态子」的**存量态**,由台账/审计可见,不做硬约束 |
| 清父指针(升为顶层) | — | **API 仍无通用能力**(`parentItemId: null` = 不变);只有完成处置路径会自动置空。通用 detach 归 YPJ-389/388 |

### 2.4 回收站恢复(D2,2026-12-06 拍板:自动升为顶层)

| 恢复的条目 | 其父状态 | 结果 |
|---|---|---|
| 非终态 | **FINAL** | **自动升为顶层**(parent=NULL)+ `parent_promoted`(new=「升为顶层(恢复时原父已完成)」)+ 通知负责人(同 D3) |
| 非终态 | 非终态 / 无父 | 原样挂回 |
| 终态 | 任意 | 原样挂回(历史事实) |

逐层 BFS:父被提升后变"非终态路径",孙辈随父保留,不再单独提升。恢复动作本身**不改状态**。

## 三、数据面(改哪些行、不改哪些)

| 表 | 本次是否写 | 说明 |
|---|---|---|
| `item`(`parent_object_id`) | **改** | 完成处置:每个阻塞直接子 → NULL;D5 重挂:按请求改;D2 恢复:父已完成则 → NULL |
| `item_activity` | **写** | 父:`children_promoted`(`new`=被升编号清单);子:`parent_promoted`(`old`=原父编号,`new`=「升为顶层(原父已完成,本条目脱离原父级)」/ 恢复路径「升为顶层(恢复时原父已完成)」);D5 重挂:`parent_changed`(`old`=原父编号/null → `new`=新父编号) |
| `item_group_member` / `item_group_member_history` | **不动** | 组籍与 sprint 归属不是层级;升顶层不改看板/backlog 归属(实测:8、10 仍在 Sprint 10) |
| `item_status_history` | **不动** | 状态未变 → 不写迁移行(与"子条目被完成"严格区分) |
| `notification` | **写**(D3,2026-12-06 拍板要做) | 每个被升顶层且**有负责人**的子条目给负责人一条 `parent_promoted`(操作人=自己时跳过);creator/评论者不惊动 |
| `time_entry` / `item_git_ref` / 依赖 / 清单 / 标签 | **不动** | 无层级语义 |

## 四、视图影响(升顶层之后,各页面看到什么)

| 视图 | 变化 | 不变 |
|---|---|---|
| 父 A 详情页 | 「子条目」区块只剩终态子条目(可空) | 区块、加子入口不变 |
| 被升子详情页 | 头部父编号前缀链接消失 | 标题/状态/指派/时间线/其自身子条目不变 |
| 看板 | 卡片**仍在原 sprint 列**;编号前的父前缀 chip 消失 | 列归属/排序键/分组不变 |
| Sprint 页 | 同上(成员关系未变) | 统计口径不变 |
| Backlog | 若原无 sprint,仍在 backlog;父前缀消失 | — |
| 甘特 | 父 A 若因此变叶行 → **恢复显示自有 startDate/dueDate**(SRS §4.3「父行自有日期作废,删空子孙后恢复」,既有语义非缺陷);被升条目仍是父行则照旧汇总其子孙 | 包络/排序/徽标规则不变 |
| 表格/搜索 | 行照旧,父前缀列变空 | — |
| 回收站 | 不受影响(见 D2) | — |

## 五、可观测面(为什么「sprint 的日志」里没有)

**现状:系统没有 sprint/组级活动流水。** 全库只有 `item_activity`(item 级)与 `item_group_member_history`(成员进出流水,仅组籍变更写)。组的页面只有 gantt 刻度用的 timeline(日期),没有事件日志设施。所以:

- 完成父 + 子条目升顶层,**只出现在两个 item 的活动里**(父页「活动」页签 / 子条目「活动」页签),sprint 页面**没有任何地方**能显示该事件——这是设施缺失,不是本次漏记。
- 这恰好暴露一个产品问题:用户在看板完成一张父票,期待在 sprint 视图看到"我这次完成带走了哪些子树",现在无处可看。

→ **开放决策 D1**(需拍板):是否立「组级活动流水」票(新表/视图 + 各动作埋点);在它落地前,本票不提供 sprint 侧记录。

## 六、前端交互

判据 =「本地预检 + 后端复验」:web 用全量 items + statuses 本地算阻塞集(与后端同一纯函数规则),后端 409 兜底(列表过期 / 第三方直调)。

### 6.1 流程

```
状态改到 FINAL
  ├─ 无阻塞子树 → (项目要求理由? 理由弹窗 : 直接 PATCH)
  └─ 有阻塞子树 → 处置弹窗
        ├─ 取消 → 什么都不发(状态不动)
        └─ 确认 → (项目要求理由? 理由弹窗带 promoteOpenChildren : 直接 PATCH 带 promoteOpenChildren)
              → 成功:关窗 + load() 回填
              → 失败(409 竞态/其它):关窗 + 页面错误条 + load(),重试从头
```

- 处置弹窗关闭即提交,失败不复用弹窗内错误态(理由弹窗仍保持"失败不关窗"旧语义)。
- **副作用提醒**:迁移成功后的 `load()` 会用服务端值覆盖基础字段草稿(详见 §八 D4)。

### 6.2 弹窗(详情页/看板共用)

```
┌─ 完成「A 标题」 ─────────────────────┐
│ A 下还有 2 项未完成。完成后它们将:    │
│  · 升为顶层条目(状态保持不变)        │
│  · 各自的子条目随行保留               │
│                                       │
│  ROL116-8  To Do        及 2 个子条目 │
│  ROL116-10 In Progress  及 0 个子条目 │
│                                       │
│ Done 的子条目(1 项)留在 A 下作为历史。│
├───────────────────────────────────────┤
│               [取消] [完成并升为顶层] │
└───────────────────────────────────────┘
```

### 6.3 前端文件

| 位置 | 职责 |
|---|---|
| `web/lib/childDisposition.ts` | 纯函数 `blockingChildren(items, statuses, itemId)` → `{item, openCount, subtreeCount}[]` |
| `web/components/ParentDispositionDialog.tsx` | 共用弹窗(行内随行数 + 历史说明) |
| `web/app/p/[key]/page.tsx`(看板) | `moveTo(itemId, status, promote?)` + `confirmDispose` |
| `web/app/p/[key]/i/[itemId]/page.tsx`(详情) | `moveStatus(name, promote?)` + `confirmDispose`;`useSubitems` 额外返回 `allItems`(本就取全量,零额外请求) |
| `web/lib/texts.ts` | `parentDisposition.*` 文案外置 |

## 七、非目标

级联完成;逐行选择去向;通用 detach/reparent 端点;**sprint/组级活动日志**(D1);通知子条目负责人(D3);reopen 回挂(D4);恢复父自有时间线;存量失真数据修复(prod 1 例:YPJ-217 下 YPJ-227/228);通知页弹窗;甘特/看板/组语义任何改动。

## 八、开放决策(需人拍板,不擅自动)

| # | 问题 | 现状/后果 | 备选 |
|---|---|---|---|
| D1 | 要不要**组级活动流水**? | 完成父带走的子树只在 item 活动可见,sprint 页无处可查 | (a) 立新票做表+API+UI(影响面大);(b) 只在本流程顺带写一条 membership 风格的历史行(借 `item_group_member_history` reason 白名单,需迁移);(c) 不做 |
| D2 | 回收站**恢复**子条目到已完成父下怎么办? | **已拍板 (c) 并实现**:恢复时自动升顶层(见 §2.4) | — |
| D3 | 被升子条目的负责人要不要**收到通知**? | **已拍板:要**,已实现(notification.kind=`parent_promoted`,V82 扩白名单) | — |
| D4 | 状态迁移的 `load()` **覆盖未保存草稿** | 属详情页全局保存语义问题(状态/负责人等即时保存,基础字段走 Save),与本票非同一议题 | 建议单独立票 |
| D5 | **重新挂父**到已完成父下 | **已拍板 (c) 并实现**:允许 + `parent_changed` 留痕(见 §2.3);不硬拦(编辑动作),不变量 1 由"完成路径 + 恢复路径"两道守住 | — |

## 八·五、D3 实现细化(2026-12-06 拍板后补)

- 数据:`notification`(V82 扩 kind 白名单 `parent_promoted`);每个被升顶层且有 `assignee` 的子条目一条,`old`=原父编号,`new`=「随父完成升为顶层」;`actor`=操作人。
- 收件人**只有负责人**:creator / 评论者不惊动(与 `notifyStatusChange` 的 baseRecipients 不同,此处显式收窄);操作人=负责人时跳过。
- UI:通知页标签 `t.notif.kinds.parent_promoted` = 「随父完成升为顶层」;无 action 按钮(不可一步"推进")。

## 九、实现映射(As-built 状态)

| 位置 | 实现 |
|---|---|
| `item/BlockingChild.kt` | `BlockingChild` + 纯函数 `blockingChildren(items, isFinal, parentId)`(设计要求文件名 `ChildSubtrees.kt`,ktlint 单类同名规则改此名) |
| `item/ItemService.kt` | `update()` 尾参 `promoteOpenChildren`;FINAL 且旧非 FINAL → 求阻塞集 → 缺省 409 / 确认后 `promoteChildrenToTopLevel`;public `blockingChildrenOf(item)` 供 GB 复用 |
| `item/ItemController.kt` | 透传新字段 |
| `github/GithubSyncService.kt` | 自动完成时 `openChildrenHint()` 尾缀活动行 |
| `V81__item_activity_parent_promoted.sql` | 扩 kind 白名单(两种) |
| web(§6.3 五处) | 弹窗 + 接线 |

否决备选:级联完成(抹平状态语义)/保留失真(票面「强制如实安置」)/独立 `actions/complete` 端点(多入口多一套校验)/逐行 `DispositionLine`(用户拍板单一路径)/把每个非终态后代各自升顶层(劈树)/注入 `ItemService` 到 GB(Spring 环风险,改纯函数)。

## 十、测试矩阵

| 层 | 用例 | 状态 |
|---|---|---|
| 后端集成 | 缺省 409 且零改动 | ✅ |
| 后端集成 | 确认:父终态 + 阻塞直接子 parent=null + 孙辈 parent 不变 + Done 子留父下 + 状态不变 | ✅ |
| 后端集成 | 全终态子树 / 无子条目 → 正常完成不提升 | ✅ |
| 后端集成 | 非终态目标忽略字段 | ✅ |
| 后端集成 | 已 FINAL 再改理由不校验(含事后回挂开放子) | ✅ |
| 后端集成 | 同请求后续失败 → 状态与提升整体回滚 | ✅ |
| 后端纯函数 | 6 例(无子/全终态/直接子开放/子终态孙开放/多层混合/已删不在输入集) | ✅ |
| 前端 lib | 5 例(含按编号排序、孙辈计数) | ✅ |
| 前端组件 | 4 例(行渲染/随行计数/确认取消/错误态) | ✅ |
| 端到端 | 看板/详情页两入口(需 8082 栈,未加) | ⬜ 用户手测替代 |
| 真实数据 | ROL116 两级组项目实测 | ✅ 见 §十一 |

## 十一、As-built(2026-12-06)

行为与 §一/§二 一致;与初版设计的差异两处,无架构偏离:

1. 判定函数文件名(ktlint 单类同名)→ `BlockingChild.kt`。
2. 处置弹窗失败语义:确认即关窗,失败走页面错误条(初版写的是"原地报错不关窗")。

### 后续拍板落地(2026-12-06 当日)

| 决策 | 结论 | 实现 |
|---|---|---|
| D2 恢复 | 自动升为顶层 | `promoteRestoredUnderFinalParent`(逐层 BFS) + `parent_promoted` + 通知 |
| D3 通知 | 要 | `NotificationService.notifyParentPromoted`,notification.kind=V82 `parent_promoted`,只发负责人 |
| D5 重挂父 | 允许 + 留痕 | `parent_changed`(V83 扩白名单);中文标签「父条目变更」 |

### 验证实锤

- 后端:`gradle check --rerun-tasks` 绿(ktlint + 单测 + LINE/BRANCH 门禁);`integrationTest` 全量 **390 tests / 0 failures**。首跑曾红 1 例 `AccessLogFilterTest`(与本票无关的日志捕获偶发,台账 A93;单类与全量复跑均绿)。
- 前端:`npm test` 788 例全绿(含阈值)、`tsc --noEmit` 0 错、`format:check` 绿、`ratio` 13.16 PASS。

### 真实项目实测(dev 8081 ROL116,2026-12-05 20:24:47)

两层结构:`ROL116-7(A, In Progress)` ← `8(To Do, 有子 11 Done/12 To Do)`、`9(Done)`、`10(In Progress)`。在看板把 A 移到 Done 并确认处置后,库内事实:

| 条 | 结论 | 证据 |
|---|---|---|
| A(7) | Done,活动两行:`status_changed` + `children_promoted`(new=「已升为顶层:ROL116-8、ROL116-10」) | `GET /items/{7}/activity` |
| 8 / 10 | **`parent_item_id = NULL`(独立顶层),不是任何其它 item 的子**;状态、组籍(Sprint 10)不变 | `GET /projects/ROL116/items` + `parent_promoted` 活动 |
| 11 / 12 | 仍挂 8(子树随行,未被单独提升) | 同上 |
| 9(Done) | 仍挂 A(历史) | 同上 |

→ 回应「升顶层到底是变顶层还是变成别的 item 的子」:**是变顶层(根)**;唯一仍存在父子关系的是原本就在被升节点**下面**的条目(随行子树)。

### 未覆盖 / 待用户环境验收

- `api.http` §22 与 `docs/testing/manual-cases/2026-12-06-YPJ-161.md` 未在 agent 侧实跑(无 8082/3001 环境确认)。
- 无 e2e(页面级,需 8082 栈 + 固定浏览器)。
- 存量失真 1 例(YPJ-217)按非目标不修。