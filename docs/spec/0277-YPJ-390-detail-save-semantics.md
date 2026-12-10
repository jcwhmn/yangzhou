# spec 0277 — YPJ-390 详情页保存语义梳理:通道表 + 目标语义方案(决策 spec)

> 票:YPJ-390(V36,12-12,3h)。需求源:2026-12-06 用户拍板——详情页保存语义混乱(部分字段即时、部分要点 Save),用户无从判断;且状态迁移等动作成功后 `load()` 会覆盖未保存的基础字段草稿(YPJ-161 手测暴露)。
> **本票只做梳理 + 方案,不编码**;实现按用户拍板结果另立票(spec 号顺延)。

## ① 控件保存通道表(grep 实锤,2026-12-12 勘察)

证据基线:`rg -n 'api…(/api/…)' "web/app/p/[key]/i/[itemId]/{page.tsx,hooks,components}"`(非测试文件全量),逐行核对,非据印象。

### A. 即时保存(变更即发请求)

| 控件 | 触发 | 端点 | 证据 |
|---|---|---|---|
| 状态下拉 | 选状态(onMoveStatus;可接力终态理由/子项处置/补指派三弹窗) | PATCH `/api/items/{id}` `{statusItemId…}` | page.tsx:655 |
| 负责人 | ItemSidebar 指派(onAssign→assign) | PUT `/api/items/{id}/assignee` | page.tsx:667 |
| sprint 挂摘 | onSprintChange→applySprint | PUT `/api/items/{id}/group-membership` | lib/sprints.ts:383 |
| milestone 挂摘 | onToggleMilestone | PUT `/api/projects/{key}/milestones/{msId}/items`(全量回写) | page.tsx:685 |
| release | onReleaseChange→setReleaseMembership | PUT `/api/items/{id}/release-membership` | useItemRelease.ts |
| 标签 | LabelsSection 确认(onSaveLabels) | POST `/api/attributes`(词表外新建)+ PUT `/api/items/{id}/labels` | page.tsx:766 |
| **起止四框 / 预估 / 优先级 / 类型** | 变更→`useDebouncedAutoSave` **800ms 防抖**(YPJ-282,spec 0268) | PATCH `/api/items/{id}` ×1–2(0151 后写者序;warnings→Snackbar) | page.tsx:539 |
| 评论 | 输入框提交(onAdd) | POST `/api/items/{id}/comments`;删 DELETE `/api/comments/{id}` | useItemComments.ts:23,34 |
| 工时(开始/停止/补录/改/删) | 按钮动作 | POST `time-entries`、POST `/stop`、PATCH/DELETE `/api/time-entries/{id}` | useItemTime.ts:50–175 |
| 依赖增删 | DependencyAddForm / 行删 | POST `/api/items/{id}/dependencies`、DELETE `/api/dependencies/{id}` | useItemDependencies.ts:37,60 |
| 清单增/勾/删 | 输入+勾选 | PUT `/api/items/{id}/checklist`、PATCH `/api/checklist/{id}` | useItemChecklist.ts:33,49,61 |
| 子条目增/挂父/摘父 | SubitemsBlock 动作 | POST `/api/projects/{key}/items`、PATCH `/api/items/{id}`(parent)、DELETE `/parent` | useSubitems.ts:102–277 |
| GitHub 关联/建分支 | GithubTab 动作 | POST `/api/items/{id}/branches` | CreateBranchDialog.tsx:115 |

### B. 显式保存(要点按钮/弹窗确认)

| 控件 | 触发 | 端点 | 证据 |
|---|---|---|---|
| **标题 / 描述** | 右栏「保存」按钮(saveBasics→patchBasicsAndTimeline,**唯一提交通道**) | PATCH `/api/items/{id}`(载荷含 base+start+due+est 全量) | page.tsx:509–533, ItemSidebar.tsx:415 |

### C. 编辑态内保存(局部确认)

| 控件 | 触发 | 端点 | 证据 |
|---|---|---|---|
| 需求 | RequirementsDialog 弹窗 Save | PUT `/api/items/{id}/requirements` | page.tsx:730 |
| 属性 | AttributesTab 页签内 Save | PUT `/api/items/{id}/attributes` | page.tsx:742 |

### D. 已知残留问题:load() 覆盖草稿

`load()`(page.tsx:277–354)无条件用服务器值回填 title/description/起止/优先级/预估六组 state。它被以下动作后调用:状态迁移(:660)、终态理由(:651)、补指派(:233)、saveBasics/防抖保存(:575)、`useItemTime`/`useSubitems` 回调、`useItemNav` 切票。**保护仅有 A53 `saving` 锁**(保存→回填窗口),不覆盖上述动作窗口——用户改了描述未点保存,再迁移状态 → 描述草稿被静默清掉(YPJ-161 实锤)。applySprint/toggleMilestone 只 `setItem`,不回填草稿字段,不受影响。

## ② 目标语义方案(用户拍板)

### 方案① 全即时(Linear 式)

- title/description 复用 `useDebouncedAutoSave`(800ms),变更即 PATCH;**拆右栏 Save 按钮**(整个详情页不再有显式保存)。
- 草稿覆盖解法 = **flush-then-reload**:任何将要调 `load()` 的动作入口前,若有挂起防抖先同步 flush 提交,再动作+reload;`saving` 锁维持。切票(useItemNav)同理:先 flush 再导航。
- 0150 互算与 warnings 呈现:沿用现通道——每次 PATCH 响应 warnings 仍即时 Snackbar(防抖合并后每次提交各自消费);due/est 后写者序不变。**无需新时机设计,风险为零**。
- 成本/风险:①主列文本域防抖与「打字半截」——description 多行,800ms 合并后 PATCH 频次可控,但后端全量 base 载荷需拆出 title/description-only 的 PATCH(后端契约不变,纯前端载荷裁剪);②切票/关页有挂起防抖时需 flush 或提示,`beforeunload` 场景丢失窗口仍在(与现保存按钮等价,不劣化);③工作量大头在前端接线,估算 ~1 天。

### 方案② 分区显式(即时区 / 待保存区视觉可辨)

- 保留主列 Save 按钮(title/description 维持显式),但**视觉分区**:右栏即时区与主列待保存区用不同边框/「未保存」徽标,脏时按钮高亮;需求/属性弹窗维持局部 Save(弹窗语义天然显式,不算混乱源)。
- 草稿覆盖解法 = **脏字段保护**:`load()` 改为带回填白名单——仅回填非 dirty 字段;或动作前统一「先 saveBasics 再 reload」(flush 同款,但 flush 的是显式保存)。
- 0150 warnings:显式保存路径现状已即时 Snackbar,不变。
- 成本/风险:①改动小(~半天),不动保存心智模型;②但页面仍是「两套语义并存」,用户需理解分区规则——票面最初的不满只解决了「看得懂」,没消除;③脏字段保护引入 dirty 追踪与回填白名单的长期维护面(新增基础字段必同步)。

### 方案③ Save 按钮移回主列(2026-12-12 用户拍板,推荐案)

- 现状别扭点:Save 按钮长在右栏(ItemSidebar.tsx:415),管的却是主列 title/description。**把按钮移回主列、贴在 description 下方**——分区靠位置自明,不需要边框/徽标:右栏清一色即时保存,主列一个按钮,语义一眼可辨。
- 改动:按钮挪至主列 Stack(删除按钮行附近),`saving`/`estInvalid` 禁用态与 `saved` 闪烁提示随按钮迁移;ItemSidebar 移除按钮相关 UI(相关 props 清理由实现票顺手做)。后端零契约变更。
- 草稿覆盖解法 = **flush-then-reload**:任何将要调 `load()` 的动作入口(状态迁移/终态理由/补指派/工时/子条目回调/useItemNav 切票)前,若主列有未保存改动,先自动提交 saveBasics 再动作+reload;saving 锁维持。
- 0150 warnings:显式保存路径现状已即时 Snackbar,不变。
- 成本:~半天。

### 对比结论

| | ① 全即时拆按钮 | ② 分区视觉 | ③ 按钮移主列(拍板) |
|---|---|---|---|
| 双语义消除 | ✅ | ❌(靠视觉可辨) | ❌(但位置自明) |
| 改动量 | ~1 天 | ~半天 | ~半天 |
| 草稿丢失修复 | flush | 脏保护/flush | flush |

- ③ 用最小改动拿到①九成的清晰度;将来若嫌「要点保存」烦,升①顺势。
- 三案共同必做项:**load() 覆盖草稿的解法**与本表 D 节清单里所有 `load()` 调用点的排查接线(③/①同款 flush,②脏保护)。

## ③ 验收对照(票面暂拟 → 落点)

- [x] 控件保存通道表完整(§①,grep 逐行核对)
- [x] 方案成本/风险对比齐(§②)→ **2026-12-12 用户拍板:方案③**
- [x] 0150 warnings 在自动保存形态下的呈现时机:两案均沿用现通道,无需新设计(§②)
- [x] load() 草稿覆盖解法写进 spec(§①D + §②各案)
- 手工用例:**归实现票**(本票交付物为决策文档,无可手测行为;实现票验收时按拍板方案补手测 md,带 front matter)

## ④ 开放决策清单

1. ~~方案拍板~~ → **已定:方案③(Save 移主列 + flush-then-reload)**,2026-12-12。
2. 实现票:单票(按钮迁移 + flush 接线 + 手测),预计 ~0.5 天;spec 号顺延 0278,范围以本 spec §②③ 为准。
