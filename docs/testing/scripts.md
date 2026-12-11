# 脚本命令手册(scripts 速查)

> 单一查阅点:仓库所有自研脚本命令的用途/用法/参数/产物/坑。流程纪律(何时必须跑什么)见 `docs/agent/testing.md`,本文只管「怎么跑」。
> 最后更新:2026-12-12(YPJ-454)。

## 索引

| 命令                                                             | 用途                              | 是否打 8082   | CI                                     |
| ---------------------------------------------------------------- | --------------------------------- | ------------- | -------------------------------------- |
| [`run-api-http.mjs`](#1-run-api-httpmjs--apihttp-全量执行)       | api.http 全量执行(wrapper)        | 是(test)      | —                                      |
| [`api-http-report.mjs`](#2-api-http-reportmjs--执行结果-md-报告) | 执行结果 md 报告(自动+可独立重跑) | 否            | `node --test`                          |
| [`api-http-lint.mjs`](#3-api-http-lintmjs--分隔符-lint)          | 请求分隔符 lint + 请求数对账      | 否            | `node --test`                          |
| [`api-http-coverage.mjs`](#4-api-http-coveragemjs--端点覆盖)     | api.http vs OpenAPI 端点覆盖      | 是(test,只读) | `node --test`(端点覆盖≠代码覆盖,见 §4) |
| [`manual-cases.mjs`](#5-manual-casesmjs--手测用例拼档)           | 手测用例拼总档 + 查看器           | 否            | `node --test`                          |
| [`unit-ratio.mjs`](#6-unit-ratiomjs--前后端测试比例门禁)         | 单测:e2e 行数比例门禁             | 否            | CI 步骤本体                            |

---

## 1. `run-api-http.mjs` — api.http 全量执行

**用途**:交付口径的 api.http 全量回归。包一层 ijhttp:持 setup-lock(与 e2e 互斥)、VERBOSE 日志落盘打码、结束后自动生成 md 报告并做请求数对账。

**用法**(仓库根):

```bash
IJHTTP=C:/installed/ijhttp/ijhttp.bat node backend/script/run-api-http.mjs   # Git Bash
```

```powershell
# PowerShell/cmd:ijhttp 在 PATH 上时无需设变量
node backend/script/run-api-http.mjs          # 仓库根
node script/run-api-http.mjs                  # backend/ 下
```

- 额外参数透传给 ijhttp(插在 `api.http` 之前),如 `-t 60000`。
- 环境固定 `-e test`(8082);需后端 test profile 在跑。约 4–5 分钟(静态 665 请求)。
- `IJHTTP` 缺省时回退 PATH 上的 `ijhttp`。

**产物**:`backend/script/reports/api-http-<本地时间>.log`(逐行 tee,token/secret 打码,gitignore)+ 同名 `.md` 报告(时间/环境/耗时/通过数、失败清单按请求去重、跳过数、块对齐警示)。

**已知坑**:

- **Ctrl+C 中断**:日志已保留、报告生成失败(`report.xml` 缺失)属预期——报告需要 ijhttp 跑完才有的 XML;重跑即可。
- console 每请求一行(YPJ-455):`方法 状态 耗ms [预期?] 节名`,节名带 `[预期 N]`/`[负例]` 惯例 → 统一标 `[预期]`;5xx 无标注加 `⚠`;结束打汇总(执行/静态/通过/失败/跳过)。VERBOSE 全量仍落 log,失败详情看 md 报告。
- console 行只含方法/状态/耗时/节名,不含请求/响应体——无 token 风险;落盘 log 仍逐行打码。
- Node 的 `DEP0190` DeprecationWarning(Windows 经 shell 启动 .bat)无害。
- JVM 子进程编码已由 wrapper 强制 UTF-8(`IJHTTP_JAVA_OPTS`),中文 Windows 上 console/log/报告不再乱码(YPJ-454)。

## 2. `api-http-report.mjs` — 执行结果 md 报告

**用途**:解析 ijhttp `--report` 的 JUnit XML + tee 日志 + `.http` 静态解析,生成 md 报告。`run-api-http.mjs` 结束时自动调用;独立重跑用于「日志还在、报告丢了/想重新生成」。

**用法**:

```bash
node backend/script/api-http-report.mjs <report.xml> <log> <http 文件...>
```

- `<report.xml>` 来自 wrapper 运行时建的临时目录(中断即没有,独立重跑仅适用于完整运行留下的产物);三个参数缺一不可。
- 纯函数 `generate()` 供 wrapper import,测试 `api-http-report.test.mjs`(不需 8082)。

## 3. `api-http-lint.mjs` — 分隔符 lint

**用途**:防「缺 `###` 的请求被 ijhttp 静默跳过」——静态请求数 vs ijhttp `N requests completed` 对账,不等即红。**CLI 跑 wrapper 时已内置对账,无需单独跑**;IDEA 里直接跑 ijhttp 后手动补跑。

**用法**:

```bash
node backend/script/api-http-lint.mjs [file] [--ijhttp-log <日志>]
```

- 静态口径 = `###` 分隔的请求数(当前 665;`###` 行 767 含注释分隔行,两套口径 lint/ijhttp 一致)。
- 测试 `api-http-lint.test.mjs`(不需 8082)。

## 4. `api-http-coverage.mjs` — 端点覆盖

**用途**:**静态对账**(不执行任何请求)——api.http 里写了的端点 vs OpenAPI `/v3/api-docs` 全部端点,输出覆盖率 + 未覆盖端点表。按需运行,不进 api.http 执行流程。结论消费见 Obsidian《api.http 端点覆盖缺口分析》(YPJ-433):**差集不是必须清零的债**,34/38 已有集成测试覆盖,补不补以分析结论为准。

**用法**(需 8082 在跑,只读不写):

```bash
cd backend/script && node api-http-coverage.mjs [--openapi <url>] [--json] [file]
```

- 默认 OpenAPI = `http://localhost:8082/v3/api-docs`;`--json` 供脚本消费(如 433 的分析流水线)。
- 当前基线:134/172(77.9%)。测试 `api-http-coverage.test.mjs`(**纯文本对账,不需 8082**)。

**注意**:这里「覆盖率」= **API 端点被手测脚本书写的比例**,不是代码行覆盖率(代码覆盖 = vitest coverage / jacoco,另一套)。

## 5. `manual-cases.mjs` — 手测用例拼档

**用途**:`docs/testing/manual-cases/` 每票一文件 → 拼接总档 `manual-cases.build.md` + 单文件查看器 `build.html`(两份产物 gitignore,不入库)。

**用法**(仓库根):

```bash
node scripts/manual-cases.mjs          # 生成 build.md + build.html
node scripts/manual-cases.mjs --check  # 只校验不落盘(格式/tag 规则)
```

- 新手测文档(每票一文件)交付前必跑;测试 `scripts/manual-cases.test.mjs` 在 CI。

## 6. `unit-ratio.mjs` — 前后端测试比例门禁

**用途**:单测:e2e 行数比例门禁(spec 0214/YPJ-339)。分子 = 后端 `test` 源集 XML `<testcase>` 数 + vitest `numTotalTests`(集成测试不计);分母 = `web/e2e/*.spec.ts` 静态 `test()` 计数。

**用法**:

```bash
node web/scripts/unit-ratio.mjs --backend <ratio目录> --web <vitest.json> --min 8   # CI 形态
node web/scripts/unit-ratio.mjs --min 8                                            # 本地(缺省目录)
```

- 阈值改点:CI = `.github/workflows/unit.yml` 的 `--min`;本地 `--min`。

## 7. 测试文件与 CI 挂接

`.github/workflows/unit.yml` 逐条 `node --test`:

- `scripts/unit-ratio.test.mjs` / `scripts/manual-cases.test.mjs`
- `backend/script/api-http-lint.test.mjs` / `api-http-report.test.mjs` / `api-http-coverage.test.mjs`

本地等价:`node --test backend/script/api-http-coverage.test.mjs`(逐个跑或合并跑)。**新增 `*.test.mjs` 必须同步加进 unit.yml**(YPJ-432 曾漏,YPJ-454 补上)。

## 8. 通用坑

- **环境**:wrapper/coverage 只打 8082(test);不要指 dev(8081,禁自动化)/prod(8080)。
- **PowerShell 内联环境变量**:`IJHTTP=... node ...` 是 Git Bash 语法;PowerShell 用 `$env:IJHTTP = "..."`,cmd 用 `set IJHTTP=...`。ijhttp 在 PATH 上时都不用设。
- **锁**:wrapper 持 setup-lock(与 e2e 互斥);IDEA 手跑前自己确认没有 e2e 全量在跑,否则后到者显式报错。
- **中文乱码**:console 显示乱码先分清「渲染问题」(chcp 65001 / PowerShell profile 已配)与「字节问题」(wrapper 已修,YPJ-454);落盘 log 恒为 UTF-8 + 打码。
