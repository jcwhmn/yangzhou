"use client";

import {
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  IconButton,
  List,
  ListItemButton,
  ListItemText,
  ListSubheader,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import AddIcon from "@mui/icons-material/Add";
import Link from "next/link";
import { usePathname, useParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { ApiError, api, API_BASE } from "@/lib/api";
import { Forbidden } from "@/components/Forbidden";
import {
  ProjectBreadcrumbs,
  pageNameOf,
} from "@/components/ProjectBreadcrumbs";
import { t } from "@/lib/texts";
import {
  buildGroupTree,
  createSprint as createSprintApi,
  activeChainIds,
  pickSidebarSprints,
  sortSidebarSprints,
  type GroupNode,
  type GroupDto,
  type GroupTree,
  type GroupTypeDto,
  type TreeSprint,
} from "@/lib/sprints";
import { evictProjectMeta, getProjectMeta } from "@/lib/projectMeta";
import { refreshOnReturn } from "@/lib/refreshOnReturn";
import { ProjectSettingsDialog } from "@/components/ProjectSettingsDialog";

/** 侧栏只用到这几个字段(YPJ-582 S1:改吃 `meta.milestones`,不再单拉 /milestones)。 */
type MilestoneNav = {
  milestoneId: string;
  name: string;
  status: string;
  targetDate: string | null;
  overdue: boolean;
  dueSoon: boolean;
};
import {
  ProjectToolbar,
  ProjectToolbarContext,
} from "@/components/ProjectToolbar";
// YPJ-577(spec 0340 §2.5):深层导入替代桶导入(dev 编译快 + 不依赖打包器 tree-shaking)
import CategoryIcon from "@mui/icons-material/Category";
import DownloadIcon from "@mui/icons-material/Download";
import GitHubIcon from "@mui/icons-material/GitHub";
import GroupIcon from "@mui/icons-material/Group";
import StarIcon from "@mui/icons-material/Star";
import StarBorderIcon from "@mui/icons-material/StarBorder";
import SettingsIcon from "@mui/icons-material/Settings";
import TuneIcon from "@mui/icons-material/Tune";
import LabelIcon from "@mui/icons-material/Label";
import ChevronLeftIcon from "@mui/icons-material/ChevronLeft";
import ChevronRightIcon from "@mui/icons-material/ChevronRight";
import type { Signal } from "@/components/Verdict";

import { DateInput } from "@/components/DateInput";

type Sprint = { sprintId: string; name: string; status: string };
type NavItem = {
  itemId: string;
  number: string;
  title: string;
  type: string;
  parentItemId: string | null;
  feasSignal: Signal | null;
};

/** YPJ-582 S3(spec 0348):项目页常驻外壳一次取回(导航树 + release + 收藏 + 侧栏 Sprint 段数据)。 */
type ChromeDto = {
  nav: NavItem[];
  releases: {
    releaseId: string;
    name: string;
    targetDate: string | null;
    status: string;
    overdue: boolean;
  }[];
  favorite: boolean;
  groups: GroupDto[];
  groupTypes: GroupTypeDto[];
};

/**
 * V12-S2 项目侧边栏壳(spec 0010,裁决 3 最小 IA):
 * 看板(全部 items)+ Sprint 段(Backlog 派生桶入口 + 各 sprint,active→planned→completed)。
 * 现有甘特/表格/工时链接留在各页头部不动;Sprint 落地页在 S3。
 */
export default function ProjectLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  const { key } = useParams<{ key: string }>();
  const pathname = usePathname();
  const [sprints, setSprints] = useState<Sprint[] | null>(null);
  // YPJ-150 案B:level-1 类型完全用户配置——段头显示类型名;无类型 → 无段(null=加载中不渲染)
  const [l1, setL1] = useState<{ name: string } | null>(null);
  const [items, setItems] = useState<NavItem[]>([]);
  const [milestones, setMilestones] = useState<MilestoneNav[]>([]);
  // YPJ-201(spec 0134):侧栏 Releases 段——planned 行,最多显 3 条超出折叠
  const [releases, setReleases] = useState<
    {
      releaseId: string;
      name: string;
      targetDate: string | null;
      overdue: boolean;
    }[]
  >([]);
  const [releasesExpanded, setReleasesExpanded] = useState(false);
  // YPJ-534(spec 0311):左侧栏收起/展开;localStorage 全局持久,默认展开(SSR 安全坏值回展开)
  const [navOpen, setNavOpen] = useState(true);
  useEffect(() => {
    try {
      if (localStorage.getItem("yz.nav.collapsed") === "1") setNavOpen(false);
    } catch {
      /* 坏值回展开 */
    }
  }, []);
  const toggleNav = () => {
    setNavOpen((v) => {
      try {
        localStorage.setItem("yz.nav.collapsed", v ? "1" : "0");
      } catch {
        /* 静默 */
      }
      return !v;
    });
  };
  // spec 0249:「全部 sprint」展开态(纯展示态,不持久化)
  const [showAll, setShowAll] = useState(false);
  // spec 0112:两级树——null = 平面模式(无 level-2 类型,现状);expanded = 用户手动开合的父层组集合
  const [tree, setTree] = useState<GroupTree | null>(null);
  const [expanded, setExpanded] = useState<Set<string>>(new Set());
  // spec 0252:段头/弹窗标题用的顶级组类型名(三层=年/两层=Epic/平面=叶类型)
  const topName = tree?.topTypeName ?? l1?.name ?? "";
  // spec 0252:创建语境——段头 + = 顶层组(typeKey=顶级,无父);父组行 + = 下一层子组
  const [createTarget, setCreateTarget] = useState<{
    typeKey: string | null;
    typeName: string;
    parentGroupId: string | null;
  } | null>(null);
  const [name, setName] = useState("");
  const [startDate, setStartDate] = useState("");
  const [endDate, setEndDate] = useState("");
  const [error, setError] = useState("");
  // YPJ-151:release/milestone 启停(null=加载中按 true 渲染防闪;失败 fail-open)
  const [flags, setFlags] = useState<{
    release: boolean;
    milestone: boolean;
  } | null>(null);
  // YPJ-168(spec 0119):项目名(null=未加载/失败,不渲染名行防闪)
  const [projName, setProjName] = useState<string | null>(null);
  // YPJ-308 → YPJ-314 的 canManage 门控已随 YPJ-326 撤出:设置入口移侧栏项目名右侧常驻,
  // 保存权限由服务端把守;projectId 仍供 loadFlags 等接口使用
  const [projectId, setProjectId] = useState<string | null>(null);
  // YPJ-187:设置单一入口
  const [settingsHubOpen, setSettingsHubOpen] = useState(false);
  // YPJ-309:非成员直访(GET /projects/{key} 403 = 存在但无行)→ 403 页;404 / 离线走现有降级
  const [forbidden, setForbidden] = useState(false);
  const slotRef = useRef<HTMLDivElement | null>(null);

  const [fav, setFav] = useState<boolean | null>(null);

  /** YPJ-582 S3(spec 0348):侧栏 Sprint 段建树——数据由 chrome 一次带回,不再自拉 `/groups` + `/group-types`。 */
  const applyTree = (groups: GroupDto[], types: GroupTypeDto[]) => {
    const t = buildGroupTree(groups, types);
    // YPJ-571(spec 0336):l1 复用建树已取到的 level-1 类型名,不再单独拉 group-types
    setL1(t.leafTypeName ? { name: t.leafTypeName } : null);
    if ((t.topLevel ?? 1) < 2) {
      // 平面模式(无上层类型):全部叶层组现状渲染(spec 0114);spec 0252 改按类型判,
      // 避免「已配两级类型但尚无父组」被误判平面(否则顶级组建了就显示成叶组)
      setTree(null);
      setSprints(t.leafSprints);
      return;
    }
    setTree(t);
    setSprints(t.orphans);
    // spec 0252:创建语境已按点击行定父,不再需要「当前 epic」记忆(原 0112 currentParentId)
    // 展开态:active 叶层父链默认展开(仅加入不移除,保留用户手动开合)
    const chain = activeChainIds(t);
    if (chain.length > 0) setExpanded((prev) => new Set([...prev, ...chain]));
  };

  // YPJ-582 S1(spec 0348):项目 flags/状态/里程碑 改吃 meta(580 S2 产物,按项目 5 分钟 TTL 缓存),
  // 不再各自单拉 `/api/projects/{key}` 与 `/milestones`。
  const loadFlags = () => {
    getProjectMeta(key)
      .then((m) => {
        setProjectId(m.project.projectId);
        setProjName(m.project.name ?? null);
        setFlags({
          release: m.project.releaseEnabled,
          milestone: m.project.milestoneEnabled,
        });
      })
      .catch((e) => {
        if (e instanceof ApiError && e.status === 403) setForbidden(true);
        setProjName(null);
        setFlags({ release: true, milestone: true });
      });
  };

  const loadMilestones = () => {
    getProjectMeta(key)
      .then((m) =>
        setMilestones(
          m.milestones.map(
            ({ milestoneId, name, status, targetDate, overdue, dueSoon }) => ({
              milestoneId,
              name,
              status,
              targetDate: targetDate ?? null,
              overdue,
              dueSoon,
            }),
          ),
        ),
      )
      .catch(() => setMilestones([]));
  };

  /** YPJ-582 S3(spec 0348):chrome 一次取回导航树/release/收藏/侧栏 Sprint 段数据;侧栏整体重载只需这一条。 */
  const applyChrome = (c: ChromeDto | null) => {
    setItems(c?.nav ?? []);
    setReleases(
      (c?.releases ?? [])
        .filter((r) => r.status === "planned")
        .map(({ releaseId, name, targetDate, overdue }) => ({
          releaseId,
          name,
          targetDate,
          overdue,
        })),
    );
    setFav(c?.favorite ?? false);
    applyTree(c?.groups ?? [], c?.groupTypes ?? []);
  };

  const loadChrome = () => {
    const fetch = () => api<ChromeDto>(`/api/projects/${key}/chrome`);
    // CI 冷 JVM 偶发连接重置(status -1):失败隔 1s 重试一次
    fetch()
      .catch(
        () =>
          new Promise<ChromeDto>((res) => setTimeout(() => res(fetch()), 1000)),
      )
      .then((c) => applyChrome(c))
      .catch(() => applyChrome(null));
  };

  const loadSide = () => {
    loadFlags();
    loadChrome();
    loadMilestones();
  };

  async function toggleFav() {
    if (fav === null) return;
    setFav(!fav);
    try {
      await api(`/api/projects/${key}/favorite`, {
        method: fav ? "DELETE" : "PUT",
      });
    } catch {
      setFav(fav); // 失败回滚
    }
  }

  useEffect(() => {
    loadSide(); // = flags + chrome(含侧栏 Sprint 段建树) + 里程碑,三次进页各一条
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  // YPJ-74:sprint 页改状态后广播 sprints-changed,sidebar 即时重拉(不再等下次挂载)
  // YPJ-582 S3:chrome 自带 groups,故重拉仍是一条请求
  useEffect(() => {
    const onSprintsChanged = () => loadChrome();
    window.addEventListener("sprints-changed", onSprintsChanged);
    return () =>
      window.removeEventListener("sprints-changed", onSprintsChanged);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  // YPJ-176:milestone 页建/改/删(含完成接棒级联)后广播 milestones-changed,sidebar 即时重拉(YPJ-74 同型)
  useEffect(() => {
    const onMilestonesChanged = () => {
      evictProjectMeta(key); // 里程碑属 meta:不 evict 会 5 分钟内显示旧列表
      loadMilestones();
    };
    window.addEventListener("milestones-changed", onMilestonesChanged);
    const onReleasesChanged = () => loadChrome();
    window.addEventListener("releases-changed", onReleasesChanged);
    return () => {
      window.removeEventListener("milestones-changed", onMilestonesChanged);
      window.removeEventListener("releases-changed", onReleasesChanged);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  // YPJ-637(spec 0376):外部(API/多端)改组不派发 UI 事件,回页(focus/可见)补拉一次 chrome
  useEffect(() => refreshOnReturn(() => loadChrome()), [key]);

  async function createSprint() {
    try {
      await createSprintApi(key, {
        name,
        startDate: startDate || null,
        endDate: endDate || null,
        typeKey: createTarget?.typeKey ?? undefined,
        parentGroupId: createTarget?.parentGroupId ?? null,
      });
      setCreateTarget(null);
      setName("");
      setStartDate("");
      setEndDate("");
      setError("");
      loadChrome();
    } catch (e) {
      setError(e instanceof Error ? e.message : "创建失败");
    }
  }

  const sorted = sortSidebarSprints(sprints ?? []);
  // spec 0249:侧栏收敛——active→planned→completed 限数,active 超限全显,路由行保底
  // 树模式叶池 = 树内全部叶层组 + 悬空叶(sprints state 在树模式下只是 orphans,不能直接用)
  const collectLeaves = (ns: GroupNode[]): TreeSprint[] =>
    ns.flatMap((n) =>
      n.sprint.isParent ? collectLeaves(n.children) : [n.sprint],
    );
  const allLeaves = tree
    ? [...collectLeaves(tree.nodes), ...tree.orphans]
    : (sprints ?? []);
  const routeSprintId =
    pathname.match(/^\/p\/[^/]+\/sprint\/([^/]+)/)?.[1] ?? null;
  const { picked, restCount } = pickSidebarSprints(allLeaves, routeSprintId);
  const pickedIds = new Set(picked.map((s) => s.sprintId));

  const itemSx = { py: 0.5 };

  // spec 0112/0114:叶层组行(plUnits=缩进档;平面区无缩进,样式与导航逻辑同现状)
  const sprintRow = (s: Sprint, plUnits = 0) => (
    <ListItemButton
      key={s.sprintId}
      component={Link}
      prefetch={false}
      href={`/p/${key}/sprint/${s.sprintId}`}
      selected={pathname === `/p/${key}/sprint/${s.sprintId}`}
      sx={{ ...itemSx, ...(plUnits > 0 ? { pl: plUnits } : {}) }}
    >
      <ListItemText
        primary={s.name}
        primaryTypographyProps={
          s.status === "active" ? { sx: { fontWeight: 700 } } : undefined
        }
        secondary={
          t.projectNav.sprintStatus[
            s.status as keyof typeof t.projectNav.sprintStatus
          ] ?? s.status
        }
      />
    </ListItemButton>
  );

  // spec 0249:「全部 sprint (N)」折叠行——展开后回到现状全量渲染
  const showAllRow =
    restCount > 0 && !showAll ? (
      <ListItemButton
        sx={{ py: 0.25 }}
        data-testid="sprint-nav-all"
        onClick={() => setShowAll(true)}
      >
        <ListItemText
          primary={`${t.projectNav.allSprints} (${restCount})`}
          primaryTypographyProps={{
            variant: "caption",
            color: "text.secondary",
          }}
        />
      </ListItemButton>
    ) : null;

  // spec 0114:递归树渲染——非叶层行点开合(+/− 前缀),叶层行走 sprintRow;缩进按深度
  const nodeRows = (ns: GroupNode[], depth: number) =>
    ns.map((n) => {
      // spec 0249:叶 sprint 收敛——非默认集且未展开全部时跳过
      if (!n.sprint.isParent)
        return !showAll && !pickedIds.has(n.sprint.sprintId)
          ? null
          : sprintRow(n.sprint, (depth + 1) * 2);
      const open = expanded.has(n.sprint.sprintId);
      const toggle = () =>
        setExpanded((prev) => {
          const next = new Set(prev);
          if (next.has(n.sprint.sprintId)) next.delete(n.sprint.sprintId);
          else next.add(n.sprint.sprintId);
          return next;
        });
      // spec 0252:non-final 父组行右侧 +,建下一层子组(类型=childTypeKey,父=本组)
      const finalGroup =
        n.sprint.status === "completed" || n.sprint.status === "cancelled";
      const childCreate =
        !finalGroup && n.sprint.childTypeKey ? (
          <IconButton
            size="small"
            aria-label={`在 ${n.sprint.name} 下新建 ${n.sprint.childTypeName ?? "子组"}`}
            data-testid="group-row-create"
            onClick={() =>
              setCreateTarget({
                typeKey: n.sprint.childTypeKey,
                typeName: n.sprint.childTypeName ?? "",
                parentGroupId: n.sprint.sprintId,
              })
            }
          >
            <AddIcon fontSize="small" />
          </IconButton>
        ) : undefined;
      return (
        <Box key={n.sprint.sprintId}>
          <Box sx={{ display: "flex", alignItems: "center" }}>
            <ListItemButton
              onClick={n.children.length > 0 ? toggle : undefined}
              sx={{ ...itemSx, pl: (depth + 1) * 2, flex: 1, minWidth: 0 }}
            >
              <ListItemText
                primary={
                  (n.children.length === 0 ? "" : open ? "− " : "+ ") +
                  n.sprint.name
                }
                secondary={
                  t.projectNav.sprintStatus[
                    n.sprint.status as keyof typeof t.projectNav.sprintStatus
                  ] ?? n.sprint.status
                }
              />
            </ListItemButton>
            {/* spec 0252:non-final 父组行右侧 +,建下一层子组 */}
            {childCreate}
          </Box>
          {open && nodeRows(n.children, depth + 1)}
        </Box>
      );
    });

  async function exportXlsx(projectKey: string) {
    const token = localStorage.getItem("yz-token");
    const res = await fetch(
      `${API_BASE}/api/projects/${projectKey}/export.xlsx`,
      {
        headers: token ? { Authorization: `Bearer ${token}` } : {},
      },
    );
    if (!res.ok) throw new Error("导出失败");
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${projectKey}-export.xlsx`;
    a.click();
    URL.revokeObjectURL(url);
  }

  if (forbidden) return <Forbidden />;

  return (
    <ProjectToolbarContext.Provider value={{ slotRef }}>
      <Box sx={{ display: "flex", minHeight: "100vh" }}>
        <Box
          component="nav"
          sx={{
            width: navOpen ? 210 : 0,
            flexShrink: 0,
            bgcolor: "grey.50",
            overflow: "hidden", // YPJ-534 收起态内容不溢出
            transition: "width 0.15s",
          }}
        >
          <Box
            sx={{
              px: 1.5,
              pt: 1.5,
              pb: 0.5,
              display: "flex",
              alignItems: "center",
            }}
          >
            {projName && (
              <Typography
                variant="subtitle2"
                data-testid="sidebar-project-name"
                sx={{
                  fontWeight: 700,
                  overflow: "hidden",
                  textOverflow: "ellipsis",
                  whiteSpace: "nowrap",
                  mb: 0.5,
                  flex: 1,
                  minWidth: 0,
                }}
              >
                {projName}
              </Typography>
            )}
            {/* YPJ-326(用户拍板):设置入口移到侧栏项目名右侧,常驻必在(项目名未加载也渲染;
                不再随权限/位置消失,保存权限由服务端把守) */}
            <IconButton
              size="small"
              aria-label={t.settings.title}
              data-testid="sidebar-settings"
              onClick={() => setSettingsHubOpen(true)}
            >
              <SettingsIcon fontSize="small" />
            </IconButton>
          </Box>
          <List dense disablePadding sx={{ py: 2 }}>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/overview`}
              selected={pathname === `/p/${key}/overview`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.overview} />
            </ListItemButton>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/flow`}
              selected={pathname === `/p/${key}/flow`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.flow} />
            </ListItemButton>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/board`}
              selected={pathname === `/p/${key}/board`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.board} />
            </ListItemButton>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/gantt`}
              selected={pathname === `/p/${key}/gantt`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.gantt} />
            </ListItemButton>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/calendar`}
              selected={pathname === `/p/${key}/calendar`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.calendar} />
            </ListItemButton>
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/table`}
              selected={pathname === `/p/${key}/table`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.table} />
            </ListItemButton>
            <Divider sx={{ my: 1 }} />
            <ListItemButton
              component={Link}
              prefetch={false}
              href={`/p/${key}/backlog`}
              selected={pathname === `/p/${key}/backlog`}
              sx={itemSx}
            >
              <ListItemText primary={t.projectNav.backlog} />
            </ListItemButton>
            {l1 && (
              <>
                <ListSubheader
                  disableSticky
                  sx={{
                    bgcolor: "transparent",
                    display: "flex",
                    alignItems: "center",
                  }}
                >
                  {/* spec 0252:段头=顶级组类型名(三层=年/两层=Epic/平面=叶类型),+ 建顶级组 */}
                  <span style={{ flex: 1 }}>{topName}</span>
                  <IconButton
                    size="small"
                    aria-label={`新建 ${topName}`}
                    data-testid="group-header-create"
                    onClick={() => {
                      setCreateTarget({
                        typeKey: tree?.topTypeKey ?? null,
                        typeName: topName,
                        parentGroupId: null,
                      });
                    }}
                  >
                    <AddIcon fontSize="small" />
                  </IconButton>
                </ListSubheader>
                {(sprints ?? []).length === 0 && sprints !== null && (
                  <ListItemButton disabled sx={{ py: 0.25 }}>
                    <ListItemText
                      primary={`暂无${topName}`}
                      primaryTypographyProps={{
                        variant: "caption",
                        color: "text.secondary",
                      }}
                    />
                  </ListItemButton>
                )}
                {tree ? (
                  <>
                    {nodeRows(tree.nodes, 0)}
                    {tree.orphans
                      .filter((s) => showAll || pickedIds.has(s.sprintId))
                      .map((s) => sprintRow(s))}
                    {showAllRow}
                  </>
                ) : showAll ? (
                  sorted.map((s) => sprintRow(s))
                ) : (
                  <>
                    {picked.map((s) => sprintRow(s))}
                    {showAllRow}
                  </>
                )}
              </>
            )}
            {flags?.release !== false && (
              <>
                <Divider sx={{ my: 1 }} />
                {/* YPJ-201 真值表:段头常驻可点进页;planned 行最多显 3 条,超出折叠「+N」;released 不进侧栏 */}
                {/* YPJ-326:段头右侧 + 直达创建 */}
                <ListSubheader
                  disableSticky
                  sx={{
                    bgcolor: "transparent",
                    display: "flex",
                    alignItems: "center",
                  }}
                >
                  <Link
                    prefetch={false}
                    href={`/p/${key}/releases`}
                    style={{
                      flex: 1,
                      textDecoration: "none",
                      color: "inherit",
                    }}
                  >
                    {t.projectNav.releases}
                  </Link>
                  <IconButton
                    size="small"
                    aria-label="新建 Release"
                    data-testid="release-nav-create"
                    component={Link}
                    prefetch={false}
                    href={`/p/${key}/releases?create=1`}
                  >
                    <AddIcon fontSize="small" />
                  </IconButton>
                </ListSubheader>
                {(releasesExpanded ? releases : releases.slice(0, 3)).map(
                  (r) => (
                    <ListItemButton
                      key={r.releaseId}
                      component={Link}
                      prefetch={false}
                      href={`/p/${key}/releases`}
                      sx={{ py: 0.25 }}
                    >
                      <Box sx={{ flex: 1, minWidth: 0 }}>
                        <Typography variant="body2" noWrap>
                          {`○ ${r.name}`}
                          {r.targetDate ? ` · ${r.targetDate}` : ""}
                        </Typography>
                      </Box>
                    </ListItemButton>
                  ),
                )}
                {releases.length > 3 && (
                  <ListItemButton
                    sx={{ py: 0.25 }}
                    data-testid="release-nav-more"
                    onClick={() => setReleasesExpanded((v) => !v)}
                  >
                    <ListItemText
                      primary={
                        releasesExpanded
                          ? t.releases.less
                          : `+${releases.length - 3}`
                      }
                      primaryTypographyProps={{
                        variant: "caption",
                        color: "text.secondary",
                      }}
                    />
                  </ListItemButton>
                )}
                {releases.length === 0 && (
                  <ListItemButton
                    disabled
                    sx={{ py: 0.25 }}
                    data-testid="release-nav-empty"
                  >
                    <ListItemText
                      primary={t.releases.noPlanned}
                      primaryTypographyProps={{
                        variant: "caption",
                        color: "text.secondary",
                      }}
                    />
                  </ListItemButton>
                )}
              </>
            )}
            {flags?.milestone !== false && (
              <>
                <Divider sx={{ my: 1 }} />
                {/* 票 1 真值表:段头常驻可点进页;行只显当前(0..1 in_progress);空态提示;双徽标上色 */}
                {/* YPJ-326:段头右侧 + 直达创建 */}
                <ListSubheader
                  disableSticky
                  sx={{
                    bgcolor: "transparent",
                    display: "flex",
                    alignItems: "center",
                  }}
                >
                  <Link
                    prefetch={false}
                    href={`/p/${key}/milestones`}
                    style={{
                      flex: 1,
                      textDecoration: "none",
                      color: "inherit",
                    }}
                  >
                    {t.projectNav.milestones}
                  </Link>
                  <IconButton
                    size="small"
                    aria-label="新建 Milestone"
                    data-testid="milestone-nav-create"
                    component={Link}
                    prefetch={false}
                    href={`/p/${key}/milestones?create=1`}
                  >
                    <AddIcon fontSize="small" />
                  </IconButton>
                </ListSubheader>
                {milestones
                  .filter((m) => m.status === "in_progress")
                  .map((m) => (
                    <ListItemButton
                      key={m.milestoneId}
                      component={Link}
                      prefetch={false}
                      href={`/p/${key}/milestones`}
                      sx={{ py: 0.25 }}
                    >
                      <Box sx={{ flex: 1, minWidth: 0 }}>
                        <Typography variant="body2" noWrap>
                          {`▶ ${m.name}`}
                          {m.targetDate ? ` · ${m.targetDate}` : ""}
                        </Typography>
                      </Box>
                      {m.overdue && (
                        <Typography
                          variant="caption"
                          color="error"
                          data-testid="milestone-nav-badge"
                        >
                          ⚠ {t.milestone.overdue}
                        </Typography>
                      )}
                      {m.dueSoon && (
                        <Typography
                          variant="caption"
                          color="warning.main"
                          data-testid="milestone-nav-badge"
                        >
                          ⚠ {t.milestone.dueSoon}
                        </Typography>
                      )}
                    </ListItemButton>
                  ))}
                {milestones.every((m) => m.status !== "in_progress") && (
                  <ListItemButton
                    disabled
                    sx={{ py: 0.25 }}
                    data-testid="milestone-nav-empty"
                  >
                    <ListItemText
                      primary={t.milestone.noCurrent}
                      primaryTypographyProps={{
                        variant: "caption",
                        color: "text.secondary",
                      }}
                    />
                  </ListItemButton>
                )}
              </>
            )}
          </List>
        </Box>
        <Box
          component="main"
          sx={{
            flex: 1,
            minWidth: 0,
            display: "flex",
            flexDirection: "column",
          }}
        >
          {/* YPJ-276(用户拍板):详情页不渲染顶栏(工时/收藏/设置三 icon 撤离,右栏顶到页首);其余页(quick-add 槽)保持整条 */}
          {/* YPJ-319(spec 0196):面包屑——非 item 页并入 toolbar 左槽;item 页无 toolbar,以细条挂页首(编号取 URL 段) */}
          {/* YPJ-534(用户反馈定稿):收起/展开钮同位——固定在面包屑行左端;收起后钮仍在原位,图标 ‹/› 随态切换 */}
          {/^\/p\/[^/]+\/i\/[^/]+$/.test(pathname) && (
            <Box sx={{ px: 3, pt: 1 }}>
              {/* YPJ-584:收起钮在 Breadcrumbs 外面——MUI 把 children 都算进 maxItems=3,塞进里面会把「首页/项目名」折成 `…` */}
              <Stack
                direction="row"
                spacing={0.5}
                alignItems="center"
                sx={{ minWidth: 0 }}
              >
                <IconButton
                  size="small"
                  aria-label={navOpen ? "收起侧栏" : "展开侧栏"}
                  data-testid={navOpen ? "nav-collapse" : "nav-expand"}
                  onClick={toggleNav}
                  sx={{ flexShrink: 0 }}
                >
                  {navOpen ? (
                    <ChevronLeftIcon fontSize="small" />
                  ) : (
                    <ChevronRightIcon fontSize="small" />
                  )}
                </IconButton>
                <ProjectBreadcrumbs
                  projectKey={String(key)}
                  projectName={projName}
                  current={(
                    pathname.match(/\/i\/([^/]+)$/)?.[1] ?? ""
                  ).toUpperCase()}
                />
              </Stack>
            </Box>
          )}
          {!/^\/p\/[^/]+\/i\/[^/]+$/.test(pathname) && (
            <ProjectToolbar
              projectKey={String(key)}
              fav={fav}
              onToggleFav={toggleFav}
              crumb={
                <Stack
                  direction="row"
                  spacing={0.5}
                  alignItems="center"
                  sx={{ minWidth: 0 }}
                >
                  <IconButton
                    size="small"
                    aria-label={navOpen ? "收起侧栏" : "展开侧栏"}
                    data-testid={navOpen ? "nav-collapse" : "nav-expand"}
                    onClick={toggleNav}
                    sx={{ flexShrink: 0 }}
                  >
                    {navOpen ? (
                      <ChevronLeftIcon fontSize="small" />
                    ) : (
                      <ChevronRightIcon fontSize="small" />
                    )}
                  </IconButton>
                  <ProjectBreadcrumbs
                    projectKey={String(key)}
                    projectName={projName}
                    current={pageNameOf(pathname)}
                  />
                </Stack>
              }
            />
          )}
          <Box sx={{ flex: 1, minWidth: 0 }}>{children}</Box>
        </Box>
        {/* spec 0252:弹窗由创建语境驱动——段头 + 建顶级组,父组行 + 建下一层子组;无父选择器 */}
        <Dialog
          open={createTarget !== null}
          onClose={() => setCreateTarget(null)}
          maxWidth="xs"
          fullWidth
        >
          <DialogTitle>{`新建${createTarget?.typeName || topName}`}</DialogTitle>
          <DialogContent>
            <Stack spacing={2} sx={{ mt: 1 }}>
              <TextField
                label={t.projectNav.createName}
                size="small"
                value={name}
                onChange={(e) => setName(e.target.value)}
                autoFocus
              />
              <DateInput
                label="开始日期"
                size="small"
                value={startDate}
                onChange={setStartDate}
              />
              <DateInput
                label="截止日期"
                size="small"
                value={endDate}
                onChange={setEndDate}
              />
              {error && (
                <Typography color="error" variant="body2">
                  {error}
                </Typography>
              )}
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setCreateTarget(null)}>
              {t.projectNav.cancel}
            </Button>
            <Button
              variant="contained"
              onClick={createSprint}
              disabled={!name.trim()}
            >
              {t.projectNav.createOk}
            </Button>
          </DialogActions>
        </Dialog>
        <ProjectSettingsDialog
          projectKey={String(key)}
          open={settingsHubOpen}
          onClose={() => setSettingsHubOpen(false)}
          onExport={() => exportXlsx(String(key))}
          onFlagsChanged={loadFlags}
          onProjectChanged={() =>
            window.dispatchEvent(new Event("yz:project-changed"))
          }
          onGroupTypesClosed={() => {
            setSettingsHubOpen(false);
            loadChrome(); // YPJ-150:类型管理可能新建 level-1 → 重判 Sprint 段显隐
          }}
        />
      </Box>
    </ProjectToolbarContext.Provider>
  );
}
