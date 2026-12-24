"use client";

import {
  Alert,
  Autocomplete,
  Button,
  FormControlLabel,
  MenuItem,
  Select,
  Snackbar,
  Stack,
  Switch,
  TextField,
  Typography,
} from "@mui/material";
import { PageShell } from "@/components/PageShell";
import { useParams } from "next/navigation";
import { useRef, useState, useCallback, useMemo, useEffect } from "react";
import { t } from "@/lib/texts";
import { DateInput } from "@/components/DateInput";

import { useGanttData } from "./hooks/useGanttData";
import { useEnvelope } from "./hooks/useEnvelope";
import { useGanttInteraction } from "./hooks/useGanttInteraction";
import { useTimelineScale } from "./hooks/useTimelineScale";
import { Splitter, TitleColumn } from "./components/TitleColumn";
import { UnscheduledGroup } from "./components/UnscheduledGroup";
import {
  ZOOM_STEP,
  GANTT_MIN_PPD,
  MAX_PPD,
  ganttLs,
  type GanttRow,
} from "./types";
import { statusTint } from "./statusTint";
import { LegendPopover } from "./components/LegendPopover";
import { GanttChart } from "./GanttChart";
import { groupRowsByAssignee, laneOverloads } from "./utils/assigneeGrouping";
import {
  captureGantt,
  downloadDataUrl,
  printDataUrl,
} from "./utils/exportGantt";
import { api } from "@/lib/api";
import GanttViewBar from "./components/GanttViewBar";
import ViewNameDialog from "../table/components/ViewNameDialog";
import { withChainAnchors } from "./utils/boardChain";
import { flagBandHeight } from "./components/MilestoneLines";
import {
  migrateLegacyGlobalsOnce,
  patchViewState,
  readViewState,
} from "./utils/ganttViewStore";
/** YPJ-228(spec 0419):甘特具名保存视图(ProjectView 复用,kind=gantt;0141 §约定)。 */
type GanttSavedView = {
  viewId: string;
  name: string;
  filters: {
    kind?: string;
    scope?: string;
    scopeIds?: string[] | null;
    zoom?: number | null;
    center?: string | null;
  } | null;
};

/** 单项目树形甘特(只读)。条 = start→due;只有 due 画里程碑菱形;今日线;未排期折叠组。 */
export default function GanttPage() {
  const { key } = useParams<{ key: string }>();
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set());
  // YPJ-267(spec 0414):已完成折叠 = **按项目持久**的用户覆盖值(null = 未手动动过 → 跟随项目设置 0409)
  const [showCompletedOverride, setShowCompletedOverride] = useState<
    boolean | null
  >(null);
  // YPJ-210(spec 0412):基线对照开关(会话态,缺省开)
  const [showBaseline, setShowBaseline] = useState(true);
  const [showUnscheduled, setShowUnscheduled] = useState(false);
  // YPJ-213(spec 0414 D5):分组只做会话态,不写 gantt.view(避与持久化冲突),刷新回树形
  const [groupBy, setGroupBy] = useState<"tree" | "assignee">("tree");
  // YPJ-267(spec 0414):视图状态按**项目 key** 持久(对齐 YPJ-127);旧键只读一次作迁移回退
  migrateLegacyGlobalsOnce(key); // 旧全局 ppd/title-w 仅首个项目继承一次(写本项目新键 + 消费标记)
  const ls = ganttLs(key);
  const savedView = readViewState(key);
  const savedPpd = (() => {
    try {
      const raw = localStorage.getItem(ls.ppd);
      const v = Number(raw);
      return Number.isFinite(v) && v > 0
        ? Math.min(Math.max(v, GANTT_MIN_PPD), MAX_PPD)
        : null;
    } catch {
      return null;
    }
  })();
  const [zoom, setZoom] = useState<number | null>(savedView.zoom ?? savedPpd);
  const [center, setCenter] = useState(savedView.center ?? "");
  // YPJ-324(spec 0411):按看板顺序串联开关(会话态持久,同 scope/zoom)
  const [chain, setChain] = useState(savedView.chain ?? false);
  const [scope, setScope] = useState(savedView.scope ?? "board");
  const [scopeIds, setScopeIds] = useState<string[]>(savedView.scopeIds ?? []);
  // YPJ-228(spec 0419):具名保存视图(ProjectView kind=gantt);选中态不持久(会话内)
  const [savedViews, setSavedViews] = useState<GanttSavedView[]>([]);
  const [selectedView, setSelectedView] = useState<string | null>(null);
  const [viewName, setViewName] = useState("");
  const [nameOpen, setNameOpen] = useState<null | "save" | "saveAs">(null);
  const [viewSaving, setViewSaving] = useState(false);
  // YPJ-215(spec 0420):导出图/PDF/打印;chartRef = 图区双面板捕获根
  const chartRef = useRef<HTMLDivElement>(null);
  const [exporting, setExporting] = useState(false);
  const exportGantt = async (mode: "png" | "print") => {
    if (exporting || !chartRef.current) return;
    setExporting(true);
    try {
      const url = await captureGantt(chartRef.current);
      if (mode === "png") downloadDataUrl(url, `${String(key)}-gantt.png`);
      else if (!printDataUrl(url, `${String(key)} · 甘特`))
        setToast({ msg: "打印窗口被拦截,请允许弹窗后重试", error: true });
    } catch {
      setToast({ msg: "导出失败", error: true });
    } finally {
      setExporting(false);
    }
  };
  const [viewError, setViewError] = useState("");
  // 数据获取与借锚(CP2a:rows/wd/二级选项随 fetch 收进 useGanttData,入口经返回值持有)
  const {
    rows,
    wd,
    pullDefault,
    groupOpts,
    msOpts,
    relOpts,
    groupStartOf,
    borrowAnchorOf,
    dependencies,
    criticalPath,
    tiers,
    reload,
    collapseCompleted,
  } = useGanttData(key, scope, scopeIds);
  /** 实际渲染值:用户覆盖值优先,否则跟随**项目设置默认**(0409:默认展开)。
   *  覆盖值落库到项目键(0414);未手动动过 = null → 跟随 266 项目设置。 */
  const showCompleted = showCompletedOverride ?? !collapseCompleted;
  /** 用户手动开合:写覆盖值 + 落库到项目键(YPJ-267) */
  const toggleCompleted = useCallback(() => {
    const next = !showCompleted; // 以当前实际渲染值取反(默认展开时首点应收起)
    setShowCompletedOverride(next);
    patchViewState(key, { showCompleted: next });
  }, [key, showCompleted]);
  // 首帧应用持久化的用户覆盖值(读一次;savedView 是一次性快照)
  const completedOverrideApplied = useRef(false);
  useEffect(() => {
    if (completedOverrideApplied.current) return;
    completedOverrideApplied.current = true;
    if (savedView.showCompleted !== undefined)
      setShowCompletedOverride(savedView.showCompleted);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // YPJ-209(spec 0404 §4):拖拽松手 PATCH → warnings/错误 toast(PATCH 失败抛错 → PlanBar 回弹)
  const [toast, setToast] = useState<{
    msg: string;
    error: boolean;
  } | null>(null);
  const onDragCommit = useCallback(
    async (r: GanttRow, patch: { startDate?: string; dueDate?: string }) => {
      const res = await api<{ warnings?: string[] }>(`/api/items/${r.itemId}`, {
        method: "PATCH",
        body: JSON.stringify(patch),
      });
      // 单 toast 位,不排队:多条 warnings 并联展示(原文,不解析文案)
      const w = res?.warnings ?? [];
      if (w.length > 0) setToast({ msg: w.join(";"), error: false });
      await reload();
    },
    [reload],
  );
  const scrollRef = useRef<HTMLDivElement>(null);
  // YPJ-324(spec 0411):开关开 → 派生行(虚拟锚只补 anchorDate 为 null 的行);
  //  只注入 anchorDate,下游 unscheduled/scheduled/条落位/fit 全沿用既有语义。
  const rowsShown = useMemo(
    () => (chain && rows ? withChainAnchors(rows, wd) : rows),
    [chain, rows, wd],
  );
  const {
    containerW,
    titleW,
    splitting,
    onSplitMouseDown,
    persistTitleW,
    saveView,
  } = useGanttInteraction({
    scrollRef,
    rows: rowsShown,
    projectKey: key,
    savedView,
    zoom,
    center,
    scope,
    scopeIds,
  });
  // 包络/折叠分组(CP2c:summaryOf 系与未排期/已完成分组收进 useEnvelope;collapsed 状态留入口)
  const {
    summaryOf,
    descendantsOf,
    visible,
    hasKid,
    unscheduled,
    scheduled,
    completedRows,
    mainRows,
  } = useEnvelope({
    rows: rowsShown,
    wd,
    groupStartOf,
    borrowAnchorOf,
    collapsed,
  });
  // spec 0165 SRS §3.3:叶行底色;父行/未排期/非 item 状态行 → null(透明)。tiers 由 useGanttData 随项目拉取
  const tintOf = useCallback(
    (r: GanttRow): string | null =>
      hasKid(r)
        ? null
        : statusTint(
            r.statusType,
            r.statusType === "ACTIVE"
              ? (tiers.map.get(r.statusName) ?? null)
              : null,
            tiers.count,
          ),
    [tiers, hasKid],
  );
  const { axis, zoomTo, shiftCenter, centerOnToday, xOf, xOfT, xEndOf } =
    useTimelineScale({
      rows: rowsShown,
      wd,
      zoom,
      setZoom,
      center,
      setCenter,
      containerW,
      scrollRef,
      groupStartOf,
      borrowAnchorOf,
      summaryOf,
      saveView,
      projectKey: key,
    });
  // YPJ-406:旗标带只在右区行区占位,左列标题面板需补同高,否则行整体下移(0158 遗留);range 同 GanttChart→MilestoneLines(spec 0370 轴外不占带)
  const flagBandH = flagBandHeight(msOpts, relOpts, xOf, [
    +axis.start,
    axis.endT,
  ]);
  // YPJ-213(spec 0414):负责人模式派生成员组+超载时段(渲染同口径 planSpanOf,仅未完成叶行);树形模式传 null 走原路径
  const lanes =
    groupBy === "assignee"
      ? groupRowsByAssignee(mainRows).map((lane) => ({
          ...lane,
          overloads: laneOverloads(lane.rows, hasKid, {
            wd,
            pullDefault,
            borrowAnchorOf,
          }),
        }))
      : null;

  const changeScope = (next: string) => {
    setScope(next);
    setScopeIds([]); // 切范围清空二级选择(spec 0141)
    // YPJ-220:范围变化落盘。saveView 有 scrollRef 门(行空时甘特区未挂载,重渲染后 saveView 身份不再变、
    // 效果不重跑 → 落盘丢失,YPJ-213 QA 实锤);此处仿 324 chain 开关直写,幂等
    try {
      const cur = JSON.parse(
        sessionStorage.getItem("gantt.view") ?? "{}",
      ) as Record<string, unknown>;
      sessionStorage.setItem(
        "gantt.view",
        JSON.stringify({ ...cur, scope: next, scopeIds: [] }),
      );
    } catch {
      /* 隐私模式等:无记忆可用,静默 */
    }
  };

  // ===== YPJ-228(spec 0419):保存视图拉取/应用/保存/删除 =====
  // 视图列表失败静默(下拉退化为空;保存/应用各自报错)
  useEffect(() => {
    api<GanttSavedView[]>(`/api/projects/${key}/views`)
      .then((vs) =>
        setSavedViews(vs.filter((v) => v.filters?.kind === "gantt")),
      )
      .catch(() => {});
  }, [key]);

  /** 应用视图:载荷原样写回 state(0419 §4;scopeIds 不清洗);267 机器会随 state 变化持久到项目键。 */
  const applySavedView = (viewId: string) => {
    setSelectedView(viewId);
    const f = savedViews.find((v) => v.viewId === viewId)?.filters;
    if (!f) return;
    if (f.scope) {
      setScope(f.scope);
      setScopeIds(f.scopeIds ?? []);
    }
    setZoom(typeof f.zoom === "number" ? f.zoom : null);
    setCenter(f.center ?? "");
  };

  // 另存/首存同名预检(同表格 YPJ-131:后端 409 前置拦截)
  const viewNameConflict =
    nameOpen !== null &&
    viewName.trim().length > 0 &&
    savedViews.some(
      (v) =>
        v.name === viewName.trim() &&
        !(nameOpen === "save" && v.viewId === selectedView),
    );

  async function saveCurrentView(name: string | null) {
    // name=null = 选中视图直存(不弹框);弹框路径须非空名
    const trimmed = name?.trim() ?? "";
    if (viewSaving || (name !== null && !trimmed)) return; // 防连点:双击会 POST 两次撞同名 409
    const payload = {
      filters: {
        kind: "gantt",
        scope,
        scopeIds,
        zoom,
        center: center || null,
      },
    };
    setViewSaving(true);
    setViewError("");
    try {
      if (selectedView && nameOpen !== "saveAs") {
        // 选中视图直存 = PATCH;另存 = POST 建副本(同表格语义)
        const v = await api<GanttSavedView>(
          `/api/projects/${key}/views/${selectedView}`,
          { method: "PATCH", body: JSON.stringify(payload) },
        );
        setSavedViews((prev) =>
          prev.map((x) => (x.viewId === v.viewId ? v : x)),
        );
      } else {
        const v = await api<GanttSavedView>(`/api/projects/${key}/views`, {
          method: "POST",
          body: JSON.stringify({ name: trimmed, ...payload }),
        });
        setSavedViews((prev) => [...prev, v]);
        setSelectedView(v.viewId);
      }
      setNameOpen(null);
    } catch (e) {
      setViewError(e instanceof Error ? e.message : "保存失败");
    } finally {
      setViewSaving(false);
    }
  }

  async function deleteSavedView() {
    if (!selectedView) return;
    try {
      await api(`/api/projects/${key}/views/${selectedView}`, {
        method: "DELETE",
      });
      setSavedViews((prev) => prev.filter((v) => v.viewId !== selectedView));
      setSelectedView(null);
    } catch (e) {
      setToast({
        msg: e instanceof Error ? e.message : "删除失败",
        error: true,
      });
    }
  }

  // YPJ-222(spec 0147):条上 hover 详情卡;起止显时分、工时按小时(YPJ-244:数据含时分)

  function toggle(itemId: string) {
    setCollapsed((prev) => {
      const next = new Set(prev);
      if (next.has(itemId)) next.delete(itemId);
      else next.add(itemId);
      return next;
    });
  }

  return (
    <PageShell>
      <Stack direction="row" spacing={2} alignItems="center" sx={{ mb: 2 }}>
        <Typography variant="h5">{`${String(key)} · 甘特`}</Typography>
        <Stack
          direction="row"
          spacing={0.5}
          sx={{ ml: "auto" }}
          alignItems="center"
        >
          {/* 范围选择器(YPJ-220):五选 + 二级对象选择 */}
          <Select
            size="small"
            data-testid="gantt-scope"
            value={scope}
            onChange={(e) => changeScope(e.target.value)}
            sx={{ minWidth: 96 }}
            aria-label="范围"
          >
            <MenuItem value="board">看板</MenuItem>
            <MenuItem value="group">分组</MenuItem>
            <MenuItem value="milestone">里程碑</MenuItem>
            <MenuItem value="release">发布</MenuItem>
            {/* YPJ-227(spec 0413):三种无二级选择器的扩展范围 */}
            <MenuItem value="assigned">指派给我</MenuItem>
            <MenuItem value="open">未完结</MenuItem>
            <MenuItem value="blocked">已阻塞</MenuItem>
            <MenuItem value="all">全部</MenuItem>
          </Select>
          {/* YPJ-213(spec 0414):分组选择器(树形默认 / 负责人) */}
          <Select
            size="small"
            data-testid="gantt-group-by"
            value={groupBy}
            onChange={(e) => setGroupBy(e.target.value as "tree" | "assignee")}
            sx={{ minWidth: 96 }}
            aria-label="分组"
          >
            <MenuItem value="tree">树形</MenuItem>
            <MenuItem value="assignee">负责人</MenuItem>
          </Select>
          {/* YPJ-324(spec 0411):按看板顺序串联(仅绘制;不写依赖边) */}
          <FormControlLabel
            sx={{ ml: 1 }}
            control={
              <Switch
                size="small"
                data-testid="gantt-board-chain"
                checked={chain}
                onChange={(e) => {
                  const v = e.target.checked;
                  setChain(v);
                  // 267(spec 0414):chain 随项目键 gantt.view 持久(324 全局键已被 267 store 接管)
                  patchViewState(key, { chain: v });
                }}
              />
            }
            label={<Typography variant="body2">按看板顺序串联</Typography>}
          />
          <GanttViewBar
            views={savedViews}
            selectedView={selectedView}
            onViewChange={(id) =>
              id ? applySavedView(id) : setSelectedView(null)
            }
            onSave={() => {
              setViewError("");
              if (selectedView)
                void saveCurrentView(null); // 直存不弹框(名字沿用)
              else setNameOpen("save");
            }}
            onSaveAs={() => {
              setViewError("");
              setViewName("");
              setNameOpen("saveAs");
            }}
            onDelete={() => void deleteSavedView()}
          />
          {scope === "group" && (
            <Autocomplete
              multiple
              disableCloseOnSelect // 多选:选完一项弹层保持,继续选下一项
              size="small"
              data-testid="gantt-scope-groups"
              options={groupOpts}
              getOptionLabel={(o) => o.name}
              isOptionEqualToValue={(a, b) => a.groupId === b.groupId}
              value={groupOpts.filter((g) => scopeIds.includes(g.groupId))}
              onChange={(_, v) => setScopeIds(v.map((g) => g.groupId))}
              renderInput={(params) => (
                <TextField
                  {...params}
                  placeholder="选择分组"
                  sx={{ minWidth: 180 }}
                />
              )}
            />
          )}
          {(scope === "milestone" || scope === "release") && (
            <Select
              size="small"
              displayEmpty
              data-testid={
                scope === "milestone"
                  ? "gantt-scope-milestone"
                  : "gantt-scope-release"
              }
              value={scopeIds[0] ?? ""}
              onChange={(e) =>
                setScopeIds(e.target.value ? [e.target.value] : [])
              }
              sx={{ minWidth: 160 }}
              aria-label="范围对象"
            >
              <MenuItem value="" disabled>
                {scope === "milestone" ? "选择里程碑" : "选择发布"}
              </MenuItem>
              {(scope === "milestone"
                ? msOpts.map((o) => ({ id: o.milestoneId, name: o.name }))
                : relOpts.map((o) => ({ id: o.releaseId, name: o.name }))
              ).map((o) => (
                <MenuItem key={o.id} value={o.id}>
                  {o.name}
                </MenuItem>
              ))}
            </Select>
          )}
          {/* 缩放控件(v2 连续系数):− / + ;Ctrl+滚轮亦可(锚点=鼠标) */}
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-zoom-out"
            aria-label="缩小"
            onClick={() => zoomTo(axis.pxPerDay / ZOOM_STEP)}
          >
            −
          </Button>
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-zoom-in"
            aria-label="放大"
            onClick={() => zoomTo(axis.pxPerDay * ZOOM_STEP)}
          >
            +
          </Button>
          {/* 全览:回到缺省视窗(fit+下限;宽区间下不再压满一屏,YPJ-234) */}
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-fit"
            onClick={() => {
              setZoom(null);
              setCenter("");
            }}
          >
            全览
          </Button>
          {/* YPJ-210(spec 0412):基线灰描边框开关(缺省开,不持久化) */}
          <Button
            size="small"
            variant={showBaseline ? "outlined" : "text"}
            data-testid="gantt-baseline-toggle"
            onClick={() => setShowBaseline((v) => !v)}
          >
            {t.gantt.baseline}
          </Button>
          {/* 今日回中(YPJ-234 案乙:只居中不重置缩放;回缺省缩放用「全览」) */}
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-today"
            onClick={centerOnToday}
          >
            今日
          </Button>
          {/* 视点日导航:◀ 前一天 / 后一天 ▶ / 指定日期 */}
          <Stack
            direction="row"
            spacing={0.5}
            alignItems="center"
            data-testid="gantt-center-nav"
          >
            <Button
              size="small"
              variant="outlined"
              data-testid="gantt-center-prev"
              onClick={() => shiftCenter(-1)}
            >
              ◀
            </Button>
            <DateInput
              ariaLabel="视点日"
              size="small"
              value={center}
              onChange={(v) => setCenter(v)}
              sx={{ width: 160 }}
            />
            <Button
              size="small"
              variant="outlined"
              data-testid="gantt-center-next"
              onClick={() => shiftCenter(1)}
            >
              ▶
            </Button>
          </Stack>
          {/* spec 0165 SRS §3.6:图例浮层(条五色 + 底色三分类) */}
          <LegendPopover />
          {/* YPJ-215(spec 0420):导出 PNG / 打印 PDF(打印窗口放捕获图) */}
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-export-png"
            disabled={exporting}
            onClick={() => void exportGantt("png")}
          >
            {t.gantt.exportPng}
          </Button>
          <Button
            size="small"
            variant="outlined"
            data-testid="gantt-print"
            disabled={exporting}
            onClick={() => void exportGantt("print")}
          >
            {t.gantt.print}
          </Button>
        </Stack>
      </Stack>

      {rows === null ? (
        <Typography color="text.secondary">加载中…</Typography>
      ) : rows.length === 0 ? (
        <Typography color="text.secondary">{t.projects.empty}</Typography>
      ) : (
        <>
          <UnscheduledGroup
            unscheduled={unscheduled}
            showUnscheduled={showUnscheduled}
            onToggle={() => setShowUnscheduled((v) => !v)}
            projectKey={key}
          />

          {/* 双面板(YPJ-236):标题列独立横滚+右边线+异色底;甘特区缩放横滚;纵向行对齐 */}
          <div ref={chartRef}>
            <Stack
              direction="row"
              sx={{
                border: "1px solid",
                borderColor: "divider",
                borderRadius: 1,
                overflow: "hidden",
                alignItems: "stretch",
              }}
            >
              <TitleColumn
                titleW={titleW}
                headerRows={axis.headerRows}
                bandHeight={flagBandH}
                mainRows={mainRows}
                completedRows={completedRows}
                showCompleted={showCompleted}
                onToggleCompleted={toggleCompleted}
                collapsed={collapsed}
                toggle={toggle}
                hasKid={hasKid}
                tintOf={tintOf}
                projectKey={key}
                lanes={lanes}
              />
              <Splitter
                titleW={titleW}
                splitting={splitting}
                onSplitMouseDown={onSplitMouseDown}
                persistTitleW={persistTitleW}
              />
              <GanttChart
                axis={axis}
                mainRows={mainRows}
                completedRows={completedRows}
                scheduled={scheduled}
                showCompleted={showCompleted}
                showBaseline={showBaseline}
                onToggleCompleted={toggleCompleted}
                collapsed={collapsed}
                hasKid={hasKid}
                tintOf={tintOf}
                summaryOf={summaryOf}
                descendantsOf={descendantsOf}
                groupStartOf={groupStartOf}
                borrowAnchorOf={borrowAnchorOf}
                dependencies={dependencies}
                criticalPath={criticalPath}
                xOf={xOf}
                xOfT={xOfT}
                xEndOf={xEndOf}
                wd={wd}
                pullDefault={pullDefault}
                scrollRef={scrollRef}
                projectKey={key}
                ms={msOpts}
                rel={relOpts}
                onDragCommit={onDragCommit}
                onDragError={(msg) => setToast({ msg, error: true })}
                lanes={lanes}
              />
            </Stack>
          </div>
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ mt: 1, display: "block" }}
          >
            蓝竖线 = 今天 · 菱形 = 里程碑(只有截止日期) · 红色 = 超期 · 橙横条 =
            父汇总(子孙并集,折叠显 +N 子任务) · 列 = 24h 钟表轴(条长 ∝ 钟表跨度)
            · 上条 = 计划(蓝) / 下条 = 实际 (绿,深色 = 清单完成率) · 绿填充 =
            已流逝(进行中,今天 vs due,用实际 色覆盖计划) · 蓝点 =
            依赖锚点落位(无 start 无 due) · On time/±Nh/±Nd =
            偏移徽标(仅完成行,提前绿/延期红) · 悬停条看详情 · Ctrl+滚轮或 ± 缩放
            · 「今日」回中今天 · 竖线 =
            里程碑/发布时点(虚=计划,实=已发布;旗标可点跳管理页) ·
            按负责人分组时红带 = 同成员计划时间重叠(超载)
          </Typography>
          <Snackbar
            open={toast !== null}
            autoHideDuration={6000}
            onClose={() => setToast(null)}
            anchorOrigin={{ vertical: "bottom", horizontal: "center" }}
          >
            <Alert
              data-testid="gantt-drag-toast"
              severity={toast?.error ? "error" : "warning"}
              onClose={() => setToast(null)}
            >
              {toast?.msg}
            </Alert>
          </Snackbar>
          <ViewNameDialog
            open={nameOpen !== null}
            mode={nameOpen === "saveAs" ? "saveAs" : "save"}
            viewName={viewName}
            onNameChange={setViewName}
            nameConflict={viewNameConflict}
            saving={viewSaving}
            error={viewError}
            onClose={() => setNameOpen(null)}
            onSave={() => void saveCurrentView(viewName)}
          />
        </>
      )}
    </PageShell>
  );
}
