"use client";

import { Chip } from "@mui/material";

/** 「被阻塞」徽标(YPJ-434 单一真相源):全站 5 处共用。
 * 色 = warning(用户 2026-12-12 拍板:红太浓烈,橙中庸);文案统一,避免 4 种写法并存。 */
export const BLOCKED_LABEL = "⛔ 被阻塞";

export function BlockedChip({
  size = "small",
  variant,
  height,
  testId,
}: {
  size?: "small" | "medium";
  variant?: "filled" | "outlined";
  height?: number;
  testId?: string;
}) {
  return (
    <Chip
      data-testid={testId}
      label={BLOCKED_LABEL}
      size={size}
      color="warning"
      variant={variant}
      sx={height ? { height } : undefined}
    />
  );
}
