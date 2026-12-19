"use client";

import {
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  IconButton,
  Skeleton,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
} from "@mui/material";
import { PageShell } from "@/components/PageShell";
import { Dropdown } from "@/components/Dropdown";
import { Forbidden } from "@/components/Forbidden";
import CreateAccountDialog from "./CreateAccountDialog";
import ResetPasswordDialog from "./ResetPasswordDialog";
import ConfirmDialog from "./ConfirmDialog";
import LockResetIcon from "@mui/icons-material/LockReset";
import DeleteIcon from "@mui/icons-material/Delete";
import SaveIcon from "@mui/icons-material/Save";
import { useCallback, useEffect, useState } from "react";
import { api } from "@/lib/api";
import { useMe } from "@/lib/me-store";
import { t } from "@/lib/texts";
import { disambiguateNames } from "@/lib/memberNames";
import { tokens } from "@/lib/tokens";

type Member = {
  memberId: string;
  displayName: string;
  username: string | null;
  virtual: boolean;
  githubUsername: string | null;
  admin: boolean;
  status: string;
  projectIds: string[];
};
type TokenStatus = { configured: boolean; tokenHint: string | null };
type Team = {
  teamId: string;
  name: string;
  members: { memberId: string; displayName: string }[];
};
type Attribute = {
  attributeId: string;
  name: string;
  kind: string;
  leveled: boolean;
  parentId: number | null;
  categoryName: string | null;
};
type BulkCapability = {
  memberId: string;
  attribute: string;
  level: number | null;
};

/** 成员管理页:虚拟成员增删 + 逐成员能力自评 + Team 分组(Q2 dogfood:UI 面向"我管理一群人")。 */
export default function MembersPage() {
  const [members, setMembers] = useState<Member[]>([]);
  // YPJ-599:同名成员加序号区分(显示用;请求/比较仍用 displayName)
  const displayNames = disambiguateNames(members.map((m) => m.displayName));
  const nameOf = (m: Member) =>
    displayNames[members.indexOf(m)] ?? m.displayName;
  // YPJ-312:项目数格 Tooltip 用 projectId → 「name (KEY)」
  const [projects, setProjects] = useState<
    {
      projectId: string;
      key: string;
      name: string;
    }[]
  >([]);
  const [teams, setTeams] = useState<Team[]>([]);
  const [attributes, setAttributes] = useState<Attribute[]>([]);
  const [caps, setCaps] = useState<Map<string, Map<string, number | null>>>(
    new Map(),
  ); // memberId → (attrName → level)
  const [newName, setNewName] = useState("");
  const [acctOpen, setAcctOpen] = useState(false); // YPJ-306:挂载即开、关闭即卸载
  // YPJ-307(spec 0186):治理对话框(同 306 范式:挂载即开、关闭即卸载);行操作菜单已废(YPJ-315/spec 0194 改行内控件)
  const [dlg, setDlg] = useState<{
    kind: "reset" | "status" | "delete";
    m: Member;
  } | null>(null);
  const [teamName, setTeamName] = useState("");
  const [error, setError] = useState("");
  const [pat, setPat] = useState<TokenStatus | null>(null);
  const [patInput, setPatInput] = useState("");
  const [ghUserDraft, setGhUserDraft] = useState<Map<string, string>>(
    new Map(),
  );
  const [levelDraft, setLevelDraft] = useState<Map<string, string>>(new Map()); // "memberId|attr" → 输入中
  // YPJ-305(spec 0184 §2.4):页级守卫按 me.admin(非靠后端 403——GET /api/members 对 editor 是 200)
  const me = useMe();

  const load = useCallback(async () => {
    const [ms, ts, attrs, ps, bulkCaps] = await Promise.all([
      api<Member[]>("/api/members"),
      api<Team[]>("/api/teams"),
      api<Attribute[]>("/api/attributes"),
      api<{ projectId: string; key: string; name: string }[]>("/api/projects"),
      // YPJ-583(spec 0349):能力目录一条批量取回,不再每成员 fan-out(16 人 = 16 条)
      api<BulkCapability[]>("/api/members/capabilities"),
    ]);
    setProjects(ps);
    api<TokenStatus>("/api/workspace/github-token")
      .then(setPat)
      .catch(() => {});
    setMembers(ms);
    setTeams(ts);
    setAttributes(attrs);
    // 逐成员拉能力(虚拟成员页是管理页,数量个位数,可接受)
    const map = new Map<string, Map<string, number | null>>();
    for (const c of bulkCaps) {
      if (!map.has(c.memberId)) map.set(c.memberId, new Map());
      map.get(c.memberId)!.set(c.attribute, c.level);
    }
    setCaps(map);
  }, []);

  useEffect(() => {
    if (!me?.admin) return; // 非 admin 不发任何 admin API
    load().catch((e) => setError(e.message));
  }, [load, me?.admin]);

  async function addMember(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    try {
      await api("/api/members", {
        method: "POST",
        body: JSON.stringify({ displayName: newName.trim() }),
      });
      setNewName("");
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建失败");
    }
  }

  async function deleteMember(m: Member) {
    setError("");
    try {
      await deleteAccount(m);
    } catch (err) {
      setError(err instanceof Error ? err.message : "删除失败");
    }
  }

  // YPJ-307(spec 0186):治理动作——409 守卫原文透传:有框流程抛给对话框(框内红字、框不关),
  // 无框流程(授/收 admin)落页级。重拉目录失败不回滚已成功的写操作,落页级红字。
  const reload = () => load().catch((e) => setError(e.message));
  const openDlg = (kind: "reset" | "status" | "delete", m: Member) => {
    setDlg({ kind, m });
  };
  async function deleteAccount(m: Member) {
    await api(`/api/members/${m.memberId}`, { method: "DELETE" });
    await reload();
  }
  async function resetPassword(m: Member, password: string) {
    await api(`/api/members/${m.memberId}/credentials`, {
      method: "PUT",
      body: JSON.stringify({ password }),
    });
    await reload();
  }
  async function setStatus(m: Member, status: "active" | "disabled") {
    await api(`/api/members/${m.memberId}/status`, {
      method: "PUT",
      body: JSON.stringify({ status }),
    });
    await reload();
  }
  async function toggleAdmin(m: Member) {
    setError("");
    try {
      await api(`/api/members/${m.memberId}/admin`, {
        method: "PUT",
        body: JSON.stringify({ admin: !m.admin }),
      });
      await reload();
    } catch (err) {
      setError(err instanceof Error ? err.message : "操作失败");
    }
  }

  async function toggleCap(
    memberId: string,
    attribute: string,
    current: boolean,
  ) {
    setError("");
    try {
      if (current) {
        await api(
          `/api/members/${memberId}/capabilities/${encodeURIComponent(attribute)}`,
          { method: "DELETE" },
        );
      } else {
        await api(`/api/members/${memberId}/capabilities`, {
          method: "PUT",
          body: JSON.stringify({ attribute, level: null }),
        });
      }
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "保存失败");
    }
  }

  async function saveCapLevel(
    memberId: string,
    attribute: string,
    value: string,
  ) {
    setError("");
    try {
      await api(`/api/members/${memberId}/capabilities`, {
        method: "PUT",
        body: JSON.stringify({
          attribute,
          level: value === "" ? null : Number(value),
        }),
      });
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "保存失败");
    }
  }

  async function createTeam(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    try {
      await api("/api/teams", {
        method: "POST",
        body: JSON.stringify({ name: teamName.trim() }),
      });
      setTeamName("");
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建失败");
    }
  }

  async function deleteTeam(team: Team) {
    setError("");
    try {
      await api(`/api/teams/${team.teamId}`, { method: "DELETE" });
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "操作失败");
    }
  }

  async function teamMemberAction(
    team: Team,
    memberId: string,
    action: "add" | "remove",
  ) {
    setError("");
    try {
      if (action === "add") {
        await api(`/api/teams/${team.teamId}/members`, {
          method: "POST",
          body: JSON.stringify({ memberId }),
        });
      } else {
        await api(`/api/teams/${team.teamId}/members/${memberId}`, {
          method: "DELETE",
        });
      }
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "操作失败");
    }
  }

  // V11-S5:分类 → 叶子属性(保持词表顺序),驱动两行表头
  const categories: [string, Attribute[]][] = [];
  attributes.forEach((a) => {
    const g = a.categoryName ?? "未分类";
    const found = categories.find(([c]) => c === g);
    if (found) found[1].push(a);
    else categories.push([g, [a]]);
  });

  if (me === null)
    return (
      <PageShell>
        <Skeleton variant="rectangular" height={80} />
      </PageShell>
    );
  if (!me.admin) return <Forbidden />;

  return (
    <PageShell>
      {/* YPJ-315(spec 0194):紧凑限宽,靠左不居中(PAT/建号/成员表/分组全在内) */}
      <Box sx={{ maxWidth: 1200 }}>
        <Typography variant="h5" gutterBottom>
          {t.members.title}
        </Typography>
        {error && (
          <Typography color="error" sx={{ mb: 1 }}>
            {error}
          </Typography>
        )}

        {/* GitHub PAT(workspace 级,V6-S4) */}
        <Card variant="outlined" sx={{ mb: 3 }}>
          <CardContent>
            <Typography variant="subtitle2" gutterBottom>
              {t.gh.patTitle}
            </Typography>
            <Typography
              variant="caption"
              color="text.secondary"
              display="block"
              sx={{ mb: 1 }}
            >
              {pat?.configured
                ? t.gh.patConfigured(pat.tokenHint ?? "")
                : t.gh.patHint}
            </Typography>
            <Stack direction="row" spacing={1}>
              <TextField
                size="small"
                placeholder={t.gh.patInput}
                value={patInput}
                onChange={(e) => setPatInput(e.target.value)}
                type="password"
                sx={{ width: 320 }}
              />
              <Button
                variant="contained"
                disabled={!patInput.trim()}
                onClick={async () => {
                  setError("");
                  try {
                    const res = await api<TokenStatus>(
                      "/api/workspace/github-token",
                      {
                        method: "PUT",
                        body: JSON.stringify({ token: patInput.trim() }),
                      },
                    );
                    setPat(res);
                    setPatInput("");
                  } catch (err) {
                    setError(err instanceof Error ? err.message : "保存失败");
                  }
                }}
              >
                {t.gh.patSave}
              </Button>
              {pat?.configured && (
                <Button
                  onClick={async () => {
                    setError("");
                    try {
                      await api("/api/workspace/github-token", {
                        method: "DELETE",
                      });
                      setPat({ configured: false, tokenHint: null });
                    } catch (err) {
                      setError(err instanceof Error ? err.message : "清除失败");
                    }
                  }}
                >
                  {t.attrs.delete}
                </Button>
              )}
            </Stack>
          </CardContent>
        </Card>

        {/* 建虚拟成员 */}
        <Stack
          component="form"
          direction="row"
          spacing={1}
          onSubmit={addMember}
          sx={{ mb: 3 }}
        >
          <TextField
            size="small"
            label={t.members.newName}
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            required
          />
          <Button type="submit" variant="contained">
            {t.members.add}
          </Button>
          {/* YPJ-306(spec 0185):真账号入口,行 24 C8;type=button 不触发上面的虚拟成员表单提交 */}
          <Button
            type="button"
            variant="outlined"
            onClick={() => setAcctOpen(true)}
          >
            {t.members.createAccount}
          </Button>
        </Stack>

        {/* 成员表区(spec 0194):左固定区(成员/admin/状态/项目数/GitHub/动作)+ 能力区独立横向滚动;
            行高固定对齐:body 52、表头 36×2(左区 rowSpan=2 格高 72) */}
        <Stack direction="row" alignItems="flex-start" sx={{ mb: 4 }}>
          <TableContainer
            sx={{
              flexShrink: 0,
              overflow: "hidden",
              border: 1,
              borderRight: 0,
              borderColor: "divider",
              borderRadius: 1,
            }}
          >
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.members.member}
                  </TableCell>
                  {/* YPJ-306(spec 0185)建列;YPJ-315(spec 0194)行内化 */}
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.members.adminCol}
                  </TableCell>
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.members.statusCol}
                  </TableCell>
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.members.projectCol}
                  </TableCell>
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.gh.ghUser}
                  </TableCell>
                  <TableCell
                    rowSpan={2}
                    sx={{ height: 72, verticalAlign: "bottom" }}
                  >
                    {t.members.actionsCol}
                  </TableCell>
                </TableRow>
                {/* 占位行:撑出与能力区两行表头等高的头部,供 rowSpan=2 格跨越 */}
                <TableRow>
                  <TableCell sx={{ height: 36, p: 0, border: 0 }} />
                </TableRow>
              </TableHead>
              <TableBody>
                {members.map((m) => (
                  <TableRow key={m.memberId}>
                    <TableCell sx={{ height: 52 }}>
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <Typography
                          variant="body2"
                          sx={{ whiteSpace: "nowrap" }}
                        >
                          {nameOf(m)}
                        </Typography>
                        <Chip
                          size="small"
                          label={m.virtual ? t.members.virtual : t.members.real}
                          variant="outlined"
                        />
                        {/* YPJ-307:停用候选(C8)——登录账号、启用中、无任何项目 */}
                        {!m.virtual &&
                          m.status === "active" &&
                          m.projectIds.length === 0 && (
                            <Chip
                              size="small"
                              color="warning"
                              variant="outlined"
                              label={t.members.noProjectHint}
                            />
                          )}
                      </Stack>
                    </TableCell>
                    {/* spec 0194:admin 行内 Checkbox(Checkbox=权限授予,与状态 Switch 分型);
                        workspace admin 授/收无停用门禁(与项目角色 316 门不同);自己一行可自收;
                        最后 admin 不可收 409 页级红字;虚拟行无 admin「—」 */}
                    <TableCell sx={{ height: 52 }}>
                      {m.virtual ? (
                        "—"
                      ) : (
                        <Checkbox
                          size="small"
                          checked={m.admin}
                          onChange={() => toggleAdmin(m)}
                          slotProps={{
                            input: {
                              "aria-label": `${t.members.adminCol}:${m.displayName}`,
                            },
                          }}
                          sx={{ p: 0.5 }}
                        />
                      )}
                    </TableCell>
                    {/* spec 0194:状态行内 Switch(双向走既有确认框,停用有踢会话副作用);
                        自己一行 disabled(自伤规则);虚拟行保留被动「启用」chip(D1,不登录无启停语义) */}
                    <TableCell sx={{ height: 52 }}>
                      {m.virtual ? (
                        <Chip
                          size="small"
                          variant="outlined"
                          color={
                            m.status === "disabled" ? "warning" : "default"
                          }
                          label={
                            m.status === "disabled"
                              ? t.members.disabled
                              : t.members.active
                          }
                        />
                      ) : (
                        <Switch
                          size="small"
                          checked={m.status === "active"}
                          disabled={m.memberId === me.memberId}
                          onChange={() => openDlg("status", m)}
                          slotProps={{
                            input: {
                              "aria-label": `${t.members.statusCol}:${m.displayName}`,
                            },
                          }}
                        />
                      )}
                    </TableCell>
                    {/* YPJ-312:整格 hover 列项目名「name (KEY)」;0 项目「(无项目)」;id 查不到退回原文 */}
                    <Tooltip
                      title={
                        m.projectIds.length === 0
                          ? t.members.acctNoProjects
                          : m.projectIds
                              .map((id) => {
                                const p = projects.find(
                                  (x) => x.projectId === id,
                                );
                                return p ? `${p.name} (${p.key})` : id;
                              })
                              .join("\n")
                      }
                      slotProps={{ popper: { sx: { whiteSpace: "pre-line" } } }}
                    >
                      <TableCell
                        align="right"
                        sx={{ cursor: "default", height: 52 }}
                      >
                        <span tabIndex={0}>{m.projectIds.length}</span>
                      </TableCell>
                    </Tooltip>
                    <TableCell sx={{ height: 52 }}>
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <TextField
                          size="small"
                          defaultValue={m.githubUsername ?? ""}
                          onChange={(e) =>
                            setGhUserDraft((prev) =>
                              new Map(prev).set(m.memberId, e.target.value),
                            )
                          }
                          sx={{ width: 150 }}
                        />
                        <IconButton
                          size="small"
                          aria-label={`save-github-${m.displayName}`}
                          onClick={async () => {
                            setError("");
                            try {
                              const value =
                                ghUserDraft.get(m.memberId) ??
                                m.githubUsername ??
                                "";
                              const updated = await api<Member>(
                                `/api/members/${m.memberId}/github-username`,
                                {
                                  method: "PUT",
                                  body: JSON.stringify({
                                    githubUsername: value,
                                  }),
                                },
                              );
                              setMembers((prev) =>
                                prev.map((x) =>
                                  x.memberId === m.memberId
                                    ? {
                                        ...x,
                                        githubUsername: updated.githubUsername,
                                      }
                                    : x,
                                ),
                              );
                              setGhUserDraft((prev) => {
                                const next = new Map(prev);
                                next.delete(m.memberId);
                                return next;
                              });
                            } catch (err) {
                              setError(
                                err instanceof Error ? err.message : "保存失败",
                              );
                            }
                          }}
                        >
                          <SaveIcon fontSize="small" />
                        </IconButton>
                      </Stack>
                    </TableCell>
                    {/* spec 0194:动作列图标化(重置/删除直挂,菜单已废);自己一行空白(自伤规则);
                        虚拟行仅删除、直删无确认框(现行为,图标自名称旁移入) */}
                    <TableCell sx={{ height: 52, whiteSpace: "nowrap" }}>
                      {!m.virtual && m.memberId !== me.memberId && (
                        <Stack
                          direction="row"
                          spacing={0.5}
                          alignItems="center"
                        >
                          <Tooltip title={t.members.resetPassword}>
                            <IconButton
                              size="small"
                              aria-label={`${t.members.resetPassword}:${m.displayName}`}
                              onClick={() => openDlg("reset", m)}
                            >
                              <LockResetIcon fontSize="small" />
                            </IconButton>
                          </Tooltip>
                          <Tooltip title={t.members.deleteAccount}>
                            <IconButton
                              size="small"
                              aria-label={`${t.members.deleteAccount}:${m.displayName}`}
                              onClick={() => openDlg("delete", m)}
                            >
                              <DeleteIcon fontSize="small" />
                            </IconButton>
                          </Tooltip>
                        </Stack>
                      )}
                      {m.virtual && (
                        <Tooltip title={t.members.deleteAccount}>
                          <IconButton
                            size="small"
                            aria-label={`${t.members.deleteAccount}:${m.displayName}`}
                            onClick={() => deleteMember(m)}
                          >
                            <DeleteIcon fontSize="small" />
                          </IconButton>
                        </Tooltip>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
          {/* 能力区:仅本容器横向滚动,滚动条在其区块下方;分类两行表头原样搬入 */}
          <TableContainer
            sx={{
              flex: 1,
              minWidth: 0,
              overflowX: "auto",
              border: 1,
              borderColor: "divider",
              borderRadius: 1,
            }}
          >
            <Table size="small">
              <TableHead>
                <TableRow>
                  {categories.map(([cat, attrs]) => (
                    <TableCell
                      key={cat}
                      colSpan={attrs.length}
                      align="center"
                      sx={{ height: 36, whiteSpace: "nowrap" }}
                    >
                      {cat}
                    </TableCell>
                  ))}
                </TableRow>
                <TableRow>
                  {categories.flatMap(([, attrs]) =>
                    attrs.map((a) => (
                      <TableCell
                        key={a.attributeId}
                        sx={{ height: 36, whiteSpace: "nowrap" }}
                      >
                        {a.name}
                      </TableCell>
                    )),
                  )}
                </TableRow>
              </TableHead>
              <TableBody>
                {members.map((m) => (
                  <TableRow key={m.memberId}>
                    {categories.flatMap(([, attrs]) =>
                      attrs.map((a) => {
                        const has = caps.get(m.memberId)?.has(a.name) ?? false;
                        const level = caps.get(m.memberId)?.get(a.name);
                        const draftKey = `${m.memberId}|${a.name}`;
                        const shown =
                          levelDraft.get(draftKey) ??
                          (level === null || level === undefined
                            ? ""
                            : String(level));
                        return (
                          <TableCell key={a.attributeId} sx={{ height: 52 }}>
                            <Stack
                              direction="row"
                              spacing={0.5}
                              alignItems="center"
                            >
                              <Checkbox
                                size="small"
                                checked={has}
                                onChange={() =>
                                  toggleCap(m.memberId, a.name, has)
                                }
                                sx={{ p: 0.5 }}
                              />
                              {a.leveled && has && (
                                <TextField
                                  type="number"
                                  size="small"
                                  value={shown}
                                  onChange={(e) =>
                                    setLevelDraft((prev) =>
                                      new Map(prev).set(
                                        draftKey,
                                        e.target.value,
                                      ),
                                    )
                                  }
                                  onBlur={() => {
                                    const v = levelDraft.get(draftKey);
                                    if (v !== undefined) {
                                      saveCapLevel(m.memberId, a.name, v);
                                      setLevelDraft((prev) => {
                                        const next = new Map(prev);
                                        next.delete(draftKey);
                                        return next;
                                      });
                                    }
                                  }}
                                  onKeyDown={(e) =>
                                    e.key === "Enter" &&
                                    (e.target as HTMLInputElement).blur()
                                  }
                                  slotProps={{
                                    htmlInput: { min: 1, max: 4 },
                                  }}
                                  sx={{ width: 54 }}
                                />
                              )}
                            </Stack>
                          </TableCell>
                        );
                      }),
                    )}
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </Stack>

        {/* Team 分组 */}
        <Typography variant="h5" gutterBottom>
          {t.members.teams}
        </Typography>
        <Stack
          component="form"
          direction="row"
          spacing={1}
          onSubmit={createTeam}
          sx={{ mb: 2 }}
        >
          <TextField
            size="small"
            label={t.members.teamName}
            value={teamName}
            onChange={(e) => setTeamName(e.target.value)}
            required
          />
          <Button type="submit" variant="outlined">
            {t.members.addTeam}
          </Button>
        </Stack>
        <Stack spacing={1}>
          {teams.map((team) => (
            <Card key={team.teamId} variant="outlined">
              <CardContent sx={{ py: 1.5, "&:last-child": { pb: 1.5 } }}>
                <Stack
                  direction="row"
                  alignItems="center"
                  justifyContent="space-between"
                >
                  <Typography variant="subtitle1">{team.name}</Typography>
                  <Button
                    size="small"
                    color="error"
                    onClick={() => deleteTeam(team)}
                  >
                    {t.members.deleteTeam}
                  </Button>
                </Stack>
                <Stack
                  direction="row"
                  spacing={1}
                  flexWrap="wrap"
                  useFlexGap
                  sx={{ mt: 1 }}
                >
                  {team.members.map((m) => (
                    <Chip
                      key={m.memberId}
                      size="small"
                      label={m.displayName}
                      onDelete={() =>
                        teamMemberAction(team, m.memberId, "remove")
                      }
                    />
                  ))}
                  {team.members.length === 0 && (
                    <Typography variant="caption" color="text.secondary">
                      (空)
                    </Typography>
                  )}
                </Stack>
                <AddTeamMemberSelect
                  team={team}
                  allMembers={members}
                  onAdd={teamMemberAction}
                />
              </CardContent>
            </Card>
          ))}
        </Stack>
        {dlg?.kind === "reset" && (
          <ResetPasswordDialog
            member={dlg.m}
            onClose={() => setDlg(null)}
            onSubmit={(password) => resetPassword(dlg.m, password)}
          />
        )}
        {dlg?.kind === "status" && (
          <ConfirmDialog
            title={`${dlg.m.status === "disabled" ? t.members.enableTitle : t.members.disableTitle}:${dlg.m.displayName}`}
            body={
              dlg.m.status === "disabled"
                ? t.members.enableBody
                : t.members.disableBody
            }
            confirmLabel={
              dlg.m.status === "disabled" ? t.members.enable : t.members.disable
            }
            danger={dlg.m.status === "active"}
            onClose={() => setDlg(null)}
            onSubmit={() =>
              setStatus(
                dlg.m,
                dlg.m.status === "active" ? "disabled" : "active",
              )
            }
          />
        )}
        {dlg?.kind === "delete" && (
          <ConfirmDialog
            title={`${t.members.deleteTitle}:${dlg.m.displayName}`}
            body={t.members.deleteBody}
            confirmLabel={t.members.deleteAccount}
            danger
            onClose={() => setDlg(null)}
            onSubmit={() => deleteAccount(dlg.m)}
          />
        )}
        {acctOpen && (
          <CreateAccountDialog
            onClose={() => setAcctOpen(false)}
            onCreated={async () => {
              await load().catch((e) => setError(e.message));
            }}
          />
        )}
      </Box>
    </PageShell>
  );
}

function AddTeamMemberSelect({
  team,
  allMembers,
  onAdd,
}: {
  team: Team;
  allMembers: Member[];
  onAdd: (team: Team, memberId: string, action: "add" | "remove") => void;
}) {
  const [picked, setPicked] = useState("");
  const inTeam = new Set(team.members.map((m) => m.memberId));
  const candidates = allMembers.filter((m) => !inTeam.has(m.memberId));
  if (candidates.length === 0) return null;
  return (
    <Dropdown
      size="small"
      placeholder="+ 加成员"
      ariaLabel="+ 加成员"
      value={picked}
      onChange={(v) => {
        if (v) {
          onAdd(team, v, "add");
          setPicked("");
        }
      }}
      sx={{ minWidth: 160, fontSize: tokens.font.md, mt: 1 }}
      options={candidates.map((m) => ({
        value: m.memberId,
        label: m.displayName,
      }))}
    />
  );
}
