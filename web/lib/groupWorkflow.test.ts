import { describe, expect, it } from "vitest";

import { WF_FN_DICT, wfFnIcon, wfFnLabel } from "./groupWorkflow";

describe("WF_FN_DICT", () => {
  it("动作函数与后端组动作注册表对齐", () => {
    expect(Object.keys(WF_FN_DICT).sort()).toEqual(
      [
        "backward",
        "cancel",
        "complete",
        "forward",
        "reopen",
        "start",
        "switch",
      ].sort(),
    );
  });
});

describe("wfFnLabel", () => {
  it("已知函数返回中文显示名", () => {
    expect(wfFnLabel("start")).toBe("开始");
    expect(wfFnLabel("complete")).toBe("完成");
  });

  it("未知函数回落原值", () => {
    expect(wfFnLabel("explode")).toBe("explode");
  });
});

describe("wfFnIcon", () => {
  it("已知函数返回图标", () => {
    expect(wfFnIcon("start")).toBe("▶");
  });

  it("未知函数回落空串", () => {
    expect(wfFnIcon("explode")).toBe("");
  });
});
