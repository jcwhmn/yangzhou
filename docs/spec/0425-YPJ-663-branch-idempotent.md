# 0425 — yz items branch 幂等:同 ref 重试 200 而非 409

> status: draft(待用户过目) · item: YPJ-663 · date: 2026-12-27 · 老大
> 来源:2026-12-26 YPJ-657 手工补派实测;与 MIANYANG-37 重试需求互为表里

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | `POST /api/items/{itemId}/branches`(后端)/ CLI `yz items branch` / Web `CreateBranchDialog`(零改动,任何 2xx 均按成功处理)/ `backend/script/api.http` 补幂等用例 |
| 数据面 | 不新增表/列/迁移;`item_git_ref` 唯一约束 `uk_item_git_ref_item_repo_kind_ref` 不动(约束是对的,缺的是幂等语义) |
| 契约面 | `BranchDto` **加法**:`created: Boolean`(首次建=true,幂等命中=false);幂等命中 HTTP 状态由 201 改为 **200**(改 controller 为 `ResponseEntity`,去 `@ResponseStatus`) |
| 留痕面 | 幂等命中**不重复**写 activity、不重复发 `branch_created` sync 事件(已是目标状态,再留痕=噪音) |
| 反向操作 | 无(纯行为语义,无数据回填) |

**架构破坏标注**:无。不加新模块、不加依赖;幂等判定收敛在 `GithubBranchService.createBranch` 单点。

## 1. 现状实锤

| 事实 | 出处 |
|---|---|
| 同票同 ref 二次 `yz items branch` → 409「数据约束冲突」(DB 唯一约束冒泡,GlobalExceptionHandler 兜底) | 2026-12-26 实测 YPJ-657;本票开工时建 `feat/YPJ-663-branch-idempotent` 再次复现同一 409 |
| `createBranch` 先 `gateway.createBranch`(GitHub 422 → `ConflictException("分支已存在")`),再 `gitRefs.save(...)` | `GithubBranchService.kt` |
| 远端分支已存在但本票无 gitRefs 行时 → 422 路径 409,无放行语义 | 同上 |
| CLI 对响应只打「分支已建」,无幂等分支 | `Main.kt:765` |
| `yz items move --note` 被 CLI `require(note == null || reason != null && reason != "done")` 拦死;后端对 done 也 `closeNote?.takeIf { reasonForTransition != "done" }` 静默丢弃 | `Main.kt:694`,`ItemService.kt:863` |

## 2. 分支真值表(POST /api/items/{itemId}/branches)

请求:`{ repoId, baseBranch, name }`,记 `ref = name`。

| # | 前置 | 行为 | 响应 |
|---|---|---|---|
| 1 | 本票在 `item_git_ref` 无 `(repo, "branch", ref)` 行,远端亦无 | 走既有链路(gateway 建分支 → 落 gitRefs → activity → sync) | **201** `BranchDto(created=true)` |
| 2 | 本票已有 `(repo, "branch", ref)` 行(**幂等命中**) | 不调 gateway、不新建、不改 base、不留痕、不 sync | **200** `BranchDto(既有行字段, created=false)` |
| 3 | 本票无行,但 gateway 报 422(远端已存在、非本票所建) | 不自动补挂(base 不可考,冒认有基线冲突风险) | **409** `分支已存在,基线冲突:<ref>(远端已有该分支,但未挂到本票;用 git-refs 补挂或换名)` |
| 4 | gateway 报 404 | 基线分支不存在(不变) | 400 |
| 5 | 其余错误 | 不变 | 400 |

> 注:gitRefs 不存 base,历史行的 base 不可考;真值表 #2 放行不校验 base(已是目标状态,base 只对新建有意义)。#3 保留 409 是有意的:远端存在但查不到归属时,宁可明确报错让人补挂,不猜。

## 3. CLI `yz items branch`

- 按 `created` 区分打印:首次=`分支已建:<ref>(<repo>)`;幂等=`分支已存在(幂等):<ref>(<repo>)`;退出码均 0。
- 后续 checkoutLocalBranch 跟踪逻辑不变(幂等命中时分支早已在,`已在 $branch,跳过切换` 分支自然兜住)。

## 4. 顺带:move `--note` 搭配 done

两处对称放开:

- CLI `Main.kt`:`require(note == null || reason != null)`,删 `!= "done"` 条件。
- 后端 `ItemService.move`:done 也落 `closeNote`(去掉 `takeIf { ... != "done" }`);activity 标签维持现状(done 不带 `(理由:note)` 后缀,理由标签逻辑不动)。

> 拍板点:票面给了两案(「允许落 note」vs「明确 done 专属 reason」),本 spec 取**允许落 note**——与其它 close reason 对称、改动最小;`closeNote` 既有展示位(票面)直接生效。请用户过目,不同意则改为方案 B。

## 5. 测试与验收

- 集成测试(`GithubBranchApiTest`,extends AbstractApiTest,唯一 seam = REST):
  - 同 ref 二次 POST → 第二次 200、`created=false`、`item_git_ref` 行数不变(库内直查);
  - 首次 POST → 201、`created=true`(走 fake gateway)。
- 单元测试:CLI 侧无(Kotlin CLI 解析轻,行为由集成/手测覆盖);service 决策分支由集成覆盖(端点即契约)。
- `api.http`:branch 连打两次均 2xx;`move <id> Done --note <文本>` 不再报错。
- 验证绿 = `gradle build` + `integrationTest`(本类+全量)。

## 6. 非目标

- 不做分支删除端点(另票);不改唯一约束;不做 gitRefs 补 base 列;不动 `attach` 语义。
