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

拍板前不实现;若拍 b,开独立小票。

## As-built

(完工后补)
