# Spec 0329 — YPJ-558 QA Runner 网络韧性

## 目的与范围
Runner(yangzhou-qa/script/qa-runner/)对 8080 后端的任何网络级 fetch 失败会沿 `main().catch` 顶层 `exit(1)` 杀掉整个进程(2026-12-17 实锤 ×2:12:03 / 14:35,均对应 prod api 不可达窗口),队列停摆需人工重启。本票把 fetch 层与主循环加韧,**不改任何判定逻辑**(verdict/checklist/退避记账均不动)。

## 术语
- 网络级失败:`fetch()` reject(TypeError: fetch failed),区别于 HTTP 4xx/5xx(ApiError)。

## 数据语义
- 无 schema 变更;退避记账(`state.json` attempted/env-failure)语义不变。

## 分支真值表
| 场景 | 现行为 | 新行为 |
| --- | --- | --- |
| fetch reject(连接拒绝/重置/超时) | 直接抛穿 → 进程死 | 同一请求重试 3 次(1s/4s/16s 指数退避),仍败 → 按原逻辑抛出 |
| fetch 无响应悬挂 | 永久挂 | `AbortSignal.timeout(30s)` → 视为网络级失败走重试 |
| HTTP 401 | 重登一次 | 不变 |
| HTTP 4xx/5xx | ApiError 抛出 | 不变(仍走各调用点既有分支) |
| 主循环单票处理抛错 | 顶层 catch → exit(1) | try-catch 记 console,进下一轮;顶层 catch 保留为最后防线 |
| 8082 慢 boot(waitHealthy 超时) | 判环境故障退避 | 不变(本票不做,可选后续) |

## 验收标准
- 8080 短暂不可达(<30s)时 Runner 进程存活,恢复后继续跑票
- 单票处理抛错不杀进程
- `node --test script/qa-runner/*.test.mjs` 全绿

## 开放决策清单
- 重试次数/退避值(1s/4s/16s ×3)为拍脑袋保守值,如需调参另票。
