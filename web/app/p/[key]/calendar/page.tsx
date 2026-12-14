"use client";

// YPJ-410(spec 0295):Calendar S1 —— 单项目月视图只读。零后端改动,数据源 = 甘特同源。
import {
  Box,
  Button,
  MenuItem,
  Select,
  Stack,
  Typography,
} from "@mui/material";
import { useParams } from "next/navigation";
import { useMemo, useState } from "react";
import { PageShell } from "@/components/PageShell";
import { t } from "@/lib/texts";
import useCalendarData from "./hooks/useCalendarData";
import { MonthGrid } from "./components/MonthGrid";

/** 选月下拉窗口:当前月往前/往后各 12 个月(固定,不做无限滚动) */
const MONTH_WINDOW = 12;

export default function CalendarPage() {
  const { key } = useParams<{ key: string }>();
  const { rows, loading, error, reload } = useCalendarData(key);
  const now = new Date();
  const [cursor, setCursor] = useState({
    y: now.getFullYear(),
    m: now.getMonth(),
  });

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

  return (
    <PageShell>
      <Stack direction="row" spacing={1} alignItems="center" sx={{ mb: 2 }}>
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
          <MonthGrid year={cursor.y} month={cursor.m} rows={rows ?? []} />
          {(rows ?? []).length === 0 && (
            <Box sx={{ mt: 2 }}>
              <Typography color="text.secondary">{t.calendar.empty}</Typography>
              <Typography variant="caption" color="text.secondary">
                {t.calendar.emptyHint}
              </Typography>
            </Box>
          )}
        </>
      )}
    </PageShell>
  );
}
