# 0198 — YPJ-264 看板悬浮票治理:无预估/无开始的占位提示与存量清洗

> 票:YPJ-264(task,3h)。来源:YPJ-216 手工验收发现 dev DEMO 两级组演示项目看板两张存量悬浮票,违反「看板上不允许悬浮 item」约定。

## ① 需求

### 目的与范围

约定(2026-11-23 用户拍板):看板上不允许悬浮 item——**无预估的票以中(M)档占位,无计划开始时间的票以 sprint 开始时间占位**。落点 = 编辑预估输入框的 placeholder(展示提示,不写值)。

- 与 YPJ-216 守卫(spec 0164)的边界:**守卫管新拉入**(必预估项目拒绝无预估票);**本票管展示层占位**(非必填项目放行的票、216 之前入库的存量)+ **存量清洗**。互补,不加新拒绝规则。
- 范围:详情页右栏两个编辑口的占位提示(预估下拉、计划开始)+ 存量清洗方案 + e2e 回归钉板。
- 非目标:占位**永不写回票数据**(0164 §4.4 同哲学);看板卡/表格/backlog 的**显示**不变(拍板落点=编辑输入框);快速添加(BoardHeader)与拉入补录(EstimateFillDialog)不动;后端零改动。

### 术语

- **悬浮票**:无预估 或 无计划开始 的组内 item(两缺只缺其一也算该维度悬浮)。
- **缺省预估链**(0164 §4.4 同源):项目缺省预估(`defaultEstimateValue/Unit`)→ 项目刻度 `m` 档 → 内置 5 day。

### 数据语义

- 缺省预估解析:`defaultEstimate ?? scales[key=m] ?? (5, day)`;占位**展示**该值,不写回(空值保存 = 三态未填,行为不变)。
- 占位参考开始 = `item.sprintId → sprint.startDate`。Sprint 必有 start(词汇表);看板卡只渲染 active sprint 成员,故看板上的悬浮票必有 sprint 籍 → 占位数据恒可得。无 sprint 籍(backlog 票)→ 开始无占位。
- 两级组项目:L2 组开始**不参与**(票面与看板语义均为 sprint 开始;与甘特父项锚不同源,见开放决策 c)。

### 分支真值表(详情右栏占位:字段空缺 × 显示;两字段独立判断)

| 票预估 | 票开始 | sprint 籍(开始) | 预估下拉 | 开始日期旁提示 |
|---|---|---|---|---|
| 无 | 无 | 有 | 灰字「缺省:5天」 | 「缺省:V33 开始 12-03」 |
| 无 | 有 | 有 | 灰字「缺省:5天」 | 无 |
| 有 | 无 | 有 | 正常值显示 | 「缺省:…」 |
| 有 | 有 | 任意 | 正常值显示 | 无 |
| 无 | 任意 | 无 | 灰字「缺省:5天」 | 无 |
| 任意 | 空 | 有但无 startDate(防御) | 按左 | 无 |

- 占位消失时机:字段填值(选档/自定义/填日期)即消失;清除回空重新出现。保存与否不影响(表单态驱动)。
- `required` 项目的空值提示(requiredHint caption)保留不变,与占位并存。

### 页面示意图(ASCII,悬浮票打开详情右栏)

```
┌ 详情右栏 ──────────────────────┐
│ 状态  [In Progress ▾]          │
│ ── 计划起止 ─────────────────  │
│ 开始日期 [ mm  dd  yyyy ]      │
│   缺省:V33 开始 2026-12-03     │ ← 新增 caption(仅开始空且有 sprint 籍)
│ 开始时刻 [ --:-- ]             │
│ 截止日期 [        ]            │
│ 截止时刻 [ --:-- ]             │
│ ── 预估 ─────────────────────  │
│ 预估 [ 缺省:5天            ▾ ] │ ← select 空值时灰字显示缺省链值(不写值;
│                                    菜单内「—」清除项/档位/自定义均不变)
│ 优先级 [ P1 ▾ ]                │
└───────────────────────────────┘
```

## ② 详细设计(代码级;仅 web,后端零改动)

### 前端

1. `web/lib/estimate.ts`:新增 `resolveDefaultEstimate(scales, defaultValue, defaultUnit)` → `{value, unit}`(缺省预估链,~4 行)。**仅新代码消费**;甘特/EstimateFillDialog 已各自实现同链,顺手统一留给清扫票,不外科手术。
2. `web/app/p/[key]/i/[itemId]/types.ts`:`SprintLite` 加 `startDate: string | null`——`listSprints` 响应(Sprint)本就含 startDate,详情页窄型丢掉了它;补型零 API 改动。
3. `web/components/EstimateField.tsx`:加可选 prop `emptyHint?: string`。有值时 Select 加 `displayEmpty` + `renderValue`:value 为空 → 渲染灰字 hint;非空/未传 prop → 行为与现状逐字节一致(BoardHeader 不传,零影响)。菜单项(「—」/档位/自定义)、requiredHint、清除按钮全不动。
4. `web/app/p/[key]/i/[itemId]/components/ItemSidebar.tsx`:
   - 预估:`resolveDefaultEstimate(estScales, project.defaultEstimate*, …)` 算 hint 文案传入(emptyHint = 空 && 非悬浮判断不需要——字段空即显)。
   - 计划起止:`startDate` 空 && `sprints.find(item.sprintId)?.startDate` 有 → Stack 尾部 caption「缺省:{sprint 名} 开始 {yyyy-mm-dd}」。
5. 文案外置:`lib/texts.ts` 加两条模板(`缺省:{estimate}` / `缺省:{name} 开始 {date}`),中文优先。
6. 否决的备选:后端写缺省值(违反不写值);Flyway 清洗迁移(动 prod 数据,层级错误);看板卡/表格显示占位(拍板已定编辑口);改甘特父项锚(超票范围)。

### 存量清洗方案(无代码;dev DEMO 两张票)

用户在 dev 详情页手工补录:预估选**中档**(缺省链值,通常 5 天)、开始 = **sprint 开始日期**;截止不强制(约定只管预估+开始,铺算截止留排期时做)。步骤落 `manual-test-cases.md` §YPJ-264,验收时勾。不走脚本/Flyway(dev 禁自动化;prod 数据不代动)。

### e2e 回归(8082;钉占位语义)

新用例(追加到现有 spec 文件或新建,编码时定):非必预估项目 API 建票(无预估无日期)拉入 active sprint → 打开详情 → 断言预估下拉灰字缺省值 + 开始 caption 显示 sprint 开始;填值保存 → 占位消失。required 项目悬浮不可能经拉入产生(216 e2e 已钉 5 用例)。

## ③ 手工测试用例(dev 3001 + 8081;落档 manual-test-cases.md §YPJ-264)

- M-264-1 DEMO 两张悬浮票:打开详情 → 见两处占位;按清洗方案补录 → 占位消失。
- M-264-2 四值齐全票:打开详情 → 无占位(零扰动回归)。
- M-264-3 required 项目拉入:EstimateFillDialog 补录流程不变(0164 回归)。
- M-264-4 清洗后 DEMO 看板:无悬浮票(无「无预估」且无日期的卡)。

## ④ 验证清单

- 后端零改动 → 无 gradle 项;web `tsc` + `npm run format` + e2e(8082)绿;**停等用户 dev 手测**(M-264-1~4)。

## ⑤ 实现票

单票单会话可完(触达 web 5 文件 + e2e 1,无拆票必要)。

## ⑥ 开放决策清单(2026-12-01,过目时拍板或全默认)

- a. 预估占位文案:**「缺省:5天」(默认)** vs「中(M)=5天」——前者覆盖项目缺省可改场景,与链同源。
- b. 开始占位形态:**caption 独立行(默认)** vs tooltip——DateInput 分段输入放不下长文本。
- c. 两级组项目占位起点:**sprint(L1)开始(默认,随票面文字)** vs 直属 L2 组开始(甘特父项锚不同源,不采用)。
- d. 清洗的截止日期:**留空(默认)** vs 按工作窗铺算——约定只管预估+开始。
