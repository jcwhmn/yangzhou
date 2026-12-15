"use client";

// YPJ-410(spec 0295):Calendar S1 —— 单项目月视图只读。零后端改动,数据源 = 甘特同源。
// YPJ-412(spec 0298):顶栏筛选(范围/负责人/状态)+ 状态三色 + 未排期抽屉。
// 筛选持久化 = localStorage yz.calendar.filter.{key}(看板 0168 同款模式;URL 化归 414,SRS §4.5)。
import {
  Box,
  Button,
  MenuItem,
  Select,
  Stack,
  Typography,
} from "@mui/material";
import { useParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { PageShell } from "@/components/PageShell";
import { t } from "@/lib/texts";
import useCalendarData, { type ScopeSel } from "./hooks/useCalendarData";
import { MonthGrid } from "./components/MonthGrid";
import { FilterBar } from "./components/FilterBar";
import { UnscheduledDrawer } from "./components/UnscheduledDrawer";
import { applyCalendarFilters, type CalendarFilter } from "./utils/filters";

/** 选月下拉窗口:当前月往前/往后各 12 个月(固定,不做无限滚动) */
const MONTH_WINDOW = 12;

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
    loading,
    error,
    reload,
  } = useCalendarData(key, scope);

  const now = new Date();
  const [cursor, setCursor] = useState({
    y: now.getFullYear(),
    m: now.getMonth(),
  });
  const [drawerOpen, setDrawerOpen] = useState(false);

  const shift = (delta: number) => {
    const d = new Date(cursor.y, cursor.m + delta, 1);
    setCursor({ y: d.getFullYear(), m: d.getMonth() });
  };
  const goToday = () => {
    const d = new Date();
    setCursor({ y: d.getFullYear(), m: d.getMonth() });
  };

  const monthOptions = useMemo(() => {
    const base = new Date(cursor.y, cursor.m, 1);
    return Array.from({ length: MONTH_WINDOW * 2 + 1 }, (_, i) => {
      const d = new Date(
        base.getFullYear(),
        base.getMonth() + i - MONTH_WINDOW,
        1,
      );
      return { y: d.getFullYear(), m: d.getMonth() };
    });
  }, [cursor.y, cursor.m]);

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
        <Typography variant="h5" sx={{ mr: 2 }}>
          {t.calendar.monthTitle(cursor.y, cursor.m)}
        </Typography>
        <Button size="small" onClick={() => shift(-1)}>
          {t.calendar.prevMonth}
        </Button>
        <Button size="small" onClick={() => shift(1)}>
          {t.calendar.nextMonth}
        </Button>
        <Button size="small" onClick={goToday}>
          {t.calendar.today}
        </Button>
        <Select
          size="small"
          value={`${cursor.y}-${cursor.m}`}
          onChange={(e) => {
            const [y, m] = String(e.target.value).split("-");
            setCursor({ y: Number(y), m: Number(m) });
          }}
          sx={{ minWidth: 140 }}
        >
          {monthOptions.map((o) => (
            <MenuItem key={`${o.y}-${o.m}`} value={`${o.y}-${o.m}`}>
              {t.calendar.monthTitle(o.y, o.m)}
            </MenuItem>
          ))}
        </Select>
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
          <MonthGrid
            year={cursor.y}
            month={cursor.m}
            rows={visibleRows}
            tiers={tiers}
          />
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
                    {t.calendar.empty}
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
