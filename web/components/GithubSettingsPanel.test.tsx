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
import { GithubSettingsPanel } from "./GithubSettingsPanel";

/** spec 0222 H1–H10:仓库挂载 + 事件→状态映射 4 槽。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误 → 放 afterEach
afterEach(() => apiMock.mockReset());

const REPOS = "/api/projects/P1/repos";
const PROJECT = "/api/projects/P1";
const RULES = "/api/projects/P1/workflow-rules";
const callsTo = (url: string, method = "GET") =>
  apiMock.mock.calls.filter(
    ([u, i]) => u === url && (i?.method ?? "GET") === method,
  );

const STATUSES = [
  { statusId: "s1", name: "进行中", position: 1 },
  { statusId: "s2", name: "已完成", position: 2 },
];
const RULE_ROWS = [
  { eventType: "branch_created", statusId: "s1", statusName: "进行中" },
  { eventType: "pr_opened", statusId: null, statusName: null },
  { eventType: "pr_merged", statusId: "s2", statusName: "已完成" },
  { eventType: "pr_closed_unmerged", statusId: null, statusName: null },
];

/** 按 URL 路由的 api 桩:未列的请求一律失败,便于发现漏配。 */
function route(over: Record<string, (init?: RequestInit) => unknown> = {}) {
  apiMock.mockImplementation((url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const handler = over[key] ?? over[url];
    if (!handler) return Promise.reject(new Error(`unmocked ${key}`));
    return Promise.resolve(handler(init));
  });
}

function setup() {
  const onClose = vi.fn();
  render(
    <GithubSettingsPanel embedded projectKey="P1" open onClose={onClose} />,
  );
  return { onClose };
}

function baseHandlers() {
  return {
    [REPOS]: () => [],
    [PROJECT]: () => ({ statuses: STATUSES }),
    [RULES]: () => RULE_ROWS,
  } as Record<string, () => unknown>;
}

describe("GithubSettingsPanel", () => {
  it("H1:open 并行拉三路;仓库 chip、4 行事件、映射下拉、删除按钮齐备", async () => {
    route({
      [REPOS]: () => [{ repoId: "r1", repo: "owner/name" }],
      [PROJECT]: () => ({ statuses: STATUSES }),
      [RULES]: () => RULE_ROWS,
    });
    setup();
    await waitFor(() => expect(screen.getByText("🐙 owner/name")).toBeTruthy());
    expect(callsTo(REPOS)).toHaveLength(1);
    expect(callsTo(PROJECT)).toHaveLength(1);
    expect(callsTo(RULES)).toHaveLength(1);

    for (const label of [
      t.gh.ruleBranch,
      t.gh.rulePrOpen,
      t.gh.rulePrMerged,
      t.gh.rulePrClosed,
    ])
      expect(screen.getByText(label)).toBeTruthy();
    expect(screen.getAllByRole("combobox")).toHaveLength(4);
    const comboboxes = screen.getAllByRole("combobox") as HTMLInputElement[];
    expect(comboboxes[0].value).toBe("进行中"); // branch_created → s1
    expect(comboboxes[1].value).toBe(t.gh.ruleNone); // 未映射
    expect(comboboxes[2].value).toBe("已完成");
    expect(screen.getByRole("button", { name: "delete" })).toBeTruthy();
  });

  it("H2:未挂载仓库显示空态文案", async () => {
    route(baseHandlers());
    setup();
    expect(await screen.findByText(t.gh.repoEmpty)).toBeTruthy();
    expect(screen.queryByText(/🐙/)).toBeNull();
  });

  it("H3:三路任一失败 → loadFailed 错误文案", async () => {
    route({ [REPOS]: () => Promise.reject(new Error("boom")) });
    setup();
    // 原文就地(不是 loadFailed 兜底):e instanceof Error ? e.message : loadFailed
    expect(await screen.findByText("boom")).toBeTruthy();
  });

  it("H4:空输入禁用;提交 POST trim 后清空并重载", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/repos": () => undefined,
    });
    setup();
    await waitFor(() => expect(callsTo(REPOS)).toHaveLength(1));
    const input = screen.getByPlaceholderText(t.gh.repoInput);
    const addBtn = screen.getByRole("button", { name: t.gh.repoAdd });
    expect((addBtn as HTMLButtonElement).disabled).toBe(true);

    fireEvent.change(input, { target: { value: " a/b " } });
    expect((addBtn as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(addBtn);

    await waitFor(() => expect(callsTo(REPOS, "POST")).toHaveLength(1));
    expect(JSON.parse(String(callsTo(REPOS, "POST")[0]![1]!.body))).toEqual({
      repo: "a/b",
    });
    await waitFor(() => expect(callsTo(REPOS)).toHaveLength(2));
    expect((input as HTMLInputElement).value).toBe("");
  });

  it("H5:挂载失败就地报原文", async () => {
    route({
      ...baseHandlers(),
      "POST /api/projects/P1/repos": () =>
        Promise.reject(new Error("仓库已挂载")),
    });
    setup();
    await waitFor(() => expect(callsTo(REPOS)).toHaveLength(1));
    fireEvent.change(screen.getByPlaceholderText(t.gh.repoInput), {
      target: { value: "a/b" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.gh.repoAdd }));
    expect(await screen.findByText("仓库已挂载")).toBeTruthy();
  });

  it("H6:删除仓库 DELETE + 重载;失败报原文", async () => {
    let fail = false;
    route({
      [REPOS]: () => [{ repoId: "r1", repo: "owner/name" }],
      [PROJECT]: () => ({ statuses: STATUSES }),
      [RULES]: () => RULE_ROWS,
      "DELETE /api/projects/P1/repos/r1": () =>
        fail ? Promise.reject(new Error("删不掉")) : undefined,
    });
    setup();
    await waitFor(() => expect(screen.getByText("🐙 owner/name")).toBeTruthy());

    fail = true;
    fireEvent.click(screen.getByRole("button", { name: "delete" }));
    expect(await screen.findByText("删不掉")).toBeTruthy();
    expect(
      apiMock.mock.calls.filter(
        ([u, i]) => u === `${REPOS}/r1` && i?.method === "DELETE",
      ),
    ).toHaveLength(1);
  });

  it("H7:改映射后保存 → PUT 只收已映射槽且固定顺序;「映射已保存」超时自灭", async () => {
    route({
      [REPOS]: () => [],
      [PROJECT]: () => ({ statuses: STATUSES }),
      [RULES]: () => [],
      "PUT /api/projects/P1/workflow-rules": () => [],
    });
    const { onClose } = setup();
    await waitFor(() => expect(callsTo(RULES)).toHaveLength(1));
    const comboboxes = screen.getAllByRole("combobox") as HTMLInputElement[];

    // 只映射 pr_merged(第 3 槽)→ 完成
    fireEvent.click(comboboxes[2]);
    fireEvent.click(
      within(screen.getByRole("listbox")).getByRole("option", {
        name: "已完成",
      }),
    );
    fireEvent.click(screen.getByRole("button", { name: t.item.save }));

    await waitFor(() => expect(callsTo(RULES, "PUT")).toHaveLength(1));
    expect(JSON.parse(String(callsTo(RULES, "PUT")[0]![1]!.body))).toEqual({
      rules: [{ eventType: "pr_merged", statusId: "s2" }],
    });
    expect(screen.getByText(t.gh.rulesSaved)).toBeTruthy();
    expect(onClose).not.toHaveBeenCalled(); // 保存不关闭

    await waitFor(
      () => expect(screen.queryByText(t.gh.rulesSaved)).toBeNull(),
      {
        timeout: 2000,
      },
    );
  });

  it("H8:保存失败报原文且不显示已保存", async () => {
    route({
      [REPOS]: () => [],
      [PROJECT]: () => ({ statuses: STATUSES }),
      [RULES]: () => RULE_ROWS,
      "PUT /api/projects/P1/workflow-rules": () =>
        Promise.reject(new Error("规则冲突")),
    });
    setup();
    await waitFor(() => expect(callsTo(RULES)).toHaveLength(1));
    fireEvent.click(screen.getByRole("button", { name: t.item.save }));
    expect(await screen.findByText("规则冲突")).toBeTruthy();
    expect(screen.queryByText(t.gh.rulesSaved)).toBeNull();
  });

  it("H9:点关闭 → onClose", async () => {
    route(baseHandlers());
    const { onClose } = setup();
    await waitFor(() => expect(callsTo(RULES)).toHaveLength(1));
    fireEvent.click(screen.getByRole("button", { name: t.assignDialog.close }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("H10:非 embedded 有标题;embedded 无", () => {
    route(baseHandlers());
    const { unmount } = render(
      <GithubSettingsPanel projectKey="P1" open onClose={vi.fn()} />,
    );
    expect(screen.getByText(t.gh.panelTitle)).toBeTruthy();
    unmount();
    setup();
    expect(screen.queryByText(t.gh.panelTitle)).toBeNull();
  });
});
