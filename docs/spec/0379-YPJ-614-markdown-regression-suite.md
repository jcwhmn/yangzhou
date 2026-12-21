# 0379 — YPJ-614 M1-3:安全与往返回归测试集(前端 + 后端 + e2e)

- **日期**:2026-12-23
- **票**:YPJ-614(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **权威依据**:`docs/requirement/Markdown 内容能力 SRS.md` §4.1/§5、spec 0373(校验器)、spec 0378(渲染)
- **前置盘点**(开工实锤,2026-12-23):612 已交付 `ContentValidationApiTest` 6 集成用例(超长/深嵌套/协议/legacy 接受/四 surface)与 `MarkdownContentValidatorTest` 13 单测;**XSS 载荷双侧、api.http markdown 用例、e2e DOM 断言、往返黄金夹具均空**——本票补这四块,不重复 612 已覆盖的结构负例。

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | 无新功能;新增测试文件(web 单测 + backend 单测/集成 + api.http + e2e) |
| **数据面** | 无(纯测试;e2e/集成各自造删) |
| **视图** | 无生产代码改动(若回归打出渲染 bug,修复归本票一并提交) |
| **可观测面** | 无 |
| **反向操作** | 可逆:删测试文件即回退 |

## 2. 需求(四块)

1. **XSS 前端渲染回归**(`web/components/MarkdownXss.test.tsx`,新文件):载荷表逐条断言「按字面量文本可见、无 script/iframe 元素、无事件属性、无 javascript:/data: href」。spec 0378 的 M2/M3/M4 只各一例,这里铺成载荷矩阵(X1–X8)。
2. **XSS + 往返后端回归**:
   - `MarkdownContentValidatorTest` 补 2 用例:典型 XSS 载荷(含 `<script>`/事件属性)**放行**(校验器只管超限/深度/协议,不做 XSS 清洗——清洗归渲染层,断言这个边界本身);
   - `ContentValidationApiTest` 补 1 集成用例:XSS 描述 REST 创建 → 读回**字节级原样**(不清洗、不转写)。
3. **api.http**(`backend/script/api.http` 追加):markdown 超 400 负例 1 条(超长 description 字段级 400)+ XSS 载荷往返 1 条;沿用既有 client 惯例,8082。
4. **e2e**(`web/e2e/markdown-content.spec.ts`,新文件):创建带 Markdown 描述的 item + 发一条 Markdown 评论,断言渲染 DOM(标题语义标签、`<branch>` 字面量、任务框 disabled、外链 rel 三件套)。

**往返黄金夹具**(供 M2 编辑器复用,沉淀为共享常量):`web/lib/content/roundtripFixtures.ts` 与 `backend/markdown/src/integrationTest/resources/...`?——**否决合源**:web 走 TS、backend 走 Kotlin/resources,物理二分是既定代价(spec 0222 惯例)。落地 = **两边各一份、用例编号对齐(G1–G6 黄金样例 + X1–X8 XSS 载荷)、注释互指**;M2 编辑器接线时以编号引用,真单源(一份 JSON 双端读)留给 M2 票按需决策。两侧用例**内容逐字一致**,本票 e2e + 单测交叉保证。

## 3. 详细设计

### 3.1 载荷矩阵(X1–X8,前端断言口径)

| # | 载荷 | 断言 |
|---|---|---|
| X1 | `<script>alert(1)</script>` | 字面量文本;无 `<script>` 元素 |
| X2 | `<img src=x onerror=alert(1)>` | 无 `<img>`;onerror 不存在 |
| X3 | `[x](javascript:alert(1))` | 无 `<a>`(href 被 sanitize 剥) |
| X4 | `[x](data:text/html,<script>)` | 同上 |
| X5 | `<a href="javascript:alert(1)">y</a>` | 无 `<a>` 或 href 空 |
| X6 | `<iframe src=//evil></iframe>` | 字面量文本;无 `<iframe>` |
| X7 | `<div onclick="alert(1)">z</div>` | 字面量文本(原始 HTML 块转文本) |
| X8 | 畸形 HTML(`<b><i>未闭合`) | 不崩;文本可见;错误边界不触发 |

### 3.2 黄金夹具(G1–G6,内容两侧一致)

G1 标题+段落、G2 表格、G3 代码块+行内代码、G4 任务列表、G5 引用+删除线+外链、G6 混合(XSS 载荷夹在合法语法中)。用途:前端渲染断言、backend plainText/校验器输入、M2 往返(存→读→渲染等价)。

### 3.3 e2e 主路径

globalSetup 建项目 → API 直建 item(描述 = G6 样例)→ 详情页断言渲染 DOM → UI 发评论(含链接+任务列表)→ 断言评论区 DOM → 删除 item 收尾(自清)。

## 4. 测试(本票自身 = 测试;此处列交付物清单与自检)

| 交付物 | 数量 | 自检 |
|---|---|---|
| `web/components/MarkdownXss.test.tsx` | X1–X8 = 8 用例 | `npx vitest run` 绿 |
| `web/lib/content/roundtripFixtures.ts` | G1–G6 常量 | 被 X 组/0378 矩阵引用 |
| `MarkdownContentValidatorTest` +2 | XSS 放行边界 | `gradle :markdown:test` 绿 |
| `ContentValidationApiTest` +1 | XSS REST 往返原样 | integrationTest 单类绿 |
| `api.http` +2 | 负例 400 + XSS 往返 | `run-api-http.mjs` 绿(8082) |
| `web/e2e/markdown-content.spec.ts` | 1–2 test() | `playwright test` 绿(8082) |

回归:`npm test` + `ratio`(分母 +1~2,分子 +10 前端 +3 后端,比例仍安全)+ `npx tsc --noEmit` + `visual-lint` + `gradle test`。

## 5. 验收标准

- [ ] X1–X8 前端全绿;后端「校验器放行 + REST 往返原样」全绿
- [ ] api.http markdown 负例/往返用例绿;e2e DOM 断言绿
- [ ] G1–G6 夹具两侧编号对齐、内容逐字一致(交叉断言留痕于用例注释)
- [ ] 全套回归门禁绿;As-built 记 spec §6

## 6. As-built

- **2026-12-23 实现**:四块全交付(X1–X8 前端 9 用例含 G6 附注;markdown 模块 +2;ContentValidationApiTest +1 集成;api.http +2;e2e 2 test() + `data-testid="markdown-body"` 锚点)。
- **口径修正两处(实现期实锤)**:①校验器**确实管协议**——X3/X4(javascript:/data:)被 400,放行边界是「原始 HTML 归渲染层转义、危险协议归校验器」;②plainText 对原始 HTML 按 D5 **保留字面量**(非「转文本」),断言随实况改。
- **api.http 超长负例改形**:ijhttp body 为字面量,50K 内联不可行 → 改 `data:` 协议 400(X4);超长已有 Kotlin 集成用例覆盖。
- **验证**:web 1248 全绿(112 文件)、`tsc` 0 错、visual-lint 6 pass、`gradle test` 绿(28 markdown 用例)、ContentValidationApiTest 单类集成绿;e2e/api.http 归 QA(8082)。
- **夹具双份**:web/lib/content/roundtripFixtures.ts 与 backend RoundtripFixtures.kt 编号逐字对齐;G6 内含 javascript: 载荷,后端侧按设计被协议负则拒(断言已记)。
- **2026-12-23 QA 追记(A154)**:G6 载荷不得逐字上 e2e 创建路径——写入侧危险协议 400 是设计边界,e2e 改用 `G6_WRITE_SAFE`(去尾 javascript: 链接)断言渲染降级;逐字协议矩阵归后端 X3/X4 测试,`a[href^=javascript:]` 断言已删。
