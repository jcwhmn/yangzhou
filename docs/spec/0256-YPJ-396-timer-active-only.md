# spec 0256 — YPJ-396 计时只允许 In Progress 票:非 ACTIVE 开计时 409 + 前端确认迁移状态

> 状态:已拍板(2026-12-07,用户两步拍板:Done 收紧 → To Do 同样处理,统一规则)。
> 票:YPJ-396。上承 271/spec 0254(落账引擎)、272/spec 0255(修正 UI);本片只动「开新计时」一个动作与前端确认弹窗。

## 一、目的与范围

271 真实环境验收发现:Done 的 item 仍可开计时(语义怪)。用户拍板统一规则:

**开新计时只允许 In Progress(ACTIVE)的票;To Do(START)/Done(FINAL)点「开始计时」先确认迁状态,同意即迁 ACTIVE 并计时。**

- 入口:后端 `POST /items/{itemId}/time-entries`(开计时分支,`minutes=null`);前端 TimeLogTab「开始计时」。
- **补漏记通道不受限**:手动补录(`minutes` 非空)与起止补录在 START/FINAL 照常 201;修正/删除(272)不受限。
- 非目标:改落账引擎(自动段本就以 FINAL 锚收口);改「从 GitHub 生成建议」;改状态机本身。

## 二、数据语义与术语

- 状态三类:`START`(To Do)/`ACTIVE`(In Progress)/`FINAL`(Done),项目工作流 `status` 表,`position` 排序。
- 「迁到 In Progress」= 该项目 `statusType=ACTIVE` 且 `position` 最小的状态;项目无 ACTIVE 状态 → 后端 409 明说,前端弹窗提示需先配工作流。
- 计时中语义不变:全局唯一计时器,开新自动停旧(停旧动作不受本票影响——停的是 ACTIVE 时代开的表,保持原语义)。

## 三、分支真值表

| item 状态 | 动作 | 后端 | 前端 |
|---|---|---|---|
| ACTIVE | 开始计时 | 201(现状) | 直接计时 |
| ACTIVE | 补录/起止补录 | 201(现状) | 现状 |
| START | 开始计时 | **409** | 弹窗「推进到 In Progress」→ 同意:PATCH statusItemId=ACTIVE(min position)→ 重新开计时;取消:无副作用 |
| FINAL | 开始计时 | **409** | 同上,文案「回退到 In Progress」 |
| START/FINAL | 补录/起止补录 | 201(不拦) | 现状 |
| 任意 | 项目无 ACTIVE 状态 | 409(文案:项目无 In Progress 状态) | 弹窗提示需先配工作流,不可确认迁移 |

边界:

- 409 与 stop 的「计时已结束」同形(ConflictException,统一错误形状);
- 迁状态走既有 `PATCH /items/{itemId}`(statusItemId),无新端点;
- 「同意」链路 = 前端先迁状态再调开计时;两步之间失败(迁移 200 但开计时失败)→ 状态已迁、无计时,用户可再点一次(可接受,如实记 As-built)。

## 四、实现面

- 后端:`TimeEntryService.create()` 计时分支(`minutes==null && startedAtText==null`)加守卫:item 状态 `statusType != ACTIVE` → `ConflictException`;需 `statuses.findByObjectId(item.statusObjectId)`。起止补录(`startedAt` 非空)与补录不拦。
- 前端:`TimeLogTab` 增 `itemDone`/`itemStart` 感知(props 传状态类型或回调),开始计时按钮点击时非 ACTIVE → 确认弹窗;同意回调上行到 page:迁状态(既有 PATCH)→ `onStartTimer`。文案外置 `t.time.*`。
- api.http:补 409 示例说明(契约行为变更)。

## 五、测试设计

- 集成(`TimeEntryApiTest` 增用例):FINAL item 开计时 409;START item 开计时 409;两态补录 201;ACTIVE 开计时 201 回归;无 ACTIVE 状态的项目 409。
- 单元(`TimeEntryServiceUnitTest`):守卫分支(非 ACTIVE 409、起止补录不拦)。
- 前端(`TimeLogTab.test.tsx`):非 ACTIVE 点开始 → 弹窗出现;取消零请求;同意回调参数正确;ACTIVE 直接回调不弹窗。
- 门禁:npm test / tsc / format:check / ratio;后端 build + integrationTest。

## 六、开放决策

已拍板,无遗留。补漏记通道保留为推荐被采纳;「同意后两步之间失败」按上面边界如实记。

## 七、手工测试用例(用户 build/debug)

1. Done 票点开始计时 → 弹窗;取消 → 无变化;同意 → 状态回退 In Progress 且计时中;
2. To Do 票同理,文案为「推进」;
3. To Do/Done 票补录 → 正常落账,不被拦;
4. In Progress 票开始计时 → 直接计时(无弹窗);
5. 引擎回归:回退后再 Done,auto 段仍以首次 FINAL 收口(271 口径不变)。
