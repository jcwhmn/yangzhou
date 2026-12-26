# workflow — 票务与交付流(v2.0)

> 由 AGENTS.md §真相源 触发加载:开票/推进状态/指派/排期/分支/PR/合并/sprint 收口前必读。
> **真相源声明(2026-12-19 用户拍板「新流程全面取代旧流程」):本文档 = 唯一流程真相源;`docs/agent/archive/`、各 worktree/checkout 本地笔记与 handoff 副本一律不算数。handoff 只在主 checkout(`D:\code\yangzhou`)`.scratch/handoff/CURRENT.md` 维护一份;worktree 线接班前必须先 `git fetch origin main` 并同步最新 main,再读主 checkout 的 handoff。发现手头流程口径与本文冲突 → 以本文为准并向用户报告差异。**
> **v2.0(2026-12-18)**:把「靠记忆的纪律」换成「机械守卫」。v1 的六段流程仍在,但其中四道门已由工具强制执行(CLI 守卫 + QA Runner + 唤醒通道),本文按**现在实际怎么跑**重写;被守卫取代的手工步骤标注「(守卫)」。
> 流程图 = `docs/agent/workflow-flow.puml`(PlantUML;**改了流程必须同步**;v2.0 版含唤醒通道与守卫)。
> **流程分层(2026-12-27 补,事故 A197 起因:两层互不引用,下层被重新发明)**
> 1. **交付规则**(票怎么走):本文 + `AGENTS.md` + `.agents/skills/*`。
> 2. **编排/执行真相**(谁驱动、哪些机械、哪些会话):Obsidian `D:\obsidian\projects\mianyang\` 下的 `flow-engine-流程.md`(as-built 真相,优先于所有 spec)、`flow-engine-Vision.md`(原则)、`flow-engine-目标与验证.md`(G1–G17 台账)、`使用手册.md`(人只做 3 件)、`flow-engine-S1..S11-*.md`(历史 spec,口径可能已漂移)。
> 3. **实现落点**:mianyang `flow-engine/`(boss/supervise/actions)+ yangzhou `script/{qa-runner,next-work,wake-watcher,spec-next}`。
> 冲突优先序:`flow-engine-流程.md`(as-built)> 设计文档 > 历史 spec;**本文件不得自造引擎已有的阈值/动作**,只指过去。

## 0. 一句话总览

```
人的意图 → 建票(带预估/挂 sprint) → dev 开工(assign 自己) → spec → 实现+自测
→ move QA(守卫:清单可解析 + 远端 sha == HEAD) → Runner 跑 e2e/api.http
→ [手工测试:人做] → dev 建 PR(--head 必带) → 人审阅合并 → webhook 推 Done
→ dev 合并回合(删远端分支 + 扫父票)
旁边:watcher 轮询通知/PR 冲突 → 冷启唤醒 agent 扫「三张表 + PR」
```

**并行边界**:`gradle build` / `integrationTest` / `pnpm test`(vitest)可多 agent 同时跑;**e2e 与 api.http 串行**(8082 单实例),统一收口给 QA Runner;dev(3001)也串行;prod(3000)只在 main 上建。

## 1. 角色与职责

| 角色 | 载体 | 职责边界 |
| --- | --- | --- |
| **老大 / 老二**(每个 agent 都一样) | **每票一个 worktree `D:\code\yangzhou-wt-<票号>`**(2026-12-21 用户定,此后一切功能票在 worktree 做) | 认领 item,实现到「build + integrationTest + test 全绿」,移 QA;PR 由开发者(过手测后)或 QA Runner 建 |
| **主 checkout** | `D:\code\yangzhou`(常驻 **main**,不切功能分支) | 管理面:文档/台账/handoff、worktree 的建立与清理;**不在这里实现功能票**;接班前先 `git fetch origin main` |
| **QA Runner** | `script/qa-runner/`(主仓代码;运行时克隆 `D:\code\yangzhou-qa`) | 唯一消耗串行资源(e2e / api.http / 8082)的角色;**单实例**(`qa-runner.lock` 守卫,双开直接拒绝) |
| **boss(调度/审计线)** | 主 checkout 管理面 + `next-work.mjs` 七源 | **只做**:看板核对、派活/唤醒、环境指路、收尾链审计、台账、把用户拍板转达。**不写码、不跑验证、不 commit/push、不替开发改票面状态**;确定性动作交脚本、需判断的交 `pi -p`(2026-12-27 定)。越界即「自己实现自己验」,审计不成立 |
| **唤醒 watcher** | `script/wake-watcher.mjs` | 轮询通知未读 + PR 冲突 → 写 ping → 节流/退避/单飞 → 冷启 `pi --print` 叫醒 agent |
| **用户** | — | 手工测试执行与结果回填;PR 审阅合并;全部不可逆决策 |

将来可能加 **Reviewer** agent 专做 PR review,届时插在 QA 与 In Review 之间。

**派活规约(2026-12-27 定;口径以 `flow-engine-流程.md` §4 / `actions/dispatch.mjs` 为准)**
- **首选引擎派活**:`node cli.mjs dispatch [--only <票>]` —— 引擎机械完成「建分支 + worktree + 指派 + In Progress」后拉起 `pi --print --session-id dev-<票>`(cwd = 该票 worktree)。会话只在 worktree 已存在时启动(`wake-dev` 遇无 worktree 返回 `skipped:no-worktree`,不猜路径)。
- **引擎不可用时的手工兵底**:`pi -p "<指令>"` 派一次性会话,cwd = 主 checkout;此时**由该开发会话自己按 §4 第 0 步建 worktree 再干活**(不预建、不替它建)。派活**必离屏**(`start /b`、`Start-Process -WindowStyle Hidden`);挂在一次性工具调用下的子进程会随调用结束被杀(2026-12-27 实锤:日志 0 字节、会话秒死)。
- 手工指令必含:票号 / 目标分支 / 已推 sha / 验收清单 / 禁区(不跑 e2e、不建 PR、不动别人的票)。
- 派完回读三样:派活日志有内容、该票 worktree 已出现、新会话 jsonl 在增长;任一没有 = 派活失败,重派。
- **机械活不派人**:引擎已实现的 auto 动作(`close-chain`/`create-pr`/`worktree-clean`/`wake-dev`/`mt-*` 等)一律交引擎,不手做、不自造脚本;需要判断的(冲突、CI 红、返工)才派会话。

## 2. 建票与指派规约(2026-12-17/18 用户拍板)

指派的唯一语义 = **谁当前持球**,不是「归属」:

| 阶段 | 指派给 |
| --- | --- |
| 建票(含子票拆分) | **不 assign**(留空;默认落 `me` 的要改掉) |
| In Progress / QA / In Review | **开发者自己**(`老大` / `老二`)——QA 阶段也留本人名下,Runner 从 **QA 列**取票,不靠指派认领 |
| Manual Test | **用户(`me`)** —— 手工测试由人做 |
| Done | 不动 |

- **建票必带预估**(CLI 守卫,543):不带直接报错「建票必带预估…纯父票加 --container」。预估超一天按 `DATE` 粒度换算。
- **建票回读**(543):建完自动打印「预估 / sprint / 指派」,静默覆盖一眼可见。
- **`--desc-file` 才是多行正文的正确开关**(`--desc` 经 cmd 会被截断)。⚠️ 前提:本机 `yz` 跑的是 `backend/cli/build/libs/yz-0.1.0.jar`,**陈旧 jar 会静默忽略未知开关**导致描述为空——建票后必须 `yz items show` 回读确认,丢了就用 API PATCH 补(A123)。
- 自检句:建完票先 `yz items show YPJ-N` 看指派;出现 `指派:me` 而非「空」= 违反本规约。
- 开工票**必须挂当前 sprint**(`yz items assign YPJ-N <sprint>`),悬空票 = 违规。

## 3. 状态机

```
To Do → In Progress → QA → [Manual Test] → In Review → Done
                        ↑                    ↑
                        └── 失败回派 ────────┴── 手工测试后回到原开发者验证
```

- **Manual Test 为可选段**:验证清单里有 manual test 条目才走。
- **In Review / Done 由 webhook 驱动**:`pr_opened` → In Review,`pr_merged` → Done。
  **例外(524 / spec 0307)**:目标为终态且该 item 有**未完成子条目** → 不自动转,留痕「跳过自动完成」——与手动路径 409 同一不变量。伞票被文档 PR 标题机械推 Done 的事故见台账 A114。
- **CI check 红(PR 已开、票在 In Review)= 球回 dev(484 / spec 0294)**:webhook 收 `check_suite` 失败 → 票面 comment(失败 check 名 + 链接)+ assign 回原开发 + 站内通知,**状态不动**。前置:仓库 webhook 需勾 **Check suites** 事件。
- **人 WIP 上限 = 2**(474 / spec 0291),进入 ACTIVE 列时校验,超限 409。**两处豁免(559 / spec 0330)**:
  - **伞票**(有未删子票的父票)**不计、也不受限**:目标票是伞票 → 跳过检查(525 计数侧同判据);
  - **In Review 列不计**:入列不占额度、计数不计(它占 review/CI 通道,不是开发带宽);打回即回 In Progress,自动恢复计数。
  - 列名匹配按 **name** 不按索引(`IN_REVIEW_STATUS_NAME`);api.http 取状态 id 一律按 name(A119)。
- **QA / Manual Test 两列 statusType 归 IN_PROGRESS 型**,故一次最多挂 2 张,与 8082 串行现实吻合。

## 4. 开工 → 交付(每步都有守卫自检)

> 与 AGENTS.md §流程硬门 六步同构;此处给「怎么跑 + 谁在拦」。

0. **先建 worktree(2026-12-21 用户定:一切功能票都在 worktree 做)**
   ```
   git fetch origin main
   git worktree add --detach D:/code/yangzhou-wt-<票号> origin/main
   cd D:/code/yangzhou-wt-<票号>
   yz items branch YPJ-N feat/YPJ-N-<slug> --base main   # 必须在这个 worktree 里跑
   ```
   - 目录名 `yangzhou-wt-<票号>`(票号不带 `YPJ-`),与现有 `yangzhou-wt-378` 同型;**主 checkout 保持 main 干净**。
   - **`yz items branch` 的 git 动作作用于当前目录** —— 在主 checkout 跑会把主 checkout 切走,必须在 worktree 里跑(它建远端分支 + 切本地跟踪分支)。
   - 接班/开工前先 `git fetch origin main`,基线落后就先把 main 合并进来再动手。
   - handoff 只在主 checkout `.scratch/handoff/CURRENT.md` 维护;worktree 内 `.scratch` 是 per-checkout 目录,不随 main 更新。
   - 生命周期与清理纪律见 §4.1。

1. **看票** `yz items show YPJ-N` —— 回读状态/指派/sprint;**看板 To Do 序为准**,不信 handoff 快照。
2. **指派自己** `yz assign YPJ-N 老大|老二` —— 这是**顶层命令**;`yz items assign` 是挂 sprint(同名陷阱);建票时不 assign,永不用 `me`。指派后随即 `yz items move YPJ-N In Progress`(2026-12-25 用户定:开工三步 = ① assign 自己 → ② 建分支 + 转 In Progress → ③ worktree 里写码/写文档;开工即转,不等写完)。
3. **分支经 yz 建** `yz items branch YPJ-N <branch> --base main`
   - **(守卫,541)**:命令建完远端后自动 `git fetch` + `git switch` 跟踪;**工作区脏或 fetch 失败只降级为提示**——看到「工作区脏未切换」必须手动切,**并 `git branch --show-current` 回读**。
   - **禁 `git checkout -b`**(票面 `gitRefs` 会空、`yz items log` 断链;542 守卫也会因「票无 branch gitRef」拦下 move QA)。
   - **叠放分支**:后一票基于前一票未合的分支时,建 `feat/YPJ-B-* --base <前一票分支>`;**前一票合入 main 后必须 `git rebase --onto origin/main <前票基点> <本票分支>`** 再建 PR(否则祖先链带去别人的 commit → A118 事故:PR 永久 `No commits between`)。
4. **spec 先于代码**:功能/行为票先立 `docs/spec/00NN`(三件套 + 用户过目);**spec commit 必须是本分支第一个 commit**。**取号 `node script/spec-next.mjs`**(扫全目录;并发的两条线前都跑,撞号后者让号);**子票复用父票 spec 即可,不单独出**(2026-12-25 用户定,前提:父票 spec 明确覆盖该子票切片);新 spec 放 `docs/spec/` 根(当期 sprint),sprint 换季搬进 `docs/spec/<代号>/`(见 `docs/spec/README.md`),**全局唯一、一文件一号**(现状警示:A119 迁移/文档编号撞号已实锤两次,取号前必须核对 main 最新)。
5. **实现 + 自测 → move QA**
   - 代码自证:`gradle build` + `integrationTest` + 单测绿(`ktlintFormat` / `pnpm run format` 先跑);e2e / api.http **不跑**(归 Runner)。
   - 票面追加 `## 验证清单`(格式见 §5),**先落票面再迁移**。
   - `yz items move YPJ-N QA` —— **(守卫,542/spec 0322)** 迁移前校验:
     ① `## 验证清单` 段存在(Runner 解析器规则):`e2e:all` / `e2e:web/e2e/x.spec.ts`(**整行只写路径,任何括号注释都会被当过滤正则 → 0 执行**)/ `api.http:<说明>` / `manual test:<步骤>`;不可解析行 → 拦下;
     ② 票有 `branch` gitRef;
     ③ **远端 `origin/<branch>` sha == 本地 HEAD**(未 push → 拦下;`git ls-remote` 回读)。
   - 拦下时按提示补齐,不要绕过。
   - **开发到此停手**:不建 PR、不跑 e2e。

### 4.1 worktree 纪律(建 / 用 / 清)

- **生命周期**:开工建 → 票进 **Done**(PR 合入,webhook 推 Done)后 `git worktree remove D:/code/yangzhou-wt-<票号>` + `git worktree prune`。**PR 未合不清理**(用户/QA 可能还要复验);本地分支照 §8「永久保留」,删的只是工作目录。
- **并行前提**:每票独立 worktree 才敢多 agent 并行;**共享串行资源不变** —— e2e / api.http(8082)、dev(3001)、prod(3000)。
- **不撞车**:同一文件被两张在飞票碰,票面 rtc 先声明并约定先后;合并按 §8 祖先链守卫。
- **叠放分支**:后票基于前票未合分支时 `yz items branch … --base <前票分支>`(worktree 内);前票合 main 后仍须 `git rebase --onto origin/main <前票基点> <本票分支>`(A118)。
- **构建烤哪个检出**:`app-infra.ps1 rebuild` 只烤当前检出 —— 在该票 worktree 里拉服务/复验,不要在主 checkout 烤别票代码(environment.md)。

## 5. 验证清单(票面固定段落,2026-12-13 拍板 + 542 守卫)

```markdown
## 验证清单

- [ ] e2e:web/e2e/<文件名>.spec.ts
- [ ] api.http:<api.http 段名>
- [ ] manual test:<独立可做的步骤:前置数据 + 动作 + 期望>
```

- 条目三选一,可多条;**不需要的条目整行不写**(不写 `- [ ] e2e:不需要`)。
- **注释/说明不要写进清单段**:清单段到下一个 `## ` 为止,段内任何不可解析行都会被 542 守卫判红(2026-12-18 实锤:一句「注:As-built…」导致 move QA 被拦)。要说明就写在清单段**之前**。
- manual test 条目要能独立照做(前置 + 动作 + 期望同句);细节档 `docs/testing/manual-cases/<日期>-<票号>.md`(开工时立,交付时给勾选清单)。
- 纯文档票默认三类全不写 = 无清单 → 守卫提示「按纯文档票放行」,Runner 直接建 PR。
- 怎么写、怎么跑、判红标准看 `testing.md` 与对应 skill。

## 6. QA 阶段(QA Runner,自动)

**取票**:从 QA 列按队列取 —— ① **返工票优先**(进入 QA ≥2 次);② 同批按**最近一次进入 QA 时刻**升序(时间源 = item activity,不靠 comment 时间戳)。

**单实例纪律(562 / spec 0331)**:`main.mjs` 启动即取 `.qa-runs/qa-runner.lock`;
- 锁属活进程 → 打印「Runner 已在运行(PID n),拒绝双开」并退出;
- 锁属死进程 → 覆写自愈(硬杀残留不阻塞);
- 退出时只清自己的锁;
- **空转每 5 分钟一行 `idle poll…` 心跳** —— 「无输出 ≠ 挂了」。

**运维口径**:
- 起停:`cd D:/code/yangzhou-qa && node D:/code/yangzhou/script/qa-runner/main.mjs`(**必须用主仓脚本路径**:运行时克隆的 HEAD 会被 Runner 搬到在飞票分支,直接跑克隆里的脚本会执行旧代码 —— 562 之前实锤过一次「守卫形同不存在」)。
- 杀进程按 PID,**严禁 `taskkill /IM node.exe`**。
- 代码改动走主仓分支,**不在运行时克隆里提交**。

**一轮的执行与出口**:

| 情况 | 动作 | 通知 |
| --- | --- | --- |
| 无分支引用 / 无清单 | comment + 退回 In Progress + **置顶** | Slack 退回 |
| 环境故障(setup-lock 拿不到 / 8082 无响应) | `alertEnv`,**不改状态不改指派**(可重试) | Slack 环境故障 |
| 构建失败(编译/lint) | comment 失败输出 + 退回 + 置顶 | Slack 退回 |
| 清单项红(e2e/api.http) | comment(失败项 + 输出摘要 + `.qa-runs` 目录)+ 退回 + 置顶 | Slack 退回 |
| 全绿 + 有 manual test | `move Manual Test` + **assign 用户** | Slack 待手工测试 |
| 全绿 + 无 manual test | `gh pr create --base main --head <分支> --title "YPJ-N: …" --body-file` | Slack PR 已建 |

**打回后谁接(2026-12-27 补)**:退回即**保持原开发者指派** + 置顶;唯一合法接手人 = 原开发者(§7)。引擎侧已有触发:`qa-rework` → `wake-dev`(rework 阶段,幂等键 `rework:<票>:<runId>`);逾时/停滞告警已有三档(`stale → nudge` 日桶、`pipeline-idle` 6h、`action-stuck` P0),**不自造新阈值**。已知缺口:手工起的 dev 会话不在 `state.sessions` 台账 → `session-watch` 看不见(G4);老二无 session/凭据 → 引擎不派它(§10)。

- **幂等与韧性**:同 `headSha` 已绿的不重复构建(530);fetch 抖动只记日志进下一轮,`exit(1)` 杀进程已修(558);动作失败必须落 run.log/票面,**静默失败 = 无限重跑**(547)。
- **PR 必带 `--head`**(2026-12-17 事故:漏了曾把 A 票 PR 建在 B 票分支上);建完 `gh pr view <号> --json headRefName` 回读。

## 7. 手工测试(人做)

1. 用户在 dev(3001)按清单实测 → **结果写票面 comment**(通过项 / 失败项 + 复现步骤)→ **不改状态**,`yz assign YPJ-N <原开发 agent>`。
2. 原开发者读到「通过」→ **建 PR**;读到「失败」→ 修复,搬回 In Progress 并**置顶**,回 §4。
3. 环境注意:dev 镜像落后会骗人 —— 手测前 `script/app-infra.ps1 rebuild dev`(只烤**当前检出**,不 fetch 不 checkout);手测产出(临时项目/成员)测完清理。

## 8. PR 与合并

- **PR body 用模板**(Summary / Evidence / Merge Danger),Evidence 必须含票面实测证据。
- **合并前必查祖先链**:`git log --oneline main..<要合的分支>` **只允许本票 commit**。`--ff-only` 只保证「无分叉」,**不保证只带自己的 commit**(A118:docs 提交从功能分支切出,`merge --ff-only` 把该票两个 commit 一起快进进 main → 该票 PR 永久报 `No commits`)。杂项 docs **直接在 main 上 commit + push**,不借道功能分支。
- **合并后同回合完成**:
  1. `git checkout main && git pull --ff-only`;
  2. 删**远程**分支(`git push origin --delete <branch>`);**本地分支永久保留**(考古用;`gh pr merge --delete-branch` 禁用);
  3. 等 webhook 推 Done(秒级)→ 约 1 分钟后 `yz items show` 核对;**webhook 未推才手动兜底** `yz items move YPJ-N "Done"`,并查 `gh api repos/jcwhmn/yangzhou/hooks/<id>/deliveries`;
  4. 扫父票:子票全 Done → 父票 Done,否则 In Progress;
  5. 清 worktree:`git worktree remove D:/code/yangzhou-wt-<票号>`(票已 Done)→ `git worktree prune`。
- **收口执行(2026-12-27 定)**:上述五步 **不在本仓手做**——引擎 `close-chain` 已按 `close:<PR>:1..6` 实现(幂等 + revert + 台账);需判断的(冲突、CI 红、webhook 未推的排查)交引擎 `wake-dev`/人工排查。本仓只管入 PR 前的状态与票面,引擎只管 merged 之后(归属划分见 §1 流程分层)。

## 9. 接班/停手前自检:先扫自己的三张表(2026-12-17 定;2026-12-19 修订:三表≠停手点)

**先跑一次扫描**:`node script/next-work.mjs --as 老大`(只读;一次拿全本节三表 + §9.1 七源,按拍板顺序给出「下一动作 + 可复制命令」,`--json` 给程序用)。输出「0 项待处理」= 三表与七源 1–4 全空,才继续走 §9.2。

**任何 agent 在收口/handoff/等用户前必须先做这三项**,顺序固定,结果写进 handoff。
**三表扫完不等于可以停手**:它是优先级保底,接着必须走 §9.1 七源取活,停手判据见 §9.2。

1. **Manual Test 列里指派给自己的票**:读最近 comment——
   - 用户回「通过」→ 按 §7 建 PR,**然后继续 §9.1(不是停手)**;
   - 用户回「失败 + 复现步骤」→ 修复,**搬回 In Progress 并置顶**,回 §4;
   - 无 comment / 只有 Runner 那条「转人工」→ **不动票**,票面记「等用户手测」,**继续 §9.1**。
2. **In Progress 列里指派给自己的票**:核是否 **QA 打回的返工票**(最近 comment 有 `[QA Runner] 验证失败` 且刚迁回)——是则**最高优先级**,就地复用热上下文;否则继续推进。
   - **返工在该票原 worktree 续做**(§4 第 0 步同样适用):不回主 checkout 做;原 worktree 已清则按 §4.1 重建后 `git switch <原分支>`。主 checkout 停在功能分支 = 事故(2026-12-27 补,YPJ-658 实锤)。
   - **跨 agent 的打回由 boss 派活**:自己扫只覆盖本人名下(唤醒通道 §10 只配了老大);老二名下的返工由 boss 每轮扫出后派开发会话。
3. **In Review 列里指派给自己的票**:查 PR CI(`gh pr checks <PR号>` / `gh run view <run> --log-failed`),**红即修**(推同分支,票停留 In Review)。四类常见根因:
   ① **jacoco 分支覆盖率门禁**(service 新分支只有集成测试 → 必须补 `src/test` 单测,集成测试不计入);
   ② **`next build` 的 tsc**(改了测试文件也要重跑);
   ③ **格式门**(ktlint / prettier);
   ④ **前端 vitest 分组覆盖率阈值**(必须 `vitest run --coverage`,不带 `--coverage` 不查阈值)。
   全绿 = 静默等用户合并,不重复留言。

**自检结论必须落持久工件**:handoff「下一动作」首行写「已扫:ManualTest(自己)= X 张 / InProgress(自己)返工 = Y 张 / InReview(自己)CI 红 = Z 张」,空也写「无」;并写「下一步取活来源 = §9.1 第 N 源」。

### 9.1 取活:七源按序,取到即开工(2026-12-20 立四源;2026-12-19 扩至七源)

**任何一次交付动作(move QA / 建 PR / 修完返工 / 手测通过)完成后都不空转**,按固定顺序检查,**取到即开工,再回到本表头循环**,直到 §9.2 判据全满才停:

| # | 源 | 动作 | 谁拍板 |
|---|---|---|---|
| 1 | **failed check**:本人名下 In Review 票 CI 红 | 红即修(推同分支) | 自主 |
| 2 | **通过的 manual test**:Manual Test 列自己的票,用户已单发「通过」 | 按 §7 建 PR | 自主 |
| 3 | **failed QA**:本人票最近 comment 有 `[QA Runner] 验证失败` | 最高优先级返工,回 §4 | 自主 |
| 4 | **当前 sprint 看板 To Do 中已分配给自己的第一项**(boardOrder 序,不跳序) | 走 §4 开工(分支经 yz 建、spec 先行) | 自主 |
| 5 | **本人名下 backlog / 无 sprint 的 To Do** | 列候选(编号·顺位·预估·依赖)→ **提案给用户**,等一句「拉进来」再取 | **人(排期)** |
| 6 | **看板 To Do 中未分配给任何人的第一项** | 列候选 + 顺位理由 → 提案给用户;可先做**不计 WIP 的准备工作**(读码、spec 草案,不入库) | **人(派工)** |
| 7 | **不计 WIP 的主线维护**(可自主,不需问) | 见下 7.a–7.d,做完再回表头 | 自主 |

7.a **打回/失败票的侦察**:读 QA run 日志与复现,写归因 comment(归谁修按 owner,侦察不越权限改别人票面状态)。
7.b **本人父票/依赖链的验证与台账**:基线复测、flake 复跑、`docs/planning/问题处理记录.md` 补录。
7.c **PR 巡检**:`gh pr list --state open` 的 CI/冲突;`gh pr checks` 单个确认。
7.d **下一张票的预研**:读实现、找坑、起草 spec(**草案不 commit**,本票分支建了才落)。

- 整张表可由 **`node script/next-work.mjs --as <名>`** 一次扫完(REST + `gh` + `git ls-remote`);唤醒时 `wake-watcher` 会自动把前 3 条塞进唤醒语 —— 先看清单,别自己再拼散命令。清单输出三段:待处理 / 提案(需人拍板)/ 无动作计数(含「等用户手测 N 张」,handoff 直接抄这个数)。
- 第 4 源 `move In Progress` 撞 **WIP 409** → 不硬闯,停手上报用户(额度被谁占着,让人拍板)。
- 第 5/6 源的发问**不算停手**:提完候选,先做第 7 源里能自主做的,用户回话再取。
- 本条是 §4「开发到此停手」的例外来源;唤醒通道的「不自动取新票」(:203)仅限 wake-watcher 决策域,与此不冲突。
- **等待人工手测不算停手理由**:票躺在 Manual Test 只消耗「不可控等待」,不占 WIP 执行位;WIP 仍有额度就必须继续取活。

### 9.2 停手判据:五条全满足才可停(2026-12-19 用户拍板)

「我不主动」的制度根因是一条歧义:§9 写「建 PR,停手」,§9.1 写「全空才停」,两处都能读成停手依据。以本节为准:

1. 三表(§9)扫完无红、无待修返工;
2. §9.1 第 1–4 源全空;
3. 第 5/6 源的**候选提案已发到票面或对话**(不是攒在脑子里);
4. 第 7 源 a–d 已做完或确认无可做;
5. handoff 已写:已扫三表结果 + 七源各条结论 + 候选清单 + 停手原因(`next-work.mjs` 的三段输出可直接粘,别手抄)。

**违反判据停手 = 空转事故**,与「交付未验证」「未 push 就 move QA」同级;复盘记 `docs/planning/问题处理记录.md`。

## 10. 唤醒通道(S2/S3/S4,544/545/546)

> 设计真相源:`docs/planning/2026-12-21-唤醒通道设计.md`。**定调:事件只当契机,唤醒后 agent 自己扫三张表 + PR 冲突**,不按事件分派动作(否则就是第二套流程真相源)。

**mailbox**:`.scratch/mailbox/<agent>.jsonl`,一行一条 ping:
```json
{"id":"notif:<notificationId>","at":"…","source":"notification","summary":"YPJ-544 status_changed To Do→QA"}
{"id":"pr:482:CONFLICTING","at":"…","source":"pr-conflict","summary":"PR #482 feat/YPJ-523-x(YPJ-523) 与 main 冲突:Service.kt, ApiTest.kt"}
```
- **幂等键 = `id`**;消解 = 追加 `{"id":…,"resolved":true}`(agent 处理完必须消解,**不消解 = 节流到期后再次唤醒**)。

**watcher 每 30s**:
1. **通知源**:`GET /api/notifications` 未读 → ping。**首启基线**:存量未读先全标 resolved(否则首启会一次产 50 条 ping 洪水),只对之后的新通知产 ping。
2. **PR 冲突源(S3)**:`gh pr list --state open --json number,headRefName,mergeable`;
   - `CONFLICTING` → ping(摘要必带 PR 号/分支/票号/冲突文件 ≤5);
   - `UNKNOWN` **不是冲突**(GH 重算中),既不产 ping 也**不消解**;
   - 消解自判:仅 `MERGEABLE` 或已不在 open 列表(已合/关);
   - `gh` 故障只跳过该源,不计 agent 失败退避。
3. **@mention 源(S4)**:comment 里 `@<精确显示名>` → 该成员收 kind=`mentioned` 通知(即进 mailbox)。
   - 只认精确显示名(不猜拼音/别名);**长名优先**(「QA Agent」不被「QA」抢);围栏块与行内反引号内的 @ 不解析;@ 自己不通知;未知名字静默;同人多次 @ 只一条;
   - **被 @ 者只收 `mentioned`,不重复收 `commented`**;其余相关人照旧收 commented。

**唤醒**:有 pending 且节流 5min 到期且退避到期 → 单飞 spawn `cmd /c "pi --print"`(cwd = 该 agent 检出目录),**唤醒语走 stdin**、恒定模板、含禁区;失败退避 1min→2min→**第 3 次落 `<agent>.dead.jsonl` + toast 并停止唤醒**(删死信文件即复活)。

**恒定唤醒语(禁区 = 必须人做)**:
```text
【唤醒】<agent>,触发: <summary>
按 docs/agent/workflow.md §接班/停手前自检 执行:
1) 扫三张表 + 本人名下 open PR 的冲突/CI
2) 有活 → 按 workflow 处理,做完把结果写进 .scratch/handoff/CURRENT.md 的 <线> 段
3) 无活 → 回一句「无待办」即停(「无活」= §9.2 五条判据全满,含七源各条结论;不是「三表扫完」)
禁区(必须人做):迁移/发布/删数据/合并 PR/改流程真相源;遇到写票面 comment 请人拍板。
```

**PR 冲突的修法**(唤醒后 agent 做):`git fetch origin && git rebase origin/main` → 解冲突 → 验证 → push,**不改票状态**(冲突解决属返工,票仍 In Review)。

**明确不做**:不按事件分派动作;不续 TUI 已开 session(并发写同一 JSONL);不自动取新票/合并 PR;`To Do 新票`与`PR 待合并审阅`**不产 ping**(人的决策)。

**运维**:`node script/wake-watcher.mjs`;`WAKE_DRY=1` 只决策不 spawn;`WAKE_PI_CMD` 替换唤醒命令(演练用替身,避免拉起第二个自主 agent)。现有配置只有 `老大`(老二无独立凭据 → 读不到它的通知)。

**老二的处理(2026-12-27 定)**:接入独立凭据前,`老二` 名下的打回/返工由 **boss 每轮 `node script/next-work.mjs --as 老二` 扫出后用 `pi -p` 派开发会话**(指令里让会话自己建该票 worktree,见 §1 派活规约)。这是已知缺口,不是常态;补法是给 watcher 加「本人名下票最近被 QA 打回」的 activity 轮询源,或给老二一份 yz session(归人拍板)。

## 11. 票卡排期纪律(2026-11-17 用户拍板)

① 每个新 item 建票必带预估(543 守卫已强制);② item 进 sprint 必设预计开始时间,结束 = 开始 + 预估换算(DATE 粒度:不足一天=当天,跨天进一);③ 甘特计划线依赖此纪律;④ CLI 已支撑(`--estimate`、`items schedule`)。

## 12. 复杂票拆解(2026-11-22 用户定)

复杂票(多端/多面、预估超一个会话)**用子 item 拆**:父票下建子票(带预估、挂当前 sprint),一子票一分支一 PR,各自走完流程;父票随子票全 Done 而 Done。**不做同票多切片连续 PR**(2026-11-22 YPJ-226 特例,不复用)。

## 13. sprint 收口

> 排/切 sprint、插票门、类型与容量见 `sprint-rules.md`(V35 复盘后立)。

- **收口 = 承诺集全 Done + 插入票 Done 或显式移出** → 用系统组动作关闭 sprint;承诺票未完成优先带入下一 sprint,移出必须显式记去向,不得静默丢弃。
- **账本**(每次收口由 agent 出,模板 = V35 复盘):承诺 / 插入 / 移出 / 完成 / 顺延 + 预估 vs 实际 + 一句话诊断。
- **sprint 退化为工作日志的预警**:承诺集只占小头、每天都有插入 → 主动提示用户。
- handoff 换届:`.scratch/handoff/CURRENT.md` 挪 `archive/YYYY-MM-DD-YPJ-N.md`,不覆盖;只在主 checkout 执行(`.scratch` 是 gitignore 的 per-checkout 目录)。

## 14. 过程档案与台账

- **每个绿点就地 commit**(消息带票号 + 绿点说明),不攒「一票一提交」;PR squash 进 main,本地分支留细粒度历史。
- **诊断类事故必记台账** `docs/planning/问题处理记录.md`(A1xx 编号):症状 / 根因(实锤) / 处置 / 预防。已归档的关键事故:A114(伞票被文档 PR 推 Done)、A118(main 被 ff 快进带入别票 commit)、A119(迁移/文档编号撞号)、A120(Runner 双实例互踩)、A121/A122(打回无 comment / sendBack 同态迁移)、A123(陈旧 jar + 未知开关静默)。

## 15. 工具速记

- `yz` 命令陷阱:`yz assign`(指派)≠ `yz items assign`(挂 sprint);`items move <ID> <状态名>`;`items show --json` 里 itemId 是 UUID(API 只认 UUID)。
- **CLI jar 陈旧会静默骗人**:`yz` 跑 `backend/cli/build/libs/yz-0.1.0.jar`,改过 CLI 后先 `gradlew :cli:jar`;CLI 对**未知开关静默忽略**(A123)。
- 容器:`script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>`;端口 3000/8080 = prod,**3001/8081 = dev(仅手工)**,8082 = test(唯一自动化主场)。`rebuild` 只烤当前检出:**复验某分支前先在该 worktree checkout 到该分支再 rebuild**。
- 端口占用先按 PID 找进程,**严禁 `taskkill /IM node.exe`**。
- git-bash 下 `cmd //c ...`(否则 `/c` 被当路径)。
- worktree:`git worktree add --detach D:/code/yangzhou-wt-<票号> origin/main` → 进目录跑 `yz items branch`;`git worktree list`;票 Done 后 `git worktree remove <目录>` + `git worktree prune`。
- 多行正文/长文本用 `--desc-file`(或 `--n`);`head -N` 会截断 `yz` 列表输出,查多票逐张 `items show`。
## 16. 节点 × 动作总表(流程归一,2026-12-27 按代码核对)

> **归一口径**(用户 2026-12-27 定):
> - **本文件 = 执行规则唯一真相**(节点、动作、执行者、档位、落空)。
> - **Obsidian `D:\obsidian\projects\mianyang\` = 开发日志**(Vision/设计/演进/为什么这么设计),不再充当执行真相;其 `flow-engine-流程.md` 仅作为「当时快照」参考。
> - **脚本/引擎 = 唯一实现**:机械动作一律由 `flow-engine/actions/*` 与 `script/*` 执行,规则只指过去,不重复描述算法。
> 下表「实现」列按代码核对:`judge.mjs`(判定)、`actions/index.mjs`(ACTION_MAP)、`project.yangzhou.yaml`(档位)。

### 16.1 引擎侧(节点 → 动作 → 谁执行)

| 节点 | 子状态 | 触发 | 动作 | 执行者 | 档位 | 实现 |
|---|---|---|---|---|---|---|
| 跨节点 | `qa-stalled` | Runner 停滞 | restart-qa | 引擎 | auto | ✅ |
| 全局 | `pipeline-idle` | 6h 无迁移/commit/动作 | alert | boss | auto | ✅ |
| | `degraded` | 采集 warnings 非空 | alert | boss | auto | ✅ |
| | `zero-tickets` | 连续 3 轮 0 票 | alert | boss | auto | ✅ |
| | `action-failed`/`action-recovered`/`action-stuck` | `state.failed`/`stuckKeys` | alert | boss | auto | ✅ |
| To Do | `ready` | 看板序冠军 + WIP 有余量 | dispatch | boss | auto | ✅ 每轮最多 1 张(建分支+worktree+指派+In Progress+起 `dev-<票>`) |
| | `unassigned` | 无指派 | proposal | boss | auto | ✅ 每日一票一卡 |
| | `no-sprint` | 无 sprint | schedule-proposal | boss | ask | ❌ **落空** |
| | `blocked`/`overdue` | 依赖阻塞/超期 | digest | boss | auto | ✅ 日桶合并 |
| | `wip-full` | WIP 满 | report-wip | boss | ask | ❌ **落空** |
| In Progress | `spec-draft` | 有 worktree+分支、无 spec | wake-dev | developer | auto | ✅ |
| | `spec-pending-review` | spec 待过目 | spec-card | me | ask | ✅ 只发卡,永不自动 |
| | `spec-revising` | 收到「spec 打回:」 | wake-dev | developer | auto | ✅ |
| | `stale` | 票久无 activity | nudge | boss | auto | ✅ 日桶 |
| QA | `qa-queued` | 进 QA 列 | qa-run | QA | auto | ✅ Runner 轮询取票 |
| | `qa-rework` | QA 打回 | wake-dev | developer | auto | ✅ **打回即唤醒原开发者**(幂等 `rework:<票>:<runId>`) |
| | `env-fault` | 环境故障 | alert-env | boss | ask | ❌ **落空** |
| Manual Test | `mt-triage` | 待准备 | mt-prep-request | boss | auto | ✅ |
| | `mt-pending` | 等手测 | mt-exec | boss | auto | ✅ 代做手测并自回「通过」 |
| | `mt-stale-env` | 手测环境陈旧 | mt-prep-request | boss | auto | ✅ |
| | `mt-pass` | 手测通过 | create-pr + mt-clean | aux | auto | ✅ |
| | `mt-reback` | 回派错了 | mt-reback | developer | auto | ✅ |
| | `mt-notify` | 纯通知 | mt-notice | me | auto | ✅ |
| In Review | `no-pr` | 有验证、无 PR | create-pr | aux | auto | ✅(与 QA Runner 建 PR 重复,见 16.3) |
| | `conflict` | PR 与 main 冲突 | wake-dev | developer | auto | ✅ |
| | `ci-running` | CI 在跑 | observe-ci | boss | ask | ❌ **落空** |
| | `ci-flake` | 同 sha 结果不一致 | rerun-ci | boss | ask | ❌ **落空** |
| | `ci-red` | CI 红 | wake-dev | developer | auto | ✅ |
| | `changes-requested` | 审阅要求改 | —(无 action) | developer | — | 提示态 |
| | `behind` | 分支落后 main | notify-behind | boss | ask | ❌ **落空** |
| | `green-ready` | PR 全绿 | merge-pr(never,人)+ merge-reminder(auto) | me | never+auto | ✅ 合并不自动 |
| | `draft` | 草稿 PR | —(无 action) | boss | — | 提示态 |
| | `pr-closed` | PR 被关 | pr-closed-card | me | ask | ❌ **落空** |
| | `fallback-done` | webhook 未推 Done | fallback-done | me | ask | ✅ |
| | `dual-truth` | 票状态与 PR 不一致 | cross-line-status | boss | ask | ✅ |
| | `session-lost` | dev 会话丢失 | wake-dev + session-escalate | developer | auto | ✅ 3 次后升级告警 |
| Merged | `merged-close` | PR 已合 | close-chain | aux | auto | ✅ 六步(含 ⑥消解 ping) |
| | `worktree-clean` | Done 且 worktree 残留 | worktree-clean | aux | auto | ✅ |

### 16.2 yangzhou 侧机械件(脚本 = 唯一实现)

| 动作 | 实现 | 性质 |
|---|---|---|
| 票 CRUD / 指派 / 排期 / 评论 / 看板序 / 人员 | `yz` CLI(java jar) | 机械 |
| 分支创建守卫(541)、move QA 守卫(spec 0322:验证清单+分支+远端 sha) | `yz` CLI | 机械 |
| spec 取号 | `script/spec-next.mjs` | 机械 |
| 七源取活扫描 | `script/next-work.mjs` | 机械(与 judge 语义重叠,见 16.3) |
| 通知→唤醒 | `script/wake-watcher.mjs`(mailbox + `pi --print`) | 机械(与 `wake-dev` 重叠,见 16.3) |
| QA 执行(取票→构建→e2e/api.http→判定→回写/建 PR) | `script/qa-runner/*` | 机械 |
| 环境(prod/dev/test 容器、开关) | `script/app-infra.ps1`、`dev-switch.ps1`、`prod-switch.ps1` | 机械 |
| 守护与自启(boss、QA Runner) | mianyang `flow-engine/supervise.mjs` + 计划任务 `MianyangStackUp-*` | 机械 |

### 16.3 落空与重复(必须二选一,不能两套)

**A. 判定出来但没实现(7 个,「知道出事了却什么也不做」)**:`schedule-proposal`、`report-wip`、`alert-env`、`observe-ci`、`rerun-ci`、`notify-behind`、`pr-closed-card`。

**B. 同一动作两套实现(双真相源,必撞车)**:
| 动作 | 实现甲 | 实现乙 | 归谁 |
|---|---|---|---|
| 唤醒 dev | `script/wake-watcher.mjs`(未读通知→`pi --print`,无 session id) | `flow-engine` `wake-dev`(`--session-id dev-<票>`,cwd=worktree) | 引擎(§10 需改口径) |
| 取活/派活 | `script/next-work.mjs` 七源 | `judge`(ready→dispatch / proposal / digest) | 引擎判定,next-work 降级为「只读巡检」 |
| 建 PR | `script/qa-runner/writeback.mjs`(`gh pr create`) | `flow-engine` `create-pr`(幂等 `pr:<票>:<headSha>`) | 引擎 |
| QA 守护 | `workflow` §6 人工起停 | `supervise`(不带 --name)守护 + 计划任务自启 | supervise |
| 收口步数 | §8 五步 | `close-chain` 六步(多 ⑥消解 ping) | 引擎六步 |
| 建 worktree | `dispatch` 动作建(引擎口径) | 手工 `pi -p` 兜底时会话自建 | 引擎优先;兜底自建 |

**C. 提示态(无 action,不算落空)**:`ready`(另有 dispatch)、`changes-requested`、`draft`、`mt-pending`(另有 mt-exec)。

### 16.4 本表的维护规则
- 改 `judge.mjs`/`ACTION_MAP`/`policy` 后**必须同步本表**(否则本文立即过期);
- 新增机械动作先查 16.3B 是否已有实现,禁止再造第二套;
- 本表与 Obsidian 文档冲突时**以本表 + 代码为准**,Obsidian 只作开发日志存档。
