# Spec 0291 — YPJ-473 认领原子性:指派冲突 409 + lead 改派闸

> 票:YPJ-473(V39 插队缓冲区,预估 3h)。需求来源:2026-12-13 双人协作分析 §5-1(排序分析)。
> 设计讨论定稿:2026-12-13,用户逐项拍板(见 §7 已拍板决策)。
> 范围口径:票面原文「两人」实为**多人**场景,不限于两人;本 spec 全文按多人表述。

## 1. 目的与范围

### 1.1 问题

现状 `PUT /api/items/{itemId}/assignee` 是纯字段编辑语义(`ItemService.assign`,ItemService.kt:1015):项目内任何成员可指派任何人,last-write-wins,无冲突检查。多人协作场景下:

- 看板上看起来未分配的票,认领时 backend 发现已被他人认领 → 用户毫无感知地覆盖别人的认领(静默重复劳动)
- 已分配的票可被任何人静默改派,原 assignee 不被告知
- 活动留痕无法区分「主动认领」与「被指派」

### 1.2 目标

1. 指派增加原子性守卫:目标票已有 assignee(且非本人)时,认领/指派 → 409「已被 X 认领」
2. UI 把「分配给我」从候选列表中独立出来(置顶 + 区隔线)
3. 指派他人收紧为 lead/admin 权限
4. 改派必通知原 assignee
5. 状态变更与分配联动:空票移入非始非终态 → 隐式认领

### 1.3 非目标(明确不做)

- **并发竞态保护**:两个请求同时通过校验的竞态不管(用户拍板:将来再考虑)。代码留 shortcut 注释标升级时机
- 在岗启发式闸(如「近期有 activity 拒绝改派」):activity 频繁 ≠ 在干活,误伤率高于收益,不建
- 终态票的认领/改派:终态不可作业是既有通用约束,不在本票新增逻辑

## 2. 术语

| 术语 | 定义 |
|---|---|
| 认领(claim) | 把票 assign 给**操作人自己**。UI 独立入口「分配给我」;与 assign 共用端点,语义按 target 分叉 |
| 分配(assign to others) | 把票 assign 给操作人以外的成员。lead/admin 专属 |
| 改派 | 把已有 assignee 的票换人(含换给自己)。同走 assign 路径 |
| 失效 assignee | `assignee disabled` ∨ `assignee 已非本项目成员`。两者皆机器可查,现成字段/查询 |
| 隐式认领 | 空票被移入非始非终态时,自动 assignee=操作人 |
| 始态 / 终态 | `StatusType` 既有分类(INITIAL / FINAL);非始非终 = 其余状态 |

## 3. 数据语义

无 schema 变更(无迁移)。涉及既有字段/机制:

- `item.assignee_object_id`:认领/改派的落点
- `Role`(ADMIN/LEAD/MEMBER,Entities.kt:101,YPJ-314):权限闸取值唯一点,主代码一律 `Role.X.value`
- `closeReason` / `closeNote`(spec 0167/YPJ-274):终态移入自动落理由,本票零改动直接复用
- activity `assigned`/`unassigned`:既有动词;本票新增 `claimed` 与 `reassigned`
- 通知:复用 `NotificationService.notifyAssigned`;新增改派通知(原 assignee)

## 4. 分支真值表

### 4.1 认领/指派守卫(`PUT /assignee`,backend 统一判断)

| # | assignee 现值 | target | 操作者角色 | 结果 |
|---|---|---|---|---|
| 1 | null | actor(自己) | 任何成员 | 200;activity `claimed`;通知 actor |
| 2 | actor 本人 | actor | 任何成员 | **200 幂等放行**,不写重复 activity、不重复通知 |
| 3 | 他人(在岗) | actor | 任何成员 | **409** `ITEM_ALREADY_ASSIGNED`(message 带现 assignee 名);前端弹层 |
| 4 | 他人(失效:disabled ∨ 非项目成员) | actor | 任何成员 | **200 放行接管**(失效者不可作业);activity `claimed`;通知 actor |
| 5 | null | 他人 | lead/admin | 200;activity `assigned`;通知 actor + 新 assignee |
| 6 | null | 他人 | 普通成员 | **403**(lead/admin 专属) |
| 7 | 任何人 | 他人 | lead/admin | 200 改派;activity `reassigned`;通知新 assignee + **原 assignee**(在岗时) |
| 8 | 任何人 | 他人 | 普通成员 | **403** |
| 9 | 任何人 | null(取消) | assignee 本人 或 lead/admin | 200;activity `unassigned`;通知原 assignee(在岗时) |
| 10 | 任何人 | null(取消) | 其他普通成员 | **403** |
| 11 | 任何人 | 任意 | 非项目成员 | 403(`projectGuard` 照旧) |
| 12 | 终态票 | 任意 | 任意 | 既有终态约束拒绝(不在本票新增) |

> 行 3 与行 4 是同一操作的分叉:失效判断通过则放行,不弹 409。

### 4.2 状态变更 × 分配联动(`PATCH /items/{id}` 状态移入路径)

| # | 场景 | 结果 |
|---|---|---|
| 1 | 空票 → 终态(Done) | 直接放行;closeReason 机制自动落理由(缺省 done,可附 closeNote);零新代码 |
| 2 | 空票 → 非始非终 | **隐式认领**:assignee=操作人 + 状态照变;activity `claimed`;通知操作人 |
| 3 | 空票 → 始态(To Do)/回退 | 状态照变,不认领,assignee 不动 |
| 4 | 有人票改状态(任意方向) | 状态照变,assignee **永不被状态变更改写** |
| 5 | 隐式认领撞人? | **不存在此分支**——隐式认领仅空票触发;有人票走行 4 |

### 4.3 409 后的前端交互

| # | 场景 | 前端行为 |
|---|---|---|
| 1 | 认领撞人(行 3) | 就地弹层:「已被 {X} 认领」+ 按钮「仍要改派」(仅 lead/admin 亮,普通成员只见提示)+「刷新」;改派确认后走 assign 他人路径 |
| 2 | 指派 403 | 区隔线下方区域对普通成员**置灰 + 文案「仅 lead 可指派他人」**(入口可见但不亮,降低误解) |
| 3 | 看板旧数据点击 | 任何 409/403 后局部 refetch 该卡,不复用旧 assignee 显示 |

## 5. UI 变更(AssignPopover 重构)

1. Popover 顶部:**「分配给我」**独立按钮(认领入口,语义=行 1/2/3/4)
2. 横向区隔线
3. 下方:项目成员列表,**排除操作人自己**
4. 普通成员:下方区域置灰 + 文案「仅 lead 可指派他人」;lead/admin 正常可点
5. 409 弹层见 §4.3

## 6. 验收标准

- [ ] 空票认领 → 200,assignee=actor,activity 出现 `claimed`
- [ ] 他人已认领的票再认领 → 409,message 含现 assignee 名
- [ ] 自己重复认领 → 200 幂等,activity 无重复记录
- [ ] assignee disabled 的票认领 → 200 接管
- [ ] 普通成员指派他人 → 403;lead 指派他人 → 200 + activity `assigned`
- [ ] lead 改派在岗 assignee 的票 → 200,原 assignee 收到改派通知,activity `reassigned`
- [ ] 取消指派:本人 → 200;其他普通成员 → 403;lead → 200
- [ ] 空票移入非始非终态 → assignee 自动=操作人,activity `claimed`;有人票移状态 → assignee 不变
- [ ] 空票移入 Done → closeReason 自动落(既有行为回归确认)
- [ ] UI:Popover 顶部「分配给我」+ 区隔线 + 他人列表排除自己;普通成员他人区置灰
- [ ] UI:409 弹层带现 assignee 名,lead 可见「仍要改派」;操作后卡片刷新
- [ ] `api.http` 增正例/负例(认领/幂等/409/403/改派/取消)
- [ ] 单测覆盖 §4.1 真值表全部行 + §4.2 行 2/3/4

## 7. 已拍板决策(2026-12-13,用户逐项确认)

| # | 决策 | 结论 |
|---|---|---|
| 1 | 端点形态 | **单端点 `PUT /assignee` 分叉**:target=actor 即认领(有守卫),target=他人即分配(lead 闸)。不加 claim 端点 |
| 2 | D4 派他人权限 | **lead/admin 专属**,普通成员 403 |
| 3 | D3 取消指派权限 | **assignee 本人 或 lead/admin**,其他普通成员 403(与决策 2 配套收紧) |
| 4 | D1 失效 assignee | **直接放行接管**(判定 = disabled ∨ 非项目成员) |
| 5 | D2/通知 | 认领成功通知 actor;assign 成功通知 actor+新 assignee;**改派必通知原 assignee** |
| 6 | D5 activity 动词 | 认领=`claimed`,指派=`assigned`,改派=`reassigned`(新增),取消=`unassigned`(既有) |
| 7 | 4 号场景(在岗改派) | **不保证「没在做事」,只程序化**:仅 lead 可改派 + 改派必通知。shortcut:`在岗判定不可自动化,升级时机 = 出现真实工作心跳信号(如分支 push 关联)` |
| 8 | 并发竞态 | 明确不做。shortcut:`无并发保护,升级时机 = 出现真实双写竞态(条件 UPDATE 版本号)` |
| 9 | UI 形态 | Popover:分配给我置顶 + 区隔线 + 他人列表排除自己;普通成员他人区置灰文案 |
| 10 | A1/A2 合并 | 认领/指派同一操作,backend 统一判 assignee;「仍要改派」是 UI affordance,权限闸不变 |

## 8. 开放决策清单

无。全部决策已拍板(§7)。

## 9. 实现落点(供编码参考,非契约)

- `ItemService.assign`:重写守卫逻辑(失效判断 / 幂等 / 409 / 403 / 动词分叉)
- 通知:`NotificationService` 增改派通知类型(原 assignee)
- `AssignPopover.tsx`:结构重构 + 409 弹层 + 置灰
- 状态移入路径:空票 + 非始非终 → 复用认领逻辑(隐式认领)
- `api.http`:正负例
- 测试:§4.1 全行 + §4.2 行 2/3/4 单测;前端 Popover 组件测试

## 10. As-built(实现后回填,2026-12-13)

1. **契约微增量:`force` 入参**。spec §4.1 行 3 的「lead 仍要改派」需要第二次调用绕过 409——落在同一 `PUT /assignee` 端点,`AssigneeRequest` 增加 `force: Boolean=false`(普通成员传了也无效,service 内二次校验 isEditor)。api.http 已补正负例。
2. **通知形状**:认领/分配/改派通知统一复用 `KIND_ASSIGNED`(前端通知列表零改动),原 assignee 的改派通知以 oldValue/newValue 承载前后人。`NotificationService` 新增 `notifyClaimed` / `notifyReassigned` / `notifyActor`。
3. **activity 白名单**:V99 迁移扩 `ck_item_activity_kind`(38 → 40,新增 claimed/reassigned)。
4. **存量测试适配 3 处**(行为语义变化非破坏):ItemsApiTest「开工须有主 409」→「隐式认领」;ItemReporterApiTest / NotificationApiTest 的 actor 未读数 0 → 1(actor 现在收到自己的 assign 通知,用户拍板 §7-5)。
5. **验证**:backend build + 全量 integrationTest 531 绿;web vitest 927 绿 + ratio 14.22 PASS;e2e item-assign 17 绿。
