# spec 0287 — YPJ-167 ADMIN-MANUAL(安装部署 + 账号管理 + 运维)

> 2026-12-12 立稿。来源:YPJ-167 票面 + README 线 handoff。用户已拍板三处:**①方案 A——不拆子票,范围收敛为「三节一链接」**;**②§4 CLI 正文划给 YPJ-458**(已进看板),ADMIN-MANUAL 只留入口节;**③手册按「最终用户要解决什么问题」组织,不按技术模块组织**。

## ① 需求(范围/非目标)

产出 `docs/manual/ADMIN-MANUAL.md`,面向「把系统部署起来并对它负责的人」(自托管/运维/QA)。按四个用户目标组织,不按产品结构组织:

| 用户问题 | 对应票面范围 |
|---|---|
| 我要把系统跑起来(从零安装) | §1 系统安装:前置、prod.env、app-infra、首账号 bootstrap、端口速记 |
| 我要让团队进来干活(账号与权限) | §3 账号管理:**按 YPJ-166 已落地现实写**(admin 建号/重置密码/禁用复职/删号/授收 admin/自助改密/三种成员),替换票面过时的「单真人账号现状说明」 |
| 我要保住数据和服务(日常运维) | §2 运维:pg_dump 备份、日志、命令速查、常见坑 |
| 我想用命令行干活(CLI) | §4 收敛为一节入口(何时用 CLI/三命令上手/实例纪律),**完整参考链 `backend/cli/README.md`**(YPJ-458 重写中,以它为准) |

事实真相源分工(单一真相源,不复制):容器细节 = `docs/deploy/docker-compose.md`(操作细节以其为准);终端用户日常 = `USER-MANUAL.md`;CLI 命令面 = `backend/cli/README.md`。

非目标:USER-MANUAL 重写、CI/CD 流水线文档、CLI 命令参考(→YPJ-458)、备份自动化(另票)、PDF 版本。

## ② 文件改动计划

| 文件 | 改动 |
|---|---|
| `docs/manual/ADMIN-MANUAL.md` | 新建,四节(上述结构) |
| `README.md` / `README.zh-CN.md` | Documentation 节各加一行链接(两份镜像,同结构纪律) |

否决备选:CLI 独立成 `docs/manual/CLI-MANUAL.md` ——与 458(改 `backend/cli/README.md`)冲突,重复真相源,弃;§1 全文复制 docker-compose.md ——双真相源,改链接引用,弃。

勘察实锤(2026-12-12,全部已验证):
- prod.env 三必填:JWT_SECRET / DB_USERNAME / DB_PASSWORD(`prod.env.example`);
- bootstrap:登录页首账号自动初始化并成 admin(USER-MANUAL §2.1 + dev 实测),密码 ≥8 位(README Quick start);
- 成员管理页实拍(dev 8081):新建账号弹层 = 显示名/用户名/密码/项目(至少 1 个);重置密码/删号/禁用开关/admin 勾选/最后 admin 保护(自身行锁定)/游客提示「无任何项目,考虑禁用」;
- 容器名 `yz-prod-api-1`/`yz-prod-web-1`(docker ps 实测);pg_dump 现状 = environment.md 与 docker-compose.md 各一句;
- 端口三组与镜像共享语义(docker-compose.md §一/三)。

## ③ 手工测试用例(验收)

- [ ] 新机器按 §1 五步可起 prod 并完成首账号初始化(用户主路径;agent 侧以 docker-compose.md 与实测事实核对,真机复验归用户)
- [ ] §2 每个操作都能在成员管理页找到对应控件(与 dev 实拍一致)
- [ ] 全部链接有效(死链 0);与 docker-compose.md 无内容复制(只有链接)
- [ ] 无真实凭据/人名进文档

纯文档票,免落档 manual-cases(development.md 2026-11-22 例外条款,PR 注明)。

## As-built

> 2026-12-12 完工。

- `ADMIN-MANUAL.md` 按「四问」组织(跑起来/让团队进来/保住数据/命令行干活),每节开头即用户问题,控件/命令全部来自 dev 实拍与仓库事实(spec ② 勘察清单逐条落文)。
- 与 docker-compose.md 分工:只链不抄,手册内冲突条款显式声明以它为准。
- README 中英两份 Documentation 节各加一行,同结构镜像(436 纪律)。
- 死链 0(3 个相对链接全验证);无真实凭据进文档(prod.env 只写字段名,密码只写 ≥8 位规则,不写 scratch 凭据)。
- 留给用户复验:真机从零按 §1.2 五步走一遍(验收主路径);§3 控件与实际版本如有出入以 UI 为准回报。
