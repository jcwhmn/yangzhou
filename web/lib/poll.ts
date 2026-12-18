/**
 * YPJ-577(spec 0340 §2.2):可见性感知轮询——标签页隐藏时跳过 tick,
 * 从隐藏变可见即刻补刷一次(不等下个周期)。三处消费方生命周期不同
 * (组件 effect / 模块级单例 store),故不做成 hook。
 */
export function pollWhileVisible(
  fn: () => void,
  intervalMs: number,
): () => void {
  let wasHidden = false;
  const timer = setInterval(() => {
    if (typeof document !== "undefined" && document.hidden) {
      wasHidden = true;
      return;
    }
    fn();
  }, intervalMs);

  const onVisibility = () => {
    if (typeof document === "undefined" || document.hidden) {
      wasHidden = true;
      return;
    }
    // 仅在「隐藏过」时补刷:窗口内反复 focus 不重复打请求
    if (wasHidden) {
      wasHidden = false;
      fn();
    }
  };

  if (typeof document !== "undefined") {
    document.addEventListener("visibilitychange", onVisibility);
  }
  return () => {
    clearInterval(timer);
    if (typeof document !== "undefined") {
      document.removeEventListener("visibilitychange", onVisibility);
    }
  };
}
