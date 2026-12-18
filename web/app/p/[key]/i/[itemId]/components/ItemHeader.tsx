// YPJ-257 页面重构(纯结构):详情页头部行自 page 下沉
// YPJ-276(spec 0173):瘦身为纯导航——返回/父票链/票号/桶内 prev-next;状态/负责人/信号迁右栏 ItemSidebar
"use client";

import { IconButton, Stack, Tooltip, Typography } from "@mui/material";

import ChevronLeftOutlined from "@mui/icons-material/ChevronLeftOutlined";

import ChevronRightOutlined from "@mui/icons-material/ChevronRightOutlined";

import RefreshIcon from "@mui/icons-material/Refresh";

import Link from "next/link";

import { t } from "@/lib/texts";
import { ItemCodeTrail } from "@/components/ItemCodeTrail";

import type { Item } from "../types";

type Nav = {
  prev: string | null;
  next: string | null;
  index: number;
  total: number;
} | null;

export function ItemHeader({
  back,
  item,
  keyStr,
  nav,
  onRefresh,
  refreshing = false,
}: {
  back: { href: string; label: string };
  item: Item;
  keyStr: string;
  nav: Nav;
  /** YPJ-488(spec 0341):详情页数据刷新(整页 re-fetch)——页头常驻,不必切到活动页签 */
  onRefresh: () => void;
  refreshing?: boolean;
}) {
  return (
    <>
      <Link
        href={back.href}
        prefetch={false}
        style={{ textDecoration: "none" }}
      >
        <Typography variant="body2" color="primary" gutterBottom>
          {back.label}
        </Typography>
      </Link>
      <Stack direction="row" spacing={1} alignItems="center" sx={{ mb: 2 }}>
        <ItemCodeTrail
          numberAs="chip"
          number={item.number}
          parentNumber={item.parentNumber}
          parentHref={
            item.parentNumber
              ? `/p/${keyStr}/i/${item.parentItemId}`
              : undefined
          }
        />
        {nav && nav.total > 1 && (
          <Stack direction="row" spacing={0.5} alignItems="center">
            {nav.prev && (
              <Tooltip title={t.item.prevTip}>
                <IconButton
                  size="small"
                  aria-label="previous item"
                  href={`/p/${keyStr}/i/${nav.prev}`}
                >
                  <ChevronLeftOutlined fontSize="small" />
                </IconButton>
              </Tooltip>
            )}
            <Typography
              variant="body2"
              color="text.secondary"
              sx={{ whiteSpace: "nowrap" }}
            >
              {nav.index + 1} / {nav.total}
            </Typography>
            {nav.next && (
              <Tooltip title={t.item.nextTip}>
                <IconButton
                  size="small"
                  aria-label="next item"
                  href={`/p/${keyStr}/i/${nav.next}`}
                >
                  <ChevronRightOutlined fontSize="small" />
                </IconButton>
              </Tooltip>
            )}
          </Stack>
        )}
        {/* YPJ-488(spec 0341):与看板头同范式(RefreshIcon + t.board.refresh 作 aria-label) */}
        <IconButton
          size="small"
          aria-label={t.board.refresh}
          disabled={refreshing}
          onClick={onRefresh}
          sx={{ ml: "auto" }}
        >
          <RefreshIcon fontSize="small" />
        </IconButton>
      </Stack>
    </>
  );
}
