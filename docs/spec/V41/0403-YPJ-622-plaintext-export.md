# 0403 —— YPJ-622 M3-5 通知摘要/搜索纯文本化 + Markdown 导出(SRS)

> 票:YPJ-622(M3-5,伞票 YPJ-629)· sprint:V41 Markdown 内容能力 · 作者:老大 · 2026-12-24
> 现状盘点(2026-12-24 实锤,读码为证):规划文档写本票时的三个子项,**一个已落地、一个部分存在、一个未做**——见 §1。票面预估 24h 偏高,本 spec 重新切分。

## 1. 目的与范围(含 As-built 盘点)

| 子项 | 规划口径 | 现状(实锤) | 本票做不做 |
|---|---|---|---|
| 通知摘要纯文本化 | `notifyComment` 的 `take(200)` 剥离 Markdown | **已落地**:YPJ-612(spec 0373 §3.7)——`NotificationService.kt:95` `MarkdownPlainText.render(body).take(200)`,先剥离再截断;`markdown` 模块带 `MarkdownPlainTextTest` | **不做新实现**,仅回归确认(§7 验收) |
| 搜索剥离控制符 | 搜索匹配前剥离 Markdown 控制符 | **未做**:`SearchRepository` 对 `description` 原文 ILIKE | **建议缩小为不做**(§6 D1,请拍板) |
| Markdown 导出 | Item/项目 Markdown 导出,API/CLI/UI 择一 | CLI `exportJson` 全保真(描述 Markdown 源码原样),`importJson` round-trip;**无人类可读的 .md 导出** | **做 CLI 单文件 .md 导出**(§6 D2,请拍板) |

**做**:CLI `yz export-md`(项目 → 单个 Markdown 文档,人类可读);通知摘要回归。
**不做**(默认,见开放决策):搜索 schema 改造;API/UI 导出端点;Excel 导出改造(已有 `ExcelExportService`)。

## 2. 术语

- **纯文本化**:`MarkdownPlainText.render`(commonmark AST walk,去标记保文本)——markdown 模块既有能力,domain 零 Spring 依赖。
- **全保真导出**:JSON 导出里的 description 是 Markdown 源码本身(既有行为)。
- **可读导出**(本票新增):人类直接阅读的 `.md` 文档,非机器往返格式。

## 3. 数据语义

零 schema 变更。CLI 瘦客户端:读既有 API(`GET /api/projects/{key}` + `GET /api/projects/{key}/items`),本地拼 Markdown,不直连 DB。

## 4. 分支真值表(export-md)

| 输入 | 期望 |
|---|---|
| `yz export-md YPJ out.md`,项目有 N 个 item | 单文件:一级标题 = 项目名;每 item 一节(二级标题 = `KEY-编号 标题`,后跟 状态/类型 行与描述原文) |
| item 无描述 | 只出标题与属性行,不出空描述段 |
| item 含 Markdown 描述 | **原文照贴**(不 render——导出物本身是 Markdown,render 反而失真) |
| 项目 0 item | 合法空文档(仅项目标题) |
| 无权限/项目不存在 | API 错误原样报出(fail-fast,同 exportJson) |
| 附件/图片规范 URL | 原样保留(0401 内联图引用在导出物中仍是合法 Markdown) |

## 5. 切片

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 export-md | CLI `ExportImport.exportMd`(纯函数拼装可单测)+ `Main` 挂子命令 + CLI 单测 | `gradle test` + `integrationTest` |
| S2 通知回归 | 现有 excerpt 链路回归断言(已有单测核对,缺则补一条「含控制符正文 → excerpt 无标记」) | `gradle test` |
| S3 搜索(视 D1) | 若拍板做:方案另议(见 D1);不做则本切片取消 | — |

## 6. 开放决策(请人复核)

1. **搜索纯文本化建议不做**:存量描述里标记符号只**包在**词外(`**加粗**`、`` `代码` ``、`# 标题`),裸词 ILIKE 几乎总能命中;真正的失配只有「查询短语被标记符号切开」这一种罕见形态。要根治需明文影子列(commonmark 无法在 SQL 内 render → 写入路径全改 + 存量回填 = schema/数据变更)。**建议**:本票不做,记 As-built;真有痛点另票上影子列或全文引擎(V1 defer 已有记录)。
2. **导出载体选 CLI**(不选 API+UI):API-first 下 CLI 是瘦客户端,拼装纯本地;UI 下载按钮涉前端交互另票。若你要 API 端点(`GET /api/projects/{key}/export.md`)请明示,工时 +4h。
3. **通知摘要按 As-built 收账**:0373 已实现并有单测,票面验收「通知摘要对含控制符内容生效」以现有测试回归满足,不重复实现。

## 7. 验收标准

- [ ] `yz export-md` 对含 Markdown 描述的项目导出可读、描述原文保留(单测夹具断言)
- [ ] 无描述 item / 空项目 / 错误路径(§4 真值表)
- [ ] 通知 excerpt 回归绿(含控制符正文)
- [ ] `gradle build` + `integrationTest` 绿;e2e 无(纯 CLI/后端)

## 8. 影响面

```
backend/cli/src/main/kotlin/yangzhou/cli/ExportImport.kt   +exportMd(拼装纯函数)
backend/cli/src/main/kotlin/yangzhou/cli/Main.kt            挂 export-md 子命令
backend/cli/src/test/.../ExportImportTest.kt                拼装夹具用例(新或扩)
(后端 api/persistence/domain 零改动;web 零改动)
```
