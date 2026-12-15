# 0298 — YPJ-412:Calendar 切片 3——顶栏筛选 + 状态三色 + 未排期抽屉

**状态:** 实现中(本仓 spec 与代码同票)
**日期:** 2026-12-15
**来源:** YPJ-262 项目日历视图 / Calendar SRS v1(`docs/requirement/Calendar SRS.md` §4.1 §4.4 §5.5 §5.8 §3.9)
**性质:** 纯前端;**零后端改动、零 schema、零 API 契约变更**(SRS §10:S3 全走既有端点)

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | `/p/{key}/calendar` 顶栏扩展(范围/负责人/状态多选 + 已启用 chips + Clear All + 抽屉显隐开关)。无新路由、无新入口 |
| 数据面 | **零写入**。只读三个既有端点:`GET /gantt`(board 与 scope=group 两种参数)、`GET /projects/{key}`(statuses)、`GET /groups?type=sprint`(选项列表)。筛选持久化 = localStorage `yz.calendar.filter.${key}`(看板 spec 0168 同款模式) |
| 视图 | 仅日历页:条着色三色、条尾负责人首字母、右侧未排期抽屉、顶栏筛选件。看板/甘特/详情等视图零变化 |
| 可观测面 | 无新事件/通知/日志(纯只读前端页,不产生数据) |
| 反向操作 | Clear All 一键回缺省;筛选删除即失效;抽屉开关可逆;无任何不可逆状态 |

---

## 1. 需求(范围/非目标)

**范围(SRS 钦定):**

1. 顶栏筛选三件(SRS §5.8):范围(看板 + Sprint 多选,OR 并集,缺省看板)、负责人多选(OR,缺省全部)、状态多选(按项目 workflow 状态,OR,缺省全部);跨类 AND。
2. 筛选条件切换月/翻页时保留;显示已启用条件;Clear All。
3. 条色 = 状态类别三色 START/ACTIVE/FINAL(SRS §5.5;色值真相源 = `gantt/statusTint.ts`,spec 0165);条上已有 number+title 文字满足「颜色非唯一标识」;条尾附负责人首字母(无负责人不显)。
4. 右侧「未排期(N)」抽屉,顶栏显隐开关;内容 = SRS §3.9 口径(与甘特未排期组同口径,验收要求计数一致);按 number 排序;本期只读(拖入归 415)。
5. 今日高亮/残日置灰顺带复核:现状 `action.hover` + 日期加粗 = 已拍板「最淡可辨」方案 A,保持不动。

**非目标:** 周视图(411);overdue/milestone/release/sprint 带(413);点条/点格(414);拖拽/平移(415);筛选 URL 化(SRS §4.5 标注归 414,本票用 localStorage,414 迁移时替换);后端任何改动。

---

## 2. 详细设计(代码级)

### 2.1 数据层(`hooks/useCalendarData.ts` 扩展)

```text
useCalendarData(key, scopeSel: { board: boolean; sprintIds: string[] })
  并行拉:
    GET /api/projects/{key}/gantt                       (scopeSel.board 时发)
    GET /api/projects/{key}/gantt?scope=group&scopeIds=… (sprintIds 非空时发,逗号拼接)
    GET /api/projects/{key}     → statuses{name,statusType,position} + assignees 选项
    GET /api/projects/{key}/groups?type=sprint → {groupId,name}[] 选项
  两类 gantt rows 前端按 itemId 去重并集 → 叶过滤(410 逻辑不变)→ CalendarRow
  → { rows, statuses, sprintOpts, assigneeOpts, loading, error, reload }
```

- CalendarRow 映射扩展:`+statusName/statusType/assigneeName/anchorDate/actualStart/actualEnd`(三色、首字母、未排期判定所需);`itemId/number/title/startDate/dueDate` 不变。
- 范围参数变化才重拉 gantt;project/groups 与 gantt 同批并行,序号守卫沿用 410 的 `seqRef`。
- 响应取舍:请求失败(任一)→ 整页 error 态,不显「无任务」(410 硬要求延续)。

**⚠ 语义断言(请用户复核):** SRS §5.8「范围(看板 + Sprint 多选)OR 并集;缺省看板」取**字面直译**:「看板」与各 Sprint 是并列多选项,选中集求并集,∅ = 看板。即 `{s1}` 时**不含**看板其他票(见 §3 真值表 #3)。若用户意图是「勾 sprint 只是把 backlog 票并进看板」,需改真值表 #3 行。

### 2.2 纯函数(新建 `utils/filters.ts`,覆盖门禁 glob)

```text
applyCalendarFilters(rows, f: { assignees: string[]; statuses: string[] })
  // 负责人/状态各自空集=全部(与看板 filter.ts applyFilter 同语义);跨类 AND
unscheduledOf(rows, groupStartOf)   // SRS §3.9 五条件,逐字复刻甘特 useEnvelope 判定
initialOf(name)                     // 负责人首字符(trim 后第一个字符)
```

- `unscheduledOf` 判定(与甘特 `useEnvelope.ts` 未排期 filter 逐条对齐):`!startDate && !dueDate && 无子 && !anchorDate && !actualStart && !actualEnd && !groupStartOf(父链借锚)`——`groupStartOf` 实现同 `useGanttData.ts`(父链上溯最近祖先 startDate)。抽屉计数因此与甘特未排期组一致(验收)。
- 抽屉排序:`number` 字典序升序(SRS §4.4)。

### 2.3 组件

- `components/FilterBar.tsx`:三个 MUI `Select multiple`(Checkbox MenuItem;含「看板」选项)+ 已启用条件 chips + Clear All。筛选值存 `yz.calendar.filter.{key}` localStorage(挂载回读,看板 page.tsx spec 0168 同款;∅ 时移除 key)。
- `components/UnscheduledDrawer.tsx`:右侧 MUI `Drawer`(anchor=right,临时)「未排期(N)」;列表行 = number + title + 首字母;点击外部/关闭钮收起。开关状态组件内 state,默认收起(不持久化,无人要求记忆)。
- `MonthGrid.tsx`:条 `bgcolor` 换 `statusTint(statusType, tier, activeCount)`(statusType null/未知 → 现状中性 `action.selected`);条尾 `<Avatar size=20>` 首字母(assigneeName 有才显)。tiers 由页面试算 `activeTierMap` 后传入。
- 顶栏布局不变,筛选件接在今天/选月控件右侧;窄屏 `flexWrap`。

### 2.4 文案(`web/lib/texts.ts` calendar 块追加)

`scope/assignee/status/clearAll/unscheduled/drawerClose/unassigned` 等中文文案外置。

---

## 3. 分支真值表

**范围选集 → 请求 → 网格内容(§2.1 断言):**

| # | 范围选集 | gantt 请求 | 网格/抽屉数据源 |
|---|---|---|---|
| R1 | ∅(缺省) | board 一次 | 看板范围 |
| R2 | {board} | board 一次 | 同 R1 |
| R3 | {s1} | group&scopeIds=s1 一次 | 仅 s1 成员(**不含看板其余票**) |
| R4 | {board, s1} | board + group 两次 | 前端按 itemId 去重并集 |
| R5 | {s1, s2} | group&scopeIds=s1,s2 一次 | 后端天然多组并集(`groupMemberItemObjectIds` for 累积) |

**未排期入抽屉(SRS §3.9;= 甘特 useEnvelope 同款):**

| # | 条件组合 | 入抽屉 |
|---|---|---|
| U1 | 无 start + 无 due + 叶 + 无依赖锚 + 无 actual 双值 + 父链无借锚 | ✓ |
| U2 | 有 start 或 due | ✗(进网格/被 410 真值表处理) |
| U3 | 有 anchorDate(依赖锚) | ✗ |
| U4 | 有 actualStart 或 actualEnd | ✗ |
| U5 | 父链任一祖先有 startDate(借锚) | ✗ |
| U6 | 有子条目(父 item) | ✗(§3.6 恒不入) |
| U7 | due-only(有 due 无 start) | ✗(D1 拍板:入抽屉尾部异常样式归 413/后续,本票按 U2 不入——**待复核**) |

> **U7 说明:** D1 已拍板「due-only 入未排期抽屉尾部(标『缺开始日期』)」,但 SRS §4.4 抽屉内容仍引用 §3.9(无 start **且**无 due)。本票先按 §3.9 字面实现(due-only 不入),D1 尾部异常样式随 413 标记层一并落;若用户要求本票即落 D1,加一行映射即可。

**条色(SRS §5.5;色值真相源 = statusTint.ts):**

| # | statusType | 条色 |
|---|---|---|
| C1 | START | `TINT.START` 灰蓝 |
| C2 | ACTIVE(按 position 分档) | `TINT.ACTIVE[tier]` 琥珀 |
| C3 | FINAL | `TINT.FINAL` 淡绿 |
| C4 | null/未知 | `action.selected`(410 中性色,不猜) |

---

## 4. 用例矩阵(动作 → 断言)

**`utils/filters.test.ts`(门禁 glob,行 ≥95 / 分支 ≥90)**

| # | 动作 | 断言 |
|---|---|---|
| F1 | applyCalendarFilters 给负责人 OR | 两名任一命中皆留 |
| F2 | 负责人 ∅ | 全过(=全部) |
| F3 | 状态 OR + 负责人非空 | 跨类 AND,双条件都满足才留 |
| F4 | unscheduledOf 五条件逐项 | U1 入;U2–U6 各自排除 |
| F5 | groupStartOf:祖先有 startDate | 排除(借锚) |
| F6 | unscheduledOf 排序 | number 字典序 |
| F7 | initialOf("老大")/空串 | "老"/""(空安全) |

**`hooks/useCalendarData.test.ts`**

| # | 动作 | 断言 |
|---|---|---|
| H1 | scopeSel={board:true,sprintIds:[]} | 仅 1 次 gantt 请求(board) |
| H2 | scopeSel={board:true,sprintIds:[a]} | 2 次请求;rows = 去重并集 |
| H3 | scopeSel={board:false,sprintIds:[a,b]} | 1 次 group 请求,scopeIds="a,b" |
| H4 | 任一请求失败 | error 态,rows=null |
| H5 | statuses/选项并行返回 | statuses、sprintOpts、assigneeOpts 齐备 |

**`components/MonthGrid.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| C1 | 条 statusType=FINAL | 条色 = `#E7F5EC`(inline style) |
| C2 | 条 ACTIVE tier=1/3 | 对应 `TINT.ACTIVE[1]` |
| C3 | 条带 assigneeName | 条尾首字母渲染 |
| C4 | 条无 assigneeName | 无 Avatar |

**`components/FilterBar.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| B1 | 勾 sprint1+负责人甲 | changeFilter 收到两组值 |
| B2 | Clear All | 两组值清空 + localStorage key 移除 |
| B3 | 挂载回读 | localStorage 旧值恢复 |

**`components/UnscheduledDrawer.test.tsx`**

| # | 动作 | 断言 |
|---|---|---|
| D1 | open=true | 抽屉标题含 N;列表按 number 序 |
| D2 | 关闭钮 | onClose 触发 |

---

## 5. 页面示意图(顶栏 + 抽屉,贴合实况)

```text
┌──────────────────────────────────────────────────────────────────────┐
│ 2026 年 12 月  [上一月][下一月][今天][2026-12 ▾] │范围[看板+S1+S2▾]│负责人[甲,乙▾]│状态[▾]│
│                                [chip: 范围:看板+S1] [chip: 负责人:甲] [Clear All] │ [未排期(3)≡]│
├───────────────────────────────────────────────┬──────────────────────┤
│ 周一  周二  周三  周四  周五  周六  周日       │ 未排期 (3)      [×] │
│  1    2    [YPJ-410 标题…  ⓐ]   …             │ ────────────────────│
│  …   今日格 action.hover+加粗                 │ YPJ-509 标题…    ⓛ │
│      条色:START 灰蓝/ACTIVE 琥珀/FINAL 淡绿   │ YPJ-485 标题…       │
│                                               │ YPJ-415 标题…    ⓛ │
└───────────────────────────────────────────────┴──────────────────────┘
```

---

## 6. 手工测试用例(dev 3001;落档 `docs/testing/manual-cases/2026-12-15-YPJ-412.md`)

| # | 步骤 | 期望 |
|---|---|---|
| M1 | 打开日历勾 sprint V37 | 仅 V37 成员条目;再勾「看板」→ 看板∪V37 |
| M2 | 范围勾 V37 后翻下月再翻回 | 筛选保留 |
| M3 | 负责人选「老大」+ 状态选一个 FINAL | 只剩交集条目;chips 显示两组已启用条件 |
| M4 | Clear All | 回看板缺省;chips 消失 |
| M5 | 对照甘特未排期组计数 | 日历抽屉 N 与甘特一致,均按 number 排序 |
| M6 | 找 START/ACTIVE/FINAL 条各一 | 条色分别灰蓝/琥珀/淡绿,与甘特行底色同族;条上有文字非纯色块 |
| M7 | 刷新页面 | 筛选条件恢复(localStorage) |

---

## 7. 已知限制 / 待复核

1. **范围语义断言**(§2.1 ⚠):`{s1}` 不含看板其余票——字面直译,请用户复核;若为「并进看板」语义,只改 §3 真值表 R3 行与请求逻辑一处。
2. **due-only 不入抽屉**(§3 U7):D1 已拍板入抽屉尾部,本票按 §3.9 字面先不落,归 413 一并落;已标注。
3. 筛选 localStorage 持久化,URL 化归 414(SRS §4.5 标注);414 迁移时替换 key 读写,筛选结构不变。
4. 抽屉 N 统计的是**筛选前**全量未排期数(开关旁数字不随筛选缩放,与甘特折叠组计数对齐口径)——若用户预期「随筛选缩放」,一行改过。
5. 抽屉拖入(415)本票只读,列表行无拖拽把手。
