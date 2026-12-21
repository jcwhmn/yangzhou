# 0383 — YPJ-640 U3 描述渲染区「按纯文本查看」切换

- **日期**:2026-12-22
- **票**:YPJ-640(父 YPJ-610 伞;sprint V41)
- **权威依据**:spec 0378(MarkdownBody)、spec 0382(折叠/深链);`docs/requirement/Markdown 内容能力 SRS.md` §5.9(回退);YPJ-626 阶段 1 出口判据「可切换按纯文本查看」

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | 详情页描述区(渲染区上方一个切换按钮) |
| **数据面** | 无(纯展示偏好,不落库、不进 URL) |
| **视图** | `MarkdownBody` 增 `plainText` prop;`page.tsx` 增切换态 + 按钮 |
| **可观测面** | 无 |
| **反向操作** | 可逆:删 prop 与按钮即回退 |

## 2. 需求与现状实锤

- 626 出口判据要求「可切换『按纯文本查看』还原旧观感」。2026-12-22 存量抽样实锤:全局无任何纯文本开关,仅 `MarkdownErrorBoundary` 在渲染异常时回退纯文本。
- `MarkdownBody`(MarkdownBody.tsx:257)已有纯文本渲染形态(错误边界 fallback,`pre-wrap`),复用同一形态即可,不新建组件。
- 折叠按钮在 `MarkdownBody` 内部;深链初始展开(spec 0382)依赖 hash。

## 3. 详细设计

### 3.1 MarkdownBody:`plainText` prop

- 签名加 `plainText?: boolean`(缺省 false)。
- `plainText === true` → **早退纯文本形态**:`<Typography variant="body2" component="div" sx={{ whiteSpace: "pre-wrap" }} data-testid="markdown-body-plain">{text}</Typography>`。
  - 不折叠:纯文本模式的目的就是「还原旧观感」,旧观感是全文直出;且全文可见才能 Ctrl+F / 复制。
  - 不生成 slug、不渲染附件引用叶子、不注入任何语义标签。
  - `data-testid` 换名(`markdown-body-plain`),让既有 e2e/单测的 `markdown-body` 断言语义不变。
- Markdown 模式零改动(含折叠、深链初始展开、错误边界)。

### 3.2 page.tsx:切换入口

- 描述区渲染容器(`descRef` 的 Box)上方加一行右对齐 `TextButton`:
  - 当前 Markdown 模式 → 文案「按纯文本查看」;纯文本模式 → 「按 Markdown 查看」。
- 文案外置到 `web/lib/texts.ts`(`markdown.viewPlain` / `markdown.viewMarkdown`)。
- 状态 `const [plainDesc, setPlainDesc] = useState(false)`,**不持久化**:刷新回默认 Markdown(纯展示偏好,不做 storage;要记住偏好另立票)。
- 切到纯文本时点深链:不滚(纯文本无标题 id)——可接受,不改 spec 0382 行为。

### 3.3 不做

- 评论区不跟进(评论短、入口密集;若需要另立票)。
- 不做全局偏好(存储 / 用户设置)。
- 不改编辑态 textarea。

## 4. 测试(用例矩阵)

| # | 动作 | 断言 |
|---|---|---|
| P1 | `plainText` + 含标题/表格/列表/代码的文本 | 无 h1–h3/table/pre/ul 语义标签;`markdown-body-plain` 存在;全文可见 |
| P2 | `plainText` + 超 800 字长文本 | 不折叠(无「展开」按钮),全文长度 = 原文长度 |
| P3 | `plainText=false`(缺省) | 与现状一致:语义标签、折叠、slug 仍在(`markdown-body` 存在) |
| P4 | 纯文本 → Markdown 切回 | 语义标签恢复、折叠恢复 |

## 5. 验收标准

- [ ] P1–P4 全绿;`MarkdownBody` 既有 14 用例回归绿
- [ ] `npm test` + `tsc` + `format:check` + `visual-lint` + ratio 绿;后端零 diff
- [ ] 真机(dev)一条:描述区切换两种模式,内容完整、无闪烁、刷新回默认(落票面验证清单)

## 6. As-built

- 实现 = 计划原样:`MarkdownBody` 加 `plainText?: boolean`(true 早退 `markdown-body-plain` 的 pre-wrap Typography,零语义标签、不折叠);`page.tsx` 描述区上方右对齐 `Button` 切 `plainDesc` 态(不持久化);文案入 `texts.markdown.viewPlain/viewMarkdown`。4 文件 +47/−3。
- 用例 P1–P4 全落(MarkdownBody.test):零语义标签、超长不折叠、缺省不变、切回恢复;全量 1266/1266 绿。
- 验证:`npm test` 1266/1266(含覆盖率门禁)、`tsc` 0 错、`format:check` 绿、`visual-lint` 6/6、ratio 2937/180 = 16.32 ≥ 8(后端零 diff)。
- 真机(dev 8081 + next dev 3010,探针票已删):Markdown 模式 h2×1 + table×1;点「按纯文本查看」→ `markdown-body-plain` 812 字、语义标签 0、`white-space: pre-wrap`、不折叠;点「按 Markdown 查看」→ h2 恢复。
- 偏差:无。