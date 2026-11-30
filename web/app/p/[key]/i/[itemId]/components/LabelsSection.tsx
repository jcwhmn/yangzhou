"use client";
// YPJ-320(spec 0197):详情右栏「标签」段——只读 chips;编辑态批量保存(与右栏其它即时保存控件不同,是有意的)。
// 词表外的名字由上行 onSaveLabels 负责先建(POST /api/attributes kind=label);本组件不碰 API。
import { useState } from "react";
import {
  Autocomplete,
  Box,
  Button,
  Chip,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";

export function LabelsSection({
  labels,
  vocab,
  onSave,
}: {
  labels: string[];
  vocab: string[]; // kind=label 词表
  onSave: (names: string[]) => Promise<void>;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);

  const start = () => {
    setDraft(labels);
    setEditing(true);
  };
  const save = async () => {
    setSaving(true);
    try {
      await onSave(draft.map((s) => s.trim()).filter(Boolean));
      setEditing(false);
    } catch {
      /* 错误 toast 由上行 page 统一处理,留在编辑态 */
    } finally {
      setSaving(false);
    }
  };

  return (
    <Box sx={{ mt: 2 }} data-testid="labels-section">
      <Stack direction="row" alignItems="center" spacing={1}>
        <Typography variant="caption" color="text.secondary" sx={{ flex: 1 }}>
          {t.sidebar.labels}
        </Typography>
        {!editing ? (
          <Button
            size="small"
            onClick={start}
            aria-label={t.sidebar.labelsEdit}
          >
            {t.sidebar.labelsEdit}
          </Button>
        ) : (
          <>
            <Button
              size="small"
              variant="contained"
              disabled={saving}
              onClick={save}
              aria-label={t.sidebar.labelsSave}
            >
              {t.sidebar.labelsSave}
            </Button>
            <Button
              size="small"
              disabled={saving}
              onClick={() => setEditing(false)}
              aria-label={t.sidebar.labelsCancel}
            >
              {t.sidebar.labelsCancel}
            </Button>
          </>
        )}
      </Stack>
      {editing ? (
        <Autocomplete
          multiple
          freeSolo
          disableCloseOnSelect
          disableClearable
          size="small"
          sx={{ mt: 0.5 }}
          aria-label={t.sidebar.labels}
          options={vocab}
          value={draft}
          onChange={(_, v) => setDraft(v)}
          onKeyDown={(e) => {
            if (e.key === "Escape") setEditing(false);
          }}
          renderInput={(params) => (
            <TextField
              {...params}
              placeholder={t.sidebar.labelsPlaceholder}
              slotProps={{
                htmlInput: {
                  ...params.inputProps,
                  "aria-label": t.sidebar.labels,
                },
              }}
            />
          )}
        />
      ) : (
        <Stack
          direction="row"
          spacing={0.5}
          useFlexGap
          flexWrap="wrap"
          sx={{ mt: 0.5 }}
        >
          {labels.length === 0 ? (
            <Typography variant="body2" color="text.disabled">
              —
            </Typography>
          ) : (
            labels.map((l) => (
              <Chip key={l} size="small" variant="outlined" label={l} />
            ))
          )}
        </Stack>
      )}
    </Box>
  );
}
