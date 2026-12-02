# Spec 0216 — YPJ-348 前端单测:表格 shared + filter 谓词

> 票:YPJ-348(task,0.5d,V33,父 YPJ-318)。来源:spec 0205 §测试策略;承接 0215(甘特纯派生)。
> 零生产代码改动(见 §②「票面与实码差异」:本票**不**做抽取)。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

- `web/app/p/[key]/table/shared.ts` **185 行 / 18 个导出**,零覆盖。其中**可执行的只有 8 个**:
  - 纯函数:`normalizeOrder` / `matches`(表内搜索)/ `compareField`(多栏排序机)。
  - localStorage 读取器:`readSorts` / `readQuery` / `readSelectedView` / `readPageSize`(各有 try-catch 与类型兜底分支)。
  - 常量与不变量:`COLUMN_DEFS`(列定义真相源)/ `DEFAULT_COL_ORDER` / `PAGE_SIZES` / `DEFAULT_SORTS` / `EMPTY_FILTERS`。
- `web/app/p/[key]/filter.ts` **27 行 / 2 个导出**,零覆盖:`parseFilter`(旧单值 → 新 JSON 数组的兼容解析)、`applyFilter`(看板 assignee 谓词)。
- 这两处决定「表格排成什么顺序、搜到什么、看板滤掉谁」,错的表现同样是「列表看着怪」而非报错。

### 目标

1. 两个模块补 **60–90 例**,覆盖 `compareField`(排序机全分支)、`matches`(搜索字段与大小写)、`normalizeOrder`(列序归一)、4 个 localStorage 读取器的**正常/坏值/缺省**三分支、`parseFilter`/`applyFilter` 全部路径。
2. 断言口径:排序 = 「null 恒末、不随方向翻转;number 按尾数字自然序(YPJ-123);priority/feasSignal 走语义 rank;其余字符串 localeCompare;desc 只翻非 null 比较」;搜索 = 「大小写不敏感、只查可见字段(不含 description/status,YPJ-122/YPJ-126)」。
3. 两文件进 `coverage.include`;行覆盖 ≥95%。
4. `npm test` / `tsc --noEmit` / `npm run format:check` 绿。

### 非目标(逐条理由)

- **不动生产代码**:票面允许「高价值纯逻辑最小抽取」,但见 §② 差异说明 —— 表格的 status/priority/labels 谓词内联在 `table/page.tsx`,`filter.ts` 只做看板 assignee。抽取会把本票从「纯测试」变成「重构 + 测试」,收益(该谓词 5 行)与风险/评审面不成比例 → 本票不抽,**列为未覆盖并提请另立票**。
- **localStorage 跨页面 key 冲突/迁移**不测(那是 e2e 的领域)。
- **不测 MUI 渲染/列宽拖拽/分页 UI**:`table/` 下的组件归 YPJ-353。
- **不测 `lib/estimate.ts`**:已由 0212 覆盖,本票只经 `compareField("estimate")` 间接使用。

## ② 详细设计

### ⚠️ 票面与实码差异(显要标注,需人复核)

票面写「`filter.ts`(27 行):看板/表格筛选谓词」并给出「status / label 维度」用例要点。实码:

| 期望(票面) | 实码 |
|---|---|
| `filter.ts` 内含表格 status/priority/labels 谓词 | `filter.ts` 仅有 `parseFilter` + `applyFilter`(assignee),共 27 行 |
| 表格筛选谓词是独立模块 | 内联在 `table/page.tsx` L315–332 的 `.filter(...)` 回调里(`matches(query)` + status + assignee(`__none__` 哨兵)+ priority + labels 全含) |

**本票取与实码一致的读法**:只测 `filter.ts` 现有两函数 + `shared.ts`;内联谓词**不覆盖**。

**提请**:该内联谓词是表格筛选的唯一真相源,目前零覆盖。建议另立 0.5h 票抽取成 `applyTableFilters(items, filters, query)` 并补测(抽取会让 `page.tsx` 少 12 行);是否立票请人定。

### 改动文件

| 文件 | 动作 |
|---|---|
| `web/app/p/[key]/table/shared.test.ts` | 新增(约 60 例) |
| `web/app/p/[key]/filter.test.ts` | 新增(约 18 例) |
| `web/vitest.config.mts` | `coverage.include` 追加 2 项 |

无依赖新增。`Item` 夹具:`Item` 有 22 个必填字段 → 新增 `table/itemFixture.ts`? **不加**:测试内写一个 `it_(p)` 局部工厂(≤25 行),避免为两个文件引入共享夹具文件。

### 用例矩阵

**A. `compareField`(多栏排序机,YPJ-124)**

| 断言点 |
|---|
| 两边 null → 0;仅 a null → 1(a 排后);仅 b null → -1;**desc 不翻转 null 位置**(null 仍末) |
| `number` 自然序:`YPJ-2` < `YPJ-10`(字典序会反);同位补齐(`YPJ-09` vs `YPJ-9` → 0 或按尾数);相同值 → 0 |
| `priority` rank:P0<P1<P2<P3;未知值(如 `P9`)按 rank 9 落尾部;rank 相同 → 0 |
| `feasSignal` rank:GREEN<YELLOW<RED;null 落末 |
| boolean 列(`overdue`/`blocked`):false<true;desc 翻转 |
| `estimate`:`estimateValue` null → 走 null 规则;2h vs 1d(9h 窗)→ 值比大小;unit 缺省兜底 |
| `timesheet`:`totalMinutes>0` 用分钟数,否则 null(0 排末) |
| `title`/`status`/`assignee`/`sprint`:localeCompare(用 ASCII 夹具断言);反称性 `sign(cmp(a,b)) === -sign(cmp(b,a))` |
| `labels`:多标签 join `", "` 后比较;无标签 → null 落末 |
| `startDate`/`dueDate`:ISO 串直接比较;date-only vs datetime(同日前者更小);null 落末 |
| `desc=true`:非 null 比较取反;两 null 仍 0 |
| 未知 field → 取 `getters[field]` 抛错(不在本票断言范围,注为契约:调用方只传 COLUMN_DEFS id) |

**B. `matches`(表内搜索,YPJ-126)**

| 断言点 |
|---|
| 空串 → 恒 true |
| 命中 `number` / `parentNumber` / `title` / `assignee` / `sprintName` / `labels` 任一 |
| 命中 `attributes[].value` |
| 大小写不敏感(`ABC` 命中 `abc`) |
| **不命中** status / priority / description(非可见字段) |
| `parentNumber`/`assignee`/`sprintName` 为 null、`labels` 缺失、`attributes` 缺失 → 不抛错且不命中(分支兜底) |

**C. `normalizeOrder`(列序归一,spec 0091 §6)**

| 断言点 |
|---|
| `null`/`undefined` → 等于 `DEFAULT_COL_ORDER` |
| 空数组 → 等于 `DEFAULT_COL_ORDER` |
| 未知 id 被剔除,其余顺序保持 |
| 部分 id → 缺的按默认顺序补尾 |
| 全部 id 乱序 → 原样返回(尊重用户列序) |
| 重复 id → 保留重复(现状,未去重;断言现状) |
| `number` 列(钉首位)若出现在存档里 → 被剔除(不在 MOVABLE_IDS) |

**D. localStorage 读取器(4 个,jsdom 提供 storage)**

| 函数 | 断言点 |
|---|---|
| `readSorts` | 缺键 → `DEFAULT_SORTS`;合法数组 → 原样;`[]` → 回默认(长度 0 判定);坏 JSON → 默认;非数组(`5`)→ 默认 |
| `readQuery` | 缺键 → `""`;string → 原值;非 string(`5`)→ `""`;坏 JSON → `""` |
| `readSelectedView` | 缺键 → null;string → 原值;**空串 → `""`(非 null,保真)**;非 string → null;坏 JSON → null |
| `readPageSize` | 缺键 → 20;`"50"`/`"100"` → 50/100;越界值 `"37"` → 20;空串 → 20;`globalThis.window` 未定义(`vi.stubGlobal`)→ 20 |

**E. `filter.ts`(看板 assignee 谓词,YPJ-277/spec 0204)**

| 函数 | 断言点 |
|---|---|
| `parseFilter` | `null`/`""` → `[]`;`"all"` → `[]`;裸成员名 → `[name]`;`"unassigned"`/`"blocked"` → 各自单值;JSON 数组 → 原数组;JSON `[]` → `[]`;JSON 对象 → `[]`(非数组);坏 JSON(`"["`)→ `[]`;`"[]"` 空数组 |
| `applyFilter` | 空集 → **返回原引用**(`toBe`,全量透传);`unassigned` → 只留无负责人;`blocked` → 只留 blocked;成员名 → 交集且排除 null 负责人;多成员名 OR;无匹配 → `[]`;`unassigned` 与成员名同给 → 走 `unassigned`(代码序优先);不改入参 |

### 手工测试用例(供用户 build/debug 阶段)

无 UI 变更,免真值表。

1. `cd web && npm test` → 新增两文件全绿,总例数在 260 基础上增加 60–90。
2. `npx vitest run app/p/\[key\]/table` 与 `npx vitest run app/p/\[key\]/filter.test.ts` 可单跑。
3. `npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
4. 反向探针:改错三条断言(`number` 自然序期望、`parseFilter("all")`、`compareField` null 末位)→ 对应红;还原即绿。

## 验收标准(票面)

- [ ] 60–90 例全绿;`tsc`/`format` 绿;进入 coverage include
- [ ] 反向探针绿点
- [ ] 零生产代码改动

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **用例数**:新增 **65 例**(`table/shared.test.ts` 49 / `filter.test.ts` 16);全仓 `npm test` **260 → 325 例 / 20 文件**全绿。
- **覆盖率**:`table/shared.ts` 行/语句/函数 **100%**、分支 98.63%;`filter.ts` 行/语句/函数 **100%**、分支 93.75%。全仓汇总:语句 99.39%、行 99.28%、分支 96.57%、函数 96.33%。
  - `filter.ts` 未覆盖分支 = `parseFilter` 里 `Array.isArray(parsed) ? parsed : []` 的 false 侧:以 `[` 开头的**合法** JSON 必为数组,该分支不可达(防御性),不造假用例凑。
  - `shared.ts` 未覆盖分支 = `labels` getter 里 `i.labels ?? []` 的一个子分支计数(语义路径已覆盖):行 100%,达标。
- **反向探针**(两个文件各改错断言 → 各自红,还原即绿):`number` 自然序期望 `toBeLessThan`→`toBeGreaterThan`、`desc 不翻转 null 位置` 期望 `1`→`-1`、`parseFilter("all")` 期望 `[]`→`["all"]`;实跑 `3 failed | 62 passed`,还原后 `65 passed`。
- **验证命令**:`npx tsc --noEmit` 0 错误;`npm run format:check` 绿。
- **零生产代码改动**:本分支只新增两个测试文件 + `vitest.config.mts` 两项 include(票面差异与「不抽取」理由见 §②)。
- **断言到的现状(不是缺陷)**
  1. `normalizeOrder` 对重复 id 不去重(输出 `["title","title", …其余补尾]`)—— 已按现状断言并注明。
  2. `parseFilter` 只把「以 `[` 开头」的串当 JSON;`{"a":1}` 这类非数组 JSON 走裸名分支,原样作为成员名 —— 已断言现状。
- **提请人拍板**:表格的 status/priority/labels 筛选谓词内联在 `table/page.tsx` L315–332,本票未覆盖(见 §② 差异表);要不要另立 0.5h 票抽取 `applyTableFilters` 并补测。