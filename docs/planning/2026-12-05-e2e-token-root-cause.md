# e2e 大批 401 / api.http rollover 失败 —— 根因与方案(待 review,未动代码)

> 2026-12-05。触发:全量 e2e 第 9 个后 8 例失败(多数是 `navigated to /login`),以及 api.http「验证:甲乙已迁入 S2」handler 失败。
> 本文只做归因与方案,**未改任何代码**;等用户 review 后再动手。

## 0. 结论(TL;DR)

1. **e2e 失败不是产品逻辑回归**,是 e2e 测试基建与 **spec 0240 单点登录(jti 注册表)** 的冲突。
   - 全部 8 个失败 trace 用的是**同一个 CLI token**(jti `79e29b3a…`,iat `19:14:19`)。
   - 该 jti 在运行中途被另一次 CLI 登录覆盖为 `2e0e2a47…`,之后所有已注入旧 token 的页面都 401 → 前端跳 `/login`。
2. **api.http 属同一类**:它登录得到 `me`/WEB 会话,在 8082 上与其它 WEB 登录共享唯一槽位;中途被踢后响应体变成错误对象,handler 里 `items.map(...)` 直接抛错,表现为「Failed Response Handler」。**尚缺一条实锤(断言文案/响应体)**,见 §4。

## 1. 证据(e2e)

失败 trace 统计(从 `web/test-results/*/trace.zip` 解包 network)：

| 用例 | 使用 token jti | 401 次数 |
|---|---|---|
| item-prev-next 277 | `79e29b3a…`(cli, iat 19:14:19) | 2 |
| label | 同上 | 5 |
| member V11 | 同上 | 3 |
| member 禁用池成员 | 同上 | 3 |
| milestone 建/推进 | 同上 | 4(+409) |
| milestone 侧栏空态 | 同上 | 11 |
| milestone 接棒级联 | 同上 | 10 |
| milestone 票2 挂两站 | 同上 | 14 |

- 用 trace 里的 token 直接打 `GET 8082/api/members/me` → **401**。
- 运行结束后的 DB:`member_token` 中 `(me, CLI)` 行 jti = `2e0e2a47…`;**不是** `79e29b3a…`。
- 同一 DB:`(me, CLI)` 行 `created_at` = `19:14:19`,但 token 文件里 token 的 `iat` = **`19:16:46`**。
- `member` 表 `me.created_at` = `19:14:18.98`;`project` 创建时间跨度 `19:14:21 → 19:17:26`（单次 run，无二次清库）。

→ 说明:**同一次 run 内,CLI jti 在 19:16:46 被重新登录换成了新值**,旧值 `79e2` 从此无效。

## 2. 机制链(为什么一次 401 会雪崩)

1. `globalSetup`：`resetDb` → 补种 `me` → `primeApiToken()` 以 **CLI** 登录 → 注册表 `(me, CLI)` = jti **A**,token 文件 = A。
2. 每个 worker 首次 `apiToken()` 读文件得 A 并缓存在进程内;`injectToken(page)` 把 **A** 写进每个测试页的 localStorage。
3. 运行中任何一次新的 `(me, CLI)` 登录都会 UPSERT 该行 → jti 变 **B**。来源可包括:
   - `yz` CLI 登录/重新登录(`yz` 恒传 `clientType=cli`,与 e2e 同槽);
   - 另一个 e2e/手动 playwright 套件;
   - **本套件 `authFetch` 的 401 自愈 `refreshToken()`**(见 §3)。
4. 所有已持有 A 的 worker/页面后续请求:JwtAuthFilter 的 jti 校验不匹配 → **401**。
5. 前端收到 401 → 跳 `/login`;用例断言页面元素 → `element(s) not found`。
6. `helpers.refreshToken()` 把问题放大:一个 worker 收到 401 就**删共享文件 + 重新登录**,把 jti 再换一次 C,连带把所有其他 worker 已注入的 A/B 全踢掉 → 雪崩式失败。

## 3. 为什么现在才炸

spec 0240 之前旧 token 只要未进黑名单就一直有效,多 token 共存不互踢;0240 起 `(member, clientType)` **只保留最新一个 jti**。而 e2e 的基建假设是「一个 `me` token 给所有 worker/页面长期复用」——两者直接冲突。

## 4. api.http 的归因(2026-12-05 追加实锤)

**真正根因:IntelliJ HTTP Client 不会把「响应处理块之后的另一个请求」当独立请求——这两条 POST 之间缺 `###` 分隔,第二条(建乙)被静默跳过,从未发送。**

- 实测:用 JetBrains 官方 CLI `ijhttp` 跑全文件,`549 requests completed`;而文件里有 556 条请求 → **恰好 7 条被跳过**。
  这 7 条正是「同一个 `###` 块里有 2 条请求」的 7 处;其中第 5268 块的第二条就是「建 item 乙」。
- 后果:S1 只进了甲,`to-new` 只迁移 1 票;`验证:甲乙已迁入 S2` 断言 2 → **实际 1:[甲]**,即用户看到的 #545。
- 修复:给这 7 处第二条请求补 `###`;`ijhttp` 复跑 → **556 requests, 0 failed, RUN SUCCESSFUL**。
- 连带暴露并修复:274 节的两条 activity 断言用 `.pop()` 取到**最旧**一条,而 API 返回 `createdAt desc`(最新在前);这两条请求此前也被跳过,补齐 `###` 后才现形。改为 `[0]`。

自查命令(本机已装 `ijhttp`):

```bash
cd backend/script
/c/installed/ijhttp/ijhttp --no-progress -e test \
  -v http-client.env.json -p http-client.private.env.json -r /tmp/ijreport api.http
# 末尾应为: N requests completed, 0 have failed tests / RUN SUCCESSFUL
```

规则:`###` 是请求分隔符;响应处理块(`> {% ... %}`)之后的任何新请求都必须重新起 `###`,否则会被当成本块的一部分而跳过。
静态自查(无需 8082;CI 同款,含删 `###` 负例自测):

```bash
cd backend/script
node api-http-lint.mjs                # 请求行数 + 每请求前有 ###;违规报行号退出 1
node api-http-lint.mjs --ijhttp-log /tmp/ijhttp.log   # 再与实跑计数对账,不等即红
node --test api-http-lint.test.mjs    # 脚本自测(真实文件绿 + 两类负例红)
```

## 5. 方案对比

| 方案 | 说明 | 代价/风险 |
|---|---|---|
| **A. 8082 test 实例关闭单点校验** | 加开关 `yangzhou.auth.single-session-enabled`(默认 `true`);test 容器/CI e2e 后端置 `false`,跳过 jti 校验。集成测试不设 → 继续守单点契约 | 最小;e2e/api.http 不再覆盖该行为(由 integrationTest 守)。**推荐** |
| B. e2e 每 worker 独立账号 | 8 个 worker 各用独立登录账号,天然隔离 | 彻底,但要重构 fixtures/权限(多数用例以 `me` 为 admin);工作量大 |
| C. 移除 `refreshToken()` 自动重登 | 401 时直接 fail-fast,不再主动旋转共享 token | 小;能止雪崩,但挡不住外部 CLI 登录踢人 |
| D. e2e 专用 `clientType` | 新枚举值 `E2E`,与 web/cli 分开 | 契约/DB CHECK 变更;且仍是「同 type 单槽」,多 worker 仍互踢,不解决根问题 |

**推荐 A + C**,外加两项防御:
- `api.http` 的 #545 类 handler 先判 `response.status === 200` 且 `Array.isArray`,再检查长度;错误时打印 status/body。
- `backend/script/reset-test-db.sql` 的 TRUNCATE 清单显式补 `member_token`(目前靠 `member` CASCADE 间接清,显式更稳)。

## 6. 具体改动清单(尚未实施)

1. `backend/api/.../security/JwtAuthFilter.kt`:注入 `@Value("${yangzhou.auth.single-session-enabled:true}")`;为 false 时跳过 jti 比对(仍验签/status/黑名单)。
2. `infra/compose/docker-compose.test.yaml`:`environment` 加 `YANGZHOU_AUTH_SINGLE_SESSION_ENABLED: "false"`。
3. `.github/workflows/e2e.yml` 起后端那步 `env` 加同名变量(仅 e2e job)。
4. `web/e2e/support/helpers.ts`:去掉 401 自动 `refreshToken()`(或改为「只读文件 + 失败即抛」),避免主动旋转。
5. `backend/script/api.http`:rollover 段 handler 加 200/数组防御与诊断输出。
6. `backend/script/reset-test-db.sql`:显式加 `member_token`。

> 第 4 项也可保留自动重登、但改为「文件代际校验 + 全局只允许一次」，复杂且仍有竞态，不建议首版。

## 7. 验证计划(改动后)

- `npx playwright test` 全量连跑两轮全绿(含 auth 依赖项目)。
- 跑 e2e 期间**故意**执行一次 `yz` CLI 登录(若 A 生效,不影响 e2e)。
- `gradle :api:integrationTest --tests …AuthApiTest --tests …MemberAuthFoundationApiTest` 仍绿(单点契约未被削弱)。
- api.http 整文件自上而下跑通(含 rollover 段)。

## 8. 拍板(2026-12-05 用户)

1. **接受** 8082 测试实例关闭单点校验(契约由 integrationTest 守)。
2. e2e **维持单 `me` 账号**,不做每 worker 独立账号。
3. api.http **改用独立槽位**(CLI,不再与 WEB 抢)。

## 9. As-built(已实施)

- `JwtAuthFilter`:新增 `yangzhou.auth.single-session-enabled`(默认 `true`);false 时跳过 jti 比对,验签/status/黑名单仍生效。
- `infra/compose/docker-compose.test.yaml` + `.github/workflows/e2e.yml`:8082/CI e2e 后端置 `false`。
- `web/e2e/support/helpers.ts`:删除 401 自动 `refreshToken()`(避免主动旋转共享 token),401 直接交调用方断言。
- `backend/script/api.http`:登录改 `clientType: "cli"`;rollover #545 handler 先判 200/数组再断言。
- `backend/script/reset-test-db.sql`:TRUNCATE 显式补 `member_token`。
- 单测:`JwtAuthFilterUnitTest` 增 `single-session-enabled=false` 放行用例。

验证:
- `gradle build` 绿;`gradle :api:integrationTest` 全量绿(8m58s)。
- 8082 重建后:两次 CLI 登录 **两枚 token 同时 200**(单点已关)。
- e2e 全量:`156 passed (4.4m)`。