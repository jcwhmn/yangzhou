# spec 0280 — YPJ-425 依赖录入升级:编号直达 + 可搜索下拉 + 右栏依赖摘要行

> 来源:YPJ-425 票面 + 票内追加评论(2026-12-12 用户拍板:右栏摘要行并入本票)。
> 后端零契约/schema 变更,`api.http` 不动;纯前端(DependencyAddForm + ItemSidebar + page + texts)+ 测试。
> 编号直达复用 `web/lib/subitemNumber.ts` 的 `parseNumberInput`/`matchNumber`(与 RelationsSection 同款,先例即正确性)。

## 影响面清单

| 面 | 答案 |
|---|---|
| 入口 | ①依赖+清单 tab(索引 4)「加依赖」展开的 `DependencyAddForm`(唯一录入入口);②右栏新增依赖摘要行(只读计数 + 跳 tab)。CLI/api.http 不动。 |
| 数据面 | 零表/列变更。读取仍为 `GET /api/projects/{key}/items`(全量项目 items,现成);新增仍为 `POST /api/items/{id}/dependencies`。 |
| 视图 | 详情页依赖+清单 tab:原生 select → MUI Autocomplete(可搜索 + 编号直达提示);右栏信号/标签/关联之间新增一行「依赖 N(⛔M)」,可点。其它视图(看板/sprint/backlog/甘特/表格)零改。 |
| 可观测面 | 零变更(无新活动日志 kind)。 |
| 反向操作 | 删除依赖仍走既有行内按钮,本票不碰;摘要行计数在 `addDependency`/`removeDep` 回刷后同步(同 `deps` 源)。 |

## ① 需求 / 非目标

需求(三条,票面 + 追加评论):

1. **编号直达**:依赖录入框输编号(纯数字 = 本项目,`YPJ-12`/他项目前缀也认)即时命中并显示标题;回车确认添加。未命中/非法/指向自身 → 行内提示,不发请求。
2. **可搜索下拉**:原生 `<select>` 换 MUI `Autocomplete`,按**编号 + 标题**模糊过滤,选项文案 `YPJ-2 前置`,选中后「添加」可用。
3. **右栏依赖摘要行**:右栏显示「依赖 N(⛔M)」——N = 依赖数,M = 未完成依赖数(后端 `blocked` 判定即 `deps.any { !final }`,同源);点击跳「依赖+清单」tab(列表本体仍留 tab)。

非目标(明确不做):

- 后端模糊搜索/分页接口——全量 items 列表沿用(项目千级以内,现成接口)。
- 依赖列表 UI、删除语义、checklist 区块——零改。
- 多人/多选录入(一次一条,与现状一致)。
- 摘要行在右栏以外视图露出(看板行、甘特行)。
- 依赖的父子/关联语义联动(0278 已定:正交)。

## ② 详细设计(代码级)

### 2.1 `DependencyAddForm.tsx` 重写录入行(其余不动)

props 不变(`projectKey`/`selfId`/`onAdd`),`DependenciesTab` 零改。

状态:沿用 `items`(过滤自身后供下拉)+ `pick`(itemId)+ 新增 `input`(输入框文本)与 `error`(行内提示)。
派生(不新增 state):`parsed = parseNumberInput(input, numberPrefix(projectKey))`、`hit = parsed.ok ? matchNumber(全部 items, parsed.number) : null`。
——命中判定用**未过滤**列表(才区分得出「指向自身」),下拉 options 用**过滤自身**列表。

```tsx
// 命中/错误提示优先级:error > hit(将添加:YPJ-2 前置) > 空
<Autocomplete
  size="small"
  options={options}                       // items.filter(i => i.itemId !== selfId)
  value={selected}
  inputValue={input}
  onChange={(_, v) => { setSelected(v); setPick(v?.itemId ?? ""); }}
  onInputChange={(_, v) => { setInput(v); setSelected(null); setPick(""); setError(""); }}
  filterOptions={(opts, { inputValue }) => 编号或标题 contains(大小写不敏感)}
  getOptionLabel={(o) => `${o.number} ${o.title}`}
  onKeyDown={(e) => {
    if (e.key !== "Enter") return;
    if (parsed.state === "ok" && hit && hit.itemId !== selfId) { add(hit.itemId); }
  }}
  renderInput={(params) => (
    <TextField {...params} label={t.item.dependencyPickLabel}
      helperText={error || hitText} error={!!error} />
  )}
  sx={{ width: 320 }}
/>
<Button size="small" variant="contained" disabled={!pick}
  aria-label="确认添加依赖" onClick={() => add(pick)}>添加</Button>
```

`add(id)` = `onAdd(id)`(失败由 page 错误条承担,与现状一致;成功后 `useItemDependencies.addDependency` 会关面板,组件卸载,无需清空)。

**回车与 MUI 的竞争**:Autocomplete 自己的 Enter 处理(选中高亮项)先于我们的 wrapper 执行,前者只写 `selected/pick`(不发请求),后者再发一次 `add(hit.itemId)`——两者幂等,不产生双请求。未命中时我们的 handler 不动作,回车保持 MUI 语义(选中高亮项,仍需点「添加」)。

### 2.2 右栏摘要行(`ItemSidebar.tsx`)

props 增 3 个:`depCount: number | null`、`depBlockedCount: number | null`、`onGoDependencies: () => void`。
位置:标签区(`LabelsSection`)与关联区(`RelationsSection`)之间——同属「关系到别的 item」的只读摘要。

```tsx
<Box sx={{ mt: 2 }}>
  <Typography variant="caption" color="text.secondary">{t.sidebar.dependencies}</Typography>
  <Box>
    <Button size="small" sx={{ px: 0 }} onClick={onGoDependencies}>
      {depCount === null ? "—" : t.sidebar.depSummary(depCount, depBlockedCount ?? 0)}
    </Button>
  </Box>
</Box>
```

`t.sidebar.depSummary(n, m)` = `依赖 ${n}${m > 0 ? `(⛔${m})` : ""}`(M=0 不显示 `⛔0`;见 §④-1)。

### 2.3 `page.tsx` 接线

```tsx
depCount={deps?.length ?? null}
depBlockedCount={deps?.filter((d) => !d.final).length ?? null}
onGoDependencies={() => setTab(t.item.detailTabs.indexOf("依赖+清单"))}
```

计数源 = `useItemDependencies` 的 `deps`(与 tab 内容同源;`removeDep`/`addDependency` 回刷后摘要行自动同步)。
M 与后端 `blocked` 语义一致(`DependencyService: blocked = deps.any { !it.final }`),不用 `depBlocked` 布尔(需要数)。

### 2.4 文案外置(`texts.ts`)

新增:`t.item.dependencyPickLabel`(「被依赖 item」)、`t.item.dependencyPickPlaceholder`(「编号或标题搜索,回车直达」)、`t.item.dependencyHit(n)`(「将添加:`${n}`」)、`t.item.dependencyInvalid`(「编号格式不对」)、`t.item.dependencyNotFound(n)`(「未找到 `${n}`」)、`t.item.dependencySelf`(「不能依赖自身」)、`t.sidebar.dependencies`(「依赖」)、`t.sidebar.depSummary(n,m)`。

### 2.5 操作流程真值表(状态 × 动作 → 行为)

| # | 输入 | 命中 | 动作 | 结果 |
|---|---|---|---|---|
| F1 | 空 | — | — | 「添加」禁用;无提示 |
| F2 | `2`(→ YPJ-2) | 命中 | 键入即刻 | 提示行「将添加:YPJ-2 前置」;下拉同步过滤 |
| F3 | `2` | 命中 | Enter | 发 `POST /dependencies{dependsOnItemId:i2}`;成功后面板关闭、依赖列表与右栏计数回刷 |
| F4 | `前` | 模糊 | 下拉 | 仅含编号/标题含「前」的项;点选 → 选项文案回填输入框?否(见 §④-2)→ `pick` 置位、「添加」可点 |
| F5 | `前` | 模糊 | 选中 + 点「添加」 | 同 F3(单次 POST) |
| F6 | `99` | 未命中 | Enter | 提示「未找到 YPJ-99」;**不发请求** |
| F7 | `7`(自身) | 命中自身 | Enter | 提示「不能依赖自身」(自身不在下拉 options 内);不发请求 |
| F8 | `abc-` | 非法 | Enter | 提示「编号格式不对」;不发请求 |
| F9 | 任意 | — | items 拉取失败 | 下拉空、无命中提示(静默,与现状一致);输入不阻塞 |
| F10 | 右栏摘要行 N=0 | — | 点击 | 跳 tab,tab 内显示「(无依赖)」 |
| F11 | 右栏摘要行 | — | 点击 | 切到「依赖+清单」tab(不 reload、不 flush) |

页面示意(ASCII,贴合实况):

```text
┌───────────────────────────────────────────┬──────────────────┐
│ 依赖+清单 页签                             │ 信号  🟢 GREEN    │
│ ┌ 依赖 ─────────────────────────────────┐ │ 已超期 / 被阻塞   │
│ │ [加依赖]                              │ │                  │
│ │ ┌ 被依赖 item ──────────────────────┐ │ │ 标签              │
│ │ │ 前                                 │ │ │ [前端][后端]      │
│ │ └────────────────────────────────────┘ │ │                  │
│ │  将添加:YPJ-2 前置                     │ │ 依赖              │
│ │  [添加]                                │ │ 依赖 3(⛔1)  ←点 │
│ │ YPJ-2 前置   In Progress   [删除]      │ │                  │
│ └───────────────────────────────────────┘ │ 关联 …            │
└───────────────────────────────────────────┴──────────────────┘
   弹层: 编号/标题模糊匹配,如「YPJ-2 前置」「YPJ-20 甘特…」
```

### 2.6 测试矩阵

| 用例 | 断言 |
|---|---|
| DA1 `DependencyAddForm.test.tsx` | 拉取一次 `GET /api/projects/YPJ/items`;打开下拉后自身不在 options(原 DA1 改写) |
| DA2 | 输 `2` → 提示「将添加:YPJ-2 前置」;Enter → `onAdd("i2")`(编号直达) |
| DA3 | 输 `前` → options 仅 YPJ-2;点选 + 「添加」→ `onAdd("i2")`(模糊过滤) |
| DA4 | 输 `99` + Enter → 提示「未找到 YPJ-99」,`onAdd` 0 次 |
| DA5 | 输 `7`(自身) → 提示「不能依赖自身」,`onAdd` 0 次 |
| DA6 | 输入非法(`abc-`)→ 提示「编号格式不对」 |
| DA7 | items 拉取 500 → 不抛、可输入(原 DA3 改写) |
| SB 新增 `ItemSidebar.test.tsx` 1 例 | `depCount=3,depBlockedCount=1` → 文案「依赖 3(⛔1)」;点击触发 `onGoDependencies`;`depCount=null` → 「—」 |
| E1 `web/e2e/item-dependency-add.spec.ts` | 详情页点右栏「依赖 N」→ 「依赖+清单」tab 内容可见(「加依赖」按钮在) |

比例门禁:分子 +8(DA1-DA7 改写 7 例,实际净值见 As-built;SB +1),分母 +1(E1),≥8:1 富余;`npm run ratio` 复核。

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-11-YPJ-425.md`(带 front matter):

1. 依赖 tab 点「加依赖」:下拉可输标题片段过滤(如「甘特」),选项文案 `YPJ-N 标题`;
2. 输入纯数字 `25` → 即时提示「将添加:YPJ-25 …」,回车 → 依赖出现,右栏计数 +1;
3. 输入 `YPJ-25` 全码 + 回车 → 同 2;
4. 输入不存在编号 `99999` + 回车 → 「未找到 YPJ-99999」,依赖不变;
5. 输入自身编号 → 「不能依赖自身」;
6. 右栏点「依赖 N(⛔M)」→ 跳到依赖+清单 tab;删一条依赖后右栏 N 同步减;
7. 全部依赖已完成的票:右栏只显示「依赖 N」(无 `⛔`)。

## ④ 开放决策清单

1. **M=0 时隐藏 `⛔0`**(§2.2):显示成「依赖 3(⛔0)」也可,改 `depSummary` 一行即可;按票面字面要求则去掉条件。
2. **选中后输入框回填标签文案**(F4):MUI 默认回填;若嫌与「编号直达」混读,可改 `disableClearable` + 保持原输入。本 spec 取 MUI 默认。
3. 命中后是否自动允许回车**直接**添加(不等「添加」按钮):本 spec 是;若想「回车只选中、按钮确认」,删 `onKeyDown` 分支。
4. 摘要行放在标签与关联之间(§2.2);若要求贴「信号」区底部,搬一处即可。

## 风险 / 架构破坏

无架构破坏:后端零改、无 schema、无新依赖(用已装 MUI)。外部可见变化 = 依赖录入交互 + 右栏新增一行。`DependenciesTab` 与依赖/checklist 数据流零改。

## ⑤ As-built(实现完成回填)

(pending)