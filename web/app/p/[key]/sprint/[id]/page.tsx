"use client";

import { Box, Button, Stack, Typography } from "@mui/material";
import { PageShell } from "@/components/PageShell";
import { useParams, useRouter } from "next/navigation";
import { useState } from "react";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import {
  getSprint,
  sprintAction,
  assignSprint,
  createSprint,
  listParentCandidates,
  updateGroupParent,
  rolloverStartBody,
  type CarryOver,
  type RolloverMode,
} from "@/lib/sprints";
import {
  type Candidate,
  type FormerCandidate,
  type Item,
  type Sprint,
  type Status,
  type TypeWorkflow,
  type Disp,
} from "./types";
import { ChartBy } from "./components/ChartBy";
import { useSprintData } from "./hooks/useSprintData";
import { SprintChartSection } from "./components/SprintChartSection";
import { AddMembersDialog } from "./components/AddMembersDialog";
import { ConfirmFlowDialog } from "./components/ConfirmFlowDialog";
import { DispositionDialog } from "./components/DispositionDialog";
import { RolloverDialog, type RolloverInfo } from "./components/RolloverDialog";
import {
  StartSprintDialog,
  type LaunchFields,
} from "./components/StartSprintDialog";
import { SprintHeader } from "./components/SprintHeader";
import { SprintItemsTable } from "./components/SprintItemsTable";
import { GroupSidebar } from "./components/GroupSidebar";
import { GroupHistoryLog } from "./components/GroupHistoryLog";

/**
 * V12-S3 Sprint 落地页(spec 0010,grill 裁决 1/2):
 * 头部 = 名称/日期/状态切换(planned→active→completed)/ 表格(V19 YPJ-41 移除看板视图,看板语义归项目级看板,spec 0023/0034);
 * 空 sprint 给出指派路径提示;未知 sprint id → 页内错误态 + 返回上一页(用户反馈 2026-09-29)。
 * 完成的 sprint 即历史回看:items 为完成时仍在其列的成员关系。
 */
export default function SprintPage() {
  const { key, id } = useParams<{ key: string; id: string }>();
  const router = useRouter();
  const {
    sprint,
    setSprint,
    sprintVer,
    items,
    setItems,
    statuses,
    groups,
    l1Key,
    typeName,
    wf,
    parentSel,
    error,
    setError,
    gone,
  } = useSprintData(key, id);
  const [addOpen, setAddOpen] = useState(false);
  const [candidates, setCandidates] = useState<Candidate[]>([]);
  // spec 0203:曾属本组段(重开组散落成员);与 candidates 共用 selected/勾选与拉回路径
  const [former, setFormer] = useState<FormerCandidate[]>([]);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [confirmFlow, setConfirmFlow] = useState<
    null | "start" | "complete" | "reopen" | "backward" | "generic"
  >(null);
  // spec 0200:未知 fn(cancel/forward/switch…)路由到既有开始/完成流时,按边自身 fn 发动作;
  // 每次 actionClick 入口重置,无残留风险
  const [pendingFn, setPendingFn] = useState<string | null>(null);
  const [genericFlow, setGenericFlow] = useState<{
    fn: string;
    targetName: string;
  } | null>(null);
  // 0106:组完成后的非终态成员处置(rows 默认全转入目标组,逐行可覆写回 Backlog;D2/D3)
  const [disp, setDisp] = useState<Disp | null>(null);
  // spec 0315(YPJ-464):开跑前录入主题/容量
  const [launchFields, setLaunchFields] = useState<LaunchFields | null>(null);
  const [launchOpen, setLaunchOpen] = useState(false);
  // 0237(YPJ-116):开始时存在进行中同型组 → rollover 预览(旧组名 + 未完成数 + 去向 radio)
  const [rollover, setRollover] = useState<
    (RolloverInfo & { oldIds: string[] }) | null
  >(null);

  async function changeStatus(status: string, fnOverride?: string) {
    if (!sprint) return;
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      // spec 0097 S2/YPJ-120:状态变更按当前状态到目标态的出边 function 名走
      // (builtin 工作流=start/complete;自定义默认三态循环=switch,spec 0114 T163B)
      // spec 0200:未知 fn 到已知目标态时按边自身 fn 直发(fnOverride),不走按名解析
      const fn = fnOverride ?? edgeFn(status);
      if (!fn) throw new Error(`当前状态无到 ${status} 的出边`);
      await sprintAction(key, id, fn, launchBody());
      sprintVer.current += 1;
      // YPJ-269:动作响应不派生生命周期值(零物化,仅详情端点算),重拉拿 started/completed
      setSprint(await getSprint(key, id));
      // YPJ-74:sidebar 重拉由 sprintAction 内部广播(0105 收口)
    } catch (e) {
      setError(e instanceof Error ? e.message : "更新失败");
    }
  }

  /** spec 0113:改挂父 epic;成功后广播侧栏重拉 + 刷新本页。置空不存在(选择器无空选项,后端兜底 400)。 */
  async function reparent(target: string) {
    if (!sprint || !target) return;
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      await updateGroupParent(key, id, target);
      window.dispatchEvent(new Event("sprints-changed"));
      setSprint(await getSprint(key, id));
    } catch (e) {
      setError(e instanceof Error ? e.message : t.sprintPage.reparentFailed);
    }
  }

  // V13-S4:状态单向——开始/完成各一步;开始时若已有进行中 sprint → rollover 预览确认(0237:确认制+收尾迁移,不再是仅提示并存)
  /** spec 0315(YPJ-464):开跑录入值 → 动作 body(未填不传,后端 null=不动)。 */
  function launchBody() {
    if (!launchFields) return {};
    return {
      ...(launchFields.theme !== undefined
        ? { theme: launchFields.theme }
        : {}),
      ...(launchFields.capacityValue !== undefined
        ? {
            capacityValue: launchFields.capacityValue,
            capacityUnit: launchFields.capacityUnit,
          }
        : {}),
    };
  }
  function startSprint() {
    // spec 0315(YPJ-464):先录主题/容量(可留空),确认后再走冲突判断
    setLaunchOpen(true);
    return;
  }
  function launchAfterFields(fields: LaunchFields) {
    setLaunchFields(fields);
    setLaunchOpen(false);
    const others = groups.filter(
      (s) =>
        s.typeKey === sprint?.typeKey &&
        s.status === "active" &&
        s.sprintId !== id,
    );
    if (others.length === 0) {
      void doStart();
      return;
    }
    const oldIds = others.map((s) => s.sprintId);
    setRollover({
      names: others.map((s) => s.name),
      oldIds,
      unfinished: null,
      finished: null,
    });
    // 旧组未完成计数(状态终态性按项目 item workflow 判定);失败关弹窗走报错条
    void Promise.all(
      oldIds.map((oid) =>
        api<Item[]>(`/api/projects/${key}/groups/${oid}/items`),
      ),
    )
      .then((lists) => {
        const all = lists.flat();
        const unfin = all.filter(
          (it) =>
            statuses.find((st) => st.name === it.status)?.statusType !==
            "FINAL",
        ).length;
        setRollover((cur) =>
          cur
            ? { ...cur, unfinished: unfin, finished: all.length - unfin }
            : cur,
        );
      })
      .catch(() => {
        setRollover(null);
        setError(t.board.startFailed);
      });
  }
  /** 0237(YPJ-116)+0264(YPJ-397):确认开始——收尾并迁移旧组,或并行开启(旧组不动)。失败保留弹窗可重试。 */
  async function confirmRollover(mode: RolloverMode, carryOver: CarryOver) {
    if (!rollover || busy || !sprint) return;
    setBusy(true);
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      const fn = pendingFn ?? edgeFn("active");
      if (!fn) throw new Error("当前状态无开始出边");
      const s = await sprintAction(key, id, fn, {
        ...rolloverStartBody(mode, carryOver),
        ...launchBody(),
      });
      sprintVer.current += 1;
      setSprint(s);
      setItems(await api<Item[]>(`/api/projects/${key}/groups/${id}/items`));
      setRollover(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : t.board.startFailed);
    }
    setPendingFn(null);
    setBusy(false);
  }
  async function doStart() {
    await changeStatus("active", pendingFn ?? undefined);
    setPendingFn(null);
    setConfirmFlow(null);
  }
  /** 0110:全 Done 完成路径(确认弹窗「确认完成」)——无处置,直迁状态。 */
  async function completeEmpty() {
    await changeStatus("completed", pendingFn ?? undefined);
    setPendingFn(null);
    setConfirmFlow(null);
  }
  async function completeSprint() {
    // 0110:有非终态成员直接弹处置(取消|进 Backlog|进「组名」);全 Done 走确认弹窗
    // spec 0261(YPJ-403):处置行必须覆盖全部非终态成员,门禁 409——入口先重拉成员,防开页后新挂入的成员漏进计划(实测 DEMO1107 复现)
    let current = items ?? [];
    try {
      current = await api<Item[]>(`/api/projects/${key}/groups/${id}/items`);
      setItems(current);
    } catch {
      // 重拉失败沿用已加载列表;门禁兜底显错
    }
    const nonFinal = current.some(
      (it) =>
        statuses.find((st) => st.name === it.status)?.statusType !== "FINAL",
    );
    if (nonFinal) void doComplete(current);
    else setConfirmFlow("complete");
  }
  async function doComplete(freshItems?: Item[]) {
    // 0110:完成+处置同一事务,状态迁移随处置一次性提交
    const nonFinal = (freshItems ?? items ?? []).filter(
      (it) =>
        statuses.find((st) => st.name === it.status)?.statusType !== "FINAL",
    );
    setConfirmFlow(null); // 开处置前关确认弹窗,避免双 dialog 叠置
    // spec 0114:候选=同类型组;计划中再限同父(同季)。L1 无父(null==null)退化为全类型,平面行为不变
    const others = groups.filter(
      (g) => g.typeKey === sprint?.typeKey && g.sprintId !== id,
    );
    const actives = others.filter((s) => s.status === "active");
    const planned = others.filter(
      (s) =>
        s.status === "planned" &&
        (s.parentGroupId ?? null) === (sprint?.parentGroupId ?? null),
    );
    const tn = typeName ?? sprint?.typeKey ?? "";
    let n = others.length + 2; // 含本组(others 不含自身):新建的是「下一号」
    while (others.some((s) => s.name === `${tn} ${n}`)) n += 1;
    setDisp({
      rows: nonFinal.map((it) => ({
        itemId: it.itemId,
        number: it.number,
        title: it.title,
        toBacklog: false,
      })),
      actives,
      planned,
      typeName: tn,
      pick: (actives[0] ?? planned[0])?.sprintId ?? "",
      newName: `${tn} ${n}`,
      // spec 0200:未知 fn(如 cancel)到 FINAL 的处置按边自身 fn 发动作
      fn: pendingFn ?? undefined,
    });
    setPendingFn(null);
  }

  /** 0110:处置计划随完成单次提交——状态迁移+处置同一后端事务;失败整体回滚,弹窗保留可改计划重试。 */
  async function confirmDisposition() {
    if (!disp || busy) return;
    const { actives, planned, pick } = disp;
    setBusy(true);
    let target: string | null = null;
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      if (actives.length > 0) {
        target = pick || actives[0].sprintId;
      } else if (planned.length === 1) {
        // 0237:中间启动发生在被完成组仍 active 时 → 显式并行(closeActive=false);随后 complete 同事务收尾
        await sprintAction(key, planned[0].sprintId, startFnOf(), {
          closeActive: false,
        });
        target = planned[0].sprintId;
      } else if (planned.length > 1) {
        await sprintAction(key, pick, startFnOf(), { closeActive: false });
        target = pick;
      } else {
        const name = disp.newName.trim() || `${disp.typeName} 1`;
        const existing = groups.find(
          (s) => s.typeKey === sprint?.typeKey && s.name === name,
        );
        target = (
          existing ??
          (await createSprint(key, {
            name,
            startDate: null,
            endDate: null,
            // spec 0112:处置新建组继承被完成 sprint 的父 epic(否则悬空)
            parentGroupId: sprint?.parentGroupId ?? null,
          }))
        ).sprintId;
        // 0237:新建接盘组同上,被完成组此刻仍 active → 显式并行
        await sprintAction(key, target, startFnOf(), { closeActive: false });
      }
    } catch (err) {
      // 目标组未就绪 → 事务未发生,组未完成;改计划重试
      setError(err instanceof Error ? err.message : t.board.startFailed);
      setBusy(false);
      return;
    }
    try {
      // spec 0200:fn 取边自身(cancel 等自定义终态出边),缺省回退 finalFnOf()
      const s = await sprintAction(key, id, disp.fn ?? finalFnOf(), {
        dispositions: disp.rows.map((r) => ({
          itemId: r.itemId,
          targetGroupId: r.toBacklog ? null : target,
        })),
      });
      sprintVer.current += 1;
      setSprint(s);
    } catch (err) {
      setError(err instanceof Error ? err.message : t.board.startFailed);
      setBusy(false);
      return;
    }
    setItems(await api<Item[]>(`/api/projects/${key}/groups/${id}/items`));
    setDisp(null);
    setConfirmFlow(null);
    setBusy(false);
  }

  /** 0110:「进 Backlog」——全部非终态成员显式回池,随完成同事务落库(旧行清理由 replaceMembership 承担)。 */
  async function doBacklogAll() {
    if (!disp || busy) return;
    setBusy(true);
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      const s = await sprintAction(key, id, disp.fn ?? finalFnOf(), {
        dispositions: disp.rows.map((r) => ({
          itemId: r.itemId,
          targetGroupId: null,
        })),
      });
      sprintVer.current += 1;
      setSprint(s);
    } catch (err) {
      setError(err instanceof Error ? err.message : t.board.startFailed);
      setBusy(false);
      return;
    }
    setItems(await api<Item[]>(`/api/projects/${key}/groups/${id}/items`));
    setDisp(null);
    setConfirmFlow(null);
    setBusy(false);
  }

  function edgeFn(target: string): string | undefined {
    return wf
      .find((st) => st.name === sprint?.status)
      ?.transitions.find((tr) => tr.target === target)?.function;
  }
  // spec 0114:激活/完成的出边按「目标态 statusType」解析——自定义工作流 fn=switch,不写 start/complete 字面量
  function startFnOf(): string {
    const start = wf.find((s) => s.statusType === "START");
    const activeName = wf.find((s) => s.statusType === "ACTIVE")?.name;
    return (
      start?.transitions.find((tr) => tr.target === activeName)?.function ??
      "start"
    );
  }
  function finalFnOf(): string {
    const finalName = wf.find((s) => s.statusType === "FINAL")?.name;
    return (finalName ? edgeFn(finalName) : undefined) ?? "complete";
  }
  // spec 0097 S3/YPJ-120:按钮 = 当前状态出边(0200 起 backward 不再排除,全出边可及);
  // 已知 fn 走既有语义流;未知 fn(cancel/forward/switch…)按目标态 statusType 路由,
  // 动作一律按边自身 fn 发(0200;不再靠 target 名/finalFnOf 解析,多终态自定义工作流不选错边)
  function actionClick(fn: string, target?: string) {
    setPendingFn(null);
    setGenericFlow(null);
    if (fn === "start") return startSprint();
    if (fn === "complete") return completeSprint();
    // 0108:重开低显著(outlined 由确认弹窗双闸防误触)+确认制
    if (fn === "reopen") return setConfirmFlow("reopen");
    // 0200:退回同型确认制(active→planned 撤销进行中)
    if (fn === "backward") return setConfirmFlow("backward");
    const st = wf.find((w) => w.name === target)?.statusType;
    if (st === "ACTIVE") {
      setPendingFn(fn);
      return startSprint();
    }
    if (st === "FINAL") {
      setPendingFn(fn);
      return completeSprint();
    }
    // 其余目标态(planned/cancelled 等):通用确认,目标态名随弹窗展示
    setPendingFn(fn);
    setGenericFlow({ fn, targetName: target ?? "" });
    return setConfirmFlow("generic");
  }
  async function doReopen() {
    // 0108:重开出边按实际 function(reopen / 自定义工作流的 switch);目标态 ACTIVE → 0237 确认制下显式并行(closeActive=false,成员不动)
    const fn = edgeFn("planned") ?? "reopen";
    const s = await sprintAction(key, id, fn, { closeActive: false });
    sprintVer.current += 1;
    setSprint(s);
    setConfirmFlow(null);
  }

  // spec 0200:退回(backward 出边,active→planned)——纯状态迁移,成员与历史不变
  async function doBackward() {
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      const s = await sprintAction(key, id, "backward");
      sprintVer.current += 1;
      setSprint(s);
    } catch (e) {
      setError(e instanceof Error ? e.message : "退回失败");
    } finally {
      setConfirmFlow(null);
    }
  }
  // spec 0200:未知 fn 的非开始/终态出边——通用确认后按边自身 fn 直发
  async function doGeneric() {
    const fn = genericFlow?.fn;
    setGenericFlow(null);
    setConfirmFlow(null);
    if (!fn) return;
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      const s = await sprintAction(key, id, fn);
      sprintVer.current += 1;
      setSprint(s);
    } catch (e) {
      setError(e instanceof Error ? e.message : "动作失败");
    }
  }

  // V13-S3:拉入/移出同一对话框——列出非终态 item 多选,确认后逐条走既有 PUT /items/{id}/sprint
  async function openAdd() {
    try {
      // V13-S4:范围 = Backlog + 本 sprint 成员(其它 sprint 的 item 不列,挪动走详情下拉);
      // YPJ-216:候选带预估快照(已有预估的票不重录,重录会触发互算改 due)
      // spec 0203:并行取「曾属本组」段(重开组散落票);段优先去重——散落票从 backlog 列表剔除,只在段内带标注
      const [backlogItems, formerItems] = await Promise.all([
        api<Candidate[]>(`/api/projects/${key}/backlog`),
        api<FormerCandidate[]>(
          `/api/projects/${key}/groups/${id}/former-members`,
        ),
      ]);
      const formerIds = new Set(formerItems.map((f) => f.itemId));
      const members = (items ?? []).map((i) => ({
        itemId: i.itemId,
        number: i.number,
        title: i.title,
        status: i.status,
        assignee: i.assignee,
        estimateValue: i.estimateValue,
        estimateUnit: i.estimateUnit,
      }));
      const memberIds = new Set(members.map((m) => m.itemId));
      setCandidates([
        ...members,
        ...backlogItems.filter(
          (b) => !memberIds.has(b.itemId) && !formerIds.has(b.itemId),
        ),
      ]);
      setFormer(formerItems);
      setSelected(new Set(members.map((m) => m.itemId)));
      setAddOpen(true);
    } catch (e) {
      setError(e instanceof Error ? e.message : "加载失败");
    }
  }

  // YPJ-216(spec 0164 途径④):对话框行内补录的预估先落票(已有预估的票跳过,避免互算改 due),再逐条入组
  async function applyMembership(
    estimates: Record<string, { v: string; u: string }> = {},
  ) {
    setBusy(true);
    // spec 0319(YPJ-551):入口清上一次报错,失败由 catch 覆写
    setError("");
    try {
      for (const [itemId, e] of Object.entries(estimates)) {
        const already =
          candidates.find((c) => c.itemId === itemId)?.estimateValue != null;
        if (already) continue; // 已有预估的票不重录(重录触发互算改 due)
        await api(`/api/items/${itemId}`, {
          method: "PATCH",
          body: JSON.stringify({ estimateValue: e.v, estimateUnit: e.u }),
        });
      }
      const prev = new Set((items ?? []).map((i) => i.itemId));
      // spec 0203:曾属本组段与主列表同一拉回路径(PUT group-membership)
      for (const c of [...candidates, ...former]) {
        const now = selected.has(c.itemId);
        if (prev.has(c.itemId) === now) continue;
        await assignSprint(key, c.itemId, now ? id : null);
      }
      setAddOpen(false);
      setItems(await api<Item[]>(`/api/projects/${key}/groups/${id}/items`));
      sprintVer.current += 1; // YPJ-284:成员进出影响时间线,信号重拉
    } catch (e) {
      setError(e instanceof Error ? e.message : "更新失败");
    } finally {
      setBusy(false);
    }
  }

  const toggleCandidate = (itemId: string) =>
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(itemId)) next.delete(itemId);
      else next.add(itemId);
      return next;
    });
  // spec 0203 验收轮追加:曾属本组段全选/取消全选
  const toggleAllFormer = (checked: boolean) =>
    setSelected((prev) => {
      const next = new Set(prev);
      former.forEach((f) =>
        checked ? next.add(f.itemId) : next.delete(f.itemId),
      );
      return next;
    });
  const pickDisp = (sprintId: string) => {
    if (disp) setDisp({ ...disp, pick: sprintId });
  };
  const renameDisp = (newName: string) => {
    if (disp) setDisp({ ...disp, newName });
  };
  const toggleRowDisp = (idx: number) => {
    if (!disp) return;
    const r = disp.rows[idx];
    setDisp({
      ...disp,
      rows: disp.rows.toSpliced(idx, 1, { ...r, toBacklog: !r.toBacklog }),
    });
  };
  const closeDisp = () => setDisp(null);
  const confirmFlowConfirm = () => {
    if (confirmFlow === "start") void doStart();
    else if (confirmFlow === "reopen") void doReopen();
    else if (confirmFlow === "backward") void doBackward();
    else if (confirmFlow === "generic") void doGeneric();
    else void completeEmpty();
  };

  // 页内错误态:未知 sprint id 等;给返回按钮,不依赖浏览器后退(用户反馈)
  if (gone) {
    return (
      <PageShell>
        <Stack spacing={2} alignItems="center">
          <Typography variant="h5">Sprint 不存在或已被删除</Typography>
          <Button variant="contained" onClick={() => router.back()}>
            ← 返回上一页
          </Button>
        </Stack>
      </PageShell>
    );
  }

  return (
    <PageShell>
      <Button size="small" onClick={() => router.back()} sx={{ mb: 1 }}>
        ← 返回
      </Button>
      {error && (
        <Typography color="error" sx={{ mb: 1 }}>
          {error}
        </Typography>
      )}
      {!sprint && !gone && (
        <Typography color="text.secondary">加载中…</Typography>
      )}
      {sprint && (
        <>
          <Box sx={{ display: "flex", gap: 4, alignItems: "flex-start" }}>
            <Box sx={{ flex: 1, minWidth: 0 }}>
              <SprintHeader
                sprint={sprint}
                items={items}
                wf={wf}
                l1Key={l1Key}
                parentSel={parentSel}
                typeName={typeName}
                onReparent={(target) => void reparent(target)}
                onAction={actionClick}
                onOpenAdd={openAdd}
              />

              <SprintChartSection
                projectKey={key}
                groupId={id}
                items={items}
                statusOrder={statuses.map((s) => s.name)}
              />

              {items !== null && items.length > 0 && (
                <SprintItemsTable
                  projectKey={key}
                  groupId={id}
                  items={items}
                  onAssigneeChanged={() =>
                    api<Item[]>(`/api/projects/${key}/sprints/${id}/items`)
                      .then(setItems)
                      .catch(() => {})
                  }
                />
              )}
              <AddMembersDialog
                open={addOpen}
                projectKey={key}
                candidates={candidates}
                former={former}
                selected={selected}
                busy={busy}
                onToggle={toggleCandidate}
                onToggleAllFormer={toggleAllFormer}
                onClose={() => setAddOpen(false)}
                onApply={applyMembership}
              />
              <ConfirmFlowDialog
                confirmFlow={confirmFlow}
                genericFlow={genericFlow}
                groupId={id}
                typeName={typeName}
                sprint={sprint}
                groups={groups}
                items={items}
                statuses={statuses}
                onClose={() => setConfirmFlow(null)}
                onConfirm={confirmFlowConfirm}
              />
              {/* 0106:非终态成员处置——目标组决策树 + 逐行覆写回 Backlog(D2/D3);0107 行内显式按钮 + 提交前摘要(方案A,消除 checkbox 误勾事故) */}
              <DispositionDialog
                disp={disp}
                sprintName={sprint?.name ?? ""}
                busy={busy}
                onClose={closeDisp}
                onPick={pickDisp}
                onNewName={renameDisp}
                onToggleRow={toggleRowDisp}
                onBacklogAll={doBacklogAll}
                onConfirm={confirmDisposition}
              />
              {/* 0237(YPJ-116):开始时存在进行中同型组 → rollover 预览确认(收尾+迁移单事务) */}
              {/* spec 0315(YPJ-464):开跑录入主题/容量 */}
              <StartSprintDialog
                open={launchOpen}
                sprint={sprint}
                busy={busy}
                onClose={() => setLaunchOpen(false)}
                onConfirm={launchAfterFields}
              />
              <RolloverDialog
                info={rollover}
                typeName={typeName}
                newSprintName={sprint?.name ?? ""}
                busy={busy}
                onClose={() => setRollover(null)}
                onConfirm={confirmRollover}
              />
            </Box>
            {/* YPJ-269(spec 0174):右栏只读生命周期仪表;final=组状态是否 FINAL(回落与进行中时长判定) */}
            <GroupSidebar
              sprint={sprint}
              final={
                (wf.find((s) => s.statusType === "FINAL")?.name ?? "") ===
                sprint.status
              }
            />
          </Box>
          {/* YPJ-284(spec 0175):详情页下方时间线(组迁移+成员进出);ver bump 重拉,存量组经成员史即有数据 */}
          <GroupHistoryLog
            projectKey={key}
            groupId={id}
            ver={sprintVer.current}
          />
        </>
      )}
    </PageShell>
  );
}
