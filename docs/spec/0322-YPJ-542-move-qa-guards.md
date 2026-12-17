# Spec 0322 — YPJ-542 `move QA` 双前置守卫(清单可解析 + 远端 sha == 本地 HEAD)

> 4 次实锤假红(A113、523×2、535):`move QA` 不校验交付完整性 → Runner 白烧 ~10min/轮。本票把校验前移到 CLI 入口。

## 0. 影响面

| 面 | 回答 |
|---|---|
| 入口 | `yz items move <KEY-N> QA [--force]` |
| 数据面 | 无(拒绝时不落任何变更) |
| 视图 | 无 |
| 反向操作 | revert 即回不校验 |

## 1. 规则(仅目标状态名 == QA 时触发,其他迁移不拦)

| # | 检查 | 不过 → |
|---|---|---|
| G0 | `--force` | 全部跳过,打印「--force 跳过守卫」(留痕责任在人,票面 comment 自证) |
| G1 | 票面 description 含 `## 验证清单` 段? | **不含 = 纯文档票:放行** + stderr 提醒「无验证清单段,按纯文档票放行」 |
| G2 | 有段:用与 Runner `checklist.mjs` 等价的规则解析(Kotlin 重写;同步责任在票面 542 描述已写明) | `unknown` 非空 → 拒绝,列出未知行;`e2e` 行非 `all` 且非裸路径(含括号等) → 拒绝 |
| G3 | 票有 branch gitRef(取首个 kind=branch):`git ls-remote origin <branch>` == 本仓 `git rev-parse HEAD` | 缺分支 / 未 push / 不等 → 拒绝,提示先 push |

拒绝 = 打印缺失明细,**退出码非 0**,不调 PATCH(票留原状态)。

## 2. 实现

`Main.kt` `items move` 分支:进 PATCH 前,若 `statusName == "QA"` 跑 `qaGuards(api, item, flags)`。解析规则内联小函数(`parseChecklist` 等价:逐行扫 `## 验证清单` 段内 `- [ ]` 行,前缀分派 `e2e:` / `api.http:` / `manual test:`;`e2e:` 后值含空格或括号 → unknown)。sha 校验用 ProcessBuilder git(同 541 先例)。

**双份规则同步责任**:CLI 内联版只做「段落存在 + e2e 裸值 + unknown 空」;Runner `checklist.mjs` 是真相源,改规则须两边同票同步(已写进本 spec 与票面)。

## 3. 测试

CLI 无单测基建 → 手测四态:缺段拒绝 / e2e 带括号拒绝 / 未 push 拒绝 / 合规放行 + `--force` 跳过。探针票 + `--force`。
