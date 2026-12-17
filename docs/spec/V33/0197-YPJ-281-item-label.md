# 0197 — YPJ-281 Item 标签(Label):item 的自由主题标记

> 探索票 YPJ-281 拍板(2026-11-30,用户原话):**label 与 requirement 无关、与实现无关,就是给 item 一个标记**;与 release/milestone(组)无关。用途实锤 = 检索(「想找测试那张票找不到」)、主题聚合(performance / monitoring / test tool / 一次性演示)。
> 本 spec = 实现票 **YPJ-320** 的设计;探索票 YPJ-281 拍板后关闭。**schema + 契约变更**(新表 + 新端点 + ItemDto 增字段),已在探索拍板中获批。

> **⚠ 词汇表修订(非架构破坏)**:`CONTEXT.md` Attribute 条写「_避免_:Label/Skill 作为独立实体」。本设计**词表不新建**(Label = `AttributeDefinition(kind=label)`,既有 13 条),只新增 item 侧附着表 `item_label`,与 `requirement`(能力需求,进引擎)/`item_attribute`(custom 键值)并列。ADR-0003「统一属性」不动;`domain` 模块零改动(标签不进匹配)。CONTEXT.md 需补一行 Label 定义(§⑥)。

## ① 需求

### 目的与范围

**现状实锤(动工前勘察,prod 只读)**

- 词表 `GET /api/attributes` 44 条:skill 31 / **label 13**(`api web cli backend workflow spec team member assignment yangzhou english self-improvement JCW-92`)——label 概念与词表**已存在**,但 item 侧唯一挂接入口是 `PUT /items/{id}/requirements`(presence 需求)。
- 挂上即进引擎:`FeasibilityService:143` 把每条 requirement 当 `domain.Requirement` → 全体成员都没有「测试」能力 → 张张 feasibility 出 gap。**语义错位导致 label 零使用**(309 张票仅 2 张有 requirement,且都是 skill)。
- `item_attribute`(key=value)只收 `kind=custom`(`ItemService:836`),不是 label 的家。
- 检索:`/search` 只搜标题;表格 `TableFilterBar` 只有 状态/负责人/优先级;看板 `Filter` 为单值枚举。**无任何按标签拉票的手段**。
- 看板卡已渲染 requirements chips(`BoardCard.tsx:220`);详情右栏(`ItemSidebar.tsx`)有 signals/时间/工时 段,无标签段(276 spec 明写「label 概念留位」)。

**目标**

1. item 可挂 0..n 个 label(名字来自 `kind=label` 词表);挂接**不进匹配引擎**。
2. 列表/详情/看板卡返回并显示 labels。
3. 表格视图按 label 过滤(多选 AND)并新增「标签」列(默认显示)——**表格是 label 的主战场**(用户 11-30:label 通常跨多个 sprint,用来拉出某类票做小结)。
4. 详情右栏可增删 label,支持就地新建 label。

**范围**:migration `V76` · `Repositories.kt`(+`ItemLabel` 实体 + repo)· `ItemService`(+`replaceLabels`、ItemDto 增 `labels`、list/get 批量装载)· `AttributeService.delete` 文案 · `ItemController`(+`PUT /items/{id}/labels`)· `api.http` · `entities.puml` · web:`types.ts` `ItemSidebar` `BoardCard` `TableFilterBar` `ItemsTable` `table/shared.ts`(COLUMN_DEFS) `table/page.tsx` `texts.ts` · 1 条 e2e。

**非目标**
**非目标**
- 看板按 label 过滤:用户 11-30 明确「label 主要在 table view 用,看板过滤大材小用」;不做,也不并入 277。
- 跨项目聚合 / `/search` 纳入 label:词表本就是 Workspace 级,同一 label 在各项目天然可用;工作区级聚合页价值低(单人多项目),不立票。
- 存量清洗(给 309 张票补 label):人工,不属本票。

### 术语

| 词 | 定义 |
|---|---|
| **Label** | item 上的主题标记,`kind=label` 词表条目的名字引用;无等级、无值、不进匹配引擎 |
| Requirement | item 的能力需求(`kind=skill` 属性 + 可选 minLevel),**进匹配引擎**;与本票 Label 是两个概念 |
| ItemAttribute | item 的 custom 键值字段;与 Label 无关 |

### 数据语义

```sql
item_label(
  id            bigint identity primary key,
  object_id     uuid not null unique,
  item_object_id        uuid not null references item(object_id),
  attribute_definition_object_id uuid not null references attribute_definition(object_id),
  created_at / updated_at / created_by / updated_by  -- 同 item_attribute
  unique (item_object_id, attribute_definition_object_id)
)
```

- 一 item 一 label 至多一行(uk 兜重);行序无关,读出按名字排序。
- item 软删(`deletedAt`)不动 `item_label`;与 requirement/attribute 同口径(回收站还原自带标签)。
- 词表删除引用防护:沿用 `AttributeService.delete` 的 FK `DataIntegrityViolation → 409` 路径,**不加 CASCADE**(FK 阻止删被引用词表,消息补「标签」)。
- **Label 不作为 Requirement**:`resolveRequirements` 对 `kind=label` 词表拒绝(400)。现状 label-kind requirement 使用 = 0(2 条存量皆 skill),无迁移。

### 分支真值表(后端)

| 场景 | 行为 |
|---|---|
| `PUT /items/{id}/labels {labels:["performance","test"]}`,两词皆在 `kind=label` 词表 | 替换成功,200 返回 `labels` 按名序 |
| 名字不在词表 | 400 `词表中没有标签:xxx(先建标签)` |
| 名字是词表但 `kind≠label`(如 `React` skill) | 400 `不是标签类词表:React` |
| `labels: []` | 清空,200 `labels: []` |
| 请求体重复名 | 去重后接受(与 requirement「只能出现一次」不同:标签无值,重复无歧义) |
| item 不存在 / 无权限 | 既有 404 / 403 路径 |
| `GET /projects/{key}/items` · `GET /items/{id}` · `POST /projects/{key}/items` | ItemDto 增 `labels: string[]`,无标签 = `[]` |
| `PUT /items/{id}/requirements` 带 label-kind 名 | **400** `标签类词表请走 /labels`(§⑥ 开放决策 1,默认开) |
| `DELETE /attributes/{id}` 被 item_label 引用 | 409 `属性仍被能力、需求、item 属性或标签引用,无法删除` |

### 分支真值表(前端:表格 label 过滤 × 现有过滤)

| label 多选 | 与 status/assignee/priority/搜索 的关系 | 结果 |
|---|---|---|
| 未选 | — | 不生效(与现状一致) |
| 选 1 个 `performance` | AND | 只显示带该标签的票 |
| 选 2 个 `performance`,`test` | AND | 同时带两标签的票 |
| 选项来源 | 当前项目 items 的 `labels` 并集(不去词表全拉),按名序 | 不选不请求 |
| 「标签」列 | `COLUMN_DEFS` 新增 `{id:"labels",label:"标签",visible:true}`,cell 渲染 chips;排序按名字串 join 后 localeCompare;搜索匹配标签名 | 旧持久化视图无 `labels` 键 → 回落 `c.visible`(shared.ts:269 既有逻辑) |
| 过滤后 0 行 | 既有「无数据」空态 | — |
| 视图持久化(YPJ-127) | **不持久化** label 过滤(与 status 等现状一致,刷新即清) | — |

### 详情右栏:状态×动作→行为

| 当前态 | 动作 | 行为 |
|---|---|---|
| 只读(未点「编辑」) | 点「编辑」 | chips 变可删(×),出现 Autocomplete 输入框;按钮变「保存」「取消」 |
| 编辑态 | 选已有标签 | 加 chip |
| 编辑态 | 输入新名 + Enter | 前端先 `POST /api/attributes {name, kind:"label"}`(已存在则 409 → 当作已存在继续)→ 加 chip |
| 编辑态 | 点「保存」 | `PUT /items/{id}/labels` 全量;成功后 item.labels 刷新,退出编辑态;失败 toast 留在编辑态 |
| 编辑态 | 点「取消」/ Esc | 丢弃改动,退出编辑态 |
| 编辑态 | 切换到其它 item | 不保存(与右栏其它即时保存控件不同:标签是**批量提交**,避免每加一个 chip 一次 PUT) |
| 权限 viewer(只读) | — | 「编辑」按钮不渲染 |

### 页面示意图(ASCII)

```text
详情右栏 ItemSidebar(signals 段之后、时间之前)          表格 TableFilterBar(优先级之后)
┌──────────────────────────────┐                   ┌────┐┌──────┐┌────┐┌────────────┐┌──────┐
│ 信号  ● 超期 ○ 临期 ○ 阻塞   │                   │搜索││状态  ││负责││优先级      ││标签 ▾│
│ 标签                   [编辑] │                   └────┘└──────┘└────┘└────────────┘└──────┘
│ [performance] [test]          │                                          选项 = 项目内 labels 并集
│ 时间 …                        │                                          选中显示 chip,AND
└──────────────────────────────┘
编辑态:
│ 标签            [保存] [取消] │
│ [performance ×] [test ×]      │
│ [ 输入标签名,回车新建        ▾]│
```

看板卡 chips 行:requirements chips 之后追加 label chips(同尺寸,`variant="outlined"`,颜色 `default` 与 requirements 的 `primary` 区分)。

## ② 详细设计(代码级)

### 后端

```text
V76__item_label.sql
  create table item_label (...)  -- §数据语义;命名约束 uk_item_label_item_attr / fk_item_label_item / fk_item_label_attr
  -- 与 item_attribute 同列集(含 created_by/updated_by,查 V40 后照抄)

persistence/Entities.kt
  data class ItemLabel(id, objectId=UUID.randomUUID(), itemObjectId, attributeDefinitionObjectId, createdAt, updatedAt, createdBy, updatedBy)

persistence/repository/Repositories.kt
  interface ItemLabelRepository : CrudRepository<ItemLabel, Long> {
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemLabel>
    fun deleteByItemObjectId(itemObjectId: UUID)
  }

api/business/item/ItemService.kt
  ItemDto + labels: List<String> = emptyList()                  // 名字序;create/list/get 三处 toDto 带上
  list(): itemLabels.findByItemObjectIdIn(visible ids) 一次批查,与 itemAttributes 同段(L441)
  replaceAttributes 同侧新增 replaceLabels(itemId, names: List<String>)
    resolveLabels(workspaceObjectId, names): distinct → definitions.findByName → 不存在 400 / kind!=label 400
    itemLabels.deleteByItemObjectId → 逐条 save → activity 记 "标签: a; b"(同 attributes 的 summary 格式)
  resolveRequirements(): 加 kind=="label" → 400(开放决策 1)

api/business/item/ItemController.kt
  @PutMapping("/items/{itemId}/labels")  fun replaceLabels(itemId, @RequestBody ReplaceLabelsRequest(labels: List<String>))
  // 请求形状对齐 PUT /requirements(数组体)还是 {labels:[...]}?——对齐 /requirements 的裸数组,少一层

AttributeService.delete: 409 文案补「或标签」
```

### 前端

```text
types.ts                      Item + labels: string[]
ItemSidebar.tsx               新段「标签」(signals 之后):Chip 列表 + 编辑态 Autocomplete(multiple, freeSolo)
                              选项 = 词表 kind=label(useBoardData 已拉 attributes?否则 GET /api/attributes 一次)
                              新建 = POST /api/attributes {name, kind:"label"},409 视为已存在
BoardCard.tsx                 requirements chips 后渲染 item.labels chips
TableFilterBar.tsx            + 多选 Select(aria-label="按标签过滤"),options = 项目 items labels 并集
ItemsTable.tsx                + labels 列 cell(chips);compareField 对数组字段 join 后比较
table/page.tsx                Filters + labels: string[];谓词 `!filters.labels.length || filters.labels.every(l => it.labels.includes(l))`
table/types.ts(shared)        Filters 增字段;view 持久化不写入 labels
texts.ts                      sidebar.labels / sidebar.labelPlaceholder / view.filterLabels(≤5 键)
e2e/label.spec.ts             1 条:建 label 词表 → 详情打标 → 看板卡 chip 可见 → 表格按标签过滤剩 1 行(打 8082/3002)
```

### 否决的备选

- **复用 requirement 表挂 label-kind,引擎忽略 label-kind**:省一张表,但 FeasibilityService 改引擎输入口径(已发布语义)且 requirement 带 minLevel 列语义不符;用户已明确「label 和 requirement 无关」→ 否决。
- **复用 item_attribute(value 存空串)**:违反「custom-only」既有契约,且 value 非空校验要开口子 → 否决。
- **后端 `GET /items?labels=` 过滤**:项目 items 已全量拉到前端(309 条),客户端过滤零成本;跨项目聚合另票时再加服务端参数 → 本票不做。
- **标签就地即时保存(每加一个 chip 一次 PUT)**:请求翻倍且部分失败态难表达;批量「保存」与 276 右栏即时保存风格不一致,**是有意的**(用户 11-30 认可)。
- **看板 label 过滤**:用户拍板不做(主战场是表格)。

## ③ 手工测试用例(dev 3001 + 8081;落档 manual-test-cases.md §YPJ-281)

- [ ] M-281-1 `POST /api/attributes {name:"performance",kind:"label"}` → 201;`PUT /items/{id}/labels ["performance","test"]` → 200 `labels:["performance","test"]`
- [ ] M-281-2 `PUT ... ["nope"]` → 400 文案含「先建标签」;`["React"]` → 400 「不是标签类词表」
- [ ] M-281-3 列表/详情返回 `labels`;看板卡显示两个 outlined chip;requirements chips 不变
- [ ] M-281-4 详情右栏:编辑 → 删 `test` → 输入 `monitoring` 回车(词表新建)→ 保存 → chips = performance, monitoring;刷新保持
- [ ] M-281-5 表格:标签过滤选 `performance` → 只剩打标票;再选 `monitoring`(AND)→ 行数 ≤ 前者;清空恢复
- [ ] M-281-6 `PUT /items/{id}/requirements [{attribute:"performance"}]` → 400(开放决策 1 若关则跳过)
- [ ] M-281-7 `DELETE /api/attributes/{performance}` → 409 文案含「标签」
- [ ] M-281-8 可行性页:打标票的 feasibility 不因标签变化(引擎零感知)

## ④ 验证清单

- [ ] `gradle ktlintFormat` · `gradle build` · `gradle integrationTest` 绿;集成测试新增 1 类 `ItemLabelApiTest`(extends AbstractApiTest;`cleanDatabase` 表清单加 `item_label` 两处)
- [ ] `api.http` §7 Item 增「整体替换 item 标签」块 + 列表/详情注释提 `labels`
- [ ] `entities.puml` 加 `class ItemLabel` + `Item "1" *-- "*" ItemLabel` / `ItemLabel "*" --> "1" AttributeDefinition : 标签(0197)`;`hide empty members` 顶部不动;不提交生成图
- [ ] `CONTEXT.md` 词汇表加 Label 条(§⑥)
- [ ] e2e `label.spec.ts` 1 条绿;`[auth]` 12 条总带上
- [ ] **停,等用户 build/debug 过** → PR

## ⑤ 实现票

- **YPJ-320**「Item 标签:item_label 表 + PUT /items/{id}/labels + 右栏编辑 + 看板卡 chip + 表格过滤」,V33,0.5 day,12-02,已挂本 spec。
- YPJ-281(本探索票):spec 过目后 Done(closeNote 指向实现票)。

## ⑥ 开放决策清单(2026-11-30 全部拍板,均取默认)

1. label-kind 词表不再允许挂 Requirement(400)——**开**(「label 和 requirement 完全无关」)。
2. 看板 label 过滤——**不做**。
3. 右栏标签批量「保存」——**是**。
4. `PUT /items/{id}/labels` 请求体 = 裸数组 `["a","b"]`(对齐 `/requirements`)——**是**。
5. 右栏回车就地新建 label——**做**。
6. 跨项目按标签拉票——**不立票**(词表 Workspace 级,跨项目天然可用;聚合页价值低)。

## As-built(2026-11-30,编码轮)

与设计一致;差异 4 条:

1. **请求体 `{"labels":[...]}` 而非裸数组**——决策 4 的事实前提错:`/requirements` 实际用 `ReplaceRequirementsRequest{requirements:[...]}` 包装体,按仓内惯例对齐。
2. **看板卡 requirements 是 caption 文本不是 chips**(勘察笔误);labels 渲染为 outlined chips 置于其后。
3. **标签过滤不置视图 dirty**(`onLabelsChange` 独立于 `setFilter`):标签不持久化进视图,套用视图时清空(`applyView` 置 `labels: []`),避免「另存视图」假脏。
4. 右栏「编辑」未做 viewer 隐藏——右栏其它编辑控件同样未按角色隐藏(后端 403 兜底),与现状一致。
6. 手测后补(用户 11-30 反馈):输入框 `openOnFocus` 点开即列已有标签(「已有标签最好是选的」);保存时把输入框残留文字一并收进(中文输入法回车是「上屏」,MUI 组合期间不处理回车 → 打完字直接保存原本会保存空);保存失败显示红字错误。逗号拆分/下拉按本项目在用排序/显式新建/词表删除 → YPJ-322。
5. 「标签」列置 `COLUMN_DEFS` **末尾**(设计写「负责人后」):插中间会挤开 view.spec「状态下移两次落到开始后」的列序断言;置尾则既有列序零变化、旧持久化视图经 normalizeOrder 补尾即可见。

附加落地:活动类型 `label_changed` 进 `ck_item_activity_kind` 白名单(V76)+ 前端活动文案;`LabelsSection` 带 `data-testid="labels-section"`(e2e 定位,右栏另有日期「保存」按钮);e2e 用例把两票拉进 active sprint(看板卡只渲染 sprint 成员)。

验证:单测 ItemServiceUnitTest 76/76(+4)· 集成 ItemLabelApiTest 2/2 · e2e 13/13(label.spec 1 + auth 12)· tsc 0 · prettier。
