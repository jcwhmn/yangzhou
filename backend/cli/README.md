# yz — yangzhou CLI

`yz` 是 yangzhou 的命令行客户端(OpenAPI 契约的瘦客户端,CLI 本身无业务逻辑):管项目、管 item、自评能力、查可行性——不开浏览器管完一天。何时用 yz、会话与实例怎么管、40+ 命令逐个参数:

**→ 用法全量见 [CLI-MANUAL](../../docs/manual/CLI-MANUAL.md)(五分钟上手 / 「我要……」场景速查 / 命令参考 / 脚本化 / 导入导出 / 排障)。**

## 安装(Releases)

从 [GitHub Releases](../../releases/latest) 下载 `yz-<v>.jar` + `yz`(bash / macOS / Linux)+ `yz.cmd`(Windows),置于同一目录:

```bash
./yz login --server http://localhost:8080 -u me   # Windows: yz.cmd login ...
./yz items list YPJ
```

## 构建

```bash
cd backend && ./gradlew :cli:jar        # Windows: gradlew.bat :cli:jar
# 产物:cli/build/libs/yz-<version>.jar(fat-jar,一命令运行)
```

开发 wrapper:`backend/script/yz.cmd` / `backend/script/yz`(jar 缺失时自动构建)。

## 测试与发布

- 单测/冒烟:`./gradlew :cli:test`——含进程级 SmokeTest(零网络):`--help` 退出 0、主干命令锚点齐全,防「加命令忘 usage / 发版未运行」
- 手工 smoke 清单(每版本发版前过一遍):

前置:API 已启动(任一实例:prod 8080 / dev 8081 / test 8082)。下列用例会建项目与属性,建议用 test 或 dev,会话文件已删(模拟首登)。

- [ ] `login --server <URL> -u me -p <密码>` → `已登录:<URL>`;再跑一次(server 已初始化)→ 仍成功(自动 login)
- [ ] `attrs create Java` → `属性 Java(skill/分级)已创建`;`attrs create 后端 --kind label` → 类型 label 不分级
- [ ] `attrs list` → 表格含上述属性;`--json` → JSON 数组
- [ ] `caps set Java 4` → `已设置:Java = 4`;`caps set 架构`(无数字)→ `未评级`;`caps set Java 9` → 错误:等级只能是 1-4
- [ ] `caps list` → 表格(Java=4、架构=未评级);`caps rm 架构` → `已移除`
- [ ] `projects create CHE chess` → `项目 CHE 已创建`;重复 key → 409 错误
- [ ] `projects list` → 表格(含 CHE,三态 workflow)
- [ ] `items create CHE "架构决策落地" --req "Java>=3" --req "架构>=2"` → `已创建 CHE-1:...`
- [ ] `items create CHE "websocket" --req "Java"` → presence 需求(不带等级)
- [ ] `items list CHE` → 表格:编号/状态/标题/需求(`Java≥3,架构≥2`)
- [ ] `items move <itemId> "In Progress"` → `已迁移:CHE-1 → In Progress`(itemId 从 `items list --json` 取);非法状态名 → 错误并列出可用状态
- [ ] `feasibility CHE` → 聚合信号(✔/△/✗)+ 逐条判定行(形态同 DOMAIN.md:有余/差 N 级/缺能力/未评级)
- [ ] `feasibility CHE --json` → 与 API `/api/projects/CHE/feasibility` 同构 JSON
- [ ] `feasibility CHE --item <itemId>` → 单 item 判定
- [ ] 未登录(删会话文件后)任意命令 → `错误:未登录...`
- [ ] `export CHE --file che.json` → `已导出 N 个 item`;文件含 format/yangzhou-items/1、树、type、状态名、requirement
- [ ] `import CHE2 che.json` → 编号重排(CHE2-1..N),round-trip(export→import→export)语义等价:标题/type/状态/需求/树一致
- [ ] `export CHE --csv` → 扁平列;含逗号/引号的字段正确加引号
- [ ] `import CHE3 linear.csv`(Title,Status,Labels 头)→ 标签→presence 需求,`属性>=N` 生效;缺失属性自动建 label;未知状态名静默落默认态
- [ ] 大批量:1000 item JSON 导入可用,每 100 条打印进度
- [ ] 中文与 ✓△✗ 在 Windows 控制台不乱码(CLI 强制 UTF-8 输出)

### 团队(V2)

- [ ] `yz candidates CHE-1` → 候选表(名次/成员/性质/信号/缺门/差距)+ 逐条判定;`--json` 同构
- [ ] `yz assign CHE-1 小李` → `已指派:CHE-1 → 小李`;不存在成员 → 错误并列出可用名单
- [ ] `yz assign CHE-1 --clear` → `已取消指派:CHE-1`
- [ ] KEY-N 解析:`CHE-1` 等项目编号自动换 itemId

## 凭据存储与威胁模型

token 明文存 `~/.yangzhou/sessions/<server>.json`:POSIX 下文件 600 / 目录 700;Windows 尽力而为收紧 ACL(依赖 NTFS 用户目录默认权限,不做 DPAPI 加密)。防线与 gh/aws 等主流 CLI 同级:防其他低权限本地用户偷读,不防同机管理员 / root / 物理接触——任何明文文件方案(含 600)对此无效;DPAPI 属可选增强,未做。跨机打包目录时勿带上 sessions。

## 与 API 的关系

CLI 不含业务逻辑——所有校验(词表存在性、等级范围、状态迁移约束、防环)都在 API;CLI 只是编排与展示。新增能力先在 API(契约),CLI 加一行调用。
