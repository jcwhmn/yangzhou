"use client";

import {
  Box,
  Button,
  Card,
  CardContent,
  CardHeader,
  Skeleton,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from "@mui/material";
import dynamic from "next/dynamic";
import { PageShell } from "@/components/PageShell";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { api } from "@/lib/api";
// YPJ-577(spec 0340 §2.4):x-charts 改懒加载——首屏先出表格/骨架,图表包离首屏 chunk
const ChartLoading = () => <Skeleton variant="rounded" height={280} />;
const BarChart = dynamic(
  () => import("@mui/x-charts/BarChart").then((m) => m.BarChart),
  { ssr: false, loading: ChartLoading },
);
const LineChart = dynamic(
  () => import("@mui/x-charts/LineChart").then((m) => m.LineChart),
  { ssr: false, loading: ChartLoading },
);
import { t } from "@/lib/texts";

type MemberSummary = {
  memberId: string;
  displayName: string;
  totalMinutes: number;
  entryCount: number;
  humanMinutes: number;
  branchSpanMinutes: number;
};

type TypeMinutes = {
  typeKey: string;
  typeName: string;
  minutes: number;
  entryCount: number;
  humanMinutes: number;
  branchSpanMinutes: number;
};

type DayMinutes = {
  date: string;
  minutes: number;
  humanMinutes: number;
  branchSpanMinutes: number;
};

type TimeReport = {
  byMember: MemberSummary[];
  byType: TypeMinutes[];
  byDay: DayMinutes[];
};

type StatusDuration = {
  statusId: string;
  statusName: string;
  statusType: string;
  totalSeconds: number;
  visitCount: number;
  openCount: number;
  avgSeconds: number;
};

type ProjectPhaseDurations = {
  projectKey: string;
  asOf: string;
  statuses: StatusDuration[];
};

/** V8-S4 项目工时按人聚合 + YPJ-179(spec 0124)报表三图;YPJ-661(spec 0423)三口径分列。 */
export default function TimeSummaryPage() {
  const { key } = useParams<{ key: string }>();
  const [report, setReport] = useState<TimeReport | null>(null);
  const [phase, setPhase] = useState<ProjectPhaseDurations | null>(null);
  const [phaseError, setPhaseError] = useState(false);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try {
      setReport(await api<TimeReport>(`/api/projects/${key}/time-report`));
    } catch (e) {
      setError(e instanceof Error ? e.message : t.time.failed);
    }
    try {
      setPhase(
        await api<ProjectPhaseDurations>(
          `/api/projects/${key}/phase-durations`,
        ),
      );
      setPhaseError(false);
    } catch {
      setPhaseError(true);
    }
  }, [key]);

  useEffect(() => {
    load().catch((e) =>
      setError(e instanceof Error ? e.message : t.time.failed),
    );
  }, [load]);

  const summary = report?.byMember ?? null;
  const humanTotal = (summary ?? []).reduce(
    (acc, m) => acc + m.humanMinutes,
    0,
  );
  const branchTotal = (summary ?? []).reduce(
    (acc, m) => acc + m.branchSpanMinutes,
    0,
  );
  const hasMinutes = humanTotal > 0 || branchTotal > 0;

  return (
    <PageShell>
      <Stack direction="row" spacing={2} alignItems="center" sx={{ mb: 2 }}>
        <Button
          size="small"
          component={Link}
          href={`/p/${key}`}
          prefetch={false}
        >
          ← 看板
        </Button>
        <Typography variant="h5">{t.time.title(String(key))}</Typography>
        {humanTotal > 0 && (
          <Typography
            variant="h6"
            sx={{ color: "text.primary", fontWeight: 600 }}
          >
            {t.time.humanTotal}:{t.time.fmt(humanTotal)}
          </Typography>
        )}
        {branchTotal > 0 && (
          <Typography
            variant="h6"
            sx={{ color: "text.primary", fontWeight: 600 }}
          >
            {t.time.branchSpanTotal}:{t.time.fmt(branchTotal)}
          </Typography>
        )}
      </Stack>
      {error && (
        <Typography color="error" sx={{ mb: 1 }}>
          {error}
        </Typography>
      )}
      {report !== null &&
        report.byMember.length === 0 &&
        report.byType.length === 0 &&
        report.byDay.length === 0 &&
        (phase?.statuses.length ?? 0) === 0 && (
          <Typography color="text.secondary">{t.time.empty}</Typography>
        )}
      <Stack spacing={1}>
        {(summary ?? []).map((m) => (
          <Card key={m.memberId} variant="outlined">
            <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
              <Stack direction="row" spacing={2} alignItems="center">
                <Typography variant="subtitle1">{m.displayName}</Typography>
                <Typography
                  variant="body2"
                  color="text.secondary"
                  sx={{ ml: "auto" }}
                >
                  {t.time.human} {t.time.fmt(m.humanMinutes)} ·{" "}
                  {t.time.branchSpan} {t.time.fmt(m.branchSpanMinutes)} ·{" "}
                  {t.time.entries} {m.entryCount}
                </Typography>
              </Stack>
              <Box
                sx={{
                  mt: 1,
                  height: 6,
                  borderRadius: 1,
                  bgcolor: "action.hover",
                }}
              >
                {humanTotal > 0 && m.humanMinutes > 0 && (
                  <Box
                    sx={{
                      height: 6,
                      borderRadius: 1,
                      width: `${Math.round((m.humanMinutes / humanTotal) * 100)}%`,
                      bgcolor: "primary.main",
                    }}
                  />
                )}
              </Box>
            </CardContent>
          </Card>
        ))}
      </Stack>
      {report !== null && hasMinutes && (
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "1fr", md: "1fr 1fr" },
            gap: 2,
            mt: 2,
          }}
        >
          <ChartCard title={t.time.byMember}>
            <BarChart
              height={280}
              xAxis={[
                {
                  scaleType: "band",
                  data: report.byMember.map((m) => m.displayName),
                },
              ]}
              series={[
                {
                  label: t.time.human,
                  data: report.byMember.map((m) => m.humanMinutes),
                },
                {
                  label: t.time.branchSpan,
                  data: report.byMember.map((m) => m.branchSpanMinutes),
                },
              ]}
            />
          </ChartCard>
          <ChartCard title={t.time.byTypeChart}>
            <BarChart
              height={280}
              xAxis={[
                {
                  scaleType: "band",
                  data: report.byType.map((x) => x.typeName),
                },
              ]}
              series={[
                {
                  label: t.time.human,
                  data: report.byType.map((x) => x.humanMinutes),
                },
                {
                  label: t.time.branchSpan,
                  data: report.byType.map((x) => x.branchSpanMinutes),
                },
              ]}
            />
          </ChartCard>
          <ChartCard title={t.time.byDayChart}>
            <LineChart
              height={280}
              xAxis={[
                {
                  scaleType: "time",
                  data: report.byDay.map((d) => new Date(d.date)),
                },
              ]}
              series={[
                {
                  label: t.time.human,
                  data: report.byDay.map((d) => d.humanMinutes),
                  showMark: false,
                },
                {
                  label: t.time.branchSpan,
                  data: report.byDay.map((d) => d.branchSpanMinutes),
                  showMark: false,
                },
              ]}
            />
          </ChartCard>
        </Box>
      )}
      <Card variant="outlined" sx={{ mt: 2 }}>
        <CardHeader
          title={
            <Typography variant="subtitle2">{t.time.phaseDuration}</Typography>
          }
        />
        <CardContent sx={{ pt: 0 }}>
          {phaseError ? (
            <Typography color="error">{t.time.phaseFailure}</Typography>
          ) : !phase || phase.statuses.length === 0 ? (
            <Typography color="text.secondary">{t.time.phaseEmpty}</Typography>
          ) : (
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t.time.phaseStatusCol}</TableCell>
                  <TableCell>{t.time.phaseTotalCol}</TableCell>
                  <TableCell>{t.time.phaseCountCol}</TableCell>
                  <TableCell>{t.time.phaseAvgCol}</TableCell>
                  <TableCell>{t.time.phaseOpenCol}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {phase.statuses.map((s) => (
                  <TableRow key={s.statusId}>
                    <TableCell>{s.statusName}</TableCell>
                    <TableCell>{t.time.fmtDur(s.totalSeconds)}</TableCell>
                    <TableCell>{s.visitCount}</TableCell>
                    <TableCell>{t.time.fmtDur(s.avgSeconds)}</TableCell>
                    <TableCell>{s.openCount}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
    </PageShell>
  );
}

function ChartCard({
  title,
  children,
}: {
  title: string;
  children: React.ReactNode;
}) {
  return (
    <Card variant="outlined">
      <CardHeader
        title={<Typography variant="subtitle2">{title}</Typography>}
      />
      <CardContent sx={{ pt: 0 }}>{children}</CardContent>
    </Card>
  );
}
