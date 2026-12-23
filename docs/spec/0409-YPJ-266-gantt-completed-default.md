# spec 0409 — YPJ-266 甘特「已完成组」默认展开的项目级选项

## 1. 目的与范围

现状:甘特页「已完成(N)」组**会话态默认收起**(YPJ-245 §10.6 拍板,`useState(false)`)。用户 2026-11-26 拍板改为**项目级可配选项**,倾向默认不折叠(展开)。

**做**:项目设置加布尔项 `ganttCollapseCompleted`(默认 `false` = 默认展开);设置中枢「基本」分区加开关;甘特页初值读该项目设置;api.http 同步;SRS 增补一行。
**不做**:全局默认值(用户已明确"选项存项目级,非全局硬编码");用户级个人偏好(另票才有意义);「已完成」组本身的折叠行为改动(仍可手动开合,只是**初值**来自项目设置)。

## 2. 术语与语义

- **ganttCollapseCompleted**(项目字段,默认 `false`):甘特页打开时「已完成(N)」组是否**默认收起**。
  - `false`(默认)= 默认**展开**(直接看到完成行)
  - `true` = 默认收起(旧行为)
- 该值只决定**初值**;用户当次会话的手动开合仍走原会话态逻辑,不回写项目设置。

## 3. 契约变更(加法,向后兼容)

| 层 | 变更 |
|---|---|
| DB | 迁移 `V114__project_gantt_collapse_completed.sql`:`alter table project add column gantt_collapse_completed boolean not null default false;` |
| 实体 | `Project` 加 `val ganttCollapseCompleted: Boolean = false` |
| 读 | `ProjectDto` 加 `ganttCollapseCompleted: Boolean`(`/api/projects/{key}` 与 settings 响应同源) |
| 写 | `UpdateProjectSettingsRequest` 加 `ganttCollapseCompleted: Boolean? = null`(null = 不改) |

> ⚠️ 这是**对外 REST 契约的加法**(只加可选字段 + 一个响应字段),无删除/语义变更。存量项目迁移默认 `false` = 直接切到用户倾向的"展开",**这是有意的行为变化**(票面:默认值待定稿、用户倾向不折叠)。

## 4. 前端落点

1. `web/components/ProjectSettingsPanel.tsx`(设置中枢「基本」分区,已承载「缺省预估 = 甘特缺省画图」):加 `Switch`「已完成任务默认展开」,`data-testid="setting-gantt-collapse-completed"`。
   - 取反映射:`collapse=false` ↔ Switch 打开(展开)。**UI 说人话用「默认展开」,落库存 `collapse`**——避免"开关打开=收起"的反直觉。
2. `web/app/p/[key]/gantt/page.tsx`:`const [showCompleted, setShowCompleted] = useState(false)` → 初值取项目设置 `!ganttCollapseCompleted`。
   - 数据来自 `useGanttData` 已拉取的 `/api/projects/{key}`(同一响应,零新增请求)→ 该 hook 返回值增加 `collapseCompleted: boolean`。
   - 首载前(project 未返回)按"展开"渲染,回来后按设置修正一次(避免闪两次:设置值随首个 gantt fetch 同批到达,通常同帧)。
3. 文案进 `web/lib/texts.ts`(`settings.ganttCollapseCompleted*`)。
4. `web/app/p/[key]/gantt/page.tsx` 的「已完成」按钮 aria/testid 不变。

## 5. 真值表

| 项目设置 | 甘特打开时 | 用户手动点「已完成(N)」 | 刷新后 |
|---|---|---|---|
| `false`(默认) | 完成行**可见** | 点 → 收起 | 回到可见(设置未变) |
| `true` | 完成行**收起** | 点 → 展开 | 回到收起 |

## 6. 测试矩阵

| # | 层 | 动作 → 断言 |
|---|---|---|
| T1 | 后端单测 | `updateSettings` 传 `ganttCollapseCompleted=true` → 落库并回读 true;**不传** → 保持原值(不被 null 抹) |
| T2 | 后端单测 | `ProjectDto` 序列化含新字段;默认项目 = `false` |
| T3 | 前端单测 | `ProjectSettingsPanel`:Switch 初值 = `!collapse`;切换后 PATCH body 发 `{ganttCollapseCompleted: true/false}` |
| T4 | 前端单测 | `useGanttData` 返回值:响应 `ganttCollapseCompleted=true` → `collapseCompleted=true`;缺字段 → `false` |
| E1 | e2e | 项目设置打开「默认展开」→ 甘特有完成票时完成行直接可见;关闭 → 需点「已完成(N)」才见 |
| M1 | manual | 在两个项目分别设成展开/收起,刷新甘特各验证一次;设置中枢开关状态与甘特表现一致 |

## 7. 开放决策(本人按票面既有拍板取读法,请复核)

- **D1 默认值**:票面「用户倾向不折叠」→ 取 `false`(默认展开)。**存量项目迁移后立即变为展开**(旧行为是收起)。若你希望"存量保持收起、只有新项目默认展开",那是另一种落法(迁移默认 true + 新建写 false),需你明确 —— **我按前者做**。
- **D2 UI 措辞**:"已完成任务默认展开"正向开关,落库取反字段,避免反直觉。
- **D3 开关位置**:设置中枢「基本」分区(与"缺省预估=甘特画图输入"相邻),不新建「甘特」分区。

## 8. 验收标准

- [ ] 设置中枢开关存在、读写正确、刷新保持
- [ ] 甘特初值读设置,真假两向都验证
- [ ] 存量项目迁移后为默认展开(按 D1 结论)
- [ ] api.http 补 settings 用例;甘特 SRS §10.6 增补一行
- [ ] 后端 `gradle build` + 相关集成测试绿;前端 tsc/format/visual-lint/npm test 绿