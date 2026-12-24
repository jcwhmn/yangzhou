# 0421 — 表格视图:列数据来源与可配置查询面

> status: draft(待用户过目拍板 §12 开放决策) · item: YPJ-654 · date: 2026-12-24
> 覆盖票:YPJ-130(分页下后端)、YPJ-129(日期区间筛选)、YPJ-126(表内搜索)
> 设计草案来源:`D:\obsidian\projects\yangzhou\2026-12-24-表格列数据来源与服务端查询设计(YPJ-129-130).md`

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 表格页(搜索条 / 筛选栏 / 列头排序 / 分页器 / 列配置 / 视图下拉);API `POST /items/query`、`GET /table/columns`;CLI 暂不接(无表格视图);Excel 导出不变(全量口径,不吃表格查询) |
| 数据面 | schema **零变更**(T1–T7);T8 可能新增索引与 `item_table_stat` 物化统计表;`project_view.filters/columns/sort` **内容形状升级**(列类型不变);配置注册表以资源文件 + 项目级覆盖存储 |
| 视图 | 表格页整页行为变化;看板 / 甘特 / 侧栏 / 详情 / 回收站 / 里程碑页**不变**(仍走 `/items` 全量端点) |
| 可观测面 | 读操作不留活动日志(与现状一致);新增慢查询 warn 日志(> 阈值);新增配置校验失败日志(启动期)与查询校验失败 400(请求期,不静默) |
| 反向操作 | 视图删除/改名校验;列配置回退默认;属性定义改名/删除后的动态列退化;数据写入后当前页与 total 的一致性(见 §7.3) |

**架构破坏标注(必须显要)**:本设计把「列表查询」的权威从浏览器搬到服务端,并把列取值收敛到**配置注册表**。这**修订**了 spec 0091 的已发布决策(「服务端分页/排序:数据量不需要,若未来项目过万再议」)。需 ADR(`docs/adr/0005-table-query.md`)记录并引用本 spec;未落 ADR 不得开工实现。

---

## 1. 目的与范围

### 1.1 要解决的问题(实锤)

现状(`web/app/p/[key]/table/page.tsx`):

```text
GET /api/projects/{key}/items          // 全量装配好的 ItemDto,后端零分页
  → matches(query)                     // 8 个来源字段的子串匹配(前端)
  → filters(status/assignee/priority/labels)
  → compareField 多键排序(getters 逐个列硬编码)
  → slice(page*size)                   // 前端分页
```

三处硬耦合使这三张票必须是同一件事:

| 耦合 | 机理 | 后果 |
|---|---|---|
| 分页 × 搜索 | 分页下后端后,`matches()` 只能看到当前页 | 搜索"看不见的结果" |
| 分页 × 统计列 | 工时/清单完成率/子项数不在 item 行上 | 先分页后求和 = 列值错、排序键不可比、每页行数不齐 |
| 分页 × 排序语义 | 排序机器是逐列 `getters` 函数 + null 恒最后 + 多键 | 下推后必须逐字复刻,否则列序肉眼变化 |

另有分页正确性前提:**排序键不唯一时 OFFSET 分页跨页会重复/丢行**(Postgres 不保证同值行次序稳定)。

**列语义现在散在三处**:前端 `COLUMN_DEFS`+`getters`、后端 `ItemDto` 装配、`ExcelExportService` 手写列。这正是"硬编码"的病灶。

### 1.2 范围(做什么)

1. **列注册表**:所有列(含统计列、动态属性列)以**配置**描述:来源、类型、排序键、可筛选能力、显示格式、统计口径、执行方式。
2. **查询 IR**(类 JQL 的 AST):筛选 + 排序 + 分页 + 查询词,序列化为 JSON 存视图;**不存 SQL 文本**。
3. **服务端查询面**:`POST /projects/{key}/items/query` 返回当页行 + total + 列元数据;旧 `/items` 保留。
4. **执行器分层**:内存执行(语义保真)与 SQL 白名单执行(性能)由**配置**决定路径,同一语义。
5. **统计/计算/派生列**口径统一定义(工时、清单完成率、子项数、评论数、生命周期时刻、blocked、预估换算、可行性)。
6. **日期区间与快捷过滤**(YPJ-129 全部)、搜索下推(YPJ-126)。
7. **配置化的前端渲染**(按 format kind 分派,不按列 id 分支)。

### 1.3 非目标

- 不做 description 全文检索引擎(乱序/分词/相关度);搜索仍为子串匹配(§7.1)。
- 不做跨项目/跨工作区查询(单项目,与现状一致)。
- 不做列级权限 / 行级权限。
- 不做深链 URL 同步、不做导出"当前筛选视图"(另有票再议)。
- 不做用户自定义**计算列**公式编辑器(属性列属于既有 EAV,非本设计新增能力)。
- 本期不含实现代码;实现按 §9 拆片。

### 1.4 「零硬编码」的定义与判据(本设计的硬约束)

**定义**:列的行为(叫什么、从哪取、怎么排、怎么筛、怎么显示、怎么统计)只能来自**配置数据**;代码只按**种类/类型**分派。

| 允许的代码分派 | 禁止的代码分派(判为硬编码) |
|---|---|
| 按 `column.source`(ENTITY/BIND/MULTI/DERIVED/STAT/COMPUTED/ATTRIBUTE)选执行策略 | `when (id) { "timesheet" -> … }` |
| 按 `column.type`(TEXT/NUMBER/DATE/…) 做比较/格式化 | `id == "dueDate"` 之类的条件分支 |
| 按 `format.kind`(text/number/date/duration/bool-chip/labels/attr…) 选渲染器 | 代码里写列显示名、单位、后缀 |
| 按 `sort.kind`(natural-text/text-icu/enum-rank/number/date/bool/duration) 选比较器 | 每列一条比较函数 |
| 按 `agg.fn`(sum/count/avg/min/max) + 声明式 join 描述装配 SQL | 统计 SQL 里写死表名/列名 |
| 按 `filter.kind` + `optionsSource` 生成筛选控件 | 筛选字段白名单字面量 |
| 按配置 `unitHours`(项目级)做单位换算 | 代码里 `1d=8h / 1w=40h` 常数 |

**四层配置(可信度分级,安全边界)**

| 层 | 存在哪 | 谁能改 | 可含内容 |
|---|---|---|---|
| L1 系统列注册表 | 仓库资源文件(JSON),code review | 开发者(经 PR) | 列 id/来源/类型/**SQL 绑定片段**/统计描述/格式 |
| L2 项目级覆盖 | `project_settings` JSON(DB) | 项目 admin | 列可见性/顺序、显示名覆盖、单位换算 `unitHours`、统计公式口径覆盖(仅枚举内) |
| L3 视图级 | `project_view.{filters,columns,sort,query}` | 项目成员 | 选哪些列、筛什么值、按什么排、查询词 |
| L4 用户级偏好 | localStorage | 本人 | 上次选中的视图、页大小、临时列序 |

- **SQL 绑定片段只允许出现在 L1**(code review 把关);L2/L3/L4 **永不拼 SQL**,只允许"列 id + 操作符 + 值"。
- 这条边界是"可配置"和"注入"的分水岭,写死在本设计里。

**机械检查(验收,见 §10)**:

1. **合成列测试**:测试里注册一个代码中从未出现的列 `__synthetic`(来源 STAT + 自定义聚合),用它跑"筛选 → 排序 → 分页 → 渲染"全链路;不通过 = 仍有硬编码。
2. **字面量扫描**:查询/执行/渲染包内禁止出现内置列 id 字面量(`rg '"(timesheet|dueDate|assignee)"'`)。
3. **注册表完整性单测**:每列必须声明 source/type/sort/filter/format;缺一即启动失败。

---

## 2. 术语

| 术语 | 含义 |
|---|---|
| **列(Column)** | 表格中一个可显示、可排序、可筛选的字段,由配置描述;不等于 DB 列 |
| **来源(Source)** | 列值的物理出处:行内字段 / 关联单值 / 多值关联 / 派生 / 统计 / 计算 / EAV |
| **排序键(SortKey)** | 列在排序时的取值表达式,由配置声明(可能≠显示值) |
| **IR / 查询 AST** | 视图查询的中间表示(筛选树 + 排序列表 + 分页 + 查询词);可序列化、可校验、可编译 |
| **视图(View)** | 命名的列集合 + 筛选 + 排序 + 查询词 + 展示参数;可保存/切换/删除 |
| **执行路径(Path)** | 内存执行(MEMORY)或 SQL 白名单执行(SQL);由列的配置决定 |
| **统计列(Stat)** | 值来自聚合(工时合计、清单完成率、子项数…),须在分页前结算 |
| **读模型(ReadModel)** | 把统计值物化成 item 上的列(同事务更新),用于可索引排序 |
| **双跑比对** | 旧前端 pipeline 与新端点对同一查询,逐行比对 objectId 序列与 total |

---

## 3. 用户故事

| # | 故事 | 验收要点 |
|---|---|---|
| U1 | 作为项目成员,我按日期区间筛出"本月开始/截止的票" | 开区间/闭区间/单端/null 行策略(§7.1) |
| U2 | 作为项目成员,我按工时降序排,并翻到第 3 页 | 排序键=统计值,页内行数恒定,total 正确,无重复行 |
| U3 | 作为项目成员,我在搜索条里输入任意词,筛选与排序同时生效 | 8 源子串语义不变,结果跨页正确 |
| U4 | 作为项目成员,我保存一套"我的视图",明天打开还在 | IR 落库,列序/可见性/排序/筛选/查询词全恢复 |
| U5 | 作为项目 admin,我给全项目约定 `1 天 = 6 小时` | 预估列排序与显示随之变化,不改代码 |
| U6 | 作为开发者,我新增一个"评论数"列 | 只加一条配置 + 一条统计描述,零查询代码改动(合成列测试为证) |
| U7 | 作为项目成员,我按属性"难度"升序排 | 动态列,leveled 数值序,无值排最后 |

---

## 4. 数据语义

### 4.1 来源分类(六类 + EAV)

| 类 | 语义 | 取法 | 排序 | 筛选 | 执行 |
|---|---|---|---|---|---|
| `ENTITY` | item 表行内字段 | 直接投影 | 列类型比较器 | 支持(type 决定控件) | SQL 可 |
| `BIND` | 1:1 关联单值 | join(status/member/group) | 显示值排序 | 支持(值域来自 `optionsSource`) | SQL 可 |
| `MULTI` | 1:N 取一个或多值 | 聚合/组合(标签、唯一 sprint) | 按 `multiSort`(首个 / 数量) | 支持(多选,AND/OR 可配) | SQL 可(agg join) |
| `DERIVED` | 由其它数据+时点推演 | blocked / overdue / dueSoon / 生命周期时刻 / container | 派生成品排序 | 支持(区间/布尔) | SQL 可(需传 now)或 MEMORY |
| `STAT` | 聚合统计 | SUM/COUNT/AVG/MIN/MAX | 数值序 | 支持数值区间 | SQL 可(MEMORY 兜底) |
| `COMPUTED` | 由多个原始值计算 | 预估小时(值×单位换算)、完成率、偏差 | 数值序 | 支持 | SQL 可(表达式)或 MEMORY |
| `ATTRIBUTE` | EAV 动态列 | 按定义名 pivot | leveled→数值,否则文本 | 支持(=、区间) | MEMORY(优先)/SQL pivot(可选) |

**分类的意义**:它决定"这条列能不能下 SQL、要不要进读模型、能不能作为排序键"——全部由配置承载,代码只按类分派。

### 4.2 列定义(配置项字段)

```jsonc
{
  "id": "timesheet",              // 稳定标识;视图/排序/筛选只认它
  "label": "工时",                 // 显示名;L2 可覆盖
  "source": "STAT",
  "type": "DURATION_MINUTES",     // 决定比较器/格式/默认筛选控件
  "visible": false,              // 默认可见性
  "sort": {
    "kind": "number",
    "nulls": "last",             // 恒为 last;字段存在是为显式化
    "sql": "ts.total_minutes"    // L1 专用;L2/L3 不可改
  },
  "filter": {
    "kinds": ["none"],           // 本列不支持筛选时显式声明,不靠缺省
    "optionsSource": null
  },
  "format": { "kind": "duration", "unit": "auto" },
  "agg": {                       // 仅 STAT/COMPUTED 需要;声明式,不是自由 SQL
    "fn": "sum",
    "edge": { "table": "time_entry", "key": "item_object_id", "value": "minutes",
              "running": { "normalizeTo": "now" } }
  },
  "exec": "sql",                 // sql | memory | auto(默认 auto:有 sql 绑定且无阻塞项则 sql)
  "needs": ["TIME_AGG"]          // 计划提示:本次查询要触发的 join/聚合
}
```

字段规约:

- `id` 全局唯一、小写、`[a-z0-9_]`;一旦发布不可改名(视图与排序引用它),改名需迁移。
- `type` 为封闭枚举(决定比较器/格式器/默认控件);新增类型 = 新增**能力**,需 ADR-lite 评审。
- `sort.null` 恒 `last`(与现状契约一致);即便无差也显式写,防未来"随方向翻转"。
- `format.kind` 为封闭枚举;渲染器注册表按 kind 分派(§6.6)。
- `agg` 只允许声明式的 `fn + edge`;不提供自由 SQL 文本入口(`sql` 片段仅 L1 且 code review)。
- `exec` 缺省 `auto`;`memory` 用于语义无法在 SQL 单点复刻的列(如引擎可行性、复杂派生)。

### 4.3 内置列注册表(L1,完整 16 列 + 统计扩展)

> 下表即 L1 配置的**内容**;实现时落 JSON 资源。**注意:代码里不会出现这些 id。**

| id | label | source | type | sort.kind | filter | agg / sql 要点 | exec |
|---|---|---|---|---|---|---|---|
| `number` | 编号 | ENTITY | NATURAL_TEXT | natural-number | text | `item.number` | sql |
| `title` | 标题 | ENTITY | TEXT | text-icu | text | `item.title` | sql |
| `priority` | 优先级 | ENTITY | ENUM | enum-rank(`P0<P1<P2<P3`) | single-select | `item.priority` | sql |
| `estimate` | 预估 | COMPUTED | NUMBER_HOURS | number | none | `estimateValue × unitHours[unit]`,unitHours 项目级 | sql(auto) |
| `timesheet` | 工时 | STAT | DURATION_MINUTES | number | none | `SUM(time_entry.minutes)`,计时中折到 now | sql |
| `status` | 状态 | BIND | ENUM | enum-rank(按 `status.position`) | single-select(optionsSource=status) | `status.name`,`status.position` | sql |
| `assignee` | 负责人 | BIND | TEXT | text-icu | single-select(+`__none__`) | `member.display_name` | sql |
| `startDate` | 开始 | ENTITY | DATETIME | datetime | date-range | `item.start_date` | sql |
| `dueDate` | 截止 | ENTITY | DATETIME | datetime | date-range + preset | `item.due_date` | sql |
| `startedAt` | 实际开始 | DERIVED | DATETIME | datetime | none | `MIN(history.enteredAt)` where 离开 START | memory(sql 可选) |
| `completedAt` | 实际完成 | DERIVED | DATETIME | datetime | none | `MIN(history.enteredAt)` where 进 FINAL | memory(sql 可选) |
| `overdue` | 超期 | DERIVED | BOOL | bool | preset | `due < now && statusType != FINAL` | sql(传 now) |
| `feasSignal` | 可行性 | DERIVED | ENUM | enum-rank(`GREEN<YELLOW<RED`) | none(可后加) | `item.feas_signal`(写时物化) | sql |
| `blocked` | 阻塞 | DERIVED | BOOL | bool | preset | `EXISTS(依赖 ∧ 前置 statusType != FINAL)` | sql |
| `sprint` | Sprint | MULTI | TEXT | text-icu | none | 唯一 level-1 sprint 名(现行 `latestSprint` 口径) | sql |
| `labels` | 标签 | MULTI | TEXT_LIST | multi(first) | multi-select(optionsSource=label,AND/OR 可配) | `string_agg(attr.name)`,字典序 | sql |
| `checklistRate` | 清单完成率 | STAT | PERCENT | number | none(P2) | `SUM(done)/COUNT(*)` | sql |
| `childCount` | 子项数 | STAT | NUMBER | number | none(P2) | `COUNT(child)` | sql |
| `commentCount` | 评论数 | STAT | NUMBER | number | none(P2) | `COUNT(comment)` | sql |
| `attr:<name>` | 动态 | ATTRIBUTE | 由定义决定(leveled→NUMBER) | number/text | =,range(P2) | EAV pivot | memory |

**动态属性列**不是注册表里的静态条目,而是请求时按"项目属性定义 + 视图选择的属性名"生成配置(运行期配置,依旧零代码分支)。

### 4.4 统计与计算列口径(必须逐条写死,否则两次实现必漂移)

| 列 | 口径 | 时点 | 空值 |
|---|---|---|---|
| `timesheet` | `Σ time_entry.minutes`;计时中(`ended_at IS NULL`)按 `now - started_at` 折算分钟 | 请求内单一 `now` | 无记录 = 0(非 null;现状一致) |
| `estimate` | `estimateValue × unitHours[unit]`;`unitHours` 来自 L2 项目设置(默认 hour=1/day=8/week=40,可改) | 静态 | 缺值 = null(排最后) |
| `checklistRate` | `done / total`;total=0 → null(不显示 0%) | 静态 | null |
| `childCount` | 未删除子项数(含终态) | 静态 | 0 |
| `commentCount` | 未删除评论数 | 静态 | 0 |
| `startedAt` | `status_history` 中首次"离开 START 型状态"的时刻(MIN) | 静态 | 从未 = null |
| `completedAt` | 首次"进入 FINAL 型状态"的时刻(MIN) | 静态 | 未完成 = null |
| `overdue` | `due != null ∧ now > due ∧ statusType != FINAL`(`isOverdue` 逐字) | 请求内单一 `now` | due 空 = false |
| `blocked` | 存在直接依赖,其目标未删除且 `statusType != FINAL`(`blockedSnapshot` 逐字) | 静态 | false |
| `feasSignal` | `item.feas_signal`,由可行性引擎写时物化;**读时不再重算** | 写时 | null |

**口径唯一性**:上表是唯一真相源;SQL 实现与内存实现都必须对同一行输入产出同一值(双跑比对取证)。

### 4.5 多值列语义

| 列 | 取什么 | 排序键 | 筛选 |
|---|---|---|---|
| `labels` | 全部标签名(字典序) | 配置 `multiSort=first`(默认,首个标签名)或 `count` | 多选;`combine=OR`(默认)或 `AND`(可配) |
| `sprint` | 唯一 level-1 sprint(现行 `latestSprint`);无 = null | 名 | 暂不支持 |
| `attr:<leveled>` | 单值(EAV 每 item 每定义一行;历史多行取最新) | 数值 | 区间 |

---

## 5. 查询 IR(类 JQL)

### 5.1 取舍:AST 为真相源,文本为可选面

| 方案 | 判定 |
|---|---|
| 存 SQL 文本 | ✗ 列改名/删除后视图成死文本;跨引擎不可迁;拼接注入面 |
| 存键值 map(现状 `Record<string,string\|null>`) | ✗ 装不下区间/树/多值/排序 |
| **存 AST(JSON)** | ✓ 可校验、可编译、可迁移、可解释;**本设计采用** |
| 文本语法(JQL 式) | 可选面,后加;AST ⇄ 文本 需 parser/printer 成对;对外暴露文本 = **不可逆契约**,须单独拍板 |

**排序语义编译在 IR 层**:null 位置、枚举 rank、多键、唯一 tiebreak —— 不在各调用方重写。

### 5.2 AST 结构

```jsonc
{
  "irVersion": 1,
  "where": {                            // 条件树,AND/OR/NOT 任意嵌套
    "op": "and",
    "children": [
      { "op": "eq",  "field": "status",   "value": "进行中" },
      { "op": "in",  "field": "labels",   "values": ["后端"], "combine": "or" },
      { "op": "range","field": "dueDate", "from": "2026-12-01", "toInclusive": "2026-12-31" },
      { "op": "preset","preset": "overdue" },
      { "op": "containsAll", "fields": null, "q": "甘特" }     // 查询词:与现状 8 源同义
    ]
  },
  "orderBy": [
    { "field": "timesheet", "dir": "desc" },
    { "field": "dueDate",   "dir": "asc" }
  ],
  "page": { "index": 0, "size": 50 },
  "attributeColumns": ["难度"]           // 动态列(可选)
}
```

**编译器恒定追加** `{ "field": "<唯一键>", "dir": "asc" }`(`number`)作为 tiebreak,出现在响应 `effectiveOrderBy` 里供前后端一致(前端不必猜)。

### 5.3 操作符封闭集(不开放任意 SQL 函数)

`and / or / not` · `eq / ne / in / notIn` · `range{from,toInclusive,toExclusive}` · `preset{overdue|dueSoon|blocked}` · `containsAll{q}` · `isEmpty / isNotEmpty`

- `containsAll` 的字段集合由**注册表**中 `search: {eligible: true}` 决定(现状 8 源),不写死在代码。
- `preset` 的语义由配置 `preset.def` 引用 §4.4 口径,不写死条件。
- 未注册字段 / 未声明支持的操作符 / 超过 `page.size` 上限 → **400 + 字段定位**,不静默降级。

### 5.4 存储与版本(视图)

`ProjectView.{filters,columns,sort,query}` 内容升级:

```jsonc
{
  "kind": "table",
  "irVersion": 1,
  "where": { … },
  "orderBy": [ … ],
  "columns": ["number","title","timesheet","labels"],  // 视图列集合与顺序
  "format": { "estimateUnitHours": {"hour":1,"day":8,"week":40} }  // 可选:视图级显示偏好(L3)
}
```

兼容:旧视图无 `kind`/无 `irVersion` → 读时按旧 key-value 形状**无损映射**成 AST(映射器是 L1 配置的一部分);写入一律新形状。**旧形状只读不写**,一次迁移后可下线映射器。

### 5.5 校验与错误契约

| 情况 | 行为 |
|---|---|
| 未知列 id | 400 `UNKNOWN_FIELD`,带 `field` 与候选 |
| 列未声明该操作符 | 400 `UNSUPPORTED_OPERATOR` |
| `page.size` > 上限(默认 200)/ < 1 | 400 `PAGE_SIZE_INVALID` |
| 日期格式非法/区间倒置 | 400 `INVALID_RANGE` |
| 未知 `preset` | 400 `UNKNOWN_PRESET` |
| 列配置启动期缺失必需字段 | 应用启动失败(不是降级),日志列出列 id + 缺项 |
| L2 覆盖非法(未知列 / 非法单位换算) | 保存期 400,存量脏数据启动期 warn 并忽略该项 |

---

## 6. 详细设计

### 6.1 组件分层

```text
① 列注册表(配置)           L1 资源 + L2 项目覆盖 + L4 用户偏好
       │  (启动校验 / 请求期合并)
② IR 校验与编译              AST → 校验(注册表) → 计划(effectiveOrderBy, needs, path)
       │
③ 执行器                    MEMORY:全量装配后内存 filter/sort/slice
                            SQL   :白名单查询取「页内 id + total」,再装配当页
       │
④ 装配                     既有 assemble(ctx) 复用:ItemDto 形状不变
       │
⑤ 响应                      rows + total + columns(元数据)+ effectiveOrderBy
       │
⑥ 前端渲染                  按 format.kind 分派渲染器;无列 id 分支
```

- **②③ 之间只有一份语义**(§4.4 + §7 真值表);SQL 路径与内存路径必须由双跑比对取证(§10)。
- `ItemDto` 形状**不变**(前端与其它消费方零改动风险);只新增端点与列元数据。

### 6.2 配置加载与校验

- **启动**:加载 L1 资源 → 校验(§5.5 缺项)→ 构建不可变注册表;失败即启动失败(fail-fast,禁"缺列就跳过")。
- **请求期**:L1 ∪ L2 项目覆盖 → 合并出有效注册表(只算一次,项目级缓存,写路径 bump 版本)。
- **L2 编辑入口**:项目设置新增"表格列"页(可见性/顺序/显示名/单位换算/统计口径枚举选择);写入前校验 + 保存无脏数据。
- **不提供**:任意 SQL/公式输入框。

### 6.3 执行器二路与选择规则

```text
path =
  if (请求引用的所有列 exec == sql && 无 ATTRIBUTE 动态列 && 无 memory-only 派生)
     → SQL
  else if (列数 ≤ 阈值 && 项目 item 数 ≤ 阈值)
     → MEMORY
  else
     → SQL(对可 SQL 化的列),不可 SQL 化的列在**当页装配**后做二级排序? ✗ 禁止
```

**最后一条必须禁止**:混合排序在"页内二次排序"会破坏语义(页内重排 ≠ 全局序)。规则定死:

- 排序键含任一 `exec=memory` 列 → **整请求走 MEMORY**(牺牲性能保正确);
- 全部可 SQL → SQL 路径,排序/分页全下推;
- 阈值(`itemCount`, `columnCount`)来自 L1 配置,不写死代码。

**SQL 路径的白名单构造**:按列 `sort.sql`(L1)+ IR 的 `dir` 生成 `ORDER BY` 片段,标识符先与注册表比对;值一律参数绑定。禁止拼接用户输入。

### 6.4 统计列落点:先算后分页,再谈物化

| 阶段 | 做法 |
|---|---|
| T1–T3(现在) | 每次请求对**全项目**做一次聚合(单请求只算 `needs` 声明的聚合),结果 map 复用:筛选用一次、排序用一次、装配复用 |
| T8(规模化) | `item_table_stat` 物化表(同事务写更新);统计列排序键 = 物化列 → 可建索引;读时零聚合 |

物化是**性能优化**,不改口径;口径改动必须同时改物化刷新逻辑(同一 PR,单测锁两路等值)。

### 6.5 契约

```http
GET  /api/projects/{key}/table/columns     → List<ColumnMetaDto>(含 id/label/type/source/sortable/filterable/format/optionsSource)
POST /api/projects/{key}/items/query        → QueryResponse
```

```jsonc
// 请求
{ "ir": { "irVersion":1, "where":{…}, "orderBy":[…], "page":{"index":0,"size":50}, "attributeColumns":["难度"] } }

// 响应
{
  "rows": [ /* ItemDto,形状不变 */ ],
  "total": 1234,
  "page": { "index": 0, "size": 50, "pages": 25 },
  "columns": [ /* 本次请求涉及的 ColumnMetaDto */ ],
  "effectiveOrderBy": [ {"field":"timesheet","dir":"desc"}, {"field":"number","dir":"asc"} ],
  "path": "sql",                  // 观测用:本次走了哪条执行路径
  "tookMs": 87
}
```

- 权限:与 `/items` 一致 `requireMember`。
- 旧 `/items` **保留**,不改语义(其它 7 处消费方不动)。
- OpenAPI 同步 + `backend/script/api.http` 增节(改 REST 契约的硬规矩)。

### 6.6 前端

| 关注点 | 设计 |
|---|---|
| 列定义 | **不再前端硬编码**;`COLUMN_DEFS` 移除,改为启动拉 `/table/columns` |
| 单元格渲染 | `renderers[format.kind]` 注册表(text/number/duration/percent/date/datetime/bool-chip/enum-chip/labels/attr);**不按列 id 分派** |
| 筛选控件 | 由 `filter.kinds + type + optionsSource` 生成;选项来自既有端点(status/member/group/label) |
| 排序交互 | 列头点击 → 改 `orderBy`(多键/Shift 提权保留现状语义)→ 请求第 0 页 |
| 分页 | 用响应 `total` 渲染页码;越界页返回空 rows + 正确 total |
| 视图 | 存/取 IR;旧视图走映射器 |
| 草稿态 | 筛选/排序变更即请求(现状是纯客户端,无需请求);加 150ms debounce 合并连点 |
| 错误 | 400 透传列/操作符定位;配置缺失(`/table/columns` 失败)→ 页面级错误 + 重试,不静默空表 |

### 6.7 灰度与迁移

1. **开关**:项目级 `tableQueryEnabled`(L2);关 = 旧 pipeline,开 = 新端点。默认关。
2. **双跑比对**:开启时前端不发旧请求,但**测试**在 node 侧跑旧 pipeline 比对(§10);生产灰度期可取 1% 请求做影子比对(只记日志)。
3. **下线**:连续两个 sprint 双跑全绿 + 手测通过 → 删旧 pipeline(单独切片,T7)。

---

## 7. 分支真值表

### 7.1 筛选 × 空值 × 边界

| 情形 | 行为 |
|---|---|
| `dueDate` range 两端填 | `[from 00:00, to+1d 00:00)`(用户时区自然日,半开) |
| 只填 from / 只填 to | 开区间(`>= from` / `< to+1d`) |
| from > to | 400(不静默交换) |
| 该列值为 null | **命中结果为不命中**(隐藏);显式 `isEmpty` 才反选 |
| 日期字段为时刻(如 12:00) | 落在自然日窗口内即命中 |
| `overdue` preset | `due != null ∧ now > due ∧ statusType != FINAL` |
| `dueSoon` preset | `[now, now+3d)`(与 `isDueSoon` 同口径;票面文案「7 天」按 §12 D7 处理) |
| 多个 preset 同选 | 400(互斥) |
| preset + 同列 range | 400(互斥) |
| `labels` 多选 combine=or | 任一命中 |
| `labels` combine=and | 全命中 |
| 查询词 `q` | 8 源(注册表 `search.eligible`)子串、大小写不敏感;`%`/`_` 按字面转义 |
| 条件树嵌套 | `and/or/not` 任意深度,但字段必须在注册表;深度/节点数上限(默认 64)防滥用 |
| 终态票 | 参与所有筛选(只做视觉弱化,与现状一致) |

### 7.2 排序 × 类型 × 方向

| 类型 | 比较 | null | 注意 |
|---|---|---|---|
| NATURAL_TEXT(number) | 数值序 | last | 前缀统一,取数字部分 |
| TEXT | ICU collation(与现状 `localeCompare` 同族) | last | D2 决定是否走 DB collation |
| ENUM | rank 表(status 按 position) | last | 未知值排在已知值之后 |
| NUMBER / DURATION / PERCENT | 数值 | last | 单位换算在取值层完成 |
| DATETIME | 时刻 | last | 时区统一(存储 UTC,比较 UTC) |
| BOOL | false < true | last(实际无 null) | |
| TEXT_LIST | `multiSort=first/count` | last(空列表) | |

- 方向只作用于值,**不改变 null 位置**(`NULLS LAST` 双向固定)。
- 多键:用户键序 + 恒定 `number asc` tiebreak。
- 分页不变量:同查询任意页拼接 = 全序切片,无重复无丢失(靠 tiebreak)。

### 7.3 分页 × 数据变更 × 越界

| 情形 | 行为 |
|---|---|
| 页内 inline 改负责人/日期 | 只重取当前页 + total;若该行已不满足筛选 → 消失,总数减一(不猜测增量) |
| 请求进行中数据变更 | 单请求内 `now` 与 count/rows 同快照(同事务读);跨请求接受 offset 语义 |
| page.index 越界 | rows=[] + 正确 total + `page.pages`;前端回落到最后一页 |
| total 很大 | 页码控件用 total;深页变慢可接受(§8) |

### 7.4 权限 / 删除 / 属性定义变更

| 情形 | 行为 |
|---|---|
| 非项目成员 | 403(同 `/items`) |
| 软删 item | 查询恒排除(`deleted_at IS NULL`) |
| 成员停用 | 显示名 + 停用标记保持现状;筛选按名命中 |
| 属性定义改名 | 动态列按**定义 id** 存,显示名实时解析;视图存的属性列不受改名影响 |
| 属性定义删除 | 该动态列退化为空 + 视图内该列标 `missing`(前端提示,不崩) |
| 列从注册表删除 | 启动校验失败(禁止静默);需先迁移视图/提供 `deprecated` 标记 → 读时忽略并 warn |
| 视图删除 | 前端回落默认视图(现状) |

---

## 8. 性能与规模

### 8.1 基准假设(待 D10 确认)

单项目 1 万 item / 首屏 P95 ≤ 800ms / 翻页 ≤ 300ms / `page.size ≤ 200`。

### 8.2 索引与读模型(T8)

| 对象 | 内容 |
|---|---|
| 复合索引(高频排序) | `item(project_object_id, deleted_at, due_date, number)`、`(…, status_object_id, number)`、`(…, assignee_object_id, number)`、`(…, priority, number)` |
| 关联索引 | `item_label(item_object_id)`、`item_dependency(item_object_id, depends_on_item_object_id)`、`time_entry(item_object_id, started_at)`、`status_history(item_object_id, entered_at)`、`checklist_item(item_object_id)`、`comment(item_object_id)` |
| 搜索 | `pg_trgm` GIN on `title`、`description`(仅当 ILIKE 超预算) |
| 读模型 | `item_table_stat(item_object_id PK, total_minutes, checklist_total, checklist_done, child_count, comment_count)` 同事务刷新 |
| 分区 | 按 `project_object_id` LIST/HASH 分区(单租户独立库时不必要) |

### 8.3 阶段门禁

| 阶段 | 触发 | 做法 |
|---|---|---|
| A | 单项目 ≤1 万 | MEMORY 路径 + 每次全项目聚合;Postgres only |
| B | 全局 ≥10^6 或单项目 ≥10^5 | SQL 路径 + 读模型 + 索引 + `pg_trgm`;必要时分区 |
| C | 跨租户/跨项目 facet 统计或全文 10^7+ | 只读旁路(ES 做搜索/facet、DuckDB/ClickHouse 做报表),Postgres 仍是唯一真相源与分页权威 |

**引擎引入的门禁(D11)**:上述 C 触发前不引入任何第二引擎;引入须 ADR + 用户拍板。

---

## 9. 垂直切片(实现阶段,各自可独立合并/验证绿)

| 片 | 内容 | 依赖 | 验证绿 |
|---|---|---|---|
| T1 | L1 注册表资源 + 启动校验 + `GET /table/columns` + `POST /items/query`(**一律 MEMORY 路径**,语义与旧 pipeline 等价) | ADR 0005 | 双跑比对全等 + 表格 e2e 全绿 |
| T2 | 前端切新端点:列元数据驱动渲染/筛选/排序/分页;删 `COLUMN_DEFS`/`getters`/`compareField` | T1 | 逐列排序冒烟 + 分页不变量 |
| T3 | 统计列(工时/清单完成率/子项数/评论数)+ 聚合一次多路复用 | T1 | 与详情页数值一致 + 双跑 |
| T4 | 129 日期区间 + 快捷 preset + 时区窗口 | T2 | 边界用例 + 手测 |
| T5 | 查询词下推(126 的 8 源) | T2 | 8 源对照 + `%_` 转义 |
| T6 | EAV 动态属性列(显示/排序/筛选) | T2 | 改名/删除/无值三态 |
| T7 | 视图存 IR + 旧视图映射器 + 删旧 pipeline | T2 | 旧视图读回不丢 + 新视图存取 |
| T8 | SQL 白名单路径 + 读模型 + 索引(按 §8.3 门禁) | T1,T3 | 1 万 item 基准 + 两路径等值 |

---

## 10. 验收标准

1. **零硬编码机械检查**(硬门):
   - 合成列测试通过(§1.4-1);
   - `rg` 字面量扫描为空(§1.4-2);
   - 注册表完整性单测通过(§1.4-3)。
2. **双跑比对**:20 组随机(where × orderBy × page × q)在旧 pipeline 与新端点逐行比对 `objectId` 序列与 `total`,全等。
3. **排序冒烟**:每列 × 升/降 × 前 3 页,断言单调 + 无重复行 + null 全在尾。
4. **分页不变量**:0..N 页拼接 = 全序,无重复/丢失。
5. **契约测试**:未知字段/未声明操作符/越界 size/非法区间 → 400 且带定位;未知 preset → 400。
6. **统计口径**:每统计列与详情页/甘特同源数值一致(含计时中折算)。
7. **配置回归**:新增一列只改配置(合成列或真实新列),不改查询/渲染代码即可筛选/排序/显示。
8. **性能**:按 §8.1 假设达标(阶段 A 至少不劣于现状 + 200ms)。

## 11. 手工测试用例(供 manual test 阶段)

1. 前置:项目含父子、里程碑、未排期、已完成票。动作:表格页按"截止"填 `2026-12-01 ~ 2026-12-31`。期望:仅区间内、含当日 23:59 的行;无截止日的行隐藏;清空即恢复。
2. 动作:按"工时"降序 + 翻 3 页。期望:每页 50 行、行数恒定、无重复编号、total 与筛选结果一致。
3. 动作:搜索框输入中文片段,同时保留 2 个筛选条件。期望:结果跨页正确;清空搜索即恢复。
4. 动作:项目 admin 把 `1 天 = 6 小时` 保存后回表格按预估排序。期望:显示与顺序同步变化,页面无需重部署。
5. 动作:显示"评论数"列并按其排序(新列只改配置的场景)。期望:值正确、可排序、可反选。
6. 动作:切到属性"难度"列升序。期望:数值序、无值在尾。
7. 动作:保存视图 A(筛+排+列序)→ 刷新 → 切默认视图 → 再切回 A。期望:完全恢复;旧视图(升级前保存)切回不丢配置。
8. 动作:打开开关关闭的项目(灰度关)。期望:表格仍走旧行为,无报错。

---

## 12. 开放决策清单(需用户拍板)

| # | 决策 | 选项 | 建议 |
|---|---|---|---|
| D1 | 架构阶段 | ① 只 MEMORY ② MEMORY 先行,T8 按门禁 ③ 直接 SQL | **②** |
| D2 | 文本排序口径 | ① ICU collation(与现状同族) ② DB 默认 collation(快,行序会变) | **①** |
| D3 | 日期区间遇 null 行 | ① 隐藏 ② 保留 | **①** |
| D4 | 多标签筛选 | ① AND ② OR(默认,可配) | **②默认 + 列配置可切** |
| D5 | 属性列本期是否做(T6) | ① 做 ② 后置 | **①**(已列 T6,工作量可控) |
| D6 | status 排序键 | ① workflow position ② 名字 | **①** |
| D7 | dueSoon 窗口 | ① 保持 3 天(改文案) ② 改 7 天 | **①** |
| D8 | 页内小计类列 | ① 不做 ② 做 | **①** |
| D9 | 物化视图/读模型 | ① T8 再做 ② 现在做 | **①** |
| D10 | 规模与延迟预算 | 单项目上限 / P95 | 1 万 / 800ms |
| D11 | 第二引擎(DuckDB/ES/CH) | ① 不引入 ② 阶段 C 旁路 | **①**(门禁见 §8.3) |
| D12 | 是否提供 JQL 式**查询文本**给用户 | ① 不提供(只 UI 控件) ② 提供(则文本语法成为不可逆契约) | **①**(先 AST,文本后议) |

---

## 13. As-built

(实现后回填)