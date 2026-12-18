# 0316 — YPJ-529:QA Runner 零差异分支不建 PR(无代码改动票判过)

**状态:** 实现中
**日期:** 2026-12-17
**来源:** 2026-12-19 实录 YPJ-522(环境取证票,分支与 main 同点):`gh pr create` 报 `No commits between main and <branch>`,结构性必然失败 → Runner 记运行异常 → 回派 → 无限循环重跑构建。
**性质:** `script/qa-runner/` 行为修复;零后端、零 schema、零契约变更

---

## 0. 影响面清单

| 面 | 结论 |
|---|---|
| 入口 | QA runner `runOne` 的 create-pr 出口;无其他调用方 |
| 数据面 | 无 schema/state 结构变更;`done()` 的 action 增加一个取值 `zero-diff`(state 内字符串,读侧不枚举) |
| 视图 | 票面 comment 新增一种出口文案:「零差异,跳过 PR,直接 Done」 |
| 可观测面 | 控制台/run.log 在 skipped 时输出 `零差异(无代码改动)→ 跳过 PR,直推 Done` |
| 反向操作 | 有 diff 的票路径完全不变;判空失败(git 报错)按「有差异」处理,行为等价于现状(失败即不跳过) |

## 1. 需求(票面直引)

- `createPr` 前判 `git diff main..branch` 为空 → 跳过 PR,按无代码改动判过(票推 **Done**,comment 注明零差异跳过 PR)。

## 2. 代码级改法

1. `git.mjs`:新增 `branchDiffEmpty(cwd)` —— `git diff --quiet origin/main...HEAD`(`A...B` = merge-base 起算,**避免 main 已前进时把别人的提交算成差异**);返回 `{ok, empty}`;`code===1` = 有差异,其它非 0 视为未知(`ok:false`,不跳过)。
2. `writeback.mjs`:新增 `zeroDiffComment({number, branch, sha, plan, e2e, apiHttp, runRelDir})` —— 与 `successComment` 同形,补一句「分支与 main 零差异(无代码改动),按通过处理,未建 PR」。
3. `main.mjs`:create-pr 出口顺序改为 **先判零差异** → `setStatus(Done)` + comment + 通知 + `done("zero-diff")`;再走原 `hasOpenPr` / `createPr`(F6 语义不变)。
4. **否决备选**:靠 catch `gh pr create` 的报错文案识别(错误文本随 gh 版本漂移,且已发出评论/通知,脏);`--head` 分支与 `origin/main` 比 `git rev-list --count` 判断(易把「main 前进」误判为差异)。

**口径**:零差异判据 = 相对 merge-base 无改动(分支上仅有一份与 main 完全相同的树)。若分支上任何 commit(含 docs)存在 → 非零差异 → 照常建 PR。

## 3. 用例矩阵(`git.test.mjs`,node:test,临时仓)

| # | 动作 | 断言 |
|---|---|---|
| C1 | 分支自 main 切出后无任何 commit | `empty === true` |
| C2 | 分支上新增 1 个 commit(哪怕只改一行文档) | `empty === false` |
| C3 | main 已前进(新 commit 在 main 上、分支无改动) | `empty === true`(merge-base 语义,不算差异) |
| C4 | cwd 不是 git 仓 / 命令失败 | `ok === false`(调用方不跳过,行为不变) |

## 4. 手工测试用例

纯 runner 内部逻辑;`node --test script/qa-runner/*.test.mjs` 覆盖。真实零差异票(如 YPJ-522 那类环境取证票)不可控复现,不落 manual-cases,PR 描述注明。可粗验:对已建 PR 的票不重复建(F6 原语义),与本票路径互不影响。