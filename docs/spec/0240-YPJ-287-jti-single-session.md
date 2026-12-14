# spec 0240 — YPJ-287 单点登录:同类型会话踢旧(jti 注册表)

> 来源:YPJ-287(单点登录:同类型会话踢旧)。父级 spec 0177 §4.2/§4.3/§4.5 已 defer 的 jti 注册表方案。本文件为其落地实现契约。

## 1. 需求

同类型(web/cli)会话单点登录:同一 `(member_id, client_type)` 仅保留最新签发的 token。
新登录使旧 token 立即失效;不同 client_type 互不影响。

## 2. 设计

- JWT 增加 `jti` claim(UUID),与 `ct`(client type)、`iat` 并存。
- 新增 `member_token` 表,每 `(member_id, client_type)` 一行,记录当前有效 `jti`。
- 登录成功:UPSERT `member_token`,以新 `jti` 覆盖旧值。
- `JwtAuthFilter` 验签后:校验 `ct`、`jti`;若 `member_token` 中 `(member_id, client_type)` 的 `jti` 与本 token 不一致 → 401。
- 黑名单(禁用/重置/复职)逻辑保持:与 jti 校验并列。

## 3. 表结构(migration V79)

```sql
create table member_token (
    id          bigint generated as identity primary key,
    object_id   uuid not null,
    member_id   bigint not null,
    client_type varchar(16) not null,
    jti         uuid not null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    constraint uk_member_token_object_id unique (object_id),
    constraint uk_member_token_member_client unique (member_id, client_type),
    constraint fk_member_token_member foreign key (member_id) references member (id) on delete cascade,
    constraint ck_member_token_client_type check (client_type in ('WEB','CLI'))
);
```

## 4. 兼容(存量 token)

- 无 `jti` 的旧 token:按“代际”收益,容许其按 TTL 自然过期(web 8h / cli 30d),不强制重登;新 token 一律带 `jti`。
- `jti` 与 `(member_id, client_type)` 不匹配:拒绝。
- 黑名单有效行:拒绝。

### fail-open 决策(YPJ-371 显式化,2026-12-05;设计见 spec 0245)

filter 链三路径放行(宁可用兼容换可用,不误杀存量会话):

1. token 无 `jti` claim(V79 前签发)→ 放行至自然过期;
2. token 无 `clientType`(V79 前签发,无槽位)→ 同上;
3. `(member, clientType)` 无注册行(jti 有但行缺位/代际错位)→ 放行。

新 token(V79 起)三值齐备,三路径仅存量为触发;按 CLI TTL 30d 内自然消亡。cutover(按 iat 阈值强拒存量)评估见 spec 0245 §四,拍板前不实现。

### 兼容期结束注记(YPJ-469 文档化,2026-12-13)

**现状:兼容期尚未结束,风险仍在递减期。**

- V79(`member_token` 表 + `jti` claim)落地于 **2026-12-05**(commit `28000b07`,PR #342)。
- 存量无 `jti` token 的最长寿命 = CLI TTL **720h(30d)**(`application.yml: yangzhou.jwt.ttl-hours-cli`)——web 槽仅 8h,可忽略。
- 因此**最迟 2027-01-04** 仍可能有合法无 `jti` token 在有效期内;此前 fail-open 三路径的触发者只是**递减**,不是归零。
- 精确截止计算:token 最长生命 = V79 部署时刻 + 30d。代码/入库均未记录部署时刻,故取 commit 日 2026-12-05 作保守上界,对应 2027-01-04。时区/部署延迟最多再抹 1–2 天。

**代码意图确认(非遗漏)**

- `JwtAuthFilter#singleSessionOk` 的 `?: return true` 三处是**有意保留**的部署兼容,不是待补 TODO。改 fail-closed 属行为变更,须单独开票。

**收紧为 fail-closed 的触发条件(任一满足即开票)**

1. **时间** → 2027-01-05 起(上界过完、库内不可能再有合法无 `jti` token),此时收紧零误杀。
2. **合规/审计要求** → 需要「强制全局会话唯一性」书面结论(如等保测评、外部渗透报告要求),则不等待期,直接按下面步骤配合强制重登。
3. **spec 0245 §四 cutover 拍板** → 按 iat 阈值强拒的评估落地。

**收紧方式(供后续票参考,不在 YPJ-469 实施)**

- `singleSessionOk` 删三处 `return true`,改为无 `jti` / 无 `clientType` / 无注册行一律 `false`。
- 配套:前端收到 `SESSION_REPLACED` / 401 后跳 `/login?reason=...` 已有链路(YPJ-369),无需新增 UI。
- 影响面:极少数「V79 前签发且一直未重登」的 CLI 长活会话会失效,代价 = 重登一次。
- 验证:改现有单测断言(fail-open 三例改为 fail-closed),并补一条「无 jti token 断言 401」。

## 5. 验收

- [ ] 同一 client_type 二次登录后,旧 token 立即 401,新 token 200。
- [ ] 不同 client_type 登录互不影响(web 与 cli 并存)。
- [ ] 无 jti 旧 token 在 TTL 内仍可用。
- [ ] 黑名单/禁用仍生效。
- [ ] 单元:JwtAuthFilter 校验 jti;generate 含 jti。
- [ ] 集成:登录换新后旧 token 失效。

## 6. As-built — YPJ-373 集成测试二次 web 登录审计(2026-12-05)

> 触发:spec 0240 上线后,integrationTest 的 `login()` 默认 `clientType=web`(AuthService 缺省);同一测试内对同一成员二次 web 登录会踢掉前一枚 token。审计 = 全量读 `backend/api/src/integrationTest`(14 处不带 `clientType` 的调用点 + 已带 `clientType` 的显式用例),筛出“同成员二次 web 登录”共 **9 处**;其余为不同成员首登或 helper,不列入。结论如下。

| # | 位置 | 形态 | 结论 | 动作 |
|---|---|---|---|---|
| 1 | `AuthApiTest:161/165` | `bootstrapAndAuth()`(me web)后显式 web(测 TTL) | 二次 web;bootstrap token 丢弃,靠顺序不撞 | 前置改 `bootstrapOnly()` |
| 2 | `AuthApiTest:192/194` | `bootstrapAndAuth()`后 web + cli(测双槽) | 同 #1 | 前置改 `bootstrapOnly()` |
| 3 | `AuthApiTest:202/204` | `bootstrapAndAuth()`后 web(测 jti 顶替) | 同 #1 | 前置改 `bootstrapOnly()` |
| 4 | `CapabilityParallelPutApiTest:23` | `bootstrapAndAuth()`(me web)后 me(web)再登 | authed 已用完,靠顺序绿 | 改 cli 槽 |
| 5 | `ConcurrentPutHammerApiTest:53` | 同 #4 | 同 #4 | 改 cli 槽 |
| 6 | `MemberAuthFoundationApiTest:118` | me(web) 改密重登后又 web 登一次(断言用户名) | freshToken(web) 已占槽,靠顺序不撞 | 改 cli 槽 |
| 7 | `MemberAuthFoundationApiTest:149` | `bootstrapAndAuth()`后 me(web)再登(断言 token 非空) | authed(web) 已占槽,靠顺序不撞 | 改 cli 槽 |
| 8 | `ProjectAuthzApiTest:477/506` | 重置后 xiaoli01(web) 连登两次(477 token 丢弃) | 靠顺序绿 | 合并为一次(477 声明 `li`,506 复用) |
| 9 | `MemberAdminApiTest:225/257` | 禁用前 dev2 web;复职后 dev2 web 再登 | 旧 token 已因 disabled 失效,二次登录即“复职可登”被测语义 | 保留(加注释) |

保留项(非二次 web):`AbstractApiTest:136` `bootstrapAndAuth`(每测试 me 首登)、`AuthApiTest:52`(唯一登录)、`FavoriteApiTest:112`/`GroupWorkflowApiTest:191`(bee 首登,与 me 不同成员)、`ItemOpsAuthzApiTest:43`/`MemberAdminApiTest:31,38`/`MemberAuthFoundationApiTest:29`/`ProjectAuthzApiTest:43`(helper,每个造出成员每测试首登一次)、`AuthApiTest:180`(前置 `bootstrapAndAuth` 的 web token 未用,无二次 web)。规则落 `docs/agent/testing.md`。
## 7. As-built — YPJ-371 member_token 生命周期(2026-12-05)

- §3 承诺的 updated_at 兑现(V80;实现时丢失的列补上,登录 UPSERT 刷新,created_at 保持首次注册语义)。表结构以 V79+V80 合并态为准,`tokenFor` 改单条原子 UPSERT(`ON CONFLICT (member_id, client_type) DO UPDATE RETURNING`),读-改-写竞窗消除。
- §4 fail-open 三路径决策显式化(见 §4 节),单测三条钉住(`JwtAuthFilterUnitTest`,spec 0245 As-built 详录)。

## 8. 增量 — YPJ-369 被踢会话可感知(2026-12-09,用户拍板方案 A)

**契约(加法变更)**:401 错误体的 `code` 细分。被单点规则踢出的请求返回 `{"code":"SESSION_REPLACED","message":"该账号已在别处登录"}`,其余未认证仍 `{"code":"UNAUTHORIZED","message":"未认证"}`。不新增响应头/字段;老客户端不认新 code = 行为不变(裸跳登录页),无破坏。

实现:`JwtAuthFilter` 在 `singleSessionOk` 不通过时 `request.setAttribute("authRejectReason","session-replaced")`;`SecurityConfig` entry point 读该 attribute 决定 code/message(单点开关关闭时永不出现)。前端 `api()` 401 分支读响应体 code → `session-replaced` 跳 `/login?reason=session-replaced`,其余照旧;登录页新增该 reason 文案。CLI(YPJ-370)同认 code。

验收增量:e2e 两处登录 → 旧处操作落带 reason 的登录页并见提示(非裸 `/login`)。

### As-built(2026-12-09)

- 后端:`JwtAuthFilter` 把 `singleSessionOk` 从短路条件提出来,失败置 `request.setAttribute("authRejectReason","session-replaced")` 且**不置身份**;`SecurityConfig` entry point 读该 attribute 输出 `SESSION_REPLACED`/`UNAUTHORIZED` 两码。开关 `single-session-enabled=false` 时该 attribute 永不出现(8082/CI e2e 保持关,契约由集成守)。
- 前端:`api()` 401 分支 `res.clone().json()` 读 code,`SESSION_REPLACED` → `/login?reason=session-replaced`,其余裸跳;登录页 reason 分流 + `t.login.sessionReplaced` 文案外置。
- 测试:集成 `AuthApiTest` 新增 1 例(被顶掉 401 code=SESSION_REPLACED + 无 token 仍 UNAUTHORIZED,真 jti 被顶路径);前端 `api.test.ts` 新增 1 例(**红→绿实锤**:旧码该例红),mock `jsonRes` 补 `clone()` 同构;e2e `auth.spec` 新增 1 例——**句柄级偏差**:8082 后端 `YANGZHOU_AUTH_n_ENABLED=false`(spec 0240 §4 既定,e2e 多 client 共存),真两次登录产不出该 code,故 e2e 用路由拦截 401 覆盖**消费侧**(落 `/login?reason=session-replaced` + 提示可见),"产出侧"由 integrationTest 守。全量:vitest 890 绿;ratio 13.86;format/tsc 绿;api.http 增补一条(旧 token 401 code 二选一断言)。

### As-built — YPJ-370 CLI 侧(2026-12-09)

- `ApiClient.json()` 401 分支读响应体 `code`,`unauthorizedMessage(server, code)` 分两说:被顶掉 → 「会话已在别处登录,本地会话已作废;请重新 yz login --server <URL>」,其余 → 「会话已失效或不存在;请重新 …」。**不静默重登**(会把对方踢掉,票面明令)。
- 单测 `ApiClientAuthMessageTest` 两例(两分支 + 都含重登指引);红→绿探针实锤(把函数体退回单串 → 2 例红)。`yz` usage 的 login 行补「同端新登录会踢掉旧会话」。cli 全量 28 绿 + ktlint 绿。
