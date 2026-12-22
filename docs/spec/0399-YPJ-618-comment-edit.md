# 0399 —— YPJ-618 M3-1 评论编辑 + 「已编辑」标记

> 票:YPJ-618(伞票 YPJ-629 阶段 4)· sprint:V41 Markdown 内容能力 · 作者:老大 · 2026-12-23
> 前置核对(实查):YPJ-487 已 Done(author 落发表人);评论附件 N+1 已被 YPJ-580 详情聚合(`include=comments,attachments`)收敛,不再逐条拉取。**票面两个前置均已清**。

## 1. 目的与范围

让评论可编辑,并让人能看出「这条改过」。

**做**:`PATCH /api/comments/{commentId}`;`CommentDto` 增 `edited`/`updatedAt`;web 评论内联编辑入口 + 「已编辑」标记;`api.http` 同步;集成/组件/e2e 测试。

**不做**:
- **不做版本历史表**(但加一列 `edited_at`,见 §2.1 As-built)(票面「建议默认不建」):评论旧版本不保留,活动流也不新增 kind。
- **编辑不发任何通知**(见 §4 决策 2:票面「不重复发」取「编辑期零通知」)。
- 不做评论附件在编辑期增删(附件挂载仍只在创建时定;要改附件 = 删评论重发)。

## 2. 后端契约

### 2.1 `CommentDto`(加法)

| 字段 | 语义 |
|---|---|
| `edited: Boolean = false` | **`edited_at IS NOT NULL`**(显式列,见下) |
| `updatedAt: String` | ISO-8601,与 `createdAt` 同格式(前端展示与 e2e 断言用) |

`CommentDto` 既有字段不动(纯加法,不破坏现有 5 处消费方)。

**As-built 修正(实现时定稿)**:原设想用 `updatedAt > createdAt` 判定编辑,实测不成立——`@CreatedDate` 与 `@LastModifiedDate` 在**同一 insert 内**由两次 `Instant.now()` 写入(Windows 时钟粒度下常相等、也可能差微秒),拿时间戳比较必然误报或漏报。改为 **Flyway `V113__comment_edited_at.sql` 加 `comment.edited_at TIMESTAMPTZ`(NULL = 从未编辑)**,`update()` 显式写 `Instant.now()`。`updated_at` 仍由 `@LastModifiedDate` 自动维护,只作展示用。

### 2.2 `PATCH /api/comments/{commentId}`

- 请求:`{"body": "..."}`(`@NotBlank`,前端 body 同规:落库前 `contentValidator.requireValid(ContentSurface.COMMENT, body, "body")`,与创建同一条校验 → Markdown 危险协议/超长同样 400)。
- 权限:**项目成员即可**(`projectGuard.requireMember`,与 `DELETE /api/comments/{id}` 同口径)。理由见 §4 决策 1。
- 行为:`body.trim()` 写入,`save(copy(body = ...))` → `@LastModifiedDate` 自动更新;返回更新后的 `CommentDto`(含 `edited=true`)。
- 错误:非法 body → 400(fields.body);评论不存在 → 404;非成员 → 403(由既有 gate 抛)。
- **不发通知**:不调 `notifyComment`。

### 2.3 分支真值表

| 场景 | 期望 |
|---|---|
| 成员改自己的评论 | 200,`edited=true`,`updatedAt > createdAt` |
| 成员改别人的评论 | 200(同 delete 松读口径) |
| 非成员(项目外/未登录) | 403 / 401(既有 gate) |
| 评论不存在 | 404 |
| body 为空/空白 | 400 `fields.body` |
| body 含 `javascript:` 链接 | 400(spec 0373 校验) |
| 编辑后查列表 | 该条 `edited=true`,其它条不变 |
| 编辑后通知表 | **新增 0 条**(无 COMMENTED / MENTIONED) |

## 3. 前端(CommentsTab)

- 每条评论:`作者 + 时间` 行尾增「编辑」按钮(项目成员可见);`edited === true` 时在时间后显示「已编辑」chip(`t.item.commentEdited`)。
- 点编辑 → 该条换成内联编辑态:多行 TextField(值=原文)+「保存」「取消」;保存走 PATCH,成功用响应回填并退编辑态;失败原地报错、内容不丢(615/633 同款纪律)。
- 空 body / 保存失败禁保存(与评论发送同规)。
- 文案进 `texts.ts`(不写字面量)。

## 4. 开放决策(请人复核)

1. **权限取「项目成员」而非「仅作者」**:与既有 `DELETE /api/comments/{id}` 的「行 12 松读、不设作者-only」一致(spec 0182 开放决策 3 的同族口径)。若 SRS 要求「仅作者可编辑他人不可」,需把 gate 换成作者判定 + 前端按钮条件同步 → 一行改动但语义不同,请定。
2. **编辑期不发通知**:取「不重复发」的最强读法(编辑既不发 COMMENTED 也不发 MENTIONED)。若希望「编辑里新增的 @ 要通知」,需做 mention diff + 去重,属额外语义,另立票。
3. ~~「已编辑」用 `updatedAt > createdAt + 1s` 容差~~ → **已改为显式 `edited_at` 列**(理由见 §2.1 As-built 修正)。副作用:本条是**唯一一次 schema 变更**(新可空列,无回填、无索引),`entities.puml` 已同步。

## 5. 切片(各自可验证绿)

| 切片 | 内容 | 验证 |
|---|---|---|
| S1 | 后端:`CommentDto` 加法 + `CommentService.update` + `PATCH` 端点 + `AuditingConfig` 无改动;`api.http` 增三条(编辑正例 / 编辑后 edited+通知 0 条 / 非成员 403) | `gradle :api:test` + `:api:integrationTest --tests *Comment*` + 本地 api.http 实跑 |
| S2 | 前端:CommentsTab 编辑态 + 「已编辑」标记 + texts | `vitest` CommentsTab 用例(编辑→保存→回填;失败保持编辑态;edited chip) |
| S3 | e2e:`comment-edit.spec.ts`(发评论→编辑→保存→展示更新且带「已编辑」;编辑后原文不再出现) | `e2e:web/e2e/comment-edit.spec.ts` |

## 6. 验收标准(对齐票面)

- [ ] `api.http` 同步 + 权限负例 4xx
- [ ] 编辑不重复触发 MENTIONED(断言通知表新增 0 条)
- [ ] 「已编辑」标记正确(编辑后 true、未编辑 false)
- [ ] 组件测试 + e2e 绿;`tsc`/`prettier` 绿

## 7. 影响面

```
backend/api/.../comment/CommentService.kt        + update()、CommentDto 两字段、edited 计算
backend/api/.../comment/CommentController.kt     + PATCH /comments/{id}
backend/persistence/.../V113__comment_edited_at.sql   (新)comment.edited_at 可空列
backend/persistence/.../Entities.kt              + Comment.editedAt
docs/architecture/entities.puml                  + Comment.editedAt
backend/api/src/test/.../Comment*.kt             + 集成断言(权限/edited/通知 0 条)
backend/script/api.http                          + 三条(正例/通知去重/403)
web/app/p/[key]/i/[itemId]/components/CommentsTab.tsx       + 编辑态与「已编辑」
web/app/p/[key]/i/[itemId]/components/CommentsTab.test.tsx  + 用例
web/app/p/[key]/i/[itemId]/types.ts               + CommentDto 两字段
web/lib/texts.ts                                 + 编辑/已编辑/保存失败文案
web/e2e/comment-edit.spec.ts                     (新)
```