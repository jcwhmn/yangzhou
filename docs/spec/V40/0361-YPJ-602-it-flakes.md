# spec 0361 — YPJ-602 integrationTest 两例既有 flake 收口(A94 访问日志时序 / A145 候选排序 tie)

> 来源:YPJ-602 票面(台账 A94、A145;均在 YPJ-593 第 2 轮验证时复现并归因)。预估 3h → **单切片**(纯测试改动,无产品码、无 schema 变更)。

## 1. 目的与范围

把两例「与本票无关、却在验证时把 integrationTest 打红」的既有测试收口成**确定性**的,让「全量 626 例 = 0 fail」重新成为可判据的绿灯信号。

范围:只改测试源码(两处断言)。**不动产品码、不改日志写出时机、不动排序引擎**。
范围外:`spec-next.mjs` 的取号 bug(另见台账 A146)不在本票。

## 2. 影响面清单

| 面 | 要回答什么 |
|---|---|
| 入口 | `gradle :api:integrationTest`(全量 / 单类);CI 无独立流水线 |
| 数据面 | 只读既有 seed(成员/能力/项目),无 schema、无迁移 |
| 视图 | 无(测试代码) |
| 可观测面 | 无新增日志/指标;断言失败信息会更好读(打印行级内容) |
| 反向操作 | 无状态;断言放宽后仍能抓住真正回归(见 §3 断言口径) |

## 3. 详细设计(代码级)

### 3.1 `AccessLogFilterTest` 401 用例(时序竞态)

现状:`assertTrue("method=POST path=/api/projects status=401" in captured)` —— `AccessLogFilter` 在 `finally` 写访问行,`RestTestTemplate` 在响应写完即可断言 → 日志可能晚 10+ms 到,断言赌线程调度(实测连跑 3/3 红)。

改法:
- 新增本类私有小轮询 `waitForLog(captured, needle, timeoutMs = 2000, stepMs = 20)`:循环 `captured.toString()`,命中即返回该文本,超时返回最后一次快照。**不引 Awaitility 依赖**(项目未装;一个 6 行循环足够)。
- 401 用例先 `waitForLog(… "status=401")`,再对**该用例自己那一行**做 absent 断言(顺带按 A94 的处置把 absent 收窄到行级):
  ```kotlin
  val line = logs.lines().single { "method=POST path=/api/projects status=401" in it }
  assertFalse("handler=" in line, line)   // JWT 短路在 interceptor 之前
  assertFalse("body=" in line, line)      // 短路时 body 未被下游消费
  ```
  这样即使 `CapturedOutput` 里还残留同 JVM 先前用例的行(A94 机制),也不会误判。
- 另外两条用例(bootstrap / GET 级别)本身已有行级内容断言,保持不动。

### 3.2 `CandidatesApiTest` 候选排序(同分 tie)

现状:`assertEquals(listOf("小李", "me", "小王"), names)` + `list[1]` 取本人 —— 依赖同分档(YELLOW, delta=1)内的相对顺序,而候选列表查询无 `ORDER BY`,顺序随数据返回变化(全量执行顺序下实测 `[小李, 小王, me]`)。

改法(只改断言,不动引擎):
- 断言名次**结构**:`names.first() == "小李"`(rank 1 仍逐字段断言);`names.toSet() == setOf("小李","me","小王")`。
- 用 `list.first { it["displayName"] == "me" }` 取本人,后续 verdict/delta 断言原样保留。
- 在同分档上另断言「两人 verdict 都是 gap、delta 都是 1」——**语义**不变,顺序不再被承诺,注释写明「tie 顺序不承诺(无 ORDER BY)」。

**否决备选**:给引擎补显式 tie-break(按 memberId/显示名)。那会改用户可见候选顺序,属语义变更 → 另立票 + spec + PM 复核;本票只收口测试。

## 4. 切片划分

单切片:纯测试改动 2 文件,同一次全量跑即可同时验证;拆开只会多付 2 次 13 分钟。

## 5. 分支真值表

| 场景 | 改前 | 改后 |
|---|---|---|
| 401 用例,日志晚到(本次实测) | 红 | 绿(2s 内轮询命中) |
| 401 用例,`CapturedOutput` 残留别类 `handler=` 行(A94) | 可能红 | 绿(行级 absent) |
| 401 真回归(该请求确实带了 handler/body) | 红 | 仍红 |
| 候选 tie 顺序翻转 | 红 | 绿(集合 + 档位断言) |
| 候选真回归(小李不再第一 / 本人 verdict 变 surplus) | 红 | 仍红 |

## 6. 不做

- 不动 `AccessLogFilter`(不改 finally 写日志的时机/内容)。
- 不改候选引擎排序语义、不加 ORDER BY。
- 不动 `OutputCaptureExtension` 机制或其他类的 `CapturedOutput` 用例。

## 7. 验收标准

- `:api:integrationTest --tests "*AccessLogFilterTest*"` 连跑 3 次,XML failures+errors = 0。
- `:api:integrationTest --tests "*CandidatesApiTest*"` 连跑 3 次,同上。
- 一次全量 `integrationTest`:XML 汇总 failures+errors = 0(不看 BUILD 状态行,A143)。
- `gradle build` 绿(ktlint 对测试源生效)。

## 8. 开放决策(请人复核)

1. **tie 顺序不承诺**:候选同分档内顺序当前依赖 DB 返回序。测试改成集合断言等于**默认接受**这个不稳定(用户可见列表也会抖)。若要求稳定,则需引擎补 tie-break —— 请 PM 定是否另立票。
2. **轮询超时 2s**:本机实测日志 16ms 内到,2s 足够;CI 更慢的机器上仍应够(轮询不是自旋,20ms 间隔)。

## 9. As-built

(实现后回填)