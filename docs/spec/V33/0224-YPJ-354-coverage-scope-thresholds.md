# spec 0224 — YPJ-354 前端覆盖率口径扩展:全源码 include + 分层阈值候选

> 票:YPJ-354(父 YPJ-318;后端口径 spec 0210 模式平移到前端)。性质:测试基建(口径),不动生产代码。

## 需求

### 现状问题

`web/vitest.config.mts` 的 `coverage.include` 是**白名单**(0212–0223 按切片逐票手加,现 63 项)→ 报出的「行 96.54%」只对这 63 个文件成立。全源码实测(本票勘察,口径见下):**行 44.51% / 分支 41.05%**——旧数字掩盖了 79 个组件与 32 个页面几乎零覆盖的真实缺口。

### 范围(票面)

1. `coverage.include` 扩为 `lib/**`、`components/**`、`app/**`(排除 `types.ts`、`texts.ts`、测试/配置)。
2. 分层阈值:**本票不落地**——CI `unit` workflow 的 `web` job 只报告不红;阈值定数(用户拍板)后单独开票进门禁(避免先红后补)。
3. `docs/agent/testing.md` 前端节补口径。

### 非目标(票面)

- 不动生产代码(高价值纯逻辑需先抽出的,在票内注明并只做最小抽取)。
- 不测 MUI 渲染结果/样式/快照。
- 不在 `vitest.config.mts` 写 `thresholds`(门禁 = 拍板后的单独票)。

## 勘察实锤(基线,2026-12-04,本地全量 `npm test`,764 例绿)

include 改 glob 后全量跑一次(未提交的勘察,数字与提交后一致,As-built 复测确认):

| 层 | 文件数 | 行 | 分支 | 函数 |
|---|---|---|---|---|
| **全源码**(lib+components+app,排 types/texts) | **140** | **44.51%** | **41.05%** | 42.17% |
| A `lib/**` 纯逻辑(store/api/工具) | 12 | 100% | 97.55%(唯 `sprints.ts` 92.3) | 100% |
| B app 纯逻辑(hooks/`shared.ts`/`filter.ts`/`utils/`/`statusTint.ts`) | 17 | 99.22% | 96.84% | 96.46% |
| C1 组件(`components/**` + `app/**/components/**`) | 79 | 58.46% | 50.72% | 57.60% |
| C2 页面/路由(`page.tsx`/`layout.tsx`/`route.ts` 等) | 32 | 1.14% | 0.54% | 1.33% |

- 报告文件数 140 = 145 源文件 − 5(types.ts×4 + texts.ts×1);`*.test.*` 零泄漏(vitest 默认排除与自定义 exclude 叠加生效,实测验证)。
- C1 最低一批(行 0%):`BoardCard`/`BoardColumn`/`BoardHeader`/`EstimateFillDialog`/`FilterChips`/`LaunchDialog`/`PullDialog`/`AddMembersDialog`/`ChartBy` 等——真实缺口,不是口径错误。

## 详细设计

### 改动 1:`web/vitest.config.mts` — include 白名单 → 目录 glob

- `include`:4 行 glob(`lib/**/*.ts`、`components/**/*.tsx`、`app/**/*.ts`、`app/**/*.tsx`)替换 63 项白名单;后续票不再补 include。
- `exclude`:`["**/types.ts", "**/texts.ts"]`(票面排除项;纯类型声明无运行时、外置文案非逻辑)。测试文件/配置走 vitest 默认排除(实测零泄漏);`vitest.config.mts`、`test-setup.ts`、`e2e/`、`scripts/` 均不在三目录 glob 内。
- 方括号动态路由目录(`app/p/[key]/…`)在 glob 下按普通路径段匹配,无需 0212 的 `[[]key[]]` 字面写法(那是「模式含括号」才需要的转义;模式 `app/**` 无括号)。
- 不设 `thresholds`;`reporter`(text-summary + json-summary)与 test reporters(json → vitest-report.json 供 ratio)一律不动。

### 改动 2:`docs/agent/testing.md` 前端节补口径

在前端单测小节补一句:覆盖计量 = 全源码三目录(排 types/texts);阈值分阶段——先全量报告出基线(spec 0224 As-built),用户拍板分层方案后单独开票进门禁;补 include 白名单的做法废止。

### 分层阈值候选方案(交用户拍板;拍板后单独开票落地)

基线数字见上表。机制:vitest `coverage.thresholds` 支持 per-glob 档(如 `'lib/**': { lines: 95, branches: 90 }`)。

- **甲(两档,推荐)**:A+B 门禁(行 ≥95 / 分支 ≥90——当前 99+/96+,立即可开不红);C1+C2 只报告。组件覆盖随后续批次票铺开,铺到可定数时再给 C1 加档。
- **乙(三档)**:A+B 同甲;C1 组件聚合起步 行 ≥45(基线 58.46,余 13pt 缓冲给新增未测组件稀释);C2 只报告。新组件入库即有稀释压力,逼「新组件带测试」纪律。
- **丙(数字后置)**:本票只报告,不承诺门禁票;等组件批次铺完(预计 0225+ 数张)再议。最保守,纯逻辑门禁也悬空。

推荐甲:纯逻辑层今天就能挂门禁且不红;组件/页面层诚实报告,不逼造用例。

### 否决的备选

1. **继续白名单逐文件 include**——否决:每票必补,维护线性涨;且口径假象(96% 只对 1/4 源码成立)正是本票要消灭的。
2. **`**/*.ts(x)` 全仓 glob**——否决:`e2e/`、`scripts/`、根配置也进计量,口径脏;三目录 glob 已精确命中票面范围。
3. **全局单档低阈值(如行 ≥40)**——否决:页面层(1.14%)被拽进门禁;页面正确性归 e2e(票面非目标:不测 MUI 渲染),门禁只会逼造假用例或永远红。
4. **把未测文件 exclude 掉把数字做高**——否决:缺口的可见性正是本票目的,口径要诚实。

## 手工测试用例(供用户 build/debug 阶段执行)

1. `cd web && npm test` → 764 例全绿;末尾 Coverage summary 为全源码口径(行 ≈44.5%,不再是 96%)。
2. `web/coverage/coverage-summary.json` → 共 140 个文件键,无任何 `*.test.*` 键。
3. `cd web && npm run format:check` → 绿;`npx tsc --noEmit` → 0 错误。
4. CI `unit` workflow:web job 绿,artifact `vitest-coverage` 可下载(内含全源码 coverage-summary.json);ratio job 绿(12.42 不变,分母分子口径未动)。

## 验收标准(票面)

- [ ] 全源码覆盖率基线数落 spec As-built(行/分支)
- [ ] `npm test` 绿;报告可下载;阈值方案给用户拍板后再进门禁(本票不进门禁)
- [ ] 文档 `docs/agent/testing.md` 前端节补口径

## As-built(2026-12-04,agent 侧验证完成,待用户环境复验)

- **配置**:`coverage.include` = 4 行目录 glob(`lib/**/*.ts`、`components/**/*.tsx`、`app/**/*.ts`、`app/**/*.tsx`)+ `exclude` = `["**/types.ts", "**/texts.ts"]`;63 项白名单及其按票注释删除(历史归 git)。`reporter`/test `reporters`/CI 均未动。net −74 行。
- **基线复测(提交态)**:全源码 **140 文件**(145 源文件 − types.ts×4 − texts.ts×1),`*.test.*` 零泄漏;语句 44.87 · 行 **44.51%** · 分支 **41.05%** · 函数 42.17%;分层:lib 行 100/分支 97.55 · hooks/utils 行 99.22/分支 96.84 · 组件 79 文件行 58.46/分支 50.72 · 页面 32 文件行 1.14/分支 0.54。与勘察数字逐位一致。
- **验证**:`npm test` 764 例全绿(31s)· `npx tsc --noEmit` 0 错误 · `npm run format:check` 绿 · ratio 口径未动(vitest-report.json 分子不变)。
- **文档**:`docs/agent/testing.md` 前端节补口径(计量范围/白名单废止/分阶段门禁)。
- **待拍板**:分层阈值候选甲/乙/丙(见上文「分层阈值候选方案」);拍板后单独开票进门禁。本票 CI 仍只报告不红。
- **范围外保留**(handoff 已记):`vitest-report.json` 单跑被覆盖致本地 ratio 假红的 reporter 语义(待拍板 #7),本票不动。
- **需求面变化**:无(纯测试基建:配置 + 文档 + spec)。
