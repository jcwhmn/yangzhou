# 0372 — YPJ-611 M0-2:编辑器与渲染技术选型 spike

- **日期**:2026-12-21
- **票**:YPJ-611(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **性质**:**探索性 spike**,不改产品代码、不新增仓库依赖。产出 = 一份可复跑的实证结论 + 推荐与版本锁定
- **权威依据**:`docs/requirement/Markdown 内容能力 SRS.md` v1(D2/D3/D4/D5/D6/D19 等 8 条决策已定)、spec 0369(探针)

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | 不改变任何入口。spike 只在仓库外 scratch 目录跑,产品代码零改动 |
| **数据面** | 不写库、不改 schema。若选型结论指向新增依赖,由 M1-2(613,渲染器)/M2-1(615,编辑器)各自票落地 |
| **视图** | 无变化(spike 产出的示例 HTML 只进 spec 文档) |
| **可观测面** | 无 |
| **反向操作** | 不可逆性:无。选型结论若日后推翻,改依赖即可;代价是已实现代码的返工(故本稿必须把"为什么"写死) |

切票边界:本票只裁"选哪个、锁什么版本、往返一致性成立与否";实现细节归 613 / 615。

## 2. 需求

### 2.1 要回答的 7 个问题(票面验收 + 可行性文档 §5 M0-2)

1. **编辑器**:Tiptap v3(官方 `@tiptap/markdown`)vs Milkdown vs ProseMirror 自装 vs 纯 remark(无编辑器)。判定维度见 §3。
2. **渲染器**:`react-markdown + remark-gfm + rehype-sanitize` 是否满足 SRS §4/§5(禁 HTML、禁外链图、任务列表只读、表格横滚、附件 URL 保留)。
3. **往返一致性**(最大风险):`Markdown → 编辑器文档 → 序列化 Markdown → 再解析` 后,黄金夹具的**语义**是否不变(标题/列表/任务列表/表格/代码块/引用/链接/删除线/转义字符)。
4. **粘贴**:HTML/Markdown 粘贴链路可行性。
5. **体积与兼容**:bundle 体积、Next 16 App Router + React 19 兼容、动态导入是否成立。
6. **a11y 与 Slash 路径**:键盘可达、`@tiptap/suggestion` 是否覆盖 SRS §7 触发/面板/Enter 优先级。
7. **许可证与版本锁定**。

### 2.2 非目标

- 不做产品级编辑器 UI(M2-1 的事)
- 不写 SRS 已定的语义(只验证技术上是否支撑)
- 不选主题/样式

## 3. 详细设计(spike 执行方案)

### 3.1 手段:仓库外 scratch harness

- 目录 `.scratch/spike-611/`(gitignored),独立 `package.json`,**不动 `web/package.json`**。
- 每个候选各跑同一套黄金夹具,输出可比对的结果矩阵。
- 事实来源分三层:**npm 元数据**(版本/许可/peer/体积,`npm view` 实取)→ **包内类型与 README**(API 面是否存在,实读 `node_modules` 内的 .d.ts)→ **实际执行**(渲染/往返输出)。

### 3.2 黄金夹具(往返语义判定)

| # | 夹具 | 判定点 |
|---|---|---|
| F1 | `# 一级\n## 二级\n### 三级` | 标题级别保留,h4+ 不进(按 D2) |
| F2 | `- 甲\n- 乙\n  - 乙一` | 无序列表 + 嵌套深度 |
| F3 | `1. 甲\n2. 乙` | 有序列表编号起点保留 |
| F4 | `- [ ] 待办\n- [x] 已办` | 任务列表勾选态保留(只读) |
| F5 | `\| 甲 \| 乙 \|\n\|---\|---\|\n\| 1 \| 2 \|` | 表格结构、对齐 |
| F6 | ```` ```kt\nval a = 1\n``` ```` | 代码块语言标记保留 |
| F7 | `> 引用` | 引用 |
| F8 | `[链接](https://a.b/c)` | 链接 href 与文本 |
| F9 | `~~删~~ **粗** *斜* \`行内\`` | 行内格式 |
| F10 | `snake_case_标识符` | **词内下划线不触发斜体** |
| F11 | `<branch>` 占位符 | 按字面量显示(禁 HTML) |
| F12 | `https://a.b/x` 裸链接 | GFM 自动链接 |
| F13 | 附件规范 URL(既有形态) | 渲染后仍是可点文件名 |

判定 = 逐夹具比对"首次渲染 HTML"与"往返后再渲染 HTML"是否等价;不等价记差异类型(丢节点/升假节点/文字变化)。

### 3.3 输出

- spec 增 §5 As-built:7 问逐条结论 + 推荐 + 版本锁定 + **弃选理由**
- 若结论需要写进长期决策,另立 ADR(本轮预计不需要,ADR 是架构层)

## 4. 手工测试用例

| # | 用例 | 判据 |
|---|---|---|
| C1 | 用户读 As-built 7 问结论 | 每问有实证支撑(命令/版本/输出),非"据说" |
| C2 | 用户读往返矩阵 | F1–F13 全绿,或有差异但已被 M1-2/M2-1 的验收兜住 |
| C3 | 用户确认版本锁定 | 版本号与 npm 实测一致,许可证明确 |

## 5. As-built(2026-12-21)

> 侥幸脚本在 `.scratch/spike-611/`(gitignored,本机保留:roundtrip.mjs / render-policy.mjs / editor.mjs / inputrule.mjs / slash2.mjs);关键代码已内嵌下方,可复制重跑。环境:node v26.4.0 / npm 12.0.2 / jsdom / esbuild。

### 5.1 七问结论

| # | 问题 | 结论 | 实证 |
|---|---|---|---|
| 1 | 编辑器 | **选 Tiptap 3.35.3**(MIT)+ `@tiptap/markdown` 3.35.3 | `setContent(md,{contentType:'markdown'})` + `getMarkdown()` 在 headless(jsdom)下可用;标题/列表/任务列表/表格/引用/代码块全保留 |
| 2 | 渲染器 | **选 react-markdown 10.1.0 + remark-gfm 4.0.1 + rehype-sanitize 6.0.0**(均 MIT) | 13 夹具 SSR 真实渲染;`javascript:`/`data:` 链接的 `href` 被移除;`<script>` 不执行 |
| 3 | 往返一致性 | **成立**,但需两个补丁(§5.2 P1/P2) | 13 夹具:12 完全等价;F11 暴露原始 HTML 被**丢弃**(非转义)→ 补丁后变 `&lt;branch&gt;`。二次往返**幂等**(md1===md2) |
| 4 | 粘贴 | **成立,无需额外清洗器** | 粘 `<script>/<img onerror>/<iframe>` → Tiptap 只保留 schema 内节点,文档 JSON 只剩 `保留` + `粗(bold)`;结构语义(h1-h6/列表/表格/粗斜体/代码)保留 |
| 5 | 体积与兼容 | **可用,但编辑器必须动态导入** | esbuild min+gzip:编辑器包 **166.5 KB gzip**(raw 522 KB);渲染器包 **51.3 KB gzip**(raw 168 KB)。peer 已含 `react ^19`(`@tiptap/react`),本轮用 core 验过 React 19 SSR |
| 6 | a11y 与 Slash | **可行**;`@tiptap/suggestion` 3.35.3 直接可用 | 它是**函数**(插件工厂)不是 Extension,需自建 Extension 包一层(§5.2 P4)。触发边界 **6/6 符合 SRS D11**:行首/空白后触发;字母后、`https:/`、`2026/`、`src/` 均不触发 |
| 7 | 许可与版本 | 均 MIT;版本锁定见 §5.3 | `npm view` 实取:tiptap 全套 3.35.3;react-markdown 10.1.0 / remark-gfm 4.0.1 / rehype-sanitize 6.0.0 |

### 5.2 必须带进下游票的 5 个坑

**P1 原始 HTML 默认被「丢弃」而不是「转义」**——直接冲击 D5/SRS §4(`<branch>` 会凭空消失)。补丁(3 行,不引新包):

```js
<ReactMarkdown remarkRehypeOptions={{ handlers: { html: (s, node) => ({ type: "text", value: node.value }) } }} />
```

验证:补丁后 `<branch>` → `&lt;branch&gt;`,`<script>alert(1)</script>` → 纯文本,`<img onerror>` → 纯文本。

**P2 自定义 components 时 `node` prop 会泄漏到 DOM**——实测输出 `<h3 node="[object Object]">`。所有覆盖组件必须 `({ node, ...rest }) => ...`。

**P3 表格序列化会补对齐空格**——`| a | b |` 往返后变 `| a   | b   |`,丢节点风险低但**产生 diff 噪音**。E4(634)历史 diff 必须按语义(行/单元格)比,不能按字符比。

**P4 `Suggestion` 是插件工厂函数**——`Suggestion.configure(...)` 不存在;M2-4 必须建自己的 Extension 并在 `addProseMirrorPlugins` 里返回 `Suggestion({ editor, char: '/', allowedPrefixes: ['', ' '], ... })`。

**P5 Markdown 快捷输入规则只能在真实输入路径上验证**——`insertContent('## ')` **不会**触发输入规则(仍是 paragraph);需走 `view.someProp('handleTextInput')` 模拟逐字输入,才得到 heading/bulletList。M2-1 的输入规则测试必须按此写(或走 Playwright 真键盘)。

### 5.3 推荐与版本锁定

```json
{
  "@tiptap/core": "3.35.3", "@tiptap/pm": "3.35.3", "@tiptap/markdown": "3.35.3",
  "@tiptap/starter-kit": "3.35.3", "@tiptap/extension-table": "3.35.3",
  "@tiptap/extension-list": "3.35.3", "@tiptap/suggestion": "3.35.3",
  "@tiptap/react": "3.35.3", "@floating-ui/dom": "^1.0.0",
  "react-markdown": "10.1.0", "remark-gfm": "4.0.1", "rehype-sanitize": "6.0.0"
}
```

**弃选理由**:

| 候选 | 弃选理由 |
|---|---|
| Milkdown | 同样基于 ProseMirror+remark,但它自己包了一层封装与插件体系;官方 Markdown 双向能力与 Tiptap 相当的前提下,社区/文档量小于 Tiptap,且与 Next 16 的已知集成问题需额外调研 |
| ProseMirror 自装 | 能做到,但 Markdown 双向序列化要自己写(工作量最大);`@tiptap/markdown` 已把 marked 词法化 + 节点级 `parseMarkdown`/`renderMarkdown` 现成给了 |
| 纯 remark(无编辑器) | 只能做 M1 只读渲染,**满足不了 SRS §6**(混合编辑器、快捷输入、Slash);但它是本方案的**渲染侧子集**,M1-2 先上无冲突 |

**`@tiptap/markdown` 的底层是 marked 而不是 CommonMark 参考实现**——这是本轮最重要的选型知情项:GFM 表格/任务列表/删除线靠各扩展的 `markdownName` 注册,而**规范边缘语法可能与 commonmark-java 有差异**(后端校验在 612)。缓解:M1-3(614)的往返黄金夹具同时跑前后端同一批样例,差异即暴露。

### 5.4 未验证 / 残留风险

| 项 | 状态 | 归属 |
|---|---|---|
| Next 16 App Router 下的真实动态导入与 SSR 隔离 | **未验**(需真实 Next app) | M2-1(615);风险低(标准 `next/dynamic` 用法) |
| `@tiptap/react` 的 React 19 实际挂载 | **未验**(本轮只用 core + jsdom) | M2-1(615) |
| a11y 细节(aria-activedescendant、焦点环、屏幕阅读器) | 机制存在,未系统验证 | M2-4(623)+ M2-3(617) |
| 后端校验(AST/长度/嵌套,commonmark-java) | 不在本票范围 | M1-1(612) |
| 大文档渲染性能(100k 字) | 未测(SRS 上限 50k;实测 20k 单行 14ms) | M2-1 压测项 |

### 5.5 结论一句话

**Tiptap 3.35.3 做编辑器、react-markdown 10 链做渲染器,往返一致性成立(12/13 + 1 个三行补丁),粘贴清洗由 schema 天然完成;代价是编辑器包 166KB gzip(动态导入)与 marked 后端的规范边缘差异(靠 614 夹具兜)。**
---

## 6. 备选技术全景(2026-12-21 用户要求补录)

> 本票**只实跑过 Tiptap 一条链**(`.scratch/spike-611/` 里只有 Tiptap/react-markdown 系列包);Milkdown / ProseMirror 自装 / 纯 remark 是**书面判断**,不是实验结论。用户自研时按下表分层理解:**层内互斥(选一个),层间互补(可混搭)**,混搭是否成立取决于「编辑器↔Markdown 桥」那一层。

### 6.1 分层结构(先懂层,再看包)

| 层 | 回答什么 | 是否可换 | 本票结论 |
|---|---|---|---|
| **A 编辑器框架** | 用户「写」的形态(所见即所得 / 源码 / 双栏) | 可换,代价 = 重写编辑器集成 | Tiptap |
| **B 编辑器↔Markdown 桥** | 文档模型→Markdown 源文本的序列化/反序列化(**往返一致性就死在这一层**) | 跟着 A 走 | `@tiptap/markdown` |
| **C Markdown 解析器(AST)** | 把源文本解析成树 | 可换 | 写:marked(经 `@tiptap/markdown`);读:remark |
| **D 渲染器** | 树/HTML → React 节点 | 可换 | react-markdown |
| **E 净化(sanitize)** | 剔除危险节点/属性 | 可换 | rehype-sanitize |
| **F 后端校验器** | 服务端 400(长度/嵌套/白名单/协议) | 独立 | commonmark-java(待 612 落地) |

**最关键的一条**:C 层在**前端**是 marked/remark,**后端**是 commonmark-java —— 两套实现,规范边缘(GFM 表格对齐、任务列表、删除线、转义)可能有差异。这不是选型缺陷,是「前后端两栈」的固有成本;缓解手段 = 614 的往返黄金夹具两端跑同一批样例。

### 6.2 A 层:编辑器框架(互斥,只能选一个)

| 包 | 版本 | 许可 | 形态 | 与 SRS 的关系 |
|---|---|---|---|---|
| `@tiptap/core` + `@tiptap/pm` | 3.35.3 | MIT | ProseMirror schema 上的所见即所得,插件化 | **本票选中**;schema 天然挡危险节点(粘贴清洗免费) |
| `@milkdown/kit` | 7.26.1 | MIT | 同 ProseMirror + remark 生态,封装更厚 | 备选;Markdown 双向是其主打 |
| `prosemirror-view` + `prosemirror-model` | 1.44.4 | MIT | 自装:只有内核,schema/输入规则/UI 全自己写 | 工作量最大,可控性最高 |
| `@blocknote/core` | 0.58.0 | **MPL-2.0** | Notion 式块模型(基于 ProseMirror+Tiptap) | **与 SRS 非目标冲突**(不做块级富文档) |
| `novel` | 1.0.2 | Apache-2.0 | Notion 式 + AI 补全的 Tiptap 封装 | 同上,且偏 AI 场景 |
| `@remirror/core` | 3.0.2 | MIT | ProseMirror 上的另一个框架层 | 社区活跃度低于 Tiptap |
| `lexical` (+`@mdxeditor/editor`) | 0.54.0 | MIT | Meta 的编辑器内核;MDXEditor 4.6.5 是它的 Markdown 化封装 | 另立山头;Markdown 桥成熟度不如 ProseMirror 系 |
| `slate` | 0.148.0 | MIT | 完全自定义的富文本框架 | 无官方 Markdown 桥,序列化自己写 |
| `quill` | 2.0.3 | **BSD-3-Clause** | 独立富文本内核 | 无官方 Markdown 桥 |
| `@toast-ui/editor` | 3.2.3 | MIT | GFM Markdown WYSIWYG(ProseMirror) | 一体化产品,渲染不可复用 |
| `@bytemd/react` | 1.22.0 | MIT | 「源码 + 预览」双栏 Markdown 编辑器 | 非所见即所得,与 SRS §6 体验目标不符 |
| `vditor` | 4.0.1 | MIT | 国产一体化 Markdown 编辑器(自研渲染) | 同上,渲染不可复用 |
| `codemirror`(6) | 6.0.2 | MIT | **纯源码**编辑器(语法高亮) | 回退形态,不是升级 |

### 6.3 B 层:编辑器↔Markdown 桥(跟 A 绑定)

| 包 | 版本 | 许可 | 绑谁 | 说明 |
|---|---|---|---|---|
| `@tiptap/markdown` | 3.35.3 | MIT | Tiptap | 底层用 **marked**,节点级 `parseMarkdown`/`renderMarkdown`;本票返回值 |
| `prosemirror-markdown` | 1.14.3 | MIT | 任意 ProseMirror | 官方桥,但 schema 定制都要自己接;Tiptap/Milkdown 都另包了一层 |
| Milkdown 内建(remark 驱动) | 7.26.1 | MIT | Milkdown | 主打「Markdown 即文档模型」 |
| Lexical/MDXEditor 内建 | 0.54.0 / 4.6.5 | MIT | Lexical | MDX 语法面更大(执行代码),对用户内容不安全 |

### 6.4 C 层:前端 Markdown 解析器(AST 源)

| 包 | 版本 | 许可 | 说明 |
|---|---|---|---|
| `unified` + `remark-parse` + `remark-gfm` | 11.0.5 / — / 4.0.1 | MIT | AST 标准答案,插件生态最大;react-markdown 的底座 |
| `markdown-it` | 15.1.1 | MIT | 快、插件多,输出 HTML(渲染要自己接);commonmark 对齐度高 |
| `marked` | 18.4.2 | MIT | 最快,`@tiptap/markdown` 的底座;规范边缘最松 |
| `showdown` | 2.1.0 | MIT | 老牌转换器,已被上面三家超越 |

### 6.5 D 层:渲染器(读路径)

| 包 | 版本 | 许可 | 说明 |
|---|---|---|---|
| `react-markdown` | 10.1.0 | MIT | remark/rehype 链 → React 节点,不用 `dangerouslySetInnerHTML`;**本票选中** |
| `@uiw/react-markdown-preview` | 5.2.1 | MIT | 一体化预览组件(markdown-it 底座),定制空间小 |
| `streamdown` | 2.8.3 | Apache-2.0 | AI 流式渲染专用(增量 token),本项目无此需求 |
| `@mdx-js/react` / `next-mdx-remote` | 3.1.1 | MIT | MDX = Markdown 里嵌 JSX,**会执行代码**;用户内容绝不能用 |
| 自写(markdown-it/marked → 自己的 React 映射) | — | — | 控制力最强,工作量 = 重写 react-markdown 的那一层 |

### 6.6 E 层:净化(sanitize)

| 包 | 版本 | 许可 | 作用点 | 说明 |
|---|---|---|---|---|
| `rehype-sanitize` | 6.0.0 | MIT | **AST 层** | react-markdown 同链,白名单可复用 GitHub schema;**本票选中** |
| `dompurify` | 3.5.2 | MPL-2.0 或 Apache-2.0 | HTML 字符串层 | 生态最广,但它净化的是 HTML,不适合「React 节点渲染」路线 |
| `sanitize-html` | 2.19.0 | MIT | HTML 字符串层 | 同上,服务端 Node 常用 |
| `xss` | 1.0.17 | MIT | HTML 字符串层 | 轻量,维护低频 |

> 选 D 层为 react-markdown 就等于选 E 层为 rehype-sanitize;选 HTML 字符串渲染(markdown-it/marked 直出 HTML)才轮到 dompurify/sanitize-html。

### 6.7 F 层:后端校验器(JVM,与前端互斥)

| 包 | 版本 | 许可 | 说明 |
|---|---|---|---|
| `org.commonmark:commonmark` | 0.33.0 | **BSD-2-Clause** | CommonMark 参考实现的口径最正;扩展(gfm-tables / strikethrough / task-list-items)同版可用;**612 将采用** |
| `com.vladsch.flexmark:flexmark` | 0.64.8 | BSD 系(Atlassian 许可头) | 功能多(GFM 全),但**更新停滞**;API 重 |
| `org.jetbrains:markdown` | 0.7.18 | Apache-2.0 | IDEA 的解析器,纯 Kotlin;文档/生态少,校验器要自己遍历 |

### 6.8 三条成形的组合(用户可比对的整体方案)

| 组合 | 写 | 读 | 代价 / 风险 |
|---|---|---|---|
| **① Tiptap 链(本票选)** | Tiptap + `@tiptap/markdown`(marked) | react-markdown(remark)+ rehype-sanitize | 两个解析器(marked/remark)已先不一致一次,后端再第三次(commonmark-java) |
| ② Milkdown 链 | Milkdown(remark 驱动) | react-markdown(remark)+ rehype-sanitize | 编辑与渲染**同一套 remark**,前端内部一致性更好;封装厚、社区小 |
| ③ ProseMirror 自装 | ProseMirror + `prosemirror-markdown` | 自写/AST 映射 | 一致性最可控,工作量最大(估 2–3 倍) |
| ④ 一体化编辑器 | bytemd / Vditor / Toast UI | 编辑器自带(不可复用) | 落地最快,渲染无法复用到只读页,主题/样式锁死 |
| ⑤ 不升级编辑器 | 保留 textarea(阶段 1 现状) | react-markdown | 零编辑器成本;放弃 SRS §6/§7(混合编辑、Slash) |

### 6.9 本票已验证/未验证边界(诚实边界)

- **验证过**:Tiptap 往返 13 夹具、粘贴清洗、Slash 触发边界、体积、版本/许可。
- **未验证**:上表 ①②③④⑤ 中除 ① 外**一条都没跑过**;② 的一致性优势是设计推论,不是实测。
- **推翻成本**:最后可逆点 = 615(编辑器实现)开工前;过了则返工 613 的渲染侧与 615 的编辑器封装。
