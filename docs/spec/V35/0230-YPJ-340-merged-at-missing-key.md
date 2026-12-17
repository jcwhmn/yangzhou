# spec 0230 — YPJ-340 GithubAdapter.toRepoPr:Jackson3 下缺 merged_at 键被误判 merged(A74)

## ① 需求

来源:YPJ-333(spec 0207)补单测时实锤,台账 A74,票 YPJ-340(0.5h)。

- **现状**:`GithubAdapter.toRepoPr` 用 `!pr.path("merged_at").isNull()` 判 merged。Jackson 2 时代 `path(缺键).isNull()` 语义正确;迁移 tools.jackson 3 后,**载荷完全缺少 `merged_at` 键**时 `path` 返回 MissingNode,`isNull()` 为 false → 被判成 `merged`(探针实锤:`readTree("{\"state\":\"closed\"}").path("merged_at").isNull() == false`,仅 `isMissingNode` 为 true)。显式 `"merged_at": null` 仍正确判 closed。
- **影响**:GitHub REST pulls 列表恒带 `merged_at`,线上当前不触发;代理/网关省略 null 字段时会把 `pr_closed_unmerged` 静默记成 `pr_merged`(错状态 + 错活动留痕)。全仓 `path(...).isNull()` 仅此一处(rg 核实)。
- **非目标**:不改 `VcsEvent` wire 语义、不改同步逻辑;只改 `toRepoPr` 一处判定。

## ② 详细设计

改一处:`backend/api/src/main/kotlin/yangzhou/api/business/github/GithubAdapter.kt` `toRepoPr` 判定:

```kotlin
!pr.path("merged_at").isMissingNode && !pr.path("merged_at").isNull() -> "merged"
```

(票面首选形态;`pr.get(...) != null && !...isNull()` 备选否决——path 形态与既有代码风格一致,单表达式最小。)

否决备选:提取局部变量 `val mergedAt = pr.path("merged_at")` 复用——可读性略好但引入额外行,两处调用极近,不值。

### 测试(GithubAdapterTest:`@Nested inner class toRepoPr`,触到该文件顺势迁本方法为新约定)

- merged_at 有值 + closed → merged(既有例迁入)
- merged_at 显式 null + closed → closed(既有例迁入;GitHub 真实载荷形态,不回归)
- merged_at 显式 null + open → open(既有例迁入)
- **缺 merged_at 键 + closed → closed**(缺陷例:修复前红)
- **缺 merged_at 键 + open → open**(守卫同分支变体)

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [x] M-340-1 `gradle test --tests '*GithubAdapter*'` 绿(含缺键两新例);反向探针:还原缺陷判定 → 缺键 closed 例红 → 修复还原绿(agent 实测)
- [ ] M-340-2 `gradle build` 全绿
