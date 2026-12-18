"use client";

// YPJ-411(spec 0299 §2.2):周视图渲染。纯展示 —— 行模型/占位在 utils/weekGrid.ts。
// 条色同月视图(statusTint 三色,SRS §5.5);今日列高亮 + 当前时刻线仅今日列(SRS §5.9;
// 刷新粒度 = 进视图 + 每 5 分钟,SRS §12 D5 实现定口径)。
import { useEffect, useMemo, useState } from "react";
import { Avatar, Box, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { dayKey, type CalendarRow } from "../utils/monthGrid";
import { placeWeekBars, type WeekRow } from "../utils/weekGrid";
import { initialOf } from "../utils/filters";
import { memberColor } from "@/lib/memberAvatar";
import { statusTint } from "../../gantt/statusTint";
import type { DayMarker } from "../utils/markers";
import CalendarFlags from "./CalendarFlags";

/** 每行固定高(px):小时格与压缩格同高(SRS §5.4.4 压缩格占位高度 = 小格) */
export const WEEK_ROW_H = 28;
const GUTTER_W = 56;

const minuteOf = (d: Date) => d.getHours() * 60 + d.getMinutes();

const hourLabel = (h: number) => `${String(h).padStart(2, "0")}:00`;

const rowLabel = (r: WeekRow) =>
  r.kind === "hour"
    ? hourLabel(r.hour as number)
    : r.kind === "break"
      ? t.calendar.compBreak
      : r.kind === "outside-start"
        ? t.calendar.compStart
        : t.calendar.compEnd;

export function WeekGrid({
  columns,
  weekRows,
  rows,
  tiers,
  // YPJ-516(spec 0302 §2.1):拖拽。条段任一段可拖(取行数据非段);落点按 y 定位小时行。
  dragActive = false,
  onDragStartRow,
  onDragEnd,
  onDropCell,
  markers,
  bandDays,
  projectKey,
}: {
  columns: Date[];
  weekRows: WeekRow[];
  rows: CalendarRow[];
  tiers?: { map: Map<string, number>; count: number };
  dragActive?: boolean;
  onDragStartRow?: (row: CalendarRow) => void;
  onDragEnd?: () => void;
  onDropCell?: (day: string, hour: number) => void;
  /** YPJ-413(spec 0303):按日旗标 */
  markers?: Map<string, DayMarker[]>;
  /** YPJ-413(spec 0303):选中 sprint 带底色日期键并集 */
  bandDays?: Set<string>;
  projectKey: string;
}) {
  const placed = useMemo(
    () => placeWeekBars(rows, weekRows, columns),
    [rows, weekRows, columns],
  );
  const todayKey = dayKey(new Date());
  const [nowMin, setNowMin] = useState(() => minuteOf(new Date()));
  useEffect(() => {
    const id = setInterval(
      () => setNowMin(minuteOf(new Date())),
      5 * 60 * 1000,
    );
    return () => clearInterval(id);
  }, []);
  // 当前时刻 → 纵轴 y:行内按分钟比例;压缩行按其代表的原区间比例,保持单调
  const nowTop = useMemo(() => {
    const m = Math.max(0, Math.min(1439, nowMin));
    const idx = weekRows.findIndex((r) => r.fromMin <= m && m < r.toMin);
    if (idx === -1) return null;
    const r = weekRows[idx];
    return (idx + (m - r.fromMin) / (r.toMin - r.fromMin)) * WEEK_ROW_H;
  }, [nowMin, weekRows]);

  const total = weekRows.length * WEEK_ROW_H;
  // 落点高亮(0302 §2.1):拖拽进行中,悬停列 data-drop-hover
  const [hoverDay, setHoverDay] = useState<string | null>(null);
  // 落点 y → 小时行(压缩格不响应,SRS §5.4 注 4);越界回 null
  const hourAt = (e: React.DragEvent<HTMLElement>): number | null => {
    const rect = e.currentTarget.getBoundingClientRect();
    const idx = Math.floor((e.clientY - rect.top) / WEEK_ROW_H);
    const r = weekRows[idx];
    return r && r.kind === "hour" ? (r.hour as number) : null;
  };
  const dropHandlers = (key: string) =>
    dragActive && onDropCell
      ? {
          onDragOver: (e: React.DragEvent<HTMLElement>) => {
            e.preventDefault(); // 许可 drop(HTML5 规范必需)
            setHoverDay(key);
          },
          onDragLeave: () => setHoverDay((d) => (d === key ? null : d)),
          onDrop: (e: React.DragEvent<HTMLElement>) => {
            e.preventDefault();
            setHoverDay(null);
            const hour = hourAt(e);
            if (hour !== null) onDropCell(key, hour);
          },
        }
      : {};

  return (
    <Box data-testid="week-grid">
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: `${GUTTER_W}px repeat(7, 1fr)`,
          borderTop: 1,
          borderLeft: 1,
          borderColor: "divider",
        }}
      >
        <Box sx={{ borderRight: 1, borderBottom: 1, borderColor: "divider" }} />
        {columns.map((c) => {
          const key = dayKey(c);
          const isToday = key === todayKey;
          const dayMarkers = markers?.get(key);
          return (
            <Box
              key={key}
              data-day={key}
              data-today={isToday ? "1" : "0"}
              sx={{
                p: 0.5,
                textAlign: "center",
                borderRight: 1,
                borderBottom: 1,
                borderColor: "divider",
                bgcolor: isToday ? "action.hover" : undefined, // 今日列高亮(SRS §5.9)
                // YPJ-413(spec 0303):旗标线(列头左 2px,虚/实)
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
                fontWeight={isToday ? 700 : 400}
              >
                {t.calendar.weekdays[(c.getDay() + 6) % 7]} {c.getDate()}
              </Typography>
              {dayMarkers && dayMarkers.length > 0 && (
                <CalendarFlags markers={dayMarkers} projectKey={projectKey} />
              )}
            </Box>
          );
        })}
      </Box>
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: `${GUTTER_W}px repeat(7, 1fr)`,
          borderLeft: 1,
          borderBottom: 1,
          borderColor: "divider",
        }}
      >
        <Box sx={{ borderRight: 1, borderColor: "divider" }}>
          {weekRows.map((r, i) => (
            <Box
              key={i}
              data-row-kind={r.kind}
              data-row-hour={r.hour ?? undefined}
              sx={{
                height: WEEK_ROW_H,
                borderBottom:
                  i < weekRows.length - 1 ? (r.kind === "hour" ? 1 : 0) : 0,
                borderColor: "divider",
                display: "flex",
                alignItems: "center",
                px: 0.5,
              }}
            >
              <Typography
                variant="caption"
                color={r.kind === "hour" ? "text.secondary" : "text.disabled"}
                sx={{
                  fontSize: tokens.font.xxs,
                  fontStyle: r.kind === "hour" ? "normal" : "italic",
                }}
              >
                {rowLabel(r)}
              </Typography>
            </Box>
          ))}
        </Box>
        {columns.map((c) => {
          const key = dayKey(c);
          const isToday = key === todayKey;
          return (
            <Box
              key={key}
              data-day={key}
              data-drop-hover={dragActive && hoverDay === key ? "1" : undefined}
              {...dropHandlers(key)}
              sx={{
                position: "relative",
                height: total,
                borderRight: 1,
                borderColor: "divider",
                bgcolor: isToday ? "action.hover" : undefined,
                outline: dragActive && hoverDay === key ? 2 : undefined,
                outlineColor: "primary.main",
                outlineOffset: -2,
                // YPJ-413(spec 0303):选中 sprint 带淡色(列;今日高亮优先)
                ...(isToday
                  ? {}
                  : bandDays?.has(key)
                    ? { bgcolor: "action.hover" }
                    : {}),
              }}
            >
              {weekRows.map((_, i) => (
                <Box
                  key={i}
                  sx={{
                    position: "absolute",
                    left: 0,
                    right: 0,
                    top: (i + 1) * WEEK_ROW_H - 1,
                    // MUI sx 天坑：dimension 数字 ≤1 输出百分比（height:1 → 100%，实测把网格染成整片 divider 色）
                    height: "1px",
                    bgcolor: "divider",
                  }}
                />
              ))}
              {(placed.get(key) ?? []).map((seg) => {
                const tint = statusTint(
                  seg.row.statusType ?? null,
                  tiers?.map.get(seg.row.statusName) ?? null,
                  tiers?.count ?? 0,
                );
                // YPJ-533(spec 0310):条色 = 负责人色(推翻 §5.5,用户拍板);无负责人维持状态色
                const barColor = seg.row.assigneeName
                  ? memberColor(seg.row.assigneeName)
                  : (tint ?? "action.selected");
                return (
                  <Box
                    key={`${seg.row.itemId}-${seg.rowFrom}`}
                    data-seg
                    sx={{
                      position: "absolute",
                      top: seg.rowFrom * WEEK_ROW_H + 1,
                      height: (seg.rowTo - seg.rowFrom) * WEEK_ROW_H - 2,
                      left: `${(seg.lane / seg.lanes) * 100}%`,
                      width: `${(1 / seg.lanes) * 100}%`,
                      px: 0.25,
                    }}
                  >
                    <Box
                      draggable={!!onDragStartRow}
                      onDragStart={() => onDragStartRow?.(seg.row)}
                      onDragEnd={onDragEnd}
                      sx={{
                        height: "100%",
                        bgcolor: barColor,
                        ...(seg.row.assigneeName ? { color: "#fff" } : {}),
                        borderRadius: 0.5,
                        px: 0.5,
                        gap: 0.25,
                        overflow: "hidden",
                        display: "flex",
                        alignItems: "center",
                        // YPJ-413(spec 0303):overdue 红边框(不覆盖三色)
                        ...(seg.row.overdue
                          ? { border: "1px solid", borderColor: "error.main" }
                          : {}),
                        // 可拖提示:抓手光标 + 禁文本选中
                        ...(onDragStartRow
                          ? { cursor: "grab", userSelect: "none" }
                          : {}),
                      }}
                    >
                      <Link
                        prefetch={false}
                        href={`/p/${projectKey}/i/${seg.row.number}?from=calendar`}
                        draggable={false}
                        style={{
                          display: "flex",
                          alignItems: "center",
                          gap: 4,
                          minWidth: 0,
                          flex: 1,
                          color: "inherit",
                        }}
                      >
                        {/* YPJ-533:负责人 icon 前置(icon,code,topic 左右排) */}
                        {seg.row.assigneeName && (
                          <Avatar
                            component="span"
                            sx={{
                              width: 16,
                              height: 16,
                              fontSize: tokens.font.xxs,
                              bgcolor: "inherit",
                              flexShrink: 0,
                            }}
                          >
                            {initialOf(seg.row.assigneeName)}
                          </Avatar>
                        )}
                        <Typography
                          variant="caption"
                          // YPJ-507 用户需求:条上编号/标题换行显示;单格条高度不足仍单行,跨格条两行截断
                          noWrap={seg.rowTo - seg.rowFrom < 2}
                          {...(seg.rowTo - seg.rowFrom >= 2
                            ? {
                                display: "-webkit-box",
                                WebkitBoxOrient: "vertical",
                                WebkitLineClamp: 2,
                                overflow: "hidden",
                              }
                            : {})}
                          title={`${seg.row.overdue ? "⚠ " : ""}${seg.row.number} ${seg.row.title}`}
                          sx={{
                            fontSize: tokens.font.xs,
                            overflow: "hidden",
                            flex: 1,
                            minWidth: 0,
                          }}
                        >
                          {seg.row.overdue ? "⚠ " : ""}
                          {seg.row.number} {seg.row.title}
                        </Typography>
                      </Link>
                    </Box>
                  </Box>
                );
              })}
              {isToday && nowTop !== null && (
                <Box
                  data-testid="calendar-now-line"
                  sx={{
                    position: "absolute",
                    left: 0,
                    right: 0,
                    top: nowTop,
                    height: 2,
                    bgcolor: tokens.today,
                    pointerEvents: "none",
                  }}
                />
              )}
            </Box>
          );
        })}
      </Box>
    </Box>
  );
}
