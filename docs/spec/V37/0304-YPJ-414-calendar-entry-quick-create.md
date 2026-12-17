# 0304 YPJ-414:日历入口(S5)——点条开详情 + 点格快创建

> 来源:Calendar SRS §6.2/§6.3/§11.5;spec 0027 back 机制延伸;spec 0302(S6)落点口径先行。分支 `feat/YPJ-414-calendar-entry-quick-create`。

## 0. 影响面清单(前置硬门)

| 面 | 回答 |
| --- | --- |
| 入口 | ①月/周视图日历条点击 → 详情页(`?from=calendar...`);②月格/周小时格空白区点击 → 快创建弹窗;③详情页「返回」链 → 日历(带筛选恢复)。无 CLI/api.http 新入口(契约零变更则不动 api.http;若采用 D2 方案 b 需同步) |
| 数据面 | 零 schema 变更。写:POST `/api/projects/{key}/items`(既有)+ PATCH `/api/items/{id}`(既有,startDate 铺算 due,SRS v4 §12.5 既有逻辑);读:既有 useCalendarData |
| 视图 | 看板/sprint/backlog/甘特/表格/详情:不变。日历:条可点、格可点、筛选状态改走 URL |
| 可观测面 | item activity 既有(创建/排期 PATCH 各记一条,零新 kind);无新通知 |
| 反向操作 | 快创建失败保留输入(不产生半截 item:POST 成功后 PATCH 失败 → item 已存在,提示「已创建但排期失败,请在详情页补日期」,不回滚不静默);详情返回筛选恢复 = URL 直读,无撤销面 |

## 1. 需求

### 1.1 范围

1. **点条开详情**(SRS §6.2):月/周视图的日历条可点击,打开 `/p/{key}/i/{itemId}`,带 back param;返回日历后**视图、锚点日期、筛选**全部恢复。
2. **点格快创建**(SRS §6.3):点空白格(月 = 日格空白区;周 = 小时格,压缩格不参与)打开快创建弹窗,预填 start:
   - 月视图 = 所点日 `workdayStart`;
   - 周视图 = 所点小时整点(如 14 点格 → `14:00`);
   - due 由后端 Estimate 互算铺出(PATCH startDate 既有铺算;缺 Estimate 预选「中」档,YPJ-255 同款);
   - 保存成功条立即出现(reload);失败保留输入。
3. **筛选 URL 化**(SRS §4.5 遗留尾巴):scope+filter 从 localStorage 迁到 URL searchParams(视图模式/锚点仍走 localStorage,411 已做);旧 localStorage 键 `yz.calendar.filter.*` 停写,首访静默废弃(不做迁移读取——URL 即真相)。

### 1.2 非目标

- 抽屉拖入、条平移(415/516/517/518,S6)。
- 压缩格(窗外/午休)参与快创建或点条。
- 「+N」溢出弹窗里的条点击行为变更(顺带支持,见 §3.2,不算独立需求)。
- 里程碑/标记(413)的点击行为。

## 2. 详细设计

### 2.1 back 机制延伸(spec 0027 白名单 + calendar 参数透传)

现状:`web/lib/back.ts` `FROM_RE` 白名单 token → 固定 href;字符集禁 `/ . :`。日历需恢复筛选状态,固定 href 不够。

方案:**`from=calendar` + `cal-` 前缀参数透传**。日历页把 scope+filter 序列化为 `cal-scope`/`cal-filter` 两个 encodeURIComponent JSON 参数;详情页 `resolveBack` 增加 calendar 分支,收到这两个参数时按严格校验(见下)重建 `/p/{key}/calendar?cal-scope=...&cal-filter=...`,非法值逐参数丢弃(降级为无参 calendar,页面回缺省)。

- `resolveBack` 签名:`(from, projectKey, searchParams?: URLSearchParams)`。searchParams 只在 `from === "calendar"` 时读,且**只认 `cal-` 前缀两个键**,其余一律丢弃(0027 防穿越/开放跳转结论不变:href 仍由白名单构造,参数值过 JSON 校验,永不整段拼接外部输入进 href 路径部分)。
- 校验:JSON.parse 后逐字段白名单——scope `{board: boolean, sprintIds: string[]}`、filter `{assignees: string[], statuses: string[]}`;数组元素为字符串,长度上限各 50;解析失败 → 丢该参数。
- `t.item.backTo` 增 `calendar` 文案(「← 返回日历」)。
- 否决的备选:`router.back()`(0027 已裁决);sessionStorage 快照(直达 URL/新标签失忆;SRS §4.5 已拍板筛选走 URL);整段来源 URL 直传 + 域名校验(0027 否决理由仍成立)。

### 2.2 日历页(URL 化筛选 + 条/格点击)

文件:`web/app/p/[key]/calendar/page.tsx`

- scope/filter 状态源改 `useSearchParams`(Next 客户端组件;Suspense 包装按 0027 教训**避免**——日历页已是 `"use client"`,Next 15 需 `<Suspense>` 包 useSearchParams 消费组件,照 Next 约定拆内层组件,不动页面骨架)。
- 变更即 `router.replace`(不进历史栈,避免导航回退一堆中间态);无参数 = 缺省(board:true,空筛选)。
- **删** `yz.calendar.filter.*` localStorage 读写(SRS §4.5:URL 化后 localStorage 不再承载筛选);LS_VIEW/LS_ANCHOR 不动。
- 条点击:MonthGrid 条(`<Typography>`)与「+N」Menu 条目、WeekGrid 条,onClick → `router.push(`/p/${key}/i/${row.itemId}?from=calendar&cal-scope=...&cal-filter=...`)`。构造函数提为 `calendarUtils` 内纯函数 `detailHref(key, scope, filter, itemId)`(单测覆盖编码/转义)。
- 格点击(快创建):月格空白区(`onMouseDown` 目标 = 格容器,条上 `e.stopPropagation()`);周视图仅 `data-row-kind="hour"` 格响应。压缩格不绑。打开 `CalendarQuickCreateDialog`,预填 `{ startDate: 月=该日+proj.workdayStart / 周=该日+所点整点 }`。

### 2.3 快创建弹窗(新组件)

文件:`web/app/p/[key]/calendar/components/QuickCreateDialog.tsx`

- 字段:标题(必填,NotBlank 前端同校验)、预估(数值+单位下拉,estScales 取法与看板 YPJ-255 同款:无预选=「中」档 key=m,自定义刻度取排序中位)。**只读展示**预填 start(弹窗内 caption,不可改——改日期走详情页,本票不做格内改期)。
- 提交序列:
  1. POST `/api/projects/{key}/items`(title/estimateValue/estimateUnit/reporterItemId + sprint 语义见 D1);
  2. PATCH `/api/items/{id}` `{ startDate }`(后端铺算 due,spec 0302 §2.2 同款契约);
  3. 成功:`reload()`(useCalendarData 既有)→ 条立即出现;关弹窗。
  4. POST 失败:弹窗不关、输入保留、弹窗内红字(不复用页面级 error banner——弹窗自足)。
  5. POST 成功而 PATCH 失败:关弹窗 + 页面 error banner「已创建但排期失败,请在详情页补日期」(影响面清单反向操作列,不静默)。
- estScales 来源:看板页同款接口(`level1Type`/estScales fetch,useCalendarData 已取 proj;刻度列表从既有 settings 数据源取,具体 = `api('/api/projects/{key}/settings/estimate-scales')`——动工时以实际端点实锤为准,rg `estScales` 找看板取数点照抄)。

### 2.4 后端

**零契约变更**(D2 拍板后若走方案 b 则补 CreateItemRequest.startDate,additive)。api.http 不动。

### 2.5 状态 × 动作真值表(§诊断交付七规 5)

| 状态 | 动作 | 行为 |
| --- | --- | --- |
| 月视图,日格空白区 | 左键点击 | 开快创建弹窗,start = 该日 workdayStart |
| 月视图,日格内的条 | 左键点击 | 开详情页(不触发光标所在格的快创建) |
| 月视图,「+N」按钮 | 点击 | 既有溢出 Menu(不变) |
| 溢出 Menu 中的条 | 点击 | 开详情页(同条语义),Menu 关闭 |
| 周视图,hour 行空格 | 左键点击 | 开快创建弹窗,start = 该日该整点 |
| 周视图,压缩行(窗外/午休) | 点击 | 无响应(不参与,SRS §5 压缩格约定) |
| 周视图,小时格内的条 | 左键点击 | 开详情页(stopPropagation) |
| 快创建弹窗,标题为空 | 保存 | 前端拦截,不发请求 |
| 弹窗,输入合法,POST 200 + PATCH 200 | 保存 | 关弹窗,reload,条出现 |
| 弹窗,POST 4xx/网络错 | 保存 | 弹窗留,输入保留,弹窗内报错 |
| POST 200,PATCH 非 2xx | 保存 | 关弹窗,页面 banner「已创建但排期失败」,reload |
| 详情页,from=calendar 参数合法 | 点「返回」 | 回 `/p/{key}/calendar?cal-scope=...&cal-filter=...`,视图/锚点(localStorage)+ 筛选(URL)全恢复 |
| 详情页,from=calendar 参数缺省/非法 | 点「返回」 | 回 `/p/{key}/calendar`(缺省筛选);视图/锚点仍由 localStorage 恢复 |
| 详情页,无 from | 点「返回」 | 既有 fallback 看板(0027 不动) |

### 2.6 页面示意(ASCII)

```
月视图(点「12/17」格空白区)              周视图(点周三 14:00 格)
┌──────────────────────────────┐        ┌────┬───日───┬─ ... ───周三───┐
│ < 12月 > [月|周] [今天]  ▼    │        │ 08 │        │               │
├─一─┬─二─┬─三──(12/17)───────┤        │ ...│        │               │
│    │    │ [+]               │        │ 14 │        │ [+] ← 点这里   │
│    │ YPJ-9 ←点条开详情    │        │    │        │ YPJ-9         │
│    │    │                   │        │ 15 │        │               │
└────┴────┴───────────────────┘        └────┴────────┴───────────────┘
        ↓ 开弹窗                                ↓ 开弹窗
┌─ 快创建(预填 12/17 09:00)────────┐
│ 标题 [________________]          │
│ 预估 [3][h ▼]   开始: 12/17 09:00│
│              [取消] [创建]        │
└──────────────────────────────────┘
```

## 3. 开放决策清单(动工前须用户拍板)

- **D1 快创建的 sprint 挂入语义**:看板快创建有 S1/S2m/S3 全链(单 active 直挂/多 active 选/激活确认/新建组)。日历点格场景两案:
  - **方案 a(推荐)**:简化——项目恰有一个 active sprint → 直挂(S1);否则不挂 sprint(留 backlog),日历按日期显示不受影响。理由:日历场景以「排个日期」为主,组归属是用户意图,不代选;全链弹窗三层在日历语境过重。**偏差标注:与看板快创建行为不一致,属有意为之,请复核**。
  - 方案 b:全量复刻看板 S1/S2m/S3 弹窗链(复用 SprintPickDialog/LaunchDialog)。
- **D2 due 铺算契约**:已定走两段式(POST + PATCH startDate,零契约变更)。备选 b = CreateItemRequest 增可选 startDate(additive,单请求原子);若用户偏好 b,后端小改 + api.http 同步。

## 4. 手工测试用例

落档 `docs/testing/manual-cases/2026-12-17-YPJ-414.md`(dev 3001,须 rebuild 含本票镜像):

1. 月视图点条 → 详情页;返回 → 月视图、原锚点月、筛选(设一个负责人筛选后进详情)全恢复。
2. 周视图点 14:00 格 → 弹窗预填 14:00;输入标题+预估 4h 保存 → 条立即出现在 14:00,due = 铺算值,不刷新。
3. 月视图点格 → 预填当天 workdayStart;缺 Estimate 保存 → 预估自动为「中」档,创建成功。
4. 断网/后端停:保存 → 弹窗留、输入保留、报错;恢复后重试成功。
5. 压缩格(把工作窗改 09:00–17:00 后点 20:00 行)→ 无响应。
6. 带筛选进详情,手改 URL 的 cal-filter 为垃圾值 → 返回日历缺省筛选,不白屏。

## 5. 验收(票面三条对应)

- [ ] 详情返回后视图、日期、筛选不变
- [ ] 周视图点 14 点格创建,start=14:00
- [ ] 创建成功无需刷新即出现
