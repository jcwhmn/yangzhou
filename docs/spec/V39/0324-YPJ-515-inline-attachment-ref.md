# Spec 0324 — YPJ-515 正文内引用上传文件 URL(方案 B:稳定 URL 直贴)

> 来源:YPJ-500 手测——上传文件在正文里无引用形态(spec 0301 §2.3 否决 markdown 内嵌)。
> **形态决策:用户未最终拍板,本 spec 按方案 B 实现;A/C 两案记录在 §5,用户 manual test 看实际效果后可翻案**(翻案 = 改渲染层,§5 记录了各自代价)。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 附件区每行 +「复制链接」;正文(评论 body + description)粘贴 URL 即引用 |
| 数据面 | 无迁移。新增 1 个只读端点(稳定规范 URL)+ 正文纯文本里出现约定形态 URL |
| 视图 | 评论 body 行内渲染引用 chip;description TextField 下方引用预览(仅检测到引用时) |
| 可观测面 | 无 |
| 反向操作 | revert 即回退;正文里的 URL 文本仍可读(方案 B 的固有优点) |

## 1. 需求(范围/非目标)

- **范围内**:①稳定规范 URL 端点;②附件区「复制链接」;③评论 body 行内引用渲染;④description 引用预览。
- **非目标**:markdown 渲染(0301 已否决,维持纯文本);粘贴即转引用的编辑器改造;引用的权限再校验(沿用既有 download-url 权限语义);description 编辑态行内渲染(TextField 技术限制,见 §2)。

## 2. 详细设计

### 规范 URL 形态(契约)

```text
{origin}/api/items/{itemId}/attachments/{objectId}
```

- 复制时带 `window.location.origin`;识别正则同时接受相对形态 `/api/items/…/attachments/<uuid>`(正文从 API/CLI 回流时可能是相对路径)。
- **presigned URL 永不进正文**(临时签名,过期即死链)。

### 后端(唯一契约改动)

| 文件 | 改动 |
| --- | --- |
| `AttachmentController.kt` | + `GET /api/items/{itemId}/attachments/{objectId}` → **302** 重定向到 presigned download URL(复用 `service.downloadUrl`);附件不存在 = 既有 404 形状 |
| `backend/script/api.http` | 同步新端点(handoff 硬规矩) |

### 前端

| 文件 | 改动 |
| --- | --- |
| `web/lib/attachmentRefs.ts` | 纯函数 `parseAttachmentRefs(text)` → `Array<{kind:"text"\|"ref", …}>`;lib 门禁范围(行 ≥95/分支 ≥90) |
| `components/AttachmentRefBody.tsx` | text 段按 `whiteSpace:"pre-wrap"` Typography 渲染;ref 段渲染行内 chip(「📎 附件」,点击 → 既有 `onDownload(attachmentId)` presigned 打开);download 404 → toast「附件不存在或已删除」 |
| `CommentsTab.tsx` | body 的 `<Typography>{c.body}</Typography>` → `<AttachmentRefBody text={c.body} onDownload={…}>`;下方结构化 attachmentIds chip 区不动 |
| `AttachmentsTab.tsx` | 每行 +「复制链接」按钮 → `clipboard.writeText(origin + 规范 URL)`;新增 `itemId` prop(自 page 下行) |
| `page.tsx` | description TextField **下方**加 `<AttachmentRefBody>` 预览(仅 `parseAttachmentRefs` 检出引用时渲染;零检出零渲染,不破坏 spec 0279 主列布局) |
| `texts.ts` | + `attachmentsCopyLink` / `attachmentRefChip` / `attachmentRefMissing` 文案 |

### 状态×动作真值表

| 正文内容 | 渲染 | 点击 |
|---|---|---|
| 纯文本(含普通 URL) | 原样文本 | 无 |
| 规范 URL(uuid 存在) | 行内「📎 附件」chip | 302 链路 presigned 打开下载 |
| 规范 URL(附件已删) | 同上 chip | 404 →「附件不存在或已删除」 |
| 任意其它 URL(非规范形态) | 原样文本 | 无(本票不做通用链接渲染) |

## 3. 测试用例矩阵

**后端**
- 集成(参照既有 attachment 测试):`GET …/{objectId}` → 302,Location 含 presign 参数;不存在 objectId → 404 错误形状。

**前端单测**
- `attachmentRefs.test.ts`:无引用 / 相对形态 / 绝对形态 / 混合段序保持 / 非 uuid 相邻字符不误吞(边界)/ 空串。
- `CommentsTab.test.tsx`:body 含规范 URL → 渲染 chip + 文本段保留;普通 URL 不渲染 chip。
- `AttachmentsTab.test.tsx`:复制链接写入剪贴板为规范形态。
- 改前端后必跑 `node --test scripts/visual-lint.test.mjs`。

## 4. 手工测试用例(票面验证清单)

- [ ] 附件区点「复制链接」→ 正文粘贴 → 评论/描述侧出现行内附件 chip → 点击能下载
- [ ] 删除被引用的附件 → 再点 chip → 中文「附件不存在或已删除」,正文文本不受损

## 5. 备选方案记录(未采纳,翻案代价在此)

- **方案 A(行内标记 token,如 `[[附件:a1b2…]]`)**:语义更强、可携带文件名。代价:标记格式成为契约,改格式 = 数据变更;需配「复制引用」而非 URL;正文对非本系统客户端不自解释。翻案代价:改解析层(`attachmentRefs.ts`)+ 附件区复制内容,**无迁移**(正文仍是纯文本)。
- **方案 C(编号引用 `[附件1]`)**:最轻打字流。代价:引用位置与正文脱节;description 侧无结构化 attachmentIds,需 item 级关联元数据 = **契约/迁移变更**,最重。翻案代价:含迁移,慎选。
- **方案 B(本 spec)**:正文永远自解释;唯一契约面 = 新增只读 302 端点。

## 6. As-built

- 后端:`AttachmentController.reference` = `GET /api/items/{itemId}/attachments/{objectId}` 302 → presigned;集成测试 2 用例(302 Location 断言 / 404)。注意:Location 头对非 ASCII 文件名 percent-encode,测试用 ASCII 文件名断言。
- 前端:`lib/attachmentRefs.ts`(解析 + URL 构造,7 用例)+ `AttachmentRefBody.tsx`;引用 chip 文案「📎 附件」(正文里没有文件名,拿文件名需额外查询,方案 B 有意不带);失败提示为 chip 上方共享一行(非逐 chip)。
- 单测 +10(attachmentRefs 7 / CommentsTab 2 / AttachmentsTab 1);vitest 全量 1156 绿;ratio 15.36 PASS;visual-lint 绿;api.http 已同步。
- `next-env.d.ts` format:check 告警为 main 存量,非本票。
