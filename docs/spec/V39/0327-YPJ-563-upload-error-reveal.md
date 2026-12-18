# Spec 0327 — YPJ-563 附件上传失败原因透出 + 空文件明确文案

> 来源:2026-12-17 用户手测 YPJ-515。实锤(dev 8081 探针):`share.txt` 0 字节 → 400「请求字段不合法」;`网页摘抄.txt` 120M → 400「文件大小超限(最大 20MB)」;两个原因前端全部吞掉,chip 只显示「上传失败」。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无变化(评论 📎/粘贴、description 上传按钮原样) |
| 数据面 | 无(零迁移、零接口形状变化;仅错误文案与前端展示) |
| 视图 | 失败草稿 chip 显示具体原因;其余零变化 |
| 可观测面 | 无 |
| 反向操作 | revert 即回退 |

## 1. 根因(代码级)

1. **后端**:`RegisterRequest.sizeBytes` 挂 `@field:Positive` → 0/负数被 Bean Validation 在 controller 层拦成笼统的「请求字段不合法」;service 里 `sizeBytes <= 0` 分支(`AttachmentService.register`)永远走不到。
2. **前端**:`useItemComments.uploadDrafts` 的 `catch {` 不绑定 error → `DraftAttachment` 无错误字段,chip 永远显示 `attachmentsDraftFailed`(「上传失败」)。`api()` 本身会抛带后端 `message` 的 `ApiError`(lib/api.ts L72-79),信息是现成的,只是被丢弃。

## 2. 详细设计

| 文件 | 改动 |
| --- | --- |
| `AttachmentController.kt` | `RegisterRequest.sizeBytes` 去掉 `@field:Positive`(保留 `@field:NotNull`),放行到 service 细分文案 |
| `AttachmentService.kt` | `sizeBytes <= 0` → `BadRequestException("文件不能为空")`;`> maxSizeMb` → 维持「文件大小超限(最大 NMB)」 |
| `useItemComments.ts` | ① `DraftAttachment` + `error?: string`;② `file.size === 0` 直接落 failed 草稿(error = 「文件不能为空」),不发起请求;③ `catch (e)` 绑定,`error = e.message` |
| `CommentsTab.tsx` | failed chip label = `draft.error ?? attachmentsDraftFailed`(红色不变) |
| `AttachmentsTab.tsx` | 上传循环同款空文件预拦(showError「文件不能为空」,跳过该文件继续其余) |
| `texts.ts` | + `attachmentEmptyFile: "文件不能为空"` |

## 3. 测试用例矩阵

**后端**
- 单测(AttachmentServiceUnitTest.Register):0 → `BadRequestException` 且 message =「文件不能为空」;max+1 → message 含「文件大小超限」(与空文件区分)。
- 集成(AttachmentApiTest 负例):`sizeBytes: 0` → 400 且 message =「文件不能为空」(实证不再走 Bean Validation 笼统话)。

**前端**
- hook 测试(renderHook + mock `@/lib/api`,spec 0213 模式):0 字节文件 → failed 草稿 error=「文件不能为空」且 api 未被调;register 400 → 草稿 error = 后端 message。
- 改前端后必跑 visual-lint。

## 4. 手工测试用例

- [ ] 评论框传 0 字节 txt → chip 显示「文件不能为空」(不是「上传失败」)
- [ ] 传 21MB txt → chip 显示「文件大小超限(最大 20MB)」
- [ ] description 上传 0 字节 → Alert 显示「文件不能为空」

## 5. As-built

- 后端:`@Positive` 摘除放行到 service;`<=0 →「文件不能为空」`、超限文案分说。连带改了 AttachmentDtoTest(原「被 Positive 拒」断言改为 0 通过校验)——规格变化,测试同步,非逃避。
- 前端:`DraftAttachment.error` + chip 显示 `error ?? 上传失败`;评论草稿链与附件区两处 0 字节前置拦截(不发起请求)。
- 测试:后端单测 message 断言 + 集成 400 文案断言 + DTO 校验;前端 hook +3(空文件不发请求 / 400 message 透出 / 成功路径)。hook 测试坑两枚:mock api 需 beforeEach 放行 mount 首拉,否则 useEffect 读 undefined.then;断言「未发新请求」要先 mockClear 掉 mount 调用。
- 门禁:gradle build 绿 / integrationTest 全量绿(12m05s)/ vitest 1142 绿(首跑 1 偶发红非本票,复跑全绿)/ ratio 15.32 / visual-lint 绿 / tsc 0 错。
