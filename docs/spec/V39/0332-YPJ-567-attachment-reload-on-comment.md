# Spec 0332 — YPJ-567 评论上传的附件发送后不进附件区(列表不重拉)

> 来源:2026-12-17 用户手测 YPJ-563 发现。实锤:评论草稿链 register 即落附件行,但 `useItemAttachments` 只在上传/删除动作里 `setAttachments`;`addComment` 成功后只重拉 comments。附件区(513 内嵌块,`attachments.length > 0` 才显示)要刷新页面才出现;空 item 仅经评论上传时附件区整块不出现。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 无变化 |
| 数据面 | 无(纯前端状态刷新;零接口零迁移) |
| 视图 | 评论发送后附件区即时出现/更新;其余零变化 |
| 可观测面 | 无 |
| 反向操作 | revert 即回退 |

## 1. 详细设计

| 文件 | 改动 |
| --- | --- |
| `useItemAttachments.ts` | 首拉提取为 `reload`(useCallback,GET /attachments → setAttachments);return 暴露 `reload`(upload/remove 既有路径不变) |
| `page.tsx` | CommentsTab 的 `onAdd` 组装为 `await addComment()` 成功后 `void reload()`(仅发送成功才刷;失败 addComment 内部抛错照旧) |

不发请求的去重口径:评论未携带附件(无 drafts)时也重拉一次——成本一次 GET,换语义简单;不为省一次 GET 加条件分支。

## 2. 测试用例矩阵

- hook 单测(useItemAttachments.test):`reload()` 重新 GET 并覆盖列表(首拉后数据变化 → reload 拿到新列表)。
- 既有用例不红(upload/remove/downloadUrl 路径零改动)。

## 3. 手工测试用例

- [ ] 空 item 评论框粘贴/点选图片 → 发送 → 附件区**立即**出现该附件(不刷新页面)
- [ ] 已有附件的 item 评论再传一张 → 发送 → 附件区列表即时 +1

## 4. As-built

- `reload` 复用首拉实现(useCallback + useEffect 依赖 reload);upload/remove 路径零改动。page 组装层 `onAdd = await addComment() → void reloadAttachments()`。
- 坑:hook 测试改状态后断言要跟 `waitFor`(React 19 批处理,await 后立读是旧值);用 git checkout 重写测试文件比增量补丁稳。
- 门禁:vitest 1147 绿(全量)/ visual-lint 绿 / tsc 0 错。纯前端票,后端零改动(无 gradle 面)。
