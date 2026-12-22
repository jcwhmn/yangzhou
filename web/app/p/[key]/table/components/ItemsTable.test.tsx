import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import ItemsTable from "./ItemsTable";
import type { ColumnDef, Item, SortKey } from "../shared";

/** spec 0223 IT1–IT7:表头排序回调、13 列分发、分页。 */
const COLS: ColumnDef[] = [
  { id: "number", label: "编号", visible: true },
  { id: "title", label: "标题", visible: true },
  { id: "status", label: "状态", visible: true },
  { id: "assignee", label: "负责人", visible: true },
  { id: "priority", label: "优先级", visible: false },
  { id: "estimate", label: "预估", visible: true },
  { id: "timesheet", label: "工时", visible: false },
  { id: "startDate", label: "开始", visible: true },
  { id: "dueDate", label: "截止", visible: true },
  { id: "startedAt", label: "实际开始", visible: false },
  { id: "completedAt", label: "实际完成", visible: false },
  { id: "overdue", label: "超期", visible: true },
  { id: "feasSignal", label: "可行性", visible: true },
  { id: "blocked", label: "阻塞", visible: false },
  { id: "sprint", label: "Sprint", visible: true },
  { id: "labels", label: "标签", visible: true },
];

const item = (over: Partial<Item> = {}): Item => ({
  itemId: "i1",
  parentNumber: null,
  number: "YPJ-7",
  title: "示例票",
  status: "Doing",
  assignee: null,
  assigneeDisabled: false,
  feasSignal: null,
  startDate: "2026-12-01",
  dueDate: "2026-12-05",
  startedAt: null,
  completedAt: null,
  overdue: false,
  dueSoon: false,
  priority: null,
  estimateValue: null,
  estimateUnit: null,
  blocked: false,
  sprintName: null,
  closeReason: null,
  totalMinutes: 0,
  attributes: [],
  labels: [],
  ...over,
});

type Props = Parameters<typeof ItemsTable>[0];

function setup(over: Partial<Props> = {}) {
  const props: Props = {
    visibleCols: COLS,
    paged: [item()],
    sorts: [],
    onToggleSort: vi.fn(),
    projectKey: "YPJ",
    onAssigneeChanged: vi.fn(),
    count: 1,
    page: 0,
    onPageChange: vi.fn(),
    rowsPerPage: 20,
    onRowsPerPageChange: vi.fn(),
    ...over,
  };
  const r = render(<ItemsTable {...props} />);
  return {
    props,
    rerender: (n: Partial<Props>) =>
      r.rerender(<ItemsTable {...props} {...n} />),
  };
}

describe("ItemsTable", () => {
  it("IT1:排序标签回调(普通/shift)、多列序号", () => {
    const sorts: SortKey[] = [
      { field: "title", dir: "asc" },
      { field: "status", dir: "desc" },
    ];
    const { props } = setup({ sorts });
    // 多列排序时激活列表头带序号 1/2
    const titleHeader = screen.getByText("标题").closest("span")
      ?.parentElement as HTMLElement;
    expect(within(titleHeader).getByText("1")).toBeTruthy();
    expect(screen.getByText("2")).toBeTruthy();

    fireEvent.click(screen.getByText("状态"));
    expect(props.onToggleSort).toHaveBeenCalledWith("status", false);
    fireEvent.click(screen.getByText("编号"), { shiftKey: true });
    expect(props.onToggleSort).toHaveBeenCalledWith("number", true);
  });

  it("IT2:number/title 列——编号「子 ← 父」与表格来源链接", () => {
    setup({ paged: [item({ parentNumber: "YPJ-1" })] });
    // spec 0306(YPJ-520):子编号在前(大字),父编号在后(小字)
    expect(screen.getByText("" + t.item.parentArrow + " YPJ-1")).toBeTruthy();
    expect(screen.getByText("YPJ-7").closest("a")?.getAttribute("href")).toBe(
      "/p/YPJ/i/YPJ-7?from=table",
    );
    expect(
      screen
        .getByText("" + t.item.parentArrow + " YPJ-1")
        .closest("a")
        ?.getAttribute("href"),
    ).toBe("/p/YPJ/i/YPJ-1");
    expect(screen.getByText("示例票").closest("a")?.getAttribute("href")).toBe(
      "/p/YPJ/i/YPJ-7?from=table",
    );
  });

  it("IT3:状态列——非完成关闭出理由 chip,完成关闭纯文本", () => {
    const { rerender } = setup({
      paged: [item({ status: "Done", closeReason: "wontfix" })],
    });
    expect(screen.getByText(t.closeReason.wontfix)).toBeTruthy();

    rerender({ paged: [item({ status: "Done", closeReason: "done" })] });
    expect(screen.queryByText(t.closeReason.done)).toBeNull();
    expect(screen.getByText("Done")).toBeTruthy();
  });

  it("IT4:各列分发口径(预估/工时/超期/信号/backlog/阻塞/标签)", () => {
    setup({
      paged: [
        item({
          estimateValue: 3,
          estimateUnit: "day",
          totalMinutes: 75,
          overdue: true,
          feasSignal: "GREEN",
          blocked: true,
          labels: ["后端", "前端"],
        }),
      ],
    });
    expect(screen.getByText("3天")).toBeTruthy();
    expect(screen.getByText("1h 15m")).toBeTruthy();
    expect(screen.getByText("是")).toBeTruthy();
    expect(screen.getByText(t.signal.GREEN)).toBeTruthy();
    expect(screen.getByText(t.view.backlog)).toBeTruthy();
    expect(screen.getByText("⛔")).toBeTruthy();
    expect(screen.getByText("后端")).toBeTruthy();
  });

  it("IT5:负责人列——未指派/指派/停用标记", () => {
    const { rerender } = setup();
    expect(screen.getByText(t.assign.none)).toBeTruthy();

    rerender({ paged: [item({ assignee: "甲", assigneeDisabled: true })] });
    expect(screen.getByText("👤 甲")).toBeTruthy();
    expect(screen.getByText(t.assign.assigneeDisabled)).toBeTruthy();
  });

  it("IT6:实际起止列本地化、空值空串", () => {
    setup({
      paged: [
        item({
          startedAt: "2026-11-02T09:00:00",
          completedAt: null,
          dueDate: null,
        }),
      ],
    });
    expect(
      screen.getByText(new Date("2026-11-02T09:00:00").toLocaleString("zh-CN")),
    ).toBeTruthy();
    expect(screen.queryByText("2026-12-05")).toBeNull();
  });

  it("IT7:分页文案与回调", () => {
    const { props } = setup({
      count: 100,
      page: 1,
      rowsPerPage: 20,
      paged: [
        item({ itemId: "i21", number: "YPJ-21" }),
        item({ itemId: "i22", number: "YPJ-22" }),
      ],
    });
    expect(screen.getByText("21-40 / 100")).toBeTruthy();
    const next = screen.getByRole("button", { name: /next page/i });
    fireEvent.click(next);
    expect(props.onPageChange).toHaveBeenCalledWith(2);
    expect(screen.getByText(t.view.perPage)).toBeTruthy();
  });
});

/** YPJ-649(spec 0396):伞票标记只对后端派生 container=true 的行出现。 */
describe("ItemsTable 伞票标记", () => {
  it("CT1:container=true → 标题列出现标记", () => {
    setup({ paged: [item({ container: true })] });
    expect(screen.getByTestId("row-container-tag")).toBeTruthy();
  });

  it("CT2:container 缺省 → 不出现标记", () => {
    setup({ paged: [item()] });
    expect(screen.queryByTestId("row-container-tag")).toBeNull();
  });

  it("CT3:container=false → 不出现标记", () => {
    setup({ paged: [item({ container: false })] });
    expect(screen.queryByTestId("row-container-tag")).toBeNull();
  });
});
