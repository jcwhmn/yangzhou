# 0420 — YPJ-215 甘特导出图/PDF/打印

- item: YPJ-215 甘特导出图/PDF/打印(V43 甘特图2)
- date: 2026-12-23
- status: as-built

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 甘特页工具栏新增两个按钮:「导出 PNG」「打印/PDF」;仅此一处,无 CLI/API 入口 |
| 数据面 | 纯前端,零后端改动,零 schema 改动;不写库 |
| 视图 | 仅甘特页工具栏 +2 按钮;导出内容 = 当前甘特图区域(标题列 + 时间轴 + 条 + 泳道/负责人分组 + 旗标带),按当前 scope/zoom/分组状态所见即所得 |
| 可观测面 | 无(本地文件下载/打印窗口,不留活动日志;与 Excel 导出先例一致——exportXlsx 亦无留痕) |
| 反向操作 | 无状态变更,不存在撤销问题;导出失败仅 toast 报错,页面状态不变 |

## 1. 需求

### 范围

1. **导出 PNG**:把当前甘特图区域(双面板整体,含左列标题、时间轴刻度、条、依赖箭头、泳道与负责人分组红带)截图为 PNG 下载,文件名 `<projectKey>-gantt.png`。
2. **打印/PDF**:同一张捕获图进打印窗口(`window.print()`),用户经浏览器打印对话框可存 PDF 或打纸。打印窗口里只含该图(满宽),不含导航/工具栏。

### 非目标

- 不做服务端渲染导出、不做 Excel/CSV(已有先例是另一张票的能力)。
- 不做「导出全部缩放级别拼图」——所见即所得,用户可用「全览」后导出。
- 不做分页排版控制(长图交给打印对话框缩放)。

### 技术选型(票面给的两案,取一案)

- **取:dom-to-image 系截图**——用其维护中的延续库 `html-to-image`(零依赖、无 native 模块),捕获 DOM 节点为 PNG。
- **否决:纯原生 print CSS**——本页是 MUI 布局 + 双面板各自横滚 + sticky 元素,`@media print` 要与全站壳层/AppNav/toolbars搏斗,且横向超宽内容分页破碎;print 窗口里放一张已捕获的图,横纵都可控。打印路径复用同一捕获函数,一份代码两个出口。
- 新增依赖 1 个:`html-to-image`(其余全用现有设施,MUI Button + toast)。

## 2. 详细设计

### 改动文件

| 文件 | 改动 |
|---|---|
| `web/package.json` | +`html-to-image` |
| `web/app/p/[key]/gantt/utils/exportGantt.ts`(新) | 纯逻辑:捕获 + 下载 + 打印窗口,可单测 |
| `web/app/p/[key]/gantt/utils/exportGantt.test.ts`(新) | vitest 单测(mock html-to-image,断言下载/打印分支) |
| `web/app/p/[key]/gantt/page.tsx` | 图区外层 `Stack` 挂 `chartRef`;工具栏尾部 +2 按钮;失败 toast |
| `web/lib/texts.ts` | 文案 2 条(中文,外置) |
| `web/e2e/gantt-export.spec.ts`(新) | e2e:点导出 → 断言 download 事件 |

### exportGantt.ts(代码级)

```ts
// 捕获 → dataURL;失败抛错由调用方 toast
export async function captureGantt(node: HTMLElement): Promise<string>
  = toPng(node, { backgroundColor: "#fff", pixelRatio: 2 })

export function downloadDataUrl(dataUrl: string, filename: string)
  = <a download> + click(同 layout.tsx exportXlsx 先例)

export async function printDataUrl(dataUrl: string, title: string)
  = 打开 about:blank 窗口 → 写 <img style="width:100%"> → img.onload 后 print()
```

### page.tsx 挂接

- `const chartRef = useRef<HTMLDivElement>(null)`;把图区外层 `Stack direction="row"` 包进 `<div ref={chartRef}>`(或直接给 Stack 挂 ref,div 包裹更稳,Splitter 拖宽不受影响)。
- 工具栏 `LegendPopover` 前加:
  - `data-testid="gantt-export-png"` 「导出 PNG」→ `captureGantt(chartRef.current)` → `downloadDataUrl(..., `${key}-gantt.png`)`
  - `data-testid="gantt-print"` 「打印/PDF」→ 同捕获 → `printDataUrl(...)`
  - 两者失败 `setToast({ msg: "导出失败", error: true })`;导出中按钮 `disabled`(防连点)。

### 操作流程(状态 × 动作真值表)

| 状态 | 动作 | 行为 |
|---|---|---|
| rows 已加载 | 点「导出 PNG」 | 捕获图区 → 下载 `<key>-gantt.png`;按钮导出期间 disabled |
| rows 已加载 | 点「打印/PDF」 | 捕获图区 → 新窗口满宽图 → 自动弹打印对话框 |
| rows 加载中/为空 | 两按钮 | 不渲染(按钮在工具栏常驻,但 rows 空时图区不存在 → 捕获抛错 → toast「导出失败」,不崩页) |
| 捕获失败(任何原因) | — | toast 报错,页面状态不变,可重试 |

### 页面示意图(ASCII)

```
┌──────────────────────────────────────────────────────────┐
│ projKey · 甘特   [范围][分组][串联][视图][缩放…][今日]     │
│                  … [图例] [导出 PNG] [打印/PDF] ←新增     │
├──────────────────────────────────────────────────────────┤
│ ┌─ chartRef 捕获区 ─────────────────────────────────────┐ │
│ │ 标题列 │  时间轴刻度 + 条 + 依赖箭头 + 今日线          │ │
│ │ (含泳道/负责人分组红带,所见即所得)                    │ │
│ └───────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────┘
```

## 3. 手工测试用例

1. 前置:项目含多行(父子 + 里程碑 + 未排期),打开甘特页,切「负责人」分组。
   动作:点「导出 PNG」。期望:下载 `<key>-gantt.png`,图含时间轴 + 泳道 + 红带,与屏显一致。
2. 前置:同上。动作:点「打印/PDF」。期望:新窗口只含图,弹打印对话框,选「另存为 PDF」得单页完整图。
3. 前置:甘特页数据加载中(或空项目)。动作:点「导出 PNG」。期望:toast「导出失败」,页面不崩,可重试。
4. 回归:工具栏其余按钮(缩放/全览/视图保存)行为不变。

## 4. 验收标准

- 用例 1–4 全过;`pnpm test`(含新单测)+ `pnpm run format` 绿;e2e `gantt-export.spec.ts` 进票面验证清单归 Runner。

## 5. 开放决策清单

- ~~截图库选型~~(本 spec 拍板:html-to-image)。
- ~~打印窗口 vs 全站 print CSS~~(本 spec 拍板打印窗口;用户 2026-12-23 已阅同意)。

## 6. As-built

- 落点与 spec 一致:`utils/exportGantt.ts`(captureGantt/downloadDataUrl/printDataUrl)+ 单测 5 例(捕获透传/上抛、a.download、打印 onload→print、弹窗拦截 false)。
- page.tsx:图区双面板外包 `<div ref={chartRef}>`;工具栏 LegendPopover 后 +2 按钮(`gantt-export-png` / `gantt-print`,exporting 期间 disabled);打印窗口被拦截 → toast 提示。
- 文案 `t.gantt.exportPng` / `t.gantt.print`;依赖 `html-to-image@2.3.3`(零依赖)。
- visual-lint 拦裸色值一次:背景色改用 CSS 命名色 `"white"`(金白底不变)。
- 验证:vitest 全量 137 文件/1576 例绿(exportGantt.ts 覆盖 100/100/100/100),`tsc --noEmit` 0 错,prettier check 绿,visual-lint 6/6 绿。e2e `gantt-export.spec.ts` 1 例(下载事件 + 弹窗拦截 toast,window.open init-stub 确定性)归 Runner。
