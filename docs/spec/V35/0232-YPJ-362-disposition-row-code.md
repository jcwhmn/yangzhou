# spec 0232 — YPJ-362 完成 Sprint 处置对话框 item 行补编号(code)

## ① 需求

来源:YPJ-362(2026-12-03 dev 手测完成 Sprint 处置流程时发现;V35,0.5h)。

- **现状**:处置对话框每行只渲染 `r.title`,编号(`number`,如 `YPJ-341`)不显示。标题可重复、可改名、长度参差 → 处置过程中无法确认点的是哪张票。
- **目标**:行显示「编号 + 标题」,编号在标题之前、视为首要识别信号;编号与看板/表格同源同格式(同一字段 `Item.number`,同一 MUI 展示形态),不另造格式化函数。
- **非目标**:不改处置 API/请求契约(`dispositions` 仍只带 `itemId`/`targetGroupId`);不改处置流程语义;不改行内按钮 aria-label(既有 e2e `回 Backlog <title>` 选择器依赖);不动其他页面的编号渲染。

## ② 详细设计

三处小改,零新组件:

1. `web/app/p/[key]/sprint/[id]/types.ts`:`Disp.rows` 元素加 `number: string`(itemId/title/toBacklog 不变)。
2. `web/app/p/[key]/sprint/[id]/page.tsx`(开处置处,约 165 行):rows 映射补 `number: it.number`——数据源 `nonFinal` 本就是 `Item[]`,`number` 已在类型里,无新增请求。
3. `DispositionDialog.tsx` 行内:标题 `Box` 之前插 `<Chip label={r.number} size="small" variant="outlined" sx={{ flexShrink: 0 }} />`。

- **同源同格式**:与看板卡(`BoardCard.tsx` 104 行)完全一致——`Chip / size="small" / variant="outlined"`,只额外加 `flexShrink: 0` 保证窄屏与长标题下编号不被压缩折行(票面验收第 3 条)。行容器已是 `display:flex / alignItems:center / gap:1`,Chip 与标题自然同行。
- **否决备选**:
  - 抽公共 `ItemCode` 组件——票面只要「同源同格式」,现有全仓 8+ 处均为内联 Chip,抽组件等于顺手重构无关代码(宪法:外科手术式改动)。
  - 把编号拼进标题字符串(`#YPJ-341 标题`)——与看板/表格形态不一致,且标题 `ellipsis` 会连带截断编号。
- **aria-label 保持原样**(`回 Backlog ${title}`):改它会打挂 `web/e2e/group-complete-disposition.spec.ts:202` 的既有选择器,而可访问名对屏幕阅读器已足够(`item` 行的编号在可读文本内)。

### 渲染真值表

| 场景 | 期望 |
|---|---|
| 单行 | `[编号 Chip] 标题`(编号在前) |
| 多行 / 标题重复 | 每行各自编号,同标题可区分 |
| 窄屏 + 长标题 | 编号 Chip 不收缩、不折行;标题照旧 ellipsis |
| 行已标「回 Backlog」 | 编号/标题保留,右侧「将回 Backlog」徽标 + 「撤销」按钮不变 |

### 测试(新增组件测试 3 例,`DispositionDialog.test.tsx`)

spec 0222/0223 惯例:同目录 `makeDisp(over: Partial<Disp>)` 工厂;MUI 组件测试只断行为/文本,DOM 顺序用 `textContent` 断言。

| # | 动作 | 断言 |
|---|---|---|
| 1 | 渲染 1 行(`YPJ-341` + 标题) | 编号 Chip 文本在标题之前出现(`行文本 === "YPJ-341标题"` 前置关系) |
| 2 | 渲染 2 行、标题相同、编号不同 | 两行文本分别以各自编号开头(标题重复仍可区分) |
| 3 | 点某行「回 Backlog」 | `onToggleRow(1)` 收到该行下标;行文案仍在(编号未丢) |

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-362-1 组详情页完成 Sprint → 处置对话框:每行左侧可见编号 Chip,右侧标题
- [ ] M-362-2 编号形态与看板卡一致(outlined small Chip),与表格编号一致(同 `number` 字段)
- [ ] M-362-3 窄窗口(约 400px)+ 超长标题:编号完整可见,标题省略号截断
- [ ] M-362-4 「回 Backlog」/「撤销」按钮照旧工作,摘要计数正确
- [ ] M-362-5 `web/` 下 `npm test` 绿(含新增 3 例),`npx tsc --noEmit` 0 错误