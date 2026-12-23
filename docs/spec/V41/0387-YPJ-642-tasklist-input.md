# 0387 — YPJ-642:任务列表快捷输入 `- [ ]` 生效 + 复选框 aria-label 中文化

> 票:YPJ-642(V41,预估 5h,父 YPJ-627)。来源:YPJ-615 手测(真机 3001/8081,构建 `6ea75830`)发现的两处未满足项:spec 0385 §2.7 把 `- [ ] ` 列为快捷输入,实际不生效;TaskItem 复选框 `aria-label` 为英文。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | 仅描述编辑器(`web/app/p/[key]/i/[itemId]/.../DescriptionEditor.tsx` 用的 `descriptionExtensions`);无新页面/新按钮/CLI/api.http 变更 |
| 数据面 | **零 schema 与 API 变更**。产物仍是 Markdown(`- [ ] 甲` / `- [x] 乙`),库内形态与 615 一致;不新增字段 |
| 视图 | 键入 `- [ ] `/`- [x] ` 时由「普通无序列表 + 字面 `[ ]」变为任务列表(带复选框);只读渲染(MarkdownBody)无改动 |
| 可观测面 | 无新事件;切换产生的节点变化照旧走 `onUpdate` 序列化 → 既有 description 活动流 |
| 反向操作 | 一次 `undo` 可整体回退(单事务);不修规则则切票面「如实口径」路线(见 §4 否决备选) |

## 1. 需求与范围

**做什么**

1. `- [ ] ` / `- [x] `(以及 `* `、`1. ` 同形)在空段落键入 → 任务列表,`[x]` 落 `checked=true`;在**既有无序/有序列表项内**键入同样生效。
2. 复选框 `aria-label` 走 `web/lib/texts.ts` 外置中文文案(Tiptap `TaskItem.configure({ a11y: { checkboxLabel } })`)。

**非目标**

- 评论编辑器(YPJ-616 未落地,届时复用同一 `descriptionExtensions` 自动继承);
- 工具栏「任务列表」按钮行为(615 已交付,不受影响);
- 任务列表勾选态的其它 a11y 细节(键盘 Tab 序、焦点圈)——归 YPJ-617。

## 2. 设计

### 2.1 现状实证(探针,`createHeadlessEditor` + `handleTextInput` 真路径)

| 键入 | 结果(修前) |
|---|---|
| `[ ] `(空段落) | `taskList > taskItem` ✅(TaskItem 内置规则 `^\s*(\[([( \|x])?\])\s$` 直接命中段落) |
| `- ` | `bulletList > listItem > paragraph` ✅ |
| `- [ ] ` | ❌ `bulletList > listItem > paragraph` 文本 `[ ] ` 字面残留 —— `- ` 已在上一击把段落换成 `listItem`,此后 TaskItem 的 `wrappingInputRule` 要把 `listItem` 包成 `taskItem`,违反内容模型 → 规则放弃,字面留下 |
| `- [x] ` | ❌ 同上,D 探针实锤 |

### 2.2 修法:补一条「列表项内 → 整表转任务列表」的输入规则

`- ` 的转换先发生,无法「预知」后面要打 `[ ]`,所以不修改 BulletList 规则(否决备选见 §4)。改在**已处于列表项内**时补一条段落级规则:

```text
@tiptap/core Extension "taskListShortcut"(放在 TaskItem 之后注册)
  addInputRules → InputRule(find: /^\s*\[([ xX])\]\s$/)
    handler(state, match, range):
      当前段落父链里没有 listItem/bulletList|orderedList → return null(TaskItem 内置规则继续负责空段落场景)
      否则:
        tr = state.tr
        对该列表的每个 listItem:child 段落原样保留;首段若是本次命中的那一项 → 换成空段落(键入的 `[ ] ` 被消费)
        逐个包成 taskItem({ checked: 仅命中项取 match[1] !== " " })
        用 taskList 替换整个列表节点(replaceWith)
        光标放进命中项的段落开头(TextSelection),单事务 → 一次 undo 回退
```

- **只转换当前这一条列表**:`1. [ ] ` 与 `- [ ] ` 同路(两种列表名都接受),避免「有序列表里混任务项」的非法结构。
- 段落内已有文字时规则不命中(正则以 `^` 锚定文本块开头),普通文本里的 `[ ]` 不被误伤。
- 其它既有列表项:原段落保留、`checked=false`(它们本就来自 `- ` 键入,不是任务语义)。

### 2.3 复选框文案(中文外置)

`texts.ts` → `markdown.taskCheckbox`(函数式:勾选态 + 文本)拼出 `任务(已完成): <文本>` / `任务: <文本>` / `任务: 空任务项`;**不硬编码在扩展里**(AGENTS §代码与契约:用户可见/可访问文案中文优先且外置)。

### 2.4 代码落点

| 文件 | 改动 |
|---|---|
| `web/lib/content/descriptionEditor.ts` | 新增 `TaskListShortcut` 扩展 + 注册进 `descriptionExtensions`;`TaskItem.configure({ a11y })` |
| `web/lib/texts.ts` | `markdown.taskCheckbox` 文案 |
| `web/lib/content/descriptionEditor.test.ts` | 快捷输入矩阵加 `- [ ] ` / `- [x] ` / `1. [ ] ` 与「既有列表项内键入」;a11y 断言;undo 断言 |
| `web/e2e/description-editor.spec.ts` | 扩一段:真键盘 `- [ ] X` → 保存 → 只读区出现任务列表勾选框 |

### 2.5 手工测试用例(进票面验证清单)

| # | 前置 | 动作 | 期望 |
|---|---|---|---|
| C1 | dev(8081 + 本分支 web) | 空段落逐字键入 `- [ ] 甲`,回车再 `- [x] 乙` | 两行均成任务列表;首行未勾、次行已勾;无字面 `[ ]` 残留 |
| C2 | 同上 | 在上一行任务项内继续键入 `## ` 与 `> ` | 标题/引用在当前项内按 schema 正常生效或明确不生效,**无静默吞字** |
| C3 | 同上 | 对 C1 的结果按一次 Ctrl+Z | 整次转换回退到纯文本 `- [ ] 甲`,不留碎片 |

## 3. 验收

- 单测(`handleTextInput` 真路径):`- [ ] ` → `taskList+taskItem(checked=false)`;`- [x] ` → `checked=true`;`1. [ ] ` → 同上;既有 bullet 项内键入同样生效;一次 undo 回退。
- a11y:`aria-label` = 中文外置文案(勾选态区分)。
- e2e:真键盘键入 `- [ ] X` → 保存 → 只读区出现 `taskList` 复选框。
- 现有 615 用例全绿(无回归)。

## 4. 否决备选

| 备选 | 否决理由 |
|---|---|
| 改 spec 0385 §2.7 为「仅 `[ ] ` 在段落内生效」 | 用户可感知落差(`- [ ] ` 是最自然写法);票面明确要求优先修规则,如实口径仅作兜底 |
| 覆盖 BulletList 的 `- ` 规则做延迟判定 | 逐字输入没有前瞻,只能靠猜;且会让 `- ` 的既有行为偏离 StarterKit 口径 |
| 让 `listItem` 直接换类型为 `taskItem`(不换外层列表) | 内容模型不允许(`taskItem` 只能在 `taskList` 里),ProseMirror 会拒绝事务 |
## 5. As-built(2026-12-23)

**代码**

- `web/lib/content/descriptionEditor.ts`:`TaskListShortcut` 扩展(index 锚定的段落级 `InputRule`,`/^\s*\[([ xX])\]\s$/`),命中时单事务把整张 `bulletList`/`orderedList` 换成 `taskList`,命中项 `checked` 取 `match[1]`,`[ ] ` 文字随整表替换消失,光标落回命中项段落;`TaskItem.configure({ a11y: { checkboxLabel } })` 接外置文案。
- `web/lib/texts.ts`:`markdown.taskCheckbox(text, checked)` + `taskCheckboxEmpty`(「任务(已完成): X」/「任务: X」/「任务: 空任务项」)。

**实现要点(踩坑记录)**

1. Tiptap `InputRule.handler` 的类型签名是 `void | null`,**返回 Transaction 会被类型判红且运行时不派发**;要改的就是 Tiptap 传进来的 chainable `state.tr`(applyRule 里它就是将被 dispatch 的那笔事务),改完 `return` 即可。返回 `null` = 不接管,后续规则(TaskItem 内置)继续试 —— 这正是空段落 `[ ] ` 仍走内置规则的原因。
2. 转换必须**一次事务替换整张列表**:`taskItem` 只能在 `taskList` 里,单独换 `listItem` 类型会被 schema 拒绝;整表替换顺带让 `undo` 一步回退(单测锚定)。
3. 未命中项保留原段落、`checked=false`(它们来自 `- ` 键入,不是任务语义);`[x] ` 只对命中项生效。
4. 测试助手的 `type(e, "\n")` 是**字面换行**(走 `insertText`),不拆列表项;「既有列表项内」用例要 `$el.commands.splitListItem("listItem")` 才能造出新项 —— 这条坑已写进注释,避免下一个人重复踩。

**验证**

| 项 | 结果 |
|---|---|
| 单测 `lib/content/descriptionEditor.test.ts` | 52 例绿(其中 7 例本票新增:4 条快捷输入矩阵 / 既有列表项内 / undo 单事务 / a11y 文案) |
| 全量 `npx vitest run --coverage` | 1336 例绿;覆盖率摘要无阈值报警 |
| `tsc --noEmit` / `pnpm format:check` / `pnpm run ratio`(3007/186=16.17 ≥ 8.0) | 全绿 |
| e2e `npx playwright test e2e/description-editor.spec.ts`(本地实跑,8082 test 容器) | **19 passed**(本票新增 1 例:真键盘 `- [ ] 甲` → `ul[data-type=taskList]` + 中文 aria-label → 保存后只读区有勾选框) |

**偏差与已知限制**

- 规则只在「光标所在段落以 `[ ] ` 开头」时触发;`- 甲 [ ] ` 这类段中文字不解析(有意,避免误伤)。
- 有序列表 `1. [ ] ` 同样转任务列表(整表);列表内**同时**存在任务项与普通项的场景不存在(转换后全是 `taskItem`)。
- 唤起顺序依赖扩展注册顺序(Shortcut 在 TaskItem 之后):若把 TaskItem 挪到最后,内置规则会先吃掉匹配并失败,本规则仍会被试到(applyRule 逐条 trying),行为不变。
