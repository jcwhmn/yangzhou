# spec 0419 — YPJ-228 甘特保存视图(服务端 ProjectView 复用)

## 1. 目的与范围

甘特视图状态(范围/缩放/视点)目前只有本地自动记忆(YJP-267,`yz-gantt-view:<key>`),无具名保存。本票补**具名保存视图**:可命名、复用、跨设备。

**做**:甘特页工具栏增视图下拉 + 保存/另存/删除,复用现有 ProjectView CRUD(`/api/projects/{key}/views`,GET/POST/PATCH/DELETE 全齐,**零后端改动、零 schema 改动**);载荷存 `filters = { kind:"gantt", scope, scopeIds, zoom, center }`(0141 §约定 kind=gantt)。
**不做**:分享/账号组共享视图;列宽/ppd/滚动位入视图(视口细节仍走 267 本地记忆);表格视图行为改动(D2 除外,一行过滤)。

## 2. 术语与先例

- **视图 = ProjectView 行**:用户×项目私有(`creatorObjectId`),同名 409。
- **先例 = 表格 YPJ-127**:`table/page.tsx` + `TableToolbar.tsx`(下拉 + 保存 + 另存 + 删除 + dirty 直存)。甘特完全同构,工具栏件复用 `TableToolbar` 的选择器/按钮形态(甘特工具栏已有 Select 群,新下拉并列)。
- **状态源**:267 后甘特状态在 `yz-gantt-view:<key>`(localStorage),字段名与视图载荷刻意对齐(0414 §7)。「保存视图」= 把当前 `scope/scopeIds/zoom(ppd)/center` 摘出写服务端;「应用视图」= 写回 state + 本地键(此后仍按 267 自动记忆,不持续绑定)。

## 3. 数据语义

视图 `filters`(JSON 串,服务端存 TEXT):

```json
{ "kind": "gantt", "scope": "all", "scopeIds": ["…"], "zoom": 24, "center": "2026-12-24" }
```

| 字段 | 语义 | 缺省行为 |
|---|---|---|
| kind | 恒 `"gantt"` | 甘特下拉只列 `kind==="gantt"` 的视图 |
| scope | 五选之一(board/group/milestone/release/all) | 应用时同 pickScope 语义 |
| scopeIds | 二级对象 id 数组(分组/里程碑/发布多选) | 空 = 不限 |
| zoom | ppd 数值(null = 自适应 fit) | null → 恢复 fit |
| center | 视点日 `yyyy-MM-dd` | 空 → 不跳视点 |

`filters.columns` 等其余字段甘特不用,保持 null。

## 4. 分支真值表

| 场景 | 行为 |
|---|---|
| 下拉 | 只列本项目自己的 `kind==="gantt"` 视图;首项「默认视图」= 未选(现行为) |
| 保存(无选中视图) | 弹命名框 → POST → 选中新建视图 |
| 保存(已选中视图) | 直存 PATCH(同表格「工具栏直存」语义);无 dirty 机制,每次点保存即写 |
| 另存 | 弹命名框 → POST 建副本 → 切换选中到副本 |
| 同名 | POST 撞名 409 → toast/错误文案「同名视图已存在」,不落库 |
| 应用视图 | scope/scopeIds/zoom/center 写回 state(复用现有 state 入口)+ `patchViewState` 落本地键;视图名保持选中 |
| 切范围/缩放后 | 已选视图**不**自动标脏(第一版不做 dirty 追踪,保存按钮即显式直存;见 D1) |
| 删除视图 | DELETE → 回「默认视图」;下拉消失 |
| 视图 scope=all 且 scopeIds 非空 | 语义同 pickScope(切范围清空二级),应用时按载荷原样恢复(即便 scopeIds 对 scope 冗余,不清洗) |
| 视图载荷缺字段/坏 JSON | 逐字段 `??` 回退当前值;JSON.parse 失败 → 忽略该视图的坏字段,toast 提示 |
| 隐私模式/本地键不可用 | 只影响 267 本地记忆;保存/应用服务端路径不受影响 |

## 5. 实现落点(全在 `web/app/p/[key]/gantt/`)

1. `page.tsx`:视图下拉 + 保存/另存/删除按钮(工具栏 Scope Select 旁);`views` state + 拉 `GET /views` 过滤 kind;`applyView(v)`(setScope/setScopeIds/setZoom/setCenter + patchViewState);`saveView` 与 267 的 interaction hook `saveView` 同名冲突 → 页面层命名 `saveNamedView`。
2. 命名弹窗:复用表格的命名弹窗形态(纯 Dialog + TextField),文案外置同 `t.view.*` 风格(中文优先)。
3. **后端零改动**;`backend/script/api.http` 补 gantt 视图三连(POST kind=gantt → PATCH → GET 断言),覆盖新载荷形状。

## 6. 测试矩阵

| # | 层 | 动作 → 断言 |
|---|---|---|
| U1 | 组件单测 | 工具栏渲染下拉(默认视图 + gantt 视图列表);保存/另存/删除按钮条件出现 |
| U2 | 组件单测 | 应用视图 → 回调载荷含 scope/scopeIds/zoom/center |
| E1 | e2e | 造 2 票(milestone 挂 z)→ 甘特存「视图甲」(scope=milestone,z=16)→ 切全部乱看 → 应用「视图甲」→ 范围/缩放恢复;reload 后应用仍恢复 |
| E2 | e2e | 另存同名 409 文案;删除后下拉回默认视图 |
| A1 | api.http | POST kind=gantt → GET 列表含且 kind 过滤语义正确 → PATCH zoom → DELETE |
| M1 | manual | 隐私模式保存/应用不报错;表格下拉不出现 gantt 视图(D2 验证) |

## 7. 开放决策(动工前请拍板/复核)

- **D1 不做 dirty 自动标脏**:表格有 dirty 直存;甘特第一版「保存=显式直存、切状态不标脏」,工具栏更轻。若要脏标记(选中视图名旁加 `·`),说一声,加一版。
- **D2 表格下拉要不要隐藏 gantt 视图**:表格现状不过滤 kind(历史视图无 kind),gantt 视图会出现在表格下拉。建议本票顺手在表格 `listViews` 处加一行 `kind!=="gantt"` 过滤(表格视图不受影响,历史视图无 kind 照旧显示)。**这动到表格行为**,虽一行仍需你点头。
- **D3 视图载荷是否含 `chain`(看板串联开关)**:0141 未含(早于 324)。建议**不含**(串联是绘制偏好,267 本地记忆已够);若你希望视图连开关一起恢复,加上只是载荷多一字段。
- **D4 应用视图是否同时跳视点日 `center`**:建议**跳**(存了就恢复,与 0141 §86「范围/缩放恢复」一致)。

## 8. 验收标准

- [ ] 甘特可保存/另存/应用/删除具名视图,下拉只列 kind=gantt
- [ ] 应用恢复 scope/scopeIds/zoom/center;刷新后再应用仍恢复(E1)
- [ ] 同名 409 文案;删除回默认视图
- [ ] api.http 三连绿;U1/U2 + E1/E2 绿;tsc / format / npm test / ratio 绿
- [ ] 表格既有行为不回退(D2 若做,表格测试全绿)
