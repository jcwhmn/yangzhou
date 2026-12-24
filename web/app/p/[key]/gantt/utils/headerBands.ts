import type { Tick } from "../types";

/** spec 0418(YPJ-268):header 各行交替灰度底纹的分段。
 * 按刻度边界把整行切成连续区间:自 x=0 起,偶数段铺灰(shaded=true),
 * 末段 right=null 表示延伸到轴右端;负 x 钳 0,重复去重。 */
export type HeaderBand = {
  key: string;
  left: number;
  right: number | null;
  shaded: boolean;
};

export function headerBands(ticks: Tick[]): HeaderBand[] {
  if (ticks.length === 0) return [];
  const xs = [...new Set(ticks.map((t) => Math.max(0, t.x)))]
    .filter((x) => x > 0)
    .sort((a, b) => a - b);
  const bounds = [0, ...xs];
  return bounds.map((left, i) => ({
    key: `b${i}`,
    left,
    right: i + 1 < bounds.length ? bounds[i + 1] : null,
    shaded: i % 2 === 0,
  }));
}
