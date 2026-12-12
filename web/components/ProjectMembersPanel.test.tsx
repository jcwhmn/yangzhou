import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { ProjectMembersPanel } from "./ProjectMembersPanel";

/** spec 0222 M1–M13:成员池 CRUD + 忙闲/虚拟/角色/admin/停用标注 + 两个二级 Dialog。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误 → 放 afterEach
afterEach(() => {
  apiMock.mockReset();
  localStorage.removeItem("yz-token");
});

const POOL = "/api/projects/P1/members";
const ALL = "/api/members";
const PROJECT = "/api/projects/P1";
const ITEMS = "/api/projects/P1/items";
const INVITES = "/api/projects/P1/invites";
const callsTo = (url: string, method = "GET") =>
  apiMock.mock.calls.filter(
    ([u, i]) => u === url && (i?.method ?? "GET") === method,
  );

const STATUSES = [
  { name: "In Progress", statusType: "ACTIVE" },
  { name: "Done", statusType: "FINAL" },
];
const POOL_ROWS = [
  {
    memberId: "m1",
    displayName: "甲",
    virtual: false,
    role: "lead",
    disabled: false,
    admin: false,
  },
  {
    memberId: "m2",
    displayName: "乙",
    virtual: false,
    role: "member",
    disabled: false,
    admin: false,
  },
  {
    memberId: "m3",
    displayName: "丙",
    virtual: true,
    role: "member",
    disabled: false,
    admin: false,
  },
  {
    memberId: "m4",
    displayName: "丁",
    virtual: false,
    role: "member",
    disabled: false,
    admin: true,
  },
  {
    memberId: "m5",
    displayName: "戊",
    virtual: false,
    role: "member",
    disabled: true,
    admin: false,
  },
];
const ALL_ROWS = [
  ...POOL_ROWS,
  { memberId: "m6", displayName: "己", virtual: false },
];
const ITEMS_ROWS = [
  { assignee: "甲", status: "In Progress" },
  { assignee: "乙", status: "Done" },
];

function route(over: Record<string, (init?: RequestInit) => unknown> = {}) {
  apiMock.mockImplementation((url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const handler = over[key] ?? over[url];
    if (!handler) return Promise.reject(new Error(`unmocked ${key}`));
    return Promise.resolve(handler(init));
  });
}

function baseHandlers() {
  return {
    [POOL]: () => POOL_ROWS,
    [ALL]: () => ALL_ROWS,
    [PROJECT]: () => ({ statuses: STATUSES }),
    [ITEMS]: () => ITEMS_ROWS,
  } as Record<string, () => unknown>;
}

function setup() {
  const onClose = vi.fn();
  const onChanged = vi.fn();
  render(
    <ProjectMembersPanel
      embedded
      projectKey="P1"
      open
      onClose={onClose}
      onChanged={onChanged}
    />,
  );
  return { onClose, onChanged };
}

const rowButtons = (name: string | RegExp) =>
  screen.getAllByRole("button", { name });

describe("ProjectMembersPanel", () => {
  it("M1:open 并行拉四路;池空提示 + 空态补充 + 候选 chip", async () => {
    route({
      [POOL]: () => [],
      [ALL]: () => [
        { memberId: "a", displayName: "甲", virtual: false },
        { memberId: "b", displayName: "乙", virtual: false },
      ],
      [PROJECT]: () => ({ statuses: STATUSES }),
      [ITEMS]: () => [],
    });
    setup();
    expect(await screen.findByText(t.membersPanel.poolEmpty)).toBeTruthy();
    expect(
      screen.getByText("(池为空——全 workspace 成员可被指派)"),
    ).toBeTruthy();
    expect(callsTo(POOL)).toHaveLength(1);
    expect(callsTo(ALL)).toHaveLength(1);
    expect(callsTo(PROJECT)).toHaveLength(1);
    expect(callsTo(ITEMS)).toHaveLength(1);
    expect(screen.getByText("+ 甲")).toBeTruthy();
    expect(screen.getByText("+ 乙")).toBeTruthy();
  });

  it("M2:忙闲由项目内非终态指派推导(🟢/⚪ + aria-label)", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("甲")).toBeTruthy());
    expect(screen.getByLabelText("进行中")).toBeTruthy();
    expect(screen.getAllByLabelText("空闲")).toHaveLength(4);
    expect(screen.getByText("🟢")).toBeTruthy();
    expect(screen.getAllByText("⚪")).toHaveLength(4);
    expect(screen.getByText(t.membersPanel.poolConfigured)).toBeTruthy();
  });

  it("M3:虚拟成员无重置密码;lead 显示收回、member 显示授 lead", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("丙")).toBeTruthy());
    expect(screen.getByText("虚拟")).toBeTruthy();
    expect(rowButtons(t.membersPanel.revokeLead)).toHaveLength(1); // 甲
    expect(rowButtons(t.membersPanel.grantLead)).toHaveLength(1); // 乙(丙 virtual 不给、丁 admin 不给)
    // 甲/乙/丁/戊 有重置密码,丙(虚拟)无 → 4 个
    expect(rowButtons(t.membersPanel.resetPassword)).toHaveLength(4);
    expect(rowButtons("移除")).toHaveLength(5);
  });

  it("M4:admin 有 chip 且不给授 lead;停用行有 chip 且授/收隐藏", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("丁")).toBeTruthy());
    expect(screen.getByText(t.membersPanel.adminChip)).toBeTruthy();
    expect(screen.getByText(t.membersPanel.disabledChip)).toBeTruthy();
    expect(screen.getByText(t.membersPanel.roleLead)).toBeTruthy();
    expect(screen.getAllByText(t.membersPanel.roleMember).length).toBe(4);
  });

  it("M5:点候选 chip → POST memberId + 重载 + onChanged;失败报原文", async () => {
    let fail = false;
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/members": () =>
        fail ? Promise.reject(new Error("已在池")) : undefined,
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByText("+ 己")).toBeTruthy());
    fireEvent.click(screen.getByText("+ 己"));
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(JSON.parse(String(callsTo(POOL, "POST")[0]![1]!.body))).toEqual({
      memberId: "m6",
    });

    fail = true;
    fireEvent.click(screen.getByText("+ 己"));
    expect(await screen.findByText("已在池")).toBeTruthy();
  });

  it("M6:行内移除 → DELETE + 重载 + onChanged;失败报原文", async () => {
    let fail = false;
    route({
      ...baseHandlers(),
      "DELETE /api/projects/P1/members/m2": () =>
        fail ? Promise.reject(new Error("仍被引用")) : undefined,
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByText("乙")).toBeTruthy());
    fireEvent.click(rowButtons("移除")[1]); // 乙
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(
      apiMock.mock.calls.filter(
        ([u, i]) => u === `${POOL}/m2` && i?.method === "DELETE",
      ),
    ).toHaveLength(1);

    fail = true;
    fireEvent.click(rowButtons("移除")[1]);
    expect(await screen.findByText("仍被引用")).toBeTruthy();
  });

  it("M7:授/收 lead → PUT role + 重载 + onChanged + refreshMe", async () => {
    localStorage.setItem("yz-token", "t");
    route({
      ...baseHandlers(),
      "PUT /api/projects/P1/members/m2/role": () => undefined,
      "PUT /api/projects/P1/members/m1/role": () => undefined,
      [ALL]: () => ALL_ROWS,
      "/api/members/me": () => ({ memberId: "m1", displayName: "甲" }),
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByText("乙")).toBeTruthy());

    fireEvent.click(rowButtons(t.membersPanel.grantLead)[0]); // 乙
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(
      JSON.parse(String(callsTo(`${POOL}/m2/role`, "PUT")[0]![1]!.body)),
    ).toEqual({ role: "lead" });

    fireEvent.click(rowButtons(t.membersPanel.revokeLead)[0]); // 甲
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(2));
    expect(
      JSON.parse(String(callsTo(`${POOL}/m1/role`, "PUT")[0]![1]!.body)),
    ).toEqual({ role: "member" });
    await waitFor(() => expect(callsTo("/api/members/me")).toHaveLength(2));
  });

  it("M8:角色设置失败就地报 setRoleFailed 兜底", async () => {
    route({
      ...baseHandlers(),
      // 非 Error 抛出 → 走 setRoleFailed 兜底
      "PUT /api/projects/P1/members/m2/role": () => Promise.reject("denied"),
    });
    setup();
    await waitFor(() => expect(screen.getByText("乙")).toBeTruthy());
    fireEvent.click(rowButtons(t.membersPanel.grantLead)[0]);
    expect(await screen.findByText(t.membersPanel.setRoleFailed)).toBeTruthy();
  });

  it("M9:加载失败就地报原文", async () => {
    route({
      [POOL]: () => Promise.reject(new Error("池坏了")),
      [ALL]: () => ALL_ROWS,
      [PROJECT]: () => ({ statuses: STATUSES }),
      [ITEMS]: () => [],
    });
    setup();
    expect(await screen.findByText("池坏了")).toBeTruthy();
  });

  it("M10:候选全在池中显示 allInPool", async () => {
    route({
      ...baseHandlers(),
      [ALL]: () => POOL_ROWS,
    });
    setup();
    expect(await screen.findByText(t.membersPanel.allInPool)).toBeTruthy();
    expect(screen.queryByText(/^\+ /)).toBeNull();
  });

  it("M11:项目内建号 → 挂载建号框,提交 POST account + 重载 + onChanged", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/members/account": () => undefined,
    });
    const { onChanged } = setup();
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: t.membersPanel.createAccount }),
      ).toBeTruthy(),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.membersPanel.createAccount }),
    );
    expect(await screen.findByText(t.membersPanel.acctTitle)).toBeTruthy();

    // required 字段的 MUI label 带必要的 * → 用正则匹配
    fireEvent.change(screen.getByLabelText(/显示名/), {
      target: { value: "庚" },
    });
    fireEvent.change(screen.getByLabelText(/用户名/), {
      target: { value: "geng" },
    });
    fireEvent.change(screen.getByLabelText(/密码/), {
      target: { value: "12345678" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.members.acctSubmit }));

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(
      JSON.parse(String(callsTo(`${POOL}/account`, "POST")[0]![1]!.body)),
    ).toEqual({
      displayName: "庚",
      username: "geng",
      password: "12345678",
      grantEditor: false,
    });
    await waitFor(() =>
      expect(screen.queryByText(t.membersPanel.acctTitle)).toBeNull(),
    );
  });

  it("M12:重置密码 → 提示姓名,提交 PUT credentials + 重载", async () => {
    route({
      ...baseHandlers(),
      "PUT /api/projects/P1/members/m1/credentials": () => undefined,
    });
    setup();
    await waitFor(() => expect(screen.getByText("甲")).toBeTruthy());
    fireEvent.click(rowButtons(t.membersPanel.resetPassword)[0]);
    expect(await screen.findByText(`${t.members.resetTitle}:甲`)).toBeTruthy();

    fireEvent.change(screen.getByLabelText(t.members.newPassword), {
      target: { value: "newpass88" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: t.members.resetSubmit }),
    );
    await waitFor(() =>
      expect(callsTo(`${POOL}/m1/credentials`, "PUT")).toHaveLength(1),
    );
    expect(
      JSON.parse(String(callsTo(`${POOL}/m1/credentials`, "PUT")[0]![1]!.body)),
    ).toEqual({ password: "newpass88" });
    await waitFor(() =>
      expect(screen.queryByText(`${t.members.resetTitle}:甲`)).toBeNull(),
    );
  });

  it("M13:非 embedded 有标题;embedded 无;关闭按钮回调", async () => {
    route(baseHandlers());
    const { unmount } = render(
      <ProjectMembersPanel
        projectKey="P1"
        open
        onClose={vi.fn()}
        onChanged={vi.fn()}
      />,
    );
    expect(screen.getByText(t.membersPanel.title)).toBeTruthy();
    unmount();

    const { onClose } = setup();
    await waitFor(() => expect(screen.getByText("甲")).toBeTruthy());
    expect(screen.queryByText(t.membersPanel.title)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "关闭" }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("I1:生成邀请 → url 一次性展示 + 复制写剪贴板", async () => {
    route({
      ...baseHandlers(),
      [INVITES]: () => [],
      [`${"POST"} ${INVITES}`]: () => ({
        inviteId: "i1",
        url: "http://x/register#token=abc",
        expiresAt: "2026-12-13T00:00:00Z",
      }),
    });
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    setup();
    fireEvent.click(
      await screen.findByRole("button", {
        name: t.membersPanel.inviteGenerate,
      }),
    );
    expect(await screen.findByText("http://x/register#token=abc")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: /复制/ }));
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith("http://x/register#token=abc"),
    );
    expect(screen.getByText(t.membersPanel.inviteCopied)).toBeTruthy();
  });

  it("I2:未用邀请列表 + 撤销物理删并刷新", async () => {
    const rows = [
      {
        inviteId: "i1",
        createdBy: "m1",
        createdAt: "2026-12-06T00:00:00Z",
        expiresAt: "2026-12-13T00:00:00Z",
      },
    ];
    route({
      ...baseHandlers(),
      [INVITES]: () => rows,
      [`${"DELETE"} ${INVITES}/i1`]: () => ({}),
    });
    setup();
    expect(await screen.findByText(t.membersPanel.inviteRevoke)).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.membersPanel.inviteRevoke }),
    );
    await waitFor(() =>
      expect(callsTo(`${INVITES}/i1`, "DELETE")).toHaveLength(1),
    );
    // 撤销后刷新列表
    await waitFor(() =>
      expect(callsTo(INVITES).length).toBeGreaterThanOrEqual(2),
    );
  });

  it("I3:列表空 → 暂无未用邀请;invite 接口 403 静默降级不炸面板", async () => {
    route({
      ...baseHandlers(),
      [INVITES]: () => {
        throw new Error("403");
      },
    });
    setup();
    expect(await screen.findByText(t.membersPanel.poolConfigured)).toBeTruthy();
    expect(await screen.findByText(t.membersPanel.inviteEmpty)).toBeTruthy();
  });
});
