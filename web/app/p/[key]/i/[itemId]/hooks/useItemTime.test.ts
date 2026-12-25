import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

import { api } from "@/lib/api";
import { t } from "@/lib/texts";

import type { SuggestedEntry, TimeEntry } from "../types";
import { useItemTime } from "./useItemTime";

vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const entry = (id: string): TimeEntry => ({
  timeEntryId: id,
  member: "alice",
  startedAt: "2026-12-02T09:00:00Z",
  endedAt: null,
  minutes: 0,
  note: null,
  source: "manual",
});

const suggestion = (ref: string): SuggestedEntry => ({
  repo: "r",
  ref,
  commitCount: 2,
  startedAt: "2026-12-02T08:00:00Z",
  endedAt: "2026-12-02T10:00:00Z",
  note: `n-${ref}`,
});

const setup = () => {
  const setError = vi.fn();
  const reloadItem = vi.fn(async () => {});
  const hook = renderHook(() => useItemTime("I1", setError, reloadItem));
  return { ...hook, setError, reloadItem };
};

beforeEach(() => {
  apiMock.mockReset();
  apiMock.mockImplementation(async (url) => {
    if (String(url).endsWith("/phase-durations")) {
      return {
        itemId: "I1",
        asOf: "2026-12-27T10:00:00Z",
        totalSeconds: 0,
        phases: [],
        byStatus: [],
      };
    }
    return {
      entries: [entry("E1")],
      totalMinutes: 30,
      humanMinutes: 30,
      branchSpanMinutes: 0,
    };
  });
});

describe("useItemTime", () => {
  it("itemId 为空:挂载不拉工时", async () => {
    const setError = vi.fn();
    const reloadItem = vi.fn(async () => {});
    renderHook(() => useItemTime("", setError, reloadItem));
    expect(apiMock).not.toHaveBeenCalled();
  });

  it("非 Error 失败统一兜底文案", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    apiMock.mockRejectedValueOnce("x");
    await result.current.loadSuggestions();
    apiMock.mockRejectedValueOnce("x");
    await result.current.logSuggestion(suggestion("r"));
    apiMock.mockRejectedValueOnce("x");
    await result.current.stopTimer("E");
    apiMock.mockRejectedValueOnce("x");
    result.current.setManualMinutes("5");
    await waitFor(() => expect(result.current.manualMinutes).toBe("5"));
    await result.current.addManual();
    // 每个动作先 setError("") 再落兜底文案 → 4 次非空
    const nonEmpty = setError.mock.calls.map(([m]) => m).filter(Boolean);
    expect(nonEmpty).toEqual([
      t.time.failed,
      t.time.failed,
      t.time.failed,
      t.time.failed,
    ]);
  });

  it("首拉落 timeLog", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.timeLog?.totalMinutes).toBe(30));
    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/time-entries");
  });

  it("startTimer:POST minutes=null 并 reloadItem;失败 setError", async () => {
    const { result, setError, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    await result.current.startTimer();
    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/time-entries", {
      method: "POST",
      body: JSON.stringify({ minutes: null }),
    });
    expect(reloadItem).toHaveBeenCalledTimes(1);

    apiMock.mockRejectedValueOnce(new Error("起不来"));
    await result.current.startTimer();
    expect(setError).toHaveBeenCalledWith("起不来");
    expect(reloadItem).toHaveBeenCalledTimes(1);

    apiMock.mockRejectedValueOnce("x");
    await result.current.startTimer();
    expect(setError).toHaveBeenCalledWith(t.time.failed);
  });

  it("stopTimer:走 stop 端点并 reloadItem;失败 setError", async () => {
    const { result, setError, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    await result.current.stopTimer("E1");
    expect(apiMock).toHaveBeenCalledWith("/api/time-entries/E1/stop", {
      method: "POST",
    });
    expect(reloadItem).toHaveBeenCalledTimes(1);

    apiMock.mockRejectedValueOnce(new Error("停不了"));
    await result.current.stopTimer("E1");
    expect(setError).toHaveBeenCalledWith("停不了");
  });

  it("addManual:非正数不请求;成功清两输入并 reloadItem", async () => {
    const { result, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());
    const before = apiMock.mock.calls.length;

    await result.current.addManual(); // 空串
    result.current.setManualMinutes("0");
    await waitFor(() => expect(result.current.manualMinutes).toBe("0"));
    await result.current.addManual();
    result.current.setManualMinutes("-5");
    await waitFor(() => expect(result.current.manualMinutes).toBe("-5"));
    await result.current.addManual();
    expect(apiMock.mock.calls.length).toBe(before);

    result.current.setManualMinutes("45");
    result.current.setManualNote("  写测试  ");
    await waitFor(() => expect(result.current.manualNote).toBe("  写测试  "));
    await result.current.addManual();

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/time-entries", {
      method: "POST",
      body: JSON.stringify({ minutes: 45, note: "写测试" }),
    });
    await waitFor(() => expect(result.current.manualMinutes).toBe(""));
    expect(result.current.manualNote).toBe("");
    expect(reloadItem).toHaveBeenCalledTimes(1);
  });

  it("addManual 空备注传 null;失败 setError 且输入保留", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    apiMock.mockRejectedValueOnce(new Error("存不了"));
    result.current.setManualMinutes("15");
    await waitFor(() => expect(result.current.manualMinutes).toBe("15"));
    await result.current.addManual();

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/time-entries", {
      method: "POST",
      body: JSON.stringify({ minutes: 15, note: null }),
    });
    expect(setError).toHaveBeenCalledWith("存不了");
    expect(result.current.manualMinutes).toBe("15");
  });

  it("计时起停与补录后重拉工时明细(reloadTimeLog)", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    apiMock.mockClear();
    apiMock.mockImplementation(async (url) => {
      if (String(url).endsWith("/phase-durations")) {
        return {
          itemId: "I1",
          asOf: "2026-12-27T10:00:00Z",
          totalSeconds: 0,
          phases: [],
          byStatus: [],
        };
      }
      return {
        entries: [entry("E1")],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      };
    });

    await result.current.stopTimer("E1");
    await result.current.startTimer();
    result.current.setManualMinutes("10");
    await waitFor(() => expect(result.current.manualMinutes).toBe("10"));
    await result.current.addManual();

    // 每个动作完成后各有一次 GET 明细(停/开/补录 3 次)
    const reloads = apiMock.mock.calls.filter(
      ([u, init]) => u === "/api/items/I1/time-entries" && !init?.method,
    );
    expect(reloads.length).toBe(3);
  });

  it("updateEntry:PATCH 正确 body 并 reloadItem+reloadTimeLog;失败 setError", async () => {
    const { result, setError, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    await result.current.updateEntry("E1", {
      minutes: 45,
      note: null,
    });
    expect(apiMock).toHaveBeenCalledWith("/api/time-entries/E1", {
      method: "PATCH",
      body: JSON.stringify({ minutes: 45, note: null }),
    });
    expect(reloadItem).toHaveBeenCalledTimes(1);
    expect(
      apiMock.mock.calls.some(
        ([u, init]) => u === "/api/items/I1/time-entries" && !init?.method,
      ),
    ).toBe(true);

    await result.current.updateEntry("E1", { confirm: true });
    expect(apiMock).toHaveBeenCalledWith("/api/time-entries/E1", {
      method: "PATCH",
      body: JSON.stringify({ confirm: true }),
    });

    apiMock.mockRejectedValueOnce(new Error("改不了"));
    await result.current.updateEntry("E1", { minutes: 45 });
    expect(setError).toHaveBeenCalledWith("改不了");
  });

  it("deleteEntry:DELETE 并 reloadItem+reloadTimeLog;失败 setError", async () => {
    const { result, setError, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    await result.current.deleteEntry("E1");
    expect(apiMock).toHaveBeenCalledWith("/api/time-entries/E1", {
      method: "DELETE",
    });
    expect(reloadItem).toHaveBeenCalledTimes(1);
    expect(
      apiMock.mock.calls.some(
        ([u, init]) => u === "/api/items/I1/time-entries" && !init?.method,
      ),
    ).toBe(true);

    apiMock.mockRejectedValueOnce(new Error("删不了"));
    await result.current.deleteEntry("E1");
    expect(setError).toHaveBeenCalledWith("删不了");
  });

  it("loadSuggestions:busy 翻转、失败 setError", async () => {
    const { result, setError } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    let resolve!: (v: SuggestedEntry[]) => void;
    apiMock.mockImplementationOnce(() => new Promise((r) => (resolve = r)));
    const pending = result.current.loadSuggestions();
    await waitFor(() => expect(result.current.suggestionsBusy).toBe(true));
    resolve([suggestion("r1")]);
    await pending;
    await waitFor(() =>
      expect(result.current.suggestions?.map((s) => s.ref)).toEqual(["r1"]),
    );
    expect(result.current.suggestionsBusy).toBe(false);

    apiMock.mockRejectedValueOnce(new Error("没有建议"));
    await result.current.loadSuggestions();
    expect(setError).toHaveBeenCalledWith("没有建议");
    expect(result.current.suggestionsBusy).toBe(false);
  });

  it("logSuggestion:POST 带起止与备注、移除该 ref、reloadItem;失败保留", async () => {
    const { result, setError, reloadItem } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());

    apiMock.mockImplementationOnce(async () => [
      suggestion("r1"),
      suggestion("r2"),
    ]);
    await result.current.loadSuggestions();
    await waitFor(() => expect(result.current.suggestions).toHaveLength(2));

    apiMock.mockImplementation(async (url, init) => {
      if (init?.method === "POST") return undefined;
      return {
        entries: [entry("E1")],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      };
    });
    await result.current.logSuggestion(suggestion("r1"));

    expect(apiMock).toHaveBeenCalledWith("/api/items/I1/time-entries", {
      method: "POST",
      body: JSON.stringify({
        minutes: null,
        startedAt: "2026-12-02T08:00:00Z",
        endedAt: "2026-12-02T10:00:00Z",
        note: "n-r1",
      }),
    });
    await waitFor(() =>
      expect(result.current.suggestions?.map((s) => s.ref)).toEqual(["r2"]),
    );
    expect(reloadItem).toHaveBeenCalledTimes(1);

    apiMock.mockRejectedValueOnce(new Error("落不了"));
    await result.current.logSuggestion(suggestion("r2"));
    expect(setError).toHaveBeenCalledWith("落不了");
    expect(result.current.suggestions?.map((s) => s.ref)).toEqual(["r2"]);
  });

  it("logSuggestion 无建议列表时也安全(prev ?? [])", async () => {
    const { result } = setup();
    await waitFor(() => expect(result.current.timeLog).not.toBeNull());
    await result.current.logSuggestion(suggestion("rx"));
    await waitFor(() => expect(result.current.suggestions).toEqual([]));
  });

  it("阶段历时:首拉落 phaseDurations,失败置 phaseError 不走全局 setError", async () => {
    const phase = {
      itemId: "I1",
      asOf: "2026-12-27T10:00:00Z",
      totalSeconds: 3600,
      phases: [],
      byStatus: [],
    };
    apiMock.mockImplementation(async (url) => {
      if (String(url).endsWith("/phase-durations")) return phase;
      return {
        entries: [entry("E1")],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      };
    });
    const ok = setup();
    await waitFor(() =>
      expect(ok.result.current.phaseDurations?.totalSeconds).toBe(3600),
    );
    expect(ok.result.current.phaseError).toBe(false);

    apiMock.mockImplementation(async (url) => {
      if (String(url).endsWith("/phase-durations")) throw new Error("炸");
      return {
        entries: [entry("E1")],
        totalMinutes: 30,
        humanMinutes: 30,
        branchSpanMinutes: 0,
      };
    });
    const bad = setup();
    await waitFor(() => expect(bad.result.current.phaseError).toBe(true));
    expect(bad.setError).not.toHaveBeenCalled();
  });

  it("阶段历时:票状态变化重拉", async () => {
    const setError = vi.fn();
    const noop = vi.fn(async () => {});
    const hook = renderHook(
      ({ status }) => useItemTime("I1", setError, noop, undefined, status),
      { initialProps: { status: "To Do" } },
    );
    await waitFor(() => expect(hook.result.current.timeLog).not.toBeNull());
    const before = apiMock.mock.calls.filter(([u]) =>
      String(u).endsWith("/phase-durations"),
    ).length;
    hook.rerender({ status: "QA" });
    await waitFor(() =>
      expect(
        apiMock.mock.calls.filter(([u]) =>
          String(u).endsWith("/phase-durations"),
        ).length,
      ).toBe(before + 1),
    );
  });
});
