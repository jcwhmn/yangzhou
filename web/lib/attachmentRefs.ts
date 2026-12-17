/** YPJ-515(spec 0324,方案 B):正文内附件引用——规范 URL 形态的识别与构造。 */

export type AttachmentRefSegment =
  | { kind: "text"; value: string }
  | { kind: "ref"; attachmentId: string }
  | { kind: "url"; value: string };

// 通用 http(s) URL(YPJ-564;字符集限 RFC 3986 合法字符——不吞后随中文/伪协议不命中,防注入)
const URL_RE = /https?:\/\/[A-Za-z0-9\-._~:/?#[\]@!$&'()*+,;=%]+/g;

// 规范形态:{origin}/api/items/<itemUuid>/attachments/<attachmentUuid>;origin 可缺省(API/CLI 回流的相对形态)
const REF_RE =
  /(?:https?:\/\/[^\s]+)?\/api\/items\/[0-9a-fA-F-]{36}\/attachments\/([0-9a-fA-F-]{36})(?![0-9a-fA-F-])/g;

/** 把正文切成文本段/引用段/通用 URL 段(段序保持;规范附件 URL 优先于通用 URL)。 */
export function parseAttachmentRefs(text: string): AttachmentRefSegment[] {
  const refs: AttachmentRefSegment[] = [];
  let last = 0;
  for (const m of text.matchAll(REF_RE)) {
    const i = m.index;
    if (i > last) refs.push({ kind: "text", value: text.slice(last, i) });
    refs.push({ kind: "ref", attachmentId: m[1] });
    last = i + m[0].length;
  }
  if (last < text.length) refs.push({ kind: "text", value: text.slice(last) });
  // 第二遍:剩余文本段切通用 URL(YPJ-564;ref 已在上面被消费,不会重切)
  const segments: AttachmentRefSegment[] = [];
  for (const seg of refs) {
    if (seg.kind !== "text") {
      segments.push(seg);
      continue;
    }
    let uLast = 0;
    for (const m of seg.value.matchAll(URL_RE)) {
      const i = m.index;
      if (i > uLast)
        segments.push({ kind: "text", value: seg.value.slice(uLast, i) });
      segments.push({ kind: "url", value: m[0] });
      uLast = i + m[0].length;
    }
    if (uLast < seg.value.length)
      segments.push({ kind: "text", value: seg.value.slice(uLast) });
  }
  return segments;
}

/** 构造规范引用 URL(复制链接入口用;带当前站点 origin)。 */
export function attachmentRefUrl(itemId: string, attachmentId: string): string {
  return `${window.location.origin}/api/items/${itemId}/attachments/${attachmentId}`;
}
