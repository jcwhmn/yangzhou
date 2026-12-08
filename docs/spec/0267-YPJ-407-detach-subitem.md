# spec 0267 — YPJ-407 子条目可移出(解除父子,父回叶子态)

> 票:YPJ-407。需求源:2026-12-09 用户「子 item 能挂不能删,需要能把子 item 移走」;同日拍板**选 A**(纯解除父子,不做父排期补偿)。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | item 详情页「子条目」行新增移出按钮 + 确认框;API `DELETE /api/items/{itemId}/parent` |
| 数据面 | 写:`items.parent_object_id → NULL`(单行)+ `item_activity_log(parent_promoted)` 一行;不动组籍/状态/排期/预估;无 schema/迁移 |
| 视图 | 子条目从父的「子条目」列表消失(变顶层);父变叶子 → 日期框解禁、甘特汇总条消失;子条目在项目内照常出现(顶层/depth 0) |
| 可观测面 | 活动日志「父条目变更」侧新增一条 `parent_promoted`(new=升为顶层(手动移出));**不发通知**(手动动作,操作人通常即负责人) |
| 反向操作 | 重新挂回用既有路径(详情页编号直达 `PATCH {parentItemId}`),无不可逆;父的时间线在 218 加子时已清空,本票**不恢复**(拍板 A) |

## ① 需求

### 现状

- 挂:`POST /api/projects/{key}/items {parentItemId}`、`PATCH /api/items/{id} {parentItemId}`;
- 解:`parentItemId: null` = **不变**(DTO 空值语义),spec 0247 §2.3 明写「通用 detach 属独立契约面」;领域里只有「父完成处置」「回收站恢复」会内部置 NULL。

### 需求

1. 详情页子条目行可**移出**(解除父子),移出后该条目为顶层条目,组籍/状态/排期/预估不变。
2. 幂等:无父或已在顶层 → 204 无副作用。
3. 留痕一行,不合规状态不产生(400/403 时整体回滚)。

### 语义定案(2026-12-09,用户选 A)

- **只清父指针**,不做父排期补偿:父回到「无子普通 item」,预估保留、时间线需自行补填(218『忽略/迁移』时已销毁,无快照)。
- 移出后子的组籍不迁(与 0260 G1「关联只动 parent 不动组」对称;**本票只解不建**,不写 group-membership)。

### 权限(**与票面草稿不同,请复核**)

- 票面草稿写「editor+」,实现改 **项目内成员**(`projectGuard.requireMember`,与挂子同口径):
  挂子走 `PATCH parentItemId`,该路径只 `requireMember`;若移出要 editor+,误挂者无法自救。若要收紧,应同时收紧挂子(独立票)。

### 范围 / 非目标

- 范围:后端 1 service 方法 + 1 端点 + 留痕 + 测试 + api.http;前端 hook/组件/文案 + 单测。
- **非目标**:改挂到别的父(已有编号直达路径);父排期补偿/恢复 218 前快照;通知;组籍迁移;e2e(手工验)。

## ② 详细设计(代码级)

### 后端

1. `ItemService.kt`:
   ```kotlin
   @Transactional
   fun detachParent(itemId: UUID) {
       val item = itemRepo.findByObjectId(itemId) ?: throw NotFoundException("item 不存在")
       projectGuard.requireMember(item.projectObjectId)
       val parentId = item.parentObjectId ?: return   // 幂等:顶层 no-op
       val parent = itemRepo.findByObjectId(parentId)
       val project = projectOf(item.projectObjectId)
       val actorId = memberService.current().objectId!!
       val saved = itemRepo.save(item.copy(parentObjectId = null))
       logActivity(saved.objectId!!, "parent_promoted", parent?.let { "${project.key}-${it.number}" }, PARENT_PROMOTED_MANUAL, actorId)
   }
   ```
   - `PARENT_PROMOTED_MANUAL = "升为顶层(手动移出)"`(常量,与 0247 两条自动路径文案并列)
   - `parent_promoted` 已在 V81 kind 白名单 → **零迁移**;前端 `types.ts` activityLabel 复用现有「脱离原父」标签,不新增 kind
2. `ItemController.kt`:`@DeleteMapping("/items/{itemId}/parent")` + `@ResponseStatus(NO_CONTENT)` → `service.detachParent(itemId)`(端点风格同 `PUT /items/{id}/group-membership`)
3. `backend/script/api.http`:新增「移出子条目」段(正例:建子→DELETE→GET 断言 parentItemId=null;幂等:再 DELETE 一次 204)

### 前端

1. `hooks/useSubitems.ts`:
   - 新增 `detachTarget: Item | null` + `setDetachTarget` + `confirmDetach()`:
     `DELETE /api/items/{target.itemId}/parent` → `setDetachTarget(null)` → `loadSubitems()` + `reloadItem()`
   - 错误经既有 `setError`(页内错误条)
2. `components/SubitemsBlock.tsx`:子条目行尾 `IconButton`(`LinkOffIcon`,aria-label = `texts.subDetach`),点击 → `onDetach(s)`(开确认框);确认框(复用 A8 弹窗结构):
   - 标题 `texts.subDetachTitle`(移出子条目)
   - 正文 `texts.subDetachConfirm(number)`(将 X 移出…父变回普通条目需自行补时间线)
   - 按钮 `texts.subDetach` / 取消,`data-testid="sub-detach-confirm"`
3. `lib/texts.ts` `item` 段新增三条文案;`page.tsx` 接线(传 `onDetach` / `detachNumber` / `onDetachConfirm` / `onDetachClose`)

### 测试

- 集成(新文件 `ItemParentDetachApiTest.kt`,`@Nested inner class detachParent`):
  1. 建子(带父)→ DELETE → 204;GET 子 `parentItemId=null`、`sprintId` 与状态不变;活动日志一行 `parent_promoted`(old=父编号,new=升为顶层(手动移出))
  2. 幂等:无父条目 DELETE → 204,活动日志不增行
  3. 非项目成员 → 403(itemId 不存在 → 404)
- 前端:`useSubitems.test.ts` 增 detach 成功/失败;`SubitemsBlock.test.tsx` 增行内按钮 + 确认框回调

### 否决的备选

- **`PATCH {parentItemId: null}` 当清除**:破坏「null = 不变」既有语义(0150 同款探针教训),且无法区分「不改」与「清空」;
- **`PATCH {parentItemId: ""}`**:DTO 是 UUID 不是 String,改类型牵动全链;
- **移出时顺带清组籍/挪 Backlog**:超出「只解父子」,且子条目排期由组承载,清组=隐式改排期。

## ③ 手工测试用例(用户 build/debug)

1. 详情页父条目有 1 个子条目:点子条目行尾「移出」→ 确认框 → 确认。
2. 子条目从「子条目」列表消失,在项目顶层可见;其状态/预估/组籍(看板位置)/排期不变。
3. 父条目:日期框从禁用变可用、提示「已有子项…」消失、甘特汇总条消失、预估仍在(需自行补时间线)。
4. 子条目详情页活动日志多一行「脱离原父」(old=父编号,new=升为顶层(手动移出))。
5. 幂等:对顶层条目直接 `DELETE /api/items/{id}/parent`(curl/api.http)→ 204 无副作用。

## As-built

2026-12-09 编码完成,按 ② 实现。

- 后端:`ItemService.detachParent`(只清父指针 + `parent_promoted` 留痕 new="升为顶层(手动移出)",无父 no-op,零通知)+ `DELETE /api/items/{itemId}/parent` 204;常量 `PARENT_PROMOTED_MANUAL`;零迁移/零新 kind。
- 权限按 ① 末节落地:**项目内成员**(`requireMember`),与挂子(PATCH parentItemId)同口径;票面草稿的「editor+」未采用,已在 spec 标请复核。
- 前端:`useSubitems` 增 `detachTarget/confirmDetach`(DELETE → 重拉子条目 + reloadItem,失败走页内错误条);`SubitemsBlock` 行尾 LinkOff 按钮(aria-label `移出:编号`)+ 确认框(`data-testid="sub-detach-confirm"`,文案点明父变回普通条目需自行补时间线);`texts.item` 增 `subDetach/subDetachTitle/subDetachConfirm`;page 接线。
- 测试:集成 `ItemParentDetachApiTest` 3 例(清父但组籍/状态/排期/预估不变 + 留痕 old/new;幂等无痕;非池成员 403 不落库 + 不存在 404);前端 hook 2 例 + 组件 2 例。
- 验证:`gradle build` 绿;全量 `gradle integrationTest` 绿(9m48s);bootRun(test,8099)启动成功后即停;`npm test` 871 绿 / `tsc` / `prettier --check` / ratio 14.09 绿;`api-http-lint` 617 请求全分隔。
- 未做:未跑 e2e(手工验);未做父条目排期补偿(拍板 A)。