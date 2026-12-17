# Spec 0285 — YPJ-460 dev 演示项目种子数据(ACME,可重建)

> 2026-12-12 立稿。来源:YPJ-460 票面。用户已拍板两处:**①脚本进 repo(node mjs,非手工步骤)**;**②workflow 保持代码缺省,不向 prod YPJ 项目看齐**。

## 0. 影响面清单(影响面硬门,五列)

| 面 | 回答 |
|---|---|
| 入口 | `cd backend/script && node dev-seed-acme.mjs`(仅手工按需,截图前跑);零新端点、零产品代码改动 |
| 数据面 | 只写 dev 库 `yangzhou_dev`(8081)。写:`project`(ACME)/`status`/`item`/`requirement`/`attribute_definition`/`member`/`capability`/`item_group`(sprint)/`milestone`/`release`/`time_entry`/`comment`/`checklist`/`dependency`/`project_member`;删:`DELETE /api/projects/ACME?force=true`(物理删,仅 ACME 一棵树)。**不建迁移、不改 schema** |
| 视图 | 无代码改动;产出供看板/Overview/表格/迭代/甘特/工时/站会/回收站/详情判定页截图 |
| 可观测面 | 复用既有活动日志/组时间线(写操作自带),无新设施 |
| 反向操作 | 幂等:重跑 = 删 ACME 再建;词语/成员按名字复用(不删共享词表与成员,避免影响 dev 其它手测项目) |

## ① 需求(票面转述)

现有 `docs/manual/assets/` 22 张截图里甘特/工时/站会/回收站是**空态图**,放进 README/手册等于没内容。缺的不是构图(1264 宽可复用),是**一套结构合理、看不出是测试残渣的演示数据**。dev 库现有 22 个手测项目全是流程试验残渣(T163A/T104S1/TZ…),不能对外截图。

目标(票面原文即验收):

1. 词表(workspace 级):分级 skill —— 后端开发 / 前端开发 / 数据库 / 测试;不分级 skill —— 部署;label —— 性能 / 安全。
2. 成员(虚拟):张三(后端 L4、前端 L3)、李四(后端 L3、前端 L4、部署)、王五(后端 L2)。
3. 项目 ACME「示例产品 ACME」:workflow 五态(To Do / In Progress / In Review / QA / Done)。
4. Item 约 8 个:1 个 epic + 3 个子项;需求让**判定三态(✓ 有余 / △ 差 N 级 或 未评级 / ✗ 缺能力)同项目内各出现一次**,聚合信号**红黄绿都有样本**。
5. 迭代:迭代 1(进行中,3 个 item,其中 1 个 Done → 燃尽图有历史)、迭代 2(规划中)。
6. Milestone「MVP 验收」(有截止日期)、Release「R1.0」(含 3 个 item)。
7. 起止日期让甘特有包络,并留 **1 个超期 item**(红色)。
8. 工时:迭代 1 里 2 个 item 各 2–3 条补录(跨不同天)。
9. 依赖 1 对、检查清单 2 项(1 完成 1 未完)、评论 2–3 条。
10. 回收站:删 1 个 item 留痕。
11. 名字/标题全虚构;**不得出现真实项目名/人名/凭据**。
12. 可重建:`backend/script/dev-seed-acme.mjs`,重跑即重置,**只动 ACME**,不碰其它项目。
13. 时间锚定:日期相对"今天"算(迭代 1 = 今天 −7 天 ~ 今天 +7 天),否则一年后截图全超期。

### 非目标

- 不写 spec/手册正文(YPJ-459 负责重拍与手册同步)。
- 不做 Playwright 截图脚本(YPJ-459 的可选项)。
- 不改产品代码、不加迁移、不动 prod(8080)/test(8082)。

## ② 详细设计(代码级)

### 文件

| 文件 | 动作 |
|---|---|
| `backend/script/dev-seed-acme.mjs` | 新增。纯函数(日期算/数据表/校验)+ `main()`,风格对齐 `api-http-coverage.mjs` |
| `backend/script/dev-seed-acme.test.mjs` | 新增。`node --test`:日期锚定、幂等所需的名字匹配、词表数据形状 |
| `docs/agent/environment.md` | 补一节「dev 演示数据 ACME(截图专用,勿改勿删)」+ 跑法 |
| `docs/manual/assets/README.md` | 若存在则补一句指向 seed 脚本;不存在则跳过(不新建) |
| `docs/testing/manual-cases/2026-12-12-YPJ-460.md` | 新增。手测用例 |

### 安全护栏(硬)

`dev-seed-acme.mjs` 写数据,**必须**在入口做目标校验,校验失败直接 `exit 1` 且不发任何请求:

- `--server` 缺省 `http://localhost:8081`;
- 仅当 host 为 `localhost`/`127.0.0.1` **且** port 为 `8081` 才放行;其它(8080 prod / 8082 test / 远程)一律拒,提示「本脚本只写 dev(8081)演示库」。
  理由:8080 是 PM 真实数据;8082 是自动化主场;写错库不可逆。

token:缺省读 `~/.yangzhou/sessions/localhost-8081.json` 的 `token`(`--token` 可覆盖);文件缺失 → 报错并提示先 `yz use http://localhost:8081` + `yz login`。

### 幂等策略

1. `DELETE /api/projects/ACME?force=true` —— 404 视为"本来就没有",继续;其它错误中断。
2. 词表 `POST /api/attributes`:先 `GET /api/attributes`,**按 name 存在即复用**;存在但 `kind`/`leveled` 与期望不符 → **报错中断**(不静默改共享词表,dev 其它手测项目也在用这份词表)。
3. 成员 `POST /api/members`:同上按 `displayName` 复用;能力用 `PUT /api/members/{id}/capabilities` 逐条覆盖(幂等)。
4. 其余全部落在 ACME 内(随第 1 步整棵删掉),无需额外清理。
5. **被截图者的能力**:当前登录人(`yz` session 的成员)也写入一套能力(后端开发 L3、前端开发 未评级、其余无)。否则被截图人的判定全 ✗,红黄绿做不出来。仅写能力,不改其姓名/角色。

### 数据表(逐条可对照验收)

词表(6 条):

| name | kind | leveled |
|---|---|---|
| 后端开发 | skill | true |
| 前端开发 | skill | true |
| 数据库 | skill | true |
| 测试 | skill | true |
| 部署 | skill | false |
| 性能 / 安全 | label | false |

成员能力:

| 成员 | 后端开发 | 前端开发 | 数据库 | 部署 | 测试 |
|---|---|---|---|---|---|
| 张三 | 4 | 3 | — | — | — |
| 李四 | 3 | 4 | — | 有 | — |
| 王五 | 2 | — | — | — | — |
| 当前登录人 | 3 | 未评级 | — | — | — |

Item(8 个;`parent` = 父 item):

| # | 标题 | status | parent | 需求 | 对登录人的判定 |
|---|---|---|---|---|---|
| 1 | 示例产品 ACME v1(epic,type=goal) | In Progress | — | 后端开发 ≥3 | ✓ 满足 → **绿** |
| 2 | 订单下单流程 | In Progress | 1 | 后端开发 ≥3, 前端开发 ≥2 | ✓ + △ 未评级 → **黄** |
| 3 | 支付联调 | In Progress(超期) | 1 | 后端开发 ≥3, 数据库 ≥2 | ✓ + ✗ → **红** |
| 4 | 报表导出 | Done | 1 | 后端开发 ≥1 | ✓ 有余 → **绿** |
| 5 | 管理后台列表 | To Do | — | 前端开发 ≥2 | △ 未评级 → **黄** |
| 6 | 性能压测 | In Review | — | 后端开发 ≥4 | △ 差 1 级 → **黄**；labels = 性能 |
| 7 | 灰度发布 | To Do(迭代 2) | — | 部署(不分级), 后端开发 ≥2 | ✗ 缺「部署」+ ✓ → **红** |
| 8 | 待删草稿 | To Do | — | — | —(建后在最后一步删除 → 回收站 1 条) |

> **label 不进匹配引擎**(CONTEXT.md):「性能 / 安全」走 `PUT /api/items/{id}/labels`,不当需求挂(后端 400 拒)。

迭代 / 里程碑 / 发布:

- 迭代 1「迭代 1」active,`startDate = today−7`,`endDate = today+7`;成员 #2 / #3 / #4。
- 迭代 2「迭代 2」planned,`startDate = today+8`;成员 #7。
- Milestone「MVP 验收」`targetDate = today+3`;gate items = #3、#4。
- Release「R1.0」`targetDate = today+10`;挂 #2、#3、#4(`PUT /api/items/{id}/release-membership`)。

工时(跨天,`startedAt/endedAt` 显式给,不用 `minutes` 的"按 now 回推"):

- #2:today−3 90min、today−2 120min、today−1 60min。
- #3:today−5 45min、today−2 90min。

依赖 / 清单 / 评论:

- #3 depends on #2(`POST /api/items/{3}/dependencies`,`dependsOnItemId = #2`)。
- #2 清单 2 项:「联调支付网关」done=false、「回归下单主路径」done=true。
- #2 评论 2 条 + #3 评论 1 条(自然产生通知)。

超期:#3 的 `dueDate = today−2` → 甘特/表格红色。

### 日期锚定实现

单一入口 `const today = new Date()`(本地零时),辅助 `day(offset)` 返回 `yyyy-MM-dd`;所有日期一律经它推导,**不写字面日期**。`--today yyyy-MM-dd` 仅供测试与重拍对齐,缺省取真实今天。

### 否决备选

- 手工步骤序列写文档(票面 ②):用户已拍板取脚本;文档只留跑法。
- 迁移/seed SQL 直插库:绕过 API 会漏活动日志与组时间线,截图里站会/时间线会空;且违背「API-first」。弃。
- 复用 prod 数据:仓库公开,真实项目/人名进 git 历史即永久公开。弃。

## ③ 手工测试用例

见 `docs/testing/manual-cases/2026-12-12-YPJ-460.md`(U1 跑一次 → 8 项视图逐条、U2 重跑幂等、U3 护栏拒 8080、U4 无真实名字自查)。

## ④ 开放决策清单

1. ~~脚本 vs 手工步骤~~ → 脚本(用户 2026-12-12 拍板)。
2. ~~workflow 五态是否删 QA~~ → **保持代码缺省**(`ProjectService.defaultStatuses` 仍种 QA 五态,已查码实锤),不向 prod YPJ 项目看齐(用户 2026-12-12 拍板)。
3. ~~label 的判定语义~~ → **label 不进引擎**(CONTEXT.md 明确),「性能」挂 `item_label` 而非需求;缺 `△ 差 N 级` 样本改由 #6(后端开发 ≥4 vs 登录人 L3)承担。

## ⑤ As-built

2026-12-12 完工(实测于 dev 8081,连跑两次结果一致)。

**落地**:`backend/script/dev-seed-acme.mjs`(纯函数导出 + `main`,风格对齐 api-http-*.mjs)+ `dev-seed-acme.test.mjs`(9 例 node --test,全绿)。

实测数据探针(2026-12-12,API 直调,非推断):

| 验收点 | 实测 |
|---|---|
| 项目 | `ACME` 五态 `To Do / In Progress / In Review / QA / Done`,与代码缺省一致 |
| 判定三态 | ACME-1 green(✓),ACME-2 yellow(✓+△未评级),ACME-3 red(✓+✗),ACME-4 green(✓有余),ACME-5 yellow(△),ACME-6 yellow(△差 1 级),ACME-7 red(✗+✓有余);项目 rollup=RED |
| 迭代 | 迭代 1 active 恰含 ACME-2/3/4(其中 ACME-4 Done);迭代 2 planned 含 ACME-7 |
| 燃尽 | `metrics/burndown` total=3,actual 序列有历史 |
| 甘特 | 包络 2026-12-05 ~ 2026-12-24;ACME-3 overdue=true;里程碑/Release 徽标在行上 |
| 工时 | ACME-2 三条 90/120/60 = 270min;ACME-3 两条 45/90 = 135min,跨天 |
| 站会 | 选 **ME** 后:昨日完成 1(ACME-4)、今日名下含 ACME-1/2/3/5/6、阻塞含 ACME-3 |
| 回收站 | ACME-8「待删草稿」1 条 |
| 清单/依赖/评论 | ACME-2 清单 2 项(1 完成);ACME-3 依赖 ACME-2 且 blocked=true;评论 2+1 |

**实现中踩到的两处事实(已写进脚本注释)**:

1. **激活 sprint 必须在 item 开工之后**:`To Do → 进行态` 会自动把票拉进当前 active sprint(YPJ-120,`added_reason=reopen`)。先激活会把 backlog 的 epic / 性能压测一起吸进迭代 1,迭代成员就不是票面要的 3 个。
2. **直建目标态不产 `status_changed` 活动**:所以 item 一律先建在 To Do 再 PATCH 迁移,否则站会「昨日完成」/燃尽/甘特时间锚全丢。

**额外的 dev-only 一步**:站会按**自然日**筛 `status_changed` 活动,API 无法指定活动时间 → 脚本末尾用 `docker exec postgres psql` 把 ACME-4 那条活动回拨到昨天(仅 dev,已在护栏内)。不是产品代码,不走迁移。

**新发现的产品缺陷(已立票 YPJ-461)**:`DELETE /api/projects/{key}` 不清 `release` → 有 Release 的项目必 409 `fk_release_project`。种子脚本暂在 API 层绕过(先逐项摘 release 成员、删 release,再删项目);YPJ-461 修完可删掉绕行。

**截图时的注意事项(转 YPJ-459)**:

- 站会页缺省选「第一个非虚拟成员」(dev 上是 `jcw`),首屏是空的 → 截图前先在右上角切到 **ME**;且站会是 workspace 全项目的,今日/阻塞里会混入其它 dev 手测项目的残留票(dev 库历史所致,非本种子问题)。
- 看板只显示 active sprint 成员 + 其祖先链,故 ACME-1(epic 不在迭代)作为父链上下文出现,ACME-5/6 在 Backlog 视图。