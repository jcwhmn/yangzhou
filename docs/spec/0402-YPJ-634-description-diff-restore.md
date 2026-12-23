# spec 0402 — YPJ-634 描述历史 diff + 恢复此版本(读 item_activity)

> 状态:待用户过目(过目后才编码)
> 票:YPJ-634(E4,阶段 4,父 YPJ-629 · sprint V41 Markdown 内容能力)

## 0. 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | 仅 item 详情页「活动日志」Tab(`ActivityTab.tsx`);CLI/api.http 不新增端点 |
| 数据面 | **零 schema 变更**——只读 `item_activity` 现有 `old_value`/`new_value`(V9);恢复写复用既有 `PATCH /items/{itemId}` description 路径 |
| 视图 | 详情页活动流:description_changed 不再内联全文,折叠为「描述已修改(±N 行)」可展开 diff;其余视图零变化 |
| 可观测面 | 不新增 log kind——恢复 = 正常 PATCH,后端既有 `logActivity("description_changed", old, new)` 自然落一条;`docs/architecture/events-item-activity.md` 无需改 |
| 反向操作 | 「恢复此版本」本身即反向操作;恢复后活动流多一条新记录,再点更早条目可再次恢复(链式可逆,靠活动流全量留痕) |

## 1. 需求

### 范围

- 活动流 `description_changed` 条目:折叠显示「描述已修改(±N 行)」,点开展开行级 diff(新增绿/删除红)
- diff Markdown 感知:标题/列表/表格行按行类型优先对齐(同类行在 LCS 中优先配对,避免表格错位)
- 每条 `description_changed` 提供「恢复此版本」= 用该条 `old_value` 走**正常 PATCH** `/items/{itemId}` `{description}`,后端记一条新 `description_changed`(零新端点)
- 只对 `description_changed` 生效,其他 kind 渲染不变

### 非目标

- 不建快照表(票面定论:评估实测 542 行 / 0.55MB,不值得)
- 不做任意两版本互 diff、不做 diff 内语法高亮、不做 Markdown 渲染态 diff(纯行级源文本)
- 后端零改动(API 已回传 `oldValue/newValue`,ActivityDto 现状够用)

## 2. 详细设计(代码级)

### 2.1 新文件 `web/lib/diffLines.ts`(纯函数,~50 行)

```ts
export type DiffLine = { type: "same" | "add" | "del"; text: string };
export function markdownKind(line: string): string   // h / list / table / quote / fence / other
export function lineDiff(oldText: string, newText: string): DiffLine[]  // ±N 行统计另出
```

- 算法:单次 LCS 动态规划;配对得分 = 全等 2 / 同 markdownKind 1 / 不同 0(同 kind 优先对齐 → 表格行不错位、标题对标题)
- 得分 2/1 都产出 `same` 行;只有全等(2)参与折算「未变」,kind 相似但内容不同的照常标 del/add
- 空串/null 文本与「新增段落」:按行数组比较,一端为空 → 全 add 或全 del
- 行数统计:`added = add 行数`,`removed = del 行数`,ActivityTab 折叠标题用

否决备选:引第三方 `diff`/`jsdiff`——几行 LCS 自己写,不加依赖(宪法:不为几行加 dep)。

### 2.2 改 `ActivityTab.tsx`

- `description_changed` 分支:不再打印 `oldValue → newValue` 内联全文,改渲染 `<DescriptionDiff entry={a} onRestore={...}/>` 新组件
- 其余 kind 保持现状(内联 `old → new` 不动)

### 2.3 新组件 `web/app/p/[key]/i/[itemId]/components/activity/DescriptionDiff.tsx`

- 折叠条:`描述已修改(+3 −5 行)`;点击展开/收起 diff 区
- diff 区:等宽字体(`fontFamily: "mono"` 主题已有),`add` 行绿底/`del` 行红底(MUI `sx`,沿用现有 theme 色)
- 「恢复此版本」按钮:confirm(`恢复到此版本?当前未保存的描述编辑将被覆盖`)→ 调 `onRestore(entry.oldValue)`,请求期间 disabled
- 操作流程(状态 × 动作 → 行为)真值表:

| 状态 | 动作 | 行为 |
|---|---|---|
| 折叠 | 点折叠条 | 展开 diff;折叠条文字不变 |
| 展开 | 再点折叠条 | 收起 |
| 展开(oldValue 为 null/空) | 看按钮 | 仍可恢复(恢复 = 清空描述,PATCH null);diff 区显示「(此版本之前为空)」 |
| 任意 | 点「恢复此版本」 | confirm → PATCH → 成功后父级 reload 活动流+item;失败原地红字提示,不回滚本地值 |
| 恢复请求 in-flight | 再点恢复/点保存 | 按钮 disabled;主列保存按钮由现有 `saving` 态互斥 |

- ASCII 示意(展开态,贴合实况):

```
┌ 活动日志 ────────────────────────────────┐
│ 12-24 09:11 · 老二 · 描述已修改(+3 −5 行) ▸   ← 折叠条,点 ▸ 展开
│ ┌────────────────────────────────────┐  │
│ │- 旧段落文本……                      │  │  ← 红
│ │+ 新段落文本……                      │  │  ← 绿
│ │  未变行原样灰显                     │  │
│ └────────────────────────────────────┘  │
│ [恢复此版本]                             │
└─────────────────────────────────────────┘
```

### 2.4 改 `page.tsx`(一处)

- 给 `<ActivityTab>` 传 `onRestore`:复用页内既有 `patch()` 助手发单字段 PATCH `{description: md || null}`,成功后 `await load()`(活动流与描述同源回填,恢复结果与目标版本一致性由 load 断言)
- 不动 `saveBasics`/草稿链路;恢复时若编辑器有未保存改动,以恢复值为准(Linear 式覆盖,confirm 已提示)

### 2.5 测试

- `web/lib/diffLines.test.ts`:全等/纯增/纯删/混合/表格行同 kind 对齐/空串六例
- `DescriptionDiff.test.tsx`:折叠渲染无全文泄漏(旧 regression:内联 5.6k)、展开出 ±N 行、恢复 confirm 后回调带 oldValue、恢复失败红字
- `ActivityTab.test.tsx` 增补:非 description_changed kind 仍内联(守卫)
- e2e `description-history.spec.ts`:改描述两次 → 活动流出现折叠条 → 展开 → 恢复 → 活动流 +1 条且描述文本回退

## 3. 手工测试用例(dev 3001)

1. 改描述(含表格)两次 → 活动流无全文刷屏,折叠条行数正确
2. 展开含表格的 diff → 表格行按行对齐,新增/删除行颜色正确
3. 点「恢复此版本」→ confirm 后描述回到目标版本,活动流多一条 description_changed,内容与目标版本一致
4. 恢复到「空版本」→ 描述清空
5. 其他 kind(status_changed 等)仍内联显示,无 diff 条、无恢复按钮

## 4. 开放决策清单

| 决策 | 我的取 | 请拍板 |
|---|---|---|
| 「恢复此版本」恢复到 old_value 还是 new_value | **old_value**(票面原文「用 old_value 走正常 PATCH」,即恢复到该次修改之前) | ☐ |
| 恢复是否允许覆盖未保存编辑 | confirm 一次即覆盖(不弹 diff 对比) | ☐ |

无架构偏离:零后端、零 schema、零新依赖。
