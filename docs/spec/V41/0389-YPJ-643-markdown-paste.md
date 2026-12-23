# 0389 — YPJ-643:描述编辑器 Markdown 纯文本粘贴解析

> 票:YPJ-643(V41,预估 2d,父 YPJ-627)。来源:0385 §5 开放项 #4「Markdown 文本粘贴本期接受」;2026-12-22 手测复核为用户可感知落差(从 Obsidian「复制为纯文本」/终端/代码编辑器粘进来是一屏字面 `##`)。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | 仅描述编辑器(`descriptionExtensions` 上新挂一个 ProseMirror 插件);无新按钮/页面/CLI/api.http 变更。评论编辑器(YPJ-616)尚未落地,届时复用同一扩展即自动继承 |
| 数据面 | **零 schema / API 变更**。插入的仍是 Markdown 源文本(序列化回 `- ` / `## `),库内形态与 615 一致 |
| 视图 | 只影响「剪贴板只有纯文本且形如 Markdown」时的粘贴结果:由字面源码变为真实块结构;其它粘贴路径(有 `text/html`、普通句子、文件/图片)一行不动 |
| 可观测面 | 无新事件;粘贴产生的文档变化照旧走 `onUpdate` → 既有 description 活动流 |
| 反向操作 | 粘贴是普通编辑事务,一次 `undo` 回退;`preventDefault` 只在判定命中时发生,未命中一律交回 ProseMirror 默认行为 |

## 1. 需求与范围

**做什么**

1. `handlePaste` 按优先级取剪贴板:`text/html`(存在 → 一律交默认路径,维持 615 的 h4→h3 清洗)→ `text/markdown`(直接按 Markdown 解析)→ `text/plain`(先过「形如 Markdown」保守判定,命中才解析)。
2. 解析复用既有口径:`escapeRawHtml()`(marked 会吞裸标签,0385 D5)+ `editor.storage.markdown.manager.parse()`;**不新增第二套清洗**。
3. 插入语义:替换当前选区 / 空段落,块级结构落文档;不是把 Markdown 源码插成纯文本。

**非目标**

- 不做格式嗅探的「猜」:单行文本一律不解析(含 `#tag`、`1.5 米`、`价格 #1 元`);
- 不放宽既有清洗(h4–h6 → h3 只在 `transformPastedHTML` 里;Markdown 解析走 ≤h3 schema 天然降级);
- 评论编辑器改动(YPJ-616 自己的票);附件/图片粘贴链路不动(文件走组件 `onPasteFiles`)。

## 2. 设计

### 2.1 状态 × 动作真值表

| # | 剪贴板内容 | 动作 | 行为 |
|---|---|---|---|
| P1 | 有 `text/html`(+ 任意 text) | 粘贴 | **本插件不处理**(返回 false),默认 HTML 解析 + h4→h3(615 行为不变) |
| P2 | 有文件/图片 | 粘贴 | 组件 `onPasteFiles` 先吃(返回 true),本插件不触发 |
| P3 | 只有 `text/markdown` | 粘贴 | 一律按 Markdown 解析(该 MIME 的语义就是 Markdown) |
| P4 | 只有 `text/plain`,**多行且含 ≥1 块级标记** | 粘贴 | `preventDefault` + 解析成块结构插入 |
| P5 | 只有 `text/plain`,单行或无块级标记(如「价格 #1 元\n今天下雨」) | 粘贴 | 返回 false → 默认纯文本插入,`#`/`1.` 不被当结构 |
| P6 | 只有 `text/plain`,形如 Markdown 但解析结果为空 | 粘贴 | 回退默认纯文本(不吞内容) |
| P7 | 任意 | 解析后 | 普通编辑事务(不 `addToHistory:false`)→ 一次 undo 可回退 |

### 2.2 「形如 Markdown」判定(保守)

```text
looksLikeMarkdown(text):
  trim 后不含 "\n"                        → false          // 单行一律不解析
  逐条测:
    ATX 标题    ^ {0,3}#{1,6} \S
    无序列表    ^ {0,3}[-*+] \S
    有序列表    ^ {0,3}\d+\. \S
    代码围栏    ^ {0,3}```
    引用        ^ {0,3}> \S
    表格        表格行 ^ *\|.*\| *$  且  分隔行 ^ *\|[-:\s|]+\| *$   (两行都在才算)
  任一命中 → true;否则 false
```

`# 号`、`1. 件` 这类**必须带空格**才算标记(`价格 #1 元`、`1.5 米` 天然不命中);单行 `# 标题` 也不解析(避免「粘一句话就被改结构」)。

### 2.3 代码落点

| 文件 | 改动 |
|---|---|
| `web/lib/content/descriptionEditor.ts` | 新增 `looksLikeMarkdown()`(纯函数)+ `MarkdownPaste` 扩展(`addProseMirrorPlugins` → `props.handlePaste`);注册进 `descriptionExtensions` |
| `web/lib/content/descriptionEditor.test.ts` | P1–P7 单测:走 `view.someProp("handlePaste", …)` 真路径(同 P5 口径的 `handleTextInput`) |
| `web/e2e/description-editor.spec.ts` | 扩 1 例:真实 `ClipboardEvent` 塞 `text/plain` 的 Markdown → 块结构;塞普通句子 → 纯文本 |

**为什么放扩展而不是组件 `editorProps`**:组件里 `useEditor` 尚未赋值时无法闭包 editor;扩展内 `this.editor` 是 Tiptap 惯用入口,且 `createHeadlessEditor` 与生产共用同一套扩展(615 §4.1 的既定口径)。

### 2.4 手工测试用例(进票面验证清单)

| # | 前置 | 动作 | 期望 |
|---|---|---|---|
| C1 | dev 8081 + 本分支 web,描述编辑态 | 把 `## 标题` + `- 项` + ```` ```js ```` 以**纯文本**粘进编辑器 | 变成标题/列表/代码块,无字面 `##`/`-` |
| C2 | 同上 | 粘贴普通中文句子(含 `#1`、`1.5 米`、`#号` 等字符;注意 `1. 第一句` 本就是 Markdown 有序列表,不属此例) | 保持纯文本,不被解析成结构 |
| C3 | 同上 | 从 Obsidian 复制(剪贴板同时有 `text/html`) | 与 615 一致(HTML 路径),h4 仍降 h3 |

## 3. 验收

- 单测覆盖 P1–P7;`text/plain` 命中 → 文档出现 `heading`/`bulletList`/`codeBlock`;普通句子 → 文档仅一个含原文字的段落;`text/html` 存在 → 插件返回 false。
- e2e 真键盘无关(这里是剪贴板),用 `ClipboardEvent` + `DataTransfer` 真路径。
- 615 既有用例全绿(无回归)。

## 4. 否决备选

| 备选 | 否决理由 |
|---|---|
| 无条件把所有 `text/plain` 当 Markdown 解析 | 粘一句话(含 `#`/`1.`)就被改结构,用户可感知的破坏性行为 |
| 只认 `text/markdown`,不看 `text/plain` | Obsidian「复制为纯文本」、终端、代码编辑器都只给 `text/plain`,落差照旧 |
| 用 `marked` 直接产出 HTML 再让浏览器解析 | 绕过 `escapeRawHtml` 与 schema 封顶口径,两条清洗链路分叉(615 已踩过 marked 吞裸标签) |
## 5. As-built(2026-12-23)

**代码**

- `web/lib/content/descriptionEditor.ts`:`looksLikeMarkdown()`(纯函数,§2.2 判定)+ `handleDescPaste(editor, event)`(§2.1 优先级 + `escapeRawHtml` + `storage.markdown.manager.parse`) + `MarkdownPaste` 扩展(`addProseMirrorPlugins` → `props.handlePaste`),注册进 `descriptionExtensions`。
- 组件 `DescriptionEditor.tsx` **零改动**:文件粘贴仍由 `editorProps.handlePaste` 先吃(直接 props 优先于插件 props),本插件只在返回 false 后接手。

**实现要点**

1. 判定必须「多行 + 带空格的块级标记」:单行 `# 一句话` 不解析(粘一句话不改结构);`1. 第一句` 单独一行本来就是 Markdown 有序列表,**属正确解析**,不列入「普通句子」用例(spec/manual 样例已改成 `#1`、`1.5 米`、`#号在词中间`)。
2. `view.someProp("handlePaste")` 在无 handler 命中时返回 **undefined** 而不是 false —— 单测里要 `!!` 归一,否则「未接管」断言会假红。
3. 解析产物为空(极端片段)时 `return false`,把内容交回默认纯文本插入,避免「粘贴后什么都没发生」。
4. 插入走 `chain().focus().insertContent(nodes)`:空段落场景 Tiptap 自动用块替换空文本块,不需要自写替换逻辑。

**验证**

| 项 | 结果 |
|---|---|
| 单测 `lib/content/descriptionEditor.test.ts` | 52 例绿(本票新增 7:P1/P3/P4/P4b/P5/P5b/P7,走 `handlePaste` 真路径) |
| 全量 `npx vitest run --coverage` | 1336 例绿,覆盖率无阈值报警 |
| `tsc --noEmit` / `pnpm format:check` | 绿 |
| e2e `e2e/description-editor.spec.ts`(本地实跑 8082 test 容器) | **19 passed**,含本票新增 1 例(真 `ClipboardEvent` + `DataTransfer`:纯文本 Markdown → h2/列表;普通句子不解析;保存后只读区一致) |

**已知限制**

- `text/plain` 里若只有表格而无 `| --- |` 分隔行,不解析(判据要求两行同场)。
- 评论编辑器(616)复用同一扩展后自动获得该行为,届时需在自己的票里补手测。
