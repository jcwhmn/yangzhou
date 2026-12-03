import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { CommentsTab } from "./CommentsTab";
import type { CommentDto } from "../types";

/** spec 0223 CM1–CM5:评论列表/空白禁发/Enter 与 Shift+Enter。 */
const comment = (over: Partial<CommentDto> = {}): CommentDto => ({
  commentId: "c1",
  body: "第一条",
  author: "甲",
  createdAt: "2026-11-20T10:00:00Z",
  ...over,
});

type Props = Parameters<typeof CommentsTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    comments: [],
    newComment: "",
    onCommentChange: vi.fn(),
    onAdd: vi.fn(),
    onRemove: vi.fn(),
    ...over,
  };
  const r = render(<CommentsTab {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<CommentsTab {...props} {...n} />),
  };
}

describe("CommentsTab", () => {
  it("CM1:列表——作者/时间/正文/删除回调", () => {
    const { props } = setup({
      comments: [
        comment(),
        comment({ commentId: "c2", body: "第二条", author: "乙" }),
      ],
    });
    expect(screen.getByText("第一条")).toBeTruthy();
    expect(screen.getByText("第二条")).toBeTruthy();
    expect(screen.getByText(/甲 · /)).toBeTruthy();
    fireEvent.click(screen.getAllByRole("button", { name: "删除" })[1]);
    expect(props.onRemove).toHaveBeenCalledWith("c2");
  });

  it("CM2:空列表只有输入区", () => {
    setup();
    expect(screen.getByText("评论")).toBeTruthy();
    expect(screen.queryAllByRole("button", { name: "删除" })).toHaveLength(0);
    expect(screen.getByPlaceholderText("写评论…")).toBeTruthy();
  });

  it("CM3:空白禁用发送、输入透传", () => {
    const { props, rerender } = setup();
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(true);
    fireEvent.change(screen.getByPlaceholderText("写评论…"), {
      target: { value: "hi" },
    });
    expect(props.onCommentChange).toHaveBeenCalledWith("hi");
    rerender({ newComment: "hi" });
    expect(
      screen.getByRole("button", { name: "发送" }).hasAttribute("disabled"),
    ).toBe(false);
  });

  it("CM4:Enter 发送、Shift+Enter 不发送", () => {
    const { props } = setup({ newComment: "有内容" });
    const input = screen.getByPlaceholderText("写评论…");
    fireEvent.keyDown(input, { key: "Enter", shiftKey: false });
    expect(props.onAdd).toHaveBeenCalledTimes(1);
    fireEvent.keyDown(input, { key: "Enter", shiftKey: true });
    expect(props.onAdd).toHaveBeenCalledTimes(1);
  });

  it("CM5:空白内容按 Enter 不发送", () => {
    const { props } = setup({ newComment: "   " });
    fireEvent.keyDown(screen.getByPlaceholderText("写评论…"), { key: "Enter" });
    expect(props.onAdd).not.toHaveBeenCalled();
  });
});
