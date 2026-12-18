# Spec 0334 — YPJ-565 附件白名单与体积上限调整

> 来源:2026-12-17 用户手测 YPJ-515 发现——`log` / `json` 上传 400「不允许的文件类型」,120M 摘抄文本 400「文件大小超限(最大 20MB)」。本票只调**值**,不动校验逻辑与 API 形状。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 附件上传 `POST /api/items/{itemId}/attachments`(register 校验);comments/description 草稿链、AttachmentsTab 上传按钮走同一端点。**无新增入口** |
| 数据面 | 无 migration、无列变更。存量附件不受影响(校验只在注册时进行);已被拒历史无落库 |
| 视图 | 上传界面对更大/更多类型的文件不再报错;已上传文件展示不变。**无 web 代码改动**——400 文案由后端插值,563 已透出到界面 |
| 可观测面 | 无(log 类改动不涉及) |
| 反向操作 | revert 一个 Kotlin 常量即回退;已上传的「新类型/大体积」附件在回退后**仍可下载**(下载/删除路径不校验白名单),只影响再次上传 → 无数据损失 |

## 1. 需求

### 1.1 范围

1. `AttachmentProperties` 的两项默认值调整:`maxSizeMb`、`allowedExtensions`。
2. 同步 `backend/script/api.http` 中「默认 20MB」的注释口径。
3. 补/改单测:白名单外拒、边界(恰等于上限通过 / 上限 +1 拒)、新类型集合断言。

### 1.2 非目标

- 不改校验代码(`AttachmentService.register` 三处判定与文案语调不动)。
- 不加前端体积提示/预校验(现无此交互,属另票)。
- 不改缩略图图片子集(`AttachmentService` 的 `IMAGE_EXTENSIONS`,与白名单图片子集一致性不受本票影响——新增项均非图片)。
- 不引入 per-project 配置(单值全局;多租户差异化无需求)。
- 不做 content-type 嗅探/防伪装(见 §5 风险,单独决策)。

## 2. 现状实锤(改前)

| 项 | 值 | 位置 |
|---|---|---|
| `maxSizeMb` | `20` | `backend/api/src/main/kotlin/yangzhou/api/config/AttachmentProperties.kt:14` |
| `allowedExtensions` | `pdf png jpg jpeg gif webp txt md csv xlsx docx pptx zip`(13) | 同文件 `:15` |
| yml 覆盖 | **无**(dev/prod/test 三个 profile 均未配 `max-size-mb` / `allowed-extensions`,也无对应 env) | `application*.yml` |
| 上限判定 | `sizeBytes > maxSizeMb * 1024 * 1024` → 400「文件大小超限(最大 ${maxSizeMb}MB)」 | `AttachmentService.kt:46` |
| 扩展名判定 | 取最后一个 `.` 后小写;空或不在白名单 → 400「不允许的文件类型」 | `AttachmentService.kt:41-44` |
| 前端 | 无体积/类型提示(只格式化已上传文件的字节数) | `AttachmentsTab.tsx:12` |
| 既有测试 | `AttachmentPropertiesTest:18-19`(断言 20 与 13 项全表);`AttachmentServiceUnitTest:36-37`(注入 1MB/`pdf,png`) | `api/src/test/...` |

## 3. 详细设计

| 文件 | 改动 |
|---|---|
| `AttachmentProperties.kt` | `maxSizeMb = <D2 值>`;`allowedExtensions` 加入 `<D1 集合>`(顺序:为可读性与注释一致性,新项接在语义相关项后,**保持现有 13 项相对顺序不变**) |
| `AttachmentPropertiesTest.kt` | 缺省值断言改为新集合与新上限(逐项列全,不写 range/子集断言) |
| `AttachmentServiceUnitTest.kt` | 既有注入保持不变(不受默认值影响);新增边界用例见 §4 |
| `backend/script/api.http` | 注释「默认 20MB」→ 新值;用例本身(`sizeBytes: 999999999999`)仍为超限,无需改 payload |

不改 `AttachmentService` 任何代码——校验逻辑对「新类型 / 新上限」自动生效。

### 3.1 行为真值表(改后)

| 文件扩展名 | 体积 | 结果 |
|---|---|---|
| 现有 13 项任一 | ≤ 上限 | 201 注册成功 |
| 新增类型(<D1>) | ≤ 上限 | 201 注册成功 |
| 白名单外(如 `exe`/`svg`) | 任意 | 400「不允许的文件类型」 |
| 无扩展名 | 任意 | 400「不允许的文件类型」 |
| 白名单内 | 恰 = 上限(如 128MB 整) | 201 成功(`>` 比较,边界含等于) |
| 白名单内 | 上限 + 1 字节 | 400「文件大小超限(最大 XMB)」 |
| 任意 | `sizeBytes ≤ 0` | 400「文件不能为空」(563,不变) |

## 4. 验收标准 / 测试用例

单测(必须带,票面「非平凡行为变更」):

- `AttachmentPropertiesTest`:缺省 `maxSizeMb` = D2;`allowedExtensions` 全表等于 D1 结果(逐项)。
- `AttachmentServiceUnitTest` 新增:
  - 新增类型(取 D1 中一个,如 `json`)+ 体积在上限内 → 注册成功(返回 uploadUrl)
  - 恰等于上限 → 成功;上限 + 1 → 400 且 message 含新上限数字
  - 白名单外(`exe`)→ 400「不允许的文件类型」
- 既有用例全绿(`gradle build` + `integrationTest`)。集成测试无需新增(校验层是 service 单测覆盖),若 `AttachmentServiceTest` 有类型拒绝用例则同步其白名单依赖。

## 5. 开放决策清单(需用户拍板后方可编码)

| # | 问题 | 候选 | 建议 |
|---|---|---|---|
| **D1** | 白名单新增哪些扩展名 | ①**文本/配置族**:`log json jsonl yaml yml` ②**代码族**:`sh py js ts` ③**标记族**:`xml html` ④不加任何(`svg` 已排除:矢量图可携带脚本,且经 presigned URL 由存储端点直接渲染) | ①② 全加 + ③ 的 `xml`,`html` 由你定(纯文件预览价值低,且存储端点会当网页渲染) |
| **D2** | 体积上限 | ①`128`(覆盖 120M 摘抄 + 余量)②`100` ③维持 `20`(要求拆分文件) | **128**——唯一能覆盖用户实际 120M 用例且留余量;代价是单次上传流量整形风险(见下) |

**决策结果(2026-12-18 用户拍板):D1 = ①②全加 + `xml`(不加 `html`);D2 = `128`。** 白名单 13 → 23 项。

风险备注(供决策,不阻塞):

- 上限抬到 128MB 后,presigned PUT 由浏览器直传,后端不中转字节 → 服务器带宽/内存压力主要在存储侧;`register` 阶段只校验声明的 `sizeBytes`,**实际字节数不被后端复核**(现状即如此,由 S3 侧限制兜底)。
- 白名单是「扩展名」维度,非 content-type 嗅探;`html` 若被加入,上传者可用却无法执行脚本(存储端点不同源),但仍是钓鱼页寄存面。

## 6. 手工测试用例(供 QA/manual)

- [ ] 上传 `.json` 文件 → 成功,附件区显示文件名
- [ ] 上传 `.log` 文件 → 成功
- [ ] 上传 `.exe` 改名 `a.exe` → 400「不允许的文件类型」
- [ ] 上传恰 128MB(或 D2 值)文件 → 成功
- [ ] 上传超过上限 1 字节 → 400 且文案显示新上限

## 7. As-built

- `AttachmentProperties.maxSizeMb = 128`;`allowedExtensions` 原 13 项顺序不动,追加 `log json jsonl yaml yml sh py js ts xml`(共 23)。`html`/`svg` 按决策不加——代码里带注释说明理由。
- 校验代码零改动(常量驱动);`api.http` 注释同步为 128MB。
- 测试:`AttachmentPropertiesTest` 缺省值断言改 128 + 23 项全表;`AttachmentServiceUnitTest.Register` 新增两例——`newTypeAcceptedWhenWhitelisted`(白名单含 `json` 时 `抄摘.JSON` 放行,验证小写化)/ `sizeLimitInclusiveAtBoundary`(恰等于上限放行,上限 + 1 拒且文案插值「最大 1MB」)。
- 坑:relaxed mockk 的 `attachments.save` 返回 Object → 成功路径会 ClassCastException,必须 `every { attachments.save(any()) } answers { firstArg<Attachment>() }`(既有成功用例都这么写,新例照拄)。
- 门禁:`gradle build`(1m48s)+ `gradle integrationTest` 全量(12m22s)绿;`bootRun --spring.profiles.active=test --server.port=8092` 10.7s 启动成功(起后即杀,无残留)。
- 未做:前端体积/类型预校验(非目标);content-type 嗅探(非目标,§5 风险留档)。