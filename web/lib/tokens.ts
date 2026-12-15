// 设计令牌基线(spec 0017 / YPJ-17):清爽、淡背景、黑字、细线、紧凑、平面层次。
// 背景已定稿:淡蓝(TC1 两版截图走查用户拍板;候选淡绿 #f2f8f4 落选,记录见 spec 0017 As-built)。
// **裸色值只允许在本文件与 gantt/statusTint.ts 写**(YPJ-434:visual-lint 守卫强制);
// 甘特行底色 TINT 是 SRS §3.2 真值表、属领域语义而非设计系统色板,留在 statusTint.ts(用户 2026-12-12 拍板不搬)。
export const tokens = {
  bg: "#f4f8fb",
  // 控件底色(无边框方案的标记手段;比 bg 深一档,白纸上也可见)
  field: "#e9f0f6",
  paper: "#ffffff",
  divider: "#dde5ec",
  border: "#c5d3e0",
  // 近黑文字:淡背景上保证对比度
  text: "#1c1b1f",
  borderWidth: 1,
  radius: 8,
  // 紧凑:间距单位 8 → 7(不启用全局 density,避免压行高)
  spacing: 7,
  // 语义色(V65 走查收敛:单一真相源,Providers/Verdict 共引;域色语义见 DOMAIN.md 绿黄红)
  primary: "#2E6FAF", // 钢蓝,与 bg 同族;替代 MUI 出厂蓝 #1976d2
  success: "#2e7d32",
  warning: "#ed6c02",
  error: "#c62828",
  gap: "#b45309", // 判定「差级」
  neutral: "#9e9e9e", // 判定「有余」/指派人兜底
  accent: "#7c4dff", // 判定「未评级」
  summary: "#94A3B8", // 甘特父汇总条(中性灰蓝降权,spec 0165 §3.4)
  today: "#0288d1", // 甘特今日线(YPJ-434:原静默吃 MUI 出厂 info.main,显式钉死防升级变色)
  // member 头像色板(spec 0305/YPJ-519):16 色按色相每色相 1~2 档,浅底白字可读;
  // 取色 = name 确定性哈希取模(web/lib/memberAvatar.ts),后端 member.color 不一致时的展示真相源。
  memberPalette: [
    "#c62828",
    "#d84315",
    "#ef6c00",
    "#f9a825",
    "#827717",
    "#2e7d32",
    "#00695c",
    "#00838f",
    "#1565c0",
    "#283593",
    "#4527a0",
    "#6a1b9a",
    "#ad1457",
    "#4e342e",
    "#37474f",
    "#546e7a",
  ],
  // 字号阶梓(YPJ-457):唯一数值来源。与 theme 的 MUI 变体映射**取同值**(消除双源),
  // 因此 14/12/16 与 MUI 出厂默认一致 → 换完零视觉变化;10/11/13 是 MUI 没有的档,只以 token 形式出现。
  font: {
    xxs: 10, // 极简标签(甘特折叠聚合徽标)
    xs: 11, // 小注(日期选择器辅助行)
    sm: 12, // 注释/图例 = MUI caption/overline
    md: 13, // 紧凑正文(表格/侧栏密度场景)
    base: 14, // 正文字号 = MUI body2/subtitle2/button
    lg: 16, // 标题/大交互 = MUI body1/subtitle1
    cardTitle: 15, // spec 0307(YPJ-521):看板卡标题档(填补 base/lg 之间的卡面标题,用户拍板 14→15)
  },
};

/** px → rem(根 16px):theme 变体保持 MUI 的 rem 语义(跟随用户字号缩放),数值仍来自 tokens.font。 */
export const rem = (px: number) => `${px / 16}rem`;
