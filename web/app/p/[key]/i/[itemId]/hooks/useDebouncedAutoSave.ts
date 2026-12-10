// spec 0278(YPJ-389):防抖调度——连续变更合并为一次提交;estInvalid(打字半截)期间不调度,补回合法值后的下次变更自动补交;
// 卸载清挂起计时。cancel() 供显式 Save 取代挂起自动提交(YPJ-244 e2e 实锤:防抖先落导致 Save 补发同值 PATCH,
// 后写者反推分支被跳过——显式保存应取消挂起防抖再走 dirty 序)。
import { useEffect, useRef } from "react";

export function useDebouncedAutoSave(
  commit: () => Promise<void> | void,
  enabled: boolean,
  delayMs = 800,
) {
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const commitRef = useRef(commit);
  commitRef.current = commit;

  const cancel = () => {
    if (timer.current) {
      clearTimeout(timer.current);
      timer.current = null;
    }
  };

  useEffect(() => cancel, []);

  const schedule = function () {
    if (!enabled) return;
    cancel();
    timer.current = setTimeout(() => {
      timer.current = null;
      void commitRef.current();
    }, delayMs);
  };

  return { schedule, cancel, pending: () => timer.current !== null };
}
