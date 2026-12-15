# 0306 YPJ-520:编号展示改「子 ← 父」

> item:YPJ-520 · V39 插队缓冲区 · 分支 `feat/YPJ-520-code-trail` · 2026-12-17

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | item 编号的五处展示:看板卡、backlog 表、table 表、sprint 表、详情页头。无 CLI/api.http 变化 |
| 数据面 | 零读写变化。只用既有 `number` / `parentNumber` / `parentItemId` 字段 |
| 视图 | 上述五处编号区顺序对调(子在前大字、父在后小字);标题/状态/其他列不动;甘特左栏不动(列宽与链路自成一套) |
| 可观测面 | 无 |
| 反向操作 | 父编号仍是可点链接(跳父条目);无父条目不渲染箭头段;子编号在表格里仍可点进详情(from 参数保持) |

## 1. 需求

- 编号展示统一为 **子 ← 父**:本条目编号在前、字号大(主体);父编号在后、字号小(`text.secondary`),中间箭头 `←`。
- 父编号保留链接语义(点父编号跳父条目,`stopPropagation` 与现状一致;表格里父链接 `from` 参数按当前视图)。
- 无父条目时只有子编号,无箭头、无空段。
- 抽公共组件承载,消除五处重复拼接字符串。

### 非目标

- 甘特左栏编号(其列宽/链路/汇总条自成一套,属 SRS 真值表范围)。
- 层级排序/父子语义/拖拽,danger zone 一律不动。
- 「父编号在前」的其它语义场景(如冲突弹窗文案 `spec 0247` 处置说明)不动。

## 2. 详细设计

### 2.1 公共组件

新文件 `web/components/ItemCodeTrail.tsx`:

```tsx
<ItemCodeTrail
  number="YPJ-101"
  parentNumber="YPJ-100"
  selfHref={`/p/YPJ/i/YPJ-101?from=table`}   // 缺省=纯文本(卡片/详情页头)
  parentHref={`/p/YPJ/i/YPJ-100`}             // 有 parentNumber 才用
  numberAs="chip"                              // 缺省 "text"(表格/详情);卡片用 chip
/>
```

渲染:

```text
[子编号(body2 大字)]  [← 父编号(caption 小字 text.secondary)]
        ↑ selfHref? Link       ↑ parentHref? Link + stopPropagation
```

- 布局 `Stack direction="row" spacing={0.5} alignItems="baseline"`(baseline 让大小字对齐在同一基线)。
- 空 `parentNumber` → 不渲染箭头段(零占位)。
- `numberAs="chip"` → 子编号用现有 `Chip size="small" variant="outlined"`(看板卡现样式),否则 `Typography variant="body2"`。
- 纯文案化:箭头 `t.item.parentArrow = "←"`(文案外置,不用裸字面量)。

### 2.2 五处接入

| 文件 | 改法 |
| --- | --- |
| `app/p/[key]/components/BoardCard.tsx` | 删「父 Link + number Chip」旧排布 → `<ItemCodeTrail numberAs="chip" number={it.number} parentNumber={it.parentNumber} parentHref={/p/{key}/i/{parentItemId}} />`(卡片点击由外层 Card 处理,子编号不加 Link) |
| `app/p/[key]/backlog/page.tsx` | 单元格字符串拼接 → `<ItemCodeTrail number selfHref={?...from=backlog} parentNumber parentHref={/p/{key}/i/{parentItemId}} />` |
| `app/p/[key]/table/components/ItemsTable.tsx` | 同上,`from=table` |
| `app/p/[key]/sprint/[id]/components/SprintItemsTable.tsx` | 同上,`from=sprint-{groupId}` |
| `app/p/[key]/i/[itemId]/components/ItemHeader.tsx` | 父 Link 从 Chip 前挪到 Chip 后 → `<ItemCodeTrail numberAs="chip" number={item.number} parentNumber parentHref={/p/{key}/i/{parentItemId}} />` |

注:表格里父链接的 `parentItemId` 取 `it.parentItemId`(既有字段,DTO 已带)。

### 2.3 状态 × 动作真值表

| 状态 | 动作 | 行为 |
| --- | --- | --- |
| 有父 | 看编号区 | `子编号(大) ← 父编号(小)` |
| 有父 | 点子编号(表格) | 跳本条目详情(现行为不变,`from` 参数保持) |
| 有父 | 点父编号 | 跳父条目;不触发所在行/卡的跳转 |
| 有父 | 点箭头 | 无动作(非链接) |
| 无父 | 看编号区 | 仅子编号,无箭头 |
| 看板卡 | 看编号区 | 子 = 现有 outlined Chip;父 = 其右侧小字链接 |
| 看板卡/表格 | 拖动/回车 | 行为不变(仅渲染层) |

### 2.4 页面示意(ASCII)

```text
改前                            改后
┌────────────────┐              ┌────────────────┐
│ YPJ-100 › [YPJ-101] │  ...     │ [YPJ-101] ← YPJ-100 │  ...
│ 标题                  │         │ 标题                 │
└────────────────┘              └────────────────┘
表格改前: YPJ-100 › YPJ-101       表格改后: YPJ-101 ← YPJ-100
                                    ↑大字   ↑小字灰
```

## 3. 手工测试用例

落档 `docs/testing/manual-cases/2026-12-17-YPJ-520.md`(dev 3001):

1. 看板卡:有父的卡显示 `[子编号] ← 父编号`;点父编号跳父条目,点卡其它区域跳子条目。
2. backlog / table / sprint 表:编号列同序;点子编号进子条目(返回链正确),点父编号进父条目。
3. 无父条目:只见子编号,无箭头、无残缺。
4. 详情页头:子编号大字 chip 在前,父编号小字在后且可点。
5. 父子层级深(孙:YPJ-1 → 2 → 3):每层只显示自身编号 + 直接父编号,不显示整条链。

## 4. 验收

- [ ] 五处编号区一致显示 子 ← 父,子大字、父小字
- [ ] 点父编号跳父条目;无父条目不显示箭头与父段
- [ ] 既有相关组件测试同步更新并绿