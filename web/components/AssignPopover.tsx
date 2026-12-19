"use client";
// V16-1:分配入口上浮——assignee 显示位即可点入口,弹出候选 Popover(点外部/Esc 收起)。
// 未足项确认 Dialog 与详情页同一语义(hasUnmet 单一出处);candidateColor 见 Verdict.tsx。
// spec 0291(YPJ-473):「分配给我」置顶(认领),区隔线下为他人候选(lead 专属,普通成员置灰);
// 认领撞人 409 → 冲突弹层(lead 可「仍要改派」= force=true)。
import { useState, type ReactNode } from "react";
import { usePathname } from "next/navigation";
import {
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Popover,
  Stack,
  Typography,
} from "@mui/material";
import { ApiError, api } from "@/lib/api";
import { disambiguateNames } from "@/lib/memberNames";
import { t } from "@/lib/texts";
import {
  VerdictLine,
  candidateColor,
  type Signal,
  type Verdict,
} from "@/components/Verdict";

export type AssignCandidate = {
  rank: number;
  memberId: string;
  displayName: string;
  virtual: boolean;
  signal: Signal;
  missingCount: number;
  totalDelta: number;
  verdicts: Verdict[];
};

type Me = {
  memberId: string;
  displayName: string;
};

/** 未足项 = 缺门,或缺级/未评级判定(详情页指派给我与各 surface 共用此判定) */
export const hasUnmet = (
  c: Pick<AssignCandidate, "missingCount" | "verdicts">,
) =>
  c.missingCount > 0 ||
  c.verdicts.some(
    (v) => v.kind === "gap" || v.kind === "missing" || v.kind === "unrated",
  );

export function AssignPopover({
  itemId,
  assignee,
  onChanged,
  children,
}: {
  itemId: string;
  /** 当前负责人显示名(用于「当前」标注;surface 手上只有名字,按名匹配) */
  assignee: string | null;
  onChanged?: () => void;
  children: (onClick: (e: React.MouseEvent<HTMLElement>) => void) => ReactNode;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [cands, setCands] = useState<AssignCandidate[] | null>(null);
  const [confirmCand, setConfirmCand] = useState<AssignCandidate | null>(null);
  // spec 0291:me(认领目标)与 lead 判定;conflict = 409 弹层文案
  const [me, setMe] = useState<Me | null>(null);
  const [isLead, setIsLead] = useState(false);
  const [conflict, setConflict] = useState<string | null>(null);
  const pathname = usePathname();

  function open(e: React.MouseEvent<HTMLElement>) {
    // sprint 卡片外层是 Link、看板卡片 onClick 是路由跳转:吞掉冒泡与默认行为
    e.preventDefault();
    e.stopPropagation();
    setAnchor(e.currentTarget);
    setCands(null);
    setConflict(null);
    api<AssignCandidate[]>(`/api/items/${itemId}/candidates`)
      .then(setCands)
      .catch(() => setCands([]));
    // lead 判定:项目成员表里我的行(role=admin/lead);whoami 供「分配给我」目标
    api<Me>("/api/members/me")
      .then((who) => {
        setMe({ memberId: who.memberId, displayName: who.displayName });
        const key = pathname.split("/")[2];
        if (!key) return;
        api<{ memberId: string; role: string; admin: boolean }[]>(
          `/api/projects/${key}/members`,
        )
          .then((rows) => {
            const row = rows.find((r) => r.memberId === who.memberId);
            setIsLead(!!row && (row.role === "lead" || row.admin));
          })
          .catch(() => setIsLead(false));
      })
      .catch(() => setMe(null));
  }
  const close = () => setAnchor(null);

  async function tryAssign(c: AssignCandidate) {
    if (hasUnmet(c)) setConfirmCand(c);
    else await assign(c.memberId);
  }

  async function assign(memberId: string | null, force = false) {
    try {
      await api(`/api/items/${itemId}/assignee`, {
        method: "PUT",
        body: JSON.stringify({ assigneeItemId: memberId, force }),
      });
      setConfirmCand(null);
      setConflict(null);
      close();
      onChanged?.();
    } catch (err) {
      if (err instanceof ApiError && err.status === 409) {
        // spec 0291:认领撞人——就地弹层,lead 可「仍要改派」(force)
        setConfirmCand(null);
        setConflict(err.message);
        onChanged?.();
      } else {
        throw err;
      }
    }
  }

  const others = cands?.filter((c) => c.memberId !== me?.memberId) ?? null;
  // YPJ-599:候选人同名加序号区分(显示用;比较/请求仍用 memberId/displayName)
  const candNames = disambiguateNames((cands ?? []).map((c) => c.displayName));
  const candNameOf = (c: AssignCandidate) =>
    candNames[(cands ?? []).indexOf(c)] ?? c.displayName;
  // spec 0291:me 已知才做「排除自己」;whoami 慢/失败时退化为全量渲染(闪烁窗口极小,好过死等)

  return (
    <>
      {children(open)}
      <Popover
        open={anchor !== null}
        anchorEl={anchor}
        onClose={close}
        anchorOrigin={{ vertical: "bottom", horizontal: "left" }}
        transformOrigin={{ vertical: "top", horizontal: "left" }}
        // React portal 事件沿组件树冒泡:不切开,内层「指派」点击会冒到看板卡片的路由 onClick
        slotProps={{
          paper: { onClick: (e: React.MouseEvent) => e.stopPropagation() },
        }}
      >
        <Stack
          sx={{
            p: 1.5,
            minWidth: 320,
            maxWidth: 400,
            maxHeight: 480,
            overflowY: "auto",
          }}
          spacing={1}
        >
          <Typography variant="subtitle2">{t.assign.whoTitle}</Typography>
          {assignee && (
            <Button
              size="small"
              sx={{ alignSelf: "flex-start" }}
              onClick={() => assign(null)}
            >
              {t.assignDialog.clear}
            </Button>
          )}
          {/* spec 0291:分配给我(认领)置顶 */}
          {me && (
            <Button
              size="small"
              variant="contained"
              sx={{ alignSelf: "flex-start" }}
              onClick={() => assign(me.memberId)}
            >
              {t.assign.assignToMe}
            </Button>
          )}
          <Divider />
          {cands === null && (
            <Typography variant="body2" color="text.secondary">
              {t.assign.loading}
            </Typography>
          )}
          {cands !== null && (others?.length ?? 0) === 0 && (
            <Typography variant="body2" color="text.secondary">
              {t.assign.noCandidates}
            </Typography>
          )}
          {!isLead && (others?.length ?? 0) > 0 && (
            <Typography variant="caption" color="text.secondary">
              {t.assign.leadOnly}
            </Typography>
          )}
          {isLead &&
            others?.map((c) => {
              const current = c.displayName === assignee;
              const color = candidateColor(c);
              return (
                <Box
                  key={c.memberId}
                  data-testid="cand-row"
                  sx={{
                    borderLeft: "3px solid " + color,
                    pl: 1,
                    py: 0.5,
                    opacity: current ? 0.66 : 1,
                  }}
                >
                  <Stack direction="row" spacing={1} alignItems="center">
                    <Chip size="small" label={`#${c.rank}`} />
                    <Typography variant="body2">
                      {candNameOf(c)}
                      {c.virtual ? t.assign.virtualSuffix : ""}
                    </Typography>
                    {current && (
                      <Chip
                        size="small"
                        color="primary"
                        variant="outlined"
                        label={t.assign.current}
                      />
                    )}
                    <Chip
                      size="small"
                      variant="outlined"
                      sx={{ color, borderColor: color }}
                      label={t.assign.gapSummary(c.missingCount, c.totalDelta)}
                    />
                    <Button
                      size="small"
                      variant="contained"
                      sx={{ ml: "auto" }}
                      onClick={() => tryAssign(c)}
                    >
                      {t.assign.assignBtn}
                    </Button>
                  </Stack>
                  {c.verdicts.map((v, i) => (
                    <VerdictLine key={i} v={v} />
                  ))}
                </Box>
              );
            })}
          {!isLead &&
            others?.map((c) => (
              <Box
                key={c.memberId}
                sx={{ pl: 1, py: 0.5, opacity: 0.5 }}
                data-testid="cand-row-disabled"
              >
                <Stack direction="row" spacing={1} alignItems="center">
                  <Chip size="small" label={`#${c.rank}`} />
                  <Typography variant="body2">
                    {candNameOf(c)}
                    {c.virtual ? t.assign.virtualSuffix : ""}
                  </Typography>
                </Stack>
              </Box>
            ))}
        </Stack>
      </Popover>
      <Dialog
        open={confirmCand !== null}
        onClose={() => setConfirmCand(null)}
        // 同 Popover:Dialog 也 portal,阻断向 surface 卡片的冒泡
        slotProps={{
          paper: { onClick: (e: React.MouseEvent) => e.stopPropagation() },
        }}
      >
        <DialogTitle>{t.assign.confirmTitle}</DialogTitle>
        <DialogContent>
          <Typography>
            {confirmCand?.displayName}:{t.assignDialog.unmetWarning}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmCand(null)}>
            {t.assign.cancel}
          </Button>
          <Button
            color="warning"
            variant="contained"
            onClick={() => {
              if (confirmCand) void assign(confirmCand.memberId);
            }}
          >
            {t.assign.confirmAnyway}
          </Button>
        </DialogActions>
      </Dialog>
      {/* spec 0291:认领撞人 409 弹层——提示现 assignee;lead 可 force 改派 */}
      <Dialog
        open={conflict !== null}
        onClose={() => setConflict(null)}
        slotProps={{
          paper: { onClick: (e: React.MouseEvent) => e.stopPropagation() },
        }}
      >
        <DialogTitle>{t.assign.conflictTitle}</DialogTitle>
        <DialogContent>
          <Typography>{conflict}</Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConflict(null)}>{t.assign.close}</Button>
          {isLead && me && (
            <Button
              color="warning"
              variant="contained"
              onClick={() => void assign(me.memberId, true)}
            >
              {t.assign.reassignAnyway}
            </Button>
          )}
        </DialogActions>
      </Dialog>
    </>
  );
}
