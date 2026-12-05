# 0244 — YPJ-368 黑名单同秒竞窗 fail-closed(`>` 改 `>=`,方案 A)

> 来源:YPJ-368 票面(2026-12-05 用户拍板方案 A,三选一;A70 第 4 次复现后立项)。预估 1h。

## 一、需求(范围)

`JwtAuthFilter.blacklisted()` 的黑名单时间比较为截秒**严格大于**(`kickSecond.isAfter(tokenIssuedAt)`),同秒内 revocation 落库后旧 token 仍可通过——即 CI e2e 假红 A70 签名(`toHaveURL(/\/login/)` 实值 `/`)的根因,已 4 次复现(台账 `docs/planning/问题处理记录.md`)。

用户拍板**方案 A fail-closed**:同秒即拒,宁可误拒不放行。

验收(沿票面):

- [ ] JwtAuthFilter 比较 `>=`,同秒 revocation 后旧 token 401
- [ ] 单测覆盖同秒边界(先红后绿)
- [ ] spec 0177 §4.3 语义段修订与本实现一致
- [ ] gradle build + integrationTest 绿

**非目标**:不动黑名单 TTL/事件表(0177 §4.3);不动单点 jti 逻辑(0240);不引入毫秒精度比较(截秒语义保留,只改比较符即可闭合竞窗)。

**票面勘误(请复核)**:票面验收项「spec 0238 As-built」系笔误——0238 是 YPJ-169 Playwright CI 镜像票的 spec,与本票无关;As-built 落本文件,0177 修订见下。

## 二、详细设计

| 位置 | 改法 |
|---|---|
| `JwtAuthFilter.blacklisted()` | `kickSecond.isAfter(tokenIssuedAt)` → `!kickSecond.isBefore(tokenIssuedAt)`(语义 `>=`);KDoc 同步改写:同秒即拒(fail-closed);踢出后**下一秒起**重登的新 token 仍放行,不自锁到行过期(30d) |
| `JwtAuthFilterUnitTest` | 现有「同秒重登——踢出秒等于签发秒,放行」翻转为「同秒踢出——拒」;先红(旧码)后绿;顺手按 YPJ-361 方法级 `@Nested` 迁移此文件(doFilterInternal / blacklisted / singleSessionOk 三组) |
| `docs/spec/0177` §4.3 | 黑名单语义段补比较精度规则(同秒即拒,fail-closed),与实现一致 |

否决备选:

- 毫秒精度比较:黑名单 `created_at` 微秒精度 vs token iat 秒精度,需动 token claims,面大不值。
- 保留 1s 窗 + e2e 重试掩盖:竞窗仍在,A70 已 4 次复现,否决。

## 三、手工测试用例

落档 `docs/testing/manual-cases/2026-12-05-YPJ-368.md`(api.http @ 8082):改密踢登后旧 token 复用 → 401;重登 → 200。同秒边界由单测确定性钉住(手工无法稳定造同秒竞窗)。

## As-built

(完工后补)
