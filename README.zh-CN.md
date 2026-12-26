# yangzhou

[English](./README.md)

开源项目管理系统——以**匹配引擎**为核心:Requirement × Capability 撮合,单人模式输出技能差距与可行性分析("这项目我做得起吗?该提升什么?"),团队模式输出分配建议("这事该谁做?")。

Kotlin · Spring Boot 4 · PostgreSQL · Next.js · CLI-first · AGPL-3.0

状态:核心已可用,开发者日常自用 dogfood 中——开发本系统的票就开在本系统里。

## 30 秒场景

你有一个想法,或者刚接下一摊活,想先判断做不做得起。

**输入**——一个 item,挂上它需要的能力:

| 需求(attribute) | 等级要求 |
|---|---|
| Java | ≥ 3 |
| 前端 | 不分级(会用就行) |
| K8s | 不分级 |

加上你自己的能力:Java 4、前端 未评级、K8s 无。

**输出**——逐条判定,外加一个聚合信号:

- `✓ 有余` Java(4 ≥ 3,超配不炫耀)
- `△ 有但未评级` 前端(会,但你自己没评级,差距未知——不假装能算)
- `✗ 缺能力` K8s
- 聚合:**红**,缺门 1 · 总差距 0 级

判读:能自己做,除了 K8s 那块。团队模式同理——把成员能力换成团队所有人的,按**缺门少 → 总差距小**排序(不搞加权打分,每人附逐条理由,引擎建议、人拍板)。

![item 详情·判定页:需求逐条给出✓/△/✗,底部是缺口与总差距](docs/manual/assets/13-item-verdict.png)

## 能力一览

|  |  |
|---|---|
| **看板** — 列即状态,workflow 是数据(可配置流转);拖拽改状态,乐观更新<br>![看板](docs/manual/assets/03-project-home.png) | **项目 Overview** — 状态分布 + 可行性信号聚合(✓全满足 / △有差距 / ✗有缺门)+ 我的待办 + 风险 + 迭代进度<br>![Overview](docs/manual/assets/04-overview.png) |
| **表格视图** — 任意列组合、筛选、排序、存成命名视图;超期与可行性一列可见<br>![表格](docs/manual/assets/07-table.png) | **迭代** — 起止窗口、燃尽图、状态分布、成员负载、拉入 item<br>![迭代](docs/manual/assets/10-sprint-detail.png) |
| **需求与判定** — item 挂 `(属性, ≥等级)`;判定逐条给出 ✓有余 / △差 N 级 / △未评级 / ✗缺能力,附「缺门 N · 总差距 M 级」<br>![需求](docs/manual/assets/12-item-requirements.png) | **我的能力** — 自评 1–4 级或「未评级」;改动即时反映到所有项目的可行性<br>![我的能力](docs/manual/assets/14-capabilities.png) |
| **词表** — workspace 级属性字典:kind(skill/label/custom)× 是否分级,一套词表供需求与能力共用<br>![词表](docs/manual/assets/15-attributes.png) | **项目设置** — Release / Milestone 段按需开关,关掉不删数据<br>![项目设置](docs/manual/assets/22-project-settings.png) |
| **成员池** — 谁可被指派/进候选,带忙闲状态(有进行中 item / 空闲)<br>![成员池](docs/manual/assets/21-members-pool.png) | 另有:**甘特图**(只读,包络 + 里程碑)、**工时**(计时器 / 补录 / 导出)、**站会**、**回收站**、**通知**、**搜索**、**依赖 / 检查清单**、**评论与变更日志**、**附件** |

> 截图取自用户手册(示例数据 QA 项目,非真实项目)。甘特图与工时视图的截图尚为旧手册的空态,待重拍。

## 特性

- **匹配引擎**:item 挂需求(skill/label + 可选等级 1–4),member 挂能力;逐条判定 ✓满足 / ✓有余 / △差 N 级 / △未评级 / ✗缺能力;项目级红黄绿聚合,rollup 取最差
- **分配建议**:谁来做?按缺门少 → 总差距小排序,附逐条判定作理由;**无加权打分**,保持可解释——引擎建议,人拍板
- **Item 同质树**:唯一工作单元 Item,`parentId` 无限嵌套,type 是属性不是实体;编号前缀即项目(CHE-1)
- **看板 / Backlog / Sprint / Milestone / Release**:列即状态,workflow 是数据(模板预填、可微调),不是代码
- **时间维度**:起止日期、只读甘特、工时记录(计时器 + 手动补录)、Excel 导出
- **协作**:站会视图、item 依赖、检查清单、回收站、通知、驾驶舱
- **GitHub 集成**:仓库挂载、分支/PR 关联 item、按需拉取提交历史(轮询兜底)
- **附件**:S3 兼容存储(rustfs),随 item 走
- **CLI-first**:`yz` 覆盖全操作面;JSON/CSV 导入导出;REST API 配 OpenAPI + Scalar 文档(`/scalar`)

## 核心概念

| 概念 | 一句话 |
|---|---|
| Workspace | 数据与管理归属的最高容器(单租户时隐形) |
| Project | 工作容器:item 编号序列 + workflow + 视图 |
| Item | 唯一工作单元(不叫 Task/Issue),同质树无限分级 |
| ItemGroup | Item 的命名集合(v1 即 Sprint);只是工作组织维度,**不进匹配输入** |
| Attribute | 统一属性词表,`kind` 细分 + `leveled` 开关,Workspace 级 |
| Requirement | Item 侧需求:`(attribute, min-level?)`,缺省按 presence 匹配 |
| Capability | Member 侧能力:`(attribute, level?)`,未评级只算 presence |
| Member | 人员;角色永不进匹配输入(角色翻译成分级技能需求) |

## 快速开始

依赖:**JDK 25**、**Node.js**(pnpm 版本由 `web/package.json` 的 `packageManager` 锁定)、**PostgreSQL 18**(默认连 `localhost:5432`)。

本地起步用 **dev profile**(库 `yangzhou_dev`,凭据已写在 `application-dev.yml`),跑在 8081,不碰真实数据。

```bash
# 1) 建库(空库也行,Flyway 自动建表)
createdb yangzhou_dev

# 2) 后端 → http://localhost:8081(dev profile 库;端口显式给,避免与本机 8080 实例撞)
cd backend
./gradlew :api:bootRun --args='--spring.profiles.active=dev --server.port=8081'   # Windows: gradlew.bat

# 3) 前端 → http://localhost:3000(Next 把 /api 反代到 BACKEND_URL)
cd web
pnpm install
BACKEND_URL=http://localhost:8081 pnpm run dev
# 若 3000 已被本机 PM 实例占用:BACKEND_URL=http://localhost:8081 pnpm exec next dev -p 3001

# 4) CLI(空库首登自动 bootstrap,密码不少于 8 位)
cd ..
backend/script/yz login --server http://localhost:8081 -u me -p <你的密码>
backend/script/yz items list YPJ
backend/script/yz feasibility YPJ          # 可行性 / 技能差距
```

Windows 控制台跑 CLI 用 `backend/script/yz.cmd`(jar 缺失时自动构建)。

**附件(可选)**:上传附件要 S3 兼容存储,缺它其余功能照常:

```powershell
D:\code\mianyang\flow-engine\script\dev-infra.ps1 up      # rustfs 9000/9001;status / down 同理
```

### 常见起步问题

| 现象 | 原因 |
|---|---|
| 启动报 `Could not resolve placeholder 'YANGZHOU_DB_USERNAME'` | 用了 default(prod)profile。本地起步请加 `--args='--spring.profiles.active=dev --server.port=8081'` |
| 前端页面全是网络错误 | `BACKEND_URL` 没指到后端端口(默认 8080,dev 是 8081) |
| CLI 提示「该实例没有 YPJ 项目」 | 连的是空库或 test 库,不是你的日常实例 |
| 中文输出乱码 | 先 `chcp 65001`,或改用 Git Bash |

## 部署

三套 profile 常驻容器(prod 3000+8080 / dev 3001+8081 / test 8082 仅 API),postgres 为外部共享实例。操作手册:`docs/deploy/docker-compose.md`;起停用 `D:/code/mianyang/flow-engine/script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>`。

prod(default profile)**不带默认库凭据**,必须提供 `YANGZHOU_DB_USERNAME` / `YANGZHOU_DB_PASSWORD`(容器经 `infra/compose/prod.env` 注入,样例见 `prod.env.example`)。

## 测试

```bash
cd backend
./gradlew build             # 单元 + 静态检查(ktlint)
./gradlew integrationTest   # 集成,用 Testcontainers,需 Docker

cd web
pnpm test                   # 组件/hook 测试 + 覆盖率门禁
pnpm exec playwright test   # E2E:需 test 后端(8082)与 web/e2e/.env(模板 .env.example)
```

E2E 与 `backend/script/api.http` 都只在 test 环境跑(8082),细节见 `docs/agent/testing.md`。

## 文档

- `docs/adr/` — 架构决策记录(三层容器 / Item 同质树 / 统一属性 / monorepo)
- `docs/spec/` — 版本规格,每版本一个文件
- `docs/architecture/` — PlantUML 类图
- `docs/requirement/` — 需求规格(PRD / SRS)
- `docs/manual/USER-MANUAL.md` — 用户手册
- `docs/manual/ADMIN-MANUAL.md` — 管理员手册(安装 / 账号 / 运维)
- `docs/manual/CLI-MANUAL.md` — yz 命令详解

## License

[AGPL-3.0](./LICENSE)。2026-10 从 MIT 迁移:已发布的 MIT 历史版本对既有 fork 保持 MIT 不变,此后的版本以 AGPL-3.0 发布。