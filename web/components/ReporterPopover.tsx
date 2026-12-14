"use client";
// spec 0290(YPJ-470):报告人改人 popover——项目池成员列表 → PUT /items/{id}/reporter。
// 与 AssignPopover 的差别:不做候选/可行性判定(报告人是业务归属,不是工作分派),列表直接取池成员。
import { useState, type ReactNode } from "react";
import {
  Box,
  Button,
  CircularProgress,
  Popover,
  Stack,
  Typography,
} from "@mui/material";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";

type PoolMember = { memberId: string; displayName: string; virtual: boolean };

export function ReporterPopover({
  projectKey,
  itemId,
  reporter,
  onChanged,
  children,
}: {
  projectKey: string;
  itemId: string;
  /** 当前报告人显示名(null = 未记录) */
  reporter: string | null;
  onChanged?: () => void;
  children: (onClick: (e: React.MouseEvent<HTMLElement>) => void) => ReactNode;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [members, setMembers] = useState<PoolMember[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  function open(e: React.MouseEvent<HTMLElement>) {
    setAnchor(e.currentTarget);
    setError(null);
    api<PoolMember[]>(`/api/projects/${projectKey}/members`)
      .then(setMembers)
      .catch((err) =>
        setError(err instanceof Error ? err.message : "加载失败"),
      );
  }

  async function pick(memberId: string) {
    try {
      await api(`/api/items/${itemId}/reporter`, {
        method: "PUT",
        body: JSON.stringify({ reporterItemId: memberId }),
      });
      setAnchor(null);
      onChanged?.();
    } catch (err) {
      setError(err instanceof Error ? err.message : "保存失败");
    }
  }

  return (
    <>
      {children(open)}
      <Popover
        open={!!anchor}
        anchorEl={anchor}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: "bottom", horizontal: "left" }}
      >
        <Box sx={{ p: 1, minWidth: 200 }}>
          <Typography variant="caption" color="text.secondary">
            {t.reporter.pick}
          </Typography>
          {error && (
            <Typography color="error" variant="body2" sx={{ mt: 1 }}>
              {error}
            </Typography>
          )}
          {!members && !error && (
            <Stack sx={{ alignItems: "center", p: 1 }}>
              <CircularProgress size={18} />
            </Stack>
          )}
          {members && (
            <Stack sx={{ mt: 0.5 }}>
              {members.map((m) => (
                <Button
                  key={m.memberId}
                  size="small"
                  variant="text"
                  onClick={() => pick(m.memberId)}
                  sx={{
                    justifyContent: "flex-start",
                    textTransform: "none",
                    fontWeight: m.displayName === reporter ? 700 : 400,
                  }}
                >
                  {m.displayName}
                </Button>
              ))}
            </Stack>
          )}
        </Box>
      </Popover>
    </>
  );
}
