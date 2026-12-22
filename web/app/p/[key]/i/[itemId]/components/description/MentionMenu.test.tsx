/** YPJ-619(spec 0400):MentionMenu 接线——首帧 null editor 不崩(QA 实锤回归);挂载拉成员池进 storage。 */
import { cleanup, render, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

// jsdom 缺 getClientRects(slashCommands.test 同款桩)
const zeroRect = {
  x: 0,
  y: 0,
  top: 0,
  left: 0,
  right: 0,
  bottom: 0,
  width: 0,
  height: 0,
  toJSON: () => ({}),
};
const rects = () =>
  [zeroRect] as unknown as DOMRectList & { item: () => DOMRect };
if (!Element.prototype.getClientRects)
  Element.prototype.getClientRects = rects as never;
if (!Range.prototype.getClientRects) Range.prototype.getClientRects = rects;
if (!Range.prototype.getBoundingClientRect)
  Range.prototype.getBoundingClientRect = () => zeroRect as DOMRect;

const { apiMock } = vi.hoisted(() => ({ apiMock: vi.fn() }));
vi.mock("@/lib/api", () => ({ api: apiMock }));

import { createHeadlessEditor } from "@/lib/content/descriptionEditor";
import { mentionStorage } from "@/lib/content/mentionSuggest";
import MentionMenu from "./MentionMenu";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("MentionMenu", () => {
  it("首帧 editor=null 不崩(selector/effect 守卫)", () => {
    apiMock.mockResolvedValue([]);
    expect(() =>
      render(<MentionMenu editor={null as never} projectKey="YPJ" />),
    ).not.toThrow();
  });

  it("挂载拉项目成员池 → candidates 进 storage;失败静默", async () => {
    const e = createHeadlessEditor("");
    apiMock.mockResolvedValue([
      { memberId: "aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb", displayName: "老二" },
    ]);
    render(<MentionMenu editor={e} projectKey="YPJ" />);
    await waitFor(() =>
      expect(mentionStorage(e).candidates).toEqual([
        { id: "aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb", label: "老二" },
      ]),
    );
    expect(apiMock).toHaveBeenCalledWith("/api/projects/YPJ/members");

    const e2 = createHeadlessEditor("");
    apiMock.mockRejectedValue(new Error("network"));
    render(<MentionMenu editor={e2} projectKey="YPJ" />);
    await waitFor(() => expect(apiMock).toHaveBeenCalledTimes(2));
    expect(mentionStorage(e2).candidates).toEqual([]);
  });
});
