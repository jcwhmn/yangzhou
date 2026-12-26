# 脚本索引 — 全仓工具脚本（给 agent 与人的双层说明）

覆盖范围：`script/`（流程与基建）、`script/qa-runner/`（QA Runner 体系）、`backend/script/`（API 测试与 CLI）、`web/scripts/`（前端工具）。后端另有 `backend/*/src` 内嵌脚本不在本索引内。

- **Agent**：先看 §0 触发表——你是被 workflow 驱动的一方，按触发条件调，不即兴发挥；红线集中在 §0.1。
- **人**：§1–§4 是逐脚本详解（作用/用法/依赖/坑），排查与改动前读；常驻进程见 §5。

---

## §0 Agent 触发表（按 workflow 场景查）

| 场景 | 命令 | 出处 |
|---|---|---|
| 交票后取活（七源） | `node script/next-work.mjs --as 老二` | script/ |
| 新写 spec 取号 | `node script/spec-next.mjs` | script/ |
| 起/停/查应用容器 | `script/app-infra.ps1 <build\|rebuild\|up\|down\|status> <prod\|dev\|test>` | script/ |
| 起/停本机基础设施 | `script/dev-infra.ps1 up\|down\|status` | script/ |
| 跑 api.http 手测脚本 | `node backend/script/run-api-http.mjs`（自动持 setup-lock） | backend/script/ |
| 查 CLI 帮助/任意票务命令 | `script/yz <命令>`（等价 `yz`，已在 PATH） | backend/script/ |
| 改 web 视觉相关代码后 | `node web/scripts/visual-lint.mjs` | web/scripts/ |
| 前端/后端测试比例门禁 | `cd web && pnpm run ratio`（= unit-ratio.mjs） | web/scripts/ |
| QA 阶段 | Runner 自取票，**不手动触发**（单例锁，双开拒绝） | script/qa-runner/ |
| 全页截图走查 | `node web/scripts/shots.mjs`（前置：8080 + dev server 已起） | web/scripts/ |

### §0.1 Agent 红线（MUST）

- `next-work` / `spec-next` / `api-http-coverage`（`--json` 外）是**只读**，直跑。
- 动 prod（3000+8080）前确认 yz session 指向（PM 真实数据）；**8082 是唯一自动化主场**。
- e2e 与 api.http 共用 `setup-lock`，后到者显式报错即退，勿抢勿重试。
- `qa-runner` 有 `qa-runner.lock` 单例守卫，被拒即退出；dev agent 不手动跑 QA。
- `wake-watcher` 由 watcher 进程跑；手测用 `WAKE_DRY=1` / `WAKE_PI_CMD` 替身，不真 spawn。
- `m1-measure` / `shots` / `dev-seed-acme` 指明打哪个环境就打哪个；prod 压测/截图前先确认。
- 停任何脚本按端口/进程名找 PID，**严禁 `taskkill /IM node.exe`**。

---

## §1 script/ — 流程工具与基础设施

| 脚本 | 一句话 | 用法 | 要点 |
|---|---|---|---|
| `next-work.mjs` | 取活扫描器（2026-12-19 拍板落地） | `node script/next-work.mjs --as <agent名>` | 一次扫全 workflow §11 三表 + §11.1 七源，按优先级输出下一步动作。只读无副作用。配对测试 `next-work.test.mjs` |
| `spec-next.mjs` | spec 取号器 | `node script/spec-next.mjs` → 4 位号 | 扫全 `docs/spec/`（含子目录），一文件一号；两线并发**两边都跑，撞号后者让号**（A119 撞号两次实锤）。配对测试在旁 |
| `m1-measure.mjs` | API 延迟探针（M1 体检口径） | `node script/m1-measure.mjs <baseURL> <token> [project]` | board/items/groups 等 9 端点各 8 次，输出 p50/p95 + 响应体大小；token 取自 `~/.yangzhou/sessions/<host>.json`。性能票（593/600/608 一族）复测用 |
| `prod-switch.ps1` | 主线复验/发布切换（main 远端最新 → rebuild prod） | `.\script\prod-switch.ps1` | 脏工作区拒切；fetch origin main → detached checkout → `app-infra.ps1 rebuild prod`（3000+8080,PM 真实数据） |
| `dev-switch.ps1` | 手测前切票分支 → rebuild dev | `.\script\dev-switch.ps1 <票号>` | 按票面 gitRefs 取分支，远端在则取远端最新（合并后退回本地分支）→ `app-infra.ps1 rebuild dev`；脏工作区拒切 |
| `slack-notify.mjs` | 手测/QA 结论推 Slack（2026-12-19 约定） | `node script/slack-notify.mjs "<首行:票号+结论>" "<明细>" ...` | webhook 读 `D:/data/mianyang/slack-webhook.txt`；首行必须票号+结论；回 `slack ok`/`slack <code>`，失败 exit 1 |
| `app-infra.ps1` | 应用容器一键管理（YPJ-118/spec 0087） | `.\script\app-infra.ps1 <build\|rebuild\|up\|down\|status> <prod\|dev\|test>` | 管 api/web 容器组；前置 postgres/rustfs 外部实例已起。prod 只在主 checkout 操作；容器重建是 QA Runner 的契约单点（`build.mjs` 只走它） |
| `dev-infra.ps1` | 本机基础设施起停（YPJ-77） | `.\script\dev-infra.ps1 up\|down\|status` | 只管项目独用服务；postgres/rustfs 为外部共享实例（`F:/code/docker-compose/postgresql`），**不归它管** |
| `wake-watcher.mjs` | 唤醒 watcher（YPJ-544/spec 0332，后台常驻） | watcher 进程起，不手动 | 轮询 notification 未读 + mailbox + PR 冲突 → ping → 5min 节流 + 退避(1/2/4min) → 单飞串行 → `pi --print` 冷启。`WAKE_DRY=1` 只记日志；`WAKE_PI_CMD` 替换唤醒命令；挂死封顶 30min 防单飞占锁。设计真相源 `docs/planning/2026-12-21-唤醒通道设计.md`。唤醒语只带前 3 条 next-work 建议 |

## §1.1 script/qa-runner/ — QA Runner 体系（YPJ-481/spec 0292 一族）

唯一消耗串行资源（e2e/api.http/8082）的角色。主循环：**轮询 QA 列取票 → 切分支 → 重建 test 容器 → 跑验证清单 → 判定 → 回写票面/建 PR/呼叫人**。入口 `node script/qa-runner/main.mjs [--once] [--dry-run] [--interval <ms>]`。单例 `qa-runner.lock`；返工票优先、同批按进 QA 时间升序；异常计数同票同类连 2 次才回派（`anomaly.test.mjs`，spec 0318）。

| 模块 | 职责 |
|---|---|
| `main.mjs` | 主循环编排（入口，参数见上） |
| `queue.mjs` | 取票与前置数据推导（纯函数，可单测） |
| `config.mjs` | 配置：env 优先，默认对齐本机拓扑；凭据来自 QA 账号文件 |
| `api.mjs` | yangzhou REST 客户端（Node 内置 fetch，零依赖） |
| `git.mjs` | git 操作（QA worktree 内，detached HEAD） |
| `build.mjs` | 重建 test 容器 + 健康探针 + 端口预检；**只走** `script/app-infra.ps1`（契约单点） |
| `checklist.mjs` | 票面 `## 验证清单` 段解析（纯函数；只认 `e2e:`/`api.http:`/`manual test:` 行，不可解析行打回） |
| `lock.mjs` | 复用 web/e2e 的 setup-lock 协议；锁必须由**子进程**持有 |
| `singleton.mjs` | `qa-runner.lock` 单例守卫（spec 0331）；活实例拒双开，死 PID 覆写自愈 |
| `verify.mjs` | 跑 e2e（playwright `--reporter=json`）/ api.http（复用 run-api-http.mjs）并解析结果 |
| `verdict.mjs` | 判定真值表（纯函数）：通过→PR / manual→转人工 / 失败→回派 dev / 环境异常→告警 |
| `writeback.mjs` | 回写票面 / 建 PR——**副作用的唯一出口** |
| `notify.mjs` | 呼叫用户：Slack webhook + Windows toast（零依赖）；通知失败绝不阻断主流程 |
| `state.mjs` | 运行状态持久化，原子写（临时文件 + rename） |
| `log.mjs` | 控制台写永不阻塞主循环（spec 0319：conhost QuickEdit 同步阻塞实锤） |
| `proc.mjs` | 子进程执行 + 超时杀进程树（Windows 用 `taskkill /T /PID`，禁 /IM） |
| `anomaly.test.mjs` 等 `*.test.mjs` | 与模块一一配对的单测；改哪个跑哪个 |

## §2 backend/script/ — API 手测脚本与 CLI

| 脚本/文件 | 一句话 | 用法/要点 |
|---|---|---|
| `yz` / `yz.cmd` | yangzhou CLI 包装（发行/开发双形态） | `script/yz [命令...]`；查脚本同目录发行 jar，开发形态查 repo 构建，jar 缺则自动构建。**顶层命令 `yz assign`（指派人）与 `yz items assign`（挂 sprint）同名不同义** |
| `api.http` | REST 手测脚本全量（IntelliJ HTTP 格式） | 节内自含前置或文件头声明整文件按序跑；**改 REST API 必须同步它**；只打 8082 |
| `http-client.env.json` / `*.private.env.json(.example)` | 环境变量（token 等） | private 版不提交（gitignore），example 是模板 |
| `run-api-http.mjs` | api.http 执行入口（spec 0243/0282/0455） | 先持 setup-lock 再跑 ijhttp；stdout tee 到 `reports/api-http-<时间>.log`（token 打码）并生成同名 `.md` 报告（时间/环境/失败清单行号/跳过数）；失败或跳过 ≠0 → 退出 1。**红例先看报告再查库** |
| `api-http-lint.mjs` | 请求分隔符 lint（YPJ-375/spec 0242） | 缺 `###` 的第二条请求会被 ijhttp 静默跳过而整体假绿——本脚本拦住它。`node api-http-lint.mjs [file] [--ijhttp-log <log>]`；CLI 路径 run-api-http 已内置，仅 IDEA 手跑 ijhttp 后需补跑 |
| `api-http-report.mjs` | 执行结果 Markdown 报告生成（YPJ-429/spec 0282） | 解析 ijhttp `--report` XML + tee 日志 + 静态解析 → `.md`；`generate()` 供 run-api-http 调用，纯函数可 import |
| `api-http-coverage.mjs` | 端点覆盖率对照（YPJ-432/spec 0283） | `node api-http-coverage.mjs [--openapi <url>] [--json] [file]`；对照 OpenAPI 输出未覆盖端点表；只打 8082，按需跑，不进 CI |
| `dev-seed-acme.mjs` | dev 演示项目 ACME 种子（YPJ-460/spec 0285） | **只写 dev(8081) 演示库**，幂等重建，供 README/手册截图；`node dev-seed-acme.mjs [--server …] [--token …] [--today yyyy-MM-dd]` |
| `reset-test-db.sql` | test 库清库 SQL | 8082 globalSetup 清库口径；test 环境专用，勿指 dev/prod |
| `reports/` | run-api-http 产物（已 gitignore） | 排查红例第一入口 |

## §3 web/scripts/ — 前端工具

| 脚本 | 一句话 | 用法/要点 |
|---|---|---|
| `visual-lint.mjs` | 视觉一致性 lint（YPJ-434） | 禁在令牌出口外写裸色值/裸字号：`#rrggbb` 只允许 `lib/tokens.ts` 与 `gantt/statusTint.ts`（甘特行底色属领域语义，用户拍板不搬）；`fontSize: <数字>` 一律禁（MUI 枚举不算）。`node scripts/visual-lint.mjs [--root <web>]`，退出 1 = 违规。改视觉相关代码后必跑 |
| `unit-ratio.mjs` | 单测:e2e 比例门禁（spec 0214/YPJ-339） | 分子 = 后端 `test` 源集 XML testcase 数 + vitest numTotalTests；分母 = `web/e2e/*.spec.ts` 静态 `test()` 计数。日常入口 `cd web && pnpm run ratio`；可 `--backend/--web/--e2e/--min` 覆盖 |
| `shots.mjs` | 全页截图走查（spec 0017） | `node scripts/shots.mjs`；不代管服务，前置 8080(test)+dev server 已起；输出 `.scratch/shots/<variant>/<page>.png` |

## §4 测试纪律

所有 `*.test.mjs` 与脚本一一配对；**改任何脚本必须跑它的配对测试**（`node --test <file>` 逐文件跑；总体口径以 `docs/agent/testing.md` 为准）。api.http 六入口速查另见 `docs/testing/scripts.md`。

## §5 常驻进程（人需要知道谁在后台）

| 进程 | 谁起的 | 怎么停 |
|---|---|---|
| `script/wake-watcher.mjs` | watcher 管理（或手工后台） | 按端口/进程名找 PID；**严禁 `taskkill /IM node.exe`** |
| `script/qa-runner/main.mjs` | watcher 或手工 | 自身带锁；异常残留锁 `.qa-runs/qa-runner.lock` 需人工确认后清 |
| prod/dev/test 容器组 | `app-infra.ps1` / `dev-infra.ps1` | 同脚本 `down`；端口找 PID 见 `docs/agent/environment.md` |
