# 0433 — `yz` 全局 `--server`:按命令指定环境,不改全局当前值

> status: draft(待用户过目) · item: YPJ-671 · date: 2026-12-30 · worker-23
> 动机:驾驶舱采集器/报表/脚本直调 CLI 时只能读全局当前 server;切环境会波及用户 shell 里的 `yz`,等于隐藏全局状态。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | CLI `Main.kt`(`run()` 里算一次生效 server)+ `ApiClient.create()` 接受显式 server + `SessionStore` 只读取用(现成的 `load(server)`,不改写逻辑) |
| 数据面 | 无。不建表、不迁移、不碰 `item_git_ref` 之类 |
| 契约面 | 无 REST 变化,`backend/script/api.http` 不动 |
| 留痕面 | 无 |
| 反向操作 | 无(纯 CLI 行为,无数据回填) |
| 文档 | `usage()` 补一行全局选项说明;`docs/manual/CLI-MANUAL.md` §3.1/§4.1 补一行(`docs/usage/` 下无 CLI 文档,CLI 用法唯一真相源是 CLI-MANUAL) |

**架构破坏标注**:无。仅新增一条只读解析路径,不触任何 ADR。

## 1. 现状实锤

| 事实 | 出处 |
|---|---|
| 会话按 server 分文件存:`~/.yangzhou/sessions/<slug>.json`;`~/.yangzhou/current` 存全局当前 server | `SessionStore.kt` |
| `use(server)` = `load()` + `setCurrent()`;`save()` 也顺手 `setCurrent()` | 同上 |
| `ApiClient.create()` 恒取 `store.loadCurrent()`(即 current 指向的会话),无参数 | `ApiClient.kt` |
| `run()` 把所有 `--x value` 收进全局 `flags`,与命令无关 | `Main.kt:run()` |
| 因此 `--server` 今天已被收进 `flags`,只在 `login` 分支被读;其余命令静默忽略 | 同上 |
| 无会话时文案:`未登录,先运行:yz login --server <URL> -u <用户名> -p <密码>` | `ApiClient.requireSession()` |

问题:`flags["server"]` 对 40+ 个命令是死值;`ApiClient.create()` 无从知道「本命令想打哪台」,只能走全局当前值。

## 2. 行为真值表

生效 server 优先级(只读,不写 `~/.yangzhou/current`):

| # | 命令 `--server <URL>` | `YZ_SERVER` | 生效 server | 改 current? |
|---|---|---|---|---|
| 1 | 有 | 任意 | 命令行 URL | **否** |
| 2 | 无/空值 | 非空 | `YZ_SERVER` | **否** |
| 3 | 无/空值 | 无/空 | `~/.yangzhou/current`(现状) | **否**(现状本就不写) |

取会话与报错:

| # | 生效 server | 该 server 有已存会话 | 结果 |
|---|---|---|---|
| A | 1/2 类(显式或 env) | 有 | 用该会话发请求;`current` 字节不变 |
| B | 1/2 类 | 无 | `错误:未登录:<URL> 无已存会话,先运行:yz login --server <URL> -u <用户名> -p <密码>`(退出 1,零网络) |
| C | 3 类 | 无 | `错误:未登录,先运行:yz login --server <URL> -u <用户名> -p <密码>`(**文案与现状逐字一致**) |

显式/环境变量 URL 一律 `trimEnd('/')`,与 `slug()`/`use()` 口径一致(`http://localhost:8081/` ≡ `http://localhost:8081`)。

**不改原语气的两个命令**(会话写操作,语义就是「切当前环境」,`--server`/位置参行为不变):

- `login [--server URL]`:缺省仍 `http://localhost:8080`;**不读 `YZ_SERVER`**(否则一次 `yz login` 会把全局 current 改到 env 指的那台,直接违反本票「绝不改写全局当前值」)。显式 `--server` 时照旧写会话 + set current(现状,回归保护)。
- `use [<URL>]`:先于 API 创建分支处理,完全不受 `--server`/`YZ_SERVER` 影响(回归保护)。

## 3. 实现

1. `Main.kt` 新增纯函数:
   ```kotlin
   /** YPJ-671:命令 --server > 环境 YZ_SERVER(空值视同未设);null = 跟随全局当前值。 */
   internal fun serverOverride(flag: String?, env: String?): String? =
       listOfNotNull(flag, env).firstOrNull { it.isNotBlank() }?.trim()?.trimEnd('/')
   ```
   `run()` 里 `val override = serverOverride(flags["server"], System.getenv("YZ_SERVER"))`,
   `val api = ApiClient.create(override)`(`use` 分支在这之前 return,不受影响)。
2. `ApiClient`:
   - 私有构造新增 `private val server: String?`(本命令显式指定的 server;null = 跟随全局当前值)。
   - `create(server: String? = null, sessionStore: SessionStore = store)`:`null` → 现状 `sessionStore.loadCurrent()`;非 null → `sessionStore.load(server)`(**纯读,不调 `setCurrent`**)。
   - `sessionStore` 参数是测试缝(默认仍是 `SessionStore.default()`),无新增行为。
   - `requireSession()`:显式 server 时文案带该 URL(照 B);否则逐字保留现状(C)。
3. `usage()`:`login` 那行旁边补一行全局选项说明(`--server <URL>` / `YZ_SERVER`,只对本命令生效,不改当前值)。
4. 文档:`CLI-MANUAL.md` §3.1 补一条(优先级 + 「不改当前值」+ 旁路工具例子),§4.1 命令参考 `login/use` 下补一行。

## 4. 非目标

- 不做 `yz use --server`(use 的位置参已经是它)。
- 不做其他环境变量(`YZ_TOKEN`/`YZ_HOME` 之类)。
- 不做「未登录自动 login」。
- 旧单文件 `~/.yangzhou/session.json` 的一次性迁移**只在读全局当前值时发生**;显式/env server 路径不走迁移,若用户此刻只有 legacy 文件且用 `--server`,会得到 B 类报错(提示照常 login 一次即可)。理由:迁移内部会写 `current`,与「绝不改写」冲突。
- 不改全局未知旗标静默忽略的行为。

## 5. 验证

`backend/cli/src/test/kotlin/yangzhou/cli/`(`kotlin.test`,`SessionStoreTest` 同风格,临时 home):

1. `serverOverrideTest`:flag 优先于 env;flag 空串 → env;两者空/无 → `null`;尾斜杠归一。
2. `ServerOverrideTest`(直测 `ApiClient` + 临时 `SessionStore`):
   - 两个 server 各存会话、current = dev;同进程交替 `create(prod)`/`create(dev)` 各取 token 正确,**每次后读 `~/.yangzhou/current` 字节与执行前相同**(核心验收);
   - 之后 `create(null)` 仍取到 current(dev)的会话 —— 全局默认未被污染;
   - `create(":8082")`(无会话)→ `requireSession()` 抛错,文案含 `yz login --server http://localhost:8082`,且 current 字节未变。
3. 既有 `use`/`SessionStoreTest`/`SmokeTest` 全绿(回归)。
4. `usage()` 锚点:`SmokeTest` 增断言 `--server`/`YZ_SERVER` 出现在 `--help` 输出中。

手工(只跑 CLI/单测,不写 8080/8082):

- `yz use` → 记当前值;`YZ_SERVER=http://localhost:8081 yz items list YPJ`(未登 8081)→ 报「未登录:http://localhost:8081…」;`yz use` 再跑 → 当前值不变。

## 6. 变更记录

| 日期 | 版本 | 改了什么 |
|---|---|---|
| 2026-12-30 | draft | 首版 |