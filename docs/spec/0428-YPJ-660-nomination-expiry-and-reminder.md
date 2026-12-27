# 0428 — 提名过期、作废与待提名兜底提醒

> YPJ-660(spec 0422 S4 切片)。上游真相源:`docs/spec/0422-YPJ-656-nomination-and-roles.md`(§5.1/§5.3/§5.4/§6.4/§6.8)。
> 本票只做「票在无人回执时怎么收场」,不动 S2 已交付的提名主链(建提名/接受/拒绝/撤回)。

## 0. 影响面清单

| 面 | 变化 |
|---|---|
| 迁移 | `V119__nomination_lifecycle.sql`:扩 `nomination.reason`、`item_activity.kind`、`item_activity.reason`、`notification.kind` 白名单(**无新表**) |
| 后端 | `NominationService`(查询期惰性过期 / 作废入参 reason)、新增 `NominationCleanup`(作废单点,供 ItemService/MemberService/ProjectMemberService 复用)、新增 `NominationReminderService` + `NominationReminderScheduler` |
| 端点 | **无新增/无签名变更** → `backend/script/api.http` 不动 |
| 前端 | 通知中心 409 `NOMINATION_EXPIRED` 文案 →「提名已过期,请到票面重新提名」;新增 kind 文案 `nomination_reminder` |
| 测试 | 单测(clock 注入)覆盖 §2/§3/§4 真值表;集成测试 1 条(过期后 accept 409);e2e 1 条(过期→提示重提) |

## 1. 现状实锤(开工日 main)

- S2 已落:`NominationService.accept/decline/cancel` 三处**动作期**惰性过期(`expireLazy` 走 `REQUIRES_NEW`,写 `expired` + `nomination_expired` 留痕 + 通知提名者);`cancelPendingForItem` 支持 `claimed`/`reassigned`;accept 作废同票其它 pending 用 `superseded`。
- **缺口 1**:`list` / `listByItem` / `listByProject` 纯读路径不过期 → 通知中心(`/api/nominations?mine=nominee&status=pending`)的「接受」按钮在过期后仍常驻,直到用户真去点才 409。
- **缺口 2**:`nomination.reason` CHECK 只有 `claimed|reassigned|superseded`;`item_activity.reason` 同白名单 → 终态/软删/成员停用导致的作废无法区分原因。
- **缺口 3**:无「无 owner 超时提醒项目 lead」的兜底。
- **缺口 4**:票转终态、软删、成员停用、成员移出项目均不作废 pending 提名(票没了/人没了,提名仍 pending 到 48h 自然过期)。

## 2. 查询期惰性过期(不引入常驻扫描任务)

`list` / `listByItem` / `listByProject` 读到的行里,`status=pending ∧ expires_at < now` 的先落 `expired`(同一 `expireLazy`:写库 + `nomination_expired` 留痕 + 通知提名者),再返回结果集(状态按 `expired` 呈现)。

| 触发点 | 是否过期写库 | 说明 |
|---|---|---|
| accept / decline / cancel | 已有(动作期) | 保持不动,409 `NOMINATION_EXPIRED` |
| list / listByItem / listByProject | **本票新增** | 惰性,读时顺手收;读挂掉不影响流程(状态仍可从表恢复) |
| 常驻定时扫描 | **不做** | spec 0422 §6.4「优先惰性,零常驻任务」 |

- 过期写库继续走 `REQUIRES_NEW`(读事务是 `readOnly`,不能吞写)。
- 留痕 actor = 触发本次读的当前成员(系统动作无人工来源时落该读者,与 S2 动作期一致)。
- 过期后**可重提**:唯一索引 `uq_nomination_pending` 只覆盖 `status='pending'`,新提名不受历史 expired 行影响(集成测试断言)。

## 3. 作废真值表(reason 区分)

| 场景 | reason | 触发点 | 通知 |
|---|---|---|---|
| 票被认领 | `claimed` | ItemService.assign(self) | 提名者(已有) |
| 票被改派 | `reassigned` | ItemService.assign(他人/force) | 提名者(已有) |
| 接受时的其它 pending | `superseded` | NominationService.accept | 各提名者(已有) |
| 提名者本人撤回 | `superseded`→**不改**(撤回是主动,不留 reason) | NominationService.cancel | 被提名者(已有) |
| 票转终态(非终态→终态) | `item_closed` | ItemService 状态迁移 | 提名者 |
| 票软删(含子树) | `item_deleted` | ItemService.delete | 提名者 |
| 被提名者账号停用 | `nominee_disabled` | MemberService.setStatus(disabled) | 提名者 |
| 提名者账号停用 **或** 被移出项目 | `nominator_removed` | MemberService.setStatus(disabled) / ProjectMemberService.remove | 被提名者 |
| 到期 | (status=`expired`,无 reason) | §2 惰性 | 提名者(已有) |

- 终态票 reopen(终态→非终态)**不恢复**提名(spec 0422 §6.8 已定,本票断言)。
- 作废单点:`NominationCleanup.cancelByItem(item, reason, actor)` / `cancelByMember(memberObjectId, actor)`;`NominationService.cancelPendingForItem` 改为委托前者(行为/留痕/通知不变)。
- `cancelByMember` 双向:作为 nominee 的行 → `nominee_disabled`;作为 nominator 的行 → `nominator_removed`。项目侧移出只处理「作为 nominator」的该**项目内**行;被提名者被移出项目不改状态(其 accept 已 403,到期自然收口)——见 §7 开放问题。

## 4. 待提名兜底提醒(只提醒,不自动提名)

| 项 | 值 |
|---|---|
| 候选票 | `assignee is null` ∧ 未软删 ∧ 非终态(`close_reason is null`)∧ **已进入工作范围**(`start_date`/`due_date` 非空 ∨ `on_board`) |
| 计时起点 | `item.created_at`(票存在至今仍无人持有) |
| 阈值 | 项目工作日历折算后的 **N 工作小时**(默认 24),`yangzhou.nomination.remind-hours`;缺省全天窗项目 = 24 墙钟小时 |
| 收件人 | 该项目 `member_role.role='lead'` 的成员(不含票的 actor 概念,系统动作) |
| 频率 | 定时任务,**5 分钟**一次(`yangzhou.nomination.remind-interval-ms`,默认 300000),可 `remind-enabled=false` 关 |
| 去重 | 每票**只提醒一次**:`item_activity` kind=`nomination_reminder` 存在即跳过(该行同时充当留痕) |
| 不做 | 不自动提名、不写 nomination 行、不动 assignee、不占 WIP |

why 候选票要「已进入工作范围」:**无**此条件的读法是「所有无人持有的非终态票」,Backlog 里积压的票会在建票 24h 后各发一条给 lead,等于把提醒变成噪音。本票取窄读法并请人复核(§7-1)。

实现:`NominationReminderService.remindUnowned()`(`@Transactional`,先按 `now - N*3600` 墙钟切一刀做**超集**筛选,再逐项目用 `WorkdayCalculator.hoursBetween` 精确判定)→ `PostCommitEffects.nominationReminder(item, leadId)` → 提交后 `NotificationService.send(..., KIND_NOMINATION_REMINDER)`;worker 挂 `NominationReminderScheduler`(同 `WorkTimeScheduler` 的 `@ConditionalOnProperty` + `@Scheduled` 样板)。

## 5. 前端

- 通知中心 actNomination 捕获到 `NOMINATION_EXPIRED` → 显示「提名已过期,请到票面重新提名」(不再只显示错误码);其余错误保持原文。
- `t.notif.kinds.nomination_reminder = "待提名提醒"`(兜底提醒卡片文案,无动作按钮)。

## 6. 测试与验收

- 单测(clock 注入,`NominationServiceUnitTest` / `NominationCleanupUnitTest` / `NominationReminderServiceUnitTest`):
  - §2 三处读路径各过期 1 例 + 未到期不过期 1 例;
  - §3 真值表 8 行各 1 例(含 reason 落库断言、通知收件人断言);
  - §4 候选筛选(非终态/有 owner/未排期未上板/未到 N 工作小时 各排除 1 例)、去重(已有 `nomination_reminder` 行跳过)、收件人(lead 集)、工作时段折算(9-18 项目跨夜 1 例)。
- 集成(1 条,`NominationApiTest` 扩):`expiresInHours=0` 提名 → accept 返回 409 `NOMINATION_EXPIRED`、库内 `status='expired'`、可重新提名成功。
- e2e(1 条,`web/e2e/item-nomination.spec.ts` 扩):提名 `expiresInHours:0` → 被提名者通知中心点接受 → 报错「提名已过期,请到票面重新提名」→ 提名者票面重提后行重新出现。

## 7. 非目标 / 开放决策(请人复核)

- 非目标:交接/自动改派、提名看板、D45(拒绝后自动提名下一人)、节假日日历(WorkdayCalculator 现状照算)。
- 开放问题(实现按上面窄读法落地,若读法有误请打回):
  1. **§4 候选票范围**:是否应包含「无排期、未上板的 Backlog 票」?本票排除。
  2. **兜底提醒是否重复发**(如每 24 工作小时一次催)?本票每票一次。
  3. **被提名者被移出项目(非停用)**是否应作废其 pending 提名?本票不作废(交到期收口),仅处理「作为提名者被移出」。