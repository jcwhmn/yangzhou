# 脚本索引 — 全仓工具脚本（给 agent 与人的双层说明）

> **2026-12-27:流程机械脚本全部迁入 mianyang(`D:/code/mianyang`),本仓不再保留副本。** 本文件只列留在 yangzhou 的测试资产与被调用入口;脚本清单的唯一真相源 = repo `docs/agent/workflow.md` §2(同 Obsidian `Workflow1.md`)。
> `yz` CLI 仍是 yangzhou 产品资产(`backend/cli`),不迁。

## 迁移映射（旧 yangzhou 路径 → 新 mianyang 路径）

| 旧 | 新 | 用途 |
|---|---|---|
| `script/qa-runner/*` | `flow-engine/qa-runner/*` | QA Runner(主循环 + 判定 + 回写 + 单测) |
| `script/app-infra.ps1` | `flow-engine/script/app-infra.ps1` | prod/dev/test 容器管理(烤 cwd 或 `YZ_REPO_ROOT`) |
| `script/dev-switch.ps1` | `flow-engine/script/dev-switch.ps1` | 切票分支 + rebuild dev |
| `script/prod-switch.ps1` | `flow-engine/script/prod-switch.ps1` | 切 main + rebuild prod |
| `script/dev-infra.ps1` | `flow-engine/script/dev-infra.ps1` | rustfs / 指标栈起停 |
| `script/next-work.mjs` | `tools/next-work.mjs` | 三表 + 七源取活扫描(只读) |
| `script/spec-next.mjs` | `tools/spec-next.mjs` | spec 取号(扫 `YZ_REPO_ROOT` 缺省 `D:/code/yangzhou`) |
| `script/m1-measure.mjs` | `tools/m1-measure.mjs` | M1 接口只读复测 |
| `script/wake-watcher.mjs` | `flow-engine/wake-watcher.mjs` | 通知 → 唤醒(mailbox) |
| `script/slack-socket.mjs` | `flow-engine/slack-socket.mjs` | Slack 入站常驻 |
| `script/slack-notify.mjs` | `tools/slack-notify-qa.mjs` | QA 结论推 Slack(与 `tools/slack-notify.mjs` 分工) |

## §0 触发表（按 workflow 场景查）

| 场景 | 命令 |
|---|---|
| 交票后取活（七源） | `node D:/code/mianyang/tools/next-work.mjs --as 老二` |
| 新写 spec 取号 | `node D:/code/mianyang/tools/spec-next.mjs` |
| 起/停/查应用容器 | `D:/code/mianyang/flow-engine/script/app-infra.ps1 <build\|rebuild\|up\|down\|status> <prod\|dev\|test>` |
| 起/停本机基础设施 | `D:/code/mianyang/flow-engine/script/dev-infra.ps1 up\|down\|status` |
| 跑 api.http 手测脚本 | `node backend/script/run-api-http.mjs`（自动持 setup-lock） |
| 查 CLI 帮助/任意票务命令 | `script/yz <命令>`（等价 `yz`，已在 PATH） |
| 改 web 视觉相关代码后 | `node web/scripts/visual-lint.mjs` |
| 前端/后端测试比例门禁 | `cd web && pnpm run ratio` |
| QA 阶段 | Runner 自取票，**不手动触发**（单例锁，双开拒绝）；入口 `D:/code/mianyang/flow-engine/qa-runner/main.mjs` |
| 全页截图走查 | `node web/scripts/shots.mjs`（前置：8080 + dev server 已起） |

### §0.1 Agent 红线（MUST）

- `next-work` / `spec-next` 是**只读**，直跑。
- 动 prod（3000+8080）前确认 yz session 指向（PM 真实数据）；**8082 是唯一自动化主场**。
- e2e 与 api.http 共用 `setup-lock`，后到者显式报错即退，勿抢勿重试。
- `qa-runner` 有 `qa-runner.lock` 单例守卫，被拒即退出；dev agent 不手动跑 QA。
- `wake-watcher` 由 watcher 进程跑；手测用 `WAKE_DRY=1` / `WAKE_PI_CMD` 替身，不真 spawn。
- `m1-measure` / `shots` / `dev-seed-acme` 指明打哪个环境就打哪个；prod 压测/截图前先确认。
- 停任何脚本按端口/进程名找 PID，**严禁 `taskkill /IM node.exe`**。

## §1 backend/script/ — API 手测脚本与 CLI（留在本仓）

| 脚本/文件 | 一句话 | 用法/要点 |
|---|---|---|
| `yz` / `yz.cmd` | yangzhou CLI 包装（发行/开发双形态） | `script/yz [命令...]`；查脚本同目录发行 jar，开发形态查 repo 构建，jar 缺则自动构建。**顶层命令 `yz assign`（指派人）与 `yz items assign`（挂 sprint）同名不同义** |
| `api.http` | REST 手测脚本全量（IntelliJ HTTP 格式） | 节内自含前置或文件头声明整文件按序跑；**改 REST API 必须同步它**；只打 8082 |
| `http-client.env.json` / `*.private.env.json(.example)` | 环境变量（token 等） | private 版不提交（gitignore），example 是模板 |
| `run-api-http.mjs` | api.http 执行入口（spec 0243/0282/0455） | 先持 setup-lock 再跑 ijhttp；stdout tee 到 `reports/api-http-<时间>.log`（token 打码）并生成同名 `.md` 报告；失败或跳过 ≠0 → 退出 1。**红例先看报告再查库** |
| `api-http-lint.mjs` | 请求分隔符 lint（YPJ-375/spec 0242） | 缺 `###` 的第二条请求会被 ijhttp 静默跳过而整体假绿——本脚本拦住它。`node api-http-lint.mjs [file] [--ijhttp-log <log>]` |
| `api-http-report.mjs` | 执行结果 Markdown 报告生成（YPJ-429/spec 0282） | `generate()` 供 run-api-http 调用，纯函数可 import |
| `api-http-coverage.mjs` | 端点覆盖率对照（YPJ-432/spec 0283） | `node api-http-coverage.mjs [--openapi <url>] [--json] [file]`；只打 8082，按需跑，不进 CI |
| `dev-seed-acme.mjs` | dev 演示项目 ACME 种子（YPJ-460/spec 0285） | **只写 dev(8081) 演示库**，幂等重建 |
| `reset-test-db.sql` | test 库清库 SQL | 8082 globalSetup 清库口径；test 环境专用 |
| `reports/` | run-api-http 产物（已 gitignore） | 排查红例第一入口 |

## §2 web/scripts/ — 前端工具（留在本仓）

| 脚本 | 一句话 | 用法/要点 |
|---|---|---|
| `visual-lint.mjs` | 视觉一致性 lint（YPJ-434） | 禁在令牌出口外写裸色值/裸字号。`node scripts/visual-lint.mjs [--root <web>]`，退出 1 = 违规 |
| `unit-ratio.mjs` | 单测:e2e 比例门禁（spec 0214/YPJ-339） | 日常入口 `cd web && pnpm run ratio` |
| `shots.mjs` | 全页截图走查（spec 0017） | `node scripts/shots.mjs`；前置 8080(test)+ dev server 已起 |

## §3 测试纪律

所有 `*.test.mjs` 与脚本一一配对；**改任何脚本必须跑它的配对测试**（`node --test <file>`）。留在本仓的测试：`backend/script/*.test.mjs`、`web/scripts/*.test.mjs`。qa-runner / next-work / spec-next / wake-watcher / slack-socket 的测试随脚本迁入 mianyang，在那边仓跑。

## §4 常驻进程（人需要知道谁在后台）

| 进程 | 谁起的 | 怎么停 |
|---|---|---|
| `flow-engine/wake-watcher.mjs`(mianyang) | watcher 管理（或手工后台） | 按端口/进程名找 PID；**严禁 `taskkill /IM node.exe`** |
| `flow-engine/qa-runner/main.mjs`(mianyang) | `supervise` 守护或手工 | 自身带锁；异常残留锁 `.qa-runs/qa-runner.lock` 需人工确认后清 |
| prod/dev/test 容器组 | `flow-engine/script/app-infra.ps1` | 同脚本 `down`；端口找 PID 见 `docs/agent/environment.md` |