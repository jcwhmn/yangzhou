# 0349 — YPJ-583 成员页能力等级批量取(16 条 → 1 条)

> 2026-12-19 立项。同批「请求数」系列:0344(详情页 20+→4)、0347 邻近、0348(582,sprint 页)。
> 触发:用户 prod 3000 Network 截图,成员管理页首屏 `capabilities` 被拉 **16 次**(= 成员数)。

## 1. 目的与范围

成员管理页首屏「读能力等级」从 **N 条(每个成员一条)** 降到 **1 条**。

- 范围内:新增一个**只读**批量端点(含 admin 守卫)+ 前端 `app/members/page.tsx` 改用它。
- 非范围:不改 `GET /api/members/{id}/capabilities`(单成员读写路径照旧,第三人仍用它做行级读写);不改写路径(`PUT/DELETE capabilities`);不在 `GET /api/members` 里内联(那会改既有响应形状,且 list 的调用方不止成员页)。

## 2. 术语

- **批量能力目录**:workspace 全部成员的 `(memberId, attribute, level)` 三元组,一次读回。
- **level**:1–4 的能力自评刻度;`null` = 该属性只登记 presence、未评级。

## 3. 现状实锤(2026-12-19 读码)

- 前端 `web/app/members/page.tsx` 的 `load()`:并发 4 条(`/api/members`、`/api/teams`、`/api/attributes`、`/api/projects`)+ 对 `ms.map(...)` 逐个 `GET /api/members/{memberId}/capabilities` fan-out → **1 + N 条**(N=16 → 16 条)。原注释「虚拟成员页数量个位数,可接受」前提已破。
- 后端 `MemberController.listCapabilities` → `CapabilityService.listFor(member)`:每成员一条 `findByMemberObjectId` + 每次 `definitionNames()` 重读全部属性定义。
- 守卫:单成员能力读 = 本人 ∨ admin ∨ 池交集 editor(`requireSelfOrPoolEditor`,spec 0284 §3.2.3 / YPJ-444)。

## 4. 设计

### 4.1 契约(additive)

```http
GET /api/members/capabilities
→ 200 [{ "memberId": "<uuid>", "attribute": "<属性名>", "level": 1|null }]
```

- 语义:workspace 内**全部成员**的能力记录铺平;未登记的组合不出现(与单成员端点同:前端本来就按「有记录才有等级」组 map)。
- **守卫 = admin only**(`AdminGuard.requireAdmin()`)。理由:批量端点读的是**跨全部成员**的能力面,宽于单成员端点的「本人/池交集」;成员管理页本身也是 admin 页(`useMe().admin` 守卫),窄门不损失能力,且不放宽数据面。
  - 明确说明:这比 `GET /api/members`(editor-anywhere)更窄;若将来有 editor 需要的用法,另立票放宽。
- 排序不承诺(前端按 memberId+attribute 组 Map);**同成员同属性至多一条**(DB 唯一约束保证)。

### 4.2 实现要点

- `Repositories.kt`:`CapabilityRepository` 增 `findAllByMemberObjectIdIn(memberObjectIds: Collection<UUID>): List<Capability>`(1 次查询;不新增 JDBC,禁止 JdbcTemplate)。
- `CapabilityService.listAllFor(workspaceMemberIds)`:一次 `definitionNames()` + 一次上面的批量查询 → 铺平 DTO。attribute 名查不到时沿用现有 `"?"` 占位(与 `listFor` 一致,不引入新语义)。
- 成员集合来源:`memberService.list()`(已按 workspace 过滤)取 memberId;空则直接返回空表(不发查询)。
- 响应 DTO 与单成员 DTO 不同(多 `memberId`):新 data class `BulkCapabilityDto(memberId, attribute, level)`,不复用 `CapabilityDto`(避免给单成员端点凭空加字段)。

### 4.3 前端

`load()` 里 `Promise.all` 的第 5 项改成一条 `GET /api/members/capabilities`;map 组装逻辑不变(memberId → (attr → level))。请求数:4 + 1 = **5**,与成员数无关。

## 5. 验收

- [ ] 成员页首屏 `capabilities` 类请求 = **1 条**(改前 N 条),且上述端点符合 4.1 契约。
- [ ] 能力格子显示 + STAR 等级点选 + 移除 行为与现状一致(仍走单成员 PUT/DELETE)。
- [ ] 非 admin 访问新端点 = **403**,且成员页仍不发任何 admin API。
- [ ] `backend/script/api.http` 补新端点例子(admin 200 / 非 admin 403)。
- [ ] 后端:集成测试覆盖「多成员多属性一次取回 + 顺序无关 + 空表」与 admin 守卫(`MemberCapabilitiesBatchApiTest`)。
  - **前端不新增单测(As-built 说明)**:改动是 `page.tsx`(纪律归 e2e,不硬造单测)+ 3 行 Map 组装,`npm test` 现有 members 页覆盖不变;条数断言本身是 Network 观测量,落票面 manual test。
- [ ] tsc / prettier / npm test / unit-ratio / gradle build + integrationTest 全绿。

## 6. 开放决策(已按现有惯例取值,请复核)

1. **守卫取 admin only**(见 4.1 理由)。若认为应沿用单成员口径(self ∨ admin ∨ 池 editor),则批量端点会向池 editor 泄露池外成员能力 → 需先拍板。
2. **返回铺平数组**(而非 `memberId → [...]` 嵌套 Map):与现有单成员端点形状同构,前端组 Map 的代码几乎不变;若将来要按成员分页,再改。
3. **不在 `GET /api/members` 内联**:避免改既有响应形状(多调用方,e2e 断言按字段严格比较)。
