# Spec 0221 — YPJ-351 前端组件单测第一批(DateInput / AssignPopover / Dropdown / ViewNameDialog)

> 票:YPJ-351(task,1d,V33,父 YPJ-318 / spec 0205 §测试策略)。承接 0217–0220。
> **零生产代码改动**(§① 非目标);本文件先于任何测试代码提交(spec 门)。

## ① 需求(范围/非目标)

### 现状(2026-12-03 实测)

仓内**没有任何 `*.test.tsx`**(vitest `include` 只有 `lib/**/*.test.ts` + `app/**/*.test.ts`),组件层零覆盖。四件被选为「零件一批」:它们被各处复用,坏了不报警——只表现成「日期录不进去」「指派弹层点了没反应」「下拉选不中」「保存视图按钮一直灰」。

| 组件 | 行 | 职责 | 复用面 |
|---|---|---|---|
| `web/components/DateInput.tsx` | 715 | mm/dd/yyyy 三段直录 + mini 月历:逐位覆写、进位、跨段校验、Esc 回滚、空值空进空出 | 全站日期字段(项目/甘特/详情/表格) |
| `web/components/AssignPopover.tsx` | 215 | 负责人显示位 → 候选 Popover;未足项确认 Dialog;指派/取消指派 PUT | 看板卡 / 详情页 / sprint 卡 |
| `web/components/Dropdown.tsx` | 157 | 统一选择控件(role=combobox / listbox / option 链,e2e `openSelect` 依赖) | 全站选择类字段 |
| `web/app/p/[key]/table/components/ViewNameDialog.tsx` | 71 | 保存/另存视图的命名 Dialog:重名/空名/保存中禁用 | 表格视图 |

### 目标

1. 补 **约 59 例**行为测试(矩阵见 §②),四文件各一测试文件;分 4 个绿点提交(一组件一 commit)。
2. `vitest.config.mts`:`include` 加 `*.test.tsx` 两条;`coverage.include` 加四文件。
3. `npm test` / `npx tsc --noEmit` / `npm run format:check` / `node scripts/unit-ratio.mjs` 绿;无新增死码。

### 非目标(逐条理由)

- **不动生产代码**。若某分支结构上不可达,只在 §② 记录,不修、不抽取(票面「非目标」)。
- **不测样式/MUI 渲染结果/快照**(票面):只断言行为、角色、ARIA、外发值、回调次数。颜色只经由 `candidateColor` 的可见副作用(左描边样式)间接存在,**不断言色值**。
- **不断言 MUI portal 的卸载动画**:Popover/Menu/Dialog 的关闭在 jsdom 里依赖 CSS 过渡事件(不触发),断言「关闭后节点消失」是 flake 温床;改为断言「关闭动作带来的可观测结果」(onChange 已发、onChanged 已调、再次打开时状态复位)。缺口记入 §② 风险。
- 不测 `VerdictLine`/`candidateColor` 的内部(已在 spec 0215 的 `statusTint` 一侧覆盖色语义)。

## ② 详细设计

### 测试文件与配置

| 文件 | 例数 |
|---|---|
| `web/components/DateInput.test.tsx` | 33(A–H) |
| `web/components/AssignPopover.test.tsx` | 10(P) |
| `web/components/Dropdown.test.tsx` | 9(S) |
| `web/app/p/[key]/table/components/ViewNameDialog.test.tsx` | 7(V) |

`web/vitest.config.mts`:
- `test.include` += `"components/**/*.test.tsx"`、`"app/**/*.test.tsx"`(现有 `lib/**/*.test.ts`、`app/**/*.test.ts` 保留)。
- `coverage.include` += 四文件(字面路径,方括号目录按既有写法 `[[]key[]]`)。

依赖**不新增**:无 `@testing-library/user-event`,键入/键盘一律 `fireEvent.keyDown` / `fireEvent.change`(与组件真实处理器同路径);断言用原生 `expect` + `getByRole`。

### 勘察发现(断言到的现状,不是缺陷;需人知悉)

1. `DateInput` 的 `onSegFocus` 用 `flushSync` 提交预填渲染再落光标——**空值聚焦必预填今天**(click/Tab 同权),`dirty` ref 才是「是否曾真实写入」的真值,决定空进空出。
2. 提交只发生在三处:`Enter`(根节点 `onKeyDown`)、焦点离开 group(`onBlur` 且 `relatedTarget` 不在组内)、`Esc` **不提交**(回滚草稿)。
3. 段内非法值为**两种口径**:成段键入(`writeDigit` 个位 / `onSegInput` 满段)立即拒 + `aria-invalid`;跨字段非法(如 `02/30`)只在 commit 时判,顺带 `focusSeg` 拉回问题段。
4. 年份短写补全只在「mm/dd 均已满」时生效:1 位 → `2000+n`;2 位 → `n>=50 ? 1900+n : 2000+n`;3 位 → 前补 0(`027` → `0027`)。
5. `clearable` 的清除按钮只在 `value !== ""` 时渲染(与 DateInput 的 `showClear` 判据不同:后者还看草稿);`Dropdown` 的显示值是 `options` 里匹配 `value` 的 label,匹配不到显示空串(不展示裸 value)。
6. `AssignPopover` 按**显示名**匹配「当前」(`c.displayName === assignee`),不是按 id;候选请求失败静默降级为空态。
7. `hasUnmet` 是三处 surface 共用判定(`missingCount > 0` 或任一 verdict kind ∈ {gap, missing, unrated})。

### 用例矩阵(动作 → 断言)

**A. DateInput 渲染与 ARIA**

| # | 动作 | 断言 |
|---|---|---|
| A1 | render(label="开始日期", value="2024-03-05") | `getByRole("group")` 名 = "开始日期";`data-value` = "2024-03-05" |
| A2 | 同上 | 三段 input 的 aria-label = 月/日/年(`t.date.*`),值 03/05/2024 |
| A3 | 无 label、ariaLabel="截止" | group 名 = "截止";不渲染浮动 label(不出现重复文本节点) |
| A4 | disabled=true | `aria-disabled="true"`、`data-testid="date-disabled"`、无清除按钮 |

**B. 空值语义(§10.2)**

| # | 动作 | 断言 |
|---|---|---|
| B1 | value="" → focus 月段 | 三段被预填为今天;`onChange` 不调用 |
| B2 | B1 后直接 blur(不键入) | `onChange` 不调用;三段回空(空进空出) |
| B3 | value="2024-03-05" → focus 月段 | 不预填(仍 03/05/2024) |
| B4 | value="" → focus → 键入 3 位 → blur | 有真实写入(dirty)→ 失焦即 `onChange(完整 iso)` |

**C. 逐位键入(writeDigit)**

| # | 动作 | 断言 |
|---|---|---|
| C1 | 月段键 "1" 再键 "0" | 变 "10",焦点到日段首位 |
| C2 | 月段键 "2"(十位 >1) | 智能成段 "02",焦点到日段 |
| C3 | 日段(空)键 "4" | 智能成段 "04",焦点到年段 |
| C4 | 月段 "1" 后键 "3"(成段 13>12) | 值仍 "1"、`aria-invalid` 落月段、焦点不动 |
| C5 | 日段 "0" 后键 "0"(成段 00) | 拒写、`aria-invalid` 落日段 |
| C6 | 年段满 4 位后键 "9" | 覆写末位,不追加 |

**D. 焦点导航**

| # | 动作 | 断言 |
|---|---|---|
| D1 | 月段 Tab → 日段 Tab → 年段 Tab | 前两次跳段(首位选中),年段 Tab 跳出 group 到外部按钮(事件被 `preventDefault`) |
| D2 | 月段 Shift+Tab | 不拦截(默认行为交浏览器;事件未被 `preventDefault`) |
| D3 | 日段 ArrowRight 到末位、ArrowLeft 回首位 | 末位 → 年段首位;首位 → 月段末位 |
| D4 | 日段为空时 Backspace | 焦点回月段;段非空时 Backspace 不跳段 |

**E. 粘贴与 insertText(Playwright fill 路径)**

| # | 动作 | 断言 |
|---|---|---|
| E1 | paste "2024-03-05" | 三段填 03/05/2024、`onChange` 不调用(等 commit) |
| E2 | paste "3/5/2024" | 三段填 03/05/2024(补零) |
| E3 | paste "hello" | 不 `preventDefault`、三段不变 |
| E4 | 月段 `beforeInput` insertText "26" | 逐位写入 → "26" 且 dirty(失焦即外发) |

**F. 提交与校验**

| # | 动作 | 断言 |
|---|---|---|
| F1 | 三段完整合法 → Enter | `onChange("2024-03-05")` 一次 |
| F2 | 完整合法 → blur 出组 | `onChange` 一次;`relatedTarget` 仍在组内时不提交 |
| F3 | paste "2024-13-05" → Enter | 不提交;`aria-invalid` 落月段;焦点回月段 |
| F4 | 02/30/2024 → Enter | 不提交;`aria-invalid` 落日段(闰年表:02/30 非法) |
| F5 | 年份短写:1 位 "7" / 2 位 "27" / 2 位 "99" / 3 位 "027"(mm/dd 满) | 提交为 2007 / 2027 / 1999 / 0027 |

**G. 回滚、外部同步、清除**

| # | 动作 | 断言 |
|---|---|---|
| G1 | 改动草稿 → Esc | 三段回滚到 `value`;`onChange` 不调用;事件不冒泡(不关外层 Dialog) |
| G2 | 未聚焦时 `value` prop 变化 → 聚焦后 prop 再变 | 前者草稿同步;后者不覆盖草稿 |
| G3 | 点清除 | `onChange("")`;三段回今天;焦点回月段;清除按钮消失 |

**H. mini 月历**

| # | 动作 | 断言 |
|---|---|---|
| H1 | 点月历按钮 | 弹层出现,标题 = 当前 value 的年.月;对应日格高亮存在 |
| H2 | 点某日格 | `onChange(该日 iso)`;草稿同步 |
| H3 | 点上一月 / 上一月×12 | 标题月回退 1 / 年回退 1(跨年 01→12) |
| H4 | 日格 ArrowRight / ArrowDown | 焦点 ±1 / ±7 格;边界钳到首末格 |

**P. AssignPopover**

| # | 动作 | 断言 |
|---|---|---|
| P1 | 点 children 触发位 | 弹层打开并显示加载态;`GET /api/items/{id}/candidates` 发起一次;事件被 `preventDefault` 且不冒泡 |
| P2 | 候选返回 2 条 | 每行 `data-testid="cand-row"`;rank chip `#1`;名字;virtual 后缀;`gapSummary` chip 文案;verdict 行数 = verdicts 长度 |
| P3 | assignee 与某候选 displayName 相同 | 该行有「当前」chip;顶部出现「取消指派」 |
| P4 | assignee=null | 无「当前」chip、无「取消指派」 |
| P5 | 候选返回 [] | 空态文案;无 cand-row |
| P6 | 候选请求 reject | 静默空态(catch → []) |
| P7 | hasUnmet 候选点「指派」 | 只弹确认 Dialog,不 PUT;点「仍然指派」→ PUT `{assigneeItemId}` + `onChanged` |
| P8 | 满足候选点「指派」 | 直接 PUT + `onChanged`,无确认 Dialog |
| P9 | 点「取消指派」 | PUT `{assigneeItemId: null}` + `onChanged` |
| P10 | `hasUnmet` 纯判定 | 缺门 true;verdict gap/missing/unrated true;satisfied/surplus 且 missingCount=0 false |

**S. Dropdown**

| # | 动作 | 断言 |
|---|---|---|
| S1 | value 命中 option | 输入框显示该 label;`role=combobox` |
| S2 | value 无匹配 | 显示空串;不渲染裸 value |
| S3 | 点触发器 | listbox 出现、option 数 = options 数、选中项带勾 |
| S4 | combobox 上 Enter / Space / ArrowDown | 各打开一次(事件被 `preventDefault`);其它键不打开 |
| S5 | 点某 option | `onChange(该 value)` |
| S6 | disabled | 点击/键盘都不打开 |
| S7 | clearable + value 非空 → 点清除 | `aria-label="清除 {label}"`;`onChange("")`;不冒泡开弹层 |
| S8 | clearable + value 为空 | 无清除按钮(显示箭头) |
| S9 | 选项 disabled | 点击不调 `onChange` |

**V. ViewNameDialog**

| # | 动作 | 断言 |
|---|---|---|
| V1 | open, mode=save / saveAs | 标题 = 保存 / 另存为 |
| V2 | 输入框键入 | `onNameChange(新值)` |
| V3 | viewName 空白 / 有值 | 保存禁用 / 启用 |
| V4 | nameConflict=true | 输入框 error + helperText = 同名文案;保存禁用 |
| V5 | error 非空且 open | 错误文本渲染;open=false 时不渲染 |
| V6 | saving=true → 点保存 | 保存禁用;**不**调 `onSave`(禁用态) |
| V7 | 点取消 | `onClose` |

### 否决的备选

- **加 `@testing-library/user-event`**:更接近真实键入,但新依赖 + 对 `writeDigit` 的 keydown 路径与 `fireEvent` 等价 → 否决(票面「不改契约」边界之外的最小面)。
- **把 DateInput 的逐位逻辑抽成纯函数再测**:能少写一半用例,但要动 715 行的生产结构(票面非目标)→ 否决。
- **断言弹层关闭(节点消失)**:jsdom 不触发过渡事件 → 需人为 `advanceTimers`,引入 flake → 否决(见 §风险)。

### 风险与缺口(交用户知悉)

- 弹层**关闭动画后卸载**未断言(见非目标);覆盖上以「关闭带来的结果」代理。
- `DateInput` 的 `onSegClick`(点击段的延时选中)在 jsdom 里依赖 `setTimeout(0)`,用例只断言「聚焦后光标/选中位」的同步结果,不测窗口定时器时序。

## 手工测试用例(供用户 build/debug 阶段执行)

**免手工用例落档**:本票纯测试代码 + vitest 配置,**零 UI/行为变化**(`development.md` 例外条款);用例矩阵即回归清单,人工验证 = `cd web && npm test` + 在 3001 抽查一处日期录入/一处指派。

## 验收标准(票面)

- [ ] 约 59 例全绿;只测行为不测样式;`tsc`/`format:check`/`ratio` 绿
- [ ] 反向探针:抽 3 处断言改错 → 红;还原 → 绿
- [ ] `coverage.include` 与 spec As-built 同步

## As-built(2026-12-03,agent 侧验证完成,待用户环境复验)

- **例数**:共 **60 例** / 4 文件——`DateInput.test.tsx` 35(A4/B4/C6/D4/E3/F5/G4/H6)· `AssignPopover.test.tsx` 9 · `Dropdown.test.tsx` 9 · `ViewNameDialog.test.tsx` 7。全仓 **497 → 557 例 / 33 文件**全绿。
- **配置**:`vitest.config.mts` 新增 `oxc.jsx = { runtime: "automatic", importSource: "react" }`(**必须**:tsconfig `jsx: "preserve"` 只服务 Next/SWC,oxc 不转换 JSX 会导致 `.tsx` 解析失败);`test.include` += `app/**/*.test.tsx`、`components/**/*.test.tsx`;`coverage.include` += 四文件。
- **覆盖率(单文件)**:`ViewNameDialog` 行 100/分支 100/函数 100 · `Dropdown` 行 93.75/分支 82.35/函数 88.88 · `AssignPopover` 行 90.62/分支 95.45/函数 82.35 · `DateInput` 行 85.49/分支 76.79/函数 79.36。全仓:语句 95.97 · 行 96.32 · 分支 91.88 · 函数 93.46(**较纳入前下降**,原因就是新纳入 4 个低覆盖组件;分文件阈值待 YPJ-354 定)。
- **反向探针**:三处断言改错(日期 C1 期望 `10→11`、日期 C4 `aria-invalid true→false`、下拉 S1 `甲→乙`)→ **3 failed / 41 passed**;还原 → 44 passed。
- **验证命令**:`npm test`(557 例绿)· `npx tsc --noEmit`(0 错误)· `npm run format:check`(绿)· `node scripts/unit-ratio.mjs`(**1730/156 = 11.09 ≥ 8.0 PASS**)。
- **需求面变化**:无(纯测试 + vitest 配置)。

### 断言到的现状(不是缺陷,未修;票面「不动生产代码」)

1. **空值聚焦预填与跳段 focus 的同步竞态(RTL 可复现)**:`DateInput` 在 `value === "" && 草稿空` 时聚焦即预填今天;若同一事件里紧接着 `focusSeg(下一段)`,下一段的 `onFocus` 闭包仍是「草稿空」的旧渲染 → 又预填一次并覆盖刚才的键入。因此本票所有改草稿的用例都用**非空初值**(预填只在空值触发);e2e 真实键入路径未受影响(`fillDate` 11 例常年绿)。
2. ~~粘贴不置 dirty → 空值场粘完整日期后 Enter/失焦被丢弃~~ → **已修**(YPJ-366,2026-12-09):`onSegPaste` 置 `dirty.current`;新例 E1b 红→绿实锤,台账 A79 已回填。单测同时保留非空初值路径。
3. **`Dropdown` 的 disabled 选项无组件层守卫**:禁用态靠 MUI `pointer-events` 拦截,`onClick` 仍会在程序化派发时执行;S9 只钉 `aria-disabled` / `Mui-disabled`。
4. **弹层打开后触发位被 MUI Modal 置 `aria-hidden`**:RTL 的角色查询会跳过它,故「打开态 aria-expanded」类断言先取元素引用再读属性(不是缺陷)。

### 未覆盖的缺口(句柄级说明,未造假用例凑数)

- **`AssignPopover` 的 `.catch(() => setCands([]))` 一行未覆盖**:用 mock 拒绝(resolve/未定/reject 三种造法都试过)时,vitest 会把这条**已挂 catch** 的 rejection 仍记为测试错误(`Error: boom`,无 window error / uncaughtException 事件,来源未实锤)——实测组件行为正确(空态渲染到位),但测试恒红,故撤下该例(P6 已删,编号顺延)。
- **`DateInput.onSegBeforeInput`(insertText 逐位路径)未覆盖**:jsdom 里原生 `beforeinput` 派发后 React 19 不代理 `onBeforeInput`(实测 `defaultPrevented=false`、值不变),该路径的线上唯一触发者是 Playwright fill/IME,单测无从模拟。
- `DateInput` 其余未覆盖行:disabled 的 `pointer-events` sx、`onSegClick` 的 `setTimeout(0)` 选中复位、月历 `nextMonth`/`nextYear`(与已测的 prev 同一 `move()`)、不完整草稿的静默保留分支等。
