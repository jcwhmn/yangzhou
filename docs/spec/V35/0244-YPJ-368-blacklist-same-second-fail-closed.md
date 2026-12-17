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

**语义后果显要标注(方案 A 已拍板代价,影响三面)**:同秒误拒不只杀旧 token——踢出**同秒重登的新 token**(iat == 踢出秒)也被拒,用户重试(下一秒)即恢复。所有编码旧「同秒视为新」语义的测试/脚本同步更新(下表 ③④⑤);同秒边界断言只落单测(fixed clock 确定性),集成/e2e 只验越秒恢复路径。

| 位置 | 改法 |
|---|---|
| ① `JwtAuthFilter.blacklisted()` | `kickSecond.isAfter(tokenIssuedAt)` → `!kickSecond.isBefore(tokenIssuedAt)`(语义 `>=`);KDoc 同步改写:同秒即拒(fail-closed);踢出后**下一秒起**重登的新 token 仍放行,不自锁到行过期(30d) |
| ② `JwtAuthFilterUnitTest` | 现有「同秒重登——踢出秒等于签发秒,放行」翻转为「同秒踢出——拒」;先红(旧码)后绿;顺手按 YPJ-361 方法级 `@Nested` 迁移此文件(doFilterInternal / blacklisted / singleSessionOk 三组) |
| ③ `MemberAuthFoundationApiTest` / `ProjectAuthzApiTest` | 踢后重登前 `Thread.sleep(1100)` 越秒(旧前置 sleep 及「同秒视为新」注释删);旧 token 401 断言在 fail-closed 下变为恒确定性(iat ≤ 踢出秒恒成立) |
| ④ `backend/script/api.http` 改密节 | 负例前置(踢出后新签 token 存在同秒误拒,不可再用它鉴权);旧 token 401 改恒确定性断言(原「无法 sleep 断不了」限制消除,请求数 556→557);新密重登只断 login 200 |
| ⑤ `web/e2e/auth.spec.ts` 两处踢后重登 | `waitForTimeout(1100)` 越秒防御(同秒误拒会导致落 `/` 后被踢回 `/login`,与 A70 同源竞窗镜像) |
| ⑥ `docs/spec/0177` §4.3 | 黑名单语义段补比较精度规则(同秒即拒,fail-closed),与实现一致 |

否决备选:

- 毫秒精度比较:黑名单 `created_at` 微秒精度 vs token iat 秒精度,需动 token claims,面大不值。
- 保留 1s 窗 + e2e 重试掩盖:竞窗仍在,A70 已 4 次复现,否决。

## 三、手工测试用例

落档 `docs/testing/manual-cases/2026-12-05-YPJ-368.md`(api.http @ 8082):改密踢登后旧 token 复用 → 401;重登 → 200。同秒边界由单测确定性钉住(手工无法稳定造同秒竞窗)。

## As-built(2026-12-05)

- ① 实现:`5772ba73`,`!kickSecond.isBefore(tokenIssuedAt)` + KDoc 改写;② 单测先红后绿实锤:同秒用例对旧码红(其余 13 例绿)、新码 14/14 绿。
- ③④⑤ 同秒误拒连带面全量 adaptation:两条集成测试越秒重构、api.http 改密节重排(负例前置 + 旧 token 401 恒确定性断言,556→557)、e2e 两处踢后重登 `waitForTimeout(1100)`。台账 A89(`docs/planning/问题处理记录.md`)。
- 验证:`gradle build` 绿;全量 integrationTest 382 例绿(首跑红 2 例 = 本票语义连带面,修复后全绿);ktlint/prettier 净;api-http-lint 557 requests all separated。
- A70 签名(`toHaveURL(/\\/login/)` 实值 `/`)**已绝迹(2026-12-05 用户验收:e2e 全量 + api.http 557 实跑 + integrationTest 全过)**:旧 token 同秒存活窗口已闭合。
- 遗留:同秒重登误拒的 UX(用户重试即恢复)未做提示面,如需可感知语义归 YPJ-369(401 契约变更)一并考虑。
