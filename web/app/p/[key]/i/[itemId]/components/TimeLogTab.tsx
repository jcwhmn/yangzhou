"use client";

import {
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useState } from "react";

import { t } from "@/lib/texts";
import { disputedIds } from "./timeRows";
import {
  type ItemPhaseDurations,
  type SuggestedEntry,
  type TimeEntry,
  type TimeLog,
} from "../types";

/** TimeLogTab(YPJ-251 自 page.tsx 搬出;timeLog/suggestions 群态留 page(首屏加载/跨页签存活),动作回调上行,runningEntry 派生内置) */
export function TimeLogTab({
  timeLog,

  manualMinutes,

  manualNote,

  onManualMinutesChange,

  onManualNoteChange,

  suggestions,

  suggestionsBusy,

  onStartTimer,

  onStopTimer,

  onAddManual,

  onUpdateEntry,

  onDeleteEntry,

  onLoadSuggestions,

  onLogSuggestion,

  statusType,

  onActivateAndStart,

  phaseDurations,

  phaseError = false,
}: {
  timeLog: TimeLog | null;

  phaseDurations?: ItemPhaseDurations | null;

  phaseError?: boolean;

  manualMinutes: string;

  manualNote: string;

  onManualMinutesChange: (v: string) => void;

  onManualNoteChange: (v: string) => void;

  suggestions: SuggestedEntry[] | null;

  suggestionsBusy: boolean;

  onStartTimer: () => void;

  onStopTimer: (entryId: string) => void;

  onAddManual: () => void;

  /** YPJ-272:修正/确认(manual = 显式冻结为手动);失败由 page setError */
  onUpdateEntry: (
    entryId: string,
    patch: { minutes?: number; note?: string | null; confirm?: boolean },
  ) => void;

  /** YPJ-272:删除(弹窗确认后);自动段后端写墓碑抑制重建 */
  onDeleteEntry: (entryId: string) => void;

  onLoadSuggestions: () => void;

  onLogSuggestion: (s: SuggestedEntry) => void;

  /** YPJ-396:当前票状态类型;undefined(未知)放行直接计时 */
  statusType?: string;

  /** 非 ACTIVE 票确认后:迁 ACTIVE 并开计时(page 实现) */
  onActivateAndStart: () => void;
}) {
  const runningEntry = timeLog?.entries.find((e) => e.endedAt === null) ?? null;

  const [needActiveOpen, setNeedActiveOpen] = useState(false);

  // YPJ-272:行内编辑态(替换该行展示区)与删除确认弹窗
  const [editingId, setEditingId] = useState<string | null>(null);

  const [editMinutes, setEditMinutes] = useState("");

  const [editNote, setEditNote] = useState("");

  const [editError, setEditError] = useState(false);

  const [deleteTarget, setDeleteTarget] = useState<TimeEntry | null>(null);

  const disputed = disputedIds(timeLog?.entries ?? []);

  const openEdit = (e: TimeEntry) => {
    setEditingId(e.timeEntryId);
    setEditMinutes(String(e.minutes));
    setEditNote(e.note ?? "");
    setEditError(false);
  };

  const saveEdit = () => {
    const m = Number(editMinutes);
    if (!Number.isInteger(m) || m <= 0) {
      setEditError(true);
      return;
    }
    onUpdateEntry(editingId!, {
      minutes: m,
      note: editNote.trim() || null,
    });
    setEditingId(null);
  };

  const handleConfirm = (e: TimeEntry) => {
    onUpdateEntry(e.timeEntryId, { confirm: true });
  };

  const handleStart = () => {
    if (statusType !== undefined && statusType !== "ACTIVE") {
      setNeedActiveOpen(true);
      return;
    }
    onStartTimer();
  };

  const ongoingPhase = phaseDurations?.phases.find((p) => p.ongoing) ?? null;

  return (
    <Box>
      <Typography variant="h6" sx={{ mb: 1 }}>
        {t.time.section}
      </Typography>

      <Stack
        direction={{ xs: "column", md: "row" }}
        spacing={1}
        sx={{ mb: 1.5 }}
      >
        <Card variant="outlined" sx={{ flex: 1 }}>
          <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
            <Typography variant="caption" color="text.secondary">
              {t.time.human}
            </Typography>
            <Typography variant="h6">
              {t.time.fmt(timeLog?.humanMinutes ?? 0)}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t.time.humanHint}
            </Typography>
            <Stack
              direction="row"
              spacing={1}
              alignItems="center"
              sx={{ mt: 1, flexWrap: "wrap" }}
            >
              {runningEntry ? (
                <Chip
                  size="small"
                  color="warning"
                  label={`${t.time.running} ${t.time.fmt(runningEntry.minutes)}`}
                />
              ) : (
                <Button size="small" variant="outlined" onClick={handleStart}>
                  {t.time.start}
                </Button>
              )}
              {runningEntry && (
                <Button
                  size="small"
                  color="error"
                  variant="contained"
                  onClick={() => onStopTimer(runningEntry.timeEntryId)}
                >
                  {t.time.stop}
                </Button>
              )}
            </Stack>
            <Stack
              direction="row"
              spacing={1}
              alignItems="center"
              sx={{ mt: 1, flexWrap: "wrap" }}
            >
              <TextField
                size="small"
                label={t.time.minutesLabel}
                type="number"
                value={manualMinutes}
                onChange={(e) => onManualMinutesChange(e.target.value)}
                sx={{ width: 100 }}
              />
              <TextField
                size="small"
                label={t.time.noteLabel}
                value={manualNote}
                onChange={(e) => onManualNoteChange(e.target.value)}
                sx={{ width: 180 }}
              />
              <Button
                size="small"
                variant="outlined"
                onClick={onAddManual}
                disabled={!manualMinutes}
              >
                {t.time.addManual}
              </Button>
            </Stack>
          </CardContent>
        </Card>
        <Card variant="outlined" sx={{ flex: 1 }}>
          <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
            <Typography variant="caption" color="text.secondary">
              {t.time.branchSpan}
            </Typography>
            <Typography variant="h6">
              {t.time.fmt(timeLog?.branchSpanMinutes ?? 0)}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t.time.branchSpanHint}
            </Typography>
          </CardContent>
        </Card>
        <Card variant="outlined" sx={{ flex: 1 }}>
          <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
            <Typography variant="caption" color="text.secondary">
              {t.time.phaseDuration}
            </Typography>
            {phaseError ? (
              <Typography variant="body2" color="error">
                {t.time.phaseFailure}
              </Typography>
            ) : phaseDurations ? (
              <>
                <Typography variant="h6">
                  {t.time.fmtDur(phaseDurations.totalSeconds)}
                </Typography>
                {ongoingPhase && (
                  <Typography variant="caption" color="text.secondary">
                    {t.time.phaseCurrent} {ongoingPhase.statusName}{" "}
                    {t.time.fmtDur(ongoingPhase.durationSeconds)}
                  </Typography>
                )}
                <Stack spacing={0.25} sx={{ mt: 0.5 }}>
                  {phaseDurations.byStatus.map((s) => (
                    <Typography
                      key={s.statusId}
                      variant="caption"
                      color="text.secondary"
                    >
                      {s.statusName} {t.time.fmtDur(s.totalSeconds)} ·{" "}
                      {s.visitCount} {t.time.phaseCountCol}
                    </Typography>
                  ))}
                </Stack>
              </>
            ) : (
              <Typography variant="body2" color="text.secondary">
                {t.time.phaseEmpty}
              </Typography>
            )}
          </CardContent>
        </Card>
      </Stack>

      {/* YPJ-396:非 ACTIVE 票开计时先确认迁状态 */}
      <Dialog open={needActiveOpen} onClose={() => setNeedActiveOpen(false)}>
        <DialogTitle>{t.time.start}</DialogTitle>
        <DialogContent>
          <Typography>
            {statusType === "FINAL"
              ? t.time.needActiveDone
              : t.time.needActiveStart}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setNeedActiveOpen(false)}>
            {t.time.needActiveCancel}
          </Button>
          <Button
            variant="contained"
            onClick={() => {
              setNeedActiveOpen(false);
              onActivateAndStart();
            }}
          >
            {t.time.needActiveConfirm}
          </Button>
        </DialogActions>
      </Dialog>

      {timeLog && timeLog.entries.length > 0 && (
        <Stack spacing={0.5} sx={{ mb: 1 }}>
          {timeLog.entries.map((e) => {
            const running = e.endedAt === null;
            return editingId === e.timeEntryId ? (
              <Stack
                key={e.timeEntryId}
                direction="row"
                spacing={1}
                alignItems="center"
              >
                <Chip size="small" label={t.time.sourceManual} />
                <TextField
                  size="small"
                  label={t.time.minutesLabel}
                  type="number"
                  error={editError}
                  helperText={editError ? t.time.minsInvalid : undefined}
                  value={editMinutes}
                  onChange={(ev) => setEditMinutes(ev.target.value)}
                  sx={{ width: 100 }}
                />
                <TextField
                  size="small"
                  label={t.time.noteLabel}
                  value={editNote}
                  onChange={(ev) => setEditNote(ev.target.value)}
                  sx={{ width: 220 }}
                />
                <Button size="small" variant="contained" onClick={saveEdit}>
                  {t.time.save}
                </Button>
                <Button size="small" onClick={() => setEditingId(null)}>
                  {t.time.cancel}
                </Button>
              </Stack>
            ) : (
              <Stack key={e.timeEntryId} sx={{ mb: 0.5 }}>
                <Stack direction="row" spacing={1} alignItems="center">
                  <Chip
                    size="small"
                    label={
                      e.source === "auto"
                        ? t.time.sourceAuto
                        : t.time.sourceManual
                    }
                  />
                  <Typography variant="caption" color="text.secondary">
                    {e.member} · {new Date(e.startedAt).toLocaleString("zh-CN")}
                    {e.endedAt
                      ? ` → ${new Date(e.endedAt).toLocaleTimeString("zh-CN")}`
                      : ` → ${t.time.running}`}
                  </Typography>

                  <Typography variant="caption">
                    {t.time.fmt(e.minutes)}
                  </Typography>

                  {e.note && (
                    <Typography variant="caption" color="text.secondary">
                      {e.note}
                    </Typography>
                  )}

                  {disputed.has(e.timeEntryId) && (
                    <Chip
                      size="small"
                      color="warning"
                      label={t.time.disputed}
                    />
                  )}

                  {running ? (
                    <Button
                      size="small"
                      color="error"
                      onClick={() => onStopTimer(e.timeEntryId)}
                    >
                      {t.time.stop}
                    </Button>
                  ) : (
                    <>
                      {e.source === "auto" && (
                        <Button size="small" onClick={() => handleConfirm(e)}>
                          {t.time.confirm}
                        </Button>
                      )}
                      <Button size="small" onClick={() => openEdit(e)}>
                        {t.time.edit}
                      </Button>
                      <Button
                        size="small"
                        color="error"
                        onClick={() => setDeleteTarget(e)}
                      >
                        {t.time.delete}
                      </Button>
                    </>
                  )}
                </Stack>
                {disputed.has(e.timeEntryId) && (
                  <Typography variant="caption" color="warning.dark">
                    ⓘ {t.time.disputedTip}
                  </Typography>
                )}
              </Stack>
            );
          })}
        </Stack>
      )}

      {/* YPJ-272:删除确认弹窗——工时是数据资产,防误删 */}
      <Dialog
        open={deleteTarget !== null}
        onClose={() => setDeleteTarget(null)}
      >
        <DialogTitle>{t.time.deleteTitle}</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary">
            {deleteTarget?.member} ·{" "}
            {deleteTarget &&
              `${new Date(deleteTarget.startedAt).toLocaleString("zh-CN")} → ${new Date(deleteTarget.endedAt!).toLocaleTimeString("zh-CN")}`}{" "}
            {deleteTarget && t.time.fmt(deleteTarget.minutes)}
          </Typography>
          <Typography>{t.time.deleteBody}</Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDeleteTarget(null)}>{t.time.cancel}</Button>
          <Button
            color="error"
            variant="contained"
            onClick={() => {
              onDeleteEntry(deleteTarget!.timeEntryId);
              setDeleteTarget(null);
            }}
          >
            {t.time.delete}
          </Button>
        </DialogActions>
      </Dialog>

      <Stack direction="row" spacing={1} alignItems="center" sx={{ mt: 1 }}>
        <Button
          size="small"
          variant="outlined"
          onClick={onLoadSuggestions}
          disabled={suggestionsBusy}
        >
          {t.time.suggest}
        </Button>
      </Stack>

      {suggestions !== null && suggestions.length === 0 && (
        <Typography variant="caption" color="text.secondary">
          {t.time.suggestEmpty}
        </Typography>
      )}

      {(suggestions ?? []).map((s) => (
        <Stack
          key={s.ref}
          direction="row"
          spacing={1}
          alignItems="center"
          sx={{ mt: 0.5 }}
        >
          <Typography variant="caption" color="text.secondary">
            {s.ref} · {s.commitCount} commits ·{" "}
            {new Date(s.startedAt).toLocaleString("zh-CN")} →{" "}
            {new Date(s.endedAt).toLocaleTimeString("zh-CN")}
          </Typography>

          <Button
            size="small"
            variant="outlined"
            onClick={() => onLogSuggestion(s)}
            disabled={suggestionsBusy}
          >
            {t.time.logSuggestion}
          </Button>
        </Stack>
      ))}
    </Box>
  );
}
