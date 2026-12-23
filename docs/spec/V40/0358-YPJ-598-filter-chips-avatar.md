# 0355 — YPJ-598 看板成员筛选 chips 用真头像(MemberAvatar)替换 emoji 占位

> 编号说明:建票时取 **0355**,但 0355 随后被 YPJ-594 占用、0356 被 YPJ-599 占用 → 合并后改 **0358**(2026-12-19,纯编号整理,内容不变)。

## 0. 影响面清单

| # | 文件 | 改动 |
|---|---|---|
| 1 | `web/app/p/[key]/components/FilterChips.tsx` | 成员 chip:`label` 去 `👤 `,加 `avatar={<MemberAvatar/>}` |
| 2 | `web/app/p/[key]/components/FilterChips.test.tsx`(新) | 渲染断言:chip 内出现 `member-avatar` |

## 1. 目的与范围

看板页成员筛选 chips 能一眼认出是谁(与 BoardCard 卡面头像同源同色)。

## 2. 现状实锤

- `FilterChips.tsx:62`:`label={`👤 ${name}`}` —— emoji 无身份色,与卡面 `MemberAvatar`(首字母 + `memberColor(name)` 派生色)不一致。
- 用户报告(2026-12-19):「用户 icon 不是真实的 icon,是一个没有颜色的假 icon,我需要和 item 使用的 icon 一样的 icon」。

## 3. 设计

`Chip` 换 `avatar={<MemberAvatar name={name} size={24} />}` + `label={name}`。复用现成 `MemberAvatar`(纯展示),不改 `memberColor` 算法、不动 BoardCard。MUI Chip 的 `avatar` prop 自带与 label 的间距与选中反色处理,选中态(primary)下仍可辨。

## 4. 验收标准

1. `FilterChips.test.tsx`:渲染 N 个成员 → N 个 `[data-testid="member-avatar"]`,名字作为 label 出现。
2. `npx tsc --noEmit` / `npm test` / `format:check` 绿。
3. 手测:看板页 chips 显示彩色首字母头像,与卡面同色;点 chip 过滤行为不变。

## 5. 本次不做

- 不改 `memberColor` 算法;不加「成员列表」新面板;不动 `t.filter` 文案。
