# 0378 — YPJ-613 M1-2:统一 Markdown 只读渲染(Description + Comment)

- **日期**:2026-12-21
- **票**:YPJ-613(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **权威依据**:`docs/requirement/Markdown 内容能力 SRS.md` §4/§5、spec 0372(选型锁定)、spec 0373(`content-policy.json` 单源,已合 main)
- **前置(用户要求,2026-12-21)**:先量详情页现有 first-load 基线,写进本 spec,渲染器包 51.3KB gzip 的增量才有参照物。

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | item 详情页(描述展示)与 CommentsTab(评论展示)两处只读渲染换实现;编辑态(textarea)不动 |
| **数据面** | 无(只读;不写库) |
| **视图** | 新组件 `MarkdownBody`;`AttachmentRefBody` 的「纯文本」分支被它吸收,切段三型逻辑保留为 Markdown 渲染的叶子组件 |
| **可观测面** | 无 |
| **反向操作** | 可逆:换回 `AttachmentRefBody` 纯文本分支即可;无数据变更 |

## 2. 需求

### 2.1 范围

1. 新组件 `MarkdownBody`(web/components 或详情页 components 目录):
   - `react-markdown@10.1.0` + `remark-gfm@4.0.1` + `rehype-sanitize@6.0.0`(版本按 spec 0372 §5.3 锁定);
   - **P1 补丁必带**(spec 0372 §5.2):`remarkRehypeOptions={{ handlers: { html: (s, node) => ({ type: "text", value: node.value }) } }}`——原始 HTML 转义为文本,不丢弃(`<branch>` 必须可见)。
2. 渲染契约(SRS §5):
   - **不用 `dangerouslySetInnerHTML`**;`rehype-sanitize` 白名单与 SRS §4.1 节点真值表一致;
   - 外链 `target="_blank"` + `rel="noopener noreferrer nofollow"`;
   - `breaks: true`(单换行=软换行,保旧观感);
   - 表格外层横滚;代码块复制按钮;标题锚点 id(h1–h3);
   - 折叠:超 `collapseThreshold`(策略 JSON:800 字/24 行)折叠,可展开;
   - 外链图片不加载,降级为链接文本(D4);原始 HTML 按字面量文本(D5 + P1)。
3. 附件引用不回退:规范附件 URL 渲染为「文件名 + 点击预签名打开」;通用 URL 可点。实现方式:**叶子层复用 `AttachmentRefBody` 的切段逻辑**(抽取为 `renderInlineText`),Markdown 文本节点内的附件/URL 段走既有三型渲染。
4. 接入点:详情页描述展示区、`CommentsTab` 评论 body 展示——**只换展示分支**,编辑框/草稿/保存链路零改动。
5. 文案入 `web/lib/texts.ts`(复制按钮、折叠展开、外链图片降级提示)。

### 2.2 非目标

- 编辑器/工具栏(615);Slash(622);语义节点(YBJ 引用/提及/附件图片,阶段 4);
- 纯文本查看开关(D9 用户级偏好,不在本票;先渲染 Markdown,兜底开关后续票);
- 里程碑描述/关闭说明的接入(同组件,后续票接线,避免本票 diff 过大)。

## 3. 详细设计

### 3.1 组件结构

```
web/components/MarkdownBody.tsx        # 入口:<MarkdownBody text onGetUrl attachments />
web/components/markdown/               # 内部件(sanitize schema / 叶子映射 / 折叠)
web/lib/markdownSanitize.ts            # rehype-sanitize schema(从 SRS §4.1 派生,纯函数可单测)
```

- `MarkdownBody` 是唯一对外入口;`sanitize schema` 放 lib(纯数据,单测覆盖白名单/协议)。
- **策略同源**:渲染白名单目前**手工对齐** SRS §4.1;`content-policy.json` 的前端 import 在本票只接 `collapseThreshold`(构建期 JSON import,`resolveJsonModule` 已开),节点白名单的前后端单源校验在 614(往返夹具)兜底。

### 3.2 叶子映射(自定义 components)

| 节点 | 渲染 |
|---|---|
| `a` | `<a target=_blank rel=noopener noreferrer nofollow>`;文本走附件切段 |
| `img` | 一律不渲染图片:alt 或 src 变链接文本(D4;外链图片本就该拒,平台附件图是阶段 4) |
| `table` | 外层 `<Box overflow="auto">` |
| `pre`/`code` | 代码块:等宽 + 横滚 + 复制按钮(`navigator.clipboard`,失败静默) |
| `h1–h3` | 语义标签 + slug 锚点 id;`h4+` 不会出现(服务端已拒,前端按段落降级渲染) |
| `text`(原始 HTML) | P1 handlers → 纯文本 |

### 3.3 折叠

`text.length > 800 || lines > 24` → 默认收起(渲染前 800 字 + 展开按钮);展开状态组件内 `useState`,不持久化。阈值从 `content-policy.json.collapseThreshold` 读,不硬编码。

### 3.4 first-load 基线(已量,2026-12-21)

`pnpm build`(Turbopack,Next 16)后从详情页 `page_client-reference-manifest.js` 提取 `/_next/static/chunks/` 引用:

| 指标 | 基线(未接渲染链) |
|---|---|
| 详情页 client JS | **17 个 chunk,raw 595KB / gzip 193KB** |

测量脚本已验证可复跑;渲染链(react-markdown 全家,spike 实测 51.3KB gzip)只进详情页引用的 chunk,不进全局。As-built 时同口径再量一次给出增量。

### 3.5 否决的备选

| 备选 | 否决理由 |
|---|---|
| `marked` + `dangerouslySetInnerHTML` + DOMPurify | 违反 SRS §5.1(渲染为 React 节点);innerHTML 路线整个被 SRS 关死 |
| `@uiw/react-markdown-preview` | 一体化组件,定制附件引用/复制按钮要 override 到只剩壳 |
| 只在服务端转 HTML | 详情页是 client 组件,SSR 直出 HTML 仍要 sanitize;双端实现更重 |

## 4. 测试(用例矩阵)

### 4.1 单测(vitest;组件 + lib)

| # | 动作 | 断言 |
|---|---|---|
| M1 | GFM 黄金样例(标题/列表/任务列表/表格/代码块/引用/删除线/链接/自动链接) | 各渲染出对应语义标签;任务列表勾选框 disabled |
| M2 | `<branch>`、`<script>alert(1)</script>`、`<img onerror>` | 全部按字面量文本出现,无 script/img 元素 |
| M3 | `[x](javascript:alert(1))` | 无 `<a>`(sanitize 移除 href)或按文本降级 |
| M4 | 外链 `https://a.b` | `target=_blank` + rel 三件套 |
| M5 | 描述含规范附件 URL | 渲染文件名链接,点击调 `onGetUrl` |
| M6 | 描述含普通 URL | 可点 `<a>` |
| M7 | 801 字/25 行文本 | 默认折叠,点展开后全文可见;800 字以内不折叠 |
| M8 | 代码块 | 有复制按钮,点击写剪贴板 |
| M9 | h4 出现(防御) | 按段落文本渲染,不崩 |
| S1 | `markdownSanitize` schema | 允许标签集合 = SRS §4.1 白名单;协议仅 http/https;`class`/`style` 不在属性白名单 |

### 4.2 e2e

不新增 spec 文件(详情页主路径已有覆盖);本票以单测为主,`ratio` 门禁分子侧 +9 用例。

### 4.3 手工测试(进票面验证清单)

- 打开任一存量老票:标题/列表/表格/代码块渲染正确,`<branch>` 可见,观感与纯文本时代不突兀;
- 超长描述(>800 字)默认折叠,展开正常;
- 评论里贴一条带附件 URL 的内容 → 文件名可点开。

## 5. 验收标准

- [ ] vitest 用例矩阵 M1–M9 + S1 全绿;`npm test`(含阈值)与 `npm run ratio` 绿
- [ ] `AttachmentRefBody` 既有测试回归绿(切段逻辑不回退)
- [ ] 详情页/评论 e2e 既有用例绿(渲染替换后 UI 主路径不破)
- [ ] first-load 基线(§3.4:17 chunk / gzip 193KB)与接入后增量记入 §6 As-built
- [ ] 文案入 `texts.ts`;`visual-lint` 通过

## 6. As-built

- **2026-12-23 实现**:与 spec 相符;差异两处——
  1. **content-policy 阈值接入(修正稿)**:初版 import 仓库根 `content-policy.json` + `turbopack: { root: ".." }`,本地全绿但 **Docker 构建上下文只有 `web/`,镜像内 `next build` 必挂**(QA 复测打回实锤)。终稿:`web/lib/contentPolicy.snapshot.json` 同步快照 + `contentPolicySnapshot.test.ts` 漂移守卫(比对仓库根原件;Docker 只跑 next build 不跑 vitest,不受影响);turbopack hack 已撤。快照非手编第二源,由守卫测试锁同步。
  2. **autolink 与附件切段冲突**:markdown autolink 先把附件规范 URL 变成 `<a>`,叶子切段够不到 → `a` 组件拦截 href 命中规范形态时直接渲染文件名按钮(抽出共用 `AttachmentLink`)。另:链接文本不过切段(autolink 文本是 URL,切段会嵌套 `<a>`)。
- **详情页接入点**(⚠ 待用户复核):原附件引用预览仅正文含规范 URL 时渲染;接 MarkdownBody 后**恒渲染**(门控取消——纯 Markdown 的标题/表格不渲染就等于没接)。TextField 编辑态零改动。
- **first-load 增量**(同口径复量):17 chunk 不变,raw 595→752.7KB,gzip **193→241.8KB(+48.8KB)**,与 spike 估计 51.3KB 吻合。
- **测试**:M1–M9 + S1 共 13 用例绿;修正后 `npm test` 1234 全绿(AttachmentRefBody 既有测试回归绿);`tsc --noEmit` 0 错;`visual-lint` 6 pass;`ratio` 16.32 ≥ 8 PASS(后端 XML 取主 checkout,本票不动后端)。
- 本地未跑 e2e/QA(playwright 归 QA);手测档见票面验证清单。
(完工后补)