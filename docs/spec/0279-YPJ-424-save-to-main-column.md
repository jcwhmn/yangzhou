# spec 0279 — YPJ-424 详情页 Save 移回主列 + flush-then-reload 修草稿被吞

> 来源:spec 0277(YPJ-390)§② **方案③**(2026-12-12 用户拍板,推荐案)。本 spec 把票面「范围」落到代码级。
> 后端零契约变更、零 schema、零 api.http 段;纯前端(page/ItemSidebar/两个 hook)+ 测试。

## 影响面清单

| 面 | 答案 |
|---|---|
| 入口 | ①详情页主列 title/description 下方新增显式 Save(删除行);②主列脏或时间线有挂起防抖时,**将要 `load()` 的 10 个动作入口**前置 flush:状态迁移 / 终态理由 / 补指派(409 弹窗两处)/ 计时前迁 ACTIVE / 挂 planned 激活 / 需求保存 / 属性保存 / 标签保存 / 工时 7 动作(`useItemTime`)/ 子条目 5 动作(`useSubitems`)/ 右栏 assignee 与 milestone(`ItemSidebar onLoad`);③切票 `Ctrl+←/→`(`useItemNav`)前置 flush。 |
| 数据面 | 零表/列变更。只复用既有 `PATCH /api/items/{id}`(载荷与现 Save 同);只有主列脏或有挂起防抖时多一次 PATCH,干净时零额外请求。 |
| 视图 | 详情页:右栏「保存行」消失(栏高变矮),主列删除行出现 Save + 已保存提示。详情页以外视图零改。 |
| 可观测面 | item 活动日志 `title_changed`/`description_changed` 的触发者从「点 Save」多出「动作前 flush」;kind、载荷、白名单**零改**,`docs/architecture/events-item-activity.md` 不需动。 |
| 反向操作 | 无新撤销动作。flush 的 PATCH 失败(400/409)→ 不 `load()`(草稿保留)+ 错误条;动作侧已提交的写入照常生效(不产生半写)。 |

## ① 需求 / 非目标

需求(**只这两条**):

1. **按钮位置**:主列显式 Save 从右栏 `ItemSidebar` 移到主列(description 下方删除按钮同一行);
   `saving`/`estInvalid` 禁用态与 `saved` 闪烁提示随按钮迁移;`ItemSidebar` 的 `onSave`/`saved`/`estInvalid` props 与保存行一并删除(`saving` 保留——右栏时间框/预估的锁仍用)。
2. **flush-then-reload**:任何将要 `load()` 的动作入口前,若主列(title/description)有未保存改动**或**时间线有挂起防抖,先自动提交草稿(同一保存载荷)再 reload → 修掉 YPJ-161 实锤的「改描述未保存 → 迁状态 → 草稿被静默清掉」。

非目标(明确不做):

- 方案①全即时拆按钮、方案②脏字段回填白名单——0277 已比选否决。
- 头部「← 返回」/父票链/prev-next 箭头链接、浏览器后退/刷新前不 flush(离开详情页 = 放弃草稿,与现状等价;见 §④-2)。
- `estInvalid` 期间(数值清空/≤0)的半截预估值不跨 reload 保留(见 §④-1)。
- 后端/CLI/api.http/`load()` 的回填白名单——全部不动。

## ② 详细设计(代码级)

### 2.1 `useDebouncedAutoSave` 暴露 `pending()`

`web/app/p/[key]/i/[itemId]/hooks/useDebouncedAutoSave.ts`:返回值加 `pending: () => timer.current !== null`。
flush 判定要知「是否还有没落盘的防抖」,用 ref 现成状态,不新增 React state、不改既有 `schedule`/`cancel` 语义。

### 2.2 flush 判定与两个入口(page.tsx)

```tsx
const mainDirty =
  !!item && (title !== item.title || description !== (item.description ?? ""));

/** 提交主列草稿(脏或有挂起防抖才发请求);返回是否提交过 —— 已提交时内部 load() 已回刷 */
async function commitDraft(): Promise<boolean> {
  if (!mainDirty && !scheduleTimelineSave.pending()) return false;
  scheduleTimelineSave.cancel(); // 用 flush 的全量载荷取代挂起防抖(免得 800ms 后补发同值)
  await patchBasicsAndTimeline(estInvalid);
  return true;
}

/** 动作后回刷:干净则一条 load();脏则草稿 PATCH 内含的回刷替它,避免双份 10 路 GET */
async function flushAndLoad() {
  if (!(await commitDraft())) await load();
}
```

切票只用 `commitDraft()`(不 extra load,提交完直接 `router.push`)。

### 2.3 `patchBasicsAndTimeline(omitEstimate = false)`

`estInvalid` 时省掉预估段——否则 flush 必 400、整笔草稿都落不了盘;省掉后正文/起止照常提交,预估回落到服务器值。

- 分支条件 `estDirty` → `estDirty && !omitEstimate`;
- 载荷里 `estPart` → `omitEstimate ? {} : estPart`(3 处 spread);
- 无其它行为变化(0151 dirty/后写者序、0150 warnings 消费、`saving` 锁、`flashSaved` 全照旧)。
- `saveBasics()` 不变(`estInvalid` 早退 + `cancel()` + 全量提交)。

### 2.4 `load()` 调用点接线表(grep 实锤,非据印象)

`page.tsx` 11 处 `load()`:

| 位置 | 现状 | 改法 |
|---|---|---|
| :366 首屏 effect | 只读 | **不动**(裸 `load`) |
| :562 `patchBasicsAndTimeline` 内 | 保存成功后回填 | **不动**(裸 `load`;经 flush 进来也不能再递归) |
| :616 `moveStatus` 状态迁移 | 动作后回刷 | `await flushAndLoad()` |
| :661 `confirmClose` 终态理由 | 动作后回刷 | 同上 |
| :673 `assign` 负责人 | 动作后回刷 | 同上 |
| :235 / :239 `confirmMoveAssign` 补指派(成功/失败) | 动作后回刷 | 同上(两处) |
| :417 `activateAndStartTimer`(YPJ-396) | 迁 ACTIVE 后回刷 | 同上 |
| :724 `confirmLaunchAsk` | 激活 sprint 后回刷 | 同上 |
| :737 `saveRequirements` | 动作后回刷 | 同上 |
| :749 `saveAttributes` | 动作后回刷 | 同上 |
| :772 `saveLabels` | 动作后回刷 | 同上 |

hooks 入参:`useItemTime(itemId, setError, load)` / `useSubitems(..., load, ...)` → 换 `flushAndLoad`;`ItemSidebar onLoad` → `flushAndLoad`(AssignPopover 选人、milestone 变更两处)。

**flush 时机 = 动作之后、reload 之前**:动作请求(PATCH status/assignee/… )不读写主列字段,先发后发语义不变;副作用是这两笔 PATCH 都进了库,`load()` 一次看全。

### 2.5 切票 flush(useItemNav)

`useItemNav(..., beforeNavigate?: () => Promise<void>)`:keydown 里 `void (async () => { await beforeNavigate?.(); router.push(target); })()`;
`beforeNavigate` 存 ref(不进 effect deps)——page 侧每渲染都是新函数,进 deps 会让 keydown 监听每键重挂。

page 传 `commitDraft`(不 reload,离开页面不需要)。

### 2.6 主列布局(page.tsx 现有「删除」行)

```tsx
<Stack direction="row" spacing={1} alignItems="center">
  <Button variant="contained" onClick={saveBasics} disabled={estInvalid || saving}>
    {t.item.save}
  </Button>
  {saved && <Typography variant="body2" color="text.secondary">{t.item.saved}</Typography>}
  <Box sx={{ flexGrow: 1 }} />
  <Button size="small" color="error" onClick={…删除}>{删除}</Button>
</Stack>
```

`ItemSidebar.tsx`:删除「保存行」整块(现 :412–428)与 props `estInvalid`/`onSave`/`saved`;`saving` 保留(`basicsLocked = timelineLocked || saving` 仍用)。

页面示意(ASCII,贴合实况):

```text
┌──────────────────────────────────────────────────────────┬────────────────┐
│ ← 返回看板                                                │                │
│ #YPJ-424                                ‹  1 / 12  ›      │  item 状态     │
├──────────────────────────────────────────────────────────┤  [In Progress] │
│ 标题   [ YPJ-424 详情页 Save 按钮移回主列 ……………………… ]   │  👤 me         │
│ 描述   [ 实现 spec 0277 方案③ …………………………………………… ]   │                │
│        [ …………………………………………………………………………………… ]   │  开始日期      │
│  [保存]  已保存                          [删除]           │  截止日期      │
│                            ▲                               │  预估          │
│                            └ 从右栏搬到这里(删除行)      │  ★保存行已移除 │
├──────────────────────────────────────────────────────────┤                │
│ 子条目 …                                                  │  信号/标签/关联│
└──────────────────────────────────────────────────────────┴────────────────┘
```

### 2.7 操作流程真值表(状态 × 动作 → 行为)

| # | 主列 | 挂起防抖 | 动作 | 结果 |
|---|---|---|---|---|
| F1 | 干净 | 无 | 迁状态/工时/子条目/… | 只有动作 PATCH + 1 次 `load()`(与现状一致,回归) |
| F2 | 脏(标题/描述) | 无 | 迁状态 | 状态 PATCH → 草稿全量 PATCH → 1 次 `load()`;刷新后草稿在库 |
| F3 | 干净 | 有(刚改截止) | 开始计时 | 取消防抖 → 全量 PATCH(含 due)→ `load()` → 起计时 |
| F4 | 脏 | 有 | 点主列 Save | 取消防抖 → 全量 PATCH → `load()` → 「已保存」闪烁 |
| F5 | 脏 | 有(预估数值被清空) | 新增子条目 | 草稿 PATCH **省预估段** → `load()`;正文/起止保住,预估框回服务器值 |
| F6 | 脏 | 有 | `Ctrl+→` 切票 | 先草稿 PATCH(内含回刷)→ `router.push` |
| F7 | 脏 | — | 点头部 prev/next 箭头 / 返回 / 父票链 | 不 flush,直接离开(草稿弃;§④-2) |
| F8 | 脏 | — | 草稿 PATCH 失败(400/409) | **不 `load()`**(草稿留在输入框)+ 错误条;动作侧写入已生效,视图延后到下次回刷 |
| F9 | 脏 | — | flush 成功 | 主列「已保存」闪 1.5s(`flashSaved` 复用;§④-3) |

### 2.8 测试矩阵

| 用例 | 断言 |
|---|---|
| U1 `useDebouncedAutoSave.test.ts` | `pending()`:未调度 false → `schedule()` 后 true → `cancel()` 后 false → 到点提交后 false |
| U2 `useItemNav.test.ts` | 传 `beforeNavigate`:先 await(记录顺序)后 `push`;不传则 `push` 行为不变(现状用例回归) |
| U3 `ItemSidebar.test.tsx` | 右栏**不再**渲染「保存」按钮(原 SB5 改写);`saving=true` 仍锁四时间框/预估;原 SB5b(锁保存按钮)随按钮删除 |
| E1 `e2e/item-draft-flush.spec.ts` | 改标题+描述不点保存 → 右栏迁状态(先 API 指派,避 409)→ 刷新:两字段都是草稿值(flush 实锤) |
| E2 同文件 | 主列「保存」按钮**不在** `item-sidebar` 内(侧栏内 0 个);点它后刷新值持久 |
| E3 同文件 | 改描述 → `Ctrl+ArrowLeft`(或 →)切票 → 回原票:描述为草稿值 |

比例门禁:分子 +U1/U2/U3(≈+4 例),分母 +3(e2e),≥8:1 余量充足;`npm run ratio` 复核。

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-11-YPJ-424.md`(带 front matter),与 §2.8 一一对应:

1. 主列「保存/删除」同行,右栏原位置无按钮;
2. 改标题+描述不保存 → 右栏改状态 → F5 刷新:草稿在;
3. 改描述 → 右栏改截止日期(800ms 内)→ 立即开始计时:截止与描述都在;
4. 清空预估数值(非法)→ 点主列保存:按钮禁用,不报错;
5. 改描述 → `Ctrl+←/→` 切票 → 回到原票:描述在;
6. 干净票:动作后零多余请求(可开网络面板或看无「已保存」闪烁)。

## ④ 开放决策清单

1. **`estInvalid` 期间半截预估值不跨 reload 保留**(F5):只保正文/起止。若要连数值也保,必须给 `load()` 加脏字段回填白名单(即 0277 方案②的残留),本次不开。
2. **头部 prev/next 箭头与「返回」/父票链不 flush**(F7):要 cover 需把 `ItemHeader` 的 `Link/IconButton href` 改 `onClick + router.push`,并改 `DetailSmall.test.tsx` DS1/DS2 的 href 断言(≈20 行)——本次未取,若要求交稿请拍板。
3. flush 成功时复用 `flashSaved`(F9):若嫌「我没点保存却闪已保存」误读,删 1 行即可。

## 风险 / 架构破坏

无架构破坏:后端零改、无 schema、无新依赖。外部可见变化只有两条——按钮位置、动作前多一次 PATCH(仅主列脏/有挂起防抖时)。

## ⑤ As-built(实现完成回填)

### 落点 = §2 设计,零偏离

- 按钮:主列删除行 `[保存] 已保存 … [删除]`(page.tsx);`ItemSidebar` 保存行与 `onSave`/`saved`/`estInvalid` 三个 props 已删,`saving` 保留锁四时间框/预估。
- `useDebouncedAutoSave.pending()`:一行(`timer.current !== null`)。
- `patchBasicsAndTimeline(omitEstimate)`:预估非法时 `estPart = {}` 且分支条件降级为 `estChanged = estDirty && !omitEstimate`(3 处 spread 不变,只是 estPart 为空)。
- `commitDraft()` / `flushAndLoad()`:判定 = `mainDirty || scheduleTimelineSave.pending()`;`flushAndLoad` 在 flush 成功时**不再**额外 `load()`(页面全文 10 路 GET 不双发,§2.4)。
- 11 处 `load()` 接线表全部落地:9 处动作入口 → `flushAndLoad`;首屏 effect 与 `patchBasicsAndTimeline` 内保持裸 `load`(防递归);`useItemTime`/`useSubitems` 入参 + `ItemSidebar onLoad` 同换。
- `useItemNav`:第 6 参 `beforeNavigate`(存 ref 不进 deps),类型放宽为 `() => Promise<unknown> | void`——`commitDraft` 返回 `Promise<boolean>`,`Promise<void>` 不兼容(TS 实锤报错)。

### 测试(实走)

| 层 | 结果 |
|---|---|
| 单测 | `npm test` **908/908** 绿(含新增 `pending()` 1 例、`beforeNavigate` 顺序 1 例) |
| 类型/格式 | `tsc --noEmit` 0 错;`format:check` 全绿 |
| 比例门禁 | ratio 2337/168 = **13.91** ≥ 8 PASS |
| e2e | `web/e2e/item-draft-flush.spec.ts` 3 例,**用户实跑通过**(按钮位置/迁状态前 flush/Ctrl+→ 前 flush) |
| 手测 | `docs/testing/manual-cases/2026-12-11-YPJ-424.md` U1–U6,待用户 dev 勾 |

### 用例增减(§2.8 对照)

- `ItemSidebar` SB5 改写为「右栏无保存按钮 + `saving` 仍锁时间框」;**SB5b 删除**(它测的按钮已不在该组件);
- `useItemNav` 既有 Ctrl+←/→ 用例的 `push` 断言从同步改 `waitFor`(push 现经一段 `await` 后发生——测试改动本身即「先 flush 后导航」的旁证)。

### 覆盖缺口(如实)

- 页面级 flush 逻辑(`commitDraft`/`flushAndLoad`)只有 e2e 覆盖,无单测——页面/路由归 e2e 是既有口径(frontend-testing skill);F5(estInvalid 省预估段)、F8(flush 失败不 reload)走的是实现路径而非用例实锺,由手测 U4 盯。
- 探针:无后端数据面变更;e2e 的硬信号 = 迁状态后 `reload` 两字段仍为草稿值(即已落库),非仅 UI 断言。