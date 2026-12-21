# 0381 — YPJ-632 E11+U2 标题锚点深链 + 长描述折叠

- **日期**:2026-12-23
- **票**:YPJ-632(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **权威依据**:spec 0378(MarkdownBody);`docs/requirement/Markdown 内容能力 SRS.md` §5.6(slug)/§5.9(回退);扩展全景 E11/U2

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | 详情页描述区(URL `#标题` 深链);编辑入口零改动 |
| **数据面** | 无(纯前端) |
| **视图** | `page.tsx` 详情页 +1 个深链滚动 effect;`MarkdownBody` 零改动(slug/折叠 613 已交付) |
| **可观测面** | 无 |
| **反向操作** | 可逆:删 effect 即回退 |

## 2. 需求与现状实锤(读码)

- **slug 已交付**:613 的 `heading()`(MarkdownBody.tsx:126)已生成 h1–h3 稳定小写 slug——中文保留、空白转 `-`、重复加 `-1` 序号(每次渲染一份 `SlugCtx` Map),id 随渲染写入 DOM。刷新稳定性 = 纯函数确定性,天然满足。
- **折叠已交付**:613 的 `collapseThreshold`(content-policy.json 800 字/24 行)+ M7 用例已在。本票**不重复实现**,验收清单该条由既有 M7 用例背书。
- **深链缺口(本票唯一余量)**:详情页描述为 `load()` 异步取回后 setState → MarkdownBody 才渲染标题 id;当前无任何 `location.hash` 处理(读码实锤:全 app 仅 register 页有 hash 字样)。直接首屏滚动必然落空——**深链时机是本票核心坑**。
- 不做 `/toc`(候选池,票面明确)。

## 3. 详细设计

### 3.1 深链滚动 effect(page.tsx)

- 详情 `description` 就绪(触发 MarkdownBody 渲染)后,若 `window.location.hash` 非空:取 `decodeURIComponent(hash.slice(1))`,在**描述区容器**(`ref`)内 `getElementById` 命中则 `scrollIntoView()`(block:"start")。
- **只尝试一次**,不落重试轮询:命中不了(标题改名/不存在)静默放弃——深链是尽力而为的便利,不是契约;不弹错不打断。
- 匹配不到不动页面(不打断既有锚点行为,如 MUI 内部 id)。
- 作用域限描述区容器:避免全文档 `getElementById` 撞评论区/右栏同 id(评论区 MarkdownBody 也有 slug,同文同 id 是合法撞车——描述区优先,与票面「/i/YPJ-123#验收清单」语义一致)。
- 评论区分页/异步加载出的标题**不在本票范围**(票面入口是描述深链)。

### 3.2 不做的

- 不加标题 hover 锚点链接(候选池 E11 的延伸,票面未列)。
- 不改 MarkdownBody 任何签名(613 形态冻结,M2 编辑器还要复用)。

## 4. 测试(用例矩阵)

| # | 动作 | 断言 |
|---|---|---|
| A1 | 渲染含 `## 验收清单` 的 Markdown | h2 带 `id="验收清单"`(slug 中文保留实锤) |
| A2 | 两个同名 `## 验收清单` | id 分别为 `验收清单` / `验收清单-1`,不撞 |
| A3 | 英文 + 大小写 + 空白标题 | slug 小写、空白转 `-` |
| DL1 | 带初始 `#验收清单` 挂载详情页(异步数据就绪后) | 对应元素被 `scrollIntoView`(mock 断言调用) |
| DL2 | hash 不匹配任何标题 | 不滚动、不报错 |
| DL3 | 无 hash | 行为与现状零差异 |
| RC | 折叠回归 | 既有 M7 用例绿(折叠/展开不重测) |

## 5. 验收标准

- [ ] A1–A3、DL1–DL3 全绿;MarkdownBody 既有 9 用例 + M7 回归绿
- [ ] 中文标题深链刷新后稳定(slug 纯函数,无随机成分——A1 用例即取证)
- [ ] `npm test` + `tsc` + `visual-lint` + `ratio` 绿;后端零 diff(ratio 借主 checkout 后端 XML 口径)
- [ ] 手测一条:`/i/<票>#<中文标题>` 直开 + 刷新,落点正确(落票面验证清单)

## 6. As-built

- **实现** = 计划 ±一处:
  - `hooks/hashScroll.ts` 新增 `scrollToHash(container, hash)`(容器内匹配 id + `scrollIntoView`;畸形编码/不命中返回 false),page.tsx 加 `descRef` + 一次性 effect(`detail.forItem === itemId` 即描述已入 DOM 才滚)。
  - **计划外加一处(读码后才暴露)**:折叠会截断 `text.slice(0, chars)`,阈值之后的标题根本不在 DOM → 深链必落空。修法:`MarkdownBody` 的 `expanded` 初始值改惰性 `!!window.location.hash`(带 hash 进入时长描述即展开)。便宜但副作用:任意 hash 都会让长描述初始展开(包括非标题 hash),记为 shortcut: 不做「hash 是否命中标题」的预判,若观感被反映再收窄。
- **slug 零改动**:613 已交付(A1–A3 只补断言即成文)。
- **单测**:8 新用例(A1–A3 + A4 深链展开入 MarkdownBody.test;DL1–DL4 入 hashScroll.test),全量 1256/1256 绿。
- **真机验证(dev 8081 + next dev 3010,探针票事后删除)**:长描述(>800 字,`## 验收清单` 在阈值后)+ `#验收清单` → 标题 `top:0`、`scrollY:1546`、无「展开」按钮;刷新后落点不变;不存在 hash → `scrollY:0` 不报错。
- **环境坑(本 checkout 特有)**:`web/node_modules` 残留两份 stale 副本(@testing-library/react・@mui/material 各 2个哈希目录,@types/react 19.3.0 旧档)→ 281 个 isolation 类假红(cleanup 不生效);`rm -rf node_modules && pnpm install --frozen-lockfile` 后转 1256 全绿。
- **门禁**:`npm test` 1256/1256、`tsc` 0 错、`format:check` 绿、`visual-lint` 6/6、ratio 2927/180 = 16.26 ≥ 8(后端零 diff,XML 借主 checkout)。
