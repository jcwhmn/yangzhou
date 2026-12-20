# 0373 — YPJ-612 M1-1:内容规范校验 + 策略 JSON(无迁移)

- **日期**:2026-12-21
- **票**:YPJ-612(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **权威依据**:`docs/requirement/Markdown 内容能力 SRS.md`(D2/D5/D9/D10/D20/D22)、spec 0372(选型与版本)
- **本稿与票面的差异**:票面描述写「迁移 V112 加 `content_version`」「拒绝原始 HTML」——前者被 **SRS D9 废弃**(不新增列、不新增迁移),后者被 **SRS D5 改写**(原始 HTML 按字面量渲染,不拒绝,否则存量 39 条 `<branch>`/`<YPJ-N>` 描述不可编辑)。本稿以 SRS 为准;票面原文保留在 §6 留痕。

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | item 描述(创建 PATCH)、评论(创建)、里程碑描述(创建/改)、关闭说明(转终态)四个 surface 在 service 层新增校验;CLI `yz items show` / `items comments` 输出改为纯文本;CSV 导入遇到校验失败降级 |
| **数据面** | **不改 schema、不加迁移、不新增列**;不重写用户输入(D22:只校验不重写) |
| **视图** | 无前端改动(渲染侧归 613);CLI 输出观感变化 = 去掉 Markdown 控制符 |
| **可观测面** | 新增业务日志:校验拒绝走既有 `API {} {}` WARN 行;字段级错误进响应 `fields` |
| **反向操作** | 可逆:`content-policy.json` 单一文件、新增一个 Gradle 模块;回退 = 删模块与校验调用。**不可逆项:无**(不迁移、不改存量数据) |

切票边界:本票只做「后端校验 + 策略单源 + 纯文本收敛 + 导入兜底」;渲染/react-markdown、编辑器、Slash 分别归 613/615/622。

## 2. 需求

### 2.1 范围

1. **策略单一真相源** `content-policy.json`(仓库根):后端 classpath 读取 + fail-fast;前端接线归 613,本票只保证文件存在、可读、结构自检。
2. **服务端校验** `MarkdownContentValidator`(commonmark-java AST),按 SRS §3.3/§4.1 的规则拒绝并提供**字段级错误**。
3. **纯文本收敛** `plainText(markdown)`:`yz items show`/`items comments` 输出、评论通知摘要(现 `take(200)`)统一走它。
4. **导入兜底**:`ExportImport` 的 description 被 400 拒绝时降级为纯文本 + 警告,不整批失败(SRS §9.7)。

### 2.2 校验规则(可调值全在策略 JSON)

| 规则 | description | comment | milestone / closeNote | 实现口径 |
|---|---|---|---|---|
| 最大字符数 | 50 000 | 20 000 | 20 000 | **code points**(中文/emoji 各算 1) |
| 标题级别 | ≤ h3 | ≤ h3 | ≤ h3 | 超限拒绝 |
| 列表嵌套深度 | ≤ 5 | ≤ 5 | ≤ 5 | 无序/有序列表连续嵌套层数 |
| 表格 | 行 ≤ 200,**列不设限** | 行 ≤ 100 | 行 ≤ 100 | 单元格总量由字符数上限封顶(见 §5 待复核) |
| 链接数 / 图片数 | 200 / 50 | 50 / 20 | 50 / 20 | 链接节点数;图片节点数 |
| 提及数 | 20 | 20 | — | 文本节点中 `@提及` 出现次数 |
| 链接协议 | 仅 `http` / `https` | 同左 | 同左 | 其他协议(javascript:/data:/mailto:)拒绝 |
| 图片地址 | 仅平台附件规范路径 | 同左 | 同左 | `/api/items/{uuid}/attachments/{uuid}` |
| 原始 HTML | **不拒绝** | 不拒绝 | 不拒绝 | D5:渲染侧按字面量转义;拒绝会使存量 39 条不可编辑 |

### 2.3 非目标

- 不做 Markdown 规范化/重写(D22);
- 不做搜索剥离(SRS §9.5 属另一票);
- 不做前端提交前拦截(613 读同一份 JSON);
- 不新增 API 端点(策略走 classpath,不下发)。

## 3. 详细设计

### 3.1 新增 Gradle 模块 `backend/markdown`(架构变更,已获批)

**架构变更提示**:ADR-0004 的模块表原为 domain/api/persistence/cli;新增 `markdown` 纯 Kotlin 模块,**原因**是 `plainText()` 必须被 api(通知摘要)与 cli(输出/导入)共用,而 cli 不依赖 api/domain,复制两份必然漂。**改动面**:`settings.gradle.kts` 加一行 + api/cli 两个 `build.gradle.kts` 各加一行依赖 + `docs/adr/0004` 同步。

```
backend/markdown/
  build.gradle.kts                       # kotlin jvm + commonmark 依赖
  src/main/kotlin/yangzhou/markdown/
    ContentPolicy.kt                     # data class + 从 classpath 读 + 结构自检
    MarkdownContentValidator.kt          # AST 校验,Surface 枚举
    MarkdownPlainText.kt                 # plainText(markdown)
  src/main/resources/content-policy.json # 由 processResources 从仓库根拷入(不手工复制)
```

仓库根 `content-policy.json` 是唯一手改文件;`processResources { from(rootProject.file("content-policy.json")) }` 拷进 classpath(避免两份)。

### 3.2 依赖

`org.commonmark:commonmark:0.33.0`(BSD-2-Clause)+ `commonmark-ext-gfm-tables` + `-gfm-strikethrough` + `-task-list-items`(同版本,均 BSD-2-Clause)。后端此前无 Markdown 依赖(已实查)。

### 3.3 策略 JSON 结构

```json
{
  "version": 1,
  "surfaces": {
    "description": {"maxChars":50000,"maxHeadingLevel":3,"maxListDepth":5,"maxTableRows":200,"maxTableCols":null,
                    "maxLinks":200,"maxImages":50,"maxMentions":20},
    "comment":     {"maxChars":20000,"maxHeadingLevel":3,"maxListDepth":5,"maxTableRows":100,"maxTableCols":null,
                    "maxLinks":50,"maxImages":20,"maxMentions":20},
    "milestone":   {...同 comment, "maxMentions":null},
    "closeNote":   {...同 comment, "maxMentions":null}
  },
  "linkProtocols": ["http","https"],
  "attachmentImagePattern": "^/api/items/[0-9a-fA-F-]{36}/attachments/[0-9a-fA-F-]{36}$",
  "collapseThreshold": {"chars":800,"lines":24}
}
```

- 加载器缺文件/缺 surface/类型错 → 启动 fail-fast(`IllegalStateException`),不留默认值。
- 加 `version` 字段:前端 613 import 时同读,版本不一致即红。

### 3.4 校验器

```kotlin
enum class ContentSurface(val policyKey: String) { DESCRIPTION("description"), COMMENT("comment"),
  MILESTONE("milestone"), CLOSE_NOTE("closeNote") }

class MarkdownContentValidator(policy: ContentPolicy) {
    fun validate(surface: ContentSurface, text: String?, field: String)  // text 为空直接放行
}
```

- 解析:`Parser.builder().extensions(GFM_TABLES, GFM_STRIKETHROUGH, TASK_LIST_ITEMS).build()`,一次 `parse`,一个 `AbstractVisitor` 累计:标题级别、列表深度、表格行/列、链接(数 + 协议)、图片(数 + 地址)、文本节点里的提及正则。
- 字符数在解析前按 `codePointCount` 判,超限直接拒(省得解析 50k+ 输入)。
- 失败:**收集全部**违规后一次抛 `BadRequestException(message, fields)`,`fields[field] = "描述最多 50000 字(当前 52013)"`;多条同类合成一句(取第一条 + 「等 N 处」)。
- 原始 HTML(`HtmlInline`/`HtmlBlock`)访问器**不计数、不拒绝**(D5)。

### 3.5 契约变更(字段级错误)

`BadRequestException(message)` → `BadRequestException(message, fields: Map<String,String>? = null)`;`GlobalExceptionHandler.badRequest` 把 `fields` 透传进 `ApiError.fields`。**形状不变**(`code/message/path/fields`),键 = 请求字段名:`description` / `body`(评论) / `closeNote`。同步 `backend/script/api.http`。

### 3.6 接入点

| 位置 | 调用 |
|---|---|
| `ItemService.create` | `validate(DESCRIPTION, description, "description")` |
| `ItemService.update` 的 description 分支 | 同上(同值跳过前校验,避免无谓解析) |
| `CommentService.create` | `validate(COMMENT, body, "body")` |
| `MilestoneService.create/update` | `validate(MILESTONE, description, "description")` |
| `ItemService` 转终态 closeNote | `validate(CLOSE_NOTE, closeNote, "closeNote")`;**既有 `≤2000` 保留**(更严,不冲突) |

### 3.7 plainText 规范

**目的**:CLI 与人读的摘要,**不做**渲染。规则:

| 节点 | 输出 |
|---|---|
| 段落/标题 | 其文本 + 空行 |
| 强/斜/删除线/行内代码 | 文本(丢标记) |
| 代码块 | 内容原样(丢围栏与语言标记) |
| 列表 | 每项 `- ` 前缀(有序 `1. ` 递增);嵌套不缩进(CLI 观感优先) |
| 引用 | 文本(丢 `>`) |
| 表格 | 每行单元格 ` | ` 连接,丢掉对齐行 |
| 链接 | 有文本 → 文本;纯 URL → URL |
| 图片 | alt;无 alt → 地址 |
| HTML | 原样文本(与渲染侧一致) |
| 换行 | 软换行保留为换行(CLI 现状就是原样) |

调用点:`Main.kt` items show / items comments;`NotificationService.notifyComment` 的 `excerpt = plainText(body).take(200)`(先剥离再截断,SRS §9.4);`ExportImport` 兜底。

### 3.8 导入兜底

`ExportImport` 建票收 400 且 `fields` 含 `description` → 用 `plainText(desc)` 重发;若仍超限,按策略 `maxChars` 截断并 `println` 警告(`已降级为纯文本/已截断:第 N 行 <标题>`)。只影响该行,不中断批次。

### 3.9 否决的备选

| 备选 | 否决理由 |
|---|---|
| 新建 `content_policy` 表 + API | 2 人团队无运行时配置需求;多一表多一缓存失效面(评估 §S1) |
| 校验逻辑放 controller | 4 个入口(含 service 内部转终态)会漏;service 层单一 seam |
| 复用 Bean Validation 注解 | 无法表达 AST 级规则(嵌套深度/表格行列);只能凑长度 |
| 复制 plainText 到 cli 模块 | 两份规则必漂(见 §3.1) |
| 拒绝原始 HTML(票面原文) | 存量 39 条 description 含 `<branch>`/`<YPJ-N>` → 全部不可编辑(D5 已定按字面量渲染) |

## 4. 手工测试用例

`docs/testing/manual-cases/2026-12-21-YPJ-612.md`,要点:

1. **负例(api.http 覆盖)**:50001 字描述 / 6 层嵌套列表 / h4 标题 / `javascript:` 链接 / 21 个 `@提及` / 201 行表格 → 400 `fields.description` 可读。
2. **正例**:存量风格描述(含 `<branch>` 字面量、`snake_case`、表格、任务列表)保存成功,内容**不被改写**。
3. CLI:`yz items show YPJ-612` 描述段无 `##`/`**` 等控制符;`yz items comments` 同样。
4. 通知:发一条含 Markdown 标记的评论 → 收件人通知摘要为纯文本(前 200 字符)。

## 5. 决策记录(2026-12-21 用户拍板)

1. **表格列数不设限**(已确认,「go」):行 ≤200、列不限;SRS §3.3 已同步改为「表格(行数上限,列不设限)」。
2. **close_note 保留既有 ≤2000**(更严,不放大契约);SRS §3.3 的 20 000 只作校验器上限,实际由 2000 先拦。
3. **链接协议**:无 scheme 的相对链接(`/path`、`#anchor`)放行——存量可能有,且无 XSS 面;只拦 `javascript:`/`data:`/`vbscript:`/`file:`/`ftp:`。

## 6. 票面原文留痕(已被 SRS 取代)

> 迁移 V112:item/comment 各加 `content_version SMALLINT NOT NULL DEFAULT 1` —— **已废弃**(SRS D9)
> 拒绝原始 HTML —— **已改写**(SRS D5:渲染侧字面量转义,校验放行)

## 7. 验收清单(spec 层;票面另写 §验证清单)

- [ ] 策略 JSON 单源可读,缺字段/坏 JSON 时启动 fail-fast
- [ ] 七类负例全部 400 且 `fields` 键为请求字段名
- [ ] 存量形态正例(含字面量 HTML)保存成功且内容未改写
- [ ] 四个 surface 全覆盖(item description / comment / milestone / closeNote)
- [ ] `plainText` 在 CLI 两处 + 通知摘要生效
- [ ] CSV 导入遇超限降级不中断
- [ ] `api.http` 同步;`gradle build` + `integrationTest` 绿
## 8. As-built(2026-12-21)

| 交付 | 落点 | 证据 |
|---|---|---|
| 策略单源 | 仓库根 `content-policy.json`;`backend/markdown` 构建期 `processResources` 拷进 classpath,`ContentPolicy.load()` fail-fast | `ContentPolicyTest`(4 例:正常/坏 JSON/缺 surface/空协议) |
| 校验器 | `backend/markdown/src/main/kotlin/yangzhou/markdown/MarkdownContentValidator.kt`(commonmark-java 0.33.0 + gfm-tables/strikethrough/task-list) | `MarkdownContentValidatorTest`(14 例:code points/标题/嵌套/表格行/宽表放行/链接计数/协议/附件图/提及/代码块豁免/原始 HTML 放行/存量形态) |
| 字段级 400 | `BadRequestException(message, fields)` + `GlobalExceptionHandler` 透传;`requireValid(...)` 键 = 请求字段名 | `ContentValidationApiTest`(6 例:description/body/closeNote/milestone 四 surface + 存量不重写) |
| 四 surface 接入 | `ItemService.create/update/closeNote`、`CommentService.create`、`MilestoneService.create/update` | 同上 |
| plainText | `MarkdownPlainText.render`;CLI `items show`/`items comments`;通知摘要先剥离再 `take(200)` | `MarkdownPlainTextTest`(9 例)+ CLI `ExportImportTest`(2 例) |
| 导入降级 | `ExportImport.sanitizeDescription`(同一策略本地预检 → 纯文本 → 必要时按 code points 截断) | `ExportImportTest` |
| api.http | 末尾新增「YPJ-612 内容规范校验」5 段(400×2 / 存量 201 / 评论 400+201) | 手测脚本 |
| 验证 | `gradle build` 绿 + `gradle integrationTest` 全量绿(11m41s) | 本机 |

**实际新增/改动**:新模块 `backend/markdown`(3 个生产类 + 3 个测试类);api 侧 7 个文件;cli 侧 3 个文件;`api.http` 追加一节。**零迁移、零 schema 变更、零新 API 端点**。

**留在后续票的**:前端读同一份 policy 做 sanitize(613)、渲染侧 raw HTML 转义(613)、`collapseThreshold` 的消费(613)。