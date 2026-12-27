import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

// router/api mock:BoardCard 用 useRouter 跳详情页;AssignPopover(473)用 usePathname
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  usePathname: () => "/p/YPJ",
}));
vi.mock("@/lib/api", () => ({ api: vi.fn() }));
// spec 0340 §2.3(YPJ-577):memo 探针——卡片内部组件的渲染次数 = 卡片渲染次数
const memberAvatarRender = vi.fn();
vi.mock("@/components/MemberAvatar", () => ({
  MemberAvatar: (props: { name: string | null }) => {
    memberAvatarRender(props);
    return null;
  },
  memberColor: () => undefined,
}));

import { t } from "@/lib/texts";
import BoardCard from "./BoardCard";
import type { Item } from "../types";

const base: Item = {
  itemId: "it-1",
  number: "YPJ-1",
  title: "被阻塞票",
  status: "To Do",
  assignee: null,
  assigneeColor: null,
  requirements: [],
  feasSignal: null,
  dueDate: null,
  overdue: false,
  dueSoon: false,
  estimateValue: null,
  boardOrder: null,
  estimateUnit: null,
  blocked: true,
  sprintName: null,
  closeReason: null,
  closeNote: null,
};

type Props = Parameters<typeof BoardCard>[0];

function setup(over: Partial<Props> = {}) {
  return render(
    <BoardCard
      it={base}
      projectKey="YPJ"
      removable={false}
      onRemoved={vi.fn()}
      onAssigneeChanged={vi.fn()}
      {...over}
    />,
  );
}

/** spec 0307(YPJ-521):阻塞改为「⛔ 图标 + tooltip」——卡面不再常驻「等 X、Y」文字。 */
describe("BoardCard blockedBy", () => {
  it("BC1:blocked ≤2 源 → 「阻塞 2、3」常显,hover 出全号名单", async () => {
    setup({ it: { ...base, blockedBy: ["YPJ-2", "YPJ-3"] } });
    const icon = screen.getByTestId("card-blocked");
    // spec 0307 走查追加:阻塞源 ≤2 → 并缩略号常显
    expect(icon.textContent).toBe("阻塞 2、3");
    expect(icon.getAttribute("aria-label")).toBe("被阻塞:等 YPJ-2、YPJ-3");
    fireEvent.mouseOver(icon);
    expect(await screen.findByText("被阻塞:等 YPJ-2、YPJ-3")).toBeTruthy();
  });

  it("BC2:blocked 但 blockedBy 空/缺省 → 图标仍在,tooltip 只写「被阻塞」", () => {
    setup({ it: { ...base, blockedBy: [] } });
    expect(screen.getByTestId("card-blocked").getAttribute("aria-label")).toBe(
      "被阻塞",
    );
  });

  it("BC3:非 blocked 不渲染阻塞图标", () => {
    setup({ it: { ...base, blocked: false, blockedBy: ["YPJ-2"] } });
    expect(screen.queryByTestId("card-blocked")).toBeNull();
  });
});

/** spec 0307(YPJ-521):密度规则 —— 缩略号 / 标题 clamp / 计数图标 / 祖先不显示。 */
describe("BoardCard density", () => {
  it("BC4:编号缩略为 `521`(tooltip 给全号),父编号缩略", () => {
    setup({
      it: { ...base, number: "YPJ-521", parentNumber: "YPJ-500" },
    });
    expect(screen.getByText("521")).toBeTruthy();
    expect(screen.queryByText("YPJ-521")).toBeNull();
    expect(screen.getByText(/500/)).toBeTruthy();
  });

  it("BC5:标题至多两行(clamp)且 title 兜全文", () => {
    const long = "很长的标题".repeat(10);
    setup({ it: { ...base, title: long } });
    const el = screen.getByText(long);
    expect(el.getAttribute("title")).toBe(long);
    expect(window.getComputedStyle(el).webkitLineClamp).toBe("2");
  });

  it("BC6:需求/标签只出计数图标,全量进 tooltip", () => {
    setup({
      it: {
        ...base,
        requirements: [
          { attribute: "skill", minLevel: 3 },
          { attribute: "前端", minLevel: null },
        ],
        labels: ["前端", "紧急"],
      },
    });
    expect(screen.getByTestId("card-req").textContent).toBe("需 2");
    expect(screen.getByTestId("card-req").getAttribute("aria-label")).toBe(
      "skill≥3 · 前端",
    );
    expect(screen.getByTestId("card-labels").textContent).toBe("签 2");
    expect(screen.getByTestId("card-labels").getAttribute("aria-label")).toBe(
      "前端 · 紧急",
    );
    // 卡面不再常驻需求文本与标签 chip
    expect(screen.queryByText("skill≥3 · 前端")).toBeNull();
    expect(screen.queryByText("紧急")).toBeNull();
  });

  it("BC7:孙条目只显示自身 ← 直接父,不显示祖先(回归锁)", () => {
    setup({
      it: { ...base, number: "YPJ-3", parentNumber: "YPJ-2" },
    });
    expect(screen.getByText("3")).toBeTruthy();
    expect(screen.getByText("← 2")).toBeTruthy();
    expect(screen.queryByText(/← 1\b/)).toBeNull(); // 祖先(YPJ-1)不出现
  });

  it("BC8:sprint 名缩略为 V 前缀短号,tooltip 给全名", () => {
    setup({ it: { ...base, sprintName: "V39 插队缓冲区" } });
    const el = screen.getByText("V39");
    expect(el.getAttribute("aria-label")).toBe("V39 插队缓冲区");
    expect(screen.queryByText("V39 插队缓冲区")).toBeNull();
  });

  it("BC9:日期短格式与超期中文标签(同年 12/26;超期显示「超 N天」)", () => {
    setup({
      it: {
        ...base,
        dueDate: "2020-12-26",
        overdue: true,
        dueSoon: false,
      },
    });
    expect(screen.getByText(/超 \d+天/)).toBeTruthy();
    expect(screen.getByText(/\d{2}\/\d{2}/)).toBeTruthy();
    expect(screen.queryByText("2020-12-26")).toBeNull();
  });

  it("BC10:阻塞源 >2 → 只写「阻塞」,名单进 tooltip", () => {
    setup({
      it: { ...base, blockedBy: ["YPJ-2", "YPJ-3", "YPJ-4"] },
    });
    const tag = screen.getByTestId("card-blocked");
    expect(tag.textContent).toBe("阻塞");
    expect(tag.getAttribute("aria-label")).toBe(
      "被阻塞:等 YPJ-2、YPJ-3、YPJ-4",
    );
  });

  it("BC11:需求 N=1 直接显名称", () => {
    setup({
      it: { ...base, requirements: [{ attribute: "Kotlin", minLevel: 3 }] },
    });
    expect(screen.getByTestId("card-req").textContent).toBe("Kotlin≥3");
  });

  it("BC11b:需求 N≥2 退成计数", () => {
    setup({
      it: {
        ...base,
        requirements: [
          { attribute: "Kotlin", minLevel: 3 },
          { attribute: "Git", minLevel: null },
        ],
      },
    });
    expect(screen.getByTestId("card-req").textContent).toBe("需 2");
  });

  it("BC12:日期先行(日期 → 超期 → 预估),预估灰", () => {
    setup({
      it: {
        ...base,
        dueDate: "2020-12-26",
        overdue: true,
        estimateValue: 2,
        estimateUnit: "day",
      },
    });
    const line = screen.getByLabelText(/已超 \d+ 天/);
    expect(line.textContent).toMatch(/12\/26 · 超 \d+天 · 2天/);
  });

  it("BC13:阻塞名单按号序排列(4、1 → 1、4)", () => {
    setup({ it: { ...base, blockedBy: ["YPJ-4", "YPJ-1"] } });
    expect(screen.getByTestId("card-blocked").textContent).toBe("阻塞 1、4");
    expect(screen.getByTestId("card-blocked").getAttribute("aria-label")).toBe(
      "被阻塞:等 YPJ-1、YPJ-4",
    );
  });
});

describe("BoardCard memo(spec 0340 §2.3)", () => {
  it("父级重渲染、props 未变 → 卡片不重渲染", () => {
    const props = {
      it: { ...base, assignee: "老大", assigneeColor: "#123456" },
      projectKey: "YPJ",
      removable: false,
      onRemoved: vi.fn(),
      onAssigneeChanged: vi.fn(),
    };
    const { rerender } = render(<BoardCard {...props} />);
    const before = memberAvatarRender.mock.calls.length;
    expect(before).toBeGreaterThan(0); // 探针有效:卡片内确有 MemberAvatar 渲染
    rerender(<BoardCard {...props} />);
    expect(memberAvatarRender.mock.calls.length).toBe(before);
  });
});

/** YPJ-649(spec 0396):伞票标记(后端派生 container)——首行编号后常显。 */
describe("BoardCard 伞票标记", () => {
  it("CT1:container=true → 卡片出现「伞票」标记", () => {
    setup({ it: { ...base, container: true } });
    const tag = screen.getByTestId("card-container-tag");
    expect(tag.textContent).toBe(t.board.containerChip);
  });

  it("CT2:container 缺省 → 不出现标记", () => {
    setup({ it: base });
    expect(screen.queryByTestId("card-container-tag")).toBeNull();
  });

  it("CT3:container=false → 不出现标记", () => {
    setup({ it: { ...base, container: false } });
    expect(screen.queryByTestId("card-container-tag")).toBeNull();
  });
});

/** spec 0422(YPJ-658):无主 + pending 提名 → 「提名中」徽标;有主不显示。 */
describe("BoardCard nominationPending", () => {
  it("N1:无主且提名中 → 徽标常显", () => {
    setup({
      it: { ...base, blocked: false, assignee: null },
      nominationPending: true,
    });
    expect(screen.getByTestId("card-nomination").textContent).toBe("提名中");
  });

  it("N2:有主不显示徽标", () => {
    setup({
      it: { ...base, blocked: false, assignee: "老大" },
      nominationPending: true,
    });
    expect(screen.queryByTestId("card-nomination")).toBeNull();
  });

  it("N3:无提名不显示徽标", () => {
    setup({ it: { ...base, blocked: false, assignee: null } });
    expect(screen.queryByTestId("card-nomination")).toBeNull();
  });
});
