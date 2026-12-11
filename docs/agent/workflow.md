# workflow — 票务与交付流

> 由 AGENTS.md §真相源 触发加载:开票/推进状态/指派/排期/分支/PR/合并/sprint 收口前必读。

## Issue 工作流(PR 模式;票在 YPJ 项目,2026-10-06 起 Linear 冻结只读)

1. 开工:`git checkout main && git pull --ff-only`(分支经 yz 创建,见下);同时 `yz assign YPJ-{N} me && yz items move YPJ-{N} "In Progress"`(开工须有主,未 assign 会被 move 409 拒);开工票**必须挂当前 sprint**(`yz items assign YPJ-{N} <当前sprint>`;立票可不挂留 backlog,但开工动作必须含挂 sprint--不允许悬空票:sprint 过程零痕迹=回顾漏计,YPJ-174 裸闭案例,2026-11-13 用户定,废除 10-24「不自动挂」口径);**分支经 yz 创建并关联 item**(2026-10-12 定,YPJ-27 起 CLI 直建:`yz items branch YPJ-{N} <type>/YPJ-{N}[-依赖票号][-英文slug] --base main`,命名=spec 0036 v2(`cwjiang/` 前缀规则已废弃,2026-10-16 用户纠正);`yz log` 依赖该关联;本地对应 `git fetch && git switch` 跟踪远端新分支）；**做哪张票以当前看板 To Do 顺序为准**——handoff/队列快照可能过期，开工前重新核对，不按旧快照径自动工（2026-11-28 YPJ-135 误序教训））
2. **spec 门(编码硬门,2026-11-28 立;YPJ-284 偷跑、YPJ-135 复发教训)**:读票面判断票性;凡功能/行为变更票,先立 spec(`docs/spec/00NN`,三件套与「用户过目后才编码」见 development.md)并 commit+push;**spec 提交必须先于任何实现提交**。票面标注「spec 编号接续」的 task 票同样先 spec。自检句:本分支第一个代码 commit 之前,spec 文件的 commit 已存在?
3. 实现带测试,跑全相关验证
4. PR:`gh pr create --base main --title "YPJ-{N}: ..."`;开出后 webhook(pr_opened 规则)自动推 In Review,手动 `yz items move YPJ-N "In Review"` 降为兜底
5. **停**,等用户审阅合并
6. 合并后同回合完成:`git checkout main && git pull --ff-only` → 删远程分支(`git push origin --delete <branch>`;**本地分支永久保留不删**,2026-11-01 定,过程考古走 `git log <本地分支>`;`gh pr merge --delete-branch` 连本地一起删,**禁用**;GitHub 侧 refs/pull/N/head 仍可回溯,YPJ-69)→ **等 webhook 推 Done**(2026-12-04 用户定:QA 状态已移除,workflow = To Do→In Progress→In Review→Done;合并秒级触发 pr_merged 规则直推 Done,**不再手动 move**)→ 约 1 分钟后 `yz items show` 核对已 Done;**webhook 未推才手动兜底** `yz items move YPJ-{N} "Done"`,并查 `gh api repos/jcwhmn/yangzhou/hooks/702871620/deliveries`(403 = secret/funnel 链路,见 environment.md webhook 节)→ 扫父 item:子票全 Done 则父票 Done,否则 In Progress。PR 已合而 item 停 In Progress = 流程破损态。

## 票卡排期纪律(2026-11-17 定,用户拍板)

① 每个新 item 建票必带预估时长(estimateValue+estimateUnit);② item 进 sprint(backlog 拉入或建票直挂)必设预计开始时间,结束时间 = 开始 + 预估工作时长换算(DATE 粒度:不足一天=当天,跨天进一);③ 这是 dogfood 流程纪律兼未来系统强约束的先行版(甘特计划线需要,见 `docs/requirement/甘特图 SRS.md`);④ CLI 已支撑(2026-11-25 核实):建票 `--estimate 4h/2d/1w`(YPJ-186)、`items schedule`(YPJ-208/0138,due 缺省按 start+estimate 铺算);原缺口票 YPJ-207 已关闭(superseded)。

## 复杂票拆解(2026-11-22 用户定)

复杂票(多端/多面、预估超一个会话)**用子 item 拆**:父票下建子 item(每子票带预估时长、挂当前 sprint),一子票一分支一 PR,各自走完 In Progress→In Review→Done;父票随子票全 Done 而 Done。**不做同票多切片连续 PR**(2026-11-22 YPJ-226 特例获用户同意,仅限该票,不复用)。

## sprint 收口

> 排/切 sprint、中途插票、类型与容量规矩见 `sprint-rules.md`(2026-12-09 V35 复盘后立)。

sprint 全部票 Done 时,主动提醒用户做 sprint 收口/handoff(由用户执行);handoff 换届将 `.scratch/handoff/CURRENT.md` 挪 `.scratch/handoff/archive/YYYY-MM-DD-YPJ-N.md`,不覆盖。**handoff 只在主 checkout(`D:\code\yangzhou`)执行**:`.scratch/` 是 gitignore 的 per-checkout 目录,worktree 里写出的 handoff 主 agent 看不到、删 worktree 即丢;在 worktree 里必须显式写主 checkout 的绝对路径。切 sprint(rollover)走 YPJ-116 一键 API(`actions/start` + closeActive/carryOver,web 弹窗预览同款),不再手工完成+逐条迁移。

## 过程档案(2026-11-01 立,YPJ-131 复盘)

每个验证绿点就地 commit(消息带票号+绿点说明),不攒「一票一提交」;PR squash 不变——main 干线干净、本地分支留全程细粒度历史。

## 工具速记

- `cmd //c yz …` 直跑;`head -N` 会截断 yz 列表输出,查多票用 `yz items show` 逐票
- 票务 API 直调模板、session 位置、坑(编号非主键/checklist 单数/409)→ skill `C:\Users\Administrator\.pi\agent\skills\yangzhou\SKILL.md`
