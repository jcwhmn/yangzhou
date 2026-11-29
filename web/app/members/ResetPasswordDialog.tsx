"use client";
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useState } from "react";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";

/** YPJ-307(spec 0186):admin 重置他人密码(0177 行 23;后端同时黑名单踢其全部会话)。
 *  挂载即开、关闭即卸载;「重置」按前端镜像规则禁用(≥8,镜像 @Size(min=8)),后端仍是真相源,
 *  400 / 409 的 message 经 api() 的 ApiError 原样透传到框内,框不关。 */
export default function ResetPasswordDialog({
  member,
  onClose,
  onSubmit,
}: {
  member: { displayName: string };
  onClose: () => void;
  /** 调用方做 PUT + 重拉目录,不向本组件抛;抛错 = 留框内 */
  onSubmit: (password: string) => Promise<void>;
}) {
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await onSubmit(password);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "重置失败");
      setBusy(false);
    }
  }

  return (
    <Dialog open onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{`${t.members.resetTitle}:${member.displayName}`}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <TextField
            size="small"
            type="password"
            label={t.members.newPassword}
            helperText={t.members.newPasswordHint}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="new-password"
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
        <Button
          variant="contained"
          disabled={busy || password.length < 8}
          onClick={submit}
        >
          {t.members.resetSubmit}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
