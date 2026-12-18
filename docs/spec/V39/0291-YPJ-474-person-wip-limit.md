# spec 0291 — YPJ-474 每人并行上限(人 WIP):默认 2,超限开工 409

> 来源:2026-12-13 多人协作排序分析 §5-2。现有 `Status.wipLimit` 是「每列」上限,管不住「一个人同时开几张」;多人并行后靠人自律。
> 父票:YPJ-474(3h)。473(认领原子性/并发)由老二承接,与本票正交。
> 状态:已拍板(票面既定:v1 默认上限 2,项目级不可配,不加设置 UI)。

---

## 1. 目的与范围

### 1.1 目的

多人协作下,一个人同时开工过多票 = 变相占坑。给「人」加并行上限:进行中票数达上限后再开工 → 409,完成一张自动释放额度。

### 1.2 范围

| 层 | 内容 |
|---|---|
| 后端写 | `PATCH /items/{id}` 状态迁移进入进行态时,校验 assignee 的人 WIP → 409 |
| 常量 | `ITEM_WIP_LIMIT = 2`(ItemService companion,项目级不可配,v1) |

### 1.3 不在范围

- 项目级/人级可配(不加设置 UI,票面拍板);
- 473 认领原子性(并发 409,老二);
- 人 WIP 对 assign 动作本身的影响(**不拦**:改派/认领不等于开工,见 §2.2);
- 列 WIP(`Status.wipLimit`)语义(不变,两者共存)。

---

## 2. 语义与分支真值表

### 2.1 「进行中」口径

assignee 名下、**项目内**、非删除、状态为 `StatusType.ACTIVE` 的 item 数。(START/FINAL 不计;YPJ-525/spec 0308:**有未删子票的父票不计**)

跨项目不累计:人在 A 项目开满 2 张,不妨碍在 B 项目开工(各项目独立额度)。

### 2.2 触发点(窄口径,与 0290 同风格)

仅 `update()` 状态迁移、目标 `statusType == ACTIVE`、`assigneeObjectId != null` 时校验:

| # | 场景 | 结果 |
|---|---|---|
| 1 | 人已开 0–1 张进行中,再开工 | 200 |
| 2 | 人已开 2 张进行中,开工第 3 张 | **409**「已达每人并行上限:2;完成一张后可再开工」 |
| 3 | 当前票自己已在 ACTIVE(列间挪动,不新增) | 200(自己不算自己) |
| 4 | 完成一张后再开工 | 200(终态释放额度) |
| 5 | 退回 START(To Do)后再开工 | 200(START 不计进行中) |
| 6 | assign 给已满 2 张的人 | 200(改派≠开工;该人后续开工才被拦) |
| 7 | assignee 为 null 的开工 | 先被「开工须有主」拦(V4-S3 既有),人 WIP 不适用 |
| 8 | 目标为终态/回 START | 不校验(整理/收尾动作豁免,同 0290 窄口径) |

### 2.3 错误形状

`ConflictException`(409),message:`"已达每人并行上限:2;完成一张后可再开工"`(点名上限值,可感知可自救)。

---

## 3. 实现契约

```kotlin
companion object {
    /** YPJ-474(spec 0291):每人并行上限(v1 固定 2,项目级不可配;票面拍板)。 */
    private const val PERSON_WIP_LIMIT = 2
}
```

`update()` 内、列 WIP 校验之后插入:

```kotlin
// YPJ-474(spec 0291 §2.2):人 WIP——进入 ACTIVE 时,该 assignee 项目内进行中票数达上限即拒;
// 当前票已在 ACTIVE(列间挪动)不计;assign/终态/回 START 豁免。
if (
    status.statusType == StatusType.ACTIVE &&
    assigneeObjectId != null &&
    oldStatus?.statusType != StatusType.ACTIVE
) {
    val activeCount = itemRepo
        .findByAssigneeObjectIdAndDeletedAtIsNull(assigneeObjectId)
        .count {
            it.projectObjectId == projectObjectId &&
                it.objectId != current.objectId &&
                statusById[it.statusObjectId]?.statusType == StatusType.ACTIVE
        }
    if (activeCount >= PERSON_WIP_LIMIT) {
        throw ConflictException("已达每人并行上限:$PERSON_WIP_LIMIT;完成一张后可再开工")
    }
}
```

- 复用既有 `findByAssigneeObjectIdAndDeletedAtIsNull`(无新 repo 方法);跨项目行在内存过滤(量小,免加投影查询);
- `statusById` 已在 `update()` 作用域(`targetStatusForReason` 行已查过 statuses;需确认或补 `statuses.findByProjectObjectIdOrderByPosition` 的复用点——实现时以实际作用域为准)。

---

## 4. 测试矩阵

### 4.1 后端集成(`ItemsApiTest` 或独立 `PersonWipApiTest`)

| 用例 | 动作 | 断言 |
|---|---|---|
| 开 2 张再开第 3 张 | PATCH 三张同 assignee → ACTIVE | 第 3 张 409,message 含「上限:2」 |
| 完成一张释放 | 终态一张后再开工 | 200 |
| 列间挪动不新增 | 已 ACTIVE 票在两个 ACTIVE 列间挪 | 200 |
| 列 WIP 共存 | 列 wipLimit=1 另设;人 WIP 另一个先到 | 各自独立触发(至少验证列 WIP 语义不变) |
| assign 不拦 | 满额人再 assign | 200 |
| 回 START 释放 | 一张退回 To Do 后再开工新的 | 200 |
| 跨项目不累计 | A 项目满 2,B 项目开工 | 200 |

### 4.2 单测

门禁类分支(计数过滤逻辑)若可 fake 注入则补 `ItemServiceUnitTest`;否则集成覆盖为主(与 0291 同风格:集成已覆盖真值表,单测按「什么改什么测」矩阵判断)。

---

## 5. 验收标准

- [ ] 已开 2 张再开工第 3 张 → 409 点名上限
- [ ] 完成一张后可再开工
- [ ] 列 WIP(`Status.wipLimit`)语义不变,两者共存
- [ ] 集成测试:上限边界 + 终态释放 + 列间挪动豁免 + assign 豁免 + 跨项目不累计
- [ ] `gradle build` 门禁绿;前端零改动(纯后端行为,409 走既有 error 浮出)

---

## 6. As-built(实现后回填)

- (待回填)
