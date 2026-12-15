"use client";

// YPJ-410(spec 0295):Calendar S1 —— 单项目月视图只读。零后端改动,数据源 = 甘特同源。
// YPJ-412(spec 0298):顶栏筛选(范围/负责人/状态)+ 状态三色 + 未排期抽屉。
// YPJ-411(spec 0299 §2.2):月/周视图切换 + 周导航 + 位置记忆(视图模式 + 锚点日期存 localStorage,
// 全局键,gantt ppd 同款;坏值静默缺省);月视图横轴消费项目周起始日(SRS §4.2)。
// 筛选持久化 = localStorage yz.calendar.filter.{key}(看板 0168 同款模式;URL 化归 414,SRS §4.5)。
import {
  Box,
  Button,
  MenuItem,
  Select,
  Stack,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from "@mui/material";
import { useParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { PageShell } from "@/components/PageShell";
import { t } from "@/lib/texts";
import useCalendarData, { type ScopeSel } from "./hooks/useCalendarData";
import { MonthGrid } from "./components/MonthGrid";
import { WeekGrid } from "./components/WeekGrid";
import { FilterBar } from "./components/FilterBar";
import { UnscheduledDrawer } from "./components/UnscheduledDrawer";
import { applyCalendarFilters, type CalendarFilter } from "./utils/filters";
import {
  buildWeekColumns,
  buildWeekRows,
  normalizeWeekStartDay,
} from "./utils/weekGrid";
import { dayKey, dayStart } from "./utils/monthGrid";

/** 选月/选周下拉窗口:当前往前/往后各 12(固定,不做无限滚动) */
const MONTH_WINDOW = 12;
const WEEK_WINDOW = 12;
/** 位置记忆键(全局,gantt ppd 同款;SRS §4.5) */
const LS_VIEW = "yz.calendar.view";
const LS_ANCHOR = "yz.calendar.anchor";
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
    tiers,
    statuses,
    sprintOpts,
    assigneeOpts,
    proj,
    loading,
    error,
    reload,
  } = useCalendarData(key, scope);

  // 视图模式 + 锚点日期(月/周共用;切换保留选中日期,SRS §4.5)
  const [view, setView] = useState<"month" | "week">("month");
  const [anchor, setAnchor] = useState<Date>(() => dayStart(new Date()));
  // 位置记忆回读(SSR 安全;坏值静默缺省,spec 0299 §2.3)
  useEffect(() => {
    try {
      const v = localStorage.getItem(LS_VIEW);
      if (v === "month" || v === "week") setView(v);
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
    } catch {
      /* 私有模式等:静默 */
    }
  }, [view, anchor]);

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
            />
          ) : (
            <WeekGrid
              columns={weekColumns}
              weekRows={weekRows}
              rows={visibleRows}
              tiers={tiers}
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
        onClose={() => setDrawerOpen(false)}
      />
    </PageShell>
  );
}
