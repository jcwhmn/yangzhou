# spec 0288 — YPJ-458 CLI README 全面重写(命令参考 + 示例 + 会话语义 + 排障)

> 2026-12-12 立稿。来源:YPJ-458 票面(6h,V36)+ YPJ-435 发现 + YPJ-167 §4 收敛遗留(「完整参考链 backend/cli/README.md」)。CLI README 是 CLI 的门面,要能独立回答「怎么用」;保持中文,英文版不在本票。
> **用户补充拍板(2026-12-12,spec 评审时)**:
> ①组织立场 = 用户意图场景优先,**不按 CLI 技术分节开篇**——同 YPJ-167「按最终用户要解决什么问题组织」原则;全量命令参考降为附录殿后。
> ②**README 与 MANUAL 分家**:README 收回简介位(是什么/安装/构建/测试),用户立场全量手册另立 `docs/manual/CLI-MANUAL.md`(与 USER-MANUAL/ADMIN-MANUAL 同族);**0287 否决备选②(CLI-MANUAL 独立文件)被本拍板推翻**(当时否决理由是「与 458 改 README 冲突、双真相源」——分家后 README 简介+链接、MANUAL 单一真相源,冲突理由不复存在)。

## ① 需求(范围 / 非目标 / 影响面)

**产出**:①重写 `backend/cli/README.md`(收简介位:是什么/安装/构建/测试与发布,~80 行内);②新建 `docs/manual/CLI-MANUAL.md`(用户立场全量手册,17 noun、37 命令);③同步链接面:根 README 中英 Documentation 两行 + ADMIN-MANUAL 两处 → 指向 CLI-MANUAL。顺带修 `Main.kt` 两处「PM 日常 = 8081」旧话术(2026-10-30 端口重排前遗留,与 environment.md prod=8080 矛盾)。

**两份文档分工**(分家后):

- `backend/cli/README.md`(简介位,面向「找到这个目录的人」):
  - yz 是什么、什么时候用(几行;不开浏览器管完一天)
  - 安装(Releases 三件套 jar/yz/yz.cmd)· 构建(`./gradlew :cli:jar` fat-jar + dev wrapper 缺 jar 自动构建)
  - 测试与发布:单测/SmokeTest 跑法(`gradle :cli:test`)+ 手工 smoke 清单(现文整体移入,不删)
  - 结尾一行:**用法全量 → [docs/manual/CLI-MANUAL.md](../../docs/manual/CLI-MANUAL.md)**(五分钟上手/场景速查/认证与会话/命令参考/JSON 脚本化/导入导出/排障)
- `docs/manual/CLI-MANUAL.md`(用户立场,面向「要用 yz 干活的人」):
  - 开篇一问一答:「yz 是什么、什么时候打开它」+ 实例端口三组速记
  - §1 **五分钟上手**:从装好到第一次可行性判定,按用户第一次使用的心路走(装 → 连对实例登录 → 建项目/item → 看可行性),不解释原理
  - §2 **「我要……」场景速查**(核心节):用户意图句式 → 命令 → 深潜小节锚点,五类意图分组:
    - 记录与推进我的一天(建 item / 改状态 / 评论 / 看列表 / 指派)
    - 排期与节奏(挂 sprint / 排期 / 看板排序 / sprint 建改)
    - 让引擎帮我判断(自评能力 / 建成员与组 / 可行性 / 候选建议)
    - 数据搬进搬出(export / import / Linear 灌入)
    - 脚本与自动化(--json / 退出码 / CI 判绿)
  - §3 认证与会话(你会在什么时候被要求登录):什么时候要重登 / 切换 / 会被踢
  - §4 **命令参考(全量,按 noun)**:40+ 命令逐个条目(票面验收硬要求)
  - §5 JSON 与脚本化 · §6 导入导出 · §7 排障

**非目标**:不复制 OpenAPI(链 `/scalar` 与 `backend/script/api.http`);不写业务概念教程(链根 README/CONTEXT);不出英文版(票面明确);不动 CLI 行为逻辑(除两处文案);不新增命令。

**影响面清单**(功能/行为变更五列;行为变化仅 CLI 输出文案 2 处):

| 面 | 回答 |
|---|---|
| 入口 | `yz --help` 输出(login 行重写);无 YPJ 项目警告行(Main.kt:322);链接面更新:根 README 中英 Documentation 两行 + ADMIN-MANUAL 头部导航与 §4 共 4 处 → 改指 `docs/manual/CLI-MANUAL.md`(现链文本「yz 命令详解」语义应指手册);CLI README 仍保留并被链接,不断链 |
| 数据面 | 零——纯文档 + 两处字符串,不触库不触迁移 |
| 视图 | 无 UI 变化 |
| 可观测面 | 无——不动活动日志/组时间线(常驻台账不涉及) |
| 反向操作 | 不适用——文案可 revert,无状态 |

测试冲击:SmokeTest usage 锚点 = 纯命令名清单(help lists trunk commands),不含「PM 日常」文案——重写 login 行不红;锚点要求全部命令名保留,命令参考按 usage 全覆盖即可满足。

## ② 详细设计

### 文件改动计划

| 文件 | 改动 |
|---|---|
| `docs/manual/CLI-MANUAL.md` | 新建,用户立场七节(下) |
| `backend/cli/README.md` | 收简介位重写(是什么/安装/构建/测试与发布 + 手册链接;smoke 清单移入,不删) |
| `README.md` / `README.zh-CN.md` | Documentation 节链行改指 CLI-MANUAL(两份镜像同步) |
| `docs/manual/ADMIN-MANUAL.md` | 头部导航与 §4 参考链改指 CLI-MANUAL(2 处) |
| `backend/cli/src/main/kotlin/yangzhou/cli/Main.kt` | :35 usage login 行与 :322 无 YPJ 项目提示,删 8081 当「PM 日常」的指向(→ 8080 为默认/PM 日常,8081 标注 dev 仅手工测试) |

否决备选:①命令参考从 usage 自动生成——usage 是单行 help,参考需 flag 表+示例,过度工程,弃;②手册放 `backend/cli/MANUAL.md`——用户手册已归 `docs/manual/` 家族(USER/ADMIN),CLI-MANUAL 同族同位,弃;③英文版——票面明确不做,弃。

### CLI-MANUAL 七节内容设计(事实全部读码实锤,2026-12-12;写作立场:每节从用户意图起笔,命令机制随场景带出)

1. **五分钟上手**(用户第一次使用):安装(两种方式一句话,详见 README)→ 连对实例登录(端口三组速记表)→ 首个 item → 第一次可行性判定;每步「输入→输出」实拍式示例,不展开原理。
2. **「我要……」场景速查**(核心节,意图句式为行首):五类意图分组(见①结构),每行 = 意图 → 命令一行 → 锚点跳深潜节;意图覆盖日常全闭环(记事/推进/排期/团队判定/搬运/自动化),场景从 dogfood 实际用法取材(票面验收⑤的用户主路径即本节主链)。
3. **认证与会话**(你会在什么时候被要求登录):每 server 一份 `~/.yangzhou/sessions/<slug>.json` + `~/.yangzhou/current` 指针;旧单文件 `session.json` 幂等迁移留备份;`use` 切换不动 token、无会话报错引导先 login;bootstrap/login 回退(409/400,YPJ-68 短密码);**同端重登踢旧会话**(server 侧 blacklist kick,401 code=SESSION_REPLACED 文案「会话已在别处登录」vs 普通失效,YPJ-370);**TTL:web 8h / cli 720h=30d**(yz 恒传 clientType=cli;配置键 `yangzhou.jwt.ttl-hours-web/-cli` 回退 `ttl-hours: 720`,改后容器 rebuild 生效)——票面「runtime 24h?」存疑处按此实锤结论写。
4. **命令参考(全量,按 noun 附录)**:login/use/attrs/members/teams/projects/items/sprints/milestone/release/caps/feasibility/candidates/assign/log/export/import 分节;每命令:用法行(与 usage 一致)+ flag 含义与默认值 + 至少 1 条「输入→输出」真实示例;login 缺省 server = `http://localhost:8080`(Main.kt:313 实锤)。
5. **JSON 与脚本化**(把 yz 接进你的脚本):`--json` 输出与 OpenAPI 同构;退出码 0=成功 / 1=失败(exitProcess(1) 单出口 Main.kt:24;--help 退出 0,YPJ-119);**解析一律走 --json,别解析中文表格输出**;CI 判绿示例。
6. **导入导出**(搬家与灌数据)(实锤 ExportImport.kt):JSON 全保真 `format=yangzhou-items/1`(树 ref/parent、type、状态名、requirement;导入拓扑序创建、编号重排、状态按名回放,round-trip 语义等价);CSV = 手写 RFC4180 子集(引号/双写转义);Linear 头映射 Title/Status/Labels → 标题/状态/presence 需求,`属性>=N` 生效、缺失属性自动建 label、未知状态名静默落默认态;大批量每 100 条打印进度。
7. **排障**(出错了先看这里):错误码表对齐 GlobalExceptionHandler 实码(BAD_REQUEST/VALIDATION/UNAUTHORIZED/FORBIDDEN/NOT_FOUND/GONE/CONFLICT/METHOD_NOT_ALLOWED/INTERNAL)+ CLI 侧 SESSION_REPLACED;401 双文案与重登指引;连接失败 fail-fast 文案;中文乱码 chcp 65001;**实例打错后果**(8082 = test 自动清库、写错库不可逆)。

(开发与发布 = 构建/wrapper/smoke 清单/与 API 的关系 → 归 CLI README 简介位的「测试与发布」,不进手册。)

### Main.kt 文案修正(2 处)

- `:35` usage login 行:删「PM 日常实例用 http://localhost:8081」→「默认 http://localhost:8080(prod/PM 日常);dev 用 --server http://localhost:8081(仅手工测试)」同款语义;「同端新登录会踢掉旧会话」保留。
- `:322` 无 YPJ 项目提示:重登指引 8081 → 8080(PM 数据在 prod)。

### 实施配套(一次性,不落 repo)

实现时以脚本比对 `yz --help` 全命令清单 vs MANUAL 命令参考条目(票面验收①),列差异即修;比对脚本用完即弃,不进仓库。

## ③ 手工测试用例(验收 = 票面 6 条)

- [ ] 脚本比对:`--help` 命令清单与 README 命令参考逐条一致(差异即修)
- [ ] 每个大类 ≥1 条「输入 → 输出」真实示例,命令可在 **test 8082** 复跑
- [ ] 会话语义一节与 `SessionStore.kt` 实际行为一致(多实例分存 / 同端踢会话 / 过期 30d)
- [ ] 排障错误码表与 `GlobalExceptionHandler` 实际 code 一一对应
- [ ] 用户主路径:按 MANUAL 从零完成 登录 → 建项目 → 建 item(带预估)→ 挂 sprint → 看板/可行性查询(§1 五分钟上手即此路径)
- [ ] 场景速查表条目全为用户意图句式,意图 → 命令 → 深潜节锚点全部有效;日常闭环五类意图无缺口
- [ ] 链接面:根 README 中英 + ADMIN-MANUAL 4 处链接指向 CLI-MANUAL 且全部可达(死链 0);CLI README ≤ ~80 行保持简介位
- [ ] `yz --help` 与无 YPJ 项目警告不再把 8081 称为 PM 日常; SmokeTest 仍绿(锚点命令名全保留)

manual-cases 落档:按 development.md 例外条款**免落档**——文档票(行为变化仅 2 处文案,SmokeTest 锚点覆盖命令面,示例可在 8082 复跑即回归),PR 描述注明本条理由。
