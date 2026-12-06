import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { MilestonePage } from "./MilestonePage";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

vi.mock("next/navigation", () => ({ useParams: () => ({ key: "P1" }) }));

// YPJ-326:侧栏 + 直达——URL 带 create=1 时名称输入框自动聚焦(创建表单常驻)
function mountWithSearch(search: string) {
  window.history.replaceState({}, "", `/p/P1/milestones${search}`);
  apiMock.mockResolvedValue([]); // GET milestones / members
  render(<MilestonePage />);
}

describe("MilestonePage create 直达", () => {
  it("create=1:名称输入框自动聚焦", () => {
    mountWithSearch("?create=1");
    expect(document.activeElement).toBe(
      screen.getByLabelText(t.milestone.createName),
    );
  });

  it("无 create 参数:不聚焦", () => {
    mountWithSearch("");
    expect(document.activeElement).not.toBe(
      screen.getByLabelText(t.milestone.createName),
    );
  });
});
