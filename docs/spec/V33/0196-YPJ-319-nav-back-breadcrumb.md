# 0196 — YPJ-319 导航:工作区页顶栏「← 上次项目」+ 项目内面包屑

> 纯前端票。零后端、零契约、零 schema。分支 `feat/YPJ-319-nav-back-breadcrumb`。来源:YPJ-317 手测时用户实问「从看板点顶栏『成员』进了成员页,怎么回看板?页面没有 link」。

## ① 需求

**现状实锤(动工前勘察)**

- `/members` `/capabilities` `/attributes` `/standup` `/recycle-bin` 是**工作区级**页面(顶栏 `AppNav.tsx`),不在项目之下;顶栏只有「主页」link,回项目 = 主页 → 项目列表 → 点进,或浏览器后退。
- 后端 `lastProjectKey` 存在,但前端只在登录落地用(`app/login/page.tsx`);`me-store` 里的 `lastProjectKey` **是登录时的快照**——`PUT /members/me/last-project` 由 `app/p/[key]/hooks/useBoardData.ts` 在进项目时发,store 不刷新 → **不能直接拿 me-store 当「上次项目」**(会滞后一个项目)。
- 项目内页面无面包屑;`/p/[key]/time` 页自带一条「← 看板」硬编码返回 link(`t.time.back`)——既有先例说明「回得去」是真需求。
- 项目布局 `app/p/[key]/layout.tsx` L661:非 item 详情页渲染 `ProjectToolbar`(左 quick-add 槽 + 右 工时/收藏/设置);**item 详情页不渲染顶栏**(YPJ-276 用户拍板,右栏顶到页首)。

**目标**

- **A 工作区页回上次项目**:顶栏 appName 右侧显示「‹ YPJ」link,点击回 `/p/YPJ/board`。
- **B 项目内面包屑**:`主页 › {项目名} › {当前页名}`;item 详情页 `主页 › YPJ › YPJ-123`。

**范围**:`web/components/AppNav.tsx` · 新建 `web/components/ProjectBreadcrumbs.tsx` · `web/components/ProjectToolbar.tsx`(加 1 个槽) · `web/app/p/[key]/layout.tsx`(2 处挂载) · `web/lib/texts.ts`(≤4 键) · `web/e2e/` 1 条。**非目标**:改 `lastProject` 后端语义/更新时机;收藏/收藏夹;面包屑做成可配置;项目名以外的中间层(sprint 名)。

## ② 详细设计(代码级)

### A. 顶栏「‹ 上次项目」`AppNav.tsx`

```text
AppNav(根 layout 持久挂载,全路由可见)
  state lastVisited: string | null
  useEffect([pathname])
    match /^\/p\/([^/]+)/ → setLastVisited(KEY)          // 每次进项目页即记,根挂载不丢
  backKey = lastVisited ?? me?.lastProjectKey             // 硬刷新在工作区页时回落 whoami 快照
  show = backKey && !pathname.startsWith("/p/") && pathname !== "/" && pathname !== "/login"
  render: appName 之后 <Link href={`/p/${backKey}/board`}>‹ {backKey}</Link>
```

- 只记 **key**(不取项目名,省一次请求;与「⭐ 收藏」/「编号跳转」同用 key 的既有口径一致)。
- 目标页取 `/board`(看板是项目主页,与登录落地同口径);无权限/已删 → 既有 403/404 页处理,不白屏。
- e2e 可达性:`aria-label="返回项目 YPJ"`,文案 `‹ YPJ`。

### B. 面包屑 `ProjectBreadcrumbs.tsx` + 两处挂载

```text
ProjectBreadcrumbs({ projectKey, projectName, current })
  MUI <Breadcrumbs maxItems={3}>  主页(/) › projectName(/p/KEY/board,可点) › current(当前页,不可点)

layout.tsx
  非 item 页:<ProjectToolbar crumb={<ProjectBreadcrumbs current={pageName(pathname)}/>}>   ← toolbar 左槽 quick-add 之前
  item 页(无 toolbar):<Box px={3} pt={1}><ProjectBreadcrumbs current={paramId.toUpperCase()}/></Box>   ← 一行细条,不改 276 决策的右栏结构
```

- `pageName(pathname)`:取 `/p/KEY/<seg>` 段映射 → `t.projectNav.*`(`overview/flow/board/gantt/table/backlog/milestones/releases/sprints`),`time` → `t.toolbar.time`,`i` → 编号;未知段 → 不渲染当前页节点。
- `projectName` 复用 layout 已有 `projName` state(L113)。

### 状态×动作→行为 真值表

| 当前路径 | 顶栏「‹ 上次项目」 | 面包屑 |
|---|---|---|
| `/p/YPJ/board`(本会话首次) | 不显示(在项目内) | `主页 › 扬州 › 看板` |
| `/members`,本会话进过 YPJ | **显示「‹ YPJ」**→ 点回 `/p/YPJ/board` | 无(工作区页无面包屑) |
| `/members`,硬刷新(me.lastProjectKey=YPJ) | 显示(回落 whoami 快照) | 无 |
| `/members`,新账号无 lastProjectKey | **不显示** | 无 |
| `/members`,本会话进过 CHE、之后 YPJ | 显示「‹ YPJ」(最近一次) | 无 |
| `/` 主页、`/login` | 不显示 | 无 |
| `/p/YPJ/i/YPJ-123` | 不显示 | `主页 › 扬州 › YPJ-123`(细条,无 toolbar) |
| `/p/YPJ/time` | 不显示 | `主页 › 扬州 › 工时`(既有「← 看板」保留,不冲突) |
| `/p/YPJ/sprint/{id}` | 不显示 | `主页 › 扬州 › Sprint` |

**决策 D1(请复核)**:item 详情页按 YPJ-276 不渲染 toolbar,面包屑以独立细条(px 3 / pt 1 / 无底边)挂在页首——若你认为细条也违背 276「右栏顶到页首」,可改为只在 item 详情页**不显示**面包屑(删一处挂载即可)。

### 页面示意图(ASCII)

```
工作区页(/members)                                  项目页(/p/YPJ/table)
┌──────────────────────────────────────────┐      ┌────────┬──────────────────────────────────────┐
│ 扬州   ‹ YPJ   主页 我的能力 成员  ⭐  [YPJ-] 🔔 👤 │      │ sidebar │ 主页 › 扬州 › 表格        [+快加] 工时 ☆ ⚙ │
├──────────────────────────────────────────┤      │         ├──────────────────────────────────────┤
│ 成员管理 …                                 │      │ 扬州     │                                      │
```

### e2e `web/e2e/nav.spec.ts`(新文件,1 条)

进 `/p/YPJ/board` → 点顶栏「成员」→ 断言 `getByRole("link",{name:"返回项目 YPJ"})` 可见 → 点击 → URL 回 `/p/YPJ/board` 且面包屑 `主页 › 扬州 › 看板` 可见。只打 8082/3002。

### 否决的备选

1. **A 用 me-store 的 lastProjectKey**——store 不随 PUT 刷新,会滞后一个项目(实锤 useBoardData L23 只 PUT 不 refreshMe)。否决;若改 store 则动 me-store 语义,超范围。
2. **A 取项目名**(多一次 GET /projects)——顶栏已有收藏/跳转都用 key,key 即身份;省请求。否决。
3. **面包屑放独立一行(所有项目页)**——多占一行,与 YPJ-187 统一顶栏「一整条」冲突。否决,并入 toolbar 左槽。

## ③ 手工测试用例(dev 3001;落档 manual-test-cases.md)

- M-319-1 回项目:进 YPJ 看板 → 顶栏「成员」→ 顶栏出现「‹ YPJ」→ 点击回看板
- M-319-2 回落:在 /members **硬刷新** → link 仍在(whoami 快照);用无项目新账号登录 → /members 无 link,不报错
- M-319-3 面包屑:看板/表格/甘特/工时/Sprint 页顶栏左侧 `主页 › 项目名 › 页名`;点「主页」回首页、点项目名回看板;/members 等工作区页无面包屑
- M-319-4 item 详情:`主页 › 项目名 › YPJ-N` 细条;右栏结构(276)不变;time 页既有「← 看板」仍在
- M-319-5 快加槽不挤:看板页 quick-add 表单与面包屑同行不换行、不遮挡

## 验证清单

- `npm run format` + `tsc`;`npx playwright test nav.spec.ts member.spec.ts`(只打 8082/3002,baseURL 核 3002)
- 手测 M-319-1..5(用户 build/debug 阶段)

## As-built(2026-12-01,编码轮)

- 实装与设计一致。文件:`ProjectBreadcrumbs.tsx`(新,含 `pageNameOf`)/ `ProjectToolbar.tsx` 加 `crumb` 槽 / `layout.tsx` 两处挂载 / `AppNav.tsx` `lastVisited ?? me.lastProjectKey` / `texts.ts` 1 键 `nav.backProject(key)` / `e2e/nav.spec.ts` 1 条。
- 实现层差异:① 「‹ KEY」link 不加 aria-label(文案即可达,避免 a11y 名与可见文不一致);② item 页面包屑编号直接取 URL 段 `toUpperCase()`(详情页本就按编号解析,YPJ-189 换 code 展示后此 处自然对齐)。
- 决策 D1 未收到异议,按默认(item 页细条)实装。
- 验证:`npm run format` + `tsc` 绿;`npx playwright test nav.spec.ts`(实跑 = auth 12 + nav 1)**13/13 绿**,只打 8082/3002。

