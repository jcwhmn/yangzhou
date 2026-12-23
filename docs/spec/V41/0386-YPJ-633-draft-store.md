# 0386 — YPJ-633:S1 草稿保护(localStorage)核心 + 评论接入

> 票:YPJ-633(V41 Markdown 内容能力,18h)。本 spec 只覆盖 **S1 切片**;全票拆分见 §0。

## 0. 全票拆分(垂直切片,各自独立可合)

| 切片 | 内容 | 依赖 | 状态 |
|---|---|---|---|
| **S1**(本 spec) | `lib/draftStore.ts`(键/7 天 TTL/节流写)+ `useItemComments` 接线 + 「恢复草稿?」提示 + 单测 | 无 | 本分支 |
| S2 | 描述编辑区接同一 store(画 615 的 `onUpdate` / `cancelDescEdit` / `saveBasics` 三入口) | YPJ-615(已合并 `09e04b77`) | 本分支 |
| S3 | 离线守卫:订阅 `connection-store`,两处保存禁用 + 提示 | S1 | 本分支 |

## 1. 设计

**存储**(`web/lib/draftStore.ts`,纯函数 + 一个节流工厂,便于单测):

```text
键   yz-draft:<scope>:<userId>:<itemId>        scope = "comment" | "description"
值   { v: 1, text: string, at: number }         at = 最后写入时刻
TTL  7 天(read 时过期 → 顺手删并返回 null)
空文本  写空 = 删除(避免残留空草稿)
```

- `userId` 取 `useMe()?.memberId`(me-store 单例);未登录/未取到时**不落盘**(fail-safe:宁可不存,也不跨用户串草稿)。
- 节流 500ms:打字不每次写 `localStorage`(票面「实时落草稿(节流)」);卸载时 flush 最后一次。
- 保存成功 → `clearDraft`:提示不再出现(票面验收 2)。

**接入**(`useItemComments`):

- `newComment` 变化 → 节流写草稿;`addComment` 成功(setNewComment(""))→ 清草稿。
- 挂载时若草稿非空且当前输入为空 → 暴露 `pendingDraft`;`recoverDraft()` 把草稿填回输入框,`discardDraft()` 清掉。
- UI 提示落在 `CommentsTab`(输入框上方一行:文案 + 恢复/丢弃),不新增弹窗。

**文案外置**:`t.item.draftPending` / `t.item.draftRecover` / `t.item.draftDiscard`。

**不做**(票面边界与其它切片的):描述侧接入(S2)、离线禁用(S3)、草稿跨设备同步、附件草稿(chip 链路已由 spec 0301 管)。

## 1.1 S2 描述侧接线(615 合并后补)

| 入口 | 行为 |
|---|---|
| `onDescUpdate`(= 615 编辑器的 `onUpdate` + 回退 TextField 的 `onChange`) | `setDescription` + 节流写 `scope=description` 草稿 |
| 挂载/切票(依赖 `item` 已加载) | 读草稿;**与已存 description 相同则不提示** |
| 提示行(只读态显示) | 「有未发送的草稿 [恢复草稿] [丢弃]」;恢复 → 回填并进入编辑态 |
| `saveBasics` 成功 | `clearDraft` + 取消挂起写 + 清提示 |
| `cancelDescEdit` 确认放弃 | `clearDraft` + 取消挂起写 + 清提示 |

## 2. 验收对照

- [x] 刷新页面后出现恢复提示,恢复内容与离开前一致(S2 真机实证:见 §2.1)
- [x] 保存成功后不再提示(代码路径:`saveBasics` → `clearDraft`;注释侧由 D10 单测背书,描述侧归手测)
- [x] 断网时保存禁用并有提示(S3;`CommentsTab` C3 单测)
- [x] 组件测试覆盖:`draftStore` D1–D7(键隔离/空文本删除/TTL 过期/损坏 JSON/未登录/节流/清理)、`useItemComments` D8–D10、`CommentsTab` C1–C3

## 2.1 S2 真机实证(2026-12-22,wt-633 `next dev @3014` → prod API 只读,全程未向服务端写入)

| 步骤 | 观察 |
|---|---|
| 详情报错编辑(615 Tiptap 编辑器)→ 末尾输入 `DRAFT-MARKER-633` | localStorage 出现 `yz-draft:description:<userId>:<itemId>`,`text` 为编辑器 Markdown 原文 |
| 刷新页面 | 只读态出现「有未发送的草稿 [恢复草稿] [丢弃]」,已存正文未被改动 |
| 点「恢复草稿」 | 进入编辑态、编辑器内容含 `DRAFT-MARKER-633`、提示消失、草稿键保留(仍可继续编辑) |
| 点「取消」(确认框允许) | 退出编辑、正文回滚(无 marker)、**草稿键清空** |