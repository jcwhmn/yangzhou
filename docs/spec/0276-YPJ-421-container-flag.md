# spec 0276 — YPJ-421 纯父票免必设预估(方案 B:建票显式声明父票)

> 来源:YPJ-420 落地时撞到的口径矛盾;2026-12-10 用户拍板 **B**。本 spec 把票面「落点」细化到代码级。
> 台账单一真相源:`docs/architecture/events-item-activity.md`(estimate_changed 行不动,清空走既有留痕)。

## ⚠️ 设计取向(请人复核——spec 过目时重点看这条)

**「声明为父票」不持久化**,依据票面第 4 点「不引入 schema」:

- 建票参数 `container: true` **只作建票那一刻的预估豁免**,不落库、无迁移、无新列。
- 「是父票」的身份**派生自数据**:有未删子票(`parentObjectId` 指向它)= 父票。详情页右栏、看板卡片、表格列对「有子票」的条目不渲染预估。
- **后果(接受才继续)**:声明了 container 但后来一直没挂子票的票,就是一个「无预估的叶票」——required 项目下会被既有拉入门禁拦住(`:1004` 拉入须预估),不会被误用;若它最终成了叶票要进 sprint,按叶票要求补预估即可(票面「不做」条款已认可此走向)。
- 备选(未取):`container` boolean 列(V95)显式持久——与票面「不引入 schema」冲突,且引入「声明了却没子票」的第三态垃圾。若你要取备选,本 spec 重写 §2.1/§2.3。

## 影响面清单

| 面 | 答案 |
|---|---|
| 入口 | `POST /api/projects/{key}/items` 加可选 `container`(boolean,缺省 false);`PATCH /api/items/{id}` 清空预估对父票放行;CLI `yz items create` 加 `--container`;web 建票表单加「父票」勾选。拉入/schedule 不变。 |
| 数据面 | **零 schema**(见上);存量占位清理 = YPJ-420(12h)走 PATCH 清空(它有子票,放行);交付时 rg 库核对其它父票占位。 |
| 视图 | 详情页右栏 EstimateField:有子票 → 不渲染;看板卡片/表格预估列:有子票 → 显示「—」(或空);甘特已忽略父行(SRS §4.3),零改;sprint 容量统计零改(父票无值自然不计入)。 |
| 可观测面 | 清空走既有 `estimate_changed`(old=值,new=null),零改;建票不产生额外事件(created 照旧)。 |
| 反向操作 | 无撤销行;声明 container 无痕(不落库)。 |

## ① 需求 / 非目标

按票面照抄:B 只解决「明知是父票还被强制设预估」;不改 required 校验时机;不自动回填变叶票;A/C 已否(理由见票面)。

## ② 详细设计(代码级)

### 2.1 建票:`ItemService.create`(:165)

```kotlin
// CreateItemRequest 加 `val container: Boolean = false`;service 签名加同名参
if (project.estimateRequired && !container && (estimate == null || estimate.first == null)) {
    throw BadRequestException("本项目立票必须填预估(父票可声明 container 免填)")
}
```

`container=true` 且预估非空:照常落值(不拦——声明是豁免不是约束;用户后来挂了子票,详情页不显示,值不参与统计口径,无害)。

### 2.2 PATCH 清空:`applyEstimate`(:1657)

required 项目「从有到无」的 400 改为**父票放行**:

```kotlin
if (value == null && required) {
    if (!hasChildren(current)) throw BadRequestException("本项目立票必须填预估,不能清除")
}
```

`hasChildren(item)`:`itemRepo` 已有的子查询(`findByParentObjectId...` 或复用 itemTree 直接子查询,取**未删**子票存在性;方法名/仓库口径实现时定,纯查询零迁移)。注意:`applyEstimate` 是 internal 纯函数,hasChildren 以参数传入,不 inside 查库——调用点 :746 传入。

### 2.3 拉入门禁(:1004)——不动

父票无预估拉入仍 409(现状);票面「拉入/schedule 不变」。纯父票本就不该进 sprint(甘特忽略父行,SRS §4.3)。

### 2.4 前端

- **建票表单**(`web/app/p/[key]/page.tsx` 建票入口):required 项目(`project.estimateRequired`)且未勾「父票」→ 预估必填(现状);勾「父票」(`container: true`)→ 预估可空。勾选文案:「父票(不设预估)」。
- **详情页右栏 EstimateField**:item 有未删子票 → 整块不渲染(数据来源:详情 DTO 需带子票存在性——`ItemDto` 已有 children?若没有,加 `container: Boolean` 派生字段,= hasChildren)。
- **看板卡片 / 表格列**:有子票 → 预估显示「—」(派生口径同上;若 DTO 无 children 需同样补派生字段)。
- `web types.ts`:CreateItemInput 加 `container?: boolean`;ItemDto 加 `container: boolean`。

### 2.5 CLI

`yz items create <KEY> <标题>` 加 `--container`(现 `--estimate` 逻辑:required 项目两者都缺才报错)。

### 2.6 api.http

新 421 段:required 项目(现成 419 段的 setup 复用口径)建父票 `container:true` 无预估 → 201;不声明无预估 → 400;PATCH 清占位(有子票)→ 200 且 estimate_changed 留痕;清叶票预估 → 400(现状回归)。

### 2.7 真值表

| # | 场景 | 结果 |
|---|---|---|
| T1 | required 项目,建票无预估无声明 | 400(现状) |
| T2 | required 项目,建票 `container:true` 无预估 | 201,estimate 为 null |
| T3 | required 项目,`container:true` 且带预估 | 201,预估照落 |
| T4 | required 项目,PATCH 清有子票的父票占位 | 200 + estimate_changed(old→null) |
| T5 | required 项目,PATCH 清无子票的预估 | 400(现状) |
| T6 | 详情/看板/表格:有子票条目 | 预估不渲染/「—」 |
| T7 | 非	required 项目 | 一切照旧(container 参数无害) |

### 2.8 测试矩阵

| 用例 | 断言 |
|---|---|
| U1 集成 | T1/T2/T3 |
| U2 集成 | T4(含留痕 kind/old/new)/T5 |
| U3 集成 | 拉入父票(无预估)仍 409(回归,现有用例守) |
| U4 前端 | 建票表单:required 未勾 → 校验拦;勾「父票」→ 可提交;详情页有子票不渲染预估块 |

存量清理:YPJ-420 落地后 PATCH 清 12h 占位,列交付清单。

## ③ 手工测试用例(落档 `docs/testing/manual-cases/2026-12-XX-YPJ-421.md`,日期落地时定)

1. required 项目建票不填预估 → 报错;勾「父票」→ 成功,详情无预估块。
2. 给它挂子票 → 看板卡片预估「—」。
3. 对 YPJ-420(或任一有子占位票)清空预估 → 成功,活动有 estimate_changed 行。
4. 叶票清预估 → 400。
5. 非 required 项目一切照旧。

## 风险

- **「声明不落库」是本 spec 最大取舍**(见置顶 ⚠️)——过目时若不认可,改动面 = V95 迁移 + 实体 + 派生改显式,spec §2.1/2.3 重写。
- 派生口径(有子票=父票)要求详情/看板/表格三处一致,DTO 派生字段是唯一口径,前端不许各自 `children.length` 判断。
