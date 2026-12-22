# 0385 — YPJ-615:M2-1 Description 混合编辑器(Tiptap 3.35.3,形态 A 编辑/预览分离)

> 票:YPJ-615(V41 Markdown 内容能力,预估 72h,父 YPJ-627)。来源:可行性 §5 M2-1;依赖 M0-2 选型(spike 0372)、M1-2 渲染(0378)、往返夹具(0379)、纯文本切换(0383)。
>
> 需求真相源:SRS §6(编辑契约 11 条)、§10.2(阶段 2 验收);选型与坑:0372 §5.1–§5.3。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | 仅**详情页描述区**(`/p/<key>/i/<itemId>` 主列);工具栏/S 键不新增页面级入口;无 CLI/api.http 变更 |
| 数据面 | **零 schema 变更**:描述仍写 `item.description`(Markdown 源文本),保存走既有 `PATCH /api/items/{id}`。序列化产物与用户输入形态不同(P3 表格对齐空格)→ 会产生一条活动流 diff,不额外规范化(D22 服务端只校验不重写) |
| 视图 | 详情页描述区由「可编辑 TextField + 只读渲染」改为「只读渲染 + 编辑按钮」;编辑态替换为编辑器;640 纯文本开关只读态保留、编辑态隐藏。看板/甘特/通知/搜索**无变化** |
| 可观测面 | 保存成功后的活动日志/组时间线走既有 description 变更路径(spec 0348/062 设施),本票不新增事件类型 |
| 反向操作 | 取消 = 回滚到 `item.description`(仅描述;标题等其它字段不回滚,既有语义);保存失败**不退出编辑**、内容零丢失;编辑器崩溃/加载失败回退 TextField 且内容保留(SRS §6.6/§6.8/§6.9) |

## 1. 需求与范围

**做什么**(票面 + SRS §6):动态导入编辑器;工具栏(粗/斜/删除线/三级标题/无序·有序·任务列表/链接/行内代码/代码块/引用/表格/分割线);Markdown 快捷输入;粘贴 Markdown/HTML 清洗;Enter/Shift+Enter 语义;撤销重做;保存序列化为 Markdown;保留 `saveBasics` 与附件上传;加载失败回退现有 TextField。

**非目标**:

- 评论编辑器 + IME Enter 判定(YPJ-616);草稿/离线/崩溃后重进恢复(YPJ-633);Slash 面板(YPJ-628);提及/引用/内联图(YPJ-629)
- 纯文本开关本身的改动(0378 已交付);移动端表格编辑(D7 明确不要求)
- 图片外链、附件内联渲染(D4 明确禁止)
- 表格单元格合并/拆分(本期不做)

## 2. 设计

### 2.1 形态与状态(状态 × 动作真值表)

形态 **A(编辑/预览分离)** 已由用户拍板。页面新增两个状态:`editing: boolean`、`descBroken: boolean`(编辑器加载/崩溃);**`description` 单一状态**既是只读渲染源,也是编辑态工作值(编辑器 `onUpdate` → `setDescription(md)`),不引入第二份草稿状态。

| # | 状态 | 动作 | 行为 |
|---|---|---|---|
| T1 | 只读 | 点「编辑」 | 动态 import 编辑器;期间渲染区位置显示 `Skeleton`;成功后载入 `description`,`focus('end')` |
| T2 | 只读 | 点「按纯文本查看」 | 640 行为不变(MarkdownBody `plainText`) |
| T3 | 只读 | 点主列「保存」 | 既有 `saveBasics()` 行为不变 |
| T4 | 编辑 | 键入/工具栏/快捷输入 | 编辑器事务;`onUpdate` 序列化 Markdown 写回 `description` 状态 |
| T5 | 编辑 | 点「保存」 | 调 `saveBasics()`,**成功才退出编辑**;失败停留原地,顶部 error 可见,内容不丢 |
| T6 | 编辑 | 点「取消」 | 与 `item.description` 相同 → 直接退出;不同 → `confirm("放弃未保存的修改?")`,确认则 `description` 回滚 `item.description ?? ""` 并退出,取消则继续编辑 |
| T7 | 编辑 | 点「按纯文本查看」 | 按钮**隐藏**(预览态专属) |
| T8 | 编辑 | 标题/状态等其它字段已改后按「取消」 | 仅描述回滚;其它字段改动保留(既有语义,不新增回滚) |
| T9 | 编辑 | 编辑器崩溃或 chunk 加载失败 | ErrorBoundary 捕获 → `descBroken=true` → TextField(原文,多行)+ 提示「编辑器加载失败,已回退纯文本」;保存/取消同编辑态 |
| T10 | 回退 | 点「取消」 | 按 T6 处理(TextField 的值同样在 `description`) |
| T11 | 编辑 | 点「保存」且 `estInvalid`(预估半截) | 既有逻辑:保存按钮已 `disabled`,不退出 |
| T12 | 任意 | 编辑器首次加载中 | 渲染区 `Skeleton height≈240`,保存/取消按钮仍在但保存无意义(沿用 `saving` 锁,不额外禁用) |

**保存退出信号**:`patchBasicsAndTimeline` 现在吞异常返回 void → 末尾 `return true`,catch 里 `return false`;`saveBasics` 透传。调用方忽略返回值不受影响(2 行改动,不加新状态)。

### 2.2 页面示意图(ASCII,贴合实况)

只读态(现 640 之后的样子 + 编辑按钮):

```
┌ 描述 ─────────────────────────────────────────────┐
│                            [编辑] [按纯文本查看]  │
│  ## 标题                                          │
│  正文段落 **粗体** …                              │
└───────────────────────────────────────────────────┘
[保存] [上传附件] 已保存        [删除 item]
```

编辑态(渲染区整体替换;TextField 不再出现):

```
┌ 描述 ─────────────────────────────────────────────┐
│ [B][I][S][`][H1][H2][H3][•][1.][☑][🔗][❝][</>][▦][─][↶][↷] │ ← 工具栏(可换行)
│ ┌───────────────────────────────────────────────┐ │
│ │ 正文…(可编辑,min-height 240,自身滚动)     │ │
│ │ ▦ 表格选中时上方浮出:行列增删/移列/表头     │ │
│ └───────────────────────────────────────────────┘ │
│                                        [取消]     │
└───────────────────────────────────────────────────┘
[保存] [上传附件]        [删除 item]   ← 「保存」即 T5
```

回退态:`TextField(multiline, value=description)` + 一行 `Typography color="warning"` 提示;无工具栏。

### 2.3 组件与文件(代码级修改清单)

| 文件 | 改动 |
|---|---|
| `web/package.json` / `pnpm-lock.yaml` | 新增依赖(§2.4 清单,全部锁死版本) |
| `web/app/p/[key]/i/[itemId]/components/description/editorExtensions.ts`(新) | **唯一扩展清单真相源** + `createHeadlessEditor()`(测试用,无 React)。StarterKit(`heading.levels:[1,2,3]`、`link`、`codeBlock`、`horizontalRule`、`undoRedo`)+ `Markdown` + `TableKit` + `TaskList`/`TaskItem`,S2 另配 `transformPastedHTML` |
| `…/description/DescriptionEditor.tsx`(新,默认导出,仅被 `next/dynamic` 载入) | `useEditor` 挂载 + 工具栏 + `onUpdate` 回传 Markdown + S2/S3 接线;文件内局部 `EditorBoundary`(8 行 class,与 MarkdownBody 内同名边界同形,不抽公共组件以免动 0378 已验代码) |
| `…/description/TableControls.tsx`(新,仅 S3) | 表格浮动控件(`@floating-ui/dom` 定位 + MUI Portal) |
| `web/app/p/[key]/i/[itemId]/page.tsx` | 描述区:删掉常驻 TextField → 只读渲染 + 「编辑」;编辑态挂 `dynamic(DescriptionEditor,{ssr:false})`;保存/取消/回退接线;`patchBasicsAndTimeline` 加返回值 |
| `web/lib/texts.ts` | `t.markdown` 下新增:`edit`/`cancel`/`discardConfirm`/`editorFallback`/工具栏 aria 文案。**中文外置**,不写字面量 |
| `web/components/MarkdownBody.tsx` | **不改** |
| `web/e2e/description-editor.spec.ts`(新) | §4.2 |
| `docs/testing/manual-cases/2026-12-22-YPJ-615.md`(新) | §4.3 |

### 2.4 依赖与版本(0372 §5.3 锁定,不做 `^` 漂移)

```
@tiptap/core @tiptap/pm @tiptap/markdown @tiptap/starter-kit @tiptap/react 3.35.3
@tiptap/extension-table 3.35.3 · @tiptap/extension-list 3.35.3 · @floating-ui/dom ^1.8
```

**不装**:`@tiptap/suggestion`(Slash 属 628)、`@tiptap/extension-*` 中 StarterKit 已含的包。全部 MIT。
`@tiptap/pm` 为显式 peer(避免 hoist 抖动);`@tiptap/react` 支持 React 19(0372 §5.1 第 5 问)。

### 2.5 往返与序列化

- 载入:`editor.commands.setContent(md, { contentType: "markdown" })`;保存:`editor.getMarkdown()`。
- **G1–G6 黄金夹具复用 `web/lib/content/roundtripFixtures.ts`**(不复制文本,直接 import;漂移即测试红)。
- 断言**按语义不按字符**(P3 表格对齐空格会补):用 `createHeadlessEditor()` 载入 → `getMarkdown()` → 再用同一扩展重载 → 比 **doc JSON** 与**节点统计**(heading 级别/列表层级/任务勾选态/表格行列/代码块语言/引用/链接 href/删除线 mark)一致;再断言二次往返 `md2 === md1`(幂等)。
- 原始 HTML(D5):Markdown 里的 `<branch>` 载入后为文本节点,序列化回 `&lt;branch&gt;` 或字面 `<branch>` 均可,断言「不丢字、渲染侧不执行」。渲染侧行为由 0378/0379 覆盖,本票只断言**编辑器不吞字**。
- `####` 及更深(服务端已拒,防御):载入不得崩;若 Tiptap 在 `levels:[1,2,3]` 下把 level 4 静默落为 h1,则在 `setContent` 前加幂等降级(`行首 #{4,} → ###`)。实现时实锤,结果记 As-built。
- 空内容:`getMarkdown()` 返回 `""`/`"<p></p>"` 之一 → 保存时统一按 `description || null` 既有口径(空串 → `null`),不新增判断。

### 2.6 工具栏映射

| 按钮(aria-label) | 命令 / 扩展 |
|---|---|
| 粗体 / 斜体 / 删除线 | `toggleBold` / `toggleItalic` / `toggleStrike`(StarterKit) |
| 行内代码 | `toggleCode` |
| H1/H2/H3 | `toggleHeading({level})`(再点回段落) |
| 无序 / 有序 / 任务列表 | `toggleBulletList` / `toggleOrderedList` / `toggleTaskList`(`extension-list`) |
| 链接 | `window.prompt("链接地址(仅 http/https)")` → 协议校验(http/https 之外不插入)→ 有选区 `setLink`,无选区 `insertContent(text=url).extendMarkRange('link').setLink({href})` |
| 引用 / 代码块 / 分割线 | `toggleBlockquote` / `toggleCodeBlock` / `setHorizontalRule` |
| 表格 | `insertTable({rows:3, cols:3, withHeaderRow:true})`(默认 3×3,SRS §7.3) |
| 撤销 / 重做 | `undo` / `redo`(StarterKit undoRedo);`aria-pressed` 反映 `isActive` |

按钮统一 `size="small"` + `ToggleButton`,激活态 `aria-pressed`;工具栏 `flexWrap:"wrap"`,图标用 `@mui/icons-material`(已装)。

### 2.7 快捷输入 / Enter / 撤销(P5 口径)

- 快捷输入规则由 StarterKit 输入规则提供(`## `、`- `、`1. `、`> `、```` ``` ````、`- [ ] ` / `[x] `)。**验证只能走真实输入入口**:`view.someProp("handleTextInput", f => f(view, from, to, ch))` 逐字注入(0372 P5 实证:`insertContent` 不触发输入规则);真键盘路径归 e2e。
- Enter = 新段落(默认)、Shift+Enter = 硬换行(`HardBreak`,StarterKit 已含);**描述区 Enter 不发送任何东西**(发送语义属评论,616)。
- 撤销/重做 = StarterKit `undoRedo`;快捷输入产生的转换可被一次 undo 撤销(单测断言)。

### 2.8 粘贴(S2)

- **HTML 结构清洗**:Tiptap schema 天然剥离 `style/class/id/on*/meta/iframe/script`,只留 schema 内节点(0372 §5.1 第 4 问已实证,不自建清洗器)。唯一额外处理:标题封顶 → `editorProps.transformPastedHTML = html => html.replace(/<(\/?)h[4-6]\b/gi, "<$1h3")`(纯字符串,不引包)。
- **Markdown 文本粘贴**:Tiptap 默认按纯文本插入(不自动解析为结构)——**本期接受**(SRS 未要求解析粘贴文本;是否会带来「粘 Markdown 显示成源码」观感问题列入开放项)。
- **文件/图片粘贴**:`editorProps.handlePaste`:若 `clipboardData.files.length > 0` → `preventDefault` + 调用传入的 `onPasteFiles(files)`(页面复用既有 `handleDescFiles`,S2 不改 upload 链路)→ 返回 `true` 吃掉事件。
- 测试走真实事件:构造 `ClipboardEvent` 并 `Object.defineProperty(e,"clipboardData",{value:{getData:()=>html, files}})`,`editor.view.dom.dispatchEvent(paste)`,断言 doc JSON。

### 2.9 表格浮动控件(S3)

光标落在表格内 → 表格上方浮出横条(`computePosition(tableEl, floatingEl, {placement:"top-start"})`,滚动/resize 重算;`nodeDOM(pos)` 定位表格元素):

| 控件 | 命令 |
|---|---|
| 上方插入行 / 下方插入行 | `addRowBefore` / `addRowAfter` |
| 左侧插入列 / 右侧插入列 | `addColumnBefore` / `addColumnAfter` |
| 删除行 / 删除列 | `deleteRow` / `deleteColumn` |
| 左移列 / 右移列 | **自建事务**:交换相邻列全部单元格(markdown 序列化后列序变化,单测按 doc JSON 断言) |
| 表头切换 | `toggleHeaderRow` |
| 删除表格 | `deleteTable` |

每个按钮 `aria-label` 中文外置 + `Tooltip`;键盘可 Tab 到达;移动端不要求(D7)。

### 2.10 加载 / 回退

```
page.tsx:
const DescriptionEditor = dynamic(() => import("./components/description/DescriptionEditor"), { ssr: false, loading: () => <Skeleton variant="rounded" height={240} /> });
{editing ? <EditorBoundary onError={() => setDescBroken(true)} fallback={<TextField multiline .../>}>...</EditorBoundary> : <MarkdownBody .../>}
```

- `ssr:false` 保证 Tiptap/ProseMirror 不进首屏包与 SSR(0372 §5.1 第 5 问:编辑器包 166.5 KB gzip,详情页首屏必须隔离)。
- `descBroken` 一旦置真,本页**不再重试**载入(避免闪回崩溃循环);刷新页面可重试。
- ErrorBoundary 必须在**同一文件**内定义(类组件),包住动态组件与其子树。

### 2.11 a11y 与文案

- 工具栏 `role="toolbar" aria-label="描述格式"`,按钮 `aria-label` + `aria-pressed`;编辑器区 `aria-label="描述"`。
- 纯文本回退 `TextField` 保留 label;错误提示 `role="alert"`。
- 所有新增可见文案进 `web/lib/texts.ts`(AGENTS §代码与契约)。

## 3. 切片与验收点(垂直切片,各自可独立 merge)

**S1 核心(默认交付)**:依赖 + `editorExtensions.ts` + `DescriptionEditor.tsx`(工具栏、撤销、Enter 语义、链接、表格插入)+ 页面接线(编辑/取消/保存/回退/Skeleton)+ G1–G6 & XSS 载入单测 + 组件行为测试(编辑态渲染、取消回滚、保存退出、回退)+ e2e 骨架 + 首屏包对比证据。

**S2 粘贴与快捷输入**:`transformPastedHTML` + 文件/图片粘贴 → `handleDescFiles` + 快捷输入真路径单测(`handleTextInput`,P5)+ 粘贴清洗单测(含 h4–h6→h3)。

**S3 表格控件**:`TableControls.tsx` + 移列事务 + a11y 断言 + e2e 表格操作段。

**每片验证绿**:`npx tsc --noEmit` 0 错 + `npm test` 全绿(覆盖率组不降) + `npm run format:check` + `node --test scripts/visual-lint.test.mjs` + 就地 commit(消息带 YPJ-615 与绿点说明)。S1 额外:`next build` 前后对比 `/p/[key]/i/[itemId]` 的 First Load JS(记录两个数字进 As-built);`main..本分支` 祖先链自查。

## 4. 测试矩阵

### 4.1 单测(vitest + jsdom)

| 用例 | 断言 |
|---|---|
| G1–G6 载入/序列化往返 | doc JSON 语义等价 + 二次往返幂等(§2.5) |
| X1–X8 载入不执行 | doc JSON 无 `script`/`iframe`/`img`;`javascript:` 链接不生成 link mark |
| `####` 防御载入 | 不抛错,不丢文字(实际落级别记 As-built) |
| 快捷输入 P5 | `handleTextInput` 逐字:`## `/`- `/`1. `/`> `/```` ``` ````/`- [ ] ` → 对应节点类型;`undo` 可回退 |
| 工具栏 | 每按钮点击后 `isActive`/doc JSON 变化(表格插 3×3、分割线、引用、代码块) |
| 链接协议 | `javascript:` 被拒;`https://` 生效 |
| 粘贴 HTML | `<h4>`→h3;`<script>`/`<img onerror>`/`<iframe>`/`<div onclick>` 消失;`<b>/列表/表格` 保留 |
| 粘贴文件 | `handlePaste` 收到 files → `onPasteFiles` 被调 1 次,doc 不变 |
| 移列(S3) | 3 列表换 1↔2 后 doc JSON 列序正确 |
| 页面组件行为 | 点编辑 → 编辑器挂载(动态组件 mock);取消脏 → confirm 拒绝则留在编辑、接受则回滚;保存成功 → 退出编辑 1 次;保存失败(mock reject)→ 停留且有 error;ErrorBoundary fallback → TextField 出现且值=description |

**jsdom 环境注意**:ProseMirror `EditorView` 需要 `Range.prototype.getClientRects/getBoundingClientRect` 与 `elementFromPoint` 兜底(0372 spike 已验证同样引导脚本可跑;若缺,追加**测试目录内**的 `testEnv.ts` stub,不改全局 `test-setup.ts`)。

### 4.2 e2e(`web/e2e/description-editor.spec.ts`,S1 建骨架、S2/S3 扩段;只打 8082,由 QA 跑)

1. 建 item → 点「编辑」→ 输入 `## 标题` + 正文 → 保存 → **只读区 DOM 出现 `h2`/`strong`,无 `textarea`**;刷新后仍在(服务端已存)。
2. 工具栏:粗体/列表/表格插入 → 保存 → 渲染区出现 `strong`/`ul`/`table`。
3. 取消:改文本 → 取消 → confirm → 只读区恢复原文(DB 未变)。
4. 回退:拦截编辑器 chunk(`page.route` 中止 `_next/static/chunks/*` 中编辑器块)→ 点编辑 → TextField 出现 + 提示行。

### 4.3 手工用例

落 `docs/testing/manual-cases/2026-12-22-YPJ-615.md`(头四行 item/spec/date/tags),条目进票面验证清单;核心 4 条:真键盘快捷输入(中文/英文输入法)、Word/Notion 粘贴观感、表格控件逐项、编辑器 chunk 阻断回退。

## 5. 风险与开放项

- **已知限制:CJK 紧贴 `**` 的加粗边界(YPJ-644,spec 0390)** —— 对「紧贴中文、以内侧标点开头」的段落加粗,序列化产出非 left-flanking 的 `**`(例:`改为**"简谱 + 孔位标注"横排流动谱**（类似）`),CommonMark 不解析 → 再载入变成字面 `**`,再序列化多出反斜杠转义(此后为不动点)。机制 = CommonMark flanking 规则,Obsidian/micromark 同结论,**不是渲染缺陷**。用户 2026-12-23 拍板:不修(不改序列化补空格、不把 CJK 当标点),夹具 `CJK_FLANKING` 锁住行为,手测手册明写期望(字面 `**`)。想改需另开观感票。

- **待用户拍板(2 条)**:
  1. **编辑入口位置**:默认放渲染区右上角、与「按纯文本查看」并列(`[编辑] [按纯文本查看]`);备选 = 渲染区 hover 浮出小按钮。默认方案不加 hover 依赖。
  2. **取消时的脏确认**:默认 `confirm("放弃未保存的修改?")`(与既有删票 `confirm` 同风格);备选 = 取消即丢弃不确认(依赖 633 的草稿兜底,但 633 未交付前等于丢内容)。
- **`description` 状态单点时序**:编辑器 `onUpdate` → `setDescription` 依赖 React 事件批处理;点「保存」读到的必定是最后一次键入值(同一点击事件内不重排)。若 e2e 暴露竞态,退路是 `useRef` 兜底(不加接口)。
- **保存走全量 PATCH**:`saveBasics` 会连带 title/日期/预估提交(既有行为);编辑态下若其它字段半截非法,`estInvalid` 已拦保存(保存按钮 disabled),不新增门。
- **Markdown 文本粘贴显示为源码**:Tiptap 默认不解析粘贴的 Markdown 纯文本;SRS 未要求,列入候选池(如需,`handlePaste` 读 `text/markdown` → `setContent` 插入,same-ticket 后续可做)。
- **P3 对齐空格**:首次保存含表格的描述会产出一次「仅空格」活动 diff;不规范化(D22)。
- **表格移列**无内置命令,自建事务需覆盖表头/合并单元格(合并本期不做,故只交换 `cell` 节点数组)。
- **深色主题/移动端**:表格控件与工具栏在窄屏可换行,不做横向方案(D7)。

## 6. 环境红线(实施时)

- 前端命令只在 `web/` 下跑;真机验证用 8081 dev(3001 web)+ 注入 `localStorage['yz-token']`,**收工 `yz use http://localhost:8080`**。
- 自动化只打 8082;Playwright 版本/浏览器缓存不动(1.65.0 ↔ chromium 1254)。
- `pnpm install` 后核对 lockfile 只有 §2.4 的包;worktree 首次验证前必装。
## 7. As-built(S1,2026-12-22)

**依赖实装**:`@tiptap/{core,pm,markdown,starter-kit,react,extension-table,extension-list}@3.35.3` + `@floating-ui/dom@1.8.1`(§2.4 全中;`pnpm add` 一次装齐 53 个包,未装 `suggestion`)。StarterKit 3.35.3 实含 link/underline/undoRedo,无需单独装。

**与 §2 设计的差异实锤**(均以探针先行,不靠文档假设):

1. **原始 HTML 清洗范围比 §2.8 宽**:原计划只在粘贴链上做 `h4–h6→h3`;实锤 Marked 在 `setContent(markdown)` 阶段就会**吞掉**原始 HTML——`<script>`/`<style>` 连内容整段丢(内容真的没了),块级裸标签丢标签文本。若不拦,用户进编辑再保存 = 静默删正文。故新增 `escapeRawHtml()`:围栏代码块**之外**把裸标签尖括号转义(`<https://…>`/`<mailto:…>` 自动链接豁免),与 0378 渲染侧 `remarkRehypeOptions` 补丁**同口径**。`h4+` 不需要额外降级:Schema `levels:[1,2,3]` 下 `#### 四级` 直接落为段落且不丢字(实测)。
2. **非 http(s) 链接在载入时降级为纯文本**(`stripUnsafeLinks`):Markdown 解析绕过了 Link 扩展的 URI 校验,`[x](javascript:alert(1))` 会原样变成 link mark 并被回写落库;渲染侧本就不给 href,故编辑器侧同样降级(只删 mark 不删文字)。清洗事务带 `preventUpdate`,**不算一次编辑**、不把页面状态改脏(单测断言 onUpdate 未触发)。
3. **`setContent` 的 `emitUpdate` 默认 true**(v3 类型注释),载入必须显式传 `false`,否则挂载即把页面 `description` 标记为脏。
4. **首屏包实测**(`next build` + 路由 client-reference-manifest 逐 chunk 求和):

   | 版本 | 路由首屏 client chunks | raw | gzip |
   |---|---|---|---|
   | main(基线) | 36 | 1508.7 KB | **483.6 KB** |
   | 本分支 | 36 | 1518.5 KB | **485.7 KB**(+2.1 KB = 页面接线与文案) |
   | 编辑器 chunk `1ucd9hkym5vis.js` | — | 513.2 KB | **161.4 KB(不在首屏集合内)** |

5. **Ctrl/Cmd+Enter 保存(SRS §6.3)** 已在编辑器 `handleKeyDown` 实现(组件测试覆盖)。
6. **e2e 回退用例改手工**:§4.2 第 4 条原想用 `page.route` 中止编辑器 chunk,但 chunk 名是哈希、无法稳定定位;回退路径由手测 C3(F12 阻断)覆盖,不打特化的 e2e。
7. **组件测试用 `@tiptap/react` + jsdom 直接挂载成功**(无需任何 Range/elementFromPoint stub);快捷输入按 P5 走 `view.someProp("handleTextInput")`,与真机路径同源。
8. **可视化细节**:MUI 图标库无 `FormatH1/H2/H3`,标题按钮改用文字 `H1/H2/H3`;禁用态 Tooltip 需 `span` 包装(否则 MUI 告警)。

**S1 验证绿**:`npx tsc --noEmit` 0 错;`npm test` **1317 例全绿**(新增 50:lib 41 + 组件 9),覆盖率门禁通过;`node --test scripts/visual-lint.test.mjs` 6/6;`npm run build` 成功;`prettier` 已格式化。e2e 3 例已建未跑(QA 主场)。

### S2 As-built(粘贴与附件)

- 实现:`transformPastedHTML` 做 `h4–h6→h3` 封顶(字符串替换,不引包);`handlePaste` 拦文件/图片 → `onPasteFiles(files)` → 页面 `handleDescFiles` 直传 item 级附件(不动 514 上传链路)。
- 实锤:粘贴 `<h4>/<script>/<iframe>/<img onerror>/<meta>/style/class/on*` → 文档只留 schema 内节点,h4 落 h3,script/img/meta 全无;`<table>` 的 `style="min-width:25px"` 是 ProseMirror 自己补的,不属污染。
- 快捷输入(§2.7)的 P5 真路径单测**已在 S1 随扩展一起交付**(`handleTextInput` 逐字注入),S2 未重复造。
- 验证绿:`tsc` 0 错;`npm test` 1319 例;visual-lint 6/6。

### S3 As-built(表格浮动控件)

- `findTableElement(editor)`:按选区向上找 table 节点 → `view.nodeDOM()`;prosemirror-tables 外包 `.tableWrapper` div,取里层 `<table>` 定位(实锤:nodeDOM 返回 DIV)。
- `moveColumn(editor, ±1)`:Tiptap 无内置命令,**逐行整行重建**交换两格(表头 ↔ 正文类型不一致时不换,避免破 schema);换完用 `TextSelection.create` 把光标放到同一格的新列(整行 replace 会让原选区失效,不重置则第二次连点移列无效——单测实锤)。序列化后列序正确。
- 控件:10 个图标按钮(`role="toolbar"` + 中文 `aria-label` + Tooltip),`@floating-ui/dom` `computePosition(placement:"top-start")` + `offset/flip/shift`,滚动/resize 重算;`ResizeObserver` 缺失时(jsdom)退化为一次性定位;定位失败 `catch` 掉,浮条留屏外,不影响编辑。
- jsdom 补桩两处(仅测试文件内,不污染全局):`Element/Range.prototype.getClientRects`(floating-ui + ProseMirror `scrollToSelection` 都要)。
- 首屏包未变:36 chunks,final 485.9 KB gzip(§7 的 485.7 → 485.9 = 表格控件仍在编辑器异步 chunk 内,S3 未进首屏)。
- 验证绿:`tsc` 0 错;`npm test` **1328 例**(新增 9:S1 41+9、S2 +2、S3 单测 4 + 组件 5);visual-lint 6/6;`format:check` 全绿;`next build` 过。e2e 现 4 例(编辑保存/工具栏表格/取消/粘贴/表格控件),未跑(QA 主场)。

### 真机验证(dev 8081 + next dev 3010,2026-12-22)

探针:临时项目 P615 + 一个 item(含 h2/表格/任务列表),验完已删(204)。

| 路径 | 结果 |
|---|---|
| 载入存量 Markdown | 编辑器内 h2/表格/任务列表齐全,与只读渲染一致 |
| 真键盘快捷输入 | `## ` 逐字键入 → 即时变 H2(Chrome 真机,P5 口径成立) |
| 表格浮动控件 | 浮条位于表格上方 4px(见下方缺陷 1);「下方插入行」行数 2→3;「右移列」表头变 `列B 列A` |
| 保存(主列按钮) | 编辑器退出、只读区出现两个 h2;库里 Markdown 列序/新增行/任务列表全对(逐字比对) |
| Ctrl+Enter | 保存并退出编辑,粘贴内容落库 |
| 取消(脏) | 弹 `confirm`,接受 → 退出且回滚到保存前原文("被丢弃的文字"不出现) |
| 粘贴 HTML | `<h4>`→h3、粗体保留、`<script>`/`<img onerror>` 未进文档 |
| 640 纯文本开关 | 切「按纯文本查看」无语义标签、切回恢复 h2(无回归) |

**真机暴露并已修的三处观感/定位缺陷**(单测测不出,记下来防回退):

1. **浮条压在表格上**:`computePosition` 未传 `strategy:"fixed"` 而浮层是 `position:fixed`,坐标基准不符 → 偏 30px 盖住首行;同时表格随内容重排后不重算。修:加 `strategy:"fixed"` + 由父组件传 `revision`(每次 update/selectionUpdate +1)触发重算。
2. **编辑器内表格被压成 72px 宽**(`colgroup` 的 `min-width:25px` 生效):修 `& table { width:100%; tableLayout:auto }` + 单元格 `minWidth:80` + `.tableWrapper` 横向滚动。
3. **任务列表渲染成「项目符号 + 换行复选框」**:Tiptap 输出 `li > label + div > p`,修 `ul[data-type=taskList]` 为 flex、去项目符号、`li > div > p` 归零外边距。

### 返工 1(QA 打回,2026-12-22)

QA Runner 判定 `通过 13/18`,我这条 e2e 全红:**strict mode violation**——`getByRole("button",{name:"编辑"})` 同时命中描述区「编辑」与右侧栏「标签」区的「编辑」(`labelsEdit`,`LabelsSection.tsx:83`)。

修:描述区编辑按钮加 `data-testid="desc-edit"`(e2e 用 testid 定位,不再靠文案撞车);e2e 5 例改用它。

**这次实跑了 e2e**(打 8082 test 容器,`web/` 下 `npx playwright test e2e/description-editor.spec.ts`):**18 passed**(本文件 5 + auth 依赖 13),1.4 分钟。教训记下:**开发不跑 e2e 的前提是 e2e 已有人跑过;自己新写的 spec 首次必须本地跑一遍**,否则必吃 strict-mode / 定位器这类只有真浏览器才暴露的红。

### 返工 2(手测打回,2026-12-22)

手测(agent 代做,dev 8081/3001,构建 `f1ac0fc7`)判定不通过,唯一实锤缺陷:**引用块编辑器与只读外观不一致**。编辑区 `DescriptionEditor.tsx` 有 `borderLeft:3 + divider + pl:1.5 + text.secondary`,只读侧 `MarkdownBody.tsx` 的 `components` 映射**没有 blockquote 覆盖** → 走浏览器默认,无竖线、无次要色。侧栏/评论区的 Markdown 只读渲染同样受益于这次补齐。

修:`MarkdownBody.tsx` components 加 `blockquote`(镜像编辑器那四条声明,不额外加 margin——编辑器侧同为浏览器默认,保持一致),补单测 M1b(竖线 3px / solid / 左内边距 12px / 颜色与正文不同)。

未测的两条手测(① 中文 IME 选词回车 ② 阻断编辑器 chunk 回退)不属缺陷,仍是人工项。

### 后续票记录:YPJ-644 CJK 加粗边界(2026-12-23)

探针实锤「加粗紧贴中文且以内侧标点开头的一段 → 保存后只读区变字面 `**`」,机制是 CommonMark flanking。**用户拍板走「记已知限制 + 夹具锁形态」**(spec 0390),本 spec 不涉及代码改动;夹具 `web/lib/content/roundtripFixtures.ts` 的 `CJK_FLANKING`(F1 出口形态 / F2 转义不动点)与 4 条单测锁住现状,手测档 `docs/testing/manual-cases/2026-12-23-YPJ-644.md` 写明期望。**若将来要修**,优先评估「序列化补边界空格」并同步 Obsidian 对照结论,勿单方面改渲染侧(会偏离 CommonMark,拖 0378/613/632)。
