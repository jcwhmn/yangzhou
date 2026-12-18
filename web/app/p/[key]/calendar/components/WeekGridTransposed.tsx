"use client";

// YPJ-526(spec 0309):周视图转置布局——天=纵轴行、时间=横轴列。
// 占位纯函数(placeWeekBars/buildWeekRows)零改动复用;本组件只换渲染映射:
// 经典 top=rowFrom×28 / left=lane% ↔ 转置 left=minToX(行模型分钟) / top=lane%。
// 行高按车道动态(lanes × 28,spec §6 D2=b);短条编号+截断标题(D1=b);
// 刻度按宽度自适应 12/6/4/2/1h(用户拍板 2/4/6/12h 档)。

import { useEffect, useMemo, useRef, useState } from "react";
import { Avatar, Box, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { dayKey, type CalendarRow } from "../utils/monthGrid";
import {
  HOUR_COL_COMP_W,
  buildHourCols,
  placeWeekBars,
  type WeekRow,
} from "../utils/weekGrid";
import { initialOf } from "../utils/filters";
import { memberColor } from "@/lib/memberAvatar";
import { statusTint } from "../../gantt/statusTint";
import type { DayMarker } from "../utils/markers";
import CalendarFlags from "./CalendarFlags";

/** 转置行高:车道数 × 28px,下限 44(空行仍有可点高度) */
const rowHOf = (lanes: number) => Math.max(44, lanes * 28);

const minuteOf = (d: Date) => d.getHours() * 60 + d.getMinutes();

export function WeekGridTransposed({
  columns,
  weekRows,
  rows,
  tiers,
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
  markers?: Map<string, DayMarker[]>;
  bandDays?: Set<string>;
  projectKey: string;
}) {
  const placed = useMemo(
    () => placeWeekBars(rows, weekRows, columns),
    [rows, weekRows, columns],
  );
  // 时间区实测宽(SSR 缺省 760;ResizeObserver 跟随容器/窗口变化)
  const areaRef = useRef<HTMLDivElement>(null);
  const [areaW, setAreaW] = useState(760);
  useEffect(() => {
    const el = areaRef.current;
    if (!el) return;
    const measure = () => setAreaW(el.clientWidth);
    measure();
    if (typeof ResizeObserver === "undefined") return; // jsdom/旧环境:静态测量兜底
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  const plan = useMemo(() => buildHourCols(weekRows, areaW), [weekRows, areaW]);

  const todayKey = dayKey(new Date());
  const [nowMin, setNowMin] = useState(() => minuteOf(new Date()));
  useEffect(() => {
    const id = setInterval(
      () => setNowMin(minuteOf(new Date())),
      5 * 60 * 1000,
    );
    return () => clearInterval(id);
  }, []);

  // 每日车道数 → 行高(D2=b 动态)
  const laneCount = (key: string) =>
    Math.max(1, ...(placed.get(key) ?? []).map((s) => s.lanes));

  // 落点 x → 小时(压缩列不响应,同经典 SRS §5.4 注 4);越界回 null
  const hourAt = (e: React.DragEvent<HTMLElement>): number | null => {
    const rect = e.currentTarget.getBoundingClientRect();
    const m = plan.xToMin(e.clientX - rect.left);
    const r = weekRows.find(
      (r) => r.kind === "hour" && r.fromMin <= m && m < r.toMin,
    );
    return r ? (r.hour as number) : null;
  };
  const [hoverDay, setHoverDay] = useState<string | null>(null);
  const dropHandlers = (key: string) =>
    dragActive && onDropCell
      ? {
          onDragOver: (e: React.DragEvent<HTMLElement>) => {
            e.preventDefault();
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

  const segLineStyle = (x: number, strong: boolean) => ({
    position: "absolute" as const,
    left: x,
    top: 0,
    bottom: 0,
    width: "1px",
    bgcolor: strong ? "divider" : "action.hover",
  });

  return (
    <Box data-testid="week-grid-transposed">
      {/* 时间刻度表头行 */}
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: "56px 1fr",
          borderTop: 1,
          borderLeft: 1,
          borderColor: "divider",
        }}
      >
        <Box sx={{ borderRight: 1, borderBottom: 1, borderColor: "divider" }} />
        <Box
          ref={areaRef}
          data-testid="week-t-area"
          sx={{
            position: "relative",
            height: 28,
            borderBottom: 1,
            borderColor: "divider",
            overflow: "hidden",
          }}
        >
          {plan.segs.map((s, i) => (
            <Box
              key={i}
              title={
                s.kind === "compressed"
                  ? `${String(Math.floor(s.fromMin / 60)).padStart(2, "0")}:${String(s.fromMin % 60).padStart(2, "0")}–${String(Math.floor(s.toMin / 60)).padStart(2, "0")}:${String(s.toMin % 60).padStart(2, "0")}`
                  : undefined
              }
              sx={{
                position: "absolute",
                left: plan.minToX(s.fromMin),
                width:
                  s.kind === "compressed"
                    ? HOUR_COL_COMP_W
                    : plan.minToX(s.toMin) - plan.minToX(s.fromMin),
                top: 0,
                bottom: 0,
                borderLeft: 1,
                borderColor: "divider",
                bgcolor: s.kind === "compressed" ? "action.hover" : undefined,
              }}
            />
          ))}
          {plan.ticks.map((tick) => (
            <Typography
              key={tick.fromMin}
              variant="caption"
              color="text.secondary"
              sx={{
                position: "absolute",
                left: plan.minToX(tick.fromMin) + 4,
                top: 4,
                fontSize: tokens.font.xxs,
                whiteSpace: "nowrap",
              }}
            >
              {tick.label}
            </Typography>
          ))}
        </Box>
      </Box>
      {/* 日行(纵轴)× 时间区(横轴) */}
      {columns.map((c) => {
        const key = dayKey(c);
        const isToday = key === todayKey;
        const dayMarkers = markers?.get(key);
        const lanes = laneCount(key);
        const rowH = rowHOf(lanes);
        const slotH = rowH / lanes;
        return (
          <Box
            key={key}
            data-week-row={key}
            sx={{
              display: "grid",
              gridTemplateColumns: "56px 1fr",
              borderLeft: 1,
              borderBottom: 1,
              borderColor: "divider",
            }}
          >
            {/* 行头:星期+日号+旗标(0303);今日粗体高亮 */}
            <Box
              data-day={key}
              data-today={isToday ? "1" : "0"}
              sx={{
                p: 0.5,
                borderRight: 1,
                borderColor: "divider",
                bgcolor: isToday ? "action.hover" : undefined,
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
            {/* 时间区 */}
            <Box
              data-day={key}
              data-t-area="1"
              data-drop-hover={dragActive && hoverDay === key ? "1" : undefined}
              {...dropHandlers(key)}
              sx={{
                position: "relative",
                height: rowH,
                bgcolor: isToday
                  ? "action.hover"
                  : bandDays?.has(key)
                    ? "action.hover"
                    : undefined,
                outline: dragActive && hoverDay === key ? 2 : undefined,
                outlineColor: "primary.main",
                outlineOffset: -2,
              }}
            >
              {/* 段界/整点淡分割线 */}
              {plan.segs.map((s, i) => (
                <Box
                  key={`sb${i}`}
                  sx={segLineStyle(plan.minToX(s.fromMin), true)}
                />
              ))}
              {plan.segs.map((s, i) =>
                s.kind === "hour" ? (
                  <Box key={`sl${i}`}>
                    {Array.from(
                      { length: Math.ceil((s.toMin - s.fromMin) / 60) - 1 },
                      (_, k) => {
                        const m = s.fromMin + (k + 1) * 60;
                        return (
                          <Box
                            key={k}
                            sx={segLineStyle(plan.minToX(m), false)}
                          />
                        );
                      },
                    )}
                  </Box>
                ) : null,
              )}
              {/* 条(占位纯函数同源;车道纵向等分) */}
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
                const left = plan.minToX(weekRows[seg.rowFrom].fromMin);
                const width = Math.max(
                  plan.minToX(weekRows[seg.rowTo - 1].toMin) - left,
                  3,
                );
                return (
                  <Box
                    key={`${seg.row.itemId}-${seg.rowFrom}`}
                    data-seg
                    sx={{
                      position: "absolute",
                      left,
                      width,
                      top: seg.lane * slotH + 1,
                      height: slotH - 2,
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
                        ...(seg.row.overdue
                          ? { border: "1px solid", borderColor: "error.main" }
                          : {}),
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
                          noWrap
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
              {/* 当前时刻竖线(仅今日行) */}
              {isToday && (
                <Box
                  data-testid="calendar-now-line"
                  sx={{
                    position: "absolute",
                    left: plan.minToX(nowMin),
                    top: 0,
                    bottom: 0,
                    width: 2,
                    bgcolor: tokens.today,
                    pointerEvents: "none",
                  }}
                />
              )}
            </Box>
          </Box>
        );
      })}
    </Box>
  );
}
