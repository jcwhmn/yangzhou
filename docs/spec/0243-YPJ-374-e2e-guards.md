# spec 0243 — e2e 防线:单点前置探测 + token 文件按实例命名 + 与 api.http 共用锁 + 被踢守卫

> 票:YPJ-374 · 来源:2026-12-05 YPJ-287 复盘 §5(e2e 防复发清单)。
> 上游:spec 0235(e2e 并发锁/清库)、spec 0240(单点登录;8082 与 CI 关闭单点,契约由 integrationTest 守)。

## 1. 目的与范围

**目的**:e2e 的「共享 me + 单一 CLI token 槽」是对后端单点登录关闭的**静默依赖**。漏配时症状是随机跳 `/login` + `element(s) not found`,根因隔了 4 层。本票把三处静默变显式:前置探测、token 文件按实例隔离、与 api.http 共用锁;并给「意外跳 /login」一个明确失败信号。

**范围**:

- globalSetup(CI 与本地两条路径)**都**跑前置探测:同账号连登两次,拿第一次 token 请求 `GET /api/members/me`;401 → fail-fast 报「后端单点登录未关闭」。
- 共享 token 文件路径按 **API server(host:port)** 命名,不再全局同路径。
- `backend/script/run-api-http.mjs`:持 `setup-lock` 再跑 ijhttp;e2e 与 api.http 谁先跑谁持锁,后到者显式报错。
- e2e helper `assertNotKicked(page)`:意外落 `/login` 抛「会话被踢」;接入 `auth.spec`(保持登录的用例)与 `item-prev-next.spec`。
- `setup-lock.mjs` 错误文案覆盖两类套件(e2e 全量 / api.http)。

**非目标**:

- 不做每 worker 独立账号(复盘已拍板维持单 `me`)。
- 不改产品侧被踢语义(前端提示归 YPJ-369/370)。
- 不改 CI 拓扑与单点开关(0240 已定)。
- api.http 的 IDEA 手动跑法无法挂锁:文档要求此时自行确认无 e2e 在跑(wrapper 是 CLI 的锁入口)。

## 2. 术语

| 术语 | 含义 |
|---|---|
| 前置探测 | globalSetup 里两次登录 + 用旧 token 探活,判定后端单点是否已关 |
| 实例 | `E2E_API_URL` 指向的 API(host:port);8082 test / CI 8080 / 自定义 |
| setup-lock | spec 0235 的独占文件锁(`os.tmpdir/yangzhou-e2e-setup.lock`),被抢资源 = 本机 8082 test 容器 |
| 被踢 | 前端收到 401 清 token 跳 `/login`;e2e 表现为断言元素缺失 |

## 3. 行为真值表

前置探测(探测前账号必须已存在:bootstrap 幂等):

| 第 1 次登录 | 第 2 次登录 | 旧 token GET /me | 判定 |
|---|---|---|---|
| 200/201 | 200/201 | 200 | 单点已关 → 继续 |
| 200/201 | 200/201 | 401 | 单点未关 → **fail-fast**,文案指向 `YANGZHOU_AUTH_SINGLE_SESSION_ENABLED=false` |
| 401 | — | — | 账号缺失/密码错 → fail-fast 报登录失败(提示先 bootstrap) |

共享 token 文件:

| E2E_API_URL | 文件 |
|---|---|
| `http://localhost:8082` | `%TMP%/yangzhou-e2e-api-token-localhost-8082.json` |
| `http://127.0.0.1:8080`(CI) | `%TMP%/yangzhou-e2e-api-token-127.0.0.1-8080.json` |

setup-lock 并发:

| 先跑 | 后跑 | 结果 |
|---|---|---|
| e2e 全量 | `run-api-http.mjs` | 后者退出 1:「另一个占用 8082 test 容器的套件…」 |
| `run-api-http.mjs` | e2e 全量 | globalSetup 抛同文案 |
| 同 pid 重入 acquire | — | 覆盖写(0235 自检既有语义,不新增) |

被踢守卫:`assertNotKicked(page)` 在 `pathname === /login` 时 throw `会话被踢:页面已跳 /login…`;仅在「应保持登录」的位置调用(auth 的登录成功用例、item-prev-next 注入 token 后)。auth.spec 中**预期**跳 `/login` 的用例(退出/改密/被踢)不调用。

## 4. 详细设计(代码级)

1. **新增 `web/e2e/token-file.mjs`**:`apiTokenFile(apiURL)` = `os.tmpdir()/yangzhou-e2e-api-token-<host>-<port>.json`(host 净化 `[^a-zA-Z0-9.-]→_`);调用方显式传 apiURL(`reset-db.mjs` 用 `E2E_API_URL ?? 默认`;`helpers.ts` 用 `config.apiURL`)。
2. **新增 `web/e2e/preflight.mjs`**:`assertSingleSessionDisabled({api,username,password})` 按 §3 探测;失败 throw 带完整出路文案。
3. **`web/e2e/global-setup.mjs`**:CI 与本地分支都在 `primeApiToken()` 前调用探测(CI 账号由 workflow 预 bootstrap;本地在 `ensureBootstrapUser` 之后)。
4. **`web/e2e/setup-lock.mjs`**:仅改错误文案,补「e2e 全量 / api.http」两类持有者;锁文件与算法不变。
5. **新增 `backend/script/run-api-http.mjs`**:acquire → `spawnSync(IJHTTP 或 ijhttp, [--no-progress, -e, test, -v …, -p …, api.http], cwd=script 目录, stdio=inherit)` → finally release;退出码透传。`IJHTTP` 环境变量可指定二进制(本机 `/c/installed/ijhttp/ijhttp`)。
6. **`web/e2e/support/helpers.ts`**:token 文件改 `apiTokenFile(config.apiURL)`;新增 `assertNotKicked(page)`。
7. **`auth.spec.ts`**:登录成功类用例(「登录进首页」「V11-S1」)在落定 URL 后调用守卫;`item-prev-next.spec.ts` 两例注入 token 后、首断言前调用。
8. **文档**:`docs/agent/testing.md` §api.http 纪律与 §E2E 补:前置探测/实例化 token 文件/wrapper 锁/守卫;`backend/script/api.http` 头注释加「CLI 用 run-api-http.mjs(带锁);IDEA 跑前确认无 e2e 在跑」。

否决备选:每 worker 独立账号(已否,复盘拍板);token 文件带 run 时间戳(worker 间不共享,违背共享单 token 设计);api.http 侧在 `.http` 里挂锁(IntelliJ 无 pre-request hook,做不到)。

## 5. 手工测试用例(8082;交付用户时逐条勾)

- [ ] 正常全量 e2e:globalSetup 出「单点已关」探测通过;token 文件名为 `…-localhost-8082.json`;全量绿。
- [ ] 探测负例:临时给 8082 容器开单点(`YANGZHOU_AUTH_SINGLE_SESSION_ENABLED=true` 重建 test api),`pnpm exec playwright test --grep @smoke` → globalSetup 立刻红,文案含「单点登录未关闭」;改回 false 重建后恢复绿。
- [ ] 锁负例:e2e 全量运行中,`node backend/script/run-api-http.mjs` → 退出 1,文案指明另一个套件在跑;e2e 结束后同命令 556/0 绿。
- [ ] 守卫:`auth.spec` 与 `item-prev-next.spec` 单跑绿;人为把 item-prev-next 的 token 改成失效值 → 失败信息含「会话被踢」而非 `element(s) not found`。

## 6. 开放决策

1. 探测每轮 2 次额外登录(CLI 槽);共享 token 由 `primeApiToken` 最后登录写入,不被探测踢掉(单点关时无踢)。
2. 守卫只覆盖两个 spec;其余 31 个 fixtures 用例未加自动钩子(避免 auth 的预期 `/login` 被误伤),后续可按 spec 逐个引入。
3. IDEA 手动 api.http 无法自动持锁;这是 UI 工具限制,文档兜底,不另造 IDE 集成。

## 7. As-built(2026-12-05)

- 新增 `web/e2e/token-file.mjs`(实例化 token 文件名)与 `web/e2e/preflight.mjs`(两次登录 + 旧 token 探活);`global-setup.mjs` CI/本地两条路径都先探测再 `primeApiToken`。
- `reset-db.mjs` / `helpers.ts` 改用实例化文件名(helpers 因 `allowJs=false` 保留同公式 TS 版,注释互指);`setup-lock.mjs` 文案覆盖「e2e 全量 / api.http」,`lock-probe.mjs` 断言同步。
- 新增 `backend/script/run-api-http.mjs`:持 setup-lock 跑 ijhttp(Windows .bat 走 shell),`finally` 释放,退出码透传;`api.http` 头注 + `docs/agent/testing.md` 写清用法。
- 守卫:helpers `assertNotKicked(page)`;auth.spec 三处(登录进首页/V11-S1/E1)、item-prev-next 四处(两例 goto 后)接入 + 该文件 `test.afterEach` 兜住异步跳转窗口。
- 验证:全量 e2e **156 passed(4.5m)**,globalSetup 输出「单点前置探测通过」,token 文件 `…-127.0.0.1-8082.json`;auth+item-prev-next 复跑 **14 passed**。
- 探测负例:临时给 8082 开单点(compose override `YANGZHOU_AUTH_SINGLE_SESSION_ENABLED=true` 重建) → globalSetup 即红,文案「后端单点登录未关闭,e2e 不可跑…」;恢复后探测通过。
- 锁负例:持锁进程占用时 `run-api-http.mjs` 退出 1 并报「另一个占用 8082 test 容器的套件…」;释放后 wrapper 实跑 **556/0**,lint 对账一致,锁已释放。
- 守卫负例:临时把 item-prev-next 注入 token 改为失效值 → 失败信息含「会话被踢:页面已跳 /login…」;已还原。
- 手工测试用例落档豁免:纯 e2e 基建/失败信号,无 UI 与产品行为变化;探针记录见 §5 与本节。
