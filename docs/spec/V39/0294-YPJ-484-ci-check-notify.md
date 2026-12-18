# 0294 — YPJ-484:CI check 失败 → 通知 + 指派回原开发(方案 A,状态不动)

**状态:** 已实现(本仓 spec/代码同批);开放决策 D1-D4 标注**请复核**
**日期:** 2026-12-15
**来源:** YPJ-484 票面(2026-12-14 用户拍板「先 A 后 B」);B(状态回退)是 YPJ-485,不在本票
**性质:** 行为变更票(后端 webhook 链路);零表改动、零 REST 契约变更,**1 个 CHECK 白名单扩列(⚠️ 见 §7,票面原写「零 schema」)**

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | `POST /api/github/webhook`(匿名 + 签名)。新增事件 `check_suite`,仅 `action=completed 且 conclusion=failure` 才进入处理;其余结论/动作直接 `ignored`。端点形状不变 → `api.http` 无需改(webhook 需 HMAC 签名,本来就不在 api.http 手测范围) |
| 数据面 | **零表新增**,1 个迁移 `V101__activity_ci_failed.sql`(只把 `ck_item_activity_kind` 白名单加 `ci_failed`,同 V95/V96/V98/V99 惯例)。写:`item.assignee_object_id`(既有列)、`item_activity`(既有表)、`comment`(既有表)、`notification`(既有表)。读:`workflow_rule`(pr_opened 目标状态)、`item_activity`(推导原开发) |
| 视图 | 票面时间线多一条 `ci_failed` 活动 + 一条 comment;通知铃多一条「分配给你」;状态列**不动**(仍在 In Review) |
| 可观测面 | 复用既有 webhook 日志与 activity;无新指标。每条进入处理的 check_suite 都留一条 activity(含 suite id、失败项数),便于对账 |
| 反向操作 | 指派误判 → 人工改派即可(两向);多写的 comment 可删(既有删除端点);`check_suite` 不在白名单时退回旧行为只需删一个字面量。无数据迁移,无不可逆 |

---

## 1. 需求(范围/非目标)

**用户语义(2026-12-14 拍板):** PR 已建、票在 In Review 时 CI 挂了,球要回到原开发手上(用户负责唤起 dev agent),但**状态不回退**。

| 触发 | 动作 |
|---|---|
| `check_suite` completed + conclusion=`failure`,分支能解析到票 | ① 票面 comment(失败 check 名 + 详情链接)② 指派回原开发 ③ 站内通知该开发 ④ activity 留痕 |
| conclusion=`success`/`neutral`/`cancelled`/`skipped`/`timed_out`/`action_required` | 一律忽略(转绿不通知) |
| `action` ∈ requested / rerequested | 忽略(未完成) |
| 分支解析不出票 / repo 未挂载 / 票不在 In Review / 票已 FINAL | 忽略 |
| 原开发推不出 | 只通知(通知创建者+评论者),**不改指派** |

**非目标:** 状态回退/置顶(→ 485);scheduler 轮询回弹守卫(→ 485);不做多失败的合并去抖(每次 check_suite 失败一条,见 D5);动作只做 check_suite,不做 check_run(避免每个 job 各发一次);不做设置开关。

---

## 2. 详细设计(代码级)

改 4 个后端文件 + 1 个测试文件 + 1 张流程图 + 本 spec:

```text
webhook(check_suite, failure)
  GithubWebhookController
    EVENTS += "check_suite"                       # 白名单
    parse → GithubCheckSuitePayload.parse         # action/conclusion/head_branch/head_sha/suite_id/repo_url
    executor: syncService.handleCheckSuiteFailure(project, repo, payload, token, repoUrl)
      headItem(project, head_branch)              # 复用 ITEM_KEY 口径,跨项目 → null
      guard: item.statusObjectId == rule(pr_opened).statusObjectId   # 项目配置的「评审中」列,不硬编码名字
      guard: status.statusType != FINAL
      names = gateway.listCheckRuns(repo, suite_id, token)          # 失败则空 → 降级文案
      dev   = resolveDeveloper(item)              # activity 推导(§2.3)
      comment(author = 当前 assignee ?: dev ?: 跳过)
      assign if dev != null && dev != 当前 assignee  (+ notifyAssigned)
      dev == null → notifyStatusChange(item, null, null, "CI 失败")  # 只通知不指派
      activity(kind="ci_failed", newValue="<n> 项失败 <link>")
```

### 2.1 守卫为什么用 workflow_rule 而不是名字 "In Review"
`pr_opened` 的目标状态就是本项目「评审中」那一列(`workflow_rule` 表,由 webhook 现有行为决定)。用它做守卫:①与既有 `applyEvent` 同源,②项目改列名/改映射时自动跟随,③不引入硬编码中文字面量。判「非 FINAL」用 `status.statusType != FINAL`。

### 2.2 失败 check 名从哪来(Decision D2)
`check_suite` 载荷**不含**单个 job 的名字,只有 suite 级 `conclusion`。故新增 `VcsGateway.listCheckRuns(repo, suiteId, token)` 调 `GET /check-suites/{id}/check-runs`,取 `conclusion=failure` 的 `name` + `details_url`。

- 接口方法给**默认实现 `emptyList()`**(同 `findPrByHead` 旧例),既有测试 fake 不用改。
- 取不到(无 PAT / API 报错)时降级:comment 只写 suite 级结论 + `{repo}/commit/{sha}/checks` 链接,不阻断后续指派与通知。
- `ponytail:` 只取第一页 per_page=100;单次 workflow run 的 job 数远超 100 时才需要翻页。

### 2.3 原开发推导(Decision D3,与 runner 口径的差异必须知情)
runner `resolveDeveloper` 依赖自己的身份 `qaMemberName`,后端不知道谁是 QA。后端等价读法:

```text
dev = 最近一条 {assigned,reassigned,claimed} 活动且 newValue == 当前 assignee 显示名
       → 其 oldValue 按显示名映射成员(显示名不唯一 → null)
     若无此类活动 → 当前 assignee(票从未交接,负责人就是开发)
     仍无 → null
```

- 覆盖主路径:dev → 移 QA 并指派 QA Agent(`reassigned [dev → QA]`)→ In Review,推导得 dev ✓。
- **已知偏差**:返工后 dev 又被指派回(`reassigned [QA → dev]`)再进 In Review 时,推导会得到 QA(旧值与既有行为不符)。属 485 落地后的场景,届时按 485 口径统一,本票不猜。

### 2.4 comment 作者(Decision D4)
`comment.author_member_object_id` NOT NULL,webhook 无登录主体。取作者顺序:**票面当前 assignee(通常就是建 PR 的 QA)→ 原开发 → 都没有则跳过 comment**(仍写 activity + 通知)。
comment 正文固定带「自动化通知」字样,避免被当成人工讨论;不解析/不翻译平台文案(warnings 原文展示口径同既有)。

---

## 3. 分支真值表

| # | 事件/结论 | 能解析票 | 票状态 | 原开发 | comment | 指派 | 通知 |
|---|---|---|---|---|---|---|---|
| 1 | failure | 是 | In Review | 推出 ≠ 当前 | 写 | 改派给 dev | 给 dev |
| 2 | failure | 是 | In Review | 推出 == 当前 | 写 | 不动 | 给 dev |
| 3 | failure | 是 | In Review | 推不出但有 assignee → 回退当前 assignee(无交接活动/显示名歧义,2026-12-15 按实现对齐) | 写(作者 = assignee) | 不动(dev == assignee) | assignee(notifyAssigned) |
| 4 | failure | 是 | In Progress / QA / Done | — | 不写 | 不动 | 无 |
| 5 | failure | 否(分支无票号/跨项目) | — | — | 不写 | 不动 | 无 |
| 6 | success / 其他结论 | — | — | — | 不写 | 不动 | 无 |
| 7 | action ≠ completed | — | — | — | 不写 | 不动 | 无 |
| 8 | failure | 是 | In Review | 无当前 assignee(即使历史有交接也不推——无锚点) | 不写 | 不动 | 创建者+评论者 |
| 9 | failure + 取 check 名失败 | 是 | In Review | 推出 | 写(降级文案) | 改派 | 给 dev |

---

## 4. 开放决策(实现取默认,**请人复核**)

| # | 议题 | 取法 | 备选 |
|---|---|---|---|
| D1 | 「Slack/toast」落哪 | **站内通知**(NotificationService,kind=assigned);后端无 Slack 出口,Slack 只在 QA runner(Node)有 | 后端新增 Slack webhook 配置(新依赖 + 新密钥面,不在本票) |
| D2 | check 名来源 | 事件用 `check_suite` + 一次 `check-runs` API 取名 | 纯 suite 级文案(零 API);或改 `check_run` 事件(无需 API,但一次失败会发 N 条) |
| D3 | 原开发口径 | 见 §2.3;与 runner 的差异写明 | 加项目级「QA 成员」配置(表改动,票面声明零 schema) |
| D4 | comment 作者 | 当前 assignee → dev → 跳过 | 新建「CI Bot」成员(数据变更);或只写 activity 不写 comment(违背票面验收) |
| D5 | 去抖 | 不去抖:每个失败 check_suite 一条 comment/通知 | 按 head_sha 窗口去抖(需状态存储) |

---

## 5. 验证

**自动化(本票新增 `GithubCheckSuiteApiTest`,fake gateway 供 check 名):**

| # | 用例 | 断言 |
|---|---|---|
| A1 | failure + 票在 In Review + 已移交给 QA | comment 落地(含失败 job 名与链接)、assignee 变回 dev、通知行(kind=assigned)投给 dev、activity `ci_failed` 一条 |
| A2 | success | 零 comment、assignee 不变、零 `ci_failed` activity |
| A3 | failure + 票在 In Progress | 零 comment、assignee 不变 |
| A4 | failure + 分支无票号(跨项目/无键) | 零 comment、零 activity |
| A5 | failure + 无历史可推开发(assignee 空) | 不改指派、comment 仍写 |
| A6 | failure + 取 check 名抛错(降级) | comment 落地(降级文案)、指派仍完成 |
| A7 | webhook 层:conclusion=success | 200 `ignored`,零动作 |
| A8 | 载荷解析:requested/null/success/非 JSON | `isFailureCompleted=false` / `parse=null` |

**手工(票面验收清单,移交 QA 后由用户执行):** 造 CI 红 → 站内通知 + 票面 comment + 指派回 dev;重跑转绿 → 零动作;非 In Review 票 check 红 → 不触发。

**仓库外前置(用户执行):** GitHub 仓库 webhook 需勾选 **Check suites** 事件,否则事件根本不会送达(代码无法自证)。

---

## 6. 已知限制

1. 每次失败 suite 各一条 → 同一 PR 连挂 3 个 job 会有 3 条(待 D5 决策)。
2. `check_suite` 不区分「真正的 CI 失败」与「外部 app 的 check 失败」,一律按失败处理。
3. 推导口径在返工来回指派后可能指向 QA(§2.3 已知偏差,485 统一)。
4. 无 PAT 时无法取名,降级为 suite 级文案。

## 7. 与票面声明的偏差(显要,2026-12-15)

**票面「影响面」写「零表改动、零 schema 变更」,实际需要 1 个迁移**:`item_activity.kind` 有 CHECK 白名单(`ck_item_activity_kind`),新增活动类型必须扩白名单,这是本仓已重复 7 次的既有约定(V13/V14/V16/V40/V61/V95/V96/V99)。

- 迁移 `V101__activity_ci_failed.sql`:drop + add 同一约束(**编号 V101 而非 V100**:与 YPJ-506 的 `V100__project_week_start_day.sql` 撞号,2026-12-15 让 506 保 V100),只加 `'ci_failed'`;**不改任何数据、不加列、不加索引**,可回退(回退 = 再写一版去掉该项,已写入的行会因约束不符而无法插入新 ci_failed,但不影响既有行)。
- 若不扩白名单的替代方案:复用 `github_status_changed` kind 把 CI 失败塞进 old/new value——零迁移,但活动日志语义变浑,且后续 485 回退也要活动类型,故未采用。
