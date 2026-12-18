# Spec 0319 — YPJ-548 QA Runner 控制台写入阻塞主循环

> 2026-12-17 实锤:常驻 Runner 在 YPJ-530 的 `app-infra build test` 之后**整进程静默停摆 18 分钟**,`run.log` 与终端同时停在同一行,无环境故障 comment、无状态变化;用户取消终端选中后立刻继续。本票修根因:**终端写入永不阻塞主循环 + `run.log` 先于控制台落盘**。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `node script/qa-runner/main.mjs`(常驻 / `--once` / `--dry-run`) |
| 数据面 | 无(不碰 DB / 票面 / state.json) |
| 视图 | 无 UI;只有控制台 stdout/stderr 与 `run.log` |
| 可观测面 | `run.log` 行格式**不变**(`UTC ISO 空格 msg\n`);控制台行格式**不变**(`[qa] 本地时刻 <票号> msg`) |
| 反向操作 | revert 即回旧行为(纯输出路径) |

## 1. 根因

Windows 控制台 **QuickEdit**:选中即暂停读 stdout → 写端(`console.log`)同步阻塞 → Node 主循环卡死 → 后续 `appendFileSync`(在 `console.log` 之后)也不再执行 → 看起来与「环境故障」同样无症状。

两处缺陷:

1. `runOne` 的 `log()` 是 `qlog(...)` **先**、`appendFileSync` **后** —— 证据丢了,现场只剩「停在最后一行」。
2. `console.log` 是同步阻塞写,**没有**「终端不读就不写」的降级路径。

## 2. 需求

- `log()` 顺序反转:**先 `appendFileSync(run.log)`,再写控制台**。
- 控制台写不得阻塞主循环:`process.stdout.write` 返回 `false`(缓冲已满/终端停读)时**丢弃后续控制台行**,不等待 `drain`;`drain` 事件后再恢复打印。`run.log` 始终完整(已先行落盘)。
- 轮询级 `qlog`/`qerr`(账号行、置顶失败、环境故障、致命)走同一条非阻塞路径 —— 它们同样会卡主循环。
- `run.log` 格式、控制台行内容**逐字不变**。
- **不实现** `--quiet`(票面写「或」,二选一):丢弃策略已覆盖「终端不读」场景,少一个开关。

## 3. 详细设计

新模块 `script/qa-runner/log.mjs`(两个小助手,单测可注入 stream):

```js
export function consoleWriter(stream)          // 返回 (line) => void:write 返回 false → 置 blocked 丢弃;drain → 解除
export function fileAppender(file)             // 返回 (msg) => void:`${new Date().toISOString()} ${msg}\n` 追加
export function makeLogger({ runDir, qlog })   // 票级:先落 run.log,再 qlog(msg) —— 顺序即需求
```

`main.mjs` 改动(3 处):

| 位置 | 现状 | 改为 |
| --- | --- | --- |
| 顶部 `qlog`/`qerr` | `console.log` / `console.error` | `const outLine = consoleWriter(process.stdout)` / `errLine`(stderr 同理);`qlog = (m) => outLine(\`[qa] ${ts()} ${m}\n\`)` |
| `runOne` 的 `log()` | `qlog` 先、`appendFileSync` 后 | `makeLogger({ runDir, qlog: (m) => qlog(\`${row.number} ${m}\`) })` |

**否决的备选**:①`--quiet` 开关(见上);②给 `console.log` 打全局补丁(隐式、影响第三方输出,规格 0314 已驳);③改写 `proc.mjs` 不必要 —— 子进程本来就是 `pipe`(非 `inherit`),其输出不经控制台,不受 QuickEdit 影响。

**残留风险**:终端选中期间的**控制台**行会丢(Runner 恢复后不补打)。这是有意的取舍 —— `run.log` 是权威证据,控制台只为人看「还在跑」。

## 4. 测试

新增 `script/qa-runner/log.test.mjs`(node:test,无包):

| # | 断言 |
| --- | --- |
| L1 | `consoleWriter`:`write` 返回 `false` 后,后续行**不再写 stream**(丢弃),不抛不阻塞 |
| L2 | `drain` 事件后恢复打印 |
| L3 | `makeLogger`:**先**落文件再 `qlog` —— 在 `qlog` 回调里读 `run.log`,该行已在(断言顺序) |
| L4 | `run.log` 行格式 = `^\d{4}-...Z ` + msg + `\n`(格式不变) |

既有 `node --test script/qa-runner/*.test.mjs` 必须全绿。

## 5. 手工测试用例

| # | 步骤 | 预期 |
| --- | --- | --- |
| T1 | 用本分支代码起 Runner,PowerShell 窗口里选中文字 5 分钟不放 | 轮询照常(票有状态变化),`run.log` 时间戳持续推进;取消选中后控制台接着打印 |
| T2 | 正常场景(不选中)跑一票 | 控制台输出与改前逐字一致 |
| T3 | `run.log` 抽查 | 仍 `UTC ISO 空格 msg`,无缺行 |