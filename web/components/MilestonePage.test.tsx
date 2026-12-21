import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { MilestonePage } from "./MilestonePage";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

vi.mock("next/navigation", () => ({ useParams: () => ({ key: "P1" }) }));

// YPJ-630(spec 0380 §4 MS1/MS2):行下只读 Markdown 描述
const makeMs = (over: Partial<import("./MilestonePage").Milestone> = {}) => ({
  milestoneId: "m1",
  name: "M1",
  description: null,
  owner: null,
  status: "planned",
  targetDate: null,
  overdue: false,
  dueSoon: false,
  updatedAt: null,
  gateDone: null,
  gateTotal: null,
  ...over,
});

function mountMilestones(ms: ReturnType<typeof makeMs>[]) {
  apiMock.mockResolvedValueOnce(ms); // GET milestones
  apiMock.mockResolvedValueOnce([]); // GET members
  render(<MilestonePage />);
}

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

describe("MilestonePage 行下 Markdown 描述(YPJ-630)", () => {
  it("MS1:描述含 Markdown——行下渲染出语义标题", async () => {
    mountMilestones([makeMs({ description: "# 目标\n\n冲线" })]);
    expect(await screen.findByTestId("milestone-description")).toBeTruthy();
    expect(
      screen.getByRole("heading", { level: 1, name: "目标" }),
    ).toBeTruthy();
  });

  it("MS2:描述为 null——不渲染 MarkdownBody(无空壳)", async () => {
    mountMilestones([makeMs()]);
    await screen.findByText(t.milestone.status.planned);
    expect(screen.queryByTestId("milestone-description")).toBeNull();
  });
});

describe("MilestonePage 描述输入(YPJ-639)", () => {
  it("描述框是多行 textarea,可自然输入换行与表格 Markdown", () => {
    mountWithSearch("");
    const desc = screen.getByLabelText(t.milestone.description);
    expect(desc.tagName).toBe("TEXTAREA");
    fireEvent.change(desc, { target: { value: "目标:\n| a | b |" } });
    expect((desc as HTMLTextAreaElement).value).toBe("目标:\n| a | b |");
  });
});
