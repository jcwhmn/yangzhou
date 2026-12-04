# 0236 — YPJ-346 包管理器迁移:npm → pnpm

> 来源:YPJ-346 票面(2026-12-03 YPJ-339 验收复盘,用户偏好 pnpm)+ 票评论拍板(2026-12-05)。预估 0.5 天。

## 一、需求(范围)

锁文件真相源从 npm(`package-lock.json`)切到 pnpm(`pnpm-lock.yaml`),CI 与活跃文档同步。**三件拍板项随本票 PR 走**(票评论 2026-12-05):

1. **playwright 钉死 1.65.0**(package.json 去 caret)。「维持现状」= 本机现役配对 **@playwright/test 1.65.0 ↔ chromium 1254**(`%LOCALAPPDATA%\ms-playwright\`,浏览器缓存在盘、配对实锤见台账 A80);**初稿误钉 1.63.0(CI/package-lock 口径)已更正**——那会制造新漂移并触发浏览器下载,正是 A80 要防的事。升 playwright = 包+浏览器同批的独立决策票。
2. **unit.yml / e2e.yml push 触发收窄 `branches: [main]`**(消同 commit 双跑,8→4 check;diff 取自 `.scratch/ci-dedupe.patch`)。
3. **unit web job 加 `node --test scripts/manual-cases.test.mjs`**(YPJ-364 产物)。实勘:文件在**根** `scripts/`(非 web/scripts),纯 node:test 零依赖——须用独立 step 把 working-directory 显式回根(job 级 defaults 是 `web/`)。

**范围清单**:

- 提交 `web/pnpm-lock.yaml` + `web/pnpm-workspace.yaml`;删除 `web/package-lock.json`;`.gitignore` 去 4 行 pnpm 忽略项(15/16、21/22 两对)。
  - **实勘修正**:`web/pnpm-workspace.yaml` 现存内容是 pnpm **设置文件**(`allowBuilds: sharp: false`;sharp 在依赖树 92 处),无 `packages:` 键,不是 workspace 定义。pnpm v10+ 的构建脚本决策必须住这个文件名,随锁入库才有可复现安装。与票面非目标「不引入 pnpm workspaces」不冲突。
- CI:`unit.yml` / `e2e.yml` 换 `pnpm/action-setup` + `setup-node` `cache: pnpm` + `pnpm ci`;e2e 内 `npx` → `pnpm exec`。
- `web/package.json`:钉 `@playwright/test` 1.65.0(见上更正);加 `"packageManager": "pnpm@12.14.0"`(action-setup 自动读取,CI=本地同版本)。
- 活跃文档 npm → pnpm:`docs/agent/testing.md`(15/18/25 三行)、`docs/agent/development.md`(23/32 两行)、`docs/deploy/docker-compose.md`(62 行)、`AGENTS.md`(64 行)、`README.md`(45 行)、`web/README.md`(9/10 两行)。
  - **实勘修正**:票面提到的 `docs/testing/manual-test-cases.md` 不存在;实际清单如上。

**非目标**(沿票面):不引入 pnpm workspaces;不改脚本内容(`unit-ratio.mjs` 等与包管理器无关);历史 spec / 手测记录(`docs/testing/manual-cases/` 存量)不改;`nightly.yml`/`date-tag.yml`/`release-yz.yml` 实勘无 npm 用法,不动;ratio 门禁数值不动。

## 二、详细设计

| 文件 | 改法 |
|---|---|
| `web/package.json` | `"@playwright/test": "^1.63.0"` → `"1.65.0"`(本机现役配对,更正记录见下);加 `"packageManager": "pnpm@12.14.0"` |
| `web/pnpm-lock.yaml` | 钉版后 `pnpm install` 重新生成(specifier 应=1.63.0),入库 |
| `web/pnpm-workspace.yaml` | 原样入库(设置文件,见上) |
| `web/package-lock.json` | 删除 |
| `.gitignore` | 删 4 行 `web/pnpm-*.yaml` 忽略 |
| `.github/workflows/unit.yml` | push 加 `branches: [main]`;web job:`pnpm/action-setup@v4`(读 packageManager)→ `setup-node`(`cache: pnpm`,`cache-dependency-path: web/pnpm-lock.yaml`)→ `pnpm ci` → `pnpm test`;保留 `node --test scripts/unit-ratio.test.mjs`(web/ 下);新增根级 step `node --test scripts/manual-cases.test.mjs`(`working-directory: .`) |
| `.github/workflows/e2e.yml` | push 加 `branches: [main]`;action-setup + setup-node(cache: pnpm)→ `pnpm ci` → `pnpm exec prettier --check` → `pnpm exec playwright install --with-deps chromium`(重试环保留)→ `pnpm exec playwright test` |
| `docs/agent/testing.md` | 三行 npm→pnpm、`npx` → `pnpm exec` |
| `docs/agent/development.md` | 两行 `npm run format` → `pnpm run format` |
| `docs/deploy/docker-compose.md` | `npm run db:reset` → `pnpm run db:reset` |
| `AGENTS.md` | `web npm run format` → `pnpm run format` |
| `README.md` / `web/README.md` | `npm install`/`npm run dev` → `pnpm install`/`pnpm run dev` |

**否决的备选**:

- action-setup 传 `version:` 参数 vs `packageManager` 字段:字段=单一真相源,version 参数两处漂移。取字段。
- 双锁并行(npm+pnpm 保留):真相源必须唯一,本次 1.63/1.65 漂移即双轨实证。删 npm 锁。
- pnpm workspaces(根统管 backend/web):票面非目标,backend 是 Gradle 无 Node 包,收益为零。
- 锁文件继续不入库:安装不可复现,违背迁移初衷。

**风险与回归面**:pnpm 严格 node_modules(符号链接布局)可能暴露 phantom 依赖(源码 import 未声明包)。三重探针兜底:`tsc --noEmit` + `next build` + e2e @smoke;本地 node_modules 已 pnpm 化且 e2e 惯跑正常,风险低。

## 三、手工测试用例

落档 `docs/testing/manual-cases/2026-12-04-YPJ-346.md`:

- M-346-1 `pnpm ci`(清装+frozen lockfile)→ `pnpm test` 全绿(阈值门禁过)
- M-346-2 `pnpm exec tsc --noEmit` 0 错;`pnpm run build`(next build)绿
- M-346-3 `pnpm run ratio` PASS(≥8:1,分子分母与本票前一致)
- M-346-4 e2e @smoke 走通(test 环境 8082,标准跑法见 testing.md)
- M-346-5 CI:unit 三 job 绿(含新 manual-cases step)、e2e 绿;PR check 总数 4(去重生效)
- M-346-6 活跃文档 npm 残留扫描零命中(排除 spec/历史手测记录)

## 更正记录(2026-12-04,用户拍板)

初稿把「维持现状」读成 CI/package-lock 口径(1.63.0)并据此开工,钉版后 e2e 报缺 chromium 1243,agent 误起 `playwright install`(用户叫停)。实锤:本机可用配对 = 1.65.0 ↔ chromium 1254,「现状」指它。已改钉 1.65.0(零下载恢复,smoke 29 passed)。由此立红线:**本机禁跑 `playwright install`**,e2e 报浏览器缺失 = 包被搬动,退包不装浏览器(AGENTS.md 环境红线 + 台账 A84)。教训:「现状」一词必须指明口径(本机/CI),标了「请复核」的歧义断言应在动包前等复核。

## As-built(2026-12-04,PR #339 squash `ebf3e17d`)

- 实施与 ② 文件清单一致;例外:playwright 钉 **1.65.0**(更正记录);CI 修正两处——action-setup 显式 `package_json_file: web/package.json`(uses 步不继承 job working-directory,A85)、`pnpm-lock.yaml` 入 `web/.prettierignore`。
- **偏差未决(交用户拍板,待 handoff)**:①依赖集经 `pnpm install` 全量重解析(应为 `pnpm import` 冻结)——next 15.5.23→15.5.29、react 19.2.8→19.3.1、x-charts 9.15.0→9.18.1;冻结与否待拍板。②e2e 揭示**既有**黑名单同秒竞窗(JwtAuthFilter 截秒严格大于,spec 0177 语义;A70 第 3 次根因闭环)——方案 A fail-closed `>=` vs 方案 B 测试对齐文档语义,待拍板。
- 手工用例 M-346-1..6 全勾(1:pnpm ci+771 例绿;2:tsc/build 绿;3:ratio 12.51;4:smoke 29 零下载;5:CI 四 check 绿;6:残留扫描零命中)。N5 tooltip flake 入桶 A86(1/3)。

## Out of Scope

- 不动 vitest 配置/覆盖率阈值(365 才动;动前另读 frontend-testing skill 门禁节)
- 不动 `unit-ratio.mjs` 与 ratio 阈值 8
- 不动 playwright 镜像迁移(YPJ-169 独立票)
- 历史手测记录/spec 里的 npm 字样不改
