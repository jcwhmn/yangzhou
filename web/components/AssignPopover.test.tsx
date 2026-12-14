import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ApiError } from "@/lib/api";
import { t } from "@/lib/texts";
import { AssignPopover, hasUnmet, type AssignCandidate } from "./AssignPopover";

vi.mock("@/lib/api", () => ({
  api: vi.fn(),
  ApiError: class ApiError extends Error {
    constructor(
      public status: number,
      message: string,
    ) {
      super(message);
    }
  },
}));
vi.mock("next/navigation", () => ({ usePathname: () => "/p/CHE/board" }));
const apiMock = vi.mocked(api);

const ME = { memberId: "me1", displayName: "我", admin: false };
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

function stubApi({
  cands = [CAND()] as AssignCandidate[] | null,
  projectMembers = [{ memberId: "me1", role: "lead", admin: false }],
} = {}) {
  apiMock.mockImplementation(((url: string) => {
    if (url === "/api/items/i1/candidates")
      return cands === null
        ? Promise.reject(new Error("x"))
        : Promise.resolve(cands);
    if (url === "/api/members/me") return Promise.resolve(ME);
    if (url === "/api/projects/CHE/members")
      return Promise.resolve(projectMembers);
    if (url === "/api/items/i1/assignee") return Promise.resolve({});
    throw new Error(
      "unexpected url " + JSON.stringify(url) + "\n" + new Error().stack,
    );
  }) as typeof api);
}

afterEach(() => apiMock.mockReset());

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
  const openP = async () => {
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: t.assign.assignToMe }),
      ).toBeTruthy(),
    );
  };
  return { onChanged, parentClick, trigger, openP };
}

const assignCalls = () =>
  apiMock.mock.calls.filter(([u]) => u === "/api/items/i1/assignee");

describe("AssignPopover", () => {
  it("P1:点触发位 → 加载态 + 候选请求一次;事件不冒泡不默认", async () => {
    stubApi();
    const { trigger, parentClick } = setup();
    expect(fireEvent.click(trigger())).toBe(false);
    expect(parentClick).not.toHaveBeenCalled();
    expect(screen.getByText(t.assign.whoTitle)).toBeTruthy();
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
  });

  it("P2:候选行渲染 rank/名字/虚拟后缀/差距 chip/判定行", async () => {
    stubApi({
      cands: [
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
      ],
    });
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
    stubApi({
      cands: [CAND(), CAND({ rank: 2, memberId: "m9", displayName: "丙" })],
    });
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
    stubApi();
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
    stubApi({ cands: [] });
    const { trigger } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getByText(t.assign.noCandidates)).toBeTruthy(),
    );
    expect(screen.queryAllByTestId("cand-row")).toHaveLength(0);
  });

  it("P6:未足项候选 → 先确认 Dialog,确认后才 PUT 并回调", async () => {
    stubApi({
      cands: [
        CAND({
          missingCount: 1,
          signal: "RED",
          verdicts: [{ kind: "missing", attribute: "React" }],
        }),
      ],
    });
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
      {
        method: "PUT",
        body: JSON.stringify({ assigneeItemId: "m1", force: false }),
      },
    ]);
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("P7:满足候选 → 直接 PUT,不弹确认", async () => {
    stubApi();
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
    stubApi();
    const { trigger, onChanged } = setup({ assignee: "甲" });
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assignDialog.clear }));
    await waitFor(() => expect(assignCalls()).toHaveLength(1));
    expect(assignCalls()[0][1]).toMatchObject({
      body: JSON.stringify({ assigneeItemId: null, force: false }),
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

  it("P10(spec 0291):分配给我置顶 → PUT 自己;他人列表排除自己", async () => {
    stubApi({ cands: [CAND(), CAND({ memberId: "me1", displayName: "我" })] });
    const { trigger, onChanged } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getAllByTestId("cand-row")).toHaveLength(1),
    );
    expect(screen.getByTestId("cand-row").textContent).not.toContain("我");
    fireEvent.click(screen.getByRole("button", { name: t.assign.assignToMe }));
    await waitFor(() => expect(assignCalls()).toHaveLength(1));
    expect(assignCalls()[0][1]).toMatchObject({
      body: JSON.stringify({ assigneeItemId: "me1", force: false }),
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("P11(spec 0291):非 lead → 他人区置灰无指派按钮 + leadOnly 文案", async () => {
    stubApi({
      projectMembers: [{ memberId: "me1", role: "member", admin: false }],
    });
    const { trigger } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(screen.getByTestId("cand-row-disabled")).toBeTruthy(),
    );
    expect(screen.getByText(t.assign.leadOnly)).toBeTruthy();
    expect(
      screen.queryByRole("button", { name: t.assign.assignBtn }),
    ).toBeNull();
    expect(screen.queryAllByTestId("cand-row")).toHaveLength(0);
  });

  it("P12(spec 0291):认领撞 409 → 冲突弹层;非 lead 无仍要改派", async () => {
    apiMock.mockImplementation(((url: string) => {
      if (url === "/api/items/i1/assignee")
        return Promise.reject(new ApiError(409, "已被 小王 认领"));
      if (url === "/api/items/i1/candidates") return Promise.resolve([CAND()]);
      if (url === "/api/members/me") return Promise.resolve(ME);
      if (url === "/api/projects/CHE/members")
        return Promise.resolve([
          { memberId: "me1", role: "member", admin: false },
        ]);
      throw new Error("unexpected url " + url);
    }) as typeof api);
    const { trigger, onChanged } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: t.assign.assignToMe }),
      ).toBeTruthy(),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assign.assignToMe }));
    await waitFor(() =>
      expect(screen.getByText(t.assign.conflictTitle)).toBeTruthy(),
    );
    expect(screen.getByText("已被 小王 认领")).toBeTruthy();
    expect(
      screen.queryByRole("button", { name: t.assign.reassignAnyway }),
    ).toBeNull();
    expect(onChanged).toHaveBeenCalled();
  });

  it("P13(spec 0291):lead 撞 409 → 仍要改派带 force=true", async () => {
    let putCount = 0;
    apiMock.mockImplementation(((url: string) => {
      if (url === "/api/items/i1/assignee") {
        putCount += 1;
        if (putCount === 1)
          return Promise.reject(new ApiError(409, "已被 小王 认领"));
        return Promise.resolve({});
      }
      if (url === "/api/items/i1/candidates") return Promise.resolve([CAND()]);
      if (url === "/api/members/me") return Promise.resolve(ME);
      if (url === "/api/projects/CHE/members")
        return Promise.resolve([
          { memberId: "me1", role: "lead", admin: false },
        ]);
      throw new Error("unexpected url " + url);
    }) as typeof api);
    const { trigger } = setup();
    fireEvent.click(trigger());
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: t.assign.assignToMe }),
      ).toBeTruthy(),
    );
    fireEvent.click(screen.getByRole("button", { name: t.assign.assignToMe }));
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: t.assign.reassignAnyway }),
      ).toBeTruthy(),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.assign.reassignAnyway }),
    );
    await waitFor(() => expect(assignCalls()).toHaveLength(2));
    expect(assignCalls()[1][1]).toMatchObject({
      body: JSON.stringify({ assigneeItemId: "me1", force: true }),
    });
  });
});
