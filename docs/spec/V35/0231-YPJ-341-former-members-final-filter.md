# spec 0231 — YPJ-341 ItemGroupService.formerMembers 终态过滤失效(itemId 误比 statusObjectId,谓词恒真)

## ① 需求

来源:spec 0208 单测编写时发现(单测注释已记「不固化缺陷」),票 YPJ-341(0.5h)。

- **现状**:`ItemGroupService.formerMembers()`:

  ```kotlin
  val itemFinalIds = statuses.findByProjectObjectIdOrderByPosition(...)
      .filter { it.statusType == StatusType.FINAL }.mapNotNull { it.objectId }.toSet()
  val cands = itemService.list(key).filter { it.itemId in episodes && it.itemId !in itemFinalIds }
  ```

  `itemFinalIds` 取的是**状态表行的 objectId**,而 `it.itemId` 是 **item 的 objectId**——两个 UUID 域永不相交,`it.itemId !in itemFinalIds` 恒真,终态票不被排除(spec 0203 P2「排除终态」失效)。
- **影响**:重开组「曾属本组」段混入已完成(终态)票——完成处置散落的票若已被置终态,不该再出现在可拉回候选里。
- **非目标**:不改 API 契约(响应形状不变);不改 episode 判定(firstFinalAt/removedAt 语义);不改现属组解析。

## ② 详细设计

改一处:`backend/api/src/main/kotlin/yangzhou/api/business/itemgroup/ItemGroupService.kt` `formerMembers()`——终态判定改按**状态名**(`ItemDto.status` 即状态 name,同源零契约变更):

```kotlin
val itemFinalNames =
    statuses.findByProjectObjectIdOrderByPosition(g.projectObjectId).filter { it.statusType == StatusType.FINAL }.map { it.name }.toSet()
val cands = itemService.list(key).filter { it.itemId in episodes && it.status !in itemFinalNames }
```

同文件既有 `workflow.finalStatusNames(t)`(L1 组现属过滤)即「按 name 集过滤」先例;否决备选:按 statusObjectId join item 状态行反查——需 itemRepo 追加查询,多一次 I/O,不值。

### 测试

- **单测**(`ItemGroupServiceQueryUnitTest.formerMembersSkipsFinalItemsAndResolvesOnlyLiveLevel1Groups` 既有例翻语义):fixture `itemDto(goneFinal, status = "done")` 与状态表 FINAL name `"Done"` 大小写不一致(真实数据同源一致),修正 fixture 为 `"Done"`;断言从「三条都在(不固化缺陷)」翻为「终态票 `goneFinal` 被滤,段恰 2 行」;缺陷注记更新为已修。
- **集成**(`GroupFormerMembersApiTest` 新例):散落票两张完成处置回池 → 一张 PATCH `statusItemId` 到 Done(先例:FeasibilitySignalApiTest §statusIds)→ 重开组 → 段只含非终态那张。
- 既有 `formerMembersRequiresCompletionThenFiltersEpisodes` 用例不触终态分支,不受影响。

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [x] M-341-1 `gradle :api:test --tests '*ItemGroupServiceQueryUnitTest*' --tests '*GroupFormerMembersApiTest*'`——集成例需 Docker;单测部分 agent 实测绿(见 As-built)
- [ ] M-341-2 手工:重开组拉入对话框「曾属本组」段不含已置终态(如 Done)的票
- [ ] M-341-3 `gradle build` 全绿
