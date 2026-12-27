import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { ItemSidebar } from "./ItemSidebar";
import { makeItem, STATUSES } from "./testUtils";
import type { EstimateScale } from "@/lib/estimate";
import type {
  Feasibility,
  MilestoneLite,
  SprintLite,
  TimeEntry,
} from "../types";

/** spec 0223 SB1–SB10:右栏各条件段(只断条件渲染/文案/回调,不测样式)。 */
const SCALES: EstimateScale[] = [
  { key: "m1", label: "小", value: 1, unit: "hour" },
  { key: "m2", label: "中", value: 2, unit: "day" },
];

const SPRINTS: SprintLite[] = [
  { sprintId: "sp1", name: "V33", status: "active" },
  { sprintId: "sp2", name: "V34", status: "planned" },
  { sprintId: "sp3", name: "V32", status: "completed" },
];

const MILESTONES: MilestoneLite[] = [
  { milestoneId: "ms1", name: "M1", status: "planned" },
  { milestoneId: "ms2", name: "M2", status: "planned" },
];

const feasibility = (over: Partial<Feasibility> = {}): Feasibility => ({
  itemId: "i1",
  number: "YPJ-7",
  title: "示例票",
  signal: "GREEN",
  missingCount: 0,
  totalDelta: 0,
  verdicts: [],
  ...over,
});

const entry = (over: Partial<TimeEntry> = {}): TimeEntry => ({
  timeEntryId: "te1",
  member: "甲",
  startedAt: "2026-11-20T10:00:00",
  endedAt: "2026-11-20T10:30:00",
  minutes: 30,
  note: null,
  source: "manual",
  ...over,
});

type Props = Parameters<typeof ItemSidebar>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    item: makeItem(),
    statuses: STATUSES,
    itemId: "i1",
    onLoad: vi.fn(),
    onMoveStatus: vi.fn(),
    onAssign: vi.fn(),
    onEditCloseReason: vi.fn(),
    labelVocab: [],
    onSaveLabels: vi.fn(async () => {}),
    participants: [],
    roles: [],
    members: [],
    onSaveParticipants: vi.fn(async () => {}),
    nominations: [],
    onLoadNominees: vi.fn(async () => []),
    onNominate: vi.fn(async () => {}),
    onWithdrawNomination: vi.fn(async () => {}),
    depCount: 0,
    depBlockedCount: 0,
    onGoDependencies: vi.fn(),
    startDate: "2026-12-01",
    startTime: "09:00",
    dueDate: "2026-12-05",
    dueTime: "18:00",
    timelineLocked: false,
    container: false,
    onStartDate: vi.fn(),
    onStartTime: vi.fn(),
    onDueDate: vi.fn(),
    onDueTime: vi.fn(),
    priority: "",
    onPriorityChange: vi.fn(),
    sprints: SPRINTS,
    onSprintChange: vi.fn(),
    milestones: MILESTONES,
    onToggleMilestone: vi.fn(),
    releaseId: null,
    releases: [],
    onReleaseChange: vi.fn(),
    type: "task",
    typeOptions: [
      { typeKey: "task", name: "任务", builtin: true },
      { typeKey: "story", name: "故事", builtin: true },
    ],
    onTypeChange: vi.fn(),
    estScales: SCALES,
    estRequired: false,
    estValue: "",
    estUnit: "",
    onEstimateChange: vi.fn(),
    saving: false,
    sprintHint: "",
    feasibility: feasibility(),
    timeLog: {
      entries: [],
      totalMinutes: 0,
      humanMinutes: 0,
      branchSpanMinutes: 0,
    },
    onGoTimelog: vi.fn(),
    ...over,
  };
  const r = render(<ItemSidebar {...props} />);
  const rerender = (next: Partial<Props>) =>
    r.rerender(<ItemSidebar {...props} {...next} />);
  return { props, rerender };
}

describe("ItemSidebar", () => {
  it("SB1:状态下拉显示当前值/全选项,切换回调;负责人 chip", () => {
    const { props } = setup({ item: makeItem({ assignee: "甲" }) });
    const combo = screen.getByRole("combobox", { name: "item 状态" });
    expect((combo as HTMLInputElement).value).toBe("To Do");
    fireEvent.click(combo);
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    expect(options.map((o) => o.textContent?.replace(/\s/g, ""))).toEqual([
      "ToDo",
      "Doing",
      "Done",
    ]);
    fireEvent.click(options[1]);
    expect(props.onMoveStatus).toHaveBeenCalledWith("Doing");
    expect(screen.getByText("👤 甲")).toBeTruthy();
  });

  it("SB2:终态才出关闭理由 chip,点击回调", () => {
    const { props, rerender } = setup({
      item: makeItem({ status: "Done", closeReason: "done" }),
    });
    const chip = screen.getByText(t.closeReason.done);
    fireEvent.click(chip);
    expect(props.onEditCloseReason).toHaveBeenCalledTimes(1);

    rerender({ item: makeItem({ status: "To Do" }) });
    expect(screen.queryByText(t.closeReason.done)).toBeNull();
  });

  it("CN1:终态票 closeNote 含 Markdown——chip 下渲染出语义标题(YPJ-630)", () => {
    setup({
      item: makeItem({
        status: "Done",
        closeReason: "done",
        closeNote: "# 关闭说明\n\n收尾完成",
      }),
    });
    expect(
      screen.getByRole("heading", { level: 1, name: "关闭说明" }),
    ).toBeTruthy();
    expect(screen.getByTestId("close-note-body")).toBeTruthy();
  });

  it("CN2:非终态票 / 终态无 note——不渲染 close-note(YPJ-630)", () => {
    const { rerender } = setup({
      item: makeItem({ status: "To Do", closeNote: "# 不该出现" }),
    });
    expect(screen.queryByTestId("close-note-body")).toBeNull();

    rerender({ item: makeItem({ status: "Done", closeReason: "done" }) });
    expect(screen.queryByTestId("close-note-body")).toBeNull();
  });

  it("SB3:负责人分支——删除清空 / 停用标记 / 未指派", () => {
    const { props, rerender } = setup({
      item: makeItem({ assignee: "甲", assigneeDisabled: true }),
    });
    expect(screen.getByText(t.assign.assigneeDisabled)).toBeTruthy();
    fireEvent.click(
      screen
        .getByTestId("item-sidebar")
        .querySelector(".MuiChip-deleteIcon") as Element,
    );
    expect(props.onAssign).toHaveBeenCalledWith(null);

    rerender({ item: makeItem({ assignee: null }) });
    expect(screen.getByText(t.assign.open)).toBeTruthy();
  });

  it("SB4:timelineLocked 锁四时间框 + 汇总提示,不外发", () => {
    const { props } = setup({ timelineLocked: true });
    expect(screen.getAllByTestId("date-disabled")).toHaveLength(2);
    expect(screen.getByText("已有子项,时间线由子项汇总")).toBeTruthy();
    expect(props.onStartDate).not.toHaveBeenCalled();
  });

  it("SB5:saving 仍锁住右栏时间框;保存按钮已迁主列(spec 0279)", () => {
    const { rerender } = setup({ saving: true });
    // 右栏不再有保存行——主列才有
    expect(screen.queryByRole("button", { name: t.item.save })).toBeNull();
    expect(screen.queryByText(t.item.saved)).toBeNull();
    expect(
      (screen.getAllByRole("textbox") as HTMLInputElement[])
        .filter((el) => el.type === "time")
        .every((el) => el.disabled),
    ).toBe(true);

    rerender({ saving: false });
    expect(
      (screen.getAllByRole("textbox") as HTMLInputElement[])
        .filter((el) => el.type === "time")
        .some((el) => el.disabled),
    ).toBe(false);
  });

  it("SB6:startEmptyHint 仅在开始日期为空时出现", () => {
    const { rerender } = setup({
      startDate: "",
      startEmptyHint: "缺省:当前时间",
    });
    expect(screen.getByText("缺省:当前时间")).toBeTruthy();
    rerender({ startDate: "2026-12-01" });
    expect(screen.queryByText("缺省:当前时间")).toBeNull();
  });

  it("SB7:sprint 已完成项禁用/过滤、release 与 type 历史值兜底", () => {
    const { rerender } = setup({
      item: makeItem({ sprintId: "sp1", sprintName: "V33" }),
    });
    const sprintCombo = screen.getByRole("combobox", {
      name: t.item.sprint,
    }) as HTMLInputElement;
    expect(sprintCombo.value).toBe("V33");
    fireEvent.click(sprintCombo);
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    // 非当前票的已完成 sprint 不入列 → 只剩 active/planned
    expect(options).toHaveLength(2);
    fireEvent.click(options[0]); // 关菜单,避免 aria-hidden

    rerender({ item: makeItem({ sprintId: "sp3", sprintName: "V32" }) });
    fireEvent.click(screen.getByRole("combobox", { name: t.item.sprint }));
    const withCompleted = within(screen.getByRole("listbox")).getAllByRole(
      "option",
    );
    const completed = withCompleted.find((o) => o.textContent?.includes("V32"));
    expect(completed?.getAttribute("aria-disabled")).toBe("true");
    fireEvent.click(withCompleted[0]);

    rerender({
      releaseId: "r2",
      releases: [{ releaseId: "r1", name: "v1" }],
      type: "epic",
    });
    expect(
      (screen.getByLabelText(t.item.release) as HTMLInputElement).value,
    ).toBe(t.releases.released);
    expect((screen.getByLabelText(t.item.type) as HTMLInputElement).value).toBe(
      "epic",
    );
  });

  it("SB8:里程碑段——空不出、有则按 milestoneIds 选中并回调", () => {
    const { props, rerender } = setup({ milestones: [] });
    expect(screen.queryByTestId("item-milestone-chip")).toBeNull();

    rerender({
      milestones: MILESTONES,
      item: makeItem({ milestoneIds: ["ms1"] }),
    });
    const chips = screen.getAllByTestId("item-milestone-chip");
    expect(chips).toHaveLength(2);
    fireEvent.click(chips[1]);
    expect(props.onToggleMilestone).toHaveBeenCalledWith("ms2");
  });

  it("SB9:信号区——可行性/超期/临期互斥/阻塞", () => {
    const { rerender } = setup({
      item: makeItem({ overdue: true, dueSoon: true, blocked: true }),
      feasibility: feasibility({ signal: "RED" }),
    });
    expect(screen.getByText(t.signal.RED)).toBeTruthy();
    expect(screen.getByText("已超期")).toBeTruthy();
    expect(screen.queryByText("临期(3 天内)")).toBeNull();
    expect(screen.getByText("⛔ 被阻塞")).toBeTruthy();

    rerender({ item: makeItem({ overdue: false, dueSoon: true }) });
    expect(screen.getByText("临期(3 天内)")).toBeTruthy();
  });

  it("SB11:依赖摘要行——计数文案/点击跳 tab/加载中破折号(spec 0280)", () => {
    const { props, rerender } = setup({ depCount: 3, depBlockedCount: 1 });
    fireEvent.click(screen.getByRole("button", { name: "依赖 3(⛔1)" }));
    expect(props.onGoDependencies).toHaveBeenCalledTimes(1);

    rerender({ depCount: 3, depBlockedCount: 0 });
    expect(screen.getByRole("button", { name: "依赖 3" })).toBeTruthy();

    rerender({ depCount: null, depBlockedCount: null });
    expect(screen.getByRole("button", { name: "—" })).toBeTruthy();
  });

  it("SB10:工时汇总——0 显示破折号,运行中出 chip,明细入口回调", () => {
    const { props, rerender } = setup({
      timeLog: null,
      item: makeItem({
        labels: ["后端"],
        createdAt: "2026-11-01T09:00:00Z",
        startedAt: "2026-11-02T09:00:00Z",
        completedAt: "2026-11-03T09:00:00Z",
      }),
    });
    expect(screen.getByText("—")).toBeTruthy();
    expect(screen.getByText("后端")).toBeTruthy();

    rerender({
      timeLog: {
        entries: [
          entry({ endedAt: null, minutes: 12, note: "跑测试" }),
          entry({ timeEntryId: "te2", minutes: 30 }),
        ],
        totalMinutes: 42,
        humanMinutes: 42,
        branchSpanMinutes: 0,
      },
    });
    expect(screen.getByText(`人时 42m · 分支跨度 0m`)).toBeTruthy();
    expect(screen.getByText(`${t.time.running} 12m`)).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.timelogDetail }),
    );
    expect(props.onGoTimelog).toHaveBeenCalledTimes(1);
  });
});
