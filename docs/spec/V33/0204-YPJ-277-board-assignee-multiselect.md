# Spec 0204 — YPJ-277 看板 assignee 过滤多选(chip 多选 + 导航同谓词)

> 票:YPJ-277(task,5h,V33)。来源:YPJ-257 期间用户提出——5 个 member 想只看 A+B 的任务,单选 chip 做不到。
> 纯前端票:零后端改动、零迁移(V78 仍最新)、零新 API。

## ① 需求(范围/非目标)

### 现状(spec 0168 遗产)

- `Filter = "all" | "unassigned" | "blocked" | string`(string = 成员名),单选。
- 看板 `FilterChips` 行:全部 / 未指派 / ⛔被阻塞 / 拉入… / 👤成员 chips;点谁看谁,互斥。
- 过滤态持久化 `localStorage["yz.board.filter.{projectKey}"]`(裸字符串;"all" 删键)。
- 详情页桶内导航(`useItemNav`)读同一键,内联一份同谓词(与 page 重复)。

### 目标

- 成员 chip 多选切换:点 A 再点 B = 同时看 A∪B;再点取消该成员。
- all / unassigned / blocked 与成员集**互斥**(点任一侧清另一侧;票面建议①「多选集非空时覆盖单选语义」的显式版,无隐藏覆盖态)。
- localStorage 升级 JSON 数组(空 = 删键 = 全部),**兼容旧单值读取**。
- 详情页导航谓词同改集合过滤:`assignee ∈ 选集`,与看板共用同一实现。

### 非目标

- blocked × 成员组合(「A+B 中被阻塞的」):无人要求,否决(见②备选)。
- 表格视图 / overview / 其它页过滤:不在本票。
- 回读时按 memberOptions 清洗 stale 成员名:今日单值也不清洗,成员改名后过滤空显是既有行为,不顺手加。
- 后端 board 端点、API 契约:零改动。

## ② 详细设计(代码级)

### 模型:互斥双段,special XOR 成员集

状态 = 一个 `string[]`:

- `[]` = 全部(删键);
- `["unassigned"]` / `["blocked"]` = special 单元素;
- 否则 = 成员名子集(可空?不可——空即 [])。
- 交互保证不出现 `["unassigned", "alice"]` 混合;`applyFilter` 按序判定作防御兜底,不加校验。

### 文件清单(5 改 + 1 新)

1. **新 `web/app/p/[key]/filter.ts`**(~25 行,谓词唯一真相源,消 page/nav 双份重复):
   ```ts
   // Filter 语义见 types.ts;parse 兼容旧单值(null/"all"/"unassigned"/"blocked"/裸名)与新 JSON 数组
   export function parseFilter(raw: string | null): Filter
   // null→[];"[..." JSON.parse 失败→[];"all"→[];其余→[raw]
   export function applyFilter<T extends { assignee: string | null; blocked: boolean }>(items: T[], f: Filter): T[]
   // []→原样;含"unassigned"→!assignee;含"blocked"→blocked;否则 assignee ∈ f
   ```
2. **`types.ts`**:`Filter` 定义改 `string[]`(带语义注释);其余 import 不动(page/useItemNav 的 `Filter` 类型引用自动跟随)。
3. **`FilterChips.tsx`**:
   - special chips 高亮判据 `filter.includes(...)`;onClick → `onFilterChange(["unassigned"])` / `["blocked"]`;「全部」→ `[]`。
   - 成员 chip toggle:
     ```ts
     onFilterChange(filter.includes(name)
       ? filter.filter((n) => n !== name)
       : [...filter.filter((n) => n !== "unassigned" && n !== "blocked"), name])
     ```
   - 组件签名不变(`filter: Filter; onFilterChange: (f: Filter) => void`)。
4. **`page.tsx`**:state 初值 `[]`;回读走 `parseFilter`;`changeFilter` 持久化(空 → `removeItem`,否则 `setItem(JSON.stringify(f))`);派生 `filtered` 嵌套三元(L393-401)换 `applyFilter(items, filter)`。`memberOptions` 派生不动。
5. **`useItemNav.ts`**:删内联 `visible()` 嵌套三元(L36-43),换 `parseFilter` + `applyFilter`;注释同步。
6. **e2e**:
   - `board.spec.ts` 追加 1 例:apiCreateMember 建 2 成员 + 3 票上板(me×1、甲×1、乙×1)→ 点 👤me、👤甲 → 断言仅两人票可见 → reload → 仍保持 → 再点 👤me 回单人 → 点「全部」全显。
   - `item-prev-next.spec.ts` 追加 1 例:两成员三票,预置 localStorage 数组后进详情 → 「1 / 2」计数与 Ctrl+→/← 只在选集票间切换,越界 Snackbar(复用 257 例脚手架)。

### 否决备选

- **正交集合**(blocked 可与成员集组合):UI 状态空间翻倍,票面未要求,否。
- **localStorage 存对象** `{special, members}`:票面明说 JSON 数组;数组更短,旧值兼容读取更简单,否。
- **UI 改多选下拉/autocomplete**:chip 行是既有交互模式,票面明说 chip 多选切换,否。

## ②′ 前端设计:操作流程(状态×动作真值表)+ 示意图

状态记 S = (special, members);不变式:members ≠ [] ⇒ special = null。显示数组 D = special ? [special] : members;`[]` = 全部。

| # | 当前态 | 动作 | 新态 | 用户所见 |
|---|--------|------|------|----------|
| 1 | 任意 | 点「全部」 | ([], []) | 全部 chip 高亮,全部票 |
| 2 | 任意(非 unassigned) | 点「未指派」 | ("unassigned", []) | 仅未指派高亮,成员全熄 |
| 3 | 任意(非 blocked) | 点「⛔ 被阻塞」 | ("blocked", []) | 仅 blocked 高亮 |
| 4 | ([], []) | 点成员 A | ([], [A]) | A 高亮,只显 A 的票 |
| 5 | ([], [A]) | 点成员 B | ([], [A,B]) | A、B 同高亮,显 A∪B |
| 6 | ([], [A,B]) | 点成员 A | ([], [B]) | 仅 B 高亮 |
| 7 | ([], [A]) | 点成员 A | ([], []) | 全熄,回全部 |
| 8 | ("unassigned", []) | 点成员 A | ([], [A]) | 未指派熄灭,A 亮 |
| 9 | (X, M) | 刷新 | (X, M) | localStorage 数组还原 |
| 10 | ([], [A,B]) | 详情页 Ctrl+→/← | — | 计数与导航只在 A∪B 票间,越界 Snackbar |

示意图(FilterChips 行;`■`=primary 高亮,`□`=default;贴合现况单行 flexWrap):

```
初始(全部):
[■ 全部] [□ 未指派] [□ ⛔ 被阻塞] (拉入…) [□ 👤 alice] [□ 👤 bob] [□ 👤 carol]

点 alice → 点 bob(多选):
[□ 全部] [□ 未指派] [□ ⛔ 被阻塞] (拉入…) [■ 👤 alice] [■ 👤 bob] [□ 👤 carol]
  看板列只含 alice∪bob 的票;memberOptions 派生不变,carol chip 仍显示(便于勾选)

多选中点「未指派」(互斥,行 2/8):
[□ 全部] [■ 未指派] [□ ⛔ 被阻塞] (拉入…) [□ 👤 alice] [□ 👤 bob] [□ 👤 carol]
```

## ③ 手工测试用例(落档 `docs/testing/manual-test-cases.md` §YPJ-277)

前置:dev 3001 跑含本票代码镜像(先核镜像时间);项目 ≥2 成员(me + 甲);4 票上板:me×2、甲×1、未指派×1。

- [ ] M-277-1 单选不回归:点 👤me 只显 me 票;「全部」「未指派」「⛔被阻塞」语义同今日
- [ ] M-277-2 多选:点 👤me 再点 👤甲 → 双高亮,只显两人票(未指派票不显)
- [ ] M-277-3 再点取消:再点 👤me → 仅甲;再点 👤甲 → 回全部
- [ ] M-277-4 互斥:多选中点「未指派」→ 成员全熄,只显未指派票
- [ ] M-277-5 刷新持久:多选态 F5 → 双高亮 + 只显两人票
- [ ] M-277-6 导航同谓词:多选态进任一票详情,计数只算两人票,Ctrl+→/← 只在两人票间切换,越界出 Snackbar
- [ ] M-277-7 旧值兼容:console 手动 `localStorage.setItem("yz.board.filter.<key>","me")` → F5 后 me 单选还原

## 验收标准

- 真值表 10 行行为全对;M-277-1~7 全绿;e2e 两例绿;`npm run format:check` + tsc 绿;看板/导航既有用例不回归。

## ⑦ As-built(2026-12-02,#306 合并留痕)

- **与 spec 零语义偏差**:互斥双段、JSON 数组兼容旧单值、谓词收敛 `filter.ts`、导航同谓词均按 spec 落地;真值表 10 行行为逐条验证过。
- **验收轮追加(非语义变更)**:台账 A73——看板卡片负责人 chip 与过滤行 chip 可访问名同名(`👤 名字`,同 role=button)→ e2e strict mode 二义;FilterChips 行加 `data-testid="filter-chips"` 锚点,两用例 6 处点击限定作用域。
- 实际文件集与 ② 完全一致:5 改 + 1 新(filter.ts/types.ts/FilterChips.tsx/page.tsx/useItemNav.ts + e2e 两例);零后端、零迁移(V78 仍最新)。
- 验证:用户手测 M-277-1~7 全过;e2e 全量绿(含新增 2 例);tsc/format 绿;A73 修复后全量重跑绿。
- 合并:squash main `e4cea7d2`;分支 `feat/YPJ-277-assignee-multiselect` 远端删、本地保留。
