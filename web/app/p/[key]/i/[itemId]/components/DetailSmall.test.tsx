import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { t } from "@/lib/texts";
import { ActivityTab } from "./ActivityTab";
import { AttributesTab } from "./AttributesTab";
import { FeasibilityTab } from "./FeasibilityTab";
import { ItemHeader } from "./ItemHeader";
import { RequirementsTab } from "./RequirementsTab";
import { makeItem } from "./testUtils";
import type { Activity, Attribute, AttrRow, Feasibility } from "../types";

/** spec 0223 DS1–DS8:详情页小件(头部/活动/需求/判定/属性)条件渲染。 */
const activity = (over: Partial<Activity> = {}): Activity => ({
  objectId: "a1",
  kind: "status_changed",
  oldValue: "To Do",
  newValue: "Doing",
  actorMemberId: "u1",
  createdAt: "2026-11-20T10:00:00Z",
  ...over,
});

const feasibility = (over: Partial<Feasibility> = {}): Feasibility => ({
  itemId: "i1",
  number: "YPJ-7",
  title: "示例票",
  signal: "GREEN",
  missingCount: 0,
  totalDelta: 0,
  verdicts: [],
  ...over,
});

describe("ItemHeader", () => {
  it("DS1:返回链接、票号、父票链", () => {
    const { container } = render(
      <ItemHeader
        onRefresh={() => {}}
        back={{ href: "/p/YPJ/board", label: "← 返回看板" }}
        item={makeItem({ parentItemId: "p1", parentNumber: "YPJ-1" })}
        keyStr="YPJ"
        nav={null}
      />,
    );
    const backLink = screen.getByText("← 返回看板").closest("a");
    expect(backLink?.getAttribute("href")).toBe("/p/YPJ/board");
    expect(screen.getByText("YPJ-7")).toBeTruthy();
    // spec 0306(YPJ-520):父编号在前 → 改为子在前、父在后小字灰
    const parent = screen
      .getByText("" + t.item.parentArrow + " YPJ-1")
      .closest("a");
    expect(parent?.getAttribute("href")).toBe("/p/YPJ/i/p1");
    expect(container.querySelectorAll("a")).toHaveLength(2);
  });

  it("DS2:nav 仅 total>1 时渲染,prev/next 各自 href", () => {
    const { container, rerender } = render(
      <ItemHeader
        onRefresh={() => {}}
        back={{ href: "/x", label: "返回" }}
        item={makeItem()}
        keyStr="YPJ"
        nav={{ prev: "i0", next: "i2", index: 0, total: 2 }}
      />,
    );
    expect(screen.getByText("1 / 2")).toBeTruthy();
    expect(screen.getByLabelText("previous item").getAttribute("href")).toBe(
      "/p/YPJ/i/i0",
    );
    expect(screen.getByLabelText("next item").getAttribute("href")).toBe(
      "/p/YPJ/i/i2",
    );

    rerender(
      <ItemHeader
        onRefresh={() => {}}
        back={{ href: "/x", label: "返回" }}
        item={makeItem()}
        keyStr="YPJ"
        nav={{ prev: "i0", next: null, index: 0, total: 1 }}
      />,
    );
    expect(screen.queryByText(/1 \/ 1/)).toBeNull();
    expect(screen.queryByLabelText("next item")).toBeNull();
    expect(container.querySelectorAll("a")).toHaveLength(1); // 只剩返回
  });
});

/** spec 0341(YPJ-488):刷新按钮在页头常驻(不依赖页签),refreshing 时禁用。 */
describe("ItemHeader 刷新", () => {
  const header = (
    over: { onRefresh?: () => void; refreshing?: boolean } = {},
  ) => (
    <ItemHeader
      back={{ href: "/x", label: "返回" }}
      item={makeItem()}
      keyStr="YPJ"
      nav={null}
      onRefresh={over.onRefresh ?? (() => {})}
      refreshing={over.refreshing}
    />
  );

  it("AR1:点击刷新调 onRefresh 一次", () => {
    const onRefresh = vi.fn();
    render(header({ onRefresh }));
    fireEvent.click(screen.getByLabelText(t.board.refresh));
    expect(onRefresh).toHaveBeenCalledTimes(1);
  });

  it("AR2:refreshing 时禁用且点击不触发", () => {
    const onRefresh = vi.fn();
    render(header({ onRefresh, refreshing: true }));
    const btn = screen.getByLabelText(t.board.refresh);
    expect((btn as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(btn);
    expect(onRefresh).not.toHaveBeenCalled();
  });
});

describe("ActivityTab", () => {
  it("DS3:actor 兜底 + old→new + kind 中文映射", () => {
    render(
      <ActivityTab
        activity={[
          activity({ objectId: "a1", actorMemberId: null }),
          activity({ objectId: "a2", actorMemberId: "u9" }),
          activity({
            objectId: "a3",
            kind: "created",
            oldValue: null,
            newValue: null,
          }),
        ]}
        memberNames={new Map([["u1", "甲"]])}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getByText(/GitHub · 状态变更: To Do → Doing/)).toBeTruthy();
    expect(screen.getByText(/未知成员 · 状态变更: To Do → Doing/)).toBeTruthy();
    const created = screen.getByText(/甲 · 创建/);
    expect(created.textContent).not.toContain("→");
  });

  it("DS4:空活动只有标题", () => {
    render(
      <ActivityTab
        activity={[]}
        memberNames={new Map()}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getByText("活动日志")).toBeTruthy();
    expect(screen.queryByText(/→/)).toBeNull();
  });
});

describe("RequirementsTab", () => {
  it("DS5:空态 / presence 与 ≥n / 编辑回调", () => {
    const onRequestEdit = vi.fn();
    const { rerender } = render(
      <RequirementsTab requirements={[]} onRequestEdit={onRequestEdit} />,
    );
    expect(screen.getByText("(无需求——判定聚合在上方)")).toBeTruthy();

    rerender(
      <RequirementsTab
        requirements={[
          { attribute: "Kotlin", minLevel: null },
          { attribute: "评审", minLevel: 2 },
        ]}
        onRequestEdit={onRequestEdit}
      />,
    );
    expect(screen.getByText("在场即可")).toBeTruthy();
    expect(screen.getByText("≥2")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "编辑需求" }));
    expect(onRequestEdit).toHaveBeenCalledTimes(1);
  });
});

describe("FeasibilityTab", () => {
  it("DS6:无判定 → 空态 + 零聚合", () => {
    render(
      <FeasibilityTab feasibility={feasibility()} onRequestEdit={vi.fn()} />,
    );
    expect(screen.getByText("(无需求)")).toBeTruthy();
    expect(screen.getByText("缺门 0 · 总差距 0 级")).toBeTruthy();
  });

  it("DS7:有判定 → VerdictLine + 聚合数字;编辑回调", () => {
    const onRequestEdit = vi.fn();
    render(
      <FeasibilityTab
        feasibility={feasibility({
          missingCount: 1,
          totalDelta: 3,
          verdicts: [{ kind: "missing", attribute: "Rust" }],
        })}
        onRequestEdit={onRequestEdit}
      />,
    );
    expect(screen.getByText(t.verdicts.missing("Rust"))).toBeTruthy();
    expect(screen.getByText("缺门 1 · 总差距 3 级")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "编辑需求" }));
    expect(onRequestEdit).toHaveBeenCalledTimes(1);
  });
});

describe("AttributesTab", () => {
  it("DS8:只传 kind=custom、initial 回填、onSave 透传", () => {
    const attributes: Attribute[] = [
      { attributeId: "a1", name: "Kotlin", kind: "custom", leveled: true },
      { attributeId: "a2", name: "角色", kind: "member", leveled: false },
    ];
    const rows: AttrRow[] = [{ attribute: "Kotlin", value: "3" }];
    const onSaveAttrs = vi.fn();
    render(
      <AttributesTab
        attributes={attributes}
        itemAttributes={rows}
        onSaveAttrs={onSaveAttrs}
      />,
    );
    expect(screen.getByText("自定义属性")).toBeTruthy();
    // initial 回填:下拉展示值 = "Kotlin"
    expect(screen.getByDisplayValue("Kotlin")).toBeTruthy();
    // 下拉选项只含 custom
    fireEvent.click(
      screen.getByRole("combobox", { name: t.item.itemAttributes }),
    );
    const options = within(screen.getByRole("listbox")).getAllByRole("option");
    expect(options.map((o) => o.textContent)).toEqual(["Kotlin"]);
    fireEvent.click(options[0]); // 选中即关菜单(菜单开着时其余 UI 被 MUI aria-hidden)

    fireEvent.click(screen.getByRole("button", { name: t.item.save }));
    expect(onSaveAttrs).toHaveBeenCalledWith([
      { attribute: "Kotlin", value: "3" },
    ]);
  });
});
