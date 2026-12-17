# Spec 0321 — YPJ-541 `yz items branch` 本地自动 checkout

> 症状:`items branch` 只建远端分支,agent 图省事 `git checkout -b` → 票面 `gitRefs` 空、`yz items log` 断链(523 实锤)。workflow §1 写明本地要 `git fetch && git switch`,两步靠记忆必然漏。本票把两步收进命令。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `yz items branch <KEY-N> <branch> [--base <基线>]` |
| 数据面 | 无(gitRefs 记录逻辑不变) |
| 视图 | 无 |
| 反向操作 | revert 即回「只建远端」;已建的本地分支不受影响 |

## 1. 规则

建完远端分支后,在**当前克隆**(cwd 的 repo)自动:

| # | 场景 | 行为 |
|---|---|---|
| R1 | 工作区干净 | `git fetch origin <branch>` → `git switch --track origin/<branch>` → 打印「已切到 <branch>」 |
| R2 | 已在该分支(重复调用/幂等) | 跳过 checkout,打印「已在 <branch>」,退出 0 |
| R3 | 工作区脏(`git status --porcelain` 非空) | **不切**;打印「已建分支 <branch>,工作区脏未切换,请手动 git switch」;退出 0(不破坏现场) |
| R4 | 当前克隆找不到(fetch/switch 失败,如 cwd 不在 repo) | 打印警告 + 手动命令提示;退出 0(远端分支已建成功,不因此报错) |
| R5 | 分支名远端已存在 | 沿用既有错误,不变 |

## 2. 实现

`backend/cli` Main.kt `items branch` 分支:远端建成功后追加本地段。子进程用既有 proc 执行方式;`--porcelain` 判脏;失败一律降级为警告非致命(命令的主责是建远端分支,已达成)。

## 3. 测试

CLI 无既有单测基建 → 手测为准(manual test 已在票面);退出码/幂等/脏区三态各验一遍。
