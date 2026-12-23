# Spec 0340 — YPJ-574 性能 P0-5:缓存基础设施(Spring Cache + Caffeine)+ 同请求 member 复用

> 来源:YPJ-574(V40,父票 YPJ-578;报告 §7 D3)。用户 2026-12-18 拍板:**先 Caffeine,但业务层只用 Spring Cache 抽象,将来转 Redis 只换 provider**。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无新增端点;命中缓存时 member/project/status 等读路径少查库,响应形状不变 |
| 数据面 | 零迁移、零 schema 变化;缓存是进程内易失副本,TTL 30s 上限兜底一致性 |
| 正确性红线 | 缓存只放**读多写少、以 objectId/key 为主键**的实体;**写路径一律 @CacheEvict**;权限相关(member_role)TTL 取下限 30s + 写即逐出 |
| 回退 | 关 `spring.cache.enabled`(或删配置)即全走原路径;无数据损失 |

## 1. 需求

### 1.1 范围

1. 引入 `spring-boot-starter-cache` + `caffeine` 依赖;`@EnableCaching` + `CaffeineCacheManager`(specPerCache TTL/上限,yml 外置)。
2. 缓存五类读模型(票面指定):member(按 objectId)、project(按 key)、member_role(按 memberId)、status(按 projectObjectId)、item_group_type(按 projectObjectId+level)。
3. 写路径主动 `@CacheEvict`(member 更新/禁用、project 更新、member_role 变更、status 变更、item_group_type 变更)。
4. 同请求 member 复用:JwtAuthFilter 校验通过后把 member 放 request attribute;`MemberService.current()` 优先读 attribute。
5. `ProjectGuard.hasProjectRole` 改 exists 定向查询(不再拉全量角色行内存过滤)。

### 1.2 非目标

- 不换 Redis(只保证可换:业务零 Caffeine API 依赖)。
- 不缓存 item/board 等高频写对象。
- 不做缓存指标暴露(归 YPJ-430 Actuator)。

## 2. 现状实锤(改前)

| 项 | 现状 | 位置 |
|---|---|---|
| 同请求 member 查询 | JwtAuthFilter 每请求 `members.findByObjectId(sub)` 一次;`MemberService.current()` 在 service 层**再查一次**;ProjectGuard.currentMember() 可能第三次 | `JwtAuthFilter.kt:47`、`MemberService.kt:100-105`、`ProjectGuard.kt:114` |
| `hasProjectRole` | `memberRoles.findByMemberId(member.id!!).any { ... }` — 拉该成员**全项目**角色行后内存过滤 | `ProjectGuard.kt:109-113` |
| 缓存依赖 | 无(spring-boot-starter-cache/Caffeine 均未引入;`rg -i caffeine` = 0) | `api/build.gradle.kts` |
| 写路径成员变更 | MemberService update/setStatus 等直 repo save | 同文件 |
| 搜索/列表读路径 | 每次 status/item_group_type 全量查(571 已把 board 读路径批量化,此处为余量) | 各 service |

## 3. 详细设计

### 3.1 依赖与装配

```kotlin
// api/build.gradle.kts 增:
implementation("org.springframework.boot:spring-boot-starter-cache")
implementation("com.github.ben-manes.caffeine:caffeine")
```

```kotlin
// config/CacheConfig.kt(@EnableCaching;CaffeineCacheManager 按 cache 名建 spec)
// cache 名即五类:member / project / member_role / status / item_group_type
```

```yaml
# application.yml
yangzhou:
  cache:
    specs:                      # Caffeine spec 字符串,键=缓存名,外置可调
      member: "maximumSize=500,expireAfterWrite=30s"
      project: "maximumSize=200,expireAfterWrite=60s"
      member_role: "maximumSize=500,expireAfterWrite=30s"
      status: "maximumSize=200,expireAfterWrite=60s"
      item_group_type: "maximumSize=200,expireAfterWrite=60s"
```

### 3.2 缓存点(读 = @Cacheable,写 = @CacheEvict)

| 缓存名 | key | @Cacheable 处 | @CacheEvict 处 |
|---|---|---|---|
| member | objectId | repository 侧薄 service 方法(供 filter/current 复用) | member 更新/状态变更/删除 |
| project | key | `findByKey` 收敛入口 | project 更新 |
| member_role | memberId | role 读取路径 | 角色授予/撤销/成员移出项目 |
| status | projectObjectId | status 列表读取 | status 增改/排序变更 |
| item_group_type | projectObjectId+level | 类型读取 | 类型增改 |

实现原则:**@Cacheable 打在薄 service 方法上,不直接打 repository**;返回不可变 data class(domain 实体),避共享可变态。

### 3.3 同请求 member 复用

- JwtAuthFilter 验签+active+非黑名单后:`request.setAttribute("yangzhou.member", member)`。
- `MemberService.current()` 先读 attribute,命中即返回;未命中(JWT 外入口)回退现路径。
- 不改 SecurityContext principal 语义(仍是 objectId 字符串)。

### 3.4 hasProjectRole 定向查询

```kotlin
// ProjectsRepository(或 MemberRoleRepository)加 @Query exists:
// existsByMemberIdAndProjectIdAndRoleIn(memberId, pid, roles)
```

语义不变:同成员同项目任一命中角色即 true;空角色数组行为与现 `any { }` 一致(false)。

### 3.5 一致性分析(为什么 30~60s TTL 是安全网)

- 所有被缓存对象均有写路径 @CacheEvict,正常流失效即时;TTL 只兜「逐出遗漏/进程间漂移」。
- 权限类(member、member_role)取 30s 下限:最坏情形 = 撤权后 30s 内旧权限仍生效,单进程内 @CacheEvict 已即时,该窗口只存在于多实例部署(现单实例,纯保险)。

## 4. 分支真值表

| 场景 | 行为 |
|---|---|
| 同请求第二次 current() | 命中 request attribute,0 查库 |
| member 被禁用 → 30s 内旧 JWT 打请求 | filter 实时查库路径未变,**禁用即时生效**(filter 不走缓存) |
| project 改名后立即 GET | 写路径 @CacheEvict 已逐出,读到新名 |
| 缓存击穿/冷启动 | 行为与现在一致(回源查库) |
| 撤销 lead 角色后立即越权操作 | @CacheEvict 即时;若逐出遗漏,30s TTL 兜底 |
| 换 Redis | 业务代码零改动,换 CacheManager + yml |

## 5. 验收标准 / 测试

- **单元**:current() attribute 复用(mock request);hasProjectRole exists 语义分支(命中/未命中/多角色)。
- **集成**:改 member 名后立即 GET 回读新名(逐出生效);改 project 后同 key 读新值;status 变更后列表即时反映。
- **回归**:build + integrationTest 全量绿;bootRun 启动无 CacheManager 装配错。
- **实测(手测)**:登录后连续打开看板/详情,对比报告 §8 基线的响应时间与 member/project 查询次数。

## 6. 手工测试用例(供 QA/manual)

- [ ] 登录后连续打开看板/详情,记录响应时间与 member/project 查询次数,对比报告 §8 基线
- [ ] 改成员名/禁用成员后,相关页面立即反映(不陈旧)
- [ ] 项目改名后看板/列表立即用新名
- [ ] 撤销某成员 lead 后,该成员立即失去对应操作权
- [ ] 搜索、通知、甘特功能回归正常(不涉缓存,但防装配回归)

## 7. 开放决策清单(需用户拍板)

| # | 问题 | 候选 | 建议 |
|---|---|---|---|
| **D1** | member_role 撤权最坏延迟 | ①@CacheEvict 即时 + 30s TTL 兜底 ②权限类完全不走缓存 | **①**——单实例下逐出已即时;若逐出遗漏,TTL 30s 是可接受上限;②丢掉主要收益(每请求 1-2 次 role 查询) |
| **D2** | @Cacheable 放置层 | ①薄 service 方法 ②直接打 repository | **①**——repository 是共享基础设施,缓存属业务决策;service 层是 ADR-0004 的唯一授权扩展面之外的合法业务层 |
| **D3** | TTL/上限外置粒度 | ①每缓存独立 yml 键(§3.1)②全局一套 spec | **①**——五类读写频度不同,member/status 明显更热;外置后调参不动代码 |

其余为设计细节,已按上表定:五类缓存名与 key、filter 不走缓存(禁用即时生效)、request attribute 键名 `yangzhou.member`。

## 8. As-built

- commit `a614cb46`:`spring-boot-starter-cache` + `caffeine` 依赖;`config/CacheConfig.kt`(五缓存名各自 Caffeine spec,yml 缺配置即 fail-fast);`cache/LookupCache.kt`(读 = @Cacheable,写 = evict*,共五类);`MemberService.current()` 优先读 request attribute(JwtAuthFilter 写入 `yangzhou.member`);`ProjectGuard.hasProjectRole` 改 `existsAnyRole` 定向 exists;写侧逐出接线在 MemberService(9 处)/ProjectService/WorkflowService/ProjectMemberService/ItemGroupService/FeasibilityService。
- **偏离 spec §3.2 一处(已批准范围内的实现微调)**:`item_group_type` 的 key 由「projectObjectId+level」拆成三把(`list:` / `key:` / `level:`),共用同一缓存名;逐出按缓存名整体 clear(条目少,不值逐键枚举)。原因:把三种读全改成整表扫描会破坏既有单测 stub 形状且丢按需查询语义。
- 测试:`CacheApiTest`(集成,4 例:member/project/groupType 写后立即回读 + 命中/回源等价);既有 10 个单测构造点同步补 `lookupCache`(mock 委托到原仓库 stub,断言零改动);`AbstractApiTest.cleanDatabase` 里 `clearAll()`——缓存按 key/memberId 键,测试复用 key 会跨用例串味。
- 验证(2026-12-19):`gradle :api:test` 绿;`gradle build` 绿;`gradle integrationTest` 全量绿(约 13 分钟);`api.http` 追加缓存逐出冒烟段。
- 未做:`hasProjectRole` 的 EXPLAIN 取证、`member` 缓存命中的响应时间实测——留手测(需 dev 容器 build 本分支)。

## 9. 验证清单

- [ ] manual test:登录后连续打开看板/详情,记录响应时间与 member/project 查询次数,对比报告 §8 基线
- [ ] manual test:改成员名/禁用成员后,相关页面立即反映(不陈旧)
- [ ] manual test:项目改名后看板/列表立即用新名
- [ ] manual test:撤销某成员 lead 后,该成员立即失去对应操作权
- [ ] api.http:YPJ-574 缓存逐出冒烟三段(改 github 用户名后 whoami 回读新值)
- [ ] e2e:web/e2e/auth.spec.ts
- [ ] e2e:web/e2e/board.spec.ts
