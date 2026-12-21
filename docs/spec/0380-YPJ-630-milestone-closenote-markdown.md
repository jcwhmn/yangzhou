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
- [ ] e2e 不新增(展示面小;主路径由既有 milestones/detail 用例守);As-built 记 §6

## 6. As-built

(完工后补)
