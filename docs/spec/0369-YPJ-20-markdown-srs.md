# 0369 — YPJ-20 M0-1:Markdown 内容能力 SRS 定稿 + 决策拍板 + 存量数据探针

- **日期**:2026-12-20
- **票**:YPJ-20(父 YPJ-626 阶段 1;伞 YPJ-610;sprint V41)
- **性质**:纯文档票,不动代码。产出 = `docs/requirement/Markdown 内容能力 SRS.md` 定稿 + 开放决策裁定 + 存量探针实证
- **上游**:`docs/planning/2026-12-20-Markdown内容能力可行性.md`(票拆分)、`…SlashCommand引擎可行性.md`(Slash 增量)、`…Markdown能力扩展全景.md`(候选池)、`…Markdown扩展必要性评估.md`(范围裁定)、`…Markdown分阶段编排.md`(阶段结构)

## 1. 影响面清单(五列,spec 前置硬门)

| 面 | 回答 |
|---|---|
| **入口** | ① 详情页描述(读/编辑)② 评论列表(读/发布/编辑)③ 里程碑详情描述 ④ Item 关闭说明 ⑤ CLI `yz items show` / `--description-file` ⑥ 通知摘要 / Slack ⑦ 搜索匹配 ⑧ 项目 Excel 导出(不含描述)⑨ 活动流(description_changed)⑩ Slash 命令面板(编辑器内) |
| **数据面** | 写:`item.description`、`comment.body`、`milestone.description`、`item.close_note`(均为既有 `text` 列,**不新增列、不新增迁移**;V41 唯一 Flyway 是 M2-6 模板表)。读:`item_activity.old_value/new_value`(历史 diff)。无级联删除变化。存量脏数据:见 §2 探针——无真实 HTML,占位符 `<branch>` 保持字面量 |
| **视图** | 看板/列表/甘特/表格:不显示正文,无变化。详情页描述与评论、里程碑详情、关闭说明:纯文本 → Markdown 渲染(观感变化是本期唯一可见差异)。通知/搜索:由 Markdown 源文本改为纯文本(行为变化) |
| **可观测面** | 已有:活动流 `description_changed`(本期加折叠 + diff 查看,不新增事件源)、通知 `MENTIONED`。无需新设施 |
| **反向操作** | 撤销/删除评论、重开 Item、降级纯文本查看:均不改既有不变量。恢复历史版本 = 正常 PATCH + 记一条新 `description_changed`(不引入"还原"特例)|

切票边界:本票只产文档与决策,不改代码、不建迁移;实现分布在 M1-1(612)/M1-2(613)/M1-3(614)等下游票。

## 2. 需求

### 2.1 范围

1. **SRS 定稿**:把 obsidian 需求稿(v1.0,645 行)+ Slash 需求稿(537 行)合并转成仓库内单一真相源的 SRS,统一术语(Item、`YPJ-123`)、补充分支真值表、验收标准、开放决策清单。
2. **决策拍板**:14 项原始决策 + 本期新增决策,逐条落状态(已定含来源 / 待用户确认含推荐默认)。
3. **存量数据探针**:只读扫描 prod,量化 Markdown 敏感字符分布、长度分布、活动表体积、安全载荷——作为长度上限、兼容策略、快照表取舍的实证依据。

### 2.2 非目标

- 不写编辑器/渲染器实现设计(归 M0-2 spike 与 M1/M2 各自 spec)
- 不改任何代码、不建迁移、不动 schema
- 不做编辑器选型结论(spike 见 YPJ-611)
- 不重写 obsidian 需求稿(存档性质,不追改)

## 3. 详细设计(文档级)

### 3.1 产出文件

| 文件 | 内容 |
|---|---|
| `docs/requirement/Markdown 内容能力 SRS.md` | SRS 本体:目的与范围 / 术语 / 数据语义 / 语法与分支真值表 / 渲染契约 / 编辑契约 / Slash 契约 / 项目语义节点 / 兼容与迁移 / 验收标准 / 开放决策清单 |
| 本 spec | 计划与探针 SQL、执行记录 |

### 3.2 SRS 章节结构与依据

- **术语**:取 `D:\obsidian\projects\yangzhou\CONTEXT.md`(Item / Requirement / Capability / Workspace …),不用 Issue/Task;引用键 `YPJ-123`
- **数据语义**:以代码实证为准(`Entities.kt` 的 5 个正文 column),不臆造表结构;明确 **不新增 `content_version` 列**(用户 2026-12-20 拍板)
- **分支真值表**:语法节点 × (是否允许 / 渲染态 / 编辑态 / 无权或缺失时降级),这是下游 M1-2/M2 的实现依据
- **验收标准**:按 4 个阶段父票(626/627/628/629)分节,与票面出口判据一致
- **开放决策清单**:每条含 ID / 问题 / 结论 / 状态 / 来源;状态只有三种:已定(用户拍板)、已定(评估/编排推导)、待用户确认

### 3.3 探针 SQL(只读,prod `yangzhou` 库,2026-12-20 23:5x)

```sql
-- 规模与长度分布
select count(*) from item;
select count(*), round(avg(length(description))), max(length(description)),
       percentile_disc(0.95) within group (order by length(description))
  from item where description is not null and btrim(description) <> '';
select count(*), round(avg(length(body))), max(length(body)),
       percentile_disc(0.95) within group (order by length(body)) from comment;

-- Markdown 敏感特征(d = 非空描述的 CTE)
select count(*) from d where t ~ $re$(^|\n)[ \t]{0,3}#{1,6}[ ]$re$;        -- 行首标题
select count(*) from d where t ~ $re$(^|\n)[ ]{0,3}[-*+][ ]$re$;             -- 无序列表
select count(*) from d where t ~ $re$(^|\n)[ ]{0,3}[0-9]{1,3}\. $re$;        -- 有序列表
select count(*) from d where t ~ $re$(^|\n)[ ]{0,3}>[ ]$re$;                 -- 引用
select count(*) from d where t ~ $re$(^|\n)[ ]{0,3}\|$re$;                  -- 表格
select count(*) from d where t ~ $re$(^|\n)[ ]{0,3}```$re$;                  -- 代码块
select count(*) from d where t like '%**%';                                  -- 粗体
select count(*) from d where t like '%~~%';                                  -- 删除线
select count(*) from d where t ~ $re$`[^`]+`$re$;                            -- 行内代码
select count(*) from d where t ~ $re$\[[^\]]*\]\([^\)]*\)$re$;               -- Markdown 链接
select count(*) from d where t ~ $re$<[a-zA-Z/][^>]*>$re$;                   -- 疑似 HTML 标签
select count(*) from d where t ~ $re$[A-Za-z0-9]_[A-Za-z0-9]$re$;            -- snake_case

-- 安全载荷
select count(*) from item where description ~* $re$<script$re$;
select count(*) from item where description ~* $re$javascript:$re$;
select count(*) from item where description ~* $re$<[a-z]+ [^>]*on[a-z]+=$re$;

-- 活动表体积(判断是否需要快照表)
select count(*), sum(coalesce(length(old_value),0)+coalesce(length(new_value),0))
  from item_activity where kind = 'description_changed';
```

### 3.4 探针结论(写入 SRS §3.3)

| 结论 | 数据 | 用途 |
|---|---|---|
| 无 100k 级长文 | 描述 max 5640 / p95 1386 / ≥1000 字 86 条 | 长度上限 50k 足够,无需截断策略 |
| 评论短小 | max 3449 / p95 1463 | 上限 20k;评论分页/虚拟化不需要 |
| 存量本就按 Markdown 写 | 强特征 582/674 = **86%** | 渲染是升级不是回归;仍需纯文本开关兜底 |
| 会被重新解释的量小 | 表格 19 · 引用 21 · 删除线 1 · 代码块 2 | M1-3 抽样这几十条即可 |
| **无真实 HTML 标签** | 39 条"htmltag"全是 `<branch>`/`<YPJ-N>` 占位符 | 禁原始 HTML 零回归 |
| 存量无攻击载荷 | script 0 · iframe 0 · `javascript:` 3(均在讨论 XSS) · 事件属性 1(讨论 `<Link`) | 安全用例按"新内容"设计,不按"清洗存量" |
| 活动表不需要快照表 | `description_changed` 542 行 / 53 万字符 ≈ 0.53MB | E4 直接读 activity,不建表 |
| snake_case 不受影响 | 157 条含词内下划线 | CommonMark 词内 `_` 不触发斜体,已在真值表写明 |

## 4. 手工测试用例(用户过目项,进票面验证清单)

| # | 用例 | 判据 |
|---|---|---|
| C1 | 用户通读 SRS | 章节齐全(目的/术语/数据/真值表/验收/决策),无与代码实证冲突的断言 |
| C2 | 用户逐条看开放决策清单 | 每条状态正确;无剩余「待确认」项 |

## 5. As-built(2026-12-21)

- C1/C3/C4 由开发者自证完成(章节齐全;探针 SQL 已复跑;正文术语 grep 无旧词)
- **C2 完成**:用户逐条拍板 SRS §11 的 8 条待确认项(D2/D4/D5/D6/D10/D11/D12/D13),全部按推荐默认落定 → SRS 改标「已定(用户)」,无待确认项
- 票面验证清单已由 4 条瘦为 1 条(C3/C4 属开发者自证,不应交用户执行)
| C3 | 用户核对探针数字 | 可复跑 SQL 得同量级结果(±10%) |
| C4 | 用户确认术语 | 正文无 Issue/Task/`PROJ-` 旧词(附录差异表为对照用途,除外) |