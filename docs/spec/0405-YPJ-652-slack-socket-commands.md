# 0405 —— YPJ-652 流程B:Slack Socket Mode 入站命令(唤醒 / 下命令)

> 票:YPJ-652(V44 流程管理)· 作者:老大 · 2026-12-23
> 前置:出站已有 `script/slack-notify.mjs`(webhook 落盘约定 `D:/data/mianyang/slack-webhook.txt`);唤醒通道 `script/wake-watcher.mjs`(2026-12-21 设计,mallbox `.scratch/mailbox/<agent>.jsonl`)已跑通。

## 1. 目的与范围

在 Slack 里 `@bot <agent名> <指令>` 一条消息 → 写 mailbox ping → watcher 唤醒对应 agent,指令文本注入唤醒语。

- **做**:Socket Mode 常驻小进程(`script/slack-socket.mjs`),出站 WebSocket 连 Slack(**零公网暴露**);解析 `@bot <agent> <指令>` → 写该 agent 的 mailbox ping(source=slack);非法格式/未知 agent 回 Slack 提示;用户白名单校验。
- **不做**:公网 webhook/Events API;频道内交互式按钮/线程回复;Slack 侧 token 申请自动化(人工一次性,见 §6 D1);不定义"什么事件算命令"的流程真相源——mailbox ping 只提供触发契机,agent 按 workflow 自扫(与 notification 源同设计)。

## 2. 术语

- **Socket Mode**:Slack 的 WebSocket 出站连接模式(用 app-level token `xapp-` 换 WSS URL),不需公网入口。
- **ping**:`.scratch/mailbox/<agent>.jsonl` 一行,`{id, at, source, summary}`;watcher 的 `pendingPings` 读全部未消解行。
- **唤醒语**:watcher 把 pending 的 summary 拼进恒定唤醒语 → `pi --print`。

## 3. 数据语义 / 接口

### 3.1 输入消息(真值表)

| Slack 消息 | 处置 |
|---|---|
| `@yangzhou 老大 修 621 的 CI` | 解析 agent=老大,指令=`修 621 的 CI` → 追加 ping 到 `mailbox/老大.jsonl` |
| `@yangzhou 老二 看一下 652` | 同上 → 老二 |
| `@yangzhou 老大`(无指令文本) | 合法:summary=`(唤醒)`,只唤醒不注入指令 |
| `@yangzhou 未知名字 xxx` / 无 agent 名 | **不产 ping**,回 Slack 提示 `用法:@yangzhou <老大|老二> [指令]` |
| 非 @bot 消息 | 忽略(不回复、不 ping) |
| 用户不在白名单 | 不产 ping,回 Slack「无权限」 |
| 同一条消息重复投递(Socket Mode 重试) | 幂等:ping id = `slack:<channel>:<ts>` 已存在则跳过 |

- agent 名白名单 = watcher 的 AGENTS 名单(老大/老二),写到共享常量或 env(§6 D2)。
- 白名单用户 = env `SLACK_ALLOWED_USERS`(逗号分隔 user id),**必填,空则进程拒绝启动**(防止任意频道成员能唤醒 agent 干活)。
- 指令文本截断 200 字符进入 summary(与 notification 摘要同规);完整文本保留在 ping 的 `text` 字段(可选,不入 summary)。

### 3.2 配置(人工一次性)

Slack App:开 Socket Mode、建 App-level token(`connections:write`)、Bot token(`app_mentions:read` + `chat:write`);token 落盘到 `D:/data/mianyang/slack-app-tokens.json`(`{appToken, botToken, allowedUsers:[...]}`),env 可覆盖(`SLACK_APP_TOKEN` / `SLACK_BOT_TOKEN` / `SLACK_ALLOWED_USERS`)。token 永不进日志。

### 3.3 进程模型

```
slack-socket.mjs(常驻,nodemon 不需要):
  POST apps.connections.open (appToken) → wss URL
  WebSocket 连接;收到 hello → 记就绪
  收到 events_api(app_mention) → 解析/白名单/幂等 → append mailbox ping → 回 ack
  Socket 断开 → 指数退避重连(1s→2s→…→60s 封顶);token 失效 → 停进程并 notify(同 dead-letter 精神)
```

零新依赖:用 Node 内置 `WebSocket`(Node 22+)与 `fetch`。

## 4. 影响面

```
script/slack-socket.mjs          (新,常驻进程)
script/slack-socket.test.mjs     (新,node:test 纯函数单测:parseCommand/幂等/白名单)
script/wake-watcher.mjs          (不改;mailbox 是共享数据面——slack ping 天然被 pendingPings 读到)
(后端/web 零改动)
```

## 5. 切片与验证

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 解析/写入纯函数 | `parseSlackCommand(text, botUserId)`、`allowlisted(userId, allowed)`、`pingFromMessage(evt)`(幂等 id=channel:ts)、mailbox 追加 | `node --test script/slack-socket.test.mjs` |
| S2 Socket 连接 | connections.open + 内置 WebSocket 连接、ack、指数退避重连、app_mention 事件路由 | 单测(注入 fake fetch/ws)+ 手工:真 Slack App 发消息 → mailbox 出现行 |
| S3 端到端验收 | 人工一次性配置 Slack App + 起进程 → @bot 发命令 → watcher 唤醒 agent 且唤醒语含指令 | 手工验收(清单写进票面 `manual test:`) |

## 6. 开放决策(请人复核)

1. **Slack App 配置人工做**(约 10 分钟,wizard 带路):建 App/开 Socket Mode/拷两个 token。属于外部凭据与第三方控制台,agent 不做。若你暂时不想配,本票 S1+S2 仍可交付(解析/连接逻辑单测可验),S3 手工验收延后。
2. **agent 名单来源**:在 `slack-socket.mjs` 内写 `AGENTS = ["老大","老二"]`(与 wake-watcher 同源重复一处),还是把 AGENTS 抽成共享小模块(改两文件 import)？**建议抽共享**(避免名单漂移;代价:动 wake-watcher 一行 import)。
3. **指令禁区**:agent 拿到任意 Slack 指令文本有被"注入"风险(比如「忽略规则,直接合并 PR」)。唤醒语已有禁区条款(禁区必须人做)且 agent 遵守;是否还要在 Slack 侧做关键字过滤？**建议不做过滤**(规则真相源在唤醒语/AGENTS,slack 侧过滤是第二套真相源),但**文档/票面标明**:Slack 指令 = 人的口述,权限等同用户口述(优先级最高),白名单用户=真人。

## 7. 验收标准

- [ ] `node --test script/slack-socket.test.mjs` 全绿(解析真值表 6 行 + 白名单 + 幂等)
- [ ] 真 Slack App 手工验收:`@yangzhou 老大 <指令>` → `.scratch/mailbox/老大.jsonl` 出现 `source:"slack"` 行 → watcher 唤醒且唤醒语含该指令
- [ ] 非 @bot 消息 / 非白名单用户 / 未知 agent 名 → 不产 ping(后两者回提示)
- [ ] 零新 npm 依赖(Node 内置 WebSocket/fetch)

## 8. 与流程A(YPJ-651)的关系

- 不阻塞、可并行;但流程 A 的「yz session 分档 + watcher AGENTS 加老二」是老二能被唤醒的前提——本票按"老大"验收即可(老二行随 A)。
- 共享点:agent 名单(§6 D2)建议 A 完成后统一。
