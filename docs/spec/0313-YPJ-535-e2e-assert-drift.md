# Spec 0313 — YPJ-535 e2e 断言漂移修复(519/520/521 看板卡改版遗留)

> 纯测试票:UI = 已拍板的 519/520/521 定版,不回溯设计,只把断言同步到现渲染。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | Playwright e2e(`web/e2e/*.spec.ts`,只打 test 8082)+ CI e2e workflow |
| 数据面 | 无(仅测试代码,不碰生产路径) |
| 视图 | 无 UI 变化 → 用户可见行为零变化 |
| 可观测面 | 回归网恢复 177/177;YPJ-523 得以复验 |
| 反向操作 | 无 |

## 1. 需求

QA Runner 打回 YPJ-523 时实锤 4 例 e2e 红,与 523 无关,为 `e368ae29`(YPJ-521)前后看板卡改版遗留的断言漂移。目标:4 例转绿,并保留原测试意图(超期标识 / 卡片指派入口 / 候选中标「当前」 / 非完成关闭标识)。

- **范围内**:上述 3 个 spec 文件的卡片侧断言。
- **非目标**:详情页侧 chip 断言(`👤 me` 仍在 `ItemSidebar` 渲染,未漂移,不动);看板卡 UI 任何改动;新增 e2e 用例。

## 2. 详细设计

### 2.1 `web/e2e/board.spec.ts`(日期与超期标识)

旧:`getByText('⚠ 超期 2020-01-15')` —— 该文案已不存在。现渲染 = `cardDateLabel(due)` + `" · "` + `cardOverdueChip(n)`(`超 N天`),实况快照 `20/01/15 · 超 2527天 · 3小时`。

新(按卡片定位,免与其他卡串):`card = .MuiCard-root{hasText:'E2E 超期 item'}`;断言 `toContainText('20/01/15')` + `toContainText(/超 \d+天/)`。**天数用正则**,不钉死(随当日漂移)。

### 2.2 `web/e2e/item-assign.spec.ts`(卡片指派入口 / 重分配)

`MemberAvatar` 已取代文字 chip,稳定缝 = `data-testid="member-avatar"`(未指派 = 空内容 + 虚线空心,tooltip「未指派」)。

- `card.getByText("未指派").click()` → `card.getByTestId("member-avatar").click()`(2 处)
- `card.getByText(/^👤 /)` → `card.getByTestId("member-avatar")`;指派成功后断言 `toHaveText(/\S/)`(首字母非空,不钉具体字,免候选顺序耦合)。

### 2.3 `web/e2e/close-reason.spec.ts`(非完成关闭标识)

旧:卡片 `toContainText("非完成关闭:不做")`。现:卡片渲染短标签 `不做`(`CLOSE_CHIP`),长文案仅进 Tooltip(title 只在 hover 时渲染,不进 DOM 文本)。

新:`card.getByTestId("card-close")` → `toHaveText("不做")`(testid 已在 BoardCard 的 Tag 上)。

### 2.4 未改项(有意)

- 详情页 `👤 me` / `分配` 入口:仍在 `ItemSidebar` 渲染,对应断言原样绿。
- 过滤 chips `👤 me`:独立组件,未动。

## 3. 手工测试用例

不适用:纯 e2e 断言同步,零 UI/行为变化(development.md 例外条款:纯测试 + 无 UI 变化可免手测档,票面注明)。

## 4. As-built(2026-12-21)

- 三文件断言按 §2 同步;未改 UI/组件。
- 验证(本机 8082 + webServer 自起):4 个原红用例逐个跑绿(board 日期与超期 / item-assign 两条 / close-reason 前半),随后**全量 `npx playwright test` 177/177 绿**(4.7m);`tsc --noEmit` 0 错。
- 无 UI/组件改动,零用户可见行为变化;免手测档(development.md 例外条款)。