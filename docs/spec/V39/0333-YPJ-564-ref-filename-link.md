# Spec 0333 — YPJ-564 正文链接渲染:URL 可点 + 附件引用显示文件名

> 来源:2026-12-17 用户手测 YPJ-515 + 用户提问。现状(方案 B 基线,`2ac26c76`):comment body 与 description 预览里只有规范附件 URL 渲染为「📎 附件」chip,其余 http(s) URL 是纯文本;附件 chip 不显示文件名。本票 = 方案 B 的渲染升级,**契约不变**(正文里的文本形态不变,只改显示层)。

## 0. 影响面清单

| 面 | 回答 |
| --- | --- |
| 入口 | item 详情页两处:comment body(`CommentsTab` 经 `AttachmentRefBody`)+ description 预览块(`page.tsx` 经 `AttachmentRefBody`)。渲染器共用,无新入口 |
| 数据面 | 无(零接口零迁移;文件名来自已加载的 `GET /attachments` 列表,不发新请求) |
| 视图 | ①正文 http(s) URL 变可点链接;②附件 chip 变「文件名 link」;③查不到文件名降级短 id。其余视图零变化 |
| 可观测面 | 无 |
| 反向操作 | revert 即回退;正文原始文本形态始终不变(复制/编辑拿到的是原文) |

## 1. 需求(范围/非目标)

范围内:
1. 正文切段从两型扩为**三型**:普通文本 / 通用 URL(http/https)→ 可点链接(`target="_blank"` + `rel="noopener noreferrer"`,只认 http/https,`javascript:` 等协议不渲染为链接)/ 规范附件 URL → 文件名 link。
2. 文件名来源:attachmentId 在已加载的 item 附件列表里查 `filename`;查不到 → 显示短 id(前 8 位),点击失败走既有 missing 提示(「附件不存在或已删除」)。
3. description 预览与 comment body 共用同一渲染器(既有形态)。
4. 单测:通用 URL 可点 / `javascript:` 不渲染为链接 / 文件名命中 / 未命中降级 / 多段序保持。

非目标:markdown 渲染;A 方案标记 token 翻案(spec 0324 §5,维持方案 B);附件区/上传/删除行为零改动。

## 2. 详细设计(代码级)

| 文件 | 改动 |
| --- | --- |
| `web/lib/attachmentRefs.ts` | `AttachmentRefSegment` 增加 `{ kind: "url"; value: string }`。解析策略:先跑既有 `REF_RE`(规范附件 URL,含无 origin 相对形态),再把剩余 text 段按 `https?:\/\/\S+` 切出通用 URL 段;**规范附件 URL 优先级高于通用 URL**(一个匹配位置不会同时是两型)。段序保持。`attachmentRefUrl` 不变 |
| `web/app/.../components/AttachmentRefBody.tsx` | ①props 增加 `attachments: AttachmentDto[]`(文件名查询源);②`ref` 段:label 从「📎 附件」换成列表内查到的 `filename`,渲染为 link 样式(下划线/主色,click 走既有 `onGetUrl` 下载),查不到 label = 短 id;③`url` 段:`<a href={value} target="_blank" rel="noopener noreferrer">`;④missing 提示逻辑照旧;⑤纯文本短路分支照旧 |
| `web/app/.../page.tsx` | description 预览的 `<AttachmentRefBody>` 传入 `attachments`(已持有,`useItemAttachments`) |
| `web/app/.../components/CommentsTab.tsx` | props 增加 `attachments` 并下发给内部 `AttachmentRefBody`;page 调用点传入 |
| `web/lib/texts.ts` | `attachmentRefChip` 文案可能退役(改用文件名/短 id);若有其他引用先 rg 实锤再动 |

否决的备选:
- **在解析器里用一个大正则一次切三型**——ref 与 url 两条正则优先级交织,可读性差且易回归 515 已验证行为;先 ref 后 url 的两遍切分改动最小。
- **文件名查不到时发请求补查**——列表未含 = 已删/跨 item,票面明确降级,不发新请求。
- **Chip 换 MUI Link 组件**——ref 点击走异步 `onGetUrl` 而非直接 href,语义是按钮型 link;保留 `<a>`/onClick 组合,样式向链接靠即可,不引新组件形态。

## 3. 状态×动作真值表(显示层)

正文段类型 × 渲染:

| 段类型 | 判定 | 显示 | 点击 |
| --- | --- | --- | --- |
| 普通文本 | 其余 | 原样(保留空白/换行) | 无 |
| 通用 URL | `http(s)://` 且非规范附件 URL | 文本作链接,主色+下划线 | 新标签打开,`rel="noopener noreferrer"` |
| 附件引用·命中 | 规范 URL 且 id 在列表 | 文件名 link(📎 前缀去掉,以文件名为准) | `onGetUrl` 取下载直链新标签打开 |
| 附件引用·未命中 | 规范 URL 但 id 不在列表 | 短 id(前 8 位,次要色)link | 取直链失败 → 显示「附件不存在或已删除」 |
| `javascript:`/伪协议 | 非 http(s) | 纯文本 | 无(不渲染为 `<a>`) |

页面示意(评论 body,现状 → 目标):

```
现状: 详见 https://example.com/a 和 {origin}/api/items/<uuid>/attachments/<uuid>
      → "详见 https://example.com/a 和 [📎 附件]"

目标: 详见 https://example.com/a(可点) 和 抄摘.md(可点,点击下载)
```

## 4. 测试用例

单元(attachmentRefs.test + AttachmentRefBody 相关组件测试):
- 通用 URL 切出 `url` 段;与规范附件 URL 混排段序正确
- `javascript:alert(1)` 不产出 url 段(保持 text)
- ref 命中:label = filename;未命中:label = 短 id
- 既有 515 用例全绿(解析器向后兼容:纯文本/纯 ref 行为不变)

## 5. 手工测试用例(供 QA/manual)

- [ ] 评论正文贴一个 https 链接 → 显示为可点链接,新标签打开
- [ ] 评论正文贴 `javascript:alert(1)` → 显示为纯文本,点击无反应
- [ ] 评论正文贴已上传附件的规范链接 → 显示为文件名 link,点击下载
- [ ] 附件删除后旧引用 → 显示短 id,点击出「附件不存在或已删除」
- [ ] description 预览同上四条共用行为

## 6. As-built

- 实现与 §2 一致:`attachmentRefs.ts` 两遍切分(先 REF_RE 后 URL_RE);URL_RE 用 RFC 3986 合法字符集(初稿 `\S+` 会吞后随中文,实锤改字符集,单测「三型混排」拦住)。
- `AttachmentRefBody`:props 加 `attachments: AttachmentDto[]`;ref 段命中显文件名(主色 link,点击 `onGetUrl`),未命中显前 8 位短 id(次要色),取直链失败出既有 missing 提示;url 段 `Box component="a"` + target/rel。`attachmentRefChip` 文案退役(texts.ts 删行,rg 实锤无其他引用)。
- 接线:page.tsx 两处(description 预览 + CommentsTab)传 `attachments`;CommentsTab 加 prop 下发。
- 测试:lib 新增 4 用例(URL 切段/javascript: 防注入/ref 优先/三型混排),组件新增 AttachmentRefBody.test.tsx 4 用例,CommentsTab 两个 515 用例改断言新形态;全量 vitest 1160 绿 / ratio 15.42 ≥ 8 / visual-lint fail 0 / tsc 0 错 / format:check 仅生成文件 next-env.d.ts 预存 warn(非本票面)。
- 门禁探针:改动前基线同 warn,与代码无关。

### 用户手测结果(2026-12-18)

comment 侧 5 条全过。description 侧:正文(可编辑 TextField)内 URL 不成链接,下方预览块链接有效且可点。

**实锤归因**:description 是可编辑 `TextField`(multiline input),input 内容在 DOM 上不可能成链接;预览块是唯一渲染面,且当前触发条件 = 含 `ref` 段(纯 URL 描述不出预览)。

**用户决策 = C(2026-12-18)**:维持现状,不放宽预览触发、不改编辑态。理由:description 后续还有较多工作,待专门票一并处理。本票不做变更。
