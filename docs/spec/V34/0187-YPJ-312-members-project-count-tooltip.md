# spec 0187 — YPJ-312 `/members`「项目数」格 Tooltip 列项目名(纯前端;0186 复盘 A1)

> 来源:YPJ-307 手测复盘(2026-11-29 用户拍板 **A1**;A2 Popover 未采纳)。依赖 306 的 `Member.projectIds` 与 `GET /api/projects`(admin 回全量)。

## §0 切片定位

| 票 | 父 | 范围 | 估 | 验证 |
|---|---|---|---|---|
| **YPJ-312** | —(复盘派生) | `/members`「项目数」单元格加 MUI `Tooltip`:hover 列出该成员项目「name (KEY)」逐行;0 项目显示「(无项目)」 | 0.5h | tsc+format;e2e N3 / N5 各加一断言;手测 M-312-1 / 2 |

## ① 需求

- **治理场景动因**:禁用前找「这人在哪」、删号前跨项目改派(307 手测实锤)。
- hover「项目数」格 → tooltip,每行一个项目:`{name} ({key})`,顺序 = `/api/projects` 返回序。
- `projectIds.length === 0` → 格内仍显示 `0`,tooltip「(无项目)」。
- 虚拟成员 `projectIds` 可非空 → 同样列(无特判)。
- **非目标**:Popover / 点击 / 跳转链接(A2);列宽不变;后端零改动;api.http 零改动。

## 勘察实锤(动工前,2026-11-29)

1. `app/members/page.tsx`:`Member.projectIds: string[]`(L46)= `projectId`;项目数格 L503 `<TableCell align="right">{m.projectIds.length}</TableCell>`;`load()` L92 `Promise.all` 三请求。页面**未拉项目列表**。
2. `CreateAccountDialog.tsx` L19 `ProjectOption = { projectId; key; name }`,L44 `api<ProjectOption[]>("/api/projects")`——同端点,page 复用同形状。e2e `apiCreateProject(key)` 建的项目 `name = "E2E {key}"`(N3 `optA` 即 `"E2E ${keyA} (${keyA})"`,与本票 tooltip 行格式**完全一致**)。
3. `lib/texts.ts` L196 已有 `acctNoProjects: "(无项目)"`(306 建号对话框用)——同一字面,复用,不新增 key。
4. e2e `auth.spec.ts` N3 L229 已断言 `cell.nth(3)` = "1";N5 L369 已断言停用候选 chip → 两处各追加 tooltip 断言即可。

## ② 设计(只动 `web/app/members/page.tsx`)

- `load()` 的 `Promise.all` 加第四项 `api<{ projectId: string; key: string; name: string }[]>("/api/projects")` → `useState<ProjectOption[]>` 同形状内联类型。
- 项目数格:

```tsx
<TableCell align="right">
  <Tooltip
    title={m.projectIds.length === 0 ? t.members.acctNoProjects
      : m.projectIds.map(id => nameOf(id)).join("\n")}
    slotProps={{ popper: { sx: { whiteSpace: "pre-line" } } }}
  >
    <span tabIndex={0}>{m.projectIds.length}</span>
  </Tooltip>
</TableCell>
```

  `nameOf(id)` = `projects.find(p => p.projectId === id)` → 命中 `${name} (${key})`;**未命中**(项目已删但 projectIds 残留,或 /api/projects 可见性裁剪)→ 退回 `id` 原文,不丢行。
- 否决备选:Tooltip 内 `<Stack>` 逐行 `Typography`(多 10 行,pre-line 一行搞定);Popover(A2 未采纳)。
- `tabIndex={0}`:键盘也能触发 tooltip(a11y;MUI Tooltip 默认监听 focus)。

### 状态 × 动作 → 行为

| 行状态 | hover / 聚焦「项目数」格 | 格内文本 |
|---|---|---|
| 0 项目 | tooltip「(无项目)」 | `0` |
| 1 项目 A | tooltip `A name (KEY_A)` | `1` |
| ≥2 项目 | tooltip 多行,每行一个 | `n` |
| projectId 不在 /api/projects | 对应行显示 id 原文 | `n` |
| /api/projects 失败 | `load()` 整体失败 → 页级既有红字(与 members 失败同路) | — |

### 页面示意(贴合实况)

```
┌ 成员管理 ───────────────────────────────────────────────┐
│ 成员            admin  状态   项目数   GitHub  …         │
│ 张三 [登录账号]    —     启用      1 [hover]             │
│                                     ┌────────────────┐  │
│                                     │ YPJ (YPJ)      │  │
│                                     └────────────────┘  │
│ dev2 [登录账号]    ✓     启用      2 [hover]             │
│                                     ┌────────────────┐  │
│                                     │ YPJ (YPJ)      │  │
│                                     │ 测试项目 (TST)  │  │
│                                     └────────────────┘  │
│ ac… [登录账号]「无任何项目,考虑禁用」  启用   0 [hover]   │
│                                     ┌────────────────┐  │
│                                     │ (无项目)       │  │
│                                     └────────────────┘  │
└──────────────────────────────────────────────────────────┘
```

## ③ 手工测试用例(dev 3001 + 8081;admin)

- **M-312-1** admin hover 任意 ≥1 项目成员的「项目数」→ 浮层逐行列出 `name (KEY)`,与实际所挂项目一致。
- **M-312-2** hover 停用候选行(0 项目)「项目数」→ 浮层「(无项目)」;格内仍为 `0`。
- **M-312-3**(回归)移开鼠标浮层消失;行内其余操作(菜单/chip)不受影响。

## 自动化(e2e,只打 8082;`web/e2e/auth.spec.ts`)

- N3:`cell.nth(3)` hover → `page.getByRole("tooltip")` toHaveText(`optA`)。
- N5:出池后 `cell.nth(3)` hover → tooltip toHaveText("(无项目)")。

## 验收

- [x] tsc --noEmit + format 绿;e2e N3/N5 绿(8082 + 3002)——agent 实跑 + 用户 2026-11-29「全部测试都过了」
- [x] 手测 M-312-1 / 2 / 3 —— 用户整批自述(未逐条点名;1/2 由 e2e N3/N5 覆盖,归因见 `docs/testing/manual-test-cases.md` §YPJ-312)

## 开放决策

无(票面已钉死 A1;文案复用 306 的「(无项目)」)。

## 非目标

Popover / 跳转;后端;列宽调整;「停用候选」chip 文案。

## As-built(2026-11-29)

- 改动:`page.tsx`(`Tooltip` import / `projects` state / `load()` 第四请求 / 项目数格)+ `auth.spec.ts` N3/N5 各一断言。`texts.ts` **零改动**(复用 `acctNoProjects`)。
- **偏离设计一处**:Tooltip 包裹对象从 `<span>` 改为**整个 `TableCell`**(`sx cursor:default`,内层 `span tabIndex=0` 保留)——N3 首跑实锤:格 `align="right"`,hover 格中心落不到右缘小 span 上,`getByRole("tooltip")` 10s 不出现;整格可 hover 也更符合手测直觉。
- 未命中分支(`projects.find` 无 → `id` 原文)未单独验证:e2e 环境无「项目已删但 projectIds 残留」数据。
- 验证:tsc 0 错 + format 绿;e2e N3 / N5 绿(本机 8082+3002)。
