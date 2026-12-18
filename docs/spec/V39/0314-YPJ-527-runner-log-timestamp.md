# Spec 0314 — YPJ-527 QA Runner 控制台日志加时间戳

> Runner 常驻轮询,长跑(`app-infra build test` 数分钟、e2e 全量 5–7 分钟)期间控制台行无时间,人无法判断「在干活」还是「卡死」。本票只加时间前缀,**不改任何既有输出内容**。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `node script/qa-runner/main.mjs`(常驻 / `--once` / `--dry-run` 三种跑法) |
| 数据面 | 无(不碰 DB / 票面) |
| 视图 | 无 UI;只有控制台 stdout/stderr |
| 可观测面 | `run.log` 文件**已有** ISO 时间戳(`${new Date().toISOString()} ${msg}`),**不动**;只改控制台 |
| 反向操作 | 无需(纯输出格式) |

## 1. 需求

- `main.mjs` 中所有以 `[qa]` 开头的 console 行,时间插在 `[qa]` 之后、内容之前:`[qa] 2026-12-19 14:32:05 <票号> <消息>`。
- `[dry-run]` 行同样加时间前缀(`[dry-run] <时间> ...`)。
- **时间用本地时间**(`YYYY-MM-DD HH:mm:ss`),与 `run.log` 的 UTC ISO 并存:控制台给人看,run.log 给机器比对。
- 既有内容(票号、消息、字段顺序)**逐字不变**,只多前缀。

## 2. 详细设计

`script/qa-runner/main.mjs` 顶部加两个小助手,替换全部 7 处 console 站点:

```js
const ts = () => { const d = new Date(); const p = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`; };
const qlog = (msg) => console.log(`[qa] ${ts()} ${msg}`);   // 票号由调用方拼在 msg 开头
const qerr = (msg) => console.error(`[qa] ${ts()} ${msg}`);
```

替换清单(现有行号):

| 位置 | 现状 | 改为 |
| --- | --- | --- |
| L49 | `console.log('[qa] 账号 …')` | `qlog('账号 …')`(无票号,保持无) |
| L61 | `console.error('[qa] ${row.number} 运行异常:…')` | `qerr('${row.number} 运行异常:…')` |
| L86 | `console.log('[dry-run] …')` | `console.log('[dry-run] ' + ts() + ' …')` |
| L101 | `log()` 内的 `console.log('[qa] ${row.number} ${msg}')` | `qlog('${row.number} ${msg}')` |
| L305 | `console.log('[qa] ${row.number} 置顶失败…')` | `qlog(...)` |
| L328 | `console.error('[qa] ${row.number} 环境故障…')` | `qerr(...)` |
| L332 | `console.error('[qa] 致命:…')` | `qerr('致命:…')` |

**否决的备选**:①给 `console.log/error` 全局打补丁(monkey patch)——隐式、影响第三方库输出,驳回;②把时间塞进 run.log 已有格式——run.log 已是 ISO,重复,驳回。

## 3. 测试

纯输出格式变更(trivial):按 `AGENTS.md 开发与交付原则`,不新增单测;验证 = 三种跑法各跑一次,肉眼核对前缀与既有内容不变。既有 `checklist / queue / verdict / verify` 测试必须仍绿(`npm test` 无包,直接 `node --test script/qa-runner/*.test.mjs`)。

## 4. 手工测试用例

| # | 步骤 | 预期 |
| --- | --- | --- |
| T1 | `node script/qa-runner/main.mjs --dry-run` | 每行 `[dry-run] 2026-… …`,内容与改前一致 |
| T2 | `node script/qa-runner/main.mjs --once`(队列空时) | 账号行带时间;无票可跑时正常退出 |
| T3 | 有票在跑时(如 523 在 QA) | `[qa] … 开始 / 分支就绪 / 跑 e2e` 每行都带时间,时序可读 |