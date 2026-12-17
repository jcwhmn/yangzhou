# Spec 0322 — YPJ-514 comment/description 本地文件上传入口

> 来源:YPJ-500 手测——评论只有粘贴路径,点选本地文件按钮未实现(spec 0301 §2.2 的隐式 file input 实现偏差);description 无任何附件入口。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 评论框旁 +1「📎」点选按钮;description 保存按钮旁 +1「上传附件」点选按钮 |
| 数据面 | 无(零接口/零迁移;评论草稿链 `uploadDrafts` 与 item 级链 `uploadAttachment` 原样复用) |
| 视图 | 两处 +1 按钮;其余零变化 |
| 可观测面 | 无 |
| 反向操作 | revert 即回退 |

## 1. 需求(范围/非目标)

现状实锤:`CommentsTab` 只有 `onPaste`(Ctrl+V),点选路径缺失(0301 设计了隐式 input 但未接线);description 只能打字,文件进不了 item 级附件区。

- **范围内**:两处点选入口。
- **非目标**:description 正文内嵌引用(515);缩略图(512 已做);拖拽上传(0301 D2 否决过,维持);粘贴入口改动(已有,不动);description 附件与正文关联的元数据(515 设计)。

**语义**:评论点选 → 走既有草稿链(上传为 draft chip → 随评论提交 attachmentIds);description 点选 → 走 item 级附件链(落附件区列表,即 513 内嵌区/当前独立 tab)。

## 2. 详细设计(代码级)

| 文件 | 改动 |
| --- | --- |
| `CommentsTab.tsx` | + `useRef<HTMLInputElement>` 隐式 `input[type=file][multiple][hidden]` + 「📎」按钮(发送按钮左侧;busy 不独立跟踪,草稿 chip 自带 uploading 态)→ `onChange` 调 `onPasteFiles(files)` 后清 value |
| `page.tsx` | description 保存行 + 「上传附件」按钮 + 隐式 input → `uploadAttachment(file)` 循环(复用 `AttachmentsTab` 同款;失败 toast/横幅路径沿用) |
| 文案 | `texts.ts` + `attachmentsPick`(「点选文件」)/ 复用 `attachmentsUpload` |
| 测试 | `CommentsTab.test.tsx` +2 例(点选触发 input、多文件逐个进草稿);page 层沿用现覆盖(upload 链已有测试) |

### 状态×动作真值表(评论框入口 × 文件)

| 入口 | 动作 | 结果 |
|---|---|---|
| 📎 点选 | 选 1..n 个文件 | 逐个上传 → draft chip(失败=红 chip 可删) |
| Ctrl+V 粘贴图 | 有文件 | 同上(不动) |
| 发送 | drafts 有 uploading | 禁用(blockSend 既有) |

### 否决的备选

- **附件区组件复用进评论框**:附件区是 item 级列表,嵌评论框语义错 —— 否决。
- **description 入口做成整块 dropzone**:布局侵入,0301 已否决拖拽 —— 否决。

## 3. 手工测试用例

- [ ] 评论框:📎 点选 2 个文件 → 2 个草稿 chip → 发送 → 评论卡渲染缩略图/附件引用
- [ ] description 旁「上传附件」点选 1 个文件 → 附件区列表出现该文件

## 4. As-built

(完工后补)
