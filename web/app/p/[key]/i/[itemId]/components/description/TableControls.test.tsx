/** YPJ-615(spec 0385 S3 §2.9):表格浮动控件接线(增删行列/移列/表头/删表)。 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import type { Editor } from "@tiptap/react";
import type { Node as PMNode } from "@tiptap/pm/model";
import TableControls from "./TableControls";
import {
  createHeadlessEditor,
  findTableElement,
} from "@/lib/content/descriptionEditor";
import { GOLDEN } from "@/lib/content/roundtripFixtures";
import { t } from "@/lib/texts";

// jsdom 缺 getClientRects:floating-ui 定位 + ProseMirror scrollToSelection 都要,只在本文件补桩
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

const editors: Editor[] = [];
afterEach(() => {
  while (editors.length) editors.pop()?.destroy();
});

/** 第 row 行第 col 列单元格内的文本位置 */
function cellPos(e: Editor, row: number, col: number) {
  const table = e.state.doc.firstChild!;
  let pos = 1;
  for (let r = 0; r < row; r += 1) pos += table.child(r).nodeSize;
  pos += 1;
  const rowNode = table.child(row);
  for (let c = 0; c < col; c += 1) pos += rowNode.child(c).nodeSize;
  return pos + 2;
}

function setup(row = 1, col = 0) {
  const e = createHeadlessEditor(GOLDEN.G2); // 2 列 × 3 行(表头 + 2 数据行)
  editors.push(e);
  e.commands.setTextSelection(cellPos(e, row, col));
  const tableEl = findTableElement(e)!;
  const utils = render(
    <TableControls editor={e} tableEl={tableEl} revision={0} />,
  );
  return { ...utils, e };
}

const table = (e: Editor): PMNode => e.state.doc.firstChild!;
const cellTexts = (e: Editor, row: number) =>
  Array.from(
    { length: table(e).child(row).childCount },
    (_, c) => table(e).child(row).child(c).textContent,
  );

describe("TableControls", () => {
  it("渲染 10 个控件且可访问(a11y:aria-label + 图标按钮)", () => {
    const { e } = setup();
    const bar = screen.getByRole("toolbar", { name: t.markdown.tableToolbar });
    const names = Array.from(bar.querySelectorAll("button")).map((b) =>
      b.getAttribute("aria-label"),
    );
    for (const label of Object.values(t.markdown.tableTool))
      expect(names).toContain(label);
    expect(names).toHaveLength(10);
    expect(e.state.doc.firstChild?.type.name).toBe("table");
  });

  it("下/上插入行、删行", async () => {
    const { e } = setup();
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.addRowAfter }),
    );
    await waitFor(() => expect(table(e).childCount).toBe(4));
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.addRowBefore }),
    );
    await waitFor(() => expect(table(e).childCount).toBe(5));
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.deleteRow }),
    );
    await waitFor(() => expect(table(e).childCount).toBe(4));
  });

  it("左/右插入列、删列", async () => {
    const { e } = setup(1, 0);
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.addColAfter }),
    );
    await waitFor(() => expect(table(e).child(1).childCount).toBe(3));
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.addColBefore }),
    );
    await waitFor(() => expect(table(e).child(1).childCount).toBe(4));
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.deleteCol }),
    );
    await waitFor(() => expect(table(e).child(1).childCount).toBe(3));
  });

  it("左移/右移列改变列序", async () => {
    const { e } = setup(1, 0);
    expect(cellTexts(e, 1)).toEqual(["1", "2"]);
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.moveColRight }),
    );
    await waitFor(() => expect(cellTexts(e, 1)).toEqual(["2", "1"]));
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.moveColLeft }),
    );
    await waitFor(() => expect(cellTexts(e, 1)).toEqual(["1", "2"]));
  });

  it("表头行切换与删除表格", async () => {
    const { e } = setup(0, 0);
    expect(table(e).child(0).child(0).type.name).toBe("tableHeader");
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.toggleHeader }),
    );
    await waitFor(() =>
      expect(table(e).child(0).child(0).type.name).toBe("tableCell"),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.markdown.tableTool.deleteTable }),
    );
    await waitFor(() =>
      expect(JSON.stringify(e.getJSON())).not.toContain('"type":"table"'),
    );
  });
});
