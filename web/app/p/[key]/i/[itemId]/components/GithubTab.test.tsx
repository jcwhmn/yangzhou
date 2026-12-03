import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { GithubTab } from "./GithubTab";
import type { CommitBlock } from "../types";

/** spec 0223 GH1–GH6:gitRefs 渲染 + commits 按需加载 + 分支弹窗挂载。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset()); // 0222:重置放 afterEach(rejected mock 放 beforeEach 会记到当前测试)

const BLOCKS: CommitBlock[] = [
  {
    repo: "o/n",
    ref: "feat/x",
    viaPr: true,
    prNumber: 12,
    commits: [
      {
        sha: "abcdef1234",
        message: "fix it",
        author: "甲",
        date: null,
        url: null,
      },
    ],
  },
  { repo: "o/n", ref: "gone", commits: [] },
];

type Props = Parameters<typeof GithubTab>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    projectKey: "YPJ",
    itemId: "i1",
    gitRefs: [],
    itemNumber: "YPJ-7",
    itemType: "task",
    itemTitle: "示例票",
    onCreated: vi.fn(),
    ...over,
  };
  return { props, ...render(<GithubTab {...props} />) };
}

const commitsButton = () =>
  screen.getByRole("button", { name: t.gh.loadCommits });

describe("GithubTab", () => {
  it("GH1:无关联 → 空提示 + 创建分支入口", () => {
    setup();
    expect(screen.getByText(t.gh.gitRefsEmpty)).toBeTruthy();
    expect(screen.getByRole("button", { name: t.gh.branch })).toBeTruthy();
  });

  it("GH2:分支/PR chip 三态与链接", () => {
    const { container } = setup({
      gitRefs: [
        {
          kind: "branch",
          repo: "o/n",
          ref: "feat/x",
          url: "https://gh/feat",
          state: null,
        },
        {
          kind: "pr",
          repo: "o/n",
          ref: "#12",
          url: "https://gh/pr/12",
          state: "merged",
        },
        { kind: "pr", repo: "o/n", ref: "#13", url: null, state: "open" },
      ],
    });
    expect(screen.getByText(t.gh.stateBranch)).toBeTruthy();
    expect(screen.getAllByText(t.gh.statePr)).toHaveLength(2);
    expect(screen.getByText(t.gh.stateMerged)).toBeTruthy();
    expect(screen.getByText(t.gh.stateOpen)).toBeTruthy();
    expect(container.querySelector('a[href="https://gh/pr/12"]')).toBeTruthy();
    expect(container.querySelector('a[href="https://gh/feat"]')).toBeTruthy();
    expect(screen.queryByText("#13")?.closest("a")).toBeNull();
  });

  it("GH3:提交加载——请求一次/加载中禁用/viaPr/短 sha/空块", async () => {
    let resolve!: (v: CommitBlock[]) => void;
    apiMock.mockReturnValue(new Promise((r) => (resolve = r)));
    setup();
    fireEvent.click(commitsButton());
    expect(apiMock).toHaveBeenCalledWith("/api/items/i1/commits");
    expect(commitsButton().hasAttribute("disabled")).toBe(true);

    resolve(BLOCKS);
    await waitFor(() =>
      expect(screen.getByText(/o\/n · feat\/x/)).toBeTruthy(),
    );
    expect(screen.getByText(`${t.gh.viaPr} #12`)).toBeTruthy();
    expect(screen.getByText(/abcdef1 fix it · 甲/)).toBeTruthy();
    expect(screen.getByText(t.gh.noCommits)).toBeTruthy();
    expect(commitsButton().hasAttribute("disabled")).toBe(false);
  });

  it("GH4:加载失败 → 原始错误文案,hint 消失", async () => {
    apiMock.mockRejectedValue(new Error("remote unreachable"));
    setup();
    fireEvent.click(commitsButton());
    await waitFor(() =>
      expect(screen.getByText("remote unreachable")).toBeTruthy(),
    );
    expect(screen.queryByText(t.gh.commitsHint)).toBeNull();
  });

  it("GH5:未加载时显示按需拉取提示", () => {
    setup();
    expect(screen.getByText(t.gh.commitsHint)).toBeTruthy();
    expect(commitsButton().hasAttribute("disabled")).toBe(false);
  });

  it("GH6:点创建分支 → 挂载分支弹窗", async () => {
    apiMock.mockResolvedValue([]);
    setup();
    fireEvent.click(screen.getByRole("button", { name: t.gh.branch }));
    await waitFor(() => expect(screen.getByRole("dialog")).toBeTruthy());
    expect(screen.getByText(t.gh.branchTitle)).toBeTruthy();
  });
});
