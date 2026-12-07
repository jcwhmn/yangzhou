import { fireEvent, render, screen } from "@testing-library/react";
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
});
