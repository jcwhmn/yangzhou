import { GANTT_VIEW_LS_LEGACY, ganttLs, type GanttViewState } from "../types";

/** YPJ-267(spec 0411):甘特视图状态的项目级持久读写(集中此处,便于单测迁移真值表)。
 *  存储:localStorage `yz-gantt-view:<key>`;旧 sessionStorage `gantt.view` 只读一次作迁移回退(不回删)。 */

const safe = <T>(fn: () => T, fallback: T): T => {
  try {
    return fn();
  } catch {
    return fallback; // 隐私模式/无 Storage:静默降级
  }
};

/** 读项目视图状态:新键优先;无新键则读旧会话键并**迁移一次**(写回新键)。 */
export function readViewState(key: string): GanttViewState {
  return safe(() => {
    const lsKey = ganttLs(key).view;
    const own = localStorage.getItem(lsKey);
    if (own !== null) return JSON.parse(own) as GanttViewState;
    const legacy = sessionStorage.getItem(GANTT_VIEW_LS_LEGACY);
    if (legacy === null) return {} as GanttViewState;
    const migrated = JSON.parse(legacy) as GanttViewState;
    localStorage.setItem(lsKey, JSON.stringify(migrated));
    return migrated;
  }, {} as GanttViewState);
}

/** 局部更新项目视图状态:读-合并-写(保留本函数不管辖的字段)。 */
export function patchViewState(key: string, patch: Partial<GanttViewState>) {
  safe(() => {
    const lsKey = ganttLs(key).view;
    const prev = JSON.parse(
      localStorage.getItem(lsKey) ?? "{}",
    ) as GanttViewState;
    localStorage.setItem(lsKey, JSON.stringify({ ...prev, ...patch }));
  }, undefined);
}
