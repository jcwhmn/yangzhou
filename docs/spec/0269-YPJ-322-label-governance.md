# spec 0269 — YPJ-322 标签输入与词表治理(逗号拆分 / 在用排序 / 显式新建 / 未使用标记)

> 票:YPJ-322(V36,In Progress)。需求源:YPJ-320 手测负面场景(2026-11-30)——`test1,abcd` 整串建成一个 label 且词表无处清理;Workspace 词表只增不减,下拉噪音膨胀。

## ① 需求(票面四点 + e2e)

1. **a 逗号拆分**:`LabelsSection` 保存时按 `,` `，` 拆分 + trim + 去空(`splitLabels` 纯函数,可单测)。
2. **b 下拉排序**:先列**本项目在用**的标签(按在用数降序),再列词表其余(字典序);输入匹配仍走全词表。
3. **c 显式新建**:freeSolo 直敲 Enter 不再顺手建词表外名字;输入不匹配时下拉出现唯一一项「+ 新建『xxx』」,点它才进 draft(词表落库仍由上行 `saveLabels` 在保存时 POST——组件不碰 API 的边界不变)。
4. **d 未使用标记**:`/attributes` 页 label 行显示「未使用」徽标(usage=0 时);删除按钮**已存在**(DELETE 未引用可删/被引用 409),本票不重复造。
5. e2e `label.spec.ts` 补逗号拆分 1 条。

### 非目标
词表 Workspace 级语义不变;不做跨项目聚合页;删除流程不动。

## ② 设计(代码级)

### b/d 共用的两个后端增量(契约变更,同步 `backend/script/api.http`)

- **新端点** `GET /api/projects/{key}/labels` → `[{ name, count }]`,按 count 降序、name 升序。落点:`ProjectController` + `ItemService`(labels 业务已在 item 切片);数据 = `ItemLabelRepository` 新增 **repository `@Query`**(join item 按 project 过滤,group by attribute_definition_object_id 计数;禁 JDBC client)。
- **AttributeDto 加 `usageCount: Long?`**(可空,只对 kind=label 填,其余 kind 恒 null):`AttributeService.list()` 里用同一张 `item_label` 表按 attribute_definition_object_id 分组计数(`@Query`)。加字段是**加法契约变更**,不破坏既有客户端。

### 前端

- `LabelsSection.tsx`:
  - `splitLabels(s: string): string[]`(导出,单测):按 `/[,，]/` 拆 + trim + filter(Boolean)。
  - `save()`:`[...draft, ...splitLabels(pending)]`;`onKeyDown` Enter 时 pending 含逗号 → preventDefault 并把 `splitLabels(pending)` 并入 draft(输入框留尾段),不含逗号且词表无此名 → preventDefault(强制走「+ 新建」)。
  - `filterOptions`:词表匹配项 + (pending 非空且词表无精确名时)追加哨兵 create 项,`renderOption` 显示 `+ 新建"pending"`;选中哨兵 → 把 trim 后的 pending 并入 draft。
  - 排序不改组件:词表由 page 传入前已排好(b 是**传入序**语义,组件不感知)。
- `page.tsx`:load() 并行多拉 `GET /api/projects/${key}/labels`,构造 counts map;`vocab` 排序 = 在用降序(在用在前)→ 其余字典序。
- `attributes/page.tsx`:label 行 `usageCount === 0` 时显示「未使用」Chip(非 label kind 不标)。

### 契约影响
- 新端点 1 个(`GET /api/projects/{key}/labels`);`AttributeDto` 加可空字段。均记入 `api.http`。

## ③ 用例矩阵

**前端单测**(LabelsSection.test.tsx 扩展 + splitLabels 纯函数):

| 动作 | 断言 |
|---|---|
| `splitLabels("a,b，c ")` | `["a","b","c"]` |
| 输入 `a,b` 点保存 | onSave 收到 `["a","b"]`(整串不落) |
| Enter 时 pending=`x,y` | x/y 直接进 draft,输入框留尾段 |
| Enter 时 pending=词表外的 `zz` | 不进 draft(拦下) |
| 输入 `zz`(词表外) | 下拉出现「+ 新建"zz"」且仅此一项 |
| 点「+ 新建"zz"」 | `zz` 进 draft |
| 点「+ 新建"zz"」再保存 | onSave 含 `zz`(词表落库归 saveLabels) |
| 词表已含 `zz` | 输入 `zz` 不出现「+ 新建」项 |

**后端集成测试**(controller/端点 → 集成;`@Query` 自定义 SQL → 集成):

| 动作 | 断言 |
|---|---|
| 项目 A 两 item 各挂 label,项目 B 挂另一 label | GET /api/projects/A/labels 只含 A 的,count 正确、序正确 |
| 空 item 的项目 | 空数组 |
| /api/attributes list,label 被引用 2 次 | usageCount=2;未被引用 label usageCount=0;非 label kind usageCount=null |

**e2e**(8082):`label.spec.ts` 补 1 条——编辑态输入 `e2e-a,e2e-b` 保存 → 两个 chip + 刷新持久。

## ④ As-built

- 后端:`ItemLabelRepository` 两个 `@Query` 聚合(`countAllByDefinition` 供 d;`countByProject` 供 b,join item 过滤 deleted_at);投影 `LabelUsageCount`。`GET /api/projects/{key}/labels` 落 ItemController/ItemService(requireMember 门);`AttributeDto.usageCount` 仅 kind=label 填。api.http 已同步两处。
- 前端:`splitLabels`/`sortVocabByUsage` 导出自 LabelsSection(组件不碰 API 边界不变);「+ 新建」用 filterOptions 哨兵 `__create__` + renderOption,选中进 draft、落库仍归 saveLabels。**关键实现实锤**:MUI freeSolo 的 Enter 提交不受 `preventDefault` 拦,但 respect **`event.defaultMuiPrevented = true`**(useAutocomplete.js L727-731,先调外部 onKeyDown 再查此开关)——词表外回车拦截靠它;逗号回车同门拆分进 draft。曾试去掉 freeSolo 靠非 freeSolo 语义,但 blur 会重置 inputValue 弄丢 pending,放弃。
- 测试:前端单测 14(旧 LB1-6 保留,新 LG0-6 + sortVocabByUsage 1);后端集成 3(`projectLabels` 2 + `attributesListUsageCount` 1,均 @Nested);e2e 改 1(原「回车就地新建」改为显式「+ 新建」路径——这正是本票要禁的旧行为)新增 1(逗号拆分)。vitest 884 绿;ratio 13.91≥8;format/tsc 绿;playwright label.spec 14 例全绿(8082)。
- 矩阵偏差:句柄级——「词表含该名不出新建项」在 LG6 验证;AttributeServiceUnitTest 因构造函数加参同步注入 mock(无新分支单测,list() 分支由集成实锤)。
