import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { RelationsSection } from "./RelationsSection";

/** spec 0278(YPJ-389):右栏关联段——编号直达命中/未命中提示/自关联/删行/动作失败行内报错。 */
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
const apiMock = vi.mocked(api);

const rel = (over: Record<string, string> = {}) => ({
  relationItemId: "r1",
  itemId: "i2",
  number: "CHE-2",
  title: "乙",
  kind: "relates_to",
  ...over,
});

function setup(apiImpl: (url: string, opts?: { method?: string }) => unknown) {
  apiMock.mockImplementation(apiImpl as never);
  return render(<RelationsSection projectKey="CHE" itemId="i1" />);
}

beforeEach(() => {
  apiMock.mockReset();
});

describe("RelationsSection", () => {
  it("R1:列表渲染编号+标题,输入纯数字补前缀直达建边", async () => {
    setup((url: string, opts?: { method?: string }) => {
      if (opts?.method === "POST") return Promise.resolve(rel());
      if (url.endsWith("/relations"))
        return Promise.resolve({ relations: [rel()] });
      return Promise.resolve([
        { itemId: "i1", number: "CHE-1", title: "甲" },
        { itemId: "i2", number: "CHE-2", title: "乙" },
      ]);
    });
    expect(await screen.findByText("CHE-2 乙")).toBeTruthy();

    fireEvent.change(screen.getByLabelText(t.sidebar.relations), {
      target: { value: "2" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.relationsAdd }),
    );
    await waitFor(() => {
      expect(apiMock).toHaveBeenCalledWith(
        "/api/items/i1/relations",
        expect.objectContaining({ method: "POST" }),
      );
    });
  });

  it("R2:未命中编号行内报错", async () => {
    setup((url: string) => {
      if (url.endsWith("/relations")) return Promise.resolve({ relations: [] });
      return Promise.resolve([{ itemId: "i1", number: "CHE-1", title: "甲" }]);
    });
    await screen.findByRole("button", { name: t.sidebar.relationsAdd });
    fireEvent.change(screen.getByLabelText(t.sidebar.relations), {
      target: { value: "99" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.relationsAdd }),
    );
    expect(
      await screen.findByText(t.sidebar.relationsNotFound("CHE-99")),
    ).toBeTruthy();
  });

  it("R3:输自身编号拒关联", async () => {
    setup((url: string) => {
      if (url.endsWith("/relations")) return Promise.resolve({ relations: [] });
      return Promise.resolve([{ itemId: "i1", number: "CHE-1", title: "甲" }]);
    });
    await screen.findByRole("button", { name: t.sidebar.relationsAdd });
    fireEvent.change(screen.getByLabelText(t.sidebar.relations), {
      target: { value: "1" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: t.sidebar.relationsAdd }),
    );
    expect(await screen.findByText(t.sidebar.relationsSelf)).toBeTruthy();
  });

  it("R4:点行尾删除发 DELETE", async () => {
    setup((url: string, opts?: { method?: string }) => {
      if (opts?.method === "DELETE") return Promise.resolve(undefined);
      if (url.endsWith("/relations"))
        return Promise.resolve({ relations: [rel()] });
      return Promise.resolve([]);
    });
    await screen.findByText("CHE-2 乙");
    fireEvent.click(
      screen.getByRole("button", {
        name: `${t.sidebar.relationsRemove} CHE-2`,
      }),
    );
    await waitFor(() => {
      expect(apiMock).toHaveBeenCalledWith(
        "/api/relations/r1",
        expect.objectContaining({ method: "DELETE" }),
      );
    });
  });
});
