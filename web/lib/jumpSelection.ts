// YPJ-471:顶栏编号直达框再聚焦时只选「编号段」,不选项目前缀。
// 输入框在 /p/{key} 页预填 "KEY-",全选会把前缀一并抹掉 → 用户输 "467" 变 "467" 校验失败。
// 返回第一个 '-' 之后的下标;无 '-' 或有多个 '-' 时退化为 0(全选)。
export function selectionStartFor(value: string): number {
  const i = value.indexOf("-");
  if (i < 0 || value.indexOf("-", i + 1) >= 0) return 0;
  return i + 1;
}
