// YPJ-384(spec 0260):子条目编号输入解析与命中——纯函数,可单测
export type NumberInput =
  { state: "empty" } | { state: "invalid" } | { state: "ok"; number: string };

export function numberPrefix(projectKey: string): string {
  return projectKey.toUpperCase();
}

// trim + 大写;空 → empty;含 - 按 A-Z0-9-\d 校验(他项目前缀合法,命中与否交 match);
// 纯数字 → 补本项目前缀;其余 → invalid
export function parseNumberInput(raw: string, prefix: string): NumberInput {
  const v = raw.trim().toUpperCase();
  if (!v) return { state: "empty" };
  if (v.includes("-")) {
    return /^[A-Z0-9]+-\d+$/.test(v)
      ? { state: "ok", number: v }
      : { state: "invalid" };
  }
  if (/^\d+$/.test(v)) return { state: "ok", number: `${prefix}-${v}` };
  return { state: "invalid" };
}

export function matchNumber<T extends { number: string }>(
  items: T[],
  number: string,
): T | null {
  const n = number.toUpperCase();
  return items.find((i) => i.number.toUpperCase() === n) ?? null;
}
