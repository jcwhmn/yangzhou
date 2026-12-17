# Spec 0213 — YPJ-338 前端单测铺开:hooks 行为(S7)

> 票:YPJ-338(task,2d,V33,S7)。来源:spec 0205 / 父票 YPJ-318;依赖 YPJ-337(spec 0212,runner 已就绪)。
> **票面允许再拆**:本 spec 只定义 hooks 切片(S7a);components 见 §切片计划,另立子票。

## ① 需求(范围/非目标)

### 现状(2026-12-02,YPJ-337 合并后)

- `web/` 已有 vitest + jsdom + v8 覆盖率,`npm test` 60 例(仅 `lib/` 纯函数)。
- **13 个 hooks 零覆盖**(1714 行):9 个「页面数据球」(看板 / sprint 详情 / item 详情六域 / 导航),4 个甘特(view 计算与交互)。
- **29 个 components 零覆盖**(5925 行):多数是面板/对话框,自带 `api()` 调用。
- 这些 hook 的分支逻辑(错误兜底、空态、乐观更新、并发/序号守卫、localStorage 记忆)目前只有 Playwright e2e 间接保护,而 e2e 只在 CI 跑一次且依赖真后端。

### 目标(S7a 本切片)

1. 用 `@testing-library/react` 的 `renderHook` + mock `@/lib/api`(必要时 mock `next/navigation`)覆盖 **9 个页面数据 hook**的行为:
   - `useBoardData`(app/p/[key]/hooks)
   - `useSprintData`(app/p/[key]/sprint/[id]/hooks)
   - `useItemComments` / `useItemChecklist` / `useItemDependencies` / `useItemRelease` / `useItemNav` / `useItemTime` / `useSubitems`(app/p/[key]/i/[itemId]/hooks)
2. 断言「可观察行为」:状态终值、调用的 URL/method/body、错误兜底、dev 侧广播/localStorage 副作用;**不测 React 内部实现**。
3. `npm test` 与 `web-unit` CI 继续绿;覆盖率统计范围扩到上述 9 个 hook 文件。

### 非目标(逐条理由)

- **甘特 4 hook**(`useEnvelope` / `useTimelineScale` / `useGanttInteraction` / `useGanttData`,共 861 行):坐标/缩放/包络数学与滚动交互,需要大量夹具(视口宽度、scrollRef 桩、日期边界),单独切片。
- **29 个 components**:单独切片(见 §切片计划)。
- **不改生产代码**:纯测试;测试中若发现缺陷 → 记台账 + 另立票(不顺手改)。
- **不测 `api.ts` 的错误映射**:归 lib 层/集成(0205 口径);hook 测试一律 mock 到 `api()` 边界。
- **不追求 hook 行覆盖 100%**:`useEffect` 卸载清理、`typeof window === "undefined"` 分支(jsdom 恒有 window)注明不凑。

### 切片计划(需人确认,父票允许再拆)

| 切片 | 范围 | 行数 | 预估 | 状态 |
|---|---|---|---|---|
| **S7a(本 spec)** | 9 个页面数据 hook | ~1120 | 1d | 本次实现 |
| S7b | 甘特 4 hook(useEnvelope / useTimelineScale / useGanttInteraction / useGanttData) | 861 | 1d | 待确认后立票 |
| S7c | components 按「纯交互(无网络)」与「面板(有网络)」再分两批 | 5925 | 2d | 待确认后立票 |

理由:一个会话装不下 42 个文件的测试;按可独立绿的垂直切片推进,每片一 PR。

## ② 详细设计

### 依赖与配置

- 新增 devDependencies:`@testing-library/react@^16.3.3`、`@testing-library/dom@^10.4.0`(RTL v16 的 peer)。
- `web/vitest.config.mts`:`include` 扩到 `["lib/**/*.test.ts", "app/**/*.test.ts"]`;coverage `include` 追加 9 个 hook 文件。不设阈值。
- 无 setup 文件需求:jsdom 自带;`renderHook` 不要求 `@testing-library/jest-dom`(断言用 vitest `expect` + 对象比较)。

### 测试范式(统一)

```ts
vi.mock("@/lib/api", () => ({ api: vi.fn(), ApiError: class extends Error {} }));
const apiMock = vi.mocked(api);
beforeEach(() => apiMock.mockReset());          // mockResolvedValueOnce 队列不跨用例(0212 坑)
const { result } = renderHook(() => useXxx(...));
await waitFor(() => expect(result.current.xxx).toHaveLength(1));
```

- **按 URL 分发**而不是按调用顺序:`apiMock.mockImplementation((url) => ...)` 匹配 `url` 返回夹具,避免顺序耦合(尤其 `useSprintData` 的 `Promise.all`、`useBoardData` 的三连拉)。
- 异步等待用 `waitFor`,不用 `act` 手工刷。
- 定时器(`useBoardData` 30s interval):`vi.useFakeTimers()` + `advanceTimersByTimeAsync`,结束 `vi.useRealTimers()`。

### 用例矩阵

| Hook | 断言点 |
|---|---|
| `useBoardData` | 三连拉后 statuses/items/sprints/estScales/estRequired 落位;`estimateScales`/`estimateRequired` 缺失时回退 `[]`/`false`;任一请求抛错 → `error` 落文案、`loading` 停;`yz:project-changed` 事件触发重拉;30s interval 触发重拉(假定时器);`yz-token` 存在才写 last-project(有/无 token 两例) |
| `useSprintData` | 五连拉落位(sprint/items/statuses/groups/l1Key/typeName);workflow 按本组 typeKey 拉取且失败 → `wf=[]`;404 → `gone=true`(非 404 → `error`);`listParentCandidates` 成功/失败 → parentSel 值/null;慢首响不覆盖新状态(序号守卫) |
| `useItemComments` | 首拉落列表;`addComment` 空白不请求、有值 POST trim 后 body → 清输入 → 重拉;`removeComment` DELETE + 本地过滤;itemId 为空不发请求 |
| `useItemChecklist` | 首拉失败 → null;`addCheckEntry` 空白不请求、成功清输入并重拉、失败 setError;toggle/remove 走对应 method 并重拉(失败仍重拉) |
| `useItemDependencies` | 首拉落 deps/blocked、失败静默;`addDependency` 空 id 不请求、成功关弹窗并重拉、失败 setError 且弹窗保留;`removeDep` DELETE(失败吞)并重拉 |
| `useItemRelease` | 挂接读取(releaseId/null,失败落 null);releases 仅保留 `planned`(失败 → []);`setReleaseMembership` 成功更新、失败 setError 且保留旧值 |
| `useItemTime` | 首拉落 timeLog;`startTimer` POST `minutes:null` + reloadItem,失败 setError(t.time.failed);`addManual` 非正数不请求、成功清两输入 + reloadItem;`loadSuggestions` busy 翻转 + 失败 setError;`logSuggestion` POST 带 startedAt/endedAt/note 并从列表移除该 ref + reloadItem,失败保留;`stopTimer` 走 stop 端点 |
| `useItemNav` | 看板内:按状态列序 + boardOrder 排序求 prev/next/index/total;看板无此 item → backlog(API 序);都不在 → planned 组内命中;全不在 → nav=null;assignee 过滤(`yz.board.filter.<key>`)改变可见集;Ctrl+←/→ 边界 → navEdge 提示,输入框聚焦不拦截,非边界 → router.push;卸载后慢响应不写状态 |
| `useSubitems` | 首拉按 parentItemId 过滤;**timelineLocked** = 有子;`addSubitem` 空白不建、无子且父有排期 → 弹策略、有子 → 直接建;`addSubitemWithPolicy("migrate")` → 建「父·原排期」→ PATCH 日期 → 清父排期 → 清回调 → 建子 → reloadItem;`"ignore"` 只清父排期;失败 setError |

`next/navigation` 在 `useItemNav` 测试里 `vi.mock`,提供 `useRouter()` 的 `push` spy;`localStorage` 用 jsdom 原生,用例前 `clear()`。

## ③ 手工测试用例(供用户 build/debug 阶段)

无 UI 变更;用户侧:

1. `cd web && npm ci && npm test` → 全绿,终端覆盖率含 9 个 hook;
2. `web/coverage/coverage-summary.json` 中 9 个 hook 文件有行/分支数字;
3. 反向探针:改错任一断言 → 红,还原绿;
4. `npm run format:check` 与 `npx tsc --noEmit` 绿;CI `web-unit` 绿。

## ④ As-built(2026-12-02)

### 结果

| 项 | 计划 | 实际 |
|---|---|---|
| 单测文件 | 9 | **9**(与 hook 同名 .test.ts,同目录) |
| 用例数 | — | **69**(全仓 129 = 60 lib + 69 hooks) |
| 覆盖率(9 hook) | — | 行 **98.94%**(374/378)、分支 **96.31%**(209/217)、函数 94.69% |
| 依赖 | RTL + jsdom | `@testing-library/react@^16.3.3` + `@testing-library/dom@^10.4.0` |
| 配置 | include 扩 `app/**` | 另加 `resolve.alias "@"`(Vite 不读 tsconfig paths)+ `setupFiles: ./test-setup.ts` |

### 与计划的偏差(实现时踩到的)

1. **`@` 别名**:0212 只跑 `lib/`(相对 import),扩到 `app/` 后 `@/lib/api` 解析失败 → vitest 需显式 `resolve.alias`。
2. **RTL cleanup**:vitest `globals` 关闭,RTL 无法自动注册 `afterEach(cleanup)`;不注册会串用例(前一个 hook 仍挂载、事件/轮询/共享 mock 计数污染)。新增 `web/test-setup.ts` 统一卸载。
3. **`useItemChecklist` 无挂载拉取**(台账 A76):用例按实况写成「动作后重拉」;「首屏加载」缺口另立 **YPJ-344**。
4. **`useSprintData` 序号守卫被无条件 `setSprint` 抹掉**(台账 A77):guard 的 false 分支是不可达死代码,未按「守卫有效」写断言;修法另立 **YPJ-345**。
5. 剩余 4 条未覆盖分支均为防御性不可达:nav 的 `if (!list)`(所有分支都会赋 list)、subitems 的 `subitems ?? []`/`policy` 组合、checklist 的一行语句映射。逐条标注在用例注释里,不硬凑。
6. `prettier --check` 在本机会报 `web/pnpm-lock.yaml`(gitignore 内的本地产物);CI 无该文件,不影响。

### 待确认(票面允许再拆)

- **S7b 甘特 4 hook**:`useEnvelope`(148)/`useTimelineScale`(446)/`useGanttInteraction`(131)/`useGanttData`(136),需视口/滚动/日期夹具,预估 1d。
- **S7c components 29 个**(5925 行),建议再分「纯交互无网络」与「面板有网络」两批,预估 2d。

本票先交付 S7a(1d 实际),上述两片等你拍板后立子票。

## 验收标准(票面)

- [x] hooks 关键行为有单测且可单跑(`npx vitest run "app/p/[key]/hooks/useBoardData.test.ts"` 形式)
- [x] `npm test` + CI 绿(129 例)
- [ ] 甘特 4 hook 与 components 的去向在 handoff/PR 里写明(已写,拆票待确认)