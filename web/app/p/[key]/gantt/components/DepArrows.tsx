"use client";

import { Box, useTheme } from "@mui/material";

import type { DepArrow } from "../utils/depsGeometry";

/** YPJ-260(spec 0408):FS 依赖箭头覆盖层。
 *  绝对定位铺满行区,`pointer-events: none` 不拦条的点击/hover;箭头几何由 buildArrows 纯函数给出。 */
export default function DepArrows({
  arrows,
  width,
  height,
}: {
  arrows: DepArrow[];
  width: number;
  height: number;
}) {
  const theme = useTheme();
  const color = theme.palette.text.disabled; // 视觉规格:依赖线用弱化文字色(spec 0408 §6 D3)
  if (arrows.length === 0) return null;
  return (
    <Box
      component="svg"
      data-testid="gantt-dep-arrows"
      aria-hidden
      sx={{
        position: "absolute",
        left: 0,
        top: 0,
        width,
        height,
        pointerEvents: "none",
        overflow: "visible",
      }}
    >
      {arrows.map((a) => (
        <g key={a.key} data-testid={`gantt-dep-arrow-${a.key}`}>
          <path
            d={a.path}
            fill="none"
            stroke={color}
            strokeWidth={1}
            strokeLinejoin="round"
          />
          <polygon points={a.head} fill={color} />
        </g>
      ))}
    </Box>
  );
}
