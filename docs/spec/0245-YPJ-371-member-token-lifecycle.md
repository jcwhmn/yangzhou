# 0245 — YPJ-371 member_token 生命周期:updated_at + 原子 UPSERT + fail-open 显式化

> 来源:YPJ-371 票面(2026-12-05 YPJ-287 复盘 P2/P3)。预估 3h。

## 一、需求(范围)

- **A(时间戳语义)**:V79 只有 created_at,登录对同一行原地 UPDATE jti → 该列实为「首次登录时间」,不代表当前 jti 签发时刻(A88 排查即被误导:created_at 19:14:19 vs token iat 19:16:46);spec 0240 §3 本就承诺 updated_at,实现时丢失。
- **B(原子性)**:`AuthService.tokenFor` 读-改-写(find → copy/save)非原子,并发登录存在竞窗。
- **C(fail-open 显式化)**:`JwtAuthFilter` 三路径 fail-open(无 jti / 无 clientType / 无注册行)全放行且无测试钉住,spec 0240 §4 未显式标注决策。

**非目标**:cutover(存量无 jti token 按 iat 阈值强拒)**只评估不实现,需用户拍板**(§四);不动 JwtAuthFilter 链序;不动 TTL;不动黑名单(0244)。

验收(沿票面):

- [ ] 迁移 + Entities + 集成测试(重复登录后时间戳/jti 一致)
- [ ] 并发登录:两请求都 200,仅后写 token 有效
- [ ] fail-open 单测三条
- [ ] spec 0240 As-built 更新

## 二、详细设计

| 位置 | 改法 |
|---|---|
| `V80__member_token_updated_at.sql` | `alter table member_token add column updated_at timestamptz not null default now();` + 存量回填 `update member_token set updated_at = created_at`(存量行 jti 即首次签发,二者等值);无新约束 |
| `Entities.kt` MemberToken | 仿 Workspace(house 范式)加 `@LastModifiedDate var updatedAt`;UPSERT 路径由 SQL 供值,审计注解只兜普通 save |
| `Repositories.kt` MemberTokenRepository | 新 `upsertCurrentJti`:`INSERT … ON CONFLICT (member_id, client_type) DO UPDATE SET jti = excluded.jti, updated_at = now() RETURNING 全行`(native `@Query`,ADR-0004 唯一授权扩展点;冲突路径不覆盖 object_id/created_at,行身份保持;返回行供测试断言) |
| `AuthService.tokenFor` | 删读-改-写,改调 `upsertCurrentJti`;jti 仍 Kotlin 生成(object_id 同);`findByMemberIdAndClientType` 保留(JwtAuthFilter 在用) |
| `JwtAuthFilterUnitTest` | 补 fail-open 另两路径单测(无 clientType / 无注册行);无 jti 已有 |
| `AuthApiTest` 单点节 | ①重复登录:行数恒 1、created_at 不变、updated_at 跨登录推进、row jti == 新 token jti claim;②并发登录:双线程真并发 POST login(RANDOM_PORT + 原生 HttpClient + latch),两请求都 200、行数恒 1、row jti ∈ {J1, J2} 且仅与 row jti 相同者可鉴权 |
| `entities.puml` | member_token 块补 updated_at |
| `docs/spec/0240` §4 | fail-open 三路径决策显式化(替换「需用户复核」悬置问句) |

否决备选:created_at 改名 jti_issued_at——丢「首次注册」审计信息,且 spec 0240 §3 原承诺即 updated_at(与既有 spec 一致的读法);应用层锁/重试——不如 DB 原子语义。

## 三、手工测试用例

落档 `docs/testing/manual-cases/2026-12-05-YPJ-371.md`:api.http @ 8082 同 client 连登两次(新 token 可用、旧 token 401,既有节)+ 查库探针 updated_at > created_at。

## 四、cutover 评估(需用户拍板,不实现)

存量无 jti token(V79 前签发)在三路径 fail-open 下按 TTL 自然过期(web 8h / cli 30d)。可选 cutover:加配置 `yangzhou.auth.legacy-token-cutoff`(iat < 阈值 → 401),阈值取 V79 部署时刻,30d 尾巴立即闭合。

- **方案 a(不动,建议)**:PM prod 单账号,重登一次即完成事实 cutover;fail-open 尾巴无实际风险面;零代码。
- **方案 b(cutoff 配置)**:多账号/多实例部署时才有价值;+1 配置项 +1 过滤分支 + 测试。

**多用户影响评估(2026-12-05,答用户问)**:尾巴只触达 V79 前签发的存量代,按 TTL ≤30d 自灭(最迟 2027-01-04);将来企业化的新用户必然带 jti,三路径永不触达——方案 a 不留任何欠账。方案 b 的价值窗口同段 ≤30d,却留下永久配置项 + 全局失效分支,多用户下误配 = 全员踢登的脚枪。若企业上线时确需立即拒存量代,届时一行 fail-closed(`jti == null → 拒`)即可,且到时存量已为零。

拍板:**方案 a(不动)**(2026-12-05 用户拍板,多用户影响评估见上);本开放项关闭,不实现 cutoff。

## As-built(2026-12-05)

- V80__member_token_updated_at.sql:加列(默认 now())+ 回填 `update member_token set updated_at = created_at`;无新约束。Entities.kt 仿 Workspace 加 `@LastModifiedDate var updatedAt`(house 范式;UPSERT 路径由 SQL 供值,审计注解只兜普通 save,本仓已无 member_token 的 save() 调用点)。
- Repositories.kt `upsertCurrentJti`:native `@Query` INSERT..ON CONFLICT(member_id, client_type) DO UPDATE(jti + updated_at=now())RETURNING 全行;实勘修正:Spring Data JDBC 的 @Query 无 `nativeQuery` 参数(JDBC 注解本身就是原生 SQL,与 JPA 不同),首编即红去除。
- AuthService.tokenFor:读-改-写删,改单条 UPSERT;jti/object_id 仍 Kotlin 生成(object_id 冲突路径不覆盖,行身份保持)。
- fail-open 三路径单测钉住(JwtAuthFilterUnitTest:无 jti / 无 clientType / 无注册行,均显式标 spec 0240 §4);集成两新(重复登录行数恒一/created_at 不变/updated_at 推进/row jti 同步;双线程真并发 RANDOM_PORT,两 200、一行、仅后写 jti 有效)。实勘:行数断言须按 (member, client) 作用域——bootstrapOnly 自带 me 的 WEB 槽行。
- entities.puml 补 MemberToken(clientType/jti/updatedAt + 关系线;V79 漏同步,顺手补上)。
- 验证:build 绿;全量 integrationTest 384 例绿;ktlint 净。
- ~~开放项:cutover(§四)待用户拍板~~ → **已拍板方案 a(2026-12-05)**,不实现;验收:e2e 全量 + api.http 实跑 + integrationTest 全过(用户确认)。
