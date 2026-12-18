# spec 0292 — YPJ-481 QA Runner:确定性验证应用(Node)

> 来源:2026-12-14 用户拍板,**推翻**「QA = AI agent / 编排器插件」方案(MIANYANG-14/15/16 已作废)。
> 核心认知修正:QA **不需要智能**——规则固定(重建 test 容器 → 跑 e2e → 跑 api.http → 按结果回写),所以它是一个普通应用,不是 agent、不需要 LLM、不需要 pi/SDK/RPC。
> 相关:workflow v2(`docs/agent/workflow.md`,YPJ-478)、QA/Manual Test 两列(YPJ-479)、QA 账号与 worktree(YPJ-480)、人 WIP(YPJ-474/spec 0291)。
> 状态:设计方案待用户过目。**技术栈:Node(纯 .mjs,零运行时依赖)**,理由见 §7.1。

---

## 1. 目的与范围

### 1.1 目的

把 workflow v2 里「串行验证环节」交给一个**确定性程序**:轮询 yangzhou 的 QA 票 → 切到该票分支 → 重建 test 容器 → 按票面验证清单跑 e2e / api.http → 依结果建 PR 或回派开发。代替人的逐票手跑,且不引入 LLM 判定(结果只看退出码与报告)。

### 1.2 范围

| 层 | 内容 |
|---|---|
| 输入 | yangzhou REST API(轮询 QA 状态票、票面验证清单、分支引用、activity) |
| 执行 | git 切分支 / gradle bootJar / docker compose 重建 test / playwright e2e / api.http |
| 输出 | 票面 comment、状态流转、指派改派、建 PR、Slack / Windows toast 通知 |
| 运行形态 | 常驻单进程,单机单实例,串行一次一张 |

### 1.3 不在范围

- 不做代码修复、不做 review、不 auto-merge(PR 交用户审阅合并)
- 不跑 `gradle test` / `integrationTest`(那属开发 agent 的绿点;重复跑只增时延)
- 不管 dev → QA 的交接(开发 agent 自己 move + assign)
- 不管 manual test 之后 dev 的唤醒(用户回填后手动知会老大/老二;醒人靠会话,不靠程序)
- 不改 yangzhou 后端(纯 REST 消费;若需字段再单开票)

---

## 2. 术语

| 词 | 含义 |
|---|---|
| QA 票 | 状态列名恰好为 `QA` 的 item(列名是契约,由 YPJ-479 配置的 prod 数据固定) |
| QA 入口时刻 | 该票 activity 中 `status_changed` 且 `newValue == "QA"` 的最新一条 `createdAt` |
| 返工票 | `newValue == "QA"` 的 `status_changed` 记录数 ≥ 2 |
| 原开发者 | 该票最近一条 `reassigned`(或 `assigned`)活动的 `oldValue`(显示名)对应的成员 |
| 验证清单 | 票面 description 中 `## 验证清单` 段落的复选条目集合 |
| 运行记录 | 一次「取票→执行→回写」的完整过程,产物落 `.qa-runs/<时间戳>-<票号>/` |
| 环境故障 | 与票内容无关的失败:docker/端口/健康探针/构建机资源 |
| 构建故障 | 票分支编译不过(gradle / next build) |
| 测试故障 | e2e 或 api.http 有红 |

---

## 3. 输入契约(实锤过的接口)

统一 `Authorization: Bearer <token>`;token 由 `POST /api/auth/login {username, password, clientType:"cli"}` 换取(TTL 24h,**401 即重新登录**,凭据读 `C:/Users/Administrator/.yangzhou/qa-agent.json`)。

| 用途 | 端点 | 关键字段 |
|---|---|---|
| 登录 | `POST /api/auth/login` | `token` |
| 取 QA 票 | `GET /api/projects/YPJ/items` | 过滤 `status == "QA"`;`itemId`/`number`/`title`/`description`/`assignee` |
| 分支引用 | `GET /api/items/{itemId}` | `gitRefs[]`:`kind=="branch"` 的 `ref` 即分支名(**list 端点该字段恒空,必须取详情**) |
| 排序依据 | `GET /api/items/{itemId}/activity` | `kind=="status_changed"` 的 `newValue`/`createdAt`;`reassigned`/`assigned` 的 `oldValue` |
| 成员表 | `GET /api/projects/YPJ/members` | `displayName → memberId`(activity 只存显示名,需反查) |
| 回写 comment | `POST /api/items/{itemId}/comments` | `{body}` |
| 状态流转 | `PATCH /api/items/{itemId}` | `{statusItemId}`;QA/Manual Test/In Progress 三列的 id 取自 `GET /api/projects/YPJ` |
| 指派 | `PUT /api/items/{itemId}/assignee` | `{assigneeItemId}`;QA 账号有 editor 行 → 可指派他人(spec 0291 行 6/8) |

**不做**:让 `yz` CLI 承担程序化读写。虽然 CLI 多数读命令**确带 `--json`**(`items list`/`items show`/`projects list`/`members list` 等,实锤 usage),但它额外引入「已安装 yz 二进制 + 其会话存储(24h 过期)」两个外部依赖,程序本身还要处理中文编码/控制台页;直连 REST 用 Node 内置 `fetch`,零依赖、单一契约来源。日常人工排查仍可用 CLI。
**注意**:`assign` 走单端点分叉语义(0291):给他人 = 需 editor(QA 满足);认领自己 = 冲突 409。

---

## 4. 主流程

```
唤醒(60s 轮询或启动)
  └─ 1 取票:QA 票集合 → 排序 → 队首;已处理过该 QA 入口时刻则跳过
      └─ 2 前置校验:分支引用 / 远端分支存在 / 票仍在 QA
          └─ 3 抢锁(tmp/yangzhou-e2e-setup.lock,与人工 e2e/api.http 同锁)
              └─ 4 切分支:git fetch → git switch --detach -f origin/<branch>
                  └─ 5 重建:gradle bootJar + compose build api + up + 健康探针
                      └─ 6 跑验证:按清单 e2e → api.http(各带超时)
                          └─ 7 判定:全绿/失败/环境故障
                              └─ 8 回写:建 PR | 转 Manual Test + 通知 | 回派 dev + comment
                                  └─ 9 释放锁、落运行记录、回 1
```

排序(已拍板,workflow v2 §QA 队列排序):

1. 返工票优先
2. 同批按 QA 入口时刻升序

串行:全局一次只跑一张;程序自身串行 + setup-lock 双保险(人工同时在跑 → 等锁,见 §5 E5)。

---

## 5. 分支真值表

### A. 取票

| # | 条件 | 结果 |
|---|---|---|
| A1 | 无 QA 票 | 睡 60s,回 A1 |
| A2 | 有 QA 票,但本进程正在跑 | 不重入,等当前运行结束 |
| A3 | 队首票的 `(itemId, QA 入口时刻)` 已在 state 中标记完成 | 跳过该票,取下一张 |
| A4 | 队列排序 | 返工票优先;同批 QA 入口时刻升序 |

### B. 前置校验(任一不过 → 异常回派)

| # | 条件 | 结果 |
|---|---|---|
| B1 | `gitRefs` 无 `kind=="branch"` 条目 | **异常**:comment「缺分支引用:未用 `yz items branch` 建分支?」+ 回派原开发者 + 状态 In Progress |
| B2 | 远端 `origin/<branch>` fetch 后不存在 | **异常**:同上,comment 写明具体分支名 |
| B3 | 执行中票被移出 QA(轮询时核对状态) | **中止**:杀进程树、留 comment「票已离开 QA,运行中止」、**不改状态不改指派** |
| B4 | 票已被软删/进回收站 | 跳过(下一步睡) |
| B5 | activity 查不到原开发者(无 reassigned/assigned 记录,或显示名无法唯一匹配成员) | **异常**:不改指派,comment 说明 + 通知用户人工处置 |

### C. 构建(切分支 + 重建 test)

| # | 条件 | 分类 | 结果 |
|---|---|---|---|
| C1 | `git fetch` / `git switch` 失败 | 环境 | 告警 + 重试 ≤3(指数退避),仍败 → 票留 QA + 通知用户 |
| C2 | `gradle :api:bootJar` 失败(编译错) | 构建 | comment(错误摘要末 40 行)+ 回派 dev + In Progress |
| C3 | `pnpm install --frozen-lockfile` 失败 | 环境 | 同 C1 |
| C4 | `docker compose build api` 失败 | 环境 | 同 C1 |
| C5 | 容器起不来 / 健康探针 180s 超时 | 环境 | 同 C1(附容器日志末 40 行) |
| C6 | 8082 被非容器进程占用 | 环境 | 不自动杀进程(禁 `taskkill /IM`),告警 + 票留 QA |
| C7 | 前端 3004 端口被占用 | 环境 | 告警(不复用未知前端,防假绿) |

### D. 验证清单解析

| # | 条件 | 结果 |
|---|---|---|
| D1 | 无 `## 验证清单` 段落 | **异常**:comment「缺验证清单段落」+ 回派 dev + In Progress(可配 fallback:按「全跑」处理) |
| D2 | 有 e2e 条目 | 跑 e2e(条目为 `e2e: all` → 全量;`e2e: <文件>` → 指定文件) |
| D3 | 有 api.http 条目 | 跑 api.http(**恒全量**;条目文本只作说明,ijhttp 不支持按节执行) |
| D4 | 三类条目全无 | 不跑验证 → 直接走 F1(建 PR) |
| D5 | e2e 指定文件不存在 | **异常**:回派 + comment |
| D6 | 只有 manual test 条目 | 不跑 e2e/api.http → 直接走 F2(转 Manual Test) |
| D7 | manual test 条目正文为空 | 视为「有 manual test」,按 F2 走(回填时要求用户看清) |

### E. 执行

| # | 条件 | 结果 |
|---|---|---|
| E1 | setup-lock 被活进程持有 | 等 ≤10min;超时 → 环境告警,票留 QA |
| E2 | e2e 有红 | 记失败用例(`file:line` + 错误首行),**继续跑 api.http**(聚合信息) |
| E3 | e2e 超时(30min) | 视为测试故障,杀进程树,记「超时」 |
| E4 | api.http 红(失败或跳过 ≠0) | 记失败清单,读 `.md` 报告路径入 comment |
| E5 | api.http 超时(25min) | 同 E3 |
| E6 | 两项都红 | 单条 comment 聚合两段(不分两次派回) |

### F. 判定与回写

| # | 条件 | 结果 |
|---|---|---|
| F1 | 全绿 + 无 manual test | 建 PR(`gh pr create --base main --title "YPJ-{N}: {标题}" --body-file`)→ webhook 推 In Review;**不改指派** |
| F2 | 全绿 + 有 manual test | `PATCH` → Manual Test;`assign` 用户(editor 权限内);发 Slack + toast(含票号/标题/清单 case) |
| F3 | 测试故障(E2/E3/E4/E5/E6) | comment(失败项聚合 + 报告路径)+ `assign` 原开发者 + `PATCH` → In Progress |
| F4 | 构建故障(C2) | comment(编译错摘要)+ `assign` 原开发者 + In Progress(不建 PR) |
| F5 | 环境故障(C1/C3/C4/C5/C6/C7/E1) | comment(「环境故障,非代码问题」+ 摘要)+ **不改状态不改指派** + 通知用户 |
| F6 | 该分支已有 open PR | 不重复建:comment 附已有 PR 链接,状态按 F2/F3 其余规则 |
| F7 | 回派失败(401/403/409) | 重登录重试 1 次;仍败 → 票留 QA + 通知用户(带错误原文) |

### G. 恢复与幂等

| # | 条件 | 结果 |
|---|---|---|
| G1 | 进程在运行中崩溃/被杀 | 重启后 state 里无「已完成」标记 → 重新取该票重跑(全流程幂等:重建+重跑覆盖,PR 有 F6 挡) |
| G2 | 停机期间票进 QA | 启动首轮即拾取(排序照常) |
| G3 | 人工中断人工接手 | 程序不感知;锁文件 pid 死了 → 视为无锁可抢 |
| G4 | 同一票二次回派后再次进 QA(返工) | QA 入口时刻变化 → 视为新运行,重新跑;分支内容更新(dev 已 push) |

---

## 6. 执行细节(命令级,均已实锤)

工作目录 = QA worktree `D:/code/yangzhou-qa`(detached HEAD;main 归老二 worktree,不可用 `checkout main`)。

| 步 | 命令 | 说明 |
|---|---|---|
| 切分支 | `git fetch origin --prune` → `git switch --detach -f origin/<branch>` | `-f` 丢弃 tracked 改动;不动 untracked(node_modules 保留) |
| 依赖 | `cd web && pnpm install --frozen-lockfile` | 仅当 `pnpm-lock.yaml` 哈希变化时跑(省 20s) |
| compose .env | QA worktree 缺 `infra/compose/.env`(被 gitignore)时,从主 checkout `D:/code/yangzhou` 复制 | 缺它 → 附件凭据为空 → S3 bean 起不来 → 容器反复退出(冒烟实锤) |
| 后端镜像 | `powershell -File script/app-infra.ps1 build test` | 脚本内已含 `bootJar` + 复制 `backend/app.jar` + `docker compose build`(**勿自己拼**,该契约易漏);会顺带构建 web 镜像,多 ~15s 可接受 |
| 起容器 | `powershell -File script/app-infra.ps1 up test` | 自带端口占用预检 |
| 健康 | `GET http://127.0.0.1:8082/api/version` 必须 **200**(permitAll 轻端点);只求「有 HTTP 响应」不够——容器半死也会回 401 | 180s 上限 |
| e2e | `cd web && pnpm.cmd exec playwright test …`(Windows 直呼 `.cmd`,不用 shell:true) | E2E_BASE_URL=http://127.0.0.1:3004 PLAYWRIGHT_JSON_OUTPUT_NAME=<run>/e2e.json playwright test [<file>] --reporter=json --retries=1(与 CI 同档,抖动用例不记红)` | 前端由 playwright webServer 自建(`next build && next start`);**用 3004 专用端口**,避免复用人工 3003 的旧构建(假绿) |
| api.http | `cd backend/script && IJHTTP=C:/installed/ijhttp/ijhttp.bat node run-api-http.mjs` | 自带 setup-lock、token 打码、生成 `.md` 报告;退出 1 = 失败/跳过 ≠0;stdout 末行摘要解析「执行 X/N,失败 Y,跳过 Z」 |
| 锁 | `%TEMP%\yangzhou-e2e-setup.lock`,内容 `{"pid":…,"at":…}`,`wx` 建、pid 探活判死锁 | 与 `web/e2e/setup-lock.mjs` 同协议(跨 worktree 全局) |

**端口红线**:只打 8082;绝不 8080(prod)/8081(dev)。QA 前端固定 3004(3000/3001 是常驻)。
**超时**:fetch 2min / bootJar 10min / compose build 15min / 健康 3min / e2e 30min / api.http 25min;超时一律杀进程树(`taskkill /T /PID <pid>`,禁 `/IM`)。
**不碰**:不删分支、不 merge、不 `git clean -fd`(会删 node_modules)。

---

## 7. 模块与代码结构与技术栈

### 7.1 为什么是 Node(而不是 Rust / Python)

| 候选 | 判据 |
|---|---|
| **Node(.mjs)** ✅ | 仓库已有同形态工具链:`backend/script/*.mjs`(api.http/报告/覆盖率)+ `node --test` 三套单测 + CI `unit.yml` 已跑这套;`web/e2e/setup-lock.mjs` 可直接 import **同一份锁实现**(零重复);Node 内置 `fetch`/`node:test`/`child_process`,**零运行时依赖、零新增工具链**;本地 Node v26,`web` 镜像 Node 22 |
| Rust ❌ | 要新建 cargo 工具链 + reqwest/tokio/serde 依赖树;与既有脚本无法复用锁;为「跑子进程 + 发 HTTP」引入重型构建链不划算 |
| Python ❌ | 仓库无 Python 工具约定;requests/httpx 需依赖;Windows 子进程/路径处理另写一套;锁要重写 |

落位 `script/qa-runner/`(顶层 `script/` 已是工具区:`app-infra.ps1`/`dev-infra.ps1`,见 §10)。

```
script/qa-runner/
├── main.mjs            # 入口:--once / --dry-run / --interval;主循环 + 单实例守卫
├── config.mjs          # 配置:env + 可选 qa-runner.json(默认值内置)
├── api.mjs             # REST 客户端(node fetch;401 重登录;错误带上下文)
├── queue.mjs           # 取票/排序/QA 入口时刻/返工计数/原开发者反查(纯函数)
├── checklist.mjs       # 「## 验证清单」解析 → VerificationPlan(纯函数)
├── git.mjs             # fetch / switch --detach / 远端分支存在性
├── build.mjs           # app-infra.ps1 build|up test + 健康探针 + 端口预检
├── verify.mjs          # e2e(--reporter=json)/ api.http(stdout 摘要)执行与解析
├── verdict.mjs         # §5 F 段真值表(纯函数:故障标记 → Action)
├── writeback.mjs       # comment / PATCH 状态 / PUT 指派 / gh pr create --body-file
├── notify.mjs          # Slack webhook(fetch POST)+ Windows toast(PowerShell WinRT)
├── state.mjs           # .qa-runs/state.json 原子写(临时文件 + rename)
└── lock.mjs            # 薄封装:import "../../web/e2e/setup-lock.mjs"(同一份协议)
```

测试:`script/qa-runner/*.test.mjs`,跑法 `node --test script/qa-runner/`,进 CI `unit.yml`(与其它三套并列,纯函数不需 8082)。

实现原则:

- **判定全部纯函数化**(queue / checklist / verdict):真值表 A–G 逐行断言,不碰真实环境。
- **副作用集中**在 build/verify/writeback/notify;每步返回结构化 `{ok, class, summary, artifacts}`。
- `--dry-run`:只算「取哪张票、跑哪些项、将走哪条分支」,不执行(联调/排障入口)。
- **零运行时依赖**:不引 axios/exec 库/状态库;用 `fetch`、`node:child_process`、`node:fs/promises`。
- 不引 TypeScript:仓库无 TS 构建链给脚本用(web 的 TS 绑在 Next 上),`.mjs` + JSDoc 足够。

## 8. 配置

| 键 | 默认 | 说明 |
|---|---|---|
| `yz_base_url` | `http://localhost:8080` | prod API |
| `yz_project` | `YPJ` | 项目 key |
| `qa_status` / `manual_test_status` / `in_progress_status` | 按列名解析,启动时缓存 session | 列名 `QA`/`Manual Test`/`In Progress` |
| `credentials_file` | `C:/Users/Administrator/.yangzhou/qa-agent.json` | QA 账号(username/password/memberId) |
| `repo_root` | `D:/code/yangzhou-qa` | QA worktree |
| `poll_interval` | `60s` | 轮询间隔 |
| `e2e_front_port` | `3004` | 前端专用端口 |
| `api_url` | `http://localhost:8082` | 只此一处可指测试实例 |
| `slack_webhook_url` | 无(未配则跳过) | 环境变量注入,不入库 |
| `toast_enabled` | `true` | Windows toast |
| `notify_user_member_id` | 用户 memberId | Manual Test / 环境告警的接收人 |
| `timeouts.*` | §6 | 各步超时 |

---

## 9. 运行记录与可观测

- 每运行一个目录 `.qa-runs/<YYYYMMDD-HHmmss>-YPJ-<N>/`:`build.log`、`e2e.json`、`playwright-report/`、`api-http.log`、`api-http.md`、`verdict.json`(最终 Action + 依据)。
- `state.json` 原子写,记录 `(itemId, QA 入口时刻, 运行目录, 结果)`;保留最近 50 条。
- 日志:tracing → stdout + `qa-runner.log`(轮转按天,保留 14 天)。
- comment 模板(固定,便于人读):

```
[QA Runner] 验证失败(YPJ-481 自动执行)

- 分支:<branch> @ <sha>
- 环境:test 容器 8082(重建于 <时间>)
- e2e:失败 3 / 通过 412 —— web/e2e/board.spec.ts:88 …
- api.http:失败 1 / 执行 96(报告:<相对路径>)
- 运行记录:.qa-runs/<dir>/

判定:测试故障 → 回派开发修复后重新移入 QA。
```

---

## 10. 架构影响

1. **不新增顶层模块、不偏离 ADR-0004**:落 `script/qa-runner/`,与既有 `script/app-infra.ps1`、`script/dev-infra.ps1` 同为顶层工具区(ADR-0004 约定的 `backend/`·`web/`·`docs/` 是产品代码布局,`script/` 一直是运维/工具落点)。故**无需 ADR 修订**。
2. **不新增工具链**:Node 已是仓库既有依赖(e2e/playwright、`backend/script/*.mjs`、CI unit.yml);**零运行时依赖**(无 package.json 依赖项、无 npm install 步骤)。
3. **不新增任何 yangzhou 后端契约**:全部消费既有 REST;无 migration、无 schema 变更。
4. **复用而非重造**:容器重建走 `script/app-infra.ps1`(契约单点)、api.http 走 `run-api-http.mjs`(报告/锁/打码单点)、锁直接 import `web/e2e/setup-lock.mjs`。
5. **已建成资产继续用**:QA / Manual Test 两列(YPJ-479)、QA 账号 + `D:/code/yangzhou-qa`(YPJ-480)。被推翻的只有「智能编排器」这一层。

## 11. 验收标准

1. `--dry-run` 对一个真实 QA 票输出:票号、分支、清单解析结果、预期分支(不进任何回写)。
2. 分支真值表 A–G 全部有单测覆盖(每行一个用例;纯函数断言)。
3. 真实主路径 1:人为把一张全绿的票移入 QA → 程序跑完自动建出 PR → item 经 webhook 进 In Review。
4. 真实主路径 2:人为把一张测试全绿的票(清单含 manual test)移入 QA → item 转 Manual Test + 指派用户 + Slack/toast 收到通知。
5. 真实失败路径:人为制造一条 e2e 红 → item 回 In Progress + 指派原开发者 + comment 含失败用例与报告路径。
6. 环境故障路径:停掉 docker → 票留 QA、不改指派、通知用户。
7. 全程只打 8082,prod(8080/3000)与 dev(8081/3001)数据零变化(跑前后 `GET /api/projects/YPJ/items` 数量与状态快照对比)。
8. `node --test script/qa-runner/` 全绿,且已并列进 CI `unit.yml`(纯函数单测不需 8082)。

---

## 12. 开放决策清单(需用户拍板)

| # | 问题 | 建议 |
|---|---|---|
| OD1 | ~~代码落位~~ | **已定**:`script/qa-runner/`(Node,零依赖,无需 ADR 修订) |
| OD2 | 验证清单段落缺失 | **回派要求补**(不猜);可选配置 `default_run_all` |
| OD3 | e2e 红后是否仍跑 api.http | **都跑**(一次 comment 给全貌,省一轮往返) |
| OD4 | Windows toast 实现 | `notify.mjs` 起 PowerShell 跑内嵌 WinRT toast XML(零依赖,不加模块) |
| OD5 | PR 用谁的 GitHub 身份 | 复用本机 `gh` 已登录账号(PR 作者=用户);若要独立身份需单独 PAT |
| OD6 | Slack webhook URL | 用户提供 incoming webhook,存环境变量 |
| OD7 | 环境故障时是否自动重试 3 次 | **是**(指数退避 1/3/9 分钟) |

---

## 13. 实施切片(按可独立验证的垂直切片,不按层)

> 切法是**验证点**而非多个 PR:仓库规矩 `workflow.md §复杂票拆解` 明确「不做同票多切片连续 PR」,故整票一个 PR,切片只作为实现顺序与 commit/验证绿点。

| 切片 | 内容 | 验证绿点 |
|---|---|---|
| S1 | `queue.mjs`/`checklist.mjs`/`verdict.mjs` 纯函数 + `--dry-run` | 单测全绿;对真实 QA 票输出正确计划 |
| S2 | `git.mjs`/`build.mjs`/`lock.mjs` + 健康探针与端口预检 | 手工 `--once` 能把某票分支重建到 8082 并通过健康探针 |
| S3 | `verify.mjs`(e2e/api.http 结果解析)+ `writeback.mjs`(comment/assign/patch) | 真实失败路径跑通(§11-5、§11-6) |
| S4 | PR 创建 + Manual Test 交接 + `notify.mjs` + `state.mjs`/恢复 | 真实主路径 1/2 跑通(§11-3、§11-4) |

每切片单独 PR、各自验证绿;不带跨切片「半成品门禁」。