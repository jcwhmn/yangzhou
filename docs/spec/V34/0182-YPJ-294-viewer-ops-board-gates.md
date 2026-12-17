# spec 0182 — YPJ-294 viewer 作业语义与看板/归置门(S4)

> 主 spec:`docs/spec/0177` §2 行 9-15/§5 末条 + 决策 R7/C4;切片总纲:`docs/spec/0180`(§非目标 S4 清单)。依赖 S3(守卫/可见性已合,#277/#278/#279)。

## ① 需求(票面 + 0180 欠账)

1. **item 级操作门接线**:item CRUD/评论/工时/依赖/清单/附件/看板列间移动全挂 requireMember(行 9/10/12/13,R7 viewer=可作业)。
2. **item 删除门**:requireEditor(行 11,C4 破坏性;viewer/池成员 403)。含回收站 restore/purge(行 11 延伸,见开放决策 3)。
3. **viewer 建 item 去向强制**(行 9,R7):
   - 池成员∪viewer 行(非 editor 非 admin)创建请求携带 `sprintId` → 403;
   - 建成直落看板:复用拉入语义(S0 无组项目置 onBoard 标记;有组项目挂最早 active sprint,无则最早 planned 并激活);
   - 无 active/planned sprint 可挂 → 409「无 active/planned sprint 可挂,请先创建 sprint」(与 boardMembership 同文案同事务回滚)。
4. **归置门**:PUT `/items/{itemId}/board-membership`(拉入/退回,行 14)与 `/items/{itemId}/group-membership`(归组,行 15)与 `/items/{itemId}/release-membership`(归置)挂 requireEditor(现状全无门)。
5. **项目数据读门全量**(0180 §非目标):项目作用域全部 GET(items 单条/列表、board、backlog、groups 系、releases 系、milestones 读、workflow transitions/statuses 读、item-types 读、group-types 读、gantt/export.xlsx、time-summary/time-report、activity/comments/time-entries/dependencies/checklist/attachments 读)挂 requireMember(行 6/7 可见性:池∪角色∪admin 可读;池外 404/403 同直访口径)。
6. milestone 写门 S3-a 已落(GET 两端点本票补);api.http 新 §26。

## ② 设计

### 2.1 门挂点(随 S3 既有惯例)

- **key 在路径**(`/projects/{key}/items`、`/projects/{key}/board-order/*`、time-summary/report):Controller 一行 `projectGuard.requireMember(key)`(S3 先例:ProjectController/MemberController)。
- **只有 itemId/entryId**(item 单条系、comments、time-entries、dependencies、checklist、attachments、recycle-bin、`/items/{itemId}/group|board|release-membership`):Service 内 item→project 解析后 `projectGuard.requireMember(item.projectObjectId)` / `requireEditor`;各 service 构造器 +`projectGuard`(单测构造器同步,MemberServiceUnitTest 先例)。
- 删除/归置(editor 门)同理 service 内挂(item→project 解析属 service)。

### 2.2 viewer 去向强制(核心增量,ItemService.create)

```text
create(key, ..., sprintId):
  requireMember(key)                       # 也可 controller 挂;本分支业务判定需角色,挂 service
  project = resolve(key) 404
  if !projectGuard.isEditor(project):      # 新增查询方法:editor∨admin=true(兜底单缝纪律,判定仍在守卫内)
      sprintId != null → 403「viewer/池成员建 item 仅看板去向,归置由 editor 评审」(行 9/R7)
  item = 既有 create 流程(sprintId 原样传;非 viewer 路径零变更)
  if !isEditor:
      itemGroupService.boardMembership(item.objectId, onBoard=true)   # 直落;join 同事务,409 即整体回滚
```

- **拉入语义零复制**:直接调 `ItemGroupService.boardMembership`(0099/0117 生产语义:S0 置标记/有组挂 active→planned 激活→409+排期守卫 applySprintPullSchedule)。
- `statusItemId`/`parentItemId` 对 viewer 不限制(列选择=item 作业权行 13;挂 Epic 矩阵无限制行)。
- admin/editor 路径零行为变更。

### ⚠️ 架构注记(显要标注,非混排)

- **首次引入 `@Lazy`**:ItemService → ItemGroupService 为新依赖,而 ItemGroupService 已依赖 ItemService(applySprintPullSchedule/get),构造器互注入成环;在 ItemService 侧该参数加 `@Lazy` 破环(Spring 标准手法,代码库首例)。备选方案「提取 BoardPullService + 迁移 applySprintPullSchedule」约百行重构,0.5d 票不值;若后续再出现同向依赖,升级为抽件。
- **`ProjectGuard.isEditor`** 新增公共查询(editor∨admin;admin 兜底仍只在守卫内,R7 单缝纪律不破——业务代码只问布尔,不散落 admin 判断)。

### 2.3 读门口径

- requireMember = 池行∪角色行∪admin(守卫既有);直访口径(S3 #278 既有):项目不存在 404(NotFound 先行)、存在但无权 403。
- 回收站 list(全局路径无 project):挂 requireAdmin?矩阵无行——**现状不动**(仅记开放决策 3),本票只接 restore/purge 的 editor 门(service 内 item→project)。

## ③ 手工测试用例(api.http §26,用户 build/debug 阶段执行;环境 8082)

1. viewer(节内自建项目+入池+setRole viewer)建 item 无归属 → 201;响应=直落(onBoard/挂最早 active sprint);出现在看板
2. viewer 建 item 带 sprintId → 403;editor 同请求 → 201(对照,任意去向)
3. viewer 有组无 sprint 项目建 item → 409;editor 建 backlog item 正常(退化不波及)
4. viewer 编辑/PATCH/状态迁移/评论/工时/列间移动(board-order/move)→ 200;viewer 删 item → 403,editor 删 → 200
5. viewer board-membership 拉入 → 403;editor 拉入/退回 → 200
6. viewer group-membership(归 sprint)→ 403;editor 归置 → 200;viewer release-membership → 403
7. 池成员读 board/backlog/gantt → 200;池外用户读 items → 404;全链路:viewer 建号直落→editor 归置 sprint(验收 2)
8. 清场:删项目删账号,全文件可重复跑

> 手测落档豁免:纯 API 票、web 零改动,主路径由 api.http §26 + 集成测试覆盖(2026-11-22 例外条款,理由随 PR)。

## 验收

- [x] `gradle build` + `integrationTest` 双绿(行 9-15 全分支+读门抽样;用户环境确认 2026-11-29「所有测试全部过了」)
- [x] viewer 建 item→看板直落→editor 归置 全链路测试(集成,ItemOpsAuthzApiTest 9 用例全绿)
- [x] api.http §26 全绿(8082);全文件 CLI 复刻 **496 请求 0 失败**(agent 侧 2026-11-29)
- [x] **本文档经用户 review 通过(2026-11-29 "已阅 go",开放决策 4 条随批)**

## As-built 注记(2026-11-29,随 PR)

- 门挂点实况:key 在路径 → Controller 级(Item/ItemGroup/Time/Release/Milestone/Workflow/ItemType/Project 八控制器);itemId/entryId 解析 → Service 级(Item/Comment/Time/Dependency/Checklist/Attachment/ItemGroup/Release 八服务);守卫单缝纪律不破(admin 兑底仅在守卫内)。
- **拉入语义拆门**:`ItemGroupService.boardMembership`(行 14 editor 门)与 `boardMembershipInternal`(无门核心)拆分——viewer 直落调无门核心,语义零复制;同事务,无 sprint 可挂 409 整体回滚(开放决策 1 实测验证,S4Y 有类型无组)。
- `ProjectGuard.isEditor(project)` 新增查询(editor∨admin);`@Lazy` 破 ItemService→ItemGroupService 构造环(代码库首例,仅此一处)。
- 读门口径实测:池成员(viewer/池角色)200;池外存在项目无权 **403**(直访口径,NotFound 先行——S3 #278 既有语义,非 404)。
- ProjectAuthzApiTest 池成员建号用例补种 sprint 组(直落语义后建号必入看板,fixture 对齐)。
- 单测:ItemServiceUnitTest +CreateDestination 3 用例(viewer 403/直落 verify/editor 不触发);七个既有单测构造器同步 projectGuard(relaxed);api.http 新 §26(43 请求,节内自含含清场;S4Y 需显式补种组类型,否则 S0 通道不触发 409——已注记在节首)。

## 开放决策(已拍板,2026-11-29 "go")

1. **直落 409**:有组项目无 active/planned sprint 时 viewer 建 item → 409(严格读 R7「仅看板去向」+ 与 boardMembership 同语义)。备选:退化入 backlog(破 R7 不采用)。**若嫌 UX 硬请拍板改退化**。
2. **board-order/apply(整列重排)按行 13 requireMember**:看板作业松读;若认为重排=归置( editor)请改 E。
3. **矩阵无行端点的松读**:comment DELETE、attachment DELETE、recycle restore/purge 均 requireMember∨requireEditor(松/延伸读),未发明作者-only 语义;recycle-bin list 维持现状无门。请复核或明示接受。
4. 读门=requireMember(池∪角色∪admin),池外 404 先行;与 S3 直访口径一致。

## 非目标

- dashboard/search/favorite/view/candidate/feasibility/metrics/standup/notification 跨项目派生读(矩阵无行);`PATCH /projects/{key}/settings` 与 deletion-preview(0180 已标「归类待定/CLI 链路」,维持未接线);web 全部(S5/S6/S7);attribute 词表(S3-b 已落)。
