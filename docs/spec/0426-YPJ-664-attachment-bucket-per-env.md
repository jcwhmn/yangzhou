# 0426 — 附件桶分 env:dev/test 独立桶,不再共用 prod 的 yangzhou 桶

> status: draft(待用户过目拍板) · item: YPJ-664 · date: 2026-12-28 · 老大
> 决策来源:2026-12-27 handoff §3.4(与用户逐条拍板);本票**只做 yangzhou 侧配置** + 测试路由跟进。
> 范围边界:rustfs 桶创建归 mianyang 侧 app-infra 票(见 §2.4),本票不改 mianyang 仓、不改后端业务代码。

## 0. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | dev(8081)附件上传/下载/缩略图 → 落 `yangzhou-dev`;test(8082) e2e / api.http / 手测上传 → 落 `yangzhou-test`;prod(8080)不改,仍落 `yangzhou`;CLI 无独立存储入口(走 API) |
| 数据面 | **无表/无列/无 Flyway 迁移**;rustfs 新增两个桶 `yangzhou-dev`、`yangzhou-test`;prod `yangzhou` 桶存量对象不动;dev/test 既有 attachment 行的历史对象仍在 `yangzhou` 桶,不搬迁(见 §1.1 存量与风险) |
| 视图 | 无 UI 改动;规范引用 URL `/api/items/{itemId}/attachments/{id}` 不变;dev/test 的 presigned URL path 桶段由 `/yangzhou/` 变为 `/yangzhou-dev/`、`/yangzhou-test/` |
| 可观测面 | 无新增 activity/通知/指标;验证证据 = 容器 env、presigned URL path、rustfs 桶对象列表 |
| 反向操作 | 回滚 = 去掉 compose 注入并重建容器,恢复共用 `yangzhou`;但回滚前写入新桶的 dev/test 对象会随之失联(同历史存量问题)。删除附件走当前 env 桶;删除历史行时 best-effort `delete` 找不到对象只 WARN,不误删 prod 桶对象 |

**架构破坏标注**:无。纯 compose 环境变量注入 + 3 个 e2e 测试路由模式跟进,不改 API 契约 / 数据库 / 领域模型 / 存储实现。

## 1. 目的与范围

### 1.1 现状实锤(2026-12-28 探测)

| 事实 | 出处/证据 |
|---|---|
| 唯一桶名入口:`bucket: ${YANGZHOU_ATTACHMENT_BUCKET:yangzhou}` | `backend/api/src/main/resources/application.yml:78` |
| dev/test 容器未注入 bucket → 三 env 全部落 `yangzhou` | `infra/compose/docker-compose.{dev,test,prod}.yaml` 均无 `YANGZHOU_ATTACHMENT_BUCKET`;现网 `docker inspect yz-dev-api-1 yz-test-api-1 yz-prod-api-1` 环境均无该变量 |
| 后端只做桶内 presign/put/get/delete,从不建桶 | `S3ObjectStorage.kt`/`AttachmentConfig.kt`/`AttachmentService.kt` 无 `createBucket`/`headBucket`;全仓无建桶脚本或命令 |
| rustfs **不自动建桶**,现网只有 `yangzhou` | 对 `127.0.0.1:9000` 实测 `ListBuckets` → `['yangzhou']`;`yangzhou-dev`/`yangzhou-test` 访问返回 `NoSuchBucket` |
| 存量数据(写 spec 时实测) | `attachment` 行数:dev `yangzhou_dev`=22、test `yangzhou_test`=1、prod `yangzhou`=16;prod 桶 `yangzhou` 共 38 个对象。dev/test 行对应对象当前也在 `yangzhou` 桶 |
| e2e 3 处硬编码 prod 桶名路由 | `web/e2e/attachment-image.spec.ts:23`、`web/e2e/comment-attachments.spec.ts:19`、`web/e2e/item-attachments.spec.ts:14` 均为 `page.route("**/yangzhou/attachments/**", ...)`;test 桶改名后 presigned URL 路径变 `/yangzhou-test/attachments/...`,不更新则路由不命中 → 浏览器真打复制到 rustfs 的 PUT,被 CORS 挡住/测试失败 |
| api.http 附件段只做元数据/presign 链路,不断言桶名 | `backend/script/api.http` §18;presign 本地签名,不依赖桶已存在 |
| 集成测试用 `FakeObjectStorage` | `AttachmentApiTest` + `AbstractApiTest`;不受 bucket 配置影响 |
| 宿主 `gradle bootRun` 的 dev/test profile 未设 bucket | `application-dev.yml` / `application-test.yml` 无 bucket 项 → 宿主直跑且未注入 env 时仍回落 `yangzhou`(本票不改,见 §1.3) |

### 1.2 范围内

1. `infra/compose/docker-compose.dev.yaml` 的 `api.environment` 注入 `YANGZHOU_ATTACHMENT_BUCKET: yangzhou-dev`。
2. `infra/compose/docker-compose.test.yaml` 的 `api.environment` 注入 `YANGZHOU_ATTACHMENT_BUCKET: yangzhou-test`。
3. `infra/compose/docker-compose.prod.yaml` 与 `application.yml` 默认值**保持不动**(prod 继续解析为 `yangzhou`)。
4. 3 个 e2e spec 的附件路由模式同步到 test 桶 `**/yangzhou-test/attachments/**`。
5. 手工验证 dev/test 上传对象实际落各自桶、prod 桶不可见;api.http 附件段与既有 e2e 3 条不回归。

### 1.3 非目标

- **不建桶**:不在本票给 rustfs 加建桶逻辑或改 mianyang 脚本;建桶幂等步骤归 mianyang 侧 app-infra 票(§2.4)。
- **不迁移/不清理存量对象**:不把 dev/test 历史 attachment 对象从 `yangzhou` 搬到新桶,不删除 `yangzhou` 桶中已混入的 dev/test 对象(清理属数据删除,须另立票并人确认)。影响:dev/test 切换后,历史 attachment 行下载会失效(dev 手工数据如需保留,另行决定一次性搬运);test 库每次 globalSetup 清库,历史行不影响。
- **不改宿主 bootRun 默认**:不在 `application-dev.yml`/`application-test.yml` 写死 bucket;宿主直跑 dev/test 需自行导出 env(验收口径以容器 8081/8082 为准)。
- 不做桶级权限/生命周期/配额策略;不改后端 `S3ObjectStorage`/`AttachmentProperties`/API;不改 prod `prod.env.example`。

## 2. 详细设计

### 2.1 dev/test compose 注入(2 个文件各 1 行)

`infra/compose/docker-compose.dev.yaml` 在 `api.environment` 的 `YANGZHOU_ATTACHMENT_ENDPOINT` 后加:

```yaml
      YANGZHOU_ATTACHMENT_BUCKET: yangzhou-dev
```

`infra/compose/docker-compose.test.yaml` 同位置加:

```yaml
      YANGZHOU_ATTACHMENT_BUCKET: yangzhou-test
```

- 写死桶名,不用 `${...:-}` 插值:防止宿主/外部 shell 残留 env 把测试流量改回错误桶;三 env 隔离由本行唯一决定。
- `docker-compose.prod.yaml` 不改;`application.yml:78` 默认 `${YANGZHOU_ATTACHMENT_BUCKET:yangzhou}` 不改 → prod 容器无该 env 时解析为 `yangzhou`,命中已有桶与存量对象。
- 生效需重建已有 dev/test api 容器(compose env 变更不会热进进程):在实现分支 worktree 执行 `D:/code/mianyang/flow-engine/script/app-infra.ps1 up dev` / `up test`(或用 `rebuild dev|test` 顺便烤新镜像;仅 env 变更时 `up` 足够,Compose 会重建 `api`)。改后 `docker inspect yz-dev-api-1` / `yz-test-api-1` 应能看到对应变量。

### 2.2 e2e 路由模式(3 个文件各 1 行)

以下三处把 `"**/yangzhou/attachments/**"` 改为 `"**/yangzhou-test/attachments/**"`:

- `web/e2e/attachment-image.spec.ts`(PUT 兑 200 + GET 兑 PNG 两条都走同一 route)
- `web/e2e/comment-attachments.spec.ts`(PUT 兑 200)
- `web/e2e/item-attachments.spec.ts`(PUT 兑 200)

- 有意写具体 `yangzhou-test` 而非泛化 `**/attachments/**`:若后端仍签出错误桶,路由不命中,PUT 真打 rustfs 会因 CORS 失败 → 红灯暴露回归;泛化会掩盖串桶。
- 仅测试代码改动,不改生产前端。

### 2.3 影响面复核 / 否决备选

- **否决:在 `application-dev.yml`/`application-test.yml` 固定 bucket**。拍板口径是 compose 注入,把环境差异留在部署层;避免同一配置两处真相源。代价 = 宿主 bootRun 需自注入(§1.3 已标明)。
- **否决:后端启动时自动 `createBucket`**。属 storage provisioning 职责,跨仓归 app-infra;而后端启动依赖外部存储会引入启动顺序脆弱性,也超出本票。
- **否决:把 3 条 e2e 路由改为环境变量驱动**。只 3 行且测试固定跑 test(8082)环境;引入配置不增值。

### 2.4 与 mianyang 侧 app-infra 票的边界(验收依赖)

- 实锤:rustfs 不自动建桶,`yangzhou-dev`/`yangzhou-test` 现不存在。
- 本票**只交付**上述 yangzhou 仓配置;mianyang 侧另票负责:在 `dev-infra.ps1` 启动/`app-infra.ps1 up dev|test` 初始化的幂等步骤里,用现有 rustfs 凭据(`YANGZHOU_ATTACHMENT_ACCESS_KEY/SECRET_KEY`,缺省 `rustfsadmin`)**创建空桶 `yangzhou-dev`、`yangzhou-test`(已存在则跳过)**,或提供等价的栈启动前置步骤。
- **验收阻断**:在该 app-infra 票落地前,本票可在 rustfs 控制台(9001)或 S3 API **手工临时建两个空桶**完成环境验收(空桶可逆、不碰 prod 桶);但正式初始化能力必须归 mianyang 票,不写进本票。

## 3. 验证与手工测试用例

### 3.1 开发阶段自检(实现会话)

- 变更文件仅:2 个 compose + 3 个 e2e spec(+手工用例档 `docs/testing/manual-cases/2026-12-28-YPJ-664.md`)。无后端代码 → 后端单测/集成测试不需因本票改动。
- `format` 相关:web 改动仅字符串,跑 `pnpm run format` 确认无格式漂移。
- 配置实锤:`docker inspect` 两个容器 env;`app-infra.ps1 up dev|test` 前确认 rustfs 桶已存在(§2.4)。

### 3.2 手工测试用例(供 QA / 人工;条目进票面验证清单)

前置:`rustfs`(宿主端口 9000/9001)与 dev/test 容器在跑;两个新桶已存在(**缺失时按 §2.4 手工建空桶或先等 mianyang 票**)。用例中查桶可用 rustfs 控制台(9001)或 S3 客户端;上传用 API 取 presign → `curl --upload-file` → 再取 `download-url` 取回。

- [ ] C-664-1 dev 桶注入 + 上传落点:重启/确认 `yz-dev-api-1` 含 `YANGZHOU_ATTACHMENT_BUCKET=yangzhou-dev` → dev(8081)建/选一张票,注册附件取 `uploadUrl`,断言 URL path 含 `/yangzhou-dev/attachments/` → `curl -X PUT -H "Content-Type: <type>" --upload-file <file> "<uploadUrl>"` 返回 200 → 取 `download-url` 取回字节一致 → 查 rustfs:对象在 `yangzhou-dev`,同一 key 在 `yangzhou`(prod 桶)与 `yangzhou-test` 均不可见。
- [ ] C-664-2 test 桶注入 + 上传落点:确认 `yz-test-api-1` 含 `YANGZHOU_ATTACHMENT_BUCKET=yangzhou-test` → 对 8082 走同 C-664-1 上传/下载流程 → 对象只在 `yangzhou-test`,`yangzhou`/`yangzhou-dev` 均不可见。
- [ ] C-664-3 prod 保持默认(不改):`docker inspect yz-prod-api-1` 无 `YANGZHOU_ATTACHMENT_BUCKET` 注入;已有 prod 附件 `download-url` 的 presigned path 仍含 `/yangzhou/`;不向 prod 上传新对象。
- [ ] C-664-4 e2e 3 条回归(8082,Playwright 仅 8082):`web/e2e/item-attachments.spec.ts`、`web/e2e/comment-attachments.spec.ts`、`web/e2e/attachment-image.spec.ts` 全绿(路由命中 `yangzhou-test`;验证 presigned path 桶段确为 `yangzhou-test`)。
- [ ] C-664-5 api.http 附件段不回归(8082):跑 `node backend/script/run-api-http.mjs` 或附件段,attachment register/list/download-url/reference(302)/delete/thumbnail-url/超限/非法扩展全绿;测试对象落 `yangzhou-test`,prod 桶无新增对象。
- [ ] C-664-6 反向(删除):test 上传对象后删除附件 → `yangzhou-test` 对应对象消失;`yangzhou` 桶对象数不变。

> 已知遗留(非本票验收项,记录备查):dev/test 旧 attachment 行(写 spec 时 dev 22 / test 1)对象仍在 `yangzhou` 桶,切换后下载失效;`yangzhou` 桶混入的 dev/test 对象(38 对象中含 prod 16)不清理。如需搬运或清理另立票走数据变更确认。
