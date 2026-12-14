# 0294 — YPJ-506:项目周起始日 `week_start_day` 全链

**状态:** 待用户过目(过目后才编码)
**日期:** 2026-12-15
**来源:** YPJ-411 拆分(S2a);SRS = `docs/requirement/Calendar SRS.md` §4.2 §10 §12(D3 已拍板,契约变更项)
**性质:** 契约变更(项目设置新字段)+ Flyway 迁移;前端 1 个控件

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | `PATCH /api/projects/{key}/settings`(body 增 `weekStartDay`);项目设置中枢 →「基础」分区新增「周起始日」下拉;新建项目走后端缺省 1(无入参)。**无 CLI 入口**(cli 无 settings 命令);**无导出入口**(项目导出不含设置字段,实查 `business/export` 零命中) |
| 数据面 | 写 `project.week_start_day INT NOT NULL DEFAULT 1` + 命名 CHECK `ck_project_week_start_day`(1..7);存量行一律 1(周一);无级联、无关联表、无删除路径;无脏数据风险(有 CHECK) |
| 视图 | 设置页:新下拉。月视图横轴:410 落地后读该值(410 期间固定周一,**本票不改 410 代码**);周视图横轴:411b 消费。甘特/看板/表格/详情/搜索不显示该字段 → 零变化 |
| 可观测面 | 项目设置改动**本无活动日志设施**(release/milestone/workday 改动都不留痕),本票不为单字段新建日志设施;不触 `events-group-timeline` / `events-item-activity` 台账 |
| 反向操作 | 幂等:改回 1 即恢复,无删除语义;归档/恢复项目不影响;跨视图无缓存(前端每次进视图 GET 项目),无需失效逻辑 |

---

## 1. 需求(范围/非目标)

### 范围
1. `project` 表增列 `week_start_day`,取值 1=周一 … 7=周日,缺省 1。
2. `PATCH /settings` 接受 `weekStartDay`(Int?;null=不改;越界 → 400);项目响应(`GET /api/projects/{key}`)回显。
3. 项目设置中枢「基础」分区新增「周起始日」下拉,保存走同一次 PATCH。
4. `backend/script/api.http` 增读写正反用例;`entities.puml` 同步。

### 非目标
- 周视图网格(纵轴/压缩格/小时格)= **YPJ-507(411b)**。
- 月视图横轴实际消费 = 410 已合入后在 411b 一并接线(本票只保证数据与 UI 通路通)。
- 工作制设置面板(workdayStart/End/break 的 UI)= 既有 backlog 未立票项,**本票不预埋**。
- 甘特周刻度、工时换算、`MetricsService.weekStartUtc` 不改(各自语义独立)。

### 否决的备选
- **塞进 `project.settings` JSON blobs**:现库无该列,为单字段引 JSONB 膨胀,且无法用 CHECK 约束 → 否决。
- **枚举字符串(mon..sun)**:与 `workday_*` 的 HH:mm 字符串风格无关,日历算法要算术(±7 取模),Int 1..7 直接对齐 ISO `DayOfWeek.value` → 采纳 Int。

---

## 2. 详细设计(代码级)

### 2.1 迁移 `backend/persistence/src/main/resources/db/migration/V100__project_week_start_day.sql`
```sql
-- YPJ-506(spec 0294):项目周起始日 1=周一…7=周日(对齐 ISO DayOfWeek.value);缺省 1,存量行为不变
ALTER TABLE project
    ADD COLUMN week_start_day INT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_project_week_start_day CHECK (week_start_day BETWEEN 1 AND 7);
```

### 2.2 实体 `backend/persistence/src/main/kotlin/yangzhou/persistence/Entities.kt`
`data class Project` 在 `workdayEnd` 附近增:
```kotlin
/** YPJ-506(spec 0294):周起始日 1=周一…7=周日(Calendar 轴;与 ISO DayOfWeek.value 同号)。 */
val weekStartDay: Int = 1,
```

### 2.3 服务 `backend/api/src/main/kotlin/yangzhou/api/business/project/ProjectService.kt`
- `ProjectDto` 增 `val weekStartDay: Int`(插在 `workMode` 之后,避免语义分散)。
- **两处构造点**:`create()` 与 `get()`(同 `ProjectDto(...)` 位置参数,合计 2 处;`grep -c "ProjectDto("` 实查仅此 2 处)。
- `UpdateProjectSettingsRequest` 增 `val weekStartDay: Int? = null`,校验:
  ```kotlin
  request.weekStartDay?.let { if (it < 1 || it > 7) throw BadRequestException("weekStartDay 应为 1–7(1=周一)") }
  ```
- `projects.save(project.copy(... weekStartDay = request.weekStartDay ?: project.weekStartDay))`。
- Controller(`ProjectController` `/settings` 与 `GET /projects/{key}`)零改动——`@RequestBody` 与响应体自动带上。

### 2.4 `backend/script/api.http`
在 settings 工作日历段(`### api.http:settings 工作日历(切片 b)` 之后)加两段:
- 正例:`{"weekStartDay": 2}` → 断言 `response.body.weekStartDay === 2`;
- 反例:`{"weekStartDay": 8}` 与 `{"weekStartDay": 0}` → 断言 400(两条各一,handler 单行 `> {% ... %}`)。

### 2.5 `docs/architecture/entities.puml`
`class Project` 内加一行:
```
  weekStartDay: Int = 1(周一;1..7 对齐 ISO,YPJ-506)
```

### 2.6 前端 `web/components/ProjectSettingsPanel.tsx`(+ `web/lib/texts.ts`)
- `GET /api/projects/{key}` 的响应类型加 `weekStartDay: number`,state `const [weekStart, setWeekStart] = useState(1)`。
- `save()` 的 PATCH body 加 `weekStartDay: weekStart`。
- UI:在 release/milestone 两个 Switch 之后、`t.settings.estimateScaleTitle` 之前插一个 `TextField select size="small"`(宽 ~200):
  标签 `t.settings.weekStart`,选项 `t.settings.weekStartOptions`(7 项,周一…周日)。

### 2.7 操作流程(状态 × 动作 → 行为)

| 状态 \ 动作 | 打开设置中枢 | 改下拉 | 点保存 | 点取消/关闭 |
|---|---|---|---|---|
| 加载中(未 settle) | 显示「加载中」,无控件 | — | — | 关闭,下次重开到加载中 |
| 加载成功,值=1 | 下拉显示「周一」 | 值变,控件即时反映 | PATCH `weekStartDay` → 成功关面板 + `onChanged`;失败保留面板 + 错误文案 | 丢弃本地改动(下次开仍 1) |
| 加载成功,值=7 | 下拉显示「周日」 | 同上 | 同上 | 同上 |
| 加载失败 | 错误文案,无控件 | — | — | 关闭 |
| 后端 400(如绕过 UI 直调) | — | — | 面板显示后端 message | 同上 |

### 2.8 页面示意图(基础分区)

```
┌ 项目设置 ────────────────────────────────────────────┐
│ 基础        │  ☑ 启用 Release   ☑ 启用 Milestone      │
│ 工作流      │  ┌────────────────┐                     │
│ 成员        │  │ 周起始日  ▾ 周一 │  ← 新增(本票)      │
│ item 类型   │  └────────────────┘                     │
│ ...         │  工作量刻度 (中)                        │
│             │  ...                                     │
└──────────────────────────────────────────────────────┘
```

### 2.9 测试面
- 后端 `ProjectsApiTest`(integrationTest):`PATCH {"weekStartDay":2}` → 200 且响应 2;`8`/`0` → 400;`GET` 回显。
- 前端 `ProjectSettingsPanel.test.tsx`:GET 回 2 → 下拉显示「周二」;改选周一 + 保存 → PATCH body 含 `weekStartDay: 1`。
- e2e:**不加**(本票无日历页面,UI 控件由组件测试覆盖;真实路径验收走手工用例)。
- 闭门:后端 `gradle build` + `integrationTest`;前端 `pnpm test` + `format`。

---

## 3. 手工测试用例
落档 `docs/testing/manual-cases/2026-12-15-YPJ-506.md`(清单同 §2.7,逐条勾)。

---

## 4. 开放决策

| # | 问题 | 选项 | 建议 |
|---|---|---|---|
| Q1 | 「周起始日」控件挂哪 | (a) 现有「基础」分区(release/milestone 之下);(b) 新开「时间」分区(未来工作制面板同处) | **(a)** — 1 处改动、零预埋;工作制面板另票时再迁。**待拍板** |

---

## 5. As-built(合并后回填)