# testing — 测试政策与 SOP

> 由 AGENTS.md §真相源 触发加载:写或跑任何测试(单元/集成/E2E/api.http)、手工验收前必读。

## 后端测试政策

**硬规则细则以 skill `.agents/skills/backend-testing/SKILL.md` 为唯一真相源**(本节只列政策,不复制细则):单元 `src/test` 与集成 `src/integrationTest` 物理二分(YPJ-100/spec 0078),目录即边界;唯一 seam = REST API 黑盒,集成必须 extends `AbstractApiTest`;CI 只跑单元,集成 merge 前本人本地 `gradle integrationTest`(nightly 兜底);`gradle build` 不跑集成(已与 check 解耦)。

- **集成测试登录槽**(spec 0240/YPJ-373):integrationTest 的 `login()` 缺省 `clientType=web`,同成员二次 web 登录会踢掉前一 token。`bootstrapAndAuth()` 占 me 的 WEB 槽;同一测试内再登同一成员必须显式 `clientType`——要么额外登录走 `cli` 槽,要么前置 `bootstrapOnly()` 由用例自签发被测 token。不要靠“先登录、后重登、旧 token 已用完”的顺序侥幸(靠顺序碰巧绿 = 潜伏 flake)。

## 测试策略(YPJ-318/spec 0205,2026-12-02)

- **后端覆盖率门禁**:`domain` 引擎 + `api/business` 业务逻辑类(Service/Calculator/Engine/Parser 等)**LINE ≥95%**,jacoco,CI 红。范围排除 `*Controller`(契约层归集成)、`*Storage`/`*Filter`/`SecurityConfig` 等基础设施;**cli 不入门禁**(进程式冒烟、jacoco agent 进不去,2026-12-02 拍板);`persistence` 无测试源集。「全部分支有测试」= 业务分支必须有测试,非 100% 分支覆盖。
- **后端 BRANCH 门禁(YPJ-383/spec 0246,2026-12-05;推翻 0210「分支只报告」)**:两层差异化——`domain` matching **BRANCH ≥95%**(引擎=绿黄红聚合领域规则,从严,2 个新漏分支即红)+ `api` 白名单 **BRANCH ≥85%**(②契约③防御④噪声恒缺约 15%)。先绿后门当日达标(实测 domain 34/34=100%、api 3083/3588=85.93%,余量 33 分支)。
  - 落点/跑法(`backend/`):`gradle check`(含 `test` + `ktlintCheck` + `jacocoTestCoverageVerification`;CI 同款);只跑 `--tests` 子集时 exec 数据不全,校验会假红——门禁只对全量有意义。
  - 调整入口:LINE 阈值 = `minimum`、BRANCH 阈值 = `branchMinimum`、范围 = `coverageGateClasses`,都在 `backend/build.gradle.kts` 同段;实测口径 api LINE 4673/4700 = 99.43% / BRANCH 85.93%、domain 双 100%(2026-12-05);报告工件仍按全模块出(spec 0206/0210)。
- **缺口分支判定方法论(YPJ-343 盘点立,spec 0246 摘录)**:缺口分支逐条 file:line 四类判定——①真业务(必补=改变用户可见行为/领域状态且单测未锁;可选=真业务但收益低)→补单测;②契约(`?: throw NotFound/...`)→归集成不补;③防御(不可达兜底/数据破损 error)→不补;④噪声(stdlib inline 展开)→不补。已知死支/工件口径 4 处(不可达实锤,非欠账):ItemService L575/L754、ItemGroupService L638/L674(证据见 379–382 commit 与盘点档)。全仓单测口径天花板 = 两层合计 **86.06%**(3117/3622,2026-12-05 实测;盘点预测 85.15%/88.2% 已过时,修正见盘点档)。
- **集成测试不扩(准入判据)**:只收三类——(a) HTTP 契约/参数校验/错误映射;(b) repository 自定义 SQL/约束/锁/迁移;(c) 跨模块关键路径主链一条。纯 service 分支/校验/状态迁移一律落单测;不为「全链路安全感」重复写集成。
- **前端单测**:vitest + jsdom(`@testing-library/react` 随 S7 组件测试引入),`web/` 下 `pnpm test`(= `vitest run --coverage`,报告在 `web/coverage/`),CI `unit` workflow 的 `web` job(spec 0212/0214);业务逻辑(lib/hooks/组件行为)归单测,视觉与端到端归 Playwright。
- **前端覆盖口径(YPJ-354,spec 0224)**:计量 = 全源码三目录 `lib/**` + `components/**` + `app/**`(排除 `types.ts`/`texts.ts`;测试/配置走 vitest 默认排除),**不维护白名单**(0212–0223 按票手加 include 的做法废止,后续测试票不再补 include)。门禁已落地(YPJ-360,spec 0225,方案甲):vitest per-glob `coverage.thresholds`,`lib/**` 与 app 纯逻辑(hooks/utils/shared/filter/statusTint)行 ≥95 / 分支 ≥90;组件与页面只报告,等组件批次铺开再议。
- **比例门禁(≥8:1)**:分子 = 后端全模块 `test` 源集 XML 用例数(api/cli/domain)+ 前端 vitest 用例数;分母 = `web/e2e/*.spec.ts` 的 `test()` 静态计数;集成测试不计入分子。
  - 命令:`cd web && pnpm run ratio`(= `node scripts/unit-ratio.mjs`;读 `backend/*/build/test-results/test/*.xml` 与 `web/coverage/vitest-report.json`,后者由 `pnpm test` 顺带产出)。交叉核验分母:`pnpm exec playwright test --list`(当前 156)。
  - 阈值/失败语义:`--min`(缺省 8,判定 分子 ≥ ceil(min × 分母));低于阈值 → 脚本退出 1、CI `unit / ratio` 红并打印明细;输入文件缺失 → 退出 2。CI 改点 = `.github/workflows/unit.yml` 的 `ratio` job 的 `--min`。
  - 工件:`unit.yml` 的 `backend-test-results`(test XML)与 `vitest-coverage`(含 `vitest-report.json`)。

## E2E(web/;Playwright,并行按用例隔离)

- 后端跑 **test 容器**(库 yangzhou_test):`D:/code/mianyang/flow-engine/script/app-infra.ps1 up test`(api http://localhost:8082);调试改码可换 bootRun test profile,须 `--server.port=8082`;前端由 webServer 拉起 prod server(`next build && next start`,独立构建目录 .next-e2e,不踩日常 dev 的 .next);凭证与地址在 `web/e2e/.env`(模板 `.env.example`),不硬编码不提交。
- **单点登录必须关**(spec 0240/0243):test 容器/CI 已置 `YANGZHOU_AUTH_SINGLE_SESSION_ENABLED=false`;globalSetup 前置探测(同账号连登两次 + 旧 token 探活),漏配即时红并报「后端单点登录未关闭」,别靠随机跳 /login 猜。共享 token 文件按**实例**命名(`%TMP%/yangzhou-e2e-api-token-<host>-<port>.json`),8082/CI 8080/自定义互不串。
- 标准全量跑法(web/ 下,YPJ-476 起默认值已归一,不设环境变量也安全):`E2E_FRONT_PORT=3003 E2E_BASE_URL=http://localhost:3003 E2E_API_URL=http://127.0.0.1:8082 BACKEND_URL=http://127.0.0.1:8082 pnpm exec playwright test`(或直接 `pnpm exec playwright test`——默认前端 3003、API 127.0.0.1:8082、token 键 localhost≡127.0.0.1);globalSetup 自带**清测试库**(残渣 flake 解法;Fast Refresh 类由 prod server 根除,spec 0021 As-built),勿绕过;BACKEND_URL 必须 8082(test 容器;指 8080 会打 prod 容器、污染 PM 库);**守卫**:E2E_BASE_URL 指 3000 会启动即报错(3000=prod web 常驻),确要打 prod 设 E2E_ALLOW_PROD=1;手动清库 `pnpm run db:reset`
- **运行期间 3002 独占(A64)**:全量/子集 e2e 运行中不得在 3002 做任何人工操作(尤其「账号→修改密码」——自助改密即踢入黑名单,全部 worker 缓存 token 秒级失效);人工验收一律 3001/8081
- CI e2e.yml 只跑 **@smoke 冒烟**(`npx playwright test --grep "@smoke"`;grep 不作用于依赖项目,auth 3 例全跑提供登录前提,实跑 ~12 例);完整套件 = merge 前本地全量,跑法不变(spec 0015)
- 用例按模块分文件(一个功能域一个 `*.spec.ts`),`fullyParallel`;每用例经 fixture 独享唯一 key 项目(API 预置),**不依赖其它用例留下的状态,可单跑**。
- 用例内只对被测行为走 UI;数据准备走 API helpers(`e2e/support/helpers.ts`)。MUI 对话框淡出期(~200ms)会吞下层点击,断言/点下层前先 `expect(dialog).toBeHidden()`。

## api.http 与测试环境纪律(2026-11-08 拍板,0113 三轮复盘,详见 docs/planning/2026-11-08-apihttp-0113-复盘.md)

api.http 与 e2e 等自动化只在 test(8082)跑;dev 只做手工 UI 测试,含准真实数据,禁自动清、禁自动化指 dev。 **api.http 与 e2e 共用 `setup-lock`**(spec 0243):CLI 跑 api.http 用 `node backend/script/run-api-http.mjs`(`IJHTTP` 可指二进制,自动持锁);IDEA 里手动跑前确认没有 e2e 全量在跑——e2e 清库与 api.http 登录 CLI 槽会互踩,后到者显式报错。api.http 新增节必须自含(节内自建前置,变量后缀隔离)或文件头声明整文件按序跑;交付用户前先脚本逐请求复刻全绿。**CLI 跑完自动出报告,内含分隔符对账**(YPJ-429/spec 0282,含 YPJ-375/spec 0242 的请求数校验):`run-api-http.mjs` 把 stdout/stderr 逐行 tee 到 `backend/script/reports/api-http-<本地时间>.log`(已 gitignore,token 打码后落盘)并生成同名 `.md`——时间/环境/耗时/通过数、失败清单(行号/节名/断言消息/响应体,按请求去重)、跳过数(≠0 即红退出 1);红例先看报告再查库。`api-http-lint.mjs --ijhttp-log` 仅在 IDEA 里直接跑 ijhttp 时手动补跑(CLI 路径不用单独跑 lint)。**端点覆盖按需查**(YPJ-432/spec 0283):`cd backend/script && node api-http-coverage.mjs` 对照 OpenAPI(只打 8082)输出覆盖率与未覆盖端点表(tag/operationId);`--json` 供后续脚本消费,不进 api.http 执行流程、不进 CI。handler 凡以数组消费响应体,首行守 `status===200 && Array.isArray(...)`。脚本命令速查(用法/参数/产物/坑,6 个入口全量)见 `docs/testing/scripts.md`。用户报错先确认「哪个入口/环境/有无新产物」再归因;e2e 归因纪律见 `troubleshooting.md`。

## 手工验收

流程与勾选纪律见 `development.md` §手工测试用例落档;环境前提见 `environment.md` 三 profile。
