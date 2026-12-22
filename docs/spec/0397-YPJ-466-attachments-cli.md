# 0397 —— YPJ-466 附件前端化:售票面残量(CLI 附件命令 + 验收收口)

> 票:[YPJ-466](../../docs) · sprint:V42 插队缓冲区 · 作者:老大 · 2026-12-23
> **本文档的范围声明**:票面原文写于 2026-12-12(当时「后端 API 完整,web/CLI 均无入口」)。2026-12-23 逐项核对后,**web 侧入口早已落地**(见 §2 证据表),真正残量 = ①CLI 无任何附件命令 ②item/description 附件无 e2e 覆盖 ③comment 附件「删除」语义需与现有实现对齐。本文只覆盖残量,**不重做 web 侧**。

## 1. 目的与范围

- 让 yz CLI 具备附件能力(票面「web/CLI 均无入口」中的 CLI 一半):`list / upload / download / rm` 四个命令。
- 补齐 YPJ-466 票面验收里缺的自动化:e2e 覆盖 item 附件主路径(上传 → 列表 → 下载 → 删除)。
- 非目标(明确不做):不改后端 API 形状;不做 comment 的单条附件删除端点(见 §5 决策 1);不动 web 侧已落地组件;不做 CLI 批量递归上传。

## 2. 现状核对(2026-12-23 实查,证据在左表右列)

| 票面验收项 | 现状 | 证据 |
|---|---|---|
| description 附件 上传/下载/删除 | **已完成** | `web/app/p/[key]/i/[itemId]/page.tsx` 描述区「上传附件」+ `AttachmentsTab.tsx`(上传多选/复制规范链接/下载/删除) |
| 正文内联附件引用可点 | **已完成** | `AttachmentRefBody.tsx` + `MarkdownBody`(YPJ-513/514) |
| comment 附件 上传 | **已完成** | `CommentsTab.tsx` 草稿 chip(`uploading/failed` 态)+ `handlePaste`(YPJ-616,spec 0388) |
| comment 附件 预览 | **已完成** | `CommentThumb`(presigned 缩略图,图片型);`CommentService.create` 把 `attachmentIds` 链到 `commentObjectId` |
| comment 附件 删除 | **仅「发送前移除草稿 chip」+「删整条评论」** | 无单条附件删除端点;`commentObjectId` 只在建评论时写入 |
| 权限(非成员拒) | **已完成(集成测守)** | `AttachmentService.register` 行 10 `projectGuard.requireMember`;读/删同 gate |
| CLI 入口 | **缺失** | `yz --help` 无附件命令;`backend/cli/src/main/kotlin/yangzhou/cli/` 仅 `Main/ApiClient/SessionStore/ExportImport` |
| e2e 两处主路径 | **只测 comment 侧** | `web/e2e/comment-attachments.spec.ts`;grep `attachment` 无其它 e2e 文件 |

## 3. CLI 命令契约(新增,`yz attachments <verb>`)

所有命令第一参都接受 `<KEY-N|itemId>`(与 `items show` 同口径,`resolveItemId` 复用)。

| 命令 | 行为 | 输出 |
|---|---|---|
| `attachments list <ref> [--json]` | `GET /api/items/{id}/attachments` | 表格:`objectId 前 8 位 / 文件名 / 大小 / 类型`;空 → `(无附件)` |
| `attachments upload <ref> <文件>... [--json]` | 逐个:读文件 → `POST .../attachments`(filename=文件名, contentType 由扩展名猜, sizeBytes=实际字节)→ `PUT uploadUrl`(带注册时的 contentType,**不带** Authorization)→ 打印 | 每行:`已上传:文件名(objectId)`;`--json` 打印注册响应数组 |
| `attachments download <ref> <objectId\|文件名> [--out <路径>]` | `GET .../attachments/{objectId}/download-url` → 无鉴权 `GET` presigned → 写文件 | `已下载:文件名(字节)→ 路径` |
| `attachments rm <ref> <objectId\|文件名>...` | `DELETE .../attachments/{objectId}` | 每行:`已删除:文件名/objectId` |

### 3.1 分支真值表(CLI 侧,可单测的纯决策)

| 输入 | 判定 | 结果 |
|---|---|---|
| `<objectId\|文件名>` 解析 | 先按 UUID 直配,否则按文件名匹配 | 命中 1 条 → 用其 objectId |
| 同 □ | 文件名匹配到 ≥2 条 | 报错 `文件名不唯一(同名 N 条),请用 objectId`;不猜 |
| 同 □ | 均未命中 | 报错 `附件不存在: <入参>` |
| `upload` 文件不存在/是目录 | 本地前置 | 报错,不发请求 |
| `upload` 0 字节 | 本地前置(对齐 spec 0327 前端语义) | 报错 `文件不能为空`,不发请求 |
| `upload` 扩展名/体积非法 | 交后端(唯一真值源) | 透传后端 400 文案 |
| `upload` register 成功但 PUT 失败 | 后端已留 attachment 行 | 报错并提示 `yz attachments rm <ref> <objectId>` 清理 |
| `download` 无 `--out` | 落当前目录,文件名取响应里的 `filename` | 同名文件存在 → 覆盖(CLI 语义,不交互) |
| `download` `--out` 指向已存在目录 | 拼 `filename` | 写 `<目录>/<filename>` |

### 3.2 contentType 猜测(CLI 本地,纯函数)

扩展名白名单 → MIME:png/jpg/jpeg/gif/webp、pdf、txt/md、csv、zip、xlsx/docx/pptx、mp4、json。**未识别扩展名 → `application/octet-stream`**(由后端白名单先拦,CLI 不重复维护名单——名单只在 `props.allowedExtensions` 一处)。

## 4. e2e 补全(slice B)

新增 `web/e2e/item-attachments.spec.ts`(或并入现有附件 spec,实现时定):
1. 上传:在附件区用 `setInputFiles` 上传 1x1 PNG(与 616 同款最小编码)→ 列表出现文件名。
2. 下载:点「下载」→ 断言发出了 `download-url` 请求且返回 200(不回真开新标签页;presigned PUT/GET 走 `page.route` 兜底,理由同 616 的 CORS 注释)。
3. 删除:点删除 → 确认框 `page.on("dialog")` 接受 → 列表回到空态。
4. 非成员:`page.route` 或 API 直调断言 403/404(选 e2e 里最省的一条;若后端集成测已覆盖,只留注释指向)。

## 5. 开放决策(动工前请人复核)

1. **comment 附件「删除」口径**:现实现只能删整条评论(附件随之),或发送前移除草稿 chip。票面验收写的「comment 附件删除主路径」按哪种读法?**本 spec 取「草稿移除 + 删评论」为既有语义,不新增端点**(与现有行为一致的最小读法)。若要求「评论发出后单条删附件」,需新增端点 + `commentObjectId` 清空语义,另立票。
2. **CLI 上传是否走 presign 直传**:本 spec 走「register → PUT 直传」,与 web 同路径(字节不经后端,后端也不代理)。若希望 CLI 后端起代理上传(便于无公网 presign 环境),需新增端点,另立票。
3. `--out` 已存在同名文件的覆盖语义(§3.1 取覆盖):若希望拒绝覆盖,改为报错即可,一行差。

## 6. 验收标准

- [ ] `yz attachments list/upload/download/rm` 四个命令可用,`--json` 可机器读。
- [ ] CLI 单测:文件名解析三分支(命中/不唯一/不存在)、contentType 猜测、0 字节前置拦截(不触网)。
- [ ] `yz attachments upload` 用真实栈(8082)实跑一次:上传 → list 可见 → download 字节一致(sha 或 size 对照)→ rm 后不可见。
- [ ] e2e:`e2e:web/e2e/item-attachments.spec.ts`(上传/下载/删除主路径)。
- [ ] 非成员拒仍由既有 `requireMember` 守(不新增断言重复测;票面该项标「继承」)。
- [ ] `gradle build` + `gradle :cli:test` 绿;web `tsc`/`vitest`/`format` 绿。

## 7. 影响面 / 改动文件(预估)

```
backend/cli/src/main/kotlin/yangzhou/cli/Main.kt          + attachments 分派与表格输出
backend/cli/src/main/kotlin/yangzhou/cli/ApiClient.kt     + putBytes(无鉴权)/ getBytes(无鉴权)
backend/cli/src/main/kotlin/yangzhou/cli/Attachments.kt   (新)文件解析/contentType/上传下载编排
backend/cli/src/test/kotlin/yangzhou/cli/AttachmentsTest.kt (新)纯决策单测
web/e2e/item-attachments.spec.ts                          (新)
backend/script/api.http                                   (无变化:附件端点 §18 已覆盖;若加 CLI 专属负例再说)
```