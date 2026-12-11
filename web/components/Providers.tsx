"use client";

import { useEffect } from "react";
import { AppRouterCacheProvider } from "@mui/material-nextjs/v15-appRouter";
import { ThemeProvider, createTheme } from "@mui/material";
import { rem, tokens } from "@/lib/tokens";

// theme 基线(spec 0017):令牌在 web/lib/tokens.ts;此处只做组装。
// 层次 = 平面 + 细分割线 + 卡片描边,不用重阴影;输入框全局 outlined(反转 V11-Q3 的 standard,下划线全灭)。
const theme = createTheme({
  spacing: tokens.spacing,
  shape: { borderRadius: tokens.radius },
  palette: {
    text: { primary: tokens.text },
    background: { default: tokens.bg, paper: tokens.paper },
    divider: tokens.divider,
    primary: { main: tokens.primary },
    success: { main: tokens.success },
    warning: { main: tokens.warning },
    error: { main: tokens.error },
    // YPJ-434:今日线用 info.main——显式钉死,不吃 MUI 出厂值(升 MUI 不静默变色)
    info: { main: tokens.today },
  },
  typography: {
    fontFamily: 'system-ui, "Segoe UI", "Microsoft YaHei", sans-serif',
    // YPJ-457:字号阶梓取自 tokens.font(rem 换算 = MUI 出厂同值 → 零视觉变化,且保留 rem 缩放语义)
    body1: { fontSize: rem(tokens.font.lg) },
    subtitle1: { fontSize: rem(tokens.font.lg) },
    body2: { fontSize: rem(tokens.font.base) },
    subtitle2: { fontSize: rem(tokens.font.base) },
    button: { fontSize: rem(tokens.font.base) },
    caption: { fontSize: rem(tokens.font.sm) },
    overline: { fontSize: rem(tokens.font.sm) },
  },
  components: {
    MuiTextField: { defaultProps: { variant: "outlined" } },
    MuiFormControl: { defaultProps: { variant: "outlined" } },
    // 无边框控件(2026-10-10 用户走查反馈):静止态仅靠底色标记,聚焦时显边框做反馈
    MuiOutlinedInput: {
      styleOverrides: {
        root: {
          backgroundColor: tokens.field,
          "&:hover": { backgroundColor: tokens.field },
          "&.Mui-focused": {
            backgroundColor: tokens.paper,
            "& .MuiOutlinedInput-notchedOutline": {
              borderColor: tokens.border,
            },
          },
        },
        notchedOutline: { borderColor: "transparent" },
      },
    },
    // 平面卡片:描边代替阴影
    MuiPaper: { defaultProps: { elevation: 0, variant: "outlined" } },
    MuiButton: { defaultProps: { disableElevation: true } },
  },
});

export function Providers({ children }: { children: React.ReactNode }) {
  // spec 0272(YPJ-401):全站 client-ready 硬信号——被动 effect 在整棵树 hydration 提交后 flush,
  // 出现即「事件处理器已挂上」。e2e 导航后统一等它,不再逐页补点。
  useEffect(() => {
    document.documentElement.dataset.hydrated = "1";
  }, []);
  return (
    <AppRouterCacheProvider options={{ key: "mui" }}>
      <ThemeProvider theme={theme}>{children}</ThemeProvider>
    </AppRouterCacheProvider>
  );
}
