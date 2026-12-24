"use client";

import { Box } from "@mui/material";

/** YPJ-210(spec 0412):基线灰虚线描边框(sprint 开始时定格计划,叠在计划条下对照漂移)。 */
export function BaselineBar({
  number,
  left,
  width,
}: {
  number: string;
  left: number;
  width: number;
}) {
  return (
    <Box
      data-testid={`gantt-baseline-${number}`}
      sx={{
        position: "absolute",
        left,
        width: Math.max(width, 3),
        top: 4,
        height: 14,
        border: "1px dashed",
        borderColor: "text.disabled",
        borderRadius: 1,
        pointerEvents: "none",
        zIndex: 0,
      }}
    />
  );
}
