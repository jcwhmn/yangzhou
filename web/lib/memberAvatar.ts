// spec 0305(YPJ-519):member 头像的首字母与颜色,由 member name 确定性派生。
// 色板真相源 = tokens.memberPalette(裸色值白名单;此处只做取模)。
import { tokens } from "./tokens";

const CJK = /[\u3400-\u9fff\uf900-\ufaff]/;
/** 切词:空白与常见名字分隔符(中文名很少用到,ASCII 名如 "QA·Chen" 靠它) */
const WORD_SEP = /[\s·・\-_/]+/;

/** 首字母:含 CJK 取首字符;纯 ASCII 取首末词首字母(≤2);空名返回空串。 */
export function memberInitials(name: string | null): string {
  const s = (name ?? "").trim();
  if (!s) return "";
  if (CJK.test(s)) return Array.from(s)[0]!;
  const words = s.split(WORD_SEP).filter(Boolean);
  const first = words[0]?.[0] ?? "";
  const last = words.length > 1 ? (words[words.length - 1]?.[0] ?? "") : "";
  return (first + last).toUpperCase();
}

/** 确定性哈希(同名同色;charCode 累加 31 进位),取色板模。 */
export function memberColor(name: string | null): string {
  const s = (name ?? "").trim();
  if (!s) return tokens.neutral;
  let h = 0;
  for (const ch of s) h = (h * 31 + (ch.codePointAt(0) ?? 0)) >>> 0;
  return tokens.memberPalette[h % tokens.memberPalette.length]!;
}
