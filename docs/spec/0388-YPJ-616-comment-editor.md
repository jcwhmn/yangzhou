# 0388 — YPJ-616:S1 评论混合编辑器(紧凑模式)+ Enter 语义

> 票:YPJ-616(V41 Markdown 内容能力,预估 30h,父 YPJ-627)。来源:可行性 §5 M2-2(1d,票面估 30h)。
> 依赖:M0-2 选型(0372)、M1-2 渲染(0378)、M2-1 编辑器(0385)、草稿/离线(0386)。
> 本 spec 只覆盖 **S1 切片**;全票拆分见 §0。

## 0. 全票拆分(垂直切片)

| 切片 | 内容 | 依赖 | 状态 |
|---|---|---|---|
| **S1**(本 spec) | 紧凑工具栏编辑器(复用 615 的扩展与序列化)+ Enter 发送 / Shift+Enter 换行 + **`isComposing` 守卫**(现存缺陷)+ 发送序列化 Markdown | 0385/0386 | 本分支(已交付) |
| S2 | 粘贴文件/图片附件链在编辑器内保留(`onPasteFiles` + 草稿 chip + 上传中禁发) | S1 | 本分支(已交付,§4) |
| S3 | 与 0386 草稿/离线收口(草稿存序列化 Markdown、发送中禁编辑、长文本滚动)+ 测试补齐 | S1/S2 | 本分支(已交付,§5) |

**分支方式**:叠放分支(`--base feat/YPJ-633-draft-store`),633 合并后 `git rebase --onto origin/main 83753231` ⇒ 已执行(633 squash `25b5902c` 进 main,616 重落 `e40458c6`/`6c14a91e`)。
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

- [x] 评论发送/换行链路:Enter 发送、Shift+Enter 换行、IME 选词回车不发送(E2/E3/E4 + `board.spec` @smoke)
- [x] 发送内容为 Markdown 源(加粗/列表/代码等序列化正确),展示走 MarkdownBody 不变(E2 + `markdown-content.spec` 三件套)
- [x] 附件粘贴链不回归(S2 新增 `comment-attachments.spec`,见 §4)
- [x] 组件测试:Enter/Shift+Enter/IME、序列化后发送、发送中禁编辑
- [x] 全量 vitest + tsc + format + visual-lint + next build 绿(实测数见 §4 末行)

## 4. S2 交付(as-built,2026-12-22)

**业务零改动**:粘贴链沿用 0301 —— `CommentEditor.editorProps.handlePaste` 见文件即 `preventDefault()` + `onPasteFiles`(文件名不落正文);chip / 上传中禁发 / 失败红显仍由 `useItemComments.uploadDrafts` + `CommentsTab` 既有实现承接。本切片只补定位锚与测试。

- **定位锚**:编辑器 `attributes` 加 `data-testid="comment-editor"`。S1 把输入面换成 contenteditable(`data-placeholder` + `aria-label`),老 e2e 的 `getByPlaceholder("写评论…")` 因此失效——同类 A157 失配,本切片一并修:
  - `web/e2e/comment-attachments.spec.ts`(新):合成 `paste` 事件 → 草稿 chip 出现且正文不含文件名 → 上传完成解禁发送 → 发送后评论带缩略图(`img[alt=文件名]`)。
  - `web/e2e/board.spec.ts`(@smoke)与 `markdown-content.spec.ts`:改为点编辑器 + `keyboard.type`;Shift+Enter 换行(Enter 即发送);链接语法在编辑器内无输入规则,改走工具栏「链接」弹框(产品 UI 路径)。
- **实锤(存储直传一跳)**:rustfs 的 S3 CORS 白名单不含 e2e 前端口 3003 —— `OPTIONS` 预检 403,`access-control-allow-origin` 只回 `http://localhost:3001`、`http://127.0.0.1:3000` 等已知端口。故 e2e 用 `page.route` 把 `PUT` 一跳改 `fulfill(200)`,其余(register / 发送 / 缩略图 GET)全真;真实上传路径本切片未改,归 rustfs。

**本地实跑(8082 test 容器)**:`comment-attachments` 1 例、`markdown-content` 2 例、`board.spec` 与 `auth` 13 例均绿;`pnpm test` 117 文件 / 1355 例绿;`tsc --noEmit` 0 错;`format:check` 绿;`visual-lint` 0 违规;`next build` 由 e2e webServer 同源码树构建通过;`unit-ratio --backend` 3026/187 = 16.18 ≥ 8 PASS。

## 5. S3 交付(as-built,2026-12-22)

- **外部 value 回灌编辑器**(本切片主修):新增 `lastEmitted` ref —— `onUpdate` 记下自己序列化的那串,effect `[editor, value]` 只在 `value !== lastEmitted` 时 `loadMarkdown`(自己回传的不回灌,否则打字/IME 会被旧 prop 重置光标)。修掉两个真缺口:
  - 发送成功后 `useItemComments` 把 `newComment` 置空,编辑器原来不清空(旧文本残留会被二次误发);
  - 0386「恢复草稿」回填 `newComment`,编辑器原来不显示(草稿功能在新输入形态下形同失效)。
- **发送失败不再抛未处理 rejection**:`CommentsTab.send` 补 `catch` —— 内容留在编辑器、按钮恢复可点;发送失败 UI 不做(与 TextField 时代一致,后续票再议)。
- **发送中禁编辑**:S1 已接 `disabled → editor.setEditable(false)`,本切片补断言(E9)。
- **草稿存序列化 Markdown**:S1 起 `newComment` 即编辑器 `getMarkdown()` 结果,0386 的 `draftStore` 写的正是它,无需改存储;恢复路径由新 e2e 实锤。
- **长文本滚动**:编辑器 `maxHeight 220 + overflowY: auto`(S1 CSS 已在),不外扩页面。
- **测试**:E7(外部 value 回灌=恢复草稿)、E8(发送后置空→编辑器清空)、E9(disabled 锁编辑)、E10(黄金夹具 G5「引用/删除线/外链」三件套在同扩展集的紧凑编辑器中往返渲染);e2e 新增「刷新恢复进编辑器 + 发送成功编辑器清空」,连跑 2 次绿。
- **门禁**:vitest 118 文件 / 1359 例绿;`tsc --noEmit` 0 错;`format:check` 绿;`visual-lint` 0 违规;`unit-ratio --backend` 3029/188 = 16.11 ≥ 8 PASS;e2e(8082 test)`comment-attachments` 2 例 + `markdown-content` 2 例 + `board.spec` @smoke + `auth` 13 例绿。
