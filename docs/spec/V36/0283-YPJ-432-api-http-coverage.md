# Spec 0283 — YPJ-432 api.http 按需运行的端点覆盖脚本

> 2026-12-12 立稿。来源:YPJ-432 票面(2026-12-10 用户拍板:按需独立脚本,不并入 429 报告,不进 CI)。

## 0. 影响面清单(影响面硬门,五列)

| 面 | 回答 |
|---|---|
| 入口 | `cd backend/script && node api-http-coverage.mjs`(仅手工按需);零新端点、api.http/执行流程零改动 |
| 数据面 | 零写;只读 api.http + GET 8082 `/v3/api-docs`(环境红线:不碰 8080/8081) |
| 视图 | 无 UI;`docs/agent/testing.md` 补一行用法 |
| 可观测面 | 无;本脚本本身是观测工具(为 YPJ-433 覆盖缺口分析供数据) |
| 反向操作 | 无状态可回退;删文件即撤销 |

## ① 需求(票面转述 + 实测更新)

- api.http 覆盖 8082 OpenAPI 中 131/169(12-10 实测;**12-12 复测 = 134/172**,三日漂移,脚本实算为准);38 个端点从未写入手测脚本,无随时可查手段。
- 新增 `backend/script/api-http-coverage.mjs`,风格对齐 `api-http-lint.mjs`(可 import 纯函数 + main);**按需运行,不进执行流程、不进 CI**。
- 归一化:去 `{{host}}`/绝对 URL 前缀(取 `/api/` 起)、去 query;`{{var}}` 段与 OpenAPI `{var}` 段统一通配 `*`,按段数匹配;非 `/api` 路径两侧忽略。
- 输出:覆盖率一行 + 未覆盖端点表(METHOD、path 原始模板、tag=Controller、operationId);`--json` 供 YPJ-433 消费。
- 不生成文件、不改 `run-api-http.mjs`、不依赖 429 的 report 脚本(未合并,内联最小请求行解析)。

## ② 详细设计(代码级)

1. `backend/script/api-http-coverage.mjs`(新):
   - `normalizePath(rawPath)` → `/api/...` 归一化 key(通配段 `*`)或 null(非 /api);
   - `openapiOperations(doc)` → [{method, path, tag, operationId}](仅 get/post/put/patch/delete);
   - `coverageOf(httpText, doc)` → {total, covered, missing}(key = method+归一化 path,Set 交差);
   - `main`:argparse(--openapi 覆盖 URL/默认 `http://localhost:8082/v3/api-docs`、--json、file/默认 api.http),fetch,表格输出;失败显式报错 exit 1。
2. `backend/script/api-http-coverage.test.mjs`(新)— node --test 5 例:归一化四态、OpenAPI {var} 通配、operations 提取、差集(通配/段数/query/非 /api)、方法不同不算覆盖。
3. `docs/agent/testing.md` 独立段落补一行用法(与 429 的报告段分写,降合并冲突)。
4. 手测用例 `docs/testing/manual-cases/2026-12-12-YPJ-432.md`。

否决备选:解析 IDEA「Covered by HTTP client」——IDE 内静态匹配无 CLI,弃;把覆盖数并进 429 报告——用户拍板否(按需独立)。

## ③ 手工测试用例

见 `docs/testing/manual-cases/2026-12-12-YPJ-432.md`(U1 覆盖率+差集表、U2 --json、U3 无后端显式报错、U4 单测)。

## ④ 开放决策清单

无(票面已拍板按需独立;38 个缺口的处置归 YPJ-433,不在本票)。

## ⑤ As-built

(完工后回填)
