# spec 0356 — YPJ-595 通知/活动日志移出写事务(AFTER_COMMIT)

> 来源:`docs/planning/2026-12-18-性能体检.md` §D14;`docs/planning/2026-12-19-性能优化review.md` §4-P2 11。

## 1. 目的与范围

`assign` / `update` 两条 `@Transactional` 写路径把通知与活动行写入从**事务内**挪到**提交后**:

```text
事务内   业务行 save → 发布 PostCommitEffect(载荷已算好)
提交后   PostCommitListener:按载荷调 notificationService.notify* / activityLogger.log(REQUIRES_NEW)
```

效果:事务持有时间与锁窗口缩短(通知侧还要解析成员/项目、逐行 save),并发写排队下降。

**不做**:`moveBoardOrder`(**实测无通知/活动写入**,无副作用可挪,见 §5-1);其余写路径(创建、评论、发布、GitHub 联动等)逐步迁移,不在本票。

## 2. 装配(新增三件)

| 件 | 位置 | 职责 |
|---|---|---|
| `PostCommitEffect` | `yangzhou.api.general.event` | sealed 载荷:ActivityLog / Claimed / Assigned / ActorNudge / Reassigned / StatusChanged,各自带 `itemObjectId` 与已算好的显示名,监听侧零回查 |
| `PostCommitEffects` | 同上 | 业务侧唯一入口(`effects.activity/claimed/assigned/actorNudge/reassigned/statusChanged`),内部只 `publishEvent` |
| `PostCommitListener` | 同上 | `@TransactionalEventListener(AFTER_COMMIT)` + `@Transactional(REQUIRES_NEW)`,分发到通知/活动日志 |

`ItemService` 新增构造参数 `effects: PostCommitEffects`;`notificationService` 保留(其余路径仍同步调)。

## 3. 分支真值表(有意取舍,票面固化)

| 场景 | 改前 | 改后 | 依据 |
|---|---|---|---|
| 业务提交成功 | 事务内写通知/活动 | 提交后写 | 本票目的 |
| 业务事务**回滚** | 通知/活动同行消失(原子) | **不写**(AFTER_COMMIT 不触发) | 等价,不变差 |
| 提交后写通知失败 | 业务回滚(500) | **业务成功**,记 WARN,通知丢失 | 有意取舍:通知是旁路 |
| 提交后写活动行失败 | 业务回滚 | 业务成功 + WARN(活动行缺失) | 同上 |
| 非事务上下文调 service(单测/内部直调) | 立即写 | **不写**(无事务 → 事件丢弃) | 单测改断言 `effects.*` 载荷 |

## 4. 验收标准

- 单测:`PostCommitListenerTest` 覆盖 6 类载荷分发 + 两类失败吞掉(不抛);`ItemServiceUnitTest` 把 assign/update 的通知与活动断言改为 `effects.*` 载荷(参数逐项相等)。
- 集成:既有 `NotificationApiTest`(assign 后未读计数)守住「真事务下提交后监听器确实执行」。
- `gradle build` + `integrationTest` 全绿。

## 5. 开放决策与已知限制

1. **`moveBoardOrder` 无副作用**:实测只写 `board_item_order` 两行,无 notification/activity 调用(`ItemService.kt:305-355`,saveRow 仅改 position)。票面「持锁期间夹写」在现状不成立,故不做改动,只记录。
2. **同一请求内顺序**:载荷按发布序逐个在提交后执行,通知顺序与改前一致(同线程,无 @Async)。
3. **活动行的 `reason`/`actorId` 可空**原样透传,`ItemActivityLogger.log` 签名未变。
4. **其余写路径仍同步写**:创建/评论/发布/GitHub 联动等留在事务内,票面「逐步」。

## 6. As-built

1. 实现件:`PostCommitEffect.kt`(6 类载荷)/ `PostCommitEffects.kt`(业务侧入口)/ `PostCommitListener.kt`(`AFTER_COMMIT` + `REQUIRES_NEW`);`ItemService` assign/update 全部通知与活动行改走 `effects.*`,共 11 处调用点。
2. `ItemServiceUnitTest` 将 11 处断言从 `notificationService.notify*` / `activityRepo.save` 改为 `effects.*` 载荷逐参相等(活动行断言改用字符串直比,避开 mockk 可空 slot 的泛型坑)。新增 `PostCommitListenerTest`(6 类分发 + 两类失败吞咽 + 载荷自带 itemObjectId)。
3. 集成验证:`NotificationApiTest`(assign 后未读计数)在真实事务下通过 → 证明提交后监听器确实执行且通知不丢。全量 `integrationTest` **619 / 0 fail**(12m55s),`build` 绿。
4. matcher 纪律:mockk `verify` 里 `capture(slot<String?>)` 对可空参数编译不过 → 一律改用字面值直接匹配。