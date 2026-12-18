# Spec 0320 — YPJ-512 附件服务端缩略图

> 来源:YPJ-500 手测复盘(spec 0301 D3 MVP 拍板「前端 CSS 缩放原图」的承接票)。
> 用户 2026-12-17 拍板:A2(显式 finalize 端点),不走惰性生成、不走代理流。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | REST 新增 2 个端点(POST finalize / GET thumbnail-url,均 item 级);api.http 同步;CLI 不暴露 |
| 数据面 | **迁移 V105**:`attachment` 加 `thumbnail_key VARCHAR(520) NULL`(无 NOT NULL 回填,存量行 = 无缩略图,零数据改写);删附件级联删 S3 缩略对象(best-effort,与原图同口径) |
| 视图 | 本票零前端改动(前端消费在 513/515);契约加 `hasThumbnail` 字段 + 2 端点 |
| 可观测面 | 生成/失败 WARN 日志;无新指标 |
| 反向操作 | 删列即回退;缩略对象是派生物,可随时重生成,删了不丢数据 |

## 1. 需求(范围/非目标)

现状实锤:后端不见字节(presign 直传直取,`ObjectStorage` 只有 presignPut/Get/delete),缩略图=前端 CSS 缩放原图——大图原图直下,流量/内存差。

**目标**:图片类附件可由后端生成并存储小图(最大边 256px,PNG);前端按 `hasThumbnail` 取缩略 URL 渲染,点开仍走原图 `download-url`。

- **范围内**:生成端点 + 缩略 URL 端点 + list 契约加 `hasThumbnail` + 删除联动 + `ObjectStorage` 加字节读/写两个方法。
- **非目标**:前端接入(513/515 做);视频/PDF 首页缩略;多尺寸;懒生成(list 不触发生成);缩略图尺寸可配置;EXIF 旋转矫正。

**生成时机(拍板 A2)**:前端 PUT 直传成功后显式调 `POST .../thumbnail`;list 纯读。

## 2. 详细设计(代码级)

### 2.1 契约(先于实现定死)

| 端点 | 语义 |
|---|---|
| `POST /api/items/{itemId}/attachments/{attachmentId}/thumbnail` | 读原图字节 → 缩放 → 写 `attachments/{attId}/thumbnail.png` → 回写 `thumbnail_key`;返回 `{thumbnailUrl}`(presigned GET,10 分钟)。幂等:已有 `thumbnail_key` 直接重生成覆盖(字节数组 PUT 幂等) |
| `GET /api/items/{itemId}/attachments/{attachmentId}/thumbnail-url` | 只 presign 现成 `thumbnail_key`;无则 404「缩略图不存在」(与 download-url 同型) |

错误映射:非图片 contentType → 400「仅图片附件可生成缩略图」;字节不是可解析图片 → 400「缩略图生成失败」;`enabled=false` → 400(Disabled 驱动既有口径)。

### 2.2 文件与改动

| 文件 | 改动 |
| --- | --- |
| `V105__attachment_thumbnail.sql` | `ALTER TABLE attachment ADD COLUMN thumbnail_key VARCHAR(520) NULL;`(ALTER 无命名约束对象,对齐 V102 风格) |
| `Entities.kt` `Attachment` | + `val thumbnailKey: String? = null`(主构造声明,域字段;构造点补缺省不动既有调用) |
| `ObjectStorage.kt` | 接口 + `fun get(key: String): ByteArray` 与 `fun put(key: String, bytes: ByteArray, contentType: String)`;Disabled 两方法 throw 400 |
| `S3ObjectStorage.kt` | 实现:`s3.getObjectAsBytes(GetObjectRequest)` / `s3.putObject(PutObjectRequest + RequestBody.fromBytes)` |
| `AttachmentService.kt` | + `generateThumbnail(...)` / `thumbnailUrl(...)`;`list` 契约 + `hasThumbnail = thumbnailKey != null`;`delete` 联动 best-effort 删缩略对象;+ 纯函数 `scaleToMaxSide(img, 256): BufferedImage`(单元可测);生成走 `ImageIO.read/write`(限 png/jpg/jpeg/gif/webp 白名单,不引新依赖) |
| `AttachmentController.kt` | 两个端点;DTO `AttachmentThumbnailResponse(thumbnailUrl)` |
| `backend/script/api.http` | 同步两段(POST finalize + GET thumbnail-url) |
| 测试 | 单测:`scaleToMaxSide`(放大不变/缩小保比/非正尺寸)、service 分支(Fake storage 注入字节;非图 400;无缩略 404);集成:成功主链(注册→伪造原图字节→finalize→断言 fake.puts 有 thumbnail.png + 库 `thumbnail_key` 落值 + `hasThumbnail=true`)、thumbnail-url 404。FakeObjectStorage 扩 gets/puts 字节记录 |

### 2.3 关键实现细节

- 缩放算法:`Graphics2D` 双线性,`maxSide=256`,只缩小不放大(小图原样字节重编码);宽高按比例,ARGB 保透明。
- GIF 取第一帧(ImageIO 默认行为),输出 PNG(统一格式,免 contentType 分支)。
- 生成失败(存储 IO)抛 400、不回写 `thumbnail_key`;原图上传早已成功,前端可提示后跳过。
- 权限复用既有口径:两端点都 `projectGuard.requireMember`(item 级,行 10/6/7 同款)。

### 2.4 否决的备选

- **A1 惰性生成(list 触发)**:list 语义从纯读变可写,首次延迟不可控,并发重复生成 —— 否决(用户拍板 A2)。
- **C 代理流端点(`<img src>` 直指 API)**:img src 带不了 Bearer 头,与 presign URL 模型冲突 —— 否决。
- **Thumbnailator 等缩图库**:JDK `ImageIO`+`Graphics2D` 够用,不为一个缩放引依赖。

## 3. 手工测试用例

不适用:本票零前端改动,手测并入 513(附件区内嵌后一起验缩略图渲染)。api.http 段即开发自验。

## 4. 开放决策

无(生成时机用户已拍板;尺寸 256/格式 PNG 属实现细节,agent 自主权)。

## 5. As-built

(完工后补)
