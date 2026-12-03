import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { ItemTypePanel } from "./ItemTypePanel";

/** spec 0222 T1–T9:item 类型增/改名/删(两段确认)。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const LIST = "/api/projects/P1/item-types";
const callsTo = (url: string) => apiMock.mock.calls.filter(([u]) => u === url);

const TYPES = [
  { typeKey: "story", name: "故事" },
  { typeKey: "bug", name: "缺陷" },
];

// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误;
// 移到 afterEach 即不报(实测,spec 0222 As-built)。
afterEach(() => apiMock.mockReset());

function setup(open = true) {
  const onClose = vi.fn();
  const onChanged = vi.fn();
  render(
    <ItemTypePanel
      embedded
      projectKey="P1"
      open={open}
      onClose={onClose}
      onChanged={onChanged}
    />,
  );
  return { onClose, onChanged };
}

describe("ItemTypePanel", () => {
  it("T1:open 拉一次列表,行显示名称+key", async () => {
    apiMock.mockResolvedValue(TYPES);
    const { onChanged } = setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    expect(callsTo(LIST)).toHaveLength(1);
    expect(screen.getByText("故事")).toBeTruthy();
    expect(screen.getByText("story")).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled(); // 读取不触发变更回调
  });

  it("T2:加载失败静默为空列表", async () => {
    apiMock.mockImplementation(() => Promise.reject(new Error("boom")));
    setup();
    await new Promise((r) => setTimeout(r, 0)); // 等拒绝落地,别在 promise 结算前收尾
    expect(screen.queryAllByTestId("item-type-row")).toHaveLength(0);
    expect(screen.queryByText("boom")).toBeNull();
  });

  it("T3:新增按钮空值禁用;提交 trim 后 POST + 清空 + 重载 + onChanged", async () => {
    apiMock.mockImplementation((url, init) =>
      Promise.resolve(
        init?.method === "POST"
          ? undefined
          : [{ typeKey: "goal", name: "目标" }],
      ),
    );
    const { onChanged } = setup();
    const addBtn = screen.getByRole("button", { name: t.itemTypes.add });
    expect((addBtn as HTMLButtonElement).disabled).toBe(true);

    fireEvent.change(screen.getByLabelText(t.itemTypes.key), {
      target: { value: "  goal  " },
    });
    fireEvent.change(screen.getByLabelText(t.itemTypes.nameLabel), {
      target: { value: "  目标  " },
    });
    expect((addBtn as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(addBtn);

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    const post = apiMock.mock.calls.find(
      ([u, i]) => u === LIST && i?.method === "POST",
    );
    expect(post).toBeTruthy();
    expect(JSON.parse(String(post![1]!.body))).toEqual({
      typeKey: "goal",
      name: "目标",
    });
    expect(
      (screen.getByLabelText(t.itemTypes.key) as HTMLInputElement).value,
    ).toBe("");
    expect(
      (screen.getByLabelText(t.itemTypes.nameLabel) as HTMLInputElement).value,
    ).toBe("");
    expect(callsTo(LIST).filter(([, i]) => !i?.method)).toHaveLength(2); // 初始 + 新增后重载
  });

  it("T4:新增失败就地报错,输入保留", async () => {
    apiMock.mockImplementation((_u, init) =>
      init?.method === "POST"
        ? Promise.reject(new Error("typeKey 冲突"))
        : Promise.resolve(TYPES),
    );
    setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    fireEvent.change(screen.getByLabelText(t.itemTypes.key), {
      target: { value: "story" },
    });
    fireEvent.change(screen.getByLabelText(t.itemTypes.nameLabel), {
      target: { value: "故事2" },
    });
    fireEvent.click(screen.getByRole("button", { name: t.itemTypes.add }));

    expect(await screen.findByText("typeKey 冲突")).toBeTruthy();
    expect(
      (screen.getByLabelText(t.itemTypes.key) as HTMLInputElement).value,
    ).toBe("story");
  });

  it("T5:改名内联输入预填旧名;保存 PATCH trim 后退出、重载、onChanged", async () => {
    apiMock.mockImplementation((_u, init) =>
      Promise.resolve(init?.method === "PATCH" ? undefined : TYPES),
    );
    const { onChanged } = setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    fireEvent.click(screen.getByRole("button", { name: "改名 story" }));
    const input = screen.getByDisplayValue("故事") as HTMLInputElement;
    fireEvent.change(input, { target: { value: " 需求 " } });
    fireEvent.click(screen.getByRole("button", { name: "保存 story" }));

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    const patch = apiMock.mock.calls.find(([, i]) => i?.method === "PATCH");
    expect(patch?.[0]).toBe(`${LIST}/story`);
    expect(JSON.parse(String(patch![1]!.body))).toEqual({ name: "需求" });
    expect(screen.queryByRole("button", { name: "保存 story" })).toBeNull();
    expect(callsTo(LIST).filter(([, i]) => !i?.method)).toHaveLength(2);
  });

  it("T6:改名失败留编辑态并保留输入", async () => {
    apiMock.mockImplementation((_u, init) =>
      init?.method === "PATCH"
        ? Promise.reject(new Error("重名"))
        : Promise.resolve(TYPES),
    );
    setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    fireEvent.click(screen.getByRole("button", { name: "改名 story" }));
    fireEvent.change(screen.getByDisplayValue("故事"), {
      target: { value: "需求" },
    });
    fireEvent.click(screen.getByRole("button", { name: "保存 story" }));

    expect(await screen.findByText("重名")).toBeTruthy();
    expect(screen.getByRole("button", { name: "保存 story" })).toBeTruthy();
    expect((screen.getByDisplayValue("需求") as HTMLInputElement).value).toBe(
      "需求",
    );
  });

  it("T7:删除第一击不发请求,第二击 DELETE + 重载 + onChanged", async () => {
    apiMock.mockImplementation((_u, init) =>
      Promise.resolve(init?.method === "DELETE" ? undefined : TYPES),
    );
    const { onChanged } = setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    const del = screen.getByRole("button", { name: "删除 story" });
    fireEvent.click(del);
    expect(apiMock.mock.calls.some(([, i]) => i?.method === "DELETE")).toBe(
      false,
    );

    fireEvent.click(del);
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    const [url, init] = apiMock.mock.calls.find(
      ([, i]) => i?.method === "DELETE",
    )!;
    expect(url).toBe(`${LIST}/story`);
    expect(init!.method).toBe("DELETE");
  });

  it("T8:删除失败报错并复位确认态(下一次点击仍不删)", async () => {
    let failOnce = true;
    apiMock.mockImplementation((_u, init) => {
      if (init?.method === "DELETE" && failOnce) {
        failOnce = false;
        return Promise.reject(new Error("在用"));
      }
      return Promise.resolve(init?.method === "DELETE" ? undefined : TYPES);
    });
    setup();
    await waitFor(() =>
      expect(screen.getAllByTestId("item-type-row")).toHaveLength(2),
    );
    const del = screen.getByRole("button", { name: "删除 story" });
    fireEvent.click(del);
    fireEvent.click(del);
    expect(await screen.findByText("在用")).toBeTruthy();

    const before = apiMock.mock.calls.filter(
      ([, i]) => i?.method === "DELETE",
    ).length;
    fireEvent.click(screen.getByRole("button", { name: "删除 story" }));
    expect(
      apiMock.mock.calls.filter(([, i]) => i?.method === "DELETE").length,
    ).toBe(before); // 复位后首击只回确认态
  });

  it("T9:非 embedded 有 Dialog 标题;embedded 无", () => {
    apiMock.mockResolvedValue([]);
    const { unmount } = render(
      <ItemTypePanel projectKey="P1" open onClose={vi.fn()} />,
    );
    expect(screen.getByText(t.itemTypes.title)).toBeTruthy();
    unmount();

    setup();
    expect(screen.queryByText(t.itemTypes.title)).toBeNull();
  });
});
