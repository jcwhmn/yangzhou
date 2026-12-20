/**
 * YPJ-637(spec 0376):回页即刷新——外部(API/多端)改动不会派发 UI 事件,
 * 侧栏只在「离开过又回来」时补拉一次;同一次离开只补一次,页内反复 focus 不打请求。
 */
export function refreshOnReturn(fn: () => void): () => void {
  let left = false; // 失焦或标签隐藏 = 离开过
  const onFocus = () => {
    if (!left) return;
    left = false;
    fn();
  };
  const onBlur = () => {
    left = true;
  };
  const onVisibility = () => {
    if (typeof document !== "undefined" && document.hidden) {
      left = true;
      return;
    }
    if (left) {
      left = false;
      fn();
    }
  };

  if (typeof window !== "undefined") {
    window.addEventListener("focus", onFocus);
    window.addEventListener("blur", onBlur);
  }
  if (typeof document !== "undefined") {
    document.addEventListener("visibilitychange", onVisibility);
  }
  return () => {
    if (typeof window !== "undefined") {
      window.removeEventListener("focus", onFocus);
      window.removeEventListener("blur", onBlur);
    }
    if (typeof document !== "undefined") {
      document.removeEventListener("visibilitychange", onVisibility);
    }
  };
}
