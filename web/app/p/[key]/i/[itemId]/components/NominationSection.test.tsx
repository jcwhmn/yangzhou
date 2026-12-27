import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { NominationSection } from "./NominationSection";
import type { NomineeRow, RoleLite } from "../types";

const ROLES: RoleLite[] = [
  { roleId: "r1", key: "developer" },
  { roleId: "r2", key: "qa" },
];
const NOMINATIONS = [
  {
    nominationId: "n1",
    nomineeId: "m1",
    nomineeName: "老二",
    roleKey: "qa",
    target: "participant",
    status: "pending",
  },
];

function nominee(over: Partial<NomineeRow> & { memberId: string }): NomineeRow {
  return {
    rank: 1,
    displayName: "老二",
    virtual: false,
    signal: "GREEN",
    missingCount: 0,
    totalDelta: 0,
    wipCount: 0,
    wipWarning: false,
    alreadyNominated: false,
    ...over,
  };
}

const NOMINEES: NomineeRow[] = [
  nominee({ memberId: "m1", rank: 1, displayName: "老二" }),
  nominee({
    memberId: "m2",
    rank: 2,
    displayName: "老三",
    missingCount: 1,
    totalDelta: 2,
    wipCount: 3,
    wipWarning: true,
  }),
];

type Props = Parameters<typeof NominationSection>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    nominations: NOMINATIONS,
    roles: ROLES,
    hasAssignee: false,
    onLoadNominees: vi.fn(async () => NOMINEES),
    onNominate: vi.fn(async () => {}),
    onWithdraw: vi.fn(async () => {}),
    ...over,
  };
  render(<NominationSection {...props} />);
  return props;
}

function pick(ariaLabel: string, option: string, index = 0) {
  const combo = screen.getAllByRole("combobox", { name: ariaLabel })[index];
  fireEvent.click(combo);
  fireEvent.click(screen.getByRole("option", { name: option }));
}

function openForm() {
  fireEvent.click(screen.getAllByRole("button", { name: "提名" })[0]);
}

describe("NominationSection", () => {
  it("pending 列表显示等待回复;撤回回调带提名 id", async () => {
    const props = setup();
    expect(screen.getByText("等待 老二 回复 · QA")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "撤回" }));
    await waitFor(() => expect(props.onWithdraw).toHaveBeenCalledWith("n1"));
  });

  it("空列表显示暂无提名", () => {
    setup({ nominations: [] });
    expect(screen.getByText("暂无提名")).toBeTruthy();
  });

  it("先选角色才请求 nominees;点候选只选中不发 POST;发送 payload 带所选候选人", async () => {
    const props = setup({ hasAssignee: true });
    openForm();
    expect(props.onLoadNominees).not.toHaveBeenCalled();
    expect(
      (screen.getByRole("button", { name: "发送提名" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
    pick("角色", "QA");
    await waitFor(() =>
      expect(props.onLoadNominees).toHaveBeenCalledWith("qa"),
    );
    const rows = await screen.findAllByTestId("candidate-row");
    expect(rows[0].textContent).toContain("#1 老二");
    expect(rows[1].textContent).toContain("#2 老三");
    fireEvent.click(rows[1]);
    expect(props.onNominate).not.toHaveBeenCalled();
    pick("落位", "负责人(需 lead)");
    fireEvent.click(screen.getByRole("button", { name: "发送提名" }));
    await waitFor(() =>
      expect(props.onNominate).toHaveBeenCalledWith({
        nomineeMemberId: "m2",
        roleKey: "qa",
        target: "owner",
        replace: true,
        message: "",
      }),
    );
  });

  it("未选角色不下发请求也不发送", () => {
    const props = setup({ nominations: [] });
    openForm();
    fireEvent.click(screen.getByRole("button", { name: "发送提名" }));
    expect(props.onLoadNominees).not.toHaveBeenCalled();
    expect(props.onNominate).not.toHaveBeenCalled();
  });

  it("渲染 WIP 预警与已提名 disabled 行", async () => {
    setup({
      onLoadNominees: vi.fn(async () => [
        nominee({ memberId: "m1", rank: 1, displayName: "老二" }),
        nominee({
          memberId: "m2",
          rank: 2,
          displayName: "老三",
          wipCount: 3,
          wipWarning: true,
        }),
        nominee({
          memberId: "m3",
          rank: 3,
          displayName: "老四",
          alreadyNominated: true,
        }),
      ]),
    });
    openForm();
    pick("角色", "开发");
    const rows = await screen.findAllByTestId("candidate-row");
    expect(rows[1].textContent).toContain("负载满");
    expect(rows[2].textContent).toContain("已提名");
    expect((rows[2] as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(rows[2]);
    expect(
      (screen.getByRole("button", { name: "发送提名" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
  });

  it("空候选显示暂无候选人", async () => {
    setup({ nominations: [], onLoadNominees: vi.fn(async () => []) });
    openForm();
    pick("角色", "开发");
    await waitFor(() => expect(screen.getByText("暂无候选人")).toBeTruthy());
  });

  it("GET 失败显示错误与重试,恢复后列表出现", async () => {
    const onLoadNominees = vi
      .fn<Props["onLoadNominees"]>()
      .mockRejectedValueOnce(new Error("boom"))
      .mockResolvedValueOnce(NOMINEES);
    setup({ nominations: [], onLoadNominees });
    openForm();
    pick("角色", "开发");
    await waitFor(() => expect(screen.getByText("boom")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "重试" }));
    await waitFor(() =>
      expect(screen.getAllByTestId("candidate-row").length).toBe(2),
    );
    expect(onLoadNominees).toHaveBeenCalledTimes(2);
  });

  it("切换角色清旧选中并丢弃过期响应", async () => {
    let resolveDev: (rows: NomineeRow[]) => void = () => {};
    const onLoadNominees = vi
      .fn<Props["onLoadNominees"]>()
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolveDev = resolve;
          }),
      )
      .mockResolvedValueOnce([
        nominee({ memberId: "m9", displayName: "新人" }),
      ]);
    const props = setup({ nominations: [], onLoadNominees });
    openForm();
    pick("角色", "开发");
    pick("角色", "QA");
    await waitFor(() =>
      expect(screen.getByTestId("candidate-row").textContent).toContain("新人"),
    );
    // 旧 developer 请求晚到,不得覆盖 QA 列表
    resolveDev(NOMINEES);
    await waitFor(() =>
      expect(screen.getByTestId("candidate-row").textContent).toContain("新人"),
    );
    expect(onLoadNominees).toHaveBeenNthCalledWith(1, "developer");
    expect(onLoadNominees).toHaveBeenNthCalledWith(2, "qa");
    expect(
      (screen.getByRole("button", { name: "发送提名" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
    expect(props.onNominate).not.toHaveBeenCalled();
  });
});
