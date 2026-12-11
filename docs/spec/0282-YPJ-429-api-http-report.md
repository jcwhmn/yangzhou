# Spec 0282 — YPJ-429 api.http 执行结果 Markdown 报告

> 2026-12-12 立稿。来源:YPJ-429 票面(调研文档 `D:\obsidian\projects\yangzhou\后端日志与可观测性调研.md`,2026-12-10 拍板)。

## 0. 影响面清单(影响面硬门,五列)

| 面 | 回答 |
|---|---|
| 入口 | `node backend/script/run-api-http.mjs`(唯一入口,自动持 setup-lock);IDEA 内手动跑不落报告(维持) |
| 数据面 | 零后端/零 DB 改动;新增产物 `backend/script/reports/api-http-<时间戳>.{log,md}`(gitignore,不进库) |
| 视图 | 无 UI;`docs/agent/testing.md` api.http 一节更新用法 |
| 可观测面 | 本票即可观测面;不改活动日志 |
| 反向操作 | 报告只读不回写;删 reports/ 目录即回退;`api-http-lint.mjs` 独立用法保留 |

## ① 需求

现状:`run-api-http.mjs` 只透传 ijhttp 输出(767 请求跑完不落盘、不汇总);lint 只校验「静态请求数 vs 完成数」,不告诉你哪条红了、为什么。

目标(只改 `backend/script/` 下 mjs,零后端改动):
- `run-api-http.mjs`:ijhttp 加 `--report=<临时目录>`(JUnit XML)+ `-L HEADERS`(响应头/体落 log);stdout/stderr tee 到 `reports/api-http-<时间戳>.log`(Authorization/token 值打码后再落盘)。
- 新增 `api-http-report.mjs`:解析 XML + tee 日志 + api.http 静态解析 → 生成同名 `.md`:时间/环境/耗时/Pass-Fail 计数、失败清单表(行号、节名、方法+路径、断言消息、响应体摘要)、被跳过请求数(静态数 − XML `Response` 计数,≠0 直接红)、5xx 行提示「到后端日志按 path/traceId 查」。
- `run-api-http.mjs` 末尾自动调用报告生成并把请求数校验并入(lint `api-http-lint.mjs` 独立用法保留,不删);lint 静态错误不拦跑(报告要能呈现 skipped)。
- 退出码:任何失败/跳过/静态错误 → 1;全绿 → 0。

探针实锤(2026-12-12,probe 两轮):
- XML:`<testsuites tests=… name="IntelliJ IDEA HTTP Client">` → 每 .http 文件一个 `<testsuite name="<文件名>" tests failures errors skip>`;每请求 1 个 `name="Response"` testcase(+handler 自定义 test 名);**执行请求数 = `Response` testcase 数**(suite tests 数是 testcase 数 ≠ 请求数)。
- failure message 含断言文案 + `at …\<file>.http:<行号>`(handler 失败);纯连接失败只有 netty 文案(无行号)。
- stdout:`Request '<节名>' GET <url>` 按执行序 → 节名映射与顺序对齐的数据源;`Failed <file>#<n>`、`Unable to get response for <file>#<n>` 可解析。
- 行号策略:XML failure message 的 `\.http:(\d+)` 优先;无行号回退按 log `Request '节名'` 顺序映射 api.http 节(### 行号)。

## ② 详细设计(代码级)

1. `backend/script/run-api-http.mjs` — args 增 `--report=<tmpdir>`、`-L HEADERS`;spawnSync 改 `stdio: "pipe"` tee(打码后写 `.log` 文件 + 原样透传 console);跑完 import `api-http-report.mjs` 的 `generate({reportDir, logPath, httpFiles})` 写 `.md`;打印报告路径。
   - 打码:tee 前 `line.replace(/(Authorization:|token"?\s*[:=])\s*\S+/gi, "$1 ***")`(只落盘打码,console 不打码——用户眼前看原样)。
2. `backend/script/api-http-report.mjs`(新)— 可 import 纯函数 + `main`,风格对齐 `api-http-lint.mjs`:
   - `parseSections(text)`:api.http 静态解析 → `[{line, name, method, path}]`(### 行号+节名+首个 METHOD 行);
   - `parseReportXml(xml)`:正则/手写解析 testsuites → `[{file, tests, failures, skipped, cases:[{name, classname, time, failure}]}]`(不引 XML 依赖,测试脚手架同 lint 的零依赖风);
   - `parseLogRequests(log)`:抽 `Request '<name>' <METHOD> <url>` 序列、`Failed <file>#<n>`、`Unable to get response` 计数;
   - `buildMarkdown({xml, sections, log, lint})`:组装 md(头部元信息 + 失败表 + skipped 行 + 5xx 提示);`--json` 同结构输出(为 YPJ-433 预留消费);
   - 行号解析 `extractLine(message)` + 节名回退映射放纯函数。
3. `backend/script/api-http-report.test.mjs`(新)— node --test:parseSections 行号/节名、parseReportXml 计数与 failure 提取、parseLogRequests 顺序、buildMarkdown 失败表与 skipped=1 场景、extractLine 正则、打码函数。
4. `.gitignore` 追加 `backend/script/reports/`。
5. `docs/agent/testing.md` api.http 一节:报告用法一行 + 路径说明。

否决备选:JUnit XML 换自定义 JSON 报告——ijhttp 原生只出 XML,自拼不可靠,弃;响应体走失败后重放请求——状态可变、重放会污染,弃(用 `-L HEADERS` 从 log 抽)。**注**:`-L HEADERS` 只保证响应头;body 是否落 log 实现时再探针一次,若 body 不出则升级 `-L VERBOSE`(打码不变),报告「响应体摘要」列标注来源。

## ③ 手工测试用例(落 `docs/testing/manual-cases/2026-12-12-YPJ-429.md`)

1. 全绿一轮:`node backend/script/run-api-http.mjs` → 退出 0,`reports/api-http-<ts>.md` 显示 767/767 通过,0 失败 0 跳过。
2. 人为改坏一条断言 + 删一处 `###` → 报告准确列出失败行号与响应体,报「1 个请求被跳过」,退出 1。
3. `.log` 文件 grep 无明文 token/Authorization 值。
4. `api-http-lint.mjs` 独立跑仍工作(不回归)。
5. 与 e2e 并发:setup-lock 后到者仍显式报错(不回归)。

## ④ 开放决策清单

- D1 报告保留几份?(无限增长 vs 保留最近 N 份)默认:不限,gitignore 目录用户手动清;要加上限另说。
- D2 `-L` 级别默认 HEADERS 还是 VERBOSE?实现时按 body 探针结果定(spec ②已给降级路径),无 UI 影响。

## ⑤ As-built

2026-12-12 同日完工(agent,分支 feat/YPJ-429-api-http-report):
- 落地 = ②设计 + 探针修正四处:`--report=<dir>` 必须 = 连写(picocli 可选值分参不生效);spawnSync 需 `maxBuffer: 512MB`(VERBOSE 全量 ~925KB,默认 1MB ENOBUFS 直接杀死 ijhttp);`-L` 直接上 VERBOSE(HEADERS 不落体,probe 确认);body 逐行解析(正则少算一层空行,废弃)。
- 实测静态请求数 = **665**(票面 767 是 ### 行数,含注释分隔行;lint 口径 665 与 ijhttp 对账一致)。
- unit.yml 纳入 `api-http-report.test.mjs`(9 例,CI 静态门)。
- 验证:U1 全绿 665/665 exit 0;U2 探针(改坏断言+删 ###)报告准确出失败行号/响应体/「跳过 1」⛔ exit 1;U3 打码生效(0 明文 Bearer);lint/lint-test/manual-cases 自检全绿;prettier 过。
- Review 修复(2026-12-12,#397 二轮):①spawnSync 改 spawn+readline 逐行透传并同步落盘(不再攒内存,Ctrl+C/崩溃日志已保留;SIGINT handler 收尾);②报告头部补 时间(本地)/耗时/环境:test(8082)/通过数,文件名时间戳改本地时;③失败按请求去重(同请求多断言合一行,failed=请求数);④响应块数≠执行数显式警示「响应列不可信」;⑤锁失败不再建临时目录/全绿不打印 5xx 提示/testing.md 改为「报告内含对账,IDEA 直跑才手动 lint」。
- 未做:报告保留上限(D1 默认不限)、--json(YPJ-433 需要时另加)。
