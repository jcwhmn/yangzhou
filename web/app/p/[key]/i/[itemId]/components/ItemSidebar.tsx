"use client";
// YPJ-276(spec 0173):右栏易变信息仪表——录入件/信号/生命周期/工时汇总。
// 状态与回调全部上行 page(沿 TimeLogTab 模式);头部只留导航。
import {
  Box,
  Button,
  Chip,
  Stack,
  TextField,
  Tooltip,
  Typography,
} from "@mui/material";
import Link from "next/link";
import { Dropdown } from "@/components/Dropdown";
import { DateInput } from "@/components/DateInput";
import { EstimateField } from "@/components/EstimateField";
import { AssignPopover } from "@/components/AssignPopover";
import { ReporterPopover } from "@/components/ReporterPopover";
import { BlockedChip } from "@/components/BlockedChip";
import { MarkdownBody } from "@/components/MarkdownBody";
import { SignalChip } from "@/components/Verdict";
import { LabelsSection } from "./LabelsSection";
import { ParticipantsSection } from "./ParticipantsSection";
import { NominationSection, type NominationRow } from "./NominationSection";
import { RelationsSection } from "./RelationsSection";
import type { CloseReason } from "@/lib/closeReason";
import type { EstimateScale } from "@/lib/estimate";
import { t } from "@/lib/texts";
import type {
  Item,
  Participant,
  NomineeRow,
  RoleLite,
  Status,
  SprintLite,
  MilestoneLite,
  ItemTypeLite,
  Feasibility,
  TimeLog,
} from "../types";

export function ItemSidebar({
  projectKey,
  item,
  statuses,
  itemId,
  onLoad,
  onMoveStatus,
  onAssign,
  onEditCloseReason,
  startDate,
  startTime,
  dueDate,
  dueTime,
  timelineLocked,
  container,
  onStartDate,
  onStartTime,
  onDueDate,
  onDueTime,
  priority,
  onPriorityChange,
  sprints,
  onSprintChange,
  milestones,
  onToggleMilestone,
  releaseId,
  releases,
  onReleaseChange,
  type,
  typeOptions,
  onTypeChange,
  estScales,
  estRequired,
  estEmptyHint,
  startEmptyHint,
  estValue,
  estUnit,
  onEstimateChange,
  saving,
  sprintHint,
  feasibility,
  labelVocab,
  onSaveLabels,
  participants,
  roles,
  members,
  onSaveParticipants,
  nominations,
  onLoadNominees,
  onNominate,
  onWithdrawNomination,
  depCount,
  depBlockedCount,
  onGoDependencies,
  timeLog,
  onGoTimelog,
}: {
  projectKey: string;
  item: Item;
  statuses: Status[];
  itemId: string;
  onLoad: () => void;
  onMoveStatus: (statusName: string) => void;
  onAssign: (memberId: string | null) => void;
  onEditCloseReason: () => void;
  labelVocab: string[]; // YPJ-320(spec 0197):kind=label 词表
  onSaveLabels: (names: string[]) => Promise<void>;
  participants: Participant[];
  roles: RoleLite[];
  members: { memberId: string; displayName: string }[];
  onSaveParticipants: (
    entries: { memberId: string; roleKey: string }[],
  ) => Promise<void>;
  /** spec 0422(YPJ-658):提名段。 */
  nominations: NominationRow[];
  onLoadNominees: (roleKey: string) => Promise<NomineeRow[]>;
  onNominate: (payload: {
    nomineeMemberId: string;
    roleKey: string;
    target: string;
    replace: boolean;
    message: string;
  }) => Promise<void>;
  onWithdrawNomination: (nominationId: string) => Promise<void>;
  /** spec 0280(YPJ-425):依赖计数摘要行;null = 加载中(显示 —) */
  depCount: number | null;
  depBlockedCount: number | null;
  onGoDependencies: () => void;
  startDate: string;
  startTime: string;
  dueDate: string;
  dueTime: string;
  timelineLocked: boolean;
  container: boolean; // spec 0276(YPJ-421)
  onStartDate: (v: string) => void;
  onStartTime: (v: string) => void;
  onDueDate: (v: string) => void;
  onDueTime: (v: string) => void;
  priority: string;
  onPriorityChange: (v: string) => void;
  sprints: SprintLite[];
  onSprintChange: (v: string | null) => void;
  milestones: MilestoneLite[];
  onToggleMilestone: (id: string) => void;
  releaseId: string | null;
  releases: { releaseId: string; name: string }[];
  onReleaseChange: (v: string | null) => void;
  type: string;
  typeOptions: ItemTypeLite[];
  onTypeChange: (v: string) => void;
  estScales: EstimateScale[];
  estRequired: boolean;
  /** YPJ-264(spec 0198):未填占位提示(缺省预估链值 / 缺省开始锚);undefined = 不显 */
  estEmptyHint?: string;
  startEmptyHint?: string;
  estValue: string;
  estUnit: string;
  onEstimateChange: (v: string, u: string) => void;
  saving: boolean;
  sprintHint: string;
  feasibility: Feasibility | null;
  timeLog: TimeLog | null;
  onGoTimelog: () => void;
}) {
  const isFinal =
    statuses.find((s) => s.name === item.status)?.statusType === "FINAL";
  const runningEntry = timeLog?.entries.find((e) => e.endedAt === null) ?? null;
  // YPJ-310(A53):保存→load() 回填期间与时间线锁同锁,窗口内键入不被覆盖
  const basicsLocked = timelineLocked || saving;

  return (
    <Box sx={{ width: 280, flexShrink: 0 }} data-testid="item-sidebar">
      <Stack spacing={0.5}>
        {/* 状态(280 弹窗流入口逻辑不变;终态显示理由编辑 chip) */}
        <Dropdown
          ariaLabel="item 状态"
          size="small"
          value={item.status}
          onChange={(v) => onMoveStatus(v)}
          sx={{ minWidth: 160 }}
          options={statuses.map((s) => ({ value: s.name, label: s.name }))}
        />
        {isFinal && (
          <>
            <Tooltip title={t.closeReason.editTitle}>
              <Chip
                size="small"
                onClick={onEditCloseReason}
                sx={{ alignSelf: "flex-start" }}
                color={item.closeReason === "done" ? "default" : "warning"}
                label={
                  (item.closeReason &&
                    t.closeReason[item.closeReason as CloseReason]) ??
                  item.closeReason
                }
              />
            </Tooltip>
            {item.closeNote && (
              <Box
                sx={{ alignSelf: "flex-start", mt: 0.5 }}
                data-testid="close-note-body"
              >
                <MarkdownBody text={item.closeNote} />
              </Box>
            )}
          </>
        )}
      </Stack>

      <Stack spacing={0.5} sx={{ mt: 2 }}>
        {/* 负责人(文本沿 e2e 惯例:「分配」空态 chip / 👤 chip) */}
        {item.assignee ? (
          <AssignPopover
            itemId={itemId}
            assignee={item.assignee}
            onChanged={onLoad}
          >
            {(onClick) => (
              <Stack direction="row" spacing={0.5} alignItems="center">
                <Chip
                  size="small"
                  label={`👤 ${item.assignee}`}
                  onClick={onClick}
                  onDelete={() => onAssign(null)}
                  sx={{ alignSelf: "flex-start" }}
                />
                {/* YPJ-311(spec 0191):负责人停用标记 */}
                {item.assigneeDisabled && (
                  <Chip
                    size="small"
                    color="error"
                    variant="outlined"
                    label={t.assign.assigneeDisabled}
                  />
                )}
              </Stack>
            )}
          </AssignPopover>
        ) : (
          <AssignPopover itemId={itemId} assignee={null} onChanged={onLoad}>
            {(onClick) => (
              <Chip
                size="small"
                variant="outlined"
                label={t.assign.open}
                onClick={onClick}
                sx={{ opacity: 0.55, alignSelf: "flex-start" }}
              />
            )}
          </AssignPopover>
        )}
      </Stack>

      {/* spec 0290(YPJ-470):报告人(业务归属,独立于负责人);未记录仅见于历史行 */}
      <Stack direction="row" spacing={0.5} alignItems="center" sx={{ mt: 1 }}>
        <Typography variant="caption" color="text.secondary">
          {t.reporter.label}
        </Typography>
        <ReporterPopover
          projectKey={projectKey}
          itemId={itemId}
          reporter={item.reporter ?? null}
          onChanged={onLoad}
        >
          {(onClick) => (
            <Chip
              size="small"
              variant={item.reporter ? "filled" : "outlined"}
              label={item.reporter ?? t.reporter.unrecorded}
              onClick={onClick}
              sx={item.reporter ? undefined : { opacity: 0.55 }}
            />
          )}
        </ReporterPopover>
      </Stack>

      {/* spec 0424(YPJ-657):参与人(人 × 工作角色;owner 仍在负责人行) */}
      <ParticipantsSection
        participants={participants}
        roles={roles}
        members={members}
        onSave={onSaveParticipants}
      />

      {/* spec 0422(YPJ-658):提名(pending 列表 + 提名表单) */}
      <NominationSection
        nominations={nominations}
        roles={roles}
        hasAssignee={!!item.assignee}
        onLoadNominees={onLoadNominees}
        onNominate={onNominate}
        onWithdraw={onWithdrawNomination}
      />

      {/* 计划起止(YPJ-218:父持子时间线 → 四框禁用;DateInput 段宽固定+双图标≥188px,280 栏内竖排各占满宽) */}
      <Stack spacing={1} sx={{ mt: 2 }}>
        <DateInput
          label="开始日期"
          size="small"
          value={startDate}
          onChange={onStartDate}
          sx={{ width: "100%" }}
          disabled={basicsLocked}
        />
        {startEmptyHint && startDate === "" && (
          <Typography
            variant="caption"
            sx={{ color: "text.secondary", mt: -0.5, alignSelf: "flex-start" }}
          >
            {startEmptyHint}
          </Typography>
        )}
        <TextField
          label="开始时刻"
          size="small"
          type="time"
          value={startTime}
          onChange={(e) => onStartTime(e.target.value)}
          sx={{ width: "100%" }}
          slotProps={{ inputLabel: { shrink: true } }}
          disabled={basicsLocked}
        />
        <DateInput
          label="截止日期"
          size="small"
          value={dueDate}
          onChange={onDueDate}
          sx={{ width: "100%" }}
          disabled={basicsLocked}
        />
        <TextField
          label="截止时刻"
          size="small"
          type="time"
          value={dueTime}
          onChange={(e) => onDueTime(e.target.value)}
          sx={{ width: "100%" }}
          slotProps={{ inputLabel: { shrink: true } }}
          disabled={basicsLocked}
        />
        {timelineLocked && (
          <Typography variant="caption" color="text.secondary">
            已有子项,时间线由子项汇总
          </Typography>
        )}
      </Stack>

      {/* 预估(YPJ-186 预估三态;estInvalid 由 page 守卫);spec 0276:父票不设预估,不渲染 */}
      <Stack spacing={1} sx={{ mt: 2 }}>
        {container ? (
          <Typography variant="caption" color="text.secondary">
            父票:不设预估(由子条目汇总)
          </Typography>
        ) : (
          <EstimateField
            scales={estScales}
            required={estRequired}
            value={estValue}
            unit={estUnit}
            onChange={onEstimateChange}
            disabled={saving}
            emptyHint={estEmptyHint}
          />
        )}
      </Stack>

      <Stack spacing={1} sx={{ mt: 2 }}>
        <Dropdown
          label={t.item.priority}
          size="small"
          value={priority}
          onChange={onPriorityChange}
          disabled={saving}
          sx={{ width: 140 }}
          options={[
            { value: "", label: "无" },
            ...["P0", "P1", "P2", "P3"].map((p) => ({ value: p, label: p })),
          ]}
        />
        {sprints.length > 0 && (
          <Dropdown
            label={t.item.sprint}
            size="small"
            value={item.sprintId ?? ""}
            onChange={(v) => onSprintChange(v || null)}
            sx={{ width: 240 }}
            clearable
            options={sprints
              .filter(
                (s) => s.status !== "completed" || s.sprintId === item.sprintId,
              )
              .sort(
                (a, b) =>
                  ["active", "planned", "completed"].indexOf(a.status) -
                  ["active", "planned", "completed"].indexOf(b.status),
              )
              .map((s) => ({
                value: s.sprintId,
                label: s.name,
                disabled: s.status === "completed",
                chip: {
                  label:
                    t.projectNav.sprintStatus[
                      s.status as keyof typeof t.projectNav.sprintStatus
                    ],
                  color:
                    s.status === "active"
                      ? "primary"
                      : s.status === "planned"
                        ? "warning"
                        : "default",
                },
              }))}
          />
        )}
        {item.sprintId && (
          <Link
            href={`/p/${projectKey}/sprint/${item.sprintId}`}
            prefetch={false}
            style={{ textDecoration: "none" }}
          >
            <Typography variant="caption" color="primary">
              {item.sprintName}
            </Typography>
          </Link>
        )}
        <Dropdown
          label={t.item.release}
          value={releaseId ?? ""}
          onChange={(v) => onReleaseChange(v || null)}
          clearable={releaseId !== null}
          sx={{ width: 240 }}
          options={[
            { value: "", label: t.releases.stageNone },
            ...releases.map((r) => ({ value: r.releaseId, label: r.name })),
            // 已挂的 release 已不在 planned(已发布)→ 兜底回显,防选中态丢 label
            ...(releaseId && !releases.some((r) => r.releaseId === releaseId)
              ? [{ value: releaseId, label: t.releases.released }]
              : []),
          ]}
        />
        <Dropdown
          label={t.item.type}
          value={type}
          onChange={onTypeChange}
          disabled={saving}
          sx={{ width: 240 }}
          options={
            // YPJ-177:动态定义(name 显示);历史值不在定义内时兜底回显
            [
              ...typeOptions.map((tp) => ({
                value: tp.typeKey,
                label: tp.name,
              })),
              ...(type && !typeOptions.some((tp) => tp.typeKey === type)
                ? [{ value: type, label: type }]
                : []),
            ]
          }
        />
      </Stack>

      {milestones.length > 0 && (
        <Stack
          direction="row"
          spacing={0.5}
          alignItems="center"
          flexWrap="wrap"
          useFlexGap
          sx={{ mt: 2 }}
        >
          <Typography variant="caption" color="text.secondary">
            {t.item.milestones}
          </Typography>
          {milestones.map((ms) => (
            <Chip
              key={ms.milestoneId}
              data-testid="item-milestone-chip"
              label={ms.name}
              size="small"
              color={
                item?.milestoneIds?.includes(ms.milestoneId)
                  ? "primary"
                  : "default"
              }
              variant={
                item?.milestoneIds?.includes(ms.milestoneId)
                  ? "filled"
                  : "outlined"
              }
              onClick={() => onToggleMilestone(ms.milestoneId)}
            />
          ))}
        </Stack>
      )}

      {sprintHint && (
        <Typography variant="body2" color="success.main" sx={{ mt: 1 }}>
          {sprintHint}
        </Typography>
      )}

      {/* 信号区(可行性 + 期限/阻塞派生) */}
      <Typography variant="caption" color="text.secondary" sx={{ mt: 3 }}>
        {t.sidebar.signals}
      </Typography>
      <Stack spacing={1} alignItems="flex-start" sx={{ mt: 0.5 }}>
        {feasibility && <SignalChip signal={feasibility.signal} />}
        {item.overdue && <Chip size="small" color="error" label="已超期" />}
        {item.dueSoon && !item.overdue && (
          <Chip size="small" color="warning" label="临期(3 天内)" />
        )}
        {item.blocked && <BlockedChip />}
      </Stack>

      {/* 标签(YPJ-320/spec 0197):主题标记,不进引擎 */}
      <LabelsSection
        labels={item.labels ?? []}
        vocab={labelVocab}
        onSave={onSaveLabels}
      />

      {/* 依赖摘要(spec 0280/YPJ-425):只读计数,列表本体留 tab */}
      <Box sx={{ mt: 2 }}>
        <Typography variant="caption" color="text.secondary">
          {t.sidebar.dependencies}
        </Typography>
        <Box>
          <Button size="small" sx={{ px: 0 }} onClick={onGoDependencies}>
            {depCount === null
              ? "—"
              : t.sidebar.depSummary(depCount, depBlockedCount ?? 0)}
          </Button>
        </Box>
      </Box>

      {/* 关联(spec 0278/YPJ-389):纯阅览关系,与父子/依赖正交 */}
      <RelationsSection projectKey={projectKey} itemId={itemId} />

      {/* 生命周期(YPJ-132 派生) */}
      <Typography variant="caption" color="text.secondary" sx={{ mt: 2 }}>
        创建
      </Typography>
      <Typography variant="body2">
        {item.createdAt
          ? new Date(item.createdAt).toLocaleString("zh-CN")
          : "—"}
      </Typography>
      <Typography variant="caption" color="text.secondary" sx={{ mt: 1 }}>
        实际开始
      </Typography>
      <Typography variant="body2">
        {item.startedAt
          ? new Date(item.startedAt).toLocaleString("zh-CN")
          : "—"}
      </Typography>
      <Typography variant="caption" color="text.secondary" sx={{ mt: 1 }}>
        实际完成
      </Typography>
      <Typography variant="body2">
        {item.completedAt
          ? new Date(item.completedAt).toLocaleString("zh-CN")
          : "—"}
      </Typography>

      {/* 工时汇总(只读;录入全在工时 tab) */}
      <Typography variant="caption" color="text.secondary" sx={{ mt: 2 }}>
        {t.time.section}
      </Typography>
      <Stack direction="row" spacing={1} alignItems="center" sx={{ mt: 0.5 }}>
        <Typography variant="body2">
          {timeLog
            ? `${t.time.human} ${t.time.fmt(timeLog.humanMinutes)} · ${t.time.branchSpan} ${t.time.fmt(timeLog.branchSpanMinutes)}`
            : "—"}
        </Typography>
        {runningEntry && timeLog && (
          <Chip
            size="small"
            color="warning"
            label={`${t.time.running} ${t.time.fmt(
              timeLog.entries.find((e) => e.endedAt === null)!.minutes,
            )}`}
          />
        )}
      </Stack>
      <Button
        size="small"
        sx={{ alignSelf: "flex-start", mt: 0.5 }}
        onClick={onGoTimelog}
      >
        {t.sidebar.timelogDetail}
      </Button>
    </Box>
  );
}
