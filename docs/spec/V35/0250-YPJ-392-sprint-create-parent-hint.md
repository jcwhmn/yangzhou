# spec 0250 — YPJ-392 新建 sprint 弹窗:类型已配但无父组时引导先建父组

> 票:YPJ-392。发现:YPJ-325 验收时,T104S2X 项目后配 epic 组类型、无任何 epic 组,新建 sprint 弹窗无 epic 选择器且提交必 400。

## 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 仅侧栏「新建 Sprint」弹窗(`web/app/p/[key]/layout.tsx`);无 API 变化 |
| 数据面 | 零;守卫在后端(`ItemGroupService` 创建不变量),前端只是不再放行注定失败的请求 |
| 视图 | 弹窗:多级模式无父组候选时,创建按钮置灰 + 引导文案;其余视图零变化 |
| 可观测面 | 无 |
| 反向操作 | 无状态变更;用户先建 epic 后,弹窗自动恢复可选可建 |

## ① 需求

- 多级模式(`tree` 非 null 且项目存在上层类型)下,若 `parentCandidates.length === 0`(类型已配、尚无任何父组),弹窗:
  - 不显示 epic 选择器(现状);
  - **创建按钮置灰**,`disabled` 加 `parentCandidates.length === 0` 条件;
  - 选择器位置显示引导文案:「先到 Flow 页创建一个 Epic(父层组),再新建 Sprint」。
- 平面模式(tree null,无组概念)不受影响。
- 非目标:不在弹窗内联创建 epic(入口已在 Flow 页,spec 0105 S3);不改后端守卫。

### 操作流程(状态×动作真值表)

| 项目状态 × 弹窗动作 | 行为 |
|---|---|
| 无组概念(平面模式) | 无 epic 选择器,创建按钮可用(现状) |
| 多级模式,有 epic 组 | 显 epic 选择器,默认当前 epic,创建可用(现状) |
| 多级模式,零 epic 组 | 无选择器,显示引导文案,创建按钮置灰 |
| 用户建 epic 后重开弹窗 | 回第二行(候选即现,无需刷新页面级数据——弹窗数据源随 loadSprints/tree 刷新) |

## ② 详细设计

仅改 `web/app/p/[key]/layout.tsx` 弹窗段:

- 引导条件:`tree && tree.parentCandidates.length === 0 && tree.parentTypeName !== null`(parentTypeName null = 平面模式,已由 tree null 覆盖)。
- 在现有 `{(tree?.parentCandidates.length ?? 0) > 0 && (选择器)}` 后追加一个分支:`tree && tree.parentCandidates.length === 0 && <Typography color="text.secondary" variant="body2">先到 Flow 页创建一个 {tree.parentTypeName}(父层组),再新建 Sprint</Typography>`。
- 创建按钮 `disabled={!name.trim() || (tree !== null && tree.parentCandidates.length === 0)}`。

否决备选:内联建 epic(扩范围);只靠后端 400 文案(现状,体验差)。

### 用例矩阵

`layout.tsx` 归 e2e 不硬造单测;纯展示条件,新增 e2e 造数成本 = 造一个多级项目后配类型的过渡态(已有 spec 0113 悬空用例造数先例),收益低——**不新增自动化用例**,手工用例覆盖(见下)。如实记 As-built。

## ③ 手工测试用例

落档 `docs/testing/manual-cases/2026-12-07-YPJ-392.md`:

1. T104S2X(或同构项目):侧栏「新建 Sprint」→ 弹窗显示引导文案,创建按钮置灰,填名也置灰。
2. 到 Flow 页创建一个 epic → 重开弹窗:epic 选择器出现(默认该 epic),创建可用,提交成功。
3. 平面模式项目(无组类型):弹窗无引导文案,创建可用(回归)。
