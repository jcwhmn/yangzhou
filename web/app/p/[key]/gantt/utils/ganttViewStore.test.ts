import { beforeEach, describe, expect, it } from "vitest";
import { ganttLs } from "../types";
import { patchViewState, readViewState } from "./ganttViewStore";

/** spec 0411 T1–T4:按项目键 / 旧键一次性迁移 / 新键优先 / 局部合并。 */
const LEGACY = "gantt.view";

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
});

describe("ganttViewStore", () => {
  it("T1 键按项目区分,形状如 spec §3", () => {
    expect(ganttLs("A").view).toBe("yz-gantt-view:A");
    expect(ganttLs("B").view).toBe("yz-gantt-view:B");
    expect(ganttLs("A").ppd).toBe("yz-gantt-ppd:A");
    expect(ganttLs("A").titleW).toBe("yz-gantt-title-w:A");
    expect(ganttLs("A").view).not.toBe(ganttLs("B").view);
  });

  it("T2 无新键 + 旧会话键有值 → 读到旧值,且迁移写回新键一次", () => {
    sessionStorage.setItem(
      LEGACY,
      JSON.stringify({ zoom: 12, center: "2026-01-05", scope: "all" }),
    );
    const got = readViewState("A");
    expect(got).toEqual({ zoom: 12, center: "2026-01-05", scope: "all" });
    expect(localStorage.getItem(ganttLs("A").view)).toBe(JSON.stringify(got));
    // 旧键不回删(spec §4)
    expect(sessionStorage.getItem(LEGACY)).not.toBeNull();
  });

  it("T3 已有新键 + 旧键不同值 → 以新键为准,旧键不覆盖", () => {
    localStorage.setItem(ganttLs("A").view, JSON.stringify({ zoom: 7 }));
    sessionStorage.setItem(LEGACY, JSON.stringify({ zoom: 99 }));
    expect(readViewState("A")).toEqual({ zoom: 7 });
    expect(JSON.parse(localStorage.getItem(ganttLs("A").view)!)).toEqual({
      zoom: 7,
    });
  });

  it("T3b 项目间互不串:各自读自己的键", () => {
    localStorage.setItem(ganttLs("A").view, JSON.stringify({ zoom: 7 }));
    localStorage.setItem(ganttLs("B").view, JSON.stringify({ zoom: 21 }));
    expect(readViewState("A").zoom).toBe(7);
    expect(readViewState("B").zoom).toBe(21);
    expect(readViewState("C")).toEqual({});
  });

  it("T4 patchViewState 读-合并-写:只改传入字段,其余保留", () => {
    localStorage.setItem(
      ganttLs("A").view,
      JSON.stringify({ zoom: 7, scope: "all", chain: true }),
    );
    patchViewState("A", { showCompleted: true });
    expect(JSON.parse(localStorage.getItem(ganttLs("A").view)!)).toEqual({
      zoom: 7,
      scope: "all",
      chain: true,
      showCompleted: true,
    });
  });
});
