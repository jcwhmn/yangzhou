# 0194 — YPJ-315 成员管理页重构:紧凑布局 + 行内操作 + 能力区横向滚动

> 纯前端票。零后端改动、零 schema、零契约变更。分支 `feat/YPJ-315-members-page-rework`。

## ① 需求

来源:用户日记 2026-11-29 六条 + 票面设计定稿(2026-11-29)。现状 `/members` 页(admin 专属)为单张宽表,列多时靠**页面级横向滚动**,行操作藏在 MoreVert 菜单里。目标:

- **页面紧凑**:内容限宽(不占满页宽)
- **admin 列行内化**:Checkbox 直接勾/收(控制语义分型:Checkbox=权限授予,Switch=状态切换,两类不混用)
- **状态列行内化**:Switch 启用/停用,切换仍走既有确认框
- **操作列图标化**:去 MoreVert 菜单,重置密码/删除改图标按钮直挂「动作」列(位置=左固定区末、能力滚动区前);虚拟成员删除图标从名称旁移入动作区
- **能力配置区独立横向滚动**:页面级无横向滚动;能力列在自身容器内滚,滚动条在能力区下方;左侧列粘性可见,左右行高对齐

**范围**:`web/app/members/page.tsx` + `web/lib/texts.ts`(预计零~极少量新增键)+ `web/e2e/auth.spec.ts`(N4/N5 重写)。**非目标**:Team 分组区、建号对话框、治理对话框本体不动(仅入口行内化);PAT 卡不动;能力编辑交互(checkbox+等级输入)不变,只搬家。

## ② 详细设计(代码级)

### 布局骨架 `web/app/members/page.tsx`

```
PageShell(全宽,YPJ-30 不动)
└─ Box maxWidth≈1200,靠左不居中          ← 紧凑限宽;PAT 卡/建号表单/成员表/分组全部在内
   ├─ 标题 + 页级 error(不动)
   ├─ GitHub PAT 卡(不动)
   ├─ 建虚拟成员表单(不动)
   ├─ Stack direction=row(成员表区,替换原单张 TableContainer)
   │  ├─ 左固定区 TableContainer(overflow 不滚,flexShrink 0)
   │  │  └─ Table:成员│admin☐│状态⇄│项目数│GitHub│动作 ── 六列,粘性可见
   │  └─ 能力区 TableContainer(overflowX:auto,flex 1,minWidth 0)
   │     └─ Table:两行表头(分类 colspan+叶子)× 能力格(checkbox+等级)——内容原样搬入
   └─ Team 分组区(不动)
```

- **行高对齐**:两表 body 行固定高 44px(`TableCell sx height`);能力区表头两行各 36px,左区 `rowSpan=2` 表头格 72px;单元格边框两侧一致(MUI 默认 borderBottom),累加后左右逐行对齐。表头文字一律 nowrap(现有叶子列已有)。
- **滚动条**:仅能力区容器有横向滚动条,位于其区块下方;左区永不滚。页面级(窗口)无横向滚动。
- **删除图标移位**:名称 Stack 里的虚拟成员删除 IconButton 移入动作列;成员格只剩 名称+虚拟/账号 chip+停用候选 chip。
- **菜单删除**:`Menu`/`MenuItem`/`MoreVertIcon`/`menuFor`/`menuAnchor`/`closeMenu` 全部移除;`openDlg` 改由图标直接调;`dlg`/三个对话框组件不动。
- **texts.ts**:复用既有键(`adminCol`/`statusCol`/`resetPassword`/`deleteAccount`/`enable`/`disable` 等);`actionsCol`「操作」表头保留。新增键预计 ≤2(图标 aria-label 若复用列名拼 `名称` 模式则零新增)。

### 控件语义(与后端实锤对齐)

后端实锤(`MemberService.kt`):workspace admin 授/收 = 幂等插/删行,**无停用门禁**(与项目角色 PUT /role 的 316 门 409 不同,不要混用);收时 `最后 admin 不可收` 409;状态切换 `最后 admin 不可禁用自己` 409(前端自伤行不给入口)。

### 状态×动作→行为 真值表

| 行 | admin Checkbox | 状态 Switch | 重置密码图标 | 删除图标 |
|---|---|---|---|---|
| **自己**(真账号,进本页必 admin) | 显示、可交互。勾上=幂等无写;取消勾=PUT 收自己:≥2 admin 放行→重拉(此后本页 Forbidden,me-store 不推送,与现行为一致);最后 admin→409 页级红字,勾回弹(重拉仍勾) | 显示、**disabled**(自伤规则) | 不显示 | 不显示 |
| **其他真账号·admin·active** | 显示、可交互。取消=PUT 收;最后 admin 409 页级红字 | 显示、可交互。开→关=确认框(禁用,danger,含踢会话文案)→PUT disabled;错误留框内、框不关 | 显示→ResetPasswordDialog | 显示→ConfirmDialog 删号(409 留框内) |
| **其他真账号·admin·disabled** | 显示、可交互(**workspace admin 无停用门禁**,授/收照常) | 显示、可交互。关→开=确认框(复职)→PUT active | 显示 | 显示 |
| **其他真账号·非 admin** | 显示、可交互。勾=PUT 授(双向幂等) | 同真账号行 | 显示 | 显示 |
| **虚拟行** | 「—」 | 静态「启用」chip(见决策 D1) | 不显示(虚拟无密码) | 显示→**直删无确认框**(现行为) |

**决策 D1(语义含糊,请复核)**:票面只定了真账号 Switch;虚拟行状态列取「与现有实现行为一致」读法——保留被动「启用」chip(虚拟成员不登录、无启停语义,禁用开关会误导);备选取「—」(信息丢失)。倾向前者。

**无障碍/e2e 定位契约**:admin checkbox、状态 Switch、重置/删除图标各带 aria-label,模式沿用现状 `${列名}:${displayName}`(如 `admin:小李`、`状态:小李`、`重置密码:小李`、`删号:小李`),供 e2e 行内定位与读屏。

### e2e `web/e2e/auth.spec.ts`

- N4/N5 重写:菜单点击(`getByRole("menuitem")`)→ 行内控件定位(上述 aria-label + 行 scope);断言目标不变(重置/禁用/复职/删号;授 admin→对方硬刷新 nav 出现「成员」;最后 admin 页级红字)。
- N1/N2 及其余用例不动。自动化只打 8082;`[auth]` 是 `[e2e]` dependencies 项目,文件过滤只作用于 e2e 项目(A67 坑位照记)。

### 否决的备选

1. **单表 + 左列 position:sticky 粘性列**——滚动条横跨全表(左区下方也有轨迹),不满足定稿「滚动条在能力区下方」;sticky 逐格背景遮罩繁琐。否决。
2. **能力区改列选择器/chip 模式**(YPJ-28 表格列那套)——超出票范围,定稿是横向滚动。否决。
3. **页面居中限宽**——与 YPJ-30 全宽靠左基调冲突,取靠左+限宽。否决居中。

## ③ 手工测试用例(dev 3001;落档 manual-test-cases.md)

- M-315-1 基线:页面内容不占满页宽;页面级无横向滚动;能力多时仅能力区出横向滚动条,滚动条在其区块下方;左右行高逐行对齐
- M-315-2 admin 行内:勾/取消其他真账号立即生效(重拉);收最后 admin→页级红字「最后 admin 不可收」,勾回弹;收自己(≥2 admin)成功后本页变 Forbidden,硬刷新 nav「成员」入口消失
- M-315-3 状态行内:Switch 禁用→确认框(danger)→生效(登录拒);复职→确认框→可登;自己一行 Switch 灰不可点;虚拟行显示「启用」chip 无 Switch
- M-315-4 动作列:其他真账号=🔑+🗑 两图标;自己一行=空白;虚拟行=仅🗑(直删);重置/删号对话框行为与旧菜单一致;虚拟删除图标不在名称旁
- M-315-5 能力区:能力多时左右分开滚,左区六列恒可见;能力 checkbox/等级输入功能与重构前一致;对照 prod(3000/8080)真实能力数据核显示完整性

## 验证清单

- `npx playwright test auth.spec.ts`(只打 8082;`[auth]`+`[e2e]` 实跑数 = auth 全量,非 14)
- `npm run format` + `tsc`(廉价项)
- e2e N1-N7 全量 + 手测 M-315-1..5(用户 build/debug 阶段;agent 本地绿 ≠ 验收)
- texts.ts 与 main 已合流(314/316 改动在本分支基线上),无合并残留

## As-built(2026-12-01,编码轮)

- 实装与设计一致;实现层落地差异:① 行高定 52(非 44,适配 GitHub 输入框/控高),表头 36×2/72 不变;② 左区 rowSpan=2 格加占位行(height 36、border 0)撑头部;③ MUI v7 的 Switch/Checkbox aria-label 必须走 `slotProps.input`(挂 root 不进 input,无可访问名);④ 受控 checkbox 的 e2e 用 `click()` 而非 `check()`(翻转要等 PUT+重拉)。
- 顺手修:`e2e/config.ts` dotenv loader 键名正则 `[A-Z_]` → `[A-Z0-9_]`(键含数字从未匹配过,.env 是死代码;见台账 A68);本地 `.env` 钉死 3002。page.tsx 死 import `AddIcon` 清除。
- 验证:auth 项目 12/12 → 全量 150/150 两轮绿(smoke 首轮红 = A68);format/tsc 绿;后端零改动未跑 gradle。
