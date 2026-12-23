// spec 0402(YPJ-634):描述历史行级 diff。单次 LCS 动态规划;
// 配对得分 = 全等 2 / 同 Markdown 行类型 1 / 不同 0 —— 同类行优先对齐(标题对标题、表格行对表格行),否则表格 diff 会错位。
// 只有全等产出 same(spec 0402:kind 相似但内容不同照常标 del/add,对角配对只让它们相邻)。

/** Markdown 行类型(spec 0402 §2.1):标题/列表/表格行/引用/围栏代码/其他 */
export function markdownKind(line: string): string {
  const t = line.trim();
  if (/^(#{1,6}\s|$)/.test(t)) return "h";
  if (/^([-*+]|\d+[.)])\s/.test(t)) return "list";
  if (t.startsWith("|")) return "table";
  if (t.startsWith(">")) return "quote";
  if (/^(```|~~~)/.test(t)) return "fence";
  return "other";
}

export type DiffLine = { type: "same" | "add" | "del"; text: string };

/** 对齐得分:全等 2 / 同 kind 1 / 不同 0 */
function score(a: string, b: string): number {
  if (a === b) return 2;
  return markdownKind(a) === markdownKind(b) ? 1 : 0;
}

/** 行级 diff(old → new),含 ±N 行统计(折叠条用)。null/undefined 按空串。 */
export function lineDiff(
  oldText: string,
  newText: string,
): { lines: DiffLine[]; added: number; removed: number } {
  // 空文本 = 零行(split 会给出 [""),避免空版本 diff 出幽灵空行
  const a = oldText ? oldText.split("\n") : [];
  const b = newText ? newText.split("\n") : [];
  const n = a.length;
  const m = b.length;
  // dp[i][j] = a[i..] 与 b[j..] 的最大配对得分
  const dp: number[][] = Array.from({ length: n + 1 }, () =>
    new Array<number>(m + 1).fill(0),
  );
  for (let i = n - 1; i >= 0; i--)
    for (let j = m - 1; j >= 0; j--)
      dp[i][j] = Math.max(
        dp[i + 1][j],
        dp[i][j + 1],
        dp[i + 1][j + 1] + score(a[i], b[j]),
      );
  const lines: DiffLine[] = [];
  let i = 0;
  let j = 0;
  let added = 0;
  let removed = 0;
  while (i < n || j < m) {
    const diag = i < n && j < m ? dp[i + 1][j + 1] + score(a[i], b[j]) : -1;
    if (i < n && j < m && a[i] === b[j]) {
      lines.push({ type: "same", text: a[i] });
      i++;
      j++;
    } else if (i < n && j < m && diag >= dp[i + 1][j] && diag >= dp[i][j + 1]) {
      // 对角配对(同 kind 优先):del/add 相邻 = 行对齐
      lines.push({ type: "del", text: a[i] });
      lines.push({ type: "add", text: b[j] });
      removed++;
      added++;
      i++;
      j++;
    } else if (i < n && (j >= m || dp[i + 1][j] >= dp[i][j + 1])) {
      lines.push({ type: "del", text: a[i] });
      removed++;
      i++;
    } else {
      lines.push({ type: "add", text: b[j] });
      added++;
      j++;
    }
  }
  return { lines, added, removed };
}
