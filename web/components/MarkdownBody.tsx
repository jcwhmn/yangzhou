"use client";

import {
  Component,
  createContext,
  memo,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import rehypeSanitize from "rehype-sanitize";
import { Box, Button, Typography } from "@mui/material";

import { parseAttachmentRefs } from "@/lib/attachmentRefs";
import { api } from "@/lib/api";
import {
  collectRefKeys,
  parseItemRefs,
  resolveItemRefs,
  type ResolvedItemRef,
} from "@/lib/itemRefs";
import {
  collectMentionIds,
  MENTION_UNKNOWN,
  parseMentions,
  resolveMentions,
} from "@/lib/mentions";
import { markdownSanitizeSchema } from "@/lib/markdownSanitize";
import { t } from "@/lib/texts";

import policy from "../lib/contentPolicy.snapshot.json";

export type MarkdownBodyProps = {
  text: string;
  /** spec 0380:milestone/close_note 无附件上下文,可缺省——缺省时附件 URL 点击显「附件不存在」 */
  onGetUrl?: (attachmentId: string) => Promise<string>;
  attachments?: { attachmentId: string; filename: string }[];
  /** spec 0383(YPJ-640):纯文本模式——全文直出不折叠、零语义标签,还原旧观感 */
  plainText?: boolean;
};

/** 叶子层切段渲染所需的上下文(spec 0378 §3.1:附件引用不回退,复用 parseAttachmentRefs 三型逻辑) */
/** 叶子层切段渲染所需的上下文(spec 0378 §3.1:附件引用不回退,复用 parseAttachmentRefs 三型逻辑);值恒完整,可选性只在 props 层(spec 0380) */
const LeafCtx = createContext<{
  onGetUrl: (attachmentId: string) => Promise<string>;
  attachments: { attachmentId: string; filename: string }[];
  /** spec 0395:已解析 Item 引用(key → 标题/状态);未命中 = 纯文本降级 */
  refs: Map<string, ResolvedItemRef>;
  /** spec 0400:已解析提及(id → 显示名);未命中 = @未知成员 */
  mentions: Map<string, string>;
}>({
  onGetUrl: async () => {
    throw new Error("no attachment context");
  },
  attachments: [],
  refs: new Map(),
  mentions: new Map(),
});
/** 标题 slug 去重计数(每次渲染一份) */
const SlugCtx = createContext<Map<string, number>>(new Map());

/** 规范附件 URL 形态(href 匹配用;origin 可缺省,与 parseAttachmentRefs 同规) */
const REF_HREF_RE =
  /(?:https?:\/\/[^\s]+)?\/api\/items\/[0-9a-fA-F-]{36}\/attachments\/([0-9a-fA-F-]{36})(?![0-9a-fA-F-])/;

/** 文件名按钮:点击取预签名 URL 新窗口打开(与 AttachmentRefBody 同构;失败显 missing) */
function AttachmentLink({ attachmentId }: { attachmentId: string }) {
  const { onGetUrl, attachments } = useContext(LeafCtx);
  const [missing, setMissing] = useState(false);
  const open = async () => {
    try {
      window.open(await onGetUrl(attachmentId), "_blank");
    } catch {
      setMissing(true);
    }
  };
  const filename = attachments.find(
    (a) => a.attachmentId === attachmentId,
  )?.filename;
  return (
    <>
      {missing && (
        <Box component="span" sx={{ display: "block" }} color="text.secondary">
          {t.item.attachmentRefMissing}
        </Box>
      )}
      <Box
        component="a"
        role="button"
        tabIndex={0}
        onClick={() => void open()}
        sx={{
          mx: 0.5,
          color: filename ? "primary.main" : "text.secondary",
          textDecoration: "underline",
          cursor: "pointer",
          verticalAlign: "middle",
        }}
      >
        {filename ?? attachmentId.slice(0, 8)}
      </Box>
    </>
  );
}

/** YPJ-621(spec 0401)内联附件图:A181 三轮返工——302 规范引用路由要 JWT,`<img src>` 带不了 Authorization →
 *  改两跳:onGetUrl(带鉴权)解析 presigned 再设 src(616 缩略图同款);正文存储仍是规范 URL,仅浏览器渲染 src 不同。
 *  解析失败(已删/无权)降级 alt 链接文本;加载失败(onerror)同路(§4 真值表 2 行)。 */
function InlineImage({
  src,
  alt,
  attachmentId,
}: {
  src: string;
  alt: string;
  attachmentId: string;
}) {
  const { onGetUrl } = useContext(LeafCtx);
  const [resolved, setResolved] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let alive = true;
    onGetUrl(attachmentId)
      .then((u) => {
        if (alive) setResolved(u);
      })
      .catch(() => {
        if (alive) setFailed(true);
      });
    return () => {
      alive = false;
    };
  }, [attachmentId, onGetUrl]);
  if (failed)
    return (
      <Box
        component="a"
        href={src}
        target="_blank"
        rel="noopener noreferrer nofollow"
        sx={{ wordBreak: "break-all" }}
      >
        {alt || t.markdown.imageBlocked}
      </Box>
    );
  if (!resolved) return null;
  return (
    <Box
      component="img"
      src={resolved}
      alt={alt}
      loading="lazy"
      onError={() => setFailed(true)}
      sx={{ maxWidth: "100%", verticalAlign: "middle" }}
    />
  );
}

/** 纯文本叶子:文本原样 / 通用 URL 可点 / 规范附件 URL 显文件名点击打开;文本段内的 `KEY-编号` 引用升级为链接(§3.1) */
function RefText({ value }: { value: string }) {
  const { refs, mentions } = useContext(LeafCtx);
  /** 文本段内再切提及(spec 0400):已解析 → @显示名;未命中 → @未知成员 */
  const mentionNodes = (text: string): ReactNode[] =>
    parseMentions(text).map((seg, i) => {
      if (seg.kind === "text")
        return <span key={`m${i}`}>{itemRefs(seg.value)}</span>;
      return (
        <Box
          key={`m${i}`}
          component="span"
          sx={{
            color: "primary.main",
            bgcolor: "action.hover",
            borderRadius: 1,
            px: 0.5,
          }}
        >
          @{mentions.get(seg.id) ?? MENTION_UNKNOWN}
        </Box>
      );
    });
  /** 文本段内切的引用:已解析 → 链接;未解析 → 原样纯文本 */
  const itemRefs = (text: string): ReactNode[] =>
    parseItemRefs(text).map((seg, i) => {
      if (seg.kind === "text") return <span key={`t${i}`}>{seg.value}</span>;
      const r = refs.get(seg.key);
      if (!r) return <span key={`t${i}`}>{seg.key}</span>;
      return (
        <Box
          key={`t${i}`}
          component="a"
          href={`/p/${r.projectKey}/i/${r.itemId}`}
          sx={{ textDecoration: "underline" }}
        >
          <Box component="code" sx={{ mr: 0.5 }}>
            {r.key}
          </Box>
          {r.title}
          {r.status && (
            <Box component="span" sx={{ color: "text.secondary" }}>
              ({r.status})
            </Box>
          )}
        </Box>
      );
    });
  return (
    <>
      {parseAttachmentRefs(value).map((s, i) => {
        if (s.kind === "text")
          return <span key={i}>{mentionNodes(s.value)}</span>;
        if (s.kind === "url")
          return (
            <Box
              key={i}
              component="a"
              href={s.value}
              target="_blank"
              rel="noopener noreferrer nofollow"
              sx={{ wordBreak: "break-all" }}
            >
              {s.value}
            </Box>
          );
        return <AttachmentLink key={i} attachmentId={s.attachmentId} />;
      })}
    </>
  );
}

/** 容器 children 里的字符串叶子过附件切段,元素原样(spec 0378 §3.3 叶子映射) */
function inline(children: ReactNode): ReactNode {
  return Array.isArray(children) || typeof children === "string"
    ? (Array.isArray(children) ? children : [children]).map((c, i) =>
        typeof c === "string" ? <RefText key={i} value={c} /> : c,
      )
    : children;
}

/** 递归取纯文本(标题 slug 用) */
function toText(node: ReactNode): string {
  if (typeof node === "string" || typeof node === "number") return String(node);
  if (Array.isArray(node)) return node.map(toText).join("");
  if (node && typeof node === "object" && "props" in node)
    return toText((node.props as { children?: ReactNode }).children);
  return "";
}

/** h1–h3 稳定小写 slug(中文保留、重复加 -1,SRS §5.6) */
function heading(tag: "h1" | "h2" | "h3") {
  return function Heading({ children }: { children?: ReactNode }) {
    const seen = useContext(SlugCtx);
    const slug = useMemo(() => {
      const base = toText(children).toLowerCase().trim().replace(/\s+/g, "-");
      const n = (seen.get(base) ?? 0) + 1;
      seen.set(base, n);
      return n > 1 ? `${base}-${n - 1}` : base;
    }, [children, seen]);
    const Tag = tag;
    return <Tag id={slug}>{inline(children)}</Tag>;
  };
}

/** 代码块:等宽 + 横滚 + 复制按钮(clipboard 失败静默);底色/边框与正文区分(spec 0384,仅主题令牌) */
function Pre({ children }: { children?: ReactNode }) {
  const ref = useRef<HTMLPreElement>(null);
  const [copied, setCopied] = useState(false);
  const copy = () => {
    navigator.clipboard
      .writeText(ref.current?.textContent ?? "")
      .then(() => setCopied(true))
      .catch(() => undefined); // 失败静默(spec 0378 §3.2)
  };
  return (
    <Box sx={{ position: "relative" }}>
      <Button
        size="small"
        sx={{ position: "absolute", right: 0, top: 0 }}
        onClick={copy}
      >
        {copied ? t.markdown.copied : t.markdown.copyCode}
      </Button>
      <Box
        component="pre"
        ref={ref}
        sx={{
          m: 0,
          p: 1.5,
          pr: 12, // 复制按钮占位(96px)
          overflowX: "auto",
          bgcolor: "action.hover",
          border: 1,
          borderColor: "divider",
          borderRadius: 1,
          // 块内 code 不再叠行内底色/内边距(底色由 pre 承担)
          "& code": { bgcolor: "transparent", p: 0, borderRadius: 0 },
        }}
      >
        {children}
      </Box>
    </Box>
  );
}

/** 渲染异常 → 回退纯文本,不白屏(SRS §5.9) */
class MarkdownErrorBoundary extends Component<
  { fallback: ReactNode; children: ReactNode },
  { err: boolean }
> {
  state = { err: false };
  static getDerivedStateFromError() {
    return { err: true };
  }
  render() {
    return this.state.err ? this.props.fallback : this.props.children;
  }
}

const components = {
  p: ({ children }: { children?: ReactNode }) => (
    <Box component="p" sx={{ my: 0.5 }}>
      {inline(children)}
    </Box>
  ),
  // 引用块:与编辑器描述区视觉一致(YPJ-615 返工 2);此前无覆盖 → 浏览器默认缩进、无 affordance
  blockquote: ({ children }: { children?: ReactNode }) => (
    <Box
      component="blockquote"
      sx={{
        borderLeft: 3,
        borderColor: "divider",
        pl: 1.5,
        my: 0.5,
        color: "text.secondary",
      }}
    >
      {children}
    </Box>
  ),
  a: ({ children, href }: { children?: ReactNode; href?: string }) => {
    if (href) {
      // markdown autolink 先吞附件 URL(叶子切段够不到):href 命中规范形态 → 直接渲染文件名按钮
      const ref = REF_HREF_RE.exec(href);
      if (ref && toText(children).trim() === href)
        return <AttachmentLink attachmentId={ref[1]} />;
      // 外链三件套(SRS §5.5;协议由 sanitize 保证 http/https)
      return (
        <Box
          component="a"
          href={href}
          target="_blank"
          rel="noopener noreferrer nofollow"
          sx={{ wordBreak: "break-all" }}
        >
          {/* 链接文本不过附件切段:autolink 的文本是 URL,切段会嵌套 <a>(M4/M6 实锤) */}
          {children}
        </Box>
      );
    }
    // javascript: 等非法协议被 sanitize 移除 href → 按文本降级(M3)
    return <Box component="span">{children}</Box>;
  },
  img: ({ alt, src }: { alt?: string | Blob; src?: string | Blob }) => {
    if (typeof src === "string") {
      // YPJ-621(spec 0401):src 命中规范附件引用 URL → 内联 <img>(302 直取);data:/javascript: 已被 sanitize 剥 src 走下方 span 分支
      if (REF_HREF_RE.test(src))
        return (
          <InlineImage
            src={src}
            alt={typeof alt === "string" ? alt : ""}
            attachmentId={REF_HREF_RE.exec(src)![1]}
          />
        );
      // 外链/非法 src 保持 D4:降级为链接文本,不加载(spec 0401 §1 不做外链代理)
      return (
        <Box
          component="a"
          href={src}
          target="_blank"
          rel="noopener noreferrer nofollow"
          sx={{ wordBreak: "break-all" }}
        >
          {typeof alt === "string"
            ? alt || t.markdown.imageBlocked
            : t.markdown.imageBlocked}
        </Box>
      );
    }
    return <Box component="span">{typeof alt === "string" ? alt : ""}</Box>;
  },
  table: ({ children }: { children?: ReactNode }) => (
    // 表格外层横滚(SRS §5.3)
    <Box sx={{ overflowX: "auto", my: 1 }}>
      <table>{children}</table>
    </Box>
  ),
  pre: Pre,
  code: ({ children }: { children?: ReactNode }) => (
    // 行内代码等宽底色;代码块内样式由 pre 承担
    <Box
      component="code"
      sx={{ bgcolor: "action.hover", px: 0.5, borderRadius: 0.5 }}
    >
      {children}
    </Box>
  ),
  input: ({ checked }: { checked?: boolean }) => (
    // 任务列表静态只读勾选框(SRS §5.10)
    <input type="checkbox" checked={checked ?? false} disabled readOnly />
  ),
  h1: heading("h1"),
  h2: heading("h2"),
  h3: heading("h3"),
};

/** YPJ-613(spec 0378):统一 Markdown 只读渲染——react-markdown 链 + 附件引用叶子 + 折叠;编辑态零改动。
 *  YPJ-617(spec 0391 §1):memo 防轮询/页签重渲染风暴(props 已稳定:onGetUrl useCallback、attachments state、text string)。 */
export const MarkdownBody = memo(function MarkdownBody({
  text,
  onGetUrl,
  attachments,
  plainText,
}: MarkdownBodyProps) {
  const { chars, lines } = policy.collapseThreshold;
  const over = text.length > chars || text.split("\n").length > lines;
  // YPJ-632(spec 0382):带 hash 进入(深链)时初始即展开——否则阈值之后的标题不在 DOM,深链必落空
  const [expanded, setExpanded] = useState(() => !!window.location.hash);
  const shown = over && !expanded ? text.slice(0, chars) : text;
  const slugs = useMemo(() => new Map<string, number>(), [shown]);

  // spec 0395(YPJ-620):整块文本的引用键合计一次批量解析(§3.3);未回前纯文本,回后就地升级
  const [refs, setRefs] = useState<Map<string, ResolvedItemRef>>(new Map());
  const [mentions, setMentions] = useState<Map<string, string>>(new Map());
  useEffect(() => {
    if (plainText) return;
    const keys = collectRefKeys(text);
    if (keys.length > 0) {
      let alive = true;
      void resolveItemRefs(keys, (ks) =>
        api<ResolvedItemRef[]>("/api/item-refs/resolve", {
          method: "POST",
          body: JSON.stringify({ keys: ks }),
        }),
      ).then((m) => {
        if (alive) setRefs(m);
      });
      return () => {
        alive = false;
      };
    }
  }, [text, plainText]);
  // spec 0400(YPJ-619):提及批量解析,同一文本一次请求
  useEffect(() => {
    if (plainText) return;
    const ids = collectMentionIds(text);
    if (ids.length === 0) return;
    let alive = true;
    void resolveMentions(ids, (ks) =>
      api<Record<string, string>>("/api/mentions/resolve", {
        method: "POST",
        body: JSON.stringify({ ids: ks }),
      }),
    ).then((m) => {
      if (alive) setMentions(m);
    });
    return () => {
      alive = false;
    };
  }, [text, plainText]);

  if (plainText)
    return (
      <Typography
        variant="body2"
        component="div"
        sx={{ whiteSpace: "pre-wrap" }}
        data-testid="markdown-body-plain"
      >
        {text}
      </Typography>
    );

  const body = (
    <LeafCtx.Provider
      value={{
        onGetUrl:
          onGetUrl ??
          (async () => {
            throw new Error("no attachment context");
          }),
        attachments: attachments ?? [],
        refs,
        mentions,
      }}
    >
      <SlugCtx.Provider value={slugs}>
        <MarkdownErrorBoundary
          fallback={
            <Typography variant="body2" sx={{ whiteSpace: "pre-wrap" }}>
              {text}
            </Typography>
          }
        >
          <Typography
            variant="body2"
            component="div"
            data-testid="markdown-body"
          >
            <ReactMarkdown
              remarkPlugins={[remarkGfm]}
              remarkRehypeOptions={{
                // P1 补丁(spec 0372 §5.2):原始 HTML 转文本不丢弃,`<branch>` 必须可见
                handlers: {
                  html: (_state, node) => ({ type: "text", value: node.value }),
                },
              }}
              rehypePlugins={[[rehypeSanitize, markdownSanitizeSchema]]}
              components={components}
            >
              {shown}
            </ReactMarkdown>
          </Typography>
        </MarkdownErrorBoundary>
      </SlugCtx.Provider>
    </LeafCtx.Provider>
  );

  if (!over) return body;
  return (
    <Box>
      {body}
      <Button size="small" onClick={() => setExpanded((v) => !v)}>
        {expanded ? t.markdown.collapse : t.markdown.expand}
      </Button>
    </Box>
  );
});
