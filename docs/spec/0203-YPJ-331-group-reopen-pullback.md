# 0203 — 重开组拉回散落成员:拉入对话框「曾属本组」段(YPJ-331,方案甲)

> 来源:YPJ-296 手工验收 dogfood;YPJ-328 子票③。用户已拍板**方案甲**:拉入对话框增「曾属本组(现于 X)」段人工勾选拉回。
> **语义红线(0108,不动)**:重开 = 撤销完成态、成员与历史不变——本票零自动迁移,拉回永远是用户显式动作;0108 重开确认文案一字不改。

## ⓪ 拍板点(过目时请一并确认)

| # | 断言 | 推荐 | 另案 |
|---|---|---|---|
| P1 | 候选谓词 = `removedAt ≥ 本组**首次**完成时刻`(多轮完成场景:上轮散落、本轮未再入组的票**仍出现**,如散落 A/B 后只拉回 A 再完成重开,段里 A、B 都在) | **首次完成时刻**(拉回所有散落成员;超集,漏列比多列代价高) | 最近一次完成时刻(严格票面字面,上例 B 永不可见) |
| P2 | item 已终态(在别处 Done)→ **不进段**(与主列表 backlog 桶同口径:终态不可拉) | **排除** | 不排除(段内现「Done·现于 X」噪音行) |

## 一、需求

### 1.1 行为

- 重开后的组(sprint 页)打开「拉入 item」对话框 → 新增**「曾属本组」段**:列出曾被完成处置散落的 item,每行标注现属(`现于 {组名}` / `现于 Backlog`),勾选后走既有拉回路径。
- 正常组(从未完成过的 planned/active)与 completed 组:段不出现。
- 勾选拉回 = 既有 `PUT /items/{id}/group-membership`:0201 史行(join/leave 同行 from/to)+ 0202 item 活动行「手工指派」自动落,**零新写入口**。

### 1.2 范围

- 后端:1 个只读候选端点 + ItemService 1 个小查询;**零迁移**(V78 仍最新,history/status_history 表 0201/0174 已备)。
- 前端:AddMembersDialog 加段 + sprint page 取数/去重 + texts.ts 文案外置。
- `backend/script/api.http` 同步新端点(铁律)。CLI 零改(无候选 UI);entities/domain puml 零改。

### 1.3 非目标

- 自动拉回、批量默认全选(方案甲 = 人工勾选)
- 0108 重开语义/确认文案、处置流(0106/0107)任何改动
- CLI 候选命令、单测基建(318 另票)

## 二、详细设计

### 2.1 候选判定(后端单一口径)

```
曾属本组候选(item 去重):
  episode ∈ item_group_member_history
    ∧ episode.group_object_id = 本组
    ∧ episode.removed_at IS NOT NULL
    ∧ episode.removed_at ≥ 本组首次完成时刻        ← P1(拍板点)
  ∧ item 非本组现成员(live 行排除)
  ∧ item 未删除、item 非终态                       ← P2(拍板点)
段可见门(组侧):
  ∃ group_status_history 行 to ∈ FINAL(statusType)
  ∧ 本组当前 statusType ≠ FINAL
```

- 「首次完成时刻」= `group_status_history`(0174)中本组 to∈FINAL 行的最早 `created_at`;无此行 → 空段(正常组零开销)。
- 同事务写序保证 `史行 createdAt < removedAt`(recordTransition 先于 applyDispositions),`≥` 兜毫秒边界;**不用** `removed_reason='disposition'` 谓词——pre-V77 存量行 reason 为 null,prod 未迁 V76–V78,会漏。
- 现属组解析:该 item 当前 live level-1 组(live 口径同 replaceMembership:组 statusType 非 FINAL)取组名;无 → `null` = Backlog。不用 `ItemDto.sprintName`(那是「最近历史 sprint」显示语义,backlog 票会误标现于本组)。

### 2.2 状态×动作真值表

**组状态 × 段显示**(后端门,前端只按非空渲染):

| 组当前态 | 曾完成过(FINAL 史行) | 「曾属本组」段 | 依据 |
|---|---|---|---|
| planned | 否 | 不显示 | 无史行 → 空段 |
| active | 否 | 不显示 | 同上(「正常组不显示」) |
| completed | 是 | 不显示 | 门:当前≠FINAL;且拉入按钮本就隐藏 |
| active(**重开后**) | 是 | **显示** | 主场景 |
| planned(自定义 switch-back 后) | 是 | 显示 | 亦曾完成、亦散落;拉回可用 |

**item 现状 × 是否入段**:

| item 现状 | 入段 | 行标注 |
|---|---|---|
| 完成处置回 Backlog | 是 | `现于 Backlog` |
| 完成处置入它组 B | 是 | `现于 B` |
| 重开后已被拉回(本组 live 成员) | 否 | —(主列表成员区已有) |
| 在别处已终态 | 否(P2) | — |
| 完成前被**手工**移出本组(removedAt < 首次完成) | 否 | —(非散落) |
| 只挂 release/milestone,无 live sprint | 是 | `现于 Backlog`(sprint 语义下即回池) |

**去重方向**:段优先——同时落在 backlog 桶的散落票从主列表剔除,只在「曾属本组」段出现并带标注(否则处置全回 Backlog 的主场景段会变空,违反验收 1)。

### 2.3 对话框形态(ASCII,贴合实况)

主列表 = 本组成员(预选)+ Backlog(去重后);段仅重开组且候选非空时渲染,勾选/预估补录/完成按钮全复用:

```text
┌─ 拉入 item ──────────────────────────────────────┐
│  ☑ DEMO1107-3 · 设计评审                          │
│      To Do · 👤 张三                    ← 本组成员 │
│  ☐ DEMO1107-6 · 埋点补齐                          │
│      In Progress                       ← Backlog │
│  ────────────────────────────────────            │
│  曾属本组                                ← 段标题 │
│  ☐ DEMO1107-8 · 报表导出                          │
│      To Do · 👤 李四 · 现于 Sprint 9   ← 处置入它组│
│  ☐ DEMO1107-9 · 消息中心                          │
│      To Do · 现于 Backlog              ← 处置回池 │
│                                                  │
│                                    [取消] [完成]  │
└──────────────────────────────────────────────────┘
```

段头 Checkbox = 全选/取消全选(验收轮 2026-12-01 用户追加;半选态 indeterminate,态归 page 与主列表共用 selected)。

### 2.4 改动清单

| 触点 | 改动 |
|---|---|
| `ItemGroupService.kt` | + `formerMembers(key, groupId)`:门 → 史行首完成时刻 → episodes 过滤 → `itemService.list(key)` 交集(顺带排已删)+ 排终态(用已注入的 item 状态仓库,零 ItemService 改动)/现成员 → 解析现属名 → 按 number 序返回;+ `data class FormerMemberDto(itemId, number, title, status, assignee, estimateValue, estimateUnit, currentGroupName: String?)`(null=Backlog) |
| `ItemGroupController.kt` | + `GET /projects/{key}/groups/{groupId}/former-members`,`requireMember` 读门(同 backlog/items) |
| `sprint/[id]/types.ts` | + `FormerCandidate`(= Candidate 字段 + `currentGroupName: string \| null`) |
| `sprint/[id]/page.tsx` | `openAdd` 并行取 backlog + former;backlog 按 formerIds 去重(段优先);`applyMembership` 遍历源改 `[...candidates, ...former]`;`former` state 随开窗重置;`toggleAllFormer`(验收轮追加) |
| `AddMembersDialog.tsx` | props + `former`;非空渲染段(段标题「曾属本组」+ 段头全选 Checkbox(indeterminate,验收轮追加)+ 行 secondary 追加 `现于 {name}`);`confirmApply` 缺预估过滤覆盖 `[...candidates, ...former]` |
| `lib/texts.ts` | sprintPage + `formerSection: "曾属本组"`、`formerNow: "现于 {name}"`(Backlog 时 name="Backlog",插值范式同 `startBtn`)、`formerSelectAll: "全选曾属本组"`(验收轮追加) |
| `backend/script/api.http` | + former-members GET 块(重开组拿候选 → 勾选拉回 PUT group-membership 验证链)。验收轮修正:节内先建 sprint 类型(新项目零种子类型,0100 切片B)+ 建票体 `groupId`→`sprintId`(`CreateItemRequest` 实际字段,groupId 被 Jackson 静默忽略);8082 全链回放绿 |

### 2.5 否决的备选

- **`removed_reason='disposition'` 谓词**:语义最准,但 pre-V77 存量行 reason=null(prod 未迁 V76–V78),老组重开漏列——否决。
- **复用 `ItemDto.sprintName` 标现属**:display 语义=最近历史 sprint,backlog 票会标成「现于 本组」——否决。
- **自动拉回/默认全选**:违反方案甲「人工勾选」拍板——否决。
- **候选并入既有 backlog 端点**:契约变更面大且 backlog 语义(派生桶)被污染——否决,独立只读端点。

## 三、测试

### 3.1 集成(src/integrationTest,`GroupFormerMembersApiTest`,extends AbstractApiTest;脚手架抄 GroupReopenApiTest)

1. **主链**:建组 A/start/挂 2 item/complete 带处置(1 回 Backlog、1 入组 B)→ reopen → `GET former-members` = 2 行且 currentGroupName 分别 null 与 B 名;组 B 不含对方 item 的行
2. **门**:未完成组 → `[]`;completed 组 → `[]`;完成前手工移出的 item 不在段
3. **拉回闭环**:段内勾选 → `PUT group-membership` 200 → 段内该行消失(现成员排除)、组成员数 +1、史行 join 带 from(0201 既有行为不回归)

### 3.2 手工(dev,落档 `docs/testing/manual-test-cases.md` §YPJ-331)

1. 组 A 完成处置 2 票(1 回池/1 入 B)→ 重开 → 拉入对话框出现「曾属本组」段,两票各标「现于 Backlog」「现于 Sprint X」(验收 1)
2. 勾选拉回成功:成员表/组时间线一致(join 行标注「手工指派」),item 活动行同型(0202);原组 B 成员数 −1(验收 2)
3. 正常 active sprint(未完成过)→ 无该段
4. 0108 重开确认文案不变(「成员与历史不变」原句)
5. 终态票(在别处 Done)不出现在段内(P2)

(As-built 完工后补 ⑦。)

## ⑦ As-built(2026-12-01,#305 合并留痕)

- **合并**:PR #305 squash main `79785794`;远端分支删、本地 `feat/YPJ-331-reopen-pullback` 保留。**与 spec 零语义偏差**:P1(≥首次完成时刻)/ P2(排终态)按拍板推荐落地;2.4 原列的 `ItemService.finalStatusObjectIds` 未另建——终态过滤用 ItemGroupService 已注入的 item 状态仓库直取(验收轮已把 2.4 改写为实况)。
- **验收轮追加**:①段头全选 Checkbox(indeterminate,态归 page `toggleAllFormer`,与主列表共用 `selected`);②api.http 第 27 节修正——新项目零种子类型(spec 0100 切片B)需节内先 `POST group-types`,建票体字段 `groupId`→`sprintId`(`CreateItemRequest` 实际字段,groupId 被 Jackson 静默忽略致票不入组);根因与 8082 全链回放绿见台账 A72。
- **验证**:`GroupFormerMembersApiTest` 2/2;`itemgroup.*` 全包回归绿;`api.http` 27 节 8082 回放全绿(回放/复现残留项目 PBT901/PBR771/PBR772 已清场);`gradle build` / tsc / ktlintFormat / format 绿;用户自动化 + dev 手测 M-331-1~5 全过(2026-12-01)。
- **顺带发现未立票**:主流程 api.http ~738/754/779「建票直入 sprint」块 `groupId` 静默失效(其中「无预估直入应 409」实为空调过)——台账 A72,建议下届开票;`GroupHistoryLog` 重复 key(0175,三届连提)仍未立。
