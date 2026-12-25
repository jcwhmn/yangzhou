import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { ParticipantsSection } from "./ParticipantsSection";
import type { Participant, RoleLite } from "../types";

const MEMBERS = [
  { memberId: "m1", displayName: "老二" },
  { memberId: "m2", displayName: "老三" },
];
const ROLES: RoleLite[] = [
  { roleId: "r1", key: "developer" },
  { roleId: "r2", key: "qa" },
  { roleId: "r3", key: "handtester" },
];
const PARTICIPANTS: Participant[] = [
  {
    participantId: "p1",
    memberId: "m1",
    memberName: "老二",
    roleId: "r1",
    roleKey: "developer",
    source: "workflow",
    addedAt: "2026-12-27T09:00:00Z",
  },
];

type Props = Parameters<typeof ParticipantsSection>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    participants: PARTICIPANTS,
    roles: ROLES,
    members: MEMBERS,
    onSave: vi.fn(async () => {}),
    ...over,
  };
  render(<ParticipantsSection {...props} />);
  return props;
}

function pick(ariaLabel: string, option: string, index = 0) {
  const combo = screen.getAllByRole("combobox", { name: ariaLabel })[index];
  fireEvent.click(combo);
  fireEvent.click(screen.getByRole("option", { name: option }));
}

describe("ParticipantsSection", () => {
  it("只读态:角色中文名 + 来源;空列表提示", () => {
    setup();
    expect(screen.getByText("老二 · 开发")).toBeTruthy();
    expect(screen.getByText(t.sidebar.participantSource.workflow)).toBeTruthy();
  });

  it("空列表显示暂无参与人", () => {
    setup({ participants: [] });
    expect(screen.getByText(t.sidebar.participantsEmpty)).toBeTruthy();
  });

  it("编辑态:添加行、选成员/角色、保存 payload;自定义角色回退 key", async () => {
    const props = setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsEdit }),
    );
    // 草稿预置现有参与者
    expect(screen.getByTestId("participant-draft-row")).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantAdd }),
    );
    // 未选全 → 保存拦下
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    expect(screen.getByRole("alert").textContent).toBe(
      t.sidebar.participantIncomplete,
    );
    pick(t.sidebar.participantMember, "老三", 1);
    pick(t.sidebar.participantRole, "handtester", 1);
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    await waitFor(() =>
      expect(props.onSave).toHaveBeenCalledWith([
        { memberId: "m1", roleKey: "developer" },
        { memberId: "m2", roleKey: "handtester" },
      ]),
    );
    // 成功后回只读态
    expect(
      screen.queryByRole("button", { name: t.sidebar.participantsSave }),
    ).toBeNull();
  });

  it("重复参与者与移出", async () => {
    const props = setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsEdit }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantAdd }),
    );
    pick(t.sidebar.participantMember, "老二", 1);
    pick(t.sidebar.participantRole, "开发", 1);
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    expect(screen.getByRole("alert").textContent).toBe(
      t.sidebar.participantDuplicate,
    );

    // 移出第二行 → 保存只留第一行
    fireEvent.click(
      screen.getAllByRole("button", {
        name: t.sidebar.participantRemove,
      })[1],
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    await waitFor(() =>
      expect(props.onSave).toHaveBeenCalledWith([
        { memberId: "m1", roleKey: "developer" },
      ]),
    );
  });

  it("保存失败留编辑态并显示错误;取消丢弃草稿", async () => {
    const onSave = vi.fn(async () => {
      throw new Error("保存被拒");
    });
    setup({ onSave });
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsEdit }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    await waitFor(() =>
      expect(screen.getByRole("alert").textContent).toBe("保存被拒"),
    );
    expect(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    ).toBeTruthy();

    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsCancel }),
    );
    expect(
      screen.queryByRole("button", { name: t.sidebar.participantsSave }),
    ).toBeNull();
  });

  it("取消不发请求;saving 期间禁用保存/取消", () => {
    const hanging = vi.fn(() => new Promise<void>(() => {}));
    const props = setup({ onSave: hanging });
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsEdit }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsCancel }),
    );
    expect(props.onSave).not.toHaveBeenCalled();

    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsEdit }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.participantsSave }),
    );
    expect(
      screen
        .getByRole("button", { name: t.sidebar.participantsSave })
        .hasAttribute("disabled"),
    ).toBe(true);
    expect(
      screen
        .getByRole("button", { name: t.sidebar.participantsCancel })
        .hasAttribute("disabled"),
    ).toBe(true);
  });
});
