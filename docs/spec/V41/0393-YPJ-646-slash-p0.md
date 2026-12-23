# 0393 · YPJ-646 Slash P0 命令集(heading h1-h3 + 三种列表 + 链接)

> 父票 YPJ-623(M2-4,阶段 3);依赖 YPJ-645 引擎(已 Done,#590)。SRS 格式,单一真相源。

## 1. 目的与范围

在 645 引擎注册表(`builtinCommands`)上落地 P0 命令集:标题 h1-h3、无序/有序/任务列表、链接。面板、键盘导航、过滤、降级全部复用引擎,**零引擎改动**。

**不在范围**:P1 命令集(YPJ-624)、模板命令(YPJ-648)、参数化命令界面、评论编辑器面板接入。

## 2. 术语

沿用 spec 0391 §2(命令/触发串/面板)。

## 3. 命令集与语义

### 3.1 注册表(8 条)

| id            | label(过滤目标) | aliases                  | 动作(chain)                                       |
| ------------- | --------------- | ------------------------ | ------------------------------------------------- |
| `heading1`    | 标题1           | h1, yiji, biaoti1        | `setHeading({ level: 1 })`                        |
| `heading`     | 标题2           | h2, biaoti(645 样例保留) | `setHeading({ level: 2 })`                        |
| `heading3`    | 标题3           | h3, sanji, biaoti3       | `setHeading({ level: 3 })`                        |
| `bulletList`  | 无序列表        | ul, wuxu, liebiao        | `toggleBulletList()`                              |
| `orderedList` | 有序列表        | ol, youxu                | `toggleOrderedList()`                             |
| `taskList`    | 任务列表        | todo, renwu              | `toggleTaskList()`                                |
| `link`        | 链接            | a, lianjie, url          | prompt 取 URL → 插入 URL 文本并挂 link mark(§3.3) |

- 645 样例命令 `heading`(h2)原样保留:id 与 e2e 不动,P0 以 `heading1`/`heading3` 补齐 h1/h3。
- 列表命令落**空段落**时即建立列表首项;已在列表内再执行为切换语义(tiptap toggle 原生行为)。

### 3.2 中文过滤

前缀匹配走引擎既有 `filterCommands`:`/标题` 命中 标题1/标题2/标题3,`/无序`/`/有序`/`/任务` 各命中一种列表,`/链` 命中 链接(前缀语义,「列表」不是「无序列表」的前缀)。无新增过滤逻辑。

### 3.3 链接命令(prompt 复用 615 路径)

- 执行 `link`:`window.prompt`(文案复用 `t.markdown.linkPrompt`,预填同 615)取 URL;**链组装期同步阻塞**,取消/非法时的产物语义见 D1。
- URL 校验复用 615 口径:`/^https?:\/\//i`(SAFE_HREF 从 `descriptionEditor.ts` 导出共用,不复制两份);非法 → `alert(t.markdown.linkInvalid)`。
- 插入走 615 §7.3 **空选区口径**:插入 URL 文本本身并挂 `link` mark(触发场景光标前是空白/空段,选区恒为空,不涉 extendMarkRange 分支)。

### 3.4 与 Markdown 快捷输入不冲突(票面出口)

Slash 命令经 chain 直接落节点/mark,不产生 `# `/`- `/`[x] ` 等输入规则触发串;615 的 Markdown 快捷输入监听键入文本,`/…` 触发串被引擎删除后不留残文,二者无交集。

## 4. 架构

- 改动收敛两文件:`web/lib/content/slashCommands.ts`(仅扩 `builtinCommands` + link 的 `build`)与 `web/lib/content/descriptionEditor.ts`(导出 `SAFE_HREF`)。
- `SlashCommand` 契约不变;文案若需新增 label 之外的字符串一律外置 `web/lib/texts.ts`。
- **架构破坏:无。**

## 5. 验收标准

- 单测(headless,沿用 slashCommands.test.ts 夹具,注意 0391 §坑 3:不带 focus):注册表 8 条完整性(id/label/aliases);每条 build 在 headless 编辑器上落点正确(h1-h3/三种列表/link mark + href);link 取消 → 仅删触发串;SAFE_HREF 非法不入链。
- e2e(每条命令 1 条 + 2 条出口,整行路径格式):
  - `/标题1`、`/标题2`、`/标题3`、`/无序列表`、`/有序列表`、`/任务列表`、`/链接`(Playwright 处理 prompt dialog)各 1 条;
  - 中文过滤词命中(如 `/标题` 面板出现三条标题);
  - 与 Markdown 快捷输入共存(键入 `# ` 出 h1、再 `/任务列表` 正常)。
- 全量 vitest / tsc / format 绿;既有 e2e(645 的 slash-commands.spec.ts)无回归。

## 6. 开放决策清单

| #   | 决策                                                                                                                                         | 建议                 |
| --- | -------------------------------------------------------------------------------------------------------------------------------------------- | -------------------- |
| D1  | link 的 prompt **取消或非法 URL** 时,`/链接` 触发串已随 chain 删除(不产任何内容)——对齐「用户已明确选中命令」语义,区别于 Esc 半途关闭(留文本) | 取消即删触发串       |
| D2  | 保留 645 样例 `heading`(h2),补 `heading1`/`heading3`,而非改名三件套                                                                          | 保留(645 e2e 零回归) |
| D3  | link 用 `window.prompt` 阻塞式,复用 615,不引入 Dialog 组件                                                                                   | prompt               |
