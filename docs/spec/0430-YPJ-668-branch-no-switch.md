# 0430 — `yz items branch` 加 `--no-switch`

> status: draft(待用户过目) · item: YPJ-668 · date: 2026-12-30 · 老大
> 来源：MYDESK 桌面端走 worktree 流程；`yz items branch` 建完远端会顺手切当前目录，主 checkout 因此被切走

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | CLI `yz items branch`：新增可选 `--no-switch`；后端零改动；Web 零改动；`backend/script/api.http` 零改动（无 REST 契约变化） |
| 数据面 | 不新增表/列/迁移；`item_git_ref` 写入与唯一约束不动 |
| 契约面 | 无。`POST /api/items/{itemId}/branches` 请求/响应不变 |
| 留痕面 | 无新增 activity / sync 事件 |
| 反向操作 | 无（纯 CLI 参数，无数据回填） |

**架构破坏标注**：无。不改 `checkoutLocalBranch` 的内部逻辑，只加一个 skip 判断。

**顺带修复的存量 bug**：`items branch` 的 `--base` / `--items` 自全局参数解析器存在起就是**死代码**——`run()` 把任何 `-` 开头的 token **连同下一个 token** 吞进 `flags`，`rest` 里永远收不到它们。所以历史上 `--base` 恒为 `main`、`--items` 恒为空且不报错。本票一并接通，并实测证明（见 §4）。

## 1. 现状实锤

| 事实 | 出处 |
|---|---|
| 建完远端后**无条件**调 `checkoutLocalBranch(...)` | `Main.kt`（`items branch` 分支块） |
| 该方法语义 = YPJ-541 / spec 0321 的便利：`git fetch origin <ref>` → `git switch --track origin/<ref>` | `Main.kt:checkoutLocalBranch` |
| 脏区只打印提示不切；干净区真切；切失败只降级为提示，不影响命令主责 | 同上 |
| 已在该分支时提前幂等返回（先于远端创建，免撞重名错误） | `items branch` 分支块开头 |
| `run()` 把 `-` 开头 token **连同下一个 token** 吞进 `flags`，`rest` 只留位置参 | `Main.kt:run()` 参数循环 |
| 故分支块开头那段 `while (rest[ai])` 解 `--base`/`--items` 的循环永不命中 | 同上（本票删除） |

问题：worktree 流程里 worktree 本来就会 checkout 该分支，本地再切一次是纯负收益；而主 checkout 被切走就是串线（旧仓 2026-12-26 实锤两次）。

## 2. 行为真值表

| # | `--no-switch` | 当前目录状态 | 本地动作 | 输出 |
|---|---|---|---|---|
| 1 | 无 | 干净、不在该分支 | fetch + `switch --track`（**不变**） | `已切到 <ref>` |
| 2 | 无 | 脏 | 只提示（**不变**） | `已建分支 <ref>,工作区脏未切换;请手动:...` |
| 3 | 无 | 已在该分支 | 幂等提前返回（**不变**） | `已在 <ref>,跳过(幂等)` |
| 4 | **有** | 任意 | **不 fetch、不 switch** | `跳过本地切换(--no-switch):<ref>` |
| 5 | 有/无 | 参数不认识 | 报错 | `未知参数:<arg>`（不变） |

远端分支创建 + 票面 `gitRefs` 写入在 #4 下**照旧发生**（这是命令主责，与切换无关）。

## 3. CLI 改动

- 选项统一从**全局 `flags`** 读：`parseBranchArgs(flags)` 返回 `BranchArgs(base, alsoItems, noSwitch)`——纯函数，可单测。
  - `base = flags["base"] ?: "main"`（空值回落 main）
  - `alsoItems = flags["items"]` 按 `,` 与 `、` 拆分
  - `noSwitch = flags.containsKey("no-switch")`
- `noSwitch = true` 时跳过 `checkoutLocalBranch(...)`，打印 `跳过本地切换(--no-switch):<ref>`。
- 顶层帮助文本补 `[--no-switch]`。
- 注：CLI 全局行为是「未知 `--x` 被静默忽略」，本次不改变这条（改造全局校验超出本票范围，已记入遗留）。

## 4. 测试

`backend/cli/src/test/kotlin/yangzhou/cli/BranchArgsTest.kt`（`kotlin.test`，与 `WebUrlTest` 同风格）：

1. 默认：`base=main`、`alsoItems` 空、`noSwitch=false`
2. `--base release/2.0`
3. `--base` 空值回落 `main`
4. `--items A,B、C` 分隔符两种
5. `--no-switch` 置位

端到端手测（2026-12-30，YPJ-668 实跑）：

| 调用 | 结果 |
|---|---|
| `items branch YPJ-668 feat/YPJ-668-verify --no-switch` | `分支已建` + `跳过本地切换(--no-switch)`，`git branch --show-current` 不变 |
| `items branch ... --base no-such-branch --no-switch` | **400 基线分支不存在**（证明 `--base` 已通；修复前会被静默当 main 建成功） |
| 不带 `--no-switch` | 行为与现状一致（脏区提示不切） |
| 票面 `gitRefs` | `yz items show --json` 每个分支都写入，含 `--no-switch` 路径 |

手测残留：YPJ-668 上多了 7 条 gitRef（`x/y/z/…-smoke/-smoke2/-verify/-verify3`），远端分支已删；**gitRef 无删除端点**，行仍留在票面（需 DB 或后续补删除能力）。

## 5. 变更记录

| 日期 | 版本 | 改了什么 |
|---|---|---|
| 2026-12-30 | draft | 首版 |
| 2026-12-30 | draft2 | 发现 `--base`/`--items` 为死代码（全局解析器吞 `--x`），改为从 `flags` 读并实测；删掉「未知参数 fail-fast」（全局行为如此，不属本票） |