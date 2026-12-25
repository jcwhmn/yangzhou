"use client";
// spec 0424(YPJ-657):票详情右栏「参与人」段——只读 chips(角色+来源);编辑态草稿行(成员/角色/移出),
// 保存 = PUT 全集(服务端保留既有 active 行 source,缺省软移出)。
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
import type { Participant, RoleLite } from "../types";

type DraftRow = { memberId: string; roleKey: string };

export function ParticipantsSection({
  participants,
  roles,
  members,
  onSave,
}: {
  participants: Participant[];
  roles: RoleLite[];
  members: { memberId: string; displayName: string }[];
  onSave: (entries: { memberId: string; roleKey: string }[]) => Promise<void>;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState<DraftRow[]>([]);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  const start = () => {
    setDraft(
      participants.map((p) => ({
        memberId: p.memberId,
        roleKey: p.roleKey,
      })),
    );
    setError("");
    setEditing(true);
  };

  const save = async () => {
    if (draft.some((r) => !r.memberId || !r.roleKey)) {
      setError(t.sidebar.participantIncomplete);
      return;
    }
    const keys = draft.map((r) => `${r.memberId}|${r.roleKey}`);
    if (new Set(keys).size !== keys.length) {
      setError(t.sidebar.participantDuplicate);
      return;
    }
    setSaving(true);
    setError("");
    try {
      await onSave(
        draft.map((r) => ({ memberId: r.memberId, roleKey: r.roleKey })),
      );
      setEditing(false);
    } catch (e) {
      setError(
        e instanceof Error && e.message
          ? e.message
          : t.sidebar.participantSaveFailed,
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <Box sx={{ mt: 2 }} data-testid="participants-section">
      <Stack direction="row" alignItems="center" spacing={1}>
        <Typography variant="caption" color="text.secondary" sx={{ flex: 1 }}>
          {t.sidebar.participants}
        </Typography>
        {!editing ? (
          <Button
            size="small"
            onClick={start}
            aria-label={t.sidebar.participantsEdit}
          >
            {t.sidebar.participantsEdit}
          </Button>
        ) : (
          <>
            <Button
              size="small"
              variant="contained"
              disabled={saving}
              onClick={save}
              aria-label={t.sidebar.participantsSave}
            >
              {t.sidebar.participantsSave}
            </Button>
            <Button
              size="small"
              disabled={saving}
              onClick={() => setEditing(false)}
              aria-label={t.sidebar.participantsCancel}
            >
              {t.sidebar.participantsCancel}
            </Button>
          </>
        )}
      </Stack>
      {error && (
        <Typography role="alert" variant="caption" color="error">
          {error}
        </Typography>
      )}
      {editing ? (
        <Stack spacing={1} sx={{ mt: 1 }}>
          {draft.map((row, i) => (
            <Stack
              key={i}
              direction="row"
              spacing={0.5}
              alignItems="center"
              data-testid="participant-draft-row"
            >
              <Dropdown
                size="small"
                ariaLabel={t.sidebar.participantMember}
                placeholder={t.sidebar.participantMemberPlaceholder}
                value={row.memberId}
                options={members.map((m) => ({
                  value: m.memberId,
                  label: m.displayName,
                }))}
                onChange={(v) =>
                  setDraft((d) =>
                    d.map((r, j) => (j === i ? { ...r, memberId: v } : r)),
                  )
                }
                disabled={saving}
                sx={{ flex: 1 }}
              />
              <Dropdown
                size="small"
                ariaLabel={t.sidebar.participantRole}
                placeholder={t.sidebar.participantRolePlaceholder}
                value={row.roleKey}
                options={roles.map((r) => ({
                  value: r.key,
                  label: roleLabel(r.key),
                }))}
                onChange={(v) =>
                  setDraft((d) =>
                    d.map((r, j) => (j === i ? { ...r, roleKey: v } : r)),
                  )
                }
                disabled={saving}
                sx={{ flex: 1 }}
              />
              <IconButton
                size="small"
                aria-label={t.sidebar.participantRemove}
                disabled={saving}
                onClick={() => setDraft((d) => d.filter((_, j) => j !== i))}
              >
                <CloseIcon fontSize="small" />
              </IconButton>
            </Stack>
          ))}
          <Box>
            <Button
              size="small"
              disabled={saving}
              onClick={() =>
                setDraft((d) => [...d, { memberId: "", roleKey: "" }])
              }
            >
              {t.sidebar.participantAdd}
            </Button>
          </Box>
        </Stack>
      ) : participants.length === 0 ? (
        <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
          {t.sidebar.participantsEmpty}
        </Typography>
      ) : (
        <Stack spacing={0.5} sx={{ mt: 0.5 }}>
          {participants.map((p) => (
            <Stack
              key={p.participantId}
              direction="row"
              spacing={1}
              alignItems="center"
              data-testid="participant-row"
            >
              <Chip
                size="small"
                label={`${p.memberName} · ${roleLabel(p.roleKey)}`}
              />
              <Typography variant="caption" color="text.secondary">
                {t.sidebar.participantSource[p.source] ?? p.source}
              </Typography>
            </Stack>
          ))}
        </Stack>
      )}
    </Box>
  );
}
