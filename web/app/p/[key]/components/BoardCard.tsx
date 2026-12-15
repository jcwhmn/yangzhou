"use client";

import {
  Card,
  CardContent,
  Chip,
  IconButton,
  Stack,
  Tooltip,
  Typography,
} from "@mui/material";
import UndoOutlined from "@mui/icons-material/UndoOutlined";
import ArrowUpwardOutlined from "@mui/icons-material/ArrowUpwardOutlined";
import ArrowDownwardOutlined from "@mui/icons-material/ArrowDownwardOutlined";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { estimateText } from "@/lib/estimate";
import { fmtDate } from "@/lib/dates";
import { AssignPopover } from "@/components/AssignPopover";
import { MemberAvatar } from "@/components/MemberAvatar";
import { memberColor } from "@/lib/memberAvatar";
import { BlockedChip } from "@/components/BlockedChip";
import { signalColor } from "@/components/Verdict";
import { tokens } from "@/lib/tokens";
import type { CloseReason } from "@/lib/closeReason";
import type { Item } from "../types";

/** 看板卡:chips 行/标题/due+est/requirements;移出内置(原 page setBoardItem(false) 随迁,onRemoved 上行),drag dataTransfer 键名逐字节保留。 */
export default function BoardCard({
  it,
  projectKey,
  removable,
  onRemoved,
  onAssigneeChanged,
  onUp,
  onDown,
}: {
  it: Item;
  projectKey: string;
  removable: boolean;
  onRemoved: () => void | Promise<void>;
  onAssigneeChanged: () => void | Promise<void>;
  onUp?: () => void; // YPJ-238:排序模式箭头(undefined=不显示;列首无上/列尾无下)
  onDown?: () => void;
}) {
  const router = useRouter();
  return (
    <Card
      draggable
      onDragStart={(e) => e.dataTransfer.setData("text/plain", it.itemId)}
      onClick={() => router.push(`/p/${projectKey}/i/${it.number}`)}
      sx={{
        cursor: "pointer",
        // spec 0305(YPJ-519):一人一色 —— 边框与头像同源(name 派生色)
        borderLeft: "4px solid " + memberColor(it.assignee),
        transition: "box-shadow .15s, border-color .15s",
        "&:hover": {
          boxShadow: 6,
          borderColor: "primary.main",
        },
      }}
    >
      <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
        <Stack direction="row" spacing={1} alignItems="flex-start">
          {/* spec 0305(YPJ-519):头像独立左列 → 永远不被 chips 行挤压;本身即改派入口 */}
          <AssignPopover
            itemId={it.itemId}
            assignee={it.assignee}
            onChanged={onAssigneeChanged}
          >
            {(onClick) => (
              <MemberAvatar
                name={it.assignee}
                disabled={!!it.assigneeDisabled}
                onClick={onClick}
              />
            )}
          </AssignPopover>
          <Stack spacing={0.5} sx={{ flex: 1, minWidth: 0 }}>
            <Stack direction="row" spacing={1} alignItems="center">
              {(onUp || onDown) && (
                <Stack direction="column" sx={{ mr: 0.5 }}>
                  <IconButton
                    size="small"
                    aria-label="上移"
                    disabled={!onUp}
                    onClick={(e) => {
                      e.stopPropagation();
                      onUp?.();
                    }}
                    sx={{ py: 0 }}
                  >
                    <ArrowUpwardOutlined sx={{ fontSize: tokens.font.base }} />
                  </IconButton>
                  <IconButton
                    size="small"
                    aria-label="下移"
                    disabled={!onDown}
                    onClick={(e) => {
                      e.stopPropagation();
                      onDown?.();
                    }}
                    sx={{ py: 0 }}
                  >
                    <ArrowDownwardOutlined
                      sx={{ fontSize: tokens.font.base }}
                    />
                  </IconButton>
                </Stack>
              )}
              {it.parentNumber && (
                <Link
                  href={`/p/${projectKey}/i/${it.parentItemId}`}
                  style={{ textDecoration: "none" }}
                >
                  <Typography
                    variant="caption"
                    color="primary"
                    sx={{ whiteSpace: "nowrap" }}
                  >
                    {it.parentNumber} ›
                  </Typography>
                </Link>
              )}
              <Chip label={it.number} size="small" variant="outlined" />
              {it.feasSignal && it.feasSignal !== "GREEN" && (
                <Chip
                  size="small"
                  label={t.signal[it.feasSignal]}
                  color={signalColor[it.feasSignal]}
                />
              )}
              {it.blocked && <BlockedChip variant="outlined" />}
              {it.blocked && (it.blockedBy?.length ?? 0) > 0 && (
                /* YPJ-472(spec 0290 §3.3):卡片标出等谁,不用翻依赖 */
                <Chip
                  size="small"
                  variant="outlined"
                  label={`等 ${it.blockedBy!.join("、")}`}
                />
              )}
              {it.sprintName && (
                <Chip size="small" variant="outlined" label={it.sprintName} />
              )}
              {/* spec 0305(YPJ-519):负责人改由左上头像承载(原 chip 被行满挤出卡面);停用标记仍留行内 */}
              {it.assignee && it.assigneeDisabled && (
                <Chip
                  size="small"
                  color="error"
                  variant="outlined"
                  label={t.assign.assigneeDisabled}
                />
              )}
              {it.closeReason && it.closeReason !== "done" && (
                // YPJ-275:非完成关闭标识(spec 0167 §7.3;done 不加,现状零打挪)
                <Chip
                  size="small"
                  color="warning"
                  variant="outlined"
                  label={t.closeReason.reasonLabel(
                    t.closeReason[it.closeReason as CloseReason],
                  )}
                />
              )}
              {removable && (
                <Tooltip title={t.board.remove}>
                  <IconButton
                    size="small"
                    aria-label={t.board.remove}
                    onClick={(e) => {
                      e.stopPropagation();
                      api(`/api/items/${it.itemId}/board-membership`, {
                        method: "PUT",
                        body: JSON.stringify({ onBoard: false }),
                      }).then(onRemoved);
                    }}
                    sx={{ alignSelf: "center", mr: -0.5 }}
                  >
                    <UndoOutlined fontSize="inherit" />
                  </IconButton>
                </Tooltip>
              )}
            </Stack>
            <Link
              href={`/p/${projectKey}/i/${it.number}`}
              style={{ textDecoration: "none", color: "inherit" }}
            >
              <Typography variant="body2" sx={{ wordBreak: "break-word" }}>
                {it.title}
              </Typography>
            </Link>
            {(it.dueDate ||
              it.overdue ||
              it.dueSoon ||
              it.estimateValue != null) && (
              <Typography
                variant="caption"
                sx={{
                  color: it.overdue
                    ? "error.main"
                    : it.dueSoon
                      ? "warning.main"
                      : "text.secondary",
                  fontWeight: it.overdue || it.dueSoon ? 700 : 400,
                }}
              >
                {it.estimateValue != null && (
                  <Typography
                    component="span"
                    variant="caption"
                    sx={{
                      color: "text.secondary",
                      fontWeight: 400,
                    }}
                  >
                    {estimateText(it.estimateValue, it.estimateUnit)}
                    {it.dueDate ? " · " : ""}
                  </Typography>
                )}
                {it.dueDate &&
                  (it.overdue ? "⚠ 超期 " : it.dueSoon ? "⏳ 将到期 " : "📅 ")}
                {it.dueDate ? fmtDate(it.dueDate) : ""}
              </Typography>
            )}
            {it.requirements.length > 0 && (
              <Typography variant="caption" color="text.secondary">
                {it.requirements
                  .map((r) =>
                    r.minLevel ? `${r.attribute}≥${r.minLevel}` : r.attribute,
                  )
                  .join(" · ")}
              </Typography>
            )}
            {(it.labels ?? []).length > 0 && (
              <Stack direction="row" spacing={0.5} useFlexGap flexWrap="wrap">
                {it.labels!.map((l) => (
                  <Chip key={l} size="small" variant="outlined" label={l} />
                ))}
              </Stack>
            )}
          </Stack>
        </Stack>
      </CardContent>
    </Card>
  );
}
