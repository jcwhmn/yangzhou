"use client";

// YPJ-410(spec 0295 §2.3):月格渲染。纯展示 —— 数据归一在 utils/monthGrid.ts,取数在 hooks。
// YPJ-412(spec 0298 §2.3):条色 = statusTint(spec 0165 真相源);条尾负责人首字母。
import { useState } from "react";
import { Avatar, Box, Button, Menu, MenuItem, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import {
  buildMonthGrid,
  cellLayout,
  dayKey,
  placeRows,
  type CalendarRow,
} from "../utils/monthGrid";
import { initialOf } from "../utils/filters";
import { memberColor } from "@/lib/memberAvatar";
import { statusTint } from "../../gantt/statusTint";
import type { DayMarker } from "../utils/markers";
import CalendarFlags from "./CalendarFlags";

export function MonthGrid({
  year,
  month,
  rows,
  tiers,
  weekStartDay = 1,
  // YPJ-516(spec 0302 §2.1):拖拽。条 draggable 上报源;格许可 drop + 高亮。
  dragActive = false,
  onDragStartRow,
  onDragEnd,
  onDropCell,
  // YPJ-413(spec 0303):标记层
  markers,
  bandDays,
  projectKey,
}: {
  year: number;
  month: number;
  rows: CalendarRow[];
  tiers?: { map: Map<string, number>; count: number };
  /** 项目周起始日(YPJ-411 落地后消费,SRS §4.2;缺省周一) */
  weekStartDay?: number;
  dragActive?: boolean;
  onDragStartRow?: (row: CalendarRow) => void;
  onDragEnd?: () => void;
  onDropCell?: (day: string) => void;
  /** YPJ-413(spec 0303):按日旗标(dayKey → markers) */
  markers?: Map<string, DayMarker[]>;
  /** YPJ-413(spec 0303):选中 sprint 带底色的日期键并集 */
  bandDays?: Set<string>;
  /** YPJ-413:旗标跳转用 projectKey */
  projectKey: string;
}) {
  const grid = buildMonthGrid(year, month, weekStartDay);
  const placed = placeRows(rows);
  const todayKey = dayKey(new Date());
  // 「+N」弹出的锚点(每格一个 Menu 太重,共用一个)
  const [more, setMore] = useState<{
    anchor: HTMLElement;
    day: string;
    rows: CalendarRow[];
  } | null>(null);
  // 落点高亮(0302 §2.1):拖拽进行中,悬停格 data-drop-hover
  const [hoverKey, setHoverKey] = useState<string | null>(null);

  return (
    <Box>
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: "repeat(7, 1fr)",
          borderTop: 1,
          borderLeft: 1,
          borderColor: "divider",
        }}
      >
        {t.calendar.weekdays.map((d) => (
          <Box
            key={d}
            sx={{
              p: 1,
              borderRight: 1,
              borderBottom: 1,
              borderColor: "divider",
            }}
          >
            <Typography variant="caption" color="text.secondary">
              {d}
            </Typography>
          </Box>
        ))}
        {grid.map((cell) => {
          const key = dayKey(cell.date);
          const { visible, overflow } = cellLayout(placed.get(key) ?? []);
          const dayMarkers = markers?.get(key);
          return (
            <Box
              key={key}
              data-day={key}
              data-out={cell.inMonth ? "0" : "1"}
              data-drop-hover={dragActive && hoverKey === key ? "1" : undefined}
              onDragOver={
                dragActive && onDropCell
                  ? (e) => {
                      e.preventDefault(); // 许可 drop(HTML5 规范必需)
                      setHoverKey(key);
                    }
                  : undefined
              }
              onDragLeave={() => setHoverKey((k) => (k === key ? null : k))}
              onDrop={
                dragActive && onDropCell
                  ? (e) => {
                      e.preventDefault();
                      setHoverKey(null);
                      onDropCell(key);
                    }
                  : undefined
              }
              sx={{
                minHeight: 108,
                p: 0.75,
                borderRight: 1,
                borderBottom: 1,
                borderColor: "divider",
                opacity: cell.inMonth ? 1 : 0.45, // 残日置灰(SRS §5.2)
                bgcolor: key === todayKey ? "action.hover" : undefined, // 今日(SRS §5.9)
                outline: dragActive && hoverKey === key ? 2 : undefined,
                outlineColor: "primary.main",
                outlineOffset: -2,
                // YPJ-413(spec 0303):选中 sprint 带(淡色;今日高亮优先)
                ...(key === todayKey
                  ? {}
                  : bandDays?.has(key)
                    ? { bgcolor: "action.hover" }
                    : {}),
                // YPJ-413:旗标线(左 2px;虚=计划时点,实=已发生;>3 lineOnly 只画线)
                ...(dayMarkers?.length
                  ? {
                      borderLeft: (th) =>
                        `2px ${dayMarkers[0].dashed ? "dashed" : "solid"} ${
                          dayMarkers[0].dashed
                            ? th.palette.primary.main
                            : th.palette.success.main
                        }`,
                    }
                  : {}),
              }}
            >
              <Typography
                variant="caption"
                color="text.secondary"
                fontWeight={key === todayKey ? 700 : 400}
              >
                {cell.date.getDate()}
              </Typography>
              {dayMarkers && dayMarkers.length > 0 && (
                <CalendarFlags markers={dayMarkers} projectKey={projectKey} />
              )}
              {visible.map((row) => {
                const tier = tiers?.map.get(row.statusName) ?? null;
                const tint = statusTint(
                  row.statusType,
                  tier,
                  tiers?.count ?? 0,
                );
                // YPJ-533(spec 0310):条色 = 负责人色(推翻 §5.5 三色承载,用户拍板);无负责人维持状态色
                const barColor = row.assigneeName
                  ? memberColor(row.assigneeName)
                  : (tint ?? "action.selected");
                return (
                  <Link
                    prefetch={false}
                    key={`${row.itemId}-${key}`}
                    href={`/p/${projectKey}/i/${row.number}?from=calendar`}
                    draggable={false}
                    // YPJ-531(对齐甘特 YPJ-220):整条可点进详情;禁锢原生拖拽,
                    // mousedown 落到父条 draggable → 拖入/平移不回归(spec 0302 补)
                    style={{
                      display: "block",
                      marginTop: 4,
                      color: "inherit",
                    }}
                  >
                    <Typography
                      variant="caption"
                      noWrap
                      title={`${row.number} ${row.title}`}
                      draggable={!!onDragStartRow}
                      onDragStart={() => onDragStartRow?.(row)}
                      onDragEnd={onDragEnd}
                      sx={{
                        display: "block",
                        mt: 0.5,
                        px: 0.5,
                        // YPJ-533(spec 0310):条色 = 负责人色(推翻 §5.5,用户拍板);无负责人回退状态色
                        bgcolor: barColor,
                        ...(row.assigneeName ? { color: "#fff" } : {}),
                        borderRadius: 0.5,
                        fontSize: tokens.font.xs,
                        // YPJ-413(spec 0303):overdue 红边框(不覆盖条色语义)
                        ...(row.overdue
                          ? { border: "1px solid", borderColor: "error.main" }
                          : {}),
                        // 可拖提示:抓手光标 + 禁文本选中(拖完不会陷「选择模式」)
                        ...(onDragStartRow
                          ? { cursor: "grab", userSelect: "none" }
                          : {}),
                      }}
                    >
                      {/* YPJ-533:负责人 icon 前置(icon,code,topic 左右排) */}
                      {row.assigneeName && (
                        <Avatar
                          component="span"
                          sx={{
                            width: 16,
                            height: 16,
                            fontSize: tokens.font.xxs,
                            bgcolor: "inherit",
                            mr: 0.5,
                            verticalAlign: "middle",
                          }}
                        >
                          {initialOf(row.assigneeName)}
                        </Avatar>
                      )}
                      {row.overdue ? "⚠ " : ""}
                      {row.number} {row.title}
                    </Typography>
                  </Link>
                );
              })}
              {overflow.length > 0 && (
                <Button
                  size="small"
                  sx={{
                    mt: 0.25,
                    px: 0.5,
                    minWidth: 0,
                    fontSize: tokens.font.xs,
                  }}
                  onClick={(e) =>
                    // 列全(spec 0295 §2.3):可见 3 条 + 溢出,N = 溢出的数量
                    setMore({
                      anchor: e.currentTarget,
                      day: key,
                      rows: [...visible, ...overflow],
                    })
                  }
                >
                  {t.calendar.more(overflow.length)}
                </Button>
              )}
            </Box>
          );
        })}
      </Box>
      <Menu
        open={more !== null}
        anchorEl={more?.anchor ?? null}
        onClose={() => setMore(null)}
      >
        <MenuItem disabled sx={{ opacity: 1 }}>
          <Typography variant="caption" color="text.secondary">
            {more ? `${more.day} · ${t.calendar.moreTitle}` : ""}
          </Typography>
        </MenuItem>
        {(more?.rows ?? []).map((row) => (
          <MenuItem key={row.itemId} onClick={() => setMore(null)}>
            <Link
              prefetch={false}
              href={`/p/${projectKey}/i/${row.number}?from=calendar`}
              style={{ color: "inherit", textDecoration: "none" }}
            >
              {row.number} {row.title}
            </Link>
          </MenuItem>
        ))}
      </Menu>
    </Box>
  );
}
