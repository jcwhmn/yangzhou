// spec 0307(YPJ-521):看板卡密度规则的纯函数——缩略编号、超期天数标签、计数呈现。
// 只服务卡面展示;编号在全站其它位置(表格/详情/搜索/URL)一律保持全号。

/** `YPJ-521` + `YPJ` → `521`;前缀不符(跨项目号/异常值)原样返回,不猜。 */
export function shortNumber(number: string, projectKey: string): string {
  const prefix = `${projectKey}-`;
  return number.startsWith(prefix) ? number.slice(prefix.length) : number;
}

const DAY_MS = 24 * 60 * 60 * 1000;

/** 「已超 N 天」;无日期/未超期/坏值返回空串(渲染层据此决定是否出 tooltip 段)。 */
export function overdueDays(
  dueDate: string | null,
  now: Date = new Date(),
): number | null {
  if (!dueDate) return null;
  const [y, m, d] = dueDate.slice(0, 10).split("-").map(Number);
  if (!y || !m || !d) return null;
  const due = new Date(y, m - 1, d);
  if (Number.isNaN(due.getTime())) return null;
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const diff = Math.floor((today.getTime() - due.getTime()) / DAY_MS);
  return diff > 0 ? diff : null;
}

/** 计数图标文案:`n>0` 给数字,否则空(渲染层 `n>0` 才出图标)。 */
export function glyphCount(n: number): string {
  return n > 0 ? String(n) : "";
}

/**
 * 组名缩略(只用于看板卡):首个空白分隔 token **含数字**才采用(`V39 插队缓冲区`→`V39`)。
 * 不含数字时原样返回 —— `Sprint 2-1` 会缩成 `Sprint`,撞名即歧义,故回退交给 ellipsis 兜。
 */
export function abbrevGroupName(name: string | null): string {
  const s = (name ?? "").trim();
  if (!s) return "";
  const first = s.split(/\s+/)[0]!;
  const distinct = /\d/.test(first) && first.length <= 8;
  return distinct ? first : s;
}

const pad2 = (n: number) => String(n).padStart(2, "0");

/**
 * 卡内短日期:同年 `12/26`;跨年 `25/12/26`。无日期/坏值返回空串。
 * 只服务看板卡(全站其它位置仍 `YYYY-MM-DD`)。
 */
export function cardDateLabel(
  iso: string | null,
  now: Date = new Date(),
): string {
  if (!iso) return "";
  const [y, m, d] = iso.slice(0, 10).split("-").map(Number);
  if (!y || !m || !d) return "";
  const md = `${pad2(m)}/${pad2(d)}`;
  return y === now.getFullYear() ? md : `${String(y).slice(2)}/${md}`;
}
