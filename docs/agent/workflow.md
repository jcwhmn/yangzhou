# workflow — 票务与交付流

> 由 AGENTS.md §真相源 触发加载:开票/推进状态/指派/排期/分支/PR/合并/sprint 收口前必读。
> **真相源声明(2026-12-19 用户拍板「新流程全面取代旧流程」):本文档 = 唯一流程真相源;`docs/agent/archive/`、各 worktree/checkout 本地笔记与 handoff 副本一律不算数。handoff 只在主 checkout(`D:\code\yangzhou`)`.scratch/handoff/CURRENT.md` 维护一份;worktree 线接班前必须先 `git fetch origin main` 并同步最新 main,再读主 checkout 的 handoff。发现手头流程口径与本文冲突 → 以本文为准并向用户报告差异。**
> 2026-12-14 改版(YPJ-478):多 agent 并行开发 + 专职 QA 串行收口,状态机扩为五段,新增验证清单约定。
> 流程图(状态机 + QA Runner 全部出口)= `docs/agent/workflow-flow.puml`(PlantUML;改了流程必须同步)。

## 角色与分工(2026-12-13 用户拍板,日记 workflow v2)

| 角色 | 载体 | 职责边界 |
| --- | --- | --- |
| **老大** | 主 checkout `D:\code\yangzhou` | 认领 item,实现到「build + integrationTest + test 全绿」为止,移 QA |
| **老二** | worktree `D:\code\yangzhou-wt` | 同上 |
| **QA** | 独立 worktree(见 YPJ-480) | 唯一消耗串行资源(e2e / api.http / 8082)的角色;见 §QA 阶段 |
| **用户** | — | 手工测试执行与结果回填;PR 审阅合并;所有不可逆决策 |

将来可能加 **Reviewer** agent 专做 PR review,届时插在 QA 与 In Review 之间。

**并行的边界**:`gradle build` / `gradle integrationTest` / `pnpm test`(vitest)彼此独立,多 agent 可同时跑;**e2e 与 api.http 串行**(8082 单实例),dev 也串行(人无法同时看两个 dev),prod 只在 main 上建。故把串行环节整体收口给 QA,开发 agent 不碰。

## 建票与指派规约(2026-12-17 用户拍板)

指派的唯一语义 = **谁当前持球**,不是「归属」:

| 阶段 | 指派给 |
|---|---|
| 建票(含子票拆分) | **不 assign**(留空;默认落 `me` 的要改掉) |
| In Progress / QA / In Review | **开发者自己**(`老大` / `老二`) —— 2026-12-18 用户修:票要能一眼看出是谁的,不派 `QA Agent` 也不派 `me` 掩盖归属;QA Runner 扫 QA 列、审阅合并由人做,都不靠指派认领 |
| Manual Test | **用户(`me`)** —— 手工测试由人做 |
| Done | 不动 |

- **QA 阶段也留在开发者本人名下**(2026-12-18 用户修:派给 `QA Agent` 后看板上看不出票是谁的,「要靠猜」)。QA Runner 从 **QA 列**按队列取票,不靠指派认领;返工打回同样留在原开发名下(workflow §6/§7)。
- 自检句:建完票先 `yz items show YPJ-N` 看指派;出现 `指派:me` 而非「空」= 违反本规约。

## 状态机

```
To Do → In Progress → QA → [Manual Test] → In Review → Done
                        ↑                    ↑
                        └── 失败回派 ────────┴─ 手工测试后回原开发者验证
```

- **Manual Test 为可选段**:验证清单里有 manual test 条目才走。
- **In Review / Done 仍由 webhook 驱动**:`pr_opened` → In Review,`pr_merged` → Done(2026-12-04 定,见 §收尾)。**例外(YPJ-524,spec 0307)**:目标为终态且该 item 有**未完成子条目** → 不自动转,留痕「跳过自动完成」——与手动路径 409 同一不变量;伞票被文档 PR 标题机械推 Done 的事故见台账 A114。
- **CI check 红(PR 已开、票在 In Review)= 球回 dev(YPJ-484,spec 0294)**:webhook 收 `check_suite` 失败 → 票面 comment(失败 check 名+链接)+ assign 回原开发 + 站内通知,**状态不动**;状态回退/置顶归 YPJ-485。前置:GitHub 仓库 webhook 需勾 **Check suites** 事件。
- **QA / Manual Test 两列 statusType 归 IN_PROGRESS 型**,计入 474 人 WIP(默认 2):QA 一次最多挂 2 张,与 8082 串行现实吻合,不需另设规则。列由 YPJ-479 配置落地。**伞票(有未删子票的父票)不计额度**(YPJ-525,spec 0308,2026-12-18 用户拍板:伞票没有实现)。

## 验证清单(票面固定段落,2026-12-13 拍板)

开发 agent 进 QA 前,在票面 `description` 末尾追加固定段落,QA agent 只按此执行,不自行扩大范围:

```markdown
## 验证清单

- [ ] e2e:web/e2e/<文件名>.spec.ts(只打 8082)
- [ ] api.http:<api.http 段名>
- [ ] manual test:<步骤 1>
- [ ] manual test:<步骤 2>
```

- 条目三选一,可多条;**不需要的条目整行不写**(不写 `- [ ] e2e:不需要`)。
- manual test 条目要能独立照做:前置数据 + 动作 + 期望结果同句写清,不能只写「测一下看板」。
- **不用依赖清单承载验证任务**:依赖清单是 item 间阻塞关系(472 门禁),塞验证任务属语义超载(2026-12-13 拍板)。验证项结构化需求将来走 Attribute(ADR-0003),跑顺再说。
- 纯文档票默认三类全不写 = 无验证清单 → QA 直接建 PR。
- 与 `testing.md` 的分工:本段落只说明「哪些验证要做」;怎么写、怎么跑、判红标准一律看 `testing.md` 与对应 skill。

## Issue 工作流(PR 模式;票在 YPJ 项目,2026-10-06 起 Linear 冻结只读)

1. **开工**:`git checkout main && git pull --ff-only`(分支经 yz 创建,见下);同时 `yz assign YPJ-{N} <自己:老大|老二> && yz items move YPJ-{N} "In Progress"`(开工须有主,未 assign 会被 move 409 拒;**多 agent 后一律 assign 自己的 agent 名,不再用 `me`**——`me` 是登录账号 jcwhmn,不等于 agent 身份,2026-12-17 用户纠正);开工票**必须挂当前 sprint**(`yz items assign YPJ-{N} <当前sprint>`;立票可不挂留 backlog,但开工动作必须含挂 sprint——不允许悬空票:sprint 过程零痕迹=回顾漏计,YPJ-174 裸闭案例,2026-11-13 用户定,废除 10-24「不自动挂」口径);**分支经 yz 创建并关联 item**(2026-10-12 定,YPJ-27 起 CLI 直建:`yz items branch YPJ-{N} <type>/YPJ-{N}[-依赖票号][-英文slug] --base main`,命名=spec 0036 v2(`cwjiang/` 前缀规则已废弃,2026-10-16 用户纠正);`yz log` 依赖该关联;本地对应 `git fetch && git switch` 跟踪远端新分支;**合并动作只从 origin/main 建 remote 分支**,本地 `git checkout -b` 断链);**做哪张票以当前看板 To Do 顺序为准**——handoff/队列快照可能过期,开工前重新核对,不按旧快照径自动工(2026-11-28 YPJ-135 误序教训)
2. **spec 门(编码硬门,2026-11-28 立;YPJ-284 偷跑、YPJ-135 复发教训)**:读票面判断票性;凡功能/行为变更票,先立 spec(`docs/spec/00NN`,三件套与「用户过目后才编码」见 development.md)并 commit+push;**spec 提交必须先于任何实现提交**。票面标注「spec 编号接续」的 task 票同样先 spec。自检句:本分支第一个代码 commit 之前,spec 文件的 commit 已存在?纯文档/流程票不需要 spec,文档本身即交付物。
3. **实现带测试**,验证到 **build + integrationTest + test 全绿** 为止(e2e / api.http **留给 QA**,开发 agent 不跑);每个绿点就地 commit(消息带票号)
4. **写验证清单**:在票面追加 `## 验证清单` 段落(格式见上);清理不该交给 QA 的东西(临时调试数据、未提交的 seed 脚本)
5. **移 QA**:先按 §验证清单 写进票面 description,**再** `yz items move YPJ-{N} "QA"`;指派留在自己名下(不派 `QA Agent`,2026-12-18 用户定)。**开发 agent 到此停手**,不建 PR、不跑 e2e。顺序不能反:清单未落票面就迁移 → Runner 立即判「缺验证清单」打回(2026-12-18 YPJ-525 实锤)
6. **QA 阶段**(QA agent 执行,2026-12-13 定):
   - 按验证清单逐项跑;**e2e / api.http 只打 8082**(规矩见 environment.md 与 testing.md)
   - 全绿 + 清单无 manual test → 直接建 PR(`gh pr create --base main --head <分支> --title "YPJ-{N}: ..."`,body 用 `--body-file`);webhook 自动推 In Review
   - **`--head <分支>` 必带**(2026-12-17 事故:worktree 里多个功能分支轮换,漏 `--head` 时 gh 取「当前 checkout 分支」——曾把 A 票的 PR 建在 B 票分支上,标题写 A、合进去的是 B,导致 A 票标 Done 而其实现从未进 main,事后靠重开 PR #469 补救)。建完 PR 立刻 `gh pr view <号> --json headRefName` 回读分支名与票号是否对得上。
   - 全绿 + 清单有 manual test → `yz items move YPJ-{N} "Manual Test"`,assign 给用户,并发通知(编排器出口)
   - 任一失败 → 票面留 comment 写清失败项与原始输出摘要,assign 回**原开发 agent**(473 活动记录可查),状态回 In Progress
7. **手工测试**(用户执行):按清单 case 实测 → **结果写 comment**(通过项 / 失败项 + 复现步骤)→ **不改状态**,`yz assign YPJ-{N} <原开发 agent>`
8. **原开发者验证手工测试结果**:通过则建 PR(同 §6 无 manual test 分支),开完 PR **指派保持在原开发名下**(2026-12-18 用户修,不再 `assign me`;审阅合并仍由人做,票面归属一眼可辨);不通过则按 comment 修复,回 §3。**搬回 In Progress 时一律置顶**(`POST /projects/{key}/board-order/apply`,与 runner 自动打回同规则,2026-12-14 决策 2)
9. **PR 开出后停**,等用户审阅合并
10. **合并后同回合完成**:`git checkout main && git pull --ff-only` → 删远程分支(`git push origin --delete <branch>`;**本地分支永久保留不删**,2026-11-01 定,过程考古走 `git log <本地分支>`;`gh pr merge --delete-branch` 连本地一起删,**禁用**;GitHub 侧 refs/pull/N/head 仍可回溯,YPJ-69)→ **等 webhook 推 Done**(合并秒级触发 pr_merged 规则直推 Done,**不再手动 move**)→ 约 1 分钟后 `yz items show` 核对已 Done;**webhook 未推才手动兜底** `yz items move YPJ-{N} "Done"`,并查 `gh api repos/jcwhmn/yangzhou/hooks/702871620/deliveries`(403 = secret/funnel 链路,见 environment.md webhook 节)→ 扫父 item:子票全 Done 则父票 Done,否则 In Progress。PR 已合而 item 停 In Progress = 流程破损态。

### QA 队列排序(2026-12-13 拍板)

QA 一次只做一张,取队列时按:

1. **返工票优先**(进入 QA ≥2 次):改动小、上下文热,先清掉
2. 同批内(含返工票之间)**按最近一次进入 QA 的时间升序**

时间源 = item activity 端点(`GET /api/items/{itemId}/activity` 取 `kind=status_changed` 且 `newValue` = QA 状态名的最新一条 `createdAt`),不靠票面 comment 时间戳。注意 `item_status_history` 表无公开端点,勿指望它。编排器(MIANYANG-14)按同一规则取票。

## 接班/停手前自检:先扫自己的三张表(2026-12-17 定,用户拍板)

> **接班第一动作(2026-12-18 用户拍板)**:`git fetch` 后重读 **origin/main** 的 `docs/agent/workflow.md`(及关联 agent 文档)+ **主 checkout** `D:\code\yangzhou\.scratch\handoff\CURRENT.md`;**不信任本地 `.scratch` 里的 handoff 副本**(per-checkout 目录,可能过期)。

**任何 agent 在停手(收口/handoff/等待用户)之前,必须先做这三项检查**,顺序固定,结果写进 handoff:

1. **Manual Test 列里指派给自己的票**:逐张读最近 comment——
   - 用户回「通过」→ 按 §8 **建 PR**(`gh pr create --base main --head <分支>`),票随 webhook 转 In Review,agent 停。
   - 用户回「失败 + 复现步骤」→ 按 comment 修复,**移回 In Progress 并置顶**(`POST /projects/{key}/board-order/apply`),回 §3 重新验证。
   - 无 comment / 只有 QA Runner 那条「转人工」→ 用户还没测,**不动票**,handoff 里写明「等用户手测」。
2. **In Progress 列里指派给自己的票**:判断是否 **QA 打回的返工票**(看最近 comment 是否有 `[QA Runner] 验证失败` 或失败项说明,且状态刚从 QA/Manual Test 迁回)——是则**最高优先级**,优先于任何 To Do 新票,就地复用热上下文修复;不是(自己正在做的正常开发中票)则继续推进。

3. **In Review 列里指派给自己的票**:逐个查 PR 的 CI 是否红——
   - `gh pr checks <PR号>` 或 `gh run view <run> --log-failed` 定位失败项;**红即修**(推同分支,票停留 In Review,见 spec 0294 的球回 dev 语义),修完回读 `gh pr checks` 到全绿为止。
   - 常见四类失败根因:**① jacoco 分支覆盖率门禁**(service 新分支只有集成测试覆盖 → 必须补 `src/test` 单测,集成测试不计入 jacoco);**② `next build` 的 tsc**(`npx tsc --noEmit` 与 `next build` 同口径,但**改了测试文件也要重跑**,否则 Dockerfile 里的 `next build` 先红);**③ 格式门**(ktlint / prettier);**④ 前端 vitest 分组覆盖率阈值**(`vitest.config.mts` 对 `lib/**`、`app/**/hooks/**`、`app/**/utils/**`、`shared.ts`/`filter.ts`/`statusTint.ts` 各要求 lines 95 / branches 90——新纯函数文件要当场把分支打满,`vitest run` 不带 `--coverage` 不查阈值,必须跑 `--coverage`)。
   - 全绿 = 静默等待用户合并,不重复留言(webhook 已推 In Review)。

**为什么先做这三项**:① 用户手测「通过」的票停在 Manual Test = 交付链断在最后一格,别人看板时以为是自己的活;② 返工票骑在 8082/QA 串行资源上,不先清会让 QA 队列整体停摆(2026-12-17 实录:496 因验证清单格式两次空转);③ CI 红的 PR 只有自己这条线能修,用户看到的是「你的票红了」而不是「CI 在等谁」(同日实录:519 合并、496 backend check 红于 jacoco 分支覆盖率 0.84<0.85,根因是新分支只写了集成测试——skill 明写「service 业务分支 → 单元测试」)。
**自检结论必须落到持久工件**:handoff 的「下一动作」节首行写「已扫:ManualTest(自己)= X 张 / InProgress(自己)返工 = Y 张 / InReview(自己)CI 红 = Z 张」,空也得写「无」。

## 票卡排期纪律(2026-11-17 定,用户拍板)

① 每个新 item 建票必带预估时长(estimateValue+estimateUnit);② item 进 sprint(backlog 拉入或建票直挂)必设预计开始时间,结束时间 = 开始 + 预估工作时长换算(DATE 粒度:不足一天=当天,跨天进一);③ 这是 dogfood 流程纪律兼未来系统强约束的先行版(甘特计划线需要,见 `docs/requirement/甘特图 SRS.md`);④ CLI 已支撑(2026-11-25 核实):建票 `--estimate 4h/2d/1w`(YPJ-186)、`items schedule`(YPJ-208/0138,due 缺省按 start+estimate 铺算);原缺口票 YPJ-207 已关闭(superseded)。

## 复杂票拆解(2026-11-22 用户定)

复杂票(多端/多面、预估超一个会话)**用子 item 拆**:父票下建子 item(每子票带预估时长、挂当前 sprint),一子票一分支一 PR,各自走完 In Progress→QA→(Manual Test)→In Review→Done;父票随子票全 Done 而 Done。**不做同票多切片连续 PR**(2026-11-22 YPJ-226 特例获用户同意,仅限该票,不复用)。

## sprint 收口

> 排/切 sprint、中途插票、类型与容量规矩见 `sprint-rules.md`(2026-12-09 V35 复盘后立)。

sprint 全部票 Done 时,主动提醒用户做 sprint 收口/handoff(由用户执行);handoff 换届将 `.scratch/handoff/CURRENT.md` 挪 `.scratch/handoff/archive/YYYY-MM-DD-YPJ-N.md`,不覆盖。**handoff 只在主 checkout(`D:\code\yangzhou`)执行**:`.scratch/` 是 gitignore 的 per-checkout 目录,worktree 里写出的 handoff 主 agent 看不到、删 worktree 即丢;在 worktree 里必须显式写主 checkout 的绝对路径。切 sprint(rollover)走 YPJ-116 一键 API(`actions/start` + closeActive/carryOver,web 弹窗预览同款),不再手工完成+逐条迁移。

## 过程档案(2026-11-01 立,YPJ-131 复盘)

每个验证绿点就地 commit(消息带票号+绿点说明),不攒「一票一提交」;PR squash 不变——main 干线干净、本地分支留全程细粒度历史。

## 工具速记

- `cmd //c yz …` 直跑;`head -N` 会截断 yz 列表输出,查多票用 `yz items show` 逐票
- 票务 API 直调模板、session 位置、坑(编号非主键/checklist 单数/409)→ skill `C:\Users\Administrator\.pi\agent\skills\yangzhou\SKILL.md`
- `script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>` 起停容器;**rebuild 前先 `gradle :api:bootJar`**(容器打宿主旧 jar 的坑,见 environment.md)