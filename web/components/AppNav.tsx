"use client";

import {
  Badge,
  Box,
  Button,
  Menu,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import ExpandMore from "@mui/icons-material/ExpandMore";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { ChangePasswordDialog } from "@/components/ChangePasswordDialog";
import { api } from "@/lib/api";
import { selectionStartFor } from "@/lib/jumpSelection";
import { clearMe, useMe } from "@/lib/me-store";
import { subscribeUnread } from "@/lib/notifications-store";
import { t } from "@/lib/texts";

type Fav = { projectId: string; key: string; name: string };

/** 全站导航(V9-S2:根 layout 持久挂载;铃铛订阅单例 store;⭐ 收藏下拉)。 */
export function AppNav() {
  const pathname = usePathname();
  const router = useRouter();
  const [unread, setUnread] = useState(0);
  const [favAnchor, setFavAnchor] = useState<HTMLElement | null>(null);
  const [favs, setFavs] = useState<Fav[]>([]);
  const [jump, setJump] = useState("");
  const [jumpErr, setJumpErr] = useState(false);
  // YPJ-304(spec 0183 §2.2):「当前用户 ▾」菜单。YPJ-305(spec 0184 §2.2):whoami 改走 me-store 单例——
  // 登录页 setMe 即时就位、订阅时 me 为空才拉一次(根 layout 持久挂载,登录页不渲染)
  const onLogin = pathname === "/login";
  const me = useMe();
  const [userAnchor, setUserAnchor] = useState<HTMLElement | null>(null);
  const [pwdOpen, setPwdOpen] = useState(false);

  // YPJ-319(spec 0196):工作区页「‹ 上次项目」——根挂载记最近进过的项目 key;硬刷新回落 whoami 快照(me-store 的
  // lastProjectKey 不随 PUT 刷新,只在无内存值时用)
  const [lastVisited, setLastVisited] = useState<string | null>(null);
  const visitedKey = pathname.match(/^\/p\/([^/]+)/)?.[1]?.toUpperCase();
  useEffect(() => {
    if (visitedKey) setLastVisited(visitedKey);
  }, [visitedKey]);
  const backKey = lastVisited ?? me?.lastProjectKey?.toUpperCase() ?? null;
  const showBack =
    !!backKey && !visitedKey && pathname !== "/" && pathname !== "/login";

  // 项目上下文预填(Y63 补充):/p/{key} 页内预置 "KEY-",只输编号回车即达;清空可跨项目输全号
  const projectKey = pathname.match(/^\/p\/([^/]+)/)?.[1]?.toUpperCase();
  useEffect(() => {
    setJump(projectKey ? `${projectKey}-` : "");
    setJumpErr(false);
  }, [projectKey]);

  useEffect(() => subscribeUnread(setUnread), []);

  const loadFavs = useCallback(async () => {
    try {
      setFavs(await api<Fav[]>("/api/favorites"));
    } catch {
      setFavs([]);
    }
  }, []);

  const openFavs = useCallback(
    (e: React.MouseEvent<HTMLElement>) => {
      setFavAnchor(e.currentTarget);
      loadFavs();
    },
    [loadFavs],
  );

  async function removeFav(projectKey: string) {
    try {
      await api(`/api/projects/${projectKey}/favorite`, { method: "DELETE" });
      await loadFavs();
    } catch {
      /* 静默 */
    }
  }

  // YPJ-107:当前项目收藏切换,下拉顶部展示(状态用已加载 favs 判定,key 比较不区分大小写)
  const isFav =
    projectKey !== undefined &&
    favs.some((f) => f.key.toUpperCase() === projectKey);

  async function toggleCurrentFav() {
    if (!projectKey) return;
    try {
      await api(`/api/projects/${projectKey}/favorite`, {
        method: isFav ? "DELETE" : "PUT",
      });
      await loadFavs();
    } catch {
      /* 静默 */
    }
  }

  // 编号直达(YPJ-63):回车跳 /p/{key}/i/{编号},解析归详情页;非法格式就地提示
  function doJump() {
    const v = jump.trim().toUpperCase();
    if (!/^[A-Z0-9]+-\d+$/.test(v)) {
      setJumpErr(true);
      return;
    }
    setJumpErr(false);
    router.push(`/p/${v.split("-")[0]}/i/${v}`);
  }

  function logout() {
    setUserAnchor(null);
    clearMe();
    localStorage.removeItem("yz-token");
    router.push("/login");
  }

  if (onLogin) return null;

  const allLinks: { href: string; label: string; adminOnly?: boolean }[] = [
    { href: "/", label: t.nav.home },
    { href: "/roadmap", label: t.roadmap.nav },
    { href: "/capabilities", label: t.nav.capabilities },
    { href: "/attributes", label: t.nav.attributes, adminOnly: true },
    { href: "/members", label: t.nav.members, adminOnly: true },
    { href: "/templates", label: t.nav.templates, adminOnly: true },
    { href: "/standup", label: t.nav.standup },
    { href: "/recycle-bin", label: t.nav.recycle_bin },
  ];
  // YPJ-305(spec 0184 §2.2):admin-only 入口按 me.admin 过滤;me 未知(null)不渲染(fail-closed)
  const links = allLinks.filter((it) => !it.adminOnly || me?.admin === true);

  return (
    <Stack
      direction="row"
      spacing={3}
      alignItems="center"
      sx={{ mb: 3, borderBottom: 1, borderColor: "divider", pb: 1 }}
    >
      <Typography
        variant="h6"
        component={Link}
        prefetch={false}
        href="/"
        sx={{ textDecoration: "none", color: "inherit" }}
      >
        {t.appName}
      </Typography>
      {showBack && backKey && (
        <Typography
          component={Link}
          prefetch={false}
          href={`/p/${backKey}/board`}
          sx={{ textDecoration: "none", color: "text.secondary" }}
        >
          {t.nav.backProject(backKey)}
        </Typography>
      )}
      {links.map((it) => {
        const active = pathname === it.href;
        return (
          <Typography
            key={it.href}
            component={Link}
            prefetch={false}
            href={it.href}
            sx={{
              textDecoration: "none",
              color: active ? "primary.main" : "text.secondary",
              fontWeight: active ? 700 : 400,
            }}
          >
            {it.label}
          </Typography>
        );
      })}
      <Button color="inherit" size="small" onClick={openFavs}>
        {t.nav.favorites}
      </Button>
      <TextField
        size="small"
        placeholder={t.nav.jump_placeholder}
        value={jump}
        onChange={(e) => setJump(e.target.value)}
        onKeyDown={(e) => e.key === "Enter" && doJump()}
        onFocus={(e) => {
          // YPJ-471:再聚焦只选编号段,保留 "KEY-" 前缀(全选会让直接输数字校验失败)。
          // 鼠标点击会随后续 mouseup 把程序化选区塌回点击点,故推迟到手势结束后再选
          const el = e.currentTarget;
          const value = el.value;
          const start = selectionStartFor(value);
          setTimeout(() => {
            if (document.activeElement === el)
              el.setSelectionRange(start, value.length);
          }, 0);
        }}
        error={jumpErr}
        helperText={jumpErr ? t.nav.jump_hint : undefined}
        sx={{
          ml: "auto",
          width: 190,
          "& .MuiFormHelperText-root": { whiteSpace: "nowrap" },
        }}
      />
      <Typography
        component={Link}
        prefetch={false}
        href="/notifications"
        sx={{
          textDecoration: "none",
          color:
            pathname === "/notifications" ? "primary.main" : "text.secondary",
        }}
        aria-label={t.notif.bell}
      >
        <Badge badgeContent={unread} color="error" max={99}>
          🔔
        </Badge>
      </Typography>
      <Button
        color="inherit"
        size="small"
        endIcon={<ExpandMore />}
        onClick={(e) => setUserAnchor(e.currentTarget)}
        aria-label={t.nav.account}
      >
        {me?.displayName || t.nav.account}
      </Button>
      <Menu
        anchorEl={userAnchor}
        open={userAnchor !== null}
        onClose={() => setUserAnchor(null)}
      >
        <MenuItem
          onClick={() => {
            setUserAnchor(null);
            setPwdOpen(true);
          }}
        >
          {t.nav.changePassword}
        </MenuItem>
        <MenuItem onClick={logout}>{t.nav.logout}</MenuItem>
      </Menu>
      <ChangePasswordDialog open={pwdOpen} onClose={() => setPwdOpen(false)} />

      <Menu
        anchorEl={favAnchor}
        open={favAnchor !== null}
        onClose={() => setFavAnchor(null)}
      >
        {projectKey && (
          <Box sx={{ px: 2, py: 1 }}>
            <Button
              size="small"
              fullWidth
              variant={isFav ? "outlined" : "contained"}
              onClick={toggleCurrentFav}
            >
              {isFav ? t.fav.removeCurrent : t.fav.addCurrent} {projectKey}
            </Button>
          </Box>
        )}
        {favs.length === 0 && (
          <Typography variant="caption" sx={{ px: 2, py: 1, display: "block" }}>
            {t.fav.empty}
          </Typography>
        )}
        <Stack
          sx={{
            px: 2,
            py: 1,
            borderTop: "1px solid",
            borderColor: "divider",
            mt: 1,
          }}
        >
          <Link prefetch={false} href="/" onClick={() => setFavAnchor(null)}>
            <Typography variant="caption">浏览项目</Typography>
          </Link>
        </Stack>
        {favs.map((f) => (
          <Stack
            key={f.projectId}
            direction="row"
            spacing={1}
            alignItems="center"
            sx={{ px: 2, py: 0.5 }}
          >
            <Link
              prefetch={false}
              href={`/p/${f.key}`}
              style={{ textDecoration: "none", color: "inherit" }}
            >
              <Typography variant="body2">⭐ {f.name}</Typography>
            </Link>
            <Button size="small" color="error" onClick={() => removeFav(f.key)}>
              {t.fav.remove}
            </Button>
          </Stack>
        ))}
      </Menu>
    </Stack>
  );
}
