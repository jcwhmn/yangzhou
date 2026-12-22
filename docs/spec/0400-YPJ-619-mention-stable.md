# 0400 —— YPJ-619 M3-2 用户提及稳定化(稳定 ID + 改名安全 + 通知去重)

> 票:YPJ-619(M3-2,伞票 YPJ-629)· sprint:V41 Markdown 内容能力 · 作者:老大 · 2026-12-23
> 前置核对:M1-1(612 内容校验)、M2-2(616 评论编辑器)均已 Done;M2-4(645/646 Slash 引擎)已合,**@ 候选面板复用 Slash 引擎的浮层模式**。

## 1. 现状与问题(实查)

| 面 | 现状 | 问题 |
|---|---|---|
| 存储 | 评论/描述里就是纯文本 `@显示名` | 改名即断链:旧内容仍写旧名 |
| 解析 | `NotificationService.extractMentions(body, directory)`:按显示名**最长优先**匹配并「消费」 | 同名成员无法区分(先匹配到谁算谁);改名后旧内容**不再命中** |
| 渲染 | 没有任何 mention 渲染(纯文本) | 无法看出谁被提到、停用者无降级 |
| 校验 | `MarkdownContentValidator.mentionPattern = @[L/N/_.-]{1,40}` | 新语法必须同步计数,否则绕过上限 |

## 2. 方案

### 2.1 稳定语法(存储形态)

**`@{<memberObjectId>}`**(UUID,36 字符)作为**唯一权威形态**;旧 `@显示名` 保留为**兼容只读形态**(不批量改写存量)。

- 为什么不用 Markdown 链接 `[@名](yangzhou:member/id)`:`SAFE_HREF` 只放行 http(s)、校验器拦危险协议,改协议等于二次开口子;`@{uuid}` 是纯文本,复制/粘贴/导出都不失真。
- 为什么不加列:`@{uuid}` 存在正文里,渲染时才解析 → 无 schema 变更(对比 618 那次 `edited_at`,这里不需要)。

### 2.2 解析(后端,唯一真值)

新增纯函数(放 `backend/markdown`,与 plainText/校验同层,便于单测且可被 CLI 复用):

```kotlin
object MentionCodec {
  // 稳定形态
  val TOKEN = Regex("""@\{([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\}""")
  fun ids(body: String): Set<UUID>                 // 稳定 token
  fun render(body: String, names: Map<UUID,String?>): String  // token → @显示名(无名 → @未知成员)
}
```

- 通知:`mentioned = MentionCodec.ids(body) ∪ legacyByName(body)`(legacy 沿用现有最长优先算法,**两路求并集**,同一人只发一条)。
- 只在**创建**发通知;编辑不发(618 已确立零通知,本票不改)。

### 2.3 渲染(前端)

- `MarkdownBody` 新增可选 `mentions?: Record<string, string>`;切段后把 `@{uuid}` 换成 `@显示名`,样式 `mention`(accent 色、圆角)。
- 解析不到 → 渲染 `@未知成员`(不裸露 uuid);停用/无权不区分(显示名来自成员目录,停用成员仍可显示名)。
- 目录来源:新增 **`POST /api/mentions/resolve`**(仅登录,无项目门槛):`{"ids":[uuid...]}` → `{ "<uuid>": "<displayName>" }`,未知 id 不返回(前端回落「未知成员」)。**为什么要新端点**:`GET /api/members` 需 `requireEditorAnywhere()`,普通成员(gate 图里 8 号行)拿不到目录,渲染会全变「未知成员」。
- 复用 620 的批量解析形态(一条 SQL + 前端模块级缓存)避免逐条请求。

### 2.4 编辑器 @ 候选(评论 + 描述)

- 复用 Slash 引擎的面板模式(`@` 触发,前缀过滤 by displayName/username,↑↓/Enter/Esc,`onMouseDown preventDefault`)。
- 候选来源 `GET /api/projects/{key}/members`(项目池,成员可读)——**不跨项目泄露目录**。
- 选中插入 `@{uuid}` 并把状态标为 done;无项目上下文(理论上不出现)则退纯文本 `@`。
- 通道:评论编辑器与描述编辑器共用同一 composer 扩展(实现上抽 `MentionSuggest` 扩展,挂 `panelMounted` 同款开关)。

## 3. 分支真值表

| 输入 | 期望 |
|---|---|
| 正文含 `@{A}` | 通知 A(仅 A,不重复 legacy) |
| 正文含 `@{A}` 且 A 是作者本人 | 不发(与现值一致) |
| 正文含 `@{A}` + `@A显示名` 两处 | A 只收 1 条 MENTIONED |
| 正文含 `@{不存在id}` | 不发通知;渲染「未知成员」 |
| 正文含 `@旧显示名`(legacy) | 仍命中(兼容),改名后**不再命中**(存量语义不变,见 §5 D2) |
| 正文在代码块内 `@{A}` | 不通知(沿用现有 fenced/inline code 剥离) |
| `@` 候选面板:输入 `@qa` | 前缀命中显示名/用户名,Enter 插入稳定 token |
| 改名后打开旧评论 | 显示**新**显示名(渲染时解析) |

## 4. 切片(48h = 3 段,各自验证绿)

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 后端 | `markdown` 加 `MentionCodec`(ids/render)+ 校验器计数兼容新语法 + `NotificationService` 改用两路并集 + `POST /api/mentions/resolve` + `api.http` 三条 | 单测(markdown 模块 + NotificationService)+ 集成(改名后 resolve 返回新名、通知并集去重)+ api.http |
| S2 前端渲染 | `MarkdownBody` mention 渲染 + `useMentions`(批量 resolve + 模块缓存)+ 组件测 | vitest(有 id/未知 id/纯文本不误伤) |
| S3 编辑器候选 + e2e | `MentionSuggest`(评论 + 描述)+ e2e(输入 `@` → 选人 → 保存 → 渲染显示名;改名场景) | e2e:web/e2e/mention.spec.ts |

交付:`move QA`,清单 = `e2e:web/e2e/mention.spec.ts` + `api.http:mention 稳定 ID 与改名`.

## 5. 开放决策(请人复核)

1. **语法 `@{uuid}`**:替代方案是隐藏 mark 节点(需 schema+序列化+渲染三处改造,~2 倍工作量)。若你想要「悬浮显示头像/点击跳成员页」,`@{uuid}` 也能做(渲染时按 id 取人),但富交互另立票。
2. **存量 `@显示名` 不批量改写**:改写需要「按旧名反查成员」,同名时无从判定(正是本票要修的病),故只做**只读兼容 + 新写入用稳定 id**。若要求「存量一次性迁移」,需先人工消歧同名 → 另立数据票。
3. **描述与评论都触发通知**:票面「按 SRS」——现实现只在**评论**发 MENTIONED(创建时),描述保存不发。本票**沿用**(不在描述保存路径加通知,避免刷屏)。要「描述 @ 也通知」需给 item PATCH 加通知语义,另立票。

## 6. 验收标准(对齐票面)

- [ ] 改名后旧内容显示名正确(集成:改名 → resolve 返回新名;e2e:页面显示新名)
- [ ] 通知触发/去重断言(并集去重、代码块不触发、作者自己不收)
- [ ] 兼容旧 `@显示名` 文本(渲染 + 通知)
- [ ] `tsc`/`prettier`/`vitest`/`gradle build`+`integrationTest`/`e2e` 全绿

## 7. 影响面

```
backend/markdown/.../MentionCodec.kt                    (新)ids / render
backend/markdown/.../MarkdownContentValidator.kt        @ 计数正则兼容 @{uuid}
backend/api/.../notification/NotificationService.kt     mentioned = stable ∪ legacy
backend/api/.../mention/MentionController.kt            (新)POST /api/mentions/resolve(登录门槛)
backend/api/src/test/.../MentionCodecTest.kt            (新)纯函数
backend/api/src/integrationTest/.../MentionApiTest.kt   (新)改名/去重/权限
backend/script/api.http                                 +3 条
web/lib/mentions.ts + useMentions                      (新)批量解析 + 缓存 + 渲染替换
web/components/MarkdownBody.tsx                         mention 渲染
web/lib/content/MentionSuggest.ts                      (新)@ 候选扩展(评论 + 描述共用)
web/e2e/mention.spec.ts                                 (新)
```