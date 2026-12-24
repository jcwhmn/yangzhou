"use client";

import { Box, Typography } from "@mui/material";
import { type HeaderRow } from "../types";
import { headerBands } from "../utils/headerBands";

/** 多粒度刻度头(YPJ-249 自 page.tsx 原样搬出,零语义变化):月/周/日/时 2–3 行,自上而下粗→细。
 * spec 0418(YPJ-268):各行按刻度边界铺交替灰度底纹(偶段 action.hover),标签在上层。 */
export function TimelineHeader({ headerRows }: { headerRows: HeaderRow[] }) {
  return (
    <>
      {headerRows.map((row) => (
        <Box
          key={row.gran}
          data-testid={`gantt-row-${row.gran}`}
          sx={{
            position: "relative",
            height: 24,
            borderBottom: "1px solid",
            borderColor: "divider",
            bgcolor: "background.default",
          }}
        >
          {headerBands(row.ticks)
            .filter((b) => b.shaded)
            .map((b) => (
              <Box
                key={b.key}
                data-testid={`gantt-band-${row.gran}`}
                sx={{
                  position: "absolute",
                  top: 0,
                  bottom: 0,
                  left: b.left,
                  ...(b.right === null
                    ? { right: 0 }
                    : { width: b.right - b.left }),
                  bgcolor: "action.hover",
                  pointerEvents: "none",
                }}
              />
            ))}
          {row.ticks
            .filter((tk) => tk.label)
            .map((tk) => (
              <Typography
                key={tk.key}
                variant="caption"
                color="text.secondary"
                sx={{
                  position: "absolute",
                  left: tk.x + 4,
                  top: 2,
                  whiteSpace: "nowrap",
                }}
              >
                {tk.label}
              </Typography>
            ))}
        </Box>
      ))}
    </>
  );
}
