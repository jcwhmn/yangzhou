// YPJ-481(spec 0292 §5 A3/G):运行状态持久化,原子写(临时文件 + rename)。
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import path from "node:path";

const EMPTY = { items: {} };

export function loadState(runsDir) {
  try {
    return JSON.parse(readFileSync(path.join(runsDir, "state.json"), "utf8"));
  } catch {
    return structuredClone(EMPTY);
  }
}

export function saveState(runsDir, state) {
  mkdirSync(runsDir, { recursive: true });
  const keep = Object.entries(state.items).slice(-50); // 只留最近 50 条
  const payload = { ...state, items: Object.fromEntries(keep) };
  const tmp = path.join(runsDir, "state.json.tmp");
  writeFileSync(tmp, JSON.stringify(payload, null, 1));
  renameSync(tmp, path.join(runsDir, "state.json"));
}

export function markDone(state, { itemId, entryAt, runDir, action }) {
  state.items[itemId] = { qaEntryAt: entryAt, runDir, action, at: new Date().toISOString() };
}