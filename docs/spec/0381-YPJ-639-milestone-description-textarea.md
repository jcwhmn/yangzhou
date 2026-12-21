# 0381 — YPJ-639:milestone 描述输入框改多行(textarea)

> 票:YPJ-639(V42 插队缓冲区,预估 5h)。来源:YPJ-630 手工验收复盘——里程碑描述已接 Markdown 只读渲染,但编辑入口仍是单行 input,多行/表格 Markdown 无法自然输入。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `web/components/MilestonePage.tsx` | 描述 `TextField` 加 `multiline minRows={2}`(与 item 详情页描述编辑、CloseReasonDialog 既有风格一致),自动增高 |
| `web/components/MilestonePage.test.tsx` | 新增 1 例:描述控件为 `TEXTAREA` 且可输入含换行的 Markdown 原文 |
| `web/e2e/milestone.spec.ts` | 不动——e2e 无描述输入交互断言,不受影响 |

## 1. 设计

单点改动:MUI `TextField` 的 `multiline` + `minRows={2}`。value 仍为 Markdown **原文**(string),保存链路(`description` state → `api` payload)不变——满足票面「回填保持 Markdown 原文语义不变」。表单为 flex 行布局,多行框自动撑高,不破坏单行布局。

不做(票面边界):item 描述/评论等其他 surface;校验/渲染/后端契约。

## 2. 验收对照

- [x] 描述含换行 Markdown 可自然输入(组件测试断言 TEXTAREA + 多行 value)
- [ ] 保存后渲染正确(复用 M1-2 既有渲染链路,归 QA 手测)
- [ ] 原有 milestone.spec.ts e2e 绿(归 QA)
