# yz 手册 — 用命令行管 yangzhou

> 这本手册给谁:要用 yz 干活的人(记事、推进、排期、问引擎、跑自动化)。装好与构建 → [backend/cli/README.md](../../backend/cli/README.md);页面操作 → USER-MANUAL;命令参数速查 → §4。

**yz 是 yangzhou 的命令行客户端**(OpenAPI 契约的瘦客户端,CLI 本身无业务逻辑):不开浏览器管完一天。什么时候打开它:

- 日常操作熟练后,命令比页面点得快
- 写脚本 / CI 自动化(§5)
- SSH 远程环境没有浏览器

**先认实例(打错实例 = 写错库,不可逆)**:

| 实例 | API(yz 连这个) | web | 用途 |
|---|---|---|---|
| prod | `http://localhost:8080` | 3000 | 本机部署,PM 日常(dogfood,真实数据) |
| dev | `http://localhost:8081` | 3001 | dev profile,仅手工测试 |
| test | `http://localhost:8082` | — | 自动化唯一主场(**自动化会清库**) |

yz 的会话指向哪个实例,命令就写哪个库——动手前用 `yz use`(不带参数)确认当前指向(§3)。

## 1. 五分钟上手

按第一次使用的心路走一遍(每步「输入 → 输出」都是真实形态):

```bash
# ① 连对实例登录(缺省连 prod 8080;密码 ≥8 位;全新服务器第一个登录的账号自动初始化为 admin)
java -jar yz.jar login -u me -p ********
已登录:http://localhost:8080
实例项目:YPJ

# ② 建个试验项目(自动带三态 workflow:To Do / In Progress / Done)
java -jar yz.jar projects create DEMO 演示
项目 DEMO 已创建

# ③ 建能力词表、给自己评一个等级
java -jar yz.jar attrs create Java
属性 Java(skill/分级)已创建
java -jar yz.jar caps set Java 3
已设置:Java = 3

# ④ 建第一条带需求的 item
java -jar yz.jar items create DEMO "接入登录" --req "Java>=3"
已创建 DEMO-1:接入登录

# ⑤ 问引擎:这个项目现在做得成吗?
java -jar yz.jar feasibility DEMO
项目 DEMO → ✔ 全满足(缺门0 · 总差距0级)
DEMO-1   接入登录                ✔
```

装不好或想源码构建:见 [backend/cli/README.md](../../backend/cli/README.md)。终端里 `yz` 不带命令 = 全量用法一行式;本手册 §4 是逐命令版。

## 2. 「我要……」场景速查

每行:意图 → 命令(参数细节跳 §4 对应小节)。

### 记录与推进我的一天

| 我要…… | 命令 |
|---|---|
| 记一件要做的事(可带需求) | `items create <KEY> <标题> --req "Java>=3"`(§4.6) |
| 看某项目有哪些票 | `items list <KEY>`(§4.6) |
| 看一张票的详情 / 评论 | `items show` / `items comments`(§4.6) |
| 把票推进到下一状态 | `items move <KEY-N> "In Progress"`(§4.6) |
| 关票(带关闭理由) | `items move <KEY-N> "Done" --reason done`(§4.6) |
| 在票上留个备注 | `items comment <KEY-N> <文本>`(§4.6) |
| 指派 / 取消指派 | `assign <KEY-N> <成员名\|--clear>`(§4.13) |
| 在浏览器里打开这张票 | `items open <KEY-N>`(§4.6) |
| 建关联分支 / 看提交历史 | `items branch` / `log <KEY-N>`(§4.6 / §4.9) |

### 排期与节奏

| 我要…… | 命令 |
|---|---|
| 建 sprint | `sprints create <KEY> <名称>`(§4.7) |
| 把票挂进 / 移出 sprint | `items assign <KEY-N> <sprint名\|backlog>`(§4.6) |
| 给票定起止日期 | `items schedule <KEY-N> 2026-12-15`(§4.6) |
| 排看板列内顺序 | `items boardorder <KEY-N> <目标序号>`(§4.6) |
| 整列重排 | `items boardorder-apply <KEY-N>...`(§4.6) |
| 改 sprint 状态 | `sprints move <KEY> <名> active`(§4.7) |
| 看里程碑 / 发布进度 | `milestone list` / `release list`(§4.8) |

### 让引擎帮我判断

| 我要…… | 命令 |
|---|---|
| 建能力词表(技能/标签/分类) | `attrs create <属性> [--kind skill\|label\|category\|custom]`(§4.2) |
| 自评我的能力 | `caps set <属性> [1-4]`(§4.10) |
| 建虚拟成员 / 组 | `members add` / `teams add`(§4.3 / §4.4) |
| 给成员评能力 | `members set <成员名> <属性> [1-4]`(§4.3) |
| 这个项目做得成吗 | `feasibility <KEY>`(§4.11) |
| 这张票谁做合适 | `candidates <KEY-N>`(§4.12) |

### 数据搬进搬出

| 我要…… | 命令 |
|---|---|
| 备份一个项目的票 | `export <KEY>`(§6) |
| 搬到新项目(编号自动重排) | `import <KEY2> <file>`(§6) |
| 从 Linear 灌 CSV | `import <KEY> linear.csv`(§6) |

### 脚本与自动化

| 我要…… | 命令 |
|---|---|
| 拿 JSON 结果(别解析表格!) | 读命令加 `--json`(§5) |
| 判断命令成败 | 退出码:0 = 成功,1 = 失败(§5) |
| CI 里判绿 | `items show ... --json \| jq -e ...`(§5) |

## 3. 认证与会话

你会在什么时候被要求登录:第一次用(或换实例)、会话过期(§3.3)、被别处登录顶掉(§3.2)。所有报错都带重登指引,照着做即可。

### 3.1 会话分存:每个实例一份

- 会话存 `~/.yangzhou/sessions/<host>-<port>.json`(**每 server 一份,互不覆盖**)——prod/dev/test 各登一次,来回切不用重登
- 当前指向记在 `~/.yangzhou/current`
- **按命令临时指定实例**:`--server <URL>` > 环境变量 `YZ_SERVER` > 当前指向——只要该 server 已登录过就能直接取会话,**不改当前指向**(适合驾驶舱采集器、报表、脚本交替看 prod/dev);未登录该 server 时照提示 `yz login --server <URL>` 一次
- 旧版单文件 `~/.yangzhou/session.json` 首次运行自动迁移(幂等;旧文件保留作备份)
- `yz use` 不带参数 = 看当前指向与已存会话:

```bash
yz use
当前:http://localhost:8080
已存会话:localhost-8080、localhost-8081、localhost-8082
```

### 3.2 切换实例与同端重登

```bash
yz use http://localhost:8081
已切换:http://localhost:8081(token 沿用已存会话,未重新登录)
```

**同端(同一 server URL)重新 login 会踢掉旧会话**:旧 token 立即失效,旧会话那边再跑命令报 `401:会话已在别处登录,本地会话已作废`(code=SESSION_REPLACED)。跨端(web 浏览器 ↔ yz)登录互不踢。

### 3.3 会话有效期

| 端 | 有效期 | 说明 |
|---|---|---|
| yz(CLI) | **720h = 30 天** | yz 登录恒按 cli 型发 token,免每日重登 |
| web 浏览器 | 8h | — |

过期后任何命令报 `401:会话已失效或不存在;请重新 yz login --server <URL>`——照做即可。TTL 可配(`yangzhou.jwt.ttl-hours-web` / `ttl-hours-cli`,改后容器 rebuild 生效)。

### 3.4 首次登录 = 服务器初始化

`login` 先试 bootstrap(全新服务器自动建首个账号),服务器已有账号则自动回退 login——全新服务器和已有服务器都是同一条命令。

## 4. 命令参考(按 noun)

约定:`<必填>`、`[可选]`;所有 list/show 类读命令支持 `--json`(§5);`KEY-N`(如 `YPJ-58`)与 UUID 等价;示例输出为片段(`…` 表省略)。

### 4.1 login / use(会话)

```
login [-u 用户名] [-p 密码] [--server URL]
use [<serverURL>]
```

- login:缺省连 `http://localhost:8080`(prod/PM 日常);dev 用 `--server http://localhost:8081`;同端新登录踢旧会话(§3.2)
- use:不带参数列出会话(§3.1);带参数切换当前实例
- 其余命令:临时打另一台实例用 `--server <URL>` 或 `YZ_SERVER=<URL>`(优先级高于当前值,用完即弃,不改 `~/.yangzhou/current`;旁路脚本/dev 观察专用,见 §3.1)

### 4.2 attrs(词表属性)

```
attrs create <属性> [--kind skill|label|category|custom] [--leveled] [--parent <分类>]
attrs list [--json]
```

- kind 缺省 skill;label/category 型不分等级

```bash
yz attrs create Java             # 属性 Java(skill/分级)已创建
yz attrs create 后端 --kind label
yz attrs list
属性     类型    分级
Java     skill   是
后端     label   否
```

### 4.3 members(虚拟成员)

```
members add <显示名>
members list [--json]
members rm <成员名>...           # 顿号/逗号/空格分隔多个;登录账号不可删
members set <成员名> <属性> [1-4]
```

虚拟成员 = 无凭据、不登录的目录项(给团队引擎用)。

```bash
yz members add 小李              # 已建虚拟成员:小李(无凭据,不登录)
yz members set 小李 Java 4       # 已设置:小李 · Java = 4
yz members set 小李 架构         # 已设置:小李 · 架构 = 未评级
yz members rm 小李、小王         # 逐个输出 已删除:<名>(失败行给原因)
```

### 4.4 teams(组)

```
teams add <组名>
teams list
```

纯分组(视图过滤用),不进匹配输入。

```bash
yz teams add 后端组              # 已建组:后端组
yz teams list
后端组:小李、小王
```

### 4.5 projects(项目)

```
projects create <KEY> [名称]
projects list [--json]
projects delete <KEY>... [--force]
```

- create 自动带三态 workflow;delete 默认预览,**确认无误加 --force 才物理删**

```bash
yz projects create DEMO 演示     # 项目 DEMO 已创建
yz projects list
KEY     名称     状态数  归档
DEMO    演示     3       否
yz projects delete DEMO
…(逐个 已删除:<KEY> / 失败:<KEY> → 原因)
未执行;确认无误加 --force
```

### 4.6 items(票;最大的一类)

```
items create <KEY> <标题> [--desc 文本] [--sprint 名称|UUID] [--req 属性[>=N]]... [--container] [--json]
items list <KEY> [--json]
items show <KEY-N|itemId> [--json]
items move <KEY-N|itemId> <状态名> [--reason done|wontfix|expired|duplicate|superseded] [--note 文本]
items comment <KEY-N|itemId> <文本...>
items comments <KEY-N|itemId>
items schedule <KEY-N> <start> [--due <due>]
items assign <KEY-N|itemId> <sprint名|UUID|backlog>
items boardorder <KEY-N> <目标序号>
items boardorder-apply <KEY-N>...
items open <KEY-N> [--web URL]
items branch <KEY-N> <分支名> [--base <基线>] [--items YPJ-B,YPJ-C]
```

- `--req`:属性不带等级 = **presence 需求**(有人会即可);`属性>=N` = 分级需求(1–4);可重复给多个
- `--container`:声明父票(父票不设预估)
- `move`:转终态可带关闭理由,缺省 done;源状态要求理由而未给时,已记 done 并在 stderr 提示补 `--reason`
- `schedule`:date-only(`2026-12-15`)由后端按工作日界补全——start 00:00、due 当日 23:59:59;也可给全 datetime;`--due` 缺省按 start+预估铺算
- `assign`:`backlog` = 移出 sprint
- `open`:web 基址自动推导(8080→3000、8081→3001),推不出时 `--web` 显式给
- `branch`:基线缺省 main;要求项目已挂仓库;`--items` 把分支同时补挂到其他票

```bash
yz items create DEMO "接入登录" --req "Java>=3" --req "架构>=2"
已创建 DEMO-1:接入登录
yz items list DEMO
编号    状态          标题                    需求
DEMO-1  To Do         接入登录                Java≥3,架构≥2
yz items move DEMO-1 "In Progress"
已迁移:DEMO-1 → In Progress
yz items schedule DEMO-1 2026-12-15
已排期:DEMO-1 2026-12-15T00:00 ~ 2026-12-15T23:59:59
yz items comment DEMO-1 先做注册
已评论 DEMO-1:先做注册
yz items open DEMO-1
已打开浏览器:http://localhost:3000/…
yz items branch DEMO-1 feature/DEMO-1-login
分支已建:feature/DEMO-1-login(<repo>)
```

### 4.7 sprints

```
sprints create <KEY> <名称>      # planned 起步
sprints list <KEY> [--json]
sprints move <KEY> <名|UUID> <planned|active|completed>
```

```bash
yz sprints create DEMO "第 1 轮"
已建 sprint:第 1 轮(planned)
yz sprints move DEMO "第 1 轮" active
已迁移 sprint 第 1 轮 → active
```

### 4.8 milestone / release(只读)

```
milestone list <KEY> [--json]    # id/名称/状态/目标日/剩超
release list <KEY> [--json]      # id/名称/版本/阶段/状态/目标日/进度
```

### 4.9 log(提交历史)

```
log <KEY-N|itemId> [--json]
```

按需拉取该 item 关联分支的 GitHub 提交历史(依赖 item-分支关联,先 `items branch`;分支轮询回捞有延迟)。

```bash
yz log YPJ-58
github.com:jcwhmn/yangzhou · feature/YPJ-58-x
  a1b2c3d 提交说明 · 作者 · 2026-12-12
  …
```

### 4.10 caps(自评能力)

```
caps set <属性> [1-4]            # 不带数字 = 未评级
caps rm <属性>
caps list [--json]
```

```bash
yz caps set Java 3               # 已设置:Java = 3
yz caps rm 架构                  # 已移除:架构
yz caps list
属性     等级
Java     3
```

### 4.11 feasibility(可行性 / 差距)

```
feasibility <KEY> [--item <KEY-N|itemId>] [--json]
```

单人视角(你的 caps)对项目或单票做判定:聚合信号 + 逐条判定行。信号:✔ 全满足 / △ 有差距 / ✗ 有缺门;判定行五形态:满足 / 有余 / 差 N 级 / 有但未评级(差距未知)/ 缺能力。

```bash
yz feasibility DEMO
项目 DEMO → ✔ 全满足(缺门0 · 总差距0级)
DEMO-1   接入登录                ✔
yz feasibility DEMO --item DEMO-1
DEMO-1   接入登录                ✔
      ✓ 满足(Java)
```

### 4.12 candidates(候选建议)

```
candidates <KEY-N|itemId> [--json]
```

谁来做:按引擎排序输出候选表(名次/成员/性质/信号/缺门/差距)+ 逐条判定理由。**建议归引擎,拍板归人**(`assign`,§4.13)。

```bash
yz candidates DEMO-1
名次  成员     性质     信号     缺门  差距
#1    小李     虚拟     [绿]    0     0级
      ✓ 满足(Java)
```

### 4.13 assign(指派)

```
assign <KEY-N|itemId> <成员名|--clear>
```

```bash
yz assign DEMO-1 小李            # 已指派:DEMO-1 → 小李
yz assign DEMO-1 --clear         # 已取消指派:DEMO-1
```

### 4.14 export / import(导入导出)

```
export <KEY> [--csv] [--file <路径>]
import <KEY> <文件>
```

格式与往返语义见 §6(本节不重复)。

## 5. JSON 与脚本化

- 任意读命令加 `--json` → 输出与 OpenAPI 同构的 JSON(契约见 `/scalar`);部分写命令也支持(create/feasibility 等,以 usage 行标注为准)
- **退出码:0 = 成功,1 = 失败**(任何 error;`--help` 退出 0)——脚本只看退出码即可判成败
- **解析一律用 `--json`,别解析中文表格输出**:表格是给人看的,列宽/文案会随版本变

```bash
# 结果落盘供后续步骤
java -jar yz.jar feasibility DEMO --json > feas.json
# 管道配 jq:票还非 Done 就判失败(jq -e 退出码非 0)
java -jar yz.jar items show DEMO-1 --json | jq -e '.status == "Done"'
```

## 6. 导入导出

### 6.1 export(备份 / 搬出)

- 缺省输出 `<KEY>-items.json`;`--csv` 输出扁平 CSV;`--file` 指定路径
- **JSON 全保真**:`format=yangzhou-items/1`,含树(ref/parent)、type、状态名、requirement——round-trip 语义等价(export → import → export:标题/type/状态/需求/树一致)
- CSV:扁平列,含逗号/引号字段按 RFC4180 加引号、引号双写

```bash
yz export DEMO
已导出 1 个 item → D:\tmp\DEMO-items.json
yz export DEMO --csv
已导出 1 行 CSV → D:\tmp\DEMO-items.csv
```

### 6.2 import(灌入)

- 按扩展名分流:`.csv` → CSV 导入,其余按 JSON
- **编号重排**:导入目标项目从 1 起新编号(导出文件里的旧编号不保留)
- **重复 import 不幂等**:同一文件重复灌同一项目会重复建票——搬运场景用新项目 KEY
- CSV 直接吃 Linear 导出(`Title/Status/Labels` 头):Labels → presence 需求;`属性>=N` 生效;缺失属性自动建 label;未知状态名静默落默认态
- 大批量:每 100 条打印进度(1000 条 JSON 实测可用)

```bash
yz import DEMO2 DEMO-items.json
导入完成:1 个 item → 项目 DEMO2(编号已重排)
yz import DEMO3 linear.csv
CSV 导入完成:12 个 item → 项目 DEMO3
```

## 7. 排障

出错了先看这里;报错形态统一为 `错误:[<METHOD> <path>] <status>:<message>(server=<URL>)` 或 `错误:<本地原因>`。

### 7.1 服务端错误码表(与 GlobalExceptionHandler 对齐)

| code | 什么时候遇到 |
|---|---|
| VALIDATION | Bean Validation 不过(缺参/格式错,fields 会指明字段) |
| BAD_REQUEST | 语义不合法(编号不存在、等级越界、短密码等) |
| UNAUTHORIZED | 会话失效 / 被踢(见 7.2) |
| FORBIDDEN | 权限不够(非成员 / 非 admin) |
| NOT_FOUND | 资源不存在(路径错 / 已删) |
| GONE | 资源已删除 |
| CONFLICT | 状态冲突(重复 key、workflow 不允许的迁移、首账号已存在等) |
| METHOD_NOT_ALLOWED | HTTP 方法与端点不符(常见于 CLI 版本过旧,见 7.6) |
| INTERNAL | 服务端异常(查服务端日志) |

### 7.2 401 两句话,别混

- `会话已在别处登录,本地会话已作废` = 同端被新 login 顶掉(§3.2)
- `会话已失效或不存在` = 过期(§3.3)或服务端已清

都按提示 `yz login --server <URL>` 重登。

### 7.3 连接失败

`错误:无法连接 API 服务器:<URL>(确认服务器已启动、端口正确)`——先 `yz use` 看当前指向,再确认实例在跑。

### 7.4 实例打错 = 写错库

`yz use`(不带参数)第一行即当前指向;**8082 是 test,自动化会清库**;PM 数据只在 8080。打错的写操作不可逆——动手前看一眼。

### 7.5 中文乱码(Windows 控制台)

先 `chcp 65001`(或改用 Windows Terminal);CLI 输出强制 UTF-8,终端编码不对才乱。

### 7.6 版次与后端不匹配

CLI 与后端版本差太远时可能出现 `METHOD_NOT_ALLOWED`、字段缺失、意外 400/404——升级 CLI 与后端同版(Releases 与仓库同版本线)。
