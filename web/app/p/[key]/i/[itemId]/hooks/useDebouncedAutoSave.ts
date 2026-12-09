// YPJ-282(spec 0268):右栏即时保存的防抖调度——连续变更合并为一次提交;
// estInvalid(打字半截)期间不调度,补回合法值后的下次变更自动补交;卸载清挂起计时。
import { useEffect, useRef } from "react";

export function useDebouncedAutoSave(
  commit: () => Promise<void> | void,
  enabled: boolean,
  delayMs = 800,
) {
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const commitRef = useRef(commit);
  commitRef.current = commit;

  useEffect(
    () => () => {
      if (timer.current) clearTimeout(timer.current);
    },
    [],
  );

  return function schedule() {
    if (!enabled) return;
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      timer.current = null;
      void commitRef.current();
    }, delayMs);
  };
}
