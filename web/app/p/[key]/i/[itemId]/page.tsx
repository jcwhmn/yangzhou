"use client";

import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
  Skeleton,
  Snackbar,
  Stack,
  Tab,
  Tabs,
  TextField,
  Tooltip,
  Typography,
} from "@mui/material";
import dynamic from "next/dynamic";
import { PageShell } from "@/components/PageShell";
import { useParams, useRouter } from "next/navigation";
import {
  Component,
  useCallback,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { api, ApiError } from "@/lib/api";
import { resolveBack } from "@/lib/back";
import { numberPrefix } from "@/lib/subitemNumber";
import { useConnection } from "@/lib/connection-store";
import { clearDraft, readDraft, throttledDraftWriter } from "@/lib/draftStore";
import { useMe } from "@/lib/me-store";
import { t } from "@/lib/texts";
import { sprintAction, assignSprint } from "@/lib/sprints";
import { getProjectMeta, type ProjectMeta } from "@/lib/projectMeta";
import { ItemSidebar } from "./components/ItemSidebar";
import type { NominationRow } from "./components/NominationSection";

/** YPJ-615(spec 0385):编辑器动态导入——Tiptap 包(§2.4)不进详情页首屏 */
const DescriptionEditor = dynamic(
  () => import("./components/description/DescriptionEditor"),
  { ssr: false, loading: () => <Skeleton variant="rounded" height={240} /> },
);

/** chunk 加载失败/渲染崩溃 → 父组件切 TextField 回退(SRS §6.8/§6.9;T9) */
class DescEditorBoundary extends Component<
  { onError: () => void; children: ReactNode },
  { err: boolean }
> {
  state = { err: false };
  static getDerivedStateFromError() {
    return { err: true };
  }
  componentDidCatch() {
    this.props.onError();
  }
  render() {
    return this.state.err ? null : this.props.children;
  }
}
import { sortVocabByUsage } from "./components/LabelsSection"; // YPJ-322(spec 0269 b)
import CloseReasonDialog from "@/components/CloseReasonDialog";
import ParentDispositionDialog from "@/components/ParentDispositionDialog";
import AssignBeforeMoveDialog from "@/components/AssignBeforeMoveDialog";
import type { AssignCandidate } from "@/components/AssignPopover";
import { shouldAsk, type CloseReason } from "@/lib/closeReason";
import { blockingChildren } from "@/lib/childDisposition";
import {
  resolveDefaultEstimate,
  estimateText,
  type EstimateScale,
} from "@/lib/estimate";
import type { Filter } from "../../types";
import {
  type Status,
  type ItemTypeLite,
  type Item,
  type SprintLite,
  type MilestoneLite,
  type Attribute,
  type Feasibility,
  type Activity,
  type ReqRow,
  type AttrRow,
  type SearchHit,
  type ItemDetail,
  type Participant,
  type NomineeRow,
  type RoleLite,
  UUID_RE,
} from "./types";
import { RequirementsDialog } from "./components/RequirementsDialog";
import { AttachmentsTab } from "./components/AttachmentsTab";
import { MarkdownBody } from "@/components/MarkdownBody";
import { scrollToHash } from "./hooks/hashScroll";
import { CommentsTab } from "./components/CommentsTab";
import { ActivityTab } from "./components/ActivityTab";
import { FeasibilityTab } from "./components/FeasibilityTab";
import { RequirementsTab } from "./components/RequirementsTab";
import { DependenciesTab } from "./components/DependenciesTab";
import { TimeLogTab } from "./components/TimeLogTab";
import { AttributesTab } from "./components/AttributesTab";
import { GithubTab } from "./components/GithubTab";
import { SubitemsBlock } from "./components/SubitemsBlock";
import { ItemHeader } from "./components/ItemHeader";

import { useItemNav } from "./hooks/useItemNav";
import { useItemComments } from "./hooks/useItemComments";
import { useItemAttachments } from "./hooks/useItemAttachments";
import { useItemTime } from "./hooks/useItemTime";
import { useItemDependencies } from "./hooks/useItemDependencies";
import { useItemChecklist } from "./hooks/useItemChecklist";
import { useSubitems } from "./hooks/useSubitems";
import { PREFETCH_WAIT } from "./hooks/prefetch";
import { useDebouncedAutoSave } from "./hooks/useDebouncedAutoSave";
import { useItemRelease } from "./hooks/useItemRelease";

/** YPJ-264(spec 0198):偏移分钟转人读(60→1h、90→1.5h、45→45min) */
function fmtOffsetMin(m: number): string {
  if (m < 60) return `${m}min`;
  const h = m / 60;
  return `${Number.isInteger(h) ? h : h.toFixed(1)}h`;
}

/** YPJ-580 S3(spec 0344):首屏一次带回的段——~item 本体 + 8 段,页面自己的 4 条请求里的第一条 */
const DETAIL_INCLUDE =
  "comments,attachments,checklist,dependencies,time,release,subitems,nav,participants";

export default function ItemDetailPage() {
  const { key, itemId: paramId } = useParams<{ key: string; itemId: string }>();

  const router = useRouter();

  const [resolvedId, setResolvedId] = useState<string | null>(() =>
    UUID_RE.test(paramId) ? paramId : null,
  );

  const [numNotFound, setNumNotFound] = useState(false);

  const itemId = resolvedId ?? "";

  useEffect(() => {
    if (resolvedId) return;

    let dead = false;

    api<SearchHit[]>(`/api/search?q=${encodeURIComponent(paramId)}`)
      .then((hits) => {
        if (dead) return;

        const hit = hits.find(
          (h) => h.number.toUpperCase() === paramId.toUpperCase(),
        );

        if (!hit) {
          setNumNotFound(true);

          return;
        }

        if (hit.projectKey !== key) {
          router.replace(`/p/${hit.projectKey}/i/${hit.number}`); // key 段与编号不符,纠正 URL

          return;
        }

        setResolvedId(hit.itemId);
      })

      .catch(() => {
        if (!dead) setNumNotFound(true);
      });

    return () => {
      dead = true;
    };
  }, [paramId, key, resolvedId, router]);

  const [item, setItem] = useState<Item | null>(null);

  // YPJ-580 S3(spec 0344):聚合首屏;带 forItem 防止切票时把上一张票的载荷喂给新票的 hook
  const [detail, setDetail] = useState<{
    forItem: string;
    data: ItemDetail;
  } | null>(null);

  const [statuses, setStatuses] = useState<Status[]>([]);

  const [attributes, setAttributes] = useState<Attribute[]>([]);

  const [roles, setRoles] = useState<RoleLite[]>([]);

  // YPJ-322(spec 0269 b):项目级在用标签计数，下拉在用优先排序
  const [labelUsage, setLabelUsage] = useState<Record<string, number>>({});

  const [feasibility, setFeasibility] = useState<Feasibility | null>(null);

  const [activity, setActivity] = useState<Activity[]>([]);

  const [title, setTitle] = useState("");

  const [description, setDescription] = useState("");

  // YPJ-615(spec 0385):描述编辑/预览分离;descBroken = 编辑器加载失败或崩溃 → 回退 TextField(T9)
  const [editingDesc, setEditingDesc] = useState(false);

  const [descBroken, setDescBroken] = useState(false);

  // spec 0386(YPJ-633 S3):离线(后端不可达)禁保存,恢复后自动可用
  const offline = useConnection();

  // spec 0386(YPJ-633 S2):描述草稿(item+user),编辑中节流落盘,保存成功/取消即清
  const me = useMe();

  const draftUser = me?.memberId ?? "";

  const [pendingDescDraft, setPendingDescDraft] = useState<string | null>(null);

  const descDraftWriter = useRef<ReturnType<
    typeof throttledDraftWriter
  > | null>(null);

  const [startDate, setStartDate] = useState("");

  const [startTime, setStartTime] = useState(""); // YPJ-208 切片 c:HH:mm,与 startDate 拼 T

  const [dueDate, setDueDate] = useState("");

  const [dueTime, setDueTime] = useState(""); // YPJ-208 切片 c

  const [priority, setPriority] = useState("");

  const [estValue, setEstValue] = useState(""); // YPJ-186 预估表单态(成对空串=未填)

  const [estUnit, setEstUnit] = useState("");

  const [estScales, setEstScales] = useState<EstimateScale[]>([]);

  const [estRequired, setEstRequired] = useState(false);

  // YPJ-264(spec 0198):占位提示输入——缺省预估链值 + 缺省开始偏移(展示用,不写值)
  const [estDefault, setEstDefault] = useState<{ value: number; unit: string }>(
    {
      value: 5,
      unit: "day",
    },
  );
  const [startOffsetMin, setStartOffsetMin] = useState(0);

  // 自定义值非法(单位有值但数值空/≤0)→ 禁保存(后端成对校验兕底)
  const estInvalid =
    estUnit !== "" && (estValue === "" || Number(estValue) <= 0);

  const [type, setType] = useState("task");

  const [typeOptions, setTypeOptions] = useState<ItemTypeLite[]>([]);

  const [sprints, setSprints] = useState<SprintLite[]>([]);

  const [milestones, setMilestones] = useState<MilestoneLite[]>([]);

  const [saved, setSaved] = useState(false);
  // YPJ-514(spec 0322):description 旁点选直传 item 级附件
  const descPickInput = useRef<HTMLInputElement>(null);
  const [uploadingDesc, setUploadingDesc] = useState(false);
  async function handleDescFiles(files: FileList | null) {
    if (!files || files.length === 0) return;
    setUploadingDesc(true);
    try {
      for (const file of Array.from(files)) {
        await uploadAttachment(file);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "上传失败");
    } finally {
      setUploadingDesc(false);
    }
  }
  const [saving, setSaving] = useState(false); // YPJ-310(A53):保存→load() 回填期间锁基础字段,窗口内键入不再被覆盖

  // YPJ-275:关闭理由弹窗——mode move=转终态(带目标状态) / edit=终态票改理由
  const [closeAsk, setCloseAsk] = useState<{
    mode: "move" | "edit";
    target?: Status;
    promote?: boolean; // spec 0247:已确认升顶层
  } | null>(null);
  const [closeError, setCloseError] = useState("");

  // spec 0247(YPJ-161):完成父 item 前,先确认未完成子条目树升为顶层
  const [disposeAsk, setDisposeAsk] = useState<{ target: Status } | null>(null);

  // YPJ-280:开工须有主 409 → 弹窗补指派,选人后同目标状态迁移
  const [moveAssign, setMoveAssign] = useState<Status | null>(null);
  const [moveAssignCands, setMoveAssignCands] = useState<
    AssignCandidate[] | null
  >(null);

  const isAssignConflict = (err: unknown) =>
    err instanceof ApiError &&
    err.status === 409 &&
    err.message.includes("指派");

  function askMoveAssign(target: Status) {
    setMoveAssignCands(null);
    setMoveAssign(target);
    api<AssignCandidate[]>(`/api/items/${itemId}/candidates`)
      .then(setMoveAssignCands)
      .catch(() => setMoveAssignCands([]));
  }

  async function confirmMoveAssign(memberId: string) {
    if (!moveAssign) return;
    try {
      await api(`/api/items/${itemId}/assignee`, {
        method: "PUT",
        body: JSON.stringify({ assigneeItemId: memberId }),
      });
      await api(`/api/items/${itemId}`, {
        method: "PATCH",
        body: JSON.stringify({ statusItemId: moveAssign.statusId }),
      });
      setMoveAssign(null);
      await flushAndLoad();
    } catch (err) {
      setError(err instanceof Error ? err.message : "更新失败");
      setMoveAssign(null);
      await flushAndLoad();
    }
  }

  const [sprintHint, setSprintHint] = useState(""); // YPJ-120:开始动作自动入 sprint 的轻提示
  const [launchAskId, setLaunchAskId] = useState<string | null>(null); // YPJ-104:挂 planned 后提示激活(spec 0105)

  const [error, setError] = useState("");
  // YPJ-488(spec 0341):活动刷新用局部态——不复用 saving(那是「保存回填期锁字段」的语义)
  const [refreshingActivity, setRefreshingActivity] = useState(false);

  // YPJ-244(spec 0151)切片2:due/estimate 后写者为准——本编辑会话 dirty 跟踪,保存时后改字段后发 PATCH
  const [dueDirty, setDueDirty] = useState(false);
  const [estDirty, setEstDirty] = useState(false);
  const [lastEdited, setLastEdited] = useState<"due" | "est" | null>(null);
  const [warnMsg, setWarnMsg] = useState<string | null>(null); // PATCH 响应 warnings toast(0150 通道消费)

  const [memberNames, setMemberNames] = useState<Map<string, string>>(
    new Map(),
  );

  // spec 0383(YPJ-640):描述渲染模式;刷新回默认 Markdown
  const [plainDesc, setPlainDesc] = useState(false);

  const [reqOpen, setReqOpen] = useState(false);

  const [tab, setTab] = useState(0);

  const [back, setBack] = useState(() => resolveBack(null, key));

  // ?from= 白名单 token → 返回来源页(YPJ-31);不用 useSearchParams,免 Suspense 边界要求

  useEffect(() => {
    const from = new URLSearchParams(window.location.search).get("from");

    setBack(resolveBack(from, key));
  }, [key]);

  // YPJ-632(spec 0382):标题锚点深链——描述异步取回(标题 id 才入 DOM)后滚一次,不命中静默
  const descRef = useRef<HTMLDivElement>(null);
  const hashDone = useRef(false);
  useEffect(() => {
    if (hashDone.current || detail?.forItem !== itemId) return;

    hashDone.current = true;

    scrollToHash(descRef.current, window.location.hash);
  }, [detail, itemId]);

  const load = useCallback(async () => {
    if (!itemId) return;

    const [detailRes, feas, acts, meta, roleList] = await Promise.all([
      api<ItemDetail>(`/api/items/${itemId}/detail?include=${DETAIL_INCLUDE}`),

      api<Feasibility>(`/api/items/${itemId}/feasibility`),

      api<Activity[]>(`/api/items/${itemId}/activity`),

      // YPJ-580 S2(spec 0344):项目级 7 项一次取回(项目/属性/sprint/里程碑/类型/成员/标签)+ TTL 缓存
      getProjectMeta(key).catch(
        () =>
          new Promise<ProjectMeta>((res) =>
            setTimeout(() => res(getProjectMeta(key, { fresh: true })), 1000),
          ),
      ), // CI 冷 JVM 偶发连接重置(status -1),延迟重试,否则落成空项目级数据
      api<RoleLite[]>(`/api/projects/${key}/roles`).catch(() => []),
    ]);

    const project = meta.project;

    const it = detailRes.item;

    setDetail({ forItem: itemId, data: detailRes });

    setMilestones(meta.milestones);

    setTypeOptions(meta.itemTypes);

    setItem(it);
    setTitle(it.title);
    setDescription(it.description ?? "");
    setType(it.type);

    setStartDate(it.startDate?.slice(0, 10) ?? "");
    setStartTime(it.startDate?.slice(11, 16) ?? "");
    setDueDate(it.dueDate?.slice(0, 10) ?? "");
    setDueTime(it.dueDate?.slice(11, 16) ?? "");
    setPriority(it.priority ?? "");
    setEstValue(it.estimateValue != null ? String(it.estimateValue) : "");
    setEstUnit(it.estimateUnit ?? "");
    setDueDirty(false);
    setEstDirty(false);
    setLastEdited(null);

    setStatuses(project.statuses);
    setEstScales(project.estimateScales ?? []);
    setEstRequired(project.estimateRequired ?? false);
    setEstDefault(
      resolveDefaultEstimate(
        project.estimateScales ?? [],
        project.defaultEstimateValue,
        project.defaultEstimateUnit,
      ),
    );
    setStartOffsetMin(project.defaultStartOffsetMinutes ?? 0);
    setAttributes(meta.attributes);
    setRoles(roleList);
    setLabelUsage(
      Object.fromEntries(meta.labels.map((l) => [l.name, l.count])),
    );
    setSprints(meta.sprints);

    setFeasibility(feas);
    setActivity(acts);
    setMemberNames(
      new Map(meta.members.map((m) => [m.memberId, m.displayName])),
    );
  }, [key, itemId]);

  useEffect(() => {
    load().catch((e) => setError(e.message));
  }, [load]);

  const saveParticipants = useCallback(
    async (entries: { memberId: string; roleKey: string }[]) => {
      const fresh = await api<Participant[]>(
        `/api/items/${itemId}/participants`,
        {
          method: "PUT",
          body: JSON.stringify({ participants: entries }),
        },
      );
      setDetail((prev) =>
        prev ? { ...prev, data: { ...prev.data, participants: fresh } } : prev,
      );
    },
    [itemId],
  );

  // spec 0422(YPJ-658):提名段数据与动作
  const [nominations, setNominations] = useState<NominationRow[]>([]);
  useEffect(() => {
    api<NominationRow[]>(`/api/items/${itemId}/nominations?status=pending`)
      .then(setNominations)
      .catch(() => {});
  }, [itemId]);
  const loadNominees = useCallback(
    (roleKey: string) =>
      api<NomineeRow[]>(
        `/api/items/${itemId}/nominees?role=${encodeURIComponent(roleKey)}`,
      ),
    [itemId],
  );
  const nominate = useCallback(
    async (payload: {
      nomineeMemberId: string;
      roleKey: string;
      target: string;
      replace: boolean;
      message: string;
    }) => {
      await api(`/api/items/${itemId}/nominations`, {
        method: "POST",
        body: JSON.stringify(payload),
      });
      const fresh = await api<NominationRow[]>(
        `/api/items/${itemId}/nominations?status=pending`,
      );
      setNominations(fresh);
    },
    [itemId],
  );
  const withdrawNomination = useCallback(async (nominationId: string) => {
    await api(`/api/nominations/${nominationId}/cancel`, {
      method: "POST",
      body: JSON.stringify({}),
    });
    setNominations((prev) =>
      prev.filter((n) => n.nominationId !== nominationId),
    );
  }, []);

  // YPJ-488(spec 0341):活动日志刷新——整页 re-fetch,失败走既有 error 通道
  const reloadActivity = useCallback(async () => {
    setRefreshingActivity(true);
    try {
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : "加载失败");
    } finally {
      setRefreshingActivity(false);
    }
  }, [load]);

  // ---- 领域 hooks(YPJ-257 页面重构:评论/工时/依赖/清单/子条目/release/导航)----
  // YPJ-580 S3(spec 0344):各域改吃聚合首屏;未到(PREFETCH_WAIT)不发自拉请求
  const d = detail?.forItem === itemId ? detail.data : null;
  const {
    comments,
    newComment,
    setNewComment,
    pendingDraft,
    recoverDraft,
    discardDraft,
    addComment,
    removeComment,

    editComment,
    drafts,
    uploadDrafts,
    removeDraft,
  } = useItemComments(itemId, d?.comments ?? PREFETCH_WAIT);

  const {
    attachments,
    upload: uploadAttachment,
    remove: removeAttachment,
    downloadUrl: openAttachment,
    reload: reloadAttachments,
  } = useItemAttachments(itemId, d?.attachments ?? PREFETCH_WAIT);

  // YPJ-621(spec 0401 S2):slash /图片 /附件 上传回调 → 附件标识(供编辑器拼规范引用 URL)
  const handleSlashUpload = useCallback(
    (file: File) =>
      uploadAttachment(file).then((a) => ({
        itemObjectId: itemId,
        attachmentObjectId: a.attachmentId,
        filename: a.filename,
      })),
    [uploadAttachment, itemId],
  );

  const { releases, releaseId, setReleaseMembership } = useItemRelease(
    key,
    itemId,
    setError,
    d?.release ?? PREFETCH_WAIT,
  );

  const {
    timeLog,
    phaseDurations,
    phaseError,
    manualMinutes,
    setManualMinutes,
    manualNote,
    setManualNote,
    suggestions,
    suggestionsBusy,
    startTimer,
    stopTimer,
    addManual,
    updateEntry,
    deleteEntry,
    loadSuggestions,
    logSuggestion,
  } = useItemTime(
    itemId,
    setError,
    flushAndLoad,
    d?.time ?? PREFETCH_WAIT,
    item?.status,
  );

  // YPJ-396:计时只允许 In Progress 票——非 ACTIVE 确认后迁 ACTIVE(position 最小)再开计时
  const itemStatusType = item
    ? statuses.find((s) => s.name === item.status)?.statusType
    : undefined;

  async function activateAndStartTimer() {
    const target = statuses
      .filter((s) => s.statusType === "ACTIVE")
      .sort((a, b) => a.position - b.position)[0];

    if (!target) {
      setError(t.time.needActiveNone);
      return;
    }

    try {
      await api(`/api/items/${itemId}`, {
        method: "PATCH",
        body: JSON.stringify({ statusItemId: target.statusId }),
      });

      await flushAndLoad();

      await startTimer();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.time.failed);
    }
  }

  const {
    deps,
    depBlocked,
    depAddOpen,
    setDepAddOpen,
    addDependency,
    removeDep,
  } = useItemDependencies(itemId, setError, d?.dependencies ?? PREFETCH_WAIT);

  const {
    checklist,
    newCheckText,
    setNewCheckText,
    addCheckEntry,
    toggleCheckEntry,
    removeCheckEntry,
  } = useItemChecklist(
    itemId,
    setError,
    tab === t.item.detailTabs.indexOf("依赖+清单"),
    d?.checklist ?? PREFETCH_WAIT,
  ); // YPJ-580(spec 0344 S1):页签激活才拉;S3 起由聚合带入

  const {
    subitems,
    allItems,
    newSubTitle,
    setNewSubTitle,
    subPolicyDialog,
    setSubPolicyDialog,
    timelineLocked,
    addSubitem,
    addSubitemWithPolicy,
    newSubNumber,
    setNewSubNumber,
    clearNumber,
    numberInput,
    numberHit,
    numberHint,
    setNumberHint,
    parentGroupFinal,
    numberHitAncestor,
    parentMoveTarget,
    setParentMoveTarget,
    confirmParentMove,
    detachTarget,
    setDetachTarget,
    confirmDetach,
  } = useSubitems(
    itemId,
    key,
    item?.title ?? "父 item",
    { startDate, dueDate },
    () => {
      setStartDate("");
      setStartTime("");
      setDueDate("");
      setDueTime("");
    },
    setError,
    flushAndLoad,
    // YPJ-384:父的 level-1 组状态(completed/cancelled → 禁加子);无组籍 null
    item?.sprintId
      ? (sprints.find((s) => s.sprintId === item.sprintId)?.status ?? null)
      : null,
    t.item,
    // YPJ-255 约定:必填预估项目不挡,顺势录入缺省中档(spec 0260 追记)
    estRequired
      ? { value: String(estDefault.value), unit: estDefault.unit }
      : null,
    d?.subitems ?? PREFETCH_WAIT,
  );

  const { nav, navEdge, setNavEdge } = useItemNav(
    item,
    itemId,
    key,
    statuses,
    commitDraft, // spec 0279:切票前先交草稿
    d?.nav ?? PREFETCH_WAIT,
  );

  const flashSaved = () => {
    setSaved(true);

    setTimeout(() => setSaved(false), 1500);
  };

  async function saveBasics(): Promise<boolean> {
    if (estInvalid) return false;
    scheduleTimelineSave.cancel(); // YPJ-244 e2e 实锤:取消挂起防抖,显式 Save 全量走 dirty 序(否则同值补发跳过后写者反推)
    const ok = await patchBasicsAndTimeline();
    // spec 0386:保存成功即清描述草稿(票面验收:保存成功后不再提示)
    if (ok && draftUser) clearDraft("description", draftUser, itemId);
    if (ok) {
      descDraftWriter.current?.cancel();
      setPendingDescDraft(null);
    }
    return ok;
  }

  // spec 0385 T5:编辑态保存——成功才退出编辑,失败停留原地(内容不丢)
  async function saveDescAndExit() {
    if (await saveBasics()) setEditingDesc(false);
  }

  // spec 0385 T6/T8:取消只回滚描述(其它字段改动既有语义保留);有改动先确认
  function cancelDescEdit() {
    const orig = item?.description ?? "";
    if (description !== orig && !confirm(t.markdown.discardConfirm)) return;
    setDescription(orig);
    setEditingDesc(false);
    // spec 0386:取消 = 主动放弃本次编辑,草稿随之清掉
    if (draftUser) clearDraft("description", draftUser, itemId);
    descDraftWriter.current?.cancel();
    setPendingDescDraft(null);
  }

  /** 编辑器/回退文本框的改动入口:同步状态 + 节流落草稿(仅用户改动才写) */
  function onDescUpdate(md: string) {
    setDescription(md);
    descDraftWriter.current?.write(md);
  }

  function recoverDescDraft() {
    if (pendingDescDraft === null) return;
    setDescription(pendingDescDraft);
    setEditingDesc(true);
    setPendingDescDraft(null);
  }

  function discardDescDraft() {
    if (draftUser) clearDraft("description", draftUser, itemId);
    descDraftWriter.current?.cancel();
    setPendingDescDraft(null);
  }

  // spec 0386:进入详情/切票时读描述草稿;与已存内容相同则不提示
  useEffect(() => {
    if (!draftUser || !itemId || !item) return;
    const d = readDraft("description", draftUser, itemId);
    setPendingDescDraft(d && d !== (item.description ?? "") ? d : null);
  }, [draftUser, itemId, item]);

  useEffect(() => {
    if (!draftUser || !itemId) return;
    const w = throttledDraftWriter("description", draftUser, itemId);
    descDraftWriter.current = w;
    return () => w.flush();
  }, [draftUser, itemId]);

  // ---- spec 0279(YPJ-424):flush-then-reload——动作入口调 load() 前先交主列草稿,修 YPJ-161「改描述未保存→迁状态→草稿被静默清掉」 ----
  const mainDirty =
    !!item &&
    (title !== item.title || description !== (item.description ?? ""));

  /** 提交主列草稿(主列脏或有挂起防抖才发请求);返回是否提交过(提交时内含的回刷已覆盖后面的 load) */
  async function commitDraft(): Promise<boolean> {
    if (!mainDirty && !scheduleTimelineSave.pending()) return false;
    scheduleTimelineSave.cancel(); // 用 flush 的全量载荷取代挂起防抖(免得 800ms 后补发同值)
    await patchBasicsAndTimeline(estInvalid);
    return true;
  }

  // spec 0402(YPJ-634):恢复此版本 = 用活动条 old_value 走正常 PATCH(零新端点,后端自然落新 description_changed),成功后 load() 同源回填描述与活动流
  // spec 0402:恢复到空版本合法——发 md 本身(空串);不能用 || null,后端 null=不改 会让清空静默无效(手测 C4 实锤)
  const restoreDescription = useCallback(
    async (md: string) => {
      await api<{ warnings?: string[] }>(`/api/items/${itemId}`, {
        method: "PATCH",
        body: JSON.stringify({ description: md }),
      });
      await load();
    },
    [itemId, load],
  );

  async function flushAndLoad() {
    if (!(await commitDraft())) await load();
  }

  // YPJ-282(spec 0268)右栏即时保存公共路径——按 0151 dirty/后写者序发 PATCH,成功回刷,失败原地报错
  // (本地值不回滚:用户改后重交,Linear 式)。title/description 走主列 saveBasics 按钮(spec 0279)。
  // spec 0279:omitEstimate = flush 时预估非法(打字半截)→ 省掉预估段保住正文草稿。
  async function patchBasicsAndTimeline(
    omitEstimate = false,
  ): Promise<boolean> {
    setSaving(true); // 直到 load() 回填落地才解锁(见 finally)
    // YPJ-507 走查实锤:startIncomplete = 本地 startDate 有日期但时刻空,而 item 原本带时刻 → 时刻编辑未完成。
    // 同 spec 0279 omitEstimate 先例:省略 startDate 字段(后端 null=保持存量),防任意字段保存时 date-only 静默改时刻。
    const startIncomplete =
      !!item &&
      startTime === "" &&
      (item.startDate?.slice(11, 16) ?? "") !== "";
    // YPJ-244(spec 0151):due 与 estimate 都被改时,后改字段后发 PATCH(API 后写者为准;
    // 单改/未改维持单 PATCH——同值重发不触发互算,0150 通用门)。start 恒随第一个 PATCH。
    const base = {
      title,
      description: description || null,
      type,
      ...(startIncomplete
        ? {}
        : {
            startDate: startDate
              ? startTime
                ? `${startDate}T${startTime}`
                : startDate
              : "",
          }),
      priority,
    };
    // YPJ-507 走查实锤:start 非空时必须带时刻(曾返回纯日期覆盖 base 的完整拼接,后端 date-only 静默补 workdayStart)。
    // YPJ-523(spec 0312):due-only 合法化,start 空 → 显式空串,不再以 due 同日占位(后端承认无 start 的 due-only)。
    const effectiveStart = startDate
      ? startTime
        ? `${startDate}T${startTime}`
        : startDate
      : "";
    const startPart = startIncomplete ? {} : { startDate: effectiveStart };
    const duePart = {
      dueDate: dueDate ? (dueTime ? `${dueDate}T${dueTime}` : dueDate) : "",
    };
    const estPart = omitEstimate
      ? {} // spec 0279:非法预估(打字半截)不提交,否则 flush 必 400、整笔草稿都落不了盘
      : { estimateValue: estValue, estimateUnit: estUnit };
    const estChanged = estDirty && !omitEstimate;
    // YPJ-507 走查实锤:start/due 同发会被后端视为双显式排期窗口(start>due → 400「开始日期不能晚于截止日期」,
    // 保存静默失败回填旧值)。start/est 有改动时不携带 dueDate → 后端走 0151 果随因/后写者铺算(due = start + estimate);
    // 纯标题等未动场景维持恒发(保持无 due item 一动即铺算的 H2 行为)。
    const startDirty =
      !!item &&
      (startDate !== (item.startDate?.slice(0, 10) ?? "") ||
        startTime !== (item.startDate?.slice(11, 16) ?? ""));
    const patch = (body: object) =>
      api<{ warnings?: string[] }>(`/api/items/${itemId}`, {
        method: "PATCH",
        body: JSON.stringify(body),
      });
    const collect = (rs: { warnings?: string[] }[]) => {
      const msgs = rs.flatMap((r) => r.warnings ?? []);
      if (msgs.length > 0) setWarnMsg(msgs.join("\n"));
    };
    try {
      const rs: { warnings?: string[] }[] = [];
      if (dueDirty && estChanged && lastEdited === "est") {
        rs.push(await patch({ ...base, ...startPart, ...duePart }));
        rs.push(await patch(estPart));
      } else if (dueDirty && estChanged) {
        rs.push(await patch({ ...base, ...startPart, ...estPart }));
        rs.push(await patch(duePart));
      } else {
        const carryDue = !startDirty && !estChanged;
        rs.push(
          await patch({
            ...base,
            ...startPart,
            ...(carryDue ? duePart : {}),
            ...estPart,
          }),
        );
      }

      collect(rs);

      await load();

      flashSaved();
      return true;
    } catch (e) {
      // V13-S4:409 等业务错误浮出(如「开工前请先指派负责人」)

      setError(e instanceof Error ? e.message : "保存失败");
      return false;
    } finally {
      setSaving(false);
    }
  }

  // ---- YPJ-282(spec 0268):起止/预估/优先级/类型即时保存(防抖合并连续键入;与主列保存共用 patchBasicsAndTimeline 的 0151 序) ----
  const scheduleTimelineSave = useDebouncedAutoSave(
    () => void patchBasicsAndTimeline(),
    !estInvalid, // 打字半截不提交;补回合法值后下次变更自动补交
  );

  async function moveStatus(statusName: string, promote = false) {
    const target = statuses.find((s) => s.name === statusName);

    if (!target) return;

    // spec 0247(YPJ-161):进终态且存在未完成子树 → 先确认升为顶层(后端同规则兜底 409)
    if (
      !promote &&
      item &&
      target.statusType === "FINAL" &&
      blockingChildren(allItems, statuses, itemId).length > 0
    ) {
      setDisposeAsk({ target });
      return;
    }

    // YPJ-275:源状态要求理由 ∧ 目标终态 → 弹窗,不直接迁移
    if (item && shouldAsk(statuses, item.status, target)) {
      setCloseError("");
      setCloseAsk({ mode: "move", target, promote });
      return;
    }

    try {
      const resp = await api<{ autoAssignedSprintName?: string | null }>(
        `/api/items/${itemId}`,
        {
          method: "PATCH",
          body: JSON.stringify(
            promote
              ? { statusItemId: target.statusId, promoteOpenChildren: true }
              : { statusItemId: target.statusId },
          ),
        },
      );

      await flushAndLoad();

      if (resp.autoAssignedSprintName) {
        setSprintHint(
          `已自动加入 sprint「${resp.autoAssignedSprintName}」;不想进可手动移出`,
        );

        setTimeout(() => setSprintHint(""), 6000);
      }
    } catch (e) {
      if (isAssignConflict(e)) {
        // YPJ-280:补指派弹窗接手,不再原地报错
        askMoveAssign(target);
        return;
      }
      setError(e instanceof Error ? e.message : "更新失败");
    }
  }

  /** spec 0247(YPJ-161):处置弹窗确认 → 带 promoteOpenChildren 重走迁移(理由弹窗按项目配置接力) */
  async function confirmDispose() {
    if (!disposeAsk) return;
    const target = disposeAsk.target;
    setDisposeAsk(null);
    await moveStatus(target.name, true);
  }

  /** YPJ-275:弹窗确认——move=带理由迁移终态;edit=终态票只改理由;失败原地报错不关窗 */
  async function confirmClose(reason: CloseReason, note: string | null) {
    if (!closeAsk || !item) return;
    const body =
      closeAsk.mode === "move"
        ? {
            statusItemId: closeAsk.target!.statusId,
            closeReason: reason,
            closeNote: reason === "done" ? null : note,
            ...(closeAsk.promote ? { promoteOpenChildren: true } : {}),
          }
        : { closeReason: reason, closeNote: reason === "done" ? null : note };
    try {
      await api(`/api/items/${itemId}`, {
        method: "PATCH",
        body: JSON.stringify(body),
      });
      setCloseAsk(null);
      await flushAndLoad();
    } catch (e) {
      setCloseError(e instanceof Error ? e.message : "保存失败");
    }
  }

  async function assign(memberId: string | null) {
    await api(`/api/items/${itemId}/assignee`, {
      method: "PUT",
      body: JSON.stringify({ assigneeItemId: memberId }),
    });

    await flushAndLoad();
  }

  // 票 2(US-M7):挂/摘 gate——切该站的依据全量(PUT),回刷详情
  async function toggleMilestone(msId: string) {
    try {
      const gates = await api<{ itemId: string }[]>(
        `/api/projects/${key}/milestones/${msId}/items`,
      );
      const ids = gates.map((g) => g.itemId);
      const next = ids.includes(itemId)
        ? ids.filter((id) => id !== itemId)
        : [...ids, itemId];
      await api(`/api/projects/${key}/milestones/${msId}/items`, {
        method: "PUT",
        body: JSON.stringify({ itemIds: next }),
      });
      setItem(await api<Item>(`/api/items/${itemId}`));
    } catch (e) {
      setError(e instanceof Error ? e.message : "挂接失败");
    }
  }

  // V12-S3:指派/移出当前 sprint(值 = 指派,null = 移出;completed sprint 不在选项中)

  async function applySprint(sprintId: string | null) {
    try {
      await assignSprint(key, itemId, sprintId);
      const it = await api<Item>(`/api/items/${itemId}`);

      setItem(it);
      // YPJ-104:挂 planned 且项目无活动 sprint → 提示激活(确认后 item 随组可见,spec 0105)
      const target = sprints.find((s) => s.sprintId === sprintId);
      if (
        target?.status === "planned" &&
        !sprints.some((s) => s.status === "active")
      ) {
        setLaunchAskId(sprintId);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "指派失败");
    }
  }

  // YPJ-104:确认激活——sprint 变 active,item 随组立即可见于看板(零迁移)
  async function confirmLaunchAsk() {
    const id = launchAskId;
    setLaunchAskId(null);
    if (!id) return;
    try {
      await sprintAction(key, id, "start");
      await flushAndLoad();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.board.startFailed);
    }
  }

  async function saveRequirements(rows: ReqRow[]) {
    await api(`/api/items/${itemId}/requirements`, {
      method: "PUT",

      body: JSON.stringify({ requirements: rows.filter((r) => r.attribute) }),
    });

    await flushAndLoad();

    flashSaved();
  }

  async function saveAttributes(rows: AttrRow[]) {
    await api(`/api/items/${itemId}/attributes`, {
      method: "PUT",

      body: JSON.stringify({ values: rows }),
    });

    await flushAndLoad();

    flashSaved();
  }

  // YPJ-320(spec 0197):词表外的名字就地新建 label 类词表,再整表替换;失败拋给 LabelsSection 留在编辑态
  async function saveLabels(names: string[]) {
    const known = new Set(
      attributes.filter((a) => a.kind === "label").map((a) => a.name),
    );
    for (const name of names) {
      if (!known.has(name)) {
        await api("/api/attributes", {
          method: "POST",
          body: JSON.stringify({ name, kind: "label" }),
        });
      }
    }
    await api(`/api/items/${itemId}/labels`, {
      method: "PUT",
      body: JSON.stringify({ labels: names }),
    });
    setError("");
    await flushAndLoad();
    flashSaved();
  }

  if (!item) {
    return (
      <Box sx={{ p: 3 }}>
        <Typography color={error ? "error" : "text.secondary"}>
          {numNotFound ? t.item.number_not_found : error || "加载中…"}
        </Typography>
      </Box>
    );
  }

  return (
    <PageShell>
      <ItemHeader
        back={back}
        item={item}
        keyStr={String(key)}
        nav={nav}
        onRefresh={() => void reloadActivity()}
        refreshing={refreshingActivity}
      />

      {error && (
        <Typography color="error" sx={{ mb: 1 }}>
          {error}
        </Typography>
      )}

      <Box sx={{ display: "flex", gap: 4, alignItems: "flex-start" }}>
        <Box sx={{ flex: 1, minWidth: 0 }}>
          <Stack spacing={3} component="section">
            <TextField
              label={t.item.title}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              fullWidth
              disabled={saving}
            />

            {/* YPJ-615(spec 0385):描述编辑/预览分离——默认只读渲染,点「编辑」进混合编辑器 */}
            <Box sx={{ mt: 1 }} ref={descRef}>
              <Box
                sx={{
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "space-between",
                }}
              >
                <Typography variant="body2" color="text.secondary">
                  {t.item.description}
                </Typography>
                {!editingDesc && (
                  <Box sx={{ display: "flex", gap: 1 }}>
                    <Button
                      size="small"
                      data-testid="desc-edit"
                      onClick={() => setEditingDesc(true)}
                    >
                      {t.markdown.edit}
                    </Button>
                    {/* spec 0383(YPJ-640):纯文本/ Markdown 双模式,纯展示偏好不持久化 */}
                    <Button
                      size="small"
                      onClick={() => setPlainDesc((v) => !v)}
                    >
                      {plainDesc
                        ? t.markdown.viewMarkdown
                        : t.markdown.viewPlain}
                    </Button>
                  </Box>
                )}
              </Box>
              {/* spec 0386(YPJ-633 S2):有未保存描述草稿只提示,恢复由用户点(不覆盖已存内容) */}
              {pendingDescDraft !== null && !editingDesc && (
                <Stack
                  direction="row"
                  spacing={1}
                  alignItems="center"
                  sx={{ mb: 1 }}
                >
                  <Typography variant="body2" color="text.secondary">
                    {t.item.draftPending}
                  </Typography>
                  <Button size="small" onClick={recoverDescDraft}>
                    {t.item.draftRecover}
                  </Button>
                  <Button
                    size="small"
                    color="inherit"
                    onClick={discardDescDraft}
                  >
                    {t.item.draftDiscard}
                  </Button>
                </Stack>
              )}

              {!editingDesc ? (
                /* YPJ-613(spec 0378):描述展示区统一 Markdown 只读渲染 */
                <MarkdownBody
                  text={description}
                  onGetUrl={openAttachment}
                  attachments={attachments}
                  plainText={plainDesc}
                />
              ) : descBroken ? (
                /* T9:编辑器不可用 → 纯文本回退(内容保留,保存/取消同编辑态) */
                <>
                  <Alert severity="warning">{t.markdown.editorFallback}</Alert>
                  <TextField
                    aria-label={t.markdown.editorLabel}
                    value={description}
                    onChange={(e) => onDescUpdate(e.target.value)}
                    multiline
                    minRows={8}
                    fullWidth
                    disabled={saving}
                  />
                  <Box
                    sx={{ display: "flex", justifyContent: "flex-end", mt: 1 }}
                  >
                    <Button size="small" onClick={cancelDescEdit}>
                      {t.markdown.cancel}
                    </Button>
                  </Box>
                </>
              ) : (
                <DescEditorBoundary onError={() => setDescBroken(true)}>
                  <DescriptionEditor
                    projectKey={key}
                    value={description}
                    onUpdate={onDescUpdate}
                    onCancel={cancelDescEdit}
                    onSave={() => void saveDescAndExit()}
                    onPasteFiles={(files) => void handleDescFiles(files)}
                    onSlashUpload={handleSlashUpload}
                  />
                </DescEditorBoundary>
              )}
            </Box>

            {/* spec 0279(YPJ-424):主列显式保存——右栏即时区一个按钮都没有,分区靠位置自明 */}
            <Stack direction="row" spacing={1} alignItems="center">
              <Button
                variant="contained"
                onClick={editingDesc ? saveDescAndExit : saveBasics}
                disabled={estInvalid || saving || offline}
              >
                {t.item.save}
              </Button>
              {/* YPJ-514(spec 0322):description 附件入口——点选直传 item 级附件区(与正文引用解耦,515 另设计) */}
              <Button
                variant="outlined"
                disabled={uploadingDesc}
                onClick={() => descPickInput.current?.click()}
              >
                {uploadingDesc ? "上传中…" : t.item.attachmentsUpload}
              </Button>
              {offline && (
                <Typography variant="body2" color="warning.main">
                  {t.item.offlineSaveBlocked}
                </Typography>
              )}
              <input
                ref={descPickInput}
                type="file"
                multiple
                hidden
                onChange={(e) => {
                  void handleDescFiles(e.target.files);
                  e.target.value = "";
                }}
              />
              {saved && (
                <Typography variant="body2" color="text.secondary">
                  {t.item.saved}
                </Typography>
              )}
              <Box sx={{ flexGrow: 1 }} />
              <Button
                size="small"
                color="error"
                onClick={() => {
                  if (confirm(`删除 item ${item.number}?`)) {
                    api(`/api/items/${itemId}`, { method: "DELETE" })
                      .then(() => (window.location.href = back.href))
                      .catch((e) => setError(e.message));
                  }
                }}
              >
                删除
              </Button>
            </Stack>
          </Stack>

          {/* 子条目:主页面直排区块,置于页签栏上方(YPJ-84;核心功能不做页签,2026-10-24 用户拍板) */}

          {/* YPJ-513(spec 0321,2026-12-17 用户改版拍板):附件区出评论栏,置于子条目上方;有附件才显示,空则整块隐藏 */}
          {attachments.length > 0 && (
            <Box sx={{ mb: 2 }}>
              <AttachmentsTab
                attachments={attachments}
                itemId={itemId}
                onUpload={uploadAttachment}
                onRemove={removeAttachment}
                onDownload={openAttachment}
              />
            </Box>
          )}

          <SubitemsBlock
            projectKey={String(key)}
            subitems={subitems}
            newSubTitle={newSubTitle}
            onSubTitleChange={setNewSubTitle}
            onAdd={addSubitem}
            policyOpen={subPolicyDialog}
            onPolicyClose={() => setSubPolicyDialog(false)}
            onPolicyIgnore={() => addSubitemWithPolicy("ignore")}
            onPolicyMigrate={() => addSubitemWithPolicy("migrate")}
            texts={t.item}
            numberPrefix={numberPrefix(String(key))}
            newSubNumber={newSubNumber}
            onSubNumberChange={(v) => {
              setNewSubNumber(v);
              if (numberHint) setNumberHint(null);
            }}
            onClearNumber={clearNumber}
            numberInput={numberInput}
            numberHitTitle={numberHit?.title ?? null}
            numberHitSelf={numberHit?.itemId === itemId}
            numberHitAncestor={numberHitAncestor}
            numberHint={numberHint}
            parentGroupFinal={parentGroupFinal}
            moveFromNumber={parentMoveTarget?.number ?? null}
            onMoveConfirm={confirmParentMove}
            onMoveClose={() => setParentMoveTarget(null)}
            detachNumber={detachTarget?.number ?? null}
            onDetach={setDetachTarget}
            onDetachConfirm={confirmDetach}
            onDetachClose={() => setDetachTarget(null)}
          />

          <Tabs
            value={tab}
            onChange={(_, v) => setTab(v)}
            variant="scrollable"
            sx={{ mt: 3, mb: 2, minHeight: 32 }}
          >
            {t.item.detailTabs.map((label) => (
              <Tab key={label} label={label} sx={{ minHeight: 32, py: 0.5 }} />
            ))}
          </Tabs>

          {tab === 0 && (
            <CommentsTab
              projectKey={key}
              comments={comments}
              attachments={attachments}
              newComment={newComment}
              drafts={drafts}
              onCommentChange={setNewComment}
              onAdd={async () => {
                // YPJ-567(spec 0332):评论发送成功后重拉附件区(评论链 register 的附件行即时可见)
                await addComment();
                void reloadAttachments();
              }}
              onRemove={removeComment}
              onEdit={editComment}
              onPasteFiles={uploadDrafts}
              onRemoveDraft={removeDraft}
              onGetUrl={openAttachment}
              pendingDraft={pendingDraft}
              onRecoverDraft={recoverDraft}
              onDiscardDraft={discardDraft}
            />
          )}

          {tab === 1 && (
            <ActivityTab
              activity={activity}
              memberNames={memberNames}
              onRestore={restoreDescription}
            />
          )}

          {tab === 2 && feasibility && (
            <FeasibilityTab
              feasibility={feasibility}
              onRequestEdit={() => setReqOpen(true)}
            />
          )}

          {/* 七区块横向页签:评论/日志/判定/需求/依赖+清单/工时/GitHub(子条目为主页面直排区块,不在页签内,YPJ-84) */}

          {tab === 3 && (
            <RequirementsTab
              requirements={item.requirements}
              onRequestEdit={() => setReqOpen(true)}
            />
          )}

          <RequirementsDialog
            open={reqOpen}
            onClose={() => setReqOpen(false)}
            onSave={saveRequirements}
            attributes={attributes}
          />

          {tab === 4 && (
            <DependenciesTab
              projectKey={String(key)}
              itemId={String(itemId)}
              deps={deps}
              depBlocked={depBlocked}
              checklist={checklist}
              newCheckText={newCheckText}
              onCheckTextChange={setNewCheckText}
              onAddCheck={addCheckEntry}
              onToggleCheck={toggleCheckEntry}
              onRemoveCheck={removeCheckEntry}
              onAddDep={addDependency}
              onRemoveDep={removeDep}
            />
          )}

          {tab === 5 && (
            <TimeLogTab
              timeLog={timeLog}
              manualMinutes={manualMinutes}
              manualNote={manualNote}
              onManualMinutesChange={setManualMinutes}
              onManualNoteChange={setManualNote}
              suggestions={suggestions}
              suggestionsBusy={suggestionsBusy}
              onStartTimer={startTimer}
              onStopTimer={stopTimer}
              onAddManual={addManual}
              onUpdateEntry={updateEntry}
              onDeleteEntry={deleteEntry}
              onLoadSuggestions={loadSuggestions}
              onLogSuggestion={logSuggestion}
              statusType={itemStatusType}
              onActivateAndStart={activateAndStartTimer}
              phaseDurations={phaseDurations}
              phaseError={phaseError}
            />
          )}

          {tab === 7 && (
            <AttributesTab
              attributes={attributes}
              itemAttributes={item.attributes}
              onSaveAttrs={saveAttributes}
            />
          )}

          {tab === 6 && (
            <GithubTab
              projectKey={String(key)}
              itemId={String(itemId)}
              gitRefs={item.gitRefs}
              itemNumber={item.number}
              itemType={item.type}
              itemTitle={item.title}
              onCreated={load}
            />
          )}

          {tab === 7 && (
            <AttributesTab
              attributes={attributes}
              itemAttributes={item.attributes}
              onSaveAttrs={saveAttributes}
            />
          )}
        </Box>
        <ItemSidebar
          projectKey={String(key)}
          item={item}
          statuses={statuses}
          itemId={String(itemId)}
          onLoad={flushAndLoad}
          onMoveStatus={moveStatus}
          onAssign={assign}
          labelVocab={sortVocabByUsage(
            attributes.filter((a) => a.kind === "label").map((a) => a.name),
            labelUsage,
          )}
          onSaveLabels={saveLabels}
          participants={
            detail?.forItem === itemId ? (detail.data.participants ?? []) : []
          }
          roles={roles}
          members={[...memberNames.entries()].map(
            ([memberId, displayName]) => ({
              memberId,
              displayName,
            }),
          )}
          onSaveParticipants={saveParticipants}
          nominations={nominations}
          onLoadNominees={loadNominees}
          onNominate={nominate}
          onWithdrawNomination={withdrawNomination}
          depCount={deps?.length ?? null}
          depBlockedCount={deps?.filter((d) => !d.final).length ?? null}
          onGoDependencies={() =>
            setTab(t.item.detailTabs.indexOf("依赖+清单"))
          }
          onEditCloseReason={() => {
            setCloseError("");
            setCloseAsk({ mode: "edit" });
          }}
          startDate={startDate}
          startTime={startTime}
          dueDate={dueDate}
          dueTime={dueTime}
          timelineLocked={timelineLocked}
          container={item?.container ?? false}
          onStartDate={(v) => {
            setStartDate(v);
            scheduleTimelineSave.schedule(); // YPJ-282:即时保存(防抖)
          }}
          onStartTime={(v) => {
            setStartTime(v);
            // YPJ-507 走查实锤:清空/半输入的空值触发防抖 → date-only PATCH → 后端静默补 workdayStart,时刻被改。
            // 空值(中间态)不调度;填上有效时刻才保存。
            if (v !== "") scheduleTimelineSave.schedule();
          }}
          onDueDate={(v) => {
            setDueDate(v);
            setDueDirty(true);
            setLastEdited("due");
            scheduleTimelineSave.schedule();
          }}
          onDueTime={(v) => {
            setDueTime(v);
            setDueDirty(true);
            setLastEdited("due");
            if (v !== "") scheduleTimelineSave.schedule(); // 同开始时刻:空值中间态不调度
          }}
          priority={priority}
          onPriorityChange={(v) => {
            setPriority(v);
            scheduleTimelineSave.schedule();
          }}
          sprints={sprints}
          onSprintChange={applySprint}
          milestones={milestones}
          onToggleMilestone={toggleMilestone}
          releaseId={releaseId}
          releases={releases}
          onReleaseChange={setReleaseMembership}
          type={type}
          typeOptions={typeOptions}
          onTypeChange={(v) => {
            setType(v);
            scheduleTimelineSave.schedule();
          }}
          estScales={estScales}
          estRequired={estRequired}
          estEmptyHint={`${t.estimate.defaultPrefix}${estimateText(estDefault.value, estDefault.unit)}`}
          startEmptyHint={
            startOffsetMin > 0
              ? `${t.estimate.defaultStartAnchor}+${fmtOffsetMin(startOffsetMin)}`
              : t.estimate.defaultStartAnchor
          }
          estValue={estValue}
          estUnit={estUnit}
          onEstimateChange={(v, u) => {
            setEstValue(v);
            setEstUnit(u);
            setEstDirty(true);
            setLastEdited("est");
            scheduleTimelineSave.schedule();
          }}
          saving={saving}
          sprintHint={sprintHint}
          feasibility={feasibility}
          timeLog={timeLog}
          onGoTimelog={() => setTab(t.item.detailTabs.indexOf("工时"))}
        />
      </Box>
      {/* YPJ-104:挂 planned 且无活动 sprint → 提示激活(spec 0105) */}
      <Dialog open={launchAskId !== null} onClose={() => setLaunchAskId(null)}>
        <DialogTitle>{t.item.launchAskTitle}</DialogTitle>
        <DialogContent>
          <Typography>
            {t.item.launchAsk.replace(
              "{name}",
              sprints.find((s) => s.sprintId === launchAskId)?.name ?? "",
            )}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setLaunchAskId(null)}>
            {t.item.launchLater}
          </Button>
          <Button variant="contained" onClick={confirmLaunchAsk}>
            {t.item.launchConfirm}
          </Button>
        </DialogActions>
      </Dialog>

      <CloseReasonDialog
        open={closeAsk !== null}
        title={
          closeAsk?.mode === "move" && item
            ? t.closeReason.closeTitle(item.number)
            : t.closeReason.editTitle
        }
        initialReason={(item?.closeReason as CloseReason) ?? "done"}
        initialNote={item?.closeNote ?? ""}
        error={closeError}
        confirmLabel={t.closeReason.save}
        onCancel={() => setCloseAsk(null)}
        onConfirm={confirmClose}
      />

      <ParentDispositionDialog
        open={disposeAsk !== null}
        parentNumber={item?.number ?? ""}
        rows={
          disposeAsk
            ? blockingChildren(allItems, statuses, itemId).map((c) => ({
                number: c.item.number,
                title: c.item.title,
                status: c.item.status,
                subtreeCount: c.subtreeCount,
              }))
            : []
        }
        doneKept={
          disposeAsk
            ? Math.max(
                0,
                (subitems ?? []).length -
                  blockingChildren(allItems, statuses, itemId).length,
              )
            : 0
        }
        onCancel={() => setDisposeAsk(null)}
        onConfirm={() => void confirmDispose()}
      />

      <AssignBeforeMoveDialog
        open={moveAssign !== null}
        itemNumber={item?.number ?? ""}
        targetStatusName={moveAssign?.name ?? ""}
        candidates={moveAssignCands}
        onPick={(m) => void confirmMoveAssign(m)}
        onCancel={() => setMoveAssign(null)}
      />

      <Snackbar
        open={navEdge !== null}
        autoHideDuration={2000}
        onClose={() => setNavEdge(null)}
        anchorOrigin={{ vertical: "top", horizontal: "right" }}
      >
        <Alert severity="info" onClose={() => setNavEdge(null)}>
          {navEdge}
        </Alert>
      </Snackbar>

      <Snackbar
        open={warnMsg !== null}
        autoHideDuration={8000}
        onClose={() => setWarnMsg(null)}
        anchorOrigin={{ vertical: "top", horizontal: "right" }}
        data-testid="item-warnings"
      >
        <Alert severity="warning" onClose={() => setWarnMsg(null)}>
          <span style={{ whiteSpace: "pre-line" }}>{warnMsg}</span>
        </Alert>
      </Snackbar>
    </PageShell>
  );
}
