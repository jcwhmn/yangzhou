import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { NominationSection } from "./NominationSection";
import type { RoleLite } from "../types";

const MEMBERS = [
  { memberId: "m1", displayName: "老二" },
  { memberId: "m2", displayName: "老三" },
];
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

type Props = Parameters<typeof NominationSection>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    nominations: NOMINATIONS,
    roles: ROLES,
    members: MEMBERS,
    hasAssignee: false,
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

  it("提名表单:选成员/角色/落位后发送 payload;已有主时 owner 带 replace", async () => {
    const props = setup({ hasAssignee: true });
    fireEvent.click(screen.getAllByRole("button", { name: "提名" })[0]);
    pick("被提名人", "老三");
    pick("角色", "QA");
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

  it("缺成员/角色不发", async () => {
    const props = setup({ nominations: [] });
    fireEvent.click(screen.getAllByRole("button", { name: "提名" })[0]);
    fireEvent.click(screen.getByRole("button", { name: "发送提名" }));
    expect(props.onNominate).not.toHaveBeenCalled();
  });
});
