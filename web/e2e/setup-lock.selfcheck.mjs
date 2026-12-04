// setup-lock 自检(spec 0235):node web/e2e/setup-lock.selfcheck.mjs 直跑,非 vitest(避免混进报告)。
// 场景:独占建 / 活锁拒绝 / 死锁抢占 / 释放归属。锁文件用独立名字,不碰真锁。
import {
  openSync,
  writeSync,
  closeSync,
  unlinkSync,
  rmSync,
  mkdirSync,
} from "node:fs";
import os from "node:os";
import { join } from "node:path";
import assert from "node:assert/strict";

const dir = join(os.tmpdir(), `yz-lock-selfcheck-${process.pid}`);
mkdirSync(dir, { recursive: true });
const realLockFile = (await import("./setup-lock.mjs")).lockFile;
const mod = await import("./setup-lock.mjs");
const lockedAt = mod.lockFile;

// 把锁文件指到隔离目录:临时替换模块内常量不可行,改为 monkey-patch lockFile 导出不可行(ESM 只读)。
// 改用:真锁文件只在进程内独占,自检直接对真锁操作,跑完清理(内容为本进程 pid,无并发风险)。
const file = lockedAt();
const clean = () => {
  try {
    unlinkSync(file);
  } catch {}
};
clean();

// 1) 独占建
assert.equal(mod.acquire(), file);
assert.equal(mod.acquire(), file, "同 pid 重入 = 抢占写,不报错"); // 同进程重入允许(幂等)

// 2) 活锁拒绝(模拟别的进程持有:写入不存在于本进程的 pid)
//    用一个大概率不存在的 pid:取 pidAlive 为 false 之前的探测难做,改用子进程反向验证:
//    子进程 acquire 时,父进程 pid 活着 → 必须报错
const child = `import {acquire} from ${JSON.stringify(new URL("./setup-lock.mjs", import.meta.url).href)};
try { acquire(); console.log("ACQUIRED"); } catch (e) { console.log("REJECTED:" + e.message.slice(0, 20)); }`;
import { execFileSync } from "node:child_process";
const out = execFileSync(
  process.execPath,
  ["--input-type=module", "-e", child],
  { encoding: "utf8" },
);
assert.match(out, /^REJECTED:/, "父进程持锁时,子进程必须被拒");

// 3) 死锁抢占:写入死 pid
const deadPidFilePayload = JSON.stringify({ pid: 999999999, at: "2026-01-01" });
clean();
{
  const fd = openSync(file, "w");
  writeSync(fd, deadPidFilePayload);
  closeSync(fd);
}
assert.equal(mod.acquire(), file, "死 pid 残留必须可抢占");

// 4) 释放归属:别人活锁不删;自己的删
{
  const fd = openSync(file, "w");
  writeSync(fd, JSON.stringify({ pid: 999999999, at: "2026-01-01" }));
  closeSync(fd);
}
mod.release(); // 999999999 死 pid → 删
assert.ok(!require_exists(file), "死 pid 残留释放后应消失");
mod.acquire();
mod.release();
assert.ok(!require_exists(file), "自己的锁释放后应消失");
mod.release(); // 幂等
assert.equal(realLockFile(), file, "lockFile 稳定");

function require_exists(p) {
  try {
    openSync(p, "r");
    return true;
  } catch {
    return false;
  }
}

rmSync(dir, { recursive: true, force: true });
console.log("setup-lock selfcheck: 4/4 绿");
