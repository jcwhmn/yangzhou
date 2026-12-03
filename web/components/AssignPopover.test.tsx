import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { AssignPopover, hasUnmet, type AssignCandidate } from "./AssignPopover";

/** spec 0221 P1–P9:指派弹层(候选加载/当前标注/未足项确认/指派与取消)。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const CAND = (over: Partial<AssignCandidate> = {}): AssignCandidate => ({
  rank: 1,
  memberId: "m1",
  displayName: "甲",
  virtual: false,
  signal: "GREEN",
  missingCount: 0,
  totalDelta: 0,
  verdicts: [{ kind: "satisfied", attribute: "Kotlin" }],
  ...over,
});

beforeEach(() => apiMock.mockReset());

function setup({ assignee = null as string | null, onChanged = vi.fn() } = {}) {
  const parentClick = vi.fn();
  const { container } = render(
    <div onClick={parentClick}>
      <AssignPopover itemId="i1" assignee={assignee} onChanged={onChanged}>
        {(open) => (
          <button type="button" onClick={open}>
            打开
          </button>
        )}
      </AssignPopover>
    </div>,
  );
  const trigger = () => container.querySelector("button") as HTMLButtonElement;
  return { onChanged, parentClick, trigger };
}

const assignCalls = () =>
  apiMock.mock.calls.filter(([u]) => u === "/api/items/i1/assignee");

describe("AssignPopover", () => {
  it("P1:点触发位 → 加载态 + 候选请求一次;事件不冒泡不默认", async () => {
    apiMock.mockResolvedValue([CAND()]);
    const { trigger, parentClick } = setup();
    expect(fireEvent.click(trigger())).toBe(false); // preventDefault
    expect(parentClick).not.toHaveBeenCalled(); // stopPropagation
    expect(screen.getByText(t.assign.whoTitle)).toBeTruthy();
    expect(screen.getByText(t.assign.loading)).toBeTruthy();
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    expect(apiMock).toHaveBeenCalledWith("/api/items/i1/candidates");
  });

  it("P2:候选行渲染 rank/名字/虚拟后缀/差距 chip/判定行", async () => {
    apiMock.mockResolvedValue([
      CAND(),
      CAND({
        rank: 2,
        memberId: "m2",
        displayName: "乙",
        virtual: true,
        signal: "RED",
        missingCount: 1,
        totalDelta: 1,
        verdicts: [
          { kind: "missing", attribute: "React" },
          {
            kind: "gap",
            attribute: "Kotlin",
            delta: 1,
            required: 3,
            actual: 2,
          },
        ],
      }),
    ]);
    const { trigger } = setup({ assignee: null });
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(2),
    );
    const rows = screen.getAllByTestId("cand-row");
    expect(rows[0].textContent).toContain("#1");
    expect(rows[1].textContent).toContain("乙" + t.assign.virtualSuffix);
    expect(rows[1].textContent).toContain(t.assign.gapSummary(1, 1));
    expect(rows[1].textContent).toContain(t.verdicts.missing("React"));
    expect(rows[1].textContent).toContain(t.verdicts.gap("Kotlin", 1, 3, 2));
  });

  it("P3:当前负责人(按显示名匹配)标「当前」并给出取消指派", async () => {
    apiMock.mockResolvedValue([
      CAND(),
      CAND({ rank: 2, memberId: "m9", displayName: "丙" }),
    ]);
    const { trigger } = setup({ assignee: "甲" });
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(2),
    );
    const rows = screen.getAllByTestId("cand-row");
    expect(rows[0].textContent).toContain(t.assign.current);
    expect(rows[1].textContent).not.toContain(t.assign.current);
    expect(
      screen.getByRole("button", { name: t.assignDialog.clear }),
    ).toBeTruthy();
  });

  it("P4:无负责人时无「当前」也无取消指派", async () => {
    apiMock.mockResolvedValue([CAND()]);
    const { trigger } = setup({ assignee: null });
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    expect(screen.queryByText(t.assign.current)).toBeNull();
    expect(
      screen.queryByRole("button", { name: t.assignDialog.clear }),
    ).toBeNull();
  });

  it("P5:候选为空 → 空态文案", async () => {
    apiMock.mockResolvedValue([]);
    const { trigger } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getByText(t.assign.noCandidates)).toBeTruthy(),
    );
    expect(screen.queryAllByTestId("cand-row")).toHaveLength(0);
  });

  it("P6:未足项候选 → 先确认 Dialog,确认后才 PUT 并回调", async () => {
    apiMock.mockResolvedValue([
      CAND({
        missingCount: 1,
        signal: "RED",
        verdicts: [{ kind: "missing", attribute: "React" }],
      }),
    ]);
    const { trigger, onChanged } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assign.assignBtn }));
    expect(screen.getByText(t.assign.confirmTitle)).toBeTruthy();
    expect(assignCalls()).toHaveLength(0);
    fireEvent.click(
      screen.getByRole("button", { name: t.assign.confirmAnyway }),
    );
    await waitFor(() => expect(assignCalls()).toHaveLength(1));
    expect(assignCalls()[0]).toMatchObject([
      "/api/items/i1/assignee",
      { method: "PUT", body: JSON.stringify({ assigneeItemId: "m1" }) },
    ]);
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("P7:满足候选 → 直接 PUT,不弹确认", async () => {
    apiMock.mockResolvedValue([CAND()]);
    const { trigger, onChanged } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assign.assignBtn }));
    expect(screen.queryByText(t.assign.confirmTitle)).toBeNull();
    await waitFor(() => expect(assignCalls()).toHaveLength(1));
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("P8:取消指派 → PUT assigneeItemId=null", async () => {
    apiMock.mockResolvedValue([CAND()]);
    const { trigger, onChanged } = setup({ assignee: "甲" });
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assignDialog.clear }));
    await waitFor(() => expect(assignCalls()).toHaveLength(1));
    expect(assignCalls()[0][1]).toMatchObject({
      body: JSON.stringify({ assigneeItemId: null }),
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("P9:hasUnmet 判定(缺门 / gap / missing / unrated 才算)", () => {
    expect(hasUnmet({ missingCount: 1, verdicts: [] })).toBe(true);
    expect(
      hasUnmet({
        missingCount: 0,
        verdicts: [{ kind: "gap", attribute: "A", delta: 1 }],
      }),
    ).toBe(true);
    expect(
      hasUnmet({
        missingCount: 0,
        verdicts: [{ kind: "missing", attribute: "A" }],
      }),
    ).toBe(true);
    expect(
      hasUnmet({
        missingCount: 0,
        verdicts: [{ kind: "unrated", attribute: "A", required: 2 }],
      }),
    ).toBe(true);
    expect(
      hasUnmet({
        missingCount: 0,
        verdicts: [
          { kind: "satisfied", attribute: "A" },
          { kind: "surplus", attribute: "B" },
        ],
      }),
    ).toBe(false);
  });
});
