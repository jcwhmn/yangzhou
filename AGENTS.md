# yangzhou — 仓库宪法(给 agent)

> 本文件 = 宪法 + 按需加载索引。操作细节按 §真相源 触发读专项文档(`docs/agent/`);规则分级:§硬约束(MUST,违反=事故)> §原则(默认,例外需理由)> 专项文档(参考,按需查)。

## 项目

开源项目管理系统。核心:**匹配引擎**(Requirement × Capability → 单人输出可行性/技能差距,团队输出分配建议)。API-first:CLI 与 Web 都是 OpenAPI 契约的瘦客户端。栈:Kotlin + Spring Boot 4 / Postgres + JSONB / Next.js + MUI + TS / AGPL-3.0。main 干线开发,原型留 `prototype/*`;每张功能票 = 一个 YPJ item(dogfood)。

## 布局(ADR-0004)

```
backend/   Gradle 多模块:domain(纯 Kotlin,零 Spring)· api(REST 薄层)· persistence(Postgres)· cli(fat-jar)
web/       Next.js + MUI + TS,瘦客户端
docs/      adr/ · spec/ · architecture/ · requirement/ · planning/ · agent/ · testing/
```

## 流程硬门(六步,每步都有自检句;细节见 `docs/agent/workflow.md`)

> 2026-12-21 立(流程审计,`docs/planning/2026-12-21-流程审计.md`)。**为何单独放这里**:硬门原先散在 workflow.md 六个小节 + development.md + 两个 skill 里,靠记忆执行必然漏;此处只放**顺序与自检句**,细节仍按 §真相源 查。

1. **看票**:`yz items show YPJ-N` —— 回读 状态/指派/sprint;**看板 To Do 序为准**,不信 handoff 快照。自检:票挂在当前 sprint(悬空票 = 违规)。
2. **指派自己**:`yz assign YPJ-N 老大|老二`(**这是顶层命令**;`yz items assign` 是挂 sprint,同名陷阱);建票时**不 assign**,**永不用 `me`**。自检:`items show` 的指派 = 你的 agent 名。
3. **分支经 yz 建(在该票 worktree 里)**:`yz items branch YPJ-N <branch> --base main` → `git fetch origin <branch> && git switch <branch>`。**功能票一律在 `D:/code/yangzhou-wt-<票号>` 里做,主 checkout 必须停在 main**(2026-12-27 补:YPJ-658 整条线在主 checkout 做,并行线被绑死);打回返工也在原 worktree 续做。**禁 `git checkout -b`**(票面 `gitRefs` 会空、`yz items log` 断链 = 事故)。
   **合并/推送 main 前必查祖先链**:`git log --oneline main..<要合的分支>` 只允许本票 commit;`--ff-only` 只保证「无分叉」,**不保证「只带自己的 commit」**——2026-12-21 实锤:docs 提交从功能分支切出,`merge --ff-only` 把该票两个 commit 一起快进进 main,导致该票 PR 永久报 `No commits between main and branch`(台账 A118)。杂项 docs 直接在 main 上 commit+push,不借道功能分支。
4. **spec 先于代码**:功能/行为票先立 `docs/spec/00NN`(三件套 + 用户过目);**spec commit 必须是本分支第一个 commit**。编号用 `node D:/code/mianyang/tools/spec-next.mjs` 取(扫全目录,分目录后 `ls | tail` 已失效;不写死数字于任何笔记);**新 spec 放 `docs/spec/` 根(当前 sprint),sprint 换季后搬进 `docs/spec/<代号>/`**(规矩见 `docs/spec/README.md`)。
5. **验证 → commit → push → 才 move QA**:验证绿 → `commit` → `git push` → `git ls-remote origin <branch>` 回读 sha == 本地 HEAD → 才 `move QA`。**顺序不可换**:Runner 入库瞬间 `fetch` + `detach origin/<branch>`,push 晚一步它测的就是旧 commit(535 实锤)。
6. **验证清单先落票面**:`## 验证清单`(**不是「验收清单」**,解析器只认前者)+ 每条 `- [ ]` + `e2e:all` 或 `e2e:web/e2e/x.spec.ts`(**整行只写路径,任何括号注释都会被当过滤正则 → 0 执行**)或 `api.http:<说明>` 或 `manual test:<可独立照做的步骤>`。自检:跑 `D:\code\yangzhou-qa\script\qa-runner\checklist.mjs` 的 `parseChecklist` + `planSummary`(e2e 正确、unknown 空;有 manual 条目 → 转人工而非建 PR)。

**交票不停手,取活七源(2026-12-20 立;2026-12-19 扩源+定停手判据)**:开发 agent 到 `move QA` 为止;e2e/api.http 归 QA,不建 PR(PR 由 Runner 或原开发者在手测通过后建)。交票后按 `workflow.md` §11.1 **七源**取活(① failed check ② 通过的 manual test ③ failed QA ④ 当前 sprint 本人 To Do 第一项 ⑤ 本人 backlog(提案) ⑥ 未派工票(提案) ⑦ 不计 WIP 的主线维护:侦察/复测台账/PR 巡检/下票预研),**取到即开工,不等指令**。停手只有一种合法条件:**§11.2 五条判据全满**(三表无红 + 1–4 源空 + 5/6 源提案已发 + 7 源已尽 + handoff 已写)。**等待人工手测不算停手理由**——WIP 仍有额度就必须继续取活。违反判据停手 = 空转事故。

> 七源清单一次拿全:`node D:/code/mianyang/tools/next-work.mjs --as 老大`(只读;唤醒时引擎 notify-wake 自动带未读通知摘要进唤醒语)。


## 真相源(动笔前按触发条件读)

**领域与需求:**

- **命名实体或写用户可见文案前** → 词汇表 `D:\obsidian\projects\yangzhou\CONTEXT.md`(**Item** 不是 Task;Workspace/Project/Team/Member/Attribute/**Requirement**/**Capability**)
- **实现引擎、实体关系或输出形态前** → `D:\obsidian\projects\yangzhou\DOMAIN.md`(判定 5 形态、绿黄红聚合规则、领域规则 6 条)
- **实现某张票时** → YPJ item(票自带验收清单;spec 对应 `docs/spec/00NN`)
- **做 ItemGroup/视图/导航类功能前** → `docs/requirement/ItemGroup PRD.md`(§28.2 Phase 划分)
- **做甘特图功能前** → `docs/requirement/甘特图 SRS.md`(v4 开发基线;渲染真值表/包络/排序/徽标/互算全分支)
- **动 schema 或架构前** → `docs/adr/`(0001 三层容器 / 0002 Item 同质树 / 0003 统一属性 / 0004 monorepo 与工具链)
- **写调研/对标类文档前** → 放 `D:\obsidian\projects\yangzhou\`(Obsidian vault),repo 不存(2026-10-14 定)
- **需求类文档一律 SRS 格式**(2026-11-21 定,甘特图 SRS v4 起):目的与范围/术语/数据语义/分支真值表/验收标准/开放决策清单,单一真相源不与旧格式并存

**流程与操作(docs/agent/,按触发必读):**

- **开票/推进状态/指派/排期/分支/PR/合并/sprint 收口前** → `docs/agent/workflow.md`
- **排 sprint/切 sprint/中途插入票/定 sprint 类型与容量前** → `docs/agent/sprint-rules.md`(主题 vs 周期、插入门、建票默认 backlog、收口账本)
- **写 spec/设计/实现/交付/验收/诊断前** → `docs/agent/development.md`
- **写或跑任何测试(单元/集成/E2E/api.http)或手工验收前** → `docs/agent/testing.md`;写/改后端测试、新建迁移、动 AbstractApiTest、跑 gradle 验证另必读 skill `.agents/skills/backend-testing/SKILL.md`;写/改前端测试、新增前端功能、动 vitest 配置/覆盖率阈值另必读 skill `.agents/skills/frontend-testing/SKILL.md`

**层级规则(2026-12-21 明确)**:规则冲突优先序 = **用户口述 > 本文件(AGENTS.md)> `workflow.md`/专项文档 > `.scratch/handoff`**。**handoff 只存状态快照,不存规则**——handoff 里任何「以本节为准」「第 N 条口径」一律无效,规则看 `workflow.md`;发现冲突 → 按 workflow.md 执行并上报用户(台账 A117)。
- **起停容器/查端口/动数据库/杀进程/CLI 中文乱码** → `docs/agent/environment.md`
- **测试红/bug/异常行为,处理前** → `docs/agent/troubleshooting.md`(处理后必记台账)

## 架构与领域硬约束(MUST)

- `domain` 零 Spring/DB 依赖——引擎是纯函数(独立 Gradle 模块,与 chess 单体「禁止 domain 包」约定不同,属有意为之,ADR-0002/0003 的物理形态)
- 角色永不进匹配输入(ADR-0003);等级刻度 1–4;presence 需求为默认,min-level 只用于关键路径
- 用户可见文案中文优先,文案外置
- **永不用 JDBC client**(JdbcTemplate/JdbcOperations)——跨表/投影/批量/级联一律 repository `@Query`/`@Modifying`(Repositories.kt,ADR-0004 唯一授权扩展点)
- Spring Data JDBC + Flyway;禁 JPA/Hibernate/Exposed/BaseEntity 继承
- 实体主构造直接声明 `id`/`objectId`/`createdAt`/`updatedAt`;`objectId` 在 Kotlin 生成
- 对外只暴露公共 ID(`projectId`/`itemId`),永不暴露内部数字 id;FK 用 `object_id` UUID 列
- migration 用 SQL identity + 命名约束;枚举 = Kotlin enum + VARCHAR + CHECK 约束
- 改 `backend/domain` 实体/引擎签名 → 同步 `docs/architecture/domain.puml`;改 Flyway schema → 同步 `entities.puml`(只画领域字段,parentId 反转为父侧 children);两图顶部一律 `hide empty members`,不提交生成图片

## 代码与契约(MUST)

- 尽量 `val`;实体/DTO 用不可变 data class;更新用 `copy(...)` + save,用返回实例
- 命名分层:domain 与 persistence 共用裸名(包即命名空间,同文件两用时 import 别名);API 线型一律语义后缀(`XxxRequest`/`XxxResponse`),裸名永无三义
- `api` 模块业务垂直切片收敛 `yangzhou.api.business.<slice>`(project / item / attribute / …,实体+DTO+service+controller 同包);非业务归位 `config`(装配)/ `security` / `general` / `error`(ADR-0007)
- service fail-fast 抛业务异常;HTTP 映射集中 GlobalExceptionHandler;统一错误形状(code/message/path/可选 fields);请求校验用 Bean Validation
- OpenAPI + Scalar(不用 Swagger UI/Knife4j);Controller 类级 `@RequestMapping("/api")` 只扛 API 前缀,资源段全在方法级
- **改 REST API(新增/改参数/删端点)必须同步手测脚本 `backend/script/api.http`**
- 不加 mapstruct,slice 内手写小 mapper;**日志**:SLF4J/Logback + `backend/api/src/main/resources/logback-spring.xml`(YPJ-427 新决策:控制台 + prod `logs/` 滚动文件,pattern 含 `类简名:行号` 与 `[线程]`);级别仍在 YAML;MDC/traceId 归 YPJ-428

## 开发与交付原则(默认,细则见 `docs/agent/development.md`)

- **实现归开发会话,调度/审计归 boss**:boss 只做看板核对/派活/唤醒/环境指路/收尾链审计/台账,**不写码、不跑验证、不 commit/push、不替开发改票面状态**(细则 `workflow.md` §3);越界 = 自己实现自己验,审计不成立
- 票即计划;无 spec 不开工;外科手术式改动,不顺手重构无关代码
- 最简可行实现,不加投机抽象;非平凡行为变更必须带测试
- 格式化走工具链(backend `gradle ktlintFormat`、web `pnpm run format`;CI 有 format check)
- 声称完成前跑通相关验证(后端 = `gradle build` + `integrationTest` 绿 + bootRun 能启动);验证绿 → commit → **push** → 票面追加 `## 验证清单` → `move QA` + 指派留在开发者本人名下(2026-12-18 用户修,不派 QA Agent/me)——e2e/api.http 归 QA,开发不跑、不建 PR(PR 由 QA/原开发者按 workflow.md 出;**agent 本地验证 ≠ QA/用户验收**);交票后按 §11.1 七源取活不空转(停手判据 §11.2)
- **架构破坏必须显要标注**:凡偏离 ADR/既定架构处,在 spec/PR/报告中专节置顶 + 加粗,不得混在设计细节里带过(2026-10-17 定)
- 每验证绿点就地 commit(消息带票号);PR squash 进 main,本地分支永久保留不删

## 环境红线(MUST,细则见 `docs/agent/environment.md`)

- 三 profile:**3000(web)+8080 = prod/PM 真实数据 · 3001(web)+8081 = dev 仅手工测试、禁自动化 · 8082 = test 唯一自动化主场(库 `yangzhou_test`)**
- e2e/api.http 等自动化**只打 8082**;动 PM 数据前确认 yz session 指 prod(api 8080)
- **不要猜前端或后端是否已运行**——需要运行环境的,告知所需环境、命令,向用户确认
- 前端命令必须在 `web/` 目录下执行;停服务按端口找 PID,**严禁 `taskkill /IM node.exe`**
- **Playwright 版本与浏览器缓存禁动**(2026-12-04 拍板):本机现役配对 = `@playwright/test 1.65.0` ↔ chromium **1254**(`%LOCALAPPDATA%\ms-playwright\`),**本地禁跑 `playwright install`**;e2e 报浏览器缺失 = 包版本被搬动,退包不装浏览器;升 playwright = 包+浏览器同批的独立决策票(A80/A84 两次事故)
- context-mode 批处理实跑 PowerShell(`&&`、`find`、`/dev/null` 会挂;简单命令直接 Bash)

## 验收纪律(MUST,七规全文见 `docs/agent/development.md` §诊断交付七规)

- 验收 = **用户主路径**测试绿;归因必须实锤(查库/直调),未实锤只标假设
- 品味型两可设计动工前摆方案给用户拍板,不代选;交用户复验前先做最小数据探针
- **agent 代做手工测试,通过后**(2026-12-22 用户定):①**单独发一条 comment,正文就写「通过」两个字**(开发者以此触发建 PR;夹在长文里不算);②完整结果数据另发一条;③把票 assign 回**原开发者**。
  - **查原开发者**:看票面活动流 `item_activity` —— 取**进入 In Progress 之前最后一次** `assigned`/`reassigned` 的 `new_value`(建票 assigned 可能是 QA 挂的,不可靠;2026-12-22 YPJ-154 实锤:建票挂老二,17:05 才 reassign 给老大开发)。**禁 `git log --format=%an`** —— 老大/老二共用同一 git 身份 `Jiang Chuanwei`,只能得出「同一个人」。查不准就问。
  - **评论一律走 API 提交**:`yz items comment` 多行文本**只存首行**(2026-12-22 实锤,572/573 各只落了 65 字符标题行,「通过」被截掉),用 `curl -X POST /api/items/{itemId}/comments` + `--data-binary @file`(JSON `{"body": ...}`)。另:dev-switch/prod-switch 处于 detached HEAD,此时 `git commit` 会产生**孤儿 commit**(push 显示 everything up-to-date 是假绿)——落文档先 `git switch main`。
