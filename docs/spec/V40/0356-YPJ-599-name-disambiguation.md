# 0356 — YPJ-599 成员列表显示名消歧(完全重名加序号)

## 0. 影响面清单

| # | 文件 | 改动 |
|---|---|---|
| 1 | `web/lib/memberNames.ts`(新)+ `.test.ts` | `disambiguateNames(names): string[]` |
| 2 | `web/app/p/[key]/components/FilterChips.tsx` | 看板成员 chips 用消歧名,过滤值仍用原名 |
| 3 | `web/app/members/page.tsx` | 成员表显示名消歧(`nameOf(m)`) |
| 4 | `web/components/AssignPopover.tsx` | 指派候选名消歧(`candNameOf(c)`) |

## 1. 目的与范围

列表里的成员重名时能分清。**item 卡 / 甘特行 / 日历等紧凑位置一律豁免** —— 那里靠头像颜色区分,重名就重名(用户 2026-12-19 明确)。

## 2. 规则

- 整名在目录内唯一 → **原样**(唯一的「人工」仍显示「人工」,不缩成「人」)。
- 同首字不算重名:「老大」「老二」各自原样。
- **整名完全相同 → 加序号**「张三1」「张三2」,序号按出现序(成员目录顺序)。

> 最初讨论过「最短唯一前缀」;用户 2026-12-19 拍板放弃 —— 只处理真正的完全重名,缩写在列表里读起来像残缺。

## 3. 数据来源

各页面现有数据(看板 `memberOptions` / 成员页 `members` / 指派候选 `cands`),纯前端派生,**零 API 契约变更**,不引入 provider。

> 局限:`memberOptions` 只含本板出现过的负责人,若同名者不在同板则不会加序号。这是可接受的(同板不可分辨才需要消歧)。

## 4. 验收标准

1. `memberNames.test.ts` 5 例:无重名原样 / 同首字不算重名 / 完全重名 1-2 / 三个重名连续 / 空列表。
2. 三处接入后 `npx tsc --noEmit` / `npm test` / `format:check` / `ratio` 绿;`AssignPopover` 既有 13 例仍绿。
3. 手测:两个同 displayName 成员 → 看板 chips、成员表、指派候选都显示 `名字1` / `名字2`;item 卡头像不变。

## 5. 本次不做

- 不改后端 `displayName`;不改通知正文/活动流里的名字(那是叙述文本,不是列表)。
- 不做全局成员 provider;不做最短唯一前缀。