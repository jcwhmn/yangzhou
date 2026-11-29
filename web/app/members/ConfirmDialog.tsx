"use client";
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Typography,
} from "@mui/material";
import { useState } from "react";
import { t } from "@/lib/texts";

/** YPJ-307(spec 0186):通用确认框(禁用 / 复职 / 删号)。挂载即开、关闭即卸载。
 *  onSubmit 抛错 → 后端 message(409 守卫原文)留在框内、框不关(0184 决策 4:变更类错误就地反馈)。 */
export default function ConfirmDialog({
  title,
  body,
  confirmLabel,
  danger,
  onClose,
  onSubmit,
}: {
  title: string;
  body: string;
  confirmLabel: string;
  danger?: boolean;
  onClose: () => void;
  /** 调用方做写操作 + 重拉目录,不向本组件抛;抛错 = 留框内 */
  onSubmit: () => Promise<void>;
}) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function confirm() {
    setBusy(true);
    setError("");
    try {
      await onSubmit();
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "操作失败");
      setBusy(false);
    }
  }

  return (
    <Dialog open onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{title}</DialogTitle>
      <DialogContent dividers>
        <Typography variant="body2">{body}</Typography>
        {error && (
          <Typography color="error" variant="body2" sx={{ mt: 1 }}>
            {error}
          </Typography>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.members.cancel}
        </Button>
        <Button
          variant="contained"
          color={danger ? "error" : "primary"}
          disabled={busy}
          onClick={confirm}
        >
          {confirmLabel}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
