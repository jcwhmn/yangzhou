/** YPJ-613(spec 0378 §3.1):rehype-sanitize 白名单,从 SRS §4.1 节点真值表派生(手工对齐,614 往返夹具单源兜底)。 */
// img 保留标签(attr 仅 alt/src,协议 http/https)——外链/附件图片本票一律不渲染,渲染层降级为链接文本(D4)
export const markdownSanitizeSchema = {
  tagNames: [
    "p",
    "br",
    "h1",
    "h2",
    "h3",
    "strong",
    "em",
    "del",
    "code",
    "pre",
    "ul",
    "ol",
    "li",
    "blockquote",
    "table",
    "thead",
    "tbody",
    "tr",
    "th",
    "td",
    "a",
    "hr",
    "input",
    "img",
  ],
  attributes: {
    a: ["href", "title"],
    img: ["alt", "src", "title"],
    // 任务列表静态只读勾选框(SRS §4.1)
    input: ["type", "checked", "disabled"],
  },
  protocols: {
    href: ["http", "https"],
    src: ["http", "https"],
  },
};
