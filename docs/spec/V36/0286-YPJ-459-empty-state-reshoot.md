# spec 0286 — YPJ-459 重拍五张空态截图 + 固化截图流程

> 2026-12-12 立稿。来源:YPJ-459 票面。用户已拍板两处:**①方案 A——只写步骤文档 + 手工截图,不做 Playwright 截图脚本**;**②最小范围——只重拍五张空态**(甘特/工时/站会/回收站/流程),其余 17 张旧图不动。

## ① 需求

`docs/manual/assets/` 现有 22 张截图取自 2026-11 旧手册,其中 5 张是空态图,放进手册等于没内容:

| 文件 | 页面 | 空态问题 |
|---|---|---|
| `05-flow.png` | 流程视图 | 无流转连线可看 |
| `06-gantt.png` | 甘特 | 无包络/里程碑/超期红 |
| `08-time.png` | 工时 | 无计时与汇总 |
| `17-standup.png` | 站会 | 无昨日完成/今日名下/阻塞 |
| `18-recycle-bin.png` | 回收站 | 空列表 |

数据源:**dev 实例(3001/8081)的 ACME 演示项目**(spec 0285 / YPJ-460 已交付 `backend/script/dev-seed-acme.mjs`,实测探针确认五视图全有内容)。永不用 prod(8080)真实数据。

范围:
- 重拍上述 5 张,替换原文件,文件名不变(`NN-名称.png`),尺寸与现有图一致(**1264 宽**)。
- 新增 `docs/manual/assets/README.md`:固化可复现截图流程(实例、种子数据重建命令、窗口宽度、每张图的入口路径与必备内容)。
- `docs/manual/USER-MANUAL.md` 引用这 5 张的行(L85/91/342/348/369)不变(文件名未变),逐处核对死链。

非目标:
- 不做 Playwright 截图脚本(用户拍板①A)。
- 不重拍其余 17 张(最小范围②)。
- 不动根 README:核查确认根 README 仅引用 12 张**非本票**图(13/03/04/07/10/12/14/15/22/21),对这 5 张零引用,无「待重拍」标注残留。
- 不改 ACME 种子脚本;发现数据缺口另立票。

## ② 详细设计(文件改动计划)

| 文件 | 改动 |
|---|---|
| `docs/manual/assets/05-flow.png` | 替换:ACME 流程视图,五态 workflow 带流转配置 |
| `docs/manual/assets/06-gantt.png` | 替换:ACME 甘特,包络 + 里程碑/Release 徽标 + 1 超期红 |
| `docs/manual/assets/08-time.png` | 替换:ACME 工时,ACME-2 三条 + ACME-3 跨天两条,汇总非零 |
| `docs/manual/assets/17-standup.png` | 替换:ACME 站会,**右上角切到 ME**(spec 0285:缺省选 jcw 首屏为空),昨日完成 1 / 今日名下 / 阻塞 ACME-3 |
| `docs/manual/assets/18-recycle-bin.png` | 替换:ACME 回收站,1 条已删 item(待删草稿) |
| `docs/manual/assets/README.md` | 新增:重拍步骤文档 |

否决的备选:
- **Playwright 截图脚本进 repo**:用户拍板不做(方案 A),手工截图即可复现。
- **沿用票面原案的「QA 项目 + 手工 API 造数」**:spec 0285 的 ACME 种子已落地且带相对今天的时间锚,直接复用,不再造第二套数据。
- **顺带更新根 README 甘特/工时引用**:核查无引用,无动作(外科手术边界)。

流程步骤(截图当日执行,细节落 `assets/README.md`):
1. dev 实例在跑(3001 web + 8081 api;未跑:`script/app-infra.ps1 up dev`)。
2. 重建种子:`cd backend/script && node dev-seed-acme.mjs`(幂等,只动 ACME;日期相对今天,超期红/包络随重跑刷新)。
3. 浏览器开 `http://localhost:3001` 登录 dev 账号,窗口宽 **1264**。
4. 按五张图逐页截图替换 assets 下同名文件。
5. 核对 USER-MANUAL 死链 0。

## ③ 手工测试用例(验收清单)

- [ ] 五张图均为有数据状态:甘特见包络+里程碑徽标+超期红;工时见计时条目与汇总;站会(ME)见昨日完成/今日名下/阻塞;回收站见 1 条;流程视图见五态流转。
- [ ] 尺寸与旧图一致(1264 宽)。
- [ ] USER-MANUAL 引用五张图路径全部有效(死链 0)。
- [ ] 图内无 prod 项目名/真实人名(只有 ACME/张三/李四/王五虚构数据)。
- [ ] `docs/manual/assets/README.md` 步骤可照做复现(光源:dev 实例、种子命令、1264 宽)。

纯文档票,免落档 `docs/testing/manual-cases/`(development.md 2026-11-22 例外条款,PR 描述注明)。

## As-built

> 2026-12-12 完工(dev 8081 实测,种子重跑后当日截图)。

- 五张全部替换,尺寸与旧图**逐张完全一致**:05-flow 1264×1772、06-gantt 1264×983、08-time 1264×983、17-standup 1264×625、18-recycle-bin 1264×625。
- `docs/manual/assets/README.md` 新增(光源/种子重建/1264 宽/五图入口与必备内容/已知噪音)。
- USER-MANUAL 22 个唯一文件引用 + README 10 个,死链 0;两文件正文零改动(文件名未变,README 对这五张零引用,spec ② 预判成立)。
- 与 spec 偏差一处:**甘特需展开「已完成(1)」再截**(spec 只写截图,实操发现默认折叠,已补进 README 步骤表)。
- agent-browser 对 MUI Select/甘特折叠钮的合成点击不触发 React onChange(信任事件缺 handler 命中),改用 DOM `el.click()`;此坑记入本会话经验,不进 repo(与产品无关)。
- 已知噪音(README「已知噪音」节留痕):站会 workspace 级混入 dev 手测残留票(ROL116/DEMO1107/T104Z/WTEST,含一条键为 YPJ 的 dev 测试项目残留,易被误读为 prod——实为 dev 库 V25 期狗粮测试项目,非 prod 数据);回收站混入 DEMO1107-8 旧删除。清理 dev 残留属数据变更,不在本票范围,另立票决策。
- 验收清单逐条:五图有数据 ✓ / 尺寸一致 ✓ / 死链 0 ✓ / 无 prod 数据(仅 dev 手测残留,见上)✓ / 步骤文档落档 ✓。
