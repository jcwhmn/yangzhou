"use client";

// YPJ-304(spec 0183 §2.2):自助改密对话框——成功清 token 回登录页(带 reason);401 原密码错就地红字不登出;
// busy 时忽略关闭(取消/Esc/遮罩)防半态。前端校验:<8 位 / 两次不一致 → 按钮禁用 + helperText,不发请求。
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { changeMyPassword, clearToken } from "@/lib/api";
import { t } from "@/lib/texts";

const MIN_LEN = 8;

export function ChangePasswordDialog({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  const router = useRouter();
  const [oldPassword, setOldPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!open) return;
    setOldPassword("");
    setNewPassword("");
    setConfirmPassword("");
    setError("");
  }, [open]);

  const tooShort = newPassword.length > 0 && newPassword.length < MIN_LEN;
  const mismatch =
    confirmPassword.length > 0 && confirmPassword !== newPassword;
  const canSubmit =
    oldPassword !== "" &&
    newPassword !== "" &&
    confirmPassword !== "" &&
    !tooShort &&
    !mismatch;

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await changeMyPassword(oldPassword, newPassword);
      onClose();
      clearToken();
      router.push("/login?reason=password-changed");
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog
      open={open}
      onClose={() => !busy && onClose()}
      maxWidth="xs"
      fullWidth
    >
      <DialogTitle>{t.changePassword.title}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          {error && <Alert severity="error">{error}</Alert>}
          <TextField
            label={t.changePassword.old}
            type="password"
            value={oldPassword}
            onChange={(e) => setOldPassword(e.target.value)}
            autoComplete="current-password"
            autoFocus
          />
          <TextField
            label={t.changePassword.new}
            type="password"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            error={tooShort}
            helperText={tooShort ? t.changePassword.tooShort : undefined}
            autoComplete="new-password"
          />
          <TextField
            label={t.changePassword.confirm}
            type="password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            error={mismatch}
            helperText={mismatch ? t.changePassword.mismatch : undefined}
            autoComplete="new-password"
          />
          <Typography variant="caption" color="text.secondary">
            {t.changePassword.kickNote}
          </Typography>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.changePassword.cancel}
        </Button>
        <Button
          variant="contained"
          onClick={submit}
          disabled={!canSubmit || busy}
        >
          {t.changePassword.submit}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
