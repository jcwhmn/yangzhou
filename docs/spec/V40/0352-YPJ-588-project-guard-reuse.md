# 0352 — YPJ-588 ProjectGuard 复用请求属性 + LookupCache(消灭每请求重复 member/project 直查)

> 2026-12-19 立项(V40 性能二轮 P0,剧本 `docs/planning/2026-12-19-V40-性能二轮-排期.md`;来源 `docs/planning/2026-12-19-性能优化review.md` §4-P0 3 + `docs/planning/2026-12-19-数据库读取审计.md` §1-#13、§6-P0)。
> 前序:YPJ-574(spec 0340)已建 `LookupCache` 与「JWT filter 写请求属性」两侧,本票是把 guard 这一侧接上。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | `ProjectGuard` 的四道门(`requireMember` / `requireEditor` / `requireEditorAnywhere` / `requirePoolEditor`)与 `isEditor`;凡受项目级保护的业务端点全部经过 |
| **数据面** | 无迁移、无 schema、无数据改写;纯代码 |
| **视图** | 无 |
| **可观测面** | 无新事件。效果 = 每个受保护请求从「1 次 member 直查 + 1 次 project 直查」降为 0 次(同请求内) |
| **反向操作** | revert 本票 commit 即完全回退(无状态残留;缓存条目 30/60s 自然过期) |
| **鉴权语义** | **不变**:admin 直通、404 先于 403、403 文案、判定矩阵一律照旧(spec 0177 §5) |

## 1. 目的与范围

**做**:
1. `ProjectGuard.currentMember()` 优先读请求属性 `yangzhou.member`(`JwtAuthFilter` 已写入,`MemberService.current()` 的既有模式),缺省回退 `lookupCache.memberByObjectId(...)`。
2. 四门里现存的直查仓库全部收口到 `LookupCache`:`requireMember(UUID)`、`requireEditor(key)`、`requireEditor(UUID)`。为 `byObjectId` 新增缓存项 `projectByObjectId`,`project` 缓存名内以 `id:` 前缀与既有 `projectByKey` 共名共存;写侧逐出改为按实体逐出(键 + id 两把,见 §4)。
3. 单测覆盖「有属性 / 无属性」两路径,并以 `verify(exactly = 0)` 断言仓库未被调用。

**非目标**:
- 不改鉴权语义、文案、404/403 顺序,不动判定矩阵。
- 不动 `JwtAuthFilter`(成员缓存永不进 filter,`disabled` 即时生效纪律 spec 0340 §4)。
- 不合并 `ProjectGuard.visibleProjectObjectIds()` 与 `ProjectService.visibleProjectObjectIds()` 的双实现(属体验票)。
- 不新增/不改缓存 TTL(`application.yml` 现役 `member=30s` / `project=60s`)。
- 不扩大缓存覆盖面(`projects.findAllById` 等聚合读路径保持原样)。

## 2. 术语

- **请求属性**:`HttpServletRequest#setAttribute`(非 Spring request scope bean),`JwtAuthFilter` 验签后写 `yangzhou.member`;同请求内任意组件可取,生命周期 = 一次 HTTP 请求。
- **缓存门面**:`LookupCache` 是本项目唯一允许直接碰 Spring `CacheManager` 的组件(spec 0340 §3);业务与 guard 只经它的方法。
- **双键同名缓存**:同一个 Caffeine 缓存(名 `project`)里放两种 key —— `"PAG"`(byKey)与 `"id:<UUID>"`(byObjectId),逐出须两把一起清,否则残留一半。

## 3. 现状实锤(2026-12-19 20:2x,main tip `76120774` 读码)

| 位置 | 现状 | 缺口 |
|---|---|---|
| `ProjectGuard.kt:35-38` `requireMember(key)` | 已走 `lookupCache.projectByKey` | 574 已修,无需动 |
| `ProjectGuard.kt:40-43` `requireMember(objectId)` | `projects.findByObjectId` 直查 | 每请求 1 次多余查库 |
| `ProjectGuard.kt:57-60` `requireEditor(key)` | `projects.findByKey` 直查 | 绕过缓存(与上面同源方法的写法不一致) |
| `ProjectGuard.kt:62-65` `requireEditor(objectId)` | `projects.findByObjectId` 直查 | 同第 2 行 |
| `ProjectGuard.kt:121-130` `currentMember()` | `members.findByObjectId` 直查 | 每请求 1 次多余查库;而 `MemberService.kt:104-112` 已会复用属性 |
| `LookupCache.kt:32-36` | 有 `memberByObjectId`、`projectByKey` | 缺 `projectByObjectId` |
| `LookupCache.kt:67` `evictProject(key)` | 只按 key 逐出;调用点 `ProjectService.kt:299`、`FeasibilityService.kt:166` | `id:` 键加入后,两处更新只逐一半 → 见 §4 |
| `JwtAuthFilter.kt:59` | `request.setAttribute("yangzhou.member", member)` | 已就绪,guard 没接 |

量级(per review §4-P0 3):一页 12 个业务 GET ≈ 24 条多余 SQL 归零(同请求首查后)。

## 4. 修法

1. `ProjectGuard.currentMember()`:
   ```kotlin
   (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request?.let { req ->
       (req.getAttribute("yangzhou.member") as? Member)?.let { return it }
   }
   // 缺省:同 MemberService.current() 的缓存回退
   ```
   随后从 principal 解析 objectId(异常类型/文案保持 `ForbiddenException(MESSAGE_ACCESS)` 不变),缺省改走 `lookupCache.memberByObjectId`。
   **异常类型差异须保持**:`MemberService.current()` 抛 `NotFoundException("成员不存在")`,guard 抛 `ForbiddenException("无权访问该项目")` —— 不改。
2. `LookupCache` 增 `projectByObjectId(objectId)`,`@Cacheable(cacheNames = ["project"], key = "'id:' + #objectId")`。
3. 逐出改按实体:`evictProject(project: Project)` 同时清 `project.key` 与 `"id:" + objectId`;两处调用点改传实体(`ProjectService.kt:299` 传 `saved`,`FeasibilityService.kt:166` 传 `project`)。
   *为何必须成对清*:只清 key 会让 `byObjectId` 命中 60s 前的旧行 —— 对守卫无害(只用 `objectId`/`id`),但缓存里留着与被逐出项矛盾的副本,下一次 `byKey` 再查又回填,状态可观测地不一致。
4. guard 三处直查改缓存调用,判定逻辑与文案一字不动。

## 5. 验证用例矩阵

**单测(`ProjectGuardUnitTest`,mockk;沿用既有「LookupCache → 仓库」镜像 stub,尤须补 `memberByObjectId` / `projectByObjectId` 两条 answers 以免既有用例全线破)**:

| # | 用例 | 断言 |
|---|---|---|
| 1 | 请求属性有 `yangzhou.member`,走 `requireMember(projectObjectId)` | `verify(exactly = 0) { membersRepo.findByObjectId(any()) }`,判定结果不变(成员 200 / 非成员 403) |
| 2 | 无请求属性、有缓存 | `verify(exactly = 0) { membersRepo.findByObjectId(any()) }`,且 `lookupCache.memberByObjectId` 被调用 |
| 3 | 无请求属性、缓存 miss(成员不存在) | 仍 `ForbiddenException`(语义不变) |
| 4 | `requireEditor(key)` / `requireMember(objectId)` | `verify(exactly = 0) { projects.findByKey(...)/findByObjectId(...) }` |
| 5 | 既有 267 行矩阵用例 | 全绿(404 先于 403、admin 直通、403 文案、空 role 行、`id == null`) |

**集成 / 票面清单**:
- `api.http`:非成员访问项目 403 / 项目不存在 404(与改前同)。
- `e2e:web/e2e/board.spec.ts`、`e2e:web/e2e/member.spec.ts`(按票面清单;解析器只保留最后一条 e2e,见 §6)。
- 手工:yz 会话(项目成员)与一次性非成员 token 各打 `/projects/{key}/board` → 200 / 403。

## 6. 开放决策与已知限制

1. **缓存时效残差**:项目写后 ≤60s 内,`byObjectId` 副本与 `byKey` 一致(两把成对清),故无矛盾;但**项目物理删除**(`ProjectService.delete`)目前不逐出任何项目缓存 —— 574 遗留给 TTL 兜底,本票不扩范围。表现:删除后 ≤60s 内守卫仍放行,后续取项目 404,无数据泄漏。
2. **属性优先的边界**:属性里的 `Member` 是 filter 当次查库结果(不带缓存),故在 guard 侧复用不会读到比 filter 更旧的成员行;反过来,`disabled` 变更即时生效纪律不受缓存影响。
3. **验证清单歧义(按现状实现行为读法,供人复核)**:票面列了 `e2e:board.spec.ts` 与 `e2e:member.spec.ts` 两条,但 `checklist.mjs` 的 `parseChecklist` 只保留**最后一条** e2e(单值字段)。本票按解析器行为落地:保留 `board.spec.ts` 一条(守卫主路径),并在票面注释里标注另一条被覆盖;若需两条都跑,须先改解析器(超出本票范围)。
4. 缓存命中率依赖 `maximumSize`: `project=200`、`member=500`,现役项目数与成员数远低于此,无需调整。
