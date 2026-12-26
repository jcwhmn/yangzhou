# manual/assets — 截图重拍流程(可复现)

> 2026-12-12 固化(YPJ-459)。手册 22 张截图(`NN-名称.png`,宽 **1264**)中任何一张需要重拍时,按本流程走,不需要回忆。

## 光源

- **实例**:dev 常驻环境(web 3001 + api 8081)。未跑先起:`D:/code/mianyang/flow-engine/script/app-infra.ps1 up dev`(起停细则见 `docs/agent/environment.md`)。
- **数据**:ACME 演示项目(`示例产品 ACME`),由 `backend/script/dev-seed-acme.mjs` 生成,覆盖看板/Overview/迭代/甘特/工时/站会/回收站/详情判定等全部展示视图。**永不用 prod(3000/8080)真实数据**——仓库公开,真实项目名/人名进 git 历史即永久公开。
- **登录**:dev 引导账号 `me`(密码自设,≥8 位;首登自动 bootstrap)。测试凭据一律不入库:api.http 用 `http-client.private.env.json`,截图采集用 `YZ_CAPTURE_PASSWORD`。

## 步骤

1. 确认 dev 在跑(3001/8081 有监听)。
2. **重建种子(每次重拍前必做)**:`cd backend/script && node dev-seed-acme.mjs`。幂等(删 ACME 重建,只动 ACME);日期相对"今天"计算——超期红/将到期/包络随重跑刷新,不重跑则隔天截图全是超期。
3. 浏览器开 `http://localhost:3001`,登录,窗口宽 **1264**(视口高度随意,截图用整页)。
4. 进入 `http://localhost:3001/p/ACME`,按下表逐页整页截图,替换 `NN-名称.png` 同名文件。
5. 逐张对照「必备内容」确认;核对 `docs/manual/USER-MANUAL.md` 引用无死链。

## 各图入口与必备内容

| 文件 | 入口 | 必备内容 |
|---|---|---|
| `05-flow.png` | 项目侧栏 **Flow** | 七张图有数据:WIP 堆叠、按 Type、吞吐、Cycle/Lead 散点、CFD、Velocity、Burnup(Aging 数据少显示「暂无数据」属预期) |
| `06-gantt.png` | 项目侧栏 **甘特** | 父行包络(灰)+「MVP 验收 1/2」「R1.0」徽标、1 条超期红条(ACME-3)、blocked 徽标、今天蓝竖线;**展开「已完成(1)」**再截 |
| `08-time.png` | 项目页头 **工时** | 项目合计非零(约 6h45m)、按人/按 Type 条形、按天曲线 |
| `17-standup.png` | 顶栏 **站会** | 右上成员选 **me**(缺省选第一个非虚拟成员,首屏为空);三栏有数:昨日完成 1 / 今日名下 / 阻塞中 |
| `18-recycle-bin.png` | 顶栏 **回收站** | ≥1 条已删 item(种子含「待删草稿」) |

其余 17 张(登录后各页/详情/设置面板)同法:入口对应页面,整页截图替换同名文件即可。

## 已知噪音(dev 库历史所致,非 ACME 种子问题)

- 站会是 **workspace 级**视图:今日名下/阻塞会混入 dev 库其它手测项目(ROL116/DEMO1107/T104Z 等)的残留票。
- 回收站可能残留其它项目旧删除记录。
- 要彻底干净需清理 dev 库手测项目——属数据变更,另立票决策,勿顺手删。
