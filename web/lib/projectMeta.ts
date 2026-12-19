// YPJ-580 S2(spec 0344):详情页首屏的项目级 7 项合并成一次 GET + 按项目 key 的 5 分钟 TTL 缓存
// (同项目切票 → 项目级请求 0 条)。缓存只在内存、单标签页;多标签靠 TTL。写路径改成员/类型/标签/
// 里程碑/属性可调 evictProjectMeta,未调最坏旧 5 分钟(用户已接受)。
import { api } from "./api";
import { toSprint, type GroupDto, type Sprint } from "./sprints";
import type { EstimateScale } from "./estimate";

export type ProjectMeta = {
  project: {
    projectId: string;
    name: string;
    releaseEnabled: boolean;
    milestoneEnabled: boolean;
    statuses: {
      statusId: string;
      name: string;
      statusType: string;
      position: number;
      requireCloseReason: boolean;
    }[];
    estimateScales: EstimateScale[];
    estimateRequired: boolean;
    defaultEstimateValue: string | null;
    defaultEstimateUnit: string | null;
    defaultStartOffsetMinutes: number | null;
  };
  attributes: {
    attributeId: string;
    name: string;
    kind: string;
    leveled: boolean;
  }[];
  sprints: Sprint[];
  milestones: {
    milestoneId: string;
    name: string;
    status: string;
    targetDate: string | null;
    overdue: boolean;
    dueSoon: boolean;
  }[];
  itemTypes: { typeKey: string; name: string; builtin: boolean }[];
  members: { memberId: string; displayName: string }[];
  labels: { name: string; count: number }[];
};

type RawMeta = Omit<ProjectMeta, "sprints"> & { sprints: GroupDto[] };

const TTL_MS = 5 * 60 * 1000;

const cache = new Map<string, { at: number; data: ProjectMeta }>();
// YPJ-582 S3(spec 0348):同一 tick 的多个消费者(flags/里程碑/详情页)复用同一个 in-flight 请求,
// 否则冷进一次 fire 3 条 `/meta`(TTL 缓存只挡串行第二次)。
const pending = new Map<string, Promise<ProjectMeta>>();

/** 项目级写操作后调用:下次进详情页重新拉(单标签页口径)。 */
export function evictProjectMeta(key: string): void {
  cache.delete(key);
}

export async function getProjectMeta(
  key: string,
  opts?: { fresh?: boolean },
): Promise<ProjectMeta> {
  const hit = cache.get(key);
  if (!opts?.fresh && hit && Date.now() - hit.at < TTL_MS) return hit.data;
  const inflight = pending.get(key);
  if (!opts?.fresh && inflight) return inflight;
  const p = api<RawMeta>(`/api/projects/${key}/meta`).then((raw) => {
    const data: ProjectMeta = { ...raw, sprints: raw.sprints.map(toSprint) };
    cache.set(key, { at: Date.now(), data });
    return data;
  });
  pending.set(key, p);
  try {
    return await p;
  } finally {
    pending.delete(key);
  }
}
