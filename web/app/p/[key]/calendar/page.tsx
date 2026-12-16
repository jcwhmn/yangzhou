"use client";

// YPJ-410(spec 0295):Calendar S1 —— 单项目月视图只读。零后端改动,数据源 = 甘特同源。
// YPJ-412(spec 0298):顶栏筛选(范围/负责人/状态)+ 状态三色 + 未排期抽屉。
// YPJ-411(spec 0299 §2.2):月/周视图切换 + 周导航 + 位置记忆(视图模式 + 锚点日期存 localStorage,
// 全局键,gantt ppd 同款;坏值静默缺省);月视图横轴消费项目周起始日(SRS §4.2)。
// 筛选持久化 = localStorage yz.calendar.filter.{key}(看板 0168 同款模式;URL 化归 414,SRS §4.5)。
import {
  Alert,
  Box,
  Button,
  MenuItem,
  Select,
  Snackbar,
  Stack,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from "@mui/material";
import { useParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { PageShell } from "@/components/PageShell";
import { t } from "@/lib/texts";
import { ApiError, api } from "@/lib/api";
import useCalendarData, { type ScopeSel } from "./hooks/useCalendarData";
import { MonthGrid } from "./components/MonthGrid";
import { WeekGrid } from "./components/WeekGrid";
import { WeekGridTransposed } from "./components/WeekGridTransposed";
import { FilterBar } from "./components/FilterBar";
import { UnscheduledDrawer } from "./components/UnscheduledDrawer";
import { EstimatePromptDialog } from "./components/EstimatePromptDialog";
import { applyCalendarFilters, type CalendarFilter } from "./utils/filters";
import { planDrop } from "./utils/drag";
import type { CalendarRow } from "./utils/monthGrid";
import {
  buildWeekColumns,
  buildWeekRows,
  normalizeWeekStartDay,
} from "./utils/weekGrid";
import { bandDaysOf } from "./utils/markers";
import { dayKey, dayStart } from "./utils/monthGrid";

/** 选月/选周下拉窗口:当前往前/往后各 12(固定,不做无限滚动) */
const MONTH_WINDOW = 12;
const WEEK_WINDOW = 12;
/** 位置记忆键(全局,gantt ppd 同款;SRS §4.5) */
const LS_VIEW = "yz.calendar.view";
const LS_ANCHOR = "yz.calendar.anchor";
/** 周视图布局选项(YPJ-526 spec 0309;D3=a 默认经典) */
const LS_WEEK_LAYOUT = "yz.calendar.weekLayout";
const WEEK_MS = 7 * 24 * 60 * 60 * 1000;

const addDays = (d: Date, n: number) => {
  const x = new Date(d);
  x.setDate(x.getDate() + n);
  return x;
};

export default function CalendarPage() {
  const { key } = useParams<{ key: string }>();
  const [scope, setScope] = useState<ScopeSel>({ board: true, sprintIds: [] });
  const [filter, setFilter] = useState<CalendarFilter>({
    assignees: [],
    statuses: [],
  });
  // 筛选持久化:挂载后回读(SSR 安全,看板 page.tsx 同款)
  useEffect(() => {
    try {
      const raw = localStorage.getItem(`yz.calendar.filter.${key}`);
      if (raw) {
        const saved = JSON.parse(raw) as {
          scope?: ScopeSel;
          filter?: CalendarFilter;
        };
        if (saved.scope)
          setScope({
            board: !!saved.scope.board,
            sprintIds: saved.scope.sprintIds ?? [],
          });
        if (saved.filter)
          setFilter({
            assignees: saved.filter.assignees ?? [],
            statuses: saved.filter.statuses ?? [],
          });
      }
    } catch {
      /* 坏值回缺省 */
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  const changeScope = (s: ScopeSel) => {
    setScope(s);
    localStorage.setItem(
      `yz.calendar.filter.${key}`,
      JSON.stringify({ scope: s, filter }),
    );
  };
  const changeFilter = (f: CalendarFilter) => {
    setFilter(f);
    localStorage.setItem(
      `yz.calendar.filter.${key}`,
      JSON.stringify({ scope, filter: f }),
    );
  };

  const {
    rows,
    unscheduled,
    dueOnly,
    tiers,
    statuses,
    sprintOpts,
    sprints,
    markers,
    assigneeOpts,
    proj,
    loading,
    error,
    reload,
    mutateRowLocal,
    estScales,
    estRequired,
  } = useCalendarData(key, scope);

  // YPJ-516/517(spec 0302 §2.1/§2.2):拖拽源状态(page 持有,不经 dataTransfer——jsdom/e2e 不友好)。
  // kind:move = 网格条整条平移;unscheduled = 抽屉拖入设 start。
  const [drag, setDrag] = useState<{
    kind: "move" | "unscheduled";
    row: CalendarRow;
  } | null>(null);
  // YPJ-518(spec 0302 §2.2):无预估抽屉条拖入 → 暂存落点,弹窗收预估后才 PATCH(拒绝 = 零 PATCH)
  const [estPrompt, setEstPrompt] = useState<{
    row: CalendarRow;
    startDate: string;
  } | null>(null);
  const dragActive = drag !== null;
  // toast(详情页同款双枚:错误/警告)
  const [errToast, setErrToast] = useState<string | null>(null);
  const [warnToast, setWarnToast] = useState<string | null>(null);

  /** PATCH + 乐观更新 + warnings/失败 toast(拖入与弹窗确认共用,0302 §2.2) */
  const applyPatch = async (
    row: CalendarRow,
    patch: {
      startDate: string;
      dueDate?: string;
      // 无预估拖入的弹窗确认:est 与 start 同笔提交(后写者铺 due)
      estimateValue?: string;
      estimateUnit?: string;
    },
  ) => {
    mutateRowLocal(row.itemId, patch); // 乐观移位(时长保持)
    try {
      const res = await api<{ warnings?: string[] }>(
        `/api/items/${row.itemId}`,
        { method: "PATCH", body: JSON.stringify(patch) },
      );
      if (res.warnings?.length) setWarnToast(res.warnings.join("\n"));
      reload(); // 兑服务端真值(铺算/warnings 后果一并刷新)
    } catch (e) {
      reload(); // 回原位(0302 反向操作:reload 取真值)
      setErrToast(
        `${t.calendar.dragFailed}${e instanceof ApiError ? e.message : String(e)}`,
      );
    }
  };

  const onDropCell = (day: string, hour?: number) => {
    const cur = drag;
    setDrag(null);
    if (!cur) return; // 无拖拽源:忽略(0302 §2.3)
    const plan = planDrop(
      cur.kind,
      cur.row,
      day,
      hour ?? null,
      proj?.workdayStart ?? "00:00",
    );
    if (!plan) return; // 无载荷:start 缺失/坏值
    if (plan.kind === "prompt") {
      setEstPrompt({ row: cur.row, startDate: plan.startDate }); // 无预估 → 先收预估
      return;
    }
    void applyPatch(cur.row, plan.patch);
  };

  // 视图模式 + 锚点日期(月/周共用;切换保留选中日期,SRS §4.5)
  const [view, setView] = useState<"month" | "week">("month");
  // 周视图布局(经典/转置;SSR 安全回读,坏值回经典)
  const [weekLayout, setWeekLayout] = useState<"classic" | "transposed">(
    "classic",
  );
  const [anchor, setAnchor] = useState<Date>(() => dayStart(new Date()));
  // 位置记忆回读(SSR 安全;坏值静默缺省,spec 0299 §2.3)
  useEffect(() => {
    try {
      const v = localStorage.getItem(LS_VIEW);
      if (v === "month" || v === "week") setView(v);
      const l = localStorage.getItem(LS_WEEK_LAYOUT);
      if (l === "classic" || l === "transposed") setWeekLayout(l);
      const a = localStorage.getItem(LS_ANCHOR);
      if (a) {
        const [y, m, d] = a.split("-").map(Number);
        if (y && m && d) setAnchor(new Date(y, m - 1, d));
      }
    } catch {
      /* 坏值回缺省 */
    }
  }, []);
  useEffect(() => {
    try {
      localStorage.setItem(LS_VIEW, view);
      localStorage.setItem(LS_ANCHOR, dayKey(anchor));
      localStorage.setItem(LS_WEEK_LAYOUT, weekLayout);
    } catch {
      /* 私有模式等:静默 */
    }
  }, [view, anchor, weekLayout]);

  const [drawerOpen, setDrawerOpen] = useState(false);

  // 月导航:保留选中「日」,目标月天数不足则钳到月末
  const shiftMonth = (delta: number) => {
    const day = anchor.getDate();
    const d = new Date(anchor.getFullYear(), anchor.getMonth() + delta, 1);
    d.setDate(
      Math.min(day, new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate()),
    );
    setAnchor(d);
  };
  const shiftWeek = (delta: number) => setAnchor(addDays(anchor, delta * 7));
  const goToday = () => setAnchor(dayStart(new Date()));

  const monthOptions = useMemo(() => {
    return Array.from({ length: MONTH_WINDOW * 2 + 1 }, (_, i) => {
      const d = new Date(
        anchor.getFullYear(),
        anchor.getMonth() + i - MONTH_WINDOW,
        1,
      );
      return { y: d.getFullYear(), m: d.getMonth() };
    });
  }, [anchor]);

  const weekStartDay = normalizeWeekStartDay(proj?.weekStartDay);
  const weekColumns = useMemo(
    () => buildWeekColumns(anchor, weekStartDay),
    [anchor, weekStartDay],
  );
  const weekRows = useMemo(() => (proj ? buildWeekRows(proj) : []), [proj]);
  // 选周下拉:锚点周 ±12 周(窗口随锚点滑动,同选月口径)
  const weekOptions = useMemo(
    () =>
      Array.from({ length: WEEK_WINDOW * 2 + 1 }, (_, i) =>
        addDays(weekColumns[0], (i - WEEK_WINDOW) * 7),
      ),
    [weekColumns],
  );
  // 选周跳转:保持「周几」不变,整体平移整周数
  const jumpToWeek = (targetWeekStart: Date) => {
    const delta = Math.round(
      (dayStart(targetWeekStart).getTime() -
        dayStart(weekColumns[0]).getTime()) /
        WEEK_MS,
    );
    setAnchor(addDays(anchor, delta * 7));
  };

  const visibleRows = useMemo(
    () => applyCalendarFilters(rows ?? [], filter),
    [rows, filter],
  );

  // YPJ-413(spec 0303):选中 sprint 带 = 视图范围内日期键并集;旗标/带不受筛选(项目级时点)
  const bandDays = useMemo(() => {
    if (view === "month") {
      const from = new Date(anchor.getFullYear(), anchor.getMonth(), 1);
      const to = new Date(anchor.getFullYear(), anchor.getMonth() + 1, 0);
      return bandDaysOf(sprints, scope.sprintIds, from, to);
    }
    return bandDaysOf(sprints, scope.sprintIds, weekColumns[0], weekColumns[6]);
  }, [sprints, scope.sprintIds, view, anchor, weekColumns]);

  return (
    <PageShell>
      <Stack
        direction="row"
        spacing={1}
        alignItems="center"
        sx={{ mb: 1, flexWrap: "wrap" }}
      >
        <ToggleButtonGroup
          size="small"
          exclusive
          value={view}
          onChange={(_, v) => v && setView(v)}
          sx={{ mr: 2 }}
        >
          <ToggleButton value="month">{t.calendar.viewMonth}</ToggleButton>
          <ToggleButton value="week">{t.calendar.viewWeek}</ToggleButton>
        </ToggleButtonGroup>
        {/* 周布局切换(YPJ-526 spec 0309;D3=a 默认经典,仅周视图可见) */}
        {view === "week" && (
          <ToggleButtonGroup
            size="small"
            exclusive
            data-testid="week-layout-toggle"
            value={weekLayout}
            onChange={(_, v) => v && setWeekLayout(v)}
            sx={{ mr: 2 }}
          >
            <ToggleButton value="classic" aria-label="经典布局">
              经典
            </ToggleButton>
            <ToggleButton value="transposed" aria-label="转置布局">
              转置
            </ToggleButton>
          </ToggleButtonGroup>
        )}
        <Typography variant="h5" sx={{ mr: 2 }}>
          {view === "month"
            ? t.calendar.monthTitle(anchor.getFullYear(), anchor.getMonth())
            : t.calendar.weekTitle(weekColumns[0], weekColumns[6])}
        </Typography>
        {view === "month" ? (
          <>
            <Button size="small" onClick={() => shiftMonth(-1)}>
              {t.calendar.prevMonth}
            </Button>
            <Button size="small" onClick={() => shiftMonth(1)}>
              {t.calendar.nextMonth}
            </Button>
          </>
        ) : (
          <>
            <Button size="small" onClick={() => shiftWeek(-1)}>
              {t.calendar.prevWeek}
            </Button>
            <Button size="small" onClick={() => shiftWeek(1)}>
              {t.calendar.nextWeek}
            </Button>
          </>
        )}
        <Button size="small" onClick={goToday}>
          {t.calendar.today}
        </Button>
        {view === "month" ? (
          <Select
            size="small"
            value={`${anchor.getFullYear()}-${anchor.getMonth()}`}
            onChange={(e) => {
              const [y, m] = String(e.target.value).split("-").map(Number);
              const day = Math.min(
                anchor.getDate(),
                new Date(y, m + 1, 0).getDate(),
              );
              setAnchor(new Date(y, m, day));
            }}
            sx={{ minWidth: 140 }}
          >
            {monthOptions.map((o) => (
              <MenuItem key={`${o.y}-${o.m}`} value={`${o.y}-${o.m}`}>
                {t.calendar.monthTitle(o.y, o.m)}
              </MenuItem>
            ))}
          </Select>
        ) : (
          <Select
            size="small"
            value={dayKey(weekColumns[0])}
            onChange={(e) =>
              jumpToWeek(new Date(String(e.target.value).replace(/-/g, "/")))
            }
            sx={{ minWidth: 170 }}
          >
            {weekOptions.map((d) => (
              <MenuItem key={dayKey(d)} value={dayKey(d)}>
                {t.calendar.weekTitle(d, addDays(d, 6))}
              </MenuItem>
            ))}
          </Select>
        )}
      </Stack>

      <Stack
        direction="row"
        spacing={1}
        alignItems="center"
        sx={{ mb: 2, flexWrap: "wrap" }}
      >
        <FilterBar
          scope={scope}
          filter={filter}
          sprintOpts={sprintOpts}
          assigneeOpts={assigneeOpts}
          statuses={statuses}
          onScope={changeScope}
          onFilter={changeFilter}
        />
        <Button
          size="small"
          variant="outlined"
          data-testid="calendar-unscheduled-toggle"
          onClick={() => setDrawerOpen(true)}
        >
          {t.calendar.unscheduledBtn}({unscheduled.length})
        </Button>
      </Stack>

      {loading && (
        <Typography color="text.secondary">{t.calendar.loading}</Typography>
      )}

      {error && (
        <Box>
          <Typography color="error.main">{t.calendar.error}</Typography>
          <Typography variant="caption" color="text.secondary">
            {t.calendar.errorHint}
          </Typography>
          <Box sx={{ mt: 1 }}>
            <Button size="small" variant="outlined" onClick={reload}>
              {t.calendar.retry}
            </Button>
          </Box>
        </Box>
      )}

      {!loading && !error && (
        <>
          {view === "month" ? (
            <MonthGrid
              year={anchor.getFullYear()}
              month={anchor.getMonth()}
              rows={visibleRows}
              tiers={tiers}
              weekStartDay={weekStartDay}
              dragActive={dragActive}
              onDragStartRow={(row) => setDrag({ kind: "move", row })}
              onDragEnd={() => setDrag(null)}
              onDropCell={(day) => onDropCell(day)}
              markers={markers}
              bandDays={bandDays}
              projectKey={key}
            />
          ) : weekLayout === "transposed" ? (
            <WeekGridTransposed
              columns={weekColumns}
              weekRows={weekRows}
              rows={visibleRows}
              tiers={tiers}
              dragActive={dragActive}
              onDragStartRow={(row) => setDrag({ kind: "move", row })}
              onDragEnd={() => setDrag(null)}
              onDropCell={(day, hour) => onDropCell(day, hour)}
              markers={markers}
              bandDays={bandDays}
              projectKey={key}
            />
          ) : (
            <WeekGrid
              columns={weekColumns}
              weekRows={weekRows}
              rows={visibleRows}
              tiers={tiers}
              dragActive={dragActive}
              onDragStartRow={(row) => setDrag({ kind: "move", row })}
              onDragEnd={() => setDrag(null)}
              onDropCell={(day, hour) => onDropCell(day, hour)}
              markers={markers}
              bandDays={bandDays}
              projectKey={key}
            />
          )}
          {visibleRows.length === 0 && (
            <Box sx={{ mt: 2 }}>
              {filter.assignees.length > 0 ||
              filter.statuses.length > 0 ||
              scope.sprintIds.length > 0 ||
              !scope.board ? ( // 筛选无结果 ≠ 本月无任务(SRS §9)
                <>
                  <Typography color="text.secondary">
                    {t.calendar.filteredEmpty}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t.calendar.filteredEmptyHint}
                  </Typography>
                </>
              ) : (
                <>
                  <Typography color="text.secondary">
                    {view === "month" ? t.calendar.empty : t.calendar.emptyWeek}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t.calendar.emptyHint}
                  </Typography>
                </>
              )}
            </Box>
          )}
        </>
      )}

      <UnscheduledDrawer
        open={drawerOpen}
        rows={unscheduled}
        dueOnly={dueOnly}
        projectKey={key}
        onDragStartRow={(row) => setDrag({ kind: "unscheduled", row })}
        onDragEnd={() => setDrag(null)}
        onClose={() => setDrawerOpen(false)}
      />

      <EstimatePromptDialog
        open={estPrompt !== null}
        scales={estScales}
        required={estRequired}
        itemLabel={
          estPrompt ? `${estPrompt.row.number} ${estPrompt.row.title}` : ""
        }
        onCancel={() => setEstPrompt(null)} // 拒绝 = 零 PATCH,条留抽屉(0302 §2.3)
        onConfirm={(value, unit) => {
          const pending = estPrompt;
          setEstPrompt(null);
          if (pending) {
            void applyPatch(pending.row, {
              startDate: pending.startDate,
              estimateValue: value,
              estimateUnit: unit,
            });
          }
        }}
      />

      <Snackbar
        open={errToast !== null}
        autoHideDuration={4000}
        onClose={() => setErrToast(null)}
        anchorOrigin={{ vertical: "top", horizontal: "right" }}
        data-testid="calendar-drag-error"
      >
        <Alert severity="error" onClose={() => setErrToast(null)}>
          {errToast}
        </Alert>
      </Snackbar>
      <Snackbar
        open={warnToast !== null}
        autoHideDuration={8000}
        onClose={() => setWarnToast(null)}
        anchorOrigin={{ vertical: "top", horizontal: "right" }}
        data-testid="calendar-warnings"
      >
        <Alert severity="warning" onClose={() => setWarnToast(null)}>
          <span style={{ whiteSpace: "pre-line" }}>{warnToast}</span>
        </Alert>
      </Snackbar>
    </PageShell>
  );
}
