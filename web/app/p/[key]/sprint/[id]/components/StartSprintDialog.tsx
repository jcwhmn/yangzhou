"use client";

import {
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
import { useEffect, useState } from "react";
import { t } from "@/lib/texts";
import type { Sprint } from "../types";

export type LaunchFields = {
  theme?: string;
  capacityValue?: number;
  capacityUnit?: "hour" | "day";
};

/** spec 0315(YPJ-464):开跑时录入主题与容量(均可留空);确认后随 start 动作提交。 */
export function StartSprintDialog({
  open,
  sprint,
  busy,
  onClose,
  onConfirm,
}: {
  open: boolean;
  sprint: Sprint | null;
  busy: boolean;
  onClose: () => void;
  onConfirm: (fields: LaunchFields) => void;
}) {
  const [theme, setTheme] = useState("");
  const [capacity, setCapacity] = useState("");
  const [unit, setUnit] = useState<"hour" | "day">("hour");

  // 每次打开按当前 sprint 现值预填(留空=不动/不传)
  useEffect(() => {
    if (open && sprint) {
      setTheme(sprint.theme ?? "");
      setCapacity(
        sprint.capacityValue == null ? "" : String(sprint.capacityValue),
      );
      setUnit(sprint.capacityUnit === "day" ? "day" : "hour");
    }
  }, [open, sprint]);

  const bad = capacity.trim() !== "" && !(Number(capacity) > 0);

  return (
    <Dialog open={open} onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>
        {t.sprintPage.startTitle.replace("{name}", sprint?.name ?? "")}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <Typography variant="caption" color="text.secondary">
            {t.sprintPage.startHint}
          </Typography>
          <TextField
            size="small"
            label={t.sprintPage.themeField}
            value={theme}
            onChange={(e) => setTheme(e.target.value)}
            inputProps={{ maxLength: 200 }}
          />
          <Stack direction="row" spacing={1}>
            <TextField
              size="small"
              label={t.sprintPage.capacityField}
              value={capacity}
              onChange={(e) => setCapacity(e.target.value)}
              error={bad}
              helperText={bad ? t.sprintPage.capacityInvalid : undefined}
              sx={{ flex: 1 }}
            />
            <TextField
              select
              size="small"
              label={t.sprintPage.capacityUnitField}
              value={unit}
              onChange={(e) => setUnit(e.target.value as "hour" | "day")}
              sx={{ width: 110 }}
            >
              <MenuItem value="hour">{t.sprintPage.capacityHourUnit}</MenuItem>
              <MenuItem value="day">{t.sprintPage.capacityDayUnit}</MenuItem>
            </TextField>
          </Stack>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.sprintPage.cancelBtn}
        </Button>
        <Button
          variant="contained"
          disabled={busy || bad}
          onClick={() =>
            onConfirm({
              theme: theme.trim() === "" ? undefined : theme.trim(),
              capacityValue:
                capacity.trim() === "" ? undefined : Number(capacity),
              capacityUnit: capacity.trim() === "" ? undefined : unit,
            })
          }
        >
          {t.sprintPage.startConfirm}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
