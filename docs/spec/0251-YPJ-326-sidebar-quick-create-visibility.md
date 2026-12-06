# spec 0251 — YPJ-326 sidebar milestone/release 段:+ 号直达创建 + 显隐直达入口

> 票:YPJ-326。来源:2026-12-01 日记两条并票(侧栏先点进页再创建太绕;显隐开关在项目设置里,侧栏无入口)。PRD 未否决过行内 +(US-M6 是收敛取向);显隐能力已在项目设置(PRD AC-8,数据不删),缺 sidebar 入口。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 侧栏 milestone/release 两个段头(各加两个小按钮);设置弹窗(透传高亮目标) |
| 数据面 | 零;创建/显隐走的都是既有 API 与既有页面/弹窗 |
| 视图 | 段头行右侧 + 新建钮、⚙ 显隐钮(⚙ 仅 canManage);目标页创建态自动聚焦/打开 |
| 可观测面 | 无 |
| 反向操作 | 无 |

## ① 需求

### 票 1:+ 号直达创建

- milestone/release 段头右侧加 `+` IconButton,点击跳转 `/p/{key}/milestones?create=1` / `/p/{key}/releases?create=1`;
- MilestonePage 读到 `create=1` 时,页首创建表单(常驻)的名称输入框**自动聚焦**;
- ReleasePage 读到 `create=1` 时,**自动打开**创建弹窗(复用 `openCreate()`);
- 段头本体保留点击进页(现状)。

### 票 2:显隐直达入口

- milestone/release 段头右侧加设置 IconButton(`⚙`/Settings 图标),**仅 `canManage` 时显示**;
- 点击打开既有 ProjectSettingsDialog(basic 节,即显隐开关所在节),并**高亮定位**到对应开关(Release 段钮 → releaseEnabled 开关;Milestone 段钮 → milestoneEnabled 开关);
- 高亮 = 一次性 outline,打开时滚到可视区,不阻塞交互;关弹窗后重开不高亮。

### 状态×动作真值表

| 入口 × 状态 | 行为 |
|---|---|
| 段头文字 | 进 milestone/release 页(现状) |
| 段头 `+` | 跳页 + URL 带 `create=1` → 目标页创建态就绪 |
| 段头 `⚙`(非 canManage) | 不渲染 |
| 段头 `⚙`(canManage) | 打开设置弹窗 basic 节,对应开关 outline 高亮并滚入视区 |
| 段被 flags 关闭(releaseEnabled/milestoneEnabled=false) | 整段不渲染,入口随之消失(现状逻辑) |

### 非目标

- 不在侧栏内联创建表单(创建收进页面,US-M6 收敛取向);
- 不新增 API、不改设置弹窗结构(只透传高亮目标);
- sprint 段不加 ⚙(sprint 无显隐开关)。

### 侧栏段头示意(ASCII,以 Release 段为例;Milestone 段同构)

```
┌──────────────────────────────┐
│ Releases            [+] [⚙] │   ← 段头行:文字可点进页;+ 直达创建;⚙ 显隐(仅 canManage)
│ ○ v1.2 · 2026-12-20          │   ← planned 行(现状不变,最多 3 条)
│ ○ v1.3 · 2027-01-15          │
├──────────────────────────────┤
```

⚙ 点击后:

```
┌─ 项目设置 ───────────────────────────────┐
│ 基本工作流成员… │  [Release 段 ⬛]        │  ← releaseEnabled 开关 outline 高亮
│                 │  [Milestone 段]        │     并滚入视区(一次性)
│                 │  ── 工时估算 ──        │
└─────────────────────────────────────────┘
```

## ② 详细设计

仅前端四文件:

1. `web/app/p/[key]/layout.tsx`:milestone/release 两段头由 `ListSubheader component={Link}` 改为普通 `ListSubheader`(flex 容器),内部:文字 span 包 `Link`(保留进页)+ 右侧 `+`(`Link` 包 IconButton,`data-testid="milestone-nav-create"` / `"release-nav-create"`)+ `⚙`(仅 canManage,`data-testid="milestone-nav-visibility"` / `"release-nav-visibility"`,onClick 设 `settingsTarget` 并开设置弹窗)。新增 state `settingsTarget: "release" | "milestone" | null`,透传给 ProjectSettingsDialog。
2. `web/components/ProjectSettingsDialog.tsx`:新可选 prop `flagTarget?: "release" | "milestone" | null`,透传给 ProjectSettingsPanel。
3. `web/components/ProjectSettingsPanel.tsx`:新可选 prop `flagTarget`;对应 FormControlLabel 加临时 outline 样式 + `scrollIntoView`(useEffect,依赖 flagTarget;非 null 才生效)。
4. `web/components/MilestonePage.tsx` / `ReleasePage.tsx`:挂载时读 `window.location.search`(客户端组件,避免 useSearchParams 的 Suspense 约束)得 `create=1` → MilestonePage focus 名称输入框(inputRef);ReleasePage 调 `openCreate()`。

## ③ 测试与验收

- 组件单测:ReleasePage/MilestonePage 各一条 `create=1` 行为用例(mock api);ProjectSettingsPanel 高亮用例一条。
- layout.tsx 归 e2e(本仓惯例,不硬造单测);e2e 手测路径见票面验收清单(两段创建/显隐全路径),用户复验,环境按红线只打 8082。
- `npm test` + `npx tsc --noEmit` + `format:check` 绿。

### ③ 手工测试用例(用户 build/debug 阶段执行,test 环境 8082)

1. Release `+`:侧栏 Release 段点 `+` → 落在 Releases 页且创建弹窗已开;填名称创建成功,侧栏新行即现。
2. Milestone `+`:侧栏 Milestone 段点 `+` → 落在 Milestones 页且名称输入框已聚焦;创建成功。
3. Release `⚙`(管理员):打开设置弹窗基本节,Release 段开关高亮;切换关闭 → 侧栏 Release 段消失。
4. Milestone `⚙`:同上,定位到 Milestone 段开关。
5. 非 canManage 账号:两个 ⚙ 不渲染;`+` 仍可用。
6. 段被关闭后重开 flag:段头连 `+`/`⚙` 一并恢复。

## As-built

- 例数 6(spec 预估 6,±0):
  - ReleasePage 2(create=1 开弹窗 / 无参不开);
  - MilestonePage 2(create=1 名称框聚焦 / 无参不聚焦,断言 `document.activeElement`,仓内无 jest-dom);
  - ProjectSettingsPanel 2(flagTarget=release 加载完成后 scrollIntoView 一次 / null 不滚)。
- 实现修正(测试反提):定位 effect 原只依赖 flagTarget,开关区域 `loaded` 后才渲染,挂载时 ref 为空永不滚 → 依赖补 `loaded`。
- 测试踩坑记录:waitFor 回调内反复 setup 渲染曾放大成死循环烧 CPU(worker 挂死),已改为 setup 后断言;`vi.spyOn` 对 jsdom 未定义的 `scrollIntoView` 报错,改直接赋值 `Element.prototype.scrollIntoView` 并事后 delete。
- 高亮样式( sx outline)按仓规不单测(MUI 渲染结果红线),行为层只测 scrollIntoView;e2e/手工验视觉。

## 修订 1(2026-12-07,用户验收后拍板)

**架设变化**:用户验收后指出「段关闭后 ⚙ 随段消失,重开无入口」;随后拍板改为——

- **撤销**:milestone/release 段头两个 ⚙ 直达钮及 flagTarget 全链(layout → Dialog → Panel 的透传/高亮/scrollIntoView,含 2 条单测);
- **迁移**:原顶栏右上设置齿轮(ProjectToolbar `onOpenSettings`,YPJ-308/314 的 canManage 门控)撤出顶栏,**移至侧栏项目名右侧,常驻必在**(项目名未加载也渲染;不再按权限隐藏,保存权限由服务端把守);
- 保留:+ 号直达创建(票 1 全部)。
- 验证:全量 `npm test` 805 绿(807−2 撤销的 flagTarget 用例),tsc 0 错。
- 恢复路径随之闭合:段被关后,侧栏设置钮常在,进设置 basic 节重开即可。
