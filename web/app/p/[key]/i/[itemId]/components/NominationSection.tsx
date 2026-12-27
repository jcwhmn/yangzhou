"use client";
// spec 0422(YPJ-658):票详情「提名」段——pending 提名列表(等待 X 回复)+ 提名表单(角色/候选/落位/附言)。
// spec 0427(YPJ-659):先选角色拉候选排序(只读),点候选只选中、点发送才 POST。
// 落位 owner 需 lead(服务端 403 兜底);已有主时提名 owner 即改派(服务端要求 replace=true,前端直接带上)。
import { useRef, useState } from "react";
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
import type { NomineeRow, RoleLite } from "../types";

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
  hasAssignee,
  onLoadNominees,
  onNominate,
  onWithdraw,
}: {
  nominations: NominationRow[];
  roles: RoleLite[];
  hasAssignee: boolean;
  onLoadNominees: (roleKey: string) => Promise<NomineeRow[]>;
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
  const [nominees, setNominees] = useState<NomineeRow[]>([]);
  const [loadingNominees, setLoadingNominees] = useState(false);
  const [nomineesError, setNomineesError] = useState("");
  const [target, setTarget] = useState("participant");
  const [message, setMessage] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const reqSeq = useRef(0);

  const loadNominees = async (rk: string) => {
    const seq = ++reqSeq.current;
    setNominees([]);
    setNomineesError("");
    setLoadingNominees(true);
    try {
      const list = await onLoadNominees(rk);
      if (seq !== reqSeq.current) return;
      setNominees(list);
    } catch (e) {
      if (seq !== reqSeq.current) return;
      setNomineesError(
        e instanceof Error && e.message
          ? e.message
          : t.nomination.candidatesFailed,
      );
    } finally {
      if (seq === reqSeq.current) setLoadingNominees(false);
    }
  };

  const changeRole = (v: string) => {
    setRoleKey(v);
    setMemberId("");
    if (!v) {
      reqSeq.current++;
      setNominees([]);
      setNomineesError("");
      setLoadingNominees(false);
      return;
    }
    void loadNominees(v);
  };

  const close = () => {
    reqSeq.current++;
    setEditing(false);
    setMemberId("");
    setRoleKey("");
    setNominees([]);
    setNomineesError("");
    setLoadingNominees(false);
    setTarget("participant");
    setMessage("");
  };

  const send = async () => {
    if (!memberId || !roleKey) {
      setError(t.nomination.roleFirst);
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
      close();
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
            ariaLabel={t.nomination.role}
            placeholder={t.nomination.rolePlaceholder}
            value={roleKey}
            options={roles.map((r) => ({
              value: r.key,
              label: roleLabel(r.key),
            }))}
            onChange={changeRole}
            disabled={sending}
          />
          {!roleKey && (
            <Typography variant="caption" color="text.secondary">
              {t.nomination.roleFirst}
            </Typography>
          )}
          {roleKey && loadingNominees && (
            <Typography variant="caption" color="text.secondary">
              {t.nomination.candidatesLoading}
            </Typography>
          )}
          {roleKey && nomineesError && (
            <Stack direction="row" spacing={1} alignItems="center">
              <Typography role="alert" variant="caption" color="error">
                {nomineesError}
              </Typography>
              <Button size="small" onClick={() => void loadNominees(roleKey)}>
                {t.nomination.retry}
              </Button>
            </Stack>
          )}
          {roleKey &&
            !loadingNominees &&
            !nomineesError &&
            nominees.length === 0 && (
              <Typography variant="caption" color="text.secondary">
                {t.nomination.candidatesEmpty}
              </Typography>
            )}
          {roleKey &&
            !loadingNominees &&
            !nomineesError &&
            nominees.length > 0 && (
              <Stack spacing={0.5}>
                {nominees.map((n) => (
                  <Box
                    key={n.memberId}
                    component="button"
                    type="button"
                    data-testid="candidate-row"
                    disabled={n.alreadyNominated || sending}
                    aria-pressed={memberId === n.memberId}
                    onClick={() => {
                      if (!n.alreadyNominated) setMemberId(n.memberId);
                    }}
                    sx={{
                      textAlign: "left",
                      border: 1,
                      borderColor:
                        memberId === n.memberId ? "primary.main" : "divider",
                      borderRadius: 1,
                      bgcolor: "background.paper",
                      p: 0.75,
                      cursor: n.alreadyNominated ? "not-allowed" : "pointer",
                      opacity: n.alreadyNominated ? 0.6 : 1,
                    }}
                  >
                    <Stack direction="row" spacing={0.5} alignItems="center">
                      <Typography variant="body2" sx={{ flex: 1 }}>
                        #{n.rank} {n.displayName}
                      </Typography>
                      {n.wipWarning && (
                        <Chip
                          size="small"
                          color="warning"
                          label={t.nomination.wipWarning}
                        />
                      )}
                      {n.alreadyNominated && (
                        <Chip
                          size="small"
                          label={t.nomination.alreadyNominated}
                        />
                      )}
                    </Stack>
                    <Typography variant="caption" color="text.secondary">
                      {t.nomination.missing(n.missingCount)} ·{" "}
                      {t.nomination.delta(n.totalDelta)} ·{" "}
                      {t.nomination.wip(n.wipCount)}
                    </Typography>
                  </Box>
                ))}
              </Stack>
            )}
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
            <Button size="small" disabled={sending} onClick={close}>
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
