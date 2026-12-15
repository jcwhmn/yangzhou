"use client";

// YPJ-412(spec 0298 §2.3):顶栏筛选件——范围(看板+Sprint 多选)/负责人/状态,
// 已启用条件 chips + Clear All。持久化归页面(yz.calendar.filter.{key},看板 0168 同款模式)。
import {
  Box,
  Button,
  Checkbox,
  Chip,
  ListItemText,
  MenuItem,
  Select,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";
import type { HTMLAttributes } from "react";
import type { ScopeSel } from "../hooks/useCalendarData";
import type { CalendarFilter } from "../utils/filters";

export type FilterBarProps = {
  scope: ScopeSel;
  filter: CalendarFilter;
  sprintOpts: { groupId: string; name: string }[];
  assigneeOpts: { memberId: string; displayName: string }[];
  statuses: { name: string; statusType: string }[];
  onScope: (s: ScopeSel) => void;
  onFilter: (f: CalendarFilter) => void;
};

export function FilterBar({
  scope,
  filter,
  sprintOpts,
  assigneeOpts,
  statuses,
  onScope,
  onFilter,
}: FilterBarProps) {
  const sprintNames = (ids: string[]) =>
    ids
      .map((id) => sprintOpts.find((o) => o.groupId === id)?.name ?? id)
      .join(", ");
  const memberNames = (names: string[]) => names.join(", ");

  const chips: { kind: string; vals: string }[] = [];
  if (scope.board || scope.sprintIds.length > 0) {
    const parts = [
      ...(scope.board ? [t.calendar.board] : []),
      ...(scope.sprintIds.length > 0 ? [sprintNames(scope.sprintIds)] : []),
    ];
    if (!(scope.board && scope.sprintIds.length === 0)) {
      chips.push({ kind: t.calendar.scope, vals: parts.join(" + ") });
    }
  }
  if (filter.assignees.length > 0) {
    chips.push({
      kind: t.calendar.assignee,
      vals: memberNames(filter.assignees),
    });
  }
  if (filter.statuses.length > 0) {
    chips.push({ kind: t.calendar.status, vals: filter.statuses.join(", ") });
  }

  const clearAll = () => {
    onScope({ board: true, sprintIds: [] });
    onFilter({ assignees: [], statuses: [] });
  };

  return (
    <Box
      data-testid="calendar-filterbar"
      sx={{ display: "flex", alignItems: "center", gap: 1, flexWrap: "wrap" }}
    >
      <Select
        multiple
        size="small"
        displayEmpty
        SelectDisplayProps={
          { "data-testid": "calendar-scope" } as HTMLAttributes<HTMLDivElement>
        }
        value={[...(scope.board ? ["__board__"] : []), ...scope.sprintIds]}
        onChange={(e) => {
          const v = e.target.value as string[];
          onScope({
            board: v.includes("__board__"),
            sprintIds: v.filter((x) => x !== "__board__"),
          });
        }}
        renderValue={() => t.calendar.scope}
        sx={{ minWidth: 96 }}
      >
        <MenuItem value="__board__" data-testid="calendar-scope-board">
          <Checkbox checked={scope.board} />
          <ListItemText primary={t.calendar.board} />
        </MenuItem>
        {sprintOpts.map((o) => (
          <MenuItem key={o.groupId} value={o.groupId}>
            <Checkbox checked={scope.sprintIds.includes(o.groupId)} />
            <ListItemText primary={o.name} />
          </MenuItem>
        ))}
      </Select>

      <Select
        multiple
        size="small"
        displayEmpty
        SelectDisplayProps={
          {
            "data-testid": "calendar-assignee",
          } as HTMLAttributes<HTMLDivElement>
        }
        value={filter.assignees}
        onChange={(e) =>
          onFilter({ ...filter, assignees: e.target.value as string[] })
        }
        renderValue={() => t.calendar.assignee}
        sx={{ minWidth: 96 }}
      >
        {assigneeOpts.map((m) => (
          <MenuItem key={m.memberId} value={m.displayName}>
            <Checkbox checked={filter.assignees.includes(m.displayName)} />
            <ListItemText primary={m.displayName} />
          </MenuItem>
        ))}
      </Select>

      <Select
        multiple
        size="small"
        displayEmpty
        SelectDisplayProps={
          { "data-testid": "calendar-status" } as HTMLAttributes<HTMLDivElement>
        }
        value={filter.statuses}
        onChange={(e) =>
          onFilter({ ...filter, statuses: e.target.value as string[] })
        }
        renderValue={() => t.calendar.status}
        sx={{ minWidth: 96 }}
      >
        {statuses.map((s) => (
          <MenuItem key={s.name} value={s.name}>
            <Checkbox checked={filter.statuses.includes(s.name)} />
            <ListItemText primary={s.name} />
          </MenuItem>
        ))}
      </Select>

      {chips.map((c) => (
        <Chip
          key={`${c.kind}-${c.vals}`}
          size="small"
          label={t.calendar.filterChip(c.kind, c.vals)}
          data-testid="calendar-filter-chip"
        />
      ))}

      {chips.length > 0 && (
        <Button
          size="small"
          onClick={clearAll}
          data-testid="calendar-clear-all"
        >
          {t.calendar.clearAll}
        </Button>
      )}
      {chips.length === 0 && (
        <Typography variant="caption" color="text.secondary">
          {t.calendar.filterChip(t.calendar.scope, t.calendar.board)}
        </Typography>
      )}
    </Box>
  );
}
