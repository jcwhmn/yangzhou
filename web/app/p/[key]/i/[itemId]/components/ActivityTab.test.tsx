import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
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
        memberNames={new Map()}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getAllByText(/状态变更/)).toHaveLength(50);
    expect(screen.queryByText(/加载更多/)).toBeNull();
  });

  it("AT2:>50 行首屏 50,点「加载更多」出全部", () => {
    render(
      <ActivityTab
        activity={rows(60)}
        memberNames={new Map()}
        onRestore={async () => {}}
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
        onRestore={async () => {}}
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

/** spec 0341(YPJ-488):刷新按钮在页头 ItemHeader(常驻),活动为空时仍要有空态。 */
describe("ActivityTab 空态", () => {
  it("AR3:空活动显示「暂无活动」", () => {
    render(
      <ActivityTab
        activity={[]}
        memberNames={new Map()}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getByText("暂无活动")).toBeTruthy();
  });
});

// spec 0402(YPJ-634):description_changed 折叠 diff;其他 kind 仍内联(守卫)
describe("ActivityTab · description_changed(spec 0402)", () => {
  it("AT401:description_changed 不再内联全文;恢复入口在展开后才出现(YPJ-653)", () => {
    render(
      <ActivityTab
        activity={[
          makeActivity({
            objectId: "dc",
            kind: "description_changed",
            oldValue: "旧全文",
            newValue: "新全文",
          }),
        ]}
        memberNames={new Map()}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getByText(/描述已修改/)).toBeTruthy();
    expect(screen.queryByText(/旧全文/)).toBeNull();
    // YPJ-653(spec 0410):折叠态无按钮,展开后才出
    expect(screen.queryByRole("button")).toBeNull();
    fireEvent.click(screen.getByText(/描述已修改/));
    expect(
      screen.getByRole("button", { name: "回到这次修改之前" }),
    ).toBeTruthy();
  });

  it("AT402:status_changed 等仍内联 old→new,无 diff 无恢复", () => {
    render(
      <ActivityTab
        activity={[makeActivity({ objectId: "s1" })]}
        memberNames={new Map()}
        onRestore={async () => {}}
      />,
    );
    expect(screen.getByText(/状态变更: To Do → Doing/)).toBeTruthy();
    expect(screen.queryByText(/描述已修改/)).toBeNull();
    expect(screen.queryByText("恢复此版本")).toBeNull();
  });
});
