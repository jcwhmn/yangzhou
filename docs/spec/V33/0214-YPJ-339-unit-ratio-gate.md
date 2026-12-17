# Spec 0214 — YPJ-339 比例门禁:单测:e2e ≥8:1 脚本 + CI

> 票:YPJ-339(task,0.5d,V33)。来源:spec 0205(YPJ-318 测试策略 S8);父票 YPJ-318。
> 本票是测试策略的最后一块:把「单测:e2e ≥ 8:1」从政策文字变成可执行脚本 + CI 硬门禁。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

- 分子两端各自为政:后端单测产出 `backend/<module>/build/test-results/test/*.xml`(api 1132 / cli 26 / domain 15 = **1173**);前端单测 `npm test` 产出 129 例(vitest,但**无机器可读的用例数**,只有覆盖率 json-summary)。
- 分母:`web/e2e/*.spec.ts` 34 文件、**156** 个 `test(`(`npx playwright test --list` 同值)。
- 比例 **1302 / 156 = 8.35**;门槛 8.0 需 ≥1248,余量 54。
- CI 现状:`.github/workflows/backend.yml`(gradle check + jacoco)与 `web-unit.yml` 两条独立 workflow,**各自带 paths 过滤**,web-only PR 不产生后端工件、backend-only PR 不产生前端工件。

### 目标

1. 落仓一个脚本 `web/scripts/unit-ratio.mjs`:本地一条命令打印分子明细(按后端模块/前端拆分)、分母、比例与结论;低于阈值退出码 1。
2. 阈值可配:`--min <n>` 缺省 8(注释说明改法)。
3. CI 低于 8:1 即红。
4. 计数口径固定并写进 `docs/agent/testing.md`:分子 = 后端全模块 `test` 源集用例数 + 前端 vitest 全部用例;分母 = Playwright `test()` 静态计数(不含 `describe`);集成测试不计入分子。

### 非目标(逐条理由)

- **不改测试用例本身**:本票只加计量与门禁;补齐单测归各自票。
- **不改 e2e.yml / nightly.yml**:比例门禁与 e2e 执行流程无关,分母只读源码静态计数,不需要起服务。
- **不引入第三方 CI action**:工件下载用官方 `actions/download-artifact`。
- **不做「按目录细分比例」**(如每个 slice 8:1):0205 只定义了全局比例,子维度口径需另拍板。
- **不设后端覆盖率变化**:jacoco ≥95% 门禁(spec 0210)原样保留。

## ② 详细设计

### ⚠️ 架构/CI 结构变更(显要标注,用户已拍板 2026-12-03)

**合并两条 workflow**:删除 `.github/workflows/backend.yml` 与 `web-unit.yml`,新建 `.github/workflows/unit.yml`,三个 job:

| job | 内容 | 与旧文件对应 |
|---|---|---|
| `backend` | 原 backend.yml 全部步骤(java 25 + `gradle check` + jacoco 工件),**新增上传 test XML 工件** | backend.yml build |
| `web` | 原 web-unit.yml 全部步骤(`npm ci` + `npm test` + 覆盖率工件) | web-unit.yml unit |
| `ratio` | `needs: [backend, web]`,下载两份工件,跑脚本 | 新增 |

理由(用户已选):两条旧 workflow 的 paths 过滤使「跨 workflow 取另一侧工件」在 web-only / backend-only PR 上必然缺件;合并成一条、同 run 传工件是唯一无竞态且不重复跑测的接法。

**影响须知**:
- PR 检查名由 `backend` / `web-unit` 变为 `unit / backend`、`unit / web`、`unit / ratio`;若 GitHub 分支保护/ruleset 里写了旧检查名,需同步改(仓库内无该配置,由用户在仓库设置侧确认)。
- 触发范围扩大:改 `web/**` 现在也会跑后端 `gradle check`(job 并行,PR 总时长 ≈ max(后端, 前端) + ratio;后端 3 分钟量级)。
- `e2e.yml`、`nightly.yml` 保持不动。

### 计数口径(代码级)

**分子-后端**:递归扫 `<backend>/` 下路径含 `/build/test-results/test/` 的 `*.xml`,累加 `<testcase ` 元素个数(等价于 `<testsuite tests=` 之和,已实测 1173 = 1132+26+15;用元素计数免去属性顺序/多行风险)。按 `backend/<module>/...` 的首段分组打印明细。`integrationTest` 源集路径不同,天然不计入。

**分子-前端**:`web/coverage/vitest-report.json` 的 `numTotalTests`。
- 变更:`web/vitest.config.mts` 的 `test.reporters` 加 `["json", { outputFile: "coverage/vitest-report.json" }]`,与 `default` 并存(不改 `npm test` 命令,不多跑一遍测试);文件落已 gitignore 的 `coverage/`,随 `vitest-coverage` 工件上传。

**分母**:`web/e2e/*.spec.ts` 全文中匹配 `/(?<![\w.$])test\(/g` 的个数(`test.skip(` / `test.only(` / `test.describe(` 不计,`describe` 非用例)。实测 156 = `npx playwright test --list` 的 Total。
- 已知边界(代码注释 `shortcut:`):若将来用循环在 describe 内批量生成 `test()`,静态计数会少计 1 份 → 比例偏宽松(只会更易过,不会误红);需要时换 `npx playwright test --list --reporter=json`。

**判定**:分子 ≥ `ceil(min × 分母)` 为过;`min` 缺省 8。分母 0 → 视为输入错误退出 2(防除零/空仓误绿)。

### 脚本接口

`web/scripts/unit-ratio.mjs`(与 `shots.mjs` 同目录,纯 Node 内置模块,零依赖):

```
node web/scripts/unit-ratio.mjs [--backend <dir>] [--web <vitest-json>] [--e2e <dir>] [--min <n>]
```

| 参数 | 缺省 | 说明 |
|---|---|---|
| `--backend` | `<repo>/backend` | 递归找 `*/build/test-results/test/*.xml` |
| `--web` | `<repo>/web/coverage/vitest-report.json` | vitest JSON |
| `--e2e` | `<repo>/web/e2e` | `*.spec.ts` 所在目录 |
| `--min` | `8` | 阈值(浮点) |

输出(示例,按实测):

```
后端单测 XML  api=1132 cli=26 domain=15 → 1173
前端 vitest   → 129
分子           → 1302
分母 e2e test() → 156
比例 1302/156 = 8.35  ≥ 8.0  PASS
```

`web/package.json` 加 `"ratio": "node scripts/unit-ratio.mjs"`(本地一条命令;前提是已跑过 `gradle test` 与 `npm test` 产出文件)。

### 新增/改动文件

| 文件 | 动作 |
|---|---|
| `web/scripts/unit-ratio.mjs` | 新增:计数/判定/退出码 |
| `web/scripts/unit-ratio.test.mjs` | 新增:`node:test` 测纯函数(计数、分组、阈值边界 1247 红 / 1248 绿) |
| `web/vitest.config.mts` | `reporters` 加 json(输出 `coverage/vitest-report.json`) |
| `web/package.json` | `ratio` 脚本 |
| `.github/workflows/unit.yml` | **新增**(backend/web/ratio 三 job) |
| `.github/workflows/backend.yml` | **删除**(并入 unit.yml) |
| `.github/workflows/web-unit.yml` | **删除**(并入 unit.yml) |
| `docs/agent/testing.md` | §比例门禁补:口径、命令、工件名、失败语义、阈值改法 |
| `docs/testing/manual-test-cases.md` | 追加 §YPJ-339 |

### CI 接线(unit.yml)

- 触发:`push`/`pull_request`,paths `[backend/**, web/**, .github/workflows/unit.yml]`。
- `backend` job:`if: always()` 上传 `backend-test-results`,path `backend/*/build/test-results/test/*.xml`,retention 14 天;保留原 `jacoco-reports`。
- `web` job:`npm test` → `if: always()` 上传 `vitest-coverage`(`web/coverage/`,内含 `vitest-report.json`);再跑 `node --test scripts/` 跑脚本单测。
- `ratio` job(needs 两方,无 `if: always()`,依赖红则整体已红):
  1. checkout
  2. `actions/download-artifact` `backend-test-results` → `ratio/backend/`
  3. `actions/download-artifact` `vitest-coverage` → `ratio/web/`
  4. `node web/scripts/unit-ratio.mjs --backend ratio/backend --web ratio/web/vitest-report.json`
- 阈值调整处:`ratio` job 的 `--min` 参数(行内注释指向本 spec)。

### 手工测试用例(供用户 build/debug 阶段)

无 UI 变更,免状态×动作真值表/示意图。

1. 本地:`cd backend && gradle test` → `cd ../web && npm ci && npm test` → `npm run ratio` → 打印 `比例 ≈ 8.3 ≥ 8.0 PASS`,退出码 0。
2. 交叉核验分母:`cd web && npx playwright test --list | tail -1` → `Total: 156 tests in 34 files`,与脚本分母一致。
3. 阈值可配 + 红/绿边界:`npm run ratio -- --min 9` → 比例 8.35 < 9 → `FAIL`,退出码 1;`--min 8` → 退出码 0。
4. 输入缺失:`mv web/coverage/vitest-report.json /tmp/` → 跑脚本 → 明确报「找不到 vitest 报告」而不是静默 0,退出码 2。
5. CI 正向:开 PR → `unit / backend`、`unit / web`、`unit / ratio` 三 job 全绿,`backend-test-results` 与 `vitest-coverage` 工件可下载。
6. CI 失败语义:临时把 workflow `--min` 改为 `99` 推一个到 PR(或本地 `--min 99`)→ `ratio` job 红且日志打印明细;改回即绿。

## 验收标准(票面)

- [ ] 本地一条命令算出比例(`npm run ratio`)
- [ ] CI 低于 8:1 即红(`unit / ratio`)
- [ ] 阈值可配置(注释说明)
- [ ] 计数口径写入 `docs/agent/testing.md`;脚本单测覆盖阈值边界
- [ ] `gradle build` 视同不受影响;`npm run format:check` 绿

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **实跑数字**:后端 XML api=1132 / cli=26 / domain=15 → 1173;前端 vitest 129;分子 1302;分母 156 → **8.35**(门槛 1248,余量 54)。
- **脚本**:`web/scripts/unit-ratio.mjs`(导出 `countBackend`/`countVitest`/`countE2e`/`evaluate`,CLI 主入口有 main 守卫);`npm run ratio` 一条命令;退出码 0/1/2 本地实测(1247 红、1248 绿、缺报告报错)。自测 `web/scripts/unit-ratio.test.mjs` 5 例绿。
- **CI**:`unit.yml` 三 job 实跑 —— run `46934279333` 全绿(ratio 日志 `比例 1302/156 = 8.35 ≥ 8.0 PASS`);红语义实锤 run `46934481841`(`--min 99` → `FAIL(需 ≥15444)`,ratio job exit 1),revert 后 run `46934653553` 全绿。
- **工件布局实证**:`backend-test-results` 的 LCA 为 `backend/`,下载后布局 = `<module>/build/test-results/test/*.xml`(与脚本递归口径一致);`vitest-coverage` 根为 `web/coverage/` → `ratio/web/vitest-report.json`。
- **与 spec 的差异**:CI 自测步骤用显式文件 `node --test scripts/unit-ratio.test.mjs` 而非目录参数(Node 26 下 `--test <dir>` 报 MODULE_NOT_FOUND,显式路径跨版本更稳)。
- **未覆盖**:GitHub 仓库设置侧若存在 required checks(`backend` / `web-unit`),需人改为 `unit / backend`、`unit / web`、`unit / ratio`;仓库内无该配置。
- 文档同步:`docs/agent/testing.md` §测试策略 比例门禁(命令/阈值/工件/失败语义)、手测档 §YPJ-339(M-339-1..7 全绿)。