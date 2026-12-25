// MIANYANG-22(spec flow-engine-S2-record.md):QA Runner 留痕 —— 每轮追加一行 index.jsonl。
import { appendFileSync, mkdirSync } from "node:fs";
import path from "node:path";

export function newRecord({ ticket, run, rework = false }) {
  return {
    ticket,
    headSha: "",
    run,
    rework: Boolean(rework),
    checklist: { e2e: null, apiHttp: false },
    buildMs: 0,
    e2eMs: 0,
    verdict: "error",
    failures: [],
    env: false,
  };
}

export function failureList({ e2e, apiHttp }) {
  const out = [];
  for (const f of e2e?.failed ?? []) {
    const title = [f.file, f.title].filter(Boolean).join(" › ");
    out.push(`e2e: ${title || "失败"}`.slice(0, 240));
  }
  if (e2e?.ok === false && (e2e.failed?.length ?? 0) === 0) out.push("e2e: 失败(无报告)");
  if (apiHttp?.ok === false) {
    const s = apiHttp.summary;
    out.push(`api.http: ${s ? `失败 ${s.failed}/${s.executed}` : "失败"}`);
  }
  return out;
}

export function appendRecord(runsDir, rec) {
  mkdirSync(runsDir, { recursive: true });
  appendFileSync(path.join(runsDir, "index.jsonl"), JSON.stringify(rec) + "\n");
}
