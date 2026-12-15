"use client";

// YPJ-412(spec 0298 §2.3):右侧未排期抽屉(SRS §4.4)。本期只读(拖入归 415)。
// N = 全量口径计数(SRS §3.9,与甘特未排期组一致),不受网格筛选影响。
import { Avatar, Box, Button, Drawer, Typography } from "@mui/material";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { initialOf } from "../utils/filters";
import type { CalendarRow } from "../utils/monthGrid";

export function UnscheduledDrawer({
  open,
  rows,
  onClose,
}: {
  open: boolean;
  rows: CalendarRow[];
  onClose: () => void;
}) {
  return (
    <Drawer
      anchor="right"
      open={open}
      onClose={onClose}
      data-testid="calendar-unscheduled-drawer"
    >
      <Box sx={{ width: 320, p: 2 }} role="presentation">
        <Box
          sx={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            mb: 1,
          }}
        >
          <Typography
            variant="subtitle1"
            data-testid="calendar-unscheduled-title"
          >
            {t.calendar.unscheduled(rows.length)}
          </Typography>
          <Button
            size="small"
            onClick={onClose}
            data-testid="calendar-unscheduled-close"
          >
            {t.calendar.drawerClose}
          </Button>
        </Box>
        {rows.length === 0 && (
          <Typography variant="body2" color="text.secondary">
            {t.calendar.drawerEmpty}
          </Typography>
        )}
        {rows.map((r) => (
          <Box
            key={r.itemId}
            data-testid="calendar-unscheduled-row"
            sx={{
              display: "flex",
              alignItems: "center",
              gap: 1,
              py: 0.5,
              borderBottom: 1,
              borderColor: "divider",
            }}
          >
            <Typography variant="caption" sx={{ minWidth: 72 }} noWrap>
              {r.number}
            </Typography>
            <Typography variant="body2" noWrap sx={{ flex: 1 }} title={r.title}>
              {r.title}
            </Typography>
            {r.assigneeName && (
              <Avatar sx={{ width: 20, height: 20, fontSize: tokens.font.xs }}>
                {initialOf(r.assigneeName)}
              </Avatar>
            )}
          </Box>
        ))}
      </Box>
    </Drawer>
  );
}
