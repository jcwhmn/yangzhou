"use client";

import { Box, Button, Chip, Tooltip, Typography } from "@mui/material";
import Link from "next/link";
import { Fragment, type RefObject, useEffect, useRef, useState } from "react";
import {
  DAY,
  type GanttDependency,
  type GanttRow,
  type HeaderRow,
} from "./types";
import {
  estimateHoursOf,
  offsetBadge,
  planSpanOf,
} from "./utils/timeCalculations";
import { HoverCard } from "./components/HoverCard";
import { TimelineHeader } from "./components/TimelineHeader";
import { TodayLine } from "./components/TodayLine";
import { SummaryBar } from "./components/SummaryBar";
import { PlanBar } from "./components/PlanBar";
import { BaselineBar } from "./components/BaselineBar";
import { ActualBar } from "./components/ActualBar";
import { OffsetBadge } from "./components/OffsetBadge";
import { MilestoneLines } from "./components/MilestoneLines";
import DepArrows from "./components/DepArrows";
import { buildArrows, type RowEnd } from "./utils/depsGeometry";
import { GridLines } from "./components/GridLines";
import { baselineGeometry } from "./utils/baseline";
import {
  canDrag,
  offsetDays,
  previewLabel,
  previewOffsets,
  shiftDates,
  stretchDates,
  type DragEdge,
} from "./utils/dragEdit";
import { type MilestoneMarker, type ReleaseMarker } from "./types";
import type { AssigneeLane } from "./utils/assigneeGrouping";

/** 甘特面板:缩放/横滚;今日线、条、状态章(YPJ-249 自 page.tsx 原样搬出,零语义变化)。
 * renderGanttRow 壳(几何计算+组装)留此,条形子块已拆 components/。
 * As-built 偏差:axis prop 取结构子型(timelineW/headerRows/todayX),整体仍由 useTimelineScale 返回、page 持有;
 * setShowCompleted → onToggleCompleted(与 TitleColumn 同式);page 的 key → projectKey(href 逐字节不变);
 * scrollRef 由 page 持有传入(useGanttInteraction 消费)。 */
export function GanttChart({
  axis,
  mainRows,
  completedRows,
  scheduled,
  showCompleted,
  showBaseline,
  onToggleCompleted,
  collapsed,
  hasKid,
  tintOf,
  summaryOf,
  descendantsOf,
  groupStartOf,
  borrowAnchorOf,
  dependencies,
  criticalPath = [],
  xOf,
  xOfT,
  xEndOf,
  wd,
  pullDefault,
  scrollRef,
  projectKey,
  ms,
  rel,
  onDragCommit,
  onDragError,
  lanes = null,
}: {
  axis: {
    timelineW: number;
    headerRows: HeaderRow[];
    todayX: number;
    start: Date;
    endT: number;
    /** YPJ-209(spec 0404):拖拽日对齐的像素/天换算 */
    pxPerDay: number;
  };
  mainRows: GanttRow[];
  completedRows: GanttRow[];
  scheduled: GanttRow[];
  showCompleted: boolean;
  /** YPJ-210(spec 0412):基线灰描边框开关(工具栏控制,缺省开) */
  showBaseline: boolean;
  onToggleCompleted: () => void;
  collapsed: Set<string>;
  hasKid: (r: GanttRow) => boolean;
  /** spec 0165:行底色(父行/非 item 状态行 → null 透明) */
  tintOf: (r: GanttRow) => string | null;
  summaryOf: (itemId: string) => [string, string] | null;
  descendantsOf: (itemId: string) => number;
  groupStartOf: (r: GanttRow) => string | null;
  /** YPJ-323(spec 0406):借锚时刻(页面加载 now);未开始无父锚票仍归未排期组(§5.4) */
  borrowAnchorOf: (r: GanttRow) => string | null;
  /** YPJ-260(spec 0408):FS 依赖边(两端都在 rows 内,后端已过滤) */
  dependencies: GanttDependency[];
  /** YPJ-211(spec 0415):关键路径 itemId(首→末;空=无) */
  criticalPath?: string[];
  xOf: (date: string | null) => number | null;
  xOfT: (t: number) => number;
  xEndOf: (due: string | null) => number | null;
  wd: [number, number, boolean] | null;
  /** YPJ-216(SRS 4.4):甘特缺省画图输入——缺省预估(项目设置→中档)与组开始偏移分钟;仅绘制用,不写回票 */
  pullDefault: { estV: number; estU: string; offMin: number } | null;
  scrollRef: RefObject<HTMLDivElement | null>;
  projectKey: string;
  ms: MilestoneMarker[];
  rel: ReleaseMarker[];
  /** YPJ-209(spec 0404):松手提交(失败抛错 → 回弹 + 错误 toast) */
  onDragCommit: (
    r: GanttRow,
    patch: { startDate?: string; dueDate?: string },
  ) => Promise<void>;
  onDragError: (message: string) => void;
  /** YPJ-213(spec 0414):负责人模式成员组;null=树形原路径 */
  lanes?: AssigneeLane[] | null;
}) {
  // YPJ-260(spec 0408):端点注册表——行渲染时顺序登记(坐标推算,不做 DOM 测量)
  const rowEnds: Record<string, RowEnd | undefined> = {};
  // YPJ-211(spec 0415):关键路径集合(每渲染重建,O(n),行数级别可忽略)
  const criticalIds = new Set(criticalPath);
  // YPJ-213(spec 0414 S2):渲染与超载共用同一几何口径(planSpanOf)
  const spanCtx = { wd, pullDefault, borrowAnchorOf };
  const overloadBands: {
    top: number;
    height: number;
    intervals: [number, number][];
  }[] = [];
  let rowCursor = 0;
  const ROW_H = 44; // 与下方行 minHeight 一致(几何推算的唯一布局假设)
  // YPJ-209:拖拽态存 ref(move/up 走 window 级监听,不依赖 setPointerCapture ——
  //  实测捕获在 React 重渲染后丢失,拖到第 5 个 pointermove 事件流就断)e2e 实锤。
  const dragRef = useRef<{
    r: GanttRow;
    edge: DragEdge;
    startX: number;
    days: number;
  } | null>(null);
  const [drag, setDrag] = useState<{
    itemId: string;
    edge: DragEdge;
    days: number;
  } | null>(null);
  const skipClickRef = useRef(false); // 拖拽结束后的那次 click 不发导航

  // move/up/Esc 全部挂 window:指针离开条/行重渲染/节点替换都不影响•
  useEffect(() => {
    const onMove = (e: PointerEvent) => {
      const d = dragRef.current;
      if (!d) return;
      const days = offsetDays(e.clientX - d.startX, axis.pxPerDay);
      if (days === d.days) return;
      d.days = days;
      setDrag({ itemId: d.r.itemId, edge: d.edge, days });
    };
    const finish = (days: number, cancel: boolean) => {
      const d = dragRef.current;
      dragRef.current = null;
      setDrag(null);
      if (!d || cancel || days === 0) return; // Esc / 点选:不提交
      const patch =
        d.edge === "body"
          ? shiftDates(d.r, days)
          : stretchDates(d.r, d.edge, days);
      if (!patch) return;
      skipClickRef.current = true;
      onDragCommit(d.r, patch).catch((err: unknown) =>
        onDragError(err instanceof Error ? err.message : "保存失败"),
      );
    };
    const onUp = (e: PointerEvent) => {
      const d = dragRef.current;
      if (!d) return;
      finish(offsetDays(e.clientX - d.startX, axis.pxPerDay), false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && dragRef.current) finish(0, true);
    };
    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("keydown", onKey);
    return () => {
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("keydown", onKey);
    };
  }, [axis.pxPerDay, onDragCommit, onDragError]);

  const renderGanttRow = (r: GanttRow) => {
    const rowCenterY = rowCursor + ROW_H / 2;
    rowCursor += ROW_H;
    const isFinal = r.statusType === "FINAL";
    const summary = hasKid(r) ? summaryOf(r.itemId) : null;
    const summaryLeft = summary ? (xOf(summary[0]) ?? 0) : 0;
    const summaryWidth =
      summary !== null
        ? Math.max((xEndOf(summary[1]) ?? 0) - summaryLeft, 1.2)
        : 0;
    // 有子孙的父行只画汇总条,不画自有条
    const drawOwn = !hasKid(r);
    // YPJ-244(spec 0151 五):渲染规则 v2——case 2×2 分型 × 3 状态(用户 Obsidian 2026-11-20)
    const wsm = wd?.[0] ?? 0;
    const wem = wd?.[1] ?? 1440;
    // YPJ-216(SRS 4.4):无预估 → 项目缺省预估(仅绘制);无开始 → 组开始+偏移
    const estH =
      estimateHoursOf(r.estimateValue, r.estimateUnit, wsm, wem) ??
      (pullDefault
        ? estimateHoursOf(pullDefault.estV, pullDefault.estU, wsm, wem)
        : null);
    const startAnchor = r.startDate ?? r.anchorDate ?? null;
    const caseNo =
      !estH && startAnchor === null
        ? 1
        : estH && startAnchor === null
          ? 2
          : !estH
            ? 3
            : 4;
    // 0377(YPJ-635):actualEnd 非空 ⟺ 当前轮已完成(statusType 必 FINAL),返工行形态消亡(SRS §6.6 反向修订)
    const doing = r.actualStart !== null && r.actualEnd === null;
    // YPJ-213(spec 0414 S2):几何推导收进 planSpanOf(渲染与超载共用同一口径,防两套算法漂移)
    const span = planSpanOf(r, spanCtx);
    const planT = span?.startT ?? null;
    const planIsBar = span?.isBar ?? false;
    const planEndT = span !== null && span.isBar ? span.endT : null;
    const dueOnly = span?.dueOnly ?? false; // 里程碑菱形(既有,不进矩阵)
    const left = planT === null ? 0 : xOfT(planT);
    const right = planEndT === null ? left : xOfT(planEndT);
    // 零时长条最小 3px 可见(YPJ-229;due-only 菱形是标记不受影响)
    const width = planT !== null ? Math.max(right - left, 3) : 0;
    // YPJ-210(spec 0412):基线几何(叶行才画;任一端空不画)
    const baseline = baselineGeometry(r, showBaseline, drawOwn, xOfT);
    // YPJ-260(spec 0408):登记 FS 端点——父行用汇总条、叶行用自有条/点;无可见几何 → 不登记(箭头不画)
    const endLeft = summary !== null ? summaryLeft : left;
    const endRight =
      summary !== null ? summaryLeft + summaryWidth : left + width;
    if (summary !== null || (drawOwn && planT !== null))
      rowEnds[r.itemId] = { left: endLeft, right: endRight, y: rowCenterY };
    // YPJ-222(spec 0147):实际条(叶+有迁出史;due-only 行不画)+ 清单遮罩 + 偏移徽标
    // YPJ-244(spec 0151)H5:实际层与计划 start 解耦——actualStart 有即画
    const act = drawOwn && r.actualStart !== null;
    const actLeft = act ? (xOf(r.actualStart) ?? 0) : 0;
    const actRight = act
      ? Math.max(
          r.actualEnd
            ? (xEndOf(r.actualEnd) ?? actLeft)
            : Math.max(axis.todayX, actLeft),
          actLeft,
        )
      : 0;
    const actWidth = act ? Math.max(actRight - actLeft, 3) : 0;
    const actColor = isFinal ? "success.main" : "warning.main"; // 五:颜色3 绿=完成实际 / 颜色2 黄=进行中实际(0377 返工行消亡)
    const actPct =
      r.checklistTotal && r.checklistDone !== null
        ? Math.min(Math.round((r.checklistDone / r.checklistTotal) * 100), 100)
        : null;
    // YPJ-255(spec 0159,2026-11-22 拍板):黄覆盖 = 进度,完全在计划条上、与日历/actualStart 无关——
    // 占比:清单完成率优先;无清单用工时/Estimate(estH 口径同计划条钟表长);皆无则无覆盖。A47:提前开工行(计划条在未来)覆盖照画(原时间流逝口径废除)。
    // 皆无则无覆盖。A47:提前开工行(计划条在未来)覆盖照画(原时间流逝口径废除)。
    // 超期仍由红条表达,不再「覆盖满条」(SRS §6.2 连带修订)。
    const estHours = estH;
    const fillPct =
      (r.checklistTotal ?? 0) > 0
        ? Math.min(100, (r.checklistDone! / r.checklistTotal!) * 100)
        : estHours !== null && r.totalMinutes > 0
          ? Math.min(100, (r.totalMinutes / 60 / estHours) * 100)
          : null;
    const fillW =
      doing && planIsBar && fillPct !== null ? (width * fillPct) / 100 : 0;
    // YPJ-244(spec 0151)H5:直建 FINAL(actualComplete 有而 actualStart 无)→ 完成点
    const completeDot =
      drawOwn && isFinal && r.actualStart === null && r.actualEnd !== null;
    const badge = offsetBadge(r);
    const badgeLeft =
      Math.max(planT !== null ? right : left + 12, act ? actRight : 0) + 6;
    // YPJ-209(spec 0404 §3):可拖 = 叶计划条 + 非 FINAL + start/due 双有
    const draggable = drawOwn && planIsBar && canDrag(r, hasKid(r));
    const myDrag = drag !== null && drag.itemId === r.itemId ? drag : null;
    const preview =
      myDrag !== null && myDrag.days !== 0
        ? {
            ...previewOffsets(myDrag.edge, myDrag.days, axis.pxPerDay),
            label: previewLabel(r, myDrag.edge, myDrag.days),
          }
        : { left: 0, width: 0, label: null };
    return (
      <Box
        key={r.itemId}
        sx={{
          position: "relative",
          borderBottom: "1px solid",
          borderColor: "divider",
          minHeight: 44,
          display: "flex",
          alignItems: "center",
          bgcolor: tintOf(r) ?? "transparent", // spec 0165:状态底色(父行 null=透明)
          "&:hover": { bgcolor: "action.hover" },
        }}
      >
        {/* 条区(固定像素宽;必须整行高——曾缺 stretch 致零高居中:今日线不可见、徽标/完成点溢出下一行,A44) */}
        <Box
          sx={{
            position: "relative",
            width: axis.timelineW,
            flexShrink: 0,
            flex: 1,
            alignSelf: "stretch",
          }}
        >
          <TodayLine todayX={axis.todayX} timelineW={axis.timelineW} />
          <SummaryBar
            summary={summary}
            summaryLeft={summaryLeft}
            summaryWidth={summaryWidth}
            collapsed={collapsed.has(r.itemId)}
            descendants={descendantsOf(r.itemId)}
            number={r.number}
          />
          {baseline && (
            <BaselineBar
              number={r.number}
              left={baseline.left}
              width={baseline.width}
            />
          )}
          <PlanBar
            r={r}
            visible={drawOwn && planT !== null}
            isFinal={isFinal}
            left={left}
            width={width}
            planIsBar={planIsBar}
            dueOnly={dueOnly}
            caseNo={caseNo}
            fillW={fillW}
            preview={preview}
            critical={criticalIds.has(r.itemId)}
          />
          <ActualBar
            visible={act && !(doing && planIsBar)}
            left={actLeft}
            width={actWidth}
            color={actColor}
            actPct={actPct}
            isFinal={isFinal}
            completeDot={completeDot}
            completeLeft={(xEndOf(r.actualEnd) ?? 0) - 5}
            number={r.number}
          />
          <OffsetBadge badge={badge} left={badgeLeft} number={r.number} />
          <Link
            prefetch={false}
            href={`/p/${projectKey}/i/${r.number}?from=gantt`}
            onClick={(e) => {
              // 拖拽结束的那次 click 只吞掉,不跳详情
              if (skipClickRef.current) {
                skipClickRef.current = false;
                e.preventDefault();
                e.stopPropagation();
              }
            }}
            style={{
              position: "absolute",
              left: 0,
              top: 0,
              right: 0,
              bottom: 0,
              display: "block",
            }}
            aria-label={r.number}
          >
            {/* hover 详情卡命中区 = 条/点矩形(YPJ-222;其余区域仍整块直进详情) */}
            {drawOwn &&
              (planT !== null ||
                (r.actualStart !== null && r.actualEnd === null)) && (
                <Tooltip title={<HoverCard r={r} wd={wd} />}>
                  <Box
                    data-testid={`gantt-hover-plan-${r.number}`}
                    onPointerDown={
                      draggable
                        ? (e) => {
                            const rect =
                              e.currentTarget.getBoundingClientRect();
                            const x = e.clientX - rect.left;
                            // 两端 8px 热区;条太窄(<24px)时只允许拖身(否则无法平移)
                            const edge: DragEdge =
                              rect.width < 24
                                ? "body"
                                : x <= 8
                                  ? "start"
                                  : x >= rect.width - 8
                                    ? "due"
                                    : "body";
                            dragRef.current = {
                              r,
                              edge,
                              startX: e.clientX,
                              days: 0,
                            };
                            setDrag({ itemId: r.itemId, edge, days: 0 });
                            // 关键:热区在 <a> 内,不阻默认会在拖几像素后启动原生拖拽(HTML5 dragstart)
                            // → pointercancel → 事件流断在第一个 8px 内(e2e 实锤:只收到 4 个 pointermove)
                            e.preventDefault();
                          }
                        : undefined
                    }
                    sx={{
                      position: "absolute",
                      left,
                      top: 5,
                      width: Math.max(width, 12),
                      height: 12,
                      ...(draggable
                        ? { cursor: "grab", touchAction: "none" }
                        : {}),
                    }}
                  />
                </Tooltip>
              )}
            {act && (
              <Tooltip title={<HoverCard r={r} wd={wd} />}>
                <Box
                  data-testid={`gantt-hover-act-${r.number}`}
                  sx={{
                    position: "absolute",
                    left: actLeft,
                    top: 24,
                    width: actWidth,
                    height: 12,
                  }}
                />
              </Tooltip>
            )}
            {summary && (
              <Tooltip title={<HoverCard r={r} wd={wd} />}>
                <Box
                  sx={{
                    position: "absolute",
                    left: summaryLeft,
                    top: 4,
                    width: summaryWidth,
                    height: 8,
                  }}
                />
              </Tooltip>
            )}
          </Link>
        </Box>

        <Chip
          label={r.statusName}
          size="small"
          variant="outlined"
          sx={{ mr: 1, height: 20, position: "sticky", right: 0 }}
        />
      </Box>
    );
  };

  return (
    <>
      {/* 甘特面板:缩放/横滚;今日线、条、状态章 */}
      <Box
        ref={scrollRef}
        data-testid="gantt-scroll"
        sx={{
          position: "relative",
          flex: 1,
          minWidth: 0,
          overflowX: "auto",
          overflowY: "hidden",
        }}
      >
        <Box sx={{ width: axis.timelineW, minWidth: "100%" }}>
          {/* header 自适应 2–3 行(月/周/日/时,自上而下粗→细) */}
          <TimelineHeader headerRows={axis.headerRows} />

          {/* YPJ-221:旗标带+竖线的定位基准(线 top:0→bottom:0 覆盖带+行区,含完成组) */}
          <Box sx={{ position: "relative" }}>
            {/* YPJ-239:日/周界淡分割线,条下层 */}
            <GridLines headerRows={axis.headerRows} />
            <MilestoneLines
              ms={ms}
              rel={rel}
              xOf={xOf}
              projectKey={projectKey}
              range={[+axis.start, axis.endT]}
            />

            {scheduled.length === 0 && (
              <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>
                暂无已排期 item——在详情页填起止日期后出现在这里。
              </Typography>
            )}

            {lanes === null
              ? mainRows.map(renderGanttRow)
              : lanes.map((lane) => {
                  const groupTop = rowCursor;
                  rowCursor += ROW_H; // 组头空行占高(否则依赖箭头 y 错位)
                  const rowsEls = lane.rows.map(renderGanttRow);
                  if ((lane.overloads?.length ?? 0) > 0)
                    overloadBands.push({
                      top: groupTop,
                      height: rowCursor - groupTop,
                      intervals: lane.overloads!,
                    });
                  return (
                    <Fragment key={lane.assignee ?? "__unassigned__"}>
                      <Box
                        data-testid={`gantt-group-row-${lane.assignee ?? "unassigned"}`}
                        sx={{
                          minHeight: 44,
                          borderBottom: "1px solid",
                          borderColor: "divider",
                        }}
                      />
                      {rowsEls}
                    </Fragment>
                  );
                })}
            {completedRows.length > 0 && (
              <Box
                sx={{
                  minHeight: 44,
                  borderBottom: "1px solid",
                  borderColor: "divider",
                  display: "flex",
                  alignItems: "center",
                }}
              >
                <Button
                  size="small"
                  data-testid="gantt-completed-group-bar"
                  onClick={onToggleCompleted}
                  sx={{ ml: 1 }}
                >
                  {showCompleted ? "▼" : "▶"} 已完成({completedRows.length})
                </Button>
              </Box>
            )}
            {/* YPJ-260:完成组折叠条本身不登记端点,但占一行高——推进光标以保下方行 y 正确 */}
            {completedRows.length > 0 && ((rowCursor += ROW_H), null)}
            {showCompleted && completedRows.map((r) => renderGanttRow(r))}
            {/* YPJ-213(spec 0414 S2):超载红带(行渲染后、箭头层前;不拦 hover/点击) */}
            {overloadBands.map((b, i) =>
              b.intervals.map(([s, e], j) => (
                <Box
                  key={`${i}-${j}`}
                  data-testid="gantt-overload-band"
                  sx={{
                    position: "absolute",
                    left: xOfT(s),
                    width: Math.max(xOfT(e) - xOfT(s), 2),
                    top: b.top,
                    height: b.height,
                    bgcolor: "error.main",
                    opacity: 0.15,
                    pointerEvents: "none",
                  }}
                />
              )),
            )}
            {/* YPJ-260(spec 0408):FS 箭头覆盖层(行渲染后登记端点,pointer-events:none) */}
            <DepArrows
              arrows={buildArrows(dependencies, rowEnds)}
              width={axis.timelineW}
              height={rowCursor}
            />
          </Box>
        </Box>
      </Box>
    </>
  );
}
