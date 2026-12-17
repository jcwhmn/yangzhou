# spec 0252 — YPJ-393 sidebar 顶级组树:段头顶级组 + 行内 + 逐层下钻创建

> 票:YPJ-393(8h,V35)。来源:2026-12-07 用户对话。背景:YPJ-326 复盘发现 Epic(L2 组)无任何 UI 创建入口(createSprint 固定建 level-1 类型,e2e 全靠 API 直建);用户拍板把侧栏 sprint 段重构为「顶级组树」。

## 现状与术语

- 组类型 level 自底向上:1=叶层(如 Sprint/月,timed),2=父层(如 Epic/季),3=顶级(如 年);封顶 3。
- 后端创建不变量已就绪(ItemGroupService,spec 0114 泛化):level=L 的组,有上层类型必挂父、父类型须恰为 L+1、父组无父;顶层不可带父。
- 前端现状:段头 = `l1.name`(叶类型名),`+` 建叶组(弹窗选「所属 Epic」);父层行左侧 +/− 收起展开。

## ① 需求(目标形态)

### 段头

- 段头文字显示**顶级组类型名**(最高 level 的类型名:三层项目=「年」型名,两级=「Epic」型名,平面=叶类型名);
- 段头右侧 `+`:新建**顶级组**(typeKey=顶层类型,无父)。

### 组行(树)

| 行类型 | 左侧 | 右侧 |
|---|---|---|
| 顶级/中层父组(non-final) | +/− 收起展开(现状保留) | `+`:新建**下一层**子组,父固定为本组 |
| 父组(final:completed/cancelled) | +/− 收起展开 | 不渲染 `+`(终态组不再收纳新子组) |
| 叶层组(level-1) | 无 | 无 `+`(叶组收 item,走组详情页,现状) |

### 创建弹窗(复用现有 Dialog,按点击语境收窄)

- 由段头 `+` 触发:名称 + 可选起止日期;无父选择器(顶层);
- 由父组行 `+` 触发:名称 + 可选起止日期;无父选择器(父=被点组,typeKey 自动取下一层);
- **「所属 Epic」选择器删除**(spec 0112 的「默认当前 epic」随之作废——创建路径已按语境定死父);
- spec 0250 引导文案(零父组禁建)删除:顶级组现在可直接建,问题消失;
- 平面模式(无上层类型):段头=叶类型名,`+` 建叶组无父——与现状一致。

### 状态×动作真值表

| 语境 × 动作 | 行为 |
|---|---|
| 段头 `+`(有组概念) | 弹窗建顶级组(顶层类型,无父) |
| 段头 `+`(平面模式) | 弹窗建叶组(现状语义) |
| 父组行(non-final)`+` | 弹窗建子组(typeKey=该组 level−1 类型,父=该组) |
| 父组行(final)`+` | 不渲染 |
| 叶组行 | 无 `+`;点行进组详情(现状) |
| 三层「年季月」演示 | 段头「年 +」建年;「年2026 +」建季;「2026-1季 +」建月;月收纳 item |

### 非目标

- 不改后端(不变量已就绪);不动叶组 item 收纳路径;不动组详情页;
- 不做拖拽/移动挂父(改挂父已有 PATCH,本次不接入 UI);
- 日期字段保留但非必填(时间盒语义不变,月/季/年想填就填)。

## ② 详细设计(代码级)

仅前端三文件 + 文案:

1. `web/lib/sprints.ts`:
   - `createSprint(key, body)` 泛化:body 增 `typeKey?: string`(缺省=level1TypeKey,向后兼容平面模式与既有调用);
   - `listGroupTree` 增返回 `topTypeName`(最高 level 类型名)与 `topTypeKey`;节点增 `level`(由 typeKey 查表);`GroupNode` 增 `childTypeKey`(level−1 类型,level=1 为 null)。
2. `web/app/p/[key]/layout.tsx` sprint 段:
   - 段头文字 `l1.name` → `tree?.topTypeName ?? l1.name`;`+` onClick 设 `createTarget: { typeKey, parentGroupId: null }` 开弹窗;
   - `nodeRows` 父组行右侧加 `+`(non-final 时;`data-testid="group-row-create"`);onClick 设 `createTarget={ typeKey: childTypeKey, parentGroupId: 该组id }`;
   - 叶组行渲染不变(去掉原「新建{l1.name}」入口语义);
   - 弹窗:删 Epic 选择器与 spec 0250 引导文案;标题按语境(「新建{类型名}」);提交调泛化后 createSprint。
3. `web/lib/texts.ts`:删/改 0250 引导与「所属{父类型名}」相关文案(确认无他处引用后删)。

### 侧栏示意(年季月三层,ASCII)

```
┌────────────────────────┐
│ 年                [+]  │  ← 段头=顶级类型名;+ 建年
│ − 2026            [+]  │  ← 年行:左收起(现状),右 + 建季
│    − 2026-1季     [+]  │  ← 季行:+ 建月
│       □ 2026年12月     │  ← 月=叶组,无 +,点行进详情收纳 item
│    ○ 2026-2季     [+]  │
│ + 2027            [+]  │
└────────────────────────┘
```

## ③ 测试与手工验收

- lib 单测(sprints.test.ts):泛化 createSprint 的 typeKey 透传(缺省回退 level1);listGroupTree 的 topTypeName/level/childTypeKey 派生(两层、三层 fixture 各一);
- layout.tsx 归 e2e 惯例;e2e 增补:段头 + 建顶级组、父行 + 建子组(group-tree-sidebar.spec.ts 扩展);
- 手工验收(用户,test 8082):
  1. 两级演示项目:段头显示 Epic,+ 建 E4;
  2. E1 行 + 建 sprint,挂 E1;树展开收起不回归;
  3. 年季月三层项目:段头年 + → 年;2026 行 + → 季;季行 + → 月;月详情页挂 item;
  4. 平面项目(无组类型):段头叶类型名 + 建组,不回归;
  5. completed 组行无 +;planned/active 行有。

## 开放决策(已按最小方案定,用户可否)

- 日期字段保留(非必填)——时间盒类型(sprint)仍可能需要;
- final 组行不渲染 +:终态不再收新子组;若需「重开再加」走组详情重开动作(现状);
- 弹窗内不再提供「换父」:改挂父走既有 PATCH 能力,后续如需 UI 另立票。

## As-built

- 例数:lib 单测 +5(listGroupTree 两级补 topType/level/childType、三层年季月下钻、createSprint 显式 typeKey 免查类型表);全量 807 绿,e2e 分母 158,ratio 13.21 PASS;tsc 0 错。
- **实现中发现的既有缺陷(顺带修正)**:平面/树模式原判定 `parentCandidates.length === 0`(看「有没有 level-2 组」),三级项目刚建年、尚未建季时会误判为平面模式 → 顶级组被当叶组渲染。改为按**类型**判(`topLevel < 2`),GroupTree 增 `topLevel`。
- 弃用:`syncCurrentParent` 从 layout 移除(看板 quick-create 仍用,未动);`parentPick`/`currentParentId`/「所属{X}」选择器/spec 0250 引导块删除。
- 行内 + 的 aria-label 取「在 {父组名} 下新建{子类型名}」——e2e 可用角色+名唯一锚定(测试可读性优先)。
- final 判定:status ∈ {completed, cancelled} 不渲染 +。
- e2e 改:`group-tree-sidebar.spec.ts` 两处「新建 Sprint + 所属Epic 校验」改为「父行 + 建子组」;其余用「新建 Sprint / 新建 Iteration」的 spec 均为平面项目(顶级名=level-1 类型名),不受影响。
- **未本地实跑 e2e**(红线只打 8082),等用户环境复验。
