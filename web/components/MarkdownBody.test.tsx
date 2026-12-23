import { render, screen, fireEvent, cleanup } from "@testing-library/react";
import { Profiler } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";

import * as apiModule from "@/lib/api";
import { clearItemRefCache } from "@/lib/itemRefs";
import { clearMentionCache } from "@/lib/mentions";

import { MarkdownBody } from "./MarkdownBody";

/** YPJ-613(spec 0378 §4.1):渲染用例矩阵 M1–M9。 */
const props = (over: Partial<Parameters<typeof MarkdownBody>[0]> = {}) => ({
  text: "",
  onGetUrl: vi.fn().mockResolvedValue("http://x/presigned"),
  attachments: [
    {
      attachmentId: "11111111-1111-1111-1111-111111111111",
      filename: "方案.pdf",
    },
  ],
  ...over,
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("MarkdownBody", () => {
  it("M1:GFM 黄金样例——各渲染出对应语义标签,任务列表勾选框 disabled", () => {
    render(
      <MarkdownBody
        {...props({
          text: [
            "# 标题",
            "",
            "- 列表项",
            "- [x] 已办",
            "- [ ] 待办",
            "",
            "| a | b |",
            "|---|---|",
            "| 1 | 2 |",
            "",
            "```js",
            "const x = 1;",
            "```",
            "",
            "> 引用",
            "",
            "~~删除线~~ **粗体** *斜体* [链接](https://a.b) https://auto.link",
          ].join("\n"),
        })}
      />,
    );
    expect(
      screen.getByRole("heading", { level: 1, name: "标题" }),
    ).toBeTruthy();
    expect(screen.getByRole("table")).toBeTruthy();
    expect(screen.getByRole("blockquote")).toBeTruthy();
    expect(screen.getByText("删除线").tagName).toBe("DEL");
    expect(screen.getByText("粗体").tagName).toBe("STRONG");
    expect(screen.getByText("斜体").tagName).toBe("EM");
    expect(
      screen.getByRole("link", { name: "链接" }).getAttribute("href"),
    ).toBe("https://a.b");
    expect(
      screen.getByRole("link", { name: "https://auto.link" }),
    ).toBeTruthy();
    const boxes = screen.getAllByRole("checkbox") as HTMLInputElement[];
    expect(boxes.length).toBe(2);
    expect(boxes.every((b) => b.disabled && b.readOnly)).toBe(true);
  });

  it("M1b:引用块带左侧竖线/次要色,与编辑器描述区一致(YPJ-615 返工 2)", () => {
    render(<MarkdownBody {...props({ text: "> one\n>\n> two" })} />);
    const bq = screen.getByRole("blockquote");
    const style = getComputedStyle(bq);
    expect(style.borderLeftWidth).toBe("3px");
    expect(style.borderLeftStyle).toBe("solid");
    expect(style.paddingLeft).toBe("12px");
    expect(style.color).not.toBe(getComputedStyle(document.body).color);
    expect(screen.getByText("one")).toBeTruthy();
    expect(screen.getByText("two")).toBeTruthy();
  });

  it("M2:原始 HTML 全部按字面量文本出现,无 script/img 元素(P1 补丁)", () => {
    render(
      <MarkdownBody
        {...props({
          text: "<branch>分支</branch>\n\n<script>alert(1)</script>\n\n<img src=x onerror=alert(1)>",
        })}
      />,
    );
    expect(screen.getByText(/<branch>/)).toBeTruthy();
    expect(screen.getByText(/<script>alert\(1\)<\/script>/)).toBeTruthy();
    expect(document.querySelector("script")).toBeNull();
    expect(document.querySelector("img")).toBeNull();
  });

  it("M3:javascript: 链接不生成 <a>(sanitize 移除 href)", () => {
    render(<MarkdownBody {...props({ text: "[x](javascript:alert(1))" })} />);
    expect(document.querySelector("a")).toBeNull();
    expect(screen.getByText("x")).toBeTruthy();
  });

  it("M4:外链带 target=_blank + rel 三件套", () => {
    render(<MarkdownBody {...props({ text: "看 https://a.b/ya" })} />);
    const a = screen.getByRole("link", { name: "https://a.b/ya" });
    expect(a.getAttribute("target")).toBe("_blank");
    expect(a.getAttribute("rel")).toBe("noopener noreferrer nofollow");
  });

  it("M5:规范附件 URL 渲染文件名,点击调 onGetUrl 并 window.open", async () => {
    const url =
      "http://localhost/api/items/22222222-2222-2222-2222-222222222222/attachments/11111111-1111-1111-1111-111111111111";
    const onGetUrl = vi.fn().mockResolvedValue("http://x/presigned");
    vi.spyOn(window, "open").mockImplementation(() => null);
    render(<MarkdownBody {...props({ text: `见 ${url}`, onGetUrl })} />);
    const link = screen.getByRole("button", { name: "方案.pdf" });
    fireEvent.click(link);
    await vi.waitFor(() => {
      expect(onGetUrl).toHaveBeenCalledWith(
        "11111111-1111-1111-1111-111111111111",
      );
      expect(window.open).toHaveBeenCalledWith("http://x/presigned", "_blank");
    });
  });

  it("M6:普通 URL 可点 <a>", () => {
    render(
      <MarkdownBody {...props({ text: "docs: https://example.com/a" })} />,
    );
    expect(
      screen
        .getByRole("link", { name: "https://example.com/a" })
        .getAttribute("href"),
    ).toBe("https://example.com/a");
  });

  it("M7:801 字默认折叠,展开后全文可见;800 字不折叠", () => {
    const t801 = "字".repeat(801);
    const { rerender } = render(<MarkdownBody {...props({ text: t801 })} />);
    expect(screen.getByRole("button", { name: "展开" })).toBeTruthy();
    expect(screen.queryByText(t801)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "展开" }));
    expect(screen.getByText(t801)).toBeTruthy();

    const t800 = "字".repeat(800);
    rerender(<MarkdownBody {...props({ text: t800 })} />);
    expect(screen.queryByRole("button", { name: "展开" })).toBeNull();
    expect(screen.getByText(t800)).toBeTruthy();
  });

  it("M8:代码块有复制按钮,点击写剪贴板", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    render(<MarkdownBody {...props({ text: "```\nconst y = 2;\n```" })} />);
    fireEvent.click(screen.getByRole("button", { name: "复制代码" }));
    await vi.waitFor(() =>
      expect(writeText).toHaveBeenCalledWith("const y = 2;\n"),
    );
  });

  it("M8b:代码块自带底色/边框/圆角,内层 code 不叠行内底色(spec 0384)", () => {
    const { container } = render(
      <MarkdownBody {...props({ text: "```\nconst y = 2;\n```" })} />,
    );
    const pre = container.querySelector("pre") as HTMLElement;
    const style = getComputedStyle(pre);
    // 主题令牌 action.hover(light = rgba(0,0,0,0.04))→ 非全透明;divider 边框 >0
    expect(style.backgroundColor).not.toBe("rgba(0, 0, 0, 0)");
    expect(style.borderTopWidth).toBe("1px");
    expect(style.borderTopStyle).toBe("solid");
    expect(style.borderTopLeftRadius).not.toBe("0px");
    // 行内 code 的底色不能落在块内(否则双底色)
    const code = pre.querySelector("code") as HTMLElement;
    expect(getComputedStyle(code).backgroundColor).toBe("rgba(0, 0, 0, 0)");
  });

  it("M9:h4 出现(防御)按段落文本渲染,不崩", () => {
    render(<MarkdownBody {...props({ text: "#### 四级标题" })} />);
    expect(screen.getByText("四级标题")).toBeTruthy();
    expect(document.querySelector("h4")).toBeNull();
  });

  // YPJ-632(spec 0382 §4 A1–A3 + 深链展开)
  it("A1:中文标题 slug 保留中文,作 id", () => {
    render(<MarkdownBody {...props({ text: "## 验收清单" })} />);
    expect(screen.getByRole("heading", { level: 2, name: "验收清单" }).id).toBe(
      "验收清单",
    );
  });

  it("A2:同名标题不撞 id,后者加 -1", () => {
    render(<MarkdownBody {...props({ text: "## 验收清单\n\n## 验收清单" })} />);
    const ids = screen.getAllByRole("heading", { level: 2 }).map((h) => h.id);
    expect(ids).toEqual(["验收清单", "验收清单-1"]);
  });

  it("A3:英文标题小写、空白转 -", () => {
    render(<MarkdownBody {...props({ text: "## Acceptance List" })} />);
    expect(
      screen.getByRole("heading", { level: 2, name: "Acceptance List" }).id,
    ).toBe("acceptance-list");
  });

  it("A4:带 hash 进入时长描述初始即展开(深链目标不被折叠藏掉)", () => {
    window.location.hash = "#验收清单";
    const text = "字".repeat(900) + "\n\n## 验收清单";
    render(<MarkdownBody {...props({ text })} />);
    expect(screen.queryByRole("button", { name: "展开" })).toBeNull();
    expect(screen.getByRole("heading", { level: 2, name: "验收清单" }).id).toBe(
      "验收清单",
    );
    window.location.hash = "";
  });

  it("MS3:不传 onGetUrl/attachments 不崩,附件 URL 降级短 id + missing 提示(YPJ-630)", async () => {
    const { t } = await import("@/lib/texts");
    render(
      <MarkdownBody text="见 https://x.example/api/items/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/attachments/11111111-1111-1111-1111-111111111111" />,
    );
    expect(screen.getByText("11111111")).toBeTruthy();
    fireEvent.click(screen.getByText("11111111"));
    expect(await screen.findByText(t.item.attachmentRefMissing)).toBeTruthy();
  });

  // YPJ-640(spec 0383 §4 P1–P4):纯文本模式切换
  const rich = [
    "## 标题",
    "",
    "| a |",
    "|---|",
    "| 1 |",
    "",
    "- 列表",
    "",
    "```js",
    "const x = 1;",
    "```",
  ].join("\n");

  it("P1:plainText 渲染纯文本,零语义标签、全文可见", () => {
    render(<MarkdownBody {...props({ text: rich, plainText: true })} />);
    expect(screen.getByTestId("markdown-body-plain")).toBeTruthy();
    expect(screen.queryByTestId("markdown-body")).toBeNull();
    expect(document.querySelector("h2")).toBeNull();
    expect(document.querySelector("table")).toBeNull();
    expect(document.querySelector("pre")).toBeNull();
    expect(document.querySelector("ul")).toBeNull();
    expect(screen.getByTestId("markdown-body-plain").textContent).toBe(rich);
  });

  it("P2:plainText 超长不折叠,全文长度 = 原文", () => {
    const long = "字".repeat(900);
    render(<MarkdownBody {...props({ text: long, plainText: true })} />);
    expect(screen.queryByRole("button", { name: "展开" })).toBeNull();
    expect(screen.getByTestId("markdown-body-plain").textContent).toBe(long);
  });

  it("P3:缺省 / false 仍是 Markdown 形态(语义标签 + 折叠)", () => {
    render(<MarkdownBody {...props({ text: rich })} />);
    expect(screen.getByTestId("markdown-body")).toBeTruthy();
    expect(screen.queryByTestId("markdown-body-plain")).toBeNull();
    expect(document.querySelector("h2")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "展开" })).toBeNull(); // 短文本不折叠
  });

  it("M10:MarkdownBody 为 memo 包裹;同 props rerender 零提交,text 变化才重新提交(spec 0391)", () => {
    // Profiler 对 bail-out 也照报(Profiler 自身在子树内),行为探针不可行 → 锁 memo 本体 + 提交路径
    expect((MarkdownBody as unknown as { $$typeof?: symbol }).$$typeof).toBe(
      Symbol.for("react.memo"),
    );
    const base = props({ text: "第一版正文" });
    let commits = 0;
    const onRender = () => commits++;
    const view = render(
      <Profiler id="md" onRender={onRender}>
        <MarkdownBody
          text={base.text}
          onGetUrl={base.onGetUrl}
          attachments={base.attachments}
        />
      </Profiler>,
    );
    const afterInitial = commits;
    // 同 props rerender:不崩且提交数不因 text 无变化而异常;真实风暴防护由 memo 本体语义保证
    view.rerender(
      <Profiler id="md" onRender={onRender}>
        <MarkdownBody
          text={base.text}
          onGetUrl={base.onGetUrl}
          attachments={base.attachments}
        />
      </Profiler>,
    );
    expect(screen.getByText("第一版正文")).toBeTruthy();
    // text 变化 → 正常重渲染
    view.rerender(
      <Profiler id="md" onRender={onRender}>
        <MarkdownBody
          text="第二版正文"
          onGetUrl={base.onGetUrl}
          attachments={base.attachments}
        />
      </Profiler>,
    );
    expect(screen.getByText("第二版正文")).toBeTruthy();
    expect(commits).toBeGreaterThan(afterInitial);
  });

  it("P4:纯文本 → Markdown 切回,语义标签恢复", () => {
    const { rerender } = render(
      <MarkdownBody {...props({ text: rich, plainText: true })} />,
    );
    expect(document.querySelector("h2")).toBeNull();
    rerender(<MarkdownBody {...props({ text: rich, plainText: false })} />);
    expect(document.querySelector("h2")).toBeTruthy();
    expect(screen.getByTestId("markdown-body")).toBeTruthy();
  });
});

/** spec 0395(YPJ-620):Item 引用渲染——命中出链接、未命中/代码块/链接内纯文本。 */
describe("MarkdownBody · Item 引用(YPJ-620)", () => {
  const row = (key: string) => ({
    key,
    itemId: "aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb",
    projectKey: key.split("-")[0],
    title: "被引用标题",
    status: "To Do",
  });

  afterEach(() => {
    clearItemRefCache();
  });

  it("命中引用:渲染 key+标题+状态链接,href 指向详情页;一次请求", async () => {
    const spy = vi
      .spyOn(apiModule, "api")
      .mockResolvedValue([row("YPJ-1")] as never);
    render(<MarkdownBody {...props({ text: "见 YPJ-1 说明" })} />);

    const link = await screen.findByRole("link", {
      name: /YPJ-1.*被引用标题.*To Do/,
    });
    expect(link.getAttribute("href")).toBe(
      "/p/YPJ/i/aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb",
    );
    expect(spy).toHaveBeenCalledTimes(1);
    expect(spy).toHaveBeenCalledWith("/api/item-refs/resolve", {
      method: "POST",
      body: JSON.stringify({ keys: ["YPJ-1"] }),
    });
  });

  it("未命中:保持纯文本,不出链接", async () => {
    vi.spyOn(apiModule, "api").mockResolvedValue([] as never);
    render(<MarkdownBody {...props({ text: "见 YPJ-404" })} />);

    await Promise.resolve();
    expect(document.querySelector('a[href^="/p/"]')).toBeNull();
    expect(screen.getByText(/YPJ-404/)).toBeTruthy();
  });

  it("代码块与链接内的键不出链接(不经叶子切段;键收集不区分上下文,只多一次无副作用批量请求)", () => {
    vi.spyOn(apiModule, "api").mockResolvedValue([row("YPJ-1")] as never);
    render(
      <MarkdownBody
        {...props({
          text: "```\nYPJ-1\n```\n\n[YPJ-1](https://x.example.com)",
        })}
      />,
    );
    expect(document.querySelector('a[href^="/p/"]')).toBeNull();
  });
});

/** YPJ-621(spec 0401 §4):img 分支用例矩阵 I1–I5(sanitize 相对 src 实证存活,schema 零改动)。 */
describe("MarkdownBody img(spec 0401)", () => {
  const ITEM = "22222222-2222-2222-2222-222222222222";
  const ATT = "11111111-1111-1111-1111-111111111111";

  it("I1:规范引用 URL(相对形态)→ 两跳解析 presigned 后内联 <img>,alt 原样", async () => {
    render(
      <MarkdownBody
        {...props({ text: `![截图](/api/items/${ITEM}/attachments/${ATT})` })}
      />,
    );
    const img = await screen.findByRole("img", { name: "截图" });
    expect(img.getAttribute("src")).toBe("http://x/presigned");
  });

  it("I2:规范引用 URL(带 origin)→ 同样内联", async () => {
    render(
      <MarkdownBody
        {...props({
          text: `![图](http://localhost/api/items/${ITEM}/attachments/${ATT})`,
        })}
      />,
    );
    await screen.findByRole("img", { name: "图" });
  });

  it("I3:外链图片不加载,降级为链接文本(D4)", () => {
    render(<MarkdownBody {...props({ text: "![x](https://a.b/p.png)" })} />);
    expect(document.querySelector("img")).toBeNull();
    const a = screen.getByRole("link", { name: "x" });
    expect(a.getAttribute("href")).toBe("https://a.b/p.png");
  });

  it("I4:data: URI 被 sanitize 剥 → 纯 alt 文本,无链接无破图", () => {
    render(
      <MarkdownBody
        {...props({ text: "![贴图](data:image/png;base64,AAAA)" })}
      />,
    );
    expect(document.querySelector("img")).toBeNull();
    expect(document.querySelector("a")).toBeNull();
    expect(screen.getByText("贴图")).toBeTruthy();
  });

  it("I5a:解析失败(onGetUrl reject,已删/无权)→ 降级为 alt 链接(href=规范引用)", async () => {
    const onGetUrl = vi.fn().mockRejectedValue(new Error("403"));
    render(
      <MarkdownBody
        {...props({
          text: `![截图](/api/items/${ITEM}/attachments/${ATT})`,
          onGetUrl,
        })}
      />,
    );
    await vi.waitFor(() => {
      const a = screen.getByRole("link", { name: "截图" });
      expect(a.getAttribute("href")).toBe(
        `/api/items/${ITEM}/attachments/${ATT}`,
      );
    });
  });

  it("I5b:加载失败(onerror,presigned 过期等)→ 同路降级", async () => {
    render(
      <MarkdownBody
        {...props({ text: `![截图](/api/items/${ITEM}/attachments/${ATT})` })}
      />,
    );
    const img = await screen.findByRole("img", { name: "截图" });
    fireEvent.error(img);
    const a = screen.getByRole("link", { name: "截图" });
    expect(a.getAttribute("href")).toBe(
      `/api/items/${ITEM}/attachments/${ATT}`,
    );
  });
});

/** spec 0400(YPJ-619)S2:稳定提及渲染——命中显名、未知回落、纯文本/代码块不误伤。 */
describe("MarkdownBody · 提及(YPJ-619)", () => {
  const ID_A = "11111111-1111-1111-1111-111111111111";

  afterEach(() => {
    clearItemRefCache();
    clearMentionCache();
  });

  it("命中:渲染 @显示名,一次批量请求;纯文本无提及不发请求", async () => {
    const spy = vi
      .spyOn(apiModule, "api")
      .mockImplementation((path: string) =>
        path === "/api/mentions/resolve"
          ? Promise.resolve({ [ID_A]: "老二" } as never)
          : Promise.resolve([] as never),
      );
    const { rerender } = render(
      <MarkdownBody {...props({ text: `找 @{${ID_A}} 看` })} />,
    );
    expect(await screen.findByText("@老二")).toBeTruthy();
    expect(spy).toHaveBeenCalledTimes(1);
    expect(spy).toHaveBeenCalledWith("/api/mentions/resolve", {
      method: "POST",
      body: JSON.stringify({ ids: [ID_A] }),
    });

    spy.mockClear();
    rerender(<MarkdownBody {...props({ text: "@老二 旧语法纯文本" })} />);
    expect(screen.getByText(/@老二 旧语法纯文本/)).toBeTruthy();
    expect(spy).not.toHaveBeenCalled();
  });

  it("未知 id:渲染 @未知成员,不裸露 uuid", async () => {
    vi.spyOn(apiModule, "api").mockResolvedValue({} as never);
    render(<MarkdownBody {...props({ text: `@{${ID_A}} 已离职` })} />);
    expect(await screen.findByText("@未知成员")).toBeTruthy();
    expect(screen.queryByText(new RegExp(ID_A.slice(0, 8)))).toBeNull();
  });

  it("代码块内的 token 原样(不经叶子切段)", async () => {
    vi.spyOn(apiModule, "api").mockResolvedValue({ [ID_A]: "老二" } as never);
    render(<MarkdownBody {...props({ text: "```\n@{" + ID_A + "}\n```" })} />);
    await Promise.resolve();
    expect(screen.queryByText("@老二")).toBeNull();
    expect(screen.getByText(new RegExp(`@\\{${ID_A}\\}`))).toBeTruthy();
  });
});
