import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { CreateBranchDialog } from "./CreateBranchDialog";

/** spec 0223 CB1–CB6:repos 拉取、分支名预填、POST 体与错误。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

type Props = Parameters<typeof CreateBranchDialog>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    open: true,
    onClose: vi.fn(),
    projectKey: "YPJ",
    itemNumber: "YPJ-7",
    itemType: "task",
    itemTitle: "Fix the bug",
    itemId: "i1",
    onCreated: vi.fn(),
    ...over,
  };
  const r = render(<CreateBranchDialog {...props} />);
  return {
    props,
    ...r,
    rerender: (n: Partial<Props>) =>
      r.rerender(<CreateBranchDialog {...props} {...n} />),
  };
}

const repos = [{ repoId: "r1", repo: "o/n" }];
const nameInput = () =>
  screen.getByLabelText(t.gh.branchName) as HTMLInputElement;

describe("CreateBranchDialog", () => {
  it("CB1:open=false 不发请求、无 dialog", () => {
    setup({ open: false });
    expect(apiMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("CB2:拉 repos+依赖、默认首仓、ASCII 标题带 slug 与依赖票号", async () => {
    apiMock.mockResolvedValueOnce(repos).mockResolvedValueOnce({
      dependencies: [{ number: "YPJ-5" }, { number: "?" }],
    });
    setup();
    await waitFor(() =>
      expect(nameInput().value).toBe("task/YPJ-7,YPJ-5-fix-the-bug"),
    );
    // 默认仓库回显 = 下拉展示值(repos[0])
    expect(
      (screen.getByLabelText(t.gh.branchRepo) as HTMLInputElement).value,
    ).toBe("o/n");
  });

  it("CB3:依赖失败只用主票号;非 ASCII 标题无 slug", async () => {
    apiMock
      .mockResolvedValueOnce(repos)
      .mockRejectedValueOnce(new Error("dep"));
    const { rerender } = setup();
    await waitFor(() =>
      expect(nameInput().value).toBe("task/YPJ-7-fix-the-bug"),
    );

    apiMock.mockResolvedValueOnce(repos).mockResolvedValueOnce({
      dependencies: [{ number: "YPJ-5" }, { number: "?" }],
    });
    rerender({ itemTitle: "修复缺陷" });
    await waitFor(() => expect(nameInput().value).toBe("task/YPJ-7,YPJ-5"));
  });

  it("CB4:无仓库 → 提示 + 创建禁用", async () => {
    apiMock.mockResolvedValue([]);
    setup();
    await waitFor(() => expect(screen.getByText(t.gh.repoEmpty)).toBeTruthy());
    expect(
      screen
        .getByRole("button", { name: t.gh.branchCreate })
        .hasAttribute("disabled"),
    ).toBe(true);
  });

  it("CB5:创建 → POST 体 trim,成功关闭并回调", async () => {
    apiMock.mockImplementation((url: string, init?: RequestInit) =>
      Promise.resolve(
        init?.method === "POST"
          ? {}
          : url === "/api/projects/YPJ/repos"
            ? repos
            : { dependencies: [] },
      ),
    );
    const { props } = setup();
    await waitFor(() =>
      expect(nameInput().value).toBe("task/YPJ-7-fix-the-bug"),
    );
    fireEvent.change(nameInput(), { target: { value: "  feat/x  " } });
    fireEvent.change(screen.getByLabelText(t.gh.branchBase), {
      target: { value: " main " },
    });
    fireEvent.click(screen.getByRole("button", { name: t.gh.branchCreate }));

    await waitFor(() => expect(props.onCreated).toHaveBeenCalledTimes(1));
    expect(props.onClose).toHaveBeenCalledTimes(1);
    const [url, init] = apiMock.mock.calls.find(
      ([, i]) => i?.method === "POST",
    )!;
    expect(url).toBe("/api/items/i1/branches");
    expect(JSON.parse(String(init?.body))).toEqual({
      repoId: "r1",
      baseBranch: "main",
      name: "feat/x",
    });
  });

  it("CB6:创建失败 → 原始错误、不回调、按钮恢复", async () => {
    apiMock.mockImplementation((url: string, init?: RequestInit) =>
      init?.method === "POST"
        ? Promise.reject(new Error("already exists"))
        : url === "/api/projects/YPJ/repos"
          ? Promise.resolve(repos)
          : Promise.resolve({ dependencies: [] }),
    );
    const { props } = setup();
    await waitFor(() =>
      expect(
        screen
          .getByRole("button", { name: t.gh.branchCreate })
          .hasAttribute("disabled"),
      ).toBe(false),
    );
    fireEvent.click(screen.getByRole("button", { name: t.gh.branchCreate }));
    await waitFor(() =>
      expect(screen.getByText("already exists")).toBeTruthy(),
    );
    expect(props.onClose).not.toHaveBeenCalled();
    expect(props.onCreated).not.toHaveBeenCalled();
    expect(
      screen
        .getByRole("button", { name: t.gh.branchCreate })
        .hasAttribute("disabled"),
    ).toBe(false);
  });
});
