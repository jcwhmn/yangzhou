"use client";

import {
  Box,
  Button,
  MenuItem,
  Select,
  Stack,
  Typography,
} from "@mui/material";
import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { PageShell } from "@/components/PageShell";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import { ZOOM_STEP, type GanttRow } from "../p/[key]/gantt/types";
import { useTimelineScale } from "../p/[key]/gantt/hooks/useTimelineScale";
import { TimelineHeader } from "../p/[key]/gantt/components/TimelineHeader";
import { GridLines } from "../p/[key]/gantt/components/GridLines";
import { TodayLine } from "../p/[key]/gantt/components/TodayLine";
import { laneEnvelope } from "./utils/laneEnvelope";

const TITLE_W = 240;
const LANE_H = 44;
const SCOPES = ["all", "assigned", "open", "blocked"] as const;
type Scope = (typeof SCOPES)[number];

type ProjectDto = {
  projectId: string;
  key: string;
  name: string;
  archived: boolean;
};
type Lane = {
  key: string;
  name: string;
  rows: GanttRow[];
  envelope: { start: string; due: string } | null;
  failed: boolean;
};

const noStart = () => null;
const noSummary = () => null;
const noSave = () => {};

function laneRow(lane: Lane): GanttRow {
  return {
    itemId: lane.key,
    parentItemId: null,
    number: lane.key,
    title: lane.name,
    startDate: lane.envelope?.start ?? null,
    dueDate: lane.envelope?.due ?? null,
    statusName: "",
    statusType: null,
    overdue: false,
    blocked: false,
    estimateValue: null,
    estimateUnit: null,
    depth: 0,
    actualStart: null,
    actualEnd: null,
    anchorDate: null,
    statusPosition: 0,
    boardOrder: null,
    assigneeName: null,
    checklistDone: null,
    checklistTotal: null,
    totalMinutes: 0,
    baselineStartDate: null,
    baselineDueDate: null,
  };
}

/** YPJ-214(spec 0417):工作区级多项目 roadmap——每项目一条泳道包络条;只读,复用甘特 S2 视口。 */
export default function RoadmapPage() {
  const [projects, setProjects] = useState<ProjectDto[] | null>(null);
  const [loadError, setLoadError] = useState("");
  const [lanes, setLanes] = useState<Lane[]>([]);
  const [scope, setScope] = useState<Scope>("all");
  const [loading, setLoading] = useState(true);
  const seqRef = useRef(0);

  useEffect(() => {
    api<ProjectDto[]>("/api/projects")
      .then((ps) => setProjects(ps.filter((p) => !p.archived)))
      .catch(() => {
        setProjects([]);
        setLoadError(t.roadmap.error);
        setLoading(false);
      });
  }, []);

  useEffect(() => {
    if (projects === null) return;
    const seq = ++seqRef.current;
    if (projects.length === 0) {
      setLanes([]);
      setLoading(false);
      return;
    }
    setLoading(true);
    Promise.all(
      projects.map(async (p): Promise<Lane> => {
        try {
          const data = await api<{ rows: GanttRow[] }>(
            `/api/projects/${p.key}/gantt?scope=${scope}`,
          );
          const rows = data.rows ?? [];
          return {
            key: p.key,
            name: p.name,
            rows,
            envelope: laneEnvelope(rows),
            failed: false,
          };
        } catch {
          return {
            key: p.key,
            name: p.name,
            rows: [],
            envelope: null,
            failed: true,
          };
        }
      }),
    ).then((ls) => {
      if (seq !== seqRef.current) return;
      setLanes(ls);
      setLoading(false);
    });
  }, [projects, scope]);

  const scrollRef = useRef<HTMLDivElement>(null);
  const [containerW, setContainerW] = useState(0);
  const showBoard = projects !== null && projects.length > 0;
  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    const measure = () => setContainerW(el.clientWidth);
    measure();
    const ro =
      typeof ResizeObserver === "undefined"
        ? null
        : new ResizeObserver(measure);
    ro?.observe(el);
    return () => ro?.disconnect();
  }, [showBoard]);

  const [zoom, setZoom] = useState<number | null>(null);
  const [center, setCenter] = useState("");
  const saveView = useCallback(() => {}, []);
  const laneRows = useMemo(() => lanes.map(laneRow), [lanes]);
  const { axis, zoomTo, centerOnToday, xOf, xEndOf } = useTimelineScale({
    rows: laneRows,
    wd: null,
    zoom,
    setZoom,
    center,
    setCenter,
    containerW,
    scrollRef,
    groupStartOf: noStart,
    borrowAnchorOf: noStart,
    summaryOf: noSummary,
    saveView,
    projectKey: "roadmap",
  });

  return (
    <PageShell>
      <Stack
        direction="row"
        spacing={1}
        alignItems="center"
        sx={{ mb: 2 }}
        flexWrap="wrap"
        useFlexGap
      >
        <Typography variant="h5">{t.roadmap.title}</Typography>
        <Select
          size="small"
          data-testid="roadmap-scope"
          aria-label={t.roadmap.scope}
          value={scope}
          onChange={(e) => setScope(e.target.value as Scope)}
          sx={{ minWidth: 110 }}
        >
          <MenuItem value="all">{t.roadmap.scopeAll}</MenuItem>
          <MenuItem value="assigned">{t.roadmap.scopeAssigned}</MenuItem>
          <MenuItem value="open">{t.roadmap.scopeOpen}</MenuItem>
          <MenuItem value="blocked">{t.roadmap.scopeBlocked}</MenuItem>
        </Select>
        <Stack direction="row" spacing={0.5} sx={{ ml: "auto" }}>
          <Button
            size="small"
            variant="outlined"
            data-testid="roadmap-zoom-out"
            aria-label={t.roadmap.zoomOut}
            onClick={() => zoomTo(axis.pxPerDay / ZOOM_STEP)}
          >
            −
          </Button>
          <Button
            size="small"
            variant="outlined"
            data-testid="roadmap-zoom-in"
            aria-label={t.roadmap.zoomIn}
            onClick={() => zoomTo(axis.pxPerDay * ZOOM_STEP)}
          >
            +
          </Button>
          <Button
            size="small"
            variant="outlined"
            data-testid="roadmap-fit"
            onClick={() => zoomTo(axis.fit)}
          >
            {t.roadmap.fit}
          </Button>
          <Button
            size="small"
            variant="outlined"
            data-testid="roadmap-today"
            onClick={centerOnToday}
          >
            {t.roadmap.today}
          </Button>
        </Stack>
      </Stack>

      {loadError && (
        <Typography color="error" sx={{ mb: 1 }}>
          {loadError}
        </Typography>
      )}
      {projects === null ? (
        <Typography color="text.secondary">{t.roadmap.loading}</Typography>
      ) : projects.length === 0 ? (
        <Typography color="text.secondary">{t.roadmap.empty}</Typography>
      ) : (
        <>
          {loading && (
            <Typography
              variant="caption"
              color="text.secondary"
              sx={{ display: "block", mb: 1 }}
            >
              {t.roadmap.loading}
            </Typography>
          )}
          <Box
            sx={{
              border: "1px solid",
              borderColor: "divider",
              borderRadius: 1,
              display: "flex",
              alignItems: "flex-start",
              overflow: "hidden",
            }}
          >
            <Box
              sx={{
                width: TITLE_W,
                flexShrink: 0,
                borderRight: "1px solid",
                borderColor: "divider",
              }}
            >
              <Box
                sx={{
                  height: axis.headerRows.length * 24,
                  display: "flex",
                  alignItems: "center",
                  px: 1,
                  borderBottom: "1px solid",
                  borderColor: "divider",
                }}
              >
                <Typography variant="caption" color="text.secondary">
                  {t.roadmap.projectColumn}
                </Typography>
              </Box>
              {lanes.map((lane) => (
                <Box
                  key={lane.key}
                  component={Link}
                  prefetch={false}
                  href={`/p/${lane.key}/gantt`}
                  data-testid={`roadmap-lane-${lane.key}`}
                  sx={{
                    height: LANE_H,
                    px: 1,
                    display: "flex",
                    alignItems: "center",
                    gap: 1,
                    borderBottom: "1px solid",
                    borderColor: "divider",
                    textDecoration: "none",
                    color: "inherit",
                    "&:hover": { bgcolor: "action.hover" },
                  }}
                >
                  <Typography
                    component="span"
                    variant="caption"
                    sx={{
                      fontWeight: 700,
                      color: "primary.main",
                      fontFamily: "monospace",
                    }}
                  >
                    {lane.key}
                  </Typography>
                  <Typography variant="body2" noWrap sx={{ flex: 1 }}>
                    {lane.name}
                  </Typography>
                  <Typography variant="caption" color="text.secondary" noWrap>
                    {lane.failed
                      ? t.roadmap.error
                      : t.roadmap.itemCount(lane.rows.length)}
                  </Typography>
                </Box>
              ))}
            </Box>

            <Box
              ref={scrollRef}
              data-testid="roadmap-scroll"
              sx={{ flex: 1, minWidth: 0, overflowX: "auto" }}
            >
              <Box sx={{ width: axis.timelineW }}>
                <TimelineHeader headerRows={axis.headerRows} />
                <Box
                  sx={{ position: "relative", height: lanes.length * LANE_H }}
                >
                  <GridLines headerRows={axis.headerRows} />
                  <TodayLine todayX={axis.todayX} timelineW={axis.timelineW} />
                  {lanes.map((lane, i) => (
                    <Box
                      key={lane.key}
                      component={Link}
                      prefetch={false}
                      href={`/p/${lane.key}/gantt`}
                      data-testid={`roadmap-row-${lane.key}`}
                      sx={{
                        position: "absolute",
                        left: 0,
                        right: 0,
                        top: i * LANE_H,
                        height: LANE_H,
                        display: "block",
                        textDecoration: "none",
                        color: "inherit",
                        "&:hover": { bgcolor: "action.hover" },
                      }}
                    >
                      {lane.failed ? (
                        <Typography
                          variant="caption"
                          color="error"
                          sx={{ position: "absolute", left: 8, top: 14 }}
                        >
                          {t.roadmap.error}
                        </Typography>
                      ) : lane.envelope ? (
                        <Box
                          data-testid={`roadmap-bar-${lane.key}`}
                          sx={{
                            position: "absolute",
                            left: xOf(lane.envelope.start) ?? 0,
                            width: Math.max(
                              4,
                              (xEndOf(lane.envelope.due) ??
                                xOf(lane.envelope.start) ??
                                0) - (xOf(lane.envelope.start) ?? 0),
                            ),
                            top: 18,
                            height: 8,
                            borderRadius: 1,
                            bgcolor: tokens.summary,
                            opacity: 0.75,
                            pointerEvents: "none",
                          }}
                        />
                      ) : (
                        <Typography
                          variant="caption"
                          color="text.secondary"
                          sx={{ position: "absolute", left: 8, top: 14 }}
                        >
                          {t.roadmap.emptyLane}
                        </Typography>
                      )}
                    </Box>
                  ))}
                </Box>
              </Box>
            </Box>
          </Box>
        </>
      )}
    </PageShell>
  );
}
