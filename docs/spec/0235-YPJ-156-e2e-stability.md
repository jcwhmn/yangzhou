# 0235 — E2E 稳定性:并发保护 + 断言窗治理(YPJ-156)

> 来源:YPJ-156 票面(2026-11-06 两起假失败复盘)+ YPJ-158 收口追加实锤。票面定性「先权衡再动,小票」。

## 一、问题(实锤清单)

1. **双套件互踩**(YPJ-155):本地两个全量套件并发起跑,globalSetup 清库(`resetDb` TRUNCATE yangzhou_test)破坏对方在途用例——静默互踩,失败形态千奇百怪。
2. **延迟尖峰打穿断言窗**:4 worker 高峰把单实例 test api 压出 **4–6.4s** 尖峰(access log durationMs 实锤,全 200 慢返回);「保存类弹窗=等响应才关」的 `toBeHidden` 默认 5s 窗被打穿(YPJ-158:project-settings PATCH 实测 max 5295ms,已就地放宽 15s,`44d93ae`)。
3. 现状:全局 `expect.timeout` 已提 **10s**(YPJ-160,POST 端点冷首击 4s+);放宽仅 project-settings 两处,**其余保存类 spec 未排查**。

## 二、候选权衡(票面三候选,逐条判定)

| 候选 | 判定 | 理由 |
|---|---|---|
| globalSetup 文件锁(并发起跑显式报错) | **采纳,仅本地生效** | 互踩只发生在本地同机(CI 每 run 独立 postgres service,物理隔离,互踩不存在);显式报错优于静默互踩 |
| 关键弹窗断言窗放宽 | **采纳,规则化治理** | 全局 10s 已覆盖实测 max 6.4s,但「保存类」统一 15s 一次排查到位,不再逐票补单例(YPJ-158 治理清单模式) |
| CI 层套件互斥 | **否决(正确性),采变体(经济性)** | CI runner 相互隔离,互斥在解一个不存在的问题;改用 `concurrency` per-ref cancel-in-progress 砍同分支过时 run,属省钱不属正确性 |

## 三、设计

### 1. globalSetup 文件锁(本地)

- 新 `web/e2e/setup-lock.mjs`:锁文件 `path.join(os.tmpdir(), "yangzhou-e2e-setup.lock")`(tmpdir 而非仓内:**被抢资源 = 本机 docker test 容器,跨 worktree 全局**),内容 `{ pid, at }` JSON。
- `acquire()`:`openSync(path, "wx")` 独占建;`EEXIST` → 读 pid → `process.kill(pid, 0)` 探活(EPERM 视为活)→ **活 = throw 显式错误**(文案含锁路径 +「确认无套件在跑后删除该文件」)/ **死 = 抢占重写**。
- `release()`:文件在且 (pid === process.pid 或 pid 已死) → unlink;pid 活且非己 → 警告保留(被合法持有着)。
- 接线:`global-setup.mjs` 在 **CI 短路之后、`resetDb()` 之前** acquire(CI 短路在先,CI 全程无锁);新增 `web/e2e/global-teardown.mjs` 调 release;`playwright.config.ts` 挂 `globalTeardown`。
- 不做 TTL/守护进程:死 pid 探活 + 错误文案给人工出路,小票够用。

### 2. 保存类 toBeHidden 统一 15s(治理规则)

**规则**:close 前最后一个动作是**发请求按钮**(POST/PUT 响应回来才关)→ `toBeHidden({ timeout: 15000 })` + 一行注释;纯淡出(取消/Esc/popover/「暂不」)维持全局 10s 不动。

本次排查落地(逐处核对动作后落窗):

| 文件 | 位置 | 前置动作 |
|---|---|---|
| `board-item-creation.spec.ts` | S2「激活并放入」/ S3 及 S3-Z「创建并激活」 | POST item + start group |
| `group-complete-disposition.spec.ts` | 处置「进…」/「确认重开」/「确认退回」 | PUT 成员 / POST reopen / POST backward |
| `group-types.spec.ts` | 「创建」 | POST group |
| `pull-estimate-guard.spec.ts` | 「确定并拉入」 | PUT 拉入 |

纯淡出不动清单(核对过,防误伤):sprint.spec 两处「暂不」(PUT 已显式 `waitForResponse` 在前)、board-item-creation「取消」、各 popover/listbox。

### 3. CI 同 ref 过时 run 取消

`e2e.yml` 加:

```yaml
concurrency:
  group: e2e-${{ github.ref }}
  cancel-in-progress: true
```

同分支连推只留最新 run(省 runner 分钟);不同 PR 互不影响。

## 四、测试与验收

- `web/e2e/setup-lock.selfcheck.mjs`(node 直跑,**不叫 `.test.` 以免被 vitest glob 收走**):独占建/活 pid 拒绝/死 pid 抢占/释放归属,自检绿。
- 探针:同机连起两个 globalSetup,第二条显式红、文案含锁路径。
- 放宽后受影响 spec 本地跑绿(需 test 容器 up)。
- 手工用例落 `docs/testing/manual-cases/2026-12-04-YPJ-156.md`。

## Out of Scope

- 不动 `retries`(CI=1 维持;「flaky 当缺陷修」纪律 YPJ-363 已立,本票治的是已实锤的两类假失败,不是给重试开脱)
- 不动 workers(本地 8 / CI 2,spec 0061 曲线)
- ratio 分母不变(不新增 `test()`);锁自检走 node 直跑,不进 vitest 报告
