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
import { api, setToken } from "@/lib/api";
import { setMe, type Me } from "@/lib/me-store";
import { t } from "@/lib/texts";

/**
 * YPJ-292(spec 0248):被邀人自助注册公开页。YPJ-449(spec 0284):token 改从 URL fragment 读
 * (fragment 不进 HTTP 请求,避开历史/Referer/代理日志);旧 ?token= 链接给失效提示。
 * 成功 → 响应即 login 形状,落地规则同 login(whoami lastProjectKey 可达 → 直达项目)。
 * YPJ-475:mount + hashchange 都解析——`/register` → `/register#token=…` 是同文档跳转不重挂载,
 * 否则表单永远 disabled、就只能看到「缺少邀请 token」。
 */
export default function RegisterPage() {
  const router = useRouter();
  const [token, setTokenState] = useState<string | null>(null);
  const [staleLink, setStaleLink] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const readHash = () => {
      const tk = new URLSearchParams(window.location.hash.slice(1)).get(
        "token",
      );
      setTokenState(tk);
      if (new URLSearchParams(window.location.search).has("token")) {
        setStaleLink(true); // 旧 ?token= 链接:明确失效提示,不采纳 query 里的 token
      } else if (!tk) {
        setStaleLink(false);
        setError(t.register.noToken);
      } else {
        setStaleLink(false);
        setError(""); // 同一个 tab 换上新链接:清掉上一轮的「缺少 token」
      }
    };
    readHash();
    window.addEventListener("hashchange", readHash);
    return () => window.removeEventListener("hashchange", readHash);
  }, []);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<{ token: string }>("/api/auth/register", {
        method: "POST",
        body: JSON.stringify({
          token,
          username,
          password,
          displayName,
          clientType: "web",
        }),
      });
      setToken(res.token);
      // 落地规则同 login(spec 0248 §4:沿用 login 落地)
      try {
        const me = await api<Me>("/api/members/me");
        setMe(me);
        const last = me.lastProjectKey;
        if (last) {
          await api(`/api/projects/${last}`);
          router.replace(`/p/${last}`);
          return;
        }
      } catch {}
      router.replace("/");
    } catch (err) {
      setError(err instanceof Error ? err.message : t.register.failed);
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
              {t.register.title}
            </Typography>
            <TextField
              label={t.register.username}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              InputLabelProps={{ shrink: true }}
              autoFocus
              required
              disabled={!token}
              slotProps={{ htmlInput: { maxLength: 32 } }}
            />
            <TextField
              label={t.register.password}
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              InputLabelProps={{ shrink: true }}
              required
              disabled={!token}
            />
            <TextField
              label={t.register.displayName}
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              InputLabelProps={{ shrink: true }}
              required
              disabled={!token}
            />
            {/* 提交期错误(body2);无 token 的静态提示走下方 Alert,不双份 */}
            {error && token && (
              <Typography color="error" variant="body2">
                {error}
              </Typography>
            )}
            <Button type="submit" variant="contained" disabled={busy || !token}>
              {t.register.submit}
            </Button>
            {!token && (
              <Alert severity="warning">
                {staleLink ? t.register.staleToken : t.register.noToken}
              </Alert>
            )}
          </Stack>
        </CardContent>
      </Card>
    </Box>
  );
}
