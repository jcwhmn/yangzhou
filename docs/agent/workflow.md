# workflow — 票务与交付流(agent 操作手册)

> **本文 = 执行规则**:只写谁 / 何时 / 做什么 / 怎么自检。设计缘由、历史沿革、事故复盘 → Obsidian `D:\obsidian\projects\yangzhou\workflow.md`(不下发 agent)。
> 规则冲突优先序:**用户口述 > AGENTS.md > 本文/专项文档**;`handoff` 只存状态快照,不存规则。
> 流程图 = `docs/agent/workflow-flow.puml`。**改流程、改守卫或脚本口径 → 必须同步本文 §1 / §2 / §3 与 puml。**

## 0. 一句话总览

```
人的意图 → 建票(带预估/挂 sprint) → dev 开工(assign 自己) → spec → 实现+自测
→ move QA(守卫:清单可解析 + 远端 sha == HEAD) → Runner 跑 e2e/api.http
→ [手工测试:人做] → dev 建 PR(--head 必带) → 人审阅合并 → webhook 推 Done
→ dev 合并回合(删远端分支 + 扫父票)
旁边:watcher 轮询通知/PR 冲突 → 冷启唤醒 agent 扫「三张表 + PR」
```

**并行边界**:`gradle build` / `integrationTest` / `pnpm test`(vitest)可多 agent 同时跑;**e2e 与 api.http 串行**(8082 单实例),统一收口给 QA Runner;dev(3001)也串行;prod(3000)只在 main 上建。

## 1. 引擎侧:节点 × 动作 × 执行者

档位:`auto` = 引擎直接做;`ask` = 出卡 / 告警给人拍板;`never` = 永不自动。脚本编号见 §2。标 **❌** = 判定存在但没有实现,**别假设它有动作**。

| 节点 | 编号 | 子状态 | 触发 | 动作 | 执行者 | 档位 | 脚本 |
|---|---|---|---|---|---|---|---|
| 跨节点 | N1 | `qa-stalled` | Runner 停滞 | restart-qa | 引擎 | auto | 3.1 3.13 |
| 全局 | N2 | `pipeline-idle` | 6h 无迁移 / commit / 动作 | alert | boss | auto | 3.1 3.12 |
| | | `degraded` | 采集 warnings 非空 | alert | boss | auto | 3.1 3.12 |
| | | `zero-tickets` | 连续 3 轮 0 票 | alert | boss | auto | 3.1 3.12 |
| | | `action-failed` / `action-recovered` / `action-stuck` | `state.failed` / `stuckKeys` | alert | boss | auto | 3.1 3.12 |
| To Do | N3 | `ready` | 看板序冠军 + WIP 有余量 | dispatch(建分支 + worktree + 指派 + In Progress + 起 `dev-<票>`) | boss | auto | 3.1 3.3 3.4 |
| | | `unassigned` | 无指派 | proposal(每日一票一卡) | boss | auto | 3.1 3.11 |
| | | `no-sprint` | 无 sprint | schedule-proposal | boss | ask | **❌** 3.1 |
| | | `blocked` / `overdue` | 依赖阻塞 / 超期 | digest(日桶合并) | boss | auto | 3.1 3.11 |
| | | `wip-full` | WIP 满 | report-wip | boss | ask | **❌** 3.1 |
| In Progress | N4 | `spec-draft` | 有 worktree + 分支、无 spec | wake-dev | developer | auto | 3.1 3.4 |
| | | `spec-pending-review` | spec 待过目 | spec-card(只发卡) | me | ask | 3.1 3.14 |
| | | `spec-revising` | 收到「spec 打回:」 | wake-dev | developer | auto | 3.1 3.4 |
| | | `stale` | 票久无 activity | nudge(日桶) | boss | auto | 3.1 3.11 |
| QA | N5 | `qa-queued` | 进 QA 列 | qa-run(Runner 轮询取票) | QA | auto | 1.8 3.24 |
| | | `qa-rework` | QA 打回 | wake-dev(幂等 `rework:<票>:<runId>`) | developer | auto | 3.1 3.4 |
| | | `env-fault` | 环境故障 | alert-env | boss | ask | **❌** 3.1 |
| Manual Test | N6 | `mt-triage` | 待准备 | mt-prep-request | boss | auto | 3.1 3.5 |
| | | `mt-pending` | 等手测 | mt-exec(代做手测并自回「通过」) | boss | auto | 3.1 3.5 |
| | | `mt-stale-env` | 手测环境陈旧 | mt-prep-request | boss | auto | 3.1 3.5 3.26 |
| | | `mt-pass` | 手测通过 | create-pr + mt-clean | aux | auto | 3.1 3.8 3.10 |
| | | `mt-reback` | 回派错了 | mt-reback | developer | auto | 3.1 3.16 |
| | | `mt-notify` | 纯通知 | mt-notice | me | auto | 3.1 3.15 |
| In Review | N7 | `no-pr` | 有验证、无 PR | create-pr | aux | auto | 3.1 3.8(3.24 也建,取其一) |
| | | `conflict` | PR 与 main 冲突 | wake-dev(修法见 §12) | developer | auto | 3.1 3.4 |
| | | `ci-running` | CI 在跑 | observe-ci | boss | ask | **❌** 3.1 |
| | | `ci-flake` | 同 sha 结果不一致 | rerun-ci | boss | ask | **❌** 3.1 |
| | | `ci-red` | CI 红 | wake-dev | developer | auto | 3.1 3.4 |
| | | `changes-requested` | 审阅要求改 | — | developer | 提示态 | — |
| | | `behind` | 分支落后 main | notify-behind | boss | ask | **❌** 3.1 |
| | | `green-ready` | PR 全绿 | merge-pr(never,人)+ merge-reminder | me | never + auto | 3.1 3.11 |
| | | `draft` | 草稿 PR | — | boss | 提示态 | — |
| | | `pr-closed` | PR 被关 | pr-closed-card | me | ask | **❌** 3.1 |
| | | `fallback-done` | webhook 未推 Done | fallback-done | me | ask | 3.1 3.18 |
| | | `dual-truth` | 票状态与 PR 不一致 | cross-line-status | boss | ask | 3.1 3.17 |
| | | `session-lost` | dev 会话丢失 | wake-dev + session-escalate(3 次后升级告警) | developer | auto | 3.1 3.6 3.7 |
| Merged | N8 | `merged-close` | PR 已合 | close-chain(六步,含消解 ping) | aux | auto | 3.1 3.9 |
| | | `worktree-clean` | Done 且 worktree 残留 | worktree-clean | aux | auto | 3.1 3.10 |

维护规则:改 `judge.mjs` / `ACTION_MAP` / `policy` 后**必须同步本表**;新增机械动作先查是否已有实现,禁止造第二套。

## 2. 脚本清单(分类顺序:① 主控常驻 → ② 状态检查 → ③ 动手执行)

> **归属:机械脚本统一维护在 mianyang(仓库 `D:/code/mianyang`),2026-12-27 已从 yangzhou `script/` 全部迁入;yangzhou 仓不再保留副本。`yangzhou(不迁)` = 产品资产(Java CLI / 后端服务),只由 mianyang 调用。**
> **caller = 谁调用它。`me` = 人(含 agent 会话)手工执行 / 系统计划任务直接触发;数字 = 调用它的脚本编号(见本表)。**

### 2.1 ① 主控流程类(常驻 loop + 系统触发的一次性入口)

> 顺序 = 人的接手顺序:先保证「必须执行」在跑,再按需开「可选」,其余由系统自动。
> 冷启/重启不占人手:计划任务(Boot/Logon)跑 1.5 一次性把整栈拉起来(见 c 段)。

**a. 必须执行(me 必须保证在跑)**

| 编号 | 脚本 | 干什么 | caller | 维护地 |
|---|---|---|---|---|
| **1.8** | `flow-engine/qa-runner/main.mjs` | QA 主循环:轮询 QA 列取票 → 构建 → e2e / api.http → 判定 → 回写;`qa-runner.lock` 单实例;空转 5min 一行 `idle poll…` | 1.2 | mianyang |
| ~~**1.9**~~ | ~~`flow-engine/wake-watcher.mjs`~~ | **已删(MIANYANG-77)**:唯一独有能力(未读通知 → 冷启唤醒)并入 judge `notify-wake`(幂等键 notificationId);PR 冲突归 3.4 `wake-dev` | me | mianyang |

**b. 可选(me 按需)**

| 编号 | 脚本 | 干什么 | caller | 维护地 |
|---|---|---|---|---|
| **1.6** | `flow-engine/cli.mjs` | 一次性命令面(**非常驻**):`status` / `asks` 只读巡检,`dispatch` / `run` / `ok` / `skip` / `reset` 触发执行 | me | mianyang |
| **1.10** | `flow-engine/slack-socket.mjs` | Slack 入站常驻(socket mode):白名单命令 → 派活 / 提问(不开也能跑主链路) | me | mianyang |

**c. 其它(主流程内部调用 / 系统触发一次性入口,人不用管)**

| 编号 | 脚本 | 干什么 | caller | 维护地 |
|---|---|---|---|---|
| **1.1** | `flow-engine/main.mjs` | 引擎主循环:采集快照 → judge → policy → 执行 / 发卡;`cycle.jsonl` 心跳;`boss.lock` 单实例 | 1.2 | mianyang |
| **1.2** | `flow-engine/supervise.mjs` | 进程守护:pid 判活 → 崩溃重启(3 次 / 小时)→ 心跳停滞告警(60s 一轮);守护 1.1 与 1.8 | 1.3 | mianyang |
| **1.3** | `flow-engine/script/supervise-wrap.cmd` | 守护包装(日志追加 + 参数 `boss` / `qa`) | 1.4 | mianyang |
| **1.4** | `flow-engine/script/stack-up.ps1` | **整栈自启唯一正式入口**(依赖容器 → 引擎 → QA);1.5 只是它的系统触发壳 | 1.5 me | mianyang |
| **1.5** | `flow-engine/script/stack-up-hidden.vbs` | **系统触发一次性入口**:计划任务(Boot/Logon)跑它 → `wscript //B` → 1.4,静默不弹控制台。**只覆盖冷启 / 重启恢复**,不覆盖运行期自愈(supervise 自身死掉无人拉起 = 真实缺口,归 MIANYANG-74 worker 双 lane 后续) | 计划任务(Boot/Logon);人可手动跑 | mianyang |
| **1.7** | `flow-engine/pidlock.mjs`、`flow-engine/filelock.mjs` | 进程身份判活(1.1 / 1.2 / 1.8 共用)+ `state.json` 读改写并发锁 | 1.1 | mianyang |

> 事件入口(非 loop,常驻服务):后端 `GithubWebhookController`(8080),见 3.30。

### 2.2 ② 状态检查类(只读探测,不改任何东西)

| 编号 | 脚本 | 检查什么 | caller | 维护地 |
|---|---|---|---|---|
| **2.1** | `flow-engine/judge.mjs` | 票 + PR + QA 快照 → 子状态 finding 列表(纯函数,不 IO) | 1.1 | mianyang |
| **2.2** | `flow-engine/policy.mjs` | finding → 档位 auto / ask / never(缺省全 ask) | 1.1 | mianyang |
| **2.3** | `flow-engine/signals.mjs` | 票面 comment + Slack thread → `state.signals`(审批 / 打回 / 静默) | 1.1 | mianyang |
| **2.4** | `flow-engine/stats.mjs` | 读 QA `index.jsonl` 出统计(日报) | 1.1 | mianyang |
| **2.5** | `flow-engine/ask-cards.mjs` | 决策卡格式 + 回执解析(纯函数;缺 revert 命令自动升 never) | 1.1 | mianyang |
| **2.6** | `flow-engine/adapters/tracker-yz.mjs` | 只读采集:票字段 / 状态 / 指派 / 看板序 | 1.1 | mianyang |
| **2.7** | `flow-engine/adapters/vcs-github.mjs` | 只读采集:PR / CI check / 冲突 / 远端 sha | 1.1 | mianyang |
| **2.8** | `flow-engine/adapters/runner-qa.mjs` | 只读采集:QA 队列 / 在跑 run / verdict | 1.1 | mianyang |
| **2.9** | `flow-engine/actions/qa-run.mjs` | QA 队列有票? Runner 活着?(判定,不动手) | 1.1 | mianyang |
| **2.10** | `flow-engine/script/health-check.ps1` | 存活探针:boss.lock pid 活 + cycle 新鲜(<15min)+ 守护活 + QA 活;失败才写日志 / 告警,exit 1 | me(计划任务) | mianyang |
| **2.11** | `flow-engine/script/check-silent.mjs` | 静态扫描 spawn / execFile / execSync / Start-Process 是否带 `windowsHide`(纪律 lint) | me | mianyang |
| **2.12** | `flow-engine/script/catch-window.ps1` | 窗口捕获自检工具(判断子进程是否弹窗) | me | mianyang |
| **2.13** | `tools/next-work.mjs` | 三表 + 七源取活扫描(§11),只读票与 git | me | mianyang |
| **2.14** | `flow-engine/qa-runner/{api,git,state,queue,checklist,verdict}.mjs` | 读票 REST;分支 / 远端 sha;runs 状态;队列排序(返工优先);验证清单解析;绿 / 红判定 | 1.8 | mianyang |
| **2.15** | `tools/spec-next.mjs` | 扫 `docs/spec/` 全目录取下一个号 | me | mianyang |
| **2.16** | `tools/m1-measure.mjs` | M1 接口只读复测(8 次取 p50 / p95 + 响应体大小) | me | mianyang |
| — | `gh`、`git ls-remote`、`yz items show` | PR / CI / 冲突 / 远端 sha / 票面读取 | me | 外部工具 |

### 2.3 ③ 执行动作类(动手:改票面 / 改 git / 改环境 / 起会话)

| 编号 | 脚本 | 干什么 | caller | 维护地 |
|---|---|---|---|---|
| **3.1** | `flow-engine/actions/index.mjs` | ACTION_MAP 执行器:auto 执行、ask 发决策卡、审批后执行 | 1.1 | mianyang |
| **3.2** | `flow-engine/actions/step.mjs` | 动作步骤统一外壳:幂等键 / airborne / 台账 | 3.1 | mianyang |
| **3.3** | `flow-engine/actions/dispatch.mjs` | 挑票 → 建分支 → worktree → 指派 → In Progress | 1.1 1.6 | mianyang |
| **3.4** | `flow-engine/actions/wake-dev.mjs` | 冷启 `pi --session-id dev-<票>`(cwd = worktree) | 1.1 | mianyang |
| **3.5** | `flow-engine/actions/wake-mt.mjs` | 手测准备 / 清理会话 `mt-<票>`(机械部分:切分支 + rebuild dev) | 1.1 | mianyang |
| **3.6** | `flow-engine/actions/session-watch.mjs` | 会话存活看护:身份判活 → 死亡 / 停滞重派(限流) | 1.1 | mianyang |
| **3.7** | `flow-engine/actions/session-escalate.mjs` | 重派用尽升级(告警 + 票面) | 3.6 | mianyang |
| **3.8** | `flow-engine/actions/create-pr.mjs` | 建 PR(`--head` 必带,幂等 `pr:<票>:<headSha>`) | 1.1 | mianyang |
| **3.9** | `flow-engine/actions/close-chain.mjs` | PR merged 后收口六步(删远端分支 / 推 Done 兜底 / 扫父票 / 清 worktree / 消解 ping) | 1.1 | mianyang |
| **3.10** | `flow-engine/actions/worktree-clean.mjs` | Done 票残留 worktree 清理(走 3.9 幂等键) | 1.1 | mianyang |
| **3.11** | `flow-engine/actions/notify-cards.mjs` | 纯通知:proposal / digest / nudge / merge-reminder(不改任何状态) | 1.1 | mianyang |
| **3.12** | `flow-engine/actions/alert.mjs` | 全局告警 → Slack ops 频道(幂等键防重发) | 1.1 | mianyang |
| **3.13** | `flow-engine/actions/restart-qa.mjs` | Runner 停滞 / 死 → 重启 1.8 | 1.1 | mianyang |
| **3.14** | `flow-engine/actions/spec-card.mjs` | spec 待过目 → 发卡(只发,永不自动批) | 1.1 | mianyang |
| **3.15** | `flow-engine/actions/mt-notice.mjs` | 手测纯通知 | 1.1 | mianyang |
| **3.16** | `flow-engine/actions/mt-reback.mjs` | 手测回派错了 → 回原开发者 | 1.1 | mianyang |
| **3.17** | `flow-engine/actions/cross-line.mjs` | Done 回灌复核(票状态与 PR 不一致) | 1.1 | mianyang |
| **3.18** | `flow-engine/actions/fallback-done.mjs` | webhook 未推 Done → 兜底补 | 1.1 | mianyang |
| **3.19** | `flow-engine/adapters/agent-pi.mjs` | 起 pi 会话的适配器(构造命令 + 注入 spawn) | 3.4 3.5 | mianyang |
| **3.20** | `flow-engine/adapters/notify-slack.mjs`、`notify-toast.mjs` | 出站通知:Slack bot / 本机 toast | 1.1 | mianyang |
| **3.21** | `flow-engine/state.mjs` | 幂等键 / 持久状态 / 台账(`state.json`、`actions.jsonl`)/ 崩溃一致性 | 1.1 3.1 | mianyang |
| **3.22** | `flow-engine/record.mjs` | QA 留痕:每轮向 `.qa-runs/index.jsonl` 追加一行(单一写入者) | 1.1 | mianyang |
| **3.23** | `tools/slack-notify.mjs` | 通用 Slack 单向通知(零依赖) | me | mianyang |
| **3.24** | `flow-engine/qa-runner/{build,verify,writeback,notify,proc,lock,singleton,log}.mjs` | 构建、跑 e2e / api.http、回写票面 / 建 PR、Slack + toast、子进程、单实例锁、日志 | 1.8 | mianyang |
| **3.25** | `flow-engine/script/app-infra.ps1` | 容器 build / rebuild / up / down / status(prod / dev / test);`rebuild` 只烤当前检出 | 1.8 me | mianyang |
| **3.26** | `flow-engine/script/dev-switch.ps1`、`flow-engine/script/prod-switch.ps1` | 切到「某票检出 / main」并 rebuild 对应环境(脏工作区拒切) | me | mianyang |
| **3.27** | `flow-engine/script/dev-infra.ps1` | 依赖容器(postgres / rustfs)up / down / status | me | mianyang |
| **3.28** | `yz` CLI(`backend/cli`,jar `backend/cli/build/libs/yz-0.1.0.jar`) | 票 CRUD / 指派 / 挂 sprint / 排期 / 评论 / 看板序 / 人员;`items branch` 建分支守卫;`move QA` 守卫(清单 + branch gitRef + 远端 sha) | me 3.3 | yangzhou(不迁) |
| **3.29** | `tools/slack-notify-qa.mjs` | 单向 Slack 通知(与 3.23 重复,保留 3.23) | 3.24 me | mianyang(待并入 3.23) |
| **3.30** | 后端 `GithubWebhookController` / `GithubSyncService`(8080) | `pr_opened` → In Review;`pr_merged` → Done;`check_suite` 失败 → 票面 comment + assign 回原开发(状态不动) | GitHub(外部) | yangzhou(不迁) |

> 不纳入本清单(测试资产,归 yangzhou):`backend/script/{run-api-http,api-http-lint,api-http-report,api-http-coverage,dev-seed-acme}.mjs`、`web/scripts/*`。

**已知重叠(待归一)**:1.9 ↔ 3.4 `wake-dev`;2.13 ↔ 2.1+2.2;2.14 建 PR ↔ 3.8;§10 五步 ↔ 3.9;§8 人工起停 ↔ 1.2;3.29 ↔ 3.23。

## 3. 角色与职责

| 角色 | 载体 | 节点 | 脚本 | 职责边界 |
|---|---|---|---|---|
| **老大 / 老二**(开发 agent) | 每票一个 worktree `D:\code\yangzhou-wt-<票号>` | N3 N4 N5(交付侧) N7(修 CI / 冲突) | 3.28 3.25 2.13 2.15 | 认领 → 实现 → 自测全绿 → `move QA`;**不跑 e2e / api.http、不建 PR** |
| **主 checkout** | `D:\code\yangzhou`(常驻 main) | N2 | 3.28 3.25 2.13 | 文档 / 台账 / handoff、worktree 建与清;**不实现功能票**;接班前 `git fetch origin main` |
| **QA Runner** | `D:/code/mianyang/flow-engine/qa-runner/`(运行时克隆 `D:\code\yangzhou-qa`) | N5 | 1.8 2.14 3.24 | 唯一消耗串行资源(e2e / api.http / 8082),**单实例**;代码改动走主仓分支 |
| **boss**(调度 / 审计) | 主 checkout 管理面 | N1–N8 | 1.1 1.2 1.6 2.1–2.9 3.1–3.22 | 只做:看板核对、派活 / 唤醒、环境指路、收尾链审计、台账;**不写码、不跑验证、不 commit / push、不改开发票面状态** |
| **通知唤醒** | judge `notify-wake`(mianyang flow-engine) | N2 | 1.9 | 未读通知 → 冷启唤醒会话(MIANYANG-77 并入,原 wake-watcher 已删) |
| **用户** | — | N6 N7 | 3.26 | 手测执行与结果回填、PR 审阅合并、全部不可逆决策 |

**派活规约**
- 首选引擎派活:`node cli.mjs dispatch [--only <票>]` —— 引擎完成「建分支 + worktree + 指派 + In Progress」后拉起 `pi --print --session-id dev-<票>`(cwd = 该票 worktree)。会话只在 worktree 已存在时启动。
- 引擎不可用时手工兜底:`pi -p "<指令>"`(cwd = 主 checkout),**由该开发会话按 §6 第 0 步自己建 worktree**。派活**必离屏**(`start /b`、`Start-Process -WindowStyle Hidden`),挂在一次性工具调用下的子进程会随调用结束被杀。
- 手工指令必含:票号 / 目标分支 / 已推 sha / 验收清单 / 禁区(不跑 e2e、不建 PR、不动别人的票)。
- 派完回读三样:派活日志有内容、票 worktree 已出现、新会话 jsonl 在增长;任一没有 = 派活失败,重派。
- 机械活不派人:引擎已实现的 auto 动作(3.9 `close-chain` / 3.8 `create-pr` / 3.10 `worktree-clean` / 3.4 `wake-dev` / 3.5 `wake-mt`)交引擎,不手做、不自造脚本;需要判断的(冲突、CI 红、返工)才派会话。
- 老二无独立凭据期间,`老二` 名下的打回由 boss 用 `next-work.mjs --as 老二` 扫出后 `pi -p` 派会话。

## 4. 建票与指派规约

指派 = **谁当前持球**,不是归属:

| 阶段 | 指派给 |
|---|---|
| 建票(含子票拆分) | **不 assign**(留空;默认落 `me` 的要改掉) |
| In Progress / QA / In Review | **开发者自己**(`老大` / `老二`)——QA 阶段也留本人名下,Runner 从 **QA 列**取票 |
| Manual Test | **用户(`me`)** |
| Done | 不动 |

- **建票必带预估**:不带直接报错(纯父票加 `--container`)。
- **建票回读**:建完看「预估 / sprint / 指派」,`指派:me` 即违规。
- **`--desc-file` 才是多行正文的正确开关**(`--desc` 经 cmd 会截断)。本机 `yz` 跑的是 `backend/cli/build/libs/yz-0.1.0.jar`,**陈旧 jar 会静默忽略未知开关**→ 建完 `yz items show` 回读,丢了用 API PATCH 补。
- 开工票**必须挂当前 sprint**(`yz items assign YPJ-N <sprint>`),悬空票 = 违规。

## 5. 状态机

```
To Do → In Progress → QA → [Manual Test] → In Review → Done
                        ↑                    ↑
                        └── 失败回派 ────────┴── 手工测试后回到原开发者验证
```

- **Manual Test 可选**:验证清单里有 manual test 条目才走。
- **In Review / Done 由 webhook 驱动**:`pr_opened` → In Review,`pr_merged` → Done。
  **例外**:目标为终态且该 item 有**未完成子条目** → 不自动转,留痕「跳过自动完成」。傘票被文档 PR 标题机械推 Done 属事故(台账 A114)。
- **CI check 红(PR 已开、票在 In Review)= 球回 dev**:webhook 收 `check_suite` 失败 → 票面 comment(失败 check 名 + 链接)+ assign 回原开发 + 站内通知,**状态不动**。前置:仓库 webhook 需勾 **Check suites** 事件。
- **人 WIP 上限 = 2**,进 ACTIVE 列时校验,超限 409。豁免:
  - **傘票**(有未删子票的父票)不计、也不受限;
  - **In Review 列不计**(入列不占额度,打回回 In Progress 自动恢复计数)。
  - 列名匹配按 **name** 不按索引;api.http 取状态 id 一律按 name(台账 A119)。
- **QA / Manual Test 两列 statusType 归 IN_PROGRESS 型**,故一次最多挂 2 张,与 8082 串行现实一致。

## 6. 开工 → 交付

0. **先建 worktree**(一切功能票都在 worktree 做)
   ```
   git fetch origin main
   git worktree add --detach D:/code/yangzhou-wt-<票号> origin/main
   cd D:/code/yangzhou-wt-<票号>
   yz items branch YPJ-N feat/YPJ-N-<slug> --base main
   ```
   - 目录名 `yangzhou-wt-<票号>`(不带 `YPJ-`);**主 checkout 保持 main 干净**。
   - `yz items branch` 的 git 动作作用于当前目录,**必须在 worktree 里跑**。
   - 接班 / 开工前先 `git fetch origin main`,基线落后先合 main 再动手。
   - handoff 只在主 checkout `.scratch/handoff/CURRENT.md` 维护。

1. **看票** `yz items show YPJ-N` —— 回读状态 / 指派 / sprint;**看板 To Do 序为准**,不信 handoff 快照。
2. **指派自己** `yz assign YPJ-N 老大|老二`(顶层命令;`yz items assign` 是挂 sprint)。随后 `yz items move YPJ-N In Progress`。开工三步:① assign 自己 → ② 建分支 + 转 In Progress → ③ worktree 里写码 / 写文档。
3. **分支经 yz 建** `yz items branch YPJ-N <branch> --base main`
   - 守卫建完远端后自动 `git fetch` + `git switch`;「工作区脏未切换」必须手动切,并 `git branch --show-current` 回读。
   - **禁 `git checkout -b`**(票面 `gitRefs` 空、`yz items log` 断链,move QA 守卫会拦)。
   - **叠放分支**:后票基于前票未合分支 → `--base <前票分支>`;前票合入 main 后**必须** `git rebase --onto origin/main <前票基点> <本票分支>` 再建 PR。
4. **spec 先于代码**:功能 / 行为票先立 `docs/spec/00NN`(三件套 + 用户过目);**spec commit 必须是本分支第一个 commit**。取号 `node D:/code/mianyang/tools/spec-next.mjs`(并发的线各自先跑,撞号后者让号);**子票复用父票 spec,不单独出**(前提:父票 spec 明确覆盖该切片);新 spec 放 `docs/spec/` 根,sprint 换季搬进 `docs/spec/<代号>/`(见 `docs/spec/README.md`),**全局唯一、一文件一号**。
5. **实现 + 自测 → move QA**
   - 自证:`gradle build` + `integrationTest` + 单测绿(`ktlintFormat` / `pnpm run format` 先跑);e2e / api.http **不跑**。
   - 票面追加 `## 验证清单`(格式见 §7),**先落票面再迁移**。
   - `yz items move YPJ-N QA`。守卫校验三样:① `## 验证清单` 段存在且每行可解析;② 票有 `branch` gitRef;③ **远端 `origin/<branch>` sha == 本地 HEAD**。拦下时按提示补齐,**不要绕过**。
   - **开发到此停手**:不建 PR、不跑 e2e。

### 6.1 worktree 纪律(建 / 用 / 清)

- **生命周期**:开工建 → 票进 **Done** 后 `git worktree remove D:/code/yangzhou-wt-<票号>` + `git worktree prune`。**PR 未合不清理**;本地分支照 §10 永久保留。
- **并行前提**:每票独立 worktree;共享串行资源不变(e2e / api.http 8082、dev 3001、prod 3000)。
- **不撞车**:同一文件被两张在飞票碰,票面 rtc 先声明并约定先后;合并按 §10 祖先链守卫。
- **叠放分支**:同 §6 第 3 步。
- **构建烤哪个检出**:`app-infra.ps1 rebuild` 只烤当前检出 —— 在该票 worktree 里拉服务 / 复验,不要在主 checkout 烤别票代码。

## 7. 验证清单(票面固定段落)

```markdown
## 验证清单

- [ ] e2e:web/e2e/<文件名>.spec.ts
- [ ] api.http:<api.http 段名>
- [ ] manual test:<独立可做的步骤:前置数据 + 动作 + 期望>
```

- 条目三选一,可多条;**不需要的条目整行不写**。
- **清单段到下一个 `## ` 为止**:段内任何不可解析行都会被守卫判红(一句「注:…」也会拦)。要说明就写在清单段**之前**。
- `e2e:` 行**整行只写路径**,任何括号注释都会被当过滤正则 → 0 执行。
- manual test 条目要能独立照做(前置 + 动作 + 期望同句);细节档 `docs/testing/manual-cases/<日期>-<票号>.md`。
- 纯文档票三类全不写 = 无清单 → 守卫「按纯文档票放行」,Runner 直接建 PR。
- 怎么写、怎么跑、判红标准看 `testing.md` 与对应 skill。

## 8. QA 阶段(QA Runner,自动)

**取票**:从 QA 列按队列取 —— ① **返工票优先**(进入 QA ≥2 次);② 同批按**最近一次进入 QA 时刻**升序(时间源 = item activity)。

**单实例纪律**:`main.mjs` 启动即取 `.qa-runs/qa-runner.lock`;锁属活进程 → 打印「已在运行(PID n)」并退出;锁属死进程 → 覆写自愈;退出只清自己的锁;**空转每 5 分钟一行 `idle poll…` 心跳**。

**运维口径**:
- 起停:`cd D:/code/yangzhou-qa && node D:/code/mianyang/flow-engine/qa-runner/main.mjs`(**必须用主仓脚本路径**:运行时克隆的 HEAD 被搬到在飞票分支后会执行旧代码)。
- 杀进程按 PID,**严禁 `taskkill /IM node.exe`**。
- 代码改动走主仓分支,**不在运行时克隆里提交**。

**一轮的执行与出口**:

| 情况 | 动作 | 通知 |
|---|---|---|
| 无分支引用 / 无清单 | comment + 退回 In Progress + **置顶** | Slack 退回 |
| 环境故障(setup-lock 拿不到 / 8082 无响应) | `alertEnv`,**不改状态不改指派**(可重试) | Slack 环境故障 |
| 构建失败(编译 / lint) | comment 失败输出 + 退回 + 置顶 | Slack 退回 |
| 清单项红(e2e / api.http) | comment(失败项 + 输出摘要 + `.qa-runs` 目录)+ 退回 + 置顶 | Slack 退回 |
| 全绿 + 有 manual test | `move Manual Test` + **assign 用户** | Slack 待手工测试 |
| 全绿 + 无 manual test | `gh pr create --base main --head <分支> --title "YPJ-N: …" --body-file` | Slack PR 已建 |

**打回后谁接**:退回即**保持原开发者指派** + 置顶;唯一合法接手人 = 原开发者(§11)。引擎侧 `qa-rework` → `wake-dev`(幂等键 `rework:<票>:<runId>`);停滞 / 逾时告警三档(`stale → nudge` 日桶、`pipeline-idle` 6h、`action-stuck` P0),**不自造新阈值**。手工起的 dev 会话不在 `state.sessions` 台账 → `session-watch` 看不见;老二无 session / 凭据 → 引擎不派它(见 §3 派活规约)。

- **幂等与韧性**:同 `headSha` 已绿不重复构建;fetch 抖动只记日志进下一轮;动作失败必须落 run.log / 票面,**静默失败 = 无限重跑**。
- **PR 必带 `--head`**;建完 `gh pr view <号> --json headRefName` 回读。

## 9. 手工测试(人做)

1. 用户在 dev(3001)按清单实测 → **结果写票面 comment**(通过项 / 失败项 + 复现步骤)→ **不改状态**,`yz assign YPJ-N <原开发 agent>`。
2. 原开发者读到「通过」→ **建 PR**;读到「失败」→ 修复,搬回 In Progress 并**置顶**,回 §6。
3. 手测前 `D:/code/mianyang/flow-engine/script/app-infra.ps1 rebuild dev`(只烤**当前检出**,不 fetch 不 checkout);手测产出(临时项目 / 成员)测完清理。

## 10. PR 与合并

- **PR body 用模板**(Summary / Evidence / Merge Danger),Evidence 必须含票面实测证据。
- **合并前必查祖先链**:`git log --oneline main..<要合的分支>` **只允许本票 commit**。`--ff-only` 只保证无分叉,**不保证只带自己的 commit**(台账 A118)。杂项 docs **直接在 main 上 commit + push**,不借道功能分支。
- **合并后同回合完成**:
  1. `git checkout main && git pull --ff-only`;
  2. 删**远程**分支(`git push origin --delete <branch>`);**本地分支永久保留**(`gh pr merge --delete-branch` 禁用);
  3. 等 webhook 推 Done → 约 1 分钟后 `yz items show` 核对;**webhook 未推才手工兜底** `yz items move YPJ-N "Done"`,并查 `gh api repos/jcwhmn/yangzhou/hooks/<id>/deliveries`;
  4. 扫父票:子票全 Done → 父票 Done,否则 In Progress;
  5. 清 worktree:`git worktree remove D:/code/yangzhou-wt-<票号>`(票已 Done)→ `git worktree prune`。
- **收口执行**:上述五步不在本仓手做 —— 引擎 `close-chain` 已按 `close:<PR>:1..6` 实现(3.9);需判断的(冲突、CI 红、webhook 未推排查)交 `wake-dev` / 人工。本仓只管入 PR 前的状态与票面。

## 11. 接班 / 停手前自检:先扫自己的三张表

**先跑一次扫描**:`node D:/code/mianyang/tools/next-work.mjs --as 老大`(只读;一次拿全本节的三张表 + §11.1 七源,给出「下一动作 + 可复制命令」,`--json` 给程序用)。输出「0 项待处理」= 三表与七源 1–4 全空。

**任何 agent 在收口 / handoff / 等用户前必须先做这三项**,顺序固定,结果写进 handoff。

1. **Manual Test 列里指派给自己的票**:读最近 comment ——
   - 用户回「通过」→ 按 §9 建 PR,**然后继续 §11.1**;
   - 用户回「失败 + 复现步骤」→ 修复,**搬回 In Progress 并置顶**,回 §6;
   - 无 comment / 只有 Runner 的「转人工」→ **不动票**,票面记「等用户手测」,**继续 §11.1**。
2. **In Progress 列里指派给自己的票**:核是否 **QA 打回的返工票**(最近 comment 有 `[QA Runner] 验证失败` 且刚迁回)—— 是则最高优先级,就地复用热上下文。
   - **返工在该票原 worktree 续做**:不回主 checkout;原 worktree 已清则按 §6.1 重建后 `git switch <原分支>`。主 checkout 停在功能分支 = 事故(台账 A117)。
   - **跨 agent 的打回由 boss 派活**:自己扫只覆盖本人名下;老二名下的返工由 boss 每轮 `next-work.mjs --as 老二` 扫出后派开发会话。
3. **In Review 列里指派给自己的票**:查 PR CI(`gh pr checks <PR号>` / `gh run view <run> --log-failed`),**红即修**(推同分支,票停留 In Review)。四类常见根因:
   ① **jacoco 分支覆盖率门禁**(service 新分支只有集成测试 → 补 `src/test` 单测);
   ② **`next build` 的 tsc**(改了测试文件也要重跑);
   ③ **格式门**(ktlint / prettier);
   ④ **前端 vitest 分组覆盖率阈值**(必须 `vitest run --coverage`)。
   全绿 = 静默等用户合并,不重复留言。

**自检结论必须落持久工件**:handoff「下一动作」首行写「已扫:ManualTest(自己)= X / InProgress(自己)返工 = Y / InReview(自己)CI 红 = Z」,空也写「无」;并写「下一步取活来源 = §11.1 第 N 源」。

### 11.1 取活:七源按序,取到即开工

**任何一次交付动作(move QA / 建 PR / 修完返工 / 手测通过)完成后都不空转**,按固定顺序检查,**取到即开工,再回表头循环**,直到 §11.2 判据全满才停:

| # | 源 | 动作 | 谁拍板 |
|---|---|---|---|
| 1 | **failed check**:本人名下 In Review 票 CI 红 | 红即修(推同分支) | 自主 |
| 2 | **通过的 manual test**:Manual Test 列自己的票,用户已单发「通过」 | 按 §9 建 PR | 自主 |
| 3 | **failed QA**:本人票最近 comment 有 `[QA Runner] 验证失败` | 最高优先级返工,回 §6 | 自主 |
| 4 | **当前 sprint 看板 To Do 中已分配给自己的第一项**(boardOrder 序,不跳序) | 走 §6 开工(分支经 yz 建、spec 先行) | 自主 |
| 5 | **本人名下 backlog / 无 sprint 的 To Do** | 列候选(编号·顺位·预估·依赖)→ **提案给用户**,等「拉进来」再取 | **人(排期)** |
| 6 | **看板 To Do 中未分配给任何人的第一项** | 列候选 + 顺位理由 → 提案给用户;可先做**不计 WIP 的准备工作**(读码、spec 草案,不入库) | **人(派工)** |
| 7 | **不计 WIP 的主线维护**(可自主) | 见 7.a–7.d,做完再回表头 | 自主 |

7.a **打回 / 失败票的侦察**:读 QA run 日志与复现,写归因 comment(侦察不越权限改别人票面状态)。
7.b **本人父票 / 依赖链的验证与台账**:基线复测、flake 复跑、`docs/planning/问题处理记录.md` 补录。
7.c **PR 巡检**:`gh pr list --state open` 的 CI / 冲突;`gh pr checks` 单个确认。
7.d **下一张票的预研**:读实现、找坑、起草 spec(**草案不 commit**,本票分支建了才落)。

- 整张表可由 **`node D:/code/mianyang/tools/next-work.mjs --as <名>`** 一次扫完;唤醒会话(judge `notify-wake` 冷启)会跑 `next-work.mjs` 并把前 3 条塞进唤醒语。清单输出三段:待处理 / 提案(需人拍板)/ 无动作计数(含「等用户手测 N 张」,handoff 直接抄)。
- 第 4 源 `move In Progress` 撞 **WIP 409** → 不硬闯,停手上报用户(额度被谁占着,让人拍板)。
- 第 5/6 源的发问**不算停手**:提完候选,先做第 7 源里能自主做的。
- 本条是 §6「开发到此停手」的例外来源;唤醒通道的「不自动取新票」仅限唤醒会话决策域,与此不冲突。
- **等待人工手测不算停手理由**:票躺在 Manual Test 只消耗「不可控等待」,不占 WIP 执行位;WIP 仍有额度就必须继续取活。

### 11.2 停手判据:五条全满足才可停

1. 三表(§11)扫完无红、无待修返工;
2. §11.1 第 1–4 源全空;
3. 第 5/6 源的**候选提案已发到票面或对话**(不是攒在脑子里);
4. 第 7 源 a–d 已做完或确认无可做;
5. handoff 已写:已扫三表结果 + 七源各条结论 + 候选清单 + 停手原因(`next-work.mjs` 三段输出可直接粘)。

**违反判据停手 = 空转事故**,与「交付未验证」「未 push 就 move QA」同级;复盘记 `docs/planning/问题处理记录.md`。

## 12. 唤醒通道

**mailbox**:`.scratch/mailbox/<agent>.jsonl`,一行一条 ping:
```json
{"id":"notif:<notificationId>","at":"…","source":"notification","summary":"YPJ-544 status_changed To Do→QA"}
{"id":"pr:482:CONFLICTING","at":"…","source":"pr-conflict","summary":"PR #482 feat/YPJ-523-x(YPJ-523) 与 main 冲突:Service.kt, ApiTest.kt"}
```
- **幂等键 = `id`**;消解 = 追加 `{"id":…,"resolved":true}`(处理完必须消解,**不消解 = 节流到期后再次唤醒**)。

**watcher 每 30s**:
1. **通知源**:`GET /api/notifications` 未读 → ping。**首启基线**:存量未读先全标 resolved,只对之后的新通知产 ping。
2. **PR 冲突源**:`gh pr list --state open --json number,headRefName,mergeable`;
   - `CONFLICTING` → ping(摘要必带 PR 号 / 分支 / 票号 / 冲突文件 ≤5);
   - `UNKNOWN` **不是冲突**(GH 重算中),不产 ping 也不消解;
   - 消解自判:仅 `MERGEABLE` 或已不在 open 列表;
   - `gh` 故障只跳过该源,不计 agent 失败退避。
3. **@mention 源**:comment 里 `@<精确显示名>` → 该成员收 kind=`mentioned` 通知(进 mailbox)。
   - 只认精确显示名;**长名优先**;围栏块与行内反引号内的 @ 不解析;@ 自己不通知;未知名字静默;同人多次 @ 只一条;
   - **被 @ 者只收 `mentioned`,不重复收 `commented`**;其余相关人照旧收 commented。

**唤醒**:有 pending 且节流 5min 到期且退避到期 → 单飞 spawn `cmd /c "pi --print"`(cwd = 该 agent 检出目录),**唤醒语走 stdin**、恒定模板;失败退避 1min→2min→**第 3 次落 `<agent>.dead.jsonl` + toast 并停止唤醒**(删死信文件即复活)。

**恒定唤醒语**:
```text
【唤醒】<agent>,触发: <summary>
按 docs/agent/workflow.md §接班/停手前自检 执行:
1) 扫三张表 + 本人名下 open PR 的冲突/CI
2) 有活 → 按 workflow 处理,做完把结果写进 .scratch/handoff/CURRENT.md 的 <线> 段
3) 无活 → 回一句「无待办」即停(「无活」= §11.2 五条判据全满,含七源各条结论;不是「三表扫完」)
禁区(必须人做):迁移/发布/删数据/合并 PR/改流程真相源;遇到写票面 comment 请人拍板。
```

**PR 冲突的修法**:`git fetch origin && git rebase origin/main` → 解冲突 → 验证 → push,**不改票状态**(票仍 In Review)。

**明确不做**:不按事件分派动作;不续 TUI 已开 session;不自动取新票 / 合并 PR;`To Do 新票` 与 `PR 待合并审阅`**不产 ping**(人的决策)。

**运维**:未读通知唤醒已并入 judge(MIANYANG-77,`flow-engine/actions/notify-wake.mjs`);`WAKE_DRY` / `WAKE_PI_CMD` 随 wake-watcher 一并废弃,改由 `policy.auto` 与 `agent.wakeSessionPrefix` 控制。

## 13. 排期纪律

① 每个新 item 建票必带预估(守卫强制);② item 进 sprint 必设预计开始时间,结束 = 开始 + 预估换算(DATE 粒度:不足一天 = 当天,跨天进一);③ 甘特计划线依赖此纪律;④ CLI 已支撑(`--estimate`、`items schedule`)。

## 14. 复杂票拆解

复杂票(多端 / 多面、预估超一个会话)**用子 item 拆**:父票下建子票(带预估、挂当前 sprint),一子票一分支一 PR,各自走完流程;父票随子票全 Done 而 Done。**不做同票多切片连续 PR**。

## 15. sprint 收口

> 排 / 切 sprint、插票门、类型与容量见 `sprint-rules.md`。

- **收口 = 承诺集全 Done + 插入票 Done 或显式移出** → 用系统组动作关闭 sprint;承诺票未完成优先带入下一 sprint,移出必须显式记去向,不得静默丢弃。
- **账本**(每次收口由 agent 出,模板 = V35 复盘):承诺 / 插入 / 移出 / 完成 / 顺延 + 预估 vs 实际 + 一句话诊断。
- **sprint 退化为工作日志的预警**:承诺集只占小头、每天都有插入 → 主动提示用户。
- handoff 换届:`.scratch/handoff/CURRENT.md` 挪 `archive/YYYY-MM-DD-YPJ-N.md`,不覆盖;只在主 checkout 执行。

## 16. 过程档案与台账

- **每个绿点就地 commit**(消息带票号 + 绿点说明),不攒「一票一提交」;PR squash 进 main,本地分支留细粒度历史。
- **诊断类事故必记台账** `docs/planning/问题处理记录.md`(A1xx):症状 / 根因(实锤) / 处置 / 预防。

## 17. 工具速记

- `yz` 命令陷阱:`yz assign`(指派)≠ `yz items assign`(挂 sprint);`items move <ID> <状态名>`;`items show --json` 里 itemId 是 UUID。
- **CLI jar 陈旧会静默骗人**:改过 CLI 后先 `gradlew :cli:jar`;CLI 对**未知开关静默忽略**。
- 容器:`D:/code/mianyang/flow-engine/script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>`;3000/8080 = prod,**3001/8081 = dev(仅手工)**,8082 = test(唯一自动化主场)。`rebuild` 只烤当前检出:**复验某分支前先在该 worktree checkout 到该分支再 rebuild**。
- 端口占用先按 PID 找进程,**严禁 `taskkill /IM node.exe`**。
- git-bash 下 `cmd //c ...`(否则 `/c` 被当路径)。
- worktree:`git worktree add --detach D:/code/yangzhou-wt-<票号> origin/main` → 进目录跑 `yz items branch`;`git worktree list`;票 Done 后 `git worktree remove <目录>` + `git worktree prune`。
- 多行正文 / 长文本用 `--desc-file`(或 `--n`);`head -N` 会截断 `yz` 列表输出,查多票逐张 `items show`。