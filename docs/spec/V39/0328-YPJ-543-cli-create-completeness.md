# Spec 0328 — YPJ-543 `items create` 完整性(预估必填 + `--desc-file` + 回读可见)

> 症状:①非容器票缺 `--estimate` 静默成 null,违背 workflow「建票必带预估」(实锤 6 票);②`--desc` 经 yz.cmd 传多行被 cmd.exe 截断只留首行(实锤 535);③帮助文本不列 `--estimate`,对 agent 隐藏。④顺手:`resolveItemId` 对纯 UUID 报「找不到 item」(实锤于 542 探针)。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `yz items create <KEY> <标题> [--estimate …] [--desc …|--desc-file <路径>]` |
| 数据面 | 无(服务端校验不变;CLI 前置拦截) |
| 视图 | 帮助文本两行 |
| 反向操作 | revert 即回静默 |

## 1. 规则

| # | 场景 | 行为 |
|---|---|---|
| R1 | 无 `--estimate` 且无 `--container` | **报错退出**(exit 非 0):「建票必带预估(workflow §票卡排期纪律);纯父票加 --container」 |
| R2 | `--container` 无预估 | 放行(YPJ-421 既有口径) |
| R3 | `--desc-file <路径>` | 读文件全文当 description;文件不存在 → 报错 |
| R4 | `--desc` 与 `--desc-file` 同给 | 报错(二选一) |
| R5 | `--desc` 值含换行 | 警告「多行经 cmd 会截断,建议 --desc-file」(不拦——直连 bash 场景多行是合法的) |
| R6 | 建票成功后回读打印 预估/sprint/指派(静默覆盖可见) | 既有 printJson 之外补一行人读摘要 |
| R7 | `resolveItemId` 接受纯 UUID | 直接透传(带 `-` 的 KEY-N 才走解析) |

## 2. 实现

`Main.kt` `items create` 分支前置校验 + `resolveItemId` 首行加 UUID 透传判断(36 位含 4 个 `-` 即认)。帮助文本补 `--estimate`/`--desc-file` 两行。

## 3. 测试

manual test 四态(票面验收项):无预估报错 / container 放行 / desc-file 多行全文一致 / 帮助文本含两 flag。
