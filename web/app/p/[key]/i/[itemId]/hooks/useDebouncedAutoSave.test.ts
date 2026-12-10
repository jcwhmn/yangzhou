import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useDebouncedAutoSave } from "./useDebouncedAutoSave";

/** spec 0268:即时保存防抖调度(commit 恒取最新引用/invalid 不调度/卸载清计时)。 */
beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("useDebouncedAutoSave", () => {
  it("delay 内连续变更只提交一次,带最新 commit", () => {
    const c1 = vi.fn();
    const { result, rerender } = renderHook(
      ({ commit }: { commit: () => Promise<void> }) =>
        useDebouncedAutoSave(commit, true),
      { initialProps: { commit: c1 } },
    );
    const c2 = vi.fn();
    rerender({ commit: c2 });
    act(() => result.current.schedule());
    act(() => result.current.schedule());
    expect(c1).not.toHaveBeenCalled();
    act(() => vi.advanceTimersByTime(800));
    expect(c2).toHaveBeenCalledTimes(1);
    expect(c1).not.toHaveBeenCalled();
  });

  it("enabled=false(estInvalid)不调度;恢复后下次变更补交", () => {
    const commit = vi.fn();
    const { result, rerender } = renderHook(
      ({ enabled }: { enabled: boolean }) =>
        useDebouncedAutoSave(commit, enabled),
      { initialProps: { enabled: false } },
    );
    act(() => result.current.schedule());
    act(() => vi.advanceTimersByTime(800));
    expect(commit).not.toHaveBeenCalled();
    rerender({ enabled: true });
    act(() => result.current.schedule());
    act(() => vi.advanceTimersByTime(800));
    expect(commit).toHaveBeenCalledTimes(1);
  });

  it("卸载时挂起计时被清除,不提交", () => {
    const commit = vi.fn();
    const { result, unmount } = renderHook(() =>
      useDebouncedAutoSave(commit, true),
    );
    act(() => result.current.schedule());
    unmount();
    act(() => vi.advanceTimersByTime(800));
    expect(commit).not.toHaveBeenCalled();
  });

  it("延迟到期后才提交,期间再次变更重置计时", () => {
    const commit = vi.fn();
    const { result } = renderHook(() => useDebouncedAutoSave(commit, true));
    act(() => result.current.schedule());
    act(() => vi.advanceTimersByTime(500));
    act(() => result.current.schedule());
    act(() => vi.advanceTimersByTime(500));
    expect(commit).not.toHaveBeenCalled();
    act(() => vi.advanceTimersByTime(300));
    expect(commit).toHaveBeenCalledTimes(1);
  });
});

describe("useDebouncedAutoSave pending(spec 0279:flush 判定要看有无未落盘防抖)", () => {
  it("未调度 false → schedule 后 true → 到点提交后 false → cancel 后 false", () => {
    const commit = vi.fn();
    const { result } = renderHook(() => useDebouncedAutoSave(commit, true));
    expect(result.current.pending()).toBe(false);
    act(() => result.current.schedule());
    expect(result.current.pending()).toBe(true);
    act(() => vi.advanceTimersByTime(800));
    expect(commit).toHaveBeenCalledTimes(1);
    expect(result.current.pending()).toBe(false);
    act(() => result.current.schedule());
    expect(result.current.pending()).toBe(true);
    act(() => result.current.cancel());
    expect(result.current.pending()).toBe(false);
  });
});

describe("useDebouncedAutoSave cancel(YPJ-244 e2e 实锤:显式 Save 取代挂起自动提交)", () => {
  it("cancel 后挂起计时清除,不提交", () => {
    const commit = vi.fn();
    const { result } = renderHook(() => useDebouncedAutoSave(commit, true));
    act(() => result.current.schedule());
    act(() => result.current.cancel());
    act(() => vi.advanceTimersByTime(800));
    expect(commit).not.toHaveBeenCalled();
  });

  it("cancel 后可重新 schedule", () => {
    const commit = vi.fn();
    const { result } = renderHook(() => useDebouncedAutoSave(commit, true));
    act(() => result.current.schedule());
    act(() => result.current.cancel());
    act(() => result.current.schedule());
    act(() => vi.advanceTimersByTime(800));
    expect(commit).toHaveBeenCalledTimes(1);
  });
});
