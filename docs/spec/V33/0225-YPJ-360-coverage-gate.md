# spec 0225 — YPJ-360 前端覆盖率门禁:纯逻辑层阈值落地(方案甲)

> 票:YPJ-360(用户 2026-12-04 拍板取 spec 0224 候选甲;建票 1h)。性质:测试基建(配置),不动生产代码。

## 需求

spec 0224 把覆盖口径扩为全源码并给出三候选;用户拍板**方案甲**:纯逻辑层(lib + app hooks/utils/shared/filter/statusTint)进门禁,**组件与页面只报告**。机制 = vitest per-glob `coverage.thresholds`(vitest 5 原生),CI `unit` workflow 的 web job 命令不变(`npm test`)——阈值超限即红,即「先绿后门」:当前基线全达标,门禁落地当日 CI 不红。

### 范围

- `web/vitest.config.mts`:`coverage.thresholds` 按层分组落地(见设计)。
- `docs/agent/testing.md`:前端覆盖口径节「分阶段待拍板」改为「门禁已落地(甲)」。
- `.github/workflows/unit.yml`:web job 的「不设阈值」注释同步为门禁口径(命令不动)。
- 随票携带:CI 事故台账条目(`docs/planning/问题处理记录.md`,2026-12-04 未提交件)。

### 非目标

- 不给组件/页面设阈值(等组件批次铺开再议,届时另票)。
- 不动 include/exclude 口径(spec 0224 定稿)。
- 不动 reporter/CI 结构(ratio、工件上传均不变)。

## 详细设计

### `web/vitest.config.mts` — `coverage.thresholds`

```ts
thresholds: {
  // 方案甲(spec 0225):纯逻辑层门禁;组件/页面只报告
  "lib/**": { lines: 95, branches: 90 },
  "app/**/hooks/**": { lines: 95, branches: 90 },
  "app/**/utils/**": { lines: 95, branches: 90 },
  "**/shared.ts": { lines: 95, branches: 90 },
  "**/filter.ts": { lines: 95, branches: 90 },
  "**/statusTint.ts": { lines: 95, branches: 90 },
},
```

- 六组 glob 互不重叠、恰覆盖 B 层 17 文件 + lib 12 文件(`texts.ts` 已 exclude,不入报告不拖累);组内聚合判定(vitest 默认,非 perFile)。
- 阈值取 ≥95 行 / ≥90 分支:基线 lib 100/97.55、B 层 99.22/96.84,达标且留新代码分支余量;后续新文件把组内聚合拉下线即红 = 门禁目的。
- **否决**:全局单档(`thresholds: { lines: 95 }`)——把组件/页面拽进门禁,违背甲;`perFile: true`——逐文件 90 分支会把今天的 `sprints.ts`(分支 92.3)等合理缺口立即打红,超出演示目的;手写脚本比对 json-summary——重复造轮子,vitest 原生带退出码与失败明细。

### `unit.yml` / `testing.md` — 口径同步

- unit.yml web job 注释:`(不设阈值)` → `(纯逻辑层阈值门禁,spec 0225)`;`run: npm test` 不动。
- testing.md 前端覆盖口径句尾改:「门禁已落地(YPJ-360,spec 0225,方案甲):lib/** 与 app 纯逻辑行 ≥95 / 分支 ≥90;组件与页面只报告。」

### 反向探针(验收「门禁生效」的实锤手段)

临时把 `lib/**` 的 branches 调到 99(> 基线 97.55)→ `npm test` 预期**红**(非零退出,失败明细点名该组)→ 还原 90 → 复跑绿。探针不提交,只取证记 As-built。

## 手工测试用例(供用户 build/debug 阶段执行)

1. `cd web && npm test` → 764 例绿,退出码 0(六组阈值达标)。
2. `cd web && npm run format:check` 绿;`npx tsc --noEmit` 0 错误。
3. CI `unit` web job 绿(= 门禁在 CI 生效且当前达标)。

## 验收标准(票面)

- [ ] `npm test` 绿(阈值达标);反向探针实锤门禁生效(临时调高→红→还原)
- [ ] CI unit web job 绿
- [ ] 文档同步(testing.md + unit.yml 注释)

## As-built(2026-12-04,agent 侧验证完成,待用户环境复验)

- **配置**:`coverage.thresholds` 六组 glob(`lib/**` + `app/**/hooks/**` + `app/**/utils/**` + `**/shared.ts` + `**/filter.ts` + `**/statusTint.ts`),均行 ≥95 / 分支 ≥90,组内聚合判定;include/exclude/reporter/CI 命令均未动。`unit.yml` web job 注释同步;`testing.md` 口径句改为「门禁已落地(甲)」;CI 事故台账条目(2026-12-04)随票入库。
- **反向探针(门禁生效实锤)**:`lib/**` branches 临时调 99 → `npm test` **exit=1**,失败明细 `Coverage for branches (97.54%) does not meet "lib/**" threshold (99%)`(组内聚合、点名 glob,与设计一致);还原 90 → exit=0。
- **验证**:`npm test` exit=0(764 例全绿,阈值达标)· `npx tsc --noEmit` 0 错误 · `npm run format:check` 绿。
- **CI**:web job 命令未变,阈值随 `npm test` 生效;当前六组全达标,落地当日 CI 不红(先绿后门)。
- **需求面变化**:无(纯配置 + 文档)。
