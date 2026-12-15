import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { ProjectTimePanel } from "./ProjectTimePanel";

/** YPJ-508(spec 0297):时间分区——读取/保存体/前端校验/后端 400 展示。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);
afterEach(() => apiMock.mockReset());

const PROJECT = "/api/projects/P1";
const SETTINGS = "/api/projects/P1/settings";

const DTO = (over: Record<string, unknown> = {}) => ({
  workMode: "work",
  workdayStart: "09:00",
  workdayEnd: "18:00",
  workdayBreakStart: "12:00",
  workdayBreakEnd: "13:00",
  weekStartDay: 2,
  ...over,
});

function route(
  get: () => unknown = () => DTO(),
  patch: () => unknown = () => ({}),
) {
  apiMock.mockImplementation((url: string, init?: RequestInit) => {
    if ((init?.method ?? "GET") === "GET" && url === PROJECT)
      return Promise.resolve(get());
    if (init?.method === "PATCH" && url === SETTINGS)
      return Promise.resolve(patch());
    return Promise.reject(new Error(`unmocked ${url}`));
  });
}

const saveBtn = () =>
  screen.getByRole("button", { name: t.settings.save }) as HTMLButtonElement;

describe("ProjectTimePanel", () => {
  it("读取后回显四组设置", async () => {
    route();
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={() => {}}
        onChanged={() => {}}
      />,
    );
    const val = (label: string) =>
      (screen.getByLabelText(label) as HTMLInputElement).value;
    await waitFor(() =>
      expect(val(t.settings.time.workdayStart)).toBe("09:00"),
    );
    expect(val(t.settings.time.workdayEnd)).toBe("18:00");
    expect(val(t.settings.time.breakStart)).toBe("12:00");
    // 周起始日=2 → 下拉显示周二
    expect(
      screen.getAllByText(t.settings.time.weekDays[1]).length,
    ).toBeGreaterThan(0);
  });

  it("改周起始日与工作窗后保存:PATCH 体含四组字段", async () => {
    route();
    const onClose = vi.fn();
    const onChanged = vi.fn();
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={onClose}
        onChanged={onChanged}
      />,
    );
    await waitFor(() => expect(saveBtn().disabled).toBe(false));

    fireEvent.mouseDown(screen.getAllByRole("combobox")[1]);
    fireEvent.click(await screen.findByText(t.settings.time.weekDays[0]));
    fireEvent.change(screen.getByLabelText(t.settings.time.workdayStart), {
      target: { value: "08:30" },
    });
    fireEvent.click(saveBtn());

    await waitFor(() => expect(onClose).toHaveBeenCalled());
    const patch = apiMock.mock.calls.find(
      ([u, i]) => u === SETTINGS && i?.method === "PATCH",
    )!;
    const body = JSON.parse(String(patch[1]!.body));
    expect(body).toMatchObject({
      workMode: "work",
      workdayStart: "08:30",
      workdayEnd: "18:00",
      workdayBreakStart: "12:00",
      workdayBreakEnd: "13:00",
      weekStartDay: 1,
    });
    expect(onChanged).toHaveBeenCalled();
  });

  it("午休只填一半 → 阻止保存并提示", async () => {
    route();
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={() => {}}
        onChanged={() => {}}
      />,
    );
    await waitFor(() => expect(saveBtn().disabled).toBe(false));
    fireEvent.change(screen.getByLabelText(t.settings.time.breakEnd), {
      target: { value: "" },
    });
    await waitFor(() => expect(saveBtn().disabled).toBe(true));
    expect(screen.getByText(t.settings.time.breakPair)).toBeTruthy();
    expect(apiMock.mock.calls.some(([, i]) => i?.method === "PATCH")).toBe(
      false,
    );
  });

  it("全天窗配午休 → 阻止保存", async () => {
    route(() =>
      DTO({
        workdayStart: "00:00",
        workdayEnd: "24:00",
        workdayBreakStart: "12:00",
        workdayBreakEnd: "13:00",
      }),
    );
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={() => {}}
        onChanged={() => {}}
      />,
    );
    await waitFor(() =>
      expect(screen.getByText(t.settings.time.breakFullDay)).toBeTruthy(),
    );
    expect(saveBtn().disabled).toBe(true);
  });

  it("24:00 终点合法且可保存", async () => {
    route(() =>
      DTO({
        workdayStart: "00:00",
        workdayEnd: "24:00",
        workdayBreakStart: null,
        workdayBreakEnd: null,
      }),
    );
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={() => {}}
        onChanged={() => {}}
      />,
    );
    await waitFor(() => expect(saveBtn().disabled).toBe(false));
    fireEvent.click(saveBtn());
    await waitFor(() =>
      expect(apiMock.mock.calls.some(([, i]) => i?.method === "PATCH")).toBe(
        true,
      ),
    );
  });

  it("后端 400 时展示后端 message", async () => {
    route(
      () => DTO(),
      () => {
        throw new Error("午休须落在工作窗(09:00-18:00)内");
      },
    );
    render(
      <ProjectTimePanel
        projectKey="P1"
        open
        onClose={() => {}}
        onChanged={() => {}}
      />,
    );
    await waitFor(() => expect(saveBtn().disabled).toBe(false));
    fireEvent.click(saveBtn());
    expect(
      await screen.findByText("午休须落在工作窗(09:00-18:00)内"),
    ).toBeTruthy();
  });
});
