# spec 0226 — YPJ-361 测试经验沉淀:backend-testing 修订 + frontend-testing 新建

> 票:YPJ-361(用户 2026-12-04 指示;建票 2h)。性质:skill/文档,不动生产代码与 CI。

## 需求

YPJ-318 系(spec 0205–0225,11 月底至今)沉淀了大量测试实操教训,分散在 spec As-built/脚手架结论与 handoff 里,不可检索。用户指示:修订现有 backend skill、新建 frontend skill,并挂接 AGENTS.md 真相源——此后新增前后端功能,相应测试跟上(靠 skill 触发词 + 真相源行保证,不靠人记)。

### 范围

- `.agents/skills/backend-testing/SKILL.md`:增量修订,不重写。
- `.agents/skills/frontend-testing/SKILL.md`:新建,结构与 backend skill 同口径(YAML description 触发词 + 正文操作规矩 + 真相源指针)。
- `AGENTS.md` §真相源:测试行补 frontend skill 触发。

### 非目标

- 不动生产代码/CI 配置/既有测试;skill 不复制 `testing.md` 正文(操作规矩与指针为主,机制真相源仍指 testing.md/vitest.config.mts)。

## 教训清单 → 落点(即设计)

### backend-testing 增量(两节,插在「跑法」前)

| 教训 | 来源 | 落点 |
|---|---|---|
| 覆盖率门禁口径:`coverageGateClasses`(范围)+ `minimum`(阈值),**先绿后门**(落地当日必须达标),口径诚实(门禁=业务类,报告工件仍全模块) | spec 0206/0210 | 新节「覆盖率门禁」 |
| **反向探针方法论**:改错一段生产行为 → 预期红 → 还原;测试与门禁都要探针实锤后才算落地 | spec 0223(3 红 5 例)/0225(lib 99→红) | 同节 |
| CI 红取证口径:秒挂(<40s)+ `Could not find …jar` + main 同挂 + 本机同 URL 200 → runner 网络,非代码;不排查代码,等恢复 rerun;必记台账 | 2026-12-04 事故(#325/#326/#327) | 新节「CI 红先取证」 |

### frontend-testing 新建(八节)

| 节 | 内容 | 来源 |
|---|---|---|
| 双轨定位 | 单测(vitest+jsdom+RTL,业务逻辑/组件行为)vs e2e(Playwright,视觉与端到端);页面归 e2e 不硬造单测 | 0212/0214 |
| 命令 | `npm test`(=vitest run --coverage)、tsc、format(check 前先 --write)、ratio;**过滤路径必须 `web/` 根跑** | 0212 + handoff |
| spec 先行与矩阵 | 测试票 spec 编号接续、spec commit 先于任何测试代码;用例矩阵(动作→断言);例数 ±允许记 As-built 不凑数;缺口句柄级如实记 | 0215–0223 惯例 |
| scaffold 惯例 | 每区域一份 `testUtils.ts`;mock 重置放 `afterEach`(rejected mock 全可测);`useState(initial)` 固化 props 的组件首渲染给完整初值 | 0222/0223 |
| MUI 交互坑 | 菜单开→其余 UI `aria-hidden`(先点选项关菜单再 `getByRole`);`Dropdown` 用 `fireEvent.click`;Autocomplete 有 `openOnFocus`→`focus` 否则 `mouseDown`;`TextField` 的 aria-label 不落 input→`queryAllByRole("textbox").filter(!readonly)`;Chip disabled 可断言但 click 仍触发 | 0221–0223 脚手架结论 |
| 覆盖口径与门禁 | include=三目录 glob(排 types/texts),**白名单废止、后续票不再补**;thresholds 方案甲(per-glob,纯逻辑行≥95/分支≥90);探针实锤;json reporter 单跑覆盖 vitest-report.json → 本地 ratio 假红(现状,待拍板) | 0224/0225 |
| 比例门禁 | 8:1(分子 vitest numTotalTests,分母 playwright `test()` 静态计数),读 testing.md | 0214 |
| 动态路由目录 | 模式含括号才需 `[[]key[]]` 转义;`app/**` 直接匹配 `[key]` 目录 | 0212 + 0224 |

### AGENTS.md 挂接(一行)

测试真相源行补:`;写/改前端测试、新增前端功能另必读 skill .agents/skills/frontend-testing/SKILL.md`(与 backend 半句对称)。

### 否决的备选

1. **教训只进 handoff/不立 skill**——否决:handoff 换届即归档,不可检索、不可触发;skill 有 description 触发词,能被自动加载。
2. **全量重写 backend skill**——否决:存量内容(双轨/单测优先/需求矩阵/Clock)仍准确,重写引入回归风险;增量修订即可。
3. **skill 复制 testing.md 正文**——否决:双真相源必然漂移;skill 放操作规矩,机制数字留 testing.md/spec,指针互链。

## 手工测试用例(供用户复验)

1. 两 skill 文件 YAML frontmatter 合法(name/description),触发词覆盖「写测试/测试红/新表迁移/覆盖率门禁」(backend)与「写前端测试/组件测试/覆盖率/ratio」(frontend)。
2. 新会话说「写个组件测试」能命中 frontend-testing description(用户体感验证)。
3. `AGENTS.md` 真相源行与两 skill 路径实存一致。

## 验收标准(票面)

- [ ] 两 skill 就位,YAML description 触发词与 backend skill 同口径
- [ ] AGENTS.md 真相源挂接 frontend-testing
- [ ] 新条目均可溯源到 spec 号/票号

## 后端测试结构约定(2026-12-04 用户拍板,grill 九问闭合)

YPJ-361 review 过程中用户追加拍板,并入本票(均写入 backend-testing skill 新节「方法级 @Nested 结构与 fixture 函数」):

1. **@Nested 全域**:每个方法级被测对象(service 方法、domain 构造/校验、repository 自定义 SQL、controller 端点)一个 `@Nested inner class`,类名 = 方法名(无方法名用 `Init`);单用例也嵌套隔离;用例名 = backtick should 句式。已实锤:并行 = Gradle maxParallelForks + JUnit 内部并行显式关,@Nested 零影响;ratio 计数 classname `Outer$Nested` 照计。
2. **fixture 函数 `aXxx(缺省常用值...)`**:可空参数 = 显式造缺位;**被测分支显式传参**,缺省只给无关字段;`now()` 缺省只给时间无关测试;批量数据三层(显式组合 / 缺省容器确定性派生禁随机 / test resources 逃生口);**禁 Java 式 Builder 类**(Kotlin 缺省+命名参数 = Object Mother+Builder 合体,见下)。
3. **builder 谱系结论**(用户问:builder 是不是 Java 专属的退而求其次?):是——Java 无缺省/命名参数才有 GOOS Test Data Builder 与 Lombok @Builder;Kotlin 下 `aXxx()` 即第一顺位习语,本仓 data class + `copy()` 齐(备),fixture 覆盖走单调用不用 copy 链(缺省语义只住 builder 一处)。
4. **位置**:unit 与 integrationTest 各源集各放 fixture 文件,不上 testFixtures 插件;源集分离的 fixture 冗余 = 用户有意接受的代价(防「合并源集」翻案)。集成侧 builder 造请求 DTO,入库走 REST seam。
5. **存量不集中改**:新码必须,改到旧文件顺手迁,无专项迁移票。

## As-built(2026-12-04,agent 侧验证完成,待用户复验)

- **backend-testing 增量**(3691a20b):新增两节——「覆盖率门禁(先绿后门)」(coverageGateClasses/minimum、口径诚实、反向探针方法论,源 0206/0210/0223/0225)与「CI 红先取证」(2026-12-04 事故口径);YAML description 补「新增后端功能」「覆盖率门禁/coverage」触发词。存量节未动。
- **frontend-testing 新建**(3691a20b):八节——双轨/spec 先行与矩阵/命令(web 根)/scaffold 惯例/MUI 交互坑/覆盖口径与门禁(方案甲+探针+json reporter 现状)/比例门禁 8:1/流程纪律;每条目标 spec 号/票号可溯源。
- **AGENTS.md 挂接**(45a2cfb0):测试真相源行补 frontend-testing 半句(写/改前端测试、新增前端功能、动 vitest 配置/阈值时必读),与 backend 半句对称。
- **验证**:两 skill frontmatter 解析合法(name/description 在位);AGENTS.md 引用路径与实存文件一致;无生产代码/CI 变更。
- **手工验证留给用户**:新会话触发体感(说「写个组件测试」应命中 frontend-testing)。
- **需求面变化**:AGENTS.md 真相源 +1 行(加严,不放松;符合宪法「项目级可加严」)。

### 增补(同日第二轮,后端结构约定落盘)

- backend-testing skill 新增「方法级 @Nested 结构与 fixture 函数」节(上述拍板 1–5 全量落文);frontend-testing skill scaffold 节补 `makeXxx(over: Partial<T>)` fixture 工厂惯例(前端 0223 起已是现状,与后端对称)。
