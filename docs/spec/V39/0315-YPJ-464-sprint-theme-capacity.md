# 0315 — YPJ-464:sprint 主题与容量字段化

> spec 先于实现(workflow §2)。来源:V36 复盘遗留开放(2026-12-12)+ 用户拍板「需要立票,开始 sprint 时确定」。

## 1. 目的与范围

sprint 的**主题**与**容量**目前无处落库:主题混在组名(`V37 Calendar视图`),容量只活在 `docs/agent/sprint-rules.md`。本票把它们变成字段:开跑时录入、垂类展示、变更留痕。

范围:
- schema:`item_group` 加 3 列(迁移 V103)
- API:GroupDto / CreateGroupRequest / UpdateGroupRequest / GroupActionRequest(start)+ 动作端点落库
- CLI:`sprints create --theme/--capacity`、`sprints list` 多一列
- Web:sprint 列表/详情展示 + 开跑弹窗(RolloverDialog)录入 + 时间线留痕

不做:容量强制把门(用户裁定「agent 不主动把门」)、容量进甘特计划线、按容量自动告警。

## 2. 字段设计(开工定案,见 §6)

| 列 | 类型 | 语义 |
|---|---|---|
| `theme` | `varchar(200) NULL` | 主题一句话;planned 可空,开跑录入 |
| `capacity_value` | `double precision NULL` | 容量数值 |
| `capacity_unit` | `varchar(8) NULL` CHECK IN (`hour`,`day`) | 容量单位 |

形状沿用 item 预估(`estimate_value` / `estimate_unit`,V61),不另造 vocabulary。容量参考线 = 周期天数 × 24h(sprint-rules 2026-12-12 口径)→ 用 `hour` 可直接对齐;`day` 供人读。

## 3. 契约

- `GroupDto` 加 `theme` / `capacityValue` / `capacityUnit`(均可空,存量 sprint 全 null 不炸)。
- `CreateGroupRequest` 加同三字段(planned 建组可填可空)。
- `UpdateGroupRequest` 加同三字段(null=不动,与既有 name/startDate 语义一致)。
- `GroupActionRequest` 加 `theme` / `capacityValue` / `capacityUnit` —— **start 动作时录入**(票面要求「开跑时确定」)。
- 向后兼容:全部可选字段,无 breaking。

## 4. 时间线留痕

字段变更落 `group_activity`(既有表,YPJ-387 已支持 group 级事件):`kind=theme_changed` / `capacity_changed`,from/to 存旧值→新值,前端 `groupText()` 加两分支。动作端点(start)同时改字段时各留一行。

## 5. 影响面与切片(垂直,各自验证绿)

| 切片 | 内容 | 验证 |
|---|---|---|
| **A 后端+契约+CLI** | V103 迁移、实体、DTO、三个 Request、updateGroup/action 落库、activity 留痕、api.http、CLI | `gradle build` + `integrationTest` + `api.http` 手跑 + `yz sprints list` |
| **B Web 展示** | sprint 列表页 + SprintHeader/GroupSidebar 显示主题/容量(空显示 —) | tsc + vitest + 手测 |
| **C Web 录入+留痕** | RolloverDialog 加主题/容量输入并随 start 提交;**GroupHistoryLog** 加两分支文案 | vitest + 手测 |

存量数据:两字段为 null,所有展示回退 `—`/不渲染,不迁移历史值(不从组名猜主题——那是用户的意图,不由系统推断)。

## 6. 开放决策(本 spec 定案,请人复核)

1. **字段名** = `theme` / `capacity_value` / `capacity_unit`(对齐 estimate 命名,不新造 `capacityHours`)。
2. **单位枚举** = `hour` / `day`(不含 `week`:容量跨周无意义,周期由 start/end 表达)。
3. **容量不进甘特计划线** —— 甘特计划线是排期事实,容量是参考;混进去会让计划线变成约束。
4. **不改组名** —— 主题字段化后,组名仍是「V37 Calendar视图」不动;选题「迁移存量组名 → theme」被否:组名带版本号前缀,拆解规则是猜的。

## 7. 验收标准

- [ ] sprint 可记录主题与容量(迁移落库;存量 sprint 两字段 null 不炸)
- [ ] 开跑动作/弹窗可录入主题与容量;planned 阶段可留空
- [ ] web sprint 列表/详情展示两字段;CLI `sprints list` 同步(空显示 —)
- [ ] CLI/API 直调路径可携带;`backend/script/api.http` 同步
- [ ] 字段变更在组时间线留痕(theme_changed / capacity_changed)
- [ ] 门禁:gradle build + integrationTest 绿 / jacoco 分支 / tsc / vitest --coverage / ratio / visual-lint / prettier

## 8. 测试矩阵(A 切片)

| 场景 | 断言 |
|---|---|
| create 带 theme+capacity | DTO 回读一致 |
| create 不带 | 三字段 null,不报错 |
| update 只改 theme | 其余不动(copy 语义) |
| start 动作带 theme+capacity | 落库 + 两条 activity(theme_changed/capacity_changed) |
| start 动作不带 | 不写 activity,字段保持 |
| capacity_unit 非法值 | 400(Bean Validation / CHECK 双层) |
