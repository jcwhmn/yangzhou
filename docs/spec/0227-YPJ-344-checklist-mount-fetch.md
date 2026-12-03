# spec 0227 — YPJ-344 详情页检查清单首屏不加载:挂载即拉(A76)

## ① 需求

来源:YPJ-338 写 `useItemChecklist` 单测时发现(台账 A76),票 YPJ-344(0.5h)。

- **现状**:`useItemChecklist` 内部有 `reloadChecklist` 但不暴露,也无挂载 effect;清单数据只经增/勾/删动作后的重拉进入状态。打开详情页「依赖与清单」页签(tab 4)时已有条目不可见,须先做一次动作才有数据。
- **目标**:
  - hook 挂载即拉一次清单(itemId 非空)
  - hook 暴露 `reloadChecklist`(票面目标)
- **非目标**:不改清单 API/数据;不改页签结构;不做「首次切页签才拉」的惰性拉取(见 ② 否决)。

## ② 详细设计

改一处:`web/app/p/[key]/i/[itemId]/hooks/useItemChecklist.ts`(page.tsx 零改动)。

- 新增 `useEffect`:挂载/`itemId` 变化时 `if (itemId) void reloadChecklist();`——空 itemId 保持「不拉」现状语义(页面保证非空,防御;现有用例「itemId 为空:挂载不拉清单」原样保留)。
- 返回对象加 `reloadChecklist`。
- **否决备选**:page 层首次切 tab 4 时调 `reloadChecklist`——需新增「已拉过」state,page 多一处状态,收益仅省一次未开页签时的幂等 GET,不值。
- **StrictMode 说明**:React 18 dev 下 effect 双跑 → dev 首载 GET 两次;幂等读,可接受,生产单次。

### 操作真值表(挂载拉取)

| 场景 | itemId | 行为 |
|---|---|---|
| 详情页挂载 | 非空 | GET checklist 一次,条目即就位 |
| 详情页挂载 | 空 | 不请求(防御) |
| 切到 tab 4 | 非空 | 直接显示条目与 x/y 完成度(数据已就位) |
| 增/勾/删动作 | 非空 | 照旧动作后重拉(不变) |

### 测试(现有 7 例 → 8 例)

- 新增 1 例「挂载即拉」:`setup("I1")` 后 waitFor checklist 落状态,GET 恰 1 次。
- 保留不动:「itemId 为空:挂载不拉清单」(语义不变)。
- 3 处动作后 `getCalls` 计数 +1(挂载拉取进入计数):「addCheckEntry 失败」1→2;「toggleCheckEntry」1→2、2→3;「removeCheckEntry」1→2。
- 更新头部过时注释(「不暴露 reloadChecklist,也不在挂载时自拉」为旧实况)。

页面示意图略(本票无 UI 变化,条目展示区不变,仅数据就位时机提前)。

## ③ 手工测试用例(供用户 build/debug;落档 manual-test-cases.md)

- [ ] M-344-1 打开含清单条目的 item 详情,切「依赖与清单」页签,条目与 x/y 完成度直接显示(无需先做动作)
- [ ] M-344-2 新增/勾选/删除条目照旧工作
- [ ] M-344-3 `web/` 下 `npm test` 绿,含新增「挂载即拉」例
