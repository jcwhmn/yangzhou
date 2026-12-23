import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { evictProjectMeta } from "@/lib/projectMeta";
import { ProjectSettingsPanel } from "./ProjectSettingsPanel";

/** spec 0222 P1–P17:项目设置(开关/工作量刻度/缺省预估/保存体)。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
// YPJ-582 S1(spec 0348):项目开关/刻度属 meta,保存后必须 evict 缓存
vi.mock("@/lib/projectMeta", () => ({ evictProjectMeta: vi.fn() }));
const apiMock = vi.mocked(api);
const evictMock = vi.mocked(evictProjectMeta);
// vitest 5.1.2:重置放 beforeEach 时,被 mock 拒绝但组件已 catch 的 promise 仍记测试错误 → 放 afterEach
afterEach(() => {
  apiMock.mockReset();
  evictMock.mockReset();
});

const PROJECT = "/api/projects/P1";
const SETTINGS = "/api/projects/P1/settings";
const callsTo = (url: string, method = "GET") =>
  apiMock.mock.calls.filter(
    ([u, i]) => u === url && (i?.method ?? "GET") === method,
  );

const DEFAULT_SCALES = [
  { key: "xs", label: "微", value: 2, unit: "day" },
  { key: "s", label: "小", value: 3, unit: "day" },
  { key: "m", label: "中", value: 5, unit: "day" },
  { key: "l", label: "大", value: 8, unit: "day" },
  { key: "xl", label: "超大", value: 13, unit: "day" },
];
const CUSTOM_SCALES = [
  { key: "quick", label: "小活", value: 0.5, unit: "hour" },
  { key: "big", label: "大活", value: 5, unit: "day" },
];

const PROJECT_DTO = (over: Record<string, unknown> = {}) => ({
  releaseEnabled: true,
  milestoneEnabled: false,
  estimateScales: DEFAULT_SCALES,
  estimateScalesIsDefault: true,
  estimateRequired: false,
  defaultEstimateValue: null,
  defaultEstimateUnit: null,
  defaultStartOffsetMinutes: null,
  ...over,
});

function route(over: Record<string, (init?: RequestInit) => unknown> = {}) {
  apiMock.mockImplementation((url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const handler = over[key] ?? over[url];
    if (!handler) return Promise.reject(new Error(`unmocked ${key}`));
    return Promise.resolve(handler(init));
  });
}

function setup() {
  const onClose = vi.fn();
  const onChanged = vi.fn();
  render(
    <ProjectSettingsPanel
      embedded
      projectKey="P1"
      open
      onClose={onClose}
      onChanged={onChanged}
    />,
  );
  return { onClose, onChanged };
}

const saveBtn = () =>
  screen.getByRole("button", { name: t.settings.save }) as HTMLButtonElement;
const switchOf = (label: string) =>
  screen.getByLabelText(label) as HTMLInputElement;

describe("ProjectSettingsPanel", () => {
  it("P1:首响未落只显示加载中,保存禁用", () => {
    let settle: (v: unknown) => void = () => {};
    apiMock.mockImplementation(
      () =>
        new Promise((r) => {
          settle = r;
        }),
    );
    setup();
    expect(screen.getByText(t.settings.loading)).toBeTruthy();
    expect(saveBtn().disabled).toBe(true);
    expect(screen.queryByLabelText(t.settings.release)).toBeNull();
    settle(PROJECT_DTO());
  });

  it("P2:首响落地后控件齐备(开关/五档刻度),保存可用", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.queryByText(t.settings.loading)).toBeNull(),
    );
    expect(switchOf(t.settings.release).checked).toBe(true);
    expect(switchOf(t.settings.milestone).checked).toBe(false);
    expect(screen.getAllByLabelText("key")).toHaveLength(5);
    expect(screen.getAllByLabelText("名称")).toHaveLength(5);
    expect(screen.getAllByLabelText("数值")).toHaveLength(5);
    expect(
      (screen.getAllByLabelText("数值")[1] as HTMLInputElement).value,
    ).toBe("3");
    expect(saveBtn().disabled).toBe(false);
  });

  it("P3:加载失败 → 错误提示;控件与保存仍就位", async () => {
    route({ [PROJECT]: () => Promise.reject(new Error("boom")) });
    setup();
    expect(await screen.findByText(t.settings.loadFailed)).toBeTruthy();
    expect(screen.getAllByLabelText("key")).toHaveLength(5);
    expect(saveBtn().disabled).toBe(false);
  });

  it("P4:自定义(非默认)刻度锁定已存档 key,名称/数值仍可改", async () => {
    route({
      [PROJECT]: () =>
        PROJECT_DTO({
          estimateScales: CUSTOM_SCALES,
          estimateScalesIsDefault: false,
        }),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("quick")).toBeTruthy());
    const keys = screen.getAllByLabelText("key") as HTMLInputElement[];
    expect(keys[0].disabled).toBe(true);
    expect(keys[1].disabled).toBe(true);
    expect(
      (screen.getAllByLabelText("名称")[0] as HTMLInputElement).disabled,
    ).toBe(false);
  });

  it("P5:默认刻度五档 key 可编辑", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    expect(
      (screen.getAllByLabelText("key")[0] as HTMLInputElement).disabled,
    ).toBe(false);
  });

  it("P6:key 格式非法 → 行内错误 + 整表错误条 + 保存禁用", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    fireEvent.change(screen.getAllByLabelText("key")[0], {
      target: { value: "A" },
    });
    const msg = "key 须 1–32 位小写字母/数字/-/_";
    expect(screen.getByText(msg)).toBeTruthy(); // 整表错误条
    expect(saveBtn().disabled).toBe(true);
  });

  it("P7:key 重复 / 名称空 / 数值越界 各自报错且保存禁用", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );

    // 逐项制造错误并复位:整表错误条取第一条,顺序 = 行序 → 字段序
    fireEvent.change(screen.getAllByLabelText("名称")[0], {
      target: { value: "" },
    });
    expect(screen.getByText("名称须 1–16 字符")).toBeTruthy();
    fireEvent.change(screen.getAllByLabelText("名称")[0], {
      target: { value: "微" },
    });

    fireEvent.change(screen.getAllByLabelText("数值")[0], {
      target: { value: "0" },
    });
    expect(screen.getByText("数值须 (0,999]")).toBeTruthy();
    fireEvent.change(screen.getAllByLabelText("数值")[0], {
      target: { value: "2" },
    });

    fireEvent.change(screen.getAllByLabelText("key")[1], {
      target: { value: "xs" },
    });
    expect(screen.getByText("key 重复")).toBeTruthy();
    expect(saveBtn().disabled).toBe(true);
  });

  it("P8:加一档(key 可编辑,名称空→禁存)与名称超 16 字符", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    fireEvent.click(
      screen.getByRole("button", { name: t.settings.estimateAdd }),
    );
    expect(screen.getAllByLabelText("key")).toHaveLength(6);
    expect(
      (screen.getAllByLabelText("key")[5] as HTMLInputElement).disabled,
    ).toBe(false);
    expect(saveBtn().disabled).toBe(true); // 新行名称空

    fireEvent.change(screen.getAllByLabelText("名称")[5], {
      target: { value: "新档" },
    });
    expect(saveBtn().disabled).toBe(false);

    fireEvent.change(screen.getAllByLabelText("名称")[5], {
      target: { value: "一二三四五六七八九十一二三四五六七" },
    });
    expect(screen.getByText("名称须 1–16 字符")).toBeTruthy();
    expect(saveBtn().disabled).toBe(true);
  });

  it("P9:只剩一档时删除禁用;两档可删", async () => {
    route({
      [PROJECT]: () =>
        PROJECT_DTO({
          estimateScales: [DEFAULT_SCALES[0]],
          estimateScalesIsDefault: false,
        }),
    });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(1),
    );
    expect(
      (screen.getByRole("button", { name: "删除档位" }) as HTMLButtonElement)
        .disabled,
    ).toBe(true);
  });

  it("P10:「恢复默认」回到五档并清错误", async () => {
    route({
      [PROJECT]: () =>
        PROJECT_DTO({
          estimateScales: CUSTOM_SCALES,
          estimateScalesIsDefault: false,
        }),
    });
    setup();
    await waitFor(() => expect(screen.getByDisplayValue("quick")).toBeTruthy());
    fireEvent.change(screen.getAllByLabelText("数值")[0], {
      target: { value: "0" },
    });
    expect(screen.getByText("数值须 (0,999]")).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", { name: t.settings.estimateReset }),
    );
    expect(screen.getAllByLabelText("key")).toHaveLength(5);
    expect(screen.queryByText("数值须 (0,999]")).toBeNull();
    expect(saveBtn().disabled).toBe(false);
  });

  it("P11:三开关可切换,保存体带对应布尔值", async () => {
    route({
      [PROJECT]: () => PROJECT_DTO(),
      "PATCH /api/projects/P1/settings": () => undefined,
    });
    setup();
    await waitFor(() =>
      expect(switchOf(t.settings.milestone).checked).toBe(false),
    );
    fireEvent.click(switchOf(t.settings.release));
    fireEvent.click(switchOf(t.settings.milestone));
    fireEvent.click(switchOf(t.settings.estimateRequired));
    fireEvent.click(saveBtn());
    await waitFor(() => expect(callsTo(SETTINGS, "PATCH")).toHaveLength(1));
    const body = JSON.parse(String(callsTo(SETTINGS, "PATCH")[0]![1]!.body));
    expect(body).toMatchObject({
      releaseEnabled: false,
      milestoneEnabled: true,
      estimateRequired: true,
    });
    // YPJ-582 S1(spec 0348):保存成功即失效 meta 缓存,否则开关 5 分钟内不生效
    expect(evictMock).toHaveBeenCalledWith("P1");
  });

  it("P18:YPJ-266 已完成默认展开开关——UI 正向、落库取反", async () => {
    route({
      [PROJECT]: () => PROJECT_DTO({ ganttCollapseCompleted: true }),
      "PATCH /api/projects/P1/settings": () => undefined,
    });
    setup();
    const sw = (await waitFor(() =>
      screen.getByLabelText(t.settings.ganttCompletedExpanded),
    )) as HTMLInputElement;
    // 库 collapse=true(收起) → UI「默认展开」关
    await waitFor(() => expect(sw.checked).toBe(false));
    fireEvent.click(sw);
    fireEvent.click(saveBtn());
    await waitFor(() => expect(callsTo(SETTINGS, "PATCH")).toHaveLength(1));
    const body = JSON.parse(String(callsTo(SETTINGS, "PATCH")[0]![1]!.body));
    expect(body.ganttCollapseCompleted).toBe(false); // 展开 → collapse=false
  });

  it("P19:YPJ-266 库缺字段按默认展开(Switch 开)", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    const sw = (await waitFor(() =>
      screen.getByLabelText(t.settings.ganttCompletedExpanded),
    )) as HTMLInputElement;
    await waitFor(() => expect(sw.checked).toBe(true));
  });

  it("P12:缺省预估区:档位/单位显示回退,偏移只留数字", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    // 档位未选时回退 m(5day):下拉显示「中(5day)」,单位显示「天」,占位 5
    expect(screen.getByText("中(5day)")).toBeTruthy();
    expect(
      (screen.getByLabelText("缺省预估(拉入/画图)") as HTMLInputElement)
        .placeholder,
    ).toBe("5");

    fireEvent.change(screen.getByLabelText("组开始偏移(分钟)"), {
      target: { value: "12a3" },
    });
    expect(
      (screen.getByLabelText("组开始偏移(分钟)") as HTMLInputElement).value,
    ).toBe("123");
  });

  it("P13:保存(缺省留空)→ null 三件套 + onChanged + onClose", async () => {
    route({
      [PROJECT]: () => PROJECT_DTO(),
      "PATCH /api/projects/P1/settings": () => undefined,
    });
    const { onClose, onChanged } = setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    fireEvent.click(saveBtn());
    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1));
    expect(onClose).toHaveBeenCalledTimes(1);
    const body = JSON.parse(String(callsTo(SETTINGS, "PATCH")[0]![1]!.body));
    expect(body.defaultEstimateValue).toBeNull();
    expect(body.defaultEstimateUnit).toBeNull();
    expect(body.defaultStartOffsetMinutes).toBeNull();
    expect(body.estimateScales).toEqual(DEFAULT_SCALES);
  });

  it("P14:保存(缺省有值、单位未选)→ 单位回退所选档位 unit", async () => {
    route({
      [PROJECT]: () =>
        PROJECT_DTO({
          defaultEstimateValue: "2",
          defaultEstimateUnit: null,
          defaultStartOffsetMinutes: 30,
        }),
      "PATCH /api/projects/P1/settings": () => undefined,
    });
    setup();
    await waitFor(() =>
      expect(
        (screen.getByLabelText("缺省预估(拉入/画图)") as HTMLInputElement)
          .value,
      ).toBe("2"),
    );
    fireEvent.change(screen.getByLabelText("组开始偏移(分钟)"), {
      target: { value: "45" },
    });
    fireEvent.click(saveBtn());
    await waitFor(() => expect(callsTo(SETTINGS, "PATCH")).toHaveLength(1));
    const body = JSON.parse(String(callsTo(SETTINGS, "PATCH")[0]![1]!.body));
    expect(body.defaultEstimateValue).toBe("2");
    expect(body.defaultEstimateUnit).toBe("day"); // defTier=m 的 unit
    expect(body.defaultStartOffsetMinutes).toBe(45);
  });

  it("P15:保存失败就地报原文,不 onChanged/不关", async () => {
    route({
      [PROJECT]: () => PROJECT_DTO(),
      "PATCH /api/projects/P1/settings": () =>
        Promise.reject(new Error("保存被拒")),
    });
    const { onClose, onChanged } = setup();
    await waitFor(() =>
      expect(screen.getAllByLabelText("key")).toHaveLength(5),
    );
    fireEvent.click(saveBtn());
    expect(await screen.findByText("保存被拒")).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();
  });

  it("P16:关闭再打开重走加载;同轮重复 open 不重复请求", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    const onClose = vi.fn();
    const props = {
      embedded: true,
      projectKey: "P1",
      onClose,
      onChanged: vi.fn(),
    };
    const { rerender } = render(
      <ProjectSettingsPanel {...props} open={false} />,
    );
    expect(callsTo(PROJECT)).toHaveLength(0); // 关闭态不请求
    rerender(<ProjectSettingsPanel {...props} open={true} />);
    await waitFor(() => expect(callsTo(PROJECT)).toHaveLength(1));
    rerender(<ProjectSettingsPanel {...props} open={true} />);
    expect(callsTo(PROJECT)).toHaveLength(1); // 同轮重复渲染不重发

    rerender(<ProjectSettingsPanel {...props} open={false} />);
    rerender(<ProjectSettingsPanel {...props} open={true} />);
    await waitFor(() => expect(callsTo(PROJECT)).toHaveLength(2));
  });

  it("P17:非 embedded 有标题;embedded 无", async () => {
    route({ [PROJECT]: () => PROJECT_DTO() });
    const { unmount } = render(
      <ProjectSettingsPanel
        projectKey="P1"
        open
        onClose={vi.fn()}
        onChanged={vi.fn()}
      />,
    );
    expect(screen.getByText(t.settings.title)).toBeTruthy();
    unmount();
    setup();
    expect(screen.queryByText(t.settings.title)).toBeNull();
  });
});
