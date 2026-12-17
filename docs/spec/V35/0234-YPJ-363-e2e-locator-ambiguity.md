# spec 0234 — YPJ-363 e2e board-membership 定位器歧义(台账 A82)

## ① 需求

来源:2026-12-04 340 手测期间 CI 报告(本地单跑全过 → CI 首次红、重试绿)。

- **现状**:`web/e2e/board-membership.spec.ts` 有 active sprint 用例两处以全页 `getByText("BM 冲刺 item")` 断言成员行:
  - `:70` `toBeVisible()`(拉入后成员行可见)
  - `:80` `toHaveCount(0)`(退回 Backlog 后成员行消失)
- 组详情页同时存在**组时间线**(`GroupHistoryLog`),成员进出事件文本含 item 编号+标题(`2026/12/4 03:50:12 · 成员 · + K50DAD801-1 BM 冲刺 item`)。时间线异步加载:赶在断言前渲染 → `getByText` 命中 2 个 → **Playwright strict mode violation**;赶不上则过。CI `retries: 1` 把首次红重试成绿 → 列表看不到红,只在报告里留 flaky。
- **目标**:两处断言改用成员行独有定位(`getByRole("link", { name })` —— 成员行是链接,时间线是纯文本),消除歧义;`--repeat-each` 连跑不出现 strict mode/flaky。
- **非目标**:不改组时间线渲染、不改页面结构、不动其他 spec 的定位器、不改 `retries`(重试是兜底,不替代定位器去歧义)。

## ② 详细设计

**同一类缺陷本仓已有先例**:`e2e/sprint.spec.ts:38` 注释「断言 item 链接而非全页文本:组时间线 caption 含同名标题,getByText 全页子串必撞(YPJ-284)」→ 本次照抄该形态,不新造 helper。

改 2 行:

```ts
// :70
await expect(page.getByRole("link", { name: "BM 冲刺 item" })).toBeVisible();
// :80
await expect(page.getByRole("link", { name: "BM 冲刺 item" })).toHaveCount(0);
```

- 角色 `link` 来自成员表的 item 链接(`<a>` 包标题);时间线 caption 是 `<p>`/`<span>` 纯文本 → 唯一命中。
- **否决**:`getByText(...).first()`(掩盖而非消除歧义,`toHaveCount(0)` 那处语义还会被时间线污染);`page.locator("main").getByText(...)`(依赖布局结构,改版即碎)。

### 真值表

| 场景 | 修复前 | 修复后 |
|---|---|---|
| 时间线先渲染,成员行在 | `getByText` 命中 2 → strict mode 红 | `getByRole("link")` 唯一命中 → 绿 |
| 时间线未渲染,成员行在 | `getByText` 唯一 → 绿(偶过,即 flaky) | 同绿 |
| 退回 Backlog 后(时间线留 +/− 记录) | `toHaveCount(0)` 撞时间线 → 红 | 链接 0 个 → 绿 |

### 测试(self-dogfood:被测对象就是测试本身)

- `npx playwright test e2e/board-membership.spec.ts --repeat-each=10`:全绿,无 strict mode
- 其余 155 例 e2e 不受影响(只改本 spec 2 行)

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-363-1 `npx playwright test e2e/board-membership.spec.ts --repeat-each=10` 全绿
- [ ] M-363-2 CI 该票 run 的 e2e job 无 flaky 标记(报告里不再出现 board-membership 首次失败)
- [ ] M-363-3 整跑 e2e 全绿(155+ 例)
## ④ As-built(2026-12-04)

- 实改 2 行 + 1 行注释,与 ② 一致(`e2e/board-membership.spec.ts` 仅此文件)。
- **正向**:`npx playwright test e2e/board-membership.spec.ts --repeat-each=10` → **42 passed**(2.8m,含 auth 12)。
- **反向探针(实时锤)**:把断言还原成 `getByText`,但先等时间线渲染(`getByText(/· 成员 · \+/)`),再断 `getByText("BM 冲刺 item").count() === 2` → **14 passed**,即旧定位器在时间线到场后**确实命中 2 个**(=strict mode 必红)。探针不提交。
- **为何 CI 才红**:直接还原成旧定位器连跑 5 次也全绿(27 passed)——时间线异步,多数情况下断言先于它;正是这个时序差构成 flaky,与 CI 报告(error-context 里 2 elements)一致。
- `retries` 未动(仍是 CI 1 / 本地 0):重试是兜底,不再被本 spec 消耗。
