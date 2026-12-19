"use client";

// YPJ-319(spec 0196):项目内面包屑 主页 › 项目名 › 当前页。非 item 页经 ProjectToolbar 左槽挂载;item 页(无 toolbar,YPJ-276)由 layout 以细条挂载
// YPJ-584:前置元素(侧栏收起钮)一律由调用方包在 Breadcrumbs **外面**——MUI 把 children 都算进 maxItems,塞进里面会把「首页/项目名」折成 `…`
import { Breadcrumbs, Link as MuiLink, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";

export function ProjectBreadcrumbs({
  projectKey,
  projectName,
  current,
}: {
  projectKey: string;
  projectName: string | null;
  /** 当前页名;null = 未知路由段,不渲染末节点 */
  current: string | null;
}) {
  return (
    <Breadcrumbs
      aria-label="breadcrumb"
      maxItems={3}
      sx={{
        fontSize: tokens.font.base,
        "& .MuiBreadcrumbs-li": { fontSize: tokens.font.base },
      }}
    >
      <MuiLink
        component={Link}
        prefetch={false}
        href="/"
        underline="hover"
        color="inherit"
      >
        {t.nav.home}
      </MuiLink>
      <MuiLink
        component={Link}
        prefetch={false}
        href={`/p/${projectKey}/board`}
        underline="hover"
        color="inherit"
      >
        {projectName ?? projectKey}
      </MuiLink>
      {current !== null && (
        <Typography color="text.primary" fontSize="0.875rem">
          {current}
        </Typography>
      )}
    </Breadcrumbs>
  );
}

/** `/p/KEY/<seg>` → 页名(词表 projectNav);i 段由调用方传编号。 */
export function pageNameOf(pathname: string): string | null {
  const seg = pathname.match(/^\/p\/[^/]+\/([^/]+)/)?.[1];
  if (!seg) return null;
  const nav = t.projectNav;
  const map: Record<string, string> = {
    overview: nav.overview,
    flow: nav.flow,
    board: nav.board,
    gantt: nav.gantt,
    table: nav.table,
    backlog: nav.backlog,
    milestones: nav.milestones,
    releases: nav.releases,
    sprint: nav.sprints,
    time: t.toolbar.time,
  };
  return map[seg] ?? null;
}
