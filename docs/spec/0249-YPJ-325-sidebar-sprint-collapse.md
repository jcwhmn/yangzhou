# spec 0249 — YPJ-325 侧栏 Sprint 段收敛(方案 B:只显当前)

> 票:YPJ-325。来源:2026-12-01 日记(sprint 越来越多,平铺稀释显示价值)。
> 方案拍板:2026-12-07 用户选 **B**;同日二拍:侧栏默认显 active+planned+completed 按优先级排序,总数限 `SIDEBAR_SPRINT_LIMIT`(=5,具名导出可调);active 超限时全显 active;路由行保底可见;收敛范围 = 平面区与组树叶 sprint 统一规则。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 仅项目侧栏(`web/app/p/[key]/layout.tsx`)Sprint 段;无 API/CLI 变化 |
| 数据面 | 零 schema 变化;仅读既有 sprint 列表/树(`status` 字段) |
| 视图 | 侧栏 Sprint 段:active 醒目 + 其余折叠进「全部 sprint」;其他视图零变化 |
| 可观测面 | 无日志/事件;纯前端展示 |
| 反向操作 | 无状态变更,折叠是纯展示态(刷新即回默认);「全部」展开即回到现状全量,无不可达路径 |

## ① 需求

- 侧栏 Sprint 段默认显:**active → planned → completed 优先级排序,总数上限 `SIDEBAR_SPRINT_LIMIT`(=5)**;若 active 数 > 5,则全显 active(不下探 planned/completed)。
- **当前路由所在的 sprint 保底**:即使没进默认集合也追加显示(保证 selected 行不消失)。
- 默认集合里的 active 行加粗醒目。
- 未入默认集合的 sprint 不逐条列出,收进一行 **`全部 sprint (N) ▸`**,点击展开/收起;展开后按现状渲染(active→planned→completed),active 行仍加粗。
- 组树模式:父组行(结构性节点)保持现状开合行为不变;**叶 sprint 行**适用同一规则。`tree.orphans`(L1 组)是结构节点,保持现状。
- 历史 sprint 可达性:经「全部 sprint」展开,验收清单达成。
- 非目标:不改 sprint 页本身、不改排序规则、不改后端、不做记忆折叠态(localStorage)。

### 操作流程(状态×动作真值表)

| 侧栏状态 × 动作 | 行为 |
|---|---|
| active ≤ 5,初始 | 显 active(加粗)+ planned + completed,总数 ≤ 5;下接 `全部 sprint (N)` 折叠行 |
| active > 5,初始 | 全显 active(加粗),不下探;下接折叠行 |
| 无 active,初始 | 显 planned(≤5 补位),仍不够再补 completed |
| sprint 总数 ≤ 5 | 全量显示(与现状等价),无折叠行 |
| 点 `全部 sprint` 行 | 展开:按现状全量渲染(active→planned→completed,树模式保持层级);行文案变收起态 |
| 再点 `全部 sprint` 行 | 收起,回到默认视图 |
| 当前路由 sprint ∉ 默认集合 | 该行追加在默认区末尾(正常字重,保持 MUI selected 高亮);「全部」N 计数不含它避免重复 |
| 当前路由 sprint ∈ 默认集合 | 只出现一次(selected;active 则加粗) |
| sprint 全为 0 | 保持现状「暂无 Sprint」占位 |
| 新建 sprint(planned) | 有空位则直接显;无空位进「全部」折叠区,点开可达 |

### 页面示意图(ASCII)

默认(折叠态):

```
Backlog
────────────
 Sprint A          ← active,加粗
 Sprint B (规划中)
 Sprint C          ← 路由所在(completed,selected 高亮)
 ▸ 全部 sprint (5)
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

1. `web/lib/sprints.ts`
   - 导出 `SIDEBAR_SPRINT_LIMIT = 5`(单点配置,改这里调上限)。
   - 新增纯函数 `pickSidebarSprints(all: Sprint[], routeSprintId: string | null, limit = SIDEBAR_SPRINT_LIMIT): { picked: Sprint[]; restCount: number }`:按 rank(active 0/planned 1/completed 2)排序;active > limit → picked=全 active;否则按优先级取至 limit;路由 sprint 不在则追加(picked 可为 limit+1);restCount = all.length − picked.length。平铺与树两处共用。
2. `web/app/p/[key]/layout.tsx`
   - 新增 `showAll` state(默认 false)——`const [showAll, setShowAll] = useState(false)`。
   - 计算路由 sprintId:`pathname.match(/^\/p\/[^/]+\/sprint\/([^/]+)/)` 取 1。
   - `const { picked, restCount } = pickSidebarSprints(sprints ?? [], routeSprintId)`。
   - 平面区(`tree` 为 null 的 `sorted.map` 分支)替换为:picked 行(active 加粗)+ `restCount > 0` 时折叠行(`showAll` 时渲染原 `sorted.map` 全量)。
   - 树模式:`nodeRows` 叶行(`!n.sprint.isParent`)与叶 sprint 适用同规则——非 picked 且非 showAll 的叶行跳过(树内逐组按 picked 集合过滤,不重排层级);`orphans` 是 L1 组(isParent 结构),保持现状渲染。
   - 折叠行样式抄 releases 段 `release-nav-more` 先例(ListItemButton + caption);`data-testid="sprint-nav-all"`。
   - 现状渲染函数(`sprintRow`/`nodeRows`)不重写,只在调用处过滤+补折叠行,外科手术式。
3. `web/lib/texts.ts`
   - `projectNav` 加 `allSprints: "全部 sprint"`(单行文案,计数拼接)。

否决的备选:
- completed 单独折叠段(方案 A)——用户已拍 B。
- localStorage 记忆折叠态——非目标,展示态不值得。
- 只动平面区不动树——两处共用概念,分开反而不一致。

### 用例矩阵(单测,`web/` 同目录新文件)

`layout.tsx` 是路由页面,按仓规归 e2e 不硬造单测;过滤/计数逻辑抽为纯函数 `pickSidebarSprints` 放 `web/lib/sprints.ts`,单测覆盖:

| 动作/输入 | 断言 |
|---|---|
| active×2 + planned×3 + completed×2,无路由 | picked=2a+3p(恰 5),rest=2 |
| active×6,无路由 | picked=全 6 个 active(超限全显),rest=0 |
| 无 active,planned×2+completed×3,无路由 | picked=2p+3c(补位至 5),rest=0 |
| 总数 ≤ 5 | picked=全量,rest=0 |
| 路由指向未入选的 completed | 该行追加末尾(picked=5+1),rest 不含它 |
| 路由 id 不存在 | 同「无路由」 |
| 重复:sprint 既在 picked 又是路由 | 只出现一次 |
| limit=3 显式传入 | 按 3 截断(不读默认值) |

e2e 不新增(视觉变化属侧栏,现有 sprint e2e 覆盖可达性回归;新增 e2e 会动 ratio 分母,非必要不加)。

## ③ 手工测试用例(供用户 build/debug)

落档 `docs/testing/manual-cases/2026-12-07-YPJ-325.md`(开工时立):

1. 有 active sprint 的项目:侧栏只显 active(加粗)+「全部 sprint (N)」折叠行;点开见全量,active 在顶。
2. 点开一个 completed sprint 页:该 sprint 出现在顶部区且高亮(selected),不被折叠吞掉。
3. 无 active sprint 的项目:侧栏只剩「全部 sprint」行,点开可达历史。
4. 组树项目:父组开合正常,叶 sprint 适用同一收敛规则,历史叶经「全部」可达。
5. 新建 sprint(planned):进折叠区,展开可见。

## As-built(2026-12-07)

- 实现:commit `9b35e3df` + `2bb3ffab` + `f77ca385`;单测 8 例(sprints.test.ts pickSidebarSprints);tsc/vitest 801 全绿。
- As-built 修正:树模式收敛池 = 递归收集树内全部叶层组(任意深度)+ 悬空叶(orphans)——初版误用 `sprints` state(树模式下只是 orphans)致叶全隐藏,e2e group-tree-sidebar 4 例实锤后改 `collectLeaves`。
- 拍板记录(2026-12-07,用户选 a):picked 叶若父链收起仍不可见属既有行为,本票不动;`activeChainIds` 只自动展开 active 链,非 active 路由叶可能需手动点开父组。
- 手工用例:`docs/testing/manual-cases/2026-12-07-YPJ-325.md`(7 条,用户手测过;orphans 场景复验待用户)。
