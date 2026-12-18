# Spec 0312 — YPJ-523 due-only 写入合法化(方案 A)

> 2026-12-21 用户拍板方案 A:后端支持 due-only 写入;spec 过目时用户再拍板:start/due 独立字段,四种填/清组合全部合法,唯一不变量 = 双有时 start ≤ due。口径真相源 = 票 YPJ-523 2026-12-21 comment + 本行。
> **架构/口径破坏显要标注:本票推翻甘特 SRS v4 §12.5「due-only 废除」(2026-11-21 拍板),恢复 SRS §12-D1 承认的 due-only 形态。**

## 0. 影响面清单(五列)

| 面       | 回答                                                                                                                                                                                                                         |
| -------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口     | 详情页日期编辑器(即时保存防抖 + 保存按钮两条路径)/ 详情抽屉(同组件复用)/ `PATCH /api/items/{id}` 直调(api.http、CLI、webhook 无日期写入路径,不受影响)                                                                        |
| 数据面   | `item.start_date` / `item.due_date` 两列;不变量从「due 有则 start 必有」放宽为「due 有而 start 无 = 合法 due-only」;存量数据零迁移(无脏数据问题,due-only 从非法变合法)                                                       |
| 视图     | 甘特:due-only 走既有菱形渲染兜底分支(§6 规则原样生效,从「历史兼容」转正为「常态路径」);日历:UnscheduledDrawer/缺开始日期分组文案(texts.ts `dueOnlyGroup`「请到详情页修正」——修正后即合法,文案需复核);表格/看板日期列原样展示 |
| 可观测面 | `dates_changed` 活动日志原样记录(due-only 首次写入也会走该分支);due 后写反推预估分支在 start 为空时新增 warning `W_NO_START_DUE`(恢复 YPJ-245 删除的死代码分支)                                                              |
| 反向操作 | 清 start 残留 due → 合法 due-only(spec 过目时用户拍板:start/due 两字段独立,同一合法终态不因到达路径区别对待);唯一不变量 = 两字段都有时 start ≤ due(既有校验);重开/恢复路径不触碰日期,不受影响                                |

## 1. 需求

- 用户只录入截止日期(due date)、不填开始日期,保存成功(现状:后端 400「须先填开始日期」,前端被迫用 due 值自动带出 start)。
- **范围内**:详情页 due-only 保存走通;前端移除「start 空时以 due 同日占位」的自动带出联动。
- **非目标**:甘特菱形渲染规则改动(既有兜底分支原样);日历排期流(drag 落格仍成对写);预估互算真值表其余分支;批量为存量 due-only 数据补 start。

## 2. 详细设计(代码级)

### 2.1 后端 `ItemService.kt`(api 模块 item slice)

1. **§12.5 终检删除**(现 L898):`if (due != null && resultStart == null) throw` → 整行删除。start/due 独立字段,唯一不变量 = 双有时 start ≤ due(下一行既有校验原样);清 start 留 due 自然落为合法 due-only,无额外守卫(2026-12-21 spec 过目时用户拍板,推翻本 spec 初稿的「成对清除 400」——两字段独立,合法终态不因到达路径区别对待)。
2. **due 后写反推预估分支**(现 L885–897):`dueExplicit && newStart == null && due != current.dueDate && !estimateChanged` 内,`start == null` 时不再依赖 400 拦截 → 加 `else { warnings += W_NO_START_DUE }`(常量恢复,文案「已记录截止日期,未填开始日期,预估未按起止反推」外置文案口径,与 W_NO_START_ESTIMATE 同形)。
3. 双显式分支、start 后写铺算分支不含 start==null 到达路径,不动。

### 2.2 前端 `web/app/p/[key]/i/[itemId]/page.tsx`

- 删除 `effectiveStart` 的 dueDate 同日占位 fallback(L575–583):`startDate` 空 → `startDate: ""`(显式空=后端维持无 start;对无 start item 合法)。注释随删,保留 YPJ-507 的 startIncomplete 逻辑原样。
- `texts.ts` `dueOnlyGroup` 文案复核:语义从「请到详情页修正」改为中性陈述「缺开始日期(仅截止日期)」(文案外置,中文优先)。

### 2.3 测试

- `ItemServiceUnitTest.kt` 4 处「须先填开始日期」断言改写:
  - `due 显式且无 start` → 改为**成功**用例:due 落库、start 保持 null、warnings 含 `W_NO_START_DUE`;
  - `清 start 残留 due` → 保留 400,断言改新文案「开始日期须与截止日期成对清除」;
  - 其余两处(位于互算/预估负例区)按所在分支语义逐一改写或删除,以真值表为准。
- 新增:有 start 的 item due-only PATCH(既有回归用例保留);清 start 同时清 due(空+空)成功。
- api.http:新增「PATCH 只带 dueDate(无 start item)→ 200」正例 +「显式清 start 残留 due → 400」负例。

### 2.4 文档

- `docs/requirement/甘特图 SRS.md` §12.5(及 L111/L121/L280 引用):口径改为「due-only 合法(2026-12-21 YPJ-523 拍板,推翻 2026-11-21 废除);菱形渲染 = 常态路径;清 start 残留 due 仍 400」。
- `docs/requirement/Calendar SRS.md` L88/L208 引用同步。
- 本 spec 补 As-built。

### 2.5 否决的备选

- 仅前端绕过(前端不发 due、等用户补 start)——不解决后端契约,驳回。
- 初稿「清 start 残留 due → 400 成对清除」——spec 过目时用户否决:两字段独立,due-only 合法终态不该因到达路径被拦,已从设计删除。
- 清 start 时级联清 due——静默丢用户数据,驳回。

## 3. 手工测试用例(进票面验证清单;落档 `docs/testing/manual-cases/`)

| #   | 步骤                                                   | 预期                                                                      |
| --- | ------------------------------------------------------ | ------------------------------------------------------------------------- |
| T1  | 新建 item(无日期)→ 详情页只填截止日期 → 失焦(防抖保存) | 保存成功,无 toast 错误;刷新后 due 保留、开始日期空                        |
| T2  | 同 item 查甘特                                         | 该行按菱形(里程碑形态)渲染                                                |
| T3  | 有 start+due 的 item → 只清开始日期(截止日期保留)      | 成功;终态 = due-only;出现「未填开始日期,预估未按起止反推」警告(有预估时)  |
| T4  | 只清截止日期(开始日期保留)                             | 成功;终态 = start-only(既有合法路径回归)                                  |
| T5  | 无 start item 只填 due(有预估)→ 查活动日志/警告        | 落 `dates_changed`;出现「未填开始日期,预估未按起止反推」警告;预估数值不变 |

## 4. As-built(2026-12-21)

- 后端:`ItemService.kt` 删 §12.5 无条件 400(唯一不变量 = 双有时 start ≤ due);due 后写无 start → `W_NO_START_DUE`「无开始日期,预估未按起止反推」。
- 集成测试:`ItemDateApiTest` due-only 用例改写为 200 断言(PATCH 响应 warnings 含「无开始日期」;清 start 残留 due → 200 降为 due-only)——首轮全量跑红 1 例即此处,漏搜 integrationTest 源集,已补。
- 前端:`page.tsx` 删 `effectiveStart` 的 dueDate 同日占位 fallback;`texts.ts` `dueOnlyGroup` → 「仅截止日期(未填开始日期)」(行内徽标 `missingStart` 未动,D7 断言不涉组头)。
- 手测:T1–T6 见 `docs/testing/manual-cases/2026-12-21-YPJ-523.md`(待 QA 勾)。
- 验证绿实录:backend `gradle test` 1534 用例绿 + `gradle build` 绿 + 全量 `integrationTest` 567 绿 + bootRun 启动 OK(prod.env 凭据 + 临时端口 18099,起后即停);web `tsc` 0 错 + `npm test` 1128 绿(阈值过)+ `ratio` 15.04 + visual-lint 绿 + `next build` 绿。
- 额度外发现:bootRun 冒烟需 `YANGZHOU_JWT_SECRET`(≥256 位)+ DB + 附件存储凭据,default profile 三重 fail-fast;本地冒烟 = `set -a; . infra/compose/prod.env` 后加临时 JWT 密钥。
