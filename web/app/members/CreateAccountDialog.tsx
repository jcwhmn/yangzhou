"use client";
import {
  Button,
  Checkbox,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  ListItemText,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";

type ProjectOption = { projectId: string; key: string; name: string };

/** YPJ-306(spec 0185):全局建登录账号(0177 行 24,C8 必挂 ≥1 项目,建号即入池)。
 *  挂载即打开、关闭即卸载——表单与错误态随之清空,不手动 reset。
 *  「创建」按前端镜像规则禁用(显示名/用户名非空、密码 ≥8、项目 ≥1);后端仍是真相源,
 *  409(重名 / 用户名占用)/ 400 的 message 经 api() 的 ApiError 原样透传到框内,框不关。 */
export default function CreateAccountDialog({
  onClose,
  onCreated,
}: {
  onClose: () => void;
  /** 建成后重拉目录;调用方自兜错误,不向本组件抛 */
  onCreated: () => Promise<void>;
}) {
  const [form, setForm] = useState({
    displayName: "",
    username: "",
    password: "",
  });
  const [projectIds, setProjectIds] = useState<string[]>([]);
  const [projects, setProjects] = useState<ProjectOption[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<ProjectOption[]>("/api/projects")
      .then(setProjects)
      .catch((e) =>
        setError(e instanceof Error ? e.message : "项目列表加载失败"),
      );
  }, []);

  const canSubmit =
    !busy &&
    form.displayName.trim() !== "" &&
    form.username.trim() !== "" &&
    form.password.length >= 8 &&
    projectIds.length > 0;

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await api("/api/members", {
        method: "POST",
        body: JSON.stringify({
          displayName: form.displayName.trim(),
          username: form.username.trim(),
          password: form.password,
          projectIds,
        }),
      });
      await onCreated();
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建失败");
      setBusy(false);
    }
  }

  const label = (id: string) => {
    const p = projects.find((x) => x.projectId === id);
    return p ? `${p.name} (${p.key})` : id;
  };

  return (
    <Dialog open onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>{t.members.acctTitle}</DialogTitle>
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
          <TextField
            size="small"
            select
            label={t.members.acctProjects}
            value={projectIds}
            onChange={(e) =>
              setProjectIds(e.target.value as unknown as string[])
            }
            SelectProps={{
              multiple: true,
              renderValue: (sel) => (sel as string[]).map(label).join(", "),
            }}
            required
          >
            {projects.length === 0 && (
              <MenuItem disabled>{t.members.acctNoProjects}</MenuItem>
            )}
            {projects.map((p) => (
              <MenuItem key={p.projectId} value={p.projectId}>
                <Checkbox
                  size="small"
                  checked={projectIds.includes(p.projectId)}
                />
                <ListItemText primary={label(p.projectId)} />
              </MenuItem>
            ))}
          </TextField>
          {error && (
            <Typography color="error" variant="body2">
              {error}
            </Typography>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t.members.cancel}</Button>
        <Button variant="contained" disabled={!canSubmit} onClick={submit}>
          {t.members.acctSubmit}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
