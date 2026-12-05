// spec 0247(YPJ-161):父 item 转终态前,找出必须先处置("升为顶层")的直接子条目。
// 与后端 ItemService.blockingChildrenOf 同一规则:直接子中"自身或任一后代非终态"者;
// 已全终态的子树留在父下作历史,不算阻塞。纯函数,结构化最小类型(同 closeReason.ts 范式)。

export type DispositionCandidate = {
  itemId: string;
  parentItemId?: string | null;
  number?: string;
  title?: string;
  status: string;
};

export type BlockingChild<T extends DispositionCandidate> = {
  item: T;
  /** 子树内非终态条目数(含自身) */
  openCount: number;
  /** 子树内子条目总数(不含自身,含已完成)——弹窗「及 N 个子条目随行」 */
  subtreeCount: number;
};

export function blockingChildren<T extends DispositionCandidate>(
  items: T[],
  statuses: { name: string; statusType: string }[],
  itemId: string,
): BlockingChild<T>[] {
  const finalNames = new Set(
    statuses.filter((s) => s.statusType === "FINAL").map((s) => s.name),
  );
  const childrenByParent = new Map<string, T[]>();
  for (const it of items) {
    const parent = it.parentItemId;
    if (!parent) continue;
    const siblings = childrenByParent.get(parent);
    if (siblings) siblings.push(it);
    else childrenByParent.set(parent, [it]);
  }

  const count = (node: T): { open: number; descendants: number } => {
    const kids = childrenByParent.get(node.itemId) ?? [];
    let open = finalNames.has(node.status) ? 0 : 1;
    let descendants = 0;
    for (const kid of kids) {
      const sub = count(kid);
      open += sub.open;
      descendants += 1 + sub.descendants;
    }
    return { open, descendants };
  };

  return (childrenByParent.get(itemId) ?? [])
    .map((item) => {
      const sub = count(item);
      return { item, openCount: sub.open, subtreeCount: sub.descendants };
    })
    .filter((c) => c.openCount > 0)
    .sort((a, b) => (a.item.number ?? "").localeCompare(b.item.number ?? ""));
}
