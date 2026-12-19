"use client";

import {
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { PageShell } from "@/components/PageShell";
import { ItemCodeTrail } from "@/components/ItemCodeTrail";
import { createPortal } from "react-dom";
import { useProjectToolbarSlot } from "@/components/ProjectToolbar";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { level1Type, listSprints, type Sprint } from "@/lib/sprints";
import { t } from "@/lib/texts";
import { AssignPopover } from "@/components/AssignPopover";
import { fmtDate } from "@/lib/dates";
import SprintPickDialog from "../components/SprintPickDialog";

type Item = {
  itemId: string;
  parentNumber?: string | null;
  number: string;
  title: string;
  status: string;
  assignee: string | null;
  /** YPJ-311(spec 0191):负责人为停用成员 */
  assigneeDisabled?: boolean;
  feasSignal: "GREEN" | "YELLOW" | "RED" | null;
  startDate: string | null;
  dueDate: string | null;
  overdue: boolean;
  dueSoon: boolean;
  priority: string | null;
};

/** V12-S2 Backlog 派生桶:非终态 ∧ 未进任何 planned/active sprint(后端算谓词,本页只读渲染,裁决 5)。 */
export default function BacklogPage() {
  const { key } = useParams<{ key: string }>();
  const [items, setItems] = useState<Item[] | null>(null);
  const [error, setError] = useState("");
  const [newTitle, setNewTitle] = useState("");
  // YPJ-216(SRS 途径②):拉入缺预估 → 补录对话框,提交后自动重试拉入(不弹警告)
  const [supplement, setSupplement] = useState<{
    itemId: string;
    title: string;
    v: string;
    u: string;
  } | null>(null);
  // spec 0302(YPJ-496):多 active sprint 拉入弹组选择器;sprints 拉取失败静默降级为不弹窗(缺省语义,选择器不挡拉入)
  const [activeSprints, setActiveSprints] = useState<Sprint[]>([]);
  const [pickTarget, setPickTarget] = useState<{
    itemId: string;
    title: string;
  } | null>(null);
  const { slotRef } = useProjectToolbarSlot();

  async function doPull(itemId: string, groupId?: string, title = "") {
    try {
      await api(`/api/items/${itemId}/board-membership`, {
        method: "PUT",
        body: JSON.stringify(
          groupId ? { onBoard: true, groupId } : { onBoard: true },
        ),
      });
      setSupplement(null);
      api<Item[]>(`/api/projects/${key}/backlog`)
        .then(setItems)
        .catch(() => {});
    } catch (e) {
      const msg = e instanceof Error ? e.message : "拉入失败";
      if (msg.includes("预估")) {
        // 守卫缺预估:弹补录对话框而非报错(SRS 途径②);
        // 预填项目缺省预估(未设回退内置中档 5day,同 EstimateFillDialog 源);仅空值时回填,不覆盖用户已输入
        const it = (items ?? []).find((x) => x.itemId === itemId);
        setSupplement({ itemId, title: it?.title || title, v: "", u: "hour" });
        api<{
          defaultEstimateValue: string | null;
          defaultEstimateUnit: string | null;
        }>(`/api/projects/${key}`)
          .then((p) =>
            setSupplement((s) =>
              s && s.itemId === itemId && s.v === ""
                ? {
                    ...s,
                    v: p.defaultEstimateValue ?? "5",
                    u: p.defaultEstimateUnit ?? "day",
                  }
                : s,
            ),
          )
          .catch(() => {});
      } else {
        setError(msg);
      }
    }
  }

  async function pullToBoard(itemId: string, title = "") {
    // spec 0302(YPJ-496):多 active sprint → 归属是用户意图,弹组选择器(S1m 同款);否则缺省直挂
    if (activeSprints.length > 1) {
      setPickTarget({ itemId, title });
      return;
    }
    await doPull(itemId, undefined, title);
  }

  async function submitSupplement() {
    if (!supplement?.v) return;
    try {
      await api(`/api/items/${supplement.itemId}`, {
        method: "PATCH",
        body: JSON.stringify({
          estimateValue: supplement.v,
          estimateUnit: supplement.u,
        }),
      });
    } catch (e) {
      setError(e instanceof Error ? e.message : "预估保存失败");
      return;
    }
    await pullToBoard(supplement.itemId);
  }

  useEffect(() => {
    api<Item[]>(`/api/projects/${key}/backlog`)
      .then(setItems)
      .catch((e) => setError(e instanceof Error ? e.message : "加载失败"));
    // spec 0302(YPJ-496):active sprint 列表(仅 level-1);失败静默降级
    (async () => {
      try {
        const l1 = await level1Type(key);
        if (!l1) return;
        const sprints = await listSprints(key);
        setActiveSprints(
          sprints.filter(
            (sp) => sp.typeKey === l1.typeKey && sp.status === "active",
          ),
        );
      } catch {
        /* 降级:不弹窗,走缺省 */
      }
    })();
  }, [key]);

  // V13-S4:Backlog 就地建项(零成员关系,天然入池)
  async function addItem(e: React.FormEvent) {
    e.preventDefault();
    if (!newTitle.trim()) return;
    try {
      await api(`/api/projects/${key}/items`, {
        method: "POST",
        body: JSON.stringify({ title: newTitle.trim() }),
      });
      setNewTitle("");
      setItems(await api<Item[]>(`/api/projects/${key}/backlog`));
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建失败");
    }
  }

  const columns = [
    "编号",
    "标题",
    "优先级",
    "状态",
    "负责人",
    "拉入",
    "开始",
    "截止",
    "可行性",
  ];

  return (
    <PageShell>
      <Stack direction="row" spacing={2} alignItems="center" sx={{ mb: 2 }}>
        <Typography variant="h5">{`${String(key)} · ${t.projectNav.backlog}`}</Typography>
        {items !== null && (
          <Typography color="text.secondary">{`${items.length} item`}</Typography>
        )}
        {/* YPJ-187:快速添加 portal 进统一顶栏(根 item 直建,语义不变) */}
        {slotRef.current &&
          createPortal(
            <Stack
              component="form"
              direction="row"
              spacing={1}
              onSubmit={addItem}
            >
              <TextField
                size="small"
                placeholder={t.board.addItem}
                value={newTitle}
                onChange={(e) => setNewTitle(e.target.value)}
              />
              <Button type="submit" variant="outlined">
                {t.board.addItem}
              </Button>
            </Stack>,
            slotRef.current,
          )}
      </Stack>
      {error && <Typography color="error">{error}</Typography>}
      {items !== null && items.length === 0 && (
        <Typography color="text.secondary">暂无未规划 item。</Typography>
      )}
      {items !== null && items.length > 0 && (
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                {columns.map((c) => (
                  <TableCell key={c}>{c}</TableCell>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {items.map((it) => (
                <TableRow key={it.itemId} hover>
                  <TableCell>
                    <ItemCodeTrail
                      number={it.number}
                      selfHref={`/p/${key}/i/${it.number}?from=backlog`}
                      parentNumber={it.parentNumber}
                      parentHref={
                        it.parentNumber
                          ? `/p/${key}/i/${it.parentNumber}`
                          : undefined
                      }
                    />
                  </TableCell>
                  <TableCell>
                    <Link
                      prefetch={false}
                      href={`/p/${key}/i/${it.number}?from=backlog`}
                    >
                      <Typography variant="body2">{it.title}</Typography>
                    </Link>
                  </TableCell>
                  <TableCell>{it.priority ?? "—"}</TableCell>
                  <TableCell>{it.status}</TableCell>
                  <TableCell>
                    <AssignPopover
                      itemId={it.itemId}
                      assignee={it.assignee}
                      onChanged={() =>
                        api<Item[]>(`/api/projects/${key}/backlog`)
                          .then(setItems)
                          .catch(() => {})
                      }
                    >
                      {(onClick) => (
                        <Stack
                          direction="row"
                          spacing={0.5}
                          alignItems="center"
                        >
                          <Chip
                            size="small"
                            variant="outlined"
                            label={
                              it.assignee ? `👤 ${it.assignee}` : t.assign.none
                            }
                            onClick={onClick}
                            sx={it.assignee ? undefined : { opacity: 0.55 }}
                          />
                          {/* YPJ-311(spec 0191):负责人停用标记 */}
                          {it.assignee && it.assigneeDisabled && (
                            <Chip
                              size="small"
                              color="error"
                              variant="outlined"
                              label={t.assign.assigneeDisabled}
                            />
                          )}
                        </Stack>
                      )}
                    </AssignPopover>
                  </TableCell>
                  <TableCell>
                    <Button
                      size="small"
                      variant="outlined"
                      onClick={() => pullToBoard(it.itemId, it.title)}
                    >
                      {t.board.pullItem}
                    </Button>
                  </TableCell>
                  <TableCell>{fmtDate(it.startDate) || "—"}</TableCell>
                  <TableCell>
                    <span
                      style={{
                        color: it.overdue
                          ? "red"
                          : it.dueSoon
                            ? "orange"
                            : "inherit",
                      }}
                    >
                      {fmtDate(it.dueDate) || "—"}
                    </span>
                  </TableCell>
                  <TableCell>
                    {it.feasSignal ? t.signal[it.feasSignal] : "—"}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
      {/* YPJ-216(SRS 途径②):缺预估补录对话框——提交后自动重试拉入 */}
      <Dialog
        open={supplement != null}
        onClose={() => setSupplement(null)}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>补录预估</DialogTitle>
        <DialogContent>
          <Typography variant="body2" sx={{ mb: 2 }}>
            「{supplement?.title}」拉入需要预估时长,请补录:
          </Typography>
          <Stack direction="row" spacing={1}>
            <TextField
              size="small"
              label="预估"
              value={supplement?.v ?? ""}
              onChange={(e) =>
                setSupplement((s) => (s ? { ...s, v: e.target.value } : s))
              }
              fullWidth
            />
            <TextField
              size="small"
              select
              label="单位"
              value={supplement?.u ?? "hour"}
              onChange={(e) =>
                setSupplement((s) => (s ? { ...s, u: e.target.value } : s))
              }
              sx={{ width: 100 }}
            >
              {["hour", "day", "week"].map((u) => (
                <MenuItem key={u} value={u}>
                  {u}
                </MenuItem>
              ))}
            </TextField>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSupplement(null)}>取消</Button>
          <Button
            variant="contained"
            onClick={submitSupplement}
            disabled={!supplement?.v}
          >
            确定并拉入
          </Button>
        </DialogActions>
      </Dialog>
      {/* spec 0302(YPJ-496):多 active sprint 拉入 → 弹组选择器(复用 S1m 组件,文案同「放入哪个组」) */}
      <SprintPickDialog
        open={pickTarget != null}
        onClose={() => setPickTarget(null)}
        activeSprints={activeSprints}
        onPick={(sprintId) => {
          const t = pickTarget;
          setPickTarget(null);
          if (t) void doPull(t.itemId, sprintId, t.title);
        }}
      />
    </PageShell>
  );
}
