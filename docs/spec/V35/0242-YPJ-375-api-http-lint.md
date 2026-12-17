# spec 0242 — api.http 请求分隔符 lint + handler 防御范式

> 票:YPJ-375 · 来源:2026-12-05 YPJ-287 复盘 ②③(`docs/planning/2026-12-05-e2e-token-root-cause.md` §4)。
> 关联:spec 0113/0114(api.http 只在 8082 跑、节自含);本 spec 只加静态自查与 handler 防线,不改测试语义。

## 1. 目的与范围

**目的**:堵住「缺 `###` 的请求被 ijhttp 静默跳过、整体仍 RUN SUCCESSFUL」的覆盖洞,并让 handler 失败时第一行就指向真实根因(status/响应体)而不是深层 `TypeError`。

**范围**:

- 新增静态 lint 脚本:数请求行、校验「每请求前有 `###`」、可与 ijhttp 实跑计数对账。
- lint 脚本自测(含负例:删一个 `###` 必须红)接入 CI `unit` workflow。
- `api.http` 中**以数组消费响应体**的 handler 首行统一加 `status===200 && Array.isArray(...)` 守卫,失败 throw 打印 status + body。
- 自检命令写进根因文档 §4 与 `docs/agent/testing.md`。

**非目标**:

- 不重写全文件 342 个 handler(非数组断言点各自已断状态、部分预期 409/403/404,统一加 200 守卫会互相打架;守卫只落在数组消费点)。
- 不改 api.http 的节自含/可重复跑语义,不动 e2e。
- 不做 ijhttp 的 CI 实跑(lint 是静态门;实跑仍靠本地 8082 交付前执行)。

## 2. 术语

| 术语 | 含义 |
|---|---|
| 请求行 | 列 0 的 `METHOD␠…`(`GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS`);body/handler 内的缩进行不算 |
| 分隔符 | 行首 `###`;IntelliJ/ijhttp 的请求块边界 |
| 静默跳过 | 同一块内第二条请求缺 `###` → 被当成上一块内容,ijhttp 不发送也不报错 |
| 对账计数 | ijhttp 输出 `N requests completed` 的 N;应恒等于静态请求行数 |

## 3. 规则与真值表

静态扫描自上而下:遇 `###` 置「本块已分隔」;遇请求行要求该标志为真,并把标志复位(该请求已消费本块)。

| 场景 | 判定 |
|---|---|
| 请求行前最近一个块内有 `###` | 通过 |
| 首批请求(文件头注释后)无 `###` | 红(首请求同样必须起块) |
| 同块第二条请求(两请求间无 `###`) | 红(报告行号) |
| `###` 后是注释/空行再到请求 | 通过 |
| body/脚本块内的缩进文本、含 METHOD 字样但非列 0 | 忽略 |

**对账**:给定 `--ijhttp-log <file>`,解析首个 `(\d+) requests? completed`;与静态计数不等 → 红并打印两边数字(差值 = 被静默跳过的条数)。

**handler 守卫**(数组消费点):

```js
if (response.status !== 200 || !Array.isArray(response.body)) throw new Error("期望 200+数组,实际 " + response.status + " " + JSON.stringify(response.body));
```

- `response.body.rows` 形态守卫 `Array.isArray(response.body.rows)`。
- 守卫先行,原断言/取值不动;报错信息含 status 与 body,`Failed Response Handler` 不再吞根因。
- 数组消费点清单(本次 20 处):池列表 `find`×3、甘特 `groups/milestones/releases [0]`×3、甘特 `rows.map`/`rows.find`×2、活动 `find`/`filter[0]`×3、项目列表 `some`×3、池成员 `find`×2、组内 `some`、`former-members length`×4、`length===1&&[0]`、`some` 拉回断言×1。

## 4. 详细设计(代码级)

1. **新增 `backend/script/api-http-lint.mjs`**(纯 node,零依赖,ESM):
   - 默认输入 = 同目录 `api.http`;参数 `[file] [--ijhttp-log <path>]`。
   - 输出 `api.http lint: N requests, all separated`;违规打印 `第 X 行: 请求前缺 ### 分隔符` 与 `第 X 行: 同一 ### 块内有第二条请求`(逐条),退出码 1。
   - 对账不等:打印 `静态 N vs ijhttp M(少 M-N 条=被静默跳过)`,退出码 1。
2. **新增 `backend/script/api-http-lint.test.mjs`**(node:test):
   - 真实 `api.http` 通过且计数与请求行数一致;
   - 临时 fixture:两块合并(删 `###`)→ 红且报行号;
   - 临时 fixture:fixture 只有 1 条请求 vs 假 ijhttp 日志 `2 requests completed` → 红。
3. **`.github/workflows/unit.yml` web job** 加一步:`node --test backend/script/api-http-lint.test.mjs`(`working-directory: .`;node 22 已 setup)。
4. **`api.http`**:按 §3 清单给数组消费 handler 插守卫(20 处,`sed`/python 定位 + rg 复验残留)。
5. **文档**:根因文档 §4 自查命令补 lint 与对账两行;`docs/agent/testing.md` §api.http 纪律补「交付前 lint + ijhttp 对账」。

否决备选:只在 CI 跑 ijhttp 实跑(需起 8082+真实登录,CI 成本高且 e2e 已覆盖主链);bash/awk 实现(正则与行号报告不如 node 可测,仓库已有 node:test 范式);全文件 342 handler 加守卫(噪声大且与预期非 200 的断言冲突)。

## 5. 手工测试用例(8082;交付用户时逐条勾)

- [ ] `cd backend/script && node api-http-lint.mjs` → `all separated`,退出 0。
- [ ] 复制一份删掉某个 `###` → lint 退出 1 并报该行号。
- [ ] `node --test api-http-lint.test.mjs` → 3 例绿。
- [ ] 全文件 ijhttp(见根因文档 §4 命令)→ `556 requests completed, 0 failed, RUN SUCCESSFUL`,再带 `--ijhttp-log` 对账退出 0。
- [ ] 抽样一个被守卫的 handler:手动打错误 token(401)容错?→ 报错首行含 `期望 200+数组,实际 401`(非 `TypeError`)。

## 6. 开放决策

1. api.http 只在 8082 跑;lint 是静态门,不需要环境。
2. ijhttp 计数解析按 `(\d+) requests? completed` 英文输出;ijhttp 升级若改文案,先按实际输出调正则(脚本报「未找到计数行」而非假绿)。

## 7. As-built(2026-12-05)

- 新增 `backend/script/api-http-lint.mjs`(静态请求分隔符检查 + `--ijhttp-log` 对账)与 `api-http-lint.test.mjs`(3 例:真实文件绿、删 `###` 负例红报行号、计数不等红);CI `unit.yml` web job 增 `node --test backend/script/api-http-lint.test.mjs`。
- `api.http`:22 处数组消费 handler 首行加 `status===200 && Array.isArray(...)` 守卫(池列表×3、甘特 groups/milestones/releases×3、甘特 rows×2、活动×3、whoami projectRoles×2、项目列表×3、池成员×2、组内 some、former-members/items×5);`.pop()`/「最新」断言已无残留(274 已改 `[0]`,复核 0 处)。
- 自检命令写进根因文档 §4 与 `docs/agent/testing.md` §api.http 纪律。
- 验证:lint `556 requests, all separated`;删 `### 复职` 负例报 `:434 请求前缺 ###` 退出 1;全文件 ijhttp `556 requests completed, 0 have failed tests / RUN SUCCESSFUL`,`--ijhttp-log` 对账一致;`node --test api-http-lint.test.mjs` 3/3 绿。
- 手工测试用例落档豁免(纯测试工具/断言防线,无 UI 与产品行为变化;用例见 §5)。