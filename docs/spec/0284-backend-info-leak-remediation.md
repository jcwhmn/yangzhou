# spec 0284 — backend 信息泄露与越权治理(安全收口)

> 来源:2026-12-11 只读审计 `docs/review/backend-info-leak-audit.md`(39 处:高危 14 / 中危 5 / 低危 16 / 纯越权写 4)。
> 父票:YPJ-440;子票:YPJ-441–453(V38 安全收口,planned)。
> 状态:已拍板(6 个开放决策按推荐执行,见 §6)。

---

## 1. 目的与范围

### 1.1 目的

在不改变既有业务语义的前提下,收口 backend 的信息泄露与越权面:

1. 凭据/敏感字段不落日志、不落 URL、不以明文长期存储;
2. 任意登录用户不能跨项目读取/写入他人项目数据;
3. 对外错误与文档端点不泄露内部实现细节。

### 1.2 范围

| 层 | 内容 |
|---|---|
| 日志 | `AccessLogFilter` 脱敏规则、改密端点 body 不落日志 |
| 授权 | 跨项目读端点补门、聚合读按可见性过滤、GitHub 治理面、越权写 |
| 凭据 | PAT 加密落库、附件默认凭据、邀请 token 传递、登录枚举/限流 |
| 文档/错误 | api-docs/scalar/version 按 profile、`IllegalArgumentException` 通用化 |
| 回归 | 端点守卫架构测试 |

### 1.3 不在范围

- 前端 i18n、视觉、业务功能变更;
- 多 workspace 支持(当前单 workspace);
- KMS/外部密钥管理(决策见 §6.1);
- 分布式限流(当前单实例)。

---

## 2. 术语

| 术语 | 含义 |
|---|---|
| H/M/L/W | 审计报告中的高危/中危/低危/纯越权写编号 |
| deny-list | 日志脱敏的敏感键名集合 |
| guard | `ProjectGuard`/`AdminGuard` 的 `requireMember`/`requireEditor`/`requireAdmin`/`requireEditorAnywhere`/`requirePoolEditor` |
| 可见性 | `ProjectService.visibleProjectObjectIds()`:admin=null(全量),其余=池行∪角色行 |
| PAT | workspace GitHub token(`Workspace.githubToken`) |
| 404 先于 403 | 项目不存在返回 404,存在但无权返回 403,避免存在性泄露 |

---

## 3. 数据语义

### 3.1 日志脱敏(YPJ-441)

`AccessLogFilter` 写请求 body 的脱敏规则:

- 键名匹配从**精确匹配**改为**包含匹配**(大小写不敏感):`name.lowercase().contains(key)`。
- deny-list 至少包含:
  `password`、`oldpassword`、`newpassword`、`passwordhash`、`token`、`accesstoken`、`refreshtoken`、`secret`、`clientsecret`、`githubtoken`、`authorization`、`apikey`、`invitetoken`、`privatekey`。
- 命中键名的值替换为 `"***"`,嵌套对象/数组递归处理。
- 非 JSON body 原样截断(保持现状),仍受 500 字符上限。
- **改密端点 `PUT /api/members/me/password` 不记录 body 段**(即使脱敏也不记),避免任何形式的密码入日志。

### 3.2 授权门(YPJ-442/443/444/445/446)

#### 3.2.1 项目级读门

以下端点必须加 `requireMember`(或按矩阵 `requireEditor`),非成员 403/404:

| 端点组 | 门 |
|---|---|
| `GET /projects/{key}/metrics/*`(10 个) | `requireMember(key)` |
| `GET /projects/{key}/feasibility`、`/items/{id}/feasibility`、`/shortfall` | `requireMember`;`/shortfall` 按可见性过滤 |
| `GET /items/{id}/candidates` | `requireMember(item.projectObjectId)` |
| `GET /items/{id}/commits` | `requireMember(item.projectObjectId)` |
| `GET /projects/{key}/repos`、`/workflow-rules` | `requireMember(key)` |
| `GET /projects/{key}/deletion-preview` | `requireMember(key)` |

#### 3.2.2 聚合读按可见性过滤

| 端点 | 规则 |
|---|---|
| `GET /recycle-bin` | 只返回可见项目的软删 item |
| `GET /standup?member=` | 仅本人 ∨ admin;其他 403/404 |
| `GET /search?q=` | 只返回可见项目的 item |
| `GET /dashboard` | `live` 只聚合可见项目 |
| `PUT /projects/{key}/favorite` | `requireMember(key)` |

#### 3.2.3 成员能力读门

`GET /members/{id}/capabilities`:本人 ∨ admin ∨ 池交集 editor(与写门 `requireSelfOrPoolEditor` 对齐)。

#### 3.2.4 GitHub 治理面

| 端点 | 门 |
|---|---|
| `GET/PUT/DELETE /workspace/github-token` | `requireAdmin()` |
| `POST /items/{id}/branches`、`/items/{id}/git-refs` | `requireMember(item.projectObjectId)` |
| `GET /projects/{key}/repos`、`/workflow-rules` | `requireMember(key)` |

#### 3.2.5 越权写

| 端点 | 门 |
|---|---|
| `PATCH /projects/{key}/settings` | `requireEditor(key)` |
| `/teams` 全部写端点 | `requireAdmin()`(team=workspace 级分组) |
| `PUT /members/{id}/last-project` | 本人 ∨ admin |
| `POST /projects/{key}/recompute` | `requireEditor(key)` |

#### 3.2.6 不变量

- 404 先于 403:项目不存在一律 404,不泄露存在性。
- admin 兜底单缝:业务代码不散落 admin 判断,一律走 guard。

### 3.3 PAT 加密落库(YPJ-448)

- `Workspace.githubToken` 存 `enc_v1:<base64>`;AES-GCM(或 ChaCha20-Poly1305),12 字节随机 nonce,密文含 tag。
- 密钥来源 `YANGZHOU_PAT_ENCRYPTION_KEY`(env);非 dev/test 缺失或等于内置默认值 → 启动失败。
- 新增 `pat_key_version` 列,支持轮换;解密失败给出可操作错误,不静默。
- 存量明文一次性迁移:启动时或一次性脚本加密;迁移完成前旧值不得被覆盖。
- PAT 权限降为 fine-grained 最小 scope(只读 + 必要写,只挂必要 repos)。

### 3.4 邀请 token(YPJ-449)

- 邀请链接从 `/register?token=...` 改为 `/register#token=...`(URL fragment,不进 HTTP 请求)。
- 前端 register 页从 `location.hash` 取 token,放入 `POST /api/auth/register` body;后端契约不变。
- `InviteService.VALIDITY` 从 7 天缩到 48 小时。
- 旧 `?token=` 链接给明确失效提示。

### 3.5 登录枚举与限流(YPJ-450;YPJ-467 扩展到其余凭据端点)

- 用户名不存在时也执行一次 BCrypt(固定 dummy hash),消除时序差。
- disabled 账号与密码错误统一文案(不区分到可利用)。
- 登录限流:单实例内存计数,按 IP+用户名 10 次/5 分钟;超限 429 + 通用文案。
- YPJ-467 扩展(同一 `RateLimiter`,桶常量集中一处):
  - `POST /api/auth/register`:按 IP 计**失败**(邀请无效/已用/过期/用户名或显示名占用)10 次/5 分钟——泄露的邀请 token 不能被拿来无限撞用户名;成功注册不计数(邀请本身已是一次性)。
  - `PUT /api/members/me/password`:按成员计**旧密码错误**10 次/5 分钟,超限 429(检查在 BCrypt 之前);成功改密清零。
  - `POST /api/projects/{key}/invites`:按 lead 计**每次创建**20 次/小时,超限 429 且不落库——防被劫持的 lead 会话批量刷邀请。
  - `POST /api/auth/bootstrap` 未加:已初始化即 409 且创建一次性(advisory 锁),限流无实际收益(票面列为低优先)。

### 3.6 文档/版本/错误(YPJ-451)

- `/v3/api-docs/**`、`/scalar/**`:dev/test 公开;prod 需登录。
- `/api/version`:保持 permitAll(健康检查依赖),只回版本号。
- `IllegalArgumentException` → 通用 400 文案,详情只进日志。
- 业务异常文案不回显内部 key/attr/repo(仅日志保留)。

### 3.7 附件默认凭据(YPJ-447)

- `application.yml` 去掉 `rustfsadmin/rustfsadmin` 生产默认值;非 dev/test 缺失 → fail-fast。
- `prod.env.example` 补 `YANGZHOU_ATTACHMENT_ACCESS_KEY/SECRET_KEY`。
- `docker-compose.yaml` 的 rustfs 改随机密钥(或 env 注入);9000/9001 只绑本机或明确接受。

### 3.8 守卫架构测试(YPJ-452)

- 扫描 `RequestMappingHandlerMapping` 全部 handler。
- 公开白名单:bootstrap/login/register/webhook/version/error/docs(按 profile)。
- 其余端点断言 controller 方法或 service 调用链出现 guard;失败输出未守卫端点清单。
- 纳入 `gradle check`。

### 3.9 已知语义(非缺陷,防误读;YPJ-469)

体检新发现 S3:**附件 presign 匿名可读**。这是 presign 模式的固有语义,不是越权缺陷——固化为书面语义,防止未来按「漏授权」误修。

**语义**

- 权限门只在**签发 URL** 这一步:`AttachmentService.downloadUrl` 先 `projectGuard.requireMember(item.projectObjectId)`(行 6/7:项目内成员可读),通过后才 `storage.presignGet(row.objectKey)`。
- 签发结果是带签名的 S3 URL。**S3 侧只验签名,不看登录态/Authorization 头**——TTL 内任何人(含未登录、匿名、第三方)持有该 URL 即可下载。
- 因此「拿到 URL 后的传播」不受我们控制;安全边界 = URL 的保密性 + TTL 长度。

**TTL 当前值与约束**

| 项 | 当前值 | 代码位置 |
|---|---|---|
| presign TTL(PUT 与 GET 共用) | **10 分钟** | `S3ObjectStorage.SIGN_TTL = Duration.ofMinutes(10)` |
| 对象 key 不可猜性 | `attachments/{uuid}/{filename}` | `AttachmentService.upload` 生成 |

- **TTL 即泄露窗口**:URL 若经日志/剪贴板/分享外泄,可下载时长 = TTL。
- **上限约束(建议,待复核)**:single-line 变更不得超出**60 分钟**;需更长必须走票评审。依据 = 上传/下载失败的重取成本仅是「重开一次详情页」,没有需要长 TTL 的正当场景。
- ⚠️ 该 60 分钟上限是本次文档化的**建议值,未经用户拍板**;当前实现 10 分钟远低于此,变更前请人复核。
- 缓解组合:bucket 保持私有 + 短 TTL + key 含 UUID(不可枚举)。三者任一失守才构成实际泄露路径。

**不要这样修**

- 不要给 presign GET 再套后端代理转发(字节经后端)——违背 YPJ-50「字节不经后端」的直传直取设计,且放大后端带宽/内存面。
- 不要在 URL 上加登录校验参数——presign 签名已固定,TTL 再校验无意义;要收紧就缩 TTL。

### 3.10 引用:单点会话兼容期

体检 S5「单点会话兼容期」的语义与结束后注记写在 spec **0240 §4**(YPJ-469 补记),不在本 spec 重复。

---

## 4. 分支真值表

### 4.1 日志键名脱敏

| 请求 body 键名 | 是否脱敏 | 说明 |
|---|---|---|
| `password` | ✅ | 精确/包含均命中 |
| `oldPassword`、`newPassword` | ✅ | 包含匹配修复的核心缺口 |
| `passwordHash` | ✅ | 包含匹配 |
| `token`、`accessToken`、`refreshToken` | ✅ | 包含匹配 |
| `secret`、`clientSecret`、`secretKey` | ✅ | 包含匹配 |
| `githubToken` | ✅ | 包含匹配 |
| `authorization`、`apiKey` | ✅ | 包含匹配 |
| `inviteToken`、`privateKey` | ✅ | 包含匹配 |
| `note`、`description`、`body`(评论) | ❌ | 业务内容,按现状记录(见审计 L2) |

### 4.2 端点 × 角色(摘要)

| 端点 | admin | lead | member(池) | 非成员/游客 |
|---|---|---|---|---|
| `GET /projects/{key}/metrics/*` | ✓ | ✓ | ✓ | 403/404 |
| `GET /projects/{key}/feasibility` | ✓ | ✓ | ✓ | 403/404 |
| `GET /items/{id}/candidates` | ✓ | ✓ | ✓(项目内) | 403/404 |
| `GET /items/{id}/commits` | ✓ | ✓ | ✓(项目内) | 403/404 |
| `GET /projects/{key}/repos` | ✓ | ✓ | ✓ | 403/404 |
| `GET /recycle-bin` | 全量 | 可见项目 | 可见项目 | 空/403 |
| `GET /search` | 全量 | 可见项目 | 可见项目 | 空/403 |
| `GET /standup?member=` | 任意 | 仅本人 | 仅本人 | 401 |
| `GET /workspace/github-token` | ✓ | 403 | 403 | 401 |
| `POST /items/{id}/branches` | ✓ | ✓(项目内) | ✓(项目内) | 403/404 |
| `PATCH /projects/{key}/settings` | ✓ | ✓ | 403 | 403/404 |
| `/teams` 写 | ✓ | 403 | 403 | 401 |

### 4.3 邀请 token 传递

| 场景 | 现状 | 目标 |
|---|---|---|
| 邀请链接 | `/register?token=...` | `/register#token=...` |
| 浏览器历史/Referer/代理日志 | 可见 token | 不可见(fragment 不进请求) |
| 注册请求 | body `token` | 不变 |
| TTL | 7 天 | 48 小时 |

---

## 5. 验收标准

### 5.1 通用

- [ ] `gradle test` 绿(新增/修改的单测覆盖每个行为分支)。
- [ ] `gradle integrationTest` 绿(关键路径:非成员 403/404、成员 200、日志无明文)。
- [ ] `gradle build` 绿;ktlint/format 通过。
- [ ] api.http 同步(改 REST API 必同步)。

### 5.2 分项

- [ ] YPJ-441:改密 body 不落日志;`oldPassword`/`newPassword` 单测红→绿;现有日志排查结论入票。
- [ ] YPJ-442/443/444/445/446:审计 §6 矩阵中的 ❌/⚠️ 全部变 ✅;非成员访问被拒。
- [ ] YPJ-447:prod 缺附件密钥启动失败;仓库内无生产默认凭据。
- [ ] YPJ-448:DB 中无明文 PAT;缺密钥启动失败;轮换测试绿。
- [ ] YPJ-449:新邀请链接 token 不在 query;注册 e2e 绿。
- [ ] YPJ-450:用户名存在/不存在响应时间无显著差异;连续失败 429。
- [ ] YPJ-451:prod 未登录访问 api-docs/scalar 401;400 不含内部细节。
- [ ] YPJ-452:故意去掉一个 guard 时架构测试红;当前全绿。
- [ ] YPJ-453:session 文件权限 600(POSIX);仓库内无真实测试密码。

---

## 6. 开放决策清单(已拍板)

| # | 决策 | 结论 | 理由 |
|---|---|---|---|
| 6.1 | PAT 加密方案 | env 对称密钥 AES-GCM + key version;不上 KMS | 与 JWT secret 同机制,运维零新增;防拖库/备份泄露;PAT 同时降最小 scope |
| 6.2 | API docs 策略 | dev/test 公开;prod 登录可见 | 开源仓库 schema 非秘密;prod 加登录门成本极低 |
| 6.3 | 邀请 token 传递 | URL fragment + POST body;TTL 48h | fragment 不进 HTTP 请求,避开日志/Referer;体验接近现状 |
| 6.4 | `standup?member=` 权限 | 本人 ∨ admin | 站会是个人跨项目数据;lead 视图作为后续功能 |
| 6.5 | workspace 聚合端点 | 按可见性过滤,不 admin-only | 保留 lead/member 主路径;与项目列表语义一致 |
| 6.6 | 限流 | 单实例内存版,10 次/5 分钟;不引 Redis/Bucket4j | 当前单容器;多实例/公网再升级 |

---

## 7. 实施顺序与票映射

| 批次 | 票号 | 内容 | 预估 |
|---|---|---|---|
| P0 | YPJ-441 | 日志脱敏 | 2h |
| P0 | YPJ-442 | 项目级读门 | 4h |
| P0 | YPJ-443 | 聚合读可见性 | 6h |
| P0 | YPJ-444 | 成员能力读门 | 1h |
| P0 | YPJ-445 | GitHub 治理面 | 3h |
| P0 | YPJ-446 | 越权写补门 | 3h |
| P0 | YPJ-447 | 附件默认凭据 | 2h |
| P1 | YPJ-448 | PAT 加密 | 6h |
| P1 | YPJ-449 | 邀请 token | 3h |
| P1 | YPJ-450 | 登录枚举/限流 | 4h |
| P1 | YPJ-451 | 文档/版本/错误 | 2h |
| P0 | YPJ-452 | 守卫架构测试 | 3h |
| P2 | YPJ-453 | CLI token/测试凭据 | 2h |

合计 41h(粗估)。

---

## 8. 与审计报告的关系

- 本 spec 是修复项的**唯一实现真相源**;审计报告 `docs/review/backend-info-leak-audit.md` 是问题清单与证据来源。
- 任何偏离本 spec 的实现(如决定不加密 PAT)必须在 PR 中置顶标注并回写 §6。
- 新增端点必须过 YPJ-452 的守卫架构测试;新增日志字段必须过 deny-list 包含匹配。
