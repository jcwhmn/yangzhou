"use client";

import {
  Box,
  Button,
  Card,
  CardContent,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { api, bootstrapOrLogin, setToken } from "@/lib/api";
import { t } from "@/lib/texts";

export default function LoginPage() {
  const router = useRouter();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      setToken(await bootstrapOrLogin(username, password));
      // spec 0183 §2.1 登录落地(0177 §2 拍板):whoami 取 lastProjectKey——仍可见→直达;
      // 不可见(403 被驱逐)/已删(404,V13-S2)→home;游客无 lastProjectKey→home 空列表
      try {
        const me = await api<{ lastProjectKey: string | null }>(
          "/api/members/me",
        );
        const last = me.lastProjectKey;
        if (last) {
          await api(`/api/projects/${last}`); // 非 2xx 抛 ApiError → 落 home
          router.replace(`/p/${last}`);
          return;
        }
      } catch {}
      router.replace("/");
    } catch (err) {
      setError(err instanceof Error ? err.message : t.login.failed);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Box
      sx={{ minHeight: "100vh", display: "grid", placeItems: "center", p: 2 }}
    >
      <Card sx={{ maxWidth: 380, width: "100%" }}>
        <CardContent>
          <Stack spacing={2} component="form" onSubmit={submit}>
            <Typography variant="h5" textAlign="center">
              {t.appName}
            </Typography>
            <TextField
              label={t.login.username}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              InputLabelProps={{ shrink: true }}
              autoFocus
              required
            />
            <TextField
              label={t.login.password}
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              InputLabelProps={{ shrink: true }}
              required
            />
            {error && (
              <Typography color="error" variant="body2">
                {error}
              </Typography>
            )}
            <Button type="submit" variant="contained" disabled={busy}>
              {t.login.submit}
            </Button>
            <Typography
              variant="caption"
              color="text.secondary"
              textAlign="center"
            >
              {t.login.hint}
            </Typography>
          </Stack>
        </CardContent>
      </Card>
    </Box>
  );
}
