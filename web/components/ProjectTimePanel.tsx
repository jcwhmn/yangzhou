"use client";

// YPJ-508(spec 0295):设置中枢「时间」分区——轴制式 / 工作窗 / 午休窗 / 周起始日
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";

const HHMM = /^([01]\d|2[0-3]):[0-5]\d$/;
const WEEK_KEYS = [1, 2, 3, 4, 5, 6, 7] as const;

function minutes(hhmm: string): number {
  return hhmm === "24:00"
    ? 1440
    : Number(hhmm.slice(0, 2)) * 60 + Number(hhmm.slice(3));
}

/** 与后端 PATCH /settings 同规则(倒挂/成对/越窗/全天窗禁配);返回错误文案或 null */
function validate(v: {
  workdayStart: string;
  workdayEnd: string;
  breakStart: string;
  breakEnd: string;
}): string | null {
  const { workdayStart: ws, workdayEnd: we, breakStart: bs, breakEnd: be } = v;
  if (!HHMM.test(ws)) return t.settings.time.badTime;
  if (we !== "24:00" && !HHMM.test(we)) return t.settings.time.badTime;
  const fullDay = ws === "00:00" && we === "24:00";
  if (!fullDay && minutes(ws) >= minutes(we)) return t.settings.time.badWindow;
  if (!bs && !be) return null;
  if (!bs || !be) return t.settings.time.breakPair;
  if (!HHMM.test(bs) || !HHMM.test(be)) return t.settings.time.badTime;
  if (fullDay) return t.settings.time.breakFullDay;
  if (minutes(bs) >= minutes(be)) return t.settings.time.breakOrder;
  if (minutes(bs) < minutes(ws) || minutes(be) > minutes(we))
    return t.settings.time.breakOutside;
  return null;
}

export function ProjectTimePanel({
  embedded = false,
  projectKey,
  open,
  onClose,
  onChanged,
}: {
  embedded?: boolean;
  projectKey: string;
  open: boolean;
  onClose: () => void;
  onChanged: () => void;
}) {
  const [loaded, setLoaded] = useState(false);
  const [error, setError] = useState("");
  const [workMode, setWorkMode] = useState("work");
  const [workdayStart, setWorkdayStart] = useState("00:00");
  const [workdayEnd, setWorkdayEnd] = useState("24:00");
  const [breakStart, setBreakStart] = useState("");
  const [breakEnd, setBreakEnd] = useState("");
  const [weekStart, setWeekStart] = useState(1);
  const settled = useRef(false);
  const lastRound = useRef("");

  useEffect(() => {
    if (!open && !embedded) return;
    if (lastRound.current === projectKey) return;
    lastRound.current = projectKey;
    settled.current = false;
    setLoaded(false);
    setError("");
    api<{
      workMode: string;
      workdayStart: string;
      workdayEnd: string;
      workdayBreakStart: string | null;
      workdayBreakEnd: string | null;
      weekStartDay?: number;
    }>(`/api/projects/${projectKey}`)
      .then((p) => {
        if (settled.current) return;
        settled.current = true;
        setWorkMode(p.workMode);
        setWorkdayStart(p.workdayStart);
        setWorkdayEnd(p.workdayEnd);
        setBreakStart(p.workdayBreakStart ?? "");
        setBreakEnd(p.workdayBreakEnd ?? "");
        setWeekStart(p.weekStartDay ?? 1);
        setLoaded(true);
      })
      .catch(() => {
        if (settled.current) return;
        settled.current = true;
        setError(t.settings.loadFailed);
        setLoaded(true);
      });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, projectKey]);

  const invalid = validate({ workdayStart, workdayEnd, breakStart, breakEnd });

  async function save() {
    try {
      await api(`/api/projects/${projectKey}/settings`, {
        method: "PATCH",
        body: JSON.stringify({
          workMode,
          workdayStart,
          workdayEnd,
          workdayBreakStart: breakStart || null,
          workdayBreakEnd: breakEnd || null,
          weekStartDay: weekStart,
        }),
      });
      setError("");
      onChanged();
      onClose();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.settings.saveFailed);
    }
  }

  const body = (
    <>
      <DialogContent>
        {!loaded ? (
          <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
            {t.settings.loading}
          </Typography>
        ) : (
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              select
              size="small"
              label={t.settings.time.workMode}
              value={workMode}
              onChange={(e) => setWorkMode(e.target.value)}
              helperText={t.settings.time.workModeHint}
              sx={{ width: 340 }}
            >
              <MenuItem value="work">{t.settings.time.workModeWork}</MenuItem>
              <MenuItem value="wall">{t.settings.time.workModeWall}</MenuItem>
            </TextField>
            <Stack direction="row" spacing={1.5}>
              <TextField
                size="small"
                label={t.settings.time.workdayStart}
                value={workdayStart}
                onChange={(e) => setWorkdayStart(e.target.value)}
                sx={{ width: 150 }}
              />
              <TextField
                size="small"
                label={t.settings.time.workdayEnd}
                value={workdayEnd}
                onChange={(e) => setWorkdayEnd(e.target.value)}
                sx={{ width: 150 }}
              />
            </Stack>
            <Stack direction="row" spacing={1.5}>
              <TextField
                size="small"
                label={t.settings.time.breakStart}
                value={breakStart}
                onChange={(e) => setBreakStart(e.target.value)}
                sx={{ width: 150 }}
              />
              <TextField
                size="small"
                label={t.settings.time.breakEnd}
                value={breakEnd}
                onChange={(e) => setBreakEnd(e.target.value)}
                sx={{ width: 150 }}
              />
            </Stack>
            <TextField
              select
              size="small"
              label={t.settings.time.weekStart}
              value={weekStart}
              onChange={(e) => setWeekStart(Number(e.target.value))}
              sx={{ width: 150 }}
            >
              {WEEK_KEYS.map((d) => (
                <MenuItem key={d} value={d}>
                  {t.settings.time.weekDays[d - 1]}
                </MenuItem>
              ))}
            </TextField>
            <Alert severity="info" variant="outlined" sx={{ py: 0.5 }}>
              {t.settings.time.hint}
            </Alert>
          </Stack>
        )}
        {invalid && loaded && <Alert severity="error">{invalid}</Alert>}
        {error && <Alert severity="error">{error}</Alert>}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t.settings.cancel}</Button>
        <Button
          variant="contained"
          onClick={save}
          disabled={!loaded || invalid !== null}
        >
          {t.settings.save}
        </Button>
      </DialogActions>
    </>
  );
  if (embedded) return body;

  return (
    <Dialog open={open} onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{t.settings.time.title}</DialogTitle>
      {body}
    </Dialog>
  );
}
