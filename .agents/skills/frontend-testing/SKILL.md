---
name: frontend-testing
description: yangzhou 前端测试规矩(vitest + jsdom + Testing Library + Playwright e2e)。写/改任何前端测试(组件/hook/lib)、新增前端功能、动 web/vitest.config.mts、动覆盖率阈值或 ratio 门禁、跑 npm test / ratio / playwright 验证前必读。触发:"写测试/加测试/组件测试/hook 测试"、"测试红了/测试失败"、"覆盖率/门禁/thresholds"、"ratio"、"新增前端功能/新组件/新页面"、"vitest 配置"。
---

# Frontend Testing

前端测试同样两个世界:单测(vitest,业务逻辑与组件行为)与 e2e(Playwright,视觉与端到端)。
机制真相源:`web/vitest.config.mts`(runner/覆盖/阈值)与 `docs/agent/testing.md`(口径数字);
本文是操作规矩的真相源。AGENTS 总则在此重申:非平凡行为变更必须带测试;**新增前端功能,
测试跟上**——spec 里先列用例矩阵,实现 commit 与测试同票落地。

## 双轨

| | 单元测试 | E2E |
|---|-----------|------------------|
| 位置 | `web/` 下与源码同目录(`Xxx.test.tsx`) | `web/e2e/*.spec.ts` |
| 跑? | `npm test`(CI `unit` workflow web job) | Playwright(独立 workflow) |
| 测什么 | lib 纯逻辑、hooks 数据球、组件行为分支 | 视觉、页面级主路径、跨组件交互 |
| 不测 | MUI 渲染结果/样式/快照(票面红线) | — |

页面/路由(`page.tsx`/`layout.tsx`)归 e2e,不硬造单测(覆盖数字低是诚实口径,不是缺陷)。

## spec 先行与用例矩阵(spec 0215–0223 惯例)

- 测试票 spec 编号接续,spec commit 先于任何测试代码;spec 含**用例矩阵(动作 → 断言)**。
- 例数允许 ± 并记 As-built,**不凑数**;与实现耦合过深的用例宁可减。
- 测不到的缺口**句柄级如实记 As-built**(如「PR closed 文案与 open/merged 同构,未单列」),不造假用例凑覆盖率。

## 命令(一律在 `web/` 根跑)

```bash
npm test                        # vitest run --coverage(= CI web job 同款;含阈值门禁)
npx vitest run lib/api.test.ts  # 单文件过滤——必须在 web/ 根跑,子目录会用错配置/解析失败
npx tsc --noEmit                # 0 错误才算绿
npm run format:check            # 改完先 npx prettier --write <files>,check 才绿
npm run ratio                   # 单测:e2e ≥ 8:1(读 vitest-report.json,详见 testing.md)
```

## scaffold 惯例(spec 0222/0223 起)

- 每个测试区域一份 `testUtils.ts`(如 `i/[itemId]/components/`、`gantt/components/`),放公共 mock/包装/helper;**helper 不计覆盖**。fixture 工厂用 **`makeXxx(over: Partial<T>)`**(与后端 `aXxx()` 对称,缺省集中一处、被测字段显式传,0223 起实为现状)。
- **mock 重置放 `afterEach`**(0222 实锤):`vi.mocked(...).mockReset()`,rejected mock 才全部可测。
- **`useState(initial)` 固化 props 的组件**(如 AttrEditor)rerender 不重置状态 → 需改值的用例**首渲染就给完整初值**。
- hooks 用 `renderHook` + mock `@/lib/api`(spec 0213 模式)。

## MUI 交互坑(spec 0221–0223 脚手架结论,高频翻车点)

- **菜单/浮层打开后其余 UI 被 `aria-hidden`** → `getByRole` 找不到按钮;先点选 option 关菜单,再查目标。
- **`Dropdown`(本仓自研)**:`fireEvent.click(input)` 开。
- **MUI Autocomplete**:有 `openOnFocus` 的 `fireEvent.focus` 即可,无则需 `mouseDown`。
- **`TextField` 的 `aria-label` 不落在 input 上** → 行内值输入用 `queryAllByRole("textbox").filter(el => !el.readOnly)`。
- **Chip disabled**:`aria-disabled="true"` 可断言,但 `fireEvent.click` 仍触发 onClick(MUI Chip 不拦)——别以为 disabled 就点不动。

## 覆盖口径与门禁(spec 0224/0225,方案甲)

- `coverage.include` = 三目录 glob(`lib/**/*.ts` + `components/**/*.tsx` + `app/**` ts/tsx),exclude `types.ts`/`texts.ts`;**白名单已废止——新增组件/页面不需要也不允许补 include**。
- **阈值门禁(per-glob,组内聚合)**:`lib/**` 与 app 纯逻辑(`hooks/**`、`utils/**`、`shared.ts`、`filter.ts`、`statusTint.ts`)行 ≥95 / 分支 ≥90;组件与页面只报告不门禁。改阈值 = 改 `vitest.config.mts` §`coverage.thresholds`。
- **门禁/测试落地必须反向探针实锤**:临时把某组阈值调到超基线 → `npm test` 红(明细点名 glob)→ 还原 → 绿;探针不提交,取证记 As-built。
- 已知现状:`vitest-report.json` 单跑会被覆盖 → 本地 ratio 假红(handoff 待拍板项,改前先确认跑的是全量)。
- CI 红先取证:`npm test` 秒挂且 main 同挂 → runner 网络(见 backend-testing skill「CI 红先取证」),非代码问题。

## 比例门禁(≥8:1;spec 0214)

分子 = 后端 test XML 用例数 + 前端 vitest 用例数;分母 = `web/e2e/*.spec.ts` 的 `test()` 静态计数。`npm run ratio` 红先查分子跌(删用例/测试没跑全)再查分母涨(e2e 新增)。交叉核验分母:`npx playwright test --list`。

## 流程纪律

- 每验证绿点就地 commit(消息带票号 + 绿点说明),不攒一票一提交。
- 改测试文件后**先 `npx prettier --write <files>`** 再谈绿(`format:check` CI 会拦;`docs/` 不在 web format 范围)。
- 本仓 `Dropdown`/Autocomplete/Chip 等交互坑见上节——写用例前先扫一眼,少走弯路。
- **改前端(改样式/新增组件)声称完成前必须加跑 `node --test scripts/visual-lint.test.mjs`**(独立 node:test,`npm test` 不跑;CI web job 会跑,本地不跑必把红漏到 CI;YPJ-457/509 实验两次实锤拦截裸字号)。
