"use client";

import {
  Alert,
  Box,
  Card,
  CardContent,
  Chip,
  Stack,
  Typography,
} from "@mui/material";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { api, apiEtag } from "@/lib/api";
import type { EtagResult } from "@/lib/api";
import { pollWhileVisible } from "@/lib/poll";
import { useMe } from "@/lib/me-store";
import { t } from "@/lib/texts";
import { listSprints } from "@/lib/sprints";
import { signalColor, type Signal } from "@/components/Verdict";
import { BlockedChip } from "@/components/BlockedChip";

type Status = {
  statusId: string;
  name: string;
  statusType: string;
  position: number;
};
type Item = {
  itemId: string;
  number: string;
  title: string;
  status: string;
  assignee: string | null;
  feasSignal: Signal | null;
  overdue: boolean;
  blocked: boolean;
};
type Sprint = { sprintId: string; name: string; status: string };
type SprintBrief = {
  sprintId: string;
  name: string;
  done: number;
  total: number;
  byMember: { name: string; done: number; total: number }[];
};

/**
 * V13-S1 项目 Overview:纯前端聚合现有 API(零新表零新端点),五区块——
 * 状态分布 / 可行性信号 / 我的 / 风险 / Sprint 概况。当前用户 = whoami(me-store;多账号后「第一个非虚拟成员」不再是我)。
 */
export default function OverviewPage() {
  const { key } = useParams<{ key: string }>();
  const [statuses, setStatuses] = useState<Status[]>([]);
  const [items, setItems] = useState<Item[]>([]);
  const me = useMe()?.displayName ?? null;
  const [sprint, setSprint] = useState<SprintBrief | null>(null);
  // YPJ-150 案B:无 level-1 类型 → 整段隐藏;段头/空态用类型名
  const [l1, setL1] = useState<{ name: string } | null>(null);
  const [error, setError] = useState("");
  // YPJ-605(spec 0366):/items 吃 593 弱 ETag(304 不重拉 1MB);statuses/group-types 走 deep tick(≈5min)
  const itemsEtagRef = useRef<string | null>(null);
  const tickRef = useRef(0);
  const statusesRef = useRef<Status[] | null>(null);

  // YPJ-577(spec 0340 D1):轮询 tick 传 polling=true → retries 0
  const load = useCallback(
    async (polling = false) => {
      const opts = polling ? { retries: 0 } : undefined;
      const deep = !polling || (tickRef.current += 1) % 10 === 0;
      try {
        const [proj, itsRes, sps] = await Promise.all([
          deep
            ? api<{ statuses: Status[] }>(`/api/projects/${key}`, {}, opts)
            : null,
          apiEtag<Item[]>(
            `/api/projects/${key}/items`,
            polling ? itemsEtagRef.current : null,
            opts,
          ),
          listSprints(key, opts),
        ]);
        if (itsRes.notModified && !deep) return; // 304 且非 deep:真零 setState
        if (proj) {
          statusesRef.current = proj.statuses;
          setStatuses(proj.statuses);
        }
        const finalMap = new Map(
          (statusesRef.current ?? []).map(
            (s) => [s.name, s.statusType === "FINAL"] as const,
          ),
        );
        if (!itsRes.notModified) {
          itemsEtagRef.current = itsRes.etag ?? itemsEtagRef.current;
          setItems(itsRes.data);
        }
        api<{ name: string; level: number | null }[]>(
          `/api/projects/${key}/group-types`,
          {},
          opts,
        )
          .then((ts) => setL1(ts.find((tp) => tp.level === 1) ?? null))
          .catch(() => setL1(null));
        const active = sps.find((s) => s.status === "active");
        if (!active) {
          setSprint(null);
          return;
        }
        const sItems = await api<Item[]>(
          `/api/projects/${key}/groups/${active.sprintId}/items`,
          {},
          opts,
        );
        const byMember = new Map<string, { done: number; total: number }>();
        let done = 0;
        for (const it of sItems) {
          const fin = finalMap.get(it.status) === true;
          if (fin) done++;
          const name = it.assignee ?? t.overview.unassigned;
          const e = byMember.get(name) ?? { done: 0, total: 0 };
          e.total++;
          if (fin) e.done++;
          byMember.set(name, e);
        }
        setSprint({
          sprintId: active.sprintId,
          name: active.name,
          done,
          total: sItems.length,
          byMember: [...byMember].map(([name, v]) => ({ name, ...v })),
        });
      } catch (e) {
        setError(e instanceof Error ? e.message : "加载失败");
      }
    },
    [key],
  );

  useEffect(() => {
    load();
  }, [load]);

  // YPJ-90:CLI/他端建 sprint 后本页不刷新 → 照看板页 30s 轮询
  // YPJ-577(spec 0340 §2.2):隐藏跳过 + 回前台补刷一次
  useEffect(() => pollWhileVisible(() => void load(true), 30000), [load]);

  const isFinal = (s: string) =>
    statuses.find((st) => st.name === s)?.statusType === "FINAL";
  const mine = items.filter(
    (i) => i.assignee !== null && i.assignee === me && !isFinal(i.status),
  );
  const risks = items.filter((i) => i.overdue || i.blocked);
  const sig = { GREEN: 0, YELLOW: 0, RED: 0 } as Record<Signal, number>;
  for (const i of items) if (i.feasSignal) sig[i.feasSignal]++;

  return (
    <Box sx={{ p: 3 }}>
      <Typography variant="h6" sx={{ mb: 2 }}>
        {t.overview.title}
      </Typography>
      {error && (
        <Alert severity="error" sx={{ mb: 2 }}>
          {error}
        </Alert>
      )}
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: { xs: "1fr", md: "1fr 1fr" },
          gap: 2,
        }}
      >
        <Card>
          <CardContent>
            <Typography color="text.secondary" variant="subtitle2" gutterBottom>
              {t.overview.statusDist}
            </Typography>
            {statuses.map((s) => (
              <Typography key={s.statusId} variant="body2" sx={{ py: 0.5 }}>
                {s.name}
                {s.statusType === "FINAL" ? t.overview.finalTag : ""} ·{" "}
                {items.filter((i) => i.status === s.name).length}
              </Typography>
            ))}
          </CardContent>
        </Card>
        <Card>
          <CardContent>
            <Typography color="text.secondary" variant="subtitle2" gutterBottom>
              {t.overview.signalDist}
            </Typography>
            <Stack
              direction="row"
              spacing={1}
              sx={{ flexWrap: "wrap", gap: 1 }}
            >
              {(Object.keys(sig) as Signal[]).map((s) => (
                <Chip
                  key={s}
                  label={`${t.signal[s]} · ${sig[s]}`}
                  color={signalColor[s]}
                  variant="outlined"
                  size="small"
                />
              ))}
            </Stack>
          </CardContent>
        </Card>
        <Card>
          <CardContent>
            <Typography color="text.secondary" variant="subtitle2" gutterBottom>
              {t.overview.mine}
            </Typography>
            {mine.length === 0 ? (
              <Typography variant="body2" color="text.secondary">
                {t.overview.noMine}
              </Typography>
            ) : (
              mine.map((i) => (
                <ItemRow
                  key={i.itemId}
                  href={`/p/${key}/i/${i.number}`}
                  item={i}
                />
              ))
            )}
          </CardContent>
        </Card>
        <Card>
          <CardContent>
            <Typography color="text.secondary" variant="subtitle2" gutterBottom>
              {t.overview.risk}
            </Typography>
            {risks.length === 0 ? (
              <Typography variant="body2" color="text.secondary">
                {t.overview.noRisk}
              </Typography>
            ) : (
              risks.map((i) => (
                <ItemRow
                  key={i.itemId}
                  href={`/p/${key}/i/${i.number}`}
                  item={i}
                  trailing={
                    <>
                      {i.overdue && (
                        <Chip
                          label={t.overview.overdue}
                          size="small"
                          color="error"
                        />
                      )}
                      {i.blocked && <BlockedChip />}
                    </>
                  }
                />
              ))
            )}
          </CardContent>
        </Card>
        {l1 && (
          <Card sx={{ gridColumn: { md: "1 / -1" } }}>
            <CardContent>
              <Typography
                color="text.secondary"
                variant="subtitle2"
                gutterBottom
              >
                {l1?.name}
              </Typography>
              {!sprint ? (
                <Typography variant="body2" color="text.secondary">
                  {`暂无${l1?.name ?? ""}`}
                </Typography>
              ) : (
                <>
                  <Box
                    sx={{
                      display: "flex",
                      justifyContent: "space-between",
                      py: 0.5,
                    }}
                  >
                    <Typography
                      component={Link}
                      href={`/p/${key}/sprint/${sprint.sprintId}`}
                      prefetch={false}
                      variant="body2"
                      sx={{ color: "primary.main", textDecoration: "none" }}
                    >
                      {sprint.name}
                    </Typography>
                    <Typography variant="body2">
                      {sprint.done}/{sprint.total} {t.overview.done}
                    </Typography>
                  </Box>
                  {sprint.byMember.map((m) => (
                    <Typography
                      key={m.name}
                      variant="body2"
                      color="text.secondary"
                      sx={{ py: 0.25 }}
                    >
                      {m.name} · {m.done}/{m.total}
                    </Typography>
                  ))}
                </>
              )}
            </CardContent>
          </Card>
        )}
      </Box>
    </Box>
  );
}

function ItemRow({
  href,
  item,
  trailing,
}: {
  href: string;
  item: Item;
  trailing?: React.ReactNode;
}) {
  return (
    <Box
      component={Link}
      href={href}
      prefetch={false}
      sx={{
        display: "flex",
        alignItems: "center",
        gap: 1,
        py: 0.5,
        color: "text.primary",
        textDecoration: "none",
        "&:hover": { bgcolor: "grey.100" },
      }}
    >
      <Typography
        variant="body2"
        sx={{
          flex: 1,
          minWidth: 0,
          overflow: "hidden",
          textOverflow: "ellipsis",
          whiteSpace: "nowrap",
        }}
      >
        {item.number} {item.title}
      </Typography>
      {trailing}
    </Box>
  );
}
