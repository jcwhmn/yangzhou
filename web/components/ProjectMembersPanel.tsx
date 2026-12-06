"use client";

import {
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from "@mui/material";
import AddIcon from "@mui/icons-material/Add";
import ContentCopyIcon from "@mui/icons-material/ContentCopy";
import ResetPasswordDialog from "@/app/members/ResetPasswordDialog";
import { ProjectAccountDialog } from "@/components/ProjectAccountDialog";
import { useCallback, useEffect, useState } from "react";
import { api } from "@/lib/api";
import { refreshMe } from "@/lib/me-store";
import { Role, RoleValue } from "@/lib/roles";
import { t } from "@/lib/texts";

type Member = {
  memberId: string;
  displayName: string;
  username: string | null;
  virtual: boolean;
};
// YPJ-308 → YPJ-314(spec 0192):role ∈ lead | member(池基础);虚拟成员恒 member(后端 Q19 只进池)
// YPJ-316(spec 0193):disabled = 工作区禁用透出,行灰显 + 已停用 chip + 授/收按钮隐藏
type PoolMember = {
  memberId: string;
  displayName: string;
  virtual: boolean;
  role: RoleValue;
  disabled: boolean;
  // YPJ-317(spec 0195):admin = workspace admin 透出,admin chip + 隐藏授 lead(AdminGuard 兜底已有 lead 权限)
  admin: boolean;
};
type StatusLite = { name: string; statusType: string };
type ItemLite = { assignee: string | null; status: string };

/**
 * 项目成员池管理面板(V4-S2):池 = "合法指派范围"。
 * 无行 = 全 workspace 池可用(存量零配置);有行 = 仅池内可指派/进候选(V3.5-B 语义)。
 */
export function ProjectMembersPanel({
  embedded = false,
  projectKey,
  open,
  onClose,
  onChanged,
}: {
  embedded?: boolean;
  projectKey: string;
  open: boolean;
  onClose: () => void;
  onChanged: () => void;
}) {
  const [pool, setPool] = useState<PoolMember[]>([]);
  const [all, setAll] = useState<Member[]>([]);
  const [busy, setBusy] = useState<Set<string>>(new Set());
  const [error, setError] = useState("");
  // YPJ-309:项目内建号框 / 池内重置密码框(挂载即开、关闭即卸载)
  const [acctOpen, setAcctOpen] = useState(false);
  const [resetFor, setResetFor] = useState<PoolMember | null>(null);
  // YPJ-292(spec 0248):邀请入池;链接原文仅生成响应返回一次,持有在 state
  type InviteRow = {
    inviteId: string;
    createdBy: string;
    createdAt: string;
    expiresAt: string;
  };
  const [invites, setInvites] = useState<InviteRow[] | null>(null);
  const [inviteUrl, setInviteUrl] = useState("");
  const [copied, setCopied] = useState(false);

  const load = useCallback(async () => {
    try {
      const [p, a, proj, items] = await Promise.all([
        api<PoolMember[]>(`/api/projects/${projectKey}/members`),
        api<Member[]>("/api/members"),
        api<{ statuses: StatusLite[] }>(`/api/projects/${projectKey}`),
        api<ItemLite[]>(`/api/projects/${projectKey}/items`),
      ]);
      setPool(p);
      setAll(a);
      // V11-S5 成员色点:🟢 有非终态 assignee item / ⚪ 无(按 displayName 聚合,workspace 内唯一)
      const finalNames = new Set(
        proj.statuses
          .filter((s) => s.statusType === "FINAL")
          .map((s) => s.name),
      );
      setBusy(
        new Set(
          items
            .filter((i) => i.assignee && !finalNames.has(i.status))
            .map((i) => i.assignee!),
        ),
      );
    } catch (e) {
      setError(e instanceof Error ? e.message : "加载失败");
    }
    // YPJ-292:邀请列表独立拉(lead+ 门;非 lead 静默降级,不干扰主数据错误路径)
    try {
      setInvites(await api<InviteRow[]>(`/api/projects/${projectKey}/invites`));
    } catch {
      setInvites([]);
    }
  }, [projectKey]);

  useEffect(() => {
    if (open) load();
  }, [open, load]);

  async function add(memberId: string) {
    setError("");
    try {
      await api(`/api/projects/${projectKey}/members`, {
        method: "POST",
        body: JSON.stringify({ memberId }),
      });
      await load();
      onChanged();
    } catch (e) {
      setError(e instanceof Error ? e.message : "添加失败");
    }
  }

  async function remove(memberId: string) {
    setError("");
    try {
      await api(`/api/projects/${projectKey}/members/${memberId}`, {
        method: "DELETE",
      });
      await load();
      onChanged();
    } catch (e) {
      setError(e instanceof Error ? e.message : "移除失败");
    }
  }

  // YPJ-308:授/收角色;后端守门(403 / 400 原文就地),自己收回自己后入口要即时消失 → refreshMe
  async function setRole(memberId: string, role: RoleValue) {
    setError("");
    try {
      await api(`/api/projects/${projectKey}/members/${memberId}/role`, {
        method: "PUT",
        body: JSON.stringify({ role }),
      });
      await load();
      onChanged();
      void refreshMe();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.membersPanel.setRoleFailed);
    }
  }

  // YPJ-292(spec 0248):生成/撤销邀请;错误就地展示
  async function createInvite() {
    setError("");
    setCopied(false);
    try {
      const r = await api<{ url: string }>(
        `/api/projects/${projectKey}/invites`,
        {
          method: "POST",
          body: JSON.stringify({}),
        },
      );
      setInviteUrl(r.url);
      await loadInvites();
    } catch (e) {
      setError(
        e instanceof Error ? e.message : t.membersPanel.inviteCreateFailed,
      );
    }
  }

  async function revokeInvite(inviteId: string) {
    setError("");
    try {
      await api(`/api/projects/${projectKey}/invites/${inviteId}`, {
        method: "DELETE",
      });
      if (inviteUrl) setInviteUrl("");
      await loadInvites();
    } catch (e) {
      setError(
        e instanceof Error ? e.message : t.membersPanel.inviteRevokeFailed,
      );
    }
  }

  async function loadInvites() {
    try {
      setInvites(await api<InviteRow[]>(`/api/projects/${projectKey}/invites`));
    } catch {
      setInvites([]);
    }
  }

  async function copyInviteUrl() {
    await navigator.clipboard.writeText(inviteUrl);
    setCopied(true);
  }

  const inPool = new Set(pool.map((p) => p.memberId));
  const candidates = all.filter((m) => !inPool.has(m.memberId));

  // YPJ-187:embedded=设置中枢内容态(无 Dialog 壳);缺省保留原独立弹层
  const body = (
    <>
      <DialogContent>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          {pool.length === 0
            ? t.membersPanel.poolEmpty
            : t.membersPanel.poolConfigured}
        </Typography>
        {error && (
          <Typography color="error" variant="body2" sx={{ mb: 1 }}>
            {error}
          </Typography>
        )}

        <Stack spacing={0.5} sx={{ mb: 2 }}>
          <Typography variant="caption" color="text.secondary">
            {t.membersPanel.busyLegend}
          </Typography>
          {pool.map((m) => (
            <Stack
              key={m.memberId}
              direction="row"
              spacing={1}
              alignItems="center"
              justifyContent="space-between"
              sx={{ opacity: m.disabled ? 0.5 : 1 }}
            >
              <Stack direction="row" spacing={1} alignItems="center">
                <span aria-label={busy.has(m.displayName) ? "进行中" : "空闲"}>
                  {busy.has(m.displayName) ? "🟢" : "⚪"}
                </span>
                <Typography variant="body2">{m.displayName}</Typography>
                {m.virtual && (
                  <Chip size="small" label="虚拟" variant="outlined" />
                )}
                <Chip
                  size="small"
                  color={m.role === Role.lead ? "primary" : "default"}
                  variant={m.role === Role.member ? "outlined" : "filled"}
                  label={
                    m.role === Role.lead
                      ? t.membersPanel.roleLead
                      : t.membersPanel.roleMember
                  }
                />
                {m.admin && (
                  <Chip
                    size="small"
                    color="secondary"
                    variant="outlined"
                    label={t.membersPanel.adminChip}
                  />
                )}
                {m.disabled && (
                  <Chip
                    size="small"
                    variant="outlined"
                    label={t.membersPanel.disabledChip}
                  />
                )}
              </Stack>
              <Stack direction="row" spacing={0.5}>
                {!m.virtual &&
                  !m.disabled &&
                  (m.role === Role.lead ? (
                    <Button
                      size="small"
                      onClick={() => setRole(m.memberId, Role.member)}
                    >
                      {t.membersPanel.revokeLead}
                    </Button>
                  ) : !m.admin ? (
                    <Button
                      size="small"
                      onClick={() => setRole(m.memberId, Role.lead)}
                    >
                      {t.membersPanel.grantLead}
                    </Button>
                  ) : null)}
                {!m.virtual && (
                  <Button size="small" onClick={() => setResetFor(m)}>
                    {t.membersPanel.resetPassword}
                  </Button>
                )}
                <Button
                  size="small"
                  color="error"
                  onClick={() => remove(m.memberId)}
                >
                  移除
                </Button>
              </Stack>
            </Stack>
          ))}
          {pool.length === 0 && (
            <Typography variant="body2" color="text.secondary">
              (池为空——全 workspace 成员可被指派)
            </Typography>
          )}
        </Stack>

        <Stack
          direction="row"
          alignItems="center"
          justifyContent="space-between"
        >
          <Typography variant="subtitle2">{t.membersPanel.addable}</Typography>
          <Button
            size="small"
            startIcon={<AddIcon />}
            onClick={() => setAcctOpen(true)}
          >
            {t.membersPanel.createAccount}
          </Button>
        </Stack>
        <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
          {candidates.map((m) => (
            <Chip
              key={m.memberId}
              label={`+ ${m.displayName}`}
              onClick={() => add(m.memberId)}
            />
          ))}
          {candidates.length === 0 && (
            <Typography variant="body2" color="text.secondary">
              (全员已在池中)
            </Typography>
          )}

          {/* YPJ-292(spec 0248):邀请入池;面板仅 lead+/admin 可达(设置中枢入口已门),后端仍守门 */}
          <Typography variant="subtitle2" sx={{ mt: 2 }}>
            {t.membersPanel.inviteTitle}
          </Typography>
          <Typography variant="caption" color="text.secondary">
            {t.membersPanel.inviteHint}
          </Typography>
          <Stack direction="row" spacing={1} alignItems="center">
            <Button size="small" onClick={createInvite}>
              {t.membersPanel.inviteGenerate}
            </Button>
            {inviteUrl && (
              <>
                <Typography
                  variant="body2"
                  sx={{ wordBreak: "break-all", flex: 1 }}
                >
                  {inviteUrl}
                </Typography>
                <Button
                  size="small"
                  startIcon={<ContentCopyIcon />}
                  onClick={copyInviteUrl}
                >
                  {copied
                    ? t.membersPanel.inviteCopied
                    : t.membersPanel.inviteCopy}
                </Button>
              </>
            )}
          </Stack>
          {invites !== null && (
            <Stack spacing={0.5}>
              {invites.length === 0 && (
                <Typography variant="body2" color="text.secondary">
                  {t.membersPanel.inviteEmpty}
                </Typography>
              )}
              {invites.map((i) => (
                <Stack
                  key={i.inviteId}
                  direction="row"
                  spacing={1}
                  alignItems="center"
                  justifyContent="space-between"
                >
                  <Typography variant="body2" color="text.secondary">
                    {new Date(i.createdAt).toLocaleString()} →
                    {new Date(i.expiresAt).toLocaleString()}
                  </Typography>
                  <Button
                    size="small"
                    color="error"
                    onClick={() => revokeInvite(i.inviteId)}
                  >
                    {t.membersPanel.inviteRevoke}
                  </Button>
                </Stack>
              ))}
            </Stack>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>关闭</Button>
      </DialogActions>
      {acctOpen && (
        <ProjectAccountDialog
          projectKey={projectKey}
          onClose={() => setAcctOpen(false)}
          onDone={async () => {
            await load();
            onChanged();
          }}
        />
      )}
      {resetFor && (
        <ResetPasswordDialog
          member={resetFor}
          onClose={() => setResetFor(null)}
          onSubmit={async (password) => {
            await api(
              `/api/projects/${projectKey}/members/${resetFor.memberId}/credentials`,
              {
                method: "PUT",
                body: JSON.stringify({ password }),
              },
            );
            await load();
          }}
        />
      )}
    </>
  );
  if (embedded) return body;

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{t.membersPanel.title}</DialogTitle>
      {body}
    </Dialog>
  );
}
