# 0199 — YPJ-189 item 活动日志操作人显示修复:#UUID 换成员名

> 状态:待用户过目(v2 修正稿,推倒 v1 的 URL 扩大解读)· 只 web,后端零改动 · 勘察基线 main `eb363422`

## ① 需求

### 原始诉求与实锤归因(票面理解修正)

用户报:详情页活动日志每行 `· #d27c867f-89c3-… ·` 不可读,以为是 item 的 objectId,希望换成 item code。

**实锤归因(代码+git 考古,与票面理解不同)**:日志行显示序列 = `时间 · 操作人 · 动作`。该 `#UUID` 是**操作人(actor)成员的公共 UUID**,不是 item 的 objectId——item 的 objectId 在日志里根本不渲染(同一张票的日志行本就全属于这一票,显示它才是冗余)。链路:

- `ActivityTab.tsx`:`{a.actorMemberId == null ? "GitHub" : (memberNames.get(String(a.actorMemberId)) ?? `#${a.actorMemberId}`)}`
- `memberNames` map 由 JCW-113(`a0ed47a7`,2026-09-12)引入,但该 commit **只加了空 map,从未 setMemberNames、从未拉成员列表**(YPJ-251 拆分原样搬运死状态)→ 2.5 个月来操作人恒回退 `#UUID`。
- 后端 `GET /api/items/{id}/activity` 返回 `actorMemberObjectId`(UUID),DTO 无名字——名字须前端拿成员列表映射。

**修复 = 把操作人显示成成员名**(用户要的「看得懂」),不是把 UUID 换成 item code(那样每行都是同一个码,无信息量)。

### 术语

- **actor**:动作操作人,`actorMemberObjectId`(成员公共 UUID);null = GitHub 动作。
- **displayName**:成员显示名(`GET /api/projects/{key}/members` → MemberDto)。

### 范围

- `web/app/p/[key]/i/[itemId]/page.tsx`:load() 填充 memberNames。
- `web/app/p/[key]/i/[itemId]/types.ts`:`Activity.actorMemberId` 类型 `number | null` → `string | null`(JCW-113 起实值就是 UUID,注解一直错)。
- `web/app/p/[key]/i/[itemId]/components/ActivityTab.tsx`:查不到时的回退 `#UUID` → `未知成员`。

### 非目标

- **URL 编号化不在本票**(v1 扩大解读作废;是否另做见 ⑥ 拍板项)。
- 后端零改动(不加 actor 名字冗余字段,前端映射是既有契约的正当消费)。
- sprint 页 GroupHistoryLog 无操作人列,不涉。

### 分支真值表(操作人段显示)

| actorMemberId | memberNames 命中 | 显示 |
|---|---|---|
| null | — | `GitHub`(不变) |
| UUID | 是(项目在册) | **displayName(修复目标)** |
| UUID | 否(已移出项目) | `未知成员`(替代 `#UUID`) |

### 页面示意图(ASCII,活动日志)

```text
改前:
2026/12/1 08:10:54 · #d27c867f-89c3-4eca-bd25-35ef6afed15a · 状态变更: Done → In Progress
2026/11/7 22:53:33 · #d27c867f-89c3-4eca-bd25-35ef6afed15a · 创建: → 探针

改后:
2026/12/1 08:10:54 · 陈川 · 状态变更: Done → In Progress
2026/11/7 22:53:33 · 陈川 · 创建: → 探针
(成员被移出项目的历史行:… · 未知成员 · …;GitHub 动作行:… · GitHub · …)
```

## ② 详细设计(代码级;仅 web)

1. **page.tsx `load()`**:Promise.all 增一项 `api<{ memberId: string; displayName: string }[]>(`/api/projects/${key}/members`)`(后端返回裸数组,`ProjectMemberService.MemberDto`),结果 `setMemberNames(new Map(rows.map(r => [r.memberId, r.displayName])))`。随既有并行组走,不另起 effect。
2. **types.ts**:`actorMemberId: number | null` → `string | null`。
3. **ActivityTab.tsx**:map 未命中回退 `` `#${a.actorMemberId}` `` → `"未知成员"`。
4. 多处同构平移:无(单消费点,`rg memberNames` 全站仅此一处)。

### 否决的备选

- **显示 item code 替代 UUID**:否——归因错误;日志行全属当前票,行行同码无信息。
- **后端 activity DTO 直接带 actor 名**:否,契约变更须先问;前端成员列表是既有契约,消费即可。
- **单独 useEffect 拉成员**:否,load() 已是并行组,顺手一项最简。

### e2e(8082)

新增 1 例:建票+改状态后开详情 → 活动日志行含操作人显示名、不含 UUID 形状(`/[0-9a-f]{8}-[0-9a-f]{4}/`)。现有断言零影响(纯显示层)。

## ③ 手工测试用例(dev 3001;落档 `docs/testing/manual-test-cases.md` §YPJ-189)

- **M-189-1** 打开一张有操作史的票详情 → 活动日志每行操作人显示成员名(如「陈川」),无 `#UUID`。
- **M-189-2** 把某成员移出项目后再看其历史动作行 → 显示「未知成员」(不显示 UUID)。
- **M-189-3** GitHub 动作行(如仓库有联动)仍显示「GitHub」。
- **M-189-4** 零扰动:日志外其它页签/右栏正常(members 为新增只读拉取)。

## ④ 验证清单

- [ ] `npx tsc --noEmit` 绿
- [ ] `npm run format` 绿
- [ ] e2e 新例绿 + 详情页相关回归绿(用户侧跑)

## ⑤ 实现票

YPJ-189(task,2h,V33;分支 `feat/YPJ-189-item-code-display`;分支名沿用开工时的建,不重建)。

## ⑥ 开放决策清单(2026-12-02,待用户拍板)

**URL 编号化去留**(v1 误扩大到全站 17 处入口链接;已全部勘察完,随时候命):
- 现状不一致:入口链接(看板卡/通知/首页/搜索/backlog/overview/甘特/sprint 表)→ 地址栏 UUID;详情页 prev/next → 地址栏编号;编号 URL 解析、key 段纠正详情页已完整支持。
- 换的收益:地址栏/复制/分享/书签可读,全站地址形状一致。成本:17 处一行替换,行类型全带 `number`(已逐一核),零后端,现有 e2e 断言均通配 `/i/.+` 零破坏。
- 不换的理由:原始票面只指日志栏;地址栏 UUID 无功能伤害,用户未必读 URL。
- 选项:**A** 本票只修操作人显示,URL 不做 · **B** 顺手同 PR 做(改 17 行+1 条 e2e,半小时内) · **C** 另立票排期。
- agent 建议 B(收益/成本比高、勘察已完备),决定权在用户。
