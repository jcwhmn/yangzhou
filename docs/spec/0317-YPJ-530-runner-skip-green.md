# 0317 — YPJ-530:QA Runner 同 headSha 重跑不重复已绿步骤(从失败点续跑)

**状态:** 实现中
**日期:** 2026-12-17
**来源:** 2026-12-19 实录 YPJ-522:PR 创建失败 → 回派 → 重跑,`build test`(bootJar + 镜像)与 api.http 全部重来,但分支 sha 未变、上轮已绿。
**性质:** `script/qa-runner/` 行为修复;零后端、零 schema、零契约变更

---

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | QA runner `runOne` 的阶段链(checkout → install → 重建 test → e2e → api.http);无其他调用方 |
| 数据面 | `state.json` 的 `items[itemId]` 新增可选 `steps` 字段(向后兼容:旧 state 无此字段 = 全量重跑) |
| 视图 | 票面 comment 不变(复用上轮结果时仍写「全绿」,runDir 指向本轮目录) |
| 可观测面 | 控制台/run.log 跳过的阶段输出 `<阶段> 同 sha 已绿,跳过`;本轮 `build.log` 内容为 `cached` |
| 反向操作 | 删 `state.json` 或 `steps` 字段即回到全量重跑;sha 变化自动作废缓存 |

## 1. 需求(票面直引)

- state 已记 headSha/runDir:rework 重跑时同 headSha 且对应步骤已绿 → 跳过已绿步骤,从失败点续跑。

## 2. 代码级改法

1. `state.mjs`:
   - `cachedSteps(state, itemId, sha)` —— `items[itemId].steps.headSha === sha` 时返回该记录,否则返回 `{ headSha: sha }`(**sha 变即作废**,旧 `steps` 由下一次 `markStep` 覆盖)。
   - `markStep(state, itemId, sha, step, value)` —— 写入 `steps[step]`;`headSha` 不一致时先整体重置再写(防跨 sha 混用)。
   - `markDone(...)` 保留既有 `steps`(不改写条目即丢缓存,create-pr 失败后的续跑才有意义)。
2. `main.mjs`(阶段守卫,顺序不变):
   - `pnpm install` / `重建 test`:命中缓存 → 只记日志;**仅 green 才落缓存**。
   - `e2e` / `api.http`:命中缓存 → 复用上轮结果对象(裁剪版:`{ok,passed,total,failed:[]}` / `{ok,summary}`),不再执行;结果红 → 写 `null` 覆盖(下次重跑)。
   - `e2e`/`api.http` 的缓存键额外带 `planKey`(清单里 e2e 过滤串 / apiHttp 开关)——**改了验证清单但 sha 未变时不得复用旧结果**(会拿旧过滤的绿充数)。
   - 每落一步即 `saveState`(进程被 kill 也保住已完成步骤)。
3. **否决备选**:复用上轮 `runDir` 直接跳过整个 `runOne`(同一 sha 若换失败原因就永远不重跑,且 state 的 `alreadyDone` 已负责「同 QA 入口时刻不重跑」);把缓存放内存(重启即失,而 rework 常跨进程)。

**口径**:缓存单位是**阶段**,不是票;`qaEntryAt` 语义(`state.items[x].qaEntryAt`)不动,`alreadyDone` 判定不变。

## 3. 用例矩阵(`state.test.mjs`,node:test)

| # | 动作 | 断言 |
|---|---|---|
| D1 | 同 sha 落 install/build 后读缓存 | 两步均命中 |
| D2 | sha 变化后读缓存 | 空记录(仅 `{headSha: 新 sha}`) |
| D3 | 同 sha 先绿后红(写 `null`) | 该阶段不再命中 |
| D4 | `markDone`(回派/建 PR/转人工)后遗留 `steps` | 缓存保留(可续跑) |
| D5 | sha 不一致时 `markStep` | 旧步骤全清,只留新 sha + 本步 |

## 4. 手工测试用例

纯 runner 内部逻辑,`node --test script/qa-runner/*.test.mjs` 覆盖;真实「PR 创建失败→重跑」路径不可控复现,不落 manual-cases。可粗验:同 sha 连续两轮(第二次人为让某阶段失败)→ 控制台第二轮出现「pnpm install / 重建 test 同 sha 已绿,跳过」,总时长显著缩短。