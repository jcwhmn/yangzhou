# 0301 — YPJ-500 附件能力:评论贴图(手测留痕)+ comment 级附件

> 票 YPJ-500(est 8h)。来源:2026-12-15 用户手测 YPJ-483 提出——手测留痕/缺陷截图要能贴进评论。现状实锤:后端附件链路齐备(V38,`yangzhou.api.business.attachment`,presign 直传直取),前端全仓零引用(rg `attachment|presign` web = 0 命中),表只挂 item。
> spec 编号 0301:0300 已被远端 `feat/YPJ-507-calendar-week-grid`(老大,未合)占用;main 里 0299 双号(0299-YPJ-411 / 0299-YPJ-509)为既有事实,不属本票处理。

## 0. 影响面清单

| 面 | 回答 |
| --- | --- |
| 入口 | item 详情页新增「附件」tab(S1:上传/下载/删除);评论框粘贴(Ctrl+V)与文件选择(S2);CLI 不暴露附件;api.http 同步;无定时/webhook 触发 |
| 数据面 | S1 零 schema。S2:`attachment` 加可空 `comment_object_id uuid` + FK → `comment(object_id)` on delete set null(V98 房规同款)+ 普通索引;存量行 null = 天然 item 级,零回填。写路径:register 原样不动;comment create 顺手回填附件行 `comment_object_id`(校验:同 item、未被其它评论占用);S3 字节流不经后端不变 |
| 视图 | item 详情 +1 tab「附件」;评论卡 body 下方缩略图条;看板/sprint/backlog/甘特/表格/通知/搜索 零变化 |
| 可观测面 | 无新 activity kind、无新通知(附件端点 V38 起即无 activity,本票不扩白名单,如实维持);comment 通知链路不变 |
| 反向操作 | 删附件 = 既有 DELETE(S3 best-effort,失败仅 WARN);删评论 → 附件行 set null 留存为 item 级(D2,待拍板);删 item → 附件行 FK cascade(V38 既有,S3 字节残留 = 既有行为,本票不扩);重复上传同名文件 = 新行(objectKey 含 UUID,无覆盖);评论渲染遇附件已删 → 前端隐藏该缩略图 |

## 1. 需求(范围/非目标)

**切片(票面已建议,按垂直切片各自独立合并):**

- **S1 item 级附件 UI**(后端已有,零 schema):详情页「附件」tab——上传(选择文件 → presign PUT 直传)、列表(文件名/大小/类型)、点击下载、删除。后端 `enabled=false` 或失败给中文错误提示。
- **S2 comment 附件**:评论框粘贴/选择图片 → 即时上传为草稿附件 → 发送时随评论提交 attachmentIds → 评论卡渲染缩略图,点击取新 download-url 看原图。

**非目标**:拖拽上传区(粘贴+选择够用);图片压缩/服务端缩略图(D3);附件 activity/通知;CLI 附件;编辑已有评论的附件(只能删评论重发);S3 字节残留清理(既有行为)。

## 2. 详细设计(代码级)

> ⚠️ **契约变更标注(S2,不可逆类)**:`POST /api/items/{itemId}/comments` 请求体 + 可空 `attachmentIds`,`CommentDto` 响应 + `attachments` 数组。additive 且向后兼容(旧客户端不传 = 行为不变),但属对外 API 形状变更,合并即对外承诺。

### 2.1 S1 文件与改动(纯前端,~2-3h)

| 文件 | 改动 |
| --- | --- |
| `web/lib/texts.ts` | `detailTabs` 加「附件」;新增附件文案(上传/空态/失败/删除确认,中文外置) |
| `web/app/p/[key]/i/[itemId]/components/AttachmentsTab.tsx` | 新组件:挂载取 `GET /items/{id}/attachments`;上传 = hidden file input → `POST .../attachments` 拿 uploadUrl → `fetch(uploadUrl, {method:"PUT", body:file, headers:{Content-Type}})`;下载 = 点文件名先 `GET .../download-url` 再 `window.open`;删除 = 确认后 DELETE |
| `web/app/p/[key]/i/[itemId]/page.tsx` | 挂第 9 个 tab |
| 测试 | `AttachmentsTab.test.tsx`(mock `lib/api`:列表渲染/上传链/删除链) |

### 2.2 S2 文件与改动(全链,~4-5h)

**后端:**

| 文件 | 改动 |
| --- | --- |
| `V102__attachment_comment_link.sql` | `alter table attachment add column comment_object_id uuid;` + `fk_attachment_comment` FK → `comment(object_id)` on delete set null + `ix_attachment_comment`;头部注释同 V98 惯例 |
| `Entities.kt` | `Attachment` + `val commentObjectId: UUID? = null` |
| `Repositories.kt` | `AttachmentRepository` + `findByCommentObjectId(commentObjectId: UUID): List<Attachment>`(派生查询) |
| `CommentService.kt` | `create(itemId, body, attachmentIds)`:逐个 `findByObjectId` 校验存在 && `itemObjectId==item.objectId` && `commentObjectId==null`,违者 BadRequest(fail-fast);保存评论后回填附件行。`CommentDto` + `attachments: List<AttachmentRef>`;`list()` 每条评论取 `findByCommentObjectId`(评论量小,循环可接受)。`delete()` 不改——set null 由 DB 兜底 |
| `CommentController.kt` | `CreateCommentRequest` + `attachmentIds: List<UUID> = emptyList()` |
| 同步 | `api.http` comments 段补 attachmentIds 用例;`entities.puml` 补 attachment→comment 关联(hide empty members 惯例) |

**前端:**

| 文件 | 改动 |
| --- | --- |
| `useItemComments.ts` | 草稿附件状态(`draftAttachments`:attachmentId/filename/上传态);paste→`POST register`→PUT→入草稿;`addComment` 提交 `attachmentIds` 后清草稿 |
| `CommentsTab.tsx` | TextField `onPaste` 拦 `clipboardData.files` + 隐式 file input;草稿 chip(上传中/失败态、可移除);评论卡 body 下缩略图条(64px,img src = 加载时逐个取 download-url,onError 重取一次、再败降级文件名 chip);点击缩略图 = 取新 download-url 开原图 |
| 测试 | `CommentApiTest` 扩(带附件创建/跨 item 拒/复用已占拒/删评论后附件留存断言)、`CommentsTab.test`、`useItemComments.test` 扩 |

### 2.3 否决的备选

- **正文内嵌 markdown 图片标记**:需正文解析器 + 转义;结构化 `attachmentIds` 零解析,胜。
- **`comment_id bigint` FK**:违「FK 用 object_id UUID 列」房规(V98 先例照抄)。
- **FK on delete cascade**(评论删→附件删):手测证据随误删消失,且删评论无作者限制(spec 0182);选 set null 留存(D2 建议)。
- **后端代理上传**:presign 直传是既有架构;仅当 rustfs CORS 卡死才走代理(独立票退路)。
- **暴露 enabled 配置端点**:上传失败 400 文案已够,零新端点。

### 2.4 状态×动作真值表(评论框 × 附件草稿)

| 状态 \ 动作 | 粘贴/选图 | Enter 或点发送 | 删草稿附件 |
| --- | --- | --- | --- |
| 空文本+无草稿 | 起草稿+上传(文本仍空) | 不可发(现行为) | — |
| 有文本或有草稿 | 追加草稿 | 发送 = 文本 + 已完成 attachmentIds,清草稿 | 移出草稿 |
| 有上传中/失败草稿 | 追加 | **禁发**(发送钮 disabled) | 移除(上传中不 abort,行留存可手删) |
| 后端 enabled=false | 提示「未启用附件存储」 | 文本照发(不带附件) | — |

评论渲染:无附件 = 现状;有附件 = 缩略图条;附件已删 = 隐藏;download-url 过期 = 点击时重取。

### 2.5 页面示意图(ASCII)

```text
┌─ 评论 tab ─────────────────────────────────────────┐
│ 评论                                                │
│ ┌────────────────────────────────────────────────┐ │
│ │ me · 2026/12/16 10:20                  [删除]  │ │
│ │ 通过 → 一句话即可,截图如下                     │ │
│ │ ┌──────┐ ┌──────┐                              │ │  ← 缩略图条(64px,点击开原图)
│ │ │ img1 │ │ img2 │                              │ │
│ │ └──────┘ └──────┘                              │ │
│ └────────────────────────────────────────────────┘ │
│ ┌──────────────────────────────────────┐ ┌──────┐ │
│ │ 写评论…                              │ │ 发送 │ │
│ │ [📎 bug.png ✓] [📎 image.png ↑上传中]│ └──────┘ │  ← 草稿附件 chip(✓可发 / ↑上传中禁发 / ✗失败)
│ └──────────────────────────────────────┘          │
└────────────────────────────────────────────────────┘

┌─ 附件 tab(S1)─────────────────────────────────────┐
│ [上传附件]                                          │
│ bug.png   png   120 KB   [下载] [删除]              │
│ (空态:暂无附件)                                    │
└────────────────────────────────────────────────────┘
```

## 3. 手工测试用例(开工时落 `docs/testing/manual-cases/<日期>-YPJ-500.md`)

U1 S1 上传→列表→下载→删除;U2 超 maxSizeMb 拒(中文报错);U3 非白名单扩展拒;U4 评论粘贴截图→发送→缩略图渲染→点击开原图;U5 发送前删草稿附件;U6 删评论后附件仍在「附件」tab 可下载;U7 附件删除后评论缩略图消失;U8 第二成员打开同票可见同附件;U9 api.http 全段重放。

## 4. 风险/前置

- **rustfs CORS(最大不确定点)**:presign PUT 由浏览器直发,是本仓首次真实前端直传;bucket CORS 若未放行 web origin(3000/3001)则直传全挂。动工前先做最小探针(curl -X OPTIONS 或直接 PUT 试一发);卡死 → 退路 = 后端代理上传,独立票。
- presign GET 有时效,img src 过期裂图:前端 onError 重取一次兜底,再败降级文件名 chip。

## 5. 开放决策(开工前拍板,agent 不代选)

| # | 决策 | 建议 |
| --- | --- | --- |
| D1 | 存储:沿用 S3 presign vs 后端代理 | 沿用 presign(零新决策,票面同建议) |
| D2 | 删评论时附件:set null 留存为 item 级 vs cascade 删 | set null 留存(V98「人走了,事还在」房规同款,票面「留存」建议的具体化) |
| D3 | 缩略图服务 | MVP 不做,前端 CSS 缩略(票面同建议) |
| D4 | S1 附件区落点:独立「附件」tab vs 评论 tab 内嵌区块 | 独立 tab(顺既有 detailTabs 范式,S2 不依赖它) |

## 6. As-built(2026-12-15,随实现落地)

**切片 S1(commit 4c0f921c)**:附件 tab 全链——`AttachmentsTab.tsx`(上传 hidden input→register→裸 fetch PUT 直传/下载 window.open/删除 window.confirm 确认)+ `useItemAttachments`(首拉/upload/remove/downloadUrl)+ texts 附件段 + page 装配 tab 8。测试:hook 5 + 组件 4 = 9 例;全量 993 绿/tsc 0 错/visual-lint 0 违规/ratio 14.59 PASS。

**切片 S2(commit 本节后)**:
- 迁移 `V102__attachment_comment_link.sql`(comment_object_id + FK set null + ix);`Attachment` + commentObjectId;repository + findByObjectId/findByCommentObjectId;
- `CommentService.create` 预挂校验(不存在/跨 item/已占 → BadRequest)+ 落库后回填;`CommentDto.attachments`(CommentAttachmentRef);`CreateCommentRequest.attachmentIds`(additive 契约变更已上);delete 不改,DB set null 兑现 D2;
- 前端 `useItemComments` 草稿链(uploadDrafts/removeDraft/addComment 禁发守卫)+ `CommentsTab` 粘贴(inputProps.onPaste)+ 草稿 Chip + `CommentThumb`(挂载取 URL/onError 降级文件名/点击取新 URL 开原图);
- api.http §18 补「评论创建带附件」3 段(201+400 占用重放);**entities.puml 无需改**(FK 列不画,V41 惯例,spec 预估修正);
- 测试:CommentServiceUnitTest 6(create 5+list 1)、CommentApiTest create 5(新增)+ delete 4 + list 2;前端 useItemComments +3(总 8)、CommentsTab +4(总 9)。

**偏差与实锤**:
- D1–D4 采 spec 建议(用户「开始 500」视为拍板):presign 沿用/set null 留存/无服务端缩略/独立 tab;
- 删除确认用 window.confirm(仓内无通用 ConfirmDialog,MUI Dialog 权重过高,As-built 如实记);
- 缩略图 URL 挂载时逐个取(评论量小 N+1 可接受,点击永远重取新 URL 兜底时效);
- **rustfs CORS 未验**:本会话无法起前端直传真实链路,探针与 U4 归用户手工验收(见 manual-cases 备注)。

**验证绿**:gradle build 绿;CommentServiceUnitTest 6 绿;CommentApiTest 11 绿(create 5 含跨 item/已占/删评论留存);前端全量 vitest 绿(见切片 commit);tsc 0 错;ktlintFormat/prettier/format:check 绿(next-env.d.ts 假红已知);visual-lint 0 违规。全量 integrationTest 后台跑,结果回填。
