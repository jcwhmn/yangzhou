import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { TimeLogTab } from "./TimeLogTab";
import type { SuggestedEntry, TimeEntry } from "../types";

/** spec 0223 TL1–TL6:计时/补录/建议(回调与条件渲染)。 */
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

const suggestion = (over: Partial<SuggestedEntry> = {}): SuggestedEntry => ({
  repo: "owner/name",
  ref: "feature/x",
  commitCount: 3,
  startedAt: "2026-11-20T09:00:00",
  endedAt: "2026-11-20T12:00:00",
  note: "",
  ...over,
});

type Props = Parameters<typeof TimeLogTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    timeLog: null,
    manualMinutes: "",
    manualNote: "",
    onManualMinutesChange: vi.fn(),
    onManualNoteChange: vi.fn(),
    suggestions: null,
    suggestionsBusy: false,
    onStartTimer: vi.fn(),
    onStopTimer: vi.fn(),
    onAddManual: vi.fn(),
    onLoadSuggestions: vi.fn(),
    onLogSuggestion: vi.fn(),
    onUpdateEntry: vi.fn(),
    onDeleteEntry: vi.fn(),
    statusType: "ACTIVE",
    onActivateAndStart: vi.fn(),
    ...over,
  };
  const r = render(<TimeLogTab {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<TimeLogTab {...props} {...n} />),
  };
}

describe("TimeLogTab", () => {
  it("TL1:无记录——开始计时可用、补录禁用、无合计", () => {
    const { props } = setup();
    fireEvent.click(screen.getByRole("button", { name: t.time.start }));
    expect(props.onStartTimer).toHaveBeenCalledTimes(1);
    expect(
      screen
        .getByRole("button", { name: t.time.addManual })
        .hasAttribute("disabled"),
    ).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: t.time.suggest }));
    expect(props.onLoadSuggestions).toHaveBeenCalledTimes(1);
  });

  it("TL2:两条已结束记录——合计/成员/备注/时长", () => {
    setup({
      timeLog: {
        entries: [
          entry(),
          entry({
            timeEntryId: "te2",
            member: "乙",
            minutes: 45,
            note: "调样式",
          }),
        ],
        totalMinutes: 75,
        humanMinutes: 75,
        branchSpanMinutes: 0,
      },
    });
    expect(screen.getByText("1h 15m")).toBeTruthy();
    expect(screen.getByText(/甲 · /)).toBeTruthy();
    expect(screen.getByText("调样式")).toBeTruthy();
    expect(screen.queryAllByText(t.time.stop)).toHaveLength(0);
  });

  it("TL3:运行中——计时中 chip、顶部与行内停止、无开始", () => {
    const { props } = setup({
      timeLog: {
        entries: [entry({ endedAt: null, minutes: 12 })],
        totalMinutes: 12,
        humanMinutes: 12,
        branchSpanMinutes: 0,
      },
    });
    expect(screen.getByText(`${t.time.running} 12m`)).toBeTruthy();
    expect(screen.queryByRole("button", { name: t.time.start })).toBeNull();
    const stops = screen.getAllByRole("button", { name: t.time.stop });
    expect(stops).toHaveLength(2); // 顶部 + 行内
    fireEvent.click(stops[0]);
    expect(props.onStopTimer).toHaveBeenCalledWith("te1");
  });

  it("TL4:补录——空分钟禁用、填值回调、两输入透传", () => {
    const { props, rerender } = setup({
      manualMinutes: "45",
      manualNote: "复盘",
    });
    const add = screen.getByRole("button", { name: t.time.addManual });
    fireEvent.click(add);
    expect(props.onAddManual).toHaveBeenCalledTimes(1);

    const minutes = screen.getByLabelText(t.time.minutesLabel);
    const note = screen.getByLabelText(t.time.noteLabel);
    fireEvent.change(minutes, { target: { value: "90" } });
    fireEvent.change(note, { target: { value: "改" } });
    expect(props.onManualMinutesChange).toHaveBeenCalledWith("90");
    expect(props.onManualNoteChange).toHaveBeenCalledWith("改");

    rerender({ manualMinutes: "" });
    expect(
      screen
        .getByRole("button", { name: t.time.addManual })
        .hasAttribute("disabled"),
    ).toBe(true);
  });

  it("TL5:建议空态与忙碌禁用", () => {
    const { rerender } = setup({ suggestions: [] });
    expect(screen.getByText(t.time.suggestEmpty)).toBeTruthy();

    rerender({ suggestions: [suggestion()], suggestionsBusy: true });
    expect(
      screen
        .getByRole("button", { name: t.time.suggest })
        .hasAttribute("disabled"),
    ).toBe(true);
    expect(
      screen
        .getByRole("button", { name: t.time.logSuggestion })
        .hasAttribute("disabled"),
    ).toBe(true);
  });

  it("TL6:建议行——ref/commit 数、落账回调", () => {
    const { props } = setup({ suggestions: [suggestion()] });
    expect(screen.getByText(/feature\/x · 3 commits ·/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: t.time.logSuggestion }));
    expect(props.onLogSuggestion).toHaveBeenCalledWith(suggestion());
  });

  // YPJ-396:计时只允许 In Progress 票——非 ACTIVE 先弹确认
  it("TL7:ACTIVE 票点开始计时——直接回调不弹窗", () => {
    const { props } = setup({ statusType: "ACTIVE" });
    fireEvent.click(screen.getByRole("button", { name: t.time.start }));
    expect(props.onStartTimer).toHaveBeenCalledTimes(1);
    expect(props.onActivateAndStart).not.toHaveBeenCalled();
    expect(screen.queryByText(t.time.needActiveStart)).toBeNull();
  });

  it("TL8:To Do 票点开始计时——弹窗;取消零回调", () => {
    const { props } = setup({ statusType: "START" });
    fireEvent.click(screen.getByRole("button", { name: t.time.start }));
    expect(screen.getByText(t.time.needActiveStart)).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.time.needActiveCancel }),
    );
    expect(props.onStartTimer).not.toHaveBeenCalled();
    expect(props.onActivateAndStart).not.toHaveBeenCalled();
  });

  it("TL9:Done 票——弹窗文案为回退;确认走 onActivateAndStart 而非直接计时", () => {
    const { props } = setup({ statusType: "FINAL" });
    fireEvent.click(screen.getByRole("button", { name: t.time.start }));
    expect(screen.getByText(t.time.needActiveDone)).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.time.needActiveConfirm }),
    );
    expect(props.onActivateAndStart).toHaveBeenCalledTimes(1);
    expect(props.onStartTimer).not.toHaveBeenCalled();
  });

  it("TL10:statusType 未知(undefined)——放行直接计时(防御)", () => {
    const { props } = setup({ statusType: undefined });
    fireEvent.click(screen.getByRole("button", { name: t.time.start }));
    expect(props.onStartTimer).toHaveBeenCalledTimes(1);
    expect(screen.queryByText(t.time.needActiveStart)).toBeNull();
  });

  // YPJ-272:来源徽标/确认/修正/删除/争议(spec 0255 §2)
  it("TL11:来源徽标——auto 显示自动、manual 显示手动", () => {
    setup({
      timeLog: {
        entries: [entry({ source: "auto" }), entry({ timeEntryId: "te2" })],
        totalMinutes: 60,
        humanMinutes: 30,
        branchSpanMinutes: 30,
      },
    });
    expect(screen.getByText(t.time.sourceAuto)).toBeTruthy();
    expect(screen.getByText(t.time.sourceManual)).toBeTruthy();
  });

  it("TL12:确认只在 auto 行;点击回调 confirm:true", () => {
    const { props } = setup({
      timeLog: {
        entries: [entry({ source: "auto" }), entry({ timeEntryId: "te2" })],
        totalMinutes: 60,
        humanMinutes: 30,
        branchSpanMinutes: 30,
      },
    });
    const confirms = screen.getAllByRole("button", { name: t.time.confirm });
    expect(confirms).toHaveLength(1);
    fireEvent.click(confirms[0]);
    expect(props.onUpdateEntry).toHaveBeenCalledWith("te1", {
      confirm: true,
    });
  });

  it("TL13:修正——预填分钟/备注,保存回调参数正确", () => {
    const { props } = setup({
      timeLog: {
        entries: [entry({ note: "评审" })],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      },
    });
    fireEvent.click(screen.getByRole("button", { name: t.time.edit }));
    // 页面有两个"分钟"输入(补录在人时卡片在前,行内编辑在后),取行内那个
    const minutes = screen.getAllByLabelText(t.time.minutesLabel)[1];
    expect((minutes as HTMLInputElement).value).toBe("30");
    fireEvent.change(minutes, { target: { value: "45" } });
    fireEvent.click(screen.getByRole("button", { name: t.time.save }));
    expect(props.onUpdateEntry).toHaveBeenCalledWith("te1", {
      minutes: 45,
      note: "评审",
    });
  });

  it("TL14:修正非法分钟(0)——就地报错不回调", () => {
    const { props } = setup({
      timeLog: {
        entries: [entry()],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      },
    });
    fireEvent.click(screen.getByRole("button", { name: t.time.edit }));
    fireEvent.change(screen.getAllByLabelText(t.time.minutesLabel)[1], {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.time.save }));
    expect(screen.getByText(t.time.minsInvalid)).toBeTruthy();
    expect(props.onUpdateEntry).not.toHaveBeenCalled();
  });

  it("TL15:删除——弹窗取消零回调,确认回调 onDeleteEntry", async () => {
    const { props } = setup({
      timeLog: {
        entries: [entry()],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      },
    });
    const dialogBtn = (name: string) =>
      within(screen.getByRole("dialog")).getByRole("button", { name });
    fireEvent.click(screen.getByRole("button", { name: t.time.delete }));
    expect(screen.getByText(t.time.deleteTitle)).toBeTruthy();
    fireEvent.click(dialogBtn(t.time.cancel));
    expect(props.onDeleteEntry).not.toHaveBeenCalled();
    await waitFor(() =>
      expect(screen.queryByText(t.time.deleteTitle)).toBeNull(),
    );
    fireEvent.click(screen.getByRole("button", { name: t.time.delete }));
    fireEvent.click(dialogBtn(t.time.delete));
    expect(props.onDeleteEntry).toHaveBeenCalledWith("te1");
  });

  it("TL16:争议——重叠 auto 行徽标与说明文字", () => {
    const entries = [
      entry({ source: "auto" }),
      entry({
        timeEntryId: "te2",
        startedAt: "2026-11-20T10:15:00",
        endedAt: "2026-11-20T11:15:00",
      }),
    ];
    setup({
      timeLog: {
        entries,
        totalMinutes: 90,
        humanMinutes: 60,
        branchSpanMinutes: 30,
      },
    });
    expect(screen.getByText(t.time.disputed)).toBeTruthy();
    expect(screen.getByText(`ⓘ ${t.time.disputedTip}`)).toBeTruthy();
  });

  it("TL17:running 行——只有停止,无确认/修正/删除", () => {
    setup({
      timeLog: {
        entries: [entry({ endedAt: null })],
        totalMinutes: 12,
        humanMinutes: 12,
        branchSpanMinutes: 0,
      },
    });
    expect(screen.queryByRole("button", { name: t.time.confirm })).toBeNull();
    expect(screen.queryByRole("button", { name: t.time.edit })).toBeNull();
    expect(screen.queryByRole("button", { name: t.time.delete })).toBeNull();
  });

  // YPJ-661(spec 0423):三口径分列 + 阶段历时 + 局部失败
  it("TL18:三口径分列——人时/分支跨度各自显示,不出现混合合计", () => {
    setup({
      timeLog: {
        entries: [
          entry({ minutes: 30 }),
          entry({
            timeEntryId: "te2",
            source: "auto",
            minutes: 120,
            startedAt: "2026-11-20T12:00:00",
            endedAt: "2026-11-20T14:00:00",
          }),
        ],
        totalMinutes: 150,
        humanMinutes: 30,
        branchSpanMinutes: 120,
      },
    });
    expect(screen.getByText(t.time.human)).toBeTruthy();
    expect(screen.getByText(t.time.branchSpan)).toBeTruthy();
    expect(screen.getByText(t.time.phaseDuration)).toBeTruthy();
    expect(screen.getAllByText("30m").length).toBeGreaterThan(0);
    expect(screen.getAllByText("2h 0m").length).toBeGreaterThan(0);
    expect(screen.queryByText("2h 30m")).toBeNull();
  });

  it("TL19:阶段历时——总时长/当前开放段/按状态小表", () => {
    setup({
      phaseDurations: {
        itemId: "I1",
        asOf: "2026-12-27T10:00:00Z",
        totalSeconds: 8100,
        phases: [
          {
            statusId: "s1",
            statusName: "To Do",
            statusType: "START",
            enteredAt: "2026-12-27T07:00:00Z",
            exitedAt: "2026-12-27T08:00:00Z",
            durationSeconds: 3600,
            ongoing: false,
          },
          {
            statusId: "s2",
            statusName: "QA",
            statusType: "ACTIVE",
            enteredAt: "2026-12-27T08:00:00Z",
            exitedAt: null,
            durationSeconds: 4500,
            ongoing: true,
          },
        ],
        byStatus: [
          {
            statusId: "s1",
            statusName: "To Do",
            statusType: "START",
            totalSeconds: 3600,
            visitCount: 1,
            openCount: 0,
            avgSeconds: 3600,
          },
          {
            statusId: "s2",
            statusName: "QA",
            statusType: "ACTIVE",
            totalSeconds: 4500,
            visitCount: 2,
            openCount: 1,
            avgSeconds: 2250,
          },
        ],
      },
    });
    expect(screen.getByText("2h 15m")).toBeTruthy();
    expect(screen.getByText(/当前 QA 1h 15m/)).toBeTruthy();
    expect(screen.getByText(/QA 1h 15m · 2 次数/)).toBeTruthy();
  });

  it("TL20:阶段加载失败——局部提示,人时/分支跨度仍显示", () => {
    setup({
      timeLog: {
        entries: [entry()],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      },
      phaseError: true,
    });
    expect(screen.getByText(t.time.phaseFailure)).toBeTruthy();
    expect(screen.getAllByText("30m").length).toBeGreaterThan(0);
    expect(screen.getByText(t.time.human)).toBeTruthy();
  });
});
