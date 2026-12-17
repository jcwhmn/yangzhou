/** YPJ-515(spec 0324,方案 B):正文内附件引用——规范 URL 形态的识别与构造。 */

export type AttachmentRefSegment =
  { kind: "text"; value: string } | { kind: "ref"; attachmentId: string };

// 规范形态:{origin}/api/items/<itemUuid>/attachments/<attachmentUuid>;origin 可缺省(API/CLI 回流的相对形态)
const REF_RE =
  /(?:https?:\/\/[^\s]+)?\/api\/items\/[0-9a-fA-F-]{36}\/attachments\/([0-9a-fA-F-]{36})(?![0-9a-fA-F-])/g;

/** 把正文切成文本段/引用段(段序保持;非规范 URL 原样保留为文本)。 */
export function parseAttachmentRefs(text: string): AttachmentRefSegment[] {
  const segments: AttachmentRefSegment[] = [];
  let last = 0;
  for (const m of text.matchAll(REF_RE)) {
    const i = m.index;
    if (i > last) segments.push({ kind: "text", value: text.slice(last, i) });
    segments.push({ kind: "ref", attachmentId: m[1] });
    last = i + m[0].length;
  }
  if (last < text.length)
    segments.push({ kind: "text", value: text.slice(last) });
  return segments;
}

/** 构造规范引用 URL(复制链接入口用;带当前站点 origin)。 */
export function attachmentRefUrl(itemId: string, attachmentId: string): string {
  return `${window.location.origin}/api/items/${itemId}/attachments/${attachmentId}`;
}
