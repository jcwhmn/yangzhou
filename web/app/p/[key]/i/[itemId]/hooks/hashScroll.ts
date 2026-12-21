/**
 * YPJ-632(spec 0381):标题锚点深链——容器内按 URL hash 找标题 id 并滚到顶。
 * 尽力而为:不命中/编码非法一律静默返回 false,不打断页面。
 */
export function scrollToHash(
  container: HTMLElement | null,
  hash: string,
): boolean {
  if (!container || !hash || hash === "#") return false;
  let id: string;
  try {
    id = decodeURIComponent(hash.slice(1));
  } catch {
    return false; // 畸形转义(如 `#%`)不抛错
  }
  // 限容器内:评论区另有 MarkdownBody,同文标题会撞 id,描述区优先
  const target = Array.from(container.querySelectorAll("[id]")).find(
    (el) => el.id === id,
  );
  if (!target) return false;
  target.scrollIntoView?.({ block: "start" });
  return true;
}
