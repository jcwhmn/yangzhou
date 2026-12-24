"use client";

import { Box } from "@mui/material";
import { rem, tokens } from "@/lib/tokens";
import { t } from "@/lib/texts";
import { type GanttRow } from "../types";
import { ProgressOverlay } from "./ProgressOverlay";

/** 计划条/里程碑菱形/计划层圆点(YPJ-249 自 page.tsx 原样搬出,零语义变化;黄覆盖段拆 ProgressOverlay)
 * YPJ-209(spec 0404):preview 三参 = 拖拽中的乐观几何(像素偏移 + 浮显日期文案),非拖拽时全 0/null。 */
export function PlanBar({
  r,
  visible,
  isFinal,
  left,
  width,
  planIsBar,
  dueOnly,
  caseNo,
  fillW,
  preview = { left: 0, width: 0, label: null },
  critical = false,
}: {
  r: GanttRow;
  visible: boolean;
  isFinal: boolean;
  left: number;
  width: number;
  planIsBar: boolean;
  dueOnly: boolean;
  caseNo: number;
  fillW: number;
  /** YPJ-211(spec 0415):关键路径节点——红描边 + 「关键」标记(仅自有行条/点;汇总条不传) */
  critical?: boolean;
  /** YPJ-209:拖拽中几何覆盖(条身平移只移 left;拉伸动 left/width 一卪端) */
  preview?: { left: number; width: number; label: string | null };
}) {
  const barW = Math.max(width + preview.width, 3);
  return (
    <Box
      data-final={isFinal ? "" : undefined}
      data-testid={`gantt-bar-${r.number}`}
      sx={{
        position: "absolute",
        left: left + preview.left,
        width: barW,
        top: 5,
        display: visible ? "block" : "none",
        ...(critical
          ? {
              outline: "2px solid",
              outlineColor: "error.main",
              outlineOffset: 1,
            }
          : {}),
      }}
    >
      {critical && visible && (
        <Box
          data-testid={`gantt-critical-${r.number}`}
          sx={{
            position: "absolute",
            top: -14,
            left: 0,
            px: 0.5,
            borderRadius: 0.5,
            bgcolor: "error.main",
            color: "common.white",
            fontSize: rem(tokens.font.xxs),
            lineHeight: 1.4,
            whiteSpace: "nowrap",
            zIndex: 2,
          }}
        >
          {t.gantt.criticalBadge}
        </Box>
      )}
      {preview.label && (
        <Box
          data-testid={`gantt-drag-preview-${r.number}`}
          sx={{
            position: "absolute",
            bottom: "100%",
            left: 0,
            mb: 0.5,
            px: 0.75,
            py: 0.25,
            borderRadius: 1,
            bgcolor: "background.paper",
            border: "1px solid",
            borderColor: "divider",
            fontSize: rem(tokens.font.sm),
            whiteSpace: "nowrap",
            zIndex: 3,
          }}
        >
          {preview.label}
        </Box>
      )}
      {planIsBar ? (
        <Box
          sx={{
            position: "relative",
            height: 12,
            borderRadius: 1,
            bgcolor: r.overdue ? "error.main" : "primary.main",
            opacity: 0.85,
          }}
        >
          {fillW > 0 && (
            <ProgressOverlay fillW={fillW} width={barW} number={r.number} />
          )}
        </Box>
      ) : dueOnly ? (
        <Box
          sx={{
            width: 12,
            height: 12,
            transform: "rotate(45deg)",
            bgcolor: r.overdue ? "error.main" : "warning.main",
            opacity: 1,
            mx: "auto",
          }}
        />
      ) : (
        // spec 0151 五:case1/3 计划层圆点——位置=group 开始(case1 未开始)/ start 或依赖锚(case3)
        <Box
          data-testid={`gantt-${caseNo === 1 ? "grouppoint" : r.anchorDate && r.startDate === null ? "anchor" : "plandot"}-${r.number}`}
          sx={{
            width: 3,
            height: 12,
            borderRadius: 1,
            bgcolor: "primary.main",
          }}
        />
      )}
    </Box>
  );
}
