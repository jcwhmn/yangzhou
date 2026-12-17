import { describe, expect, it } from "vitest";

import { attachmentRefUrl, parseAttachmentRefs } from "./attachmentRefs";

const ITEM = "11111111-2222-3333-4444-555555555555";
const ATT = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
const PATH = `/api/items/${ITEM}/attachments/${ATT}`;

/** YPJ-515(spec 0324,方案 B):正文规范附件 URL 的切段。 */
describe("parseAttachmentRefs", () => {
  it("通用 http(s) URL 切出 url 段(YPJ-564)", () => {
    expect(
      parseAttachmentRefs("普通文字 https://example.com/a/b 后文"),
    ).toEqual([
      { kind: "text", value: "普通文字 " },
      { kind: "url", value: "https://example.com/a/b" },
      { kind: "text", value: " 后文" },
    ]);
  });

  it("javascript: 伪协议不切 url 段(防注入)", () => {
    expect(parseAttachmentRefs("点我 javascript:alert(1) 结束")).toEqual([
      { kind: "text", value: "点我 javascript:alert(1) 结束" },
    ]);
  });

  it("规范附件 URL 优先于通用 URL——同位置只出 ref", () => {
    expect(parseAttachmentRefs(`前 https://x.example.com${PATH} 后`)).toEqual([
      { kind: "text", value: "前 " },
      { kind: "ref", attachmentId: ATT },
      { kind: "text", value: " 后" },
    ]);
  });

  it("三型混排——段序保持", () => {
    expect(parseAttachmentRefs(`甲${PATH}乙https://e.com/1丙`)).toEqual([
      { kind: "text", value: "甲" },
      { kind: "ref", attachmentId: ATT },
      { kind: "text", value: "乙" },
      { kind: "url", value: "https://e.com/1" },
      { kind: "text", value: "丙" },
    ]);
  });

  it("空串——空数组", () => {
    expect(parseAttachmentRefs("")).toEqual([]);
  });

  it("相对形态引用——切段并提 uuid", () => {
    expect(parseAttachmentRefs(`前文 ${PATH} 后文`)).toEqual([
      { kind: "text", value: "前文 " },
      { kind: "ref", attachmentId: ATT },
      { kind: "text", value: " 后文" },
    ]);
  });

  it("绝对形态(带 origin)——同样识别", () => {
    expect(parseAttachmentRefs(`https://yz.example.com${PATH}`)).toEqual([
      { kind: "ref", attachmentId: ATT },
    ]);
  });

  it("混合段序保持——多引用并存", () => {
    const att2 = "99999999-8888-7777-6666-555555555555";
    expect(
      parseAttachmentRefs(
        `甲${PATH}乙/api/items/${ITEM}/attachments/${att2}丙`,
      ),
    ).toEqual([
      { kind: "text", value: "甲" },
      { kind: "ref", attachmentId: ATT },
      { kind: "text", value: "乙" },
      { kind: "ref", attachmentId: att2 },
      { kind: "text", value: "丙" },
    ]);
  });

  it("uuid 后多余 hex 字符不误吞(边界防贪婪)", () => {
    expect(parseAttachmentRefs(`${ATT.slice(0, 35)}x`)).toEqual([
      { kind: "text", value: `${ATT.slice(0, 35)}x` },
    ]);
    expect(
      parseAttachmentRefs(`/api/items/${ITEM}/attachments/${ATT}fff`),
    ).toEqual([
      {
        kind: "text",
        value: `/api/items/${ITEM}/attachments/${ATT}fff`,
      },
    ]);
  });

  it("attachmentRefUrl——origin + 规范路径", () => {
    expect(attachmentRefUrl(ITEM, ATT)).toBe(
      `http://localhost:3000/api/items/${ITEM}/attachments/${ATT}`,
    );
  });
});
