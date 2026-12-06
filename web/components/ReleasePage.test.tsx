import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { ReleasePage } from "./ReleasePage";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

vi.mock("next/navigation", () => ({ useParams: () => ({ key: "P1" }) }));

// YPJ-326:侧栏 + 直达——URL 带 create=1 挂载即开创建弹窗;不带则不开
function mountWithSearch(search: string) {
  window.history.replaceState({}, "", `/p/P1/releases${search}`);
  apiMock.mockResolvedValue([]); // GET releases
  render(<ReleasePage />);
}

describe("ReleasePage create 直达", () => {
  it("create=1:挂载即开创建弹窗", () => {
    mountWithSearch("?create=1");
    expect(screen.getByRole("dialog")).toBeTruthy();
  });

  it("无 create 参数:不开弹窗", () => {
    mountWithSearch("");
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});
