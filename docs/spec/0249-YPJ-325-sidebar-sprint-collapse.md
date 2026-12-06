# spec 0249 — YPJ-325 侧栏 Sprint 段收敛(方案 B:只显当前)

> 票:YPJ-325。来源:2026-12-01 日记(sprint 越来越多,平铺稀释显示价值)。
> 方案拍板:2026-12-07 用户选 **B**(侧栏只显当前 sprint);「当前」= ① status=active(可多个),路由行保底可见;收敛范围 = 平面区与组树叶 sprint 统一规则。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 仅项目侧栏(`web/app/p/[key]/layout.tsx`)Sprint 段;无 API/CLI 变化 |
| 数据面 | 零 schema 变化;仅读既有 sprint 列表/树(`status` 字段) |
| 视图 | 侧栏 Sprint 段:active 醒目 + 其余折叠进「全部 sprint」;其他视图零变化 |
| 可观测面 | 无日志/事件;纯前端展示 |
| 反向操作 | 无状态变更,折叠是纯展示态(刷新即回默认);「全部」展开即回到现状全量,无不可达路径 |

## ① 需求

- 侧栏 Sprint 段默认只显:**status=active 的 sprint**(可多个,加粗醒目、置顶)+ **当前路由所在的 sprint**(保底,即使是 planned/completed 也显示,保证 selected 行不消失)。
- 其余 sprint(planned 预备 + 历史 completed + 非 active 非路由的)不逐条列出,收进一行 **`全部 sprint (N) ▸`**,点击展开/收起;展开后按现状渲染(active→planned→completed),active 行仍加粗。
- 组树模式:父组行(结构性节点)保持现状开合行为不变;**叶 sprint 行**适用同一规则。`tree.orphans`(L1 组)是结构节点,保持现状。
- 历史 sprint 可达性:经「全部 sprint」展开,验收清单达成。
- 非目标:不改 sprint 页本身、不改排序规则、不改后端、不做记忆折叠态(localStorage)。

### 操作流程(状态×动作真值表)

| 侧栏状态 × 动作 | 行为 |
|---|---|
| 有 active sprint,初始 | 顶部逐行显 active(加粗);下接 `全部 sprint (N)` 折叠行 |
| 无 active,初始 | 只显 `全部 sprint (N)` 折叠行(N=全部 sprint 数,含组内叶) |
| 点 `全部 sprint` 行 | 展开:按现状全量渲染(active→planned→completed,树模式保持层级);行文案变收起态 |
| 再点 `全部 sprint` 行 | 收起,回到默认视图 |
| 当前路由 sprint ∉ active | 该行额外出现在顶部区(正常字重,保持 MUI selected 高亮);「全部」N 计数不含它避免重复 |
| 当前路由 sprint ∈ active | 只在 active 区出现一次(加粗+selected) |
| sprint 全为 0 | 保持现状「暂无 Sprint」占位 |
| 新建 sprint(planned) | 进「全部」折叠区,默认视图看不到——符合预期,点开可达 |

### 页面示意图(ASCII)

默认(折叠态):

```
Backlog
────────────
 Sprint A          ← active,加粗
 Sprint C          ← 路由所在(completed,selected 高亮)
 ▸ 全部 sprint (7)
────────────
Releases
```

展开态:

```
Backlog
────────────
 Sprint A          ← active,加粗
 Sprint C
 ▾ 全部 sprint (7)
   Sprint A (进行中)
   Sprint B (规划中)
   Sprint C (已完成)
   ...
────────────
Releases
```

## ② 详细设计(代码级)

改两个文件:

1. `web/app/p/[key]/layout.tsx`
   - 新增 `showAll` state(默认 false)——`const [showAll, setShowAll] = useState(false)`。
   - 计算路由 sprintId:`pathname.match(/^\/p\/[^/]+\/sprint\/([^/]+)/)` 取 1。
   - 「当前行」集合 = `sprints.filter(s => s.status === "active" || s.sprintId === routeSprintId)`;`allCount` = 全部 sprint 总数 − 当前行数(避免重复计数)。
   - 平面区(`tree` 为 null 的 `sorted.map` 分支)替换为:当前行(每行 `primaryTypographyProps={{ fontWeight: active 时 700 }}`)+ 折叠行(`showAll` 时渲染原 `sorted.map` 全量)。
   - 树模式:`nodeRows` 叶行(`!n.sprint.isParent`)与 `tree.orphans` 后的叶 sprint 过滤同规则——非当前且非 showAll 的叶行跳过;`orphans` 是 L1 组(isParent 结构),保持现状渲染。
   - 折叠行样式抄 releases 段 `release-nav-more` 先例(ListItemButton + caption);`data-testid="sprint-nav-all"`。
   - 现状渲染函数(`sprintRow`/`nodeRows`)不重写,只在调用处过滤+补折叠行,外科手术式。
2. `web/lib/texts.ts`
   - `projectNav` 加 `allSprints: "全部 sprint"`(单行文案,计数拼接)。

否决的备选:
- completed 单独折叠段(方案 A)——用户已拍 B。
- localStorage 记忆折叠态——非目标,展示态不值得。
- 只动平面区不动树——两处共用概念,分开反而不一致。

### 用例矩阵(单测,`web/` 同目录新文件)

`layout.tsx` 是路由页面,按仓规归 e2e 不硬造单测;过滤/计数逻辑抽为纯函数 `pickCurrentSprints(sprints, routeSprintId)` 放 `web/lib/sprints.ts`,单测覆盖:

| 动作/输入 | 断言 |
|---|---|
| active×2 + planned×3 + completed×1,无路由 | 当前行=2 个 active;allCount=4 |
| 同上,路由指向 completed | 当前行=3(active×2+路由行);allCount=3 |
| 无 active,无路由 | 当前行=空;allCount=全部数 |
| 路由 id 不存在 | 同「无路由」 |
| 重复:sprint 既 active 又是路由 | 只出现一次 |

e2e 不新增(视觉变化属侧栏,现有 sprint e2e 覆盖可达性回归;新增 e2e 会动 ratio 分母,非必要不加)。

## ③ 手工测试用例(供用户 build/debug)

落档 `docs/testing/manual-cases/2026-12-07-YPJ-325.md`(开工时立):

1. 有 active sprint 的项目:侧栏只显 active(加粗)+「全部 sprint (N)」折叠行;点开见全量,active 在顶。
2. 点开一个 completed sprint 页:该 sprint 出现在顶部区且高亮(selected),不被折叠吞掉。
3. 无 active sprint 的项目:侧栏只剩「全部 sprint」行,点开可达历史。
4. 组树项目:父组开合正常,叶 sprint 适用同一收敛规则,历史叶经「全部」可达。
5. 新建 sprint(planned):进折叠区,展开可见。
