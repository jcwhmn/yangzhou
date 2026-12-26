"use client";
// spec 0422(YPJ-658):票详情「提名」段——pending 提名列表(等待 X 回复)+ 提名表单(成员/角色/落位/附言)。
// 落位 owner 需 lead(服务端 403 兜底);已有主时提名 owner 即改派(服务端要求 replace=true,前端直接带上)。
import { useState } from "react";
import {
  Box,
  Button,
  Chip,
  IconButton,
  Stack,
  Typography,
} from "@mui/material";
import CloseIcon from "@mui/icons-material/Close";
import { Dropdown } from "@/components/Dropdown";
import { roleLabel, t } from "@/lib/texts";
import type { RoleLite } from "../types";

export type NominationRow = {
  nominationId: string;
  nomineeId: string;
  nomineeName: string;
  roleKey: string;
  target: string;
  status: string;
};

export function NominationSection({
  nominations,
  roles,
  members,
  hasAssignee,
  onNominate,
  onWithdraw,
}: {
  nominations: NominationRow[];
  roles: RoleLite[];
  members: { memberId: string; displayName: string }[];
  hasAssignee: boolean;
  onNominate: (payload: {
    nomineeMemberId: string;
    roleKey: string;
    target: string;
    replace: boolean;
    message: string;
  }) => Promise<void>;
  onWithdraw: (nominationId: string) => Promise<void>;
}) {
  const [editing, setEditing] = useState(false);
  const [memberId, setMemberId] = useState("");
  const [roleKey, setRoleKey] = useState("");
  const [target, setTarget] = useState("participant");
  const [message, setMessage] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");

  const send = async () => {
    if (!memberId || !roleKey) {
      setError(t.nomination.sendFailed);
      return;
    }
    setSending(true);
    setError("");
    try {
      await onNominate({
        nomineeMemberId: memberId,
        roleKey,
        target,
        replace: target === "owner" && hasAssignee,
        message,
      });
      setEditing(false);
      setMemberId("");
      setRoleKey("");
      setTarget("participant");
      setMessage("");
    } catch (e) {
      setError(
        e instanceof Error && e.message ? e.message : t.nomination.sendFailed,
      );
    } finally {
      setSending(false);
    }
  };

  return (
    <Box sx={{ mt: 2 }} data-testid="nomination-section">
      <Stack direction="row" alignItems="center" spacing={1}>
        <Typography variant="caption" color="text.secondary" sx={{ flex: 1 }}>
          {t.nomination.nominate}
        </Typography>
        {!editing && (
          <Button size="small" onClick={() => setEditing(true)}>
            {t.nomination.nominate}
          </Button>
        )}
      </Stack>
      {error && (
        <Typography role="alert" variant="caption" color="error">
          {error}
        </Typography>
      )}
      {editing ? (
        <Stack spacing={1} sx={{ mt: 1 }} data-testid="nomination-form">
          <Dropdown
            size="small"
            ariaLabel={t.nomination.member}
            placeholder={t.nomination.memberPlaceholder}
            value={memberId}
            options={members.map((m) => ({
              value: m.memberId,
              label: m.displayName,
            }))}
            onChange={(v) => setMemberId(v)}
            disabled={sending}
          />
          <Dropdown
            size="small"
            ariaLabel={t.nomination.role}
            placeholder={t.nomination.rolePlaceholder}
            value={roleKey}
            options={roles.map((r) => ({
              value: r.key,
              label: roleLabel(r.key),
            }))}
            onChange={(v) => setRoleKey(v)}
            disabled={sending}
          />
          <Dropdown
            size="small"
            ariaLabel={t.nomination.target}
            value={target}
            options={[
              { value: "participant", label: t.nomination.targetParticipant },
              { value: "owner", label: t.nomination.targetOwner },
            ]}
            onChange={(v) => setTarget(v)}
            disabled={sending}
          />
          {target === "owner" && hasAssignee && (
            <Typography variant="caption" color="warning.main">
              {t.nomination.replaceHint}
            </Typography>
          )}
          <Box>
            <Button
              size="small"
              variant="contained"
              disabled={sending || !memberId || !roleKey}
              onClick={send}
            >
              {t.nomination.send}
            </Button>{" "}
            <Button
              size="small"
              disabled={sending}
              onClick={() => setEditing(false)}
            >
              {t.nomination.cancelEdit}
            </Button>
          </Box>
        </Stack>
      ) : nominations.length === 0 ? (
        <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
          {t.nomination.empty}
        </Typography>
      ) : (
        <Stack spacing={0.5} sx={{ mt: 0.5 }}>
          {nominations.map((n) => (
            <Stack
              key={n.nominationId}
              direction="row"
              spacing={1}
              alignItems="center"
              data-testid="nomination-row"
            >
              <Chip
                size="small"
                label={t.nomination.waiting(
                  n.nomineeName,
                  roleLabel(n.roleKey),
                )}
              />
              <IconButton
                size="small"
                aria-label={t.nomination.withdraw}
                onClick={() => void onWithdraw(n.nominationId)}
              >
                <CloseIcon fontSize="small" />
              </IconButton>
            </Stack>
          ))}
        </Stack>
      )}
    </Box>
  );
}
