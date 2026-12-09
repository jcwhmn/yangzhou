# spec 0272 — YPJ-401 hydration 首击落空整桶 root-cause:页面级 client-ready 硬信号

> 来源:台账 A96 / A97 / A100 / A101 / A105(同一桶,第 5 次复发)→ 按 A97 条款强制 root-cause。
> 台账单一真相源:`docs/planning/问题处理记录.md`(收口时回填 A96/A97/A100/A101/A105)。
> 票面 §方向要求「先在 spec 里拍板一条」——本 spec 选 **方向 1(产品侧 client-ready 硬信号)**,
> 方向 2 列为非目标(理由见 ① 非目标)。**待用户过目后才编码。**

## 影响面清单(五列)

| 面 | 答案 |
|---|---|
| 入口 | 产品侧唯一入口 = 根壳 `web/app/layout.tsx` → `Providers`(所有页面共用)。e2e 侧入口 = `page.goto` / `page.reload`(全仓 `203 + 20` 处调用点,经 helper 一次性覆盖)。无用户可点入口(一个 DOM 属性,不是功能)。 |
| 数据面 | **无**表/列/迁移/存量数据;`data-hydrated` 只活在前端 DOM。 |
| 视图 | 无视觉变化:属性挂在 `<html>`,不进任何 CSS 选择器、不参与布局/样式/文案。 |
| 可观测面 | 不写活动日志/组时间线/通知(纯测试就绪信号,不是业务事件)。台账回填 A96/A97/A100/A101/A105 五条。 |
| 反向操作 | 水合失败或前端 JS 报错 → 属性**永不出现** → e2e 明确超时并点名 `html[data-hydrated]`(不再随机落空);HMR/fast-refresh 重挂会重设;回滚 = 删一行 effect + 删 helper,e2e 回到旧口径。 |

## ① 需求

### 范围

1. 产品侧:根壳水合完成后在 `<html>` 置 `data-hydrated="1"` 硬信号(一次,全站生效)。
2. e2e 侧:统一 helper —— 导航(`goto`/`reload`)返回后等该信号出现,超时 15s 并点名。
3. 接线:"导航即等水合"对全部 spec 生效(33 个走 `support/fixtures` 的 spec 由 fixture 覆盖;4 个不用 fixture 的 spec 各加一行 `test.beforeEach`)。
4. 基线断言:在既有 spec 里加一条「`goto("/")` 后 `<html data-hydrated="1">` 存在」,防止信号在产品侧被删掉后 e2e 静默退化(不新增 spec 文件,不涨 ratio 分母)。
5. 台账收口:A96/A97/A100/A101/A105 标注「已 root-cause」或「已明确排除」。

### 非目标(写清为什么)

- **不做方向 2(页面级加载失败可重试横幅)**:A102 之后没有「加载失败」类红的新证据(A105 的 404 是「删号后自己的请求」,后端正确);无证据先做产品交互改动属于投机。
- **不删既有逐页补点**(`helpers.openSelect` 双点、`selectOption` 8 次重试、`item-type.spec openPanel` 补点):本轮只增不减,连跑 3 次全绿后再另议清理(删补点是独立风险面)。
- 不改 `playwright.config.ts` 的 workers/retries/timeout(验收口径是「8 workers 连跑 3 次全绿」,不是调参掩盖)。
- 不动 dashboard/projects/overview 的既有红模式(已由 YPJ-402/A102 治理;A105 的 dashboard 红分两类:自竞争类=产品正确行为,零请求类=本票假设范围)。
- 不引入 `next/dynamic` 关闭 SSR、不改 MUI cache 策略。

## ② 详细设计(代码级)

### 2.1 产品侧 `web/components/Providers.tsx`

`Providers` 是根壳里唯一的客户端边界,被动 effect 在整棵树 hydration commit 后 flush——即「事件处理器已挂上」的硬信号:

```tsx
import { useEffect } from "react";
// ...
export function Providers({ children }: { children: React.ReactNode }) {
  // spec 0272:全站 client-ready 硬信号——e2e 导航后等它,别再逐页补点
  useEffect(() => {
    document.documentElement.dataset.hydrated = "1";
  }, []);
  return (...);
}
```

- 属性名/取值:`html[data-hydrated="1"]`。
- 首屏 SSR 输出里**没有**该属性(它只能由客户端置),所以它的出现严格等价于「客户端接管过」。
- 空转代价:一个 effect,零重渲染(effect 内不 setState)。

### 2.2 e2e helper `web/e2e/support/helpers.ts`

```ts
/** spec 0272:根壳水合完成硬信号(产品侧 Providers 置);导航后首击前统一等它 */
export const HYDRATED = 'html[data-hydrated="1"]';

export async function waitHydrated(page: Page): Promise<void> {
  await page.locator(HYDRATED).waitFor({ state: "attached", timeout: 15_000 });
}

/** 把「导航返回即等水合」装到 page 的 goto/reload 上——新 DOM 进入测试视野只有这两扇门 */
export function patchNavWait(page: Page): void {
  const goto = page.goto.bind(page);
  page.goto = async (url, options) => {
    const res = await goto(url, options);
    if (res) await waitHydrated(page); // 下载/非 HTTP 导航返回 null,不等(无 DOM)
    return res;
  };
  const reload = page.reload.bind(page);
  page.reload = async (options) => {
    const res = await reload(options);
    if (res) await waitHydrated(page);
    return res;
  };
}
```

- 超时 15s:页面 `expect` 默认 10s、用例 timeout 30s;水合超过 15s 即真故障,应当红。
- 只包 `goto`/`reload`:SPA 内跳转不重建 React 根(marker 常驻且本就已挂处理器),不需要门。

### 2.3 接线

| 文件 | 改动 |
|---|---|
| `web/e2e/support/fixtures.ts` | 覆盖内置 `page` fixture:`patchNavWait(page)` 后再 `use(page)`(33 个 spec 零改动享收益) |
| `web/e2e/auth.spec.ts` | ① `test.beforeEach(({ page }) => patchNavWait(page))`;② 自己 `browser.newContext()` 造的两页(N6 `pa`/`pb`)在 `newPage()` 后各补一行 `patchNavWait(...)`(fixture 覆盖不到) |
| `web/e2e/connectivity.spec.ts`、`invite-register.spec.ts`、`item-prev-next.spec.ts` | 各加一行 `test.beforeEach(({ page }) => patchNavWait(page))` |
| `web/e2e/dashboard.spec.ts`(既有 smoke 用例内) | 加一条 `await expect(page.locator(HYDRATED)).toHaveCount(1)` —— 信号存在性基线 |

### 2.4 真值表(状态 × 动作 → 行为)

| 场景 | 动作 | 期望 |
|---|---|---|
| 冷导航(新页面) | `goto` / `reload` | 返回前等 `html[data-hydrated="1"]`,随后首击必中 |
| 冷导航 + 水合慢(<15s) | 同上 | 等待吸收,用例绿(不出现「点了没开」) |
| 水合失败 / 前端 JS 抛错 | 同上 | 15s 超时红,报错点名 `html[data-hydrated="1"]`(明确症状,不是「某按钮没反应」) |
| SPA 内跳转(侧栏/面包屑点击) | 任意点击 | 不额外等待(marker 常驻);仍靠既有 locator `expect` 超时 |
| 登录页 `/login`、403 页、404 页、error 页 | `goto` | 同样等 marker(Providers 在根壳,任何路由都覆盖) |
| `uiLoginAs` / `injectToken` 后的导航 | helper 内 `goto` | 自动等 marker(同一 page 对象被包装) |
| 额外 context 里的新页(auth N6) | `newPage()` → `goto` | 只有显式 `patchNavWait(page)` 后等;未包装的页保持旧口径(**已知缺口,见风险 R3**) |
| `connectivity.spec`(后端不可达) | `goto` | Providers 是静态客户端组件,不依赖后端 → marker 仍出现 |

### 2.5 反证探针(诊断七规 4「每个结论先设计反证探针」)

假设 H =「A96/A97/A101/A105 的落空,是 SSR 已渲染但 hydration 未接管的窗口内首击」。

- **证实**:marker 等待上线后,8 workers 全量 **连跑 3 次全绿**(票面验收口径)。
- **证伪(写明什么证据能推翻)**:
  1. 任一轮出现红,且 trace 时间线显示「点击发生在 marker 出现**之后**」→ H 被推翻,本票方向 1 不能收口;此时**停**、按新证据重开分析(spec 追加节,不擅自改产品码第二次)。
  2. 任一轮出现红,且故障页 `html` 上**有** marker,但目标元素 handler 未生效 → 说明是选择性 hydration/Suspense 边界延迟,记为本票遗留(R2),同样停下再议。
- 取证要求:红例必须留 trace(`replay`),并把「marker 出现时刻」与「首击时刻」写进台账 A106(新增行,不改历史行结论)。

### 2.6 否决的备选

| 备选 | 否决理由 |
|---|---|
| 继续逐页补点(PR #370 模式) | 4 次复发已证明不解桶;新增用例还要各自补点,成本随用例数线性涨 |
| `expect.poll` / 点击重试 | 掩盖症状(trace 里看不出真因),且与「断言目标晚出现」类红混为一谈 |
| 等 `networkidle` | Next.js 有长连接/轮询(通知、连接横幅),`networkidle` 本仓易假死 |
| 在 `<body>` 上加 `pointer-events: none` 直到水合 | 影响真实用户体验(整页不可交互闪烁),产品码代价过大 |
| 只等 `domcontentloaded`/`load` | 与现状等价(hydration 本就晚于 load),等于没改 |

## ③ 手工测试用例(供用户 build/debug 阶段执行)

落档 `docs/testing/manual-cases/2026-12-10-YPJ-401.md`;env:test profile(8082)+ e2e 前端。

1. `curl -s http://127.0.0.1:3000/ | grep -c 'data-hydrated'` → **0**(SSR 输出里不能有该属性)。
2. 浏览器打开 3000 项目页 → 控制台 `document.documentElement.dataset.hydrated` → `"1"`。
3. 全量 e2e 8 workers 连跑 3 次(每次独立 run)→ 3 次全绿,无 retry 掩盖(本地 retries=0)。
4. 故意打断水合探针(临时把 `Providers` 的 effect 注释掉,本地手工跑单条用例)→ 用例应 15s 超时并点名 `html[data-hydrated="1"]`;探针不提交。
5. CI e2e job(2 workers + retries 1)SUCCESS。

## 风险与遗留(交用户知悉)

- **R1 选择性 hydration**:React 19 对 Suspense/streamed 边界可能分支水合,晚于 `Providers` 的 effect。若某页仍偶发,按其边界自身的 DOM 断言定位(仍算未收口)。
- **R2 属性对外可见**:`data-hydrated` 出现在生产页面 DOM(无敏感信息);若用户不接受,可改 `data-client-ready` 或仅在 e2e 构建注入——需拍板。
- **R3 未包装的页**:测试内自建 page 若忘了 `patchNavWait`,回到旧 flake 口径(本票只修 auth.spec 的两处)。
- **R4 CI 不能本地复现**:验收按「3 次全量绿」统计证据,不保证任何一次 run 内无偶发(票面原文同款口径)。
## As-built(2026-12-10)

落地与 §2 一致,无偏差:

| 文件 | 改动 |
|---|---|
| `web/components/Providers.tsx` | `useEffect` 置 `document.documentElement.dataset.hydrated = "1"`(仅新增 effect + import) |
| `web/e2e/support/helpers.ts` | `HYDRATED` 常量 + `waitHydrated` + `patchNavWait`(幂等,符号标记) + `patchContext`(含后续 `newPage`) |
| `web/e2e/support/fixtures.ts` | 覆盖内置 `page` fixture:`patchContext(page.context())` |
| `web/e2e/auth.spec.ts` | `beforeEach` 接一次;4 处 `browser.newContext()` 后补 `patchContext`(N4/N5a/N6/游客 ctx) |
| `web/e2e/{connectivity,invite-register,item-prev-next}.spec.ts` | 各一行 `beforeEach` |
| `web/e2e/dashboard.spec.ts` | `@smoke` 内加 `html[data-hydrated="1"]` 计数断言 |
| `web/components/Providers.test.tsx` | 新增 1 例:挂载前无属性、挂载后 = "1" |

验证:

- 用户实跑 **全量 e2e 全通过 + api.http 全通过**(2026-12-10;8 workers 口径见手工用例 3)。
- `npm test` 899 绿(含覆盖率门禁);`npx tsc --noEmit` 0 错;`npm run format:check` 绿;`npm run ratio` 13.98 ≥ 8。
- 后端零改动 → 未跑 gradle。

未做 / 遗留(诚实口径):

- 手工用例 4(注释 effect 的反向探针)未跑:属人工项。
- 手工用例 1(SSR HTML 无 `data-hydrated`)未由 agent 直接 curl 验,间接由 `dashboard.spec` 基线断言(prod build)背书。
- 机制层面 H 仅「未证伪」:全绿是必要证据,不是 hydration 窗口的逐例计时取证;再红按 §2.5 反证流程走。
- R3 未包装的临时 page(fixture 外、非 `patchContext`)仍按旧口径。
