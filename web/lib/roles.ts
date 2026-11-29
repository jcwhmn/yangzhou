// YPJ-314(spec 0192):角色 wire 值前端唯一镜像点(后端唯一定义 = persistence Role enum;DB CHECK 同步)。
// 角色改名/新增:改这里 + texts.ts 文案,组件一律引 Role.x,禁止字面量。
export const Role = {
  admin: "admin",
  lead: "lead",
  member: "member",
} as const;

export type RoleValue = (typeof Role)[keyof typeof Role];
