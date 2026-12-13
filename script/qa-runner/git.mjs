// YPJ-481(spec 0292 §6):git 操作(QA worktree 内,detached HEAD)。
import { run } from "./proc.mjs";

const git = (cwd, args, timeoutMs = 120_000) => run("git", args, { cwd, timeoutMs });

export async function fetchPrune(cwd) {
  const r = await git(cwd, ["fetch", "origin", "--prune"]);
  return { ok: r.code === 0, detail: tail(r.stderr || r.stdout) };
}

/** B2:远端分支存在性(fetch 之后用远端跟踪 ref 判,免二次网络)。 */
export async function remoteBranchExists(cwd, branch) {
  const r = await git(cwd, ["rev-parse", "--verify", "--quiet", `refs/remotes/origin/${branch}`]);
  return r.code === 0;
}

/** 切分支:-f 丢弃 tracked 改动;不动 untracked(node_modules 保留,故不 clean)。 */
export async function checkoutDetached(cwd, branch) {
  const r = await git(cwd, ["switch", "--detach", "-f", `origin/${branch}`]);
  return { ok: r.code === 0, detail: tail(r.stderr || r.stdout) };
}

export async function headSha(cwd) {
  const r = await git(cwd, ["rev-parse", "--short", "HEAD"]);
  return r.code === 0 ? r.stdout.trim() : "";
}

/** PR body 用:与 main 的差异摘要(文本,直接塞 comment/PR)。 */
export async function diffStat(cwd) {
  const r = await git(cwd, ["diff", "--stat", "origin/main...HEAD"]);
  return r.code === 0 ? r.stdout.trim() : "";
}

export async function hasOpenPr(cwd, branch) {
  const r = await run(
    "gh",
    ["pr", "list", "--head", branch, "--state", "open", "--json", "number,url"],
    { cwd, timeoutMs: 120_000 },
  );
  if (r.code !== 0) return null;
  try {
    const list = JSON.parse(r.stdout || "[]");
    return list.length > 0 ? list[0] : null;
  } catch {
    return null;
  }
}

const tail = (s, n = 40) => s.trim().split(/\r?\n/).slice(-n).join("\n");