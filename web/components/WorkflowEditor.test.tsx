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
import { WorkflowEditor } from "./WorkflowEditor";

/** spec 0222 W1–W15:状态列 autosave + 迁移表整表替换。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误 → 放 afterEach
afterEach(() => apiMock.mockReset());

const PROJECT = "/api/projects/P1";
const TRANSITIONS = "/api/projects/P1/transitions";
const statusUrl = (id: string) => `/api/statuses/${id}`;
const callsTo = (url: string, method = "GET") =>
  apiMock.mock.calls.filter(
    ([u, i]) => u === url && (i?.method ?? "GET") === method,
  );

const STATUSES = [
  {
    statusId: "st1",
    name: "Todo",
    icon: "📝",
    statusType: "START",
    position: 1,
    requireCloseReason: false,
  },
  {
    statusId: "st2",
    name: "Done",
    icon: "",
    statusType: "FINAL",
    position: 2,
    requireCloseReason: true,
  },
];
const TRANS = [{ from: "Todo", to: "Done", function: "complete" }];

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
    [PROJECT]: () => ({ statuses: STATUSES }),
    [TRANSITIONS]: () => TRANS,
  } as Record<string, () => unknown>;
}

function setup() {
  const onClose = vi.fn();
  const onChanged = vi.fn();
  render(
    <WorkflowEditor
      embedded
      projectKey="P1"
      open
      onClose={onClose}
      onChanged={onChanged}
    />,
  );
  return { onClose, onChanged };
}

const patchBody = (url: string) =>
  JSON.parse(String(callsTo(url, "PATCH")[0]![1]!.body));

describe("WorkflowEditor", () => {
  it("W1:open 拉项目+迁移;状态行与迁移行渲染", async () => {
    route(baseHandlers());
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    expect(callsTo(PROJECT)).toHaveLength(1);
    expect(callsTo(TRANSITIONS)).toHaveLength(1);
    expect(screen.getByDisplayValue("Done")).toBeTruthy();
    expect(screen.getByDisplayValue("📝")).toBeTruthy();
    expect(screen.getAllByLabelText("位置").length).toBe(2);
    expect(screen.getAllByText(t.closeReason.askClose)).toHaveLength(2);
    // 迁移行:from → to [中文函数]
    expect(screen.getByText("Todo")).toBeTruthy();
    expect(screen.getByText("Done")).toBeTruthy();
    expect(screen.getByText("[完成]")).toBeTruthy();
  });

  it("W2:改名 blur 有变化才 PATCH;未变化不发", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st1")]: () => ({ ...STATUSES[0], name: "待办" }),
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());

    const name = screen.getByDisplayValue("Todo");
    fireEvent.blur(name); // 未变化
    expect(callsTo(statusUrl("st1"), "PATCH")).toHaveLength(0);

    fireEvent.change(name, { target: { value: "待办" } });
    fireEvent.blur(name);
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(patchBody(statusUrl("st1"))).toEqual({ name: "待办" });
  });

  it("W3:图标 blur 有变化才 PATCH", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st2")]: () => ({ ...STATUSES[1], icon: "✅" }),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    const icon = screen.getByDisplayValue("📝");
    fireEvent.change(icon, { target: { value: "📝" } });
    fireEvent.blur(icon);
    expect(callsTo(statusUrl("st1"), "PATCH")).toHaveLength(0);

    const emptyIcon = screen.getAllByPlaceholderText("图标")[1];
    fireEvent.change(emptyIcon, { target: { value: "✅" } });
    fireEvent.blur(emptyIcon);
    await waitFor(() =>
      expect(callsTo(statusUrl("st2"), "PATCH")).toHaveLength(1),
    );
    expect(patchBody(statusUrl("st2"))).toEqual({ icon: "✅" });
  });

  it("W4:位置 blur 数值变化才 PATCH;未变化不发", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st2")]: () => ({ ...STATUSES[1], position: 7 }),
    });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("位置")).toHaveLength(2),
    );
    const pos = screen.getAllByLabelText("位置")[1] as HTMLInputElement;
    fireEvent.blur(pos); // 未变化
    expect(callsTo(statusUrl("st2"), "PATCH")).toHaveLength(0);

    fireEvent.change(pos, { target: { value: "7" } });
    fireEvent.blur(pos);
    await waitFor(() =>
      expect(callsTo(statusUrl("st2"), "PATCH")).toHaveLength(1),
    );
    expect(patchBody(statusUrl("st2"))).toEqual({ position: 7 });
  });

  it("W5:类型下拉选终态 → PATCH statusType 且显示更新", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st1")]: () => ({ ...STATUSES[0], statusType: "FINAL" }),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    const typeBox = screen.getAllByRole("combobox")[0];
    fireEvent.click(typeBox);
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", {
        name: t.wf.final,
      }),
    );
    await waitFor(() =>
      expect(callsTo(statusUrl("st1"), "PATCH")).toHaveLength(1),
    );
    expect(patchBody(statusUrl("st1"))).toEqual({ statusType: "FINAL" });
  });

  it("W6:关闭理由开关切换 → PATCH requireCloseReason", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st1")]: () => ({ ...STATUSES[0], requireCloseReason: true }),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    const switches = screen.getAllByLabelText(t.closeReason.askClose);
    fireEvent.click(switches[0]);
    await waitFor(() =>
      expect(callsTo(statusUrl("st1"), "PATCH")).toHaveLength(1),
    );
    expect(patchBody(statusUrl("st1"))).toEqual({ requireCloseReason: true });
  });

  it("W7:新增列(无位置 → 仅 name;有位置 → 带 position);空名禁用", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/statuses": () => ({
        statusId: "st3",
        name: "进行中",
        icon: null,
        statusType: "ACTIVE",
        position: 3,
        requireCloseReason: false,
      }),
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    const addBtn = screen.getByRole("button", { name: t.wf.addStatus });
    expect((addBtn as HTMLButtonElement).disabled).toBe(true);

    const name = screen.getByPlaceholderText(t.wf.newStatusName);
    fireEvent.change(name, { target: { value: "进行中" } });
    expect((addBtn as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(addBtn);
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    const body1 = JSON.parse(
      String(callsTo("/api/projects/P1/statuses", "POST")[0]![1]!.body),
    );
    expect(body1).toEqual({ name: "进行中" });
    expect((name as HTMLInputElement).value).toBe("");

    const name2 = screen.getByPlaceholderText(t.wf.newStatusName);
    fireEvent.change(name2, { target: { value: "走查" } });
    fireEvent.change(screen.getByPlaceholderText("位置(可选)"), {
      target: { value: "9" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.wf.addStatus }));
    await waitFor(() =>
      expect(callsTo("/api/projects/P1/statuses", "POST")).toHaveLength(2),
    );
    expect(
      JSON.parse(
        String(callsTo("/api/projects/P1/statuses", "POST")[1]![1]!.body),
      ),
    ).toEqual({ name: "走查", position: 9 });
  });

  it("W8:新增列失败就地报错,输入保留", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/statuses": () => Promise.reject(new Error("重名")),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Todo")).toBeTruthy());
    const name = screen.getByPlaceholderText(t.wf.newStatusName);
    fireEvent.change(name, { target: { value: "重复列" } });
    fireEvent.click(screen.getByRole("button", { name: t.wf.addStatus }));
    expect(await screen.findByText("重名")).toBeTruthy();
    expect((name as HTMLInputElement).value).toBe("重复列");
  });

  it("W9:删除列 → 失败报兜底文案;重试成功 → DELETE + 行消失 + onChanged", async () => {
    let fail = true;
    route({
      ...baseHandlers(),
      "DELETE /api/statuses/st2": () =>
        fail ? Promise.reject("denied") : undefined,
    });
    const { onChanged } = setup();
    await waitFor(() => expect(screen.getByDisplayValue("Done")).toBeTruthy());
    fireEvent.click(screen.getAllByRole("button", { name: "delete" })[1]);
    // 非 Error 抛出 → 兜底文案
    expect(
      await screen.findByText("删除失败(可能仍被 item 引用)"),
    ).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled();

    fail = false;
    fireEvent.click(screen.getAllByRole("button", { name: "delete" })[1]);
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(callsTo("/api/statuses/st2", "DELETE")).toHaveLength(2);
    await waitFor(() => expect(screen.queryByDisplayValue("Done")).toBeNull());
  });

  it("W10:迁移表为空显示自由迁移文案", async () => {
    route({ ...baseHandlers(), [TRANSITIONS]: () => [] });
    setup();
    expect(await screen.findByText(t.wf.free)).toBeTruthy();
  });

  it("W11:点移除迁移 → PUT 余下列表,响应回填", async () => {
    route({
      ...baseHandlers(),
      [TRANSITIONS]: () => [
        ...TRANS,
        { from: "Done", to: "Todo", function: "backward" },
      ],
      "PUT /api/projects/P1/transitions": () => [
        { from: "Done", to: "Todo", function: "backward" },
      ],
    });
    setup();
    await waitFor(() => expect(screen.getByText("[完成]")).toBeTruthy());
    fireEvent.click(screen.getAllByRole("button", { name: t.wf.remove })[0]);
    await waitFor(() => expect(callsTo(TRANSITIONS, "PUT")).toHaveLength(1));
    expect(
      JSON.parse(String(callsTo(TRANSITIONS, "PUT")[0]![1]!.body)),
    ).toEqual({
      transitions: [{ from: "Done", to: "Todo", function: "backward" }],
    });
    await waitFor(() => expect(screen.queryByText("[完成]")).toBeNull());
    expect(screen.getByText("[后退]")).toBeTruthy();
  });

  it("W12:移除迁移失败就地报原文,列表保持", async () => {
    route({
      ...baseHandlers(),
      [TRANSITIONS]: () => [
        ...TRANS,
        { from: "Done", to: "Todo", function: "cancel" },
      ],
      "PUT /api/projects/P1/transitions": () =>
        Promise.reject(new Error("迁移被锁")),
    });
    setup();
    await waitFor(() => expect(screen.getByText("[完成]")).toBeTruthy());
    fireEvent.click(screen.getAllByRole("button", { name: t.wf.remove })[0]);
    expect(await screen.findByText("迁移被锁")).toBeTruthy();
    expect(screen.getByText("[完成]")).toBeTruthy();
    expect(screen.getByText("[取消]")).toBeTruthy();
  });

  it("W13:添加迁移:from/to 未齐或相等禁用;补齐后 PUT 追加", async () => {
    route({
      ...baseHandlers(),
      [TRANSITIONS]: () => [],
      "PUT /api/projects/P1/transitions": (init) => {
        const body = JSON.parse(String(init!.body));
        return body.transitions;
      },
    });
    setup();
    await waitFor(() => expect(screen.getByText(t.wf.free)).toBeTruthy());
    const addBtn = screen.getByRole("button", { name: t.wf.addTransition });
    expect((addBtn as HTMLButtonElement).disabled).toBe(true);

    const from = screen.getByRole("combobox", { name: t.wf.from });
    const to = screen.getByRole("combobox", { name: t.wf.to });
    fireEvent.click(from);
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", { name: "Todo" }),
    );
    fireEvent.click(to);
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", { name: "Done" }),
    );
    expect((addBtn as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(addBtn);

    await waitFor(() => expect(callsTo(TRANSITIONS, "PUT")).toHaveLength(1));
    expect(
      JSON.parse(String(callsTo(TRANSITIONS, "PUT")[0]![1]!.body)),
    ).toEqual({
      transitions: [{ from: "Todo", to: "Done", function: "switch" }],
    });
    await waitFor(() => expect(screen.getByText("[切换]")).toBeTruthy());
  });

  it("W14:无状态时迁移下拉无选项、添加禁用", async () => {
    route({ ...baseHandlers(), [PROJECT]: () => ({ statuses: [] }) });
    setup();
    await waitFor(() => expect(screen.getByText(t.wf.free)).toBeTruthy());
    // 先断言按钮(弹层打开后触发位会被 MUI Modal 置 aria-hidden)
    expect(
      (
        screen.getByRole("button", {
          name: t.wf.addTransition,
        }) as HTMLButtonElement
      ).disabled,
    ).toBe(true);
    fireEvent.click(screen.getByRole("combobox", { name: t.wf.from }));
    expect(
      within(screen.getByRole("listbox")).queryAllByRole("option"),
    ).toHaveLength(0);
  });

  it("W16:改列名后同步改迁移表旧名(PUT 重写)", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st2")]: () => ({ ...STATUSES[1], name: "已完成" }),
      "PUT /api/projects/P1/transitions": () => [],
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Done")).toBeTruthy());
    const name = screen.getByDisplayValue("Done");
    fireEvent.change(name, { target: { value: "已完成" } });
    fireEvent.blur(name);
    await waitFor(() => expect(callsTo(TRANSITIONS, "PUT")).toHaveLength(1));
    expect(
      JSON.parse(String(callsTo(TRANSITIONS, "PUT")[0]![1]!.body)),
    ).toEqual({
      transitions: [{ from: "Todo", to: "已完成", function: "complete" }],
    });
  });

  it("W17:删除列后清除牵涉该列的迁移(PUT 余下)", async () => {
    route({
      ...baseHandlers(),
      [statusUrl("st2")]: () => ({ ...STATUSES[1], name: "已完成" }),
      "DELETE /api/statuses/st2": () => undefined,
      "PUT /api/projects/P1/transitions": () => [],
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("Done")).toBeTruthy());
    fireEvent.click(screen.getAllByRole("button", { name: "delete" })[1]);
    await waitFor(() => expect(callsTo(TRANSITIONS, "PUT")).toHaveLength(1));
    expect(
      JSON.parse(String(callsTo(TRANSITIONS, "PUT")[0]![1]!.body)),
    ).toEqual({ transitions: [] });
  });

  it("W15:非 embedded 有标题;embedded 无", async () => {
    route(baseHandlers());
    const { unmount } = render(
      <WorkflowEditor
        projectKey="P1"
        open
        onClose={vi.fn()}
        onChanged={vi.fn()}
      />,
    );
    expect(screen.getByText(t.wf.title)).toBeTruthy();
    unmount();
    setup();
    expect(screen.queryByText(t.wf.title)).toBeNull();
  });
});
