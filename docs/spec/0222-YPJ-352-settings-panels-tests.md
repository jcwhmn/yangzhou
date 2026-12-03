# Spec 0222 — YPJ-352 前端组件单测第二批(6 大设置面板)

> 票:YPJ-352(task,1d,V33,父 YPJ-318 / spec 0205 §测试策略)。承接 0221。
> **零生产代码改动**(§① 非目标);本文件先于任何测试代码提交(spec 门)。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

设置中枢 `ProjectSettingsDialog` 的 6 个节内容面板**全部零单测**。它们平时只被 `ProjectSettingsDialog` 以 `embedded` 态装配,坏了只表现成「改了没保存」「删不掉」「类型 workflow 改了不生效」。四件同壳(embedded/独立 Dialog 两态、`open` 触发加载、错误就地 `Alert/Typography`),适合一批做。

| 组件 | 行 | 职责 | 自测难点 |
|---|---|---|---|
| `web/components/GroupTypesPanel.tsx` | 574 | 分组类型增删;类型 workflow 两态(W-RO 4 槽展示 / W-EDIT 同槽位控件):改函数/目标/label/icon、增删出边、保存/取消 | 每类型一拉 workflow;编辑态互斥;草稿生命周期 |
| `web/components/WorkflowEditor.tsx` | 425 | 状态列增删改(name/icon/type/position/关闭理由开关)+ 迁移表整表替换 | 字段级 autosave(onBlur 对比已存快照);迁移「加/删整表 PUT」 |
| `web/components/ProjectSettingsPanel.tsx` | 387 | release/milestone 开关 + 工作量刻度(默认五档/增删改/校验)+ 立票必填 + 缺省预估 + 组开始偏移 | `loaded` 渲染门;行级校验;保存体拼装(空值 null / 单位回退) |
| `web/components/ProjectMembersPanel.tsx` | 315 | 成员池:添加/移除/授收 lead/内建号/重置密码;忙闲/虚拟/角色/admin/停用标注 | 忙闲由 items+终态状态名推导;4 路并行加载;嵌套两个二级 Dialog |
| `web/components/GithubSettingsPanel.tsx` | 235 | 仓库挂载 + 事件→状态映射 4 槽 | 3 路并行加载;「映射已保存」1500ms 自灭;PUT 只收已映射槽(固定顺序) |
| `web/components/ItemTypePanel.tsx` | 233 | item 类型增/改名/删(两段确认) | 改名内联输入;二次确认状态机 |

### 目标

1. 补 **约 84 例**行为测试(矩阵见 §②),六文件各一测试文件;分 6 个绿点提交(一组件一 commit)。
2. `vitest.config.mts`:`coverage.include` 加六文件(include 规则已覆盖 `components/**/*.test.tsx`,无需改)。
3. `npm test` / `npx tsc --noEmit` / `npm run format:check` / `node scripts/unit-ratio.mjs` 绿;无新增死码。

### 非目标(逐条理由)

- **不动生产代码**(票面「不动生产代码」)。发现的行为怪相只记 §②「断言到的现状」,不修。
- **不测样式/MUI 渲染结果/快照**(票面):不断言 Chip 颜色、行灰显的具体 opacity 值;快照一律不做。
- **不断言弹层/Dialog 关闭动画后的卸载**(jsdom 不触发 CSS 过渡):改用「关闭带来的可观测结果」(onClose 被调、重开时状态复位、节点不存在于 `screen`——只在确定同步卸载处断言)。
- **不重复 e2e `group-types.spec.ts` 的端到端回归**:单测只钉组件级分支;后端契约由集成测试守。
- **不测嵌套二级 Dialog 的完整交互**(`ProjectAccountDialog` / `ResetPasswordDialog` 已有各自入口与 e2e):只测挂载开关 + 提交回调把请求打到正确 URL,内容表单不在本票范围。

## ② 详细设计

### 测试文件与例数

| 文件 | 例数 | 覆盖组件 |
|---|---|---|
| `web/components/GroupTypesPanel.test.tsx` | 20(G) | 类型 CRUD + workflow 两态 |
| `web/components/WorkflowEditor.test.tsx` | 15(W) | 状态列 autosave + 迁移表 |
| `web/components/ProjectSettingsPanel.test.tsx` | 17(P) | 开关/刻度/缺省/保存 |
| `web/components/ProjectMembersPanel.test.tsx` | 13(M) | 池 CRUD + 标注 + 二级 Dialog |
| `web/components/GithubSettingsPanel.test.tsx` | 10(H) | 仓库 + 映射保存 |
| `web/components/ItemTypePanel.test.tsx` | 9(T) | 类型 CRUD + 两段删除 |

### 测试脚手架(沿用 0221)

- `vi.mock("@/lib/api")`(`apiMock.mockReset()` 每例);文案一律引 `t.*`,不硬编码中文字面量(除生产代码里的裸文案:如「移除」「(池为空——全 workspace 成员可被指派)」)。
- `open` 触发加载型组件:统一 `setup({ open: true, embedded: true })`,独立 Dialog 壳只在「壳/嵌入两态」例里测。
- MUI `Select`(非本仓 `Dropdown`)交互:`fireEvent.mouseDown(combobox)` 后点 `role="option"`;若 jsdom 下不稳,该例改用「值已变更」的间接断言并记 §风险(不造假用例凑数)。
- 假定时器只用于 H7(「映射已保存」1500ms 自灭);`act(() => vi.advanceTimersByTime(1500))`,用例结束 `vi.useRealTimers()`。
- 请求计数助手:按 URL 过滤 `apiMock.mock.calls`(如 `callsTo("/api/projects/P1/group-types")`),断言单行可读。

### 勘察发现(断言到的现状,不是缺陷;需人知悉)

1. 六面板全是 `open` 触发加载;`embedded=true` 时只去 Dialog 壳,**仍渲染 `DialogContent/DialogActions`**(设置中枢就靠这一点拼装)。
2. `GroupTypesPanel` 与 `ItemTypePanel` 的删除语义**不同**:前者一键删(仅非内建可见),后者两段确认(首击标红、再击真删,失败复位)。
3. `WorkflowEditor` 的 name/icon/position 是 **onBlur 对比服务器快照**才 PATCH(值没变不发);statusType/requireCloseReason 是即时 PATCH。迁移表是整表 `PUT`(加/删各一次)。
4. `GroupTypesPanel` W-EDIT 的 `label/icon` 缺省从 `WF_FN_DICT` 预填;`PUT` 时**空字符串省略字段**(`...(tr.label ? {label} : {})`)。改函数会重预填 label/icon(可再改)。W-EDIT 同时至多一个类型,切到别类型即静默丢弃草稿。
5. `ProjectSettingsPanel` 在 `loaded=false` 时**不渲染任何控件**(防点击意图被响应落地吞掉),保存按钮 `disabled={!loaded || formInvalid}`;关闭再打开重新走加载,同轮重复触发被 `lastRound` 去重。
6. 刻度行校验 `rowError` 顺序:key 格式 → key 重复 → 名称 1–16 → 数值 (0,999] → 单位枚举;行内 `error` 只看当前字段;另有整表第一条错误文案。已存档档位的 `key` 锁定(默认五档与本次新增行可编)。
7. `ProjectMembersPanel` 的忙闲:项目内**非终态**(`statusType === "FINAL"` 之外的)且已指派 items → 该 displayName 记忙(`🟢`),否则 `⚪`;按 displayName 聚合(workspace 内唯一)。虚拟成员恒 member,无重置密码;disabled 行灰显且隐藏授/收,admin 有 chip 且不给授 lead。授/收角色后 `refreshMe()`(会打 `/api/members/me`)。
8. `GithubSettingsPanel` 保存映射只发**已映射**的 4 槽(按 `branch_created → pr_opened → pr_merged → pr_closed_unmerged` 固定顺序),且以 `PUT` 整表替换;成功后 `setTimeout(() => setSaved(false), 1500)`。
9. `ItemTypePanel` 改名的提交值 `draftName.trim()`;改名失败停留编辑态并保留输入。

### 用例矩阵(动作 → 断言)

**G. GroupTypesPanel**

| # | 动作 | 断言 |
|---|---|---|
| G1 | open → 加载返回含 release + sprint + phase | `GET group-types` 一次;release 行不展示;sprint/phase 行显示 name+typeKey |
| G2 | builtin=true 行 | 有「内建」chip;无删除按钮 |
| G3 | level=1 且 timed=true 行 | 有 `L1` chip 与「时间盒」chip(用 within(row) 区分新增表单的同名 checkbox) |
| G4 | 加载返回 [] | 「暂无类型。」文案;无行 |
| G5 | `GET group-types` reject | 静默空态(不抛、不显示行) |
| G6 | workflow 返回 1 状态 2 出边(label/icon 缺省) | 状态行 `name · 中文类型`;每条出边 4 槽:fn、target、字典 label、字典 icon |
| G7 | workflow 返回 [] | 该类型下「(无状态)」;仍有编辑按钮 |
| G8 | 某类型 workflow reject | 该行「workflow 加载失败」、无编辑按钮;其它类型正常 |
| G9 | 填 typeKey/name → 点新增 | 未填时按钮 disabled;提交 → `POST .../group-types` body `{typeKey,name,timed}`(trim);字段清空、焦点回 typeKey 输入 |
| G10 | 新建失败 | 就地 Alert = 错误 message;输入保留 |
| G11 | 勾「时间盒」后提交 | body 里 `timed: true` |
| G12 | 非内建行点删除 | `DELETE .../group-types/{key}` + 重新加载;失败 → Alert |
| G13 | 点编辑(铅笔) | 同槽位变控件:fn/target Select、label 输入、icon Select、删边按钮、「加出边」;按钮变保存/取消;草稿 label/icon 已按字典预填 |
| G14 | A 类型编辑中→点 B 的编辑 | 只剩 B 的编辑态(A 草稿丢弃,无 PUT) |
| G15 | 编辑中点取消 | 回 W-RO;`PUT workflow` 不调用 |
| G16 | 编辑中清空 label → 保存 | `PUT workflow` body 该出边无 `label` 键(有 icon);成功后退出编辑并重新加载 |
| G17 | 保存失败 | W-EDIT 保持 + Alert = `wfFailed`/错误 message |
| G18 | 点「加出边」 | 该状态多一条 `function=switch`、target=首状态名、label/icon=字典值;保存体包含之 |
| G19 | 删一条出边后保存 | 保存体边数 -1;状态其它边不变 |
| G20 | 改 fn Select → 保存前 | label/icon 被重预填为新 fn 的字典值(可再手改) |

**W. WorkflowEditor**

| # | 动作 | 断言 |
|---|---|---|
| W1 | open(2 状态 + 1 迁移) | 状态行 name/icon/位置/关闭理由开关;迁移行 `from → to [中文 fn]` |
| W2 | 改名后 blur(值变 / 未变) | 变 → `PATCH /api/statuses/{id}` `{name}` 且快照更新;未变 → 无 PATCH |
| W3 | 图标 blur(变 / 未变) | 同上,`{icon}` |
| W4 | 位置 blur(值变 / 未变,含 Number 转换) | 变 → `{position}`;未变 → 无请求 |
| W5 | 类型 Dropdown 选「终态」 | `PATCH {statusType:"FINAL"}`;行显示对应 label |
| W6 | 关闭理由开关切换 | `PATCH {requireCloseReason:true/false}` |
| W7 | 新增列:只填名 / 填名+位置 / 留空 | 留空按钮 disabled;无位置 → body 无 `position`;有位置 → `{name, position}`;成功后清空两输入并 onChanged |
| W8 | 新增列失败 | 错误文案就地;输入保留 |
| W9 | 删除列 | `DELETE /api/statuses/{id}` + 行消失 + onChanged;失败 → 错误文案(含默认兜底) |
| W10 | 迁移表为空 | 「(未配置——任意状态间自由迁移)」 |
| W11 | 点迁移行「移除」 | `PUT .../transitions` `{transitions:[余下]}`;响应回填列表 |
| W12 | 迁移表非空但移除失败 | 错误文案;列表保持原样 |
| W13 | 填 from/to 后「添加迁移」 | from/to 未齐或相等时 disabled;选 fn 后点添加 → `PUT {transitions:[...exist, {from,to,function}]}`;两下拉选项=状态名 |
| W14 | 空状态列表 | 迁移「从/到」下拉无选项、添加不可用 |
| W15 | embedded / 非 embedded | 非 embedded 有标题「工作流编辑」;embedded 无标题 |

**P. ProjectSettingsPanel**

| # | 动作 | 断言 |
|---|---|---|
| P1 | open(首响未落) | 显示「加载中…」;保存 disabled |
| P2 | 首响落地(release=true,milestone=false,默认五档) | 两开关状态对;五行刻度(key/名称/数值/单位);保存 enabled |
| P3 | 加载 reject | Alert=`settings.loadFailed`;控件出现(loaded 置位);保存 enabled(默认刻度合法) |
| P4 | 自定义刻度(非默认,含已存档 key) | 已存档行 key 输入 disabled;名称/数值/单位可改 |
| P5 | 默认刻度(scalesIsDefault=true) | 前五档 key 可编辑 |
| P6 | 把某档 key 改为 `A` | 行内错误 = key 格式文案(整表错误条同文);保存 disabled |
| P7 | key 重复 / 名称空 / 数值 0 / 名称超 16 | 各自对应错误文案;保存 disabled |
| P8 | 点「加一档」→ 清空名称 | 新增行 key 可编辑;名称空→保存 disabled;填名后 enabled |
| P9 | 删档(仅 1 档时) | 删按钮 disabled;2 档以上可删,行数 -1 |
| P10 | 点「恢复默认」 | 回到 DEFAULT_SCALES 五档、key 可编、错误清空 |
| P11 | 切 release/milestone/required 开关 | 组件内部状态改变,保存体对应布尔值 |
| P12 | 缺省预估区:改档位 / 填数值 / 选单位 / 偏移输入 `12a3` | 档位下拉选项=刻度(标签「名称(值单位)」);单位缺省跟档位;偏移只留数字 `123` |
| P13 | 保存(defV 空、defOff 空) | `PATCH .../settings` body:`defaultEstimateValue:null`、`defaultEstimateUnit:null`、`defaultStartOffsetMinutes:null`;成功后 `onChanged` + `onClose` |
| P14 | 保存(defV 有值、defU 未选) | `defaultEstimateUnit` = 所选档位 unit;defOff 数字化 |
| P15 | 保存失败 | Alert=错误 message;不 onChanged/onClose |
| P16 | 关闭再打开 | 重走加载(先「加载中…」);同轮重复 open 不重复请求 |
| P17 | embedded / 非 embedded | 非 embedded 标题「项目设置」;embedded 无标题 |

**M. ProjectMembersPanel**

| # | 动作 | 断言 |
|---|---|---|
| M1 | open(池空,全员未见池) | 4 路 GET 各一次;提示「未配置池…」;池空补充文案;候选 chip `+ 名` |
| M2 | 池内 2 人(items:1 非终态指派 / 1 终态指派) | 🟢 / ⚪ 按 displayName 推导;aria-label「进行中/空闲」 |
| M3 | 虚拟成员 / lead 成员 | 「虚拟」chip + 无重置密码按钮;lead 显示「收回 lead」 |
| M4 | admin 成员 / disabled 成员 | admin chip 且无「授 lead」;disabled 行「已停用」chip、授/收隐藏 |
| M5 | 点候选 chip | `POST .../members {memberId}` + 重新加载 + onChanged;失败 → 错误文案 |
| M6 | 行内「移除」 | `DELETE .../members/{id}` + 重新加载 + onChanged;失败 → 错误文案 |
| M7 | 点「授 lead」/「收回 lead」 | `PUT .../{id}/role {role:"lead"/"member"}` + 重载 + onChanged + `/api/members/me`(refreshMe) |
| M8 | 角色设置失败 | 错误文案 = `setRoleFailed` |
| M9 | 加载 reject | 错误文案「加载失败」 |
| M10 | 候选全在池中 | 「(全员已在池中)」 |
| M11 | 点「项目内建号」 | 挂载 ProjectAccountDialog(标题);填全表单提交 → `POST .../members/account` + 重载 + onChanged;关闭即卸载 |
| M12 | 点「重置密码」 | 挂载 ResetPasswordDialog(标题含 displayName);提交 → `PUT .../{id}/credentials {password}` + 重载 |
| M13 | embedded / 非 embedded | 非 embedded 标题「项目成员池」;embedded 无标题 |

**H. GithubSettingsPanel**

| # | 动作 | 断言 |
|---|---|---|
| H1 | open(1 仓库 + 3 状态 + 4 映射) | 3 路 GET;仓库 chip `🐙 owner/name`;4 行事件文案;对应下拉显示状态名;删除按钮 |
| H2 | 仓库空 | 「未挂载仓库…」文案 |
| H3 | 加载 reject | 错误文案=`gh.loadFailed` |
| H4 | 输入仓库名 → 提交 | 空输入按钮 disabled;提交 → `POST .../repos {repo}`(trim);清空输入并重载 |
| H5 | 挂载失败 | 错误文案「挂载失败」原文 |
| H6 | 点仓库行删除 | `DELETE .../repos/{id}` + 重载;失败 → 「删除失败」 |
| H7 | 改映射槽 → 保存 | `PUT .../workflow-rules` body 只含已映射槽、固定顺序;显示「映射已保存」,1500ms 后消失 |
| H8 | 保存失败 | 错误文案原文;保存指示不出现 |
| H9 | 点「关闭」（t.assignDialog.close） | onClose |
| H10 | embedded / 非 embedded | 非 embedded 标题「GitHub 集成」 |

**T. ItemTypePanel**

| # | 动作 | 断言 |
|---|---|---|
| T1 | open(2 类型) | `GET .../item-types` 一次;行显示 name + key |
| T2 | 加载 reject | 静默空列表 |
| T3 | 填 key/name → 新增 | 未填按钮 disabled;POST body trim;成功后清空、重载、onChanged |
| T4 | 新增失败 | Alert=错误 message;输入保留 |
| T5 | 点「改名」→ 改值 → 保存 | 内联输入预填旧名;`PATCH .../{key} {name}`(trim);退出编辑、重载、onChanged |
| T6 | 改名失败 | Alert;仍在编辑态、输入保留 |
| T7 | 点删除一次 / 再点一次 | 首击不发请求(按钮变红);第二击 `DELETE .../{key}` + 重载 + onChanged |
| T8 | 删除失败 | Alert;确认态复位(按钮不再标红) |
| T9 | embedded / 非 embedded | 非 embedded 标题「Item 类型」 |

### 否决的备选

- **把六个面板合成一个大测试文件**:定位差、单文件巨长 → 否决(一组件一文件,与 0221 同构)。
- **mock MUI 的 Dialog/Select 组件**:会绕开真实交互路径,测不到角色/事件 → 否决;只在 jsdom 确实不稳处改用间接断言并明示。
- **为 `ProjectMembersPanel` 的嵌套 Dialog 写全表单用例**:与本票「6 面板」范围无关,且已有页面级入口 → 否决(只测挂载/提交回调)。
- **断言 Chip 颜色 / 灰显 opacity**:样式断言,票面禁止 → 否决。

### 风险与缺口(交用户知悉)

- MUI `Select`(GroupTypesPanel 编辑态、ProjectSettingsPanel 单位/档位)在 jsdom 的开合依赖 `mouseDown` 派发;若个别例不稳,降级为「值/下拉项已就位」的间接断言并在 As-built 记录,不保留 flake 用例。
- 「映射已保存」`setTimeout` 需假定时器;不影响其它用例(逐例 `useRealTimers`)。
- Dialog 关闭动画后的卸载不断言(见非目标);以 onClose/状态复位代理。
- `api` 模块级 mock 会同时覆盖 `refreshMe()` 的内部调用;断言 `/api/members/me` 时按 URL 过滤,避免与业务请求混淆。

## 手工测试用例(供用户 build/debug 阶段执行)

**免手工用例落档**:本票纯测试代码 + vitest 配置,**零 UI/行为变化**(`development.md` 例外条款)。人工验证 = `cd web && npm test` 全绿 + 在 3001 抽查一处项目设置保存/一处成员池添加。

## 验收标准(票面)

- [ ] 60–100 例全绿(本 spec 约 84);只测行为不测样式;`tsc`/`format:check`/`ratio` 绿
- [ ] 反向探针:抽 3 处断言改错 → 红;还原 → 绿
- [ ] `coverage.include` 与 spec As-built 同步

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **例数**:共 **85 例** / 6 文件——`GroupTypesPanel` **21**(G1–G21,比 spec 多 1 例:面板关闭即弃草稿)· `WorkflowEditor` 15 · `ProjectSettingsPanel` 17 · `ProjectMembersPanel` 13 · `GithubSettingsPanel` 10 · `ItemTypePanel` 9。全仓 **557 → 642 例 / 33 → 39 文件**全绿。
- **配置**:`coverage.include` += 六文件(测试 include 已有 `components/**/*.test.tsx`,无需改)。
- **覆盖率(单文件,行/分支/函数)**:`ItemTypePanel` 100/80.95/100 · `ProjectMembersPanel` 100/90.74/100 · `GithubSettingsPanel` 97.91/73.91/100 · `GroupTypesPanel` 96.03/84.21/95.91 · `WorkflowEditor` 95.91/77.04/97.95 · `ProjectSettingsPanel` 93.18/87.17/82.05。全仓:语句 95.91 · 行 96.40 · 分支 90.20 · 函数 93.91(**分支较纳入前下降**,就是六个大盘子的边角分支;分文件阈值待 YPJ-354)。
- **反向探针**:三处断言改错(ItemType T3 保存体 `goal→goalZ`、Workflow W2 `待办→别的`、GroupTypes G16 图标 `↔→✓`)→ **3 处红**;还原 → 45 passed。
- **验证命令**:`npm test`(642 例绿)· `npx tsc --noEmit`(0 错误)· `npm run format:check`(绿)· `node scripts/unit-ratio.mjs`(**1815/156 = 11.63 ≥ 8.0 PASS**)。
- **需求面变化**:无(纯测试 + vitest 配置)。

### 脚手架结论(可回填 0221 的「未实锤」项)

1. **0221 的 P6「mock 拒绝恒记测试错误」根因实锤**:`vi.fn` 的 `mockReset()`/`mockClear()` 放在 `beforeEach` 时,任何返回 rejected promise 的 mock 调用即使被组件 `.catch` 住,vitest 5.1.2 仍将该 rejection 记在**当前测试**上(错误栈指向 `new Error(...)` 构造点);把重置移到 **`afterEach`** 即不再复现(本票 10 处错误路径全部可测)。据此 0221 P6 的缺口可重开,不需 vitest 配置豁免。
2. **MUI `required` 字段的 label 带 `*`**:`getByLabelText("显示名")` 匹配不到,需用正则 `/显示名/`(ProjectAccountDialog 用例实测)。
3. **MUI `Select`(非本仓 `Dropdown`)在 jsdom 可交互**:`fireEvent.mouseDown(combobox)` → 点 `role="option"` → `onChange` 生效(GroupTypes G20 实测),原计划「降级为间接断言」未启用。

### 断言到的现状(不是缺陷,未修;票面「不动生产代码」)

1. **同壳异语义**:`ItemTypePanel` 删除两段确认(首击标红、失败复位),`GroupTypesPanel` 一键删(无确认);两个「类型管理」面板交互不一致,若统一属产品决策。
2. **`GithubSettingsPanel` 加载失败显示的是原始异常文本**,`t.gh.loadFailed` 只在抛非 `Error` 时兜底(同理 `ProjectMembersPanel` 的「加载失败」)。
3. **`ProjectSettingsPanel` 加载失败后 `loaded` 置 true、保存按钮可用**(默认刻度合法);即用户可在未读到服务端配置时保存默认刻度覆盖远端——按现状由 `PATCH` 全量覆盖,风险由后端兜底,标给用户复核。
4. **虚拟成员在池内永远不出现「授/收 lead」**(`!m.virtual` 前置);与「虚拟成员恒 member」语义一致,但与 disabled 的处理同层,Launcher 侧不可授予。
5. `ProjectMembersPanel` 的「移除」按钮文案是裸字符串(未走文案表),其余面板错误兜底也有裸字符串(`"加载失败"`/`"挂载失败"`)。

### 未覆盖的缺口(句柄级说明,未造假用例凑数)

- `GroupTypesPanel` 的 icon `Select` 换图标、target `Select` 换目标(与 G20 同构,同一 `setEdge`,未单列);MUI 弹层关闭动画后的卸载未断言(见非目标)。
- `ProjectSettingsPanel` 的单位/档位 `Select` 只断言显示回退与保存回退,未逐项点选(选择路径与 MUI `Select` 已在 G20 验证同一机制)。
- `ProjectMembersPanel` 的「项目内建号」表单校验(密码 ≥8 禁用提交)归 `ProjectAccountDialog` 自己的入口,本票只钉挂载/提交/卸载链路。

