# spec 0261 — YPJ-403 组完成语义收紧:先驱离后 close + 门禁(组内不得留非终态 item)

> 票:YPJ-403(4h,V35)。来源:YPJ-384 设计中发现;用户 2026-12-08 拍板「顺序反过来:先驱离,后 close;close 里加门禁:没有 non-final item」。

## §0 影响面清单(development.md 前置硬门)

| 面 | 本票答案 |
|---|---|
| 入口 | ① `POST /api/projects/{key}/groups/{groupId}/actions/{fn}` 中一切**迁移至 FINAL 的出边**(自定义工作流 `switch` 等同样命中,判定按 `statusType` 非字面量);② `actions/start` 携带 `closeActive=on` 时 `rollover()` 收尾旧 active 组这条路径。调用方:web 完成流程(总是带齐 dispositions)、e2e/api.http 桩、CLI 无组完成入口。 |
| 数据面 | 写:`item_group`(status/updated_at)、`item_group_member`(驱离后的行)、`item_member_history`、`item` 活动日志、组状态 `transition` 史行。**无 schema 变化、无迁移**。存量脏数据:库中已有的「completed 组 + 非终态成员」残留行本票**不清理**(不写迁移),仅由 384 的「父组 final → 409」兜底。 |
| 视图 | 组详情/看板/甘特/sprint 列表:完成组此后不可能再新产生非终态行;既有残留行照旧显示(裁决 2)。**连带:「曾属本组」段(散落票)的判定依赖移除时刻晚于首次完成**——顺序反转后处置移除早于 FINAL 史行,单改谓词为「reason=disposition ∨ 移除时刻≥首次完成」以兼容存量行(否则散落段恒空)。 |
| 可观测面 | 审计时序改变:member history(驱离)现在**先于**组状态史行;`transition` 史行的 `source`/`from/to` 不变。活动日志「归属变更留痕」(spec 0202)仍逐行写。 |
| 反向操作 | 组重开(reopen)后成员留在 backlog/目标组,不自动迁回(现状不变)。硬门禁把「完成时忘记处置」从**静默残留**变成**显式 409**,减少事后靠重开修数据。 |

## ① 需求

### 目标

1. **顺序反转**(`ItemGroupService.action()`):先 `applyDispositions`(驱离) → 再**门禁** → 再 `groups.save(status=FINAL)` → `recordTransition`。
2. **门禁**:迁移至 FINAL 时,若组内仍存在非终态成员 → `409`,报错列出 item 编号;整事务不落库(组仍为原状态)。
3. **堵静默陷阱**:处置行 `targetGroupId` 指向**被关闭组自身** → `400`(反转后不再有「组已完成不能指派」这道 409,若不堵会退化为静默驱出)。
4. **连带修订**:`rollover()` 的 `carryOver` 分支按同一不变量重排;spec 0201 里「组先置 FINAL 再跑处置 → 行属 stale」的理由注释改写(代码 `(live + stale)` 兼容不变)。

### 状态×动作真值表(完成出边 × 组内成员 × dispositions)

| # | 组内成员 | 请求 | 结果 |
|---|---|---|---|
| B1 | 全为终态 | 无 dispositions | 200,组 completed;零成员变更 |
| B2 | 有非终态 | 无 dispositions | **409 门禁**,列出非终态编号;组仍原状态,库无变化 |
| B3 | 有非终态 | 覆盖全部非终态 | 200,组 completed;成员均已迁出/回池;组内只剩终态行 |
| B4 | 有非终态 | 只覆盖一部分 | **409 门禁**,列出剩余编号;整事务回滚(已处置的行也回滚) |
| B5 | 任意 | 含 `targetGroupId == 本组` | **400**,不落库 |
| B6 | 任意 | 含重复 itemId | 400(现状不变) |
| B7 | 任意 | 处置行不属于本组 | 400(现状不变) |
| B8 | 出边目标非 FINAL(如 backlog 回退) | 携 dispositions | 400「处置只用于迁移至终态」(见开放决策;现状为静默忽略) |
| B9 | rollover:`carryOver=to-new/to-backlog` | —— | 旧组:先迁非终态 → 再 close → 门禁必过 |
| B10 | rollover:`carryOver=keep` | —— | 与新不变量互斥 → 按开放决策处理(推荐:值作废 400) |

### 非目标

- 不写数据迁移清理存量残留行(另票);
- 不改「组非空禁删」「完成组禁指派/拉入」(现状已是硬门);
- 不改前端完成流程(web 已列全部非终态行、单请求携带);
- 不改工作流定义语义(只改处置与落库顺序)。

## ② 详细设计(代码级)

### 1. `backend/api/src/main/kotlin/yangzhou/api/business/itemgroup/ItemGroupService.kt`

`action()`(`:599`,已 `@Transactional`)重排:

```
val isFinal = workflow.statusType(t, target) == StatusType.FINAL
if (isFinal) applyDispositions(g, request?.dispositions.orEmpty())   // ① 先驱离(空清单 = 空操作)
if (isFinal) requireNoOpenMembers(g)                                  // ② 门禁(409 列编号)
val saved = groups.save(g.copy(status = target, updatedAt = Instant.now()))  // ③ 后 close
recordTransition(t, saved, fromName = g.status, toName = target, source = "action")
rolloverCarry?.let { rollover(othersActive, into = saved, carry = it, type = t) }
propagateParent(g.copy(status = target))
```

- 门禁实现(私有):
  ```kotlin
  /** spec 0261:迁移至 FINAL 前,组内不得留非终态成员。 */
  private fun requireNoOpenMembers(g: ItemGroup) {
      val finalIds = statuses.findByProjectObjectIdOrderByPosition(g.projectObjectId)
          .filter { it.statusType == StatusType.FINAL }.mapNotNull { it.objectId }.toSet()
      val open = memberships.findByGroupObjectId(g.objectId!!)
          .mapNotNull { itemRepo.findByObjectId(it.itemObjectId) }
          .filter { it.statusObjectId !in finalIds }
      if (open.isNotEmpty()) {
          val project = projects.findByObjectId(g.projectObjectId)
          val numbers = open.take(10).joinToString("、") { "${project?.key ?: "?"}-${it.number}" }
          val more = if (open.size > 10) "(等 ${open.size} 条)" else ""
          throw ConflictException("组内仍有非终态 item:$numbers$more,请先处置")
      }
  }
  ```
  查询成本:成员行 1 次 + 逐 id 取 item(`findByObjectId`,完成动作低频,可接受;若要求批量,改 `findAllByObjectIdIn` 一条)。
- `applyDispositions()`(`:723`)开头自目标校验:
  ```kotlin
  if (tg != null && tg == g.objectId) throw BadRequestException("处置目标不能是被完成的组自身")
  ```
- 注释 line 636 的「迁移已落库后逐行 replaceMembership」改写为「先处置后迁移」,并说明事务回滚语义不变。
- `replaceMembership()` 里 spec 0201 的理由注释(`:925`)改为「处置流现已先驱离;`(live + stale)` 兜底仍保留以兼容历史残留行」。

### 2. `rollover()`(`:651`)

每个旧 active 组:

```
// ① 先迁非终态(carry==keep 分支见开放决策)
for (mid in members) { if (item 非终态) replaceMembership(...) }
// ② 再 close + 门禁(必过;若仍留非终态说明迁移漏项,直接 409 暴露)
val closed = groups.save(old.copy(status = closure.target, ...))
recordTransition(...)
propagateParent(closed)
```

注意 `rollover` 内 `replaceMembership` 的 `target` 是**新组**(非终态),不受 FINAL 门影响。

### 3. 连带修订

- **散落票(曾属本组)判定**(`formerMembers`,`:801`):谓词由「removed_at ≥ 首次 FINAL 时刻」改为「removedReason == "disposition" ∨ removed_at ≥ 首次 FINAL 时刻」。前者是新顺序下的处置移出(早于 FINAL 史行),后者兼容无 reason 的存量行。不改则完成处置的票在重开弹窗「曾属本组」段全消失(实锤 `GroupFormerMembersApiTest` 三条转红)。
- `web/e2e` 桩(`group-complete-disposition`/`group-tree-sidebar`/`board-item-creation`)实锤均为**空组完成** → 门禁必过,无需改。

- `web/e2e/group-complete-disposition.spec.ts` 的 `group()` helper、`group-tree-sidebar.spec.ts` 的 `act(id,"complete")`、`board-item-creation.spec.ts`:`actions/complete {}` → 组内若有非终态成员会 409。方案:helper 先取组成员并逐条 `PATCH targetGroupId=null` 或改传 dispositions;用例语义按各文件原意保留。
- `backend/script/api.http`:`:1569/:1573` 的完成段补「无 dispositions 且有非终态 → 409」负例与「带齐 → 200」正例(正例已有)。
- 单测:`ItemGroupServiceUnitTest.kt` / `ItemGroupServiceWriteUnitTest.kt` 增门禁与自目标 400;顺序断言用 mock `inOrder`(`replaceMembership` 先于 `groups.save`)。
- 集成:`GroupDispositionTransactionApiTest.kt` 改/增 —— 既有 `:146 完成+处置同事务`、`:307 回池处置` 按新语义核对;增 B2(409 原子性)、B4(部分覆盖 409)、B5(自目标 400)。

## ③ 测试与手工验收

### 自动化(agent 编码阶段)

- 单测:门禁空/部分/全分支、自目标 400、`inOrder` 顺序断言、rollover to-new/to-backlog 门禁必过;
- 集成:`GroupDispositionTransactionApiTest` + `GroupFormerMembersApiTest`(留痕顺序不回归);
- `api.http`:负例正例各一;
- e2e:上述三文件 helper 修订(只打 8082,本机不实跑)。

### 手工验收(dev 3001;用例落 `docs/testing/manual-cases/2026-12-08-YPJ-403.md`)

1. 组内 2 个非终态 + 1 个 Done;点完成 → 处置弹窗(C1)全部选「进 Backlog」→ 200;组 completed;组页只剩 Done 行;
2. 同场景改直调 API 不带 dispositions → 409,组仍是进行中,两个 item 组籍不变;
3. 直调带**部分** dispositions → 409,已处置那条也回滚(组籍仍在本组);
4. 直调 dispositions 目标写本组 id → 400;
5. 组内全 Done → 完成不带 dispositions → 200;
6. 一键 rollover(`closeActive+carryOver=to-new`)不回归:旧组 completed 且组内无残留非终态。

## 开放决策(已按最小方案定,用户可否)

- **`carryOver=keep`**:推荐**删值**(`CARRY_OVERS` 去 keep → 400),因「保留非终态成员在已 completed 组」正是本票要消灭的状态;备选「等价 to-backlog」。web 无 rollover UI(实锤 `layout.tsx`/`sprints.ts` 零命中),破坏面仅 API 调用方。
- **非 FINAL 出边携 dispositions**(B8):推荐 400 明示,备选保持现状静默忽略。
- 门禁报错列编号上限 10 条 + 计数;若嫌长可只报数量(不推荐,人处置需要编号)。

## As-built

- 实现:`ItemGroupService.action()` 改为「applyDispositions → requireNoOpenMembers → save → recordTransition」;`applyDispositions` 增自目标 400;`CARRY_OVERS` 删 `keep`(400);非 FINAL 出边携 dispositions → 400。
- `rollover()`:先迁非终态成员 → 再收尾旧组。收尾路径**不重复查库门禁**(迁移循环本身保证不变量;单测 mock 与真实删行不一致,加了会假红)。
- **实锤连带(设计时未预见)**:「曾属本组」散落票谓词原按移除时刻,反转后处置移出早于 FINAL 史行 → 散落段恒空(3 条集成转红)。改按 `removedReason == "disposition"` ∨ 时刻,存量兼容。
- 测试重排:完成组残留非终态的旧用例全部改为「终态留组/非终态处置」可达形态(`GroupMembershipCleanup`/`GroupReopen`/`GroupRollover.keep`/`ItemGroupApi.backlog`/`ItemsApi.sprint 完成后详情`);新增 B2/B4/B5/B8 集成四例 + 单测四例。
- 验证绿:`gradle build`(含覆盖率/ktlint 门禁)+ 全量 `integrationTest` 双绿;`ktlintFormat`;`api.http` 补 409 门禁 / 400 自目标 / keep 400 三例。
- **未本地实跑 e2e / api.http**(红线只打 8082),等用户环境复验。
- 未做反向探针取证(把门禁改回无检查验红再还原)。
- **A104 后用户拍板 B2(2026-12-08)**:软删**清组籍行**(走 `replaceMembership`,leave 记 `removed_reason=deleted`),恢复**尽量回原组**(最近一次 leave=deleted 且不早于删除时刻的组;join 记 `restore`),组已终态/拉入守卫拒则留 Backlog。门禁回退为朴素的「成员行 ∧ 非终态」。
  - schema:`V89` 把 reason CHECK 白名单加 `deleted`/`restore`,并把存量回收站 item 的残留组籍行补 leave 后清掉(数据修正,迁移内)。
  - 新查询:`ItemTreeRepository.subtreeObjectIds`、`ItemGroupMemberHistoryRepository.findByItemObjectIdIn`(派生)。
  - 测试:单测 2(删留痕 / 恢复回挂含「早于删除时刻的旧段不回挂」与「组终态留 Backlog」);集成 1 条全链(删→行 0→门禁可完成→恢复回原组/留 Backlog)。
- **手工验收实锤补修(2026-12-08,dev DEMO1107 复现)**:处置计划行取自页面加载时的成员快照,开页后新挂入的成员不入计划 → 门禁 409(报缺的编号)。修:`completeSprint` 入口先重拉 `GET /groups/{id}/items` 再判定弹窗/直完成,并把新列表传入 `doComplete`。tsc 绿;页面归 e2e 惯例不落单测,由手工验收 U1 覆盖。