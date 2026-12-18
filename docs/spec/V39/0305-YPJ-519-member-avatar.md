# 0305 YPJ-519:看板卡 member 头像置左上

> item:YPJ-519 · V39 插队缓冲区 · 分支 `feat/YPJ-519-member-avatar` · 2026-12-17

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | 仅看板卡(`BoardCard`)。头像本身即改派入口(承接现 AssignPopover);无 CLI/api.http 变化 |
| 数据面 | 零读写变化。颜色由 **member name 前端派生**(非 `member.color`),卡片左边框同步改用它;DTO 不动 |
| 视图 | 看板:卡左上恒见头像;chips 行移除负责人 chip(被挤压的根因)。backlog/table/sprint/详情/甘特/日历:零变化 |
| 可观测面 | 无新 activity/通知 |
| 反向操作 | 改派/取消指派走既有 `PUT /items/{id}/assignee`(不变);未指派卡显示占位头像,点击同改派;停用负责人标记保留(chips 行小 chip + tooltip 注明) |

## 1. 需求

- 每张看板卡**左上**恒定显示负责人头像:圆形,内容 = member name 派生的首字母,底色 = name 派生的颜色。
- 同一 member 颜色恒定;不同 member 颜色有区别度(现后端 `member.color` 15 人里 11 人为 null、且 8 色轮转 >8 人撞色,不满足)。
- 头像 = 改派入口:点击开既有 `AssignPopover`(与现在负责人 chip 同语义,含「分配给我」/候选/冲突弹层链路)。点头像不得触发卡片跳详情。
- 未指派:虚线空心占位头像(无字母),tooltip「未指派」,点击同样开改派。
- 移除 chips 行里的「👤 负责人」chip;`负责人已停用` 小 chip 保留(在 chips 行,tooltip 头像时也注明)。
- 卡片左边框色 = 同一派生色(一人一色,不出现两个颜色)。

### 非目标

- 后端 `member.color` 改造与存量补齐(另立票;本票前端派生覆盖显示)。
- 其他视图的负责人展示、成员管理页头像。

## 2. 详细设计

### 2.1 颜色与首字母(纯函数)

新文件 `web/lib/memberAvatar.ts`:

- `memberInitials(name: string | null): string`
  - 含 CJK → 首个字符(「QA·Chen」之外的中文名:张三 → 张)
  - 纯 ASCII → 首单词首字母 + 末单词首字母大写(≤2 字:QA·Chen → QC;me → M;DevOps·Wang → DW);分隔符按空白与 `·`/`-`/`_` 切词
  - 空/全空白 → `""`
- `memberColor(name: string | null): string`
  - 空 name → `tokens.neutral`
  - 否则 `hash(name) % tokens.memberPalette.length` 取色;hash = 字符码累加 `h = h*31 + ch` 取 32 位(确定性,同名同色)
- 调色板落 **`web/lib/tokens.ts` 的 `memberPalette`**(裸色值仅白名单文件可写,visual-lint 强制);16 色,浅底深字对比度 ≥4.5:1 的一档色,色相尽量分散(红/橙/琥珀/黄绿/绿/青/蓝/靛/紫/品红……每色相 1~2 档)。

### 2.2 组件

新文件 `web/components/MemberAvatar.tsx`:

```tsx
<MemberAvatar name={assignee} disabled={assigneeDisabled} size={24} />
```

- MUI `Avatar`(圆形,字号 = `tokens.font.xs`,白字,`bgcolor = memberColor(name)`);`name` 为空 → 无边框内容,`border: 1px dashed`,bgcolor `transparent`,色 = `tokens.neutral`。
- `Tooltip title` = `负责人: {name}` / `未指派`(+ `(已停用)` 后缀)。
- 纯展示组件,不带点击逻辑(调用方决定是否包 AssignPopover),便于复用与单测。

### 2.3 BoardCard 改造

- `CardContent` 内改两列:`Stack direction="row" spacing={1} alignItems="flex-start"` → 左 `MemberAvatar`,右原 `Stack spacing={0.5}`(现有 chips/标题/日期/需求/标签不变)。
- 左列头像包 `AssignPopover`(render-prop `onClick`),`onClick` 内 `e.stopPropagation()`(卡片 onClick 跳详情)。
- 移除 chips 行里的负责人 chip 分支;`assigneeDisabled` 小 chip 保留。
- 卡 `borderLeft` 颜色:`memberColor(it.assignee)`(原 `it.assigneeColor ?? tokens.neutral`)。**架构偏离标注**:颜色真相源由后端 `member.color` 改为前端 name 派生(理由见 §1 实锤:11/15 为 null + 8 色轮转撞色);后续统一归后端属独立决策。

### 2.4 状态 × 动作真值表

| 状态 | 动作 | 行为 |
| --- | --- | --- |
| 有负责人 | 看卡 | 左上彩色头像(首字母),边框同色 |
| 有负责人 | 点头像 | 开 AssignPopover;不跳详情 |
| 有负责人(已停用) | 看卡 | 头像照显 + chips 行「负责人已停用」红 chip + tooltip 带「已停用」 |
| 无负责人 | 看卡 | 左上虚线空心头像,tooltip「未指派」 |
| 无负责人 | 点头像 | 开 AssignPopover(可「分配给我」/选人) |
| 任意 | 点卡片其他区域 | 跳详情(现行为不变) |
| 任意 | 拖动卡片 | 拖拽 dataTransfer 行为不变(头像不拦截 drag) |
| 同名成员不存在 | — | 不适用(单展示) |
| 空 name(理论) | 看卡 | 中性灰空心头像 |

### 2.5 页面示意(ASCII)

```
改前(负责人 chip 被挤出行外):        改后:
┌─────────────────────────────┐      ┌─────────────────────────────┐
│ YPJ-123  ⚠ 等A  Sprint6   ↗  │      │ Ⓜ  YPJ-123  Sprint6      ↗  │
│ 标题文字…                    │      │    标题文字…                 │
│ 5h · 12/20  skill≥2          │      │    5h · 12/20  skill≥2       │
│ (👤 老二的 chip 换行到这)     │      │                             │
└─────────────────────────────┘      └─────────────────────────────┘
   ↑ 行满换行,视觉上"看不见"            ↑ 头像独立左列,永不被挤
```

## 3. 手工测试用例

落档 `docs/testing/manual-cases/2026-12-17-YPJ-519.md`(dev 3001):

1. 有负责人卡:左上见彩色圆形头像,首字母对;边框与头像同色。
2. 同一人在多张卡:颜色一致;换一个成员:颜色明显不同。
3. 点头像 → 开候选 Popover;选「分配给我」→ 头像变我;全程不跳详情。
4. 未指派卡:虚线空心头像,tooltip「未指派」;点击可指派。
5. 窄窗口/长标题:头像仍在左上不被挤压;chips 行不再有 👤 chip。
6. 停用负责人:头像照显 + 「负责人已停用」红 chip。

## 4. 验收

- [ ] 卡片左上恒定显示负责人头像,不被 chips 行挤压
- [ ] 不同 member 头像颜色不同、首字可辨;点头像可改派
- [ ] 未指派卡显示占位,点击可指派
## As-built(2026-12-17 回填,PR #467 已合并)

- 交付面:`web/lib/memberAvatar.ts`(memberInitials/memberColor 派生,6 单测)+ `web/components/MemberAvatar.tsx`(4 单测)+ `tokens.memberPalette`(16 色,裸色值合规入白名单文件)+ `texts.assign.avatarTitle`/`assigneeDisabledSuffix` + `BoardCard` 两列布局(头像独立左列 = 改派锚点;移除 👤 chip,停用 chip 保留)。
- **架构偏离落地情况**:卡片左边框与头像统一用 name 派生色(不再读 `assigneeColor`);后端 `member.color` 字段保持原样,未动数据。是否回迁后端属另立票(未开)。
- 用户手测 6 项回填「通过」;vitest 1039 / tsc 0 / ratio 14.77 / visual-lint 6 绿。
- 遗留:16 色板为手选,视觉走查若需调只改 `tokens.memberPalette` 一处;>16 成员必然撞色(与后端 8 色同性质),真痛再上后端稳定着色。
