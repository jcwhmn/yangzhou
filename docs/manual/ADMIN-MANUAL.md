# ADMIN-MANUAL — 安装与运维手册

> **这本手册给谁**:把 yangzhou 部署起来、并对它日常负责的人(自托管 / 运维 / QA)。想看「页面上怎么点」→ [USER-MANUAL](USER-MANUAL.md);想查「命令的参数细节」→ [CLI-MANUAL](CLI-MANUAL.md)。
>
> **怎么用这本手册**:按你要解决的问题找节,不按产品模块。容器细节的真相源是 [`docs/deploy/docker-compose.md`](../deploy/docker-compose.md)——本手册只给主线与日常动作,与其冲突时以它和脚本为准。

1. [我要把系统跑起来(从零安装)](#1-我要把系统跑起来从零安装)
2. [我要让团队进来干活(账号与权限)](#2-我要让团队进来干活账号与权限)
3. [我要保住数据和服务(日常运维)](#3-我要保住数据和服务日常运维)
4. [我想用命令行干活(yz CLI)](#4-我想用命令行干活yz-cli)

---

## 1 我要把系统跑起来(从零安装)

### 1.1 你需要准备什么

| 路线 | 适合 | 前置 |
|---|---|---|
| **容器常驻**(本节主线) | 给团队用的正式部署 | **JDK 25**(后端构建在宿主机跑一步)+ **Docker** + 一个外部 **PostgreSQL 18** 实例 |
| 源码直跑(开发态) | 先试用、改码调试 | JDK 25 + Node.js(pnpm 版本钉在 `web/package.json`)+ PostgreSQL——见根 README「Quick start」 |

### 1.2 五步起 prod

```powershell
# ① 建库(外部 Postgres;Flyway 首次启动自动建表)
createdb yangzhou            # 若还要 dev/test 环境,再建 yangzhou_dev / yangzhou_test

# ② 密钥:infra/compose/prod.env(gitignored,样例见 prod.env.example)填三项:
#    YANGZHOU_JWT_SECRET=     随机长密钥(缺省密钥被护栏拒绝)
#    YANGZHOU_DB_USERNAME=    YANGZHOU_DB_PASSWORD=
#    缺任一项 prod 起不来(fail-fast,不静默)

# ③(可选)附件存储:要上传附件才需要 rustfs(S3 兼容,9000/9001)
D:\code\mianyang\flow-engine\script\dev-infra.ps1 up

# ④ 起服务(web :3000,api :8080)
D:\code\mianyang\flow-engine\script\app-infra.ps1 build prod
D:\code\mianyang\flow-engine\script\app-infra.ps1 up prod      # 或一条 D:\code\mianyang\flow-engine\script\app-infra.ps1 rebuild prod

# ⑤ 验证
#    打开 http://localhost:3000 → 登录页 → 用你想要的用户名/密码(≥8 位)登录
```

**首账号即管理员**:全新服务器的第一个登录账号在登录时自动完成初始化,并自动获得全局管理权限(admin)。之后的管理动作都在 §2。

**装好了的标志**:登录进主页 → 建一个项目(KEY 为 2–10 位大写字母/数字)→ 能打开项目看板。

### 1.3 端口速记(背下来,防打错库)

| 端口 | 环境 | 数据库 | 用途 |
|---|---|---|---|
| **3000** web + **8080** api | prod | `yangzhou` | 团队日常,**真实数据** |
| 3001 web + 8081 api | dev | `yangzhou_dev` | 试验场,可整库丢弃 |
| 8082 api(无 web) | test | `yangzhou_test` | 自动化测试专用(E2E 会清库) |

> **纪律:脚本/自动化永远不许指向 8080**——打错实例 = 写错库。

### 1.4 升级代码

三环境共用同一对镜像(`yangzhou-api:local` / `yangzhou-web:local`)。`build` 会覆盖镜像;已在跑的容器不受影响,**哪个环境要吃到新代码就 rebuild 哪个**:

```powershell
D:\code\mianyang\flow-engine\script\app-infra.ps1 rebuild prod
```

容器编排细节(端口预检、compose 结构、调试改码不走容器的路数)见 [`docs/deploy/docker-compose.md`](../deploy/docker-compose.md)。

---

## 2 我要让团队进来干活(账号与权限)

### 2.1 给同事开账号

admin 登录 → 顶栏「**成员**」→「**新建账号**」:填**显示名 / 用户名 / 密码**,并**至少挂进 1 个项目**(系统要求建号必须入项目——账号天生带着协作场景)。建完把用户名密码交给同事,登录页登入即用。

### 2.2 分清三种「成员」

| 类型 | 能登录? | 什么时候建 |
|---|---|---|
| **登录账号** | ✓ | 真人同事,日常协作 |
| **虚拟成员** | ✗ | 不登录、只是能力评级载体的「人」(匹配引擎用):外部顾问、尚未入职的规划对象 |
| **游客**(过渡态) | ✓ 但无项目 | 被撤光了所有项目的账号——列表会提示「无任何项目,考虑禁用」 |

### 2.3 日常治理(都在成员管理页)

| 场景 | 动作 | 后果 |
|---|---|---|
| 同事忘密码 | 「重置密码」 | 新密码当场生效,**该账号所有已登录会话立即失效** |
| 同事离职 | 「状态」开关禁用 | 不能登录,数据与历史引用保留;复职再打开(比删号可逆) |
| 彻底清退 | 「删号」 | 有删号守卫:被 item/评论/工时引用的历史不悬空 |
| 授予/收回管理权 | 「admin」列勾选 | **最后一个 admin 不可被收权**(自己那行的开关同样是锁定的) |

### 2.4 权限一句话

- **admin** = 全局兜底,所有项目、全部权限(首账号自动是);
- 项目里的 **editor** = 管理该项目(item 归置、成员、sprint 等;建项目的人自动成为该项目 editor);
- **viewer** = 能干活(item 全操作)但没有管理权。

### 2.5 自己改密码

右上角「账号」菜单自助改密——改完所有旧会话失效,需重新登录(同 2.3 重置密码的安全语义)。

---

## 3 我要保住数据和服务(日常运维)

### 3.1 数据在哪、怎么备份

- **所有业务数据都在外部 Postgres 的 `yangzhou` 库里**;应用容器本身无卷,`down` 不丢数据。
- 手工备份(自动化备份另票):

  ```bash
  docker exec <postgres容器名> pg_dump -U <db用户> yangzhou > backup-$(date +%F).sql
  # 恢复:psql -U <db用户> yangzhou < backup-xxx.sql
  ```

- **不要动外部 postgres 容器**:它是多项目共享实例;`app-infra.ps1 down` 只停应用容器,不碰它。

### 3.2 看日志

```bash
docker logs yz-prod-api-1 --tail 100   # 后端
docker logs yz-prod-web-1 --tail 100   # 前端
```

### 3.3 日常命令速查

```powershell
D:\code\mianyang\flow-engine\script\app-infra.ps1 status prod     # 在不在跑
D:\code\mianyang\flow-engine\script\app-infra.ps1 rebuild prod    # 改码/升级后重建 = build + up
D:\code\mianyang\flow-engine\script\app-infra.ps1 down prod       # 停(数据在外部库,不丢)
```

### 3.4 常见坑速查

| 症状 | 原因与处理 |
|---|---|
| prod 起不来,报 JWT | `infra/compose/prod.env` 缺失或没配 `YANGZHOU_JWT_SECRET` |
| 报 `Could not resolve placeholder 'YANGZHOU_DB_USERNAME'` | prod.env 缺数据库凭据两项 |
| 容器连不上库 | 外部 Postgres 没起/没监听 5432;容器内走 `host.docker.internal`,不是 localhost |
| 端口被占 | `netstat -ano | findstr :3000` 按 PID 杀;**严禁 `taskkill /IM node.exe`**(会误伤本机其它进程) |
| 页面全是网络错误 | 前端 `BACKEND_URL` 是构建期固化的(容器内恒为 `http://api:8080`),改它要重建 web 镜像 |
| CLI 中文乱码 | 先 `chcp 65001`,或换 Git Bash |

---

## 4 我想用命令行干活(yz CLI)

### 4.1 什么时候用 CLI

不开网页:批量建 item、在脚本/CI 里查项目与可行性、日常在终端里顺手操作。CLI 是 OpenAPI 契约的瘦客户端,web 能做的核心动作它都能做。

### 4.2 三条命令上手

```bash
backend/script/yz login --server http://localhost:8080 -u <你的用户名>   # Windows: yz.cmd;密码交互输入
backend/script/yz items list <项目KEY>
backend/script/yz feasibility <项目KEY>     # 可行性 / 技能差距
```

- 会话按实例分存:`~/.yangzhou/sessions/<host>-<port>.json`,多实例并存互不干扰;过期重登即可。
- **`--server` 指谁就写谁的库**:日常 = 8080,试验 = 8081,8082 是自动化主场别碰(同 §1.3 端口表)。

### 4.3 完整命令参考

[CLI-MANUAL](CLI-MANUAL.md)——五分钟上手、「我要……」场景速查、认证与会话、全部命令参考、JSON 与脚本化、导入导出、排障(安装与构建见 [backend/cli/README.md](../../backend/cli/README.md))。
