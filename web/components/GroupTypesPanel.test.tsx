import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { GroupTypesPanel } from "./GroupTypesPanel";

/** spec 0222 G1–G21:分组类型 CRUD + 类型 workflow 两态(W-RO/W-EDIT)。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误 → 放 afterEach
afterEach(() => apiMock.mockReset());

const TYPES_URL = "/api/projects/P1/group-types";
const wfUrl = (key: string) => `/api/projects/P1/group-types/${key}/workflow`;
const callsTo = (url: string, method = "GET") =>
  apiMock.mock.calls.filter(
    ([u, i]) => u === url && (i?.method ?? "GET") === method,
  );

const TYPES = [
  { typeKey: "sprint", name: "Sprint", builtin: true, level: 1, timed: true },
  { typeKey: "phase", name: "阶段", builtin: false, level: null, timed: false },
  {
    typeKey: "release",
    name: "版本",
    builtin: true,
    level: null,
    timed: false,
  },
];
const PHASE_WF = [
  {
    name: "planned",
    statusType: "START",
    transitions: [
      { function: "switch", target: "active", label: null, icon: null },
    ],
  },
  { name: "active", statusType: "ACTIVE", transitions: [] },
];
const SPRINT_WF = [
  {
    name: "active",
    statusType: "ACTIVE",
    transitions: [
      { function: "start", target: "active", label: null, icon: null },
    ],
  },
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
    [TYPES_URL]: () => TYPES,
    [wfUrl("phase")]: () => PHASE_WF,
    [wfUrl("sprint")]: () => SPRINT_WF,
  } as Record<string, () => unknown>;
}

function setup(embedded = true) {
  const onClose = vi.fn();
  render(
    <GroupTypesPanel
      embedded={embedded}
      projectKey="P1"
      open
      onClose={onClose}
    />,
  );
  return { onClose };
}

const rowOf = (name: string) =>
  screen.getByText(name).closest("li") as HTMLElement;
const editButtons = () =>
  screen.getAllByRole("button", { name: t.groupTypes.wfEdit });

describe("GroupTypesPanel", () => {
  it("G1:open 拉类型(release 过滤),每类型再拉 workflow;两行可见", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("Sprint")).toBeTruthy());
    expect(callsTo(TYPES_URL)).toHaveLength(1);
    expect(callsTo(wfUrl("phase"))).toHaveLength(1);
    expect(callsTo(wfUrl("sprint"))).toHaveLength(1);
    expect(screen.queryByText("版本")).toBeNull(); // release 不展示
    expect(screen.getByText("阶段")).toBeTruthy();
    expect(screen.queryByText(t.groupTypes.title)).toBeNull(); // embedded 无壳标题
  });

  it("G2:内建行有 chip 且无删除;自建行有删除", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("Sprint")).toBeTruthy());
    expect(screen.getByText(t.groupTypes.builtin)).toBeTruthy();
    expect(
      within(rowOf("Sprint")).queryByRole("button", {
        name: t.groupTypes.deleteBtn,
      }),
    ).toBeNull();
    expect(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.deleteBtn,
      }),
    ).toBeTruthy();
  });

  it("G3:level 与 timed chip 只在该行出现(时间盒与新增表单 checkbox 区分)", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByText("Sprint")).toBeTruthy());
    expect(within(rowOf("Sprint")).getByText("L1")).toBeTruthy();
    expect(within(rowOf("Sprint")).getByText(t.groupTypes.timed)).toBeTruthy();
  });

  it("G4:空列表显示空态;非 embedded 有标题", async () => {
    route({ ...baseHandlers(), [TYPES_URL]: () => [] });
    const { unmount } = render(
      <GroupTypesPanel projectKey="P1" open onClose={vi.fn()} />,
    );
    expect(screen.getByText(t.groupTypes.title)).toBeTruthy();
    await waitFor(() =>
      expect(screen.getByText(t.groupTypes.empty)).toBeTruthy(),
    );
    unmount();
  });

  it("G5:类型加载失败静默为空", async () => {
    route({ [TYPES_URL]: () => Promise.reject(new Error("boom")) });
    setup();
    await new Promise((r) => setTimeout(r, 0));
    expect(screen.queryAllByText("Sprint")).toHaveLength(0);
    expect(screen.queryByText("boom")).toBeNull();
  });

  it("G6:W-RO 显示状态名·中文类型与出边 4 槽(缺省 label/icon 回退字典)", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    const phase = rowOf("阶段");
    expect(within(phase).getByText("switch")).toBeTruthy();
    expect(within(phase).getByText("active")).toBeTruthy();
    expect(within(phase).getByText("切换")).toBeTruthy();
    expect(within(phase).getByText("↔")).toBeTruthy();
    // active 无出边,不渲染空槽
    expect(within(phase).getByText("active · 进行中")).toBeTruthy();
  });

  it("G7:workflow 为空数组显示「(无状态)」但仍有编辑入口", async () => {
    route({ ...baseHandlers(), [wfUrl("phase")]: () => [] });
    setup();
    await waitFor(() =>
      expect(screen.getByText(t.groupTypes.wfEmpty)).toBeTruthy(),
    );
    expect(editButtons()).toHaveLength(2); // phase(空)+ sprint
  });

  it("G8:某类型 workflow 拉取失败 → 加载失败文案 + 无编辑入口", async () => {
    route({
      ...baseHandlers(),
      [wfUrl("phase")]: () => Promise.reject(new Error("wf 坏了")),
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText(t.groupTypes.wfLoadFail)).toBeTruthy(),
    );
    expect(editButtons()).toHaveLength(1); // 只剩 sprint
    expect(screen.queryByText("wf 坏了")).toBeNull();
  });

  it("G9:新增表单空值禁用;提交 trim 后 POST + 清空 + 焦点回 typeKey", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/group-types": () => undefined,
    });
    setup();
    await waitFor(() => expect(screen.getByText("阶段")).toBeTruthy());
    const create = screen.getByRole("button", {
      name: t.groupTypes.create,
    }) as HTMLButtonElement;
    expect(create.disabled).toBe(true);

    const keyInput = screen.getByLabelText(
      t.groupTypes.typeKey,
    ) as HTMLInputElement;
    const nameInput = screen.getByLabelText(
      t.groupTypes.name,
    ) as HTMLInputElement;
    fireEvent.change(keyInput, { target: { value: "  theme  " } });
    fireEvent.change(nameInput, { target: { value: "  主题  " } });
    expect(create.disabled).toBe(false);
    fireEvent.click(create);

    await waitFor(() => expect(callsTo(TYPES_URL, "POST")).toHaveLength(1));
    expect(JSON.parse(String(callsTo(TYPES_URL, "POST")[0]![1]!.body))).toEqual(
      {
        typeKey: "theme",
        name: "主题",
        timed: false,
      },
    );
    await waitFor(() => expect(keyInput.value).toBe(""));
    expect(nameInput.value).toBe("");
    expect(document.activeElement).toBe(keyInput);
  });

  it("G10:新增失败就地报原文,输入保留", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/group-types": () =>
        Promise.reject(new Error("typeKey 占用")),
    });
    setup();
    await waitFor(() => expect(screen.getByText("阶段")).toBeTruthy());
    fireEvent.change(screen.getByLabelText(t.groupTypes.typeKey), {
      target: { value: "phase" },
    });
    fireEvent.change(screen.getByLabelText(t.groupTypes.name), {
      target: { value: "阶段2" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.groupTypes.create }));
    expect(await screen.findByText("typeKey 占用")).toBeTruthy();
    expect(
      (screen.getByLabelText(t.groupTypes.typeKey) as HTMLInputElement).value,
    ).toBe("phase");
  });

  it("G11:勾时间盒后提交 → body timed=true", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/group-types": () => undefined,
    });
    setup();
    await waitFor(() => expect(screen.getByText("阶段")).toBeTruthy());
    fireEvent.change(screen.getByLabelText(t.groupTypes.typeKey), {
      target: { value: "theme" },
    });
    fireEvent.change(screen.getByLabelText(t.groupTypes.name), {
      target: { value: "主题" },
    });
    fireEvent.click(screen.getByRole("checkbox", { name: t.groupTypes.timed }));
    fireEvent.click(screen.getByRole("button", { name: t.groupTypes.create }));
    await waitFor(() => expect(callsTo(TYPES_URL, "POST")).toHaveLength(1));
    expect(
      JSON.parse(String(callsTo(TYPES_URL, "POST")[0]![1]!.body)).timed,
    ).toBe(true);
  });

  it("G12:自建行删除 → DELETE + 重载;失败报原文", async () => {
    let fail = true;
    route({
      ...baseHandlers(),
      [`DELETE ${TYPES_URL}/phase`]: () =>
        fail ? Promise.reject(new Error("在用")) : undefined,
    });
    setup();
    await waitFor(() => expect(screen.getByText("阶段")).toBeTruthy());
    const del = within(rowOf("阶段")).getByRole("button", {
      name: t.groupTypes.deleteBtn,
    });
    fireEvent.click(del);
    expect(await screen.findByText("在用")).toBeTruthy();

    fail = false;
    fireEvent.click(del);
    await waitFor(() =>
      expect(callsTo(`${TYPES_URL}/phase`, "DELETE")).toHaveLength(2),
    );
    await waitFor(() => expect(callsTo(TYPES_URL)).toHaveLength(2));
  });

  it("G13:点编辑 → 同槽位变控件,save/cancel,label/icon 按字典预填", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    const phase = rowOf("阶段");
    expect(within(phase).getByText(t.groupTypes.wfSave)).toBeTruthy();
    expect(within(phase).getByText(t.groupTypes.wfCancel)).toBeTruthy();
    // 预填字典 label/icon
    expect(screen.getByDisplayValue("切换")).toBeTruthy();
    expect(screen.getByDisplayValue("↔")).toBeTruthy();
    expect(
      screen.getAllByRole("button", { name: t.groupTypes.wfAddEdge }),
    ).toHaveLength(2); // planned + active
  });

  it("G14:编辑态互斥 —— 点另一类型编辑即丢弃前草稿", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    expect(screen.getByDisplayValue("切换")).toBeTruthy();
    fireEvent.change(screen.getByDisplayValue("切换"), {
      target: { value: "阶段间切换" },
    });
    fireEvent.click(
      within(rowOf("Sprint")).getByRole("button", {
        name: t.groupTypes.wfEdit,
      }),
    );
    expect(screen.queryByDisplayValue("阶段间切换")).toBeNull();
    expect(screen.getByDisplayValue("开始")).toBeTruthy(); // sprint 的预填
  });

  it("G15:取消 → 回 W-RO,不 PUT", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.wfCancel,
      }),
    );
    expect(
      screen.queryByRole("button", { name: t.groupTypes.wfAddEdge }),
    ).toBeNull();
    expect(screen.getByText("planned · 起点")).toBeTruthy();
    expect(callsTo(wfUrl("phase"), "PUT")).toHaveLength(0);
  });

  it("G16:编辑中清空 label → 保存体省略该字段;成功后退出并重载", async () => {
    route({
      ...baseHandlers(),
      [`PUT /api/projects/P1/group-types/phase/workflow`]: () => PHASE_WF,
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    fireEvent.change(screen.getByDisplayValue("切换"), {
      target: { value: "" },
    });
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.wfSave,
      }),
    );
    await waitFor(() => expect(callsTo(wfUrl("phase"), "PUT")).toHaveLength(1));
    const body = JSON.parse(
      String(callsTo(wfUrl("phase"), "PUT")[0]![1]!.body),
    );
    expect(body[0].transitions[0]).toEqual({
      function: "switch",
      target: "active",
      icon: "↔",
    });
    expect(body[0].transitions[0].label).toBeUndefined();
    await waitFor(() => expect(callsTo(wfUrl("phase"))).toHaveLength(2));
    expect(
      screen.queryByRole("button", { name: t.groupTypes.wfAddEdge }),
    ).toBeNull();
  });

  it("G17:保存失败 → Alert 原文且保持编辑态", async () => {
    route({
      ...baseHandlers(),
      [`PUT /api/projects/P1/group-types/phase/workflow`]: () =>
        Promise.reject(new Error("workflow 被锁")),
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.wfSave,
      }),
    );
    expect(await screen.findByText("workflow 被锁")).toBeTruthy();
    expect(
      screen.getAllByRole("button", { name: t.groupTypes.wfAddEdge }),
    ).toHaveLength(2);
  });

  it("G18:加出边 → 新边 switch→首状态名;保存体包含", async () => {
    route({
      ...baseHandlers(),
      [`PUT /api/projects/P1/group-types/phase/workflow`]: () => PHASE_WF,
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    fireEvent.click(
      screen.getAllByRole("button", { name: t.groupTypes.wfAddEdge })[0],
    );
    expect(screen.getAllByDisplayValue("切换")).toHaveLength(2); // 原边 + 新边
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.wfSave,
      }),
    );
    await waitFor(() => expect(callsTo(wfUrl("phase"), "PUT")).toHaveLength(1));
    const body = JSON.parse(
      String(callsTo(wfUrl("phase"), "PUT")[0]![1]!.body),
    );
    expect(body[0].transitions).toHaveLength(2);
    expect(body[0].transitions[1]).toEqual({
      function: "switch",
      target: "planned",
      label: "切换",
      icon: "↔",
    });
  });

  it("G19:删出边 → 保存体边数 -1;其它状态不变", async () => {
    route({
      ...baseHandlers(),
      [`PUT /api/projects/P1/group-types/phase/workflow`]: () => PHASE_WF,
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    const phase = rowOf("阶段");
    // 行内删除按钮:首个是类型删除(自建),出边删除排在其后
    fireEvent.click(
      within(phase).getAllByRole("button", { name: t.groupTypes.deleteBtn })[1],
    );
    fireEvent.click(
      within(phase).getByRole("button", { name: t.groupTypes.wfSave }),
    );
    await waitFor(() => expect(callsTo(wfUrl("phase"), "PUT")).toHaveLength(1));
    const body = JSON.parse(
      String(callsTo(wfUrl("phase"), "PUT")[0]![1]!.body),
    );
    expect(body[0].transitions).toHaveLength(0);
    expect(body[1]).toEqual({ name: "active", transitions: [] });
  });

  it("G20:改函数 → label/icon 重预填(可再手改)", async () => {
    route({
      ...baseHandlers(),
      [`PUT /api/projects/P1/group-types/phase/workflow`]: () => PHASE_WF,
    });
    setup();
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    // 编辑态首个 combobox 是 fn Select
    fireEvent.mouseDown(screen.getAllByRole("combobox")[0]);
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", {
        name: "complete",
      }),
    );
    await waitFor(() => expect(screen.getByDisplayValue("完成")).toBeTruthy());
    expect(screen.getByDisplayValue("✓")).toBeTruthy();
    fireEvent.change(screen.getByDisplayValue("完成"), {
      target: { value: "已完工" },
    });
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", {
        name: t.groupTypes.wfSave,
      }),
    );
    await waitFor(() => expect(callsTo(wfUrl("phase"), "PUT")).toHaveLength(1));
    const body = JSON.parse(
      String(callsTo(wfUrl("phase"), "PUT")[0]![1]!.body),
    );
    expect(body[0].transitions[0]).toMatchObject({
      function: "complete",
      label: "已完工",
      icon: "✓",
    });
  });

  it("G21:关闭面板即弃草稿(重开清空编辑态)", async () => {
    route(baseHandlers());
    const onClose = vi.fn();
    const props = { embedded: true, projectKey: "P1", onClose };
    const { rerender } = render(<GroupTypesPanel {...props} open={true} />);
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    ); // 初始 workflow
    fireEvent.click(
      within(rowOf("阶段")).getByRole("button", { name: t.groupTypes.wfEdit }),
    );
    expect(screen.getByDisplayValue("切换")).toBeTruthy();
    rerender(<GroupTypesPanel {...props} open={false} />);
    rerender(<GroupTypesPanel {...props} open={true} />);
    await waitFor(() =>
      expect(screen.getByText("planned · 起点")).toBeTruthy(),
    );
    expect(
      screen.queryByRole("button", { name: t.groupTypes.wfAddEdge }),
    ).toBeNull();
    expect(screen.queryByDisplayValue("切换")).toBeNull();
  });
});
