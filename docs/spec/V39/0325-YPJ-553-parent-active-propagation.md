# Spec 0320 — YPJ-553 子票开工父票联动(向上单向,完成手动)

> 用户 2026-12-19 拍板:父票状态只由「是否开工」机械联动——**任意后代票进入 ACTIVE,父票(若仍处 START)随之进入 ACTIVE**;**完成永远手动**(子票全 Done 不带动父票)。本票推翻两处旧口径,见 §2。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `PATCH /api/items/{id}`(statusItemId)——手动/Runner/脚本全走这;webhook `applyEvent` 直写路径**一并挂钩**(否则 branch_created 自动转 ACTIVE 会漏) |
| 数据面 | 无 schema 变更;父票状态行、看板列位、history 各加一条 |
| 视图 | 无新 UI;父票在看板上自己动(刷新可见) |
| 可观测面 | 父票 `item_activity`(kind 复用 `status_changed`,label 标联动来源)+ `item_status_history`(source=`auto_child`)+ 通知 |
| 反向操作 | revert 即回无联动;不涉数据迁移 |

## 1. 被推翻的旧口径(显要标注)

1. **YPJ-162 关票结论(2026-12-12)**:「联动平移属新领域语义,改动面大收益零痛」——前提已变:536 实况证明有痛(父票停 START 而子票在飞,聚合失真),本票补上**向上联动**这半边。162 标题里「非叶锁手动状态」的另一半(完成手动)保留并升格为明确口径。
2. **spec 0307 §7(YPJ-524)**:「子票全 Done 的父票仍可自动 Done」——**废止**。完成手动是新口径;524 本体(挡 webhook 自动 Done)继续有效且精神一致。

## 2. 规则(真值表)

设被改票为 X,目标状态类型 T:

| # | 条件 | 行为 |
|---|---|---|
| R1 | T == ACTIVE | 沿 `parentObjectId` 向上遍历**全部祖先**(非仅直接父);每个祖先若当前 `statusType == START` → 改为**该项目 position 最小的 ACTIVE 状态**,重排到目标列末尾,留痕+通知 |
| R2 | 祖先已 ACTIVE / FINAL | 不动(FINAL 是人拍板的完成,机器不得翻案;ACTIVE 已在动) |
| R3 | T != ACTIVE(转 START/终态/列间平移) | 不联动——**只进不退**:子票全被 QA 打回,父票留在 ACTIVE,由人手动纠正(与「完成手动」同口径:纠正也是人的决策) |
| R4 | 无父(X 是顶层) | 空操作 |
| R5 | 祖先链有环 | 挂父时已 `ensureNoCycle` 拒绝,遍历再加 visited 集防御,理论上不可达 |

**不做的事**:①列 WIP 上限不校验(伞票免人 WIP 已由 YPJ-525 拍板;列上限是看板策略非数据完整性,超限时人处置);②不做「父票跟随回 START」;③不做「子票全 Done → 父票任何自动状态」;④不引入通用「父票状态推导」读模型——只做写时联动,读侧零改动。

## 3. 实现

`ItemService` 新增私有 `propagateActiveToAncestors(item, actorId)`(纯内部,零新契约面):

- 触点 1:`update()` 内,`status.objectId != oldStatus?.objectId && status.statusType == ACTIVE` 分支(与 YPJ-120 自动挂 sprint 同位置,过渡完成后调用);
- 触点 2:`GithubSyncService.applyEvent` 落 ACTIVE 目标的分支(`applyStatus` 直写路径),否则 `yz items branch` 的 webhook 自动转 ACTIVE 漏联动;
- 祖先 ACTIVE 状态取 `statuses.findByProjectObjectIdOrderByPosition(...).first(ACTIVE)`;改用 `itemRepo.save(copy(statusObjectId=...))` + `repositionAtEnd` + `historyRepo.save(source="auto_child")` + `logActivity(parent, "status_changed", old, "$new(子票联动)")` + `notificationService.notifyStatusChange`;
- 同事务;`source` 字段值域如为 CHECK/枚举需同步扩(`auto_child`),实现时确认。

## 4. 测试

- 单测(集成,AbstractApiTest 体系):①子票 START→ACTIVE,父 START→父转 ACTIVE 且列位/留痕/通知正确;②父已 FINAL → 不动;③父已 ACTIVE → 不动;④孙票 ACTIVE → 祖票联动(两层);⑤子票 ACTIVE→FINAL → 父票**不**动(R3);⑥webhook 路径(branch_created)同样联动。
- `api.http`:补一条「子票转 ACTIVE → GET 父票验证 In Progress」。

## 5. 验收标准

子票开工后,看板上父票同刻进入 In Progress;父票 Done 只能由人手动产生;536 场景(子票在飞父票 START)不再出现。
