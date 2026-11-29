# spec 0191 — YPJ-311 禁用成员的分配语义:候选剔除 + 「负责人已停用」chip + 启动禁止门

> 票源:YPJ-307 手测复盘(2026-11-29 拍板)。现状:禁用只拦登录/踢会话(`MemberStatus.DISABLED` 全仓仅 `AuthService` 与 `MemberService.setStatus` 两处,勘察已复核)。本票补齐分配语义,**不改禁用本身**。边界:不动 schema;门与过滤全在 api 层,**domain/引擎签名零改动 → `domain.puml` 不需同步**。

## §0 切片定位

单片垂直切片:后端(api 层候选过滤 + 流转门 + DTO 字段)→ 前端(chip×5 + 类型 + 文案)→ 测试(集成 + e2e)→ 手测落档。触达 ~13 文件,预估 3h,单会话可完,**不拆**(不足拆分阈值;前后端本就同语义一体)。

## ① 需求(票面)

- **R1 候选剔除**:指派候选(`/api/items/{id}/candidates`)不返回 `status=disabled` 成员;复职后恢复。池 = 合法指派范围(0047);无池(=全 workspace)场景同语义剔除(见开放决策 D1)。
- **R2 停用标记**:负责人为停用成员的 item,负责人 chip 旁显示「负责人已停用」chip。验收面 = 列表 / 详情 / 看板三处;实现覆盖全部 5 个同名渲染点(见开放决策 D2)。
- **R3 启动禁止**:负责人为停用成员的 item 不得流转到进行态(后端门,409 文案透传);回 To Do / 完成 / 改派不受限;复职即解。
- 全程只读 `member.status`,零数据变更、零 schema 改动。

## 勘察实锤(动工前,2026-11-29)

| 事实 | 证据 |
|---|---|
| DISABLED 现状仅两处 | `AuthService.kt:69`(登录拒)、`MemberService.kt:322-335`(setStatus+黑名单)——与票面一致 |
| 候选过滤点 | `CandidateService.candidates()` L44 `scopedMembers`(池过滤处,disable 过滤加同处) |
| 流转门先例 | `ItemService.update()`:「开工须有主」L556-564、「WIP 满」L566-570,同构;`StatusType = START/FINAL/ACTIVE`(Entities.kt:271),票面「In Progress」= `ACTIVE` |
| DTO 零成本 | `ItemDto` 已带 `assignee`/`assigneeColor`;mapper 持全量 `memberMap`(L1080,完整 Member 实体)→ 加 `assigneeDisabled` 无额外查询 |
| 前端 chip 渲染点 5 处 | `ItemsTable.tsx:140`(表格列表)/ `BoardCard.tsx:123`(看板)/ `ItemSidebar.tsx:156`(详情侧栏)/ `backlog/page.tsx:214` / `SprintItemsTable.tsx:69`;文案外置 `texts.ts` |
| 测试先例 | 集成:WIP 门 `ItemStatusHistoryApiTest:165`、候选 `CandidatesApiTest.seed()`;禁用成员走 `PUT /api/members/{id}/status`(313 fixture 实锤回 200);e2e:`item-assign.spec.ts` + helpers(`apiCreateMember`/`apiAddPoolMember`) |
| PATCH 无交互 | 指派是独立端点(`PUT /items/{id}/assignee`),PATCH 不带 assignee → 门读 `current.assigneeObjectId` 无同请求改派歧义 |

## ② 设计

### 后端(3 处)

1. **候选剔除** `CandidateService.kt`:`scopedMembers` 追加 `.filter { it.status != MemberStatus.DISABLED }`(池内外一致,D1)。
2. **启动门** `ItemService.kt` `update()`:紧邻「开工须有主」门之后加:

   ```kotlin
   // YPJ-311:负责人停用禁启动(→ACTIVE 拒;回起点/终态不限,复职即解)
   if (status.statusType == StatusType.ACTIVE && current.assigneeObjectId != null &&
       members.findByObjectId(current.assigneeObjectId)?.status == MemberStatus.DISABLED
   ) throw ConflictException("负责人已停用,请先改派后再启动")
   ```

   409 走既有 `GlobalExceptionHandler` 透传链(同 WIP 文案路径)。
3. **DTO 字段** `ItemDto` 加 `val assigneeDisabled: Boolean = false`;mapper:`item.assigneeObjectId?.let { memberMap[it]?.status == MemberStatus.DISABLED } ?: false`。

**契约增量**:仅新增响应字段,请求面零变化 → `api.http` 不动;CLI 多余字段无感。

### 前端(类型 ×3 + 文案 ×1 + 渲染 ×5)

- 类型 `assigneeDisabled?: boolean`:`p/[key]/types.ts`、`table/shared.ts`、`i/[itemId]/types.ts`。
- `texts.ts` assign 段加 `assigneeDisabled: "负责人已停用"`。
- 5 个渲染点同构改法:assignee Chip 外包 `Stack(direction="row")`,旁挂:

  ```tsx
  {it.assignee && it.assigneeDisabled && (
    <Chip size="small" color="error" variant="outlined" label={t.assign.assigneeDisabled} />
  )}
  ```

### 示意图(ASCII,贴合实况)

看板卡片(负责人行):
```
┌──────────────────────────────┐
│ ▌YPJ-42 修复登录超时           │
│  👤 zhang  [负责人已停用]      │   ← error chip,复职后消失
│  ⚑ In Progress   ☐ 3h        │
└──────────────────────────────┘
```

表格列表 assignee 格:
```
| 标题         | 负责人                      | 状态        |
| 修复登录超时  | 👤 zhang [负责人已停用]      | In Progress |
```

详情侧栏负责人区:
```
负责人
[👤 zhang  ✕]  [负责人已停用]
```

### 真值表(启动门 × chip 显隐)

迁移门(目标态 × 负责人):

| 当前态 | 目标态 | 负责人 | 行为 |
|---|---|---|---|
| START | ACTIVE | 停用成员 | **409**「负责人已停用,请先改派后再启动」 |
| ACTIVE | ACTIVE(换列) | 停用成员 | **409**(同上) |
| 任意 | START(回 To Do) | 停用成员 | 放行 |
| 任意 | FINAL(完成) | 停用成员 | 放行 |
| START | ACTIVE | 无负责人 | 409「开工前请先指派负责人」(既有门,不变) |
| 复职后 | ACTIVE | 原负责人 | 放行 |

chip 显隐:

| assignee | assignee.status | 显示 |
|---|---|---|
| 有 | DISABLED | 👤名 + error「负责人已停用」 |
| 有 | ACTIVE | 👤名 |
| 无 | — | 「未指派」淡显(不变) |

### 否决的备选

- **门进 domain/WorkflowService**:否——既有「开工须有主」/WIP 均在 ItemService api 层,同构即正确;domain 零动 → puml 零动。
- **指派端点拦停用成员**:否——票面未要求;UI 候选已剔除不可达;直调 API 留非目标。
- **chip 只改票面 3 处**:否(待 D2 拍板)——5 处同语义渲染点改 3 处会造成 backlog/sprint 表视图裸显停用负责人,视图间不一致。

## ③ 手工测试用例(dev 3001 + 8081;admin = me)

前置:admin 入池一名成员 dev3(活跃),建测试票并指派 dev3;设置中枢停用 dev3。

- [ ] 1. 候选剔除:测试票指派 popover 不含 dev3;候选其余成员正常
- [ ] 2. chip:列表 / 看板卡片 / 详情侧栏负责人旁见「负责人已停用」;backlog 与 sprint 表亦一致
- [ ] 3. 启动门:拖/移测试票到 In Progress → 409 文案可见、票未动;回 To Do 可;完成 Done 可
- [ ] 4. 复职恢复:重新启用 dev3 → chip 三处消失;候选恢复;启动放行
- [ ] 5. 回归:正常成员指派 / 启动全流程不受影响

## 自动化(e2e,只打 8082)

- 集成:`CandidatesApiTest` 追加(禁用后候选不含 / 复职恢复);item 启动门(409 / 回 START 放行 / FINAL 放行 / 复职放行)按文件内聚放既有 item 集成测试。
- e2e:`item-assign.spec.ts` 追加 2 例(候选剔除含复职恢复;启动禁止含 409 文案断言);`helpers.ts` 加 `apiSetMemberStatus`。

## 验收(= 票面五条)

- [ ] 集成测试:禁用后候选不含该成员;复职后恢复
- [ ] 三处(列表 / 详情 / 看板)显示「负责人已停用」chip;复职后消失
- [ ] → In Progress 被拒且文案透传;→ To Do / Done 不受影响
- [ ] e2e 覆盖候选剔除与启动禁止;自动化只打 8082
- [ ] 手测用例落档 manual-test-cases(开工立节)

## 开放决策(spec 过目即拍板,不另问)

- **D1 候选剔除范围**:票面写「池内」;无池(全 workspace)场景我按同语义一并剔除(禁用成员任何场景都不该进候选)。若只要池内,把过滤移进池分支即可(一行)。
- **D2 chip 覆盖 5 处** vs 票面字面 3 处:一致性优先,5 处全改(验收仍按票面三处勾)。

## 非目标

- 不改禁用本身(登录/会话拦截,0177 已有);不拦「直接指派停用成员」的 API(UI 候选已剔除,直调属超范围)
- CLI `assign` 行为不变;gantt HoverCard 不加 chip
- 不动 schema / domain / `domain.puml`(门与过滤全在 api 层)

## As-built(完工后补)

## As-built(2026-11-29)

实现与设计零偏差,D1(全场景剔除)/D2(chip×5)按放行落地。两处实施注记:①前端类型实际加在 5 个文件(设计列 3 个;backlog 页内联 Item 与 sprint/[id]/types.ts 为 tsc 实际引用面);②同分支附带 A64 处置(e2e helpers `authFetch` 401 自愈 / member.spec 成员名唯一化 / testing.md 运行纪律),非本票范围,见 `docs/planning/2026-11-29-A64-e2e-401风暴-分析.md`。验证:集成×2 + e2e×2 新绿,全量 e2e 149/149(A64 处置前后各一轮),tsc/format 绿;用户验收「自动化测试和手工测试都已通过」(M-311-1~4 全勾,归因见 manual-test-cases)。
