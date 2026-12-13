import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { ReporterPopover } from "./ReporterPopover";

/** spec 0290(YPJ-470):报告人 popover——池成员加载/当前标粗/改人提交/失败就地报错。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const MEMBERS = [
  { memberId: "m1", displayName: "me", virtual: false },
  { memberId: "m2", displayName: "小李", virtual: false },
];

beforeEach(() => apiMock.mockReset());

function setup({ reporter = null as string | null, onChanged = vi.fn() } = {}) {
  apiMock.mockImplementation((url: string) => {
    if (url === "/api/projects/YPJ/members") return Promise.resolve(MEMBERS);
    return Promise.resolve({});
  });
  render(
    <ReporterPopover
      projectKey="YPJ"
      itemId="i1"
      reporter={reporter}
      onChanged={onChanged}
    >
      {(open) => (
        <button type="button" onClick={open}>
          {reporter ?? t.reporter.unrecorded}
        </button>
      )}
    </ReporterPopover>,
  );
  return { onChanged };
}

describe("ReporterPopover", () => {
  it("R1:打开即拉池成员并列出", async () => {
    setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.reporter.unrecorded }),
    );
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith("/api/projects/YPJ/members"),
    );
    expect(await screen.findByText("小李")).toBeTruthy();
    expect(screen.getByText("me")).toBeTruthy();
  });

  it("R2:选人 → PUT /reporter 并通知父级刷新", async () => {
    const { onChanged } = setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.reporter.unrecorded }),
    );
    const option = await screen.findByText("小李");
    fireEvent.click(option);
    await waitFor(() =>
      expect(apiMock).toHaveBeenCalledWith("/api/items/i1/reporter", {
        method: "PUT",
        body: JSON.stringify({ reporterItemId: "m2" }),
      }),
    );
    expect(onChanged).toHaveBeenCalled();
  });

  it("R3:改人失败 → 就地报错且不 onChanged", async () => {
    const { onChanged } = setup();
    apiMock.mockImplementation((url: string, init?: { method?: string }) => {
      if (url === "/api/projects/YPJ/members") return Promise.resolve(MEMBERS);
      if (init?.method === "PUT")
        return Promise.reject(new Error("该成员不在项目成员中"));
      return Promise.resolve({});
    });
    fireEvent.click(
      screen.getByRole("button", { name: t.reporter.unrecorded }),
    );
    fireEvent.click(await screen.findByText("小李"));
    expect(await screen.findByText("该成员不在项目成员中")).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled();
  });
});
