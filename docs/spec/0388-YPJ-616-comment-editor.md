# 0388 — YPJ-616:S1 评论混合编辑器(紧凑模式)+ Enter 语义

> 票:YPJ-616(V41 Markdown 内容能力,预估 30h,父 YPJ-627)。来源:可行性 §5 M2-2(1d,票面估 30h)。
> 依赖:M0-2 选型(0372)、M1-2 渲染(0378)、M2-1 编辑器(0385)、草稿/离线(0386)。
> 本 spec 只覆盖 **S1 切片**;全票拆分见 §0。

## 0. 全票拆分(垂直切片)

| 切片 | 内容 | 依赖 | 状态 |
|---|---|---|---|
| **S1**(本 spec) | 紧凑工具栏编辑器(复用 615 的扩展与序列化)+ Enter 发送 / Shift+Enter 换行 + **`isComposing` 守卫**(现存缺陷)+ 发送序列化 Markdown | 0385/0386 | 本分支 |
| S2 | 粘贴文件/图片附件链在编辑器内保留(`onPasteFiles` + 草稿 chip + 上传中禁发) | S1 | 后续 |
| S3 | 与 0386 草稿/离线收口(草稿存序列化 Markdown、发送中禁编辑、长文本滚动)+ 测试补齐 | S1/S2 | 后续 |

**分支方式**:叠放分支(`--base feat/YPJ-633-draft-store`),633 合并后 `git rebase --onto origin/main 83753231`。
⚠️ **实锤**:`yz items branch --base` **未生效**——建出的分支指向 `09e04b77`(main)而非 633 顶;本地 `git reset --hard 83753231` + 强推已修正。取活后必须 `git merge-base --is-ancestor <base> HEAD` 自检。

## 1. 需求与范围(S1)

**做什么**(票面 + 可行性 M2-2):

- 评论输入区由单行/多行 `TextField` 换成 **Tiptap 编辑器(紧凑模式)**:动态 import(`ssr:false`,进详情页首屏的包体不变),工具栏只留高频项。
- **Enter 发送 / Shift+Enter 换行**保持现有语义。
- **补 `isComposing` 守卫**:中文输入法选词回车（`isComposing` 为真）不发送——现存缺陷(`CommentsTab.tsx` 的 `onKeyDown` 无守卫)。
- 发送时把编辑器内容**序列化为 Markdown** 交给既有 `addComment`(后端契约不变,仍是正文 Markdown 字符串)。
- 发送成功清空编辑器;发送中(请求在飞)禁用发送按钮与编辑器输入。

**非目标**(票面边界/其它切片):

- 粘贴文件/图片附件链(S2);草稿/离线接线(S3 已有 0386 的 store,本节只保证不冲突)
- Slash 面板与 Enter 优先级(M2-4/YPJ-628);a11y 与移动端收口(M2-3/YPJ-617)
- 后端/api.http 变更:零
- 评论展示(MarkdownBody 已由 0381/0382 交付)

## 2. 设计

| 面 | 结论 |
|---|---|
| 组件 | 新增 `components/description/CommentEditor.tsx`? **否** — 新建 `app/p/[key]/i/[itemId]/components/comments/CommentEditor.tsx`(紧凑工具栏,复用 `lib/content/descriptionEditor` 的 `descriptionExtensions`/`loadMarkdown`) |
| 复用 | 扩展集、Markdown 序列化(`editor.storage.markdown.getMarkdown()` 同 615)、粘贴 HTML 清洗、`escapeRawHtml` 等全走既有 helper;不复制粘贴逻辑 |
| 状态 | 评论正文仍是页面/`useItemComments` 的 `newComment` 字符串;编辑器只在其上做视图,`onUpdate` → 序列化 → `setNewComment` |
| Enter | `editorProps.handleKeyDown`:Enter 且 `!shiftKey` 且非 `isComposing` 且内容非空白 → `e.preventDefault()` + 发送;Shift+Enter 交给编辑器换行 |
| 发送中 | `sending` 状态(页面 `addComment` 在飞)期间 `editor.setEditable(false)`、发送按钮 disabled |
| 空内容判定 | 发送按钮 disabled 条件沿用「序列化后 trim 为空」;编辑器空文档序列化为空串时视为空 |
| 约定 | 不改 `CommentsTab` 的 props 形状里与展示相关的部分;草稿提示行/离线提示保持 |

## 3. 验收对照

- [ ] 评论发送/换行链路:Enter 发送、Shift+Enter 换行、IME 选词回车不发送
- [ ] 发送内容为 Markdown 源(加粗/列表/代码等序列化正确),展示走 MarkdownBody 不变
- [ ] 附件粘贴链不回归(由 S2 承接,本节只保证 TextField → 编辑器的粘贴入口不被吞掉;若本次实现会吞掉则本切片内同步接线)
- [ ] 组件测试:Enter/Shift+Enter/IME、序列化后发送、发送中禁编辑
- [ ] 全量 vitest + tsc + format + visual-lint + next build 绿