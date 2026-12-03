# spec 0229 — YPJ-359 notifications-store 退订后未移除 window focus 监听(监听泄漏)

## ① 需求

来源:YPJ-349(spec 0217 As-built 现状 1)发现,票 YPJ-359(0.5h)。

- **现状**:`web/lib/notifications-store.ts` 的 `subscribeUnread`:首次订阅时 `window.addEventListener("focus", refresh)`,但退订到 0 时只 `clearInterval(timer)`,**不移除 focus 监听**。同一页面生命周期内「全退订 → 再订阅」再挂一个 handler,叠加 N 个 → 一次 focus 触发 N 次 `refresh`(inflight 只挡并发,挡不住串行重复请求)。
- **目标**:退订到 0 时成对移除 focus 监听;再订阅后 focus 只触发 1 次请求。
- **非目标**:不改 30s 定时器逻辑、不改 refresh/set/bumpUnread 语义。

## ② 详细设计

改一处:`web/lib/notifications-store.ts` 退订闭包——`listeners.size === 0` 分支内,`clearInterval` 后加 `window.removeEventListener("focus", refresh)`(refresh 为模块级函数,引用稳定,天然成对;保留 `typeof window !== "undefined"` 守卫与 add 分支对称)。否决备选:把 refresh 定名后成对增删——refresh 本就是稳定引用,无需定名步骤。

### 真值表(订阅 × 退订 × focus)

| 场景 | focus handler 数 | dispatch focus 行为 |
|---|---|---|
| 首次订阅 | 1 | 1 次请求 |
| 再订阅(未全退) | 仍 1(`!timer` 分支不重复挂) | 仍 1 次 |
| 全退订(**修复后**) | 0 | 0 次 |
| 全退订 → 再订阅(**修复后**) | 1 | 1 次 |
| 全退订 → 再订阅(修复前) | 2 | 2 次(缺陷) |

### 测试(现有 11 例 → 13 例:11 旧(1 例改造)+ 2 新;票面 1-2 例)

- **改**「window focus → 触发刷新」:去掉「捕获 handler 直调」规避,改真实 `window.dispatchEvent(new Event("focus"))`(修复后退订成对移除后,无跨例残留污染,直调规避不再必要)。
- **补**例 1「全部退订后 dispatch focus → 无请求」:订阅 → flush → off → dispatch → flush → 请求计数不变。
- **补**例 2「全退订 → 再订阅:dispatch focus 只 1 次请求」:A 订阅→offA→B 订阅→flush→dispatch→flush,增量断言恰 +1(缺陷版为 +2)。
- **补**第 1 例(无 token)漏 `off()`:补 off 并注记原因(防该实例 handler 跨例残留;修复后退订即移除)。

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-359-1 打开应用(铃铛挂载)→ 切走再切回窗口(focus),Network 面板恰 1 次 unread-count 请求;反复切回无叠加
- [x] M-359-2 `npx vitest run lib/notifications-store.test.ts` 13 例绿(agent 实测)
