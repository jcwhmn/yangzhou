# 0364 — YPJ-597 AdminGuard 复用请求属性 + 定向 exists(消灭每受护请求 2 条 member/role 直查)

> 2026-12-20 立项(V40「最后一轮」性能,来源二轮 review `docs/planning/2026-12-20-二轮review与DB优化方案.md` §2)。
> 前序:YPJ-574(spec 0340)建请求属性与缓存门面;YPJ-588(spec 0352)接 `ProjectGuard` 侧;本票接 `AdminGuard` 这一半(同族收官)。

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| **入口** | `AdminGuard.isAdmin()` 与 `isAdminMember()`(private);调用面 = `ProjectGuard` 四门 admin 兜底 + `MemberService`(whoami/改密前置)+ `ProjectService`/`StandupService`/`ProjectMemberService` 侧 |
| **数据面** | 无迁移、无 schema、无数据改写;纯代码(`MemberRoleRepository` 加一个 `@Query` 派生判定) |
| **视图** | 无 |
| **可观测面** | 无新事件。效果 = 每个受保护请求从「1 次 member 直查 + 1 次角色全量行拉取」降为「0 + 1 条定向 exists」 |
| **反向操作** | revert 本票 commit 即完全回退(无状态残留,无缓存条目) |
| **鉴权语义** | **不变**:admin/非 admin/无角色行三态、403 文案、`requireAdmin` 抛错行为、`countWorkspaceAdmins`/`workspaceAdminMemberIds` 语义一律照旧(spec 0177 §5) |

## 1. 目的与范围

**做**:
1. `isAdmin()` 的成员来源改「优先读请求属性 `yangzhou.member`(spec 0340 §3.3 模式,`JwtAuthFilter` 已写入),缺省回退直查 `members.findByObjectId`」——与 `MemberService.current()`、`ProjectGuard.currentMember()` 同源。**成员不进缓存**(disabled 即时生效纪律,spec 0340 §4)。
2. `isAdminMember()` 改**定向 exists**:`MemberRoleRepository` 新增 `@Query` 布尔判定 `role = 'admin' and project_id is null`(范式:0340 §3.4 的 `existsAnyRole`),替掉「`findByMemberId` 拉全量角色行 + 内存 `any{}`」。
3. `AdminGuardUnitTest` 增补:有请求属性时 `members` 仓库 `verify(exactly = 0)`、exists 判定恰好 1 次;无属性回退路径不回归;admin/非 admin/无角色行三态不变。

**非目标**:
- 不改任何鉴权语义、文案、`requireAdmin` 抛错行为;不动 `countWorkspaceAdmins`/`workspaceAdminMemberIds`(它们是批量读,与单请求判定无关)。
- 不动 `JwtAuthFilter`;不给成员加缓存。
- 不动 `ProjectGuard`(588 已完成);与 YPJ-590(批量 N+1)不重叠。

## 2. 术语

- **请求属性**:`HttpServletRequest#setAttribute("yangzhou.member", member)`,`JwtAuthFilter` 验签通过后写入;生命周期 = 一次 HTTP 请求。
- **定向 exists**:SQL 端 `select count(*) > 0 where …`,常量行数,不随成员角色数量线性。

## 3. 现状实锤(2026-12-20,main tip `2eefa655` 读码 + YPJ-588 手测)

| 位置 | 现状 | 缺口 |
|---|---|---|
| `AdminGuard.kt:22-26` | `members.findByObjectId(objectId)` 每调用直查 | 与请求属性不同源;同请求重复直查 |
| `AdminGuard.kt:42-44` | `memberRoles.findByMemberId(member.id!!)` 拉全量行再内存 `any{}` | 行数随角色数线性;SQL 端可判 |
| dev traceId 实测(YPJ-588 交付后) | 403 路径每请求 7 条 SQL,其中 member select 2 条 = `JwtAuthFilter` 1 + `AdminGuard` 1,三次连打稳定 | 本票消掉 AdminGuard 侧,使 403 路径 ≤5 |

## 4. 设计

```kotlin
// AdminGuard
private fun currentMember(): Member? =
    (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)
        ?.request?.getAttribute("yangzhou.member") as? Member
    ?: currentMemberObjectId()?.let { members.findByObjectId(it) }

fun isAdmin(): Boolean = currentMember()?.let { isAdminMember(it) } ?: false

private fun isAdminMember(member: Member): Boolean =
    memberRoles.existsWorkspaceAdmin(member.id!!)
```

- `currentMemberObjectId()` 由「抛 403」改为「返回 null」:`isAdmin()` 是布尔判定(非断言),未认证语义本就是 `false`;403 只在 `requireAdmin()` 处抛(行为不变:`requireAdmin` 对未认证仍 403,因为 `isAdmin()==false`)。
- 仓库侧:

```kotlin
/** YPJ-597(spec 0364):workspace 级 admin 定向 exists,替代拉全量角色行内存过滤。 */
@Query("select count(*) > 0 from member_role where member_id = :memberId and role = 'admin' and project_id is null")
fun existsWorkspaceAdmin(memberId: Long): Boolean
```

  (role 字面量对齐 `Role.ADMIN.value`;若 ktlint/可读性偏好,可改 `:role` 参数传 `Role.ADMIN.value`——实现取参数化版本,与 `existsAnyRole` 同款。)

## 5. 验收标准

1. `AdminGuardUnitTest`:有请求属性 → `members` 0 次调用;`existsWorkspaceAdmin` 恰 1 次;无属性回退直查不回归;admin/项目级 admin/普通角色/无角色/成员不存在/未认证全分支行为与改前一致。
2. `gradle build` + `gradle integrationTest` 双绿(集成侧不改,既有 member/workspace 端点契约守住 403/200 矩阵)。
3. 手测:dev 按 traceId 统计 403 路径每请求 SQL 条数,7 → ≤5;成员目录页 admin 徽标与操作权限不变。

## 6. 开放决策清单

- 无。实现路径完全由票面预定(0340/0352 既有范式),无品味型两可。
