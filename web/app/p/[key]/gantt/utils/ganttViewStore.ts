import {
  GANTT_LEGACY_CONSUMED_LS,
  GANTT_VIEW_LEGACY_CONSUMED_SS,
  GANTT_VIEW_LS_LEGACY,
  PPD_LS,
  TITLE_W_LS_LEGACY,
  ganttLs,
  type GanttViewState,
} from "../types";

/** YPJ-267(spec 0411):甘特视图状态的项目级持久读写(集中此处,便于单测迁移真值表)。
 *  存储:localStorage `yz-gantt-view:<key>`;旧 sessionStorage `gantt.view` 只读一次作迁移回退(不回删)。 */

const safe = <T>(fn: () => T, fallback: T): T => {
  try {
    return fn();
  } catch {
    return fallback; // 隐私模式/无 Storage:静默降级
  }
};

/** 读项目视图状态:新键优先;未消费过旧会话键则读旧键并**迁移一次**(写回新键 + 标记已消费)。 */
export function readViewState(key: string): GanttViewState {
  return safe(() => {
    const lsKey = ganttLs(key).view;
    const own = localStorage.getItem(lsKey);
    if (own !== null) return JSON.parse(own) as GanttViewState;
    if (sessionStorage.getItem(GANTT_VIEW_LEGACY_CONSUMED_SS) !== null)
      return {} as GanttViewState;
    const legacy = sessionStorage.getItem(GANTT_VIEW_LS_LEGACY);
    if (legacy === null) return {} as GanttViewState;
    const migrated = JSON.parse(legacy) as GanttViewState;
    localStorage.setItem(lsKey, JSON.stringify(migrated));
    sessionStorage.setItem(GANTT_VIEW_LEGACY_CONSUMED_SS, "1");
    return migrated;
  }, {} as GanttViewState);
}

/** YPJ-267(spec 0411 D4):旧全局键(无 key 的 ppd/title-w)只在首个打开的项目继承一次。
 *  读出后写入本项目新键并置全局消费标记;旧键不回删。 */
export function migrateLegacyGlobalsOnce(key: string) {
  safe(() => {
    if (localStorage.getItem(GANTT_LEGACY_CONSUMED_LS) !== null) return;
    const ls = ganttLs(key);
    const legacyPpd = localStorage.getItem(PPD_LS);
    if (legacyPpd !== null && localStorage.getItem(ls.ppd) === null)
      localStorage.setItem(ls.ppd, legacyPpd);
    const legacyTitleW = localStorage.getItem(TITLE_W_LS_LEGACY);
    if (legacyTitleW !== null && localStorage.getItem(ls.titleW) === null)
      localStorage.setItem(ls.titleW, legacyTitleW);
    localStorage.setItem(GANTT_LEGACY_CONSUMED_LS, "1");
  }, undefined);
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
