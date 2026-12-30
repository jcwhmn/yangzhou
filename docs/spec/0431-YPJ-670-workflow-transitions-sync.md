# 0431 — YPJ-670 工作流编辑:状态改名/删列后迁移表同步(spec)

> 状态:已过目待实现 · 票:YPJ-670(V44 流程管理)· 类型:缺陷修复(前端)
> 关联:spec 0222(工作流编辑面板行为)、spec 0097(迁移表内嵌出边,PUT 整表替换)

## 目的与范围

工作流编辑面板(`web/components/WorkflowEditor.tsx`)中,迁移表按**状态名字**引用出边(`{from, to, function}`)。`WorkflowService.deleteStatus` 的注释明确:他状态指向本状态的出边由调用方**整表替换**维护——调用方即前端。当前 `patch`(改名)与 `removeStatus`(删列)都没有同步替换迁移表,产生两类缺陷:

1. **改列名后**,迁移表仍按旧名显示/校验(如改 QA → 测试后,迁移行仍为 `QA → In Progress`,该行从此不匹配任何真实状态名);
2. **删列后**,牵涉该列的迁移行残留,且这些行指向不存在的状态。

**范围**:仅 `web/components/WorkflowEditor.tsx` 前端修复;不改 API、不改 schema、不改 WorkflowService(其「调用方维护」契约不变)。

## 术语

- **迁移表**:项目级出边集合,`GET/PUT /api/projects/{key}/transitions`,PUT 语义 = 整表替换(spec 0097)。
- **`saved` 快照**:组件内服务器已保存的状态列表,blur 对比基准(区分「用户在改名中」与「真改了」)。
- **牵涉行**:`from` 或 `to` 等于被删状态名的迁移行。

## 数据语义

- 改名的真相源:PATCH 成功返回的 `updated`(含新名);旧名取自 **`saved` 快照**(本地 state 在 blur 时已是新名,不能作旧名来源)。
- 迁移表比较一律按名字字符串精确相等。
- PUT 返回服务器整表,以返回值回写本地 `transitions`(与现有 `saveTransitions` 一致)。

## 分支真值表

| # | 操作 | 前置 | 动作 | 结果 |
|---|------|------|------|------|
| W16 | 改名成功 | PATCH `/api/statuses/{id}` 返回新名 `newName`,`saved` 中旧名 `oldName`(取不到则跳过迁移表同步) | 迁移表逐行:from==oldName → from=newName;to==oldName → to=newName;随后 PUT 整表 | 迁移表引用新名,刷新后保留 |
| W17 | 删列成功 | DELETE `/api/statuses/{id}` 成功,被删名 = `saved` 中该 id 的名字 | 迁移表过滤掉 from/to 命中被删名的行,PUT 余下整表(空表也 PUT,PUT 空 = 自由迁移,合法) | 牵涉行消失,刷新后保留 |
| — | 改名/删列 **失败** | API 报错 | 不动迁移表 | error 文案,迁移表保持原状 |
| — | 名字未变(blur 无 diff) | 与 `saved` 相等 | 不触发 patch,自然不触发同步 | 无副作用 |
| — | 保存迁移表失败 | PUT 报错 | error 文案;本地 `transitions` 不回写(以服务器为准,下次 load 校正) | 不产生静默半同步 |

实现约束:

- 抽内部函数 `putTransitions(list)`(PUT + 回写 + onChanged),供 saveTransitions / W16 / W17 共用,避免 onChanged 双触发;整表同步**单次 PUT**,不逐行。
- onChanged 仍每次成功变更回调一次(看板刷新语义不变)。

## 验收标准

对应票面验证清单(manual test,prod 环境 3000/8080):

1. 「QA」改名「测试」:迁移行自动变 `测试 → In Progress` / `In Progress → 测试`,刷新后保留;
2. 删「QA」列:牵涉 QA 的行全部消失,刷新后保留;
3. 看板拖动 item 到「测试」仍正常(迁移约束生效);
4. 改名/删列失败时迁移表不被误改。

## 开放决策清单

- 无。方案已在票面定位段由 boss 拍板(旧名从 `saved` 取、整表替换、抽 putTransitions)。

## 违规备注(流程)

修复代码曾先行于立票(2026-12-30 直接在 main 工作区改码),已由 boss 指出;本票补流程:改动迁入本票分支,验证绿后 commit → push → move QA。
