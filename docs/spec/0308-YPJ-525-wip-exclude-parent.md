# spec 0308 — YPJ-525 人 WIP 计数排除伞票(有子票的父票)

**状态:** 已实现(本仓 spec/代码同批)
**日期:** 2026-12-18
**来源:** YPJ-525 票面;用户 2026-12-18 拍板「伞票没有实现,不应该算在 WIP 数量里」
**性质:** 口径修订(改 spec 0291 §2.1 的「进行中」计数谓词);零表改动、零 REST 契约变更

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | `PATCH /api/items/{id}` 状态迁移(`ItemService.executeStatusChange`)。请求/响应形状不变 |
| 数据面 | 只读:`item`(assignee + status)、`item.parent_object_id`(经 `existsByParentObjectIdAndDeletedAtIsNull`)。无写,无迁移 |
| 视图 | 无 UI 变化;可感知行为 = 父票在 ACTIVE 时表不再堵住后续开工;错误文案不变 |
| 可观测面 | 无新日志;拦与放都沿用既有 409 / 200 |
| 反向操作 | 删一行谓词即回旧口径。可逆 |

---

## 1. 需求(范围/非目标)

伞票(有未删子票的父票)自己不承载实现,工作量在子票上;把它计入「一个人同时开几张」会双重计数(父票 + 正在做的子票),令插队票开不了工(实证:2026-12-18 YPJ-524 被 YPJ-262 伞票 + YPJ-415 占满 2 格)。

- **计入**:叶票(无未删子票的 item),无论是否父票的儿子。
- **不计入**:有未删子票的父票。

判据 = 与 `spec 0276` / `ItemService` 的父票派生口径同一函数:`existsByParentObjectIdAndDeletedAtIsNull(objectId)`。`container` 声明不落库,不参与判据。

非目标:不改上限值(仍 2)、不改隐式认领(spec 0291 §2.3)、不改跨项目独立额度。

---

## 2. 分支真值表

| # | assignee 名下 ACTIVE 票 | 目标动作 | 结果 |
|---|---|---|---|
| 1 | 父票(有子票)+ 子票 | 开第 3 张叶票 | 200(父票不计,叶=2) |
| 2 | 两张叶票 | 开第 3 张叶票 | **409**「已达每人并行上限:2」 |
| 3 | 父票 + 2 张叶票(父票子票均 ACTIVE) | 开第 4 张叶票 | **409**(2 叶满额) |
| 4 | 子票全 Done 的父票(仍 ACTIVE) | 开工 | 200(父票恒不计,与其子票状态无关) |
| 5 | 当前票自己 | 列间挪动 | 200(自己不算,原口径不变) |

---

## 3. 实现契约

`backend/api/src/main/kotlin/yangzhou/api/business/item/ItemService.kt` §人 WIP:

```kotlin
.count {
    it.projectObjectId == projectObjectId &&
        it.objectId != current.objectId &&
        // YPJ-525(用户 2026-12-18 拍板):伞票=有未删子票的父票,自己无实现,不占额度
        !itemRepo.existsByParentObjectIdAndDeletedAtIsNull(it.objectId!!) &&
        statuses...(ACTIVE)
}
```

---

## 4. 测试矩阵

| 用例 | 层 | 断言 |
|---|---|---|
| 父票 + 子票 ACTIVE → 再开叶票 | 集成 `PersonWipApiTest` | 200;第 4 张叶票 409 |
| 存量 8 例(spec 0291 §4.1) | 集成 | 全绿(未受影响) |

**反向探针**(取证,2026-12-18):临时把该谓词换成 `true &&` → `PersonWipApiTest` 9 tests 1 failed(新用例红);还原后 9/9 绿。

---

## 5. 验收标准

- [x] 父票不占额度(真值表 1/3/4)
- [x] 两张叶票仍拦第 3 张(真值表 2)
- [x] `PersonWipApiTest` 9/9 绿;反向探针验红
- [x] spec 0291 §2.1 口径回填

## 6. 已知限制

- `existsByParentObjectIdAndDeletedAtIsNull` 逐行查询:N ≤ WIP 上限(2),无性能问题;将来上限上调再考虑一次查询取父集合。