# 0408 —— YPJ-260 甘特依赖连线:FS 箭头 SVG(含 YPJ-426 内容合并)

> 票:YPJ-260(V43 甘特图2,原 spec 0161 从 YPJ-209 拆出)· 作者:老大 · 2026-12-26
> **合并声明**:YPJ-426「甘特图依赖连线(FS 箭头)渲染」(2026-12-12 提出)与本票是同一功能,按 0408 一次交付。
> 426 额外要求(动工前先读甘特 SRS、依赖锚行起点语义与 HoverCard 一致、FF/SS/SF 不做)已并入本文 §4/§5/§6;若你不同意合并,拆回时以本 spec 为 260 范围、426 另立。

## 1. 目的与范围

在甘特可见行之间绘制 **FS(Finish-to-Start)依赖箭头**:前置条右端 → 后继条左端,SVG 折线 + 箭头。

- **做**:后端 `GanttDto` 增 `dependencies` 扁平清单(唯一 REST 契约变更);前端 SVG overlay 层 + 端点注册表;跨行折线、滚动/缩放/行高变化跟随;过滤/折叠后端点缺失不画;`api.http` 段 + `GanttApiTest` 契约断言 + vitest 几何纯度测试 + e2e。
- **不做**:FF/SS/SF 类型(依赖模型现为隐式 FS,无类型列;用户已拍板暂不支持);拖拽改依赖(209 是拖日期,不含连线);依赖编辑 UI;关键路径高亮(211 另票);自动联动重排(212 另票)。

## 2. 术语

- **FS 箭头**:前置(被依赖)的结束端 → 后继的起始端的连线;依赖语义 `item.dependsOnItemObjectId`(item = 后继,dependsOn = 前置)。
- **端点注册表**:渲染后按 itemId 收集条几何(左端 x、右端 x、行 y),供 SVG 覆盖层取点;缺失即不画。

## 3. 数据语义(唯一契约变更)

`GET /api/projects/{key}/gantt` 响应新增字段:

```json
{ "rows": [...], "dependencies": [ { "fromItemId": "<前置 uuid>", "toItemId": "<后继 uuid>" } ] }
```

- 仅包含**两端都在本次返回 rows 内**的依赖(scope 过滤后自洽,前端不需再过滤;但仍按端点缺失缺省不画,兜底折叠行)。
- 语义:`fromItemId` = 前置(dependsOn),`toItemId` = 后继。
- 零 schema 变更(`item_dependency` 表已存在,`ItemDependency(itemObjectId, dependsOnItemObjectId)`)。
- **契约同步强制**:`backend/script/api.http` 增 Gantt 段的 dependencies 断言;`GanttApiTest` 增字段集断言(防白名单式静默丢字段——A114 同型教训)。

## 4. 分支真值表

| # | 输入 | 期望 |
|---|---|---|
| 1 | A → B 依赖,两行均可见且有条/点 | 一条折线 + 箭头,A 右端 → B 左端 |
| 2 | A 在后(行序靠下) | 折线按需绕行(同列时 S 形),不穿过条体遮挡文字(视觉:半透明描边) |
| 3 | 前置 A 行被 scope 过滤掉 | 不画该箭头(单端缺失即跳过) |
| 4 | 前置 A 折叠隐藏(子行折叠) | 不画(端点注册表无几何) |
| 5 | 依赖两端同一行(自环,数据异常) | 不画(防御) |
| 6 | 无 start/due 的票(未排期/仅锚点) | 以端点**点**中心为端点(点也有几何);无几何 → 不画 |
| 7 | 依赖锚行(§5.3 借锚位) | 端点 = 该行实际绘制位置(锚点即起点);HoverCard 的「依赖落位」提示与之同源 |
| 8 | 跨行多条依赖交叉 | 全部绘制,不加避让算法(V1 不做线路优化) |
| 9 | 缩放/滚轮/行序变更 | 箭头随几何重算(依赖注册表在渲染后 effect 更新) |
| 10 | 完成态(折叠进已完成组) | 仅当两端都在已完成组内可见时绘制;组折叠则不画 |

## 5. 切片

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 后端契约 | `GanttDto.dependencies` + service 组装(复用 `depSnapshot` 已有依赖行,零额外查询)+ `GanttApiTest` + `api.http` | `gradle test` / `integrationTest` / api.http |
| S2 前端几何(纯函数) | `depsGeometry.ts`:`buildArrows(dependencies, registry)` → `{from,to,path}`;越界/缺失跳过 | vitest(真值表 1/3/5/6 条) |
| S3 渲染层 | `DepArrows.tsx` SVG overlay(abs 定位,随 scroll/缩放/行高);行组件上报几何 | vitest(渲染存在/缺失)+ tsc |
| S4 e2e | A→B 箭头可见;过滤掉端点后消失 | `e2e:web/e2e/gantt-deps.spec.ts` |

## 6. 开放决策(请人复核)

1. **426 合并**(见头部声明):建议合并,理由=同功能同代码面,拆开会产生两份 spec 与两次 e2e 覆盖。**若不同意,请明示,我拆回。**
2. **端点几何的获取方式**:①DOM 上报(`PlanBar` 渲染后 `getBoundingClientRect` + 容器偏移,精度高但依赖布局/effect 时序)vs ②坐标推算(用 `xOf(anchors)` + 行高常量计算,纯函数可测、无布局依赖,但与条的真实宽度可能有 1–2px 偏差)。**建议 ②**(纯函数可测、无 layout thrash,甘特已有 x 换算体系;偏差用端点留白 6px 吸收)。
3. **视觉规格**:线宽 1px、色 `text.disabled`、箭头实心三角 6px;是否加 hover 高亮关联(鼠标悬停条时高亮其依赖线)?**建议 V1 不加**(另票,需要 hover 状态与条组件耦合)。

## 7. 验收标准

- [ ] A→B 依赖箭头可见,端点贴合条几何(±6px)
- [ ] 过滤/折叠导致端点缺失 → 箭头消失
- [ ] `GanttDto.dependencies` 字段集断言 + `api.http` 段(Flyway 零改动)
- [ ] 缩放/滚动后箭头跟随(±2px)
- [ ] FF/SS/SF 不实现(不可选)
- [ ] `gradle test`+`integrationTest` / `tsc` / `vitest` / `ratio` / visual-lint 绿;e2e 归 QA

## 8. 影响面

```
backend/api/.../project/ProjectService.kt        GanttDto.dependencies + 组装(复用 depSnapshot)
backend/api/src/integrationTest/.../GanttApiTest.kt  字段集断言
backend/script/api.http                          Gantt 段 dependencies 断言
web/app/p/[key]/gantt/types.ts                   GanttDto 类型 + dependency 行
web/app/p/[key]/gantt/utils/depsGeometry.ts      (新)箭头几何纯函数 + 单测
web/app/p/[key]/gantt/components/DepArrows.tsx   (新)SVG overlay
web/app/p/[key]/gantt/page.tsx                   overlay 挂载 + 几何注册表联动
web/e2e/gantt-deps.spec.ts                       (新)S4
```