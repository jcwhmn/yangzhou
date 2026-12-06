"use client";

import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api, bootstrapOrLogin, setToken } from "@/lib/api";
import { setMe, type Me } from "@/lib/me-store";
import { t } from "@/lib/texts";

export default function LoginPage() {
  const router = useRouter();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  // spec 0183 §2.2:改密成功被踢回登录页时顶部绿提示;其它 reason 忽略
  const [notice, setNotice] = useState("");

  useEffect(() => {
    if (
      new URLSearchParams(window.location.search).get("reason") ===
      "password-changed"
    ) {
      setNotice(t.login.passwordChanged);
    }
  }, []);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      setToken(await bootstrapOrLogin(username, password));
      // spec 0183 §2.1 登录落地(0177 §2 拍板):whoami 取 lastProjectKey——仍可见→直达;
      // 不可见(403 被驱逐)/已删(404,V13-S2)→home;游客无 lastProjectKey→home 空列表
      try {
        const me = await api<Me>("/api/members/me");
        setMe(me); // YPJ-305(spec 0184 §2.5):同一 whoami 响应喂 store,AppNav 账号名与 admin 入口即时就位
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
            {notice && <Alert severity="success">{notice}</Alert>}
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
            {/* YPJ-292(spec 0248):纯文案无跳转,链接由邀请人给 */}
            <Typography
              variant="caption"
              color="text.secondary"
              textAlign="center"
            >
              {t.login.inviteHint}
            </Typography>
          </Stack>
        </CardContent>
      </Card>
    </Box>
  );
}
