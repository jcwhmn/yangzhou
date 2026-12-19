// YPJ-599:成员列表显示名消歧。
// 规则(用户 2026-12-19 拍板):整名唯一 → 原样;整名完全相同 → 加序号 1/2/3(按出现序)。
// 不做「最短唯一前缀」:唯一的成员保持全名,只处理真正的完全重名。
// item 卡 / 甘特行等紧凑位置不使用本函数(那里靠头像颜色区分,重名就重名)。
export function disambiguateNames(names: string[]): string[] {
  const total = new Map<string, number>();
  for (const n of names) total.set(n, (total.get(n) ?? 0) + 1);
  const seen = new Map<string, number>();
  return names.map((n) => {
    if ((total.get(n) ?? 0) < 2) return n;
    const i = (seen.get(n) ?? 0) + 1;
    seen.set(n, i);
    return `${n}${i}`;
  });
}
