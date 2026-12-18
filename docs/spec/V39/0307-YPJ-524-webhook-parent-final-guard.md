# spec 0307 — YPJ-524 webhook:父票(有未完成子条目)不自动转 Done

**状态:** 已实现(本仓 spec/代码同批)
**日期:** 2026-12-18
**来源:** YPJ-524 票面;台账 A114;用户 2026-12-18 拍板做方案①(系统修),否决 ②规范修 / ③人工兜底
**性质:** 行为变更(webhook 自动化链路);零表改动、零 REST 契约变更、零迁移

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | `POST /api/github/webhook`(匿名+签名)与 V6 轮询同步两条入口共用 `GithubSyncService.applyEvent`。端点形状不变 |
| 数据面 | 只读 `item`/`item.parent_object_id`(经既有 `findByProjectObjectIdAndDeletedAtIsNullOrderByNumber` + `blockingChildren`)。写:`item_activity` 一条跳过留痕。无迁移 |
| 视图 | 票面时间线多一条 `github_status_changed`,内容 `跳过自动完成(pr_merged …)〔N 项未完成子条目仍开放:KEY-n〕`。状态列不动 |
| 可观测面 | 复用既有活动流,不新增日志级别/指标。跳过原因含未完成子票号,可对账 |
| 反向操作 | 删守卫即回旧行为。可逆 |

---

## 1. 需求(范围/非目标)

伞票(子票未完的父票)被文档/规格 PR 的标题机械推 Done(实证 A114:YPJ-415 因 `#464` 标题带其票号而 12:09 被推 Done),破坏「父票随子票全 Done 而 Done」。

**口径取与手动路径一致**(`ItemService.executeStatusChange`:父 item 有未完成子条目 → 409,除非显式 `promoteOpenChildren`)——自动路径无 UI 可确认,因此**不转、留痕**。复用既有 `blockingChildren` 纯函数,不另造判据。

- **拦**:目标为 FINAL 且该 item 有未完成子条目(任意事件,不止 `pr_merged`)。
- **放**:叶票;或子条目全完成/全关的父票。

非目标:不改 `pr_opened`/`branch_created`/`closed_unmerged` 的映射语义;不改手动路径的 409/确认流;不改父票转 Done 的人工动作。

---

## 2. 分支真值表

| # | item | 事件 | 结果 |
|---|---|---|---|
| 1 | 叶票(无子票) | pr_merged → Done | **Done**(原行为) |
| 2 | 父票,有未完成子条目 | pr_merged → Done | **不动** + activity「跳过自动完成…〔N 项…〕」 |
| 3 | 规则把 `pr_closed_unmerged` 映射到 Done | 同 #2 | **不动**(与手动 409 同不变量,不止 pr_merged) |
| 4 | 父票,子条目全 Done | 新的 pr_merged 事件 | **Done** |
| 5 | 目标不是 FINAL(如 → In Review) | 任意 | 不校验父子(原行为) |
| 6 | 已在 FINAL | 任意 | 提前 return(原行为) |

---

## 3. 实现契约

`backend/api/src/main/kotlin/yangzhou/api/business/github/GithubSyncService.kt` §applyEvent:

```kotlin
// spec 0307(YPJ-524):父票(有未完成子条目)不自动转终态——与手动路径 409 同一不变量,留痕跳过
val openHint = if (closeReason != null) openChildrenHint(projectObjectId, project.key, itemObjectId) else ""
if (openHint.isNotEmpty()) {
    logActivity(itemObjectId, current?.name, "跳过自动完成($event $detail)$openHint")
    return
}
```

复用既有 `openChildrenHint`(spec 0247 的提示文案函数,原先是拼在 Done 活动的尾部提示;本票起改为「跳过原因」)。

---

## 4. 测试矩阵

| 用例 | 层 | 断言 |
|---|---|---|
| 父票 + 未完成子票 + PR open→merged | 集成 `GithubSyncApiTest` | 状态停在 In Review;activity 含「跳过自动完成」+ 子票号;子票 Done 后新 merged 事件 → Done |
| 存量 6 例(生命周期/默认规则/WIP/扇出等) | 集成 | 全绿 |

**反向探针**(取证,2026-12-18):删掉该守卫 → `GithubSyncApiTest` 7 tests 1 failed;还原后 7/7 绿。

---

## 5. 验收标准

- [x] 真值表 1–6(`GithubSyncApiTest` 覆盖 1/2/4/6)
- [x] 全量 `gradle build` + `gradle integrationTest` 绿
- [x] workflow.md §状态机 与 台账 A114 处置结论同步

## 6. 已知限制

- 守卫按「未完成子条目」而非「有子票」判:子票全 Done 的父票仍可被 PR 机械推 Done。这是**有意**与手动路径同口径(`manual move` 在子票全 Done 时本就允许 Done),若用户要求「只要有子票就永不自动」需改口径(见 §7)。

## 7. 与票面声明的偏差(显要,请复核)

票面写「有子票的父票/容器票一律不推(只有叶票才推)」;实现取**「有未完成子条目才不推」**,理由是仓内手动路径的不变量就是这条(`ItemService`,spec 0247),两处不同口径会造成「手动能 Done、自动不能」的割裂。判据=子票是否完成,不查 `container`(该字段不落库,见 spec 0276)。
若拍板要求更严(有子票即永不自动),改动点仅一行谓词,需重跑 §4。