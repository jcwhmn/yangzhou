import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ActivityTab } from "./ActivityTab";
import { makeActivity } from "./testUtils";

/** spec 0271(YPJ-388)AT1–AT3:活动页签分页(首屏 50 + 加载更多)+ 新 kind 中文标签。 */
const rows = (n: number) =>
  Array.from({ length: n }, (_, i) => makeActivity({ objectId: `a${i}` }));

describe("ActivityTab", () => {
  it("AT1:≤50 行全渲染且无「加载更多」", () => {
    render(
      <ActivityTab
        activity={rows(50)}
        onRefresh={() => {}}
        memberNames={new Map()}
      />,
    );
    expect(screen.getAllByText(/状态变更/)).toHaveLength(50);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("AT2:>50 行首屏 50,点「加载更多」出全部", () => {
    render(
      <ActivityTab
        activity={rows(60)}
        onRefresh={() => {}}
        memberNames={new Map()}
      />,
    );
    expect(screen.getAllByText(/状态变更/)).toHaveLength(50);
    fireEvent.click(screen.getByText("加载更多(10)"));
    expect(screen.getAllByText(/状态变更/)).toHaveLength(60);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("AT3:新 kind 显示中文标签,不露英文 kind", () => {
    render(
      <ActivityTab
        onRefresh={() => {}}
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
          // spec 0273(YPJ-418)
          makeActivity({
            objectId: "ca",
            kind: "checklist_added",
            oldValue: null,
            newValue: "写集成测试",
          }),
          makeActivity({
            objectId: "cr",
            kind: "checklist_removed",
            oldValue: "写集成测试",
            newValue: null,
          }),
          makeActivity({
            objectId: "da",
            kind: "dependency_added",
            oldValue: null,
            newValue: "YPJ-390",
          }),
          makeActivity({
            objectId: "dr",
            kind: "dependency_removed",
            oldValue: "YPJ-390",
            newValue: null,
          }),
          // spec 0274(YPJ-419)
          makeActivity({
            objectId: "mc",
            kind: "milestone_changed",
            oldValue: null,
            newValue: "MVP",
          }),
          makeActivity({
            objectId: "rc",
            kind: "release_changed",
            oldValue: "v1.0",
            newValue: null,
          }),
          // spec 0275(YPJ-417):中性标签 + reason 尾缀;存量行文案在 newValue 天然兼容
          makeActivity({
            objectId: "pp",
            kind: "parent_promoted",
            oldValue: "DET-1",
            newValue: null,
            reason: "detach_manual",
          }),
          makeActivity({
            objectId: "ppo",
            kind: "parent_promoted",
            oldValue: "DET-1",
            newValue: "升为顶层(手动移出)", // 存量行:无 reason,文案仍在 newValue
          }),
          makeActivity({
            objectId: "pd",
            kind: "parent_detached",
            oldValue: "DET-2",
            newValue: null,
            reason: "detach_manual",
          }),
          makeActivity({
            objectId: "pa",
            kind: "parent_attached",
            oldValue: null,
            newValue: "DET-3",
            reason: "attach_manual",
          }),
          // spec 0290(YPJ-470)
          makeActivity({
            objectId: "rp",
            kind: "reported",
            oldValue: "张三",
            newValue: "王五",
          }),
        ]}
        memberNames={new Map()}
      />,
    );
    expect(screen.getByText(/· 删除:/)).toBeTruthy();
    expect(screen.getByText(/恢复: → 含 2 个子条目/)).toBeTruthy();
    expect(screen.getByText(/类型变更: task → bug/)).toBeTruthy();
    expect(screen.getByText(/优先级变更: 无 → P1/)).toBeTruthy();
    expect(screen.getByText(/清单新增: → 写集成测试/)).toBeTruthy();
    expect(screen.getByText(/清单删除: 写集成测试/)).toBeTruthy();
    expect(screen.getByText(/依赖新增: → YPJ-390/)).toBeTruthy();
    expect(screen.getByText(/依赖移除: YPJ-390/)).toBeTruthy();
    expect(screen.getByText(/里程碑变更: → MVP/)).toBeTruthy();
    expect(screen.getByText(/发布变更: v1\.0/)).toBeTruthy();
    // JSX 分段渲染,断言打在整行 Typography 文本上(reason 尾缀紧跟 → )
    expect(screen.getAllByText(/脱离原父/)).toHaveLength(2); // 新行 + 存量行
    expect(screen.getAllByText(/→ \(手动移出\)$/)).toHaveLength(2); // 子/父新行尾缀(new=null)
    expect(screen.getByText(/子条目移出/)).toBeTruthy();
    expect(screen.getByText(/子条目挂入/)).toBeTruthy();
    expect(screen.getByText(/报告人变更: 张三 → 王五/)).toBeTruthy();
    expect(screen.getByText(/\(手动挂入\)/)).toBeTruthy();
    expect(screen.getByText(/升为顶层\(手动移出\)/)).toBeTruthy(); // 存量行:文案在 newValue,无尾缀
    expect(
      screen.queryByText(
        /deleted|restored|type_changed|priority_changed|checklist_|dependency_|milestone_|release_|parent_promoted|parent_attached|parent_detached|reported/,
      ),
    ).toBeNull();
  });
});

/** spec 0341(YPJ-488):活动日志刷新按钮。 */
describe("ActivityTab 刷新", () => {
  it("AR1:点击刷新按钮调 onRefresh 一次", () => {
    const onRefresh = vi.fn();
    render(
      <ActivityTab
        activity={rows(3)}
        onRefresh={onRefresh}
        memberNames={new Map()}
      />,
    );
    fireEvent.click(screen.getByLabelText("刷新"));
    expect(onRefresh).toHaveBeenCalledTimes(1);
  });

  it("AR2:refreshing 时按钮禁用且点击不触发", () => {
    const onRefresh = vi.fn();
    render(
      <ActivityTab
        activity={rows(3)}
        onRefresh={onRefresh}
        refreshing
        memberNames={new Map()}
      />,
    );
    const btn = screen.getByLabelText("刷新");
    expect((btn as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(btn);
    expect(onRefresh).not.toHaveBeenCalled();
  });

  it("AR3:空活动显示空态,刷新按钮仍可用", () => {
    const onRefresh = vi.fn();
    render(
      <ActivityTab
        activity={[]}
        onRefresh={onRefresh}
        memberNames={new Map()}
      />,
    );
    expect(screen.getByText("暂无活动")).toBeTruthy();
    fireEvent.click(screen.getByLabelText("刷新"));
    expect(onRefresh).toHaveBeenCalledTimes(1);
  });
});
