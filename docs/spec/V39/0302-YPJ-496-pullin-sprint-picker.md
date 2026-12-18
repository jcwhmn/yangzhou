# spec 0302 — YPJ-496 拉入看板:多 active sprint 弹组选择器

> item:YPJ-496(拉入看板:多 active sprint 时恒挂最早组,应弹组选择器)· 状态:In Progress · V39
> 日期:2026-12-16 · 分支:`feat/YPJ-496-pullin-sprint-picker`(基于 main `30272d27`)

## 1. 需求与范围

有组项目「拉入看板」时,若存在多个并行 active sprint(V37/V39 双 active 实锤,YPJ-116 rollover 支持并行),系统现恒挂**最早** active(`boardMembershipInternal` 的 `firstOrNull { status == "active" }`),用户意图被代选(YPJ-489 实锤:意图 V39 被推入 V37)。本票:多 active 时前端弹组选择器,由用户拍板归属。

**范围内:**
- 后端 `PUT /items/{id}/board-membership` 请求体加可选 `groupId`(additive 契约变更,向后兼容:缺省语义不变);
- 前端 backlog 页拉入入口:多 active → 复用 `SprintPickDialog`(文案「放入哪个组」,同 S1m 新建 item 先例);选中后带显式 `groupId` 调既有端点。

**非目标:**
- 缺省改「400 要求显式 groupId」——**保持缺省向后兼容**(票面待拍板项,取票面建议;CLI / api.http / 建号直落等既有调用方零变化);
- 新建 item 的 S1m 流程(已有,不动);单 active / 无 active / S0 无组项目(现状零变化);
- 退板路径(onBoard=false)零变化。

## 2. 影响面清单(五列,development.md 硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | UI:backlog 页「拉入」按钮(唯一拉入入口);不受影响的既有调用方:`page.tsx` 建号直落、e2e setup(`board-membership.spec.ts` / `board-order.spec.ts` / `close-reason.spec.ts` / `item-prev-next.spec.ts` 直调 PUT)、api.http——均不传 `groupId`,缺省语义不变。CLI `items assign` 走 group-membership 端点,无关 |
| 数据面 | `item_group_member` 写入(同现状,仅目标组可能不同);`member_history.recordAdd` 不变;无 schema / 迁移变更;无存量脏数据问题 |
| 视图 | backlog 页拉入行为变化(多 active 弹窗);看板列出现票(同现状);其它视图零变化 |
| 可观测面 | `logMembershipActivity`(Backlog → 组名)已有,显式 `groupId` 路径同样走同一行,无新事件;组时间线事件源不变 |
| 反向操作 | 退板(清标记+移出)不变;选错组 → 退回 Backlog 再拉(重拉走同一弹窗)即撤销;FINAL 组拒绝挂(既有 409)在显式路径同样生效 |

## 3. 详细设计(代码级)

### 3.1 后端(additive)

`backend/api/src/main/kotlin/yangzhou/api/business/itemgroup/ItemGroupService.kt`:

- `BoardMembershipRequest(val onBoard: Boolean)` → 加 `val groupId: UUID? = null`;
- `boardMembershipInternal` 的 `onBoard && l1 != null` 分支:`request.groupId != null` 时以显式组替代自动选取:

```kotlin
val target =
    if (request.groupId != null) {
        val g = groups.findByProjectObjectIdAndObjectId(item.projectObjectId, request.groupId)
            ?: throw NotFoundException("group 不存在")
        if (g.type != l1) throw BadRequestException("groupId 非本项目 level-1 sprint 组")
        if (g.status in workflow.finalStatusNames(typeOfPid(item.projectObjectId, l1)))
            throw ConflictException("组已完成,不能指派")
        if (g.status == "planned") startGroup(g) else g   // 弹窗只列 active,planned 兜底同自动路径语义
    } else {
        l1Groups.firstOrNull { it.status == "active" } ?: /* 现状不变 */
    }
```

- 其余(rows 判重、recordAdd `addedReason="board"`、`applySprintPullSchedule`、活动日志)原样复用,显式路径不另起炉灶;
- `boardMembership`(带门端点)签名不变,Request 透传。

同步 `backend/script/api.http`(REST 改动硬规矩):board-membership 加显式 `groupId` 示例。

### 3.2 前端(仅 backlog 页)

`web/app/p/[key]/backlog/page.tsx`:

- 页面加载时并行拉 `level1TypeKey(key)` + `listSprints(key)`(既有 `web/lib/sprints.ts` 帮手),派生 `activeSprints = sprints.filter(type==l1 && status=="active")`(与 `useBoardData` 的 activeGroups 同源语义;拉取失败静默降级为「不弹窗走缺省」——选择器是锦上添花,不能挡拉入);
- `pullToBoard` 改为:`activeSprints.length > 1` → 暂存 itemId、开 `SprintPickDialog`;否则照旧直调(单 active / 无 active / 无组项目零变化);
- onPick → `PUT board-membership { onBoard: true, groupId }`,成功关窗刷 backlog;onClose(取消)→ 清暂存,不动;
- 缺预估补录对话框(SRS 途径②)与选择器可先后出现:补录提交重试拉入时同样过选择器判断(pending itemId 复用)。

否决备选:①后端 400 要求显式 groupId(票面拍板弃);②新建通用 PullGroupDialog(已有 SprintPickDialog 纯展示组件,直接复用零新增);③backlog 页改用 `useBoardData`(它拉全量 board+items,backlog 页只要 sprints,过重)。

### 3.3 状态×动作真值表(有组项目,backlog 页「拉入」)

| active l1 sprint 数 | 用户动作 | 行为 |
| --- | --- | --- |
| 0(有 planned) | 点拉入 | 现状:挂最早 planned 并激活,零变化 |
| 0(无 planned) | 点拉入 | 现状:409「无 active/planned sprint 可挂」,零变化 |
| 1 | 点拉入 | 现状:直挂唯一 active,零变化(不弹窗) |
| ≥2 | 点拉入 | 弹「放入哪个组」(SprintPickDialog,列出全部 active) |
| ≥2 | 弹窗中选组 | `PUT {onBoard:true, groupId}` → 票入所选组 |
| ≥2 | 弹窗取消/关窗 | 不动,停留 backlog |
| ≥2,票已在某 active | 选另一组 | 替换归属(既有 replaceMembership 语义:删旧行挂新行) |
| ≥2,票已在所选组 | 选同组 | 幂等(后端 rows 判重跳过) |
| 任意,所选组 planned | 选组 | 自动激活后挂(同自动路径) |
| 任意,所选组 FINAL | — | 前端不列(弹窗只列 active);直调后端 409 |
| 无组项目(S0) | 点拉入 | 现状:置 onBoard 标记,零变化 |

### 3.4 示意图(ASCII)

```
Backlog 页
┌──────────────────────────────────────────────┐
│ Backlog                    [拉入] [拉入]      │
│ ── 待办 ────────────────────────────────────  │
│ │ YPJ-489 修日历视图        [拉入] │          │
│ └────────────── 点「拉入」 ──────┘             │
│        │ active sprint 数                      │
│   ≤1 ──┼──────────▶ PUT {onBoard:true}  (现状) │
│   ≥2 ──┘                                       │
│      ┌── SprintPickDialog ──────────┐          │
│      │  放入哪个组                    │          │
│      │  [ V37 Calendar视图 ]          │          │
│      │  [ V39 缓冲区        ] ◀─ 选   │          │
│      └──────────────────────────────┘          │
│             ▼                                  │
│      PUT {onBoard:true, groupId:<V39>}         │
│      → YPJ-489 进看板 V39 列                    │
└──────────────────────────────────────────────┘
```

## 4. 手工测试用例(落档 `docs/testing/manual-cases/2026-12-16-YPJ-496.md`)

1. 双 active 项目:backlog 拉入 → 弹「放入哪个组」,选后组 → 票进所选列(主路径,对应验收①);
2. 单 active 项目:拉入直挂不弹窗(回归);
3. 无 active 有 planned:拉入激活 planned(回归);
4. 弹窗取消:票留 backlog;
5. S0 无组项目:拉入置标记(回归);
6. api.http:board-membership 缺省(回归)+ 显式 groupId(新增)。

## 5. 自动化测试

- 后端 `BoardMembershipApiTest`(:api integrationTest):双 active + 显式 groupId → 挂所选;显式非 l1 组 → 400;显式不存在组 → 404;缺省不传 → 最早 active(回归);
- 前端 vitest(backlog 页):双 active → 弹窗渲染、onPick 带 groupId 调 PUT;单 active → 不弹窗直调(动测试前必读 skill `frontend-testing`);
- e2e:`board-membership.spec.ts` 增双 active 选择器用例(验收清单对应)。

## 6. 开放决策

- ~~缺省语义~~:保持「最早 active」向后兼容(票面建议,取之;若用户拍板改 400 再改)。

## As-built

(完工后补)
