"use client";

import {
  Button,
  Checkbox,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControlLabel,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useState } from "react";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";

/** YPJ-309(spec 0190):项目内建登录账号(0177 行 22;lead+ 可达,YPJ-314 改名)。
 *  仿 CreateAccountDialog(306):挂载即开、关闭即卸载;后端真相源,400 / 409 / 403 原文留框内不关。
 *  ☑授予 lead = 入池 + lead 行;不勾 = 仅入池。shortcut: 请求字段名 grantEditor 沿用历史名(YPJ-314 改契约需专门票)。 */
export function ProjectAccountDialog({
  projectKey,
  onClose,
  onDone,
}: {
  projectKey: string;
  onClose: () => void;
  onDone: () => Promise<void>;
}) {
  const [form, setForm] = useState({
    displayName: "",
    username: "",
    password: "",
  });
  const [grantEditor, setGrantEditor] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const canSubmit =
    !busy &&
    form.displayName.trim() !== "" &&
    form.username.trim() !== "" &&
    form.password.length >= 8;

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await api(`/api/projects/${projectKey}/members/account`, {
        method: "POST",
        body: JSON.stringify({
          displayName: form.displayName.trim(),
          username: form.username.trim(),
          password: form.password,
          grantEditor,
        }),
      });
      await onDone();
      onClose();
    } catch (err) {
      setError(
        err instanceof Error ? err.message : t.membersPanel.acctCreateFailed,
      );
      setBusy(false);
    }
  }

  return (
    <Dialog open onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{t.membersPanel.acctTitle}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <TextField
            size="small"
            label={t.members.acctDisplayName}
            value={form.displayName}
            onChange={(e) => setForm({ ...form, displayName: e.target.value })}
            required
          />
          <TextField
            size="small"
            label={t.members.acctUsername}
            value={form.username}
            onChange={(e) => setForm({ ...form, username: e.target.value })}
            autoComplete="off"
            required
          />
          <TextField
            size="small"
            type="password"
            label={t.members.acctPassword}
            helperText={t.members.acctPasswordHint}
            value={form.password}
            onChange={(e) => setForm({ ...form, password: e.target.value })}
            autoComplete="new-password"
            required
          />
          <FormControlLabel
            control={
              <Checkbox
                size="small"
                checked={grantEditor}
                onChange={(e) => setGrantEditor(e.target.checked)}
              />
            }
            label={
              <Stack spacing={0}>
                <Typography variant="body2">
                  {t.membersPanel.acctGrantEditor}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t.membersPanel.acctGrantHint}
                </Typography>
              </Stack>
            }
          />
          {error && (
            <Typography color="error" variant="body2">
              {error}
            </Typography>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.members.cancel}
        </Button>
        <Button variant="contained" onClick={submit} disabled={!canSubmit}>
          {t.members.acctSubmit}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
