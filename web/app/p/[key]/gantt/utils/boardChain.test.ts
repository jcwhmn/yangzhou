import { describe, expect, it } from "vitest";
import {
  boardChainOrder,
  planEndOf,
  virtualAnchors,
  withChainAnchors,
} from "./boardChain";
import { row as makeRow } from "../components/testUtils";

/** spec 0411 TC1–TC4:看板序 / 计划结束 / 虚拟链 / 注入(显式依赖与显式 start 不被破坏)。 */
const WD: [number, number, boolean] = [9 * 60, 18 * 60, false];

const r = (
  id: string,
  over: Partial<Parameters<typeof makeRow>[0]> = {},
  number = `YPJ-${id}`,
) => makeRow({ itemId: id, number, ...over });

describe("boardChain", () => {
  it("TC1 boardChainOrder:跨列按 statusPosition,列内按 boardOrder,未排过沉底按编号", () => {
    const rows = [
      r("a", { statusPosition: 2, boardOrder: 0 }, "YPJ-1"),
      r("b", { statusPosition: 1, boardOrder: 5 }, "YPJ-2"),
      r("c", { statusPosition: 1, boardOrder: 1 }, "YPJ-3"),
      r("d", { statusPosition: 1, boardOrder: null }, "YPJ-9"),
      r("e", { statusPosition: 1, boardOrder: null }, "YPJ-4"),
    ];
    expect(boardChainOrder(rows).map((x) => x.itemId)).toEqual([
      "c", // pos1, order1
      "b", // pos1, order5
      "e", // pos1, 未排过 → 按编号 YPJ-4
      "d", // pos1, 未排过 → YPJ-9
      "a", // pos2
    ]);
  });

  it("TC2 planEndOf:due 优先 → start+estimate 铺算 → 仅 start → null", () => {
    expect(planEndOf(r("a", { dueDate: "2031-01-05" }), WD)).toBe("2031-01-05");
    // start 09:00 + 8h(9h 窗)→ 当日 17:00
    expect(
      planEndOf(
        r("b", {
          dueDate: null,
          startDate: "2031-01-06T09:00",
          estimateValue: 8,
          estimateUnit: "hour",
        }),
        WD,
      ),
    ).toBe("2031-01-06T17:00");
    // 无 estimate 无 due → start 本身
    expect(
      planEndOf(
        r("c", {
          dueDate: null,
          startDate: "2031-01-06T09:00",
          estimateValue: null,
        }),
        WD,
      ),
    ).toBe("2031-01-06T09:00");
    // 三无 → null
    expect(
      planEndOf(r("d", { dueDate: null, startDate: null }), WD),
    ).toBeNull();
  });

  it("TC3 virtualAnchors:线性推进;无结束的行不推进链(下一个仍接上一个有效结束)", () => {
    const rows = [
      r("a", {
        statusPosition: 0,
        boardOrder: 0,
        dueDate: "2031-01-10",
        startDate: "2031-01-08",
      }),
      r("b", {
        statusPosition: 0,
        boardOrder: 1,
        dueDate: null,
        startDate: null,
      }),
      r("c", {
        statusPosition: 0,
        boardOrder: 2,
        dueDate: "2031-01-20",
        startDate: "2031-01-18",
      }),
    ];
    const m = virtualAnchors(rows, WD);
    expect(m.get("a")).toBeUndefined(); // 第一个无前置
    expect(m.get("b")).toBe("2031-01-10"); // 接 a 的结束
    expect(m.get("c")).toBe("2031-01-10"); // b 无结束 → 仍接 a(不推进)
  });

  it("TC4 withChainAnchors:只补 anchorDate 为 null 的行(D1 甲);显式依赖不动", () => {
    const rows = [
      r("a", { statusPosition: 0, boardOrder: 0, dueDate: "2031-01-10" }),
      r("b", {
        statusPosition: 0,
        boardOrder: 1,
        dueDate: "2031-01-20",
        anchorDate: "2031-01-15T09:00", // 显式依赖锚
      }),
    ];
    const out = withChainAnchors(rows, WD);
    expect(out[0].anchorDate).toBeNull(); // 首行无前置
    expect(out[1].anchorDate).toBe("2031-01-15T09:00"); // 显式依赖优先,不被虚拟锚覆盖
    // 反证:不注入时行对象是同一引用(未开开关不产生新对象)
    expect(withChainAnchors(rows, WD)[0]).toBe(rows[0]);
  });

  it("TC4b withChainAnchors:无显式依赖时补上虚拟锚;显式 start 由渲染层优先(SRS §6.2)", () => {
    const rows = [
      r("a", { statusPosition: 0, boardOrder: 0, dueDate: "2031-01-10" }),
      r("b", {
        statusPosition: 0,
        boardOrder: 1,
        dueDate: "2031-01-20",
        startDate: "2031-01-21",
        anchorDate: null,
      }),
    ];
    const out = withChainAnchors(rows, WD);
    expect(out[1].anchorDate).toBe("2031-01-10");
    expect(out[1].startDate).toBe("2031-01-21"); // start 原样保留,压过锚
  });
});
