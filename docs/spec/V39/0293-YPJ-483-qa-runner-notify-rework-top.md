# 0293 — YPJ-483:QA Runner 出口通知补全 + 打回置顶

**状态:** 待用户过目(过目后才编码)
**日期:** 2026-12-14
**来源:** YPJ-409 试用期首轮实跑复盘;用户拍板 3 决策(退回通知 / createPr 通知 / 打回置顶)
**性质:** 行为变更票(script/qa-runner,Node);后端零改动

---

## 0. 影响面清单(五列,前置硬门)

| 面 | 结论 |
|---|---|
| 入口 | runner `--once` 唯一入口;退回路径 4 条(return-dev / anomaly-nobranch / anomaly-noplan / build-fault)+ createPr 路径;dev agent 手工搬回为纪律,非代码 |
| 数据面 | 零表改动。写:既有 activity(status_changed / assigned)、item.boardOrder(复用 applyBoardOrder 既有写入,零新 SQL);读:GET /api/projects/{key}/board |
| 视图 | 看板:退回票落在 In Progress 列**顶部**;Slack/toast 新增两类消息(QA 退回 / PR 已建) |
| 可观测面 | activity 已覆盖既有设施,零新增;通知本身不入 activity(非领域事件,不触 activities-group-timeline / events-item-activity 台账) |
| 反向操作 | 通知失败 catch 不阻断(模块既有约定);置顶后用户可自由重排(apply 幂等);退回后 dev 修完重移 QA 既有闭环不变;置顶失败不影响状态迁移已生效 |

---

## 1. 需求(范围/非目标)

**通知原则(2026-12-14 用户拍板):球落到用户手上、或需要用户编排时,必通知。**

| 出口 | 下一动作 | 通知 |
|---|---|---|
| manualTest(待手工测试) | 用户测 | 已有,不动 |
| alertEnv(环境故障) | 用户处理 | 已有,不动 |
| **退回开发**(QA fail + 3 类异常) | 用户唤起 dev agent | **新增** |
| **createPr(PR 已建→In Review)** | 用户审阅合并 | **新增(Q1)** |

**打回置顶(2026-12-14 用户拍板):** runner 退回 In Progress 一律列顶(现 YPJ-238 跨列迁移沉底 max+1);dev agent 手工测试 fail 搬回同规则(workflow.md 惯例句)。

**非目标:** 后端零改动;不做通知聚合/去重/设置项;不动 manualTest/alertEnv 既有文案;dev agent 搬回置顶不做代码(纪律);不动 PR 已开跳过逻辑(F6)。

---

## 2. 详细设计(代码级)

**改 2 文件 + 1 文档**:`script/qa-runner/api.mjs`、`script/qa-runner/main.mjs`、`docs/agent/workflow.md`(1 句)。

### 2.1 api.mjs 加两个薄封装
```js
board(key)               // GET /api/projects/{key}/board → BoardDto{active, items[]}
applyBoardOrder(key, itemIds) // POST /api/projects/{key}/board-order/apply {itemIds}
```
(board 响应 = 当前 active sprint 的平铺 items,含 status/boardOrder,spec 0166/0169 既有。)

### 2.2 sendBack 统一加通知 + 置顶(main.mjs)
签名 `sendBack(api, cfg, row, statusName, reason)`;setStatus + assign 之后追加:

```js
// 通知(决策 1):退回即告用户;失败不阻断
await notify(cfg, {
  title: `${row.number} QA 退回`,
  lines: [row.title, reason, "已回 In Progress(置顶)"],
}).catch(() => {});
// 置顶(决策 2):board → 过滤 In Progress 列(按 boardOrder 升序,剔除本票)→ apply [本票, ...余序]
try {
  const b = await api.board(cfg.project);
  const rest = b.items
    .filter((i) => i.status === "In Progress" && i.itemId !== row.itemId)
    .sort((a, b2) => (a.boardOrder ?? 0) - (b2.boardOrder ?? 0))
    .map((i) => i.itemId);
  await api.applyBoardOrder(cfg.project, [row.itemId, ...rest]);
} catch (e) {
  console.log(`[qa] ${row.number} 置顶失败(不阻断):${e.message}`);
}
```

- **覆盖路径一处收口**:return-dev / anomaly-nobranch / anomaly-noplan / build-fault 全部经 sendBack → 一处改动全覆盖;调用点各传 reason(如 `api.http 红:${n} 处`、`缺「## 验证清单」段落`、`缺分支引用`、`编译错`)。
- **置顶失败不回滚状态**:状态迁移已生效,票可见性优先级高于列位;失败留 console 供诊断。
- **否决备选**:`board-order/move` dir=up 循环冒泡(N 次调用且 N 不确定,否决);单元素 apply(未列条目次序在 spec 0169 宽容语义中无「省略保持原序」保证,否决);后端加「移到列顶」专用端点(行为变更票扩成后端票,否决——apply 既有能力足够)。

### 2.3 createPr 成功后通知(main.mjs,决策 Q1)
PR 建立**或**已有 open PR 跳过(F6)之后,均发:
```js
await notify(cfg, {
  title: `${row.number} PR 已建,待审阅`,
  lines: [row.title, prUrl],
}).catch(() => {});
```
(既有 `successComment` 仅 e2e/apiHttp 有值时才写,维持不变;通知独立于 comment 条件。)

### 2.4 workflow.md 一句惯例
§手工测试(第 7 步)后补:「dev agent 搬回 In Progress 时一律置顶(`board-order/apply`,同 runner 自动打回)」。

### 2.5 测试面
runner 单测只覆盖纯函数(queue/verdict/checklist);本次全部为 wiring(副作用编排),无新纯函数,**不加单测**(与既有 wiring 口径一致);验证靠 §3 手工用例。

---

## 3. 手工测试用例

落档:`docs/testing/manual-cases/2026-12-14-YPJ-483.md`(C1/C2/C3,见该文件)。
要点:QA 阶段 runner 走 main 版(旧版,manualTest 路径已存在,够用);**C1/C2/C3 验证新行为必须切 `feat/YPJ-483-qa-notify-rework-top` 分支跑 runner**;临时票验证后由用户清理(删票/删分支/关 PR)。

---

## 4. 开放决策
无(三决策 2026-12-14 已拍板;置顶失败语义=不阻断,采纳模块既有「通知失败绝不阻断」同款原则)。

## 5. As-built(合并后回填,2026-12-15)

1. **实现落点与 spec 一致**:`api.mjs` +`board`/`applyBoardOrder`;`main.mjs` `sendBack(+reason)` 一处收口(5 个调用点:缺分支/远端分支缺失/编译错/缺清单/验证红)+ `pinTop`;`createPr` 后通知。后端零改动。
2. **验收实锤只有 C1**:YPJ-489(测试票,误落 QA)因「缺分支引用」被 runner 打回——用户亲眼确认 In Progress + 列顶 + assign 回开发。**C2(PR 已建通知)/ C3(老出口不回归)未单独复验**,用户在票面 comment 以「通过」整体确认(PR #451 body 已逐条标注,未打包宣称)。
3. **运行面实锤**:483 自身经 QA Runner 跑过 3 轮——第 1 轮因票面段落误写 `## 验收清单` 被打回(规则正确,票面错);第 2/3 轮清单解析出 3 条 manual test → 转 Manual Test + 通知,与设计一致。
4. **附带产出**:`docs/agent/workflow-flow.puml`(生命周期状态机 + Runner 全部出口,2 图,本地 jar 编译通过;PNG 不入库),workflow.md 加指针。
5. **验证**:`node --test script/qa-runner` 27 例绿(无新增纯函数,spec §2.5 口径不加单测);`node --check` 两文件通过。
6. **未做(如实记)**:main.mjs 工作副本 CRLF → LF 归正(仓库 `.gitattributes` eol=lf),非语义改动。
