# backend 信息泄露审计报告(2026-12-11)

> 性质:**只读审计**,未修改任何代码、未运行测试。范围:`backend/api` 全部 controller/service、`security`/`error`/`general`、`persistence` 关键查询、`cli` 会话存储、`application*.yml`、`infra/compose`。对照 AGENTS.md 与 spec 0177(多用户授权矩阵)、spec 0240(单点登录)。
>
> 结论先行:按"端点 + 成因"去重,**共 39 处:33 处信息泄露 + 6 处越权写(H13/H14 同时具备泄露面,按高危计)**;其中**高危 14 处、中危 5 处、低危/设计取舍 16 处**。最该先修的三件:① 改密接口明文密码进日志;② 一批跨项目读端点完全没有项目门;③ GitHub PAT 治理端点无门 + PAT 明文落库 + 分支创建无门。

---

## 1. 审计方法

1. 全量枚举 `backend/api/src/main/kotlin/yangzhou/api/business/**/*Controller.kt` 的 `@*Mapping`,逐端点核对 controller/service 两层的 `requireMember`/`requireEditor`/`requireAdmin`/`requireEditorAnywhere`/`requirePoolEditor` 调用。
2. 精读安全链:`SecurityConfig`、`JwtAuthFilter`、`JwtService`、`GlobalExceptionHandler`、`AccessLogFilter`、`ProjectGuard`、`AdminGuard`。
3. 核对持久层查询是否带成员/项目过滤:`SearchRepository`、`MetricsRepository`、`ProjectDeletionRepository`。
4. 检查密钥/凭据落点:`application*.yml`、`infra/compose/*`、CLI `SessionStore`、GitHub PAT 存取。
5. 与 `docs/review/backend-review-report.md`、`backend-review-r2.md` 对照,区分"已修/未修/新发现"。

---

## 2. 高危(14 处,任意低权限登录用户即可利用)

| # | 位置 | 泄露内容 | 证据 |
|---|---|---|---|
| H1 | `general/AccessLogFilter.kt:93` + `member/MemberController.kt:217` | **改密请求体明文进 INFO 日志**。脱敏用精确键名匹配,`oldPassword`/`newPassword` 不在 deny-list(只有 `password`),`PUT /api/members/me/password` 的新旧密码原样落日志 | `SENSITIVE = setOf("password","token","secret","githubtoken","authorization","apikey")`;`if (name.lowercase() in SENSITIVE)` 精确匹配 |
| H2 | `recyclebin/RecycleBinController.kt:20` → `item/ItemService.kt:1174` | `GET /api/recycle-bin` **无项目门**,返回全库所有项目软删 item 的标题、项目名、删除时间 | `recycleBin()` 直接 `findByDeletedAtIsNotNull...`,无 guard |
| H3 | `standup/StandupController.kt:16` → `standup/StandupService.kt:31` | `GET /api/standup?member=<任意UUID>` **无门**,返回任意成员跨全部项目的名下 item 标题/状态/阻塞情况 | `member` 参数直接查库;`memberService.current()` 只在缺参时用 |
| H4 | `search/SearchService.kt:17` + `persistence/.../Repositories.kt:840` | `GET /api/search?q=` **跨项目搜索**,返回 item 标题/描述/编号/状态,无成员过滤 | SQL 仅 `JOIN project`,无 `project_member` 条件 |
| H5 | `dashboard/DashboardService.kt:46` | `GET /api/dashboard` **跨项目**,返回所有未归档项目的活跃 sprint 名、进行中 milestone 名/目标日 | `projects.findAll()` 直接聚合 |
| H6 | `metrics/MetricsController.kt`(10 个端点) | `GET /api/projects/{key}/metrics/*` **任意项目可读**,含成员姓名、负载、吞吐、周期、燃尽等 | `MetricsService` 0 处 guard;`MetricsRepository` 仅按 `p.key` 查 |
| H7 | `feasibility/FeasibilityController.kt`(3 个端点) | `GET /projects/{key}/feasibility`、`/shortfall`、`/items/{id}/feasibility` **无门**,跨项目返回 item 标题/需求等级/技能差距 | `FeasibilityService` 0 处 guard;`/shortfall` 遍历 `projects.findAll()` |
| H8 | `candidate/CandidateController.kt:18` → `candidate/CandidateService.kt:38` | `GET /api/items/{id}/candidates` **无门**,返回候选成员姓名 + 每人技能等级/差距(`actual`/`delta`) | 只校验 item 存在,不校验调用者是否在该项目 |
| H9 | `member/MemberController.kt:135` | `GET /api/members/{id}/capabilities` **无门**,任意成员的技能自评等级可读;矩阵行 3b 明确 viewer ✗ | `listCapabilities` 直接 `capabilityService.listFor(...)` |
| H10 | `github/GithubCommitController.kt:18` | `GET /api/items/{id}/commits` **无门**,返回私有仓库提交 message/author/url(还会落到 `item_commit_snapshot`) | `GithubCommitService` 0 处 guard |
| H11 | `github/GithubConfigController.kt:37,58` | `GET /projects/{key}/repos`、`/workflow-rules` **无门**,泄露私有仓库名(owner/repo)与事件映射 | 读方法无 `requireMember/requireEditor` |
| H12 | `application.yml:34-35` + `infra/compose/docker-compose.yaml:15-16` | **S3 默认凭据 `rustfsadmin/rustfsadmin` 公开在仓库**;prod compose 只注入 JWT/DB,未覆盖附件密钥 → 生产很可能仍用默认凭据;rustfs 9000/9001 端口对外映射 | `YANGZHOU_ATTACHMENT_ACCESS_KEY:rustfsadmin` 默认值;`prod.env.example` 只列 JWT/DB |
| H13 | `github/GithubBranchController.kt:24` → `github/GithubBranchService.kt` | `POST /api/items/{id}/branches` **无门**,任意登录用户可用 workspace PAT 在任意挂载仓库(含私有仓库)创建分支——外部写副作用 + 泄露仓库名 | `createBranch` 无 `requireMember`/`requireEditor` |
| H14 | `github/GithubConfigController.kt:23-33` | `GET/PUT/DELETE /api/workspace/github-token` **无门**:任意用户可读 PAT 尾 4 位、覆盖或清空 workspace PAT(覆盖=可让后端改用攻击者 PAT;清空=集成 DoS) | 三个方法均无 guard |

> H2–H11 都是 spec 0177 矩阵行 6/7/8(项目私有可见性)未覆盖的"聚合/只读"切片。项目列表和单项目直访已经做对了(`visibleProjectObjectIds()` / `requireMember`),所以这些端点属于明显漏网,不是设计选择。

---

## 3. 中危(5 处)

| # | 位置 | 泄露内容 | 说明 |
|---|---|---|---|
| M1 | `Workspace.githubToken`(`github/GithubConfigService.kt:51`) | **GitHub PAT 明文落库** | 已知项(第一轮 review S1),仍未加密;拖库即得 PAT,且 PAT 具备建分支写权限 |
| M2 | `project/ProjectController.kt:54` → `project/ProjectService.kt` `deletionPreview` | `GET /projects/{key}/deletion-preview` **无门**,任意项目名 + item/group/milestone/view/status/member 计数 | 也是存在性 oracle |
| M3 | `invite/InviteService.kt:63` | 邀请 token 放 **URL query**(`$origin/register?token=...`) | 浏览器历史、反代/网关 access log、Referer 都可能留存;token 虽一次性+7 天,仍是经典泄露面 |
| M4 | `auth/AuthService.kt:70-82` | 登录**时序侧信道 + 状态差异**:用户名不存在时跳过 BCrypt,可枚举用户名;密码正确后 disabled 返回"账号已禁用" | 低权限外部攻击者可用 |
| M5 | 全局 | **无登录速率限制/锁定** | 已知项(S5);配合 M4 可在线爆破 |

---

## 4. 低危 / 设计取舍(16 处)

| # | 位置 | 说明 |
|---|---|---|
| L1 | `cli/SessionStore.kt:47` | CLI token 明文写 `~/.yangzhou/sessions/*.json`,未设 600/DPAPI;本机其他用户可读(已知 S7) |
| L2 | `general/AccessLogFilter.kt` | 写请求 body 除凭据外**全量入日志**(item 描述、评论、工时备注),日志成为业务数据副本;若日志外发即泄露 |
| L3 | `favorite/FavoriteService.kt:28` | `PUT /projects/{key}/favorite` 无门,可用项目 key 探测项目存在性并拿到名称 |
| L4 | `view/ViewService.kt` `requireContext` | `/projects/{key}/views` 无项目门;视图本身按 creator 私有,跨用户不泄露,但可在无权项目下建视图 |
| L5 | `security/JwtService.kt` | 默认 JWT secret 提交在仓库;非 dev/test profile 已 fail-fast,但误用 dev profile 起服务仍可伪造 token |
| L6 | `backend/script/api.http`、`infra/compose/docker-compose.yaml`、`docs/review/audit-screenshots/_capture.cjs` | 测试密码 `secret123`/`secret`、rustfs 默认凭据入库;低(测试/本地) |
| L7 | `auth/AuthController.kt` bootstrap | 409 vs 201 可探测是否已初始化 |
| L8 | `auth/AuthService.kt` register | 409 可探测用户名/显示名占用(需有效邀请,低) |
| L9 | `github/GithubWebhookController.kt` | 403 vs 202 可探测 webhook secret 是否配置 |
| L10 | `security/SecurityConfig.kt:33-34` | `/scalar/**`、`/v3/api-docs/**` permitAll,全 API schema 公开(已知 S6) |
| L11 | `general/VersionController.kt` | `/api/version` permitAll,泄露版本标签(健康检查依赖) |
| L12 | `error/GlobalExceptionHandler.kt:66-70` | `IllegalArgumentException` 原样返回 `e.message`,可能带解析细节/用户输入反射 |
| L13 | 各 service 异常文案 | `项目不存在:$key`、`属性:$attr`、`仓库:$repo` 等回显用户输入(低,反射) |
| L14 | `attachment/AttachmentService.kt` / `S3ObjectStorage.kt` | presigned URL 含 access key ID,10 分钟有效;附件无病毒扫描 |
| L15 | `github/GithubWebhookController.kt` | `workspaces.findAll().firstOrNull()?.githubToken` 取第一个 workspace 的 PAT;单 workspace 无影响,多 workspace 会串用 |
| L16 | `attachment/AttachmentService.kt` | 附件类型仅靠扩展名白名单 + 客户端声明的 contentType,无内容校验/AV 扫描 |

---

## 5. 纯越权写(4 处,不直接泄露但同级风险)

| # | 位置 | 问题 |
|---|---|---|
| W1 | `project/ProjectController.kt:48` → `project/ProjectService.kt` `updateSettings` | **任意登录用户可改任意项目设置**(工作日历、release/milestone 开关、估算默认值);`requireEditor` 完全缺失 |
| W2 | `team/TeamController.kt:24-51` | 任意用户可建/改/删 team、加/移成员 |
| W3 | `member/MemberController.kt:117` | 任意用户可改他人 `lastProjectKey` |
| W4 | `feasibility/FeasibilityController.kt:21` | 任意用户可触发 `POST /projects/{key}/recompute` |

> H13/H14 已计入高危(§2),不在此重复计数。

---

## 6. 端点守卫矩阵(全量)

图例:✅ 有门且语义正确;⚠️ 有门但语义需确认;❌ 无门;`—` 公开端点(设计如此)。

| Controller | 端点组 | 守卫 | 结论 |
|---|---|---|---|
| Auth | `/auth/bootstrap`、`/auth/login`、`/auth/register` | `—` | 公开(注册需邀请 token) |
| GithubWebhook | `/github/webhook` | `—` | 公开(HMAC 常量时间比较) |
| Version | `/version` | `—` | 公开(L11) |
| Attachment | `/items/{id}/attachments` CRUD | service `requireMember(item.projectObjectId)` | ✅ |
| Attribute | `/attributes` GET | 登录即可(workspace 词表) | ✅(设计) |
| Attribute | `/attributes` 写 | `requireAdmin` | ✅ |
| Capability | `/capabilities` | self | ✅ |
| Checklist | `/items/{id}/checklist`、`/checklist/{id}` | service guards | ✅ |
| Comment | `/items/{id}/comments`、`/comments/{id}` | service guards | ✅ |
| Dependency | `/items/{id}/dependencies`、`/dependencies/{id}` | service guards | ✅ |
| Relation | `/items/{id}/relations`、`/relations/{id}` | service guards | ✅ |
| Favorite | `/favorites` | self + 可见性过滤 | ✅ |
| Favorite | `/projects/{key}/favorite` PUT/DELETE | 无 | ❌ L3 |
| GithubBranch | `/items/{id}/git-refs`、`/items/{id}/branches` | 无 | ❌ H13 |
| GithubCommit | `/items/{id}/commits` | 无 | ❌ H10 |
| GithubConfig | `/workspace/github-token` GET/PUT/DELETE | 无 | ❌ H14 |
| GithubConfig | `/projects/{key}/repos` GET | 无 | ❌ H11 |
| GithubConfig | `/projects/{key}/repos` POST/DELETE | `requireEditor` | ✅ |
| GithubConfig | `/projects/{key}/workflow-rules` GET | 无 | ❌ H11 |
| GithubConfig | `/projects/{key}/workflow-rules` PUT | `requireEditor` | ✅ |
| Invite | `/projects/{key}/invites` POST/GET/DELETE | `requireEditor` | ✅ |
| Invite | `/auth/register` | `—` | 公开(邀请 token) |
| Item | 全部 item 端点 | controller/service guards | ✅ |
| ItemGroup | 全部 group 端点 | controller 读门 + service 写门 | ✅ |
| ItemType | `/projects/{key}/item-types` | 读 `requireMember` / 写 `requireEditor` | ✅ |
| Member | `/members/me`、`/members/me/password`、`/members/me/last-project` | self | ✅ |
| Member | `/members` GET | `requireEditorAnywhere` | ✅ |
| Member | `/members` POST、`/members/{id}/credentials`、`/status`、`/admin`、DELETE | `requireAdmin` | ✅ |
| Member | `/members/{id}/last-project` PUT | 无 | ❌ W3 |
| Member | `/members/{id}/github-username` PUT | `requireSelfOrPoolEditor` | ✅ |
| Member | `/members/{id}/capabilities` GET | 无 | ❌ H9 |
| Member | `/members/{id}/capabilities` PUT/DELETE | `requireSelfOrPoolEditor` | ✅ |
| Metrics | `/projects/{key}/metrics/*`(10 个) | 无 | ❌ H6 |
| Milestone | 全部 milestone 端点 | `requireMember` / `requireEditor` | ✅ |
| Notification | `/notifications*` | self(recipient 过滤) | ✅ |
| Project | `/projects` POST | `requireEditorAnywhere` | ✅ |
| Project | `/projects` GET | `visibleProjectObjectIds()` | ✅ |
| Project | `/projects/{key}` GET、`/gantt`、`/export.xlsx` | `requireMember` | ✅ |
| Project | `/projects/{key}` DELETE | `requireAdmin` | ✅ |
| Project | `/projects/{key}/settings` PATCH | 无 | ❌ W1 |
| Project | `/projects/{key}/deletion-preview` GET | 无 | ❌ M2 |
| ProjectMember | `/projects/{key}/members*` | `requireEditor` | ✅ |
| RecycleBin | `/recycle-bin` GET | 无 | ❌ H2 |
| RecycleBin | `/{itemId}/restore`、`/{itemId}` DELETE | `requireEditor` | ✅ |
| Release | 全部 release 端点 | `requireMember` / `requireEditor` | ✅ |
| Search | `/search` | 无 | ❌ H4 |
| Standup | `/standup` | 无 | ❌ H3 |
| Team | `/teams*` | 无 | ❌ W2 |
| TimeEntry | 全部 time-entry 端点 | `requireMember` / `ownEntry` | ✅ |
| View | `/projects/{key}/views*` | 无项目门 | ⚠️ L4 |
| Workflow | `/projects/{key}/statuses`、`/transitions` | `requireEditor` / `requireMember` | ✅ |

---

## 7. 根因

1. **守卫分散在 controller 与 service 两层**,spec 0177 §3.2 要求"全端点清单逐端点标门",但没有自动化兜底;新切片(dashboard/standup/search/metrics/feasibility/candidate/recycle-bin/team/github-config)上线时未回填。
2. **读端点默认"登录即可"**,而矩阵行 6/7/8 要求"项目可见性 = 有行才可见";聚合类端点最容易被漏。
3. **日志脱敏是精确键名 deny-list**,新增 `oldPassword`/`newPassword` 这类字段名即失效。
4. **默认凭据/密钥走"开发默认值"**,prod 只覆盖了 DB/JWT,附件存储没覆盖。

---

## 8. 修复建议(按优先级)

### P0(建议今天)

1. **改日志脱敏**(H1):`AccessLogFilter` 改为 `SENSITIVE.any { name.lowercase().contains(it) }`,并补 `oldpassword`/`newpassword`/`passwordhash`/`accesstoken`/`refreshtoken`/`clientsecret`/`invitetoken`/`privatekey`;对 `/members/me/password` 直接不记 body。随后 grep 现有 `backend/*.log`,凡出现过的密码立即轮换。
2. **给 H2–H11 加门**:
   - 单项目资源:`projectGuard.requireMember/requireEditor`;
   - workspace 聚合(search/dashboard/shortfall/metrics):按 `visibleProjectObjectIds()` 过滤,或 admin-only;
   - `standup?member=` 只允许本人或 admin;
   - `members/{id}/capabilities` 读:本人 ∨ 池交集 editor(与写门对齐)。
3. **GitHub 治理面**(H13/H14):`/workspace/github-token` 三端点 + `/items/{id}/branches` 加 admin/项目门;`PATCH /projects/{key}/settings` 加 `requireEditor`。
4. **附件凭据**(H12):prod 强制 `YANGZHOU_ATTACHMENT_ACCESS_KEY/SECRET_KEY`(缺失 fail-fast,与 DB/JWT 同规);`docker-compose.yaml` 的 rustfs 改随机密钥;确认 9000/9001 是否只绑本机。

### P1(本周)

5. PAT 加密落库(密钥走 env)或至少最小 fine-grained scope + 文档声明威胁模型(M1)。
6. 邀请 token 改 URL fragment(`/register#token=...`)或一次性 POST 兑换;TTL 缩短(M3)。
7. 登录恒定时间(用户不存在也跑一次 BCrypt)+ 禁用账号文案与密码错误统一;加速率限制(M4/M5)。
8. `/v3/api-docs`、`/scalar`、`/api/version` 按 profile 收紧(prod 关闭或鉴权;健康检查可换独立端点)(L10/L11)。
9. `IllegalArgumentException` 映射通用 400,详情只进日志(L12)。

### P2

10. CLI token 文件 600/DPAPI(L1);team/last-project/recompute 加门(W2–W4);清理仓库内测试凭据(L6)。
11. **加"端点守卫架构测试"**:扫描所有 `@*Mapping`,断言每个端点要么在公开白名单(bootstrap/login/webhook/version/docs),要么调用 guard——防止下次新增切片再漏。

---

## 9. 验证方法(仅打 8082 test 实例,按环境红线)

```bash
TOKEN=<低权限账号的token>
BASE=http://localhost:8082

# 跨项目读
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/recycle-bin
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/standup?member=<其他成员UUID>"
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/search?q=测试"
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/dashboard
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/projects/OTHER-KEY/metrics/workload
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/projects/OTHER-KEY/repos
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/workspace/github-token

# 越权写
curl -s -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  $BASE/api/items/<UUID>/branches -d '{"repoId":"<UUID>","baseBranch":"main","name":"pwn"}'
```

预期:当前都会 200;修复后应 403/404。

---

## 10. 与既有 review 的对照

`docs/review/backend-review-report.md` / `backend-review-r2.md` 已记录的部分,当前状态:

- ✅ **已修**:JWT 默认密钥 fail-fast(`JwtService` init)、500 兜底(`GlobalExceptionHandler` catch-all + `include-message: never`)、通知按收件人过滤、`ProjectGuard`/`AdminGuard` 三级守卫、项目列表可见性过滤、webhook 常量时间比较(`MessageDigest.isEqual`)。
- ⚠️ **仍未修**:S1 PAT 明文落库、S5 无限流、S6 docs 公开、S7 CLI token 明文。
- 🔴 **新发现**:第一轮认为"访问日志脱敏做得好",但 `oldPassword`/`newPassword` 是精确键名漏网;第一轮 B1/B2 的全局授权问题大部分已由 spec 0177 修复,但 10 个跨项目读端点漏网。

---

## 11. 拆票(已建票,2026-12-11)

> 按仓库规矩:父票 + 子票;一子票一分支一 PR;建票必带预估;agent 建票默认 Backlog;功能/行为变更票先立 spec(`docs/spec/0281`)。以下为实际建票结果。

### 父票

| 建议标题 | 类 | 预估 | 说明 |
|---|---|---|---|
| 安全收口:backend 信息泄露与越权治理(审计 2026-12-11) | C | 0h(父票) | 挂本报告;子票全 Done 则父票 Done |

### 子票

| # | 建议标题 | 类 | 预估 | 范围 | spec |
|---|---|---|---|---|---|
| T1 | 安全:改密日志明文脱敏 | C/P0 | 2h | H1:AccessLogFilter 改 contains 匹配 + 补键;`/members/me/password` 不记 body;grep/轮换 | 0281 §3.1 |
| T2 | 安全:项目级读端点补门 | C/P0 | 4h | H6/H7/H8/H10/H11/M2:metrics ×10、feasibility ×3、candidates、commits、repos/rules、deletion-preview | 0281 §3.2 |
| T3 | 安全:聚合读按可见性过滤 | C/P0 | 6h | H2/H3/H4/H5/L3:recycle-bin、standup?member、search、dashboard、favorite | 0281 §3.3 |
| T4 | 安全:成员能力读门 | C/P0 | 1h | H9:`/members/{id}/capabilities` 对齐写门 | 0281 §3.4 |
| T5 | 安全:GitHub 治理端点补门 | C/P0 | 3h | H13/H14:token 三端点、branch create、repos/rules 读 | 0281 §3.5 |
| T6 | 安全:项目设置/团队/last-project/recompute 补门 | C/P0 | 3h | W1–W4 | 0281 §3.6 |
| T7 | 安全:附件默认凭据收口 | C/P0 | 2h | H12:prod env fail-fast + compose 随机密钥 + 端口绑定 | 0281 §3.7 |
| T8 | 安全:PAT 加密落库(需决策) | C/P1 | 6h | M1:密钥管理方案待拍板(env key/KMS/接受风险+最小 scope) | 0281 §3.5 |
| T9 | 安全:邀请 token 改 fragment/POST | C/P1 | 3h | M3 | 0281 §3.8 |
| T10 | 安全:登录枚举与限流 | C/P1 | 4h | M4/M5 | 0281 §3.9 |
| T11 | 安全:文档/版本/错误信息收紧 | C/P1 | 2h | L10/L11/L12/L13 | 0281 §3.10 |
| T12 | 安全:端点守卫架构测试 | A/P0 | 3h | 新增:扫描 `@*Mapping` 断言公开白名单或 guard,防回归 | 0281 §3.12 |
| T13 | 安全:CLI token 权限 + 清理测试凭据 | A/P2 | 2h | L1/L6 | 0281 §3.11 |

合计:P0 24h / P1 15h / P2 2h,共 41h(粗估,以建票时复核为准)。可合并/可砍项:T4 可并入 T2;T13 可并入 T11;T8 需先拍板再排。

### 实际建票(2026-12-11)

| 计划 | 实际票号 | 状态 | 预估 |
|---|---|---|---|
| 父票 | **YPJ-440** | To Do(Backlog,未挂 sprint) | —(容器) |
| T1 | **YPJ-441** | To Do(Backlog) | 2h |
| T2 | **YPJ-442** | To Do(Backlog) | 4h |
| T3 | **YPJ-443** | To Do(Backlog) | 6h |
| T4 | **YPJ-444** | To Do(Backlog) | 1h |
| T5 | **YPJ-445** | To Do(Backlog) | 3h |
| T6 | **YPJ-446** | To Do(Backlog) | 3h |
| T7 | **YPJ-447** | To Do(Backlog) | 2h |
| T8 | **YPJ-448** | To Do(Backlog) | 6h |
| T9 | **YPJ-449** | To Do(Backlog) | 3h |
| T10 | **YPJ-450** | To Do(Backlog) | 4h |
| T11 | **YPJ-451** | To Do(Backlog) | 2h |
| T12 | **YPJ-452** | To Do(Backlog) | 3h |
| T13 | **YPJ-453** | To Do(Backlog) | 2h |

### 需要用户拍板的开放决策

1. **PAT 加密方案**:env 对称密钥 / KMS / 暂不加密但最小 scope + 文档声明?
2. **API docs 策略**:prod 关闭 `/v3/api-docs` + `/scalar`,还是登录可见?
3. **邀请 token 传递**:URL fragment 还是 POST 兑换页?
4. **`standup?member=` 权限**:仅本人 ∨ admin,还是池交集 editor 也可?
5. **workspace 聚合端点**:按可见性过滤(保留功能)还是 admin-only(更严)?
6. **限流**:现在做(登录 + 敏感写)还是等部署暴露面确定后再做?

---

## 12. 证据索引(file:line)

- H1:`backend/api/src/main/kotlin/yangzhou/api/general/AccessLogFilter.kt:78,93`;`.../business/member/MemberController.kt:106-110,217-221`
- H2:`.../business/recyclebin/RecycleBinController.kt:20`;`.../business/item/ItemService.kt:1174`
- H3:`.../business/standup/StandupController.kt:16-21`;`.../business/standup/StandupService.kt:31-36`
- H4:`.../business/search/SearchService.kt:17-19`;`.../persistence/repository/Repositories.kt:840-852`
- H5:`.../business/dashboard/DashboardService.kt:46-60`
- H6:`.../business/metrics/MetricsController.kt`(全端点);`.../business/metrics/MetricsService.kt`(0 guard)
- H7:`.../business/feasibility/FeasibilityController.kt`(全端点);`.../business/feasibility/FeasibilityService.kt`(0 guard)
- H8:`.../business/candidate/CandidateController.kt:18-24`;`.../business/candidate/CandidateService.kt:38-70`
- H9:`.../business/member/MemberController.kt:135-137`
- H10:`.../business/github/GithubCommitController.kt:18-25`
- H11:`.../business/github/GithubConfigController.kt:37-40,58-61`
- H12:`backend/api/src/main/resources/application.yml:34-35`;`infra/compose/docker-compose.yaml:15-16`;`infra/compose/prod.env.example`
- H13:`.../business/github/GithubBranchController.kt:24-27`;`.../business/github/GithubBranchService.kt`(createBranch 无 guard)
- H14:`.../business/github/GithubConfigController.kt:23-33`;`.../business/github/GithubConfigService.kt:45-65`
- M1:`.../business/github/GithubConfigService.kt:51`;`.../persistence/Entities.kt`(`Workspace.githubToken`)
- M2:`.../business/project/ProjectController.kt:54-56`;`.../business/project/ProjectService.kt` `deletionPreview`
- M3:`.../business/invite/InviteService.kt:63`
- M4:`.../business/auth/AuthService.kt:70-82`
- L1:`.../cli/SessionStore.kt:47`
- L10:`.../security/SecurityConfig.kt:26-35`
- L12:`.../error/GlobalExceptionHandler.kt:66-70`

---

*本报告为只读审计;修复项以 spec 0281 与实际建票为准。*
