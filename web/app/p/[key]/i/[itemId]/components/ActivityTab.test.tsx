import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ActivityTab } from "./ActivityTab";
import { makeActivity } from "./testUtils";

/** spec 0271(YPJ-388)AT1–AT3:活动页签分页(首屏 50 + 加载更多)+ 新 kind 中文标签。 */
const rows = (n: number) =>
  Array.from({ length: n }, (_, i) => makeActivity({ objectId: `a${i}` }));

describe("ActivityTab", () => {
  it("AT1:≤50 行全渲染且无「加载更多」", () => {
    render(<ActivityTab activity={rows(50)} memberNames={new Map()} />);
    expect(screen.getAllByText(/状态变更/)).toHaveLength(50);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("AT2:>50 行首屏 50,点「加载更多」出全部", () => {
    render(<ActivityTab activity={rows(60)} memberNames={new Map()} />);
    expect(screen.getAllByText(/状态变更/)).toHaveLength(50);
    fireEvent.click(screen.getByText("加载更多(10)"));
    expect(screen.getAllByText(/状态变更/)).toHaveLength(60);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("AT3:新 kind 显示中文标签,不露英文 kind", () => {
    render(
      <ActivityTab
        activity={[
          makeActivity({ objectId: "d", kind: "deleted", oldValue: null }),
          makeActivity({
            objectId: "r",
            kind: "restored",
            oldValue: null,
            newValue: "含 2 个子条目",
          }),
          makeActivity({
            objectId: "t",
            kind: "type_changed",
            oldValue: "task",
            newValue: "bug",
          }),
          makeActivity({
            objectId: "p",
            kind: "priority_changed",
            oldValue: "无",
            newValue: "P1",
          }),
        ]}
        memberNames={new Map()}
      />,
    );
    expect(screen.getByText(/删除/)).toBeTruthy();
    expect(screen.getByText(/恢复: → 含 2 个子条目/)).toBeTruthy();
    expect(screen.getByText(/类型变更: task → bug/)).toBeTruthy();
    expect(screen.getByText(/优先级变更: 无 → P1/)).toBeTruthy();
    expect(
      screen.queryByText(/deleted|restored|type_changed|priority_changed/),
    ).toBeNull();
  });
});
