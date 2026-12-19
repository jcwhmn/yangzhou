"use client";

// YPJ-413(spec 0303):日历旗标 chip(月视图日格 / 周视图列旗行共用)。
// 色点虚/实区分计划时点与已发生;Tooltip 全信息;点击跳管理页(甘特 MilestoneLines 同语义)。
import { Box, Tooltip } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import type { DayMarker } from "../utils/markers";

export default function CalendarFlags({
  markers,
  projectKey,
}: {
  markers: DayMarker[];
  projectKey: string;
}) {
  const overflow = markers.filter((m) => m.lineOnly).length;
  const shown = markers.filter((m) => !m.lineOnly);
  return (
    <Box
      data-testid="calendar-flags"
      sx={{
        display: "flex",
        alignItems: "center",
        gap: 0.25,
        flexWrap: "wrap",
      }}
    >
      {shown.map((m) => (
        <Tooltip
          key={`${m.kind}-${m.id}`}
          title={
            <Box>
              {m.tooltipLines.map((l, i) => (
                <Box key={i}>{l}</Box>
              ))}
            </Box>
          }
        >
          <Box
            component={Link}
            href={`/p/${projectKey}/${m.href}`}
            prefetch={false}
            sx={{
              display: "inline-flex",
              alignItems: "center",
              gap: 0.25,
              px: 0.25,
              borderRadius: 0.5,
              fontSize: tokens.font.xxs,
              color: m.dashed ? "primary.main" : "success.main",
              textDecoration: "none",
              "&:hover": { bgcolor: "action.hover" },
            }}
          >
            <Box
              component="span"
              aria-label={m.dashed ? "marker-planned" : "marker-done"}
              sx={{
                width: 8,
                height: 0,
                borderTop: (th) =>
                  `2px ${m.dashed ? "dashed" : "solid"} ${
                    m.dashed ? th.palette.primary.main : th.palette.success.main
                  }`,
              }}
            />
            {m.name}
          </Box>
        </Tooltip>
      ))}
      {overflow > 0 && (
        <Tooltip
          title={
            <Box>
              {markers.map((m, i) => (
                <Box key={i}>{m.tooltipLines[0]}</Box>
              ))}
            </Box>
          }
        >
          <Box
            sx={{
              px: 0.25,
              fontSize: tokens.font.xxs,
              color: "text.secondary",
            }}
          >
            {t.calendar.markerOverflow(overflow)}
          </Box>
        </Tooltip>
      )}
    </Box>
  );
}
