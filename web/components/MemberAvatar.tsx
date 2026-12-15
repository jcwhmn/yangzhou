"use client";
// spec 0305(YPJ-519):member 头像(首字母 + name 派生色)。纯展示;点击/改派由调用方包。
import { Avatar, Tooltip } from "@mui/material";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { memberColor, memberInitials } from "@/lib/memberAvatar";

export function MemberAvatar({
  name,
  disabled = false,
  size = 24,
  onClick,
}: {
  name: string | null;
  /** YPJ-311:负责人已停用 —— 只进 tooltip,标记 chip 由调用方决定是否显示 */
  disabled?: boolean;
  size?: number;
  /** 传入则头像可点(= 改派入口的锚点,看板卡与 AssignPopover 衔接) */
  onClick?: (e: React.MouseEvent<HTMLElement>) => void;
}) {
  const assigned = !!name?.trim();
  const title = assigned
    ? t.assign.avatarTitle(name!) +
      (disabled ? t.assign.assigneeDisabledSuffix : "")
    : t.assign.none;
  return (
    <Tooltip title={title}>
      <Avatar
        data-testid="member-avatar"
        onClick={onClick}
        sx={{
          width: size,
          height: size,
          fontSize: tokens.font.xs,
          bgcolor: assigned ? memberColor(name) : "transparent",
          color: assigned ? "#fff" : tokens.neutral,
          border: assigned ? "none" : `1px dashed ${tokens.neutral}`,
          cursor: onClick ? "pointer" : "default",
        }}
      >
        {assigned ? memberInitials(name) : ""}
      </Avatar>
    </Tooltip>
  );
}

export default MemberAvatar;
