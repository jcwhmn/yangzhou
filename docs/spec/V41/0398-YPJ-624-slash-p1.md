# 0398 —— YPJ-624 Slash P1:结构化/行内命令 + 参数界面

> 票:YPJ-624(M2-5,伞票 YPJ-628)· sprint:V41 Markdown 内容能力 · 作者:老大 · 2026-12-23
> 前置:M2-4(645 引擎 / 646 P0 命令,spec 0391 / 0393)已合;M2-6(648 模板命令组,spec 0394)已合。

## 1. 目的与范围

在既有 Slash 引擎(`web/lib/content/slashCommands.ts`)上补齐 P1 命令集与两处参数界面,不新增引擎机制。

**做**:`codeBlock` / `quote` / `table` / `divider` / `bold` / `italic` / `strike` / `inlineCode` 八条命令;表格行列参数;行内命令「选区包裹 / 无选区插占位并选中」;命令面板点按与键盘一致性;单测 + 组件测试 + e2e。

**不做(明确非目标)**:
- 「常用排序与最近使用(localStorage)」——票面标注「可选」,本 spec 不实现;要做另立票(涉及面板排序语义与跨 item 偏好存储)。
- 「标题级别选择子菜单」——646 已把 h1/h2/h3 落成三条独立命令(0393 §3.1 验收口径),级别选择已被覆盖;再叠一层子菜单是重复语义。**见 §5 决策 1,请人复核。**
- 评论编辑器(616)不挂面板的降级口径不变(0391 §3.4)。

## 2. 命令契约(注册表新增项,`builtinCommands`)

| id | label | aliases | build |
|---|---|---|---|
| `codeBlock` | 代码块 | `code`, `codeblock`, `daimakuai` | `toggleCodeBlock()` |
| `quote` | 引用 | `quote`, `yinyong` | `toggleBlockquote()` |
| `table` | 表格 | `table`, `biaoge` | 见 §3.1(参数 → `insertTable({rows, cols, withHeaderRow:true})`) |
| `divider` | 分隔线 | `hr`, `divider`, `fengexian` | `setHorizontalRule()` |
| `bold` | 粗体 | `b`, `bold`, `cuti` | 描边语义,见 §3.2 |
| `italic` | 斜体 | `i`, `italic`, `xieti` | 同上 |
| `strike` | 删除线 | `s`, `strike`, `shanchuxian` | 同上 |
| `inlineCode` | 行内代码 | `code`, `inlinecode`, `hangneidaima` | 同上 |

> 别名唯一性:`codeBlock` 与 `inlineCode` 都用 `code` 会双命中,`filterCommands` 前缀匹配下 activeIndex 0 不可预期。**裁决:`code` 归 `inlineCode`**(行内更常用),`codeBlock` 只用 `codeblock`。已有 646 的三条 `biaoti*` 不冲突。

## 3. 语义

### 3.1 表格参数(默认 3×3)

- 执行 `table` 时弹**阻塞式输入框**(`window.prompt`,与 615/0393 §6 D1 的链接命令同款,键鼠可达、关闭即回编辑器焦点):`行x列`,空输入/取消 → 只删触发串不插入(0393 §6 D1 同口径)。
- 解析纯函数 `parseTableSize(input)`:`"3x3"` → `{rows:3, cols:3}`,先行后列;接受 `x`/`×`/`X` 与两侧空格;任一侧非 1–20 整数 → `null`(调用方 `window.alert` 提示后不插入)。
- 插入用 `withHeaderRow: true`(Markdown 表格必须表头行才能往返,0389 已确立「表格需行 + 分隔行同时在场」)。

### 3.2 行内命令:选区包裹 / 无选区插占位并选中

| 状态 | 行为 |
|---|---|
| 选区非空 | `toggleMark` 包裹选区(`toggleBold/toggleItalic/toggleStrike/toggleCode`) |
| 无选区 | 插入占位词(`粗体`/`斜体`/`删除线`/`代码`)并**选中该占位**,同时打上 mark → 用户直接键入即替换 |
| 空段落且已开 mark 再执行 | 走 toggle 反向(ProseMirror 原生语义,不特判) |

占位词与文案进 `texts.ts`(`markdown.slashPlaceholder*`),不入组件字面量。

### 3.3 与既有机制的关系

- 执行仍走 `executeSlash`(先删触发串再 build,单事务 → 一次 undo 全退;`view.focus()` 恢复焦点),不新增执行路径。
- 面板点按仍靠 `onMouseDown preventDefault`(A175),继续复用 SlashMenu 现有实现。
- 命令产物不引入新 Markdown 语义,全部落在 0389 的往返夹具范围内(粗斜删代码块引用分隔线表格均为 CommonMark/GFM 既有节点)。

## 4. 切片(垂直切,各自可验证绿)

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 | 八条命令注册 + `parseTableSize` + 行内占位纯函数(把「选区判定 → 三型」抽成 `inlineBehavior(hasSelection)` 供直测)+ texts 文案 | `vitest`:`slashCommands.test.ts` 新增用例(注册表唯一别名、表格参数真值表、行内三型) |
| S2 | 组件/键盘:`SlashMenu.test.tsx` 断言新命令在面板中可点、表格命令走 prompt 后插入表、行内命令后焦点回编辑器 | `vitest` 组件测 |
| S3 | e2e:`web/e2e/slash-commands.spec.ts` 增一条「表格命令 → 3x3 表头 3 列」与「行内粗体无选区插占位后键入替换」 | `e2e:web/e2e/slash-commands.spec.ts` |

交付口径:三切片全绿 → `move QA`,验证清单列 `e2e:web/e2e/slash-commands.spec.ts`。

## 5. 开放决策(请人复核)

1. **标题级别选择不做子菜单**:646 已交付 h1/h2/h3 三条独立命令,票面「(1–3 级子菜单/弹窗)」为 P1 原始设想,现被 P0 实现覆盖。若仍要求「输入 `/标题` 后弹级别选择」,需把三条命令合并成一条带参数命令(会改变 646 的已验收交互与 e2e),属**已发布语义变更** → 需你拍板,不在本票默认范围。
2. **表格参数用阻塞 prompt 而非 MUI 网格浮层**:理由=与 link 命令一致(0393 §6 D1)、键盘可达 + 焦点恢复天然满足、代码量最小。若要求「3×3 可视化网格选择」,另立 UI 票。
3. **「常用排序与最近使用」不做**(票面标可选)。

## 6. 验收标准(对齐票面)

- [ ] 全部 P1 命令往返:命令执行后序列化出的 Markdown 能经 `markdownToHtml` 往返一致(黄金夹具沿用 0389/0393 口径,补齐 8 条命令各一例)。
- [ ] 配置界面(表格)键盘可达、执行后焦点回编辑器。
- [ ] 面板点按与键盘 Enter 结果一致(A175 回归)。
- [ ] 单测 + 组件测 + e2e 全绿;`tsc`、`prettier --check` 绿。

## 7. 影响面

```
web/lib/content/slashCommands.ts              + 8 命令 + parseTableSize + 行内占位执行器
web/lib/content/slashCommands.test.ts         + 用例
web/lib/texts.ts                              + 占位词/表格参数提示文案
web/app/p/[key]/i/[itemId]/components/description/SlashMenu.test.tsx   + 面板含新命令/点按
web/e2e/slash-commands.spec.ts                + 两条 e2e
```