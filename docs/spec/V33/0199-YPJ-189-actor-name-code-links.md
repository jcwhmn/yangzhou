# 0199 — YPJ-189 item 活动日志操作人显示修复 + 对外链接编号化

> 状态:已合并 #301(2026-12-02,As-built 见 ⑦)· 只 web,后端零改动 · 勘察基线 main `eb363422`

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

**甲部分:操作人显示修复**

- `web/app/p/[key]/i/[itemId]/page.tsx`:load() 填充 memberNames。
- `web/app/p/[key]/i/[itemId]/types.ts`:`Activity.actorMemberId` 类型 `number | null` → `string | null`(JCW-113 起实值就是 UUID,注解一直错)。
- `web/app/p/[key]/i/[itemId]/components/ActivityTab.tsx`:查不到时的回退 `#UUID` → `未知成员`。

**乙部分:对外链接编号化(拍板选项 B,2026-12-02)**

全站入口链接 `/i/${X.itemId}` → `/i/${X.number}`,共 **20 处 13 文件**(v1 勘察 17 处 + 批量替换残留检查补逮 3 处:表格 ItemsTable×2、详情页子条目 SubitemsBlock×1,行类型均带 `number`,其中 ItemsTable 本就渲染 `it.number` 编号列)。

### 非目标

- 后端零改动(不加 actor 名字冗余字段,前端映射是既有契约的正当消费;不加 by-number 寻址端点,编号解析沿用既有 `/api/search`)。
- 详情页 UUID 直链**兼容保留**(旧书签/旧复制链接不断,解析逻辑不动)。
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

### 甲:操作人显示

1. **page.tsx `load()`**:Promise.all 增一项 `api<{ memberId: string; displayName: string }[]>(`/api/projects/${key}/members`)`(后端返回裸数组,`ProjectMemberService.MemberDto`),结果 `setMemberNames(new Map(rows.map(r => [r.memberId, r.displayName])))`。随既有并行组走,不另起 effect。
2. **types.ts**:`actorMemberId: number | null` → `string | null`。
3. **ActivityTab.tsx**:map 未命中回退 `` `#${a.actorMemberId}` `` → `"未知成员"`。
4. 多处同构平移:无(单消费点,`rg memberNames` 全站仅此一处)。

### 乙:链接编号化

python 正则批量替换 `(/i/\$\{[A-Za-z]+\.)itemId\}` → `$1number}`(20 处),残留检查(`rg` 同模式扫全 web/app)为 **0** 才算完——该检查 v1 后实际逮到 3 处勘察遗漏,证明必须机器扫而非人工清单。

分支真值表(链接构造 × 详情页行为;改后全貌):

| 入口 | 链接构造 | 详情页行为 | 地址栏终态 |
|---|---|---|---|
| 全站入口(乙部分改) | `/i/{number}` | search 解析 number→itemId 取数 | **`/i/{number}`** |
| 详情 prev/next、Ctrl+←/→ | `/i/{number}`(既有) | 同上 | `/i/{number}` |
| 旧书签 / UUID 直链 | `/i/{uuid}` | UUID_RE 直取(既有) | UUID(兼容保留,不纠正) |
| 编号在其它项目 | `/i/{number}` | `router.replace` 纠正 key 段(既有) | 他项目 `/i/{number}` |
| 编号不存在 | `/i/{number}` | numNotFound 文案(既有) | — |
| API 寻址(全站 `api()` 调用) | `/api/items/{itemId}` | 不涉及,零改动 | — |

### 否决的备选

- **显示 item code 替代 UUID**:否——归因错误;日志行全属当前票,行行同码无信息。
- **后端 activity DTO 直接带 actor 名**:否,契约变更须先问;前端成员列表是既有契约,消费即可。
- **单独 useEffect 拉成员**:否,load() 已是并行组,顺手一项最简。

### e2e(8082)

既有 @smoke「建 item → 详情 → … → 活动日志」(board.spec.ts)扩 3 断言,零新例:① 入口(backlog 行)点击后地址栏 = `/i/KEY-N`;② 日志状态变更行前缀 = 操作人名 `me · `;③ 详情页无 UUID 形状文本(回退根除)。看板卡等其余入口同构一行改,tsc + 手测 M-189-5 抽查覆盖,不逐入口写 e2e。编号 URL 解析路径既有用例已覆盖(item-prev-next 全程按编号 URL 导航)。

否决:为每个入口各写一例——20 处同一行替换,入口级 e2e 无增量信息,成本不值。

## ③ 手工测试用例(dev 3001;落档 `docs/testing/manual-test-cases.md` §YPJ-189)

- **M-189-1** 打开一张有操作史的票详情 → 活动日志每行操作人显示成员名(如「陈川」),无 `#UUID`。
- **M-189-2** 把某成员移出项目后再看其历史动作行 → 显示「未知成员」(不显示 UUID)。
- **M-189-3** GitHub 动作行(如仓库有联动)仍显示「GitHub」。
- **M-189-4** 零扰动:日志外其它页签/右栏正常(members 为新增只读拉取)。
- **M-189-5** 入口抽查各一:看板卡、backlog、表格、通知、首页 standup、搜索 → 点进详情地址栏均为 `/p/KEY/i/KEY-N`(编号),详情内容正确。
- **M-189-6** 旧 UUID 链接直达(复制票 UUID 拼 `/p/KEY/i/{uuid}`)→ 详情正常打开(兼容保留)。

## ④ 验证清单

- [ ] `npx tsc --noEmit` 绿
- [ ] `npm run format` 绿
- [ ] e2e @smoke 扩断言绿(编号 URL/操作人名/无 UUID 回退)+ 详情页相关回归绿(用户侧跑)

## ⑤ 实现票

YPJ-189(task,2h,V33;分支 `feat/YPJ-189-item-code-display`;分支名沿用开工时的建,不重建)。

## ⑥ 决策记录

**URL 编号化去留**(2026-12-02 用户拍板:**B,顺手同 PR 做**)。v1 曾误扩大到全站(未过目即扩,退回修正);v2 收窄为甲部分并摆选项;拍板后乙部分回归本票。真值表第 3 行读法维持:**UUID 直链兼容保留,不强制纠正成编号**(少一跳导航,旧分享链接不断)。

## ⑦ As-built(2026-12-02,合并 #301,squash `efc034bf`)

- 落地与 spec 零偏差:甲 3 文件;乙 20 处 13 文件(含残留检查补逮的表格 ItemsTable×2、子条目 SubitemsBlock×1);e2e 采既有 @smoke 扩 3 断言(零新例)。
- 验证:tsc/prettier 绿;agent 本机 @smoke 29/29 绿(8082);用户自动化全过 + 手测 M-189-1 过(日志操作人显示「me」);M-189-2~6 未逐条回填,用户径行合并拍板。
- 台账:无新增(无红例)。
