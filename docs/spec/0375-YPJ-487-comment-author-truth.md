# 0375 — YPJ-487:评论作者如实(`CommentDto.author` = 发表者,不随读取者变)

> 票:YPJ-487(V42 插队缓冲区,预估 3h)。来源:2026-12-15 YPJ-483 QA 实跑实锤。
> ⚠️ **票面前提已被实锤推翻(请人复核)**:票面写「comment 表无 author 列,发表人只在 activity 流里」——**不成立**。
> 读码实况:`Comment.authorMemberObjectId: UUID`(非空,`V41__fk_object_id.sql:17/244/309` 建列 + NOT NULL + FK `member(object_id)`),
> 写路径 `CommentService.create` **本来就落发表人**(`authorMemberObjectId = member.objectId`)。
> 故本票**无需迁移、无需新列、无需「(未知作者)」兜底**:失真是纯读取侧 bug。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `api/business/comment/CommentService.kt` `list()` | 作者改为按 `authorMemberObjectId` 批量查 member 显示名;删掉 `memberService.current()` 及其在 list 中的误用 |
| 同上(构造器) | 注入 `MemberRepository`(与 `ItemService` 同写法 `members`) |
| `api/src/test/.../CommentServiceUnitTest.kt` | 构造器补参;新增 `list` 嵌套用例:作者 = 发表者,与 `memberService.current()` 的读取者无关 |
| `backend/script/api.http` §25(member 评论之后) | 甲(s4xViewerToken)发表 + 乙(admin token)回读 → 同一评论 author 恒等于发表者,且 ≠ 读取者 |
| 前端 | **零改动**:`CommentsTab.tsx:241` 只显示 `c.author`,无「我的评论」判定;`types.ts` 类型不变 |
| `docs/architecture/entities.puml` | **不动**(无 schema 变化) |

## 1. 设计

```text
list(itemId)
  requireMember(item.projectObjectId)          # 读门不变
  rows = comments.findByItemObjectIdOrderByCreatedAtDesc
  names = members.findAllByObjectIdIn(rows.authorMemberObjectId).associate{objectId -> displayName}
  row -> CommentDto(author = names[row.authorMemberObjectId] ?: UNKNOWN_AUTHOR)
```

- `UNKNOWN_AUTHOR = "未知作者"`:列 NOT NULL 且 FK 到 member,正常不可达;保留兜底只为「删除成员留下悬空引用」这种历史脏数据不至于抛 500。**不把读取者当兜底**(票面「不得撒谎」)。
- 一次批量查 member,不产生 N+1;按现有 `Repository` 派生方法(`findAllByObjectIdIn`)实现,不加自定义 SQL。
- `create()` 不变(它已返回真实发表者)。

## 2. 语义变化(契约行为,非形状)

`CommentDto.author` 从「当前读取者显示名」变为「发表者显示名」。响应字段与类型不变 → 无需同步 OpenAPI 形状,但属已发布语义解释的修正:任何依赖「author == 我」做判断的调用方会失效。仓内检查:`web` 仅渲染显示,无判断逻辑;无其它调用方。

## 3. 用例矩阵

| # | 用例 | 断言 |
|---|---|---|
| 1 | 单测 `list`:两条评论、作者是两个不同成员,`memberService.current()` = 第三个人 | `author` 分别是两位作者,**不是** current() |
| 2 | 单测 `list`:作者成员查不到(脏数据) | `author` = `未知作者`,不抛异常 |
| 3 | api.http:甲发表、乙回读 | 甲视角与乙视角的 author 字符串相同,且 ≠ 读取者名 |

## 4. 验收标准

1. `gradle build` + `:api:integrationTest` 全量绿;单测覆盖上述两分支(反向探针:把 list 的 author 换回 `memberService.current().displayName` → 用例 1 红)。
2. `api.http` §25 甲乙回读用例绿(归 QA 实跑)。
3. 前端不回归(`pnpm test` 不涉及本改动;CommentsTab 用例不动)。

## 4.1 As-built(2026-12-21,老二)

- 变更面最终只有 1 个生产文件:`CommentService.list()` 改为按 `authorMemberObjectId` 批量查 member 显示名 + 注入 `MemberRepository`;无迁移、无实体改动、`entities.puml` 不动。
- 反向探针(未提交):把 `names[...] ?: UNKNOWN_AUTHOR` 换回 `memberService.current().displayName` → 两条新单测同时红(`should report poster as author not current reader` / `should fall back to unknown author...`);还原后绿。
- 验证:`gradle build` 绿 1m44s;`:api:integrationTest` 全量绿 11m56s;`api.http` 新增两条断言归 QA 实跑。
- 前端零改动(CommentsTab 只渲染 `c.author`)。

## 5. 开放决策

1. 存量评论作者是否从 `item_activity` 回填?**不需要**(列本就非空,写入时已落发表人)。
2. `attach` 的「未知作者」文案是否外置到 i18n?**本轮不做**(后端兜底字符串,前端只在 author 为 null 时有既有显示逻辑)。
3. 票面原话的「新列 + 迁移」是否照做?**不照做**(会造出重复列);票面差异已在此置顶标注,请人复核。