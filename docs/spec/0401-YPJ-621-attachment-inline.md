# 0401 —— YPJ-621 M3-4 平台附件内联图(图片策略统一)

> 票:YPJ-621(M3-4,伞票 YPJ-629)· sprint:V41 Markdown 内容能力 · 作者:老大 · 2026-12-24
> 前置核对:M1-2(附件引用,spec 0324/0397)已合;Markdown 渲染(spec 0378)已合,`img` 组件现为「一律不渲染,降级链接」(D4);sanitize 已放行 `img[alt,src,title]` 但 src 协议白名单仅 http/https。

## 1. 目的与范围

Markdown 图片语法 `![alt](URL)` 统一为**仅平台附件**:

- **做**:规范附件 URL 的 `![alt](…)` 内联渲染(经 302 稳定引用);外链/非法 src 保持 D4 降级(链接文本);slash 编辑器入口 `/图片` `/附件`(选/传文件后插入引用);alt 全程保留;粘贴贴图链路不变。
- **不做**:外链图片代理/缓存;缩略图优先(全图直出,`thumbnail-url` 另票);`attachment:<id>` 裸 ID 语法(见 §6 D1);相册/多图预览。

## 2. 术语

- **规范引用 URL**:`GET /api/items/{itemObjectId}/attachments/{objectId}`(spec 0324)——302 到 presigned,临时签名不进正文;`downloadUrl` 内做权限校验(非成员 403)。
- **内联图**:渲染为 `<img>` 且 src 指向规范引用 URL 的图。
- **降级**:不渲染 `<img>`,渲染 alt 为链接文本(外链)或纯 alt(非法),与现 D4 行为一致。

## 3. 数据语义

零 schema 变更。正文里图片就是 Markdown 标准语法 + 规范 URL,复制/导出/纯文本化不失真。渲染层按 src 形态分流:

- src 匹配规范引用 URL(origin 可缺省)→ 内联 `<img>`。
- 其余(http 外链、data:、非规范相对路径、空)→ 降级。

sanitize:img src 协议白名单需放行**站内相对路径**(现仅 http/https 会把规范相对形态的 src 剥掉);放行后由渲染层形态校验兜底(sanitize 层只挡危险协议,内联与否由组件决定)。

## 4. 分支真值表

| 输入 | 期望 |
|---|---|
| `![截图](规范URL)`,有权限 | 内联 `<img>`,src=规范引用 URL(302 直取);alt 原样 |
| 同上,附件已删/无权限(302 目标 403/404) | img onerror → 降级为 alt 链接文本(不裸破图) |
| `![x](https://外链/a.png)` | 不加载,降级链接文本(D4 不变) |
| `![x](javascript:…)` / `data:` | sanitize 剥 src → 纯 alt 文本 |
| `![x]()` / 非规范路径 | 降级,alt 原样 |
| slash `/图片` | 打开文件选择 → 上传成功 → 光标处插 `![文件名](规范URL)` |
| slash `/附件` | 同上,插附件引用行(0378 既有引用形态,非 img) |
| 粘贴截图 | 既有上传链路不变,零回归 |

## 5. 切片(24h = 3 段,各自验证绿)

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 渲染 | `MarkdownBody` img 组件分流(规范→内联,含 onerror 降级)+ sanitize 放行站内相对 src + MarkdownXss 回归 + vitest(内联/外链/无权/alt 五分支) | vitest + tsc + ratio |
| S2 编辑器入口 | slash `/图片`、`/附件` 命令(经 storage 注入页面上传回调,panelMounted 同款模式)+ 组件测 | vitest |
| S3 e2e | 上传→插入→内联渲染主路径;外链不加载 | `e2e:web/e2e/attachment-image.spec.ts` |

交付:`move QA`,清单 = `e2e:web/e2e/attachment-image.spec.ts`(+ `api.http` 若动后端;S1–S3 预计零后端改动,后端 302/权限/缩略图均已在 0320/0324 落地)。

## 6. 开放决策(请人复核)

1. **裸 ID 语法不做**:`![alt](attachment:<uuid>)` 需要渲染层带 item 上下文反查(评论与描述的 item 不同页,注入成本 > 收益;规范 URL 已可复制即用)。若 CLI/导出场景需要,另票。
2. **内联图直出全图,不走缩略图**:`thumbnail-url` 未生成时 404,先缩略后全图的两跳加载逻辑复杂;大图性能如成问题另票优化。
3. **slash 入口放 S2**:`/图片` `/附件` 要把页面的上传回调注进编辑器 storage(评论与描述两处接线),若你只想要渲染侧,S2 可砍(工时 24h→16h)。

## 7. 验收标准(对齐票面)

- [ ] 外链图片不加载(降级为链接)——真值表 3 行
- [ ] 平台附件内联图 + 权限校验测试——真值表 1/2 行(S1 vitest 覆盖无权降级)
- [ ] slash 入口上传插入(S2,若保留)
- [ ] `tsc`/`prettier`/`vitest`/ratio 全绿;e2e 归 QA

## 8. 影响面

```
web/lib/markdownSanitize.ts            img src 协议白名单放行站内相对形态
web/components/MarkdownBody.tsx        img 组件分流 + onerror 降级(AttachmentLink 复用)
web/lib/content/slashCommands.ts       +图片/附件命令(经 storage 回调)
web/app/.../description/DescriptionEditor.tsx、comments/CommentEditor.tsx   上传回调接线(S2)
web/e2e/attachment-image.spec.ts       (新,S3)
(后端零改动)
```
