# Spec 0212 — YPJ-337 前端单测:vitest 接入 CI + lib 层首批

> 票:YPJ-337(task,1.5d,V33,S6)。来源:spec 0205(YPJ-318 测试策略);父票 YPJ-318。
> 本票是前端单测**从 0 到 1**:只建 runner + 首批 lib 用例 + CI job,不铺 hooks/组件。

## ① 需求(范围/非目标)

### 现状(2026-12-02 实测)

- `web/package.json` 无 test runner;前端单测 **0 例**;CI 只有 Playwright e2e(`.github/workflows/e2e.yml`,Node 22 + `npm ci`)。
- `web/lib/` 13 个模块,其中纯逻辑可直测:
  - `estimate.ts`(44 行):预估显示/缺省链/小时换算;
  - `dates.ts`(18 行):date-only 本地解析、展示裁剪;
  - `closeReason.ts`(21 行):关闭理由白名单 + `shouldAsk` 弹窗判定;
  - `roles.ts`(9 行):角色 wire 值唯一镜像;
  - `groupWorkflow.ts`(22 行):组动作函数字典 + 兜底;
  - `sprints.ts`(295 行):组树组装/排序、当前 epic 记忆、API 薄封装。
- 网络/状态模块不在首批:`api.ts`、`*-store.ts`、`tokens.ts`(依赖 fetch/localStorage 生命周期,归 S7/hooks 或集成)。
- `texts.ts`(738 行)为静态文案字典,不冻结文案,不单独测。

### 目标

1. vitest + jsdom + `@vitest/coverage-v8`;`web/` 下 `npm test` 可跑、产出覆盖率报告,**不设阈值**。
2. 首批单测覆盖 6 个 lib 模块(见 ② 用例矩阵),不依赖真实网络/后端。
3. 新增独立 CI job(与 e2e 并列):Node 22、`npm ci`、`npm test`、上传覆盖率工件。
4. 覆盖率报告(provider v8)可下载/本地可看。

### 非目标(逐条理由)

- **不测 hooks/components**:归 YPJ-338(S7);本票不装 `@testing-library/react`,避免引入未使用依赖,随 S7 一起装。
- **不动 Playwright**:e2e 体系保持原样(spec 0205 非目标)。
- **不设覆盖率阈值/比例门禁**:比例门禁归 YPJ-339(S8);本票只出报告。
- **不改任何生产代码**:纯测试基建;发现缺陷记台账另立票。
- **不测 `api.ts`/`*-store.ts`/`tokens.ts`**:网络与浏览器状态不属于「lib 纯逻辑首批」。
- **不追求 lib 100% 行覆盖**:`sprints.ts` 的 API 包装只测有分支/组装逻辑的部分;报告如实反映。

## ② 详细设计

### 依赖与脚本

`web/package.json` 新增 devDependencies(按、与现有 `^` 风格一致):

| 包 | 版本 | 用途 |
|---|---|---|
| `vitest` | `^5.1.2` | runner(ESM/TS 原生,零 babel 配置) |
| `@vitest/coverage-v8` | `^5.1.2` | v8 覆盖率 provider |
| `jsdom` | `^31.0.1` | `syncCurrentParent` 的 window/localStorage |

脚本:

```json
{
  "test": "vitest run --coverage",
  "test:watch": "vitest"
}
```

**否决 Jest**:需 babel/ts-jest 或 ESM 旗标,Next 15 + TS 5.9 下配置面更大;vitest 与 Vite/ESM 同栈,已是 0205 选定方案。

### 新增/改动文件

| 文件 | 动作 |
|---|---|
| `web/vitest.config.mts` | 新增:include `lib/**/*.test.ts`,environment `jsdom`,v8 coverage,报告器 `text-summary` + `json-summary`(.mts 避免 Vite 按 CommonJS 加载的告警) |
| `web/lib/estimate.test.ts` | 新增 |
| `web/lib/dates.test.ts` | 新增 |
| `web/lib/closeReason.test.ts` | 新增 |
| `web/lib/roles.test.ts` | 新增 |
| `web/lib/groupWorkflow.test.ts` | 新增 |
| `web/lib/sprints.test.ts` | 新增(均 mock `./api`) |
| `web/package.json` + `package-lock.json` | 依赖与 scripts |
| `web/.gitignore` | 加 `coverage/` |
| `.github/workflows/web-unit.yml` | 新增独立 job |
| `docs/testing/manual-test-cases.md` | 追加 YPJ-337 节 |
| `docs/agent/testing.md` | 前端节补「npm test / 覆盖率报告路径」一句 |

覆盖率 include(只含有断言的模块):`lib/estimate.ts`、`lib/dates.ts`、`lib/closeReason.ts`、`lib/roles.ts`、`lib/groupWorkflow.ts`、`lib/sprints.ts`。不设 thresholds,`npm test` 恒绿(除非测试失败)。

### 用例矩阵(代码级)

| 模块 | 用例(断言要点) |
|---|---|
| `estimate.ts` | `estimateText`:null 值/单位→`""`;day→`5天`;未知单位原样回落。`resolveDefaultEstimate`:显式 default 优先;缺省取 m 档;**无 m 档回退 5 day**;value `0` 不被 `??` 吞掉。`estimateHours`:null→null;hour/day/week=1/8/40;未知单位走 else=40(注明为兜底口径) |
| `dates.ts` | `fmtDate`:ISO 截 10 位;null/undefined→`""`。`parseLocal`:date-only 补 T00:00(本地时区 `getHours()===0`);datetime 原样。`fmtDateTime`:date-only→`00:00`;秒裁剪;补零;非法输入原样返回 |
| `closeReason.ts` | `CLOSE_REASONS` 与后端 CHECK 五值逐字一致。`shouldAsk`:源状态 require=true ∧ 目标 FINAL→true;require=false / 非 FINAL / 源状态缺失 / 空状态集→false |
| `roles.ts` | `Role` 三值 `admin/lead/member`(后端 wire 镜像,防止误改名) |
| `groupWorkflow.ts` | 字典含 start/complete/backward/switch/forward/reopen/cancel 七键;已知 fn 返回中文 label/icon;未知 label 回落 fn、icon 回落 `""` |
| `sprints.ts` | mock `api`:`listGroupTree` 组装(父→子递归、active→planned→completed 排序、未知 status 排最后、orphans、parentCandidates、leafSprints、无 L2 平面模式);`activeChainIds`(嵌套 active 返回祖先链、顶层 active 叶/非 active 返回空);`level1Type`/`level1TypeKey`(有/无 L1,无则抛 `t.sprints.noLevel1`);`listParentCandidates`(L+1 候选排序、无上层/未知类型→null);`syncCurrentParent`(active 子组回写 localStorage、无 active 读记忆、都无→null、写失败仍返回);`createSprint`(注入 L1 typeKey、`parentGroupId` 空串→null);`assignSprint`(null 需带 groupType、非 null 只传 groupId);`sprintAction`(动作 URL/默认 `{}`/广播 `sprints-changed`);`listSprints`/`listGroups`/`getSprint`/`updateGroupParent` 的 URL 与字段映射 |

### CI job

`.github/workflows/web-unit.yml`:

- 触发:`push`/`pull_request`,paths:`web/**` + 本 workflow;
- `working-directory: web`;Node 22 + `cache: npm` + `cache-dependency-path: web/package-lock.json`;
- `npm ci` → `npm test`;`if: always()` 上传 `web/coverage/`,retention 14 天;
- 格式检查不重复(既有 e2e job 已跑 Prettier);本 workflow 只负责单测与覆盖率。

### 手工测试用例(供用户 build/debug 阶段)

无 UI 变更,免状态×动作真值表/页面示意图。用户侧只需:

1. `cd web && npm ci && npm test` → 全绿,终端出覆盖率表;
2. `web/coverage/coverage-summary.json` 存在,含 6 个 lib 文件的行/分支数;
3. 改一个断言(如把 `5天` 改成 `5 天`)→ 测试红,恢复后绿(证明断言真的在跑);
4. CI:PR 触发 `web-unit` job 绿,工件可下载。

## 验收标准(票面)

- [ ] `cd web && npm test` 绿(全量用例)
- [ ] CI `web-unit` job 绿,覆盖率工件可下载
- [ ] lib 覆盖率报告可看(6 模块的行/分支数)
- [ ] 无生产代码改动;`npm run format:check` 绿
