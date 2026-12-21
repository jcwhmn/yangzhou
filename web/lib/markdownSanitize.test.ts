import { describe, expect, it } from "vitest";

import { markdownSanitizeSchema as s } from "./markdownSanitize";

/** YPJ-613(spec 0378 §4.1 S1):白名单 = SRS §4.1 真值表;协议仅 http/https;class/style 永不放行。 */
describe("markdownSanitizeSchema", () => {
  it("S1a:允许标签集合 = SRS §4.1 派生白名单", () => {
    expect([...s.tagNames].sort()).toEqual(
      [
        "a",
        "blockquote",
        "br",
        "code",
        "del",
        "em",
        "h1",
        "h2",
        "h3",
        "hr",
        "img",
        "input",
        "li",
        "ol",
        "p",
        "pre",
        "strong",
        "table",
        "tbody",
        "td",
        "th",
        "thead",
        "tr",
        "ul",
      ].sort(),
    );
  });

  it("S1b:协议白名单仅 http/https(href 与 src 同规)", () => {
    expect(s.protocols).toEqual({
      href: ["http", "https"],
      src: ["http", "https"],
    });
  });

  it("S1c:class/style 不在属性白名单(任何标签)", () => {
    const all = Object.values(s.attributes).flat();
    expect(all).not.toContain("class");
    expect(all).not.toContain("style");
    expect(all).not.toContain("className");
  });

  it("S1d:h4–h6/script 不在白名单(超纲标题由 rehype-sanitize 剥壳保文本)", () => {
    expect(s.tagNames).not.toContain("h4");
    expect(s.tagNames).not.toContain("script");
    expect(s.tagNames).not.toContain("style");
  });
});
