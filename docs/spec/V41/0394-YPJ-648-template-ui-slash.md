# spec 0394 — YPJ-648 M2-6b 模板管理 UI + 编辑器集成

> 父票 YPJ-625(M2-6);后端 API 已合入 main(YPJ-647 / spec 0392,`/api/content-templates`);Slash 引擎已合入(YPJ-645 / spec 0391)。
> 前置实锤(2026-12-23 读码):引擎 = `web/lib/content/slashCommands.ts`(`builtinCommands` + `SlashSuggest` storage.commands);编辑器 = `DescriptionEditor.tsx`(`loadMarkdown` = `setContent(escapeRawHtml(md), {contentType:"markdown"})`);管理页先例 = `web/app/members/page.tsx`(`me?.admin` 页级守卫)+ `AppNav.tsx` `adminOnly` 导航项;API 客户端 = `web/lib/api.ts`。

## 影响面清单(五列)

| 面 | 回答 |
|---|---|
| 入口 | 管理页 `/templates`(AppNav adminOnly);编辑器 `/` 面板「模板」命令组(仅描述编辑器,面板挂载处);`/` 面板键盘/鼠标全沿 0391 引擎,零改引擎本体 |
| 数据面 | 只读新 API `GET/POST/PUT/DELETE /api/content-templates`;前端零 schema 变更;模板内容经既有 escapeRawHtml→markdown setContent 解析链,清洗不变 |
| 视图 | 新导航项(admin 可见);看板/甘特/详情零变化;描述编辑器 `/` 面板多「模板」命令组 |
| 可观测面 | 无(沿用后端口径:模板为 workspace 配置,不进 item_activity);面板打开失败静默降级为内置命令 |
| 反向操作 | 删除/停用模板:已插入内容不受影响(插入即解析为文档节点);undo 一次全退(引擎事务保证,0391);模板拉取失败:面板仍可用(仅内置命令) |

## ① 需求

**范围**

1. **管理端配置 UI**(workspace admin):`/templates` 页 = 列表(alias/name/enabled/sortOrder/更新时间)+ 新建/编辑表单 + 删除确认;字段与后端契约一致(alias 形状错/保留字/重复别名/内容违规的后端 400 `fields` 原样展示);文案外置 `texts.ts`。
2. **编辑器集成**:描述编辑器 `/` 面板挂「模板」命令组——拉 `GET /api/content-templates` 转 `SlashCommand`;选中插入模板 Markdown,走既有解析/清洗链;可撤销。

**非目标**

- 评论编辑器不挂(面板未挂,引擎按 0391 §3.4 降级);模板使用统计/审计;拖拽排序(表单数字输入 sortOrder);project 级模板。

## ② 详细设计

### 管理 UI

- `web/app/templates/page.tsx`:列表 + Dialog 表单(新建/编辑复用);页级守卫沿 members 先例(`!me?.admin` → 禁发 admin API + 禁框提示)。
- 删除前 ConfirmDialog(复用 `web/components/ConfirmDialog`);表单校验前端只做形状提示(alias 正则),**判定权威在后端**,400 `fields.alias`/`fields.content` 落表单红字。
- `web/lib/api.ts` 追加 content-template 五个调用(沿用现有 client)。
- `AppNav.tsx`:`{ href: "/templates", label: t.nav.templates, adminOnly: true }`(置于 members 旁);`texts.ts` 补 `nav.templates` + `templates.*` 全组文案。

### 编辑器集成

- `slashCommands.ts`:
  - `templateToCommand(tpl): SlashCommand`:`id: "tpl-<alias>"`、`label: "模板:"+name`、`aliases: [alias]`、`build: (chain) => chain.insertContent(escapeRawHtml(tpl.content), { contentType: "markdown" })`;
  - **实现时实锤**:tiptap 3 `insertContent` 是否接受 `contentType: "markdown"` 选项(`setContent` 已实证支持);不接受则降级 `loadMarkdown` 同款两步(临时 setContent 不行——会清文档;则改用 remark/markdown→JSON 或插入纯文本),**取舍记 As-built**。
  - 引擎已保证 build 与触发串删除同一 chain 事务 = undo 一次全退(0391),模板命令免费获得。
- **动态命令集**:`SlashStorage.commands` 现为静态数组。`SlashMenu.tsx` 挂载时 fetch 模板 → `storage.slashCommands.commands = builtinCommands + templates.map(templateToCommand)`;失败或非登录态静默保留内置(0391 §3.4 降级纪律);**不改引擎 plugin 本体**,只往既有 storage 写。
- RESERVED 同源:模板 alias 冲突判定在后端(保留字 + 唯一),前端不重复判定;`builtinCommands` 新增 id 不落库、与后端保留字无交集(模板 id 前缀 `tpl-` 天然错开)。

### 测试(规矩见 frontend-testing skill,写测试前必读)

- 单测/组件测试(vitest):
  - `templateToCommand`:label/aliases/id 映射;headless editor 插入模板 markdown → getMarkdown 往返一致、HTML 载荷被 escapeRawHtml 清洗;undo 一次全退(含触发串);
  - `SlashMenu` 挂载拉取:成功 → storage.commands 追加模板组;失败 → 仅内置;
  - 管理页:列表渲染 / 表单提交 / 400 fields 落红字 / 非 admin 不发请求;
  - **复用 617 落地的 jsdom Range stub**(prosemirror focus 坑)。
- e2e(票面出口):配置模板 → 编辑器 `/` 选中 → 插入结构正确;另 1 条 manual(票面验证清单)。

## ③ 手工测试用例(QA / manual test)

1. admin 建 alias=`standup`、content=`## 站会\n- 昨天\n- 今天\n- 阻塞` 的模板 → 列表出现。
2. 描述编辑器输入 `/站` → 面板出现「模板:站会」→ Enter → 文档插入 h2「站会」+ 三条列表项;Ctrl+Z 一次全退(含 `/站`)。
3. 别名 `todo` → 表单红字「内置命令关键字,不可占用」;重复别名 → 红字「已被其他模板占用」;content 含 `data:` 协议链接 → 红字违规信息。
4. 非 admin 账号:导航无「模板」入口;直接访问 `/templates` 不发任何写请求。
5. 停用模板(enabled=false)→ 编辑器面板不再出现该命令;删除模板 → 已插入过内容的旧描述不受影响。

## ⑦ As-built(QA 第 1 轮打回后修,2026-12-24)

QA 记录 `2026-12-22T15-47-59-YPJ-648` 唯一失败项 = `e2e/template-command.spec.ts`;取证后是两个独立问题:

1. **e2e 前置不成立(测试侧)**:用例先给条目写 `description:"旧正文"` 再 `click()` 后输入 `/alias`,光标落在正文中间 → `triggerOk` 要求光标前为空或空白结尾(0391 §3.1),`/` 只是普通字符,面板不开。修法:输入触发串前先 `Enter` 开一个空段落(保留「插入不清旧正文」的断言)。
2. **产品侧真缺陷(spec 0391 §3.4「面板可用点按选中」在浏览器里不成立)**:mousedown 抢焦点 → 编辑器 `blur` → 0391 的失焦关面板逻辑关掉面板 → 条目在 mouseup 前被移除 → **click 永不触发**(键盘 Enter/Tab 正常,单测直调 `onClick` 因此测不到)。修法:`SlashMenu` 条目 `onMouseDown` 阻止默认,焦点留在编辑器;补组件用例断言 mousedown 默认被拦。
   - 该缺陷属 0391 引擎/面板域(645 已 Done),因挡本票 e2e 主路径(鼠标点按)同票修复,在此显式标注。
