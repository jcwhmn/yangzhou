"use client";

import {
  Box,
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
import { memo } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { estimateText } from "@/lib/estimate";
import { AssignPopover } from "@/components/AssignPopover";
import { ItemCodeTrail } from "@/components/ItemCodeTrail";
import { MemberAvatar } from "@/components/MemberAvatar";
import ContainerTag from "@/components/ContainerTag";
import { memberColor } from "@/lib/memberAvatar";
import {
  abbrevGroupName,
  cardDateLabel,
  overdueDays,
  shortNumber,
} from "@/lib/cardDensity";
import { signalColor } from "@/components/Verdict";
import { tokens } from "@/lib/tokens";
import type { CloseReason } from "@/lib/closeReason";
import type { Item } from "../types";

/** 编号名单按号序排列(`YPJ-4、YPJ-1` → `YPJ-1、YPJ-4`),渲染层与 tooltip 共用。 */
const sortNumbers = (list: string[]): string[] =>
  [...list].sort((a, b) => {
    const n = (s: string) => Number(s.split("-").pop()) || 0;
    return n(a) - n(b);
  });

/** 非完成关闭的中文短标签(spec 0307 视觉追加:替 emoji 图标) */
const CLOSE_CHIP: Record<CloseReason, string> = {
  done: "",
  wontfix: "不做",
  expired: "过期",
  duplicate: "重复",
  superseded: "被取代",
};

/** 降级带叶子:中文单字标签 + tooltip 全量(统一字号/颜色,渲染层不各写一遍)。 */
function Tag({
  label,
  tooltip,
  color,
  testId,
}: {
  label: string;
  tooltip: string;
  color?: string;
  testId?: string;
}) {
  return (
    <Tooltip title={tooltip}>
      <Typography
        component="span"
        variant="caption"
        data-testid={testId}
        aria-label={tooltip}
        sx={{ color: color ?? "text.secondary", whiteSpace: "nowrap" }}
      >
        {label}
      </Typography>
    </Tooltip>
  );
}

/**
 * 看板卡(spec 0307/YPJ-521 定稿):三行固定 —— ①头像+编号 ②标题(clamp 2) ③降级带(图标+tooltip)。
 * 缩略只在本卡生效;移出内置(原 page setBoardItem(false) 随迁,onRemoved 上行),drag dataTransfer 键名逐字节保留。
 */
function BoardCard({
  it,
  projectKey,
  removable,
  onRemoved,
  onAssigneeChanged,
  nominationPending,
  onUp,
  onDown,
}: {
  it: Item;
  projectKey: string;
  removable: boolean;
  onRemoved: () => void | Promise<void>;
  onAssigneeChanged: () => void | Promise<void>;
  /** spec 0422(YPJ-658):无主且同票有 pending 提名 → 「提名中」徽标。 */
  nominationPending?: boolean;
  onUp?: () => void; // YPJ-238:排序模式箭头(undefined=不显示;列首无上/列尾无下)
  onDown?: () => void;
}) {
  const router = useRouter();
  const short = (full: string) => shortNumber(full, projectKey);
  const reqs = it.requirements.map((r) =>
    r.minLevel ? `${r.attribute}≥${r.minLevel}` : r.attribute,
  );
  const labels = it.labels ?? [];
  const overdueN = it.overdue ? overdueDays(it.dueDate) : null;
  const due = it.dueDate ? cardDateLabel(it.dueDate) : "";
  const dueTooltip = it.overdue
    ? overdueN !== null
      ? t.board.cardOverdue(overdueN, due)
      : t.board.cardDue(due)
    : it.dueSoon
      ? t.board.cardDueSoon(due)
      : t.board.cardDue(due);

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
          // spec 0307:移出按钮 hover 才现(键盘 Tab 聚焦同样显示)
          "& .yz-card-remove": { opacity: 1 },
        },
        "&:focus-within .yz-card-remove": { opacity: 1 },
      }}
    >
      <CardContent sx={{ py: 0.75, px: 1, "&:last-child": { pb: 0.75 } }}>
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
                size={20}
                onClick={onClick}
              />
            )}
          </AssignPopover>
          <Stack spacing={0.25} sx={{ flex: 1, minWidth: 0 }}>
            <Stack
              direction="row"
              spacing={0.75}
              alignItems="center"
              useFlexGap
              flexWrap="wrap"
              sx={{ rowGap: 0.25 }}
            >
              <ItemCodeTrail
                numberAs="strong"
                number={it.number}
                parentNumber={it.parentNumber}
                parentHref={
                  it.parentNumber
                    ? `/p/${projectKey}/i/${it.parentItemId}`
                    : undefined
                }
                shorten={short}
              />
              {it.container && <ContainerTag testId="card-container-tag" />}
              {it.sprintName && (
                // spec 0307 定版:组名缩略并**右对齐**(2026-12-16 用户拍板;编号独占左侧锚点)
                <Tooltip title={it.sprintName}>
                  <Typography
                    component="span"
                    variant="caption"
                    noWrap
                    aria-label={it.sprintName}
                    sx={{
                      ml: "auto", // 首行唯一的 auto 边距:组名靠右
                      color: "text.secondary",
                      maxWidth: 72,
                      overflow: "hidden",
                      textOverflow: "ellipsis",
                    }}
                  >
                    {abbrevGroupName(it.sprintName)}
                  </Typography>
                </Tooltip>
              )}
              {(onUp || onDown) && (
                <Stack
                  direction="row"
                  onClick={(e) => e.stopPropagation()}
                  sx={it.sprintName ? undefined : { ml: "auto" }}
                >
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
              {removable && (
                <Box
                  className="yz-card-remove"
                  sx={{
                    opacity: 0,
                    transition: "opacity .15s",
                    ...(it.sprintName || onUp || onDown ? {} : { ml: "auto" }),
                  }}
                >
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
                      sx={{ py: 0 }}
                    >
                      <UndoOutlined sx={{ fontSize: tokens.font.base }} />
                    </IconButton>
                  </Tooltip>
                </Box>
              )}
            </Stack>
            <Link
              prefetch={false}
              href={`/p/${projectKey}/i/${it.number}`}
              style={{ textDecoration: "none", color: "inherit" }}
            >
              {/* spec 0307:标题至多两行,全文由原生 title 属性兜底(不叠 Tooltip,避免 MUI 警告) */}
              <Typography
                variant="body2"
                title={it.title}
                sx={{
                  fontSize: tokens.font.cardTitle,
                  fontWeight: 500,
                  lineHeight: 1.35,
                  wordBreak: "break-word",
                  display: "-webkit-box",
                  WebkitLineClamp: 2,
                  WebkitBoxOrient: "vertical",
                  overflow: "hidden",
                }}
              >
                {it.title}
              </Typography>
            </Link>
            {/* spec 0307:降级带 —— 图标 + tooltip,一行收完,窄列自动换行不裁切 */}
            {(it.dueDate ||
              it.estimateValue != null ||
              it.blocked ||
              (!it.assignee && nominationPending) ||
              (it.feasSignal && it.feasSignal !== "GREEN") ||
              reqs.length > 0 ||
              labels.length > 0 ||
              (it.closeReason && it.closeReason !== "done")) && (
              <Stack
                direction="row"
                spacing={1}
                useFlexGap
                flexWrap="wrap"
                alignItems="center"
                sx={{ rowGap: 0.25 }}
              >
                {(it.dueDate || it.estimateValue != null) && (
                  <Tooltip title={it.dueDate ? dueTooltip : ""}>
                    <Typography
                      component="span"
                      variant="caption"
                      aria-label={it.dueDate ? dueTooltip : undefined}
                      sx={{ whiteSpace: "nowrap" }}
                    >
                      {/* spec 0307:日期打头做锚点(扫视位置固定);红/橙只压「日期 + 超期/将至」 */}
                      {it.dueDate && (
                        <Box
                          component="span"
                          sx={{
                            color: it.overdue
                              ? "error.main"
                              : it.dueSoon
                                ? "warning.main"
                                : "text.secondary",
                            fontWeight: it.overdue || it.dueSoon ? 700 : 400,
                          }}
                        >
                          {due}
                        </Box>
                      )}
                      {it.overdue && overdueN !== null && (
                        <Box
                          component="span"
                          sx={{ color: "error.main", fontWeight: 700 }}
                        >
                          {it.dueDate ? " · " : ""}
                          {t.board.cardOverdueChip(overdueN)}
                        </Box>
                      )}
                      {!it.overdue && it.dueSoon && (
                        <Box
                          component="span"
                          sx={{ color: "warning.main", fontWeight: 700 }}
                        >
                          {it.dueDate ? " · " : ""}
                          {t.board.cardDueSoonChip}
                        </Box>
                      )}
                      {it.estimateValue != null && (
                        <Box
                          component="span"
                          sx={{ color: "text.secondary", fontWeight: 400 }}
                        >
                          {(it.dueDate || it.overdue || it.dueSoon) && " · "}
                          {estimateText(it.estimateValue, it.estimateUnit)}
                        </Box>
                      )}
                    </Typography>
                  </Tooltip>
                )}
                {it.feasSignal && it.feasSignal !== "GREEN" && (
                  <Tooltip title={t.signal[it.feasSignal]}>
                    <Box
                      component="span"
                      aria-label={t.signal[it.feasSignal]}
                      sx={{
                        width: 8,
                        height: 8,
                        borderRadius: "50%",
                        bgcolor: signalColor[it.feasSignal],
                        display: "inline-block",
                      }}
                    />
                  </Tooltip>
                )}
                {it.blocked && (
                  <Tag
                    label={
                      (it.blockedBy?.length ?? 0) <= 2
                        ? t.board.cardBlockedLabel(
                            sortNumbers(it.blockedBy ?? []).map(short),
                          )
                        : t.board.cardBlockedChip
                    }
                    tooltip={t.board.cardBlocked(
                      sortNumbers(it.blockedBy ?? []),
                    )}
                    color="warning.main"
                    testId="card-blocked"
                  />
                )}
                {!it.assignee && nominationPending && (
                  <Tag
                    label={t.board.cardNomination}
                    tooltip={t.board.cardNomination}
                    color="info.main"
                    testId="card-nomination"
                  />
                )}
                {reqs.length > 0 && (
                  // spec 0307:单条需求直接显示名称(有信息量),多条才退成计数
                  <Tag
                    label={
                      reqs.length === 1
                        ? reqs[0]!
                        : t.board.cardReqChip(reqs.length)
                    }
                    tooltip={t.board.cardRequirements(reqs)}
                    testId="card-req"
                  />
                )}
                {labels.length > 0 && (
                  <Tag
                    label={t.board.cardLabelChip(labels.length)}
                    tooltip={t.board.cardLabels(labels)}
                    testId="card-labels"
                  />
                )}
                {it.closeReason && it.closeReason !== "done" && (
                  // YPJ-275:非完成关闭标识(spec 0167 §7.3);spec 0307 改中文短标签
                  <Tag
                    label={CLOSE_CHIP[it.closeReason as CloseReason] ?? "关闭"}
                    tooltip={t.closeReason.reasonLabel(
                      t.closeReason[it.closeReason as CloseReason],
                    )}
                    color="warning.main"
                    testId="card-close"
                  />
                )}
                {it.assignee && it.assigneeDisabled && (
                  // YPJ-311(spec 0191):负责人停用标记(头像 tooltip 已注明,卡内保留短标签)
                  <Tag
                    label={t.board.cardDisabledChip}
                    tooltip={t.assign.assigneeDisabled}
                    color="error.main"
                    testId="card-assignee-disabled"
                  />
                )}
              </Stack>
            )}
          </Stack>
        </Stack>
      </CardContent>
    </Card>
  );
}

/**
 * YPJ-577(spec 0340 §2.3):卡片级 memo——看板页自身状态(dragOver/筛选/popover)变化时,
 * 数据未变的卡片不再重渲染。轮询仍会换新对象引用(JSON 反序列化),故轮询本身不省渲染。
 */
export default memo(BoardCard);
