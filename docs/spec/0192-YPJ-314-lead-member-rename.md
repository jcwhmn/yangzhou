# spec 0192 — YPJ-314 角色命名重定义 editor→lead / viewer→member

> 票:YPJ-314(task,V34,3h)· 来源:YPJ-308/309 验收(2026-11-29 用户提出)
> 用户设计约束(2026-11-30):**角色名不 hardcoded,由 enum 单点定义**——改名只动定义点 + 迁移,不散改字面量。

## 0. 契约变更与数据迁移(置顶)

**本票 = 已发布语义变更(spec 0177 矩阵的取值改名),按宪法不可逆级,先过目后编码。**

### 契约变更(API wire 值)

| 位置 | 现值 | 新值 | 说明 |
|---|---|---|---|
| `PUT /api/members/{id}/role` body `role` | `editor` / `viewer` / `member` | **`lead`**(授)/ **`member`**(收回=降回池) | `editor`/`viewer` 请求 → 400;`viewer` 授予能力**删除**(member 不再可授予) |
| 池列表 `MemberDto.role` | `editor`/`viewer`/`member` | `lead` / `member` | `member` = 池基础(无角色行),仅计算值不落库 |
| whoami `projectRoles[].role` | `editor`/`viewer` | `lead` | admin 行仍不进 projectRoles(布尔 `admin` 承载,不变) |

- API 形状不变(同端点同字段),只改取值域。
- CLI 核实:backend/cli 零角色引用(rg 实锤),无需同步。

### 数据迁移(V75,数据变更列明归人)

```sql
-- ① 改名:editor 行原位改 lead(行数不变,uk_member_role_assignment 不受影响)
update member_role set role = 'lead' where role = 'editor';
-- ② viewer 行删除:viewer→member = 基础权限,不落库;这些人降回池成员
--    安全性:setRole 授角色前置校验「成员在池」(ProjectMemberService 实锤),viewer 行必伴池行,删行不掉池
delete from member_role where role = 'viewer';
-- ③ CHECK 对齐 enum(admin 不变;member 刻意不可落库)
alter table member_role drop constraint ck_member_role_scope;
alter table member_role add constraint ck_member_role_scope check (
    (role = 'admin' and project_id is null)
    or (role = 'lead' and project_id is not null)
);
```

**影响面(需你确认)**:现库所有 viewer 行将被删除,持有人降回池成员(item 级作业权不变,失去的是本就不该有的「viewer 行」本身——语义 0177 已定 viewer=item 级全操作=池成员待遇,故无实际权限损失)。dev/prod 各跑一次。

### 不立 ADR

改名不改语义、不改权限归属(0177 矩阵行文不动),单点 enum 化属既有宪法定式(枚举 = Kotlin enum + VARCHAR + CHECK)的补齐——不立 ADR,本 spec 记录即可。

## 1. 需求

### 范围

- 角色取值改名:admin 不变(workspace 级);editor→**lead**;viewer→**member**(项目级,= 池成员基础权限,**不再可授予、不落库**)。
- 角色取值单点定义:新增 Kotlin enum,所有后端主代码引用 enum,消灭散落字面量;前端收敛到单一镜像文件。
- 面板按钮收敛:去掉「授 viewer」,只剩「授 lead」/「收回 lead」。
- 同步:后端测试 ×4 文件、api.http、e2e N6/N7、0177 矩阵标注、词汇表、entities.puml。

### 非目标

- 不动 admin;不改池语义(池 = 合法指派范围);不改 0177 权限归属;不动虚拟成员 Q19(恒 member 不进 role)。

## 2. 详细设计(文件级修改计划)

### 单点定义(persistence/Entities.kt)

```kotlin
/** 角色取值唯一定义点(YPJ-314):wire 值即 value;MEMBER=池基础,计算值,CHECK 刻意拒绝落库。 */
enum class Role(val value: String) {
    ADMIN("admin"),      // workspace 级(project_id null)
    LEAD("lead"),        // 项目级授予角色
    MEMBER("member"),    // 项目级基础=池;永不落库
}
```

- `MemberRole` 实体 `role: String` **不变**(无 converter、无 name 映射,存量行小写 wire 值兼容);companion 三常量 `ROLE_ADMIN/ROLE_EDITOR/ROLE_VIEWER` 删除。
- 主代码一律 `Role.X.value`。否决备选:①enum 直接作实体字段+converter——引入 name/value 映射机制,存量行还得改写大小写,机器多过收益;②保持 companion 常量只改值——不满足「enum 定义」的单点语义,常量非枚举无穷举;③DB lookup 表 / PG native enum——ALTER TYPE 痛 + FK 过重,弃。
- 命名冲突消解(handoff 遗留):原方案 `ROLE_VIEWER→"member"` 与 Member 实体撞名——enum `Role.MEMBER` 与实体 `Member` 天然异名;`ProjectMemberService.ROLE_POOL = "member"` 常量删除,由 `Role.MEMBER` 承接。

### 后端修改(引用点全量,rg 实锤)

| 文件 | 改动 |
|---|---|
| `persistence/Entities.kt` | 新增 `enum class Role`;删 companion 三常量 |
| `api/guard/ProjectGuard.kt` | 四门 `hasProjectRole` 引用改 `Role.LEAD.value`(行 48/65/72/79/89:含 editor-anywhere 建项目门) |
| `api/business/projectmember/ProjectMemberService.kt` | 删 `ROLE_POOL`;`setRole` 校验 `role ∈ {lead, member}`,报错文案「role 只能是 lead 或 member」;池列表/lastProjectRole 过滤改 lead |
| `api/business/member/MemberService.kt` | setAdmin/最后 admin 守卫 `ROLE_ADMIN` → `Role.ADMIN.value`(349/351/354) |
| `api/business/auth/AuthService.kt` | bootstrap admin 行(54) |
| `api/business/project/ProjectService.kt` | 建项目创建者入 role 行(153)→ lead |
| `persistence/repository/Repositories.kt` | 仅注释提及常量,顺手改字 |
| 新迁移 `V75__member_role_lead_rename.sql` | §0 迁移三段 |

### 前端修改(镜像单点)

| 文件 | 改动 |
|---|---|
| `web/lib/roles.ts` **新** | `export const Role = { admin: "admin", lead: "lead", member: "member" } as const` + `RoleValue` 联合类型——前端唯一 wire 值镜像;组件只 import,不再写字面量 |
| `web/components/ProjectMembersPanel.tsx` | role 类型改 `RoleValue`;chip:lead=primary / member=default;按钮收敛(见 §3);`setRole(m.memberId, Role.lead)` |
| `web/app/p/[key]/layout.tsx` | `canManage` 判定 → `Role.lead` |
| `web/app/page.tsx` | `canCreate` 判定 → `Role.lead` |
| `web/lib/texts.ts` | `roleEditor/roleViewer/grantEditor/grantViewer` → `roleLead/roleMember/grantLead/revokeLead`;行 266 提示文案「授予 editor / viewer 前先把成员加入池」→「授予 lead 前先把成员加入池」 |

### 测试同步

| 文件 | 改动 |
|---|---|
| `MemberServiceUnitTest.kt`(1)/ `ProjectServiceUnitTest.kt`(2) | 字面量 → 新值 |
| `ProjectAuthzApiTest.kt`(15)/ `ItemOpsAuthzApiTest.kt`(2) | editor→lead;viewer 授予用例改为「member 收回」路径 + 新增负例 `{"role":"viewer"}` → 400 |
| `backend/script/api.http` | 授 editor 段 → lead;授 viewer 段改收回路径;whoami/pool 断言同步;补 viewer 负例 |
| `web/e2e/auth.spec.ts`(N6/N7,10 处) | editor→lead、viewer→member 文案与断言;「授 viewer」按钮相关步骤删除 |

### 文档同步

- `docs/spec/0177-…md` §2 矩阵:列头 editor/viewer → lead/member,节首加一行改名标注(2026-11-30 YPJ-314,语义不变);正文行文不逐条改写。
- 词汇表 `D:\obsidian\projects\yangzhou\CONTEXT.md`:0177 新增的授权术语 admin/editor/viewer 改 admin/lead/member。
- `docs/architecture/entities.puml`:MemberRole note `role ∈ {admin,editor,viewer}` → `{admin,lead}`(member 不落库);改 Flyway schema → 同步 entities.puml(宪法)。
- DOMAIN.md:角色只在 RBAC defer 段概念性提及,无取值名,不动。

## 3. 前端操作流程(状态×动作真值表)+ 示意图

池面板每行(适用前提:viewer→member 后行状态只有三种;workspace admin 在面板中不特显,行状态=member):

| 行状态 | chip | 可见按钮 | 点击后 | 后端效果 |
|---|---|---|---|---|
| 虚拟成员(恒 member,Q19) | member(默认色) | 无 | — | —(Q19 不变) |
| 真人 member(仅池行) | member(默认色) | **授 lead** | setRole(memberId, lead) | upsert lead 行;行状态变 lead |
| 真人 lead(有 lead 行) | lead(primary) | **收回 lead** | setRole(memberId, member) | 删 lead 行;行状态变 member |

```text
┌─ 项目成员 ──────────────────────────────────────────────┐
│  成员            角色            操作                     │
│  ────────────────────────────────────────────────       │
│  Jcwhmn ●        [lead]          [收回 lead]              │
│  Li              [member]        [授 lead]                │
│  Wang(虚拟)     [member]        —                        │
│                                                                  │
│  未配置池:全 workspace 成员可被指派。……授予 lead 前    │
│  先把成员加入池。                                        │
└──────────────────────────────────────────────────────────┘
```

## 4. 手工测试用例(供 build/debug 阶段)

前置:V75 迁移跑过后(8081 dev 或 8082 test 重建);面板进入任一项目成员面板。

1. **授 lead**:池内真人 member 行 → 授 lead → chip 变 lead(primary),whoami `projectRoles[0].role == "lead"`。
2. **收回 lead**:lead 行 → 收回 lead → chip 回 member;池内该成员仍可见(item 级作业权不变)。
3. **无授 viewer**:member 行操作列只有「授 lead」一个按钮;lead 行只有「收回 lead」。
4. **虚拟成员**:恒 member 无按钮(Q19)。
5. **建项目即管**:admin 建新项目 → 创建者 whoami 含该项目 lead 行。
6. **旧值拒绝**:API 直调 `PUT /api/members/{id}/role {"role":"editor"}` → 400;`{"role":"viewer"}` → 400。
7. **迁移验证**(直查库):迁移后 `select role, count(*) from member_role group by role` → 只剩 admin/lead;原 viewer 持有人池行仍在。
8. **admin 不变**:workspace admin 布尔、admin 行(project_id null)不受影响。

## 5. 验收标准

- [ ] spec + 契约变更/数据迁移已过目(本文件)
- [ ] gradle build + integrationTest 绿
- [ ] 全量 e2e 绿(8082 重建容器跑新 jar)
- [ ] 手测 §4 八条过
- [ ] api.http / 词汇表 / 0177 矩阵 / entities.puml 同步
- [ ] dev/prod 迁移各跑一次(归人)

## 6. 开放决策清单

无待拍板项。实现层自决(可逆,已在 §2 列明):enum 名 `Role` 落 persistence(对齐 MemberStatus 先例)、前端镜像文件 `web/lib/roles.ts`、0177 矩阵改列头+标注(不逐行重写)。

## 7. As-built(2026-11-30 实施后补)

- 按 §2 落地,无架构偏离;新增建号弹窗文案 `acctGrantEditor`→「授予 lead」(spec 遗漏的用户可见文案,实施时补上)。
- **A65 事故与修复**:V75 原顺序(update→drop)被旧 CHECK 行级拒绝——撤约束必须先于 DML;Testcontainers 全新库零角色行走 UPDATE 空匹配假绿(364 全绿),共享 yangzhou_test 残留数据启动即炸。修复后 Flyway 应用成功,台账 A65。
- 验证:gradle build 绿;integrationTest 364/0/0(修复后文件重跑);全量 e2e 149/149(8082 新 jar);残留扫描:主代码/前端零字面量,旧值 editor/viewer 仅存于两处 400 负例断言。
- 未动:grantEditor 请求字段名(契约面,留专门票,代码已加 shortcut 注释);CLI(零角色引用);guard 方法名 requireEditor/isEditor(内部名,不涉 wire,未改)。
- 待归人:手测 §4 八条;dev/prod 迁移各跑一次(V75 已在共享 yangzhou_test 留存数据上验证通过)。
