# 0380 — YPJ-630 G1/G2 多表面:milestone 描述 + close_note 接 Markdown 链路

- **日期**:2026-12-23
- **票**:YPJ-630(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **权威依据**:spec 0373(四 surface 校验已落地)、spec 0378(MarkdownBody);`docs/requirement/Markdown 内容能力 SRS.md` §4.1

## 1. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| **入口** | 里程碑页(描述只读展示)+ 详情页右栏(终态关闭说明只读展示) |
| **数据面** | 无(后端校验 612 已覆盖四 surface,零改动) |
| **视图** | `MilestonePage`、`ItemSidebar` 各加一处 MarkdownBody;`MarkdownBody` props 放宽(见 §3.1) |
| **可观测面** | 无 |
| **反向操作** | 可逆:删两处展示即回退 |

## 2. 需求与现状实锤

- **后端零改动**:612 已按 surface 参数化(`ContentPolicy.surface("milestone"/"close_note")`),`ContentValidationApiTest` 已有 milestone/close_note 400 与往返用例;api.http 已有 closeNote 用例。
- **前端现状**(读码实锤):milestone description 目前只存在于行内编辑 TextField,**无只读展示**;closeNote 目前只作为 `CloseReasonDialog` 的 `initialNote`,**详情页无处显示**。本票 = 新增两处只读 Markdown 展示(非替换)。
- `time_entry.note` 保持纯文本,不动(票面非范围)。

## 3. 详细设计

### 3.1 MarkdownBody props 放宽

milestone/close_note 场景无 item 附件上下文 → `onGetUrl`、`attachments` 改可选,缺省 `attachments=[]`、`onGetUrl` no-op reject:载荷里的规范附件 URL 降级为短 id 文本、点击显「附件不存在」既有 missing 提示——与 SRS「无权/缺失 → 降级」一致,不为两表面造附件通道。

### 3.2 接入点

1. `MilestonePage.row(m)`:名称/状态行下方,`m.description` 非空时渲染 `<MarkdownBody text={m.description} />`(缩进小字,折叠阈值同策略)。
2. `ItemSidebar`:终态(`isFinal`)且 `item.closeNote` 非空时,理由 chip 下方渲染 `<MarkdownBody text={item.closeNote} />`(closeReason=done 时 note 恒 null,既有写入语义已保证)。

### 3.3 编辑态

两处编辑 TextField/Dialog 均零改动(与 613 同口径:展示归 MarkdownBody,编辑归 615)。

## 4. 测试(用例矩阵)

| # | 动作 | 断言 |
|---|---|---|
| MS1 | milestone 行含 Markdown 描述 | row 下方 MarkdownBody 渲染出语义标签(标题) |
| MS2 | description 为 null/空 | 不渲染 MarkdownBody(无空壳) |
| MS3 | MarkdownBody props 缺省 | 不传 onGetUrl/attachments 不崩;附件 URL 降级短 id 文本 |
| CN1 | 终态票 closeNote 含 Markdown | 右栏 chip 下渲染(标题语义标签) |
| CN2 | 非终态票 / done 无 note | 不渲染 |
| MS-CI | 既有 MilestonePage 测试回归 | 全绿 |

## 5. 验收标准

- [ ] MS1–CN2 全绿;MilestonePage/ItemSidebar 既有测试回归绿
- [ ] `npm test` + `tsc` + `visual-lint` + `ratio` 绿
- [ ] 后端零改动取证:`gradle test` 绿(无 diff 即可,跑 :markdown:test 与 ContentValidationApiTest 已在 612/614 覆盖)
- [x] e2e 不新增(展示面小;主路径由既有 milestones/detail 用例守);As-built 记 §6

## 6. As-built

- 实现 = 计划原样:`MarkdownBody.tsx` props 放宽可选(LeafCtx 值恒完整,可选性只在 props 层)+ 两处新增只读展示;6 文件 +123/−20,后端零 diff。
- 用例矩阵 MS1–CN2 全落(6 新用例):MS1/MS2 入 MilestonePage.test,CN1/CN2 入 ItemSidebar.test,MS3 入 MarkdownBody.test;既有回归全绿。
- 验证取证(本地,web/ 下):`npm test` 1244/1244(含覆盖率门禁)、`npx tsc --noEmit` 0 错、`node --test scripts/visual-lint.test.mjs` 6/6、`format:check` 绿、ratio 借主 checkout 后端 XML = 2915/178 = 16.38 ≥ 8(spec 0380 零后端 diff,handoff §4.8 口径)。
- 偏差说明:MS2 断言锚改用状态文案(里程碑名 "M1" 同时出现在行与时间线,findByText 撞多元素); LeafCtx 类型从 Pick 改为内联完整形状(TS 严格模式下 Pick 会把可选性带进 context)。
- worktree 首次验证前补 `pnpm install`(A151 同款:wt-630 无 node_modules)。
