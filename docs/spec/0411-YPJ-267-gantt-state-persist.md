# spec 0411 — YPJ-267 甘特视图状态持久化(对齐表格 YPJ-127 模式)

## 1. 目的与范围

用户 2026-11-26 拍板:表格视图状态可存储(YPJ-127),甘特也要。现状甘特是 **sessionStorage 单键 + 无 key 的 localStorage 单例**,换项目互相覆盖、关标签页即丢。

**做**:把甘特视图状态改为 **按项目 key 的 localStorage**(与 YPJ-127 完全同模式),覆盖 scope/scopeIds、缩放 ppd、视点日 center、滚动位、标题列宽、已完成折叠(用户开合)、看板串联开关;旧键一次性迁移。
**不做**:服务端具名保存视图(那是 YPJ-228,复用 ProjectView;两票边界见 §7);跨设备同步(本地存储天然不行,账号级另票);视图分享。

## 2. 现状盘点(实锤)

| 状态 | 现键 | 存储 | 问题 |
|---|---|---|---|
| scope / scopeIds / zoom / center / scroll / chain | `gantt.view`(sessionStorage) | 会话级 | 关标签页丢;多标签页各自一份 |
| ppd | `yz-gantt-ppd`(localStorage) | **无项目 key** | 换项目沿用上一项目的缩放 |
| 标题列宽 | `yz-gantt-title-w`(localStorage) | **无项目 key** | 同上 |
| 已完成折叠 `showCompleted` | React state | 内存 | 刷新即回项目默认(spec 0409) |

YPJ-127(表格)模式:`localStorage` + `yz-table-<field>:<projectKey>` 四键 + 选中视图 id;具名视图才走服务端 `/views`。

## 3. 目标键表(与 127 同构)

| 状态 | 新键 | 类型 |
|---|---|---|
| 视口与范围 | `yz-gantt-view:<key>` | JSON `{ zoom, center, scroll, scope, scopeIds, chain, showCompleted }` |
| 缩放密度 | `yz-gantt-ppd:<key>` | number |
| 标题列宽 | `yz-gantt-title-w:<key>` | number |

`showCompleted` 语义:**用户手动开合的覆盖值**;缺省(未手动动过)= `null` → 回退项目设置 `ganttCollapseCompleted`(spec 0409),即票面「已完成折叠项目选项联动」。

## 4. 读写真值表

| 场景 | 行为 |
|---|---|
| 首访项目(无新键) | 读旧键(sessionStorage `gantt.view` / 无 key 的 ppd、title-w)作为一次性回退 → 立即写新键;**旧键不回删**(只停止写,保留作考古) |
| 已有新键 | 以新键为准,旧键完全不读 |
| 状态变化(切范围/缩放/滚动/改列宽/开合已完成/开关串联) | 写对应新键(防抖或不防抖见 D3) |
| 换项目(`/p/OTHER/gantt`) | 各项目独立,互不覆盖 |
| localStorage 不可用(隐私模式) | 全程静默降级为内存态(逐处 try/catch,现状即如此) |
| `showCompleted` 为 null | 用项目设置默认(0409) |
| 用户手动开合后 | 写入布尔覆盖值,此后以覆盖值为准(项目设置改动不再影响该项目) |

## 5. 实现落点

1. `web/app/p/[key]/gantt/types.ts`:键构造器 `ganttLs(key)` → `{ view, ppd, titleW }`(集中一处,禁止散写字符串)。
2. `page.tsx`:savedView/savedPpd 读取改用新键(旧键回退一次);`chain` / `showCompleted` 的写入口改写到 `yz-gantt-view:<key>`。
3. `hooks/useGanttInteraction.ts`:`saveView` 写 localStorage 新键(仍由 zoom/center/scope/scopeIds 触发);标题列宽读写换键。
4. `hooks/useTimelineScale.ts`:ppd 读写换键(它目前直用 `PPD_LS`)。
5. `hooks/useGanttData.ts`:无改动(设置默认值仍走服务端)。

## 6. 测试矩阵

| # | 层 | 动作 → 断言 |
|---|---|---|
| T1 | 单测 | `ganttLs("A")` 与 `ganttLs("B")` 键不同且形状如 §3 |
| T2 | 单测 | 首访无新键、旧键有值 → 读到旧值并且新键被写入(迁移一次) |
| T3 | 单测 | 已有新键 + 旧键不同值 → 以新键为准(旧键不覆盖) |
| T4 | 单测 | `showCompleted` null → 用项目设置;有覆盖值 → 忽略设置 |
| E1 | e2e | 项目 A 缩放/切范围后刷新 → 保持;切到项目 B → B 用自己的(不串);回 A 仍是 A 的设置 |
| E2 | e2e | 手动收起已完成 → 刷新仍收起;项目设置改默认 → 该项目保持用户覆盖值 |
| M1 | manual | 隐私模式下页面不报错、状态退化为会话内有效 |

## 7. 与 YPJ-228 的边界(避免重复做)

- **本票(267)**:当前视图状态的**自动记忆**,本地、单机、无需命名。
- **YPJ-228**:**具名保存视图**(服务端 ProjectView,`kind=gantt`),可命名/复用/跨设备。
- 267 的键结构刻意与 228 的视图字段名对齐(`scope`/`scopeIds`/`zoom`/`center`/`chain`),使 228 实现时可直接把本地态「另存为视图」。

## 8. 开放决策(有歧义处,请复核)

- **D1 存储位置**:按票面「对齐 YPJ-127 模式」取**本地 localStorage 按项目 key**(127 无账号级部分)。若你想要账号级(跟人不跟机器),那是服务端字段,量级更大,建议并入 YPJ-228。
- **D2 旧键处置**:一次性回退迁移、**不回删**(无破坏风险);旧 sessionStorage 不再写。
- **D3 滚动位是否持久**:建议**持久**(现有 session 行为已存,降级为 localStorage 只是延长生命周期);备选:不存(避免"打开就跳到上次滚动位"的意外)。
- **D4 标题列宽/ppd 迁移到按项目后,存量用户的全局值**:会以"当前项目首访"身份迁移一次(即第一个打开的项目继承旧全局值,其余项目回默认)。这是可接受的近似,若你要求"所有项目都继承旧值",需额外一次性广播迁移(不推荐)。

## 9. 验收标准

- [ ] 三键按项目独立;刷新/重开标签页保持
- [ ] 旧键迁移一次且不回删;已有新键时不读旧键
- [ ] `showCompleted` 覆盖值与项目设置(spec 0409)联动符合 §4
- [ ] localStorage 不可用时不报错
- [ ] T1–T4 + E1/E2 绿;tsc / format / visual-lint / npm test / ratio 绿
## As-built(2026-12-24 编码完成)

**落点**:

- `types.ts`:`ganttLs(key)` → `{ view: "yz-gantt-view:<key>", ppd: "yz-gantt-ppd:<key>", titleW: "yz-gantt-title-w:<key>" }`;`GanttViewState` 类型;旧键常量 `GANTT_VIEW_LS_LEGACY`、`TITLE_W_LS_LEGACY`。
- `utils/ganttViewStore.ts`(新):`readViewState(key)`(新键优先;无新键读旧 session `gantt.view` 并迁移写回一次,旧键不回删)、`patchViewState(key, patch)`(读-合并-写,保留非管辖字段)。全部 try/catch 静默降级(隐私模式)。
- `page.tsx`:`savedView = readViewState(key)`;`scope/scopeIds/zoom/center/chain` 初值仍从其派生;ppd 读 `ganttLs(key).ppd ?? 旧 PPD_LS`;**`showCompleted` 改用户覆盖值语义**(`showCompletedOverride: boolean|null`,null = 跟随项目设置,有值 = 用户手动开合,落 `yz-gantt-view:<key>.showCompleted`;首帧用 ref 应用一次)。
- `hooks/useGanttInteraction.ts`:`saveView` 写 `localStorage` 项目键(合并保留 `chain`/`showCompleted` 等非管辖字段);标题列宽读写改项目键(旧键仅首访回退);**新增 `projectKey` 入参**。
- `hooks/useTimelineScale.ts`:ppd 落盘改 `ganttLs(projectKey).ppd`;新增 `projectKey` 入参。
- 单测:`ganttViewStore.test.ts` T1–T4(键区分/迁移/新键优先/局部合并);既有 `useGanttInteraction.test` 与 `useTimelineScale.test` 的键断言改新键(项目 P1)。
- e2e:`web/e2e/gantt-persist.spec.ts` E1(范围按项目持久 + 落项目键 + 旧 session 键不写 + 项目键隔离)、E2(已完成开合覆盖值落键 + 刷新仍生效)。

**实现期抓到的真缺陷(既有代码潜伏)**:

`useGanttInteraction` 的落盘 effect 原只依赖 `[saveView]`。挂载时 rows 还没到、甘特面板未渲染 → `scrollRef.current === null` → `saveView` 什么都不写;rows 到达后 `saveView` 引用没变 → effect 不再跑。**首次进页面即改动无落盘**(换项目/刷新丢失的根因之一)。修:依赖加 `rows`(`[saveView, rows]`)——面板挂载后再落一次。

**验证(开发侧)**:`tsc` 0;`npm test` **1512 passed**(新增 5 条 `ganttViewStore` 单测);`visual-lint` 6/6;`format:check` 绿;ratio 3233/221 = 14.63 PASS;e2e `gantt-persist.spec.ts` **15 passed**(E1/E2 + 13 auth,`--retries=1` 无 flaky,本地 8082 实跑)。

**D4 未做**:存量旧全局值(无 key 的 ppd/title-w)只在**首个**打开的项目继承一次;其余项目回默认(按 spec §8 D4 建议,未做广播迁移)。

## 手测打回返工(2026-12-24)

用户手测两条红,均已修:

1. **缩放刷新丢最后一档**(连点两次 zoom-in → `view.zoom` 被旧闭包覆回上一档/首点 null):`useTimelineScale.zoomTo` 原 `setZoom(clamped); setTimeout(saveView, 0)` 沿旧 `saveView` 闭包写旧 zoom → 改为同步 `saveView({ zoom: clamped })`,`saveView` 增可选 zoom 覆盖参数(其余字段仍取当前渲染);`scroll` 监听改闭包 `() => saveView()` 适配签名。单测:`useGanttInteraction` 增覆盖回归例。
2. **旧全局键被每个项目各继承一次**:`yz-gantt-ppd` / `yz-gantt-title-w` 只做回退读从未标记消费 → `ganttViewStore.migrateLegacyGlobalsOnce(key)`(首项目把旧值写进本项目新键 + 置 `yz-gantt-legacy-consumed`;旧键不回删),`page.tsx` 初始化调用、page/hook 只读项目新键;旧 session `gantt.view` 迁移同样加 `sessionStorage` 消费标记,保证“一次性”。单测:`ganttViewStore` 增 T2b(会话旧键仅首个项目)/T5(全局旧键仅首个项目、旧键保留);e2e `gantt-persist.spec.ts` E1 增连点两次放大后 `view.zoom≈ppd` 与刷新保持断言。

验证:`tsc` 0;`npm test` **1515 passed**(+3);`visual-lint` 6/6。e2e 归 QA Runner。
