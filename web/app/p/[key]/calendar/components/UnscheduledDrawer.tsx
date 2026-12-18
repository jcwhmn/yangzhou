"use client";

// YPJ-412(spec 0298 §2.3):右侧未排期抽屉(SRS §4.4)。本期只读(拖入归 415)。
// N = 全量口径计数(SRS §3.9,与甘特未排期组一致),不受网格筛选影响。
import { Avatar, Box, Button, Drawer, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { initialOf } from "../utils/filters";
import type { CalendarRow } from "../utils/monthGrid";

export function UnscheduledDrawer({
  open,
  rows,
  dueOnly = [],
  projectKey,
  onClose,
  onDragStartRow,
  onDragEnd,
}: {
  open: boolean;
  rows: CalendarRow[];
  /** YPJ-531:条目链接进详情 */
  projectKey: string;
  /** due-only 历史坏数据(SRS §12-D1):尾部灰显、不可拖、不计入 N */
  dueOnly?: CalendarRow[];
  onClose: () => void;
  /** YPJ-517/518(spec 0302 §2.1):抽屉行全可拖;无预估的由 page 弹窗收预估(拒绝不落位) */
  onDragStartRow?: (row: CalendarRow) => void;
  /** 拖拽会话结束(Esc/丢到外边/落地后)清页级 drag 状态;不挂会让后续拖拽卡住 */
  onDragEnd?: () => void;
}) {
  return (
    <Drawer
      anchor="right"
      open={open}
      onClose={onClose}
      // YPJ-517:必须用 persistent——temporary 会渲染 Modal 根(position:fixed;inset:0;无 pointer-events:none),
      // 即使 hideBackdrop 也会全屏拦事件,网格收不到 dragover/drop,拖入必失败。
      variant="persistent"
      data-testid="calendar-unscheduled-drawer"
    >
      <Box sx={{ width: 320, p: 2 }} role="presentation">
        <Box
          sx={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            mb: 1,
          }}
        >
          <Typography
            variant="subtitle1"
            data-testid="calendar-unscheduled-title"
          >
            {t.calendar.unscheduled(rows.length)}
          </Typography>
          <Button
            size="small"
            onClick={onClose}
            data-testid="calendar-unscheduled-close"
          >
            {t.calendar.drawerClose}
          </Button>
        </Box>
        {rows.length === 0 && (
          <Typography variant="body2" color="text.secondary">
            {t.calendar.drawerEmpty}
          </Typography>
        )}
        {rows.map((r) => (
          <Box
            key={r.itemId}
            data-testid="calendar-unscheduled-row"
            draggable={!!onDragStartRow}
            onDragStart={onDragStartRow ? () => onDragStartRow(r) : undefined}
            onDragEnd={onDragEnd}
            sx={{
              display: "flex",
              alignItems: "center",
              gap: 1,
              py: 0.5,
              borderBottom: 1,
              borderColor: "divider",
              // 可拖提示(YPJ-517):抓手光标 + 禁文本选中(否则拖完会变「选择模式」卡住一段时间)
              ...(onDragStartRow ? { cursor: "grab", userSelect: "none" } : {}),
            }}
          >
            {onDragStartRow && (
              <Box
                component="span"
                aria-hidden
                data-testid="calendar-drag-handle"
                sx={{
                  display: "flex",
                  color: "text.disabled",
                  fontSize: tokens.font.xs,
                  lineHeight: 1,
                }}
              >
                ⠿
              </Box>
            )}
            <Link
              prefetch={false}
              href={`/p/${projectKey}/i/${r.number}?from=calendar`}
              draggable={false}
              style={{
                display: "flex",
                flex: 1,
                minWidth: 0,
                alignItems: "center",
                color: "inherit",
              }}
            >
              <Typography variant="caption" sx={{ minWidth: 72 }} noWrap>
                {r.number}
              </Typography>
              <Typography
                variant="body2"
                noWrap
                sx={{ flex: 1 }}
                title={r.title}
              >
                {r.title}
              </Typography>
            </Link>
            {r.assigneeName && (
              <Avatar sx={{ width: 20, height: 20, fontSize: tokens.font.xs }}>
                {initialOf(r.assigneeName)}
              </Avatar>
            )}
          </Box>
        ))}
        {/* due-only 尾部分组(SRS §12-D1):灰字 + 「缺开始日期」标签,不可拖、不计入 N */}
        {dueOnly.length > 0 && (
          <Box sx={{ mt: 2 }}>
            <Typography variant="caption" color="text.secondary">
              {t.calendar.dueOnlyGroup}
            </Typography>
            {dueOnly.map((r) => (
              <Box
                key={r.itemId}
                data-testid="calendar-dueonly-row"
                sx={{
                  display: "flex",
                  alignItems: "center",
                  gap: 1,
                  py: 0.5,
                  borderBottom: 1,
                  borderColor: "divider",
                  opacity: 0.6, // 异常样式(不可拖)
                }}
              >
                <Typography
                  variant="caption"
                  sx={{ minWidth: 72 }}
                  noWrap
                  color="text.secondary"
                >
                  {r.number}
                </Typography>
                <Typography
                  variant="body2"
                  noWrap
                  sx={{ flex: 1 }}
                  color="text.secondary"
                  title={r.title}
                >
                  {r.title}
                </Typography>
                <Typography
                  variant="caption"
                  color="warning.main"
                  noWrap
                  data-testid="calendar-dueonly-badge"
                >
                  {t.calendar.missingStart}
                </Typography>
              </Box>
            ))}
          </Box>
        )}
      </Box>
    </Drawer>
  );
}
