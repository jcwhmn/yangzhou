# spec 0289 — YPJ-453 CLI token 文件权限收紧 + 仓库测试凭据清理

> 2026-12-12 立稿。来源:YPJ-453 票面(2h,V38 安全收口)+ 审计 L1/L6。**勘察实锤后影响面比票面大:secret123 全仓散布远不止 api.http/_capture.cjs 两个文件**,本 spec 按风险分三批摆给用户拍板(§开放决策);票面写 `web/_capture.cjs` 实为笔误,真实路径 `docs/review/audit-screenshots/_capture.cjs`(已实锤,web/ 下无此文件)。
> **spec 硬门**:本稿过目批准后才编码。

## ① 需求(范围 / 非目标 / 影响面)

**产出**(票面点名的三件 + 一个待拍板项):

1. `SessionStore` 保存 token 后文件权限收紧:POSIX 文件 `rw-------`、目录 `rwx------`;Windows 尽力而为(ACL 收紧),DPAPI 不做(票面标可选)
2. `backend/script/api.http` 测试密码 `secret123` → `{{password}}` 变量(走既有 private env 机制);`docs/review/audit-screenshots/_capture.cjs` → `process.env` 读入
3. `backend/cli/README.md` 加「凭据存储与威胁模型」段(票面:CLI 生态惯例,与 gh/aws 同级)
4. **待拍板**:README×2 quickstart / cli README smoke 清单的 `secret123`/`secret` 占位符化是否同批(批 B);e2e/Kotlin 测试夹具是否独立票(批 C)

**非目标**:rustfs 默认凭据(随 T7,依赖票);JWT/webhook 签名 secret(配置面,yml 里非密码凭据,审计未点名);`docs/` 历史 spec/planning/review 档案中的 secret123 引用(当时实况记录,改了失真);DPAPI 加密(需 JNA/FFI 新依赖,票面标可选,否决理由见 §②);**真实实例密码轮换**——若 PM 实际实例密码就是 secret123/secret,改 repo 不改实例,需用户 out-of-band 轮换(spec 只能提醒,见 §风险)。

**影响面清单**(五列):

| 面 | 回答 |
|---|---|
| 入口 | 单点 `SessionStore.save()`(login 与旧文件迁移都经它);api.http 请求体 60 处常量 → 变量;_capture.cjs 1 处;其余为文档文本 |
| 数据面 | 零——不触库不触迁移,只动本地文件权限与脚本/文档文本 |
| 视图 | 无 UI 变化 |
| 可观测面 | 无——CLI 输出文案不变,api.http 报告/打码链路不变 |
| 反向操作 | revert 即可;已收紧权限的旧 session 文件不回改(保持 600 无害);api.http 变量 revert 后照跑 |

### 勘察实锤:secret123 全仓散布面(2026-12-12 `rg -n secret123` 实测,排除构建产物)

| 批 | 文件 | 处数 | 性质 | 建议 |
|---|---|---|---|---|
| **A(本票)** | `backend/script/api.http` | ~60 | 8082 手测脚本,常量散布全文件 | 本票改 |
| **A(本票)** | `docs/review/audit-screenshots/_capture.cjs` | 1(密码实为 `secret`) | 审计截图采集脚本,打真实实例 | 本票改 |
| **B(待拍板,建议同批)** | `README.md` / `README.zh-CN.md` L95 | 各 1 | **对外文档教所有部署者用 secret123 bootstrap——泄真面最大** | 同批,改动 2 行 |
| **B(待拍板,建议同批)** | `backend/cli/README.md` L32 | 1 | smoke 清单 `-p secret`(注意是 secret 非 secret123) | 同批,1 行 |
| **B(待拍板,建议同批)** | `docs/manual/assets/README.md` L9 | 1 | 「dev 引导账号 me/secret123」 | 同批,1 行 |
| —(handoff 有误) | `docs/manual/CLI-MANUAL.md` | **0** | handoff 说有 secret123/secret,rg 实测无命中 | 不动 |
| **C(建议独立票)** | `web/e2e/`(config.ts 1 + reset-db.mjs 5 + preflight.mjs 1 + auth.spec.ts 31 + invite-register 3 + member 1) | 42 | 8082 一次性库种子/夹具;config.ts 已有 `E2E_PASSWORD ?? "secret123"` 回退机制 | 独立票:删回退改必填 env 会改变 e2e 跑法(本地/CI/文档全要跟),机械改动宽但安全收益边际 |
| **C(建议独立票)** | `backend/api/src/integrationTest` 16 文件(AbstractApiTest 2 + 15 用例文件共 90 处) | 92 | Testcontainers 一次性库夹具 | 同批并入批 C 票 |
| 不动 | `docs/spec/` `docs/planning/` `docs/review/` 历史档案 | ~20 | 当时实况记录 | 不动 |

**批 A 完成后 secret123 残留位置**(诚实账本):README×2、cli README、assets README(批 B 拍板后清)、e2e/Kotlin 夹具(批 C 拍板后清)、docs 历史档案(永留)。票面验收「仓库内无真实测试密码」的完整达成 = A + B + C。

## ② 详细设计

### A. SessionStore 权限(`backend/cli/src/main/kotlin/yangzhou/cli/SessionStore.kt`)

单点改造 `save()`,调用方(Main.kt login / migrateLegacy)零改动:

```kotlin
fun save(session: Session) {
    sessionsDir.mkdirs()
    if (posixSupported()) {
        Files.setPosixFilePermissions(sessionsDir.toPath(), PosixFilePermissions.fromString("rwx------"))
    }
    val path = File(sessionsDir, "${slug(session.server)}.json").toPath()
    // 先带权限建文件再写:无「先明文落盘后 chmod」的可读窗口
    Files.writeString(path, mapper.writeValueAsString(session), *privateAttrs())
    restrictAclBestEffort(path)
    setCurrent(session.server)
}
```

- `privateAttrs()`:`FileSystems.getDefault().supportedFileAttributeViews().contains("posix")` 为真时返回 `PosixFilePermissions.asFileAttribute(fromString("rw-------"))` 包装的数组,否则空数组(writeString 的 vararg attrs 在非 POSIX 传 POSIX attr 会直接抛 UnsupportedOperationException,必须先探测)
- 目录 700:同机制一行,防其他用户枚举会话文件名(内含 server 地址);`.yangzhou` 父目录不收紧(只存 current 指针,且 mkdirs() 已建好)
- Windows 分支 `restrictAclBestEffort()`:`AclFileAttributeView` 存在时把 DACL 替换为仅 owner + `SYSTEM` 两条 ALLOW FULL_ACCESS,整段 `runCatching` 静默——NTFS FAT/网盘挂载等场景 view 可能为 null 或 setAcl 失败,尽力而为不阻塞 login;JDK `setAcl` 不保证关继承,残余风险文档写明(见 E)
- 已存在旧 session 文件:不主动扫目录回改;下次 login/迁移经 save() 重写时自然收紧
- 迁移路径 `migrateLegacy()` → `save()` 自动受益,零额外代码

**测试**(`SessionStoreTest.kt` 追加):

- POSIX 守卫测试(仅当 `posixSupported()` 才断言,Windows 上自动跳过):save 后 `Files.getPosixFilePermissions` == `[OWNER_READ, OWNER_WRITE]`,目录 == `rwx------`
- Windows 本机:现有 6 个测试已覆盖 save/load/use/迁移全路径不炸(ACL 段 runCatching 兜底);save 后文件可读回 = 往返断言已在
- 覆盖率:cli 模块无覆盖率门禁(frontend-testing skill 的 ratio 门禁不适用 backend),无需动阈值

### B. api.http 密码变量化

- 全部 `"password": "secret123"` → `"password": "{{password}}"`(60 处,含 Bootstrap 与 oldPassword);L3919 注释改「凭据见 http-client.private.env.json」(**注释不能写双花括号**——IDEA 对注释也做变量替换,api.http 头部既有约定)
- 变量走既有机制:`.gitignore` 已忽略 `backend/script/http-client.private.env.json`(2026-12-12 实锤),`run-api-http.mjs` 已传 `-p http-client.private.env.json`——自动化链路零改动
- `http-client.private.env.json.example` 补示例:`"test": { "password": "在这里填 8082 种子密码" }`
- api.http 头部用法注释补一行:test 环境密码取自 private env,须与 e2e 种子一致(`E2E_PASSWORD`,缺省 secret123)——**一致性约束是本批唯一新坑**:private env 缺 password 时请求体原样发 `{{password}}`,login 401,症状直观
- `{{run}}`/`{{inviteToken}}` 等既有变量机制不变;api-http-lint/coverage 不校验变量定义(实锤),不破 lint

### C. _capture.cjs 环境变量化

```js
data: { username: "me", password: process.env.YZ_CAPTURE_PASSWORD ?? fail("缺 YZ_CAPTURE_PASSWORD(截图目标实例的真实密码,不入库)") },
```

(以实际变量实现为准,one-off 审计脚本,缺失即抛,不给默认值。)

### D.(批 B,待拍板)文档占位符

- `README.md` / `README.zh-CN.md` L95:`-p secret123` → `-p <你的密码>`(L93 已有「空库首登自动 bootstrap,密码不少于 8 位」提示,语义自洽)
- `backend/cli/README.md` L32:`-p secret` → `-p <密码>`
- `docs/manual/assets/README.md` L9:改为「引导账号 `me`(密码自设,见 private env/首次 bootstrap)」语义

### E. 威胁模型段(`backend/cli/README.md` 会话节后追加,~5 行)

> **凭据存储与威胁模型**:token 明文存 `~/.yangzhou/sessions/<server>.json`,POSIX 下文件 600/目录 700,Windows 下尽力收紧 ACL(依赖 NTFS 用户目录默认权限,不做 DPAPI)。防线与 gh/aws 等主流 CLI 同级:防其他低权限本地用户偷读,不防同机管理员/root/物理接触——任何明文文件方案(含 600)对此无效;DPAPI 加密属可选增强,未做。跨机打包目录时勿带上 sessions。

### 否决的备选

- **DPAPI 加密 token(Windows)**:需 JNA/FFI 新依赖或 spawn PowerShell,票面标「可选」,收益边际(防同机管理员本就无解)——否决,文档写明为可选未做
- **`Runtime.exec("chmod")` 跨平台**:shell 引号/平台差异坑,JDK NIO 原生 API 足够——否决
- **api.http 密码放公开 `http-client.env.json`**:值又进 repo,等于没清——否决,private env 机制现成
- **e2e/Kotlin 夹具同批硬改**:42+92 处机械改动且 e2e 需删 `E2E_PASSWORD` 回退(改跑法),与 2h 票容量不符——建议独立票(开放决策①)

## ③ 手工测试用例(验收 = 票面 2 条 + 本 spec)

1. **POSIX 权限**(Linux/macOS/WSL,或看 CI):`./gradlew :cli:test` 全绿含新增守卫测试;手工:`yz login --server <URL> -u me -p <密码>` 后 `ls -la ~/.yangzhou/sessions/` → 文件 `-rw-------`、目录 `drwx------`
2. **Windows 尽力而为**:login 后 `icacls %USERPROFILE%\.yangzhou\sessions\<slug>.json` → 仅本用户(+SYSTEM);`yz items list <KEY>` 等 token 消费命令全部照常
3. **迁移路径**:删 `~/.yangzhou/current` 留旧 `session.json`,跑任一命令触发迁移 → 新 sessions 文件已是收紧权限
4. **api.http**:private env 填 `test.password` 后 IDEA 选 test 环境整跑绿;`run-api-http.mjs` 自动链路同绿;故意删 private env 的 password → login 401(症状符合 §②B)
5. **_capture.cjs**:不设 `YZ_CAPTURE_PASSWORD` 跑 → 明确报错;设了 → 采集正常
6. **残留扫描**:`rg -n "secret123" backend/script/api.http docs/review/audit-screenshots/_capture.cjs` → 0 命中

## 开放决策清单(请拍板)

1. **批 B(README×2 + cli README smoke + assets README,共 4 行)是否同批?** 建议同批:改动 4 行,泄真面最大(README 在教所有部署者用 secret123 bootstrap)
2. **批 C(e2e 42 处 + Kotlin 夹具 92 处)独立票?** 建议独立票(与 2h 容量不符、e2e 回退删除改跑法);拍板后我立票
3. **真实实例密码轮换**(PM 实例若真用 secret123/secret):repo 清理管不到实例,是否 out-of-band 自行轮换?仅提醒

## 验收清单

- [ ] session 文件权限 600(POSIX;Windows 尽力而为 + 文档说明)
- [ ] api.http / _capture.cjs 无测试密码常量(变量/环境变量)
- [ ] `./gradlew :cli:test` + ktlintFormat + compileTestKotlin 绿
- [ ] 威胁模型段进 backend/cli/README.md
- [ ] (批 B 拍板后)文档占位符 4 行
- [ ] 批 C 独立票已立(若拍板同意)
