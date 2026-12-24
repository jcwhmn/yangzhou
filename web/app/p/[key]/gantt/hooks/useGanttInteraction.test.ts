import { act, renderHook } from "@testing-library/react";
import type { MouseEvent as ReactMouseEvent } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
  TITLE_W_DEFAULT,
  TITLE_W_LS,
  ganttLs,
  TITLE_W_MIN,
  type GanttRow,
} from "../types";
import { useGanttInteraction } from "./useGanttInteraction";

const EMPTY_IDS: string[] = [];

function scrollEl(clientWidth = 800): HTMLDivElement {
  const el = document.createElement("div");
  Object.defineProperty(el, "clientWidth", {
    value: clientWidth,
    configurable: true,
    writable: true,
  });
  return el;
}

const LS_VIEW = ganttLs("P1").view; // YPJ-267:按项目 key
const LS_TW = ganttLs("P1").titleW;

const opts = (
  scrollRef: { current: HTMLDivElement | null },
  extra: Record<string, unknown> = {},
) => ({
  scrollRef: scrollRef as never,
  rows: null as GanttRow[] | null,
  projectKey: "P1", // YPJ-267:按项目 key 持久
  savedView: {},
  zoom: null as number | null,
  center: "2026-01-05",
  scope: "board",
  scopeIds: EMPTY_IDS,
  ...extra,
});

const mouse = (clientX: number) =>
  ({
    preventDefault: vi.fn(),
    clientX,
  }) as unknown as ReactMouseEvent<HTMLDivElement>;

const realWindow: Window = window;

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.clear();
});

afterEach(() => {
  if (typeof window === "undefined") {
    Object.defineProperty(globalThis, "window", {
      value: realWindow,
      configurable: true,
      writable: true,
    });
  }
  vi.restoreAllMocks();
});

describe("useGanttInteraction:标题列宽初值", () => {
  it("localStorage 无值 → 默认 280", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl() })),
    );
    expect(result.current.titleW).toBe(TITLE_W_DEFAULT);
  });

  it("记忆合法值 300 → 300", () => {
    localStorage.setItem(LS_TW, "300");
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl() })),
    );
    expect(result.current.titleW).toBe(300);
  });

  it("记忆低于下限 100 → 回落默认", () => {
    localStorage.setItem(LS_TW, "100");
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl() })),
    );
    expect(result.current.titleW).toBe(TITLE_W_DEFAULT);
  });

  it("记忆坏值 abc → NaN 回落默认", () => {
    localStorage.setItem(LS_TW, "abc");
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl() })),
    );
    expect(result.current.titleW).toBe(TITLE_W_DEFAULT);
  });

  it("无 window(SSR)→ 默认(不读 localStorage)", () => {
    // 窗口句柄只在 useState 初始函数里读:包一层组件,在 hook 调用期间藏 window,
    // 调用返回即复原(否则 react-dom 渲染本身需要 window.event)。
    localStorage.setItem(LS_TW, "300");
    const useAsSsr = () => {
      Object.defineProperty(globalThis, "window", {
        value: undefined,
        configurable: true,
        writable: true,
      });
      const v = useGanttInteraction(opts({ current: null }));
      Object.defineProperty(globalThis, "window", {
        value: realWindow,
        configurable: true,
        writable: true,
      });
      return v;
    };
    const { result } = renderHook(() => useAsSsr());
    expect(result.current.titleW).toBe(TITLE_W_DEFAULT);
  });
});

describe("useGanttInteraction:夹取与落盘", () => {
  it("persistTitleW 写入 state + localStorage", () => {
    const el = scrollEl(800);
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: el })),
    );
    act(() => result.current.persistTitleW(300));
    expect(result.current.titleW).toBe(300);
    expect(localStorage.getItem(LS_TW)).toBe("300");
  });

  it("低于下限 → 夹到 120", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl(800) })),
    );
    act(() => result.current.persistTitleW(50));
    expect(result.current.titleW).toBe(TITLE_W_MIN);
    expect(localStorage.getItem(LS_TW)).toBe(String(TITLE_W_MIN));
  });

  it("超过容器半宽 → 夹到 containerW/2", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl(800) })),
    );
    act(() => result.current.persistTitleW(5000));
    expect(result.current.titleW).toBe(400);
  });

  it("未测宽(containerW=0)→ 上界退化为 120", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: null })),
    );
    act(() => result.current.persistTitleW(300));
    expect(result.current.titleW).toBe(TITLE_W_MIN);
  });
});

describe("useGanttInteraction:测宽", () => {
  it("挂载读到 clientWidth,resize 后重测", () => {
    const el = scrollEl(800);
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: el })),
    );
    expect(result.current.containerW).toBe(800);
    Object.defineProperty(el, "clientWidth", { value: 1000 });
    act(() => {
      window.dispatchEvent(new Event("resize"));
    });
    expect(result.current.containerW).toBe(1000);
  });

  it("scrollRef 为空 → containerW 保持 0、不抛", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: null })),
    );
    expect(result.current.containerW).toBe(0);
  });
});

describe("useGanttInteraction:标题列拖拽", () => {
  it("mousedown 注册 → mousemove 跟随 → mouseup 落盘并摘监听", () => {
    localStorage.setItem(LS_TW, "300");
    const el = scrollEl(800);
    const add = vi.spyOn(window, "addEventListener");
    const remove = vi.spyOn(window, "removeEventListener");
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: el })),
    );

    const down = mouse(100);
    act(() => result.current.onSplitMouseDown(down));
    expect(down.preventDefault).toHaveBeenCalled();
    expect(result.current.splitting).toBe(true);
    expect(add.mock.calls.filter(([ev]) => ev === "mousemove")).toHaveLength(1);
    expect(add.mock.calls.filter(([ev]) => ev === "mouseup")).toHaveLength(1);

    act(() => {
      window.dispatchEvent(new MouseEvent("mousemove", { clientX: 150 }));
    });
    expect(result.current.titleW).toBe(350);

    act(() => {
      window.dispatchEvent(new MouseEvent("mouseup"));
    });
    expect(result.current.splitting).toBe(false);
    expect(localStorage.getItem(LS_TW)).toBe("350");
    expect(remove.mock.calls.filter(([ev]) => ev === "mousemove")).toHaveLength(
      1,
    );

    // 摘监听后再移动不改宽度
    act(() => {
      window.dispatchEvent(new MouseEvent("mousemove", { clientX: 500 }));
    });
    expect(result.current.titleW).toBe(350);
  });

  it("拖拽越过下限 → 不小于 TITLE_W_MIN", () => {
    localStorage.setItem(LS_TW, String(TITLE_W_MIN));
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl(800) })),
    );
    act(() => result.current.onSplitMouseDown(mouse(500)));
    act(() => {
      window.dispatchEvent(new MouseEvent("mousemove", { clientX: 0 }));
    });
    expect(result.current.titleW).toBe(TITLE_W_MIN);
    act(() => {
      window.dispatchEvent(new MouseEvent("mouseup"));
    });
  });

  it("拖拽越过容器半宽 → 不超过 containerW/2", () => {
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: scrollEl(800) })),
    );
    act(() => result.current.onSplitMouseDown(mouse(0)));
    act(() => {
      window.dispatchEvent(new MouseEvent("mousemove", { clientX: 5000 }));
    });
    expect(result.current.titleW).toBe(400);
    act(() => {
      window.dispatchEvent(new MouseEvent("mouseup"));
    });
  });
});

describe("useGanttInteraction:视口存档", () => {
  it("saveView 写 sessionStorage(gantt.view)", () => {
    const el = scrollEl(800);
    el.scrollLeft = 123;
    const { result } = renderHook(() =>
      useGanttInteraction(
        opts({ current: el }, { zoom: 12, savedView: { scope: "board" } }),
      ),
    );
    act(() => result.current.saveView());
    expect(JSON.parse(localStorage.getItem(LS_VIEW) ?? "{}")).toEqual({
      zoom: 12,
      center: "2026-01-05",
      scroll: 123,
      scope: "board",
      scopeIds: [],
    });
  });

  it("saveView 可带 zoom 覆盖:旧闭包里的 zoom 不覆盖新缩放(手测回归)", () => {
    const el = scrollEl(800);
    const { result } = renderHook(() =>
      useGanttInteraction(
        opts({ current: el }, { zoom: 12, savedView: { scope: "board" } }),
      ),
    );
    act(() => result.current.saveView({ zoom: 34 }));
    expect(JSON.parse(localStorage.getItem(LS_VIEW) ?? "{}").zoom).toBe(34);
  });

  it("挂载即落盘一次;scrollRef 为空 → 不写不抛", () => {
    const el = scrollEl(800);
    renderHook(() => useGanttInteraction(opts({ current: el })));
    expect(localStorage.getItem(LS_VIEW)).not.toBeNull();

    sessionStorage.clear();
    localStorage.clear();
    const { result } = renderHook(() =>
      useGanttInteraction(opts({ current: null })),
    );
    act(() => result.current.saveView());
    expect(localStorage.getItem(LS_VIEW)).toBeNull();
  });

  it("存档恢复只一次:挂载拍回 scrollLeft,rows 变化后不重拍", () => {
    const el = scrollEl(800);
    const { rerender } = renderHook(
      ({ rows }: { rows: GanttRow[] | null }) =>
        useGanttInteraction(
          opts({ current: el }, { rows, savedView: { scroll: 123 } }),
        ),
      { initialProps: { rows: null as GanttRow[] | null } },
    );
    expect(el.scrollLeft).toBe(123);

    el.scrollLeft = 999;
    rerender({ rows: [] });
    expect(el.scrollLeft).toBe(999);
  });

  it("scroll 事件 → 用最新 scrollLeft 重写存档", () => {
    const el = scrollEl(800);
    renderHook(() => useGanttInteraction(opts({ current: el })));
    el.scrollLeft = 640;
    act(() => {
      el.dispatchEvent(new Event("scroll"));
    });
    expect(JSON.parse(localStorage.getItem(LS_VIEW) ?? "{}").scroll).toBe(640);
  });
});
