# 0199 — YPJ-189 item 对外链接编号化:objectId 展示换 item code

> 状态:待用户过目(过目后才编码)· 只 web,后端零改动 · 勘察基线 main `eb363422`

## ① 需求

### 目的与范围

全站跳转 item 详情的链接与地址栏 URL,从 UUID(objectId)换成 item code(编号,如 `YPJ-189`);API 寻址保持 UUID 不变。纯前端展示替换。

现状:详情页头部已显示编号 chip,详情页 URL 也已支持编号寻址(prev/next、搜索纠正都是编号),但**全站 17 处入口链接仍用 `it.itemId`(UUID)拼 `/i/` 链接**——用户从任何入口(看板卡/通知/首页/搜索/backlog/overview/甘特/sprint 表)点进详情,地址栏与复制出来的链接都是一串不可读 UUID。本票把入口链接全部换成编号。

### 术语

- **item code**:项目内递增编号,API 字段 `number`(词汇表:Item = 项目内递增编号 CHE-1 式)。
- **objectId**:item 公共 UUID,API 字段 `itemId`;本文「UUID」均指它。

### 非目标

- 后端零改动:不新增 by-number 寻址端点,编号解析沿用既有 `/api/search`。
- 详情页 UUID 直链**兼容保留**(旧书签/旧复制链接不断,解析逻辑不动)。
- 已显示编号的位置(header chip、表格编号列、看板卡角标等)不动。

### 分支真值表(链接构造 × 详情页行为;改后全貌)

| 入口 | 链接构造 | 详情页行为 | 地址栏终态 |
|---|---|---|---|
| 全站入口(本票改) | `/i/{number}` | search 解析 number→itemId 取数 | **`/i/{number}`** |
| 详情 prev/next、Ctrl+←/→ | `/i/{number}`(既有) | 同上 | `/i/{number}` |
| 旧书签 / UUID 直链 | `/i/{uuid}` | UUID_RE 直取(既有) | UUID(兼容保留,不纠正) |
| 编号在其它项目 | `/i/{number}` | `router.replace` 纠正 key 段(既有) | 他项目 `/i/{number}` |
| 编号不存在 | `/i/{number}` | numNotFound 文案(既有) | — |
| API 寻址(全站 `api()` 调用) | `/api/items/{itemId}` | 不涉及,零改动 | — |

### 页面示意图(ASCII,地址栏前后对比)

```text
改前(任一入口点进详情):
┌────────────────────────────────────────────────────────────┐
│ ← 返回看板                                                  │
│ [YPJ-189]  1/5                              ◀ ▶            │
├────────────────────────────────────────────────────────────┤
│ 地址栏: /p/YPJ/i/f1799a0d-8b38-42ab-b1fe-e646a11c996f  ← 不可读 │
└────────────────────────────────────────────────────────────┘

改后:
┌────────────────────────────────────────────────────────────┐
│ ← 返回看板                                                  │
│ [YPJ-189]  1/5                              ◀ ▶            │
├────────────────────────────────────────────────────────────┤
│ 地址栏: /p/YPJ/i/YPJ-189                                ← 编号 │
└────────────────────────────────────────────────────────────┘

详情页内容/右侧栏/页签全部不变(纯链接替换,零 UI 结构改动)。
```

## ② 详细设计(代码级;仅 web)

### 改法

17 处 `/i/${X.itemId}` → `/i/${X.number}`,一处一行;**python 批量替换 + `rg 'i/\$\{[a-z]+\.\itemId'` 残留验证**(多文件同构平移,不逐处手敲)。行号为基线 main `eb363422` 实测:

| # | 文件 | 行 | 行类型(已核有 `number: string`) |
|---|---|---|---|
| 1 | `web/app/page.tsx` | 225 | StandupItem |
| 2 | `web/app/page.tsx` | 342 | NotifDto |
| 3 | `web/app/page.tsx` | 560 | Shortfall.items |
| 4 | `web/app/standup/page.tsx` | 81 | StandupItem |
| 5 | `web/app/notifications/page.tsx` | 135 | NotificationRow |
| 6 | `web/app/search/page.tsx` | 68 | SearchResult |
| 7 | `web/app/p/[key]/backlog/page.tsx` | 201 | Item |
| 8 | `web/app/p/[key]/backlog/page.tsx` | 209 | Item |
| 9 | `web/app/p/[key]/overview/page.tsx` | 193 | Item(overview) |
| 10 | `web/app/p/[key]/overview/page.tsx` | 213 | Item(overview) |
| 11 | `web/app/p/[key]/components/BoardCard.tsx` | 48 | Item(`p/[key]/types`,router.push) |
| 12 | `web/app/p/[key]/components/BoardCard.tsx` | 180 | Item(`p/[key]/types`,href) |
| 13 | `web/app/p/[key]/gantt/GanttChart.tsx` | 233 | GanttRow |
| 14 | `web/app/p/[key]/gantt/components/TitleColumn.tsx` | 67 | GanttRow |
| 15 | `web/app/p/[key]/gantt/components/UnscheduledGroup.tsx` | 29 | GanttRow |
| 16 | `web/app/p/[key]/sprint/[id]/components/SprintItemsTable.tsx` | 52 | Item(sprint types) |
| 17 | `web/app/p/[key]/sprint/[id]/components/SprintItemsTable.tsx` | 62 | Item(sprint types) |

不动的既有编号寻址(勘察确认,无需改):详情页 prev/next(`useItemNav.ts:96-97` 已 `.number`)、详情页 URL 纠正(`i/[itemId]/page.tsx:102-113`)、`flow/page.tsx:242`(散点 id 非链接)、ActivityTab/GroupHistoryLog `objectId`(React key 非展示)。

### 否决的备选

- **统一 Link 包装组件/helper**:否。17 处一行改动,引抽象不值(最简可行实现)。
- **详情页把 UUID URL replace 成编号**(进详情后纠正地址栏):否。多一跳导航闪烁;票面要「展示换 code」,入口即编号最直接;UUID 直链保留兼容更符合「与现有实现行为一致」读法。
- **后端 by-number 寻址端点**:否。纯前端票,编号解析已走 search,不扩契约(契约变更须先问)。

### e2e(8082)

现有断言均通配 `/i/.+`(`gantt.spec.ts:367` 等),编号化零破坏。**新增 1 例**(board.spec.ts,钉住语义防回退):看板卡点击 → `toHaveURL(/\/i\/${projectKey}-\d+$/)`。

## ③ 手工测试用例(dev 3001;落档 `docs/testing/manual-test-cases.md` §YPJ-189)

- **M-189-1** 看板卡点击进详情 → 地址栏 `/p/KEY/i/KEY-N`,详情内容正确;返回看板正常。
- **M-189-2** 抽查其余入口各一条:通知、首页 standup 列、搜索结果、backlog、overview、甘特行标题、sprint 表 → 地址栏均编号。
- **M-189-3** 旧 UUID 链接直达(复制一张票的 UUID 拼 `/i/{uuid}`)→ 详情正常打开(兼容)。
- **M-189-4** 详情内 Ctrl+→/← prev-next → 地址栏编号随票切换。

## ④ 验证清单

- [ ] `npx tsc --noEmit` 绿
- [ ] `npm run format` 绿
- [ ] e2e 新例 + gantt/board 相关回归绿(用户侧跑;agent 只写)

## ⑤ 实现票

YPJ-189(task,2h,V33;分支 `feat/YPJ-189-item-code-display`)。

## ⑥ 开放决策清单

无强制决策。一处默认读法请过目时确认:**UUID 直链不强制纠正成编号**(真值表第 3 行;理由:少一跳导航、兼容旧分享链接)。若要「进详情即纠正」,加一行 replace 即可,编码时顺手。
