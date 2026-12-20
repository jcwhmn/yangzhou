# Slash Command 引擎可行性分析与 Item 拆分

- **日期**:2026-12-20
- **输入文档**:`D:\obsidian\projects\yangzhou\slash-command-engine-requirements-design.md`(v1.0 初稿,537 行)
- **关联文档**:
  - `docs/planning/2026-12-20-Markdown内容能力可行性.md`(Markdown 内容能力,本文件是其增量补充)
  - `D:\obsidian\projects\yangzhou\project-management-markdown-requirements-design.md`
- **核对基线**:`main` `6b4716f5`
- **性质**:静态可行性评估 + 票拆分建议;不写实现、不建票(建票另行确认)

---

## 0. 结论摘要

**方案可行**,且应作为编辑器阶段(M2)的核心能力而不是后续锦上添花(与输入文档 §15 结论一致)。

- **增量工作量约 4.5 人日**:Slash 引擎 + P0 命令 1.5d、P1 结构化/行内命令 1d、受控模板命令 2d(可延后)。
- **与 Markdown 文档合并后的总盘**:约 **20 人日**(原 15.5d + Slash 4.5d);M2 由 3.5d 增至 8d,新增 M2-4 / M2-5 / M2-6 三张子票。
- **三个关键判断**:
  1. **技术路径清晰**:若 M0-2 选定 Tiptap,`@tiptap/suggestion 3.35.3`(MIT,peer 依赖 `@tiptap/core` / `@tiptap/pm` / `@floating-ui/dom`)已提供 `/` 触发、query 管理、上下键/Enter/Escape 回调;命令面板用 MUI `Popper` + `List` 渲染即可。ProseMirror/Milkdown 需自写 ProseMirror 插件(约多 0.5d),同样可行。
  2. **纯前端能力,不需要后端改造**(第一阶段):命令注册表为前端内置 TS 配置,命令只是对编辑器事务的封装;保存的仍是 Markdown 文本,由 M1-1 的服务端校验兜底。只有 Phase 3 的"管理员模板命令"需要服务端存储/权限/API。
  3. **最大的集成风险在评论框**:现有评论是 **Enter 发送**(`CommentsTab.tsx:168-175`),且**没有 `isComposing` 守卫**(中文输入法选词回车会误发送)。Slash 面板打开时 Enter 必须改为"执行选中命令",方向键/Backspace 也不能穿透到编辑器或发送逻辑;这需要在 M2-2/M2-4 里显式定义优先级并写测试。

---

## 1. 现状对照(证据)

| 文档要求 | 当前实现 | 结论 |
|---|---|---|
| §4.1 `/` 触发命令面板 | 无编辑器、无 `/` 触发、无面板(`web/package.json` 无编辑器/命令依赖) | 随 M2 编辑器一起建设;M0-2 spike 一并验证 Slash 实现路径 |
| §5 命令清单(块级/行内) | M2-1 已规划工具栏覆盖同类格式(粗体/斜体/标题/列表/任务列表/链接/代码块/引用/表格/分割线) | **Slash Handler 与工具栏共用同一套编辑器命令**,不重复实现;命令层只做参数/定位/弹窗差异 |
| §5.3 项目扩展命令 | M3-2(提及)、M3-3(Item 引用)、M3-4(附件/图片)已规划对应能力,但无 slash 入口 | 在 M3-2/3-3/3-4 的范围内增加 `/mention`、`/item`、`/attachment`、`/image` 入口;依赖 M2-4 |
| §6 命令定义模型 | 无命令注册表;文案外置在 `web/lib/texts.ts` | 新建前端内置 `CommandRegistry`(TS);显示名/描述入 `texts.ts` |
| §4.3 键盘交互 | 评论 `onKeyDown` 仅处理 `Enter && !shiftKey` 发送(`CommentsTab.tsx:168-175`),无面板态、无 `isComposing` 判断 | M2-2 补 IME 守卫;M2-4 定义"面板打开时 Enter/方向键/Escape 优先归面板" |
| §4.1 触发边界 | 无 | 需明确规则并测试:`https://`、`2026/12/20`、`a/b`、行内代码/代码块/链接内不触发 |
| §6.4 自定义模板 | 无模板/命令存储,无管理入口 | 第一阶段只做内置命令;模板命令放 M2-6(P2),需服务端存储 + 管理员权限 |
| §11.3 安全 | 保存内容将走 M1-1 服务端校验;链接目前只认 `http(s)`(`web/lib/attachmentRefs.ts`) | Slash 产物仍是 Markdown,服务端校验兜底;模板内容同样过校验;不执行脚本 |
| 词汇表 | 文档写 `issue_reference` / Issue | 项目词汇是 **Item** → 命令改 `item_reference`,标签"引用条目",引用键 `YPJ-123` |

**文档内部冲突(必须先解决)**

- `task_list` 的别名含 `task`(§5.1),`issue_reference` 的别名也含 `task`(§5.3)→ **别名冲突**。建议:`task_list` 保留 `todo`、`task`;`item_reference` 使用 `issue`、`item`、`ref`(去掉 `task`);注册表加载时做大小写不敏感唯一性校验,冲突 fail-fast。

---

## 2. 分项可行性

### 2.1 触发检测(可行,低风险,需测试固化)

- 触发条件建议:光标前一个字符是**行首或空白**,且 `/` 后未出现空白;光标不在行内代码、代码块、链接内;输入法组合中(`isComposing`)不触发。
- 反例必须覆盖:`https://example.com`(前有 `:`/`/`)、`2026/12/20`(前有数字)、`src/app/page`(前有字母)、`/` 位于单词中间。
- Tiptap 用 `Suggestion` 插件的 `allowedPrefixes`/`allow` 回调;ProseMirror 自写插件用 `PluginKey` 维护面板状态 + 正则匹配;规则做成纯函数(可单测)。
- 可配置:触发字符、是否仅行首/空白后、是否在 comment 启用(默认启用)。

### 2.2 命令注册表(可行,低风险)

- 数据结构直接采用文档 §6.1 的 `EditorCommand`(id/name/label/description/aliases/category/icon/executionType/handler/sortOrder/enabled/contexts/permissions)。
- 第一阶段全部前端内置(TS 模块),按 `contexts`(description/comment)与 `enabled` 过滤;`label`/`description` 从 `texts.ts` 取中文文案;别名小写、唯一、不含 `/`。
- 搜索/排序纯函数:关键字完全匹配 > 别名完全匹配 > 命令名前缀 > 显示名匹配 > 描述匹配;同分按 `sortOrder`;大小写不敏感;命令总数约 15–20 个,O(n) 过滤无性能问题。
- 最近使用记录(localStorage)属 Phase 2 可选项,不影响新用户发现基础命令。

### 2.3 面板与交互(可行,低风险)

- 面板:MUI `Popper`(锚定光标位置)+ `List`/`ListItemButton`,或自定义 `role="listbox"` + `role="option"` + `aria-activedescendant`;焦点留在编辑器,屏幕阅读器可读名称/描述;选中态用背景 + 边框/图标,不只靠颜色。
- 键盘:ArrowUp/Down 切换、Enter 执行、Escape 关闭(保留已输入的 `/query`,由用户决定是否删除)、Tab 可选、Backspace 删查询字符且查询为空时关闭面板;鼠标点击/悬停选中。
- 无匹配:显示"没有匹配的命令",不自动执行相似命令,保留输入。
- 分类:基础格式、列表与任务、结构化内容、项目管理、模板;默认展示常用命令分组,搜索时展示全部匹配项。
- 焦点/光标:面板打开期间编辑器 `onKeyDown` 先交给面板处理并 `preventDefault`,面板关闭后 `editor.focus()` 恢复。

### 2.4 命令执行与编辑器集成(可行,中风险在细节)

- 执行必须走编辑器事务:删除 `/query` 触发文本 → 在当前位置插入结构/包裹选区 → 设置光标;支持撤销/重做(Tiptap `history` 扩展天然支持);失败时保留原始输入。
- 各命令的差异:
  - `heading`:打开 1–3 级选择(子菜单/弹窗)或插入默认 H2;
  - `bullet_list`/`ordered_list`/`task_list`:插入列表项并把光标放到文本处;
  - `code_block`/`quote`/`divider`:插入块并定位;
  - `table`:打开行列配置(默认 3×3)或直接插入默认表格;
  - `bold`/`italic`/`strike`/`inline_code`:有选区则包裹选区,无选区则插入占位文本并选中;
  - `link`:打开链接输入(URL + 文本),**校验仅 `http/https`**,与渲染安全规则一致;
  - `date`:插入 `yyyy-MM-dd` 文本或打开日期选择(可复用 `DateInput`),P2 可选。
- 工具栏与 Slash 共用 Handler 层:例如"加粗"按钮与 `/bold` 调同一个编辑器命令,避免两套行为漂移。
- 表格/标题选择等"配置界面"用 MUI `Popover`/`Dialog`,执行后恢复编辑器焦点。

### 2.5 评论框集成(可行,但必须显式处理优先级)

- **Enter 优先级**:面板打开时 Enter 执行选中命令且不发送评论;面板关闭时 Enter 发送(现有行为);Shift+Enter 始终换行。
- **IME 守卫**:`isComposing` 为 true 或 `keyCode === 229` 时不发送、不执行命令;这同时修掉现有评论框中文选词误发送的隐患(建议纳入 M2-2)。
- 粘贴文件/图片链路(`onPasteFiles`、草稿 chip)不受影响;`/` 后继续输入不应触发附件粘贴逻辑。
- 评论面板用紧凑尺寸;评论命令集与描述共享 `contexts` 定义,是否禁用表格/标题在 SRS 决定(建议全开,仅 UI 紧凑)。

### 2.6 项目扩展命令(可行,依赖 M3 能力)

- `/mention` → 打开成员选择器(复用 M3-2 的候选数据),插入稳定 mention 节点;
- `/item`(别名 `issue`/`ref`)→ 打开 Item 搜索选择器(复用全局搜索/可见性过滤),插入 Item 引用节点(M3-3);
- `/attachment`、`/image` → 打开附件选择或上传流程(复用现有附件上传/presign,M3-4);
- 搜索/选择结果必须按当前用户权限过滤,不暴露无权资源;命令只是入口,权限校验在业务 API。
- 这些命令的 handler 属于 M3-2/3-3/3-4 的范围,本文件只新增"入口与面板接线"的验收点。

### 2.7 受控模板命令(可行,Phase 3 / P2)

- 仅支持"模板"型自定义命令(插入一段预置 Markdown),**不支持脚本/HTML/任意代码**;模板内容作为普通文档内容,保存时过 M1-1 服务端校验。
- 需要服务端存储(建议 workspace 或 project 级 `content_template` 表或项目设置 JSONB,spec 定)+ 管理员权限(复用 `AdminGuard` 或项目管理员)+ CRUD API + 管理 UI;冲突规则:内置命令关键字优先,自定义不得占用内置关键字/别名;重复别名拒绝。
- 模板变更/删除对已插入内容无影响(已序列化为 Markdown 文本)。
- 预估 2d;第一阶段不做,先做内置命令。

### 2.8 安全、性能与可访问性

- 安全:命令是客户端录入辅助,不改变信任边界;链接弹窗校验协议;模板受控;不执行脚本;服务端仍以 M1-1 校验为准。
- 性能:注册表 <20 条,过滤/排序同步完成;编辑器已动态导入;面板按需渲染;命令配置不来自网络(第一阶段),无缓存/降级问题。
- 可访问性:完整键盘操作、焦点可见、`aria-activedescendant`、不依赖颜色、Escape 关闭后焦点回编辑器;Playwright 键盘用例覆盖。

---

## 3. 与输入文档的差距/需对齐

1. **术语**:`issue_reference` / Issue → `item_reference` / Item;标签"引用条目",关键字 `issue`/`item`/`ref`(去掉与 `task_list` 冲突的 `task`)。
2. **别名冲突**:`task` 同时出现在 `task_list` 与 `issue_reference`;需在注册表加载时校验唯一性(见 §1)。
3. **IME 组合输入**:文档未提;中文优先产品必须处理 `isComposing`,否则选词回车会误发评论/误执行命令。
4. **评论 Enter 发送**:与文档 §4.3 "Enter 执行当前选中项"存在交互冲突;需按"面板打开 → 命令优先,关闭 → 发送"定义。
5. **触发边界**:文档 §4.1 留为可配置;建议给出明确规则(行首/空白后 + 非代码/链接内 + 非 IME)。
6. **Escape 行为**:文档写"保留或按产品规则处理原始输入";建议保留已输入的 `/query`,只关闭面板。
7. **命令存储**:第一阶段前端内置,无服务端配置;文档 §14 Q4 的建议默认即此;模板命令另立 M2-6。
8. **与工具栏关系**:文档未说明;建议工具栏与 Slash 共用 Handler,避免重复实现与行为不一致。
9. **与 M3 关系**:提及/引用/附件命令依赖 M3-2/3-3/3-4 的能力,需在那些票的验收里加 slash 入口。

---

## 4. 待拍板决策与建议默认

| # | 问题(文档 §14 + 补充) | 建议默认 |
|---|---|---|
| 1 | 触发范围 | 行首或空白后触发;URL/日期/路径/行内代码/代码块/链接内不触发;IME 组合中不触发 |
| 2 | 关键字语言 | 英文关键字 + 中文显示名/描述(文案入 `texts.ts`);中文别名后续可选 |
| 3 | 自定义权限 | 第一阶段仅内置命令;Phase 3 仅管理员配置模板(workspace/project 级) |
| 4 | 命令存储 | 第一阶段前端内置 TS 注册表;模板命令服务端持久化(M2-6) |
| 5 | 默认面板 | 展示常用命令并按分类分组;搜索覆盖全部启用命令 |
| 6 | Comment 能力 | 共享同一引擎与命令集,面板紧凑;`contexts` 可过滤(建议全开) |
| 7 | 命令冲突 | 内置优先;自定义不得占用内置关键字/别名;同空间别名唯一、大小写不敏感 |
| 8 | Enter 优先级(补充) | 面板打开 → Enter 执行命令;关闭 → 评论 Enter 发送;`isComposing` 时两者都不触发 |
| 9 | Escape(补充) | 关闭面板,保留已输入的 `/query` |
| 10 | 模板范围(补充) | 只支持插入 Markdown 模板;不支持脚本/HTML/可执行逻辑 |

---

## 5. Item 拆分(增量)

在 `docs/planning/2026-12-20-Markdown内容能力可行性.md` 的伞票下新增 3 张子票:

| # | 建议标题 | 预估 | 依赖 | 范围与验收要点 | 优先级 |
|---|---|---|---|---|---|
| M2-4 | **Slash 命令引擎 + P0 命令(heading/列表/任务列表/链接)** | 1.5d | M2-1、M2-2(可并行开发,先接 Description) | 触发检测(边界/排除 URL/日期/路径/代码/链接/IME);命令注册表(TS,含 aliases/contexts/enabled/sortOrder);搜索过滤与排序纯函数;MUI 面板(键盘/鼠标/无匹配/Escape);P0 命令 Handler(复用编辑器命令);面板打开时 Enter 优先;焦点恢复;撤销重做;纯函数单测 + 组件/键盘测试 + e2e;文案入 `texts.ts` | P1 |
| M2-5 | **Slash P1 结构化/行内命令 + 参数界面** | 1d | M2-4、M2-1 | `code_block`/`quote`/`table`/`divider`/`bold`/`italic`/`strike`/`inline_code`;表格行列配置(默认 3×3)、标题级别选择;无选区时插入占位并选中;链接弹窗 URL 仅 http/https;常用排序与最近使用(localStorage,可选);测试 | P1 |
| M2-6 | **受控模板命令 + 管理员配置(Phase 3)** | 2d | M1-1、M2-4 | 服务端模板存储(spec 定表/JSONB)+ 管理员 CRUD API + 管理 UI + 权限;模板仅 Markdown 文本、过 M1-1 校验;内置关键字优先、别名冲突拒绝;模板插入可撤销;无脚本/HTML;单测/集成测试;`api.http` 同步 | P2 |

**对已有子票的范围修订**(不新增票,验收里补 slash 入口):

| 票 | 修订 |
|---|---|
| M0-2 | spike 增加"所选编辑器上 Slash 触发/面板/键盘事件的实现路径"验证(如 Tiptap `@tiptap/suggestion`) |
| M2-2 | 评论编辑器补 `isComposing` 守卫(中文输入法回车不误发送);与 M2-4 定义 Enter 优先级 |
| M2-3 | 体验收口涵盖 Slash 面板的 a11y/移动端/文案(与 M2-4 验收对齐) |
| M3-2 | 增加 `/mention` 入口(打开成员选择器并插入 mention 节点) |
| M3-3 | 增加 `/item`(别名 `issue`/`ref`)入口(打开 Item 搜索选择器并插入引用) |
| M3-4 | 增加 `/attachment`、`/image` 入口(打开附件选择/上传流程) |

**修订后总预估**:原 124h + 12h + 8h + 16h = **160h ≈ 20 人日**(伞票不计);其中 M2 = 64h = 8d。

**依赖链**:`M0-1 → M0-2 / M1-1 / M1-2 → M1-3 → M2-1 → M2-4 → M2-5 → M2-6;M2-2 与 M2-1 并行 → M2-4 接入评论;M3-* 依赖 M2-4(扩展命令入口)`。

**建议排期顺序**:M2-1 → M2-4(P0 slash,与编辑器核心一起交付)→ M2-2 → M2-5 → M2-3 → M3-1/3-2/3-3/3-4 → M3-5 → M2-6。

**最小可交付组合(不变)**:M0 + M1 ≈ **5.5 人日**(安全渲染);若加"编辑器 + P0 slash":再加 M2-1(2d)+ M2-2(1d)+ M2-4(1.5d) ≈ **10 人日**。

---

## 6. 执行建议

1. **先做引擎、后做命令**:M2-4 把"触发 + 注册表 + 过滤/排序 + 面板 + 键盘"做成独立模块,命令 Handler 通过注册表挂入;后续 M2-5、M2-6、M3 命令只加定义与 Handler,不改面板核心(对应文档 §12.4 验收)。
2. **工具栏与 Slash 共用 Handler**:M2-1 的工具栏按钮直接调用同一组编辑器命令,避免两套实现。
3. **M0-2 spike 一并验证 Slash**:Tiptap 选型时验证 `@tiptap/suggestion` 与 MUI Popper 的集成、Enter/Escape 与评论发送的优先级;若选 ProseMirror/Milkdown,评估自写插件 +0.5d。
4. **测试先行**:触发边界、别名冲突、过滤排序做成纯函数单测;面板键盘、Enter 优先级、IME 用组件/Playwright 覆盖;保存后的 Markdown 仍走 M1-3 安全/往返夹具。
5. **建票规约不变**:并入同一伞票;不 assign、默认 backlog、带预估、`--desc-file`、`yz items show` 回读、父票用 `PATCH /api/items/{id}` 的 `parentItemId` 挂接;每票先立 spec。

---

## 7. 风险与缓解

| 风险 | 影响 | 缓解 |
|---|---|---|
| 评论 Enter 发送与面板 Enter 执行冲突 | 选命令时误发评论或反之 | 显式优先级(面板打开→命令);`preventDefault`/面板态判断;e2e 覆盖 |
| 中文输入法组合回车误触发 | 选词时误发送/误执行 | `isComposing` 守卫(修现有评论框);组合期间不触发 `/` |
| `/` 在 URL/日期/路径中误触发 | 打断正常输入 | 边界正则 + 代码/链接上下文排除 + 单测反例 |
| 别名冲突(`task`) | 命令不可预期 | 注册表加载唯一性校验 fail-fast;内置优先;`item_reference` 去掉 `task` |
| 编辑器选型影响 Slash 成本 | 自写插件工期增加 | M0-2 spike 同步验证;Tiptap 优先用 `@tiptap/suggestion` |
| 自定义模板被用作注入入口 | XSS/脚本风险 | 仅 Markdown 文本、服务端 M1-1 校验、禁脚本/HTML、管理员权限 |
| 工具栏与 Slash 行为漂移 | 同一操作两种结果 | 共用 Handler 层;同一套编辑器命令 |
| 面板 a11y/焦点问题 | 键盘用户不可用 | combobox/listbox ARIA、焦点回编辑器、Playwright 键盘用例 |

---

## 附录:选型候选(2026-12-20 npm 实测)

| 包 | 版本 | 许可证 | 备注 |
|---|---|---|---|
| `@tiptap/suggestion` | 3.35.3 | MIT | `/` 触发与查询/键盘回调;peer:`@tiptap/core`、`@tiptap/pm`、`@floating-ui/dom` |
| `@tiptap/react` | 3.35.3 | MIT | 编辑器框架,peer 支持 React 19 |
| `@tiptap/markdown` | 3.35.3 | MIT | Tiptap 官方 Markdown 扩展 |
| `@floating-ui/dom` | ^1.0.0 | MIT | 面板定位(可改用 MUI Popper,避免额外依赖) |
| 命令注册表/过滤/排序 | — | — | 项目内自研纯函数,无第三方依赖 |
