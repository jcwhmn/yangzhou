# Spec 0246 — YPJ-383 BRANCH 门禁落地:两层分支阈值 + 方法论入 testing.md

> 票:YPJ-383(task,4h,V35),父票 YPJ-343,拆分子票 5/5(末张,依赖 379–382 全 Done ✓)。
> 来源:盘点 `docs/planning/2026-12-05-YPJ-343-分支缺口盘点.md` §3/§5 + handoff 2026-12-05;门禁方案两层结构用户已拍板(2026-12-05)。
> **编号勘误**:票面写「spec 0212」为旧引用(0212 已被 YPJ-337 web-vitest 占用),按编号全局递增规矩取 0246。
> 依赖确认:main = `20e94561`,379–382 四 PR(#349–352)squash 合并、item 全 Done(2026-12-05)。

## ① 需求(范围/非目标)

### 现状与实测口径(本票开工勘察,2026-12-05,`gradle test` 全量后 filtered jacocoReport)

| 层 | 类数 | BRANCH | LINE |
|---|---|---|---|
| domain `**/matching/*` | 11 | **34/34 = 100.00%** | 52/52 = 100% |
| api business 白名单(八类后缀) | 165 | **3083/3588 = 85.93%** | 4673/4700 = 99.43% |
| 两层合计 | 176 | **3117/3622 = 86.06%**(残留 505) | — |

- 与盘点的对账:盘点预测「必补后 85.15%、含①可选天花板 88.2%」;**现测 86.06% 高于必补预测**。handoff 曾按四分支未合并时的陈旧快照算出「实测天花板 83.96% → 85% 档不可达」,该结论系估计值,**被本次合并后实测推翻**:原推荐的 api ≥85% 档可达,余量 0.93pt(33 分支),为盘点原方案 0.15pt 余量的 6 倍。
- 残留 505 构成:②契约(单测口径恒缺)+ ③防御 + ④噪声 + 4 个死支/工件口径(ItemService L575/L754、ItemGroupService L638/L674,实锤见各 commit)+ 未补的①可选;另有 113 个 missed 在白名单外(Controller/Storage/Config 等,本就无门禁)。用户侧全仓 jacoco(missed 618/3906 = 84%)与此对账一致。

### 目标

1. 两层 BRANCH 门禁(先绿后门,与既有 LINE 规则并列):`domain` matching **≥95%** + `api` 白名单 **≥85%**,`element = BUNDLE`,挂 `check`。
2. **⚠️ 决策反转显要标注:本票推翻 spec 0210 §目标 4「分支覆盖率保持只报告,不设阈值」**。依据:YPJ-343 盘点 622 缺口定性 + 379–382 补测落地 + 用户 2026-12-05 拍板。前端已有分支门禁先例(spec 0225,`lib/**` 分支 ≥90),本次为后端对齐。
3. 红探针取证:两层各一,临时改错生产行为 → 预期红 → 还原,取证记 As-built(方法沿 spec 0223/0225)。
4. 方法论入 `docs/agent/testing.md`:两层阈值 + 盘点四类判定(①真业务[必补/可选]、②契约、③防御、④噪声)+ 天花板数值修正。
5. 盘点文档数值修正(在 `test/YPJ-343-branch-gap-audit` 分支修订,独立 PR):必补 84→80 可达(4 死支)、预测 85.15%/天花板 88.2%→现测 86.06%、~39 分支审计快照漂移追因(以现测 XML 为准)。

### 非目标(逐条理由)

- LINE ≥95% 两档不动(现测 99.43%/100%,余量充足)。
- 不做逐类 BRANCH 下限:DTO/内部类天然 0–90%,BUNDLE 聚合口径(spec 0210 已立,理由同)。
- cli/persistence 不纳入:cli 进程式冒烟 agent 进不去(2026-12-02 拍板);persistence 无测试源集。
- CI 零改动:`unit.yml` 已跑 `gradle check`,门禁挂 check 即自动进 CI(spec 0210 已改,本票不碰 workflow)。
- 不动 integrationTest 口径(api 的 integrationTest 不计入 exec 数据,既有解耦)。
- 零测试新增、零生产代码改动(探针临时改动不提交)。

## ② 详细设计

### 改动文件

| 文件 | 改动 |
|---|---|
| `backend/build.gradle.kts` | `coverageGateClasses` 段:加 `branchMinimum` map(`"domain" to "0.95"`, `"api" to "0.85"`);`violationRules` 追加第二条 rule(`counter = "BRANCH"`,`value = "COVEREDRATIO"`,`minimum = branchMinimum`,element 仍 BUNDLE);注释块补 BRANCH 实测行(日期+数值+调整入口) |
| `docs/agent/testing.md` | §后端覆盖率门禁:第 13 行「分支覆盖率只报告不门禁」改为两层 BRANCH 阈值口径;增补方法论小节(四类判定、天花板 86.06%、死支 4 处索引) |
| `docs/testing/manual-cases/2026-12-05-YPJ-383.md` | ③ 手工用例落档(见下) |
| (另分支)`test/YPJ-343-branch-gap-audit` | 盘点文档 §4/§5 数值修订 + 快照漂移追因小节,独立 PR |

### 设计要点与否决备选

- **两层 = 现有按模块白名单的直接映射**:`domain`→`**/matching/*`、`api`→八类后缀白名单(spec 0210 既有),各模块 violationRules 内并列一条 BRANCH rule 即可,不新增 verification task。
- 否决 A「rule includes 划层」:实测 BUNDLE 元素下 includes 清空聚合计数器、规则静默跳过(spec 0210 实锤注释),classDirectories 过滤是唯一授权路径。
- 否决 B「单层统一 85%」:引擎是绿黄红聚合的领域规则,回归代价不对称,盘点 §5 与用户拍板均取两层。
- 否决 C「api 阈值下调 0.83」:handoff 旧结论基于陈旧快照;现测 85.93% 使 0.85 可达且余量 6 倍于原方案,下调徒失门禁意义。
- 阈值余量策略:domain 0.95(现测 100%,2 个未覆盖新分支即红——引擎高危,有意从严);api 0.85(现测 85.93%,33 分支余量)。「先绿后门」当日达标 ✓。

### 红探针方案(取证后不提交)

- domain 层:临时改动 `WorkdayCalculator` 一处多分支语句使其分支失覆盖(需 ≥2 个 missed 才跌破 0.95,34 分支口径)→ 预期 `jacocoTestCoverageVerification`(domain)红,错误信息含 BRANCH → 还原绿。
- api 层:临时使某分支密集方法(如 `ItemService` 一个 ≥34 分支的方法)整体早退 → 预期 api 校验红 → 还原。
- 两探针各留红绿输出取证进 spec As-built。

## ③ 手工测试用例(落档 `docs/testing/manual-cases/2026-12-05-YPJ-383.md`)

1. `backend/` 下 `gradle build` 全绿(含 `jacocoTestCoverageVerification`,两层 LINE+BRANCH 四规则全过)。
2. 红探针复验(可选):临时改动使 domain 匹配引擎分支失覆盖 → `gradle check` 红,报告含 BRANCH 未达标 → 还原绿。
3. CI:`unit.yml` `gradle check` 绿(推送后看 Actions)。

---

## As-built

- **落地**:`backend/build.gradle.kts` 加 `branchMinimum = mapOf("domain" to "0.95", "api" to "0.85")[name]`(与 `coverageGateClasses` 同段、同 `if` 块内,两模块均有值),`violationRules` 内与 LINE 规则**并列**追加 `counter = "BRANCH"` rule(`element = BUNDLE`)。未新增 verification task、未改 workflow、未改报告工件口径。
- **门禁绿(先绿后门)**:`gradle jacocoTestCoverageVerification` 通过,两模块 LINE+BRANCH 四规则全过。
- **红探针取证(两层各一,探针已还原、未提交)**:
  - domain:临时在 `MatchingEngine.judge` 加永假死支 → `Rule violated for bundle domain: branches covered ratio is 0.92, but expected minimum is 0.95`,BUILD FAILED;测试全绿(探针不改测试)。
  - api:临时在 `workdayWindowMinutes` 加永假合取链(22 项)→ `Rule violated for bundle api: branches covered ratio is 0.84, but expected minimum is 0.85`,BUILD FAILED。
  - **方法论收获(踩坑实录)**:①`if (false && …)` 被 Kotlin 常量折叠,jacoco 看不到分支 → 探针必须用运行期不可满足的谓词(如 `LocalTime.now() == LocalTime.MAX`);②`repeat(35){}` 内的分支只算**静态分支点**(+4),不会因迭代次数累加 → 要击穿阈值必须堆**静态**合取项数(api 余量 33 分支 → 需 ≥34 missed)。
- **验证**:`gradle build`(含两模块门禁 + ktlintCheck)绿;`gradle integrationTest` **384 tests / 0 failures / 0 errors**,BUILD SUCCESSFUL in 8m42s。
- **testing.md**:门禁节改为 LINE+BRANCH 两层口径(含实测数值与调整入口);新增「缺口分支判定方法论」节(四类判定 + 4 处死支索引 + 天花板 86.06%)。
- **盘点文档修正**:另走 `test/YPJ-343-branch-gap-audit` 分支独立 PR(见下),不混入本票。
- **快照漂移追因结论(实锤)**:对 `.scratch/branch_audit/perclass.csv` 与现测 XML 逐类比对——**总 missed 漂移 −97**,与 379–382 四票清账数闭合(ItemGroupService −38、TimeEntryService −13、GithubSyncService −11、ItemService −10、MilestoneService −6、WorkdayCalculator −2、MatchingEngine −1 等;MetricsService +1 为唯一反向)。故「~39 分支不符」并非快照过期,而是三类口径差:①审计粒度 file:line(行内多分支合并)vs jacoco class 计数器;②`$内部类`/`*Kt` 合成类审计单列、门禁并入主类;③补测清账。
- 手工用例:`docs/testing/manual-cases/2026-12-05-YPJ-383.md`(2 例,第 1 例为用户复验主路径)。
