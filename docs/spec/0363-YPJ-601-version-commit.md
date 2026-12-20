# spec 0363 — YPJ-601 构建产物自证 commit(`/api/version` 补字段 + 镜像 label)

> 来源:YPJ-601(YPJ-596 复测第 1 步实测缺口;A134「旧构建量出来的数一律作废」因无法证明 prod 跑的是哪个 commit 而无法执行)。预估 2h → **单切片**(理由见 §5)。

## 1. 目的与范围

让「这个 jar / 这个镜像」自己回答三个问题:哪次提交、工作区脏不脏、什么时候构建的。

范围:`/api/version` 增加 4 个键;构建期把 git 信息写入 jar 内资源;镜像打 OCI revision/created label。
范围外见 §7。

## 2. 影响面清单

| 面 | 要回答什么 |
|---|---|
| 入口 | `GET /api/version`(SecurityConfig 已 permitAll,见 `SecurityConfig.kt:30`);`docker inspect yangzhou-api:local`;jar 内 `git-info.properties` |
| 数据面 | 无 DB 写读;只新增构建产物资源(每构建重生成,不入库) |
| 视图 | web 当前**不消费** `/api/version`(全仓 grep 仅 `backend/script/api.http:2751`);「关于/页脚」版本串保持原样 |
| 可观测面 | 无活动日志 / 组时间线 / 通知;指标不变(actuator 端口另在) |
| 反向操作 | 无状态可撤;缺 git → 字段回 `unknown`,与现状 `version.txt` 兜底同构 |

## 3. 契约

| 项 | 定义 |
|---|---|
| 响应形状 | 仍是 `Map<String,String>`(不引 DTO,OpenAPI 形状零变化),键**只增不改** |
| `version` | 原样:`version.txt` 构建期注入的 `v2026.12.19.3` 类静态串,缺失=`dev` |
| 新增 `commit` | `git rev-parse HEAD`(40 hex);无 git=`unknown` |
| 新增 `commitSubject` | `git log -1 --format=%s`,单行,超 72 字符截断;无 git=`unknown` |
| 新增 `builtAt` | 构建执行时刻 ISO-8601 带时区(如 `2026-12-20T06:31:00+08:00`);无 git 也照写(与 git 无关) |
| 新增 `dirty` | `"true"` / `"false"`(`git status --porcelain` 非空即 true);缺 git=`unknown` |
| 资源 | jar 内 `git-info.properties`(上 4 字段),由 gradle 任务生成 |
| 镜像 label | `org.opencontainers.image.revision` = commit;`org.opencontainers.image.created` = builtAt(同一 build arg 从 git-info.properties 读回,避免基础镜像自带 created 值误导) |
| 无 git / shallow | 构建**不失败**,字段兜底 `unknown`(与 `resolveVersion` 的 `isIgnoreExitValue` 同风格) |

## 4. 详细设计(代码级)

1. `backend/api/build.gradle.kts`
   - 新增 `generateGitInfo` 任务:`providers.exec` 取 `git rev-parse HEAD` / `git log -1 --format=%s` / `git status --porcelain`(配置期固化成 String,configuration cache 安全,同 `resolveVersion` 手法);`builtAt` 在**执行期**算;输出 `build/generated/git-info/git-info.properties`,`outputs.upToDateWhen { false }` 保证每次构建重写(builtAt 真实)。
   - `sourceSets.main.resources.srcDir(...)` 挂上该目录。
   - **否决备选**:①Spring Boot `buildInfo()` — 只有 version+build.time,缺 commit/subject/dirty,还得再叠一张资源;②`git-commit-id` 第三方插件 — 为一个 properties 引依赖,违反「不加投机依赖」。
2. `VersionController`:lazy 读 classpath `git-info.properties`(`Properties`),与既有 `version.txt` 一样 `runCatching` 兜底;返回 map 合并。**version 逻辑不动**。
3. `backend/Dockerfile`:`ARG APP_COMMIT=unknown` + `LABEL org.opencontainers.image.revision=$APP_COMMIT`(jar 已在宿主构建,镜像只是搬运)。
4. `script/app-infra.ps1` `build` 分支:`$env:APP_COMMIT = git -C $repoRoot rev-parse HEAD`;**三份** compose(`docker-compose.prod/dev/test.yaml`)的 `build:` 由字符串改 map 并传 `args: { APP_COMMIT: ${APP_COMMIT:-unknown} }`。
5. `backend/script/api.http`(§version 段):补一条「commit 等于当前 `git rev-parse HEAD`」的核对说明。
6. 单测:`VersionControllerTest` 扩到 5 键 + 「git-info 缺失 → unknown 兜底」两条。

## 5. 切片划分

**单切片,不拆**:①构建期生成 ②接口暴露 ③镜像 label 三步必须一起验绿才有意义(只做① 或② 都无法回答「prod 跑的是哪个 commit」,中间态没人验收)。触及文件 ≈ 8,远低于 30。

## 6. 分支真值表

| 场景 | 改前 | 改后 | 断言 |
|---|---|---|---|
| 宿主有 git 构建后 `GET /api/version` | `{version:"v…"}` | 5 键 | `commit` == `git rev-parse HEAD`、`builtAt` 非空、`dirty` ∈ {true,false} |
| 脏工作区构建 | — | — | `dirty=true`(clean 构建 `false`) |
| 无 git 环境(shallow/无仓) | `{version:"dev"}` | 5 键 | `commit`/`commitSubject`/`dirty` = `unknown`,`builtAt` 照填,version=`dev`,构建不失败 |
| `docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' yangzhou-api:local` | 空 | commit | 与构建时 HEAD 一致 |
| 手动 `docker compose build`(未设 APP_COMMIT) | 无 label | `unknown` | 不报错(§8-3) |
| 老客户端读 `version` 键 | 有 | 有 | 键名/值语义不变 |

## 7. 不做

- 不接 CI/CD、不改发布流程、不改 `version` 语义、不引入新版本号体系。
- 前端不显示 commit(要显示另议)。
- 不做 `/actuator/info` 暴露(端口已独立,避免两处真相源)。

## 8. 开放决策(请人复核)

1. **`dirty` 用字符串 `"true"/"false"`**:为保 `Map<String,String>` 响应形状与既有单测/客户端零波及;若允许改响应类型,boolean 更准。
2. **`builtAt` 每次构建重写**(`outputs.upToDateWhen { false }`):代价是每次 `build` 多跑一个毫秒级任务;换来时间真实。若让 Gradle 判 up-to-date,`builtAt` 会停在第一次。
3. **镜像 label 依赖宿主 `APP_COMMIT` 环境变量**(由 `app-infra.ps1` 注入);手动 `docker compose build` 不带它是 `unknown`。接受与否在此拍板。

## 9. 验收标准

- 单测:5 键存在;`git-info.properties` 缺失 → `unknown` 兜底。
- `gradle build` 绿(ktlint + 覆盖率);`api.http` `/api/version` 段跑通且 `commit` 与 HEAD 一致。
- manual test(票面清单):重建 dev 镜像后 `GET :8081/api/version` 的 `commit` 与源码 HEAD 一致;`docker inspect` 镜像可见 revision label。

## 10. As-built

1. **构建期资源**:`backend/api/build.gradle.kts` 新增 `generateGitInfo` 任务 → `build/generated/git-info/git-info.properties`(`commit` / `commitSubject` / `builtAt` / `dirty`),挂进 `sourceSets.main.resources` 并由 `processResources` 依赖。commit/subject/dirty 用 `providers.exec`(配置期固化,configuration cache 安全),`builtAt` 执行期取 `OffsetDateTime.now()` 截到秒;`outputs.upToDateWhen { false }` 保证每次构建重写。用 `Properties.store` 写出(非 ASCII 转 `\uXXXX`),中文 commit subject 可原样读回(实测:文件内 `\u6784\u5EFA…`,decode 后与 `git log -1 --format=%s` 一致)。
2. **接口**:`VersionController.version()` 改 `buildMap { version + GIT_INFO }`,响应形状仍是 `Map<String,String>`;`git-info.properties` 缺失时四键一律 `unknown`(键恒定,调用方不用判空)。资源级配置期 `java.util.Properties` 在 `.kts` 里会撞 Gradle 的 `java` extension → 用文件头 `import` 解决(实测踩到)。
3. **镜像 label**:`backend/Dockerfile` 加 `ARG APP_COMMIT=unknown` / `ARG APP_BUILT_AT=unknown` + `LABEL org.opencontainers.image.revision` / `.created`;三份 compose(`prod/dev/test`)的 `build:` 由字符串改 map,`args.APP_COMMIT: ${APP_COMMIT:-unknown}` / `APP_BUILT_AT: ${APP_BUILT_AT:-unknown}`;`script/app-infra.ps1` build 分支导出 `APP_COMMIT = git -C <repoRoot> rev-parse HEAD`(取不到则 unknown),`APP_BUILT_AT` 从刚生成的 `git-info.properties` 读回(与 jar 内同值,`\:` 反转义),build 日志同时打印两者。三份 compose 改法一致;`docker compose config` 只验了 dev/test(prod 依赖 gitignored 的 `prod.env`,worktree 里没有)。
   - **手测发现并已修的不一致**:首版只设了 `revision`,`created` 还是基础镜像自带值(语义误导);`APP_BUILT_AT` 补上后两 label 都能自证。
4. **api.http**:`/api/version` 段补三条断言(四键齐全 / commit 为 40 hex 或 unknown / dirty ∈ {true,false,unknown})。
5. **验证**:`gradle build` 绿(ktlint + 覆盖率门);`VersionControllerTest` 2 例绿(五键集合 + dirty 取值);bootJar 内实测 `BOOT-INF/classes/git-info.properties` 与 `version.txt` 并存;`commit` 实测 `92f94cd0…` = 当前 HEAD,`dirty=true`(工作区有未提交改动时正确)。
6. **未验**:容器侧 label 与 dev 镜像 `:8081/api/version` 实测 → 票面 `manual test`,归人工/QA(需重建 dev 镜像)。